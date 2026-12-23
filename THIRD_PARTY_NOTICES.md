# Third-party notices

NARO Launcher uses the independently written **NARO ENGINE** (`:naro-engine`, built by NARO STUDIOS). All FoldCraftLauncher (`:fclengine`) code and prebuilt `Mio*` JARs have been removed from this repository.

## Bundled / Compiled Dependencies

| Component | License | Use |
| --- | --- | --- |
| AndroidX, Jetpack Compose, Room, DataStore, WorkManager, Lifecycle | Apache-2.0 | Android app framework and UI |
| Kotlin, kotlinx-coroutines, kotlinx-serialization | Apache-2.0 | Language and async/JSON runtime |
| OkHttp / Okio | Apache-2.0 | HTTP networking and downloads |
| Coil (`coil-compose`) | Apache-2.0 | Image loading and caching |
| Apache Commons Compress | Apache-2.0 | `.tar` / `.zip` archive extraction |
| XZ for Java (`org.tukaani:xz`) | Public domain (0BSD/unlicense) | `.tar.xz` decompression |
| `libnaroengine.so` (`naro-engine/src/main/cpp`) | Project license | Original C11 JNI JVM launcher bridge |

## Externally Downloaded or User-Supplied Runtime Components (NOT Bundled in APK)

| Component | Upstream Repository | License | Status / Use |
| --- | --- | --- | --- |
| OpenJDK 8 / 17 / 21 Android ARM64 (`jre8`, `jre17`, `jre21`) | https://github.com/AngelAuraMC/angelauramc-openjdk-build | GPL-2.0 with Classpath Exception | Downloaded on user request with SHA-256 verification (see `docs/RUNTIME.md`) |
| GL4ES (`libgl4es.so`) | https://github.com/ptitSeb/gl4es | MIT | Optional user-supplied OpenGL-to-GLES translation |
| MobileGlues (`libmobileglues.so`) | https://github.com/MobileGL-Dev/MobileGlues | LGPL-2.1 | Optional user-supplied OpenGL-to-GLES translation (release APK: `MobileGL-Dev/MobileGlues-release`) |
| ANGLE (`libGLESv2_angle.so`) | Google ANGLE | BSD-3-Clause | Optional EGL/GLES layer |
| LWJGL 3 (Android-adapted JARs & natives) | https://github.com/LWJGL/lwjgl3 | BSD-3-Clause | Required external dependency for Minecraft rendering/input (desktop LWJGL3 does not work on Android) |
| OpenAL Soft (`libopenal.so`) | https://github.com/kcat/openal-soft | LGPL-2.1 | Optional audio (note: review embedded `pffft` licensing before redistributing prebuilts) |

Minecraft is a trademark of Mojang Studios / Microsoft Corporation. NARO Launcher does not distribute Minecraft game files; all game files are downloaded from Mojang's official servers by the user's device.
