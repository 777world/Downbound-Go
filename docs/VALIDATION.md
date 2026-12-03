# Validation - 2026-12-03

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
