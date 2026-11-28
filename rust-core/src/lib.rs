use std::{
    collections::HashMap,
    path::{Path, PathBuf},
    sync::atomic::{AtomicU64, AtomicUsize, Ordering},
    sync::Arc,
    sync::OnceLock,
    time::{Duration, Instant, SystemTime},
};

use futures_util::{stream, Stream, StreamExt, TryStreamExt};
use librqbit::{AddTorrent, AddTorrentOptions, Session, SessionOptions, SessionPersistenceConfig};
use reqwest::{header, Client, StatusCode};
use roxmltree::{Document, Node};
use serde::{Deserialize, Serialize};
use thiserror::Error;
use tokio::io::{AsyncSeekExt, AsyncWriteExt};
use tokio::sync::{watch, Mutex, Notify};
use tokio_util::sync::CancellationToken;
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
    #[error("Download cancelled")]
    Cancelled,
}

#[derive(Clone, uniffi::Record)]
pub struct DownloadProgress {
    pub percent: f64,
    pub download_speed_bytes_per_second: u64,
    pub upload_speed_bytes_per_second: u64,
    pub peer_count: u32,
    pub downloaded_bytes: u64,
    pub total_bytes: Option<u64>,
    pub state: String,
}

#[derive(Clone, uniffi::Record)]
pub struct DownloadMetadata {
    pub file_name: String,
    pub size_bytes: Option<i64>,
    pub supports_resume: bool,
}

#[derive(Clone, uniffi::Record)]
pub struct HlsVariant {
    pub label: String,
    pub bandwidth: u64,
    pub playlist_url: String,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct DashVariant {
    pub representation_id: String,
    pub label: String,
    pub bandwidth: u64,
    pub width: Option<u32>,
    pub height: Option<u32>,
}

#[derive(Clone, uniffi::Record)]
pub struct TorrentSearchResult {
    pub title: String,
    pub magnet_uri: String,
    pub torrent_url: String,
    pub size_bytes: Option<u64>,
    pub seeders: Option<u32>,
    pub leechers: Option<u32>,
}

#[derive(Clone, uniffi::Record)]
pub struct SubtitleSearchResult {
    pub title: String,
    pub language: String,
    pub release: String,
    pub file_name: String,
    pub download_url: String,
}

struct DownloadTask {
    cancellation: CancellationToken,
    paused: watch::Sender<bool>,
    progress: std::sync::Mutex<DownloadProgress>,
}

impl DownloadTask {
    fn new() -> Self {
        let (paused, _) = watch::channel(false);
        Self {
            cancellation: CancellationToken::new(),
            paused,
            progress: std::sync::Mutex::new(DownloadProgress {
                percent: 0.0,
                download_speed_bytes_per_second: 0,
                upload_speed_bytes_per_second: 0,
                peer_count: 0,
                downloaded_bytes: 0,
                total_bytes: None,
                state: "Downloading".into(),
            }),
        }
    }

    async fn wait_until_running(&self) -> Result<(), CoreError> {
        let mut paused = self.paused.subscribe();
        loop {
            if self.cancellation.is_cancelled() {
                return Err(CoreError::Cancelled);
            }
            if !*paused.borrow() {
                return Ok(());
            }
            tokio::select! {
                _ = self.cancellation.cancelled() => return Err(CoreError::Cancelled),
                changed = paused.changed() => {
                    if changed.is_err() {
                        return Err(CoreError::Download("Task control channel closed".into()));
                    }
                }
            }
        }
    }

    fn is_paused(&self) -> bool {
        *self.paused.borrow()
    }

    fn set_state(&self, state: &str) {
        self.progress
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .state = state.to_owned();
    }

    fn update_transfer_stats(
        &self,
        percent: f64,
        download_speed_bytes_per_second: u64,
        upload_speed_bytes_per_second: u64,
        peer_count: u32,
        downloaded_bytes: u64,
        total_bytes: Option<u64>,
    ) {
        let mut progress = self
            .progress
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        progress.percent = percent.clamp(0.0, 100.0);
        progress.download_speed_bytes_per_second = download_speed_bytes_per_second;
        progress.upload_speed_bytes_per_second = upload_speed_bytes_per_second;
        progress.peer_count = peer_count;
        progress.downloaded_bytes = downloaded_bytes;
        progress.total_bytes = total_bytes;
    }
}

struct SpeedSampler {
    last_sample_bytes: u64,
    last_sample_instant: Instant,
    smoothed_rate: f64,
}

impl SpeedSampler {
    fn new() -> Self {
        Self {
            last_sample_bytes: 0,
            last_sample_instant: Instant::now(),
            smoothed_rate: 0.0,
        }
    }

    fn sample(&mut self, received_bytes: u64, now: Instant) -> u64 {
        let elapsed = now.duration_since(self.last_sample_instant).as_secs_f64();
        if elapsed < 0.3 {
            return self.smoothed_rate as u64;
        }
        let interval_bytes = received_bytes.saturating_sub(self.last_sample_bytes);
        let instant_rate = interval_bytes as f64 / elapsed;
        self.smoothed_rate = 0.7 * instant_rate + 0.3 * self.smoothed_rate;
        self.last_sample_bytes = received_bytes;
        self.last_sample_instant = now;
        self.smoothed_rate as u64
    }
}

fn task_registry() -> &'static std::sync::Mutex<HashMap<String, Arc<DownloadTask>>> {
    static TASKS: OnceLock<std::sync::Mutex<HashMap<String, Arc<DownloadTask>>>> = OnceLock::new();
    TASKS.get_or_init(|| std::sync::Mutex::new(HashMap::new()))
}

fn register_task(task_id: &str) -> Result<Arc<DownloadTask>, CoreError> {
    if task_id.trim().is_empty() {
        return Err(CoreError::Download("Task ID cannot be empty".into()));
    }
    let mut tasks = task_registry()
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner);
    if tasks.contains_key(task_id) {
        return Err(CoreError::Download("Task ID is already active".into()));
    }
    let task = Arc::new(DownloadTask::new());
    tasks.insert(task_id.to_owned(), task.clone());
    Ok(task)
}

fn unregister_task(task_id: &str, task: &Arc<DownloadTask>) {
    let mut tasks = task_registry()
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner);
    if tasks
        .get(task_id)
        .is_some_and(|registered| Arc::ptr_eq(registered, task))
    {
        tasks.remove(task_id);
    }
}

#[uniffi::export]
pub fn pause_download(task_id: String) -> bool {
    let tasks = task_registry()
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner);
    if let Some(task) = tasks.get(&task_id) {
        if !task.cancellation.is_cancelled() {
            task.paused.send_replace(true);
            task.set_state("Paused");
            return true;
        }
    }
    false
}

#[uniffi::export]
pub fn resume_download(task_id: String) -> bool {
    let tasks = task_registry()
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner);
    if let Some(task) = tasks.get(&task_id) {
        if !task.cancellation.is_cancelled() {
            task.paused.send_replace(false);
            task.set_state("Downloading");
            return true;
        }
    }
    false
}

#[uniffi::export]
pub fn cancel_download(task_id: String) -> bool {
    let tasks = task_registry()
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner);
    if let Some(task) = tasks.get(&task_id) {
        task.cancellation.cancel();
        task.set_state("Cancelled");
        return true;
    }
    false
}

#[uniffi::export]
pub fn get_download_progress(task_id: String) -> Option<DownloadProgress> {
    let tasks = task_registry()
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner);
    tasks.get(&task_id).map(|task| {
        task.progress
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .clone()
    })
}

struct SpeedLimiter {
    bytes_per_second: u64,
    state: Mutex<(f64, Instant)>,
}

struct HttpDownloadOptions {
    user_agent: Option<String>,
    referer: Option<String>,
    cookie: Option<String>,
    threads: u32,
    speed_limit_kbps: u32,
    auto_speed_up: bool,
    minimum_steal_size: u64,
    preserve_modification_time: bool,
}

struct RangeTransferOptions {
    speed_limiter: Option<Arc<SpeedLimiter>>,
    cookie: Option<header::HeaderValue>,
    task: Arc<DownloadTask>,
    auto_speed_up: bool,
    minimum_steal_size: u64,
    preserve_modification_time: bool,
    last_modified: Option<SystemTime>,
}

struct DashDownloadOptions {
    representation_id: String,
    user_agent: Option<String>,
    referer: Option<String>,
    cookie: Option<String>,
    threads: u32,
}

#[derive(Deserialize, Serialize)]
struct DashCheckpoint {
    manifest_url: String,
    representation_id: String,
    segment_urls: Vec<String>,
}

#[derive(Debug, Deserialize, Serialize)]
struct RangeCheckpoint {
    url: String,
    total_size: u64,
    #[serde(default)]
    chunk_size: u64,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    range_offsets: Vec<u64>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    ranges: Vec<CheckpointRange>,
}

#[derive(Clone, Debug, Deserialize, PartialEq, Serialize)]
struct CheckpointRange {
    start: u64,
    end: u64,
    offset: u64,
}

struct RangeScheduler {
    checkpoint: RangeCheckpoint,
    pending: Vec<usize>,
    active: HashMap<usize, ActiveRange>,
    target_chunk_size: u64,
    minimum_steal_size: u64,
    max_workers: usize,
    active_worker_limit: usize,
    auto_speed_up: bool,
    finished: bool,
    last_modified: Option<SystemTime>,
    checkpoint_file: PathBuf,
    next_lease_id: u64,
    notify: Arc<Notify>,
}

struct ActiveRange {
    lease_id: u64,
    cancellation: CancellationToken,
}

enum RangeClaim {
    Work {
        range_index: usize,
        start: u64,
        end: u64,
        lease_id: u64,
        cancellation: CancellationToken,
    },
    Wait,
    Done,
}

enum RangeStreamEvent<T> {
    Item(Option<T>),
    Stolen,
}

impl RangeScheduler {
    async fn claim(&mut self) -> Result<RangeClaim, CoreError> {
        loop {
            if let Some((pending_index, &range_index)) =
                self.pending.iter().enumerate().max_by_key(|(_, index)| {
                    let range = &self.checkpoint.ranges[**index];
                    range.end - range.start + 1 - range.offset
                })
            {
                self.pending.swap_remove(pending_index);
                let range = &self.checkpoint.ranges[range_index];
                let range_start = range.start;
                let remaining_start = range.start + range.offset;
                let mut end = range.end;
                if end - remaining_start + 1 > self.target_chunk_size {
                    while end - remaining_start + 1 > self.target_chunk_size {
                        let midpoint = remaining_start + (end - remaining_start).div_ceil(2);
                        let sibling = CheckpointRange {
                            start: midpoint,
                            end,
                            offset: 0,
                        };
                        end = midpoint - 1;
                        self.checkpoint.ranges[range_index].end = end;
                        self.checkpoint.ranges.push(sibling);
                        self.pending.push(self.checkpoint.ranges.len() - 1);
                    }
                    save_checkpoint(&self.checkpoint_file, &self.checkpoint).await?;
                }
                let lease_id = self.next_lease_id;
                self.next_lease_id = self.next_lease_id.wrapping_add(1);
                let cancellation = CancellationToken::new();
                self.active.insert(
                    range_index,
                    ActiveRange {
                        lease_id,
                        cancellation: cancellation.clone(),
                    },
                );
                return Ok(RangeClaim::Work {
                    range_index,
                    start: range_start,
                    end,
                    lease_id,
                    cancellation,
                });
            }

            let stealable = self
                .active
                .iter()
                .filter_map(|(&index, active)| {
                    let range = &self.checkpoint.ranges[index];
                    let remaining_start = range.start + range.offset;
                    let remaining = range.end.saturating_sub(remaining_start).saturating_add(1);
                    (remaining > self.minimum_steal_size).then_some((
                        index,
                        active.lease_id,
                        remaining,
                    ))
                })
                .max_by_key(|(_, _, remaining)| *remaining);
            if let Some((range_index, lease_id, remaining)) = stealable {
                let Some(active) = self.active.remove(&range_index) else {
                    continue;
                };
                if active.lease_id != lease_id {
                    self.active.insert(range_index, active);
                    continue;
                }
                active.cancellation.cancel();
                let range = &self.checkpoint.ranges[range_index];
                let remaining_start = range.start + range.offset;
                let midpoint = remaining_start + remaining / 2;
                let right = CheckpointRange {
                    start: midpoint,
                    end: range.end,
                    offset: 0,
                };
                self.checkpoint.ranges[range_index].end = midpoint - 1;
                self.checkpoint.ranges.push(right);
                self.pending.push(range_index);
                self.pending.push(self.checkpoint.ranges.len() - 1);
                save_checkpoint(&self.checkpoint_file, &self.checkpoint).await?;
                continue;
            }

            if self.active.is_empty() {
                return Ok(RangeClaim::Done);
            }
            return Ok(RangeClaim::Wait);
        }
    }

    async fn record_progress(
        &mut self,
        range_index: usize,
        lease_id: u64,
        offset: u64,
    ) -> Result<bool, CoreError> {
        if !self
            .active
            .get(&range_index)
            .is_some_and(|active| active.lease_id == lease_id)
        {
            return Ok(false);
        }
        self.checkpoint.ranges[range_index].offset = offset;
        save_checkpoint(&self.checkpoint_file, &self.checkpoint).await?;
        Ok(true)
    }

    fn complete(&mut self, range_index: usize, lease_id: u64) -> bool {
        let is_current = self
            .active
            .get(&range_index)
            .is_some_and(|active| active.lease_id == lease_id);
        if is_current {
            self.active.remove(&range_index);
            self.notify.notify_one();
        }
        is_current
    }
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

#[uniffi::export]
pub fn warm_up_engine() -> Result<(), CoreError> {
    runtime().map(|_| ())
}

fn client(user_agent: Option<&str>, referer: Option<&str>, origin: Option<&str>) -> Result<Client, CoreError> {
    client_with_timeouts(
        user_agent,
        referer,
        origin,
        Duration::from_secs(20),
        Duration::from_secs(120),
    )
}

fn client_with_timeouts(
    user_agent: Option<&str>,
    referer: Option<&str>,
    origin: Option<&str>,
    connect_timeout: Duration,
    read_timeout: Duration,
) -> Result<Client, CoreError> {
    let mut headers = standard_headers();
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
    if let Some(origin) = origin.filter(|value| !value.trim().is_empty()) {
        let value = header::HeaderValue::from_str(origin)
            .map_err(|error| CoreError::InvalidUrl(format!("Invalid Origin header: {error}")))?;
        headers.insert(header::ORIGIN, value);
    }
    let default_ua = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";
    let mut builder = tuned_client_builder()
        .connect_timeout(connect_timeout)
        .read_timeout(read_timeout)
        .user_agent(user_agent.filter(|v| !v.trim().is_empty()).unwrap_or(default_ua))
        .default_headers(headers)
        .redirect(reqwest::redirect::Policy::custom(|attempt| {
            attempt.follow()
        }));
    builder
        .build()
        .map_err(|error| CoreError::Download(error.to_string()))
}

#[uniffi::export]
pub fn probe_download_metadata(
    url: String,
    user_agent: Option<String>,
    referer: Option<String>,
    cookie: Option<String>,
) -> Result<DownloadMetadata, CoreError> {
    let parsed = Url::parse(&url).map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
    if !matches!(parsed.scheme(), "http" | "https") {
        return Err(CoreError::InvalidUrl(
            "Only HTTP and HTTPS URLs can be probed".into(),
        ));
    }
    let http = client_with_timeouts(
        user_agent.as_deref(),
        referer.as_deref(),
        None,
        Duration::from_secs(5),
        Duration::from_secs(5),
    )?;
    let cookie = cookie_header(cookie.as_deref())?;
    runtime()?.block_on(async move {
        let mut file_name = parsed
            .path_segments()
            .and_then(Iterator::last)
            .filter(|value| !value.is_empty())
            .unwrap_or("download")
            .to_owned();
        let mut size_bytes = None;
        let mut supports_resume = false;
        let mut content_type: Option<String> = None;

        let head =
            attach_same_origin_cookie(http.head(parsed.clone()), &parsed, &parsed, cookie.as_ref())
                .send()
                .await;
        if let Ok(response) = head {
            content_type = response
                .headers()
                .get(header::CONTENT_TYPE)
                .and_then(|value| value.to_str().ok())
                .map(|value| value.to_owned());
            size_bytes = response
                .content_length()
                .filter(|length| *length > 0)
                .and_then(|length| i64::try_from(length).ok());
            supports_resume = response
                .headers()
                .get(header::ACCEPT_RANGES)
                .and_then(|value| value.to_str().ok())
                .is_some_and(|value| {
                    value
                        .split(',')
                        .any(|part| part.trim().eq_ignore_ascii_case("bytes"))
                });
            if let Some(name) = disposition_filename(response.headers()) {
                file_name = name;
            }
        }

        if !supports_resume || size_bytes.is_none() {
            let range = attach_same_origin_cookie(
                http.get(parsed.clone()).header(header::RANGE, "bytes=0-0"),
                &parsed,
                &parsed,
                cookie.as_ref(),
            )
            .header(header::ACCEPT_ENCODING, "identity")
            .send()
            .await
            .map_err(|error| CoreError::Download(error.to_string()))?;
            supports_resume = range.status() == StatusCode::PARTIAL_CONTENT
                || range
                    .headers()
                    .get(header::ACCEPT_RANGES)
                    .and_then(|value| value.to_str().ok())
                    .is_some_and(|value| {
                        value
                            .split(',')
                            .any(|part| part.trim().eq_ignore_ascii_case("bytes"))
                    });
            if let Some(total) = parse_content_range_total(range.headers())
                .and_then(|total| i64::try_from(total).ok())
            {
                size_bytes = Some(total);
            } else if size_bytes.is_none()
                && range.status() != StatusCode::PARTIAL_CONTENT
                && range.status() != StatusCode::RANGE_NOT_SATISFIABLE
            {
                size_bytes = range
                    .content_length()
                    .filter(|length| *length > 0)
                    .and_then(|length| i64::try_from(length).ok());
            }
            if let Some(name) = disposition_filename(range.headers()) {
                file_name = name;
            }
        }

        // Apply extension fix: never downgrade a known extension (e.g. .apk) to .bin
        // just because the server responded with application/octet-stream.
        let url_path = parsed.path();
        file_name = ensure_proper_extension(&file_name, content_type.as_deref(), url_path);

        Ok(DownloadMetadata {
            file_name,
            size_bytes,
            supports_resume,
        })
    })
}

fn disposition_filename(headers: &header::HeaderMap) -> Option<String> {
    let value = headers.get(header::CONTENT_DISPOSITION)?.to_str().ok()?;
    for parameter in value.split(';').map(str::trim) {
        let Some((key, raw_value)) = parameter.split_once('=') else {
            continue;
        };
        if key.eq_ignore_ascii_case("filename*") {
            let encoded = raw_value
                .trim_matches('"')
                .split("''")
                .nth(1)
                .unwrap_or(raw_value);
            if let Some((_, decoded)) =
                url::form_urlencoded::parse(format!("name={encoded}").as_bytes()).next()
            {
                return Some(decoded.into_owned());
            }
        }
        if key.eq_ignore_ascii_case("filename") {
            return Some(raw_value.trim().trim_matches('"').to_owned());
        }
    }
    None
}

/// Extensions that are considered "real" file extensions and must never be
/// overwritten by a generic `application/octet-stream` Content-Type.
const KNOWN_EXTENSIONS: &[&str] = &[
    "apk", "apks", "xapk", "aab",
    "zip", "7z", "rar", "tar", "gz", "bz2", "xz", "zst",
    "mp4", "mkv", "webm", "mov", "avi", "flv", "wmv", "m4v", "3gp", "ts", "m2ts",
    "mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "wma",
    "pdf", "epub", "mobi", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt",
    "json", "xml", "html", "htm",
    "exe", "msi", "dmg", "deb", "rpm", "iso", "img", "bin", "jar", "torrent",
    "dat", "so",
];

/// Map an HTTP Content-Type (MIME type) to a suggested file extension.
/// Returns the extension without a leading dot.
fn mime_to_extension(mime: &str) -> Option<&'static str> {
    let mime = mime.split(';').next().unwrap_or(mime).trim().to_ascii_lowercase();
    match mime.as_str() {
        "application/vnd.android.package-archive" | "application/x-apk" => Some("apk"),
        "application/zip" => Some("zip"),
        "application/x-zip-compressed" => Some("zip"),
        "application/x-rar-compressed" | "application/vnd.rar" => Some("rar"),
        "application/x-7z-compressed" => Some("7z"),
        "application/x-tar" => Some("tar"),
        "application/gzip" | "application/x-gzip" => Some("gz"),
        "application/x-bzip2" => Some("bz2"),
        "application/x-xz" => Some("xz"),
        "application/zstd" => Some("zst"),
        "video/mp4" => Some("mp4"),
        "video/x-matroska" => Some("mkv"),
        "video/webm" => Some("webm"),
        "video/quicktime" => Some("mov"),
        "video/x-msvideo" => Some("avi"),
        "video/x-flv" => Some("flv"),
        "audio/mpeg" => Some("mp3"),
        "audio/mp4" => Some("m4a"),
        "audio/aac" => Some("aac"),
        "audio/flac" => Some("flac"),
        "audio/ogg" => Some("ogg"),
        "audio/opus" => Some("opus"),
        "audio/wav" => Some("wav"),
        "audio/x-ms-wma" => Some("wma"),
        "application/pdf" => Some("pdf"),
        "application/epub+zip" => Some("epub"),
        "application/msword" => Some("doc"),
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" => Some("docx"),
        "application/vnd.ms-excel" => Some("xls"),
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" => Some("xlsx"),
        "application/vnd.ms-powerpoint" => Some("ppt"),
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" => Some("pptx"),
        "text/plain" => Some("txt"),
        "text/csv" => Some("csv"),
        "application/json" => Some("json"),
        "application/xml" | "text/xml" => Some("xml"),
        "text/html" => Some("html"),
        "application/octet-stream" => Some("bin"),
        "binary/octet-stream" => Some("bin"),
        _ => None,
    }
}

/// Returns the extension (without leading dot) of a filename, or None.
fn file_extension(file_name: &str) -> Option<&str> {
    file_name.rsplit('.').next().filter(|ext| !ext.is_empty() && ext.len() <= 12)
}

/// Ensures `file_name` carries a sensible extension.
///
/// Priority:
///   1. Keep any known extension already present in `file_name` (never downgrade `.apk` → `.bin`).
///   2. If `mime_type` maps to a known extension, use it (replacing `.bin` or adding when missing).
///   3. Fall back to `.bin` only when nothing else is identifiable.
fn ensure_proper_extension(
    file_name: &str,
    mime_type: Option<&str>,
    url_path: &str,
) -> String {
    // If the name already ends with a known extension, preserve it as-is.
    if let Some(ext) = file_extension(file_name) {
        if KNOWN_EXTENSIONS.contains(&ext.to_ascii_lowercase().as_str()) {
            return file_name.to_owned();
        }
    }

    // If the MIME type maps to a known extension, apply it.
    if let Some(mime) = mime_type.filter(|m| !m.trim().is_empty()) {
        if let Some(ext) = mime_to_extension(mime) {
            let has_ext = file_extension(file_name).is_some();
            let base = if has_ext {
                // Replace an unknown/generic extension (e.g. .bin) with the MIME-derived one.
                match file_name.rfind('.') {
                    Some(dot) => file_name[..dot].to_owned(),
                    None => file_name.to_owned(),
                }
            } else {
                file_name.to_owned()
            };
            return format!("{base}.{ext}");
        }
    }

    // Last resort: if no extension at all, check the URL path for a hint.
    if file_extension(file_name).is_none() {
        if let Some(url_ext) = file_extension(url_path) {
            if KNOWN_EXTENSIONS.contains(&url_ext.to_ascii_lowercase().as_str()) {
                return format!("{file_name}.{url_ext}");
            }
        }
        return format!("{file_name}.bin");
    }

    file_name.to_owned()
}

fn standard_headers() -> header::HeaderMap {
    let mut headers = header::HeaderMap::new();
    headers.insert(header::ACCEPT, header::HeaderValue::from_static("text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7"));
    headers.insert(
        header::ACCEPT_ENCODING,
        header::HeaderValue::from_static("gzip, deflate, br, zstd"),
    );
    headers.insert(
        header::ACCEPT_LANGUAGE,
        header::HeaderValue::from_static("en-US,en;q=0.9"),
    );
    headers.insert(header::HeaderName::from_static("sec-fetch-dest"), header::HeaderValue::from_static("document"));
    headers.insert(header::HeaderName::from_static("sec-fetch-mode"), header::HeaderValue::from_static("navigate"));
    headers.insert(header::HeaderName::from_static("sec-fetch-site"), header::HeaderValue::from_static("none"));
    headers.insert(header::HeaderName::from_static("sec-fetch-user"), header::HeaderValue::from_static("?1"));
    headers.insert(header::UPGRADE_INSECURE_REQUESTS, header::HeaderValue::from_static("1"));
    headers
}

fn tuned_client_builder() -> reqwest::ClientBuilder {
    Client::builder()
        .http2_initial_stream_window_size(2 * 1024 * 1024)
        .http2_initial_connection_window_size(4 * 1024 * 1024)
        .tcp_nodelay(true)
        .tcp_keepalive(Duration::from_secs(30))
        .min_tls_version(reqwest::tls::Version::TLS_1_2)
        .max_tls_version(reqwest::tls::Version::TLS_1_3)
        .tls_built_in_webpki_certs(true)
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
pub fn resolve_download_url(
    url: String,
    mediafire_enabled: bool,
    google_drive_enabled: bool,
    internet_archive_enabled: bool,
) -> Result<String, CoreError> {
    runtime()?.block_on(async {
        let parsed = Url::parse(&url).map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
        if !matches!(parsed.scheme(), "http" | "https") {
            return Err(CoreError::InvalidUrl(
                "Only HTTP and HTTPS URLs can be resolved".into(),
            ));
        }
        let host = parsed.host_str().unwrap_or_default();
        if mediafire_enabled
            && is_site_or_subdomain(host, "mediafire.com")
            && parsed.path().starts_with("/file/")
        {
            return resolve_mediafire_url(parsed).await;
        }
        if google_drive_enabled && is_site_or_subdomain(host, "drive.google.com") {
            if let Some(file_id) = google_drive_file_id(&parsed) {
                return resolve_google_drive_url(file_id).await;
            }
        }
        if internet_archive_enabled
            && is_site_or_subdomain(host, "archive.org")
            && parsed.path().starts_with("/details/")
        {
            return resolve_archive_url(parsed).await;
        }
        Ok(url)
    })
}

fn is_site_or_subdomain(host: &str, domain: &str) -> bool {
    host.eq_ignore_ascii_case(domain)
        || host
            .to_ascii_lowercase()
            .strip_suffix(domain)
            .is_some_and(|prefix| prefix.ends_with('.'))
}

fn google_drive_file_id(url: &Url) -> Option<String> {
    let segments = url.path_segments()?.collect::<Vec<_>>();
    if let Some(index) = segments.iter().position(|segment| *segment == "d") {
        if let Some(file_id) = segments.get(index + 1).filter(|id| !id.is_empty()) {
            return Some((*file_id).to_owned());
        }
    }
    url.query_pairs()
        .find_map(|(key, value)| (key == "id" && !value.is_empty()).then(|| value.into_owned()))
}

async fn resolve_mediafire_url(url: Url) -> Result<String, CoreError> {
    let http = client(None, None, None)?;
    let response = http
        .get(url)
        .send()
        .await
        .map_err(|error| CoreError::Download(format!("MediaFire page request failed: {error}")))?
        .error_for_status()
        .map_err(|error| CoreError::Download(format!("MediaFire page request failed: {error}")))?;
    let final_url = response.url().clone();
    if !response
        .headers()
        .get(header::CONTENT_TYPE)
        .and_then(|value| value.to_str().ok())
        .is_some_and(|value| value.contains("text/html"))
    {
        if final_url.scheme() != "https"
            || !final_url
                .host_str()
                .is_some_and(|host| is_site_or_subdomain(host, "mediafire.com"))
        {
            return Err(CoreError::Download(
                "MediaFire redirected to an unexpected download host".into(),
            ));
        }
        return Ok(final_url.to_string());
    }
    let html = read_html_limited(response, 2 * 1024 * 1024).await?;
    let button = html
        .find("id=\"downloadButton\"")
        .or_else(|| html.find("id='downloadButton'"))
        .ok_or_else(|| CoreError::Download("MediaFire download button was not found".into()))?;
    let anchor_start = html[..button]
        .rfind("<a")
        .ok_or_else(|| CoreError::Download("MediaFire download link was not found".into()))?;
    let anchor_end = html[button..]
        .find('>')
        .map(|end| button + end)
        .ok_or_else(|| CoreError::Download("MediaFire download link was malformed".into()))?;
    let tag = &html[anchor_start..=anchor_end];
    let direct = html_attribute(tag, "href").ok_or_else(|| {
        CoreError::Download("MediaFire direct download URL was not present".into())
    })?;
    let direct = decode_basic_html_entities(&direct);
    let direct_url = final_url
        .join(&direct)
        .map_err(|error| CoreError::Download(error.to_string()))?;
    if direct_url.scheme() != "https"
        || !direct_url
            .host_str()
            .is_some_and(|host| is_site_or_subdomain(host, "mediafire.com"))
    {
        return Err(CoreError::Download(
            "MediaFire returned an unexpected download host".into(),
        ));
    }
    Ok(direct_url.to_string())
}

async fn resolve_google_drive_url(file_id: String) -> Result<String, CoreError> {
    let http = client(None, None, None)?;
    let mut request_url = Url::parse("https://drive.google.com/uc")
        .map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
    request_url
        .query_pairs_mut()
        .append_pair("export", "download")
        .append_pair("id", &file_id);
    let response = http
        .get(request_url.clone())
        .send()
        .await
        .map_err(|error| CoreError::Download(format!("Google Drive request failed: {error}")))?
        .error_for_status()
        .map_err(|error| CoreError::Download(format!("Google Drive request failed: {error}")))?;
    let cookies = response
        .headers()
        .get_all(header::SET_COOKIE)
        .iter()
        .filter_map(|value| value.to_str().ok())
        .filter_map(|value| value.split(';').next())
        .filter(|value| value.contains('='))
        .collect::<Vec<_>>()
        .join("; ");
    if !is_html_response(&response) {
        return validate_google_drive_download(response.url());
    }
    let html = decode_basic_html_entities(&read_html_limited(response, 2 * 1024 * 1024).await?);
    let confirmation = html
        .find("confirm=")
        .and_then(|index| {
            let value = &html[index + "confirm=".len()..];
            let token = value
                .split(|character: char| {
                    matches!(character, '&' | '"' | '\'' | '<' | '>' | ' ' | '#')
                })
                .next()
                .unwrap_or_default();
            (!token.is_empty()).then(|| token.to_owned())
        })
        .ok_or_else(|| {
            CoreError::Download(
                "Google Drive did not provide a public download confirmation; check sharing access"
                    .into(),
            )
        })?;
    request_url
        .query_pairs_mut()
        .append_pair("confirm", &confirmation);
    let mut request = http.get(request_url);
    if !cookies.is_empty() {
        request = request.header(header::COOKIE, cookies);
    }
    let response = request
        .send()
        .await
        .map_err(|error| CoreError::Download(format!("Google Drive confirmation failed: {error}")))?
        .error_for_status()
        .map_err(|error| {
            CoreError::Download(format!("Google Drive confirmation failed: {error}"))
        })?;
    if is_html_response(&response) {
        return Err(CoreError::Download(
            "Google Drive returned another confirmation page instead of a file".into(),
        ));
    }
    validate_google_drive_download(response.url())
}

fn validate_google_drive_download(url: &Url) -> Result<String, CoreError> {
    let host = url.host_str().unwrap_or_default();
    if url.scheme() != "https"
        || !(is_site_or_subdomain(host, "google.com")
            || is_site_or_subdomain(host, "googleusercontent.com"))
    {
        return Err(CoreError::Download(
            "Google Drive returned an unexpected download host".into(),
        ));
    }
    Ok(url.to_string())
}

async fn resolve_archive_url(url: Url) -> Result<String, CoreError> {
    let segments = url
        .path_segments()
        .map(|segments| segments.collect::<Vec<_>>())
        .unwrap_or_default();
    let identifier = segments
        .get(1)
        .filter(|identifier| !identifier.is_empty() && **identifier != ".." && **identifier != ".")
        .ok_or_else(|| {
            CoreError::InvalidUrl("Internet Archive item identifier is missing".into())
        })?;
    let selected_file = url
        .query_pairs()
        .find_map(|(key, value)| (key == "file" && !value.is_empty()).then(|| value.into_owned()));
    let file = if let Some(file) = selected_file {
        file
    } else {
        let metadata_url = Url::parse(&format!("https://archive.org/metadata/{identifier}"))
            .map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
        let response = provider_client()?
            .get(metadata_url)
            .send()
            .await
            .map_err(|error| {
                CoreError::Download(format!("Internet Archive metadata failed: {error}"))
            })?
            .error_for_status()
            .map_err(|error| {
                CoreError::Download(format!("Internet Archive metadata failed: {error}"))
            })?;
        let metadata: serde_json::Value = response.json().await.map_err(|error| {
            CoreError::Download(format!("Invalid Internet Archive metadata: {error}"))
        })?;
        let main_file = metadata
            .get("metadata")
            .and_then(|value| value.get("mainfile"))
            .and_then(serde_json::Value::as_str);
        let files = metadata
            .get("files")
            .and_then(serde_json::Value::as_array)
            .ok_or_else(|| CoreError::Download("Internet Archive item has no file list".into()))?;
        let candidates = files
            .iter()
            .filter_map(|entry| entry.get("name").and_then(serde_json::Value::as_str))
            .filter(|name| !name.starts_with("__ia_thumb") && !name.ends_with("_meta.xml"))
            .collect::<Vec<_>>();
        if let Some(main_file) = main_file.filter(|name| candidates.contains(name)) {
            main_file.to_owned()
        } else if candidates.len() == 1 {
            candidates[0].to_owned()
        } else {
            return Err(CoreError::Download(
                "This Internet Archive item has multiple files; add ?file=<filename> to the item URL"
                    .into(),
            ));
        }
    };
    archive_download_url(identifier, &file)
}

fn archive_download_url(identifier: &str, file: &str) -> Result<String, CoreError> {
    if identifier.is_empty() || identifier == "." || identifier == ".." {
        return Err(CoreError::InvalidUrl(
            "Internet Archive item identifier is invalid".into(),
        ));
    }
    let file_segments = file.split('/').collect::<Vec<_>>();
    if file_segments.is_empty()
        || file_segments
            .iter()
            .any(|segment| segment.is_empty() || *segment == "." || *segment == "..")
    {
        return Err(CoreError::InvalidUrl(
            "Internet Archive file name contains an invalid path".into(),
        ));
    }
    let mut direct = Url::parse("https://archive.org/download/")
        .map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
    {
        let mut path = direct
            .path_segments_mut()
            .map_err(|_| CoreError::InvalidUrl("Invalid Internet Archive download URL".into()))?;
        path.pop_if_empty();
        path.push(identifier);
        for segment in file_segments {
            path.push(segment);
        }
    }
    Ok(direct.to_string())
}

fn is_html_response(response: &reqwest::Response) -> bool {
    response
        .headers()
        .get(header::CONTENT_TYPE)
        .and_then(|value| value.to_str().ok())
        .is_some_and(|value| value.contains("text/html"))
}

async fn read_html_limited(
    mut response: reqwest::Response,
    max_bytes: usize,
) -> Result<String, CoreError> {
    let mut body = Vec::new();
    while let Some(chunk) = response
        .chunk()
        .await
        .map_err(|error| CoreError::Download(error.to_string()))?
    {
        if body.len() + chunk.len() > max_bytes {
            return Err(CoreError::Download(
                "The share page exceeded the supported size limit".into(),
            ));
        }
        body.extend_from_slice(&chunk);
    }
    String::from_utf8(body).map_err(|error| CoreError::Download(error.to_string()))
}

fn html_attribute(tag: &str, name: &str) -> Option<String> {
    let mut rest = tag;
    while let Some(index) = rest.find(name) {
        rest = &rest[index + name.len()..];
        let after_space = rest.trim_start();
        let after_equals = after_space.strip_prefix('=')?.trim_start();
        let quote = after_equals.chars().next()?;
        if !matches!(quote, '"' | '\'') {
            continue;
        }
        return after_equals[quote.len_utf8()..]
            .find(quote)
            .map(|end| after_equals[quote.len_utf8()..][..end].to_owned());
    }
    None
}

fn decode_basic_html_entities(value: &str) -> String {
    value
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
}

#[allow(clippy::too_many_arguments)]
#[uniffi::export]
pub fn download_file(
    task_id: String,
    url: String,
    destination: String,
    user_agent: Option<String>,
    referer: Option<String>,
    cookie: Option<String>,
    threads: u32,
    speed_limit_kbps: u32,
    auto_speed_up: bool,
    minimum_steal_size: u64,
    preserve_modification_time: bool,
) -> Result<String, CoreError> {
    let runtime = runtime()?;
    let task = register_task(&task_id)?;
    let cleanup_destination = destination.clone();
    let result = runtime.block_on(download(
        url,
        destination,
        HttpDownloadOptions {
            user_agent,
            referer,
            cookie,
            threads,
            speed_limit_kbps,
            auto_speed_up,
            minimum_steal_size,
            preserve_modification_time,
        },
        task.clone(),
    ));
    unregister_task(&task_id, &task);
    if matches!(&result, Err(CoreError::Cancelled)) {
        cleanup_cancelled_download(runtime, &cleanup_destination)?;
    }
    result
}

fn cleanup_cancelled_download(
    runtime: &tokio::runtime::Runtime,
    destination: &str,
) -> Result<(), CoreError> {
    let target = PathBuf::from(destination);
    runtime.block_on(async {
        for path in [
            part_path(&target),
            checkpoint_path(&target),
            checkpoint_temp_path(&checkpoint_path(&target)),
            dash_checkpoint_path(&target),
            checkpoint_temp_path(&dash_checkpoint_path(&target)),
        ] {
            match tokio::fs::remove_file(path).await {
                Ok(()) => {}
                Err(error) if error.kind() == std::io::ErrorKind::NotFound => {}
                Err(error) => return Err(CoreError::File(error.to_string())),
            }
        }
        match tokio::fs::remove_dir_all(dash_segment_directory(&target)).await {
            Ok(()) => {}
            Err(error) if error.kind() == std::io::ErrorKind::NotFound => {}
            Err(error) => return Err(CoreError::File(error.to_string())),
        }
        Ok(())
    })
}

#[uniffi::export]
pub fn download_torrent(
    task_id: String,
    source: String,
    output_folder: String,
    dht_enabled: bool,
    trackers_enabled: bool,
) -> Result<String, CoreError> {
    let runtime = runtime()?;
    let task = register_task(&task_id)?;
    let result = runtime.block_on(download_torrent_inner(
        source,
        PathBuf::from(output_folder),
        dht_enabled,
        trackers_enabled,
        task.clone(),
    ));
    unregister_task(&task_id, &task);
    result
}

async fn download_torrent_inner(
    source: String,
    output_folder: PathBuf,
    dht_enabled: bool,
    trackers_enabled: bool,
    task: Arc<DownloadTask>,
) -> Result<String, CoreError> {
    if source.trim().is_empty() {
        return Err(CoreError::InvalidUrl(
            "Torrent source cannot be empty".into(),
        ));
    }
    tokio::fs::create_dir_all(&output_folder)
        .await
        .map_err(|error| CoreError::File(error.to_string()))?;
    let session = Session::new_with_opts(
        output_folder.clone(),
        SessionOptions {
            dht: dht_enabled.then(Default::default),
            disable_trackers: !trackers_enabled,
            fastresume: true,
            persistence: Some(SessionPersistenceConfig::Json {
                folder: Some(output_folder.join(".lumisera-session")),
            }),
            ..SessionOptions::default()
        },
    )
    .await
    .map_err(|error| CoreError::Download(error.to_string()))?;
    let add = if source.starts_with("magnet:?")
        || source.starts_with("http://")
        || source.starts_with("https://")
    {
        AddTorrent::from_url(source.as_str())
    } else {
        AddTorrent::from_local_filename(source.as_str())
            .map_err(|error| CoreError::InvalidUrl(error.to_string()))?
    };
    let options = AddTorrentOptions {
        overwrite: true,
        output_folder: Some(output_folder.to_string_lossy().into_owned()),
        ..AddTorrentOptions::default()
    };
    let response = tokio::select! {
        _ = task.cancellation.cancelled() => {
            session.stop().await;
            return Err(CoreError::Cancelled);
        }
        response = session.add_torrent(add, Some(options)) => {
            response.map_err(|error| CoreError::Download(error.to_string()))?
        }
    };
    let handle = response
        .into_handle()
        .ok_or_else(|| CoreError::Download("Torrent metadata was not available".into()))?;
    let completion = handle.wait_until_completed();
    tokio::pin!(completion);
    let mut paused = false;
    loop {
        if task.cancellation.is_cancelled() {
            let _ = session
                .delete(librqbit::api::TorrentIdOrHash::Id(handle.id()), true)
                .await;
            session.stop().await;
            return Err(CoreError::Cancelled);
        }
        if task.is_paused() && !paused {
            session
                .pause(&handle)
                .await
                .map_err(|error| CoreError::Download(error.to_string()))?;
            paused = true;
        } else if !task.is_paused() && paused {
            session
                .unpause(&handle)
                .await
                .map_err(|error| CoreError::Download(error.to_string()))?;
            paused = false;
        }

        let stats = handle.stats();
        let (download_speed, upload_speed, peers) = stats.live.as_ref().map_or((0, 0, 0), |live| {
            (
                live.download_speed.as_bytes(),
                live.upload_speed.as_bytes(),
                live.snapshot.peer_stats.live,
            )
        });
        task.update_transfer_stats(
            if stats.total_bytes == 0 {
                0.0
            } else {
                stats.progress_bytes as f64 * 100.0 / stats.total_bytes as f64
            },
            download_speed,
            upload_speed,
            peers,
            stats.progress_bytes,
            (stats.total_bytes > 0).then_some(stats.total_bytes),
        );
        tokio::select! {
            result = &mut completion => {
                result.map_err(|error| CoreError::Download(error.to_string()))?;
                break;
            }
            _ = tokio::time::sleep(Duration::from_millis(250)) => {}
            _ = task.cancellation.cancelled() => {}
        }
    }
    let output_path = handle.output_folder().to_path_buf();
    session.stop().await;
    Ok(output_path.to_string_lossy().into_owned())
}

async fn download(
    url: String,
    destination: String,
    options: HttpDownloadOptions,
    task: Arc<DownloadTask>,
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
    let origin = options.referer.as_deref().and_then(|r| Url::parse(r).ok()).map(|u| u.origin().ascii_serialization());
    let client = client(options.user_agent.as_deref(), options.referer.as_deref(), origin.as_deref())?;
    let cookie = cookie_header(options.cookie.as_deref())?;
    let speed_limiter = SpeedLimiter::new(options.speed_limit_kbps);
    if options.threads > 1 {
        if let Some((size, last_modified)) =
            probe_range_support(&client, &parsed, cookie.as_ref(), &task).await?
        {
            if size > 1 {
                return download_ranges(
                    client,
                    parsed,
                    target,
                    size,
                    options.threads.clamp(1, 64),
                    RangeTransferOptions {
                        speed_limiter,
                        cookie,
                        task,
                        auto_speed_up: options.auto_speed_up,
                        minimum_steal_size: options.minimum_steal_size,
                        preserve_modification_time: options.preserve_modification_time,
                        last_modified,
                    },
                )
                .await;
            }
        }
        let _ = tokio::fs::remove_file(checkpoint_path(&target)).await;
    }

    for attempt in 0..5_u32 {
        task.wait_until_running().await?;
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
        )
        .header(header::ACCEPT_ENCODING, "identity");
        if offset > 0 {
            request = request.header(header::RANGE, format!("bytes={offset}-"));
        }
        let response = match tokio::select! {
            _ = task.cancellation.cancelled() => return Err(CoreError::Cancelled),
            response = request.send() => response,
        } {
            Ok(response) => response,
            Err(_error) if attempt < 4 => {
                drop(file);
                cancellable_retry_delay(attempt, &task).await?;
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
        let last_modified = response_last_modified(response.headers());
        let expected = response.content_length().map(|length| length + offset);
        file.seek(std::io::SeekFrom::Start(offset))
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
        let mut received = offset;
        let mut body = response.bytes_stream();
        let mut stream_error = None;
        let mut sampler = SpeedSampler::new();
        let mut sample_interval = tokio::time::interval(Duration::from_millis(300));
        sample_interval.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Skip);
        sample_interval.tick().await;
        loop {
            let item = tokio::select! {
                item = next_stream_item(&mut body, &task) => item?,
                _ = sample_interval.tick() => {
                    let speed = sampler.sample(received - offset, Instant::now());
                    let percent = expected
                        .filter(|total| *total > 0)
                        .map_or(0.0, |total| received as f64 * 100.0 / total as f64);
                    task.update_transfer_stats(
                        percent,
                        speed,
                        0,
                        0,
                        received,
                        expected.filter(|total| *total > 0),
                    );
                    continue;
                }
            };
            let Some(item) = item else { break };
            match item {
                Ok(bytes) => {
                    if let Some(limiter) = &speed_limiter {
                        limiter.acquire(bytes.len() as u64).await;
                    }
                    if let Err(error) = file.write_all(&bytes).await {
                        return Err(CoreError::File(error.to_string()));
                    }
                    received += bytes.len() as u64;
                    let speed = sampler.sample(received - offset, Instant::now());
                    let percent = expected
                        .filter(|total| *total > 0)
                        .map_or(0.0, |total| received as f64 * 100.0 / total as f64);
                    task.update_transfer_stats(
                        percent,
                        speed,
                        0,
                        0,
                        received,
                        expected.filter(|total| *total > 0),
                    );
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
                cancellable_retry_delay(attempt, &task).await?;
                continue;
            }
            return Err(CoreError::Download(error));
        }
        if expected.is_some_and(|size| received < size) {
            if attempt < 4 {
                drop(file);
                cancellable_retry_delay(attempt, &task).await?;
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
        if options.preserve_modification_time {
            set_file_modification_time(&target, last_modified)?;
        }
        return Ok(target.to_string_lossy().into_owned());
    }
    Err(CoreError::Download("Retry limit reached".into()))
}

#[uniffi::export]
pub fn download_hls(
    task_id: String,
    playlist_url: String,
    destination: String,
    threads: u32,
    user_agent: Option<String>,
    referer: Option<String>,
    cookie: Option<String>,
) -> Result<String, CoreError> {
    let runtime = runtime()?;
    let task = register_task(&task_id)?;
    let cleanup_destination = destination.clone();
    let result = runtime.block_on(download_playlist(
        playlist_url,
        destination,
        threads,
        user_agent,
        referer,
        cookie,
        task.clone(),
    ));
    unregister_task(&task_id, &task);
    if matches!(&result, Err(CoreError::Cancelled)) {
        cleanup_cancelled_download(runtime, &cleanup_destination)?;
    }
    result
}

async fn probe_range_support(
    client: &Client,
    url: &Url,
    cookie: Option<&header::HeaderValue>,
    task: &DownloadTask,
) -> Result<Option<(u64, Option<SystemTime>)>, CoreError> {
    task.wait_until_running().await?;
    let response = tokio::select! {
        _ = task.cancellation.cancelled() => return Err(CoreError::Cancelled),
        response = attach_same_origin_cookie(client.get(url.clone()), url, url, cookie)
            .header(header::RANGE, "bytes=0-0")
            .header(header::ACCEPT_ENCODING, "identity")
            .send() => response.map_err(|error| CoreError::Download(error.to_string()))?,
    };
    if response.status() != StatusCode::PARTIAL_CONTENT {
        return Ok(None);
    }
    let Some((start, end, total)) = parse_content_range(response.headers()) else {
        return Ok(None);
    };
    if start == 0 && end == 0 && total > 0 {
        let last_modified = response_last_modified(response.headers());
        Ok(Some((total, last_modified)))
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
    controls: RangeTransferOptions,
) -> Result<String, CoreError> {
    let RangeTransferOptions {
        speed_limiter,
        cookie,
        task,
        auto_speed_up,
        minimum_steal_size,
        preserve_modification_time,
        last_modified,
    } = controls;
    let part = part_path(&target);
    let checkpoint_file = checkpoint_path(&target);
    if let Some(parent) = target.parent() {
        tokio::fs::create_dir_all(parent)
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
    }
    let checkpoint = read_checkpoint(&checkpoint_file, url.as_str(), total_size).await?;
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
    }
    let pending = checkpoint
        .ranges
        .iter()
        .enumerate()
        .filter_map(|(index, range)| (range.offset < range.end - range.start + 1).then_some(index))
        .collect();
    let target_chunk_size = total_size.div_ceil(u64::from(threads.clamp(1, 64)) * 8);
    let scheduler = Arc::new(Mutex::new(RangeScheduler {
        checkpoint,
        pending,
        active: HashMap::new(),
        target_chunk_size: target_chunk_size.max(256 * 1024),
        minimum_steal_size,
        max_workers: threads.clamp(1, 64) as usize,
        active_worker_limit: if auto_speed_up {
            1
        } else {
            threads.clamp(1, 64) as usize
        },
        auto_speed_up,
        finished: false,
        last_modified,
        checkpoint_file: checkpoint_file.clone(),
        next_lease_id: 0,
        notify: Arc::new(Notify::new()),
    }));
    let speed_sampler = Arc::new(std::sync::Mutex::new(SpeedSampler::new()));
    let network_received_bytes = Arc::new(AtomicU64::new(0));
    let worker_count = threads.clamp(1, 64) as usize;
    stream::iter(0..worker_count)
        .map(Ok::<_, CoreError>)
        .try_for_each_concurrent(worker_count, |worker_index| {
            let client = client.clone();
            let url = url.clone();
            let part = part.clone();
            let speed_limiter = speed_limiter.clone();
            let cookie = cookie.clone();
            let task = task.clone();
            let scheduler = scheduler.clone();
            let speed_sampler = speed_sampler.clone();
            let network_received_bytes = network_received_bytes.clone();
            async move {
                loop {
                    if !wait_for_worker(&scheduler, worker_index).await {
                        break;
                    }
                    task.wait_until_running().await?;
                    let (claim, notify) = {
                        let mut state = scheduler.lock().await;
                        let claim = state.claim().await?;
                        (claim, state.notify.clone())
                    };
                    match claim {
                        RangeClaim::Done => {
                            scheduler.lock().await.finished = true;
                            notify.notify_waiters();
                            break;
                        }
                        RangeClaim::Wait => {
                            let mut paused = task.paused.subscribe();
                            tokio::select! {
                                _ = task.cancellation.cancelled() => return Err(CoreError::Cancelled),
                                _ = notify.notified() => {}
                                _ = paused.changed() => {}
                            }
                        }
                        RangeClaim::Work {
                            range_index,
                            start,
                            end,
                            lease_id,
                            cancellation,
                        } => {
                            let completed = download_range(
                                RangeTransfer {
                                    client: &client,
                                    url: &url,
                                    part: &part,
                                    total_size,
                                    speed_limiter: speed_limiter.clone(),
                                    cookie: cookie.clone(),
                                    task: task.clone(),
                                    range_index,
                                    lease_id,
                                    cancellation,
                                    scheduler: scheduler.clone(),
                                    speed_sampler: speed_sampler.clone(),
                                    network_received_bytes: network_received_bytes.clone(),
                                },
                                start,
                                end,
                            )
                            .await?;
                            if completed {
                                let mut state = scheduler.lock().await;
                                state.complete(range_index, lease_id);
                            }
                        }
                    }
                }
                Ok(())
            }
        })
        .await?;

    tokio::fs::rename(&part, &target)
        .await
        .map_err(|error| CoreError::File(error.to_string()))?;
    let _ = tokio::fs::remove_file(checkpoint_file).await;
    if preserve_modification_time {
        set_file_modification_time(&target, scheduler.lock().await.last_modified)?;
    }
    Ok(target.to_string_lossy().into_owned())
}

async fn wait_for_worker(scheduler: &Arc<Mutex<RangeScheduler>>, worker_index: usize) -> bool {
    loop {
        let notify = scheduler.lock().await.notify.clone();
        let notified = notify.notified();
        tokio::pin!(notified);
        notified.as_mut().enable();
        let state = scheduler.lock().await;
        if state.finished {
            return false;
        }
        if state.active_worker_limit > worker_index {
            return true;
        }
        drop(state);
        notified.await;
    }
}

async fn read_checkpoint(
    path: &Path,
    url: &str,
    total_size: u64,
) -> Result<RangeCheckpoint, CoreError> {
    let existing = match tokio::fs::read(path).await {
        Ok(bytes) => serde_json::from_slice::<RangeCheckpoint>(&bytes).ok(),
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => None,
        Err(error) => return Err(CoreError::File(error.to_string())),
    };
    if let Some(mut checkpoint) =
        existing.filter(|checkpoint| checkpoint.url == url && checkpoint.total_size == total_size)
    {
        if checkpoint.ranges.is_empty()
            && checkpoint.chunk_size > 0
            && !checkpoint.range_offsets.is_empty()
        {
            let chunk_size = checkpoint.chunk_size;
            checkpoint.ranges = checkpoint
                .range_offsets
                .iter()
                .enumerate()
                .filter_map(|(index, &offset)| {
                    let start = (index as u64).checked_mul(chunk_size)?;
                    if start >= total_size {
                        return None;
                    }
                    let end = start.saturating_add(chunk_size - 1).min(total_size - 1);
                    Some(CheckpointRange {
                        start,
                        end,
                        offset: offset.min(end - start + 1),
                    })
                })
                .collect();
            checkpoint.range_offsets.clear();
        }
        if checkpoint_ranges_are_valid(&checkpoint.ranges, total_size) {
            return Ok(checkpoint);
        }
    }
    match tokio::fs::remove_file(path).await {
        Ok(()) => {}
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => {}
        Err(error) => return Err(CoreError::File(error.to_string())),
    }
    Ok(RangeCheckpoint {
        url: url.to_string(),
        total_size,
        chunk_size: 0,
        range_offsets: Vec::new(),
        ranges: vec![CheckpointRange {
            start: 0,
            end: total_size - 1,
            offset: 0,
        }],
    })
}

fn checkpoint_ranges_are_valid(ranges: &[CheckpointRange], total_size: u64) -> bool {
    let mut sorted = ranges.to_vec();
    sorted.sort_by_key(|range| range.start);
    let mut expected_start = 0;
    for range in sorted {
        let length = range
            .end
            .checked_sub(range.start)
            .and_then(|n| n.checked_add(1));
        if range.start != expected_start || length.is_none_or(|length| range.offset > length) {
            return false;
        }
        let Some(next_start) = range.end.checked_add(1) else {
            return range.end == total_size - 1;
        };
        expected_start = next_start;
    }
    expected_start == total_size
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
    task: Arc<DownloadTask>,
    range_index: usize,
    lease_id: u64,
    cancellation: CancellationToken,
    scheduler: Arc<Mutex<RangeScheduler>>,
    speed_sampler: Arc<std::sync::Mutex<SpeedSampler>>,
    network_received_bytes: Arc<AtomicU64>,
}

async fn download_range(
    transfer: RangeTransfer<'_>,
    start: u64,
    end: u64,
) -> Result<bool, CoreError> {
    let RangeTransfer {
        client,
        url,
        part,
        total_size,
        speed_limiter,
        cookie,
        task,
        range_index,
        lease_id,
        cancellation,
        scheduler,
        speed_sampler,
        network_received_bytes,
    } = transfer;
    for attempt in 0..5_u32 {
        task.wait_until_running().await?;
        if cancellation.is_cancelled() {
            return Ok(false);
        }
        let completed_bytes = scheduler.lock().await.checkpoint.ranges[range_index].offset;
        let range_length = end - start + 1;
        if completed_bytes >= range_length {
            return Ok(true);
        }
        let current_start = start + completed_bytes;
        let request_started = Instant::now();
        let response = match tokio::select! {
            _ = task.cancellation.cancelled() => return Err(CoreError::Cancelled),
            _ = cancellation.cancelled() => return Ok(false),
            response = attach_same_origin_cookie(client.get(url.clone()), url, url, cookie.as_ref())
                .header(header::RANGE, format!("bytes={current_start}-{end}"))
                .header(header::ACCEPT_ENCODING, "identity")
                .send() => response,
        } {
            Ok(response) => response,
            Err(_) if attempt < 4 => {
                tokio::select! {
                    _ = cancellation.cancelled() => return Ok(false),
                    result = cancellable_retry_delay(attempt, &task) => result?,
                }
                continue;
            }
            Err(error) => return Err(CoreError::Download(error.to_string())),
        };
        let mut increased_worker_limit = false;
        {
            let mut state = scheduler.lock().await;
            if state.last_modified.is_none() {
                state.last_modified = response_last_modified(response.headers());
            }
            if state.auto_speed_up
                && request_started.elapsed() <= Duration::from_millis(500)
                && state.active_worker_limit < state.max_workers
            {
                state.active_worker_limit += 1;
                increased_worker_limit = true;
            }
        }
        if increased_worker_limit {
            scheduler.lock().await.notify.notify_waiters();
        }
        if response.status() != StatusCode::PARTIAL_CONTENT
            || parse_content_range(response.headers()) != Some((current_start, end, total_size))
        {
            return Err(CoreError::Download(format!(
                "Server returned an invalid byte range for {current_start}-{end}"
            )));
        }

        let mut file = tokio::fs::OpenOptions::new()
            .write(true)
            .open(part)
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
        file.seek(std::io::SeekFrom::Start(current_start))
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
        let expected = range_length;
        let mut written = completed_bytes;
        let mut body = response.bytes_stream();
        let mut stream_error = None;
        loop {
            let item = match next_range_stream_item(&mut body, &task, &cancellation).await? {
                RangeStreamEvent::Stolen => return Ok(false),
                RangeStreamEvent::Item(Some(item)) => item,
                RangeStreamEvent::Item(None) => break,
            };
            match item {
                Ok(bytes) => {
                    if written + bytes.len() as u64 > expected {
                        return Err(CoreError::Download(
                            "Server exceeded requested byte range".into(),
                        ));
                    }
                    if let Some(limiter) = &speed_limiter {
                        tokio::select! {
                            _ = task.cancellation.cancelled() => return Err(CoreError::Cancelled),
                            _ = cancellation.cancelled() => return Ok(false),
                            _ = limiter.acquire(bytes.len() as u64) => {}
                        }
                    }
                    let mut scheduler_state = scheduler.lock().await;
                    if !scheduler_state
                        .active
                        .get(&range_index)
                        .is_some_and(|active| active.lease_id == lease_id)
                    {
                        return Ok(false);
                    }
                    let active_end = scheduler_state.checkpoint.ranges[range_index].end;
                    if written + bytes.len() as u64 > active_end - start + 1 {
                        return Ok(false);
                    }
                    file.write_all(&bytes)
                        .await
                        .map_err(|error| CoreError::File(error.to_string()))?;
                    written += bytes.len() as u64;
                    let network_received = network_received_bytes
                        .fetch_add(bytes.len() as u64, Ordering::Relaxed)
                        + bytes.len() as u64;
                    let speed = speed_sampler
                        .lock()
                        .unwrap_or_else(std::sync::PoisonError::into_inner)
                        .sample(network_received, Instant::now());
                    file.sync_data()
                        .await
                        .map_err(|error| CoreError::File(error.to_string()))?;
                    if !scheduler_state
                        .record_progress(range_index, lease_id, written)
                        .await?
                    {
                        return Ok(false);
                    }
                    let downloaded = scheduler_state
                        .checkpoint
                        .ranges
                        .iter()
                        .map(|range| range.offset)
                        .sum::<u64>();
                    task.update_transfer_stats(
                        downloaded as f64 * 100.0 / total_size as f64,
                        speed,
                        0,
                        0,
                        downloaded,
                        Some(total_size),
                    );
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
            return Ok(true);
        }
        if attempt == 4 {
            return Err(CoreError::Download(stream_error.unwrap_or_else(|| {
                format!("Incomplete byte range {start}-{end}: wrote {written} of {range_length}")
            })));
        }
        tokio::select! {
            _ = cancellation.cancelled() => return Ok(false),
            result = cancellable_retry_delay(attempt, &task) => result?,
        }
    }
    Err(CoreError::Download("Range retry limit reached".into()))
}

fn set_file_modification_time(
    path: &Path,
    modification_time: Option<SystemTime>,
) -> Result<(), CoreError> {
    let Some(modification_time) = modification_time else {
        return Ok(());
    };
    std::fs::File::options()
        .write(true)
        .open(path)
        .and_then(|file| file.set_times(std::fs::FileTimes::new().set_modified(modification_time)))
        .map_err(|error| CoreError::File(error.to_string()))
}

fn response_last_modified(headers: &header::HeaderMap) -> Option<SystemTime> {
    headers
        .get(header::LAST_MODIFIED)
        .and_then(|value| value.to_str().ok())
        .and_then(|value| httpdate::parse_http_date(value).ok())
}

#[uniffi::export]
pub fn list_hls_variants(
    playlist_url: String,
    user_agent: Option<String>,
    referer: Option<String>,
    cookie: Option<String>,
) -> Result<Vec<HlsVariant>, CoreError> {
    runtime()?.block_on(async {
        let playlist =
            Url::parse(&playlist_url).map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
        if !matches!(playlist.scheme(), "http" | "https") {
            return Err(CoreError::InvalidUrl(
                "Only HTTP and HTTPS playlists are supported".into(),
            ));
        }
        let origin = referer.as_deref().and_then(|r| Url::parse(r).ok()).map(|u| u.origin().ascii_serialization());
        let http = client(user_agent.as_deref(), referer.as_deref(), origin.as_deref())?;
        let cookie = cookie_header(cookie.as_deref())?;
        let response = attach_same_origin_cookie(
            http.get(playlist.clone()),
            &playlist,
            &playlist,
            cookie.as_ref(),
        )
        .send()
        .await
        .map_err(|error| CoreError::Download(error.to_string()))?
        .error_for_status()
        .map_err(|error| CoreError::Download(error.to_string()))?;
        let final_url = response.url().clone();
        let text = response
            .text()
            .await
            .map_err(|error| CoreError::Download(error.to_string()))?;
        Ok(parse_hls_master(&final_url, &text)?.unwrap_or_else(|| {
            vec![HlsVariant {
                label: "Default quality".into(),
                bandwidth: 0,
                playlist_url: final_url.to_string(),
            }]
        }))
    })
}

#[uniffi::export]
pub fn list_dash_variants(
    manifest_url: String,
    user_agent: Option<String>,
    referer: Option<String>,
    cookie: Option<String>,
) -> Result<Vec<DashVariant>, CoreError> {
    runtime()?.block_on(async {
        let (_, text) = fetch_dash_manifest(
            &manifest_url,
            user_agent.as_deref(),
            referer.as_deref(),
            cookie.as_deref(),
        )
        .await?;
        Ok(parse_dash_manifest(&manifest_url, &text)?
            .into_iter()
            .map(|representation| representation.variant)
            .collect())
    })
}

#[uniffi::export]
pub fn search_archive_torrents(
    query: String,
    max_results: u32,
) -> Result<Vec<TorrentSearchResult>, CoreError> {
    runtime()?.block_on(async {
        let query = query.trim();
        if query.is_empty() {
            return Err(CoreError::Download("Search query cannot be empty".into()));
        }
        let http = provider_client()?;
        let mut endpoint = Url::parse("https://archive.org/advancedsearch.php")
            .map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
        endpoint
            .query_pairs_mut()
            .append_pair("q", &format!("({query}) AND mediatype:movies"))
            .append_pair("fl[]", "identifier")
            .append_pair("fl[]", "title")
            .append_pair("rows", &max_results.clamp(1, 10).to_string())
            .append_pair("output", "json");
        let response: serde_json::Value = http
            .get(endpoint)
            .send()
            .await
            .map_err(|error| CoreError::Download(error.to_string()))?
            .error_for_status()
            .map_err(|error| CoreError::Download(error.to_string()))?
            .json()
            .await
            .map_err(|error| CoreError::Download(error.to_string()))?;
        let docs = response
            .pointer("/response/docs")
            .and_then(serde_json::Value::as_array)
            .ok_or_else(|| {
                CoreError::Download("Internet Archive returned invalid search data".into())
            })?;
        let mut results = Vec::new();
        for doc in docs {
            let Some(identifier) = doc.get("identifier").and_then(serde_json::Value::as_str) else {
                continue;
            };
            let mut metadata_url = Url::parse("https://archive.org/metadata/")
                .map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
            metadata_url
                .path_segments_mut()
                .map_err(|_| CoreError::InvalidUrl("Invalid Internet Archive metadata URL".into()))?
                .push(identifier);
            let metadata: serde_json::Value = http
                .get(metadata_url)
                .send()
                .await
                .map_err(|error| CoreError::Download(error.to_string()))?
                .error_for_status()
                .map_err(|error| CoreError::Download(error.to_string()))?
                .json()
                .await
                .map_err(|error| CoreError::Download(error.to_string()))?;
            let Some(files) = metadata.get("files").and_then(serde_json::Value::as_array) else {
                continue;
            };
            let Some(torrent) = files.iter().find(|file| {
                file.get("name")
                    .and_then(serde_json::Value::as_str)
                    .is_some_and(|name| name.ends_with(".torrent"))
            }) else {
                continue;
            };
            let Some(torrent_name) = torrent.get("name").and_then(serde_json::Value::as_str) else {
                continue;
            };
            let mut torrent_url = Url::parse("https://archive.org/download/")
                .map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
            torrent_url
                .path_segments_mut()
                .map_err(|_| CoreError::InvalidUrl("Invalid Internet Archive torrent URL".into()))?
                .push(identifier)
                .push(torrent_name);
            let bytes = http
                .get(torrent_url.clone())
                .send()
                .await
                .map_err(|error| CoreError::Download(error.to_string()))?
                .error_for_status()
                .map_err(|error| CoreError::Download(error.to_string()))?
                .bytes()
                .await
                .map_err(|error| CoreError::Download(error.to_string()))?;
            let Ok(torrent_meta) = librqbit::torrent_from_bytes(&bytes) else {
                continue;
            };
            let trackers = torrent_meta
                .iter_announce()
                .filter_map(|value| std::str::from_utf8(value.as_ref()).ok().map(str::to_owned))
                .collect();
            let magnet_uri =
                librqbit::Magnet::from_id20(torrent_meta.info_hash, trackers, None).to_string();
            let size_bytes = files
                .iter()
                .filter(|file| {
                    !file
                        .get("name")
                        .and_then(serde_json::Value::as_str)
                        .is_some_and(|name| name.ends_with(".torrent"))
                })
                .filter_map(|file| {
                    file.get("size").and_then(|size| {
                        size.as_str()
                            .and_then(|text| text.parse::<u64>().ok())
                            .or_else(|| size.as_u64())
                    })
                })
                .try_fold(0_u64, u64::checked_add);
            let title = doc
                .get("title")
                .and_then(serde_json::Value::as_str)
                .unwrap_or(identifier)
                .to_owned();
            results.push(TorrentSearchResult {
                title,
                magnet_uri,
                torrent_url: torrent_url.to_string(),
                size_bytes,
                seeders: None,
                leechers: None,
            });
        }
        Ok(results)
    })
}

#[uniffi::export]
pub fn search_subtitles(
    query: String,
    api_key: String,
) -> Result<Vec<SubtitleSearchResult>, CoreError> {
    runtime()?.block_on(async {
        let query = query.trim();
        let api_key = api_key.trim();
        if query.is_empty() || api_key.is_empty() {
            return Err(CoreError::Download(
                "A subtitle search query and OpenSubtitles API key are required".into(),
            ));
        }
        let http = provider_client()?;
        let mut endpoint = Url::parse("https://api.opensubtitles.com/api/v1/subtitles")
            .map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
        endpoint.query_pairs_mut().append_pair("query", query);
        let response: serde_json::Value = http
            .get(endpoint)
            .header("Api-Key", api_key)
            .header(header::ACCEPT, "application/json")
            .send()
            .await
            .map_err(|error| CoreError::Download(error.to_string()))?
            .error_for_status()
            .map_err(|error| CoreError::Download(error.to_string()))?
            .json()
            .await
            .map_err(|error| CoreError::Download(error.to_string()))?;
        let entries = response
            .get("data")
            .and_then(serde_json::Value::as_array)
            .ok_or_else(|| {
                CoreError::Download("OpenSubtitles returned invalid search data".into())
            })?;
        let mut results = Vec::new();
        for entry in entries.iter().take(10) {
            let attributes = entry.get("attributes").unwrap_or(&serde_json::Value::Null);
            let Some(file_id) = attributes
                .pointer("/files/0/file_id")
                .and_then(serde_json::Value::as_u64)
            else {
                continue;
            };
            let download: serde_json::Value = http
                .post("https://api.opensubtitles.com/api/v1/download")
                .header("Api-Key", api_key)
                .header(header::CONTENT_TYPE, "application/json")
                .json(&serde_json::json!({ "file_id": file_id }))
                .send()
                .await
                .map_err(|error| CoreError::Download(error.to_string()))?
                .error_for_status()
                .map_err(|error| CoreError::Download(error.to_string()))?
                .json()
                .await
                .map_err(|error| CoreError::Download(error.to_string()))?;
            let Some(download_url) = download.get("link").and_then(serde_json::Value::as_str)
            else {
                continue;
            };
            let parsed = Url::parse(download_url)
                .map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
            if parsed.scheme() != "https" {
                continue;
            }
            let files = attributes.pointer("/files/0");
            let feature = attributes.get("feature_details");
            results.push(SubtitleSearchResult {
                title: feature
                    .and_then(|value| value.get("title"))
                    .and_then(serde_json::Value::as_str)
                    .unwrap_or(query)
                    .to_owned(),
                language: attributes
                    .get("language")
                    .and_then(serde_json::Value::as_str)
                    .unwrap_or("unknown")
                    .to_owned(),
                release: attributes
                    .get("release")
                    .and_then(serde_json::Value::as_str)
                    .unwrap_or_default()
                    .to_owned(),
                file_name: files
                    .and_then(|value| value.get("file_name"))
                    .and_then(serde_json::Value::as_str)
                    .unwrap_or("subtitle.srt")
                    .to_owned(),
                download_url: parsed.to_string(),
            });
        }
        Ok(results)
    })
}

fn provider_client() -> Result<Client, CoreError> {
    tuned_client_builder()
        .connect_timeout(Duration::from_secs(15))
        .timeout(Duration::from_secs(45))
        .user_agent("Lumisera Downloader v1.0")
        .default_headers(standard_headers())
        .build()
        .map_err(|error| CoreError::Download(error.to_string()))
}

#[allow(clippy::too_many_arguments)]
#[uniffi::export]
pub fn download_dash(
    task_id: String,
    manifest_url: String,
    destination: String,
    representation_id: String,
    threads: u32,
    user_agent: Option<String>,
    referer: Option<String>,
    cookie: Option<String>,
) -> Result<String, CoreError> {
    let runtime = runtime()?;
    let task = register_task(&task_id)?;
    let cleanup_destination = destination.clone();
    let result = runtime.block_on(download_dash_inner(
        manifest_url,
        destination,
        DashDownloadOptions {
            representation_id,
            user_agent,
            referer,
            cookie,
            threads,
        },
        task.clone(),
    ));
    unregister_task(&task_id, &task);
    if matches!(&result, Err(CoreError::Cancelled)) {
        cleanup_cancelled_download(runtime, &cleanup_destination)?;
    }
    result
}

async fn download_playlist(
    playlist_url: String,
    destination: String,
    threads: u32,
    user_agent: Option<String>,
    referer: Option<String>,
    cookie: Option<String>,
    task: Arc<DownloadTask>,
) -> Result<String, CoreError> {
    let playlist =
        Url::parse(&playlist_url).map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
    if !matches!(playlist.scheme(), "http" | "https") {
        return Err(CoreError::InvalidUrl(
            "Only HTTP and HTTPS playlists are supported".into(),
        ));
    }
    let origin = referer.as_deref().and_then(|r| Url::parse(r).ok()).map(|u| u.origin().ascii_serialization());
    let http = client(user_agent.as_deref(), referer.as_deref(), origin.as_deref())?;
    let cookie = cookie_header(cookie.as_deref())?;
    task.wait_until_running().await?;
    let response = tokio::select! {
        _ = task.cancellation.cancelled() => return Err(CoreError::Cancelled),
        response = attach_same_origin_cookie(
            http.get(playlist.clone()),
            &playlist,
            &playlist,
            cookie.as_ref(),
        ).send() => response.map_err(|error| CoreError::Download(error.to_string()))?,
    };
    let final_url = response.url().clone();
    let text = response
        .error_for_status()
        .map_err(|error| CoreError::Download(error.to_string()))?
        .text()
        .await
        .map_err(|error| CoreError::Download(error.to_string()))?;
    if let Some(variants) = parse_hls_master(&final_url, &text)? {
        let selected = variants
            .into_iter()
            .max_by_key(|variant| variant.bandwidth)
            .ok_or_else(|| CoreError::Download("Master playlist has no variants".into()))?;
        return Box::pin(download_playlist(
            selected.playlist_url,
            destination,
            threads,
            user_agent,
            referer,
            cookie
                .as_ref()
                .and_then(|value| value.to_str().ok())
                .map(str::to_owned),
            task,
        ))
        .await;
    }
    let segments = parse_hls_segments(&final_url, &text)?;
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
            let playlist = final_url.clone();
            let cookie = cookie.clone();
            let task = task.clone();
            async move {
                task.wait_until_running().await?;
                let response = tokio::select! {
                    _ = task.cancellation.cancelled() => return Err(CoreError::Cancelled),
                    response = attach_same_origin_cookie(
                        http.get(segment.clone()),
                        &segment,
                        &playlist,
                        cookie.as_ref(),
                    )
                    .header(header::ACCEPT_ENCODING, "identity")
                    .send() => response.map_err(|error| CoreError::Download(error.to_string()))?,
                };
                let response = response
                .error_for_status()
                .map_err(|error| CoreError::Download(error.to_string()))?
                ;
                tokio::select! {
                    _ = task.cancellation.cancelled() => Err(CoreError::Cancelled),
                    bytes = response.bytes() => bytes.map_err(|error| CoreError::Download(error.to_string())),
                }
            }
        })
        .buffered(threads.clamp(1, 64) as usize);
    while let Some(chunk) = chunks.next().await {
        task.wait_until_running().await?;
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

fn parse_hls_master(playlist: &Url, content: &str) -> Result<Option<Vec<HlsVariant>>, CoreError> {
    let mut is_master = false;
    let mut attributes = None;
    let mut variants = Vec::new();
    for line in content
        .lines()
        .map(str::trim)
        .filter(|line| !line.is_empty())
    {
        if let Some(value) = line.strip_prefix("#EXT-X-STREAM-INF:") {
            is_master = true;
            attributes = Some(parse_hls_attributes(value));
            continue;
        }
        if line.starts_with('#') {
            continue;
        }
        let Some(values) = attributes.take() else {
            continue;
        };
        let url = playlist
            .join(line)
            .map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
        if !matches!(url.scheme(), "http" | "https") {
            return Err(CoreError::InvalidUrl(
                "Master playlist contains a non-HTTP variant".into(),
            ));
        }
        let bandwidth = values
            .get("AVERAGE-BANDWIDTH")
            .or_else(|| values.get("BANDWIDTH"))
            .and_then(|value| value.parse::<u64>().ok())
            .unwrap_or_default();
        let resolution = values.get("RESOLUTION").cloned().unwrap_or_default();
        let label = resolution
            .split_once('x')
            .map(|(_, height)| format!("{height}p"))
            .filter(|value| value != "p")
            .unwrap_or_else(|| {
                if bandwidth > 0 {
                    format!("{} kbps", bandwidth / 1000)
                } else {
                    "Unspecified quality".into()
                }
            });
        variants.push(HlsVariant {
            label,
            bandwidth,
            playlist_url: url.to_string(),
        });
        if variants.len() > 64 {
            return Err(CoreError::Download(
                "Master playlist contains too many variants".into(),
            ));
        }
    }
    if is_master && variants.is_empty() {
        return Err(CoreError::Download(
            "Master playlist has no usable variants".into(),
        ));
    }
    Ok(is_master.then_some(variants))
}

fn parse_hls_attributes(attributes: &str) -> HashMap<String, String> {
    let mut values = HashMap::new();
    let mut quoted = false;
    let mut start = 0;
    for (index, character) in attributes.char_indices() {
        if character == '"' {
            quoted = !quoted;
        } else if character == ',' && !quoted {
            insert_hls_attribute(&mut values, &attributes[start..index]);
            start = index + character.len_utf8();
        }
    }
    insert_hls_attribute(&mut values, &attributes[start..]);
    values
}

fn insert_hls_attribute(values: &mut HashMap<String, String>, attribute: &str) {
    if let Some((key, value)) = attribute.split_once('=') {
        values.insert(
            key.trim().to_ascii_uppercase(),
            value.trim().trim_matches('"').to_owned(),
        );
    }
}

#[derive(Debug)]
struct ParsedDashRepresentation {
    variant: DashVariant,
    segments: Vec<Url>,
}

async fn fetch_dash_manifest(
    manifest_url: &str,
    user_agent: Option<&str>,
    referer: Option<&str>,
    cookie: Option<&str>,
) -> Result<(Url, String), CoreError> {
    let url = Url::parse(manifest_url).map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
    if !matches!(url.scheme(), "http" | "https") {
        return Err(CoreError::InvalidUrl(
            "Only HTTP and HTTPS DASH manifests are supported".into(),
        ));
    }
    let origin = referer.as_deref().and_then(|r| Url::parse(r).ok()).map(|u| u.origin().ascii_serialization());
    let http = client(user_agent, referer, origin.as_deref())?;
    let cookie = cookie_header(cookie)?;
    let response = attach_same_origin_cookie(http.get(url.clone()), &url, &url, cookie.as_ref())
        .send()
        .await
        .map_err(|error| CoreError::Download(error.to_string()))?
        .error_for_status()
        .map_err(|error| CoreError::Download(error.to_string()))?;
    let final_url = response.url().clone();
    let text = response
        .text()
        .await
        .map_err(|error| CoreError::Download(error.to_string()))?;
    Ok((final_url, text))
}

async fn download_dash_inner(
    manifest_url: String,
    destination: String,
    options: DashDownloadOptions,
    task: Arc<DownloadTask>,
) -> Result<String, CoreError> {
    task.wait_until_running().await?;
    let (manifest, text) = tokio::select! {
        _ = task.cancellation.cancelled() => return Err(CoreError::Cancelled),
        result = fetch_dash_manifest(
            &manifest_url,
            options.user_agent.as_deref(),
            options.referer.as_deref(),
            options.cookie.as_deref(),
        ) => result?,
    };
    let mut variants = parse_dash_manifest(manifest.as_str(), &text)?;
    let selected_index = if options.representation_id.is_empty() {
        variants
            .iter()
            .enumerate()
            .max_by_key(|(_, representation)| representation.variant.bandwidth)
            .map(|(index, _)| index)
    } else {
        variants.iter().position(|representation| {
            representation.variant.representation_id == options.representation_id
        })
    }
    .ok_or_else(|| CoreError::Download("Requested DASH quality was not found".into()))?;
    let selected = variants.swap_remove(selected_index);
    let http = client(options.user_agent.as_deref(), options.referer.as_deref(), None)?;
    let cookie = cookie_header(options.cookie.as_deref())?;
    let target = PathBuf::from(destination);
    if let Some(parent) = target.parent() {
        tokio::fs::create_dir_all(parent)
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
    }
    let segment_urls = selected
        .segments
        .iter()
        .map(ToString::to_string)
        .collect::<Vec<_>>();
    let checkpoint = DashCheckpoint {
        manifest_url: manifest.to_string(),
        representation_id: selected.variant.representation_id.clone(),
        segment_urls: segment_urls.clone(),
    };
    let segment_directory = dash_segment_directory(&target);
    let checkpoint_file = dash_checkpoint_path(&target);
    let checkpoint_is_current = tokio::fs::read(&checkpoint_file)
        .await
        .ok()
        .and_then(|bytes| serde_json::from_slice::<DashCheckpoint>(&bytes).ok())
        .is_some_and(|existing| {
            existing.manifest_url == checkpoint.manifest_url
                && existing.representation_id == checkpoint.representation_id
                && existing.segment_urls == checkpoint.segment_urls
        });
    if !checkpoint_is_current {
        match tokio::fs::remove_dir_all(&segment_directory).await {
            Ok(()) => {}
            Err(error) if error.kind() == std::io::ErrorKind::NotFound => {}
            Err(error) => return Err(CoreError::File(error.to_string())),
        }
        let temporary_checkpoint = checkpoint_temp_path(&checkpoint_file);
        tokio::fs::write(
            &temporary_checkpoint,
            serde_json::to_vec(&checkpoint).map_err(|error| CoreError::File(error.to_string()))?,
        )
        .await
        .map_err(|error| CoreError::File(error.to_string()))?;
        tokio::fs::rename(&temporary_checkpoint, &checkpoint_file)
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
    }
    tokio::fs::create_dir_all(&segment_directory)
        .await
        .map_err(|error| CoreError::File(error.to_string()))?;
    let segment_count = selected.segments.len();
    let completed = Arc::new(AtomicUsize::new(0));
    let downloaded_bytes = Arc::new(AtomicU64::new(0));
    let started = Instant::now();
    let concurrency = options.threads.clamp(1, 64) as usize;
    let source_url = manifest.clone();
    let segments: Vec<(usize, PathBuf)> = stream::iter(
        selected
            .segments
            .into_iter()
            .enumerate()
            .map(|(index, segment)| {
                let http = http.clone();
                let cookie = cookie.clone();
                let task = task.clone();
                let segment_directory = segment_directory.clone();
                let completed = completed.clone();
                let downloaded_bytes = downloaded_bytes.clone();
                let source_url = source_url.clone();
                async move {
                    task.wait_until_running().await?;
                    let path = segment_directory.join(format!("segment-{index:08}.data"));
                    if tokio::fs::try_exists(&path)
                        .await
                        .map_err(|error| CoreError::File(error.to_string()))?
                    {
                        completed.fetch_add(1, Ordering::Relaxed);
                        return Ok::<_, CoreError>((index, path));
                    }
                    let response = tokio::select! {
                    _ = task.cancellation.cancelled() => return Err(CoreError::Cancelled),
                    response = attach_same_origin_cookie(
                        http.get(segment.clone()),
                        &segment,
                        &source_url,
                        cookie.as_ref(),
                    )
                    .header(header::ACCEPT_ENCODING, "identity")
                    .send() => response.map_err(|error| CoreError::Download(error.to_string()))?,
                }
                .error_for_status()
                .map_err(|error| CoreError::Download(error.to_string()))?;
                    let temporary = part_path(&path);
                    let mut output = tokio::fs::File::create(&temporary)
                        .await
                        .map_err(|error| CoreError::File(error.to_string()))?;
                    let mut chunks = response.bytes_stream();
                    loop {
                        let Some(chunk) = next_stream_item(&mut chunks, &task).await? else {
                            break;
                        };
                        let chunk =
                            chunk.map_err(|error| CoreError::Download(error.to_string()))?;
                        output
                            .write_all(&chunk)
                            .await
                            .map_err(|error| CoreError::File(error.to_string()))?;
                        downloaded_bytes.fetch_add(chunk.len() as u64, Ordering::Relaxed);
                        let percent =
                            completed.load(Ordering::Relaxed) as f64 * 100.0 / segment_count as f64;
                        let downloaded = downloaded_bytes.load(Ordering::Relaxed);
                        let speed =
                            (downloaded as f64 / started.elapsed().as_secs_f64().max(0.001)) as u64;
                        task.update_transfer_stats(percent, speed, 0, 0, downloaded, None);
                    }
                    output
                        .sync_all()
                        .await
                        .map_err(|error| CoreError::File(error.to_string()))?;
                    drop(output);
                    tokio::fs::rename(&temporary, &path)
                        .await
                        .map_err(|error| CoreError::File(error.to_string()))?;
                    let done = completed.fetch_add(1, Ordering::Relaxed) + 1;
                    let speed = (downloaded_bytes.load(Ordering::Relaxed) as f64
                        / started.elapsed().as_secs_f64().max(0.001))
                        as u64;
                    task.update_transfer_stats(
                        done as f64 * 100.0 / segment_count as f64,
                        speed,
                        0,
                        0,
                        downloaded_bytes.load(Ordering::Relaxed),
                        None,
                    );
                    Ok::<_, CoreError>((index, path))
                }
            }),
    )
    .buffer_unordered(concurrency)
    .try_collect::<Vec<_>>()
    .await?;
    let mut segments = segments;
    segments.sort_by_key(|(index, _)| *index);
    let part = part_path(&target);
    let mut output = tokio::fs::File::create(&part)
        .await
        .map_err(|error| CoreError::File(error.to_string()))?;
    for (index, path) in segments {
        task.wait_until_running().await?;
        let mut input = tokio::fs::File::open(&path)
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
        tokio::io::copy(&mut input, &mut output)
            .await
            .map_err(|error| CoreError::File(error.to_string()))?;
        let _ = tokio::fs::remove_file(path).await;
        task.update_transfer_stats(
            (index + 1) as f64 * 100.0 / segment_count as f64,
            0,
            0,
            0,
            0,
            None,
        );
    }
    output
        .sync_all()
        .await
        .map_err(|error| CoreError::File(error.to_string()))?;
    drop(output);
    tokio::fs::rename(&part, &target)
        .await
        .map_err(|error| CoreError::File(error.to_string()))?;
    tokio::fs::remove_dir_all(&segment_directory)
        .await
        .map_err(|error| CoreError::File(error.to_string()))?;
    match tokio::fs::remove_file(checkpoint_file).await {
        Ok(()) => {}
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => {}
        Err(error) => return Err(CoreError::File(error.to_string())),
    }
    Ok(target.to_string_lossy().into_owned())
}

fn parse_dash_manifest(
    manifest_url: &str,
    content: &str,
) -> Result<Vec<ParsedDashRepresentation>, CoreError> {
    let manifest =
        Url::parse(manifest_url).map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
    let document = Document::parse(content)
        .map_err(|error| CoreError::Download(format!("Invalid DASH manifest: {error}")))?;
    let root = document.root_element();
    if root.tag_name().name() != "MPD" {
        return Err(CoreError::Download(
            "Document is not an MPD manifest".into(),
        ));
    }
    if root.attribute("type").is_some_and(|kind| kind != "static") {
        return Err(CoreError::Download(
            "Dynamic DASH manifests are not supported".into(),
        ));
    }
    if root
        .descendants()
        .any(|node| node.is_element() && node.tag_name().name() == "ContentProtection")
    {
        return Err(CoreError::Download(
            "DRM-protected DASH manifests are not supported".into(),
        ));
    }
    let periods = element_children(root)
        .filter(|node| node.tag_name().name() == "Period")
        .collect::<Vec<_>>();
    if periods.len() != 1 {
        return Err(CoreError::Download(
            "Only single-period DASH manifests are supported".into(),
        ));
    }
    let duration = root
        .attribute("mediaPresentationDuration")
        .and_then(parse_iso8601_duration);
    let root_base = resolve_dash_base(root, &manifest)?;
    let root_template = child_element(root, "SegmentTemplate");
    let period = periods[0];
    let period_base = resolve_dash_base(period, &root_base)?;
    let period_template = child_element(period, "SegmentTemplate").or(root_template);
    let mut representations = Vec::new();
    for adaptation in
        element_children(period).filter(|node| node.tag_name().name() == "AdaptationSet")
    {
        let adaptation_base = resolve_dash_base(adaptation, &period_base)?;
        let adaptation_template = child_element(adaptation, "SegmentTemplate").or(period_template);
        let adaptation_segment_list = child_element(adaptation, "SegmentList")
            .or_else(|| child_element(period, "SegmentList"))
            .or_else(|| child_element(root, "SegmentList"));
        for (index, representation) in element_children(adaptation)
            .filter(|node| node.tag_name().name() == "Representation")
            .enumerate()
        {
            let representation_base = resolve_dash_base(representation, &adaptation_base)?;
            let id = representation
                .attribute("id")
                .map(str::to_owned)
                .unwrap_or_else(|| format!("representation-{index}"));
            let bandwidth = representation
                .attribute("bandwidth")
                .or_else(|| adaptation.attribute("bandwidth"))
                .and_then(|value| value.parse::<u64>().ok())
                .unwrap_or_default();
            let width = representation
                .attribute("width")
                .and_then(|value| value.parse::<u32>().ok());
            let height = representation
                .attribute("height")
                .and_then(|value| value.parse::<u32>().ok());
            let label = height.map_or_else(
                || {
                    if bandwidth == 0 {
                        id.clone()
                    } else {
                        format!("{} kbps", bandwidth / 1000)
                    }
                },
                |height| format!("{height}p"),
            );
            let template = child_element(representation, "SegmentTemplate").or(adaptation_template);
            let segments = if let Some(template) = template {
                build_dash_template_segments(template, &representation_base, &id, duration)?
            } else if let Some(segment_list) =
                child_element(representation, "SegmentList").or(adaptation_segment_list)
            {
                build_dash_segment_list(segment_list, &representation_base)?
            } else {
                return Err(CoreError::Download(
                    "DASH representation has no supported SegmentTemplate or SegmentList".into(),
                ));
            };
            representations.push(ParsedDashRepresentation {
                variant: DashVariant {
                    representation_id: id,
                    label,
                    bandwidth,
                    width,
                    height,
                },
                segments,
            });
        }
    }
    if representations.is_empty() {
        return Err(CoreError::Download(
            "DASH manifest contains no representations".into(),
        ));
    }
    Ok(representations)
}

fn build_dash_segment_list(segment_list: Node<'_, '_>, base: &Url) -> Result<Vec<Url>, CoreError> {
    let mut segments = Vec::new();
    if let Some(initialization) = child_element(segment_list, "Initialization") {
        let source = initialization
            .attribute("sourceURL")
            .ok_or_else(|| CoreError::Download("DASH initialization has no sourceURL".into()))?;
        segments.push(
            base.join(source)
                .map_err(|error| CoreError::InvalidUrl(error.to_string()))?,
        );
    }
    for segment in
        element_children(segment_list).filter(|node| node.tag_name().name() == "SegmentURL")
    {
        let media = segment
            .attribute("media")
            .ok_or_else(|| CoreError::Download("DASH segment has no media URL".into()))?;
        segments.push(
            base.join(media)
                .map_err(|error| CoreError::InvalidUrl(error.to_string()))?,
        );
    }
    if segments.is_empty()
        || segments
            .iter()
            .any(|url| !matches!(url.scheme(), "http" | "https"))
    {
        return Err(CoreError::Download(
            "DASH SegmentList contains no valid HTTP segments".into(),
        ));
    }
    Ok(segments)
}

fn element_children<'a, 'input>(
    node: Node<'a, 'input>,
) -> impl Iterator<Item = Node<'a, 'input>> + 'a {
    node.children().filter(Node::is_element)
}

fn child_element<'a, 'input>(node: Node<'a, 'input>, name: &str) -> Option<Node<'a, 'input>> {
    element_children(node).find(|child| child.tag_name().name() == name)
}

fn resolve_dash_base(node: Node<'_, '_>, parent: &Url) -> Result<Url, CoreError> {
    let Some(base) = child_element(node, "BaseURL") else {
        return Ok(parent.clone());
    };
    let value = base.text().unwrap_or_default().trim();
    if value.is_empty() {
        return Ok(parent.clone());
    }
    let resolved = parent
        .join(value)
        .map_err(|error| CoreError::InvalidUrl(error.to_string()))?;
    if !matches!(resolved.scheme(), "http" | "https") {
        return Err(CoreError::InvalidUrl(
            "DASH manifest contains a non-HTTP BaseURL".into(),
        ));
    }
    Ok(resolved)
}

fn build_dash_template_segments(
    template: Node<'_, '_>,
    base: &Url,
    representation_id: &str,
    presentation_duration: Option<f64>,
) -> Result<Vec<Url>, CoreError> {
    let media = template
        .attribute("media")
        .ok_or_else(|| CoreError::Download("DASH SegmentTemplate has no media attribute".into()))?;
    let start_number = template
        .attribute("startNumber")
        .and_then(|value| value.parse::<u64>().ok())
        .unwrap_or(1);
    let timescale = template
        .attribute("timescale")
        .and_then(|value| value.parse::<u64>().ok())
        .filter(|value| *value > 0)
        .unwrap_or(1);
    let mut times = Vec::new();
    if let Some(timeline) = child_element(template, "SegmentTimeline") {
        let mut current_time = 0_u64;
        for segment in element_children(timeline).filter(|node| node.tag_name().name() == "S") {
            let duration = segment
                .attribute("d")
                .and_then(|value| value.parse::<u64>().ok())
                .filter(|value| *value > 0)
                .ok_or_else(|| CoreError::Download("Invalid DASH segment duration".into()))?;
            if let Some(start) = segment.attribute("t").and_then(|value| value.parse().ok()) {
                current_time = start;
            }
            let repeat = segment
                .attribute("r")
                .and_then(|value| value.parse::<i64>().ok())
                .unwrap_or(0);
            if repeat < 0 {
                return Err(CoreError::Download(
                    "Open-ended DASH timelines are not supported".into(),
                ));
            }
            for _ in 0..=repeat {
                times.push(current_time);
                current_time = current_time.saturating_add(duration);
                if times.len() > 100_000 {
                    return Err(CoreError::Download(
                        "DASH manifest declares too many segments".into(),
                    ));
                }
            }
        }
    } else {
        let duration = template
            .attribute("duration")
            .and_then(|value| value.parse::<u64>().ok())
            .filter(|value| *value > 0)
            .ok_or_else(|| {
                CoreError::Download("DASH template has no duration or timeline".into())
            })?;
        let presentation_duration = presentation_duration.ok_or_else(|| {
            CoreError::Download(
                "DASH template requires mediaPresentationDuration when no timeline is present"
                    .into(),
            )
        })?;
        let count = (presentation_duration * timescale as f64 / duration as f64).ceil() as usize;
        if count == 0 || count > 100_000 {
            return Err(CoreError::Download(
                "DASH template declares an invalid segment count".into(),
            ));
        }
        times.extend((0..count).map(|index| (index as u64).saturating_mul(duration)));
    }

    let mut segments = Vec::with_capacity(times.len() + 1);
    if let Some(initialization) = template.attribute("initialization") {
        let uri = substitute_dash_template(initialization, representation_id, start_number, 0);
        segments.push(
            base.join(&uri)
                .map_err(|error| CoreError::InvalidUrl(error.to_string()))?,
        );
    }
    for (index, time) in times.into_iter().enumerate() {
        let uri = substitute_dash_template(
            media,
            representation_id,
            start_number.saturating_add(index as u64),
            time,
        );
        segments.push(
            base.join(&uri)
                .map_err(|error| CoreError::InvalidUrl(error.to_string()))?,
        );
    }
    if segments.is_empty() {
        return Err(CoreError::Download(
            "DASH template produced no media segments".into(),
        ));
    }
    if segments
        .iter()
        .any(|url| !matches!(url.scheme(), "http" | "https"))
    {
        return Err(CoreError::InvalidUrl(
            "DASH template contains a non-HTTP segment URL".into(),
        ));
    }
    Ok(segments)
}

fn substitute_dash_template(
    template: &str,
    representation_id: &str,
    number: u64,
    time: u64,
) -> String {
    let replaced = template.replace("$RepresentationID$", representation_id);
    replace_dash_numeric(
        &replace_dash_numeric(&replaced, "Number", number),
        "Time",
        time,
    )
}

fn replace_dash_numeric(template: &str, variable: &str, value: u64) -> String {
    let mut output = template.replace(&format!("${variable}$"), &value.to_string());
    let prefix = format!("${variable}%0");
    while let Some(start) = output.find(&prefix) {
        let value_start = start + prefix.len();
        let Some(end_offset) = output[value_start..].find("d$") else {
            break;
        };
        let end = value_start + end_offset;
        let Ok(width) = output[value_start..end].parse::<usize>() else {
            break;
        };
        let replacement = format!("{value:0width$}");
        output.replace_range(start..end + 2, &replacement);
    }
    output
}

fn parse_iso8601_duration(value: &str) -> Option<f64> {
    let mut value = value.strip_prefix("PT")?;
    let mut total = 0.0;
    while !value.is_empty() {
        let unit_index = value.find(['H', 'M', 'S'])?;
        let amount = value[..unit_index].parse::<f64>().ok()?;
        match value.as_bytes()[unit_index] {
            b'H' => total += amount * 3600.0,
            b'M' => total += amount * 60.0,
            b'S' => total += amount,
            _ => return None,
        }
        value = &value[unit_index + 1..];
    }
    (total > 0.0).then_some(total)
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

fn dash_checkpoint_path(target: &Path) -> PathBuf {
    let mut name = target.as_os_str().to_os_string();
    name.push(".lumisera.dash.json");
    PathBuf::from(name)
}

fn dash_segment_directory(target: &Path) -> PathBuf {
    let mut name = target.as_os_str().to_os_string();
    name.push(".lumisera.segments");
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

fn parse_content_range_total(headers: &header::HeaderMap) -> Option<u64> {
    parse_content_range(headers).map(|(_, _, total)| total)
}

async fn retry_delay(attempt: u32) {
    tokio::time::sleep(Duration::from_millis(250 * 2_u64.pow(attempt.min(4)))).await;
}

async fn cancellable_retry_delay(attempt: u32, task: &DownloadTask) -> Result<(), CoreError> {
    tokio::select! {
        _ = task.cancellation.cancelled() => Err(CoreError::Cancelled),
        _ = retry_delay(attempt) => Ok(()),
    }
}

async fn next_stream_item<S>(
    body: &mut S,
    task: &DownloadTask,
) -> Result<Option<S::Item>, CoreError>
where
    S: Stream + Unpin,
{
    let mut paused = task.paused.subscribe();
    loop {
        if *paused.borrow() {
            task.wait_until_running().await?;
        }
        tokio::select! {
            _ = task.cancellation.cancelled() => return Err(CoreError::Cancelled),
            changed = paused.changed() => {
                if changed.is_err() {
                    return Err(CoreError::Download("Task control channel closed".into()));
                }
            }
            item = body.next() => return Ok(item),
        }
    }
}

async fn next_range_stream_item<S>(
    body: &mut S,
    task: &DownloadTask,
    lease_cancellation: &CancellationToken,
) -> Result<RangeStreamEvent<S::Item>, CoreError>
where
    S: Stream + Unpin,
{
    let mut paused = task.paused.subscribe();
    loop {
        if *paused.borrow() {
            tokio::select! {
                _ = lease_cancellation.cancelled() => return Ok(RangeStreamEvent::Stolen),
                result = task.wait_until_running() => result?,
            }
        }
        tokio::select! {
            _ = task.cancellation.cancelled() => return Err(CoreError::Cancelled),
            _ = lease_cancellation.cancelled() => return Ok(RangeStreamEvent::Stolen),
            changed = paused.changed() => {
                if changed.is_err() {
                    return Err(CoreError::Download("Task control channel closed".into()));
                }
            }
            item = body.next() => return Ok(RangeStreamEvent::Item(item)),
        }
    }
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
    fn speed_sampler_tracks_recent_rates_and_decays_when_idle() {
        let start = Instant::now();
        let mut sampler = SpeedSampler::new();
        assert_eq!(
            sampler.sample(1_000, start + Duration::from_millis(500)),
            1_400
        );
        assert_eq!(sampler.sample(2_000, start + Duration::from_secs(1)), 1_820);
        assert_eq!(
            sampler.sample(2_000, start + Duration::from_millis(1_500)),
            546
        );
    }

    #[test]
    fn parses_total_size_from_content_range() {
        let headers = header::HeaderMap::from_iter([(
            header::CONTENT_RANGE,
            "bytes 0-0/68419584".parse().unwrap(),
        )]);
        assert_eq!(parse_content_range_total(&headers), Some(68_419_584));

        let invalid = header::HeaderMap::from_iter([(
            header::CONTENT_RANGE,
            "bytes */68419584".parse().unwrap(),
        )]);
        assert_eq!(parse_content_range_total(&invalid), None);
    }

    #[test]
    fn probes_size_with_range_when_head_omits_content_length() {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let address = listener.local_addr().unwrap();
        let server = thread::spawn(move || {
            for index in 0..2 {
                let (mut socket, _) = listener.accept().unwrap();
                let mut reader = BufReader::new(socket.try_clone().unwrap());
                let mut request = String::new();
                loop {
                    let mut line = String::new();
                    reader.read_line(&mut line).unwrap();
                    if line == "\r\n" || line.is_empty() {
                        break;
                    }
                    request.push_str(&line);
                }
                if index == 0 {
                    assert!(request.starts_with("HEAD /asset.bin "));
                    write!(socket, "HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n").unwrap();
                } else {
                    assert!(request.starts_with("GET /asset.bin "));
                    assert!(request.to_ascii_lowercase().contains("range: bytes=0-0"));
                    write!(
                        socket,
                        "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-0/68419584\r\nContent-Length: 1\r\nAccept-Ranges: bytes\r\nConnection: close\r\n\r\nx"
                    )
                    .unwrap();
                }
            }
        });

        let metadata =
            probe_download_metadata(format!("http://{address}/asset.bin"), None, None, None)
                .unwrap();
        server.join().unwrap();
        assert_eq!(metadata.file_name, "asset.bin");
        assert_eq!(metadata.size_bytes, Some(68_419_584));
        assert!(metadata.supports_resume);
    }

    #[test]
    fn parses_content_disposition_filename_parameters() {
        let mut headers = header::HeaderMap::new();
        headers.insert(
            header::CONTENT_DISPOSITION,
            header::HeaderValue::from_static(
                "attachment; creation-date=now; filename*=UTF-8''my%20file.zip",
            ),
        );
        assert_eq!(
            disposition_filename(&headers).as_deref(),
            Some("my file.zip")
        );

        headers.insert(
            header::CONTENT_DISPOSITION,
            header::HeaderValue::from_static("attachment; filename=plain.txt"),
        );
        assert_eq!(disposition_filename(&headers).as_deref(), Some("plain.txt"));
    }

    #[test]
    fn parses_and_applies_server_last_modified_time() {
        let expected = httpdate::parse_http_date("Wed, 21 Oct 2015 07:28:00 GMT").unwrap();
        let mut headers = header::HeaderMap::new();
        headers.insert(
            header::LAST_MODIFIED,
            header::HeaderValue::from_static("Wed, 21 Oct 2015 07:28:00 GMT"),
        );
        assert_eq!(response_last_modified(&headers), Some(expected));

        let directory = tempfile::tempdir().unwrap();
        let output = directory.path().join("download.bin");
        std::fs::write(&output, b"file").unwrap();
        set_file_modification_time(&output, Some(expected)).unwrap();
        assert_eq!(
            std::fs::metadata(output).unwrap().modified().unwrap(),
            expected
        );
    }

    #[test]
    fn identifies_google_drive_share_link_forms() {
        let file_link = Url::parse("https://drive.google.com/file/d/file-id/view").unwrap();
        let open_link = Url::parse("https://drive.google.com/open?id=another-id").unwrap();
        assert_eq!(google_drive_file_id(&file_link).as_deref(), Some("file-id"));
        assert_eq!(
            google_drive_file_id(&open_link).as_deref(),
            Some("another-id")
        );
        assert!(google_drive_file_id(
            &Url::parse("https://drive.google.com/drive/folders/folder-id").unwrap()
        )
        .is_none());
    }

    #[test]
    fn extracts_mediafire_anchor_attributes_and_html_entities() {
        let html = r#"<a id="downloadButton" href="https://download.mediafire.com/file?x=1&amp;y=2">Download</a>"#;
        let start = html.find("id=\"downloadButton\"").unwrap();
        let anchor =
            &html[html[..start].rfind("<a").unwrap()..=html[start..].find('>').unwrap() + start];
        let href = html_attribute(anchor, "href").unwrap();
        assert_eq!(
            decode_basic_html_entities(&href),
            "https://download.mediafire.com/file?x=1&y=2"
        );
    }

    #[test]
    fn constructs_safe_internet_archive_download_urls() {
        assert_eq!(
            archive_download_url("example-item", "video files/main.mp4").unwrap(),
            "https://archive.org/download/example-item/video%20files/main.mp4"
        );
        assert!(archive_download_url("example-item", "../private.mp4").is_err());
        assert!(archive_download_url("..", "video.mp4").is_err());
    }

    #[test]
    fn validates_resolver_host_suffixes_and_google_download_hosts() {
        assert!(is_site_or_subdomain(
            "download.mediafire.com",
            "mediafire.com"
        ));
        assert!(!is_site_or_subdomain(
            "mediafire.com.evil.test",
            "mediafire.com"
        ));
        assert!(validate_google_drive_download(
            &Url::parse("https://drive.usercontent.google.com/download?id=file").unwrap()
        )
        .is_ok());
        assert!(validate_google_drive_download(
            &Url::parse("https://drive.google.com.evil.test/download").unwrap()
        )
        .is_err());
    }

    #[test]
    fn resolves_relative_hls_segments_in_order() {
        let base = Url::parse("https://media.example/path/list.m3u8").unwrap();
        let text = "#EXTM3U\n#EXTINF:4,\nseg-1.ts\n#EXTINF:4,\nsub/seg-2.ts\n";
        let urls = parse_hls_segments(&base, text).unwrap();
        assert_eq!(urls[0].as_str(), "https://media.example/path/seg-1.ts");
        assert_eq!(urls[1].as_str(), "https://media.example/path/sub/seg-2.ts");
    }

    #[test]
    fn parses_hls_master_variants_and_quality_labels() {
        let base = Url::parse("https://media.example/master.m3u8").unwrap();
        let text = concat!(
            "#EXTM3U\n",
            "#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=854x480\n",
            "low/index.m3u8\n",
            "#EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1920x1080\n",
            "high/index.m3u8\n"
        );
        let variants = parse_hls_master(&base, text).unwrap().unwrap();
        assert_eq!(variants.len(), 2);
        assert_eq!(variants[0].label, "480p");
        assert_eq!(
            variants[0].playlist_url,
            "https://media.example/low/index.m3u8"
        );
        assert_eq!(variants[1].label, "1080p");
        assert_eq!(variants[1].bandwidth, 2_400_000);
    }

    #[test]
    fn expands_dash_segment_templates_and_number_formatting() {
        let content = concat!(
            "<MPD type=\"static\" mediaPresentationDuration=\"PT6S\">",
            "<Period><AdaptationSet mimeType=\"video/mp4\">",
            "<SegmentTemplate timescale=\"1\" initialization=\"init-$RepresentationID$.mp4\" ",
            "media=\"chunk-$Number%03d$-$Time$.m4s\"><SegmentTimeline>",
            "<S t=\"0\" d=\"2\" r=\"2\"/>",
            "</SegmentTimeline></SegmentTemplate>",
            "<Representation id=\"video\" bandwidth=\"2000000\" height=\"720\"/>",
            "</AdaptationSet></Period></MPD>"
        );
        let representations =
            parse_dash_manifest("https://media.example/path/manifest.mpd", content).unwrap();
        assert_eq!(representations.len(), 1);
        assert_eq!(representations[0].variant.label, "720p");
        assert_eq!(
            representations[0]
                .segments
                .iter()
                .map(Url::as_str)
                .collect::<Vec<_>>(),
            [
                "https://media.example/path/init-video.mp4",
                "https://media.example/path/chunk-001-0.m4s",
                "https://media.example/path/chunk-002-2.m4s",
                "https://media.example/path/chunk-003-4.m4s",
            ]
        );
    }

    #[test]
    fn expands_dash_segment_lists_and_rejects_drm_or_dynamic_manifests() {
        let content = concat!(
            "<MPD type=\"static\"><Period><AdaptationSet><SegmentList>",
            "<Initialization sourceURL=\"init.mp4\"/>",
            "<SegmentURL media=\"a.m4s\"/><SegmentURL media=\"b.m4s\"/>",
            "</SegmentList><Representation id=\"audio\"/></AdaptationSet></Period></MPD>"
        );
        let representations =
            parse_dash_manifest("https://media.example/manifest.mpd", content).unwrap();
        assert_eq!(representations[0].segments.len(), 3);
        assert!(
            parse_dash_manifest("https://media.example/live.mpd", "<MPD type=\"dynamic\"/>")
                .is_err()
        );
        assert!(parse_dash_manifest(
            "https://media.example/drm.mpd",
            "<MPD type=\"static\"><ContentProtection/></MPD>"
        )
        .is_err());
    }

    #[test]
    fn downloads_dash_segments_in_order_and_reuses_completed_checkpoint_segments() {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let address = listener.local_addr().unwrap();
        let manifest_url = format!("http://{address}/manifest.mpd");
        let server = thread::spawn(move || {
            for _ in 0..2 {
                let (mut socket, _) = listener.accept().unwrap();
                let mut request = Vec::new();
                let mut reader = BufReader::new(socket.try_clone().unwrap());
                loop {
                    let mut line = String::new();
                    reader.read_line(&mut line).unwrap();
                    request.extend_from_slice(line.as_bytes());
                    if line == "\r\n" || line.is_empty() {
                        break;
                    }
                }
                let path = String::from_utf8_lossy(&request)
                    .lines()
                    .next()
                    .unwrap()
                    .split_whitespace()
                    .nth(1)
                    .unwrap()
                    .to_owned();
                let body = if path == "/manifest.mpd" {
                    concat!(
                        "<MPD type=\"static\" mediaPresentationDuration=\"PT2S\">",
                        "<Period><AdaptationSet><SegmentTemplate duration=\"1\" ",
                        "media=\"s$Number$.m4s\"/><Representation id=\"video\" ",
                        "bandwidth=\"1000000\"/></AdaptationSet></Period></MPD>"
                    )
                    .as_bytes()
                    .to_vec()
                } else {
                    assert_eq!(path, "/s2.m4s");
                    b"second".to_vec()
                };
                write!(
                    socket,
                    "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                    body.len()
                )
                .unwrap();
                socket.write_all(&body).unwrap();
            }
        });

        let directory = tempfile::tempdir().unwrap();
        let target = directory.path().join("stream.mp4");
        let segment_directory = dash_segment_directory(&target);
        std::fs::create_dir_all(&segment_directory).unwrap();
        std::fs::write(segment_directory.join("segment-00000000.data"), b"first").unwrap();
        let checkpoint = DashCheckpoint {
            manifest_url: manifest_url.clone(),
            representation_id: "video".into(),
            segment_urls: vec![
                format!("http://{address}/s1.m4s"),
                format!("http://{address}/s2.m4s"),
            ],
        };
        std::fs::write(
            dash_checkpoint_path(&target),
            serde_json::to_vec(&checkpoint).unwrap(),
        )
        .unwrap();

        runtime()
            .unwrap()
            .block_on(download_dash_inner(
                manifest_url,
                target.to_string_lossy().into_owned(),
                DashDownloadOptions {
                    representation_id: "video".into(),
                    user_agent: None,
                    referer: None,
                    cookie: None,
                    threads: 2,
                },
                Arc::new(DownloadTask::new()),
            ))
            .unwrap();
        server.join().unwrap();
        assert_eq!(std::fs::read(target).unwrap(), b"firstsecond");
        assert!(!segment_directory.exists());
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
        let http = client(None, None, None).unwrap();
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
    fn client_sends_standard_headers_and_custom_user_agent() {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let address = listener.local_addr().unwrap();
        let server = thread::spawn(move || {
            let (mut socket, _) = listener.accept().unwrap();
            let mut reader = BufReader::new(socket.try_clone().unwrap());
            let mut request = String::new();
            loop {
                let mut line = String::new();
                reader.read_line(&mut line).unwrap();
                if line == "\r\n" || line.is_empty() {
                    break;
                }
                request.push_str(&line);
            }
            socket
                .write_all(b"HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                .unwrap();
            request
        });

        runtime()
            .unwrap()
            .block_on(async {
                client(Some("Lumisera test agent"), None, None)?
                    .get(format!("http://{address}/"))
                    .send()
                    .await
                    .map_err(|error| CoreError::Download(error.to_string()))
            })
            .unwrap()
            .error_for_status()
            .unwrap();
        let request = server.join().unwrap().to_ascii_lowercase();
        assert!(request.contains("accept: text/html"));
        assert!(request.contains("accept-encoding: gzip, deflate, br, zstd"));
        assert!(request.contains("accept-language: en-us,en;q=0.9"));
        assert!(request.contains("user-agent: lumisera test agent"));
    }

    #[test]
    fn task_controls_pause_resume_and_cancel_registered_work() {
        let task_id = format!("task-control-test-{}", std::process::id());
        let task = register_task(&task_id).unwrap();
        assert!(pause_download(task_id.clone()));
        assert!(task.is_paused());
        assert!(resume_download(task_id.clone()));
        assert!(!task.is_paused());
        assert!(cancel_download(task_id.clone()));
        assert!(task.cancellation.is_cancelled());
        assert!(!resume_download(task_id.clone()));
        unregister_task(&task_id, &task);
        assert!(!pause_download(task_id));
    }

    #[test]
    fn pausing_waiting_stream_reads_wakes_only_after_resume() {
        let task = Arc::new(DownloadTask::new());
        task.paused.send_replace(true);
        runtime().unwrap().block_on(async {
            let waiting_task = task.clone();
            let next = tokio::spawn(async move {
                let mut body = stream::iter([Ok::<(), reqwest::Error>(())]);
                next_stream_item(&mut body, &waiting_task).await
            });
            tokio::time::sleep(Duration::from_millis(10)).await;
            assert!(!next.is_finished());
            task.paused.send_replace(false);
            assert!(matches!(next.await.unwrap().unwrap(), Some(Ok(()))));
        });
    }

    #[test]
    fn search_providers_reject_empty_queries_and_missing_credentials() {
        assert!(search_archive_torrents(String::new(), 10).is_err());
        assert!(search_subtitles("movie".into(), String::new()).is_err());
    }

    #[test]
    fn checkpoints_migrate_existing_range_offsets_and_reject_other_sources() {
        let directory = tempfile::tempdir().unwrap();
        let checkpoint_file = directory.path().join("download.lumisera.ckpt");
        std::fs::write(
            &checkpoint_file,
            serde_json::json!({
                "url": "https://example.test/asset",
                "total_size": 100,
                "chunk_size": 25,
                "range_offsets": [25, 0, 0, 0]
            })
            .to_string(),
        )
        .unwrap();
        let rt = runtime().unwrap();
        let restored = rt
            .block_on(read_checkpoint(
                &checkpoint_file,
                "https://example.test/asset",
                100,
            ))
            .unwrap();
        assert_eq!(
            restored.ranges,
            vec![
                CheckpointRange {
                    start: 0,
                    end: 24,
                    offset: 25
                },
                CheckpointRange {
                    start: 25,
                    end: 49,
                    offset: 0
                },
                CheckpointRange {
                    start: 50,
                    end: 74,
                    offset: 0
                },
                CheckpointRange {
                    start: 75,
                    end: 99,
                    offset: 0
                }
            ]
        );
        let fresh = rt
            .block_on(read_checkpoint(
                &checkpoint_file,
                "https://example.test/other",
                100,
            ))
            .unwrap();
        assert_eq!(
            fresh.ranges,
            vec![CheckpointRange {
                start: 0,
                end: 99,
                offset: 0
            }]
        );
    }

    #[test]
    fn range_scheduler_bisects_largest_pending_interval() {
        let directory = tempfile::tempdir().unwrap();
        let checkpoint_file = directory.path().join("download.lumisera.ckpt");
        let mut scheduler = RangeScheduler {
            checkpoint: RangeCheckpoint {
                url: "https://example.test/asset".into(),
                total_size: 1000,
                chunk_size: 0,
                range_offsets: Vec::new(),
                ranges: vec![
                    CheckpointRange {
                        start: 0,
                        end: 199,
                        offset: 0,
                    },
                    CheckpointRange {
                        start: 200,
                        end: 999,
                        offset: 0,
                    },
                ],
            },
            pending: vec![0, 1],
            active: HashMap::new(),
            target_chunk_size: 100,
            minimum_steal_size: 50,
            max_workers: 1,
            active_worker_limit: 1,
            auto_speed_up: false,
            finished: false,
            last_modified: None,
            checkpoint_file,
            next_lease_id: 0,
            notify: Arc::new(Notify::new()),
        };
        let rt = runtime().unwrap();
        let RangeClaim::Work {
            range_index,
            start,
            end,
            ..
        } = rt.block_on(scheduler.claim()).unwrap()
        else {
            panic!("expected a pending range claim");
        };
        assert_eq!((range_index, start, end), (1, 200, 299));
        assert_eq!(scheduler.checkpoint.ranges[1].end, 299);
        assert_eq!(
            scheduler.checkpoint.ranges[2],
            CheckpointRange {
                start: 600,
                end: 999,
                offset: 0
            }
        );
        assert_eq!(
            &scheduler.checkpoint.ranges[3..],
            &[
                CheckpointRange {
                    start: 400,
                    end: 599,
                    offset: 0
                },
                CheckpointRange {
                    start: 300,
                    end: 399,
                    offset: 0
                }
            ]
        );
        assert_eq!(scheduler.pending, vec![0, 2, 3, 4]);
    }

    #[test]
    fn range_scheduler_steals_half_of_an_active_range() {
        let directory = tempfile::tempdir().unwrap();
        let checkpoint_file = directory.path().join("download.lumisera.ckpt");
        let mut scheduler = RangeScheduler {
            checkpoint: RangeCheckpoint {
                url: "https://example.test/asset".into(),
                total_size: 1000,
                chunk_size: 0,
                range_offsets: Vec::new(),
                ranges: vec![CheckpointRange {
                    start: 0,
                    end: 999,
                    offset: 0,
                }],
            },
            pending: vec![0],
            active: HashMap::new(),
            target_chunk_size: 1000,
            minimum_steal_size: 100,
            max_workers: 1,
            active_worker_limit: 1,
            auto_speed_up: false,
            finished: false,
            last_modified: None,
            checkpoint_file,
            next_lease_id: 0,
            notify: Arc::new(Notify::new()),
        };
        let rt = runtime().unwrap();
        let RangeClaim::Work {
            range_index: 0,
            lease_id: first_lease,
            cancellation,
            ..
        } = rt.block_on(scheduler.claim()).unwrap()
        else {
            panic!("expected the initial range claim");
        };
        let RangeClaim::Work {
            range_index,
            start,
            end,
            lease_id: second_lease,
            ..
        } = rt.block_on(scheduler.claim()).unwrap()
        else {
            panic!("expected the stolen range claim");
        };

        assert!(cancellation.is_cancelled());
        assert_ne!(first_lease, second_lease);
        assert!(matches!((start, end), (0, 499) | (500, 999)));
        assert!(!scheduler.complete(0, first_lease));
        assert!(scheduler.active.contains_key(&range_index));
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
                HttpDownloadOptions {
                    user_agent: None,
                    referer: None,
                    cookie: None,
                    threads: 1,
                    speed_limit_kbps: 0,
                    auto_speed_up: false,
                    minimum_steal_size: 256 * 1024,
                    preserve_modification_time: false,
                },
                Arc::new(DownloadTask::new()),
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
            let content = (0..1_048_576)
                .map(|index| (index % 251) as u8)
                .collect::<Vec<_>>();
            listener.set_nonblocking(true).unwrap();
            let mut last_request = Instant::now();
            loop {
                let (mut socket, _) = match listener.accept() {
                    Ok(connection) => {
                        last_request = Instant::now();
                        connection
                    }
                    Err(error) if error.kind() == std::io::ErrorKind::WouldBlock => {
                        if last_request.elapsed() > Duration::from_secs(1) {
                            break;
                        }
                        thread::sleep(Duration::from_millis(10));
                        continue;
                    }
                    Err(error) => panic!("failed to accept range request: {error}"),
                };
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
                HttpDownloadOptions {
                    user_agent: None,
                    referer: None,
                    cookie: None,
                    threads: 4,
                    speed_limit_kbps: 0,
                    auto_speed_up: true,
                    minimum_steal_size: 256 * 1024,
                    preserve_modification_time: false,
                },
                Arc::new(DownloadTask::new()),
            ))
            .unwrap();
        server.join().unwrap();
        assert_eq!(
            std::fs::read(result).unwrap(),
            (0..1_048_576)
                .map(|index| (index % 251) as u8)
                .collect::<Vec<_>>()
        );
    }
}
