# Production signing and release

The public repository contains source and workflow definitions, never private signing credentials.
The official signing certificate SHA-256 is:
`0F:7A:5B:CE:69:4F:8D:D8:CF:F5:0D:0A:B3:01:09:C1:33:93:98:32:A4:27:7E:91:47:98:B8:B8:DB:66:C0:13`.

Create a GitHub Actions environment called `production`, restrict deployments to main, require approval by the repository owner, and disallow administrator bypass. Set its encrypted environment secrets:
- DOWNBOUND_RELEASE_KEYSTORE_B64: base64-encoded original PKCS12 file.
- DOWNBOUND_RELEASE_STORE_PASSWORD: the original PKCS12 password.

Never store either value in Git, issues, workflow inputs, artifacts, or logs. GitHub environment secrets are not downloadable backups. Maintain a separate recoverable encrypted backup of the key and password; Windows DPAPI alone is not portable to another PC.

The Android release candidate workflow is manually dispatched on main. Its build job tests and assembles unsigned APKs without access to signing secrets. Its separate protected signing job uses pinned official actions, verifies the original certificate, checks alignment, and uploads signed candidate APKs and SHA-256 checksums.

Before publishing, verify the exact source commit, licensing compliance, runtime/device and provider tests, and release notes. Do not automatically publish a candidate. Use an authenticated owner account to create the official version tag and attach the verified signed artifacts only after these gates pass.

The previous debug-signed preview installations cannot update in place to this production certificate.
