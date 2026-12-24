# Known limitations

**Not yet verified on physical hardware**: that Minecraft 1.21 actually reaches gameplay on OPPO CPH2823 / Android 16. CI proves compilation, unit tests, Android lint, ARM64 CMake build, and APK packaging only (see `docs/DEVICE_TEST_PLAN.md`).

**Engine**: MobileGlues (`libmobileglues.so`, GLES 3.2) is the recommended default renderer; GL4ES, ANGLE, and Custom `libGL.so` are supported via `RendererManager`. Forge/NeoForge installers (which require executing the installer JAR on an on-device JRE) are not implemented yet. Mobile OpenGL translation means some desktop rendering mods (e.g. Sodium/Iris) may have shader or extension limitations.
**Versions**: legacy virtual-asset versions (before 1.7) are rejected; **Tune > Device diagnostics** and **Versions > Verify** perform full SHA-1 verification across the client JAR, libraries, asset index, and asset objects.
**Profiles**: renaming an offline profile changes its UUID; no per-profile game directories (instances are per version); Microsoft sign-in is unavailable unless `NARO_MS_CLIENT_ID` is configured at build time (`docs/MICROSOFT_AUTH.md`). Offline skins/capes are library/preview only and do not appear in-game (`docs/COSMETICS.md`).
**Management**: no in-app "open folder" (Android restricts it; the path can be copied); mod incompatibility detection beyond Modrinth version/loader filtering and dependency resolution is not implemented; backups cover `saves` and `options.txt`/`config`/`resourcepacks`/`shaderpacks`.
**Diagnostics**: stage detection for the last three stages depends on Minecraft's console wording; exit records need Android 11+; ANR detection is a main-thread responsiveness watchdog, not the system ANR dialog.
**Licensing**: external downloadable runtimes (AngelAuraMC OpenJDK GPLv2+CE, MobileGlues LGPL-2.1, Android LWJGL 3.3.3 BSD-3-Clause, OpenAL Soft LGPL-2.1) are documented in `THIRD_PARTY_NOTICES.md`.
