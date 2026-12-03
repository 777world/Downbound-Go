# Validation - 2026-12-03

## v0.28.7 release candidate (versionCode 66)

- Gradle tasks testReleaseUnitTest, lintRelease, assembleRelease, and assembleReleaseAndroidTest completed successfully offline.
- Unit tests: 206 passed; 0 failures, 0 errors, 0 skipped.
- Android lint: 0 errors; 81 warnings. Warnings remain documented and are not represented as zero-warning.
- Android 13 x86-64 emulator instrumentation: torrent lifecycle, prepare/recovery, export verification, and SAF custom-folder export passed.
- SAF export exercised real Android DocumentsUI selection, verified-file reuse, empty-file export, same-length tamper rejection, cancellation and retry.
- Three unsigned ABI APKs assembled: ARM64, ARMv7 and x86-64. Each passed zipalign -c -P 16 4.
- The unsigned build outputs are not installable release deliverables. Production signing must be performed with the original PKCS12 release identity; verify the certificate SHA-256 fingerprint in docs/PRODUCTION_SIGNING.md after signing.
- The production certificate differs from the debug certificate used by the v0.28.6 preview. The preview cannot update in place; back up user data before uninstalling the preview and installing a production-signed build.
- Android 14?16 UIDT scheduling, physical-device tests, Wi-Fi loss/reconnect stress, actual concurrent torrent throughput, power-loss during SAF export, cloud document providers and broader provider compatibility remain unverified.
- Background audio/video playback and lock-screen controls remain deferred to a future release.

Android 13 x86-64 emulator; version 0.28.6 (65). 196 unit tests passed, zero failures, zero lint errors (79 warnings, 6 hints). All three ABI APK signatures verified. Candidates are debug-signed.

## Public torrent comparison

Same legally distributable Sintel torrent, 129,302,391 bytes, 11 files, 987 pieces. Each completed run independently verified all piece hashes. Public swarm conditions vary, so these are observations, not a controlled competitor benchmark.

| Run | Completion (s) | First peer observed (s) | Peak sampled (MB/s) | Max connected peers |
| --- | ---: | ---: | ---: | ---: |
| Baseline 1 | 83.30 | 23.20 | 3.21 | 58 |
| Baseline 2 | 90.46 | 23.22 | 3.08 | 56 |
| Optimized 1 | 75.53 | 23.14 | 3.45 | 69 |
| Optimized 2 | 82.91 | 21.69 | 2.87 | 70 |

Mean completion: 86.88 s before, 79.22 s after (8.8% lower). The sample is too small to establish causation. Changes include short-lived public DHT routing state, conservative peer budgets, backoff, structured native statistics and smoothed ETA.

## Earlier verified cases

- Native HTTP range resume with strong ETag and exact reference SHA-256.
- Public HLS repeated pause/restart, 6,394,820 bytes retained, exact reference SHA-256.
- Torrent pause/restart, all 987 pieces independently verified.
- MediaStore and torrent export recovery; reject modified or out-of-scope files.
- Compact layout at 150% text scaling; earlier visual smoke tests.

## Limitations

No controlled official BitTorrent/uTorrent comparison, physical-device battery or thermal benchmark, or proof of line-rate throughput. Vimeo and Reddit remain unverified for the tested links. Latest UI needs broader RTL/light-mode accessibility verification. Production signing and third-party redistribution review are outstanding.

Fixture: https://webtorrent.io/torrents/sintel.torrent

[Sanitized benchmark samples](benchmarks/sintel-2026-12-03.json) preserve all four runs, with numeric transfer rates, connected peer counts, byte counts, memory snapshots and integrity results. No job IDs, private URLs, raw diagnostic logs or peer IP addresses are included.
