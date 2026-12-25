# NARO ENGINE

**Developed by NARO STUDIOS** · **A product of NARO STUDIOS**

NARO Launcher uses **NARO ENGINE** (`:naro-engine`), combining NARO STUDIOS' Kotlin launcher engine orchestration with the PojavLauncher / Amethyst-Android (`LGPL-3.0`) native C11/JNI execution layer (`naro-engine/src/main/jni_pojav/`). All FoldCraftLauncher (`:fclengine`, `engine/FCL_PIN`, `scripts/fetch-engine.sh`, `scripts/prepare-engine-assets.sh`) code has been removed.

## Renderers

- **Default backend:** `RendererBackend.MOBILEGLUES` (`libmobileglues.so`, `V2.0.1.1` from `MobileGL-Dev/MobileGlues-release`, `LGPL-2.1`, downloaded on-demand with SHA-256 verification). Targets OpenGL ES 3.2 with OpenGL 4.x / 3.3 Core translation for Minecraft 1.17–1.21+.
- **Bundled backends (included in APK `jniLibs/arm64-v8a/`):**
  - **GL4ES** (`libgl4es_114.so` + `libshaderconv.so`, MIT) — OpenGL 2.1 -> GLES 2/3 translator for Minecraft 1.8–1.16.5 or fallback.
  - **ANGLE** (`libGLESv2_angle.so` + `libEGL_angle.so`, BSD-3-Clause) — Google ANGLE EGL/GLES3 implementation.
- **Extensible plugins:** Supports importing `.apk`, `.zip`, or `.so` ARM64 renderer plugins and discovering installed FCL/Zalith renderer plugin APKs.

## Native Execution & Android LWJGL 3.3.3 Stack (`LGPL-3.0`)

- **Native shared libraries (`naro-engine/src/main/jni_pojav/`):** Built with NDK/CMake (`arm64-v8a`) and ByteHook 1.0.10: `libpojavexec.so`, `libexithook.so`, `libglxshim.so`, `libpojavexec_awt.so`, and `libawt_xawt.so`.
  - `egl_bridge.c` + `ctxbridges/` (`gl_bridge.c`, `egl_loader.c`, `osm_bridge.c`) manage `ANativeWindow`, EGL/GLES context creation, surface recreation, and clean `shutdownGraphics()` cleanup.
  - `input_bridge_v3.c` + `org.lwjgl.glfw.CallbackBridge` dispatch keys, full Unicode code points, pointer/relative look, mouse buttons, scroll, and gamepad input.
  - `jre_launcher.c` + `utils.c` + `stdio_is.c` handle tracked `dlopenHandle`/`closeDl`/`getLastError()`, `JLI_Launch` JVM startup, and `pipe`/`dup2` stdio capture.
- **Verified Android LWJGL 3.3.3 catalog (`LwjglCatalog` + `LwjglManager`):** One-tap SHA-256-verified download (or manual `.zip` import) of all 8 LWJGL 3.3.3 JARs and matching ARM64 `.so` libraries (`liblwjgl.so`, `liblwjgl_opengl.so`, `liblwjgl_stb.so`, `liblwjgl_tinyfd.so`, `libfreetype.so`, `liblwjgl_nanovg.so`, `liblwjgl_vma.so`, and `libopenal.so`).

## 12-Step Launch Pipeline (`LaunchPipeline.kt`)

1. Validate selected Minecraft installation (`client.jar` and version JSON)
2. Validate Android ARM64 Java runtime compatibility (Java 8 / 17 / 21, honoring per-instance override)
3. Resolve required libraries (with desktop `org.lwjgl` / `jinput` artifacts excluded)
4. Verify downloaded assets against the asset index (full SHA-1 verification in Diagnostics and Versions > Verify)
5. Validate all 4 required native bridge libraries (`libpojavexec.so`, `libexithook.so`, `libpojavexec_awt.so`, `libbytehook.so`), **selected** ARM64 renderer library, and complete Android LWJGL 3.3.3
6. Construct the Java classpath
7. Generate JVM arguments (`JvmArgBuilder`, including `-Djava.home`, `-Dorg.lwjgl.librarypath`, `-Dorg.lwjgl.opengl.libname`, `-Dorg.lwjgl.openal.libname`, `-Dglfwstub.initEgl=false`, `-Djdk.lang.Process.launchMechanism=FORK`)
8. Generate Minecraft game arguments (`LaunchPlanBuilder`)
9. Configure backend-specific environment variables (`HOME`, `JAVA_HOME`, `LD_LIBRARY_PATH`, `RendererCatalog.envFor`)
10. Start process stage (`START_PROCESS`), redirect `stdout`/`stderr` (`CAPTURE_LOGS`), `dlopen` renderer/EGL + optional `libopenal.so` with `dlerror()` diagnostics, and start the JVM via `VMLauncher.launchJVM` (`JLI_Launch`) in `:game`
11. Monitor process exit and cleanly call `nativeShutdownGraphics()` + `nativeCloseDl()` on exit
12. Capture stdout/stderr logs and crash reports

## Remaining Verification & Limitations

- **Physical Android ARM64 gameplay test:** Must be executed on real hardware (OPPO CPH2823 / Android 16 / Mali-G57 MC2) following `docs/DEVICE_TEST_PLAN.md`.
- **Forge / NeoForge installers:** Installer execution on an on-device JRE is not implemented yet.
- **Microsoft OAuth:** Requires `NARO_MS_CLIENT_ID` at build time (offline accounts work without it).
