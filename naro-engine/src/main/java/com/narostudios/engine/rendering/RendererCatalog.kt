package com.narostudios.engine.rendering

/**
 * Verified external Android ARM64 renderer distribution entry.
 * Downloaded on user request; never statically bundled inside the NARO Launcher APK.
 */
data class RendererDistribution(
    val backend: RendererBackend,
    val displayName: String,
    val releaseVersion: String,
    val downloadUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val archiveEntryPath: String,
    val targetLibName: String,
    val license: String,
    val sourceRepo: String,
    val minecraftHint: String,
)

object RendererCatalog {
    val distributions: Map<RendererBackend, RendererDistribution> = linkedMapOf(
        RendererBackend.MOBILEGLUES to RendererDistribution(
            backend = RendererBackend.MOBILEGLUES,
            displayName = "MobileGlues V2.0.1.1 (ARM64 Android)",
            releaseVersion = "2.0.1.1",
            downloadUrl = "https://github.com/MobileGL-Dev/MobileGlues-release/releases/download/V2.0.1.1/MobileGlues_2.0.1.1.apk",
            sha256 = "63dce6e928b4089f3efcac972bd930efe508fa7ea9ca8ead5d6900bcbd6f76a0",
            sizeBytes = 11_524_835L,
            archiveEntryPath = "lib/arm64-v8a/libmobileglues.so",
            targetLibName = "libmobileglues.so",
            license = "LGPL-2.1",
            sourceRepo = "https://github.com/MobileGL-Dev/MobileGlues",
            minecraftHint = "Minecraft 1.17 – 1.21+ (OpenGL ES 3.2)",
        ),
    )

    fun forBackend(backend: RendererBackend): RendererDistribution? = distributions[backend]

    /** Returns the recommended environment variables for the selected renderer backend. */
    fun envFor(backend: RendererBackend, glLibName: String): Map<String, String> = when (backend) {
        RendererBackend.MOBILEGLUES -> linkedMapOf(
            "AMETHYST_RENDERER" to "opengles_mobileglues",
            "POJAV_RENDERER" to "opengles_mobileglues",
            "POJAVEXEC_EGL" to glLibName,
            "MG_DISABLE_ANGLE" to "1",
            "LIBGL_ES" to "3",
            "NARO_GL_LIB" to glLibName,
        )
        RendererBackend.GLES_TRANSLATION -> linkedMapOf(
            "AMETHYST_RENDERER" to "opengles2",
            "POJAV_RENDERER" to "opengles2",
            "LIBGL_ES" to "2",
            "LIBGL_MIPMAP" to "3",
            "LIBGL_NORMALIZE" to "1",
            "LIBGL_SILENTSTUB" to "1",
            "NARO_GL_LIB" to glLibName,
        )
        RendererBackend.ANGLE_GLES3 -> linkedMapOf(
            "AMETHYST_RENDERER" to "opengles_system_gles",
            "POJAV_RENDERER" to "opengles3",
            "LIBGL_ES" to "3",
            "LIBGL_EGL" to "libEGL_angle.so",
            "POJAVEXEC_EGL" to "libEGL_angle.so",
            "EGL_PLATFORM" to "android",
            "NARO_GL_LIB" to glLibName,
        )
        RendererBackend.CUSTOM_GL -> linkedMapOf(
            "NARO_GL_LIB" to glLibName,
        )
    }
}
