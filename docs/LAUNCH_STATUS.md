# Launch milestone status

## What is connected in source

1. Home **Play** → `LaunchController.launch(instanceId)`
2. Account (offline `legacy` / Microsoft `msa`) → `GameSession` → launch plan placeholders
3. Version install via WorkManager → libraries, assets, client jar, checksums
4. Java runtime `ensureInstalled(major)` for 8 / 17 / 21 from packaged engine assets
5. `LaunchPlan` written under instance dir → `GameActivity` (`:game` process)
6. `FclEngine.start` → FCL bridge → surface, touch controls, exit codes, log tail

## Hard requirements for a real game start

| Requirement | Status in this environment |
|---|---|
| `./scripts/fetch-engine.sh` (pinned FCL commit) | Must run on a machine with network + disk |
| `./scripts/prepare-engine-assets.sh` | Produces `fclengine/build-inputs` (Java tarballs, LWJGL, GL4ES, OpenAL) |
| Android SDK 35 + NDK 27.0.12077973 + CMake | Required to compile `libpojavexec` and package `.so` files |
| ARM64 device or emulator with GLES 3 | Required to run the game process |

Without the engine inputs and NDK, Gradle `preBuild` fails with "Engine inputs missing" and no APK is produced.

## Supported first target

Vanilla **1.21.x** with **Java 21** (or the major required by the version JSON), offline account, GL4ES renderer. Forge/NeoForge are not supported.

## CI path (authoritative build)

`.github/workflows/android.yml` already: fetch engine → unit tests → lint → `assembleDebug` → upload APK artifact.

Push to `main` or run **workflow_dispatch** and download `naro-launcher-debug-apk`.

## Not verified here

- Full Gradle assemble (no SDK/NDK in the authoring sandbox)
- On-device Minecraft gameplay
