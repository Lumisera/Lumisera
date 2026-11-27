# Lumisera Downloader

Lumisera is an Android download manager with a built-in WebView and a Rust transfer engine for HTTP(S), BitTorrent, HLS, and static MPEG-DASH transfers.

## Build

Run the Codespace setup once to install the Android SDK/NDK, Rust Android targets, `cargo-ndk`, and the image library used to generate launcher assets:

```sh
./scripts/setup_codespace.sh
```

Then run the tests and create a debug APK:

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

Release builds are optimized and signed locally:

```sh
./gradlew testReleaseUnitTest
./gradlew assembleRelease
```

`assembleRelease` also copies the signed APK to `release/Lumisera-Downloader-v9.9.1999.apk`. The local release keystore and its password are created by the setup script and stored only in ignored local files (`lumisera-release.jks` and `local.properties`). Back them up securely; without that key, future release APKs cannot update this signed build. `scripts/generate_android_assets.py` regenerates launcher icons from `Icon.png` and copies `Bg.jpg` into Android resources.

## Behavior and limitations

- HTTP/HTTPS downloads use TLS certificate verification, bounded retries, configurable 1-64-way byte-range transfers, disjoint writes, speed limiting, pause/resume/cancel controls, and completed-range checkpoints in `.lumisera.ckpt` files. Incomplete ranges restart from their beginning after a failure; single-stream resume is supported when the server accepts byte ranges. Download settings control duplicate-name handling, automatic cleanup of missing completed tasks, adaptive connection ramp-up, minimum range reassignment size, and preservation of the server's `Last-Modified` timestamp.
- Download locations are selected visually inside Android's `Download` folder and published through MediaStore. Permissions has a dedicated screen for storage access, notifications, battery optimization, and APK installation access.
- The browser provides retained tabs, URL/search input, back/forward/reload, bookmarks, history, page find, desktop user-agent mode, force-dark support, pull-to-refresh, ad request counting, and media detection. Its bundled StevenBlack hosts baseline blocks 81,822 domains and includes its MIT license; downloaded uBlock Origin and EasyList domain rules are stored in private app storage and merged into the active subdomain-aware blocklist. Update filters in Settings, or let the weekly unmetered-network refresh run when connected to Wi-Fi. Refresh the bundled baseline with `scripts/update_adblock_hosts.sh`.
- Download Plugins in Settings can resolve public MediaFire and Google Drive file-share pages, accelerate GitHub/HuggingFace file URLs with up to 64 range workers, select a preferred HLS/DASH quality, configure torrent DHT/tracker discovery, and resolve single-file or explicitly selected Internet Archive item pages. Internet Archive multi-file items require a `?file=<filename>` selection; private/gated share links are not bypassed.
- When a media URL and its referring page have the same origin, Lumisera obtains that URL's cookies from Android's `CookieManager` at the moment the user starts a Lumisera download. Cookies are passed only in memory to the active native request, are not written to disk or logs, and are not sent to cross-origin media. The Android system-download fallback receives the User-Agent and Referer but not cookies.
- The native BitTorrent engine accepts magnet links, remote torrent URLs, and local `.torrent` files, reports live transfer progress and peer counts, and keeps fast-resume session state in private staging storage. Torrent pause/resume/cancel controls are available while the service is running; only payload files are published to Downloads.
- HLS master playlists expose selectable variants; transport-stream media segments download concurrently using the configured thread count. Static, single-period DASH manifests support `SegmentTemplate` and `SegmentList`, selectable representations, concurrent segment downloads, and resumable completed-segment checkpoints. Dynamic or multi-period DASH, DRM, and AES-encrypted HLS are not supported.
- Torrent search is limited to Internet Archive and does not provide live seed/leech counts. Subtitle search uses OpenSubtitles and requires the user's API key; the key remains in memory for the request and is not saved.
- Completed files are published to Android's `Downloads` collection using MediaStore. The foreground service holds partial wake and Wi-Fi locks, applies the configured concurrency limit, and can wait for Wi-Fi when that option is enabled.
