use std::{
    path::{Path, PathBuf},
    sync::Arc,
    sync::OnceLock,
    time::{Duration, Instant},
};

use futures_util::{stream, StreamExt, TryStreamExt};
use reqwest::{header, Client, StatusCode};
use serde::{Deserialize, Serialize};
use thiserror::Error;
use tokio::io::{AsyncSeekExt, AsyncWriteExt};
use tokio::sync::Mutex;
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

struct SpeedLimiter {
    bytes_per_second: u64,
    state: Mutex<(f64, Instant)>,
}

#[derive(Debug, Deserialize, Serialize)]
struct RangeCheckpoint {
    url: String,
    total_size: u64,
    chunk_size: u64,
    completed: Vec<bool>,
}

impl SpeedLimiter {
    fn new(kilobytes_per_second: u32) -> Option<Arc<Self>> {
        let bytes_per_second = u64::from(kilobytes_per_second).saturating_mul(1024);
        (bytes_per_second > 0).then(|| {
            Arc::new(Self {
                bytes_per_second,
                state: Mutex::new((bytes_per_second as f64, Instant::now())),
            })
        })
    }

    async fn acquire(&self, mut bytes: u64) {
        while bytes > 0 {
            let amount = bytes.min(self.bytes_per_second);
            loop {
                let wait = {
                    let mut state = self.state.lock().await;
                    let elapsed = state.1.elapsed().as_secs_f64();
                    state.0 = (state.0 + elapsed * self.bytes_per_second as f64)
                        .min(self.bytes_per_second as f64);
                    state.1 = Instant::now();
                    if state.0 >= amount as f64 {
                        state.0 -= amount as f64;
                        break;
                    }
                    Duration::from_secs_f64(
                        (amount as f64 - state.0) / self.bytes_per_second as f64,
                    )
                };
                tokio::time::sleep(wait).await;
            }
            bytes -= amount;
        }
    }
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

fn client(user_agent: Option<&str>, referer: Option<&str>) -> Result<Client, CoreError> {
    let mut headers = header::HeaderMap::new();
    if let Some(referer) = referer.filter(|value| !value.trim().is_empty()) {
        let parsed = Url::parse(referer)
            .map_err(|error| CoreError::InvalidUrl(format!("Invalid Referer URL: {error}")))?;
        if !matches!(parsed.scheme(), "http" | "https") {
            return Err(CoreError::InvalidUrl(
                "Referer must use HTTP or HTTPS".into(),
            ));
        }
        let value = header::HeaderValue::from_str(referer)
            .map_err(|error| CoreError::InvalidUrl(format!("Invalid Referer header: {error}")))?;
        headers.insert(header::REFERER, value);
    }
    let mut builder = Client::builder()
        .connect_timeout(Duration::from_secs(20))
        .read_timeout(Duration::from_secs(120))
        .user_agent("Lumisera/1.0 (Android download manager)");
    builder = builder.default_headers(headers);
    if let Some(user_agent) = user_agent.filter(|value| !value.trim().is_empty()) {
        builder = builder.user_agent(user_agent);
    }
    builder
        .build()
        .map_err(|error| CoreError::Download(error.to_string()))
}

fn cookie_header(cookie: Option<&str>) -> Result<Option<header::HeaderValue>, CoreError> {
    cookie
        .filter(|value| !value.trim().is_empty())
        .map(|value| {
            let mut value = header::HeaderValue::from_str(value).map_err(|error| {
                CoreError::InvalidUrl(format!("Invalid Cookie header: {error}"))
            })?;
            value.set_sensitive(true);
            Ok(value)
        })
        .transpose()
}

fn attach_same_origin_cookie(
    request: reqwest::RequestBuilder,
    request_url: &Url,
    source_url: &Url,
    cookie: Option<&header::HeaderValue>,
) -> reqwest::RequestBuilder {
    if request_url.origin() == source_url.origin() {
        if let Some(cookie) = cookie {
            return request.header(header::COOKIE, cookie.clone());
        }
    }
    request
}

#[uniffi::export]
pub fn download_file(
    url: String,
    destination: String,
    user_agent: Option<String>,
    referer: Option<String>,
    cookie: Option<String>,
    threads: u32,
    speed_limit_kbps: u32,
) -> Result<String, CoreError> {
    runtime()?.block_on(download(
        url,
        destination,
        user_agent,
        referer,
        cookie,
        threads,
        speed_limit_kbps,
    ))
}

async fn download(
    url: String,
    destination: String,
    user_agent: Option<String>,
    referer: Option<String>,
    cookie: Option<String>,
    threads: u32,
    speed_limit_kbps: u32,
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
    let client = client(user_agent.as_deref(), referer.as_deref())?;
    let cookie = cookie_header(cookie.as_deref())?;
    let speed_limiter = SpeedLimiter::new(speed_limit_kbps);
    if threads > 1 {
        if let Some(size) = probe_range_support(&client, &parsed, cookie.as_ref()).await? {
            if size > 1 {
                return download_ranges(
                    client,
                    parsed,
                    target,
                    size,
                    threads.clamp(1, 64),
                    speed_limiter,
                    cookie,
                )
                .await;
            }
        }
        let _ = tokio::fs::remove_file(checkpoint_path(&target)).await;
    }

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
        let mut request = attach_same_origin_cookie(
            client.get(parsed.clone()),
            &parsed,
            &parsed,
            cookie.as_ref(),
        );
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
                    if let Some(limiter) = &speed_limiter {
                        limiter.acquire(bytes.len() as u64).await;
                    }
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
    referer: Option<String>,
    cookie: Option<String>,
) -> Result<String, CoreError> {
    runtime()?.block_on(download_playlist(
        playlist_url,
        destination,
        user_agent,
        referer,
        cookie,
    ))
}

async fn probe_range_support(
    client: &Client,
    url: &Url,
    cookie: Option<&header::HeaderValue>,
) -> Result<Option<u64>, CoreError> {
    let response = attach_same_origin_cookie(client.get(url.clone()), url, url, cookie)
        .header(header::RANGE, "bytes=0-0")
        .send()
        .await
        .map_err(|error| CoreError::Download(error.to_string()))?;
    if response.status() != StatusCode::PARTIAL_CONTENT {
        return Ok(None);
    }
    let Some((start, end, total)) = parse_content_range(response.headers()) else {
        return Ok(None);
    };
    if start == 0 && end == 0 && total > 0 {
        Ok(Some(total))
    } else {
        Ok(None)
    }
}

async fn download_ranges(
    client: Client,
    url: Url,
    target: PathBuf,
    total_size: u64,
    threads: u32,
    speed_limiter: Option<Arc<SpeedLimiter>>,
    cookie: Option<header::HeaderValue>,
) -> Result<String, CoreError> {
    let part = part_path(&target);
    let checkpoint_file = checkpoint_path(&target);
    if let Some(parent) = target.parent() {
        tokio::fs::create_dir_all(parent)
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
    }
    let workers = u64::from(threads).min(total_size).max(1);
    let chunk_size = total_size.div_ceil(workers);
    let ranges: Vec<(usize, u64, u64)> = (0..workers)
        .filter_map(|index| {
            let start = index * chunk_size;
            if start >= total_size {
                return None;
            }
            Some((
                index as usize,
                start,
                (start + chunk_size - 1).min(total_size - 1),
            ))
        })
        .collect();
    let checkpoint = read_checkpoint(
        &checkpoint_file,
        url.as_str(),
        total_size,
        chunk_size,
        ranges.len(),
    )
    .await?;
    let part_size = tokio::fs::metadata(&part)
        .await
        .map(|metadata| metadata.len())
        .ok();
    if part_size != Some(total_size) {
        let setup = tokio::fs::OpenOptions::new()
            .create(true)
            .truncate(true)
            .write(true)
            .open(&part)
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
        setup
            .set_len(total_size)
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
        save_checkpoint(&checkpoint_file, &checkpoint).await?;
    }

    let checkpoint = Arc::new(Mutex::new(checkpoint));
    let completed = checkpoint.lock().await.completed.clone();
    let pending = ranges
        .into_iter()
        .filter(|(index, _, _)| !completed[*index])
        .collect::<Vec<_>>();
    stream::iter(pending)
        .map(Ok::<_, CoreError>)
        .try_for_each_concurrent(threads as usize, |(index, start, end)| {
            let client = client.clone();
            let url = url.clone();
            let part = part.clone();
            let speed_limiter = speed_limiter.clone();
            let cookie = cookie.clone();
            let checkpoint = checkpoint.clone();
            let checkpoint_file = checkpoint_file.clone();
            async move {
                download_range(
                    RangeTransfer {
                        client: &client,
                        url: &url,
                        part: &part,
                        total_size,
                        speed_limiter,
                        cookie,
                    },
                    start,
                    end,
                )
                .await?;
                let mut state = checkpoint.lock().await;
                state.completed[index] = true;
                save_checkpoint(&checkpoint_file, &state).await
            }
        })
        .await?;

    tokio::fs::rename(&part, &target)
        .await
        .map_err(|error| CoreError::File(error.to_string()))?;
    let _ = tokio::fs::remove_file(checkpoint_file).await;
    Ok(target.to_string_lossy().into_owned())
}

async fn read_checkpoint(
    path: &Path,
    url: &str,
    total_size: u64,
    chunk_size: u64,
    range_count: usize,
) -> Result<RangeCheckpoint, CoreError> {
    let existing = match tokio::fs::read(path).await {
        Ok(bytes) => serde_json::from_slice::<RangeCheckpoint>(&bytes).ok(),
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => None,
        Err(error) => return Err(CoreError::File(error.to_string())),
    };
    if let Some(checkpoint) = existing.filter(|checkpoint| {
        checkpoint.url == url
            && checkpoint.total_size == total_size
            && checkpoint.chunk_size == chunk_size
            && checkpoint.completed.len() == range_count
    }) {
        return Ok(checkpoint);
    }
    let _ = tokio::fs::remove_file(path).await;
    Ok(RangeCheckpoint {
        url: url.to_string(),
        total_size,
        chunk_size,
        completed: vec![false; range_count],
    })
}

async fn save_checkpoint(path: &Path, checkpoint: &RangeCheckpoint) -> Result<(), CoreError> {
    let temp_path = checkpoint_temp_path(path);
    let contents =
        serde_json::to_vec(checkpoint).map_err(|error| CoreError::File(error.to_string()))?;
    tokio::fs::write(&temp_path, contents)
        .await
        .map_err(|error| CoreError::File(error.to_string()))?;
    tokio::fs::rename(temp_path, path)
        .await
        .map_err(|error| CoreError::File(error.to_string()))
}

struct RangeTransfer<'a> {
    client: &'a Client,
    url: &'a Url,
    part: &'a Path,
    total_size: u64,
    speed_limiter: Option<Arc<SpeedLimiter>>,
    cookie: Option<header::HeaderValue>,
}

async fn download_range(
    transfer: RangeTransfer<'_>,
    start: u64,
    end: u64,
) -> Result<(), CoreError> {
    let RangeTransfer {
        client,
        url,
        part,
        total_size,
        speed_limiter,
        cookie,
    } = transfer;
    for attempt in 0..5_u32 {
        let response =
            match attach_same_origin_cookie(client.get(url.clone()), url, url, cookie.as_ref())
                .header(header::RANGE, format!("bytes={start}-{end}"))
                .send()
                .await
            {
                Ok(response) => response,
                Err(_) if attempt < 4 => {
                    retry_delay(attempt).await;
                    continue;
                }
                Err(error) => return Err(CoreError::Download(error.to_string())),
            };
        if response.status() != StatusCode::PARTIAL_CONTENT
            || parse_content_range(response.headers()) != Some((start, end, total_size))
        {
            return Err(CoreError::Download(format!(
                "Server returned an invalid byte range for {start}-{end}"
            )));
        }

        let mut file = tokio::fs::OpenOptions::new()
            .write(true)
            .open(part)
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
        file.seek(std::io::SeekFrom::Start(start))
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
        let expected = end - start + 1;
        let mut written = 0_u64;
        let mut body = response.bytes_stream();
        let mut stream_error = None;
        while let Some(item) = body.next().await {
            match item {
                Ok(bytes) => {
                    if written + bytes.len() as u64 > expected {
                        return Err(CoreError::Download(
                            "Server exceeded requested byte range".into(),
                        ));
                    }
                    if let Some(limiter) = &speed_limiter {
                        limiter.acquire(bytes.len() as u64).await;
                    }
                    file.write_all(&bytes)
                        .await
                        .map_err(|error| CoreError::File(error.to_string()))?;
                    written += bytes.len() as u64;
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
        drop(file);

        if stream_error.is_none() && written == expected {
            return Ok(());
        }
        if attempt == 4 {
            return Err(CoreError::Download(stream_error.unwrap_or_else(|| {
                format!("Incomplete byte range {start}-{end}: wrote {written} of {expected}")
            })));
        }
        retry_delay(attempt).await;
    }
    Err(CoreError::Download("Range retry limit reached".into()))
}

async fn download_playlist(
    playlist_url: String,
    destination: String,
    user_agent: Option<String>,
    referer: Option<String>,
    cookie: Option<String>,
) -> Result<String, CoreError> {
    let playlist =
        Url::parse(&playlist_url).map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
    if !matches!(playlist.scheme(), "http" | "https") {
        return Err(CoreError::InvalidUrl(
            "Only HTTP and HTTPS playlists are supported".into(),
        ));
    }
    let http = client(user_agent.as_deref(), referer.as_deref())?;
    let cookie = cookie_header(cookie.as_deref())?;
    let text = attach_same_origin_cookie(
        http.get(playlist.clone()),
        &playlist,
        &playlist,
        cookie.as_ref(),
    )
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
            let playlist = playlist.clone();
            let cookie = cookie.clone();
            async move {
                attach_same_origin_cookie(
                    http.get(segment.clone()),
                    &segment,
                    &playlist,
                    cookie.as_ref(),
                )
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
    for line in content
        .lines()
        .map(str::trim)
        .filter(|line| !line.is_empty())
    {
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
        return Err(CoreError::Download(
            "Playlist contains no media segments".into(),
        ));
    }
    Ok(segments)
}

fn part_path(target: &Path) -> PathBuf {
    let mut part_name = target.as_os_str().to_os_string();
    part_name.push(".part");
    PathBuf::from(part_name)
}

fn checkpoint_path(target: &Path) -> PathBuf {
    let mut name = target.as_os_str().to_os_string();
    name.push(".lumisera.ckpt");
    PathBuf::from(name)
}

fn checkpoint_temp_path(target: &Path) -> PathBuf {
    let mut name = target.as_os_str().to_os_string();
    name.push(".tmp");
    PathBuf::from(name)
}

fn valid_content_range(headers: &header::HeaderMap, offset: u64) -> bool {
    parse_content_range(headers).is_some_and(|(start, end, total)| {
        start == offset && end >= start && end.checked_add(1) == Some(total)
    })
}

fn parse_content_range(headers: &header::HeaderMap) -> Option<(u64, u64, u64)> {
    let value = headers.get(header::CONTENT_RANGE)?.to_str().ok()?;
    let (unit, range) = value.split_once(' ')?;
    let (bounds, total) = range.split_once('/')?;
    let (start, end) = bounds.split_once('-')?;
    if unit != "bytes" {
        return None;
    }
    Some((start.parse().ok()?, end.parse().ok()?, total.parse().ok()?))
}

async fn retry_delay(attempt: u32) {
    tokio::time::sleep(Duration::from_millis(250 * 2_u64.pow(attempt.min(4)))).await;
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::{
        io::{BufRead, BufReader, Read, Write},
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
        assert!(
            parse_hls_segments(&base, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nchild.m3u8")
                .is_err()
        );
        assert!(parse_hls_segments(&base, "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128\nseg.ts").is_err());
        assert!(parse_hls_segments(&base, "#EXTM3U\n#EXT-X-ENDLIST").is_err());
    }

    #[test]
    fn validates_resumed_content_range_bounds() {
        let valid = header::HeaderMap::from_iter([(
            header::CONTENT_RANGE,
            "bytes 6-10/11".parse().unwrap(),
        )]);
        let incomplete = header::HeaderMap::from_iter([(
            header::CONTENT_RANGE,
            "bytes 6-9/11".parse().unwrap(),
        )]);
        assert!(valid_content_range(&valid, 6));
        assert!(!valid_content_range(&incomplete, 6));
    }

    #[test]
    fn cookies_are_attached_only_to_the_source_origin() {
        let http = client(None, None).unwrap();
        let source = Url::parse("https://media.example/video.m3u8").unwrap();
        let same_origin = Url::parse("https://media.example/segment.ts").unwrap();
        let cross_origin = Url::parse("https://cdn.example/segment.ts").unwrap();
        let cookie = cookie_header(Some("session=private")).unwrap();

        let request = attach_same_origin_cookie(
            http.get(same_origin.clone()),
            &same_origin,
            &source,
            cookie.as_ref(),
        )
        .build()
        .unwrap();
        assert_eq!(
            request.headers().get(header::COOKIE).unwrap(),
            "session=private"
        );
        assert!(request
            .headers()
            .get(header::COOKIE)
            .unwrap()
            .is_sensitive());

        let request = attach_same_origin_cookie(
            http.get(cross_origin.clone()),
            &cross_origin,
            &source,
            cookie.as_ref(),
        )
        .build()
        .unwrap();
        assert!(!request.headers().contains_key(header::COOKIE));
        assert!(cookie_header(Some("session=secret\r\nInjected: true")).is_err());
    }

    #[test]
    fn checkpoints_are_bound_to_source_size_and_chunk_layout() {
        let directory = tempfile::tempdir().unwrap();
        let checkpoint_file = directory.path().join("download.lumisera.ckpt");
        let checkpoint = RangeCheckpoint {
            url: "https://example.test/asset".into(),
            total_size: 100,
            chunk_size: 25,
            completed: vec![true, false, false, false],
        };
        let rt = runtime().unwrap();
        rt.block_on(save_checkpoint(&checkpoint_file, &checkpoint))
            .unwrap();
        let restored = rt
            .block_on(read_checkpoint(
                &checkpoint_file,
                "https://example.test/asset",
                100,
                25,
                4,
            ))
            .unwrap();
        assert_eq!(restored.completed, vec![true, false, false, false]);
        let fresh = rt
            .block_on(read_checkpoint(
                &checkpoint_file,
                "https://example.test/other",
                100,
                25,
                4,
            ))
            .unwrap();
        assert_eq!(fresh.completed, vec![false; 4]);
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
                None,
                None,
                1,
                0,
            ))
            .unwrap();
        server.join().unwrap();

        assert_eq!(std::fs::read(result).unwrap(), b"Hello world");
    }

    #[test]
    fn parallel_ranges_write_the_exact_final_file() {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let address = listener.local_addr().unwrap();
        let server = thread::spawn(move || {
            let content = b"Hello world";
            for _ in 0..5 {
                let (mut socket, _) = listener.accept().unwrap();
                let mut reader = BufReader::new(socket.try_clone().unwrap());
                let mut line = String::new();
                reader.read_line(&mut line).unwrap();
                let mut range = None;
                loop {
                    line.clear();
                    reader.read_line(&mut line).unwrap();
                    if line == "\r\n" || line.is_empty() {
                        break;
                    }
                    if line.to_ascii_lowercase().starts_with("range: bytes=") {
                        range = line
                            .split_once('=')
                            .and_then(|(_, value)| value.trim().parse::<String>().ok());
                    }
                }
                let (start, end) = range
                    .as_deref()
                    .and_then(|value| value.split_once('-'))
                    .map(|(start, end)| {
                        (
                            start.parse::<usize>().unwrap(),
                            end.parse::<usize>().unwrap(),
                        )
                    })
                    .unwrap();
                let body = &content[start..=end];
                write!(
                    socket,
                    "HTTP/1.1 206 Partial Content\r\nContent-Length: {}\r\nContent-Range: bytes {}-{}/{}\r\nConnection: close\r\n\r\n",
                    body.len(),
                    start,
                    end,
                    content.len()
                )
                .unwrap();
                socket.write_all(body).unwrap();
            }
        });

        let directory = tempfile::tempdir().unwrap();
        let target = directory.path().join("parallel.bin");
        let result = runtime()
            .unwrap()
            .block_on(download(
                format!("http://{address}/file"),
                target.to_string_lossy().into_owned(),
                None,
                None,
                None,
                4,
                0,
            ))
            .unwrap();
        server.join().unwrap();
        assert_eq!(std::fs::read(result).unwrap(), b"Hello world");
    }
}
