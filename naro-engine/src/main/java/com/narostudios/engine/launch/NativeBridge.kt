package com.narostudios.engine.launch

import android.content.Context
import android.system.Os
import android.view.Surface
import com.oracle.dalvik.VMLauncher
import net.kdt.pojavlaunch.ExitActivity
import net.kdt.pojavlaunch.Logger
import net.kdt.pojavlaunch.utils.JREUtils
import org.lwjgl.glfw.CallbackBridge

/**
 * Unified JNI bridge delegating NARO ENGINE's launch, surface, stdio, and input lifecycle
 * to the PojavLauncher / Amethyst-Android native libraries (`libpojavexec.so`, `libexithook.so`, `libpojavexec_awt.so`).
 */
class NativeBridge(
    private val onCursorModeChanged: (grabbed: Boolean) -> Unit = {},
) {
    private var loaded = false
    private val grabListener = CallbackBridge.GrabListener { grabbed ->
        onCursorModeChanged(grabbed)
    }

    fun load(context: Context? = null): Boolean {
        if (loaded) return true
        val ok = JREUtils.ensureLibrariesLoaded()
        if (!ok) return false
        if (context != null) {
            CallbackBridge.setAppContext(context)
        }
        CallbackBridge.addGrabListener(grabListener)
        try {
            CallbackBridge.nativeSetInputReady(true)
        } catch (_: UnsatisfiedLinkError) {
        }
        loaded = true
        return true
    }

    fun release() {
        if (!loaded) return
        try {
            CallbackBridge.removeGrabListener(grabListener)
            try {
                CallbackBridge.nativeSetInputReady(false)
            } catch (_: UnsatisfiedLinkError) {
            }
            nativeDetachSurface()
        } finally {
            loaded = false
        }
    }

    fun nativeInitInputCallbacks() {
        CallbackBridge.addGrabListener(grabListener)
        try {
            CallbackBridge.nativeSetInputReady(true)
        } catch (_: UnsatisfiedLinkError) {
        }
    }

    fun nativeShutdownInputCallbacks() {
        CallbackBridge.removeGrabListener(grabListener)
        try {
            CallbackBridge.nativeSetInputReady(false)
        } catch (_: UnsatisfiedLinkError) {
        }
    }

    fun nativeClearInputQueue() {
        // Input stack is managed natively by input_bridge_v3.c
    }

    fun nativeAttachSurface(surface: Surface, width: Int, height: Int) {
        CallbackBridge.physicalWidth = width
        CallbackBridge.physicalHeight = height
        JREUtils.setupBridgeWindow(surface)
        CallbackBridge.sendUpdateWindowSize(width, height)
    }

    fun nativeResizeSurface(width: Int, height: Int) {
        CallbackBridge.physicalWidth = width
        CallbackBridge.physicalHeight = height
        CallbackBridge.sendUpdateWindowSize(width, height)
    }

    fun nativeDetachSurface() {
        try {
            JREUtils.releaseBridgeWindow()
        } catch (_: Throwable) {
        }
    }

    fun nativeSetAudioPaused(paused: Boolean) {
        // Handled by OpenAL / Android audio focus
    }

    fun nativePushKey(keycode: Int, mods: Int, pressed: Boolean) {
        CallbackBridge.nativeSendKey(keycode, 0, if (pressed) 1 else 0, mods)
    }

    fun nativePushChar(codepoint: Int) {
        CallbackBridge.sendChar(codepoint.toChar(), 0)
    }

    fun nativePushPointer(x: Float, y: Float) {
        CallbackBridge.sendCursorPos(x, y)
    }

    fun nativePushLookDelta(dx: Float, dy: Float) {
        val nx = CallbackBridge.mouseX + dx
        val ny = CallbackBridge.mouseY + dy
        CallbackBridge.sendCursorPos(nx, ny)
    }

    fun nativePushMouseButton(button: Int, pressed: Boolean) {
        CallbackBridge.sendMouseButton(button, pressed, 0)
    }

    fun nativePushScroll(xOffset: Float, yOffset: Float) {
        CallbackBridge.sendScroll(xOffset.toDouble(), yOffset.toDouble())
    }

    fun nativeSetEnv(key: String, value: String): Int {
        return try {
            Os.setenv(key, value, true)
            if (key == "LD_LIBRARY_PATH") {
                JREUtils.setLdLibraryPath(value)
            }
            0
        } catch (_: Throwable) {
            -1
        }
    }

    fun nativeChdir(path: String): Int = JREUtils.chdir(path)

    fun nativeDlopen(path: String): Long = if (JREUtils.dlopen(path)) 1L else 0L

    fun nativeCloseDl(handle: Long): Int = 0

    fun nativeGetLastError(): String = ""

    fun nativeRegisterRendererHandle(handle: Long, esVersionHint: Int) {
        // Pojav/Amethyst egl_bridge.c resolves EGL/GLES symbols dynamically via LIBGL_GLES & POJAVEXEC_EGL
    }

    fun nativeSetScreenDpi(dpi: Float) {
        CallbackBridge.setAndroidDpi(dpi)
    }

    fun nativeShutdownGraphics() {
        // Handled natively by egl_bridge.c pojavTerminate() and exit_hook.c
    }

    fun nativeRedirectStdio(logPath: String): Int {
        return try {
            Logger.begin(logPath)
            0
        } catch (_: Throwable) {
            -1
        }
    }

    fun nativeSetupPojavLifecycle(
        context: Context,
        exitListener: ExitActivity.ExitListener,
        logListener: Logger.eventLogListener? = null,
    ) {
        CallbackBridge.setAppContext(context)
        ExitActivity.setListener(exitListener)
        JREUtils.setupExitMethod(context.applicationContext)
        if (logListener != null) {
            Logger.setLogListener(logListener)
        }
        JREUtils.initializeHooks()
    }

    fun nativeInitJavaRuntime(javaHome: java.io.File, ldLibraryPath: String) {
        JREUtils.initJavaRuntime(javaHome, ldLibraryPath)
    }

    fun nativeLaunchJvm(libJliPath: String, args: Array<String>): Int {
        return VMLauncher.launchJVM(args)
    }
}
