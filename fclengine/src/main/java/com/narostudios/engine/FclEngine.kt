package com.narostudios.engine

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.Surface
import com.tungsten.fcl.FCLApp
import com.tungsten.fclauncher.bridge.FCLBridge
import com.tungsten.fclauncher.bridge.FCLBridgeCallback
import com.oracle.dalvik.VMLauncher
import java.io.File

interface EngineListener {
    fun onLog(line: String)
    fun onCursorModeChange(grabbed: Boolean)
    /** Called exactly once when the JVM returns, crashes the launch sequence, or fails before starting. */
    fun onExit(code: Int, reason: String?)
}

/**
 * Starts Minecraft in-process through the vendored FoldCraftLauncher native bridge (libpojavexec, GPL-3.0).
 *
 * A JVM can only be created once per process, so this must run in the dedicated `:game` process and that
 * process must be torn down after [EngineListener.onExit]. Derived from FoldCraftLauncher's
 * `FCLauncher.java` (launch ordering, library path, dlopen order, environment) for the GL4ES renderer.
 */
class FclEngine(private val context: Context) {
    val runtime = EngineRuntime(context)
    private var bridge: FCLBridge? = null

    /** Builds the exact argv for the JVM (delegates to the pure, unit-tested [EngineArgs]). */
    fun buildArgs(req: EngineLaunchRequest, javaHome: File, libraryPath: String, nativeDir: String): List<String> =
        EngineArgs.build(
            req, javaHome, libraryPath, nativeDir,
            lwjglJars = runtime.lwjglJars().map { it.absolutePath },
            lwjglNatives = runtime.lwjglNativesDir(), jnaDir = runtime.jnaDir, wrapperJar = runtime.wrapperJar,
            tmpDir = context.cacheDir.absolutePath, osVersion = Build.VERSION.RELEASE,
        )

    /** Colon-separated loader path, mirroring FoldCraftLauncher's order. */
    fun libraryPath(javaHome: File, nativeDir: String): String {
        val javaLib = EngineRuntime.findLib(javaHome, "libjava.so")?.parentFile
        val jvmLib = EngineRuntime.findLib(javaHome, "libjvm.so")?.parentFile
        val jliLib = EngineRuntime.findLib(javaHome, "libjli.so")?.parentFile
        return listOfNotNull(
            javaLib?.absolutePath, jliLib?.absolutePath, jvmLib?.absolutePath,
            runtime.jnaDir.absolutePath,
            "/system/lib64", "/vendor/lib64", "/vendor/lib64/hw", "/system_ext/lib64",
            runtime.lwjglNativesDir().absolutePath, nativeDir,
        ).distinct().joinToString(":")
    }

    /**
     * Starts the JVM on a background thread. Must be called after the render [surface] exists.
     * Every failure path ends in [EngineListener.onExit] so the UI can always report what happened.
     */
    fun start(activity: Activity, surface: Surface, widthPx: Int, heightPx: Int, req: EngineLaunchRequest, listener: EngineListener) {
        check(bridge == null) { "Engine already started in this process" }
        FCLApp.attach(activity)
        val nativeDir = context.applicationInfo.nativeLibraryDir
        val javaMajor = runtime.resolveJava(req.javaMajor)
        if (javaMajor == null) { listener.onExit(-1, "No bundled Java runtime satisfies Java ${req.javaMajor}"); return }
        if (!runtime.isJavaInstalled(javaMajor) || !runtime.isSupportInstalled()) {
            listener.onExit(-1, "Runtime files are not unpacked (Java $javaMajor)"); return
        }
        val javaHome = runtime.javaHome(javaMajor)
        req.logFile.parentFile?.mkdirs()

        val b = FCLBridge()
        bridge = b
        b.setLogPath(req.logFile.absolutePath)
        b.setGameDir(req.gameDir.absolutePath)          // non-null game dir selects the Minecraft (non-AWT) window path
        b.setScaleFactor(1.0)
        b.setThread(Thread({
            try {
                val libPath = libraryPath(javaHome, nativeDir)
                applyEnvironment(b, javaHome, libPath, nativeDir, req)
                b.chdir(req.gameDir.absolutePath)
                preloadJava(b, javaHome)
                b.dlopen("$nativeDir/libopenal.so")
                b.dlopen("$nativeDir/$GL_LIB")
                val args = buildArgs(req.copy(javaMajor = javaMajor), javaHome, libPath, nativeDir)
                b.setLdLibraryPath(libPath)
                b.setupExitTrap(b)
                FCLBridge.initializeHooks()
                val code = VMLauncher.launchJVM(args.toTypedArray())
                b.onExit(code)                          // reports through the callback below
            } catch (t: Throwable) {
                listener.onLog("Engine failure: $t")
                listener.onExit(-1, "Engine failed before the game started: ${t.message ?: t.javaClass.simpleName}")
            }
        }, "naro-jvm"))
        b.execute(surface, object : FCLBridgeCallback {
            override fun onCursorModeChange(mode: Int) = listener.onCursorModeChange(mode == FCLBridge.CursorDisabled)
            override fun onLog(log: String) = listener.onLog(log)
            override fun onExit(code: Int) = listener.onExit(code, if (code == 0) null else "The game exited with code $code")
        })
        b.pushEventWindow(widthPx, heightPx)
    }

    private fun applyEnvironment(b: FCLBridge, javaHome: File, libPath: String, nativeDir: String, req: EngineLaunchRequest) {
        val env = linkedMapOf(
            "HOME" to req.gameDir.absolutePath,
            "JAVA_HOME" to javaHome.absolutePath,
            "FCL_NATIVEDIR" to nativeDir, "POJAV_NATIVEDIR" to nativeDir,
            "TMPDIR" to context.cacheDir.absolutePath,
            "PATH" to "${javaHome.absolutePath}/bin:" + (System.getenv("PATH") ?: ""),
            "LD_LIBRARY_PATH" to libPath,
            "FORCE_VSYNC" to "false",
            "ALSOFT_DRIVERS" to "opensl",
            "DALVIK_JAVAVM" to FCLBridge.getJavaVMPointer().toString(),
            "DALVIK_APPLICATION" to FCLBridge.jObjectToString(context.applicationContext),
            // Holy-GL4ES renderer settings (FoldCraftLauncher defaults)
            "LIBGL_ES" to "2", "LIBGL_MIPMAP" to "3", "LIBGL_NORMALIZE" to "1",
            "LIBGL_NOINTOVLHACK" to "1", "LIBGL_NOERROR" to "1", "POJAV_RENDERER" to "opengles2",
        )
        env.forEach { (k, v) -> b.setenv(k, v) }
    }

    /** dlopen order from FoldCraftLauncher: core JRE libraries first, then every remaining .so. */
    private fun preloadJava(b: FCLBridge, javaHome: File) {
        fun lib(n: String) = EngineRuntime.findLib(javaHome, n)?.absolutePath
        listOf("libjli.so", "libjvm.so", "libfreetype.so", "libverify.so", "libjava.so", "libnet.so", "libnio.so",
            "libawt.so", "libawt_headless.so", "libfontmanager.so").forEach { n -> lib(n)?.let { b.dlopen(it) } }
        javaHome.walkTopDown().filter { it.isFile && it.name.endsWith(".so") }.forEach { b.dlopen(it.absolutePath) }
    }

    // --- Input (all thread-safe thin wrappers over the bridge) ---------------------------------
    fun windowSize(w: Int, h: Int) { bridge?.pushEventWindow(w, h) }
    fun pointer(x: Float, y: Float) { bridge?.pushEventPointer(x, y) }
    fun lookDelta(dx: Float, dy: Float) { FCLBridge.pushEventLookDelta(dx, dy) }
    fun mouseButton(left: Boolean, press: Boolean) { bridge?.pushEventMouseButton(if (left) FCLBridge.Button1 else FCLBridge.Button2, press) }
    fun mouseButton(button: Int, press: Boolean) { bridge?.pushEventMouseButton(button, press) }
    fun scroll(up: Boolean) {
        val b = bridge ?: return
        val btn = if (up) FCLBridge.Button4 else FCLBridge.Button5
        b.pushEventMouseButton(btn, true); b.pushEventMouseButton(btn, false)
    }
    /** [fclKeycode] is a FCLKeycodes constant; use [com.tungsten.fclauncher.keycodes.AndroidKeycodeMap] for hardware keys. */
    fun key(fclKeycode: Int, character: Int, press: Boolean) { bridge?.pushEventKey(fclKeycode, character, press) }
    fun typedChar(c: Char) { bridge?.pushEventChar(c) }

    companion object {
        const val GL_LIB = EngineArgs.GL_LIB
    }
}
