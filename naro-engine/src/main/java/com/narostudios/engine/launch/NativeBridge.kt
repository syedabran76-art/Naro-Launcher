package com.narostudios.engine.launch

import android.view.Surface

/**
 * JNI bridge to NARO ENGINE's native C library (`libnaroengine.so`).
 * Developed by NARO STUDIOS.
 */
class NativeBridge(
    private val onCursorModeChanged: (grabbed: Boolean) -> Unit = {},
) {
    private var loaded = false

    fun load(): Boolean {
        if (loaded) return true
        return try {
            System.loadLibrary("naroengine")
            nativeInitInputCallbacks()
            loaded = true
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    fun release() {
        if (!loaded) return
        try {
            nativeClearInputQueue()
            nativeDetachSurface()
            nativeShutdownInputCallbacks()
        } finally {
            loaded = false
        }
    }

    /** Called from `naro_input_bridge.c` via JNI. */
    @Suppress("unused")
    fun onCursorGrabChanged(grabbed: Boolean) {
        onCursorModeChanged(grabbed)
    }

    external fun nativeInitInputCallbacks()
    external fun nativeShutdownInputCallbacks()
    external fun nativeClearInputQueue()
    external fun nativeAttachSurface(surface: Surface, width: Int, height: Int)
    external fun nativeResizeSurface(width: Int, height: Int)
    external fun nativeDetachSurface()
    external fun nativeGetSurfaceGeneration(): Long
    external fun nativeSetAudioPaused(paused: Boolean)

    external fun nativePushKey(keycode: Int, mods: Int, pressed: Boolean)
    external fun nativePushChar(codepoint: Int)
    external fun nativePushPointer(x: Float, y: Float)
    external fun nativePushLookDelta(dx: Float, dy: Float)
    external fun nativePushMouseButton(button: Int, pressed: Boolean)
    external fun nativePushScroll(xOffset: Float, yOffset: Float)

    external fun nativeSetEnv(key: String, value: String): Int
    external fun nativeChdir(path: String): Int
    external fun nativeDlopen(path: String): Long
    external fun nativeCloseDl(handle: Long): Int
    external fun nativeGetLastError(): String
    external fun nativeRegisterRendererHandle(handle: Long, esVersionHint: Int)
    external fun nativeSetScreenDpi(dpi: Float)
    external fun nativeIsEglReady(): Boolean
    external fun nativeShutdownGraphics()
    external fun nativeRedirectStdio(logPath: String): Int
    external fun nativeLaunchJvm(libJliPath: String, args: Array<String>): Int
}
