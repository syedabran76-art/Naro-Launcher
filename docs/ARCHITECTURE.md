# Architecture

- **Single Gradle module** (`:app`) to keep first-build risk low. Packages are the module boundaries.
- **Pure logic is kept free of Android types** (rules, library selection, merger, launch plan, mod resolution, performance maths, skin validation) so it can be unit-tested on the JVM. That subset is what was compiled and tested in the authoring sandbox.
- **State**: Room is the single source of truth for installed versions, instances, mods, accounts, capes and download progress. UI observes Flows; background work (WorkManager) writes progress rows, so progress survives leaving a screen. Settings live in DataStore.
- **Failures are typed** (`NaroException.Network/Integrity/Unsupported/Blocked`). `Blocked` means an external prerequisite is missing (credentials, runtime, backend) and is rendered as a warning with the exact reason, never as success.
- **Security**: remote file names pass `SafePath`; archive entries are path-checked; every download is hash-verified when a hash exists; tokens are Keystore-encrypted; backup is disabled.
- **Process model**: the game runs in `:game`, isolated from the launcher UI.
- **Known limits**: legacy virtual-asset versions (pre-1.7) are rejected; natives classifiers are left to the backend; Forge/NeoForge unsupported; dark theme only.
