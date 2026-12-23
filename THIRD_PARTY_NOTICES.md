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
| `libnaroengine.so` (`naro-engine/src/main/cpp`) | Project license | Original C11 JNI JVM, EGL, GLFW, surface, and input bridge |

## Externally Downloaded or User-Supplied Runtime Components (NOT Bundled in APK)

| Component | Version / Source | License | Verification / Status |
| --- | --- | --- | --- |
| OpenJDK 8 / 17 / 21 Android ARM64 (`jre8`, `jre17`, `jre21`) | `1.8.0_482`, `17.0.19`, `21.0.1` — https://github.com/AngelAuraMC/angelauramc-openjdk-build | GPL-2.0 with Classpath Exception | On-demand download with SHA-256 + ELF64 AArch64 + Bionic verification (`docs/RUNTIME.md`) |
| **MobileGlues** (`libmobileglues.so`) — **Default renderer** | `V2.0.1.1` — https://github.com/MobileGL-Dev/MobileGlues-release (core: https://github.com/MobileGL-Dev/MobileGlues) | LGPL-2.1 | On-demand download; SHA-256 `63dce6e928b4089f3efcac972bd930efe508fa7ea9ca8ead5d6900bcbd6f76a0`; verified ELF64 AArch64 Bionic |
| **Android LWJGL 3.3.3** (8 JARs + 7 ARM64 `.so` libs: `liblwjgl`, `liblwjgl_opengl`, `liblwjgl_stb`, `liblwjgl_tinyfd`, `libfreetype`, `liblwjgl_nanovg`, `liblwjgl_vma`) | `3.3.3` — https://github.com/AngelAuraMC/Amethyst-Android (`v3_openjdk` / `1.1.7`, upstream https://github.com/LWJGL/lwjgl3) | BSD-3-Clause (`libfreetype`: FTL / GPL-2.0) | On-demand download via `LwjglCatalog` / `LwjglManager` with per-file SHA-256 + ELF64 AArch64 Bionic verification |
| **OpenAL Soft** (`libopenal.so`) | `1.1.7` bundle — https://github.com/kcat/openal-soft | LGPL-2.1 | On-demand download (`49bf1ea336c08ee821e29601f378b7fb75439b93537ccf0ee5db402e04c8a149`); verified ELF64 AArch64 Bionic |
| GL4ES (`libgl4es.so` / `libgl4es_114.so`) | https://github.com/ptitSeb/gl4es | MIT | Optional user-supplied OpenGL 2.1 -> GLES2/3 translation (import in Tune > Renderers) |
| ANGLE (`libGLESv2_angle.so`) | Google ANGLE | BSD-3-Clause | Optional user-supplied EGL/GLES3 layer (import in Tune > Renderers) |

Minecraft is a trademark of Mojang Studios / Microsoft Corporation. NARO Launcher does not distribute Minecraft game files; all game files are downloaded from Mojang's official servers by the user's device.
