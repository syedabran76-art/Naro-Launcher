# Architecture

- **Two-module Gradle structure**: `:app` (Jetpack Compose UI, Room database, DataStore settings, WorkManager downloads, isolated `:game` `GameActivity`) and `:naro-engine` (independent Kotlin + C11/JNI engine `libnaroengine.so`, developed by NARO STUDIOS).
- **C11/JNI native bridge (`naro-engine/src/main/cpp`)**:
  - `naro_jre_bridge.c`: `JLI_Launch` JVM startup, `setenv`, `chdir`, `dlopen` (`RTLD_GLOBAL | RTLD_NOW`) with `dlerror()` capture, pipe-based stdout/stderr capture.
  - `naro_surface_bridge.c`: Thread-safe `ANativeWindow` retention (`ANativeWindow_acquire`/`release`) and surface generation tracking across orientation changes/pause/resume.
  - `naro_egl_bridge.c`: Real Android EGL 1.4/1.5 context/surface creation, renderer symbol resolution, automatic stale-surface recovery, and clean graphics shutdown.
  - `naro_glfw_bridge.c`: C11 Android GLFW + `CallbackBridge` JNI and event-pumping layer connecting `naro_input_bridge.c` events to LWJGL3 callbacks.
- **State**: Room is the single source of truth for installed versions, instances, mods, accounts, capes, and download progress. Settings and per-instance Java overrides live in DataStore.
- **Security**: remote filenames pass `SafePath`; archive entries are path-traversal and symlink-escape checked; downloads are SHA-1/SHA-256/SHA-512 verified; tokens are Android Keystore-encrypted; backup is disabled.
- **Process model**: Minecraft runs in the isolated `:game` process so a JVM or native crash cannot bring down the launcher UI.
