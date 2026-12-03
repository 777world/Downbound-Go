# Downbound Go 0.28.7

This release advances the torrent engine and transfer controls while retaining the existing AV Engine and social-media download workflows.

## Included

- Torrent pause/export race hardening and generation-aware pause actions from progress notifications.
- Queue admission fixes so obsolete or paused attempts do not repeatedly retry while the active queue is full.
- Dedicated per-torrent SAF destination folders, deterministic names, staged export, SHA-256 verification and protection against overwriting existing files.
- Wi-Fi-only and unmetered network preferences, transfer limits and configurable concurrent torrent admission.
- Network-change-aware torrent reconnection while preserving verified pieces.
- Updated AV network connection policy and regression coverage.
- Version 0.28.7 (versionCode 66).

## Verification

- 206 unit tests passed; zero failures.
- Release lint: zero errors, 81 warnings.
- Release and Android instrumentation APK assembly passed.
- Four torrent instrumentation phases passed on an Android 13 x86-64 emulator.
- ARM64, ARMv7 and x86-64 APKs passed 16 KB ZIP alignment checks.

## Known limitations

- Android 14?16 user-initiated data-transfer scheduling has not been verified on a matching emulator or physical device.
- No physical-device battery/thermal or sustained throughput benchmark is claimed.
- Wi-Fi loss/reconnect and multiple simultaneous native sessions need broader device stress testing.
- Background audio/video playback and lock-screen controls are deferred.
- Provider-specific extraction can change as upstream websites change.
- Review docs/THIRD_PARTY.md for the exact binary redistribution/source obligations before distributing the APK.

## Important installation note

The 0.28.6 preview was debug-signed. This release uses the dedicated production certificate, so Android will reject an in-place update from the preview. Back up any downloads or app data you need, uninstall the preview, then install the production-signed APK.

Only install the APK matching your device ABI. Verify it using SHA256SUMS.txt.
