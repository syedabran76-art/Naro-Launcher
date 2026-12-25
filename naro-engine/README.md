# NARO ENGINE

**Developed by NARO STUDIOS** · **A product of NARO STUDIOS**

NARO ENGINE (`:naro-engine`) is the Minecraft: Java Edition launcher engine for NARO Launcher on Android ARM64 (`arm64-v8a`), combining NARO STUDIOS' Kotlin orchestration layer with the PojavLauncher / Amethyst-Android (`LGPL-3.0`) native C/JNI execution engine. All FoldCraftLauncher (`:fclengine`) code, native libraries, and build scripts have been removed.

## Kotlin Architecture (`src/main/java/com/narostudios/engine/`)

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
| `natives/` | `NativeLibraryManager`, `LwjglManager`, `LwjglCatalog` (ARM64 ELF64 audit & SHA-256 verification) |
| `launch/` | `LaunchPipeline` (12-step pipeline), `LaunchPlanBuilder`, `JvmArgBuilder`, `NativeBridge` |
| `rendering/` | `RendererBackend`, `RendererManager`, `RendererCatalog`, `RendererPluginScanner`, `GlesCapabilityProbe` |
| `input/` | `TouchControlsView`, `ControlLayoutStore`, `KeycodeMapper`, `GlfwKeycodes` |
| `authentication/` | `MicrosoftAuthService` (OAuth2 device-code -> Xbox Live -> XSTS -> Minecraft Services) |
| `profiles/` | `ProfileManager`, `OfflineUuid` |
| `mods/` | `ModrinthService` (search, version/loader filtering, dependency resolution, SHA-512 verification) |

## Native Layer (`src/main/jni_pojav/`, `LGPL-3.0`)

Derived from [PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher) and [Amethyst-Android](https://github.com/AngelAuraMC/Amethyst-Android), built via NDK/CMake (`arm64-v8a`) with ByteHook 1.0.10 into `libpojavexec.so`, `libexithook.so`, `libglxshim.so`, `libpojavexec_awt.so`, and `libawt_xawt.so`:
- `jre_launcher.c`: `dlopen("libjli.so")` + `JLI_Launch` JVM startup and `SIGABRT` abort waiter
- `egl_bridge.c` & `ctxbridges/`: `ANativeWindow` lifecycle, EGL/GLES/OSMesa context bridges, and symbol resolution
- `input_bridge_v3.c`: LWJGL3/GLFW key, Unicode char, pointer, scroll, grab, and gamepad JNI bridge (`org.lwjgl.glfw.CallbackBridge`)
- `stdio_is.c`: Pipe-based `stdout`/`stderr` capture (`Logger`) and nominal exit trap (`ExitActivity`)
- `utils.c`: Tracked `dlopenHandle`/`closeDl`/`getLastError()`, `android_update_LD_LIBRARY_PATH`, `chdir`, and JNI helpers
- `native_hooks/`: ByteHook PLT hooks (`exit_hook.c`, `dlopen_hook.c`, `sdl_hook.c`, `chmod_hook.c`)
- `jvm_hooks/`: HotSpot JNI hooks (`lwjgl_dlopen_hook.c`, `java_exec_hooks.c`, `emui_iterator_fix_hook.c`)
- `awt_bridge.c`: Headless AWT bridge (`libpojavexec_awt.so`)

## Bundled & On-Demand Components

- **Bundled in APK (`src/main/jniLibs/arm64-v8a/`):** GL4ES (`libgl4es_114.so` + `libshaderconv.so`, MIT) and ANGLE (`libGLESv2_angle.so` + `libEGL_angle.so`, BSD-3-Clause).
- **On-Demand SHA-256 Downloads:**
  1. **Android ARM64 Java Runtime** (Java 8 / 17 / 21) via `JavaRuntimeManager`
  2. **MobileGlues (`V2.0.1.1`, `LGPL-2.1`)** via `RendererManager`
  3. **Android LWJGL 3.3.3** (8 JARs + 7 ARM64 `.so` libs) and **OpenAL Soft 1.1.7 (`LGPL-2.1`)** via `LwjglManager`
