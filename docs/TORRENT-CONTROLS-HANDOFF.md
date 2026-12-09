# Torrent controls

- Per-torrent defaults include Wi-Fi and unmetered restrictions, upload and download limits, concurrent transfer limits and an optional fixed listen port.
- Fixed-port admission is exclusive to avoid native session conflicts. Port selection is not a guarantee of external reachability. UPnP and NAT-PMP remain disabled.
- A generation-aware pause action and atomic export commit protect retained pieces and reject obsolete jobs.
- Independent Storage Access Framework folder selection uses a persistent grant and a destination snapshot per job. Export uses deterministic names, staged publication and SHA-256 verification. Existing mismatched files are never overwritten.
- Android 14+ user-initiated transfer scheduling and the legacy WorkManager path share the native transfer runner. Runtime network restrictions are checked before continuing.
- Actual network transition behavior, power-loss recovery, background endurance and cloud document providers require broader device testing.

Historical verification and current release requirements are documented in [Validation](VALIDATION.md), [Third-party notices](THIRD_PARTY.md) and [Production signing](PRODUCTION_SIGNING.md).