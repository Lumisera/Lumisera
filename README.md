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

- Downloads use HTTP or HTTPS with TLS certificate verification, bounded retries, configurable 1-64-way HTTP byte-range transfers, disjoint writes into the destination file, and single-stream resume when supported by the server. Parallel transfers restart incomplete range work after process loss; they do not yet persist per-range checkpoints.
- The browser provides multiple retained tabs, URL/search input, back/forward/reload, bookmarks, page find, desktop user-agent mode, force-dark support, ad request counting, and direct media detection. It forwards the WebView user-agent for a user-selected download; cookies, Authorization headers, and referrer credentials are not extracted or transferred.
- HLS support is limited to media playlists with ordinary HTTP(S) transport-stream segments. Master playlists, encrypted playlists, fragmented MP4, and DASH manifests are rejected rather than downloaded as if they were playable media.
- Completed files are published to Android's `Downloads` collection using MediaStore. The background service holds partial wake and Wi-Fi locks during active work.
- Search filters local download history. BitTorrent/magnet downloading, torrent-index and subtitle scraping, per-download pause/cancel, DASH, and encrypted or fragmented HLS are not implemented.
