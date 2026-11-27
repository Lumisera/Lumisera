# Lumisera Downloads

Lumisera is an Android HTTP/HTTPS download manager with a built-in WebView, a Rust transfer engine, resumable downloads, and support for simple unencrypted HLS media playlists containing transport-stream segments.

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

- HTTP/HTTPS downloads use TLS certificate verification, bounded retries, configurable 1-64-way byte-range transfers, disjoint writes, speed limiting, and completed-range checkpoints in `.lumisera.ckpt` files. Incomplete ranges restart from their beginning after a failure; single-stream resume is supported when the server accepts byte ranges.
- The browser provides retained tabs, URL/search input, back/forward/reload, bookmarks, history, page find, desktop user-agent mode, force-dark support, pull-to-refresh, ad request counting, and media detection. The bundled StevenBlack hosts list blocks 81,822 domains and includes its MIT license. Refresh it with `scripts/update_adblock_hosts.sh`.
- When a media URL and its referring page have the same origin, Lumisera obtains that URL's cookies from Android's `CookieManager` at the moment the user starts a Lumisera download. Cookies are passed only in memory to the active native request, are not written to disk or logs, and are not sent to cross-origin media. The Android system-download fallback receives the User-Agent and Referer but not cookies.
- HLS support is limited to media playlists with ordinary HTTP(S) transport-stream segments. Master playlists, encrypted playlists, fragmented MP4, and DASH manifests are rejected rather than downloaded as if they were playable media.
- Completed files are published to Android's `Downloads` collection using MediaStore. The foreground service holds partial wake and Wi-Fi locks, applies the configured concurrency limit, and can wait for Wi-Fi when that option is enabled.
- Search filters local download history. BitTorrent/magnet downloading, torrent-index and subtitle scraping, per-download pause/resume/cancel controls, DASH, and encrypted or fragmented HLS are not implemented.
