<div align="center">

# NARO Launcher

**A fast, lightweight, landscape-first Android launcher for Minecraft: Java Edition**  
Powered by **NARO ENGINE** · Developed by **NARO STUDIOS**

[![Android CI](https://github.com/syedabran76-art/Naro-Launcher/actions/workflows/android.yml/badge.svg)](https://github.com/syedabran76-art/Naro-Launcher/actions/workflows/android.yml)
[![Release](https://img.shields.io/github/v/release/syedabran76-art/Naro-Launcher?color=white&label=Release)](https://github.com/syedabran76-art/Naro-Launcher/releases/latest)
![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(ARM64--v8a)-3DDC84?logo=android&logoColor=white)
![Architecture](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white)
![License](https://img.shields.io/badge/License-GPL--3.0%20%2F%20LGPL--3.0-FFFFFF)

*Not an official Minecraft product. Not approved by or associated with Mojang Studios or Microsoft Corporation.*

</div>

---

## Download

- **Latest Release:** [**NARO Launcher v0.1.0**](https://github.com/syedabran76-art/Naro-Launcher/releases/latest) (`arm64-v8a` APK + `SHA256SUMS.txt`)
- **Development Builds:** Download `naro-launcher-debug-apk` from [**GitHub Actions (`Android CI`)**](https://github.com/syedabran76-art/Naro-Launcher/actions/workflows/android.yml)

---

## Overview

**NARO Launcher** is built in Kotlin and Jetpack Compose for a clean, landscape-first handheld experience, backed by **NARO ENGINE** (`:naro-engine`) — a lightweight, high-FPS execution layer combining NARO STUDIOS' Kotlin pipeline with the [PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher) / [Amethyst-Android](https://github.com/AngelAuraMC/Amethyst-Android) (`LGPL-3.0`) C11/JNI native engine running in an isolated `:game` process.

### Key Capabilities

| Area | Details |
| --- | --- |
| **Interface** | Landscape-first monochrome black & white UI inspired by Zalith Launcher, compact top navigation bar, Play hub, task drawer, hidden system bars, and responsive phone/tablet layouts. |
| **Execution Engine** | Isolated `:game` process with `libpojavexec.so`, `libexithook.so`, `libpojavexec_awt.so`, `libglxshim.so`, `ByteHook 1.0.10`, G1GC frame-time tuning (`35ms` target), and `MAX_PRIORITY` render-thread scheduling. |
| **Renderers** | **MobileGlues (`V2.0.1.1`)**, **GL4ES (`libgl4es_114.so` + `libshaderconv.so`)**, and **ANGLE (`libGLESv2_angle.so` + `libEGL_angle.so`)** **bundled in APK**; `.apk`/`.zip`/`.so` plugin import & Android 11–16 APK plugin discovery; zero-VSync & shader-cache optimizations across all renderers. |
| **Java Runtimes** | Bundled Android ARM64 **OpenJDK 8, 17, and 21** (extracted on first launch) plus **Java 25** support, automatic version matching, SHA-256 verification, and `.tar.xz`/`.zip` archive import. |
| **Versions & Mods** | Mojang v2 manifest with offline cache, `os.version` rule matching, HTTP `Range` resume, SHA-1 launch verification, **Fabric** & **Quilt** loaders, and **Modrinth v2** browser with filters, pagination, recursive transitive dependency resolution, and `.jar` import. |
| **Accounts** | Vanilla-compatible **Offline** profiles (UUIDv3) and **Microsoft** OAuth2 device-code -> Xbox Live -> XSTS -> Minecraft Services authentication with Android Keystore encryption. |
| **Controls & Input** | Universal control importer (**Zalith 1 & 2, PojavLauncher, Amethyst, FCL, Boat, and NARO** JSONs with `dynamicX`/`dynamicY` math expressions, special keys, multi-key combos, drawers, and swipeable buttons), drag-to-edit HUD, 8-way Virtual Joystick, auto-toggling Virtual Mouse Pointer, IME chat input, captured mouse look, and gamepad support. |
| **Storage & Console** | Shared `/storage/emulated/0/NaroLauncher` game directory (with `NaroDocumentsProvider` & built-in File Manager), monochrome live launch console, persistent `"Game is running"` notification with quick **Terminate**, and crash report export. |

---

## System Requirements

| Component | Requirement |
| --- | --- |
| **Android OS** | Android 8.0+ (API 26+, tested up to Android 16) |
| **CPU ABI** | ARM64 (`arm64-v8a`) |
| **Graphics** | OpenGL ES 3.0+ (OpenGL ES 3.2 recommended) |
| **Memory** | 4 GB RAM or higher recommended |

---

## Quick Start

1. **Install** the APK from [**Releases**](https://github.com/syedabran76-art/Naro-Launcher/releases/latest) on an ARM64 Android device.
2. **First-Run Setup:** Bundled Java 8/17/21 runtimes and MobileGlues / GL4ES / ANGLE renderers are ready out of the box.
3. **Accounts:** Add an **Offline** or **Microsoft** profile in **Accounts**.
4. **Controls (Optional):** Use the built-in layout or import any Zalith / Pojav / FCL `.json` control pack in **Control Layouts**.
5. **Play:** Install a Minecraft version in **Versions**, select it on **Home**, and tap **Launch Game**.

---

## Building from Source

Requires **JDK 17**, **Android SDK (Platform 35)**, **NDK `27.0.12077973`**, and **CMake `3.22.1`**.

```bash
./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug assembleRelease
```

### Optional Build Secrets

| Variable | Purpose |
| --- | --- |
| `NARO_MS_CLIENT_ID` | Microsoft Entra client ID for Microsoft sign-in (see [`docs/MICROSOFT_AUTH.md`](docs/MICROSOFT_AUTH.md)) |
| `NARO_KEYSTORE_PATH` / `NARO_KEYSTORE_BASE64`, `NARO_KEYSTORE_PASSWORD`, `NARO_KEY_ALIAS`, `NARO_KEY_PASSWORD` | Release APK signing |

---

## Current Limitations

- **Forge / NeoForge:** On-device installer execution is not implemented yet.
- **Legacy Pre-1.7 Versions:** Legacy virtual asset layouts are not supported.

---

## Documentation & Licensing

- [`docs/ENGINE.md`](docs/ENGINE.md) · [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) · [`naro-engine/README.md`](naro-engine/README.md)
- [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) · [`CONTRIBUTING.md`](CONTRIBUTING.md) · [`SECURITY.md`](SECURITY.md)

Licensed under [`LICENSE`](LICENSE) (`GPL-3.0`), with native execution engine components under [`LICENSE.LGPL-3.0`](LICENSE.LGPL-3.0) (`LGPL-3.0`).
