# Downbound Go 0.28.8

Release candidate (versionCode 67).

## Changes

- Centered Home branding with direct access to About, quick theme and language controls, a more compact Recent section and optional masking of recent media.
- Downbound Go and QuickBound share targets use the same original falcon mark on white and blue backgrounds respectively. Android and the originating app determine share-target placement.
- Bounded extraction concurrency, route observations and reuse of compatible download plans.
- Improved public-media identity checks, native candidate selection and native H.264/AAC remuxing for eligible separate tracks on Android 9 and newer.
- Validated public HTTPS transport, pinned destination addresses, explicit redirect handling and transfer recovery.
- Torrent resource budgets, bounded discovery, adaptive upload controls, network-aware scheduling, verified checkpoints and export, Wi-Fi preferences and user-initiated transfer scheduling on supported Android versions.
- Updated bundled extractor, dependency constraints and reproducible native-library alignment checks.

## Verification

- 277 unit tests passed; zero failures, errors or skips.
- Release lint: zero errors, 93 warnings, 5 hints.
- Release and instrumentation APK assembly succeeded.
- All three ABI outputs passed APK ZIP alignment checks. Embedded 64-bit Python and FFmpeg libraries passed 16 KB ELF alignment checks; the FFmpeg C++ runtime dependency was verified.

## Availability

Production signing and third-party corresponding-source review are required before binary publication. The combined candidate has not undergone physical-device runtime, sustained throughput, battery, thermal or full Android 14+ scheduling validation. Provider availability varies; native YouTube resolution is not guaranteed. Earlier preview installations and Xiaomi Dual Apps profiles are separate from the production package.

See [Production signing](PRODUCTION_SIGNING.md), [Third-party notices](THIRD_PARTY.md) and [Validation](VALIDATION.md). No maximum-speed or universal-provider claim is made.
