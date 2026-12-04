# Security

Report vulnerabilities privately via GitHub Security Advisories on this repository. Do not open public issues for them.

Current controls: Keystore-encrypted tokens, hash-verified downloads, path-traversal checks on remote names and archive entries, no `allowBackup`, no broad storage permissions, game isolated in a `:game` process. Not yet audited by a third party. No credentials or signing keys belong in Git; use GitHub Actions secrets.
