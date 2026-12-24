package com.narostudios.engine.rendering

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
enum class RendererBackend(
    val id: String,
    val displayName: String,
    val description: String,
    val candidateLibNames: List<String>,
    val license: String,
) {
    MOBILEGLUES(
        id = "mobileglues",
        displayName = "MobileGlues (Recommended)",
        description = "OpenGL 4.x / 3.3 Core over OpenGL ES 3.2. Best default for Minecraft 1.17–1.21+ on Mali-G57 / Android 16.",
        candidateLibNames = listOf("libmobileglues.so"),
        license = "LGPL-2.1",
    ),
    GLES_TRANSLATION(
        id = "gles_translation",
        displayName = "GL4ES (Bundled OpenGL 2.1)",
        description = "Bundled OpenGL 2.1 to OpenGL ES 2/3 translator (libgl4es_114.so). Great fallback and best for Minecraft 1.8–1.16.5.",
        candidateLibNames = listOf("libgl4es.so", "libgl4es_114.so"),
        license = "MIT",
    ),
    ANGLE_GLES3(
        id = "angle_gles3",
        displayName = "ANGLE (Bundled Vulkan / GLES3)",
        description = "Bundled Android ARM64 ANGLE OpenGL ES / EGL implementation (libGLESv2_angle.so + libEGL_angle.so).",
        candidateLibNames = listOf("libGLESv2_angle.so"),
        license = "BSD-3-Clause",
    ),
    CUSTOM_GL(
        id = "custom_gl",
        displayName = "Custom libGL",
        description = "Uses a user-provided Android ARM64 libGL.so in runtimes/natives.",
        candidateLibNames = listOf("libGL.so"),
        license = "User-supplied",
    );

    companion object {
        val DEFAULT: RendererBackend = MOBILEGLUES
        fun fromId(id: String?): RendererBackend =
            entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

enum class RendererSourceKind {
    BUILTIN,
    IMPORTED_PLUGIN,
    APK_PLUGIN,
}

@Serializable
data class CustomRendererManifest(
    val id: String,
    val displayName: String,
    val glLibName: String,
    val eglLibName: String? = null,
    val dlopenLibs: List<String> = emptyList(),
    val env: Map<String, String> = emptyMap(),
    val source: String = "manual-import",
    val installedAtMs: Long = 0L,
    val sizeBytes: Long = 0L,
)

data class AvailableRenderer(
    val id: String,
    val displayName: String,
    val description: String,
    val license: String,
    val sourceKind: RendererSourceKind,
    val backend: RendererBackend? = null,
    val ready: Boolean,
    val statusLabel: String,
    val glLibName: String? = null,
    val eglLibName: String? = null,
    val packageName: String? = null,
    val canDownload: Boolean = false,
    val canRemove: Boolean = false,
)

data class ResolvedLaunchRenderer(
    val id: String,
    val displayName: String,
    val backendHint: RendererBackend,
    val glLibFile: File,
    val eglLibFile: File?,
    val libDir: File,
    val dlopenLibs: List<String>,
    val env: Map<String, String>,
    val esVersionHint: Int,
)

data class GlesCapabilities(
    val vendor: String,
    val renderer: String,
    val version: String,
    val maxTextureSize: Int,
    val extensions: Set<String>,
) {
    val supportsGles3: Boolean
        get() = version.contains("OpenGL ES 3.") || version.contains("OpenGL ES 3 ")
}

/**
 * Probes the device's real OpenGL ES capabilities via EGL14 pbuffer context.
 */
object GlesCapabilityProbe {
    fun probe(): GlesCapabilities? {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return null
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return null

        return try {
            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfig = IntArray(1)
            if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfig, 0) || numConfig[0] == 0) {
                return null
            }
            val cfg = configs[0] ?: return null
            val ctx = EGL14.eglCreateContext(
                display, cfg, EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
            )
            if (ctx == EGL14.EGL_NO_CONTEXT) return null
            val surf = EGL14.eglCreatePbufferSurface(
                display, cfg,
                intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0,
            )
            if (surf == EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroyContext(display, ctx)
                return null
            }
            try {
                EGL14.eglMakeCurrent(display, surf, surf, ctx)
                val maxTex = IntArray(1)
                GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxTex, 0)
                val extStr = GLES20.glGetString(GLES20.GL_EXTENSIONS).orEmpty()
                GlesCapabilities(
                    vendor = GLES20.glGetString(GLES20.GL_VENDOR).orEmpty(),
                    renderer = GLES20.glGetString(GLES20.GL_RENDERER).orEmpty(),
                    version = GLES20.glGetString(GLES20.GL_VERSION).orEmpty(),
                    maxTextureSize = maxTex[0],
                    extensions = extStr.split(' ').filter { it.isNotBlank() }.toSet(),
                )
            } finally {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(display, surf)
                EGL14.eglDestroyContext(display, ctx)
            }
        } finally {
            EGL14.eglTerminate(display)
        }
    }
}
