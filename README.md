<div align="center">

# NARO Launcher

**A modern, landscape-first Android launcher for Minecraft: Java Edition**  
Powered by **NARO ENGINE** · Developed by **NARO STUDIOS**

[![Android CI](https://github.com/syedabran76-art/Naro-Launcher/actions/workflows/android.yml/badge.svg)](https://github.com/syedabran76-art/Naro-Launcher/actions/workflows/android.yml)
![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(ARM64--v8a)-3DDC84?logo=android&logoColor=white)
![Architecture](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white)
![License](https://img.shields.io/badge/License-GPL--3.0%20%2F%20LGPL--3.0-FF7A3D)

*Not an official Minecraft product. Not approved by or associated with Mojang Studios or Microsoft Corporation.*

</div>

---

> **Pre-Release Notice**  
> Public GitHub Releases are **not published yet** while physical-device verification is being finalized.  
> Developers and testers can download the latest automated Debug APK (`naro-launcher-debug-apk`) from [**GitHub Actions (`Android CI`)**](https://github.com/syedabran76-art/Naro-Launcher/actions/workflows/android.yml).

---

## Overview

**NARO Launcher** is built in Kotlin and Jetpack Compose for a responsive, landscape-first handheld experience, backed by **NARO ENGINE** (`:naro-engine`) — a modular execution layer combining NARO STUDIOS' Kotlin pipeline with the [PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher) / [Amethyst-Android](https://github.com/AngelAuraMC/Amethyst-Android) (`LGPL-3.0`) C11/JNI native engine running in an isolated `:game` process.

### Key Capabilities

| Area | Details |
| --- | --- |
| **Interface** | Landscape-first dark theme with orange accents, compact navigation rail, Play hub, task drawer, and responsive phone/tablet layouts. |
| **Execution Engine** | Isolated `:game` process with `libpojavexec.so`, `libexithook.so`, `libpojavexec_awt.so`, `libglxshim.so`, and `ByteHook 1.0.10`. |
| **Renderers** | **GL4ES** (`libgl4es_114.so` + `libshaderconv.so`) and **ANGLE** (`libGLESv2_angle.so` + `libEGL_angle.so`) **bundled in APK**; one-tap SHA-256-verified **MobileGlues (`V2.0.1.1`)** download; `.apk`/`.zip`/`.so` plugin import & Android 11–16 APK plugin discovery. |
| **Java Runtimes** | Android ARM64 **OpenJDK 8, 17, 21, and 25** with automatic version matching, SHA-256 verification, and `.tar.xz`/`.zip` archive import. |
| **Versions & Mods** | Mojang v2 manifest with offline cache, `os.version` rule matching, HTTP `Range` resume, SHA-1 launch verification, **Fabric** & **Quilt** loaders, and **Modrinth v2** search with transitive dependency resolution. |
| **Accounts** | Vanilla-compatible **Offline** profiles (UUIDv3) and **Microsoft** OAuth2 device-code -> Xbox Live -> XSTS -> Minecraft Services authentication with Android Keystore encryption. |
| **Controls & Input** | Drag-to-edit touch buttons, Zalith-style **8-way Virtual Joystick** (with auto-sprint), **Virtual Mouse Trackpad + Cursor**, hotbar strip (1–9), IME chat input, captured physical mouse look, gamepad, and resolution scaling. |
| **Live Console & Logs** | Real-time streaming JVM & Minecraft stdout/stderr overlay, stage timeline, severity/source filters, search, copy, and crash report export. |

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

1. **Install** the APK on an ARM64 Android device.
2. **Java Runtimes:** Install **Java 21** (Minecraft 1.20.5–1.21.x), **Java 17** (1.17–1.20.4), **Java 8** (1.7–1.16.5), or **Java 25** (26.x+).
3. **Renderers & LWJGL:** **GL4ES** and **ANGLE** are pre-bundled; download **MobileGlues** (recommended for 1.17+) and **Android LWJGL 3.3.3** in **Renderers**.
4. **Accounts:** Add an **Offline** or **Microsoft** profile in **Accounts**.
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

- **Physical-Device Gameplay:** Automated CI verifies unit tests, Android Lint, ARM64 native compilation, Debug APK, and minified Release APK builds; full end-to-end gameplay verification on target ARM64 hardware is ongoing.
- **Forge / NeoForge:** On-device installer execution is not implemented yet.
- **Legacy Pre-1.7 Versions:** Legacy virtual asset layouts are not supported.

---

## Documentation & Licensing

- [`docs/ENGINE.md`](docs/ENGINE.md) · [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) · [`naro-engine/README.md`](naro-engine/README.md)
- [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) · [`CONTRIBUTING.md`](CONTRIBUTING.md) · [`SECURITY.md`](SECURITY.md)

Licensed under [`LICENSE`](LICENSE) (`GPL-3.0`), with native execution engine components under [`LICENSE.LGPL-3.0`](LICENSE.LGPL-3.0) (`LGPL-3.0`).
