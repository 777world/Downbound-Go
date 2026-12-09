# Third-party notices and release provenance

Downbound Go redistributes third-party native code. Keep the notices below with every binary distribution and update this file whenever a bundled native dependency changes.

## Components

| Component | Version / source | License and notice |
|---|---|---|
| yt-dlp Android wrapper and FFmpeg AAR | `io.github.junkfood02.youtubedl-android` `library:0.18.1` and patched local `ffmpeg:0.18.1` AAR | The FFmpeg Maven POM declares GPL-3.0. See the corresponding-source release gate below. |
| FFmpeg embedded WebP libraries | libwebp 1.6.0, commit `4fa21912338357f89e4fd51cf2368325b59e9bd9` | BSD-3-Clause. Full notice: `docs/third-party/libwebp-COPYING.txt`. |
| Android C++ runtime | Android NDK r28.2.13676358 `libc++_shared.so` | LLVM Project Apache-2.0 with LLVM Exceptions. Notice: `docs/third-party/llvm-libcxx-NOTICE.txt`. |
| libtorrent / jlibtorrent | See `docs/third-party/torrent/` | Existing MIT and BSD notices are retained there. |
| Cairo and Inter fonts | Bundled font assets | OFL notices are stored beside the font assets under `app/src/main/assets/third-party/fonts/`. |

## Reproducible 16 KB FFmpeg AAR patch

The upstream `ffmpeg:0.18.1` AAR contains a nested ZIP payload in `libffmpeg.zip.so`. The 64-bit payload includes five WebP shared libraries that were not 16 KB ELF-aligned. Downbound rebuilds only those five libraries for `arm64-v8a` and `x86_64` and replaces those entries in the upstream AAR. Other archive entries remain unchanged.

- Original Maven AAR URL: `https://repo.maven.apache.org/maven2/io/github/junkfood02/youtubedl-android/ffmpeg/0.18.1/ffmpeg-0.18.1.aar`
- Original AAR SHA-256: `0a87ffa6cf912b0fe76c1a99b9107f543ee2f247935fae2c71f0822eb7bc5f49`
- libwebp source commit: `4fa21912338357f89e4fd51cf2368325b59e9bd9` (v1.6.0).
- Build toolchain: Android NDK r28.2.13676358 and CMake/Ninja.
- Rebuild script: `scripts/patch_ffmpeg_16k.py`. It pins the original AAR checksum, verifies the libwebp source revision, checks ELF load alignment and SONAMEs, preserves every original DT_NEEDED dependency, permits only the reviewed additions `libdl.so`, `libm.so`, and the packaged sibling `libsharpyuv.so`, and verifies that no original exported symbols are lost.
- The generated AAR is a local/CI build artifact and is intentionally not committed to Git (`.gitignore` excludes `*.aar` and `third_party_source/`).
- The app packages `libc++_shared.so` for each packaged ABI. This satisfies the explicit `DT_NEEDED libc++_shared.so` dependency of the embedded `librubberband.so`. `scripts/verify_android_apk_alignment.py` checks this dependency, the native ELF alignment, the embedded FFmpeg archive, and 16 KB APK ZIP alignment.

Android 16 KB page-size support applies to 64-bit devices; the Android documentation also provides an x86_64 emulator path for testing. See [Android's 16 KB page-size guidance](https://developer.android.com/guide/practices/page-sizes) and [AOSP 16 KB page-size documentation](https://source.android.com/docs/core/architecture/16kb-page-size/16kb).

Related upstream reports:
- [Issue #365 — WebP libraries in the FFmpeg payload are not 16 KB aligned](https://github.com/yausername/youtubedl-android/issues/365).
- [Issue #369 — FFmpeg payload is missing libc++_shared.so](https://github.com/yausername/youtubedl-android/issues/369).

## GPL corresponding-source release gate — OPEN

The upstream FFmpeg AAR declares GPL-3.0. The upstream repository's [FFmpeg build guide](https://github.com/yausername/youtubedl-android/blob/0.18.1/BUILD_FFMPEG.md) points to Termux's FFmpeg package. The upstream binary-update commit [f2280ae](https://github.com/yausername/youtubedl-android/commit/f2280ae7d8bc8d59590c8727a89f047983867c10) identifies FFmpeg 7.1.1. The Termux package repository at commit [8ddd9a7](https://github.com/termux/termux-packages/commit/8ddd9a7fc8e06330545487d81bb7591cb40f1aa6), dated 2025-09-27, contains FFmpeg 7.1.1 revision 7, declares GPL-3.0, and enables GPL and version-3 components.

This is strong provenance evidence, but the upstream AAR does not record the exact Termux repository commit or complete dependency-source manifest used to produce the published binary. Therefore this project does **not** claim that commit `8ddd9a7` is proven to be the exact corresponding source for the Maven AAR.

Before publishing a public binary release, obtain confirmation of the exact source/build inputs from the upstream maintainer or reproduce and document the complete corresponding source set, including applicable patches and build scripts for GPL-enabled components. Until then, the release gate remains open. Do not remove this warning or describe the public release as license-cleared without evidence.
