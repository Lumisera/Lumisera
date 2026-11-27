use std::{
    path::{Path, PathBuf},
    sync::OnceLock,
    time::Duration,
};

use futures_util::{stream, StreamExt};
use reqwest::{header, Client, StatusCode};
use thiserror::Error;
use tokio::io::{AsyncSeekExt, AsyncWriteExt};
use url::Url;

uniffi::setup_scaffolding!();

#[derive(Debug, Error, uniffi::Error)]
pub enum CoreError {
    #[error("Invalid URL: {0}")]
    InvalidUrl(String),
    #[error("Download failed: {0}")]
    Download(String),
    #[error("File operation failed: {0}")]
    File(String),
}

fn runtime() -> Result<&'static tokio::runtime::Runtime, CoreError> {
    static RUNTIME: OnceLock<Result<tokio::runtime::Runtime, String>> = OnceLock::new();
    RUNTIME
        .get_or_init(|| {
            tokio::runtime::Builder::new_multi_thread()
                .enable_all()
                .build()
                .map_err(|error| error.to_string())
        })
        .as_ref()
        .map_err(|error| CoreError::Download(error.clone()))
}

fn client(user_agent: Option<&str>) -> Result<Client, CoreError> {
    let mut builder = Client::builder()
        .connect_timeout(Duration::from_secs(20))
        .read_timeout(Duration::from_secs(120))
        .user_agent("Lumisera/1.0 (Android download manager)");
    if let Some(user_agent) = user_agent.filter(|value| !value.trim().is_empty()) {
        builder = builder.user_agent(user_agent);
    }
    builder
        .build()
        .map_err(|error| CoreError::Download(error.to_string()))
}

#[uniffi::export]
pub fn download_file(
    url: String,
    destination: String,
    user_agent: Option<String>,
) -> Result<String, CoreError> {
    runtime()?.block_on(download(url, destination, user_agent))
}

async fn download(
    url: String,
    destination: String,
    user_agent: Option<String>,
) -> Result<String, CoreError> {
    let parsed = Url::parse(&url).map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
    if !matches!(parsed.scheme(), "http" | "https") {
        return Err(CoreError::InvalidUrl(
            "Only HTTP and HTTPS URLs are supported".into(),
        ));
    }
    let target = PathBuf::from(destination);
    let part = part_path(&target);
    if let Some(parent) = target.parent() {
        tokio::fs::create_dir_all(parent)
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
    }
    let client = client(user_agent.as_deref())?;

    for attempt in 0..5_u32 {
        let mut file = tokio::fs::OpenOptions::new()
            .create(true)
            .truncate(false)
            .read(true)
            .write(true)
            .open(&part)
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
        let mut offset = file
            .metadata()
            .await
            .map_err(|error| CoreError::File(error.to_string()))?
            .len();
        let mut request = client.get(parsed.clone());
        if offset > 0 {
            request = request.header(header::RANGE, format!("bytes={offset}-"));
        }
        let response = match request.send().await {
            Ok(response) => response,
            Err(_error) if attempt < 4 => {
                drop(file);
                retry_delay(attempt).await;
                continue;
            }
            Err(error) => return Err(CoreError::Download(error.to_string())),
        };

        if offset > 0 && response.status() == StatusCode::OK {
            file.set_len(0)
                .await
                .map_err(|error| CoreError::File(error.to_string()))?;
            offset = 0;
        } else if offset > 0 && response.status() != StatusCode::PARTIAL_CONTENT {
            return Err(CoreError::Download(format!(
                "Server returned {} while resuming",
                response.status()
            )));
        } else if offset > 0 && !valid_content_range(response.headers(), offset) {
            return Err(CoreError::Download(
                "Server returned a mismatched byte range".into(),
            ));
        }
        let response = response
            .error_for_status()
            .map_err(|error| CoreError::Download(error.to_string()))?;
        let expected = response.content_length().map(|length| length + offset);
        file.seek(std::io::SeekFrom::Start(offset))
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
        let mut received = offset;
        let mut body = response.bytes_stream();
        let mut stream_error = None;
        while let Some(item) = body.next().await {
            match item {
                Ok(bytes) => {
                    if let Err(error) = file.write_all(&bytes).await {
                        return Err(CoreError::File(error.to_string()));
                    }
                    received += bytes.len() as u64;
                }
                Err(error) => {
                    stream_error = Some(error.to_string());
                    break;
                }
            }
        }
        file.flush()
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;

        if let Some(error) = stream_error {
            if attempt < 4 {
                drop(file);
                retry_delay(attempt).await;
                continue;
            }
            return Err(CoreError::Download(error));
        }
        if expected.is_some_and(|size| received < size) {
            if attempt < 4 {
                drop(file);
                retry_delay(attempt).await;
                continue;
            }
            return Err(CoreError::Download(format!(
                "Incomplete response: received {received} of {} bytes",
                expected.unwrap_or_default()
            )));
        }
        drop(file);
        tokio::fs::rename(&part, &target)
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
        return Ok(target.to_string_lossy().into_owned());
    }
    Err(CoreError::Download("Retry limit reached".into()))
}

#[uniffi::export]
pub fn download_hls(
    playlist_url: String,
    destination: String,
    user_agent: Option<String>,
) -> Result<String, CoreError> {
    runtime()?.block_on(download_playlist(playlist_url, destination, user_agent))
}

async fn download_playlist(
    playlist_url: String,
    destination: String,
    user_agent: Option<String>,
) -> Result<String, CoreError> {
    let playlist = Url::parse(&playlist_url)
        .map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
    if !matches!(playlist.scheme(), "http" | "https") {
        return Err(CoreError::InvalidUrl(
            "Only HTTP and HTTPS playlists are supported".into(),
        ));
    }
    let http = client(user_agent.as_deref())?;
    let text = http
        .get(playlist.clone())
        .send()
        .await
        .map_err(|error| CoreError::Download(error.to_string()))?
        .error_for_status()
        .map_err(|error| CoreError::Download(error.to_string()))?
        .text()
        .await
        .map_err(|error| CoreError::Download(error.to_string()))?;
    let segments = parse_hls_segments(&playlist, &text)?;
    let target = PathBuf::from(destination);
    let part = part_path(&target);
    if let Some(parent) = target.parent() {
        tokio::fs::create_dir_all(parent)
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
    }
    let mut output = tokio::fs::File::create(&part)
        .await
        .map_err(|error| CoreError::File(error.to_string()))?;
    let mut chunks = stream::iter(segments)
        .map(|segment| {
            let http = http.clone();
            async move {
                http.get(segment)
                    .send()
                    .await
                    .map_err(|error| CoreError::Download(error.to_string()))?
                    .error_for_status()
                    .map_err(|error| CoreError::Download(error.to_string()))?
                    .bytes()
                    .await
                    .map_err(|error| CoreError::Download(error.to_string()))
            }
        })
        .buffered(4);
    while let Some(chunk) = chunks.next().await {
        output
            .write_all(&chunk?)
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
    }
    output
        .flush()
        .await
        .map_err(|error| CoreError::File(error.to_string()))?;
    drop(output);
    tokio::fs::rename(&part, &target)
        .await
        .map_err(|error| CoreError::File(error.to_string()))?;
    Ok(target.to_string_lossy().into_owned())
}

fn parse_hls_segments(playlist: &Url, content: &str) -> Result<Vec<Url>, CoreError> {
    let mut segments = Vec::new();
    for line in content.lines().map(str::trim).filter(|line| !line.is_empty()) {
        if line.starts_with("#EXT-X-STREAM-INF") {
            return Err(CoreError::Download(
                "Master playlists are not supported; choose a media playlist".into(),
            ));
        }
        if line.starts_with("#EXT-X-KEY") || line.starts_with("#EXT-X-MAP") {
            return Err(CoreError::Download(
                "Encrypted playlists and fragmented MP4 playlists are not supported".into(),
            ));
        }
        if !line.starts_with('#') {
            let segment = playlist
                .join(line)
                .map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
            if !matches!(segment.scheme(), "http" | "https") {
                return Err(CoreError::InvalidUrl(
                    "Playlist contains a non-HTTP segment URL".into(),
                ));
            }
            segments.push(segment);
        }
    }
    if segments.is_empty() {
        return Err(CoreError::Download("Playlist contains no media segments".into()));
    }
    Ok(segments)
}

fn part_path(target: &Path) -> PathBuf {
    let mut part_name = target.as_os_str().to_os_string();
    part_name.push(".part");
    PathBuf::from(part_name)
}

fn valid_content_range(headers: &header::HeaderMap, offset: u64) -> bool {
    let Some(value) = headers
        .get(header::CONTENT_RANGE)
        .and_then(|value| value.to_str().ok())
    else {
        return false;
    };
    let Some((unit, range)) = value.split_once(' ') else {
        return false;
    };
    let Some((bounds, total)) = range.split_once('/') else {
        return false;
    };
    let Some((start, end)) = bounds.split_once('-') else {
        return false;
    };
    let (Ok(start), Ok(end)) = (start.parse::<u64>(), end.parse::<u64>()) else {
        return false;
    };
    if unit != "bytes" || start != offset || end < start {
        return false;
    }
    if let Ok(total) = total.parse::<u64>() {
        return end.checked_add(1) == Some(total);
    }
    total == "*" && headers
        .get(header::CONTENT_LENGTH)
        .and_then(|value| value.to_str().ok())
        .and_then(|value| value.parse::<u64>().ok())
        == Some(end - start + 1)
}

async fn retry_delay(attempt: u32) {
    tokio::time::sleep(Duration::from_millis(250 * 2_u64.pow(attempt.min(4)))).await;
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::{
        io::{Read, Write},
        net::TcpListener,
        thread,
    };

    #[test]
    fn resolves_relative_hls_segments_in_order() {
        let base = Url::parse("https://media.example/path/list.m3u8").unwrap();
        let text = "#EXTM3U\n#EXTINF:4,\nseg-1.ts\n#EXTINF:4,\nsub/seg-2.ts\n";
        let urls = parse_hls_segments(&base, text).unwrap();
        assert_eq!(urls[0].as_str(), "https://media.example/path/seg-1.ts");
        assert_eq!(urls[1].as_str(), "https://media.example/path/sub/seg-2.ts");
    }

    #[test]
    fn rejects_master_encrypted_and_empty_playlists() {
        let base = Url::parse("https://media.example/list.m3u8").unwrap();
        assert!(parse_hls_segments(&base, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nchild.m3u8").is_err());
        assert!(parse_hls_segments(&base, "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128\nseg.ts").is_err());
        assert!(parse_hls_segments(&base, "#EXTM3U\n#EXT-X-ENDLIST").is_err());
    }

    #[test]
    fn validates_resumed_content_range_bounds() {
        let valid = header::HeaderMap::from_iter([
            (header::CONTENT_RANGE, "bytes 6-10/11".parse().unwrap()),
        ]);
        let incomplete = header::HeaderMap::from_iter([
            (header::CONTENT_RANGE, "bytes 6-9/11".parse().unwrap()),
        ]);
        assert!(valid_content_range(&valid, 6));
        assert!(!valid_content_range(&incomplete, 6));
    }

    #[test]
    fn resumes_at_the_existing_file_offset() {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let address = listener.local_addr().unwrap();
        let server = thread::spawn(move || {
            let (mut socket, _) = listener.accept().unwrap();
            let mut request = [0_u8; 2048];
            let size = socket.read(&mut request).unwrap();
            let request = String::from_utf8_lossy(&request[..size]);
            assert!(request.contains("Range: bytes=6-") || request.contains("range: bytes=6-"));
            socket
                .write_all(
                    b"HTTP/1.1 206 Partial Content\r\nContent-Length: 5\r\nContent-Range: bytes 6-10/11\r\nConnection: close\r\n\r\nworld",
                )
                .unwrap();
        });

        let directory = tempfile::tempdir().unwrap();
        let target = directory.path().join("result.bin");
        std::fs::write(part_path(&target), b"Hello ").unwrap();
        let runtime = runtime().unwrap();
        let result = runtime
            .block_on(download(
                format!("http://{address}/file"),
                target.to_string_lossy().into_owned(),
                None,
            ))
            .unwrap();
        server.join().unwrap();

        assert_eq!(std::fs::read(result).unwrap(), b"Hello world");
    }
}
