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
| `libnaroengine.so` (`naro-engine/src/main/cpp`) | Project license | Original C11 JNI JVM, surface, and input bridge |

## Externally Downloaded or User-Supplied Runtime Components (NOT Bundled in APK)

| Component | Version / Source | License | Verification / Status |
| --- | --- | --- | --- |
| OpenJDK 8 / 17 / 21 Android ARM64 (`jre8`, `jre17`, `jre21`) | `1.8.0_482`, `17.0.19`, `21.0.1` — https://github.com/AngelAuraMC/angelauramc-openjdk-build | GPL-2.0 with Classpath Exception | On-demand download with SHA-256 + ELF64 AArch64 + Bionic verification (`docs/RUNTIME.md`) |
| **MobileGlues** (`libmobileglues.so`) — **Default renderer** | `V2.0.1.1` — https://github.com/MobileGL-Dev/MobileGlues-release (core: https://github.com/MobileGL-Dev/MobileGlues) | LGPL-2.1 | On-demand download; SHA-256 `63dce6e928b4089f3efcac972bd930efe508fa7ea9ca8ead5d6900bcbd6f76a0`; verified ELF64 AArch64 Bionic (`libandroid.so`, `liblog.so`, `libm.so`, `libdl.so`, `libc.so`) |
| GL4ES (`libgl4es.so` / `libgl4es_114.so`) | https://github.com/ptitSeb/gl4es | MIT | Optional user-supplied OpenGL 2.1 -> GLES2/3 translation (import in Tune > Renderers) |
| ANGLE (`libGLESv2_angle.so`) | Google ANGLE | BSD-3-Clause | Optional user-supplied EGL/GLES3 layer (import in Tune > Renderers) |
| LWJGL 3 (Android-adapted JARs + ARM64 `liblwjgl*.so`) | https://github.com/LWJGL/lwjgl3 | BSD-3-Clause | Required external bundle (import `.zip` in Tune > Renderers); desktop LWJGL3 does not run on Android |
| OpenAL Soft (`libopenal.so`) | https://github.com/kcat/openal-soft | LGPL-2.1 | Optional audio library (review embedded `pffft` licensing before redistributing prebuilts) |

Minecraft is a trademark of Mojang Studios / Microsoft Corporation. NARO Launcher does not distribute Minecraft game files; all game files are downloaded from Mojang's official servers by the user's device.
