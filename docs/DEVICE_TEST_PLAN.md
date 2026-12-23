# Physical-Device Test Plan — OPPO CPH2823 (Android 16)

**Target hardware:**
- Device: **OPPO CPH2823**
- OS: **Android 16 (SDK 36)**
- ABI: **arm64-v8a**
- GPU: **Mali-G57 MC2 (OpenGL ES 3.2)**
- Target version: **Minecraft 1.21 (Vanilla)** with **Java 21 (ARM64)** and **MobileGlues V2.0.1.1**

## Pre-Test Setup (on Device)
1. Install the latest `naro-launcher-debug-apk` from GitHub Actions.
2. Open **Tune > Java runtimes (ARM64)** and tap **Download** on **Java 21** (`21.0.1`, ~28.7 MB). Confirm tag changes to `ready` with `ARM64 verified: 21.0.1`.
3. Open **Tune > Renderers (ARM64)** and tap **Download** on **MobileGlues (Recommended)** (`2.0.1.1`, ~11.5 MB). Confirm tag changes to `ready` and **selected**.
4. Confirm **Tune > About > Native runtime audit** shows:
   - `libnaroengine.so`: ARM64 ready
   - `Renderer lib`: `libmobileglues.so`
   - `Android LWJGL3 JARs` & `liblwjgl.so`: **Import a compatible Android ARM64 LWJGL3 `.zip` bundle** (with Android GLFW bridge + matching `.so` natives) before attempting gameplay launch.
5. *(Optional)* Import ARM64 `libopenal.so` for audio.
6. Run **Tune > Device diagnostics** and verify:
   - No false ANR watchdog warnings while switching apps.
   - `onTrimMemory level=20` is logged as `DEBUG` (not low memory).
   - `Minecraft files` passes **size and SHA-1** verification.
   - `Java 21` and `Selected Java runtime` show `PASS`.

## Gameplay Verification Checklist (All Must Pass)
- [ ] Minecraft 1.21 process starts in `:game` without `dlopen` or `UnsatisfiedLinkError`.
- [ ] Game window / surface attaches and renders without black screen or EGL crash.
- [ ] Minecraft main menu renders clearly at selected resolution scale.
- [ ] Touch controls, virtual look drag, and hotbar respond accurately.
- [ ] Create and load a single-player world (offline profile works cleanly).
- [ ] Player can move, jump, break/place blocks, and pause.
- [ ] Audio plays correctly (requires ARM64 `libopenal.so`) and pauses when app goes to background.
- [ ] Exiting the game returns cleanly to NARO Launcher without hanging or crashing.
- [ ] Export and inspect the session log for any errors or warnings.

**Current status:** NOT YET VERIFIED on physical OPPO CPH2823 hardware (no physical device connected in this cloud build environment).
