package com.narostudios.launcher.diag

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20

data class GlInfo(val vendor: String, val renderer: String, val version: String)

/** Creates a throwaway EGL pbuffer context to read real GL strings. Returns null when it cannot be done (never fakes values). */
object GlProbe {
    fun probe(): GlInfo? {
        var display = EGL14.EGL_NO_DISPLAY; var ctx = EGL14.EGL_NO_CONTEXT; var surf = EGL14.EGL_NO_SURFACE
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val v = IntArray(2)
            if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, v, 0, v, 1)) return null
            val cfgAttr = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE)
            val cfgs = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
            if (!EGL14.eglChooseConfig(display, cfgAttr, 0, cfgs, 0, 1, n, 0) || n[0] == 0) return null
            ctx = EGL14.eglCreateContext(display, cfgs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            surf = EGL14.eglCreatePbufferSurface(display, cfgs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            if (!EGL14.eglMakeCurrent(display, surf, surf, ctx)) return null
            return GlInfo(GLES20.glGetString(GLES20.GL_VENDOR) ?: "?", GLES20.glGetString(GLES20.GL_RENDERER) ?: "?", GLES20.glGetString(GLES20.GL_VERSION) ?: "?")
        } catch (_: Throwable) { return null } finally {
            try {
                if (display != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (surf != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surf)
                    if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, ctx)
                    EGL14.eglTerminate(display)
                }
            } catch (_: Throwable) {}
        }
    }

    /** Probes once and remembers the result on disk so crash reports from other processes can include it. */
    fun probeAndCache(context: Context): GlInfo? = probe()?.also {
        java.io.File(context.filesDir, "gl-info.txt").writeText("${it.vendor}\n${it.renderer}\n${it.version}\n")
    }

    fun cached(context: Context): GlInfo? = try {
        java.io.File(context.filesDir, "gl-info.txt").readLines().let { GlInfo(it[0], it[1], it[2]) }
    } catch (_: Exception) { null }
}
