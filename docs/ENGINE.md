# NARO ENGINE

**Developed by NARO STUDIOS** · **A product of NARO STUDIOS**

NARO Launcher uses **NARO ENGINE** (`:naro-engine`), an original, independently maintained Minecraft: Java Edition launcher engine built from scratch. All FoldCraftLauncher (`:fclengine`, `engine/FCL_PIN`, `scripts/fetch-engine.sh`, `scripts/prepare-engine-assets.sh`) code has been removed.

## Selected Default Renderer: MobileGlues (`LGPL-2.1`)
- **Default backend:** `RendererBackend.MOBILEGLUES` (`libmobileglues.so`, `V2.0.1.1` from `MobileGL-Dev/MobileGlues-release`).
- **Why MobileGlues:** Targets **OpenGL ES 3.2** (supported natively on OPPO CPH2823 / Mali-G57 MC2 / Android 16) with modern OpenGL 4.x / 3.3 Core translation required by Minecraft 1.17–1.21+. Verified pure Android Bionic ARM64 (`DT_NEEDED`: `libandroid.so`, `liblog.so`, `libm.so`, `libdl.so`, `libc.so`).
- **Alternative backends supported:** `GL4ES` (MIT, legacy MC 1.8–1.16.5), `ANGLE` (BSD-3-Clause), and `Custom libGL` — all pluggable via `RendererManager` and `RendererCatalog.envFor(...)`.

## Android LWJGL 3.3.3 & C11 EGL/GLFW Stack
- **C11 EGL + GLFW bridge (`libnaroengine.so`):** `naro_egl_bridge.c` and `naro_glfw_bridge.c` provide real Android EGL 1.4/1.5 context/surface creation, automatic surface recreation across pause/resume/orientation changes, renderer symbol resolution, and `org.lwjgl.glfw.GLFW` / `CallbackBridge` JNI + input pumping.
- **Verified Android LWJGL 3.3.3 catalog (`LwjglCatalog` + `LwjglManager`):** One-tap SHA-256-verified download (or manual `.zip` import) of all 8 LWJGL 3.3.3 JARs and matching ARM64 `.so` libraries (`liblwjgl.so`, `liblwjgl_opengl.so`, `liblwjgl_stb.so`, `liblwjgl_tinyfd.so`, `libfreetype.so`, `liblwjgl_nanovg.so`, `liblwjgl_vma.so`, and `libopenal.so`).

## 12-Step Launch Pipeline (`LaunchPipeline.kt`)
1. Validate selected Minecraft installation (`client.jar` and version JSON)
2. Validate Android ARM64 Java runtime compatibility (honors per-instance override; verified via `ElfInspector`, `libjli.so`/`libjava.so`/`libjvm.so`, and `release` version)
3. Resolve required libraries (with desktop `org.lwjgl` / `jinput` artifacts excluded)
4. Verify downloaded assets against the asset index (full SHA-1 verification in Diagnostics and Versions > Verify)
5. Validate native bridge (`libnaroengine.so`), **selected** ARM64 renderer library, AND complete Minecraft 1.21 LWJGL 3.3.3 (all required JARs + ARM64 `.so` natives)
6. Construct the Java classpath
7. Generate JVM arguments (`JvmArgBuilder`, including `-Dorg.lwjgl.librarypath`, `-Dorg.lwjgl.opengl.libname`, `-Dorg.lwjgl.openal.libname`, `-Dnaro.renderer`)
8. Generate Minecraft game arguments (`LaunchPlanBuilder`)
9. Configure backend-specific environment variables (`HOME`, `JAVA_HOME`, `LD_LIBRARY_PATH`, `RendererCatalog.envFor`)
10. `dlopen` renderer (aborting with exact `dlerror()` on failure) + optional `libopenal.so`, register renderer handle + ES target + display DPI, then start the JVM via `libnaroengine.so` (`JLI_Launch`) in `:game`
11. Monitor process exit, lifecycle (`onPause`/`onResume` audio pause + input queue clear), and cleanly call `nativeShutdownGraphics()` + `dlclose` on exit
12. Capture stdout/stderr logs and crash reports

## Remaining Verification & Limitations
- **Physical Android ARM64 gameplay test:** Must be executed on real hardware (OPPO CPH2823 / Android 16 / Mali-G57 MC2) following `docs/DEVICE_TEST_PLAN.md`.
- **Forge / NeoForge installers:** Installer execution on an on-device JRE is not implemented yet.
- **Microsoft OAuth:** Requires `NARO_MS_CLIENT_ID` at build time (offline accounts work without it).
