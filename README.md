<h1 align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="app/src/main/res/drawable-nodpi/go_mark_white.png">
    <img src="app/src/main/res/drawable-nodpi/go_mark_black.png" alt="Downbound Go falcon" width="84">
  </picture>
  <br>
  Downbound Go
</h1>

<p align="center">Download files, media and torrents on Android.<br>Powered by the AV Engine.</p>

<p align="center">
  <a href="https://github.com/777world/Downbound-Go/releases/download/v0.28.9/Downbound-Go-0.28.9-ARM64.apk"><img src="docs/visuals/buttons/download.svg" alt="Download Downbound Go Android ARM64" width="208" height="44"></a>
</p>

<p align="center"><sub>0.28.9 &middot; ARM64 &middot; Android 7.1+</sub></p>

<p align="center">
  <a href="https://github.com/777world/Downbound-Go/releases">All releases</a>
  &nbsp;&middot;&nbsp;
  <a href="docs/RELEASE_NOTES-0.28.9.md">Release notes</a>
  &nbsp;&middot;&nbsp;
  <a href="LICENSE">GPL-3.0</a>
</p>

<p align="center">
  <a href="#features">Features</a>
  &nbsp;&middot;&nbsp;
  <a href="#engines">Engines</a>
  &nbsp;&middot;&nbsp;
  <a href="#performance">Performance</a>
  &nbsp;&middot;&nbsp;
  <a href="https://github.com/777world/Downbound">Windows edition</a>
</p>

<p align="center">
  <a href="docs/visuals/android-hero.png"><img src="docs/visuals/android-hero.png" alt="Downbound Go on an Android-style handset, showing an actual verified Sintel torrent transfer with native peer statistics" width="100%"></a>
</p>

<p align="center"><sub>Actual Android emulator capture inside an illustrative handset frame. Public Sintel test transfer; not a maximum-speed claim.</sub></p>

## Social media downloads

<p align="center">
  <img src="docs/visuals/social-media.svg" alt="Download supported media from YouTube, TikTok, Instagram and Facebook using the AV Engine and yt-dlp" width="100%">
</p>

Share a supported link directly to Downbound Go from your favorite Android app, or paste it into the download workspace. The first-party **AV Engine** and **yt-dlp** provide complementary extraction paths.

| Platform | Media support |
| --- | --- |
| **YouTube** | Supported videos, audio formats, quality options and subtitles when available. |
| **TikTok** | Supported short-form videos and available media formats. |
| **Instagram** | Supported posts, reels and carousel media where extraction is available. |
| **Facebook** | Supported public video posts and available formats. |

X is also supported for eligible public media links. Source changes, login requirements, regional restrictions and format availability can affect individual downloads. These platforms are not affiliated with Downbound Go.

## Engines

Downbound Go combines its own download technology with established open-source components. Users can choose the right engine for their media source without leaving the application.

By default, supported social-media links use the AV Engine without automatic yt-dlp fallback. You can switch engines manually for an individual download. YouTube uses yt-dlp for format discovery and AV Transfer for eligible direct media; Automatic mode remains an explicit opt-in.

| Engine | Role |
| --- | --- |
| **AV Engine** | Downbound's first-party engine for supported media extraction, native HTTP transfers, range resume and supported HLS video-on-demand streams. |
| **yt-dlp** | An independently maintained open-source media extractor for additional website and format compatibility. |
| **BitTorrent** | Native peer-to-peer transfers powered by jlibtorrent/libtorrent, with magnet links, DHT and TCP/uTP. |

The AV Engine is developed as part of Downbound Go. It is not a rebrand of yt-dlp or libtorrent. Third-party engines retain their respective licenses.

## Features

**Files and media**
- Share or paste a URL directly from Android apps.
- Choose supported video and audio formats, quality, subtitles and thumbnails when available.
- Native resumable HTTP transfers with strong validator and range checks.
- Supported HLS downloads with verified segment retention across interruptions.
- Media extraction for supported public links from YouTube, TikTok, Instagram, Facebook and X. Availability depends on the specific source, format and access conditions.

**Torrents**
- Open torrent files or magnet links and select individual files.
- Track progress, live download and upload rates, connected seeders, peers and estimated completion time.
- View tracker estimates when available, separately from connected peer counts.
- Pause and resume, choose transfer limits, Wi-Fi-only policy and manage seeding preferences.
- Pause torrents directly from their progress notification.
- Choose a dedicated torrent destination folder; exported files are hash-verified and existing files are not overwritten.
- Adaptive peer connection budgets, discovery backoff and in-memory public DHT routing state.

**Android experience**
- Home, Queue, Torrents and Library workspaces.
- Downbound Go opens media options; QuickBound queues supported media directly from the Android share menu.
- Progress notifications and completion actions.
- Light and dark themes, English/French/Arabic language selection and a Recent privacy toggle.

## Performance

Four completed public Sintel torrent runs were measured on the same Android 13 x86-64 emulator. Each verified all 987 pieces across 11 files (129.3 MB).

| Measurement | Baseline | Optimized |
| --- | ---: | ---: |
| Mean completion time | 86.88 s | 79.22 s |
| Highest sampled download rate | 3.21 MB/s | 3.45 MB/s |
| Maximum connected peers | 58 | 70 |
| Independently verified pieces per run | 987/987 | 987/987 |

The observed mean completion time decreased by 8.8%. Public swarm conditions vary; these results do not establish causation, line-rate performance or superiority over other clients.

[Validation report](docs/VALIDATION.md) &middot; [225 sanitized benchmark samples](docs/benchmarks/sintel-2026-12-03.json)

## Privacy and security

The app uses Android-local transfer state and settings. BitTorrent necessarily communicates with peers and trackers; those parties can see the network addresses involved. Private-torrent discovery restrictions, validated resume, safe file paths and verified exports are important parts of the design.

Download only content you are authorized to save. No DRM bypass or affiliation with media platforms is implied.

[Security policy](SECURITY.md) &middot; [Contribution guidelines](CONTRIBUTING.md)

## Development

The download button links directly to the official signed ARM64 APK. See [Releases](https://github.com/777world/Downbound-Go/releases/latest) for the ARMv7 and x86-64 APKs, corresponding sources and SHA-256 checksums.

Requirements: JDK 17, Android SDK 36, NDK 28.2.13676358, Python, CMake, Ninja and the included Gradle wrapper. Rebuild the pinned FFmpeg AAR first using the instructions in [third-party notes](docs/THIRD_PARTY.md).

```sh
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
```

On Windows, use `gradlew.bat`. The build produces ABI-specific APKs in `app/build/outputs/apk/release/` for ARM64, ARMv7 and x86-64.

The v0.28.8 release candidate passed 277 unit tests (zero failures), release lint (zero errors, 93 warnings and 5 hints), release and instrumentation assembly, and all three ABI alignment checks. See [release notes](docs/RELEASE_NOTES-0.28.9.md) for limitations and distribution requirements.

The earlier v0.28.7 source snapshot passed 206 unit tests (zero failures), release lint (zero errors; 81 warnings), release assembly and Android instrumentation on an Android 13 x86-64 emulator. The three ABI-specific release APKs are aligned for 16 KB page-size compatibility. Android 14?16 UIDT behavior, physical-device performance, Wi-Fi transition stress and broader provider compatibility remain unverified; see docs/VALIDATION.md.

Production APKs must be signed with the Downbound Go release certificate. Its private keystore and password are never committed to Git or attached to a public release. GitHub Actions uses the protected `downbound-go-production` environment for signing (see [production signing and release](docs/PRODUCTION_SIGNING.md)); maintain a separate recoverable backup outside source control.

## Downbound ecosystem

[Downbound for Windows](https://github.com/777world/Downbound) and Downbound Go are independently developed applications with a shared visual identity and separate releases.

## License

GPL-3.0. Third-party components retain their own licenses. See [LICENSE](LICENSE) and [third-party notes](docs/THIRD_PARTY.md). Public distribution requires completion of the documented redistribution review.

<p align="center"><sub>Developed by Acev Dev Co.</sub></p>
