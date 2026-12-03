# Torrent controls handoff
Workspace: C:\Users\AV\Downbound-Go-Torrent-Review
Branch: feature/torrent-controls-2026-12-03
This is an isolated snapshot of the previous review workspace, including its local edits. Do not reset or overwrite other checkouts. No commit/push or production signing performed.
Changed for this task: GoTorrentPreferences.kt, GoTorrentSettings.kt, GoTorrent.kt, TorrentTransferJob.kt, TorrentPanel.kt, GoSettingsScreen.kt, AppLanguage.kt, GoTorrentPreferencesTest.kt.
205 unit tests passed. Gradle testReleaseUnitTest, lintRelease, assembleRelease completed successfully.
Per-torrent defaults: Wi-Fi-only and unmetered restrictions, upload/download KiB/s, active admission cap (1 or 2), port preference (0 automatic or 1024-65535). Fixed port admission is exclusive to avoid conflicts between native sessions. Port is a requested local listen port, not a guaranteed externally reachable port. Existing UPnP/NAT-PMP protection stays disabled. Existing checkpoint and export journal retained. UIDT uses NetworkRequest, with WorkManager fallback and runtime network checks. Runtime Wi-Fi transitions and actual packet routing require device testing; do not claim absolute no cellular leakage. Existing job-specific limits remain unchanged.
Remaining: run controlled torrent transfer, app-background and lockscreen tests, Wi-Fi loss/reconnect, multi-job admission, fixed-port availability, real-device QA and rate measurement. Separate SAF torrent folder selection requires a crash-safe export journal design; media folder picker already exists. Background video and music resumption require a native player/audio-focus/media-session design (current playback delegated to external apps). Existing media workers remain unchanged. YouTube provider rate limiting and complete licensing review remain release gates. Do not publish unsigned APKs.
## Follow-up engineering verification
- Astra patch 1: atomic pause/export completion; verified checkpoint and journal preservation.
- Astra patch 2: stale or paused attempts are reconciled before slot acquisition, preventing unnecessary retries while the queue is full.
- Direct patch: non-exported TorrentPauseReceiver, immutable generation-specific notification PendingIntent, atomic expected-work guard in TorrentJobs.pause. Both schedulers use the same pause action. Tested current action delivery and rejection of stale generation.
- Latest unit test results: 205 tests; 0 failures; 0 errors; 0 skipped.
- Release lint: 0 errors, 79 warnings. Release and release instrumentation APK assembly succeeded.
- API 33 emulator: EXPORT_QA_TORRENT-LIFECYCLE_PASS, EXPORT_QA_TORRENT-PREPARE_PASS, EXPORT_QA_TORRENT-VERIFY_PASS. All three release ABI APKs passed zipalign -c -P 16 4. ZIP alignment is not a substitute for 16 KB runtime testing.
- QA builds signed only with existing debug key and installed in the emulator using update, not uninstall. Production key untouched.
- Codex Astra quota returned limit during second task; the patch was independently reviewed, built and verified. No purchased credits.
- Remaining limits: only API 33 / 4 KB emulator installed; Android 14+ UIDT behavior, actual multi-transfer throughput and network transition behavior are unverified. Torrent SAF export destination and integrated background player remain unfinished. Production signing, licence and provider gates still open; no GitHub publication.

## Custom torrent destination
- Independent torrent folder picker, persistent SAF grant, destination snapshot per newly queued torrent. No global storage permission added.
- Verified native pieces still remain in app-private staging until export completes. User-selected tree receives deterministic job-scoped folders, sanitized path components, indexed filenames, staged .downbound-part publication and SHA-256 content verification. Refuses existing mismatching files; never overwrites a pre-existing final document. Fresh incomplete allocations are cleaned on ordinary failure where possible; a partial file left by process death may require manual move/removal. Providers must support rename; no silent fallback to another destination. Re-select original folder if its grant is revoked.
- Actual API 33 emulator DocumentsUI selected /Download/Downbound-QA-Folder. EXPORT_QA_TORRENT-FOLDER_PASS: actual SAF copy, hash reuse, empty file, same-length tamper rejection and cancellation/retry. Existing torrent lifecycle/prepare/verify phases all passed.
- 206 unit tests; 0 failures; 0 errors; 0 skipped. Lint 0 errors, 81 warnings. Release APK and instrumentation build successful; 3/3 ZIP alignment passed.
- No production signing or publication. Android 14+ and physical device, power-loss partial recovery, third-party/cloud providers, large file throughput and integrated media playback remain unverified or unfinished.
