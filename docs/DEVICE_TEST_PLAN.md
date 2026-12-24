# Physical-Device Test Plan — OPPO CPH2823 (Android 16)

**Target hardware:**
- Device: **OPPO CPH2823**
- OS: **Android 16 (SDK 36)**
- ABI: **arm64-v8a**
- GPU: **Mali-G57 MC2 (OpenGL ES 3.2)**
- Target version: **Minecraft 1.21 (Vanilla)** with **Java 21 (ARM64)**, **MobileGlues V2.0.1.1**, and **Android LWJGL 3.3.3**

## Pre-Test Setup (on Device — All One-Tap in Tune)
1. Install the latest `naro-launcher-debug-apk` from GitHub Actions.
2. Open **Tune > Java runtimes (ARM64)** and tap **Download** on **Java 21** (`21.0.1`, ~28.7 MB). Confirm tag shows `ready` (`ARM64 verified: 21.0.1`).
3. Open **Tune > NARO ENGINE · Rendering & Controls**:
   - Under **Renderer backend (ARM64)**, tap **Download** on **MobileGlues (Recommended)** (`2.0.1.1`, ~11.5 MB) and ensure it is **selected**.
   - Under **Android LWJGL 3.3.3 bundle**, tap **Download** to install and SHA-256-verify all 8 LWJGL 3.3.3 JARs + all ARM64 `.so` libraries (`liblwjgl.so`, `liblwjgl_opengl.so`, `liblwjgl_stb.so`, `liblwjgl_tinyfd.so`, `libfreetype.so`, `libopenal.so`, etc.).
4. Confirm **Tune > About > Native runtime audit** reports all green:
   - `libpojavexec.so` + `libexithook.so`: ARM64 ready
   - `Renderer lib`: `libmobileglues.so`
   - `Android LWJGL3 JARs`: 8 installed
   - `LWJGL3 ARM64 native`: ARM64 ready
   - `libopenal.so`: `libopenal.so`
   - `NARO ENGINE ready` tag visible.
5. Run **Tune > Device diagnostics** and verify `PASS` across ABI, native engine libraries, Java 21, Selected Java runtime, and Minecraft files (size + SHA-1).

## Gameplay Verification Checklist (All Must Pass)
1. Select an **Offline** profile and **Minecraft 1.21 (vanilla)**.
2. Tap **Play** and verify the `:game` process starts without `dlopen` or `UnsatisfiedLinkError`.
3. Verify the Android `SurfaceView` attaches, EGL initializes on Mali-G57 MC2, and **Minecraft 1.21 main menu renders**.
4. Verify touch controls, virtual look drag, keyboard/IME, and hotbar respond accurately.
5. Create and enter a **single-player world**.
6. Verify player movement, camera look, block breaking/placing, and **OpenAL audio**.
7. Test pause/resume (home button -> return to game) and orientation/surface stability.
8. Save & Quit to Title -> Quit Game and verify clean return to NARO Launcher.
9. Export the session log and inspect for any errors.

**Current status:** NOT YET VERIFIED on physical OPPO CPH2823 hardware (no physical device attached in this cloud build environment).
