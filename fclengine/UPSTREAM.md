# Vendored upstream: FoldCraftLauncher

Source: https://github.com/FCL-Team/FoldCraftLauncher at commit `0f94228eb3167dfe179c9ac8dbb094666a548f72` (pinned in `../engine/FCL_PIN`). Licence: GPL-3.0 (NARO is GPL-3.0). FoldCraftLauncher is itself based on PojavLauncher / Amethyst-Android (GPL-3.0 / LGPL-3.0) and Boat.

## Copied unmodified
- `src/main/cpp/**` from `FCL/src/main/jni/`, except the removed modules below. Contains the `androidnsbypass` (BSD-2-Clause, see its LICENSE files), `fcl`, `linkerhook`, `awt_*`, `pojavexec` libraries.
- `src/main/java/com/tungsten/fclauncher/{bridge,keycodes,utils/Architecture.java,CriticalNativeTest.java}`
- `src/main/java/org/lwjgl/glfw/CallbackBridge.java`, `src/main/java/com/oracle/dalvik/VMLauncher.java`

## Modified
- `src/main/cpp/CMakeLists.txt`: cut after the `pojavexec` target; removed `vulkan_check`, `vkshim`, `glxshim`, `jsound`, `flite` (Vulkan probing, Java Sound, TTS) and their source directories. Kept native code that dlopens `libvkshim.so` falls back to the system loader (upstream behaviour).

## NARO stubs (replace FoldCraftLauncher app classes the vendored code references)
`FCLApp`, `SdlBridge` (SDL3 is NOT bundled: SDL launcher notifications are reported as unhandled), `SDLActivity`/`SDLSurface`, `Logging`, `MenuSetting`, `OpenFolderDialog`, `FCLActivity`, `DirectGamepadEnableHandler`.

## NARO code derived from FoldCraftLauncher
`com.narostudios.engine.*` re-implements the launch ordering of `FCLauncher.java` (environment, library path, dlopen order, exit trap, `VMLauncher.launchJVM`) and the argument rules of `DefaultLauncher.java` for the GL4ES renderer only.

## Prebuilt inputs (not committed)
`scripts/prepare-engine-assets.sh` copies, from the pinned checkout: arm64 OpenJDK 8/17/21 archives, patched LWJGL 3.3.3 jars + arm64 natives, JNA natives, `MioLaunchWrapper.jar`, `MioLibPatcher.jar`, `libgl4es_114.so`, ANGLE (`libEGL_angle.so`, `libGLESv2_angle.so`) and `libopenal.so`. Output hashes are recorded in `build-inputs/MANIFEST.sha256`.
