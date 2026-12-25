package com.narostudios.engine.runtime

/**
 * Verified external Android ARM64 (Bionic, ELF64 AArch64) OpenJDK runtime distribution entry.
 *
 * Source: AngelAuraMC/angelauramc-openjdk-build (OpenJDK, GPL-2.0 with Classpath Exception).
 * Only downloaded when requested by the user; never statically linked into NARO ENGINE source.
 * All SHA-256 digests and byte sizes were independently verified against the GitHub Releases API
 * and actual downloaded archives.
 */
data class JavaRuntimeDistribution(
    val major: Int,
    val displayName: String,
    val releaseVersion: String,
    val downloadUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val license: String,
    val sourceRepo: String,
    val minMinecraftHint: String,
)

object JavaRuntimeCatalog {
    val distributions: Map<Int, JavaRuntimeDistribution> = linkedMapOf(
        8 to JavaRuntimeDistribution(
            major = 8,
            displayName = "OpenJDK 8 (ARM64 Android)",
            releaseVersion = "1.8.0_482",
            downloadUrl = "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre8/jre8-android-arm64.tar.xz",
            sha256 = "9a59124d9791957d55c68be664ab76831f336cf2e1e1cd4414220c6fdbf0e06d",
            sizeBytes = 28_026_736L,
            license = "GPL-2.0 with Classpath Exception",
            sourceRepo = "https://github.com/AngelAuraMC/angelauramc-openjdk-build",
            minMinecraftHint = "Minecraft 1.16.5 and earlier",
        ),
        17 to JavaRuntimeDistribution(
            major = 17,
            displayName = "OpenJDK 17 (ARM64 Android)",
            releaseVersion = "17.0.19",
            downloadUrl = "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre17/jre17-android-arm64.tar.xz",
            sha256 = "e162c860fe05ee4a4e4af7606437419879f6c748386a7b09fa77d10db6a64091",
            sizeBytes = 26_900_804L,
            license = "GPL-2.0 with Classpath Exception",
            sourceRepo = "https://github.com/AngelAuraMC/angelauramc-openjdk-build",
            minMinecraftHint = "Minecraft 1.17 – 1.20.4",
        ),
        21 to JavaRuntimeDistribution(
            major = 21,
            displayName = "OpenJDK 21 (ARM64 Android)",
            releaseVersion = "21.0.1",
            downloadUrl = "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre21/jre21-android-arm64.tar.xz",
            sha256 = "8d41ec401ee59f7722df60ed991f81ad146e130452804bfdd8a05d3436f7bbfe",
            sizeBytes = 28_675_516L,
            license = "GPL-2.0 with Classpath Exception",
            sourceRepo = "https://github.com/AngelAuraMC/angelauramc-openjdk-build",
            minMinecraftHint = "Minecraft 1.20.5 – 1.21.x",
        ),
        25 to JavaRuntimeDistribution(
            major = 25,
            displayName = "OpenJDK 25 (ARM64 Android)",
            releaseVersion = "25.0.0",
            downloadUrl = "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre25/jre25-android-arm64.tar.xz",
            sha256 = "d3eb7afe2240c26728a1bb440502c5f18ac3883e932d202dd7f0c9bcbbce4c37",
            sizeBytes = 38_031_580L,
            license = "GPL-2.0 with Classpath Exception",
            sourceRepo = "https://github.com/AngelAuraMC/angelauramc-openjdk-build",
            minMinecraftHint = "Minecraft 26.x+",
        ),
    )

    val supportedMajors: List<Int> = listOf(8, 17, 21, 25)

    fun forMajor(major: Int): JavaRuntimeDistribution? = distributions[major]

    /** Returns the recommended Java major for a given required Java major from Minecraft's version JSON. */
    fun recommendedMajor(requiredMajor: Int): Int =
        supportedMajors.firstOrNull { it >= requiredMajor } ?: requiredMajor
}
