# Security policy

Report suspected vulnerabilities privately to the repository maintainer. Include affected version, impact, reproduction steps and redacted diagnostics. Use GitHub private vulnerability reporting if enabled. Do not publish exploit details or unpatched vulnerabilities in public issues.

Never commit passwords, access tokens, private keys, signing material, browser profiles, private tracker URLs, peer IP addresses, personal downloads or local application data. If a credential is exposed, revoke or rotate it immediately; deleting a file in a later commit does not remove its history.

Development APKs are debug-signed. Production releases require separate signing and security review. Do not store signing passwords in Gradle files, shell scripts or Git history.
