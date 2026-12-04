# Third-party notices

NARO Launcher is GPL-3.0. It bundles or builds the components below. Licence data for engine components is taken from the pinned FoldCraftLauncher README (commit in `engine/FCL_PIN`) and has **not been independently audited**; verify before distributing.

| Component | Licence (as stated upstream) | Use |
|---|---|---|
| FoldCraftLauncher native bridge + Java bridge (vendored in `fclengine/`) | GPL-3.0 | JVM launch, GLFW/EGL bridge, input |
| PojavLauncher / Amethyst-Android lineage | GPL-3.0 / LGPL-3.0 | upstream of the bridge |
| androidnsbypass | BSD-2-Clause (files in `fclengine/src/main/cpp/androidnsbypass/`) | linker namespace bypass |
| OpenJDK 8/17/21 arm64 builds (FCL-Team builds) | GPL-2.0 + Classpath Exception | Java runtime |
| LWJGL 3.3.3 (patched jars + natives) | BSD-3-Clause | game library |
| JNA | Apache-2.0 / LGPL-2.1 | native access |
| Holy-GL4ES / NG-GL4ES (`libgl4es_114.so`) | MIT | OpenGL to GLES renderer. *Exact provenance of the prebuilt binary is not verified.* |
| ANGLE | BSD-3-Clause | EGL/GLES layer |
| OpenAL Soft (`libopenal.so`) | LGPL-2.1 | audio. Source: https://github.com/kcat/openal-soft. It embeds pffft, which upstream lists as "all rights reserved": **unresolved, needs review**. |
| ByteHook (`com.bytedance:bytehook`) | MIT | exit-code capture |
| `MioLaunchWrapper.jar`, `MioLibPatcher.jar` | **Unknown.** Prebuilt jars in the pinned repo; their source is not in the repo and no licence is declared for them. | launch wrapper / patcher. Must be clarified with FCL-Team or replaced before a public release. |
| AndroidX, Kotlin, kotlinx, OkHttp, Coil, Commons Compress, XZ | Apache-2.0 / public domain | app libraries |

Minecraft is a trademark of Mojang/Microsoft. NARO does not distribute Minecraft; game files are downloaded from Mojang's servers by the user's device and require owning the game for online play.
