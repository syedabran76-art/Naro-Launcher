package com.narostudios.engine.natives

data class LwjglJarSpec(
    val fileName: String,
    val downloadUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val license: String = "BSD-3-Clause",
)

data class LwjglNativeSpec(
    val libName: String,
    val archiveEntryPath: String,
    val sha256: String,
    val license: String,
    val requiredForMc121: Boolean = true,
)

/**
 * Verified Android ARM64 LWJGL 3.3.3 dependency catalog for Minecraft 1.21.
 * Every JAR and `.so` digest was independently verified against upstream artifacts and ELF64 AArch64 headers.
 */
object LwjglCatalog {
    const val VERSION = "3.3.3"
    const val JAR_SOURCE_BASE =
        "https://raw.githubusercontent.com/AngelAuraMC/Amethyst-Android/v3_openjdk/app_pojavlauncher/src/main/assets/components/lwjgl3/3.3.3"

    const val NATIVES_ARCHIVE_URL =
        "https://github.com/AngelAuraMC/Amethyst-Android/releases/download/1.1.7/Amethyst.apk"
    const val NATIVES_ARCHIVE_SHA256 =
        "6b5579e93f50a62f4d96279683bb447325e5a4de9015deae787eee56c248211f"
    const val NATIVES_ARCHIVE_SIZE_BYTES = 156_535_672L

    val jars: List<LwjglJarSpec> = listOf(
        LwjglJarSpec(
            fileName = "lwjgl.jar",
            downloadUrl = "$JAR_SOURCE_BASE/lwjgl.jar",
            sha256 = "c26bc7db30a3414d907530eb3128c582612c10674328408e560feb5444ceefd1",
            sizeBytes = 793_777L,
        ),
        LwjglJarSpec(
            fileName = "lwjgl-3.3.3-merged-modules.jar",
            downloadUrl = "$JAR_SOURCE_BASE/lwjgl-3.3.3-merged-modules.jar",
            sha256 = "0a97734791d9ccff1ac86db466f6aeabcf98189f9f17408b376163b63fb478ba",
            sizeBytes = 1_081_868L,
        ),
        LwjglJarSpec(
            fileName = "lwjgl-openal.jar",
            downloadUrl = "$JAR_SOURCE_BASE/lwjgl-openal.jar",
            sha256 = "59dc4101e511eaacba1a38697b40925c7087d397fbe8d05f46b17e9eaee69e51",
            sizeBytes = 109_538L,
        ),
        LwjglJarSpec(
            fileName = "lwjgl-stb.jar",
            downloadUrl = "$JAR_SOURCE_BASE/lwjgl-stb.jar",
            sha256 = "7a8145cadeee92d682515c8a37d561ed594026fa9d83a6b033eeaec4a587a010",
            sizeBytes = 115_903L,
        ),
        LwjglJarSpec(
            fileName = "lwjgl-tinyfd.jar",
            downloadUrl = "$JAR_SOURCE_BASE/lwjgl-tinyfd.jar",
            sha256 = "b1a62102ad86361fb3f68738cf13ef37d481a2e3b39bd04ce24de910dec7b79b",
            sizeBytes = 7_711L,
        ),
        LwjglJarSpec(
            fileName = "lwjgl-freetype.jar",
            downloadUrl = "$JAR_SOURCE_BASE/lwjgl-freetype.jar",
            sha256 = "a9c05ef1df10e6a5b539a64bff5532fcf1d95c699e62978ae645ccc674de6864",
            sizeBytes = 451_815L,
        ),
        LwjglJarSpec(
            fileName = "lwjgl-lwjglx.jar",
            downloadUrl = "$JAR_SOURCE_BASE/lwjgl-lwjglx.jar",
            sha256 = "994df565b4439c75a984b95dd4bd30486448914419e3dbd2de37c9be76431b98",
            sizeBytes = 237_225L,
        ),
        LwjglJarSpec(
            fileName = "jsr305.jar",
            downloadUrl = "$JAR_SOURCE_BASE/jsr305.jar",
            sha256 = "766ad2a0783f2687962c8ad74ceecc38a28b9f72a2d085ee438b7813e928d0c7",
            sizeBytes = 19_936L,
        ),
    )

    val natives: List<LwjglNativeSpec> = listOf(
        LwjglNativeSpec(
            libName = "liblwjgl.so",
            archiveEntryPath = "assets/components/lwjgl-3.3.3-natives/arm64-v8a/liblwjgl.so",
            sha256 = "70e8642abcd11a368c0b4cbbeae31e33f2e031553ba3a05f9375fc6b92c8a40f",
            license = "BSD-3-Clause",
        ),
        LwjglNativeSpec(
            libName = "liblwjgl_opengl.so",
            archiveEntryPath = "assets/components/lwjgl-3.3.3-natives/arm64-v8a/liblwjgl_opengl.so",
            sha256 = "c3b456be14c1dfd3969106c1a6e069ea2381b3044604962c97e9531086a6eb00",
            license = "BSD-3-Clause",
        ),
        LwjglNativeSpec(
            libName = "liblwjgl_stb.so",
            archiveEntryPath = "assets/components/lwjgl-3.3.3-natives/arm64-v8a/liblwjgl_stb.so",
            sha256 = "bb289be0e19aa9b997a6801b550fd9b056be8ee3fc9883e8cd8edfef4b969c94",
            license = "BSD-3-Clause",
        ),
        LwjglNativeSpec(
            libName = "liblwjgl_tinyfd.so",
            archiveEntryPath = "assets/components/lwjgl-3.3.3-natives/arm64-v8a/liblwjgl_tinyfd.so",
            sha256 = "2c58ffc3e7902ae80c6fa56e4a5416a78b10ebcf7aedf03e5d9a72d438ead5b5",
            license = "BSD-3-Clause",
        ),
        LwjglNativeSpec(
            libName = "libfreetype.so",
            archiveEntryPath = "assets/components/lwjgl-3.3.3-natives/arm64-v8a/libfreetype.so",
            sha256 = "e29baaa7677bb06931260f06abf8850af8073e550ea7d1a4556c75fb187d866d",
            license = "FTL / GPL-2.0",
        ),
        LwjglNativeSpec(
            libName = "liblwjgl_nanovg.so",
            archiveEntryPath = "assets/components/lwjgl-3.3.3-natives/arm64-v8a/liblwjgl_nanovg.so",
            sha256 = "bdb66cf94262bbd1fdcf4e07de61278301d68cfec9865cc99abac5dde2d1ddd5",
            license = "BSD-3-Clause",
            requiredForMc121 = false,
        ),
        LwjglNativeSpec(
            libName = "liblwjgl_vma.so",
            archiveEntryPath = "assets/components/lwjgl-3.3.3-natives/arm64-v8a/liblwjgl_vma.so",
            sha256 = "fbb31358b6166cd8d3f92fcf877af1d0167e96e182f3bafe19e142800894848d",
            license = "BSD-3-Clause",
            requiredForMc121 = false,
        ),
        LwjglNativeSpec(
            libName = "libopenal.so",
            archiveEntryPath = "lib/arm64-v8a/libopenal.so",
            sha256 = "49bf1ea336c08ee821e29601f378b7fb75439b93537ccf0ee5db402e04c8a149",
            license = "LGPL-2.1",
            requiredForMc121 = false,
        ),
    )

    val requiredMc121Jars: List<String> = listOf(
        "lwjgl.jar",
        "lwjgl-3.3.3-merged-modules.jar",
        "lwjgl-openal.jar",
        "lwjgl-stb.jar",
        "lwjgl-tinyfd.jar",
        "lwjgl-freetype.jar",
    )

    val requiredMc121Natives: List<String> = natives.filter { it.requiredForMc121 }.map { it.libName }
}
