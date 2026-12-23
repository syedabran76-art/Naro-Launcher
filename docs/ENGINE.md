# NARO ENGINE

**Developed by NARO STUDIOS** · **A product of NARO STUDIOS**

NARO Launcher uses **NARO ENGINE** (`:naro-engine`), an original, independently maintained Minecraft: Java Edition launcher engine built from scratch. All FoldCraftLauncher (`:fclengine`, `engine/FCL_PIN`, `scripts/fetch-engine.sh`, `scripts/prepare-engine-assets.sh`) code has been removed.

## 12-Step Launch Pipeline (`LaunchPipeline.kt`)
1. Validate selected Minecraft installation (`client.jar` and version JSON)
2. Validate Android ARM64 Java runtime compatibility (verified via `ElfInspector`, `libjli.so`/`libjava.so`/`libjvm.so`, and `release` version)
3. Resolve required libraries (with desktop `org.lwjgl` / `jinput` artifacts excluded)
4. Verify downloaded assets against the asset index (full SHA-1 verification when deep verification runs in Diagnostics or Versions > Verify)
5. Audit native libraries (`libnaroengine.so`, ARM64 GL-to-GLES translation library, Android LWJGL3 JARs)
6. Construct the Java classpath
7. Generate JVM arguments (`JvmArgBuilder`)
8. Generate Minecraft game arguments (`LaunchPlanBuilder`)
9. Configure environment variables (`HOME`, `JAVA_HOME`, `LD_LIBRARY_PATH`, `NARO_RENDERER`, `LIBGL_*`)
10. Start the JVM via `libnaroengine.so` (`JLI_Launch`) in the isolated `:game` process
11. Monitor process exit & lifecycle
12. Capture stdout/stderr logs and crash reports

## Microsoft OAuth Configuration
Microsoft sign-in requires configuring a Microsoft Entra (Azure AD) public client application ID via Gradle property or environment variable `NARO_MS_CLIENT_ID` at build time (trimmed/sanitized into `BuildConfig.MS_CLIENT_ID`). Offline accounts remain fully supported without any client ID.

## Current Launch Prerequisites & Remaining Blockers
- **Android ARM64 Java Runtime (8, 17, 21):** Ready in **Tune > Java runtimes (ARM64)** (verified on-demand download from `AngelAuraMC/angelauramc-openjdk-build`, GPL-2.0+CE, or manual `.tar.xz` / `.zip` import).
- **OpenGL-to-GLES translation library (BLOCKER for actual gameplay):** Must provide an Android ARM64 build of `libgl4es.so` (MIT), `libmobileglues.so` (LGPL-2.1), or `libGLESv2_angle.so` (BSD-3-Clause) in `runtimes/natives/`.
- **Android-adapted LWJGL3 JARs & natives (BLOCKER for actual gameplay):** Desktop LWJGL3 cannot run directly on Android. Android-adapted LWJGL3 JARs (BSD-3-Clause) must be installed in `runtimes/lwjgl/`.
- **Physical Android ARM64 gameplay verification (PENDING):** Gameplay launch on hardware (e.g., OPPO CPH2823 / Android 16 / Mali-G57 MC2) cannot pass `PREPARE_NATIVES` until the two graphics/LWJGL components above are supplied and tested on device.
