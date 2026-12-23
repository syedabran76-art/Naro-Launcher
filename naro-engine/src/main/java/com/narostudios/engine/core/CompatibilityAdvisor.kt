package com.narostudios.engine.core

import com.narostudios.engine.rendering.RendererBackend

enum class LoaderSupportLevel {
    SUPPORTED_PIPELINE,
    INSTALLER_PENDING,
    EXPERIMENTAL,
}

data class CompatibilityAssessment(
    val loader: String,
    val minecraftVersion: String,
    val requiredJavaMajor: Int,
    val recommendedJavaMajor: Int,
    val recommendedRenderer: RendererBackend,
    val supportLevel: LoaderSupportLevel,
    val notes: List<String>,
)

/**
 * Honest compatibility matrix for Minecraft versions, mod loaders, Java runtimes,
 * and rendering backends on Android ARM64.
 */
object CompatibilityAdvisor {
    fun assess(
        minecraftVersion: String,
        loader: String,
        requiredJavaMajor: Int,
    ): CompatibilityAssessment {
        val recommendedJava = listOf(8, 17, 21).firstOrNull { it >= requiredJavaMajor } ?: requiredJavaMajor
        val recommendedRenderer = if (requiredJavaMajor >= 17) {
            RendererBackend.MOBILEGLUES
        } else {
            RendererBackend.GLES_TRANSLATION
        }
        val normalizedLoader = loader.lowercase().trim()
        val notes = mutableListOf<String>()
        val level = when (normalizedLoader) {
            "vanilla", "" -> {
                notes += "Full install, SHA-1 verification, classpath, and launch pipeline implemented."
                notes += "Requires Android ARM64 Java $recommendedJava, ${recommendedRenderer.displayName}, and Android LWJGL3 JARs + natives."
                LoaderSupportLevel.SUPPORTED_PIPELINE
            }
            "fabric", "quilt" -> {
                notes += "${normalizedLoader.replaceFirstChar { it.uppercase() }} metadata resolution and Modrinth compatibility filtering implemented."
                notes += "Requires Android ARM64 Java $recommendedJava, ${recommendedRenderer.displayName}, and Android LWJGL3 JARs + natives."
                LoaderSupportLevel.SUPPORTED_PIPELINE
            }
            "forge", "neoforge" -> {
                notes += "${normalizedLoader.replaceFirstChar { it.uppercase() }} installer processor execution on an Android JRE is not yet implemented."
                LoaderSupportLevel.INSTALLER_PENDING
            }
            else -> {
                notes += "Unrecognized loader '$loader'; compatibility has not been verified."
                LoaderSupportLevel.EXPERIMENTAL
            }
        }
        return CompatibilityAssessment(
            loader = normalizedLoader.ifEmpty { "vanilla" },
            minecraftVersion = minecraftVersion,
            requiredJavaMajor = requiredJavaMajor,
            recommendedJavaMajor = recommendedJava,
            recommendedRenderer = recommendedRenderer,
            supportLevel = level,
            notes = notes,
        )
    }
}
