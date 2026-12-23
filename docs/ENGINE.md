# NARO ENGINE

**Developed by NARO STUDIOS** · **A product of NARO STUDIOS**

NARO Launcher now uses **NARO ENGINE** (`:naro-engine`), an original, independently maintained Minecraft: Java Edition launcher engine built from scratch. All FoldCraftLauncher (`:fclengine`, `engine/FCL_PIN`, `scripts/fetch-engine.sh`, `scripts/prepare-engine-assets.sh`) code has been removed.

## 12-Step Launch Pipeline (`LaunchPipeline.kt`)
1. Validate selected Minecraft installation (`client.jar` and version JSON)
2. Validate Android ARM64 Java runtime compatibility (verified via `ElfInspector`)
3. Resolve required libraries (with `org.lwjgl` / `jinput` desktop artifacts excluded)
4. Verify downloaded assets against the asset index
5. Audit native libraries (`libnaroengine.so`, ARM64 GL translation library, Android LWJGL3 JARs)
6. Construct the Java classpath
7. Generate JVM arguments (`JvmArgBuilder`)
8. Generate Minecraft game arguments (`LaunchPlanBuilder`)
9. Configure environment variables (`HOME`, `JAVA_HOME`, `LD_LIBRARY_PATH`, `NARO_RENDERER`, `LIBGL_*`)
10. Start the JVM via `libnaroengine.so` (`JLI_Launch`) in the isolated `:game` process
11. Monitor process exit & lifecycle
12. Capture stdout/stderr logs and crash reports

## External Dependencies Required on Device
- **Android ARM64 Java Runtime** (importable in **Tune > Java runtimes (ARM64)**)
- **OpenGL-to-GLES translation library** (e.g. GL4ES / ANGLE) in `runtimes/natives/`
- **Android-adapted LWJGL3 JARs** in `runtimes/lwjgl/`
- **Physical Android ARM64 hardware** for gameplay verification
