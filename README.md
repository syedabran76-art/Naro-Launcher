# NARO Launcher

An original Android launcher for Minecraft: Java Edition, powered by **NARO ENGINE** (Developed by **NARO STUDIOS** · A product of **NARO STUDIOS**). Kotlin, Jetpack Compose, Room, WorkManager, NDK C11.

> Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.

**Read [`docs/ENGINE.md`](docs/ENGINE.md) and [`naro-engine/README.md`](naro-engine/README.md)** for engine architecture and external runtime requirements.

## What is implemented
| Area | Implementation |
|---|---|
| Engine (`:naro-engine`) | PojavLauncher / Amethyst-Android (`LGPL-3.0`) native JNI execution (`libpojavexec.so`, `libexithook.so`, `VMLauncher`, `JREUtils`, `CallbackBridge`, `ByteHook`), `android_update_LD_LIBRARY_PATH`, ELF64 ARM64 verification. |
| Versions | Mojang v2 manifest (cached for offline), version JSON with `inheritsFrom`, libraries, asset index and objects. Parallel downloads with HTTP `Range` resumption, SHA-1/SHA-512 verification, atomic `.part` renames. |
| Loaders | Fabric and Quilt profiles from their meta APIs. Forge/NeoForge require on-device installer execution. |
| Profiles & Auth | Offline profiles with vanilla-compatible UUIDv3. Microsoft OAuth2 device-code -> Xbox Live -> XSTS -> Minecraft Services (needs `NARO_MS_CLIENT_ID`). Tokens encrypted with Android Keystore. |
| Style | Skin and cape import with dimension validation, legacy 64x32 conversion, flat texture preview, slim/classic, Mojang skin upload and cape activation for Microsoft profiles. |
| Mods | Modrinth v2 search, compatibility filtering (version + loader), transitive required-dependency resolution, SHA-512 verification. |
| Input & Rendering | Customizable drag-to-edit touch layout, hotbar 1–9 strip, virtual keyboard (IME), gamepad/joystick support, resolution scaling, MobileGlues (default GLES 3.2) / GL4ES / ANGLE / Custom GL, C11 EGL + GLFW bridge, performance HUD. |
| Runtimes & LWJGL3 | On-demand SHA-256 download or `.tar.xz`/`.zip` import for Android ARM64 Java 8/17/21, MobileGlues V2.0.1.1, and Android LWJGL 3.3.3 (8 JARs + 8 ARM64 `.so` libs including OpenAL Soft) in **Tune**. |

## Build
Requires JDK 17, Android SDK (platform 35), NDK 27.0.12077973, and CMake 3.22.1.
```
./gradlew testDebugUnitTest assembleDebug
```
CI: `.github/workflows/android.yml` runs tests, lint and `assembleDebug` and uploads the APK; `release.yml` builds a release APK on `v*` tags.

### Secrets (all optional)
| Name | Purpose |
|---|---|
| `NARO_MS_CLIENT_ID` | Microsoft sign-in (see `docs/MICROSOFT_AUTH.md`) |
| `NARO_KEYSTORE_BASE64`, `NARO_KEYSTORE_PASSWORD`, `NARO_KEY_ALIAS`, `NARO_KEY_PASSWORD` | Release signing. Without them the release APK is signed with the debug key and is not suitable for distribution. |

## Layout
`core/` paths, hashing, safe paths, errors · `data/` Room, DataStore, Keystore · `network/` HTTP · `launcher/{versions,downloads,runtime,accounts,customization,mods,performance,engine}` domain logic · `ui/` Compose screens. Dependency wiring is a plain `AppContainer` (no DI framework). See `docs/ARCHITECTURE.md`.

## Design
Green-black ink surfaces, warm paper text, a single ember accent, cut-corner panels, monospace for versions and sizes, segmented progress strips. System fonts only. Dark theme only for now; no light theme or dynamic colour.
