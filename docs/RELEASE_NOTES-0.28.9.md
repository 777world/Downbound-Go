# Downbound Go v0.28.9

Android release for ARM64, ARMv7 and x86-64.

## Changes

- Refined home branding, QuickBound sharing, theme and language controls, and privacy controls for recent downloads.
- Improvements to native media routing, HTTP transfer recovery, torrent scheduling and transfer controls.
- Rebuilt FFmpeg/FFprobe 7.1.6, CPython 3.14.10 and QuickJS-ng 0.18.0. Removed the previous bundled native runtime AARs.
- Source and license package supplied alongside APKs.

## Verification and limitations

The integrated native baseline passed the three-ABI build, 277 unit tests, APK and ELF alignment checks, and the Android emulator's installed-app runtime test (Python, QuickJS, yt-dlp and FFmpeg discovery, H.264/AAC merge and AAC extraction). The release pipeline verifies the final APK assembly and official signing certificate independently.

The FFmpeg build performs local post-processing; its networking and optional external codec support are not included. Provider availability and supported formats vary, and full provider-by-provider testing, physical-device acceptance, long-running transfers and 16 KB page-size runtime testing have not been completed for this release. Existing debug-signed preview installations may need to be kept separate from the production package.

Download the APK for your device architecture. SHA256SUMS.txt contains file hashes, including the source archive. The source bundle and third-party notices are supplied with the release.
