# NARO ENGINE

**Developed by NARO STUDIOS** · **A product of NARO STUDIOS**

NARO ENGINE is an original, independently developed Minecraft: Java Edition launcher engine for Android ARM64 (`arm64-v8a`), built specifically for NARO Launcher. All FoldCraftLauncher (FCL) code, native libraries, and build scripts have been removed.

## Architecture (`naro-engine/`)

| Package | Responsibility |
|---|---|
| `core/` | `NaroEngine` public API, `EngineBrand`, `EngineResult`, `Hashing`, `SafePath`, `ElfInspector` |
| `storage/` | `EnginePaths` canonical directory layout |
| `configuration/` | `EngineConfig`, `GameLaunchConfig` |
| `logging/` | `EngineLogger` with automatic token/secret redaction |
| `downloader/` | `ParallelDownloader` with HTTP `Range` resumption and SHA-1/256/512 verification |
| `versions/` | `VersionManager`, `VersionModels`, `VersionRules`, `VersionMerger` (Mojang v2, Fabric, Quilt) |
| `libraries/` | `LibraryResolver` (Maven coordinates, OS rules, desktop LWJGL exclusion) |
| `assets/` | `AssetManager` (asset index & content-addressed object downloads) |
| `runtime/` | `JavaRuntimeManager` (ARM64 ELF64 verification, `.tar.xz`/`.zip` extraction, version selection) |
| `natives/` | `NativeLibraryManager` (ARM64 ELF64 audit & safe native extraction) |
| `launch/` | `LaunchPipeline` (12-step pipeline), `LaunchPlanBuilder`, `JvmArgBuilder`, `NativeBridge` |
| `rendering/` | `RendererBackend`, `GlesCapabilityProbe` (EGL14/GLES20 capability detection) |
| `input/` | `TouchControlsView`, `ControlLayoutStore`, `KeycodeMapper`, `GlfwKeycodes` |
| `authentication/` | `MicrosoftAuthService` (OAuth2 device-code -> Xbox Live -> XSTS -> Minecraft Services) |
| `profiles/` | `ProfileManager`, `OfflineUuid` |
| `mods/` | `ModrinthService` (search, version/loader filtering, dependency resolution, SHA-512 verification) |

## Native Layer (`src/main/jni_pojav/`)

Built via NDK/CMake (`arm64-v8a`) with ByteHook 1.0.10: `libpojavexec.so`, `libexithook.so`, `libglxshim.so`, `libpojavexec_awt.so`, `libawt_xawt.so` (`LGPL-3.0`):
- `naro_surface_bridge.c`: `ANativeWindow` lifecycle & resize notifications
- `naro_input_bridge.c`: Thread-safe input event ring buffer (keys, chars, pointer, look delta, mouse, scroll)
- `naro_jre_bridge.c`: `dlopen("libjli.so")` + `JLI_Launch` JVM startup, `setenv`, `chdir`, `pipe`/`dup2` stdio capture

## External Runtime Requirements (Honest Blockers)

NARO ENGINE does **not** bundle proprietary or GPL-licensed third-party binaries. To actually render and play Minecraft Java Edition on an Android ARM64 device, the following external components must be provided on-device:
1. **Android ARM64 Java Runtime** (Java 8 / 17 / 21 `.tar.xz` or `.zip`), imported via **Tune > Java runtimes (ARM64)**.
2. **OpenGL-to-GLES Translation Library** (e.g., `libgl4es.so` / `libGLESv2_angle.so`) placed in `runtimes/natives/`.
3. **Android-adapted LWJGL3 JARs** in `runtimes/lwjgl/` (vanilla desktop LWJGL cannot run on Android).
4. **OpenAL Soft** (`libopenal.so`, optional for audio) in `runtimes/natives/`.
