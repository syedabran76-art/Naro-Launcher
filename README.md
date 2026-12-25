# NARO Launcher

**An original Android launcher for Minecraft: Java Edition**, powered by **NARO ENGINE** and developed by **NARO STUDIOS**.

[![Android CI](https://github.com/syedabran76-art/Naro-Launcher/actions/workflows/android.yml/badge.svg)](https://github.com/syedabran76-art/Naro-Launcher/actions/workflows/android.yml)
![Platform](https://img.shields.io/badge/Android-ARM64--v8a-3DDC84?logo=android&logoColor=white)
![License](https://img.shields.io/badge/License-GPL--3.0%20%2F%20LGPL--3.0-orange)

> **Disclaimer:** Not an official Minecraft product. Not approved by or associated with Mojang Studios or Microsoft Corporation.

---

## Status

> **Pre-Release:** Official GitHub Releases are **not published yet**.  
> While final device testing is underway, you can download the latest automated **Debug APK** from the [**GitHub Actions (`Android CI`)**](https://github.com/syedabran76-art/Naro-Launcher/actions/workflows/android.yml) workflow artifacts (`naro-launcher-debug-apk`).

---

## Features

- **Landscape-First Launcher UI**: Modern dark interface with orange accents designed for phones and tablets, featuring a compact navigation rail, Play hub, task drawer, and responsive screens.
- **NARO ENGINE Execution Stack**: Built on a modular Kotlin + C11/JNI architecture (`:naro-engine`) powered by the PojavLauncher / Amethyst-Android (`LGPL-3.0`) native runtime (`libpojavexec.so`, `libexithook.so`, `ByteHook`), isolated in a dedicated `:game` process.
- **Ready-to-Use & Modular Renderers**:
  - **GL4ES** (`libgl4es_114.so` + `libshaderconv.so`) and **ANGLE** (`libGLESv2_angle.so` + `libEGL_angle.so`) are **bundled directly in the APK**.
  - **MobileGlues (`V2.0.1.1`)** (recommended for Minecraft 1.17–1.21+) is available via one-tap SHA-256-verified download in **Renderers**.
  - Supports importing custom ARM64 renderer plugins (`.apk`, `.zip`, `.so`).
- **Multi-Version Java Runtimes (ARM64)**: Supports **Java 8**, **Java 17**, and **Java 21** with automatic version selection per Minecraft release, SHA-256-verified downloads, and `.tar.xz` / `.zip` archive import.
- **Versions & Modding**:
  - Official Mojang v2 manifest with offline cache, `inheritsFrom` resolution, parallel downloads with HTTP `Range` resume, and SHA-1 integrity checks.
  - **Fabric** and **Quilt** loader installation.
  - **Modrinth v2** integration with version/loader compatibility filtering, transitive dependency resolution, and SHA-512 verification.
- **Accounts & Profiles**:
  - **Offline profiles** with vanilla-compatible UUIDv3 generation.
  - **Microsoft authentication** (OAuth2 device-code -> Xbox Live -> XSTS -> Minecraft Services) with Android Keystore token encryption.
  - Skin and cape import, 64×32 legacy conversion, and texture preview.
- **Controls & Live Launch Console**:
  - Customizable drag-to-edit touch controls, hotbar strip (1–9), virtual keyboard (IME), hardware keyboard/mouse, and gamepad/joystick support.
  - Real-time streaming JVM & Minecraft console overlay with stage tracking, severity filters, search, copy, and crash report export.

---

## System Requirements

| Requirement | Minimum / Target |
| --- | --- |
| **OS** | Android 8.0+ (tested up to Android 16) |
| **Architecture** | ARM64 (`arm64-v8a`) |
| **Graphics** | OpenGL ES 3.0+ (OpenGL ES 3.2 recommended) |
| **RAM** | 4 GB+ recommended |

---

## Quick Start

1. Install the APK on your ARM64 Android device.
2. Open **Java Runtimes** and install the required runtime (**Java 21** for Minecraft 1.20.5–1.21+, **Java 17** for 1.17–1.20.4, **Java 8** for older versions).
3. Open **Renderers** (GL4ES and ANGLE are pre-bundled; download **MobileGlues** for best Minecraft 1.21+ compatibility and install **Android LWJGL 3.3.3** when prompted).
4. Add an **Offline** or **Microsoft** account in **Accounts**.
5. Download a Minecraft version in **Versions**, select it on **Home**, and tap **Play**.

---

## Building from Source

Requires **JDK 17**, **Android SDK (Platform 35)**, **NDK `27.0.12077973`**, and **CMake `3.22.1`**.

```bash
./gradlew --no-daemon testDebugUnitTest assembleDebug
```

- **CI (`.github/workflows/android.yml`)**: Runs unit tests, Android Lint, ARM64 native build, and uploads `naro-launcher-debug-apk`.
- **Release (`.github/workflows/release.yml`)**: Builds a release APK on `v*` tags.

### Optional Build Secrets

| Secret | Purpose |
| --- | --- |
| `NARO_MS_CLIENT_ID` | Microsoft OAuth2 client ID (see [`docs/MICROSOFT_AUTH.md`](docs/MICROSOFT_AUTH.md)) |
| `NARO_KEYSTORE_BASE64`, `NARO_KEYSTORE_PASSWORD`, `NARO_KEY_ALIAS`, `NARO_KEY_PASSWORD` | Release APK signing |

---

## Documentation & Project Structure

- [`docs/ENGINE.md`](docs/ENGINE.md) — NARO ENGINE architecture and runtime requirements
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — Application modules and data flow
- [`naro-engine/README.md`](naro-engine/README.md) — Engine module layout
- [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) — Third-party libraries, attribution, and licenses
- [`CONTRIBUTING.md`](CONTRIBUTING.md) & [`SECURITY.md`](SECURITY.md)

---

## Licensing

NARO Launcher is licensed under [`LICENSE`](LICENSE) (`GPL-3.0`), with native execution engine components in `:naro-engine/src/main/jni_pojav` licensed under [`LICENSE.LGPL-3.0`](LICENSE.LGPL-3.0) (`LGPL-3.0`). See [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) for complete attribution.
