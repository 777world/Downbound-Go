<p align="center">
  <img src="app/src/main/res/drawable-nodpi/go_about_mark.png" alt="Downbound Go falcon" width="112">
</p>

# Downbound Go

A native Android download manager with direct file transfers, media extraction and BitTorrent support. Built in Kotlin with Jetpack Compose.

**Android 7.1+** ? **ARM64, ARMv7 and x86-64** ? **GPL-3.0**

## Features

- Native HTTP transfers with validated resume and file integrity checks.
- HLS video-on-demand with verified segment retention across interruptions.
- Native BitTorrent via libtorrent, including magnet links, file selection, DHT, TCP and uTP.
- Live transfer rates, connected peers and seeders, progress and estimated completion time.
- Native media extraction and bundled yt-dlp. Provider availability depends on the source; not every platform is verified.
- Android sharing, download notifications, history and light/dark themes.

## Build

Use JDK 17, Android SDK 36 and the included Gradle wrapper.

    ./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease

On Windows, use gradlew.bat instead. APKs are written to app/build/outputs/apk/release/.

The current configuration creates debug-signed development APKs, not production-signed releases. Keep signing keys and local SDK configuration outside version control.

## Status

Version 0.28.6 (development snapshot). See [validation results](docs/VALIDATION.md) for measured performance and known limitations.

## Desktop edition

[Downbound for Windows](https://github.com/777world/Downbound) is developed and released independently.

## License

The project contains a GPL-3.0 license. Third-party components retain their own licenses; see [dependency notes](docs/THIRD_PARTY.md). Use Downbound Go only for content you are authorized to download.

Developed by Acev Dev Co.
