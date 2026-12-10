# Production signing and release

The public repository contains source and workflow definitions, never private signing credentials.
The official signing certificate SHA-256 is:
`0F:7A:5B:CE:69:4F:8D:D8:CF:F5:0D:0A:B3:01:09:C1:33:93:98:32:A4:27:7E:91:47:98:B8:B8:DB:66:C0:13`.

The canonical Downbound Go Android release-signing environment is `downbound-go-production` (repository `777world/Downbound-Go`). It is configured for main only, requires owner approval, and disables administrator bypass. Its two encrypted environment secrets are:
- DOWNBOUND_RELEASE_KEYSTORE_B64: base64-encoded original PKCS12 file.
- DOWNBOUND_RELEASE_STORE_PASSWORD: the original PKCS12 password.

Both secrets were configured and their metadata verified on 2026-12-03. The original `production` environment is retained temporarily until the migration reaches main and cloud signing is verified. Do not create a new signing identity, rotate these secrets, weaken approval rules, or delete either environment without explicit owner authorization and a verified recovery plan.

Never store either value in Git, issues, workflow inputs, artifacts, or logs. GitHub environment secrets are not downloadable backups. Maintain a separate recoverable encrypted backup of the key and password; Windows DPAPI alone is not portable to another PC.

Push to `review/release-native-inputs` or dispatch **Android release** with `publish: false` on a review branch to test the unsigned build and source bundle without reaching protected signing or publication. Production signing remains restricted to `main` and requires owner approval.

Android release first invokes the reusable Android verification workflow to rebuild FFmpeg, Python and QuickJS and verify their integration at the dispatch commit. The unsigned build retrieves only the nine native artifacts from that same run and checks every archive against its GitHub SHA-256 before staging. It does not read the historical native-input lock; the lock identifies the v0.28.9 baseline for archival purposes. Signing still uses pinned official actions, verifies the original certificate and alignment, and uploads signed candidate APKs and SHA-256 checksums.

The explicitly selected publish input permits publication only after the verified build, source collection and protected signing jobs succeed. Emulator and physical-device tests are advisory; publish notes must describe the checks actually completed and any limitations. The workflow creates a draft, verifies all uploaded asset digests and source revision, then publishes the release. Existing tags and releases are never overwritten.

The previous debug-signed preview installations cannot update in place to this production certificate.
