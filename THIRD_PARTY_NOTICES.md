# Third-Party Notices & Licensing

NARO Launcher uses NARO STUDIOS' UI, launcher orchestration, account/version/mod management, and diagnostics (`:app`), powered by the PojavLauncher / Amethyst-Android native execution engine (`:naro-engine/src/main/jni_pojav`, LGPL-3.0) for Android Minecraft: Java Edition execution.

---

## 1. LGPL-3.0 Execution Engine (PojavLauncher / Amethyst-Android)

The native C execution engine and JNI bridge classes in `:naro-engine` are derived from:
- **PojavLauncher**: https://github.com/PojavLauncherTeam/PojavLauncher (LGPL-3.0)
- **Amethyst-Android** (successor to PojavLauncher): https://github.com/AngelAuraMC/Amethyst-Android (LGPL-3.0)

Full license text: [`LICENSE.LGPL-3.0`](LICENSE.LGPL-3.0) and [`naro-engine/src/main/jni_pojav/LICENSE`](naro-engine/src/main/jni_pojav/LICENSE).

### Imported / Adapted Native & JNI Components
All original copyright headers are preserved in each source file:

- `naro-engine/src/main/jni_pojav/jre_launcher.c` — OpenJDK `JLI_Launch` bridge & `SIGABRT` waiter (Oracle GPLv2+CE / PojavLauncherTeam / AngelAuraMC LGPL-3.0)
- `naro-engine/src/main/jni_pojav/utils.c`, `utils.h`, `log.h`, `global_state.h`, `bigcoreaffinity.c` — `android_update_LD_LIBRARY_PATH`, `dlopen`, `chdir`, JNI utilities (LGPL-3.0)
- `naro-engine/src/main/jni_pojav/environ/environ.c`, `environ.h` — Shared native execution state & input buffers (LGPL-3.0)
- `naro-engine/src/main/jni_pojav/stdio_is.c`, `stdio_is.h` — Real-time stdout/stderr pipe logger & nominal exit trap (LGPL-3.0)
- `naro-engine/src/main/jni_pojav/egl_bridge.c` — EGL/GL/OSMesa context bridge & surface setup (`pojavInit`, `pojavCreateContext`, `pojavMakeCurrent`, `pojavSwapBuffers`, `pojavTerminate`) (LGPL-3.0)
- `naro-engine/src/main/jni_pojav/ctxbridges/gl_bridge.c`, `gl_bridge.h`, `egl_loader.c`, `egl_loader.h`, `loader_dlopen.c`, `loader_dlopen.h`, `osm_bridge.c`, `osm_bridge.h`, `osmesa_loader.c`, `osmesa_loader.h`, `swap_interval_no_egl.c`, `bridge_tbl.h`, `common.h` — Modular EGL/GLES/OSMesa context & symbol loaders (LGPL-3.0)
- `naro-engine/src/main/jni_pojav/input_bridge_v3.c` — LWJGL3/GLFW input, key, char, pointer, scroll, grab, and gamepad bridge (LGPL-3.0)
- `naro-engine/src/main/jni_pojav/jvm_hooks/lwjgl_dlopen_hook.c`, `java_exec_hooks.c`, `emui_iterator_fix_hook.c`, `jvm_hooks.h` — HotSpot JNI hooks for LWJGL `ndlopen` and `ProcessImpl.forkAndExec` (LGPL-3.0)
- `naro-engine/src/main/jni_pojav/native_hooks/exit_hook.c`, `chmod_hook.c`, `dlopen_hook.c`, `sdl_hook.c`, `native_hooks.h` — ByteHook PLT hooks for clean `exit()` / `atexit()` capture and `dlopen` redirection (LGPL-3.0)
- `naro-engine/src/main/jni_pojav/awt_bridge.c`, `awt_xawt/xawt_fake.c`, `driver_helper/glxshim/glxshim.c` — AWT headless bridge and GLX shim (LGPL-3.0)
- `naro-engine/src/main/java/com/oracle/dalvik/VMLauncher.java` — JNI `launchJVM` entrypoint
- `naro-engine/src/main/java/net/kdt/pojavlaunch/utils/JREUtils.java` — Native loader, `setLdLibraryPath`, `initializeHooks`, `setupBridgeWindow`, `setupExitMethod` bridge
- `naro-engine/src/main/java/net/kdt/pojavlaunch/Logger.java`, `ExitActivity.java`, `CriticalNativeTest.java` — Native stdio/exit/CriticalNative callbacks wired to NARO Launcher
- `naro-engine/src/main/java/org/lwjgl/glfw/CallbackBridge.java` — Android LWJGL3/GLFW input & grab bridge (LGPL-3.0)

Under LGPL-3.0, users may inspect, modify, and relink the shared native libraries (`libpojavexec.so`, `libexithook.so`, `libpojavexec_awt.so`, `libawt_xawt.so`, `libglxshim.so`) against NARO Launcher.

---

## 2. Compiled Android & Library Dependencies

| Component | Version / Source | License | Use |
| --- | --- | --- | --- |
| AndroidX, Jetpack Compose, Room, DataStore, WorkManager, Lifecycle | Google Jetpack | Apache-2.0 | Android app framework and UI |
| Kotlin, kotlinx-coroutines, kotlinx-serialization | JetBrains | Apache-2.0 | Language and async/JSON runtime |
| OkHttp / Okio | Square | Apache-2.0 | HTTP networking and downloads |
| Coil (`coil-compose`) | Coil | Apache-2.0 | Image loading and caching |
| Apache Commons Compress | Apache | Apache-2.0 | `.tar` / `.zip` archive extraction |
| XZ for Java (`org.tukaani:xz`) | Tukaani | Public Domain (0BSD) | `.tar.xz` decompression |
| ByteHook (`com.bytedance:bytehook`) | `1.0.10` | MIT | Android PLT hook library used by `libexithook.so` |
| **Zalith Launcher 2** UI patterns (`ScalingActionButton`, `TextRailItem`, `BackgroundCard`, 70/30 landscape layout) | https://github.com/ZalithLauncher/ZalithLauncher2 | GPL-3.0 | Landscape Jetpack Compose UI design, press-scale buttons, and animated navigation rail |

---

## 3. Bundled ARM64 Renderer Libraries (Included in APK)

Pre-packaged in `naro-engine/src/main/jniLibs/arm64-v8a/` (sourced from [ZalithLauncher2](https://github.com/ZalithLauncher/ZalithLauncher2)):

| Component | Binary | License | Use |
| --- | --- | --- | --- |
| **GL4ES** | `libgl4es_114.so` — https://github.com/ptitSeb/gl4es | MIT | Bundled OpenGL 2.1 -> OpenGL ES 2/3 translator |
| **ANGLE** | `libGLESv2_angle.so`, `libEGL_angle.so` — Google ANGLE | BSD-3-Clause | Bundled EGL / OpenGL ES 3 layer |
| **ShaderConv** | `libshaderconv.so` | MIT | Bundled GLSL shader conversion companion library |

---

## 4. Externally Downloaded or User-Supplied Runtime Components (NOT Bundled in APK)

| Component | Version / Source | License | Verification / Status |
| --- | --- | --- | --- |
| OpenJDK 8 / 17 / 21 Android ARM64 (`jre8`, `jre17`, `jre21`) | `1.8.0_482`, `17.0.19`, `21.0.1` — https://github.com/AngelAuraMC/angelauramc-openjdk-build | GPL-2.0 with Classpath Exception | On-demand download with SHA-256 + ELF64 AArch64 + Bionic verification |
| **MobileGlues** (`libmobileglues.so`) — **Default renderer** | `V2.0.1.1` — https://github.com/MobileGL-Dev/MobileGlues-release | LGPL-2.1 | On-demand download with SHA-256 + ELF64 AArch64 Bionic verification |
| **Android LWJGL 3.3.3** (8 JARs + 7 ARM64 `.so` libs) | `3.3.3` — https://github.com/AngelAuraMC/Amethyst-Android (`1.1.7`, upstream https://github.com/LWJGL/lwjgl3) | BSD-3-Clause (`libfreetype`: FTL / GPL-2.0) | On-demand download with per-file SHA-256 + ELF64 AArch64 Bionic verification |
| **OpenAL Soft** (`libopenal.so`) | `1.1.7` — https://github.com/kcat/openal-soft | LGPL-2.1 | On-demand download with SHA-256 + ELF64 AArch64 Bionic verification |

Minecraft is a trademark of Mojang Studios / Microsoft Corporation. NARO Launcher does not distribute Minecraft game files; all game files are downloaded from Mojang's official servers by the user's device.
