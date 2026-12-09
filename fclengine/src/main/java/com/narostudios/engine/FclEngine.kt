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

enum class EngineStage { INIT_FCL, START_JVM }
enum class StageState { STARTED, COMPLETED, FAILED }

interface EngineListener {
    /** Real backend progress; emitted only when the corresponding step actually started/finished/failed. */
    fun onStage(stage: EngineStage, state: StageState, detail: String?) {}
    /** Engine's own diagnostics ([level] is DEBUG/INFO/WARNING/ERROR). Argument lists may contain credentials: callers must redact. */
    fun onEngineLog(level: String, message: String, t: Throwable? = null) {}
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
        listener.onEngineLog("INFO", "Engine start requested: surface ${widthPx}x$heightPx, Java ${req.javaMajor} required, gameDir=${req.gameDir}")
        val javaMajor = runtime.resolveJava(req.javaMajor)
        if (javaMajor == null) {
            listener.onStage(EngineStage.INIT_FCL, StageState.FAILED, "No bundled Java satisfies ${req.javaMajor}")
            listener.onExit(-1, "No bundled Java runtime satisfies Java ${req.javaMajor}"); return
        }
        if (!runtime.isJavaInstalled(javaMajor) || !runtime.isSupportInstalled()) {
            listener.onStage(EngineStage.INIT_FCL, StageState.FAILED, "Runtime not unpacked")
            listener.onExit(-1, "Runtime files are not unpacked (Java $javaMajor)"); return
        }
        val javaHome = runtime.javaHome(javaMajor)
        listener.onEngineLog("INFO", "Using Java $javaMajor at $javaHome; native libs at $nativeDir; abi=${Build.SUPPORTED_ABIS.joinToString()}")
        // Fix +x and refuse to call JLI if bin/java is missing/non-executable (device log: "trying to exec …/bin/java").
        val javaProblem = runtime.validateJavaHome(javaMajor)
        if (javaProblem != null) {
            listener.onEngineLog("ERROR", javaProblem)
            listener.onStage(EngineStage.INIT_FCL, StageState.FAILED, javaProblem)
            listener.onExit(-1, javaProblem)
            return
        }
        val javaBin = runtime.resolveJavaBinary(javaHome)
        listener.onEngineLog(
            "INFO",
            "Java launcher ok: ${javaBin?.absolutePath} size=${javaBin?.length()} exec=${javaBin?.canExecute()}",
        )
        req.logFile.parentFile?.mkdirs()

        listener.onStage(EngineStage.INIT_FCL, StageState.STARTED, "Loading native bridge (libpojavexec)")
        val b = try { FCLBridge() } catch (t: Throwable) {
            listener.onEngineLog("ERROR", "FCLBridge construction failed", t)
            listener.onStage(EngineStage.INIT_FCL, StageState.FAILED, t.toString()); listener.onExit(-1, "Engine failed to initialise: ${t.message ?: t.javaClass.simpleName}"); return
        }
        bridge = b
        b.setLogPath(req.logFile.absolutePath)
        b.setGameDir(req.gameDir.absolutePath)          // non-null game dir selects the Minecraft (non-AWT) window path
        b.setScaleFactor(1.0)
        b.setThread(Thread({
            try {
                val libPath = libraryPath(javaHome, nativeDir)
                listener.onEngineLog("DEBUG", "LD_LIBRARY_PATH=$libPath")
                applyEnvironment(b, javaHome, libPath, nativeDir, req)
                b.chdir(req.gameDir.absolutePath)
                preloadJava(b, javaHome, listener)
                dlopenLogged(b, "$nativeDir/libopenal.so", listener)
                dlopenLogged(b, "$nativeDir/$GL_LIB", listener)
                val args = buildArgs(req.copy(javaMajor = javaMajor), javaHome, libPath, nativeDir)
                listener.onEngineLog("INFO", "JVM argv (${args.size} entries): " + args.joinToString(" "))
                b.setLdLibraryPath(libPath)
                b.setupExitTrap(b)
                FCLBridge.initializeHooks()
                listener.onStage(EngineStage.START_JVM, StageState.STARTED, "Calling VMLauncher.launchJVM")
                val code = VMLauncher.launchJVM(args.toTypedArray())
                listener.onEngineLog("INFO", "launchJVM returned $code")
                b.onExit(code)                          // reports through the callback below
            } catch (t: Throwable) {
                listener.onEngineLog("ERROR", "Engine thread failed", t)
                listener.onStage(EngineStage.START_JVM, StageState.FAILED, t.toString())
                listener.onExit(-1, "Engine failed before the game started: ${t.message ?: t.javaClass.simpleName}")
            }
        }, "naro-jvm"))
        try {
            b.execute(surface, object : FCLBridgeCallback {
                override fun onCursorModeChange(mode: Int) = listener.onCursorModeChange(mode == FCLBridge.CursorDisabled)
                override fun onLog(log: String) = listener.onLog(log)
                override fun onExit(code: Int) = listener.onExit(code, if (code == 0) null else "The game exited with code $code")
            })
            listener.onStage(EngineStage.INIT_FCL, StageState.COMPLETED, "Native bridge loaded, surface attached")
        } catch (t: Throwable) {     // includes UnsatisfiedLinkError from System.loadLibrary in the bridge's static init
            listener.onEngineLog("ERROR", "FCLBridge.execute failed", t)
            listener.onStage(EngineStage.INIT_FCL, StageState.FAILED, t.toString())
            listener.onExit(-1, "Native bridge failed to start: ${t.message ?: t.javaClass.simpleName}")
            return
        }
        b.pushEventWindow(widthPx, heightPx)
    }

    private fun dlopenLogged(b: FCLBridge, path: String, listener: EngineListener): Boolean {
        val h = b.dlopen(path)
        if (h == 0L) listener.onEngineLog("WARNING", "dlopen failed (handle 0): $path") else listener.onEngineLog("DEBUG", "dlopen ok: $path")
        return h != 0L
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

    /** dlopen order from FoldCraftLauncher: core JRE libraries first, then every remaining .so. Failures are logged, not hidden. */
    private fun preloadJava(b: FCLBridge, javaHome: File, listener: EngineListener) {
        fun lib(n: String) = EngineRuntime.findLib(javaHome, n)?.absolutePath
        for (n in listOf("libjli.so", "libjvm.so", "libfreetype.so", "libverify.so", "libjava.so", "libnet.so", "libnio.so",
            "libawt.so", "libawt_headless.so", "libfontmanager.so")) {
            val p = lib(n)
            if (p == null) listener.onEngineLog(if (n in CORE_LIBS) "ERROR" else "DEBUG", "JRE library not found in runtime: $n")
            else dlopenLogged(b, p, listener)
        }
        var ok = 0; val failed = ArrayList<String>()
        javaHome.walkTopDown().filter { it.isFile && it.name.endsWith(".so") }.forEach { f ->
            if (b.dlopen(f.absolutePath) != 0L) ok++ else failed += f.name
        }
        listener.onEngineLog(if (failed.isEmpty()) "INFO" else "WARNING", "Preloaded $ok JRE libraries; ${failed.size} failed${if (failed.isEmpty()) "" else ": " + failed.take(15).joinToString()}")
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
        private val CORE_LIBS = setOf("libjli.so", "libjvm.so", "libjava.so")
    }
}
