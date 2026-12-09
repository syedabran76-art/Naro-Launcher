# NARO Launcher

An original Android launcher for Minecraft: Java Edition. Kotlin, Jetpack Compose, Room, WorkManager. Licensed GPL-3.0.

> Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.

**Read [`docs/STATUS.md`](docs/STATUS.md) first.** It states exactly what was executed and what was not. In short: the project has never been built by Gradle or the NDK, the FoldCraftLauncher engine is integrated as `:fclengine` but has not been compiled or run, and no game launch has been observed (`docs/ENGINE.md`).

## What is implemented (source written)
| Area | Implementation |
|---|---|
| Versions | Mojang v2 manifest (cached for offline), version JSON with `inheritsFrom`, libraries, asset index and objects, client jar. Parallel downloads, SHA-1 verification, atomic `.part` renames, retry, cancellation, throughput measured from real bytes. WorkManager foreground job. |
| Loaders | Fabric and Quilt profiles from their meta APIs. Forge/NeoForge shown as unavailable. |
| Profiles | Offline profiles with vanilla-compatible UUIDs. Microsoft device-code login (needs your client id). Tokens encrypted with Android Keystore. |
| Style | Skin and cape import with dimension validation, legacy 64x32 conversion, flat texture preview, slim/classic, Mojang skin upload and cape activation for Microsoft profiles. |
| Mods | Modrinth search, compatibility filtering (version + loader), transitive required-dependency resolution, sha512 verification, all-or-nothing installs, enable/disable, update check. |
| Performance | Device tiering, memory recommendation, presets written into `options.txt` without clobbering other settings, JVM flag heuristics. |
| Runtimes | Java 8/17/21 arm64 bundled from the pinned engine checkout, unpacked on first launch. |
| Engine | Vendored FoldCraftLauncher native + Java bridge (`:fclengine`), launch plan -> JVM argv (tested), preflight checks, `:game` process activity with touch/keyboard/mouse input. Unbuilt, unrun. |

## Diagnostics
Tune > Logs and Tune > Device diagnostics; every launch records real stages and a crash report. See `docs/LOGGING.md`, `docs/CRASH_REPORTS.md`, `docs/TROUBLESHOOTING.md`, `docs/RUNTIME.md`, `docs/KNOWN_LIMITATIONS.md`.

## Build
Requires JDK 17 and the Android SDK (platform 35).
```
./scripts/fetch-engine.sh && ./scripts/prepare-engine-assets.sh   # pinned engine source + runtime inputs
./gradlew testDebugUnitTest assembleDebug                           # needs NDK 27.0.12077973 + CMake 3.22.1
```
CI: `.github/workflows/android.yml` runs tests, lint and `assembleDebug` and uploads the APK; `release.yml` builds a release APK on `v*` tags.

### Secrets (all optional)
| Name | Purpose |
|---|---|
| `NARO_MS_CLIENT_ID` | Microsoft sign-in (see `docs/MICROSOFT_AUTH.md`) |
| `NARO_KEYSTORE_BASE64`, `NARO_KEYSTORE_PASSWORD`, `NARO_KEY_ALIAS`, `NARO_KEY_PASSWORD` | Release signing. Without them the release APK is signed with the debug key and is not suitable for distribution. |

## Layout
`core/` paths, hashing, safe paths, errors · `data/` Room, DataStore, Keystore · `network/` HTTP · `launcher/{versions,downloads,runtime,accounts,customization,mods,performance,engine}` domain logic · `ui/` Compose screens. Dependency wiring is a plain `AppContainer` (no DI framework). See `docs/ARCHITECTURE.md`.

## Design (2.0)
Landscape-first navigation rail, dark/light/system themes, Downloads and Accounts destinations, configurable download concurrency. Green-black ink surfaces, warm paper text, a single ember accent, cut-corner panels, monospace for versions and sizes, segmented progress strips. System fonts only. Dark theme only for now; no light theme or dynamic colour.
