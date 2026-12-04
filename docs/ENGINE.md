# Launch engine: decision, status, and the exact blocker

## Status (honest)
The FoldCraftLauncher engine **is now integrated into the Gradle project** as module `:fclengine`, but it has **never been compiled or run**: the authoring environment has no NDK, Gradle or device. The first compile happens in GitHub Actions; expect fixes. No game launch has been observed.

## What is integrated
| Piece | Where |
|---|---|
| Native bridge (CMake, NDK 27.0.12077973, arm64 only): `libpojavexec`, `libfcl`, `liblinkerhook`, `libandroidnsbypass`, `libawt_*` | `fclengine/src/main/cpp` (vendored; see `fclengine/UPSTREAM.md`) |
| Java bridge (`FCLBridge`, `CallbackBridge`, `VMLauncher`, keycodes) + NARO stubs for FCL app classes | `fclengine/src/main/java` |
| Launch sequence, JVM argv, env, library path, dlopen order | `com.narostudios.engine.FclEngine`, `EngineArgs` (argv builder is unit-tested: 5 tests pass in the stub harness) |
| Runtime unpacking: Java 8/17/21 arm64, patched LWJGL 3.3.3, JNA, wrapper | `EngineRuntime`, `scripts/prepare-engine-assets.sh` (verified to run against the pinned checkout: 90 MB, 45 files) |
| Renderer: GL4ES (+ANGLE libs), OpenAL Soft | prebuilt, copied from the pinned checkout |
| NARO `LaunchPlan` -> engine request | `GameActivity` builds `EngineLaunchRequest` from the plan; `LaunchController` verifies files/runtime/account, unpacks the runtime, then starts `GameActivity` |
| Surface/EGL | `SurfaceView` surface passed to `FCLBridge.execute` -> `CallbackBridge.setupBridgeWindow` |
| Input | `TouchControlsView` (movement pad, jump, sneak toggle, hit, use, inventory, chat, escape, hotbar scroll, look/menu pointer), hardware keyboard, mouse + pointer capture + scroll, Back = Escape |
| Crash isolation | `GameActivity` runs in the `:game` process; the process is killed after the result panel is dismissed; launcher UI unaffected. Failures show the real log tail. |

## Not implemented / known limits
- Controllers/gamepads: not wired (FCL's SDL3 path is stubbed out and reported unhandled).
- Renderer choice: GL4ES only (Holy-GL4ES supports up to 1.21.4 per upstream). No ANGLE/Zink/Vulkan selection UI.
- Control layout editor, FPS overlay, resolution scaling: not implemented.
- AWT/Caciocavallo assets are not bundled (not needed by vanilla 1.21.1); mods needing AWT may fail.
- Forge/NeoForge installers not implemented.
- Java 25 is bundled upstream but not packaged here; games requiring it are reported unavailable.

## Target and what must be tested on a device
First target: Minecraft **1.21.1 vanilla** (Java 21). Unverified assumptions to check against the first CI build and device run: CMake builds with the trimmed target list; `dalvik.annotation.optimization.CriticalNative` resolves from android.jar; prefab `bytehook`; JNI symbol binding; `mio.Wrapper` and the LWJGL jar order; whether `-Dglfwstub.*` / window-size handling matches the wrapper; GL4ES + ANGLE behaviour on the specific GPU. See `DEVICE_TEST_PLAN.md`.

## Licences
NARO is GPL-3.0 to match the vendored engine. See `THIRD_PARTY_NOTICES.md`: **the launch-wrapper and lib-patcher jars have no declared licence or source in the pinned repo**, and OpenAL Soft's embedded pffft is listed upstream as "all rights reserved". Resolve both before any public release.

## Decision
NARO must not invent a launcher engine. Running desktop Minecraft on Android needs a JRE, LWJGL3 with a GLFW-to-Android bridge, an OpenGL translation layer, and an input bridge. That is the Pojav lineage of launchers.

Candidates inspected (GitHub API, 2 Dec 2026):
| Project | License | State |
|---|---|---|
| PojavLauncherTeam/PojavLauncher | LGPL-3.0 | archived, last push 2025-09-23 |
| ZalithLauncher/ZalithLauncher | GPL-3.0 | archived, last push 2026-04-11 |
| FCL-Team/FoldCraftLauncher | GPL-3.0 | **active**, last push 2026-11-29 |

Chosen direction: vendor the native bridge from the actively maintained **FoldCraftLauncher** (Pojav-derived) as a git submodule behind the `NativeBackend` interface, and license NARO **GPL-3.0** (the `LICENSE` file) so GPL-licensed code can be combined legitimately. Review the submodule's own NOTICE files (renderers, JREs) before shipping.

## What exists in this repo
- `launcher/engine/LaunchPlanBuilder`: turns Mojang/Fabric version JSON into JVM + game arguments (rule evaluation, variable substitution). **Unit-tested, 5 tests passing.**
- `launcher/versions/LibrarySelector`: classpath assembly; skips desktop LWJGL and natives because the backend supplies its own.
- `launcher/runtime/JavaRuntimeManager`: downloads, SHA-256-verifies and extracts pinned Java 8 / 17 arm64 runtimes (PojavLauncherTeam/android-openjdk-build-multiarch).
- `launcher/engine/LaunchController`: validates files, runtime, account, builds the plan, then asks the backend. Reports `Blocked(NO_NATIVE_BACKEND)` when none exists.
- `launcher/engine/GameActivity`: render surface in a separate `:game` process, so a JVM crash cannot kill the launcher UI.
- `launcher/engine/NativeBackend`: the seam. `PojavBackend` probes for `libpojavexec.so` and reports it missing.

## Why the backend is not vendored
The sandbox has no Android SDK/NDK, no Gradle/Maven access, and no device. Vendoring several hundred files of C/JNI and patched LWJGL without being able to compile or run any of it would produce code I could not stand behind, which your brief forbids. Exact remaining work:

1. `git submodule add <FoldCraftLauncher fork> engine/fcl` and pin a commit.
2. Add an `:engine-backend` Gradle module building its NDK targets (arm64-v8a only), exposing `libpojavexec.so`, the GLFW/EGL bridge, and the renderer libs.
3. Package the patched LWJGL3 jars and GLFW stub classes the backend expects, and add them in place of Mojang's `org.lwjgl` libraries (already excluded by `LibrarySelector`).
4. Implement `NativeBackend.start`: set `LD_LIBRARY_PATH`, `chdir` to the instance dir, call the backend's `setupBridgeWindow(surface)`, then enter the JVM through its `JLI_Launch` wrapper with `plan.jvmArgs + plan.mainClass + plan.gameArgs`; install the exit trap so the activity closes with the exit code.
5. Wire touch/keyboard/gamepad events to the backend input queue.
6. Pin a **Java 21** arm64 runtime (URL + SHA-256) in `RuntimeCatalog`; none exists in the Pojav runtime repo releases checked.
7. Choose renderer(s) (GL4ES / ANGLE / Zink) and expose them in Settings.
8. Test on real arm64 hardware (`DEVICE_TEST_PLAN.md`).

Steps 2–8 cannot be verified without an NDK toolchain and a device.


## Findings from inspecting the pinned engine (commit in `engine/FCL_PIN`)
Inspected by cloning `FCL-Team/FoldCraftLauncher` at `0f94228` (GPL-3.0, 408 MB, ~1,800 files):
- It is a complete **app**, not a library. The engine lives in package `com.tungsten.fclauncher` (`FCLauncher.java` 800 lines, `bridge/FCLBridge.java` 462 lines) plus `FCL/src/main/jni` (CMake: `jre_launcher.c`, `egl_bridge.c`, `input_bridge_v3.c`, `ctxbridges`, `virgl`, `vulkan_check`, AWT bridges) and prebuilt renderer libs (`libgl4es_114.so`, ANGLE, `libvgpu.so`) in `jniLibs/`. NDK `27.0.12077973`.
- It bundles arm64 runtimes for **Java 8, 17, 21 and 25** under `jreAssets/app_runtime/java/` (split `bin-arm64.tar.xz` + `universal.tar.xz`), plus LWJGL, JNA and Caciocavallo (AWT) assets. This is the likely answer to the Java 21 gap, but the layout differs from NARO's single-archive `JavaRuntimeManager`, and the runtimes only make sense together with FCL's patched LWJGL/GLFW layer.
- Integration is therefore a **port**, not a drop-in: bring over the `fclauncher` package, the `jni` tree and CMake build, the `LWJGL` module, and the runtime/renderer assets; adapt `FCLConfig` to NARO's `LaunchPlan`; re-point `NativeBackend`/`GameActivity` at `FCLBridge`; wire input. None of this can be compiled or run without an NDK toolchain, which this authoring environment lacks.
- `scripts/fetch-engine.sh` fetches exactly the pinned commit (CI runs it). Nothing from the engine is committed to this repo yet.
