package com.narostudios.engine.rendering

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import kotlinx.serialization.Serializable

@Serializable
enum class RendererBackend(
    val id: String,
    val displayName: String,
    val description: String,
) {
    GLES_TRANSLATION(
        id = "gles_translation",
        displayName = "OpenGL-over-GLES (GL4ES)",
        description = "Translates desktop OpenGL calls to Android OpenGL ES 2/3.",
    ),
    ANGLE_GLES3(
        id = "angle_gles3",
        displayName = "ANGLE (Vulkan / GLES3)",
        description = "Uses ANGLE OpenGL ES implementation when bundled.",
    ),
    CUSTOM_GL(
        id = "custom_gl",
        displayName = "Custom libGL",
        description = "Uses a user-provided Android ARM64 libGL.so in runtimes/natives.",
    ),
}

data class GlesCapabilities(
    val vendor: String,
    val renderer: String,
    val version: String,
    val maxTextureSize: Int,
    val extensions: Set<String>,
)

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
