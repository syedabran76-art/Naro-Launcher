package com.narostudios.launcher.diag

data class CauseAnalysis(val label: String, val explanation: String, val evidence: String?, val identified: Boolean) {
    companion object {
        val UNKNOWN = CauseAnalysis("Unknown", "The cause could not be identified from the available output. See the full logs below.", null, false)
    }
}

/**
 * Maps real output (JVM stdout/stderr, logcat, Android exit info) to a cause ONLY when a known signature is present.
 * Anything else is reported as Unknown; nothing is guessed.
 */
object CrashAnalyzer {
    private class Rule(val label: String, val explanation: String, val pattern: Regex)

    private val rules = listOf(
        Rule("JVM heap could not be reserved", "The JVM could not allocate the requested memory (-Xmx). Lower the memory allocation for this instance.",
            Regex("Could not reserve enough space|Initial heap size set to a larger value|Invalid maximum heap size|Too small maximum heap")),
        Rule("Out of memory", "The game ran out of Java heap memory. Increase the memory allocation (if the device allows) or lower render distance and remove heavy mods.",
            Regex("java\\.lang\\.OutOfMemoryError")),
        Rule("Android low-memory kill", "Android terminated the game process because the device ran low on memory. Close other apps and lower the memory allocation.",
            Regex("(?i)low memory|REASON_LOW_MEMORY|lowmemorykiller")),
        Rule("Native library failed to load", "A native (.so) library could not be loaded. The library may be missing from the APK, built for another ABI, or have unresolved symbols.",
            Regex("UnsatisfiedLinkError|dlopen failed|cannot locate symbol|library \"[^\"]+\" not found")),
        Rule("Java version too old", "A class file was compiled for a newer Java than the runtime in use. Use a newer Java runtime for this game or mod.",
            Regex("UnsupportedClassVersionError|Unsupported class file major version")),
        Rule("Main class not found", "The JVM could not load the Minecraft main class. The classpath or game files are probably incomplete; try repairing the installation.",
            Regex("Could not find or load main class|ClassNotFoundException: net\\.minecraft\\.client\\.main\\.Main|Error: Unable to initialize main class")),
        Rule("Missing class or library", "A required class is missing from the classpath. A library failed to download or a mod dependency is missing.",
            Regex("NoClassDefFoundError|ClassNotFoundException")),
        Rule("GLFW / window creation failed", "The game could not create its window or OpenGL context through GLFW. This points to the graphics bridge or renderer, not to game files.",
            Regex("GLFW error|GLFW_API_UNAVAILABLE|Failed to initialize GLFW|Failed to create the GLFW window|glfwInit|GLFW_PLATFORM_ERROR")),
        Rule("EGL / OpenGL error", "EGL or OpenGL reported a failure while setting up rendering. Device GPU or driver support may be the cause.",
            Regex("eglMakeCurrent|eglCreateContext|eglChooseConfig|EGL_BAD_|GL_INVALID_OPERATION|Unable to create a context")),
        Rule("JVM fatal error", "The Java runtime itself crashed (hs_err). This is usually a native/JIT/driver fault rather than a game bug.",
            Regex("A fatal error has been detected by the Java Runtime Environment|hs_err_pid")),
        Rule("Native crash (signal)", "The process was killed by a native signal (for example SIGSEGV/SIGABRT) in native code.",
            Regex("Fatal signal \\d+|SIGSEGV|SIGABRT|SIGBUS|REASON_CRASH_NATIVE|signal \\d+ \\(SIG")),
        Rule("Storage full", "The device ran out of storage space while writing game files.",
            Regex("No space left on device|ENOSPC")),
        Rule("Permission denied", "A file or directory could not be accessed. Check storage access for the game directory.",
            Regex("Permission denied|EACCES")),
        Rule("Uncaught Java exception", "Minecraft's main thread ended with an uncaught Java exception. See the evidence line and the full log for the stack trace.",
            Regex("Exception in thread \"(main|Render thread)\"")),
    )

    /** [sources] are texts (log tails, exit descriptions) searched in order; the first rule that matches any source wins by rule priority. */
    fun analyze(sources: List<String>): CauseAnalysis {
        val lines = sources.flatMap { it.lines() }
        for (r in rules) {
            val hit = lines.firstOrNull { r.pattern.containsMatchIn(it) } ?: continue
            return CauseAnalysis(r.label, r.explanation, hit.trim().take(300), true)
        }
        return CauseAnalysis.UNKNOWN
    }
}

/** Recognises real Minecraft/LWJGL/JVM console lines that mark progress or failures. */
object StageDetector {
    data class Hit(val stage: Stage, val status: StageStatus, val detail: String)

    fun onLine(line: String): Hit? = when {
        Regex("Error occurred during initialization of VM|Could not create the Java Virtual Machine|Error: trying to exec").containsMatchIn(line) ->
            Hit(Stage.START_JVM, StageStatus.FAILED, line.trim().take(200))
        Regex("Could not find or load main class|ClassNotFoundException: net\\.minecraft\\.client\\.main\\.Main|UnsupportedClassVersionError|Exception in thread \"main\"").containsMatchIn(line) ->
            Hit(Stage.INIT_MINECRAFT, StageStatus.FAILED, line.trim().take(200))
        Regex("GLFW error|Failed to initialize GLFW|Failed to create the GLFW window").containsMatchIn(line) ->
            Hit(Stage.INIT_GLFW, StageStatus.FAILED, line.trim().take(200))
        Regex("eglMakeCurrent|eglCreateContext|Unable to create a context").containsMatchIn(line) ->
            Hit(Stage.INIT_RENDERER, StageStatus.FAILED, line.trim().take(200))
        line.contains("Setting user:") || line.contains("Environment:") || line.contains("Loading Minecraft") ->
            Hit(Stage.INIT_MINECRAFT, StageStatus.STARTED, line.trim().take(140))
        line.contains("Backend library: LWJGL") ->
            Hit(Stage.INIT_GLFW, StageStatus.STARTED, line.substringAfter("Backend library:").trim())
        line.contains("Loaded renderer library:") || Regex("MobileGlues|GL4ES|ANGLE").containsMatchIn(line) ->
            Hit(Stage.INIT_RENDERER, StageStatus.STARTED, line.trim().take(140))
        Regex("Created: \\d+x\\d+x\\d+ minecraft:textures/atlas").containsMatchIn(line) ->
            Hit(Stage.INIT_RENDERER, StageStatus.COMPLETED, "Texture atlas created")
        line.contains("OpenAL initialized") || line.contains("Reloading ResourceManager") ->
            Hit(Stage.LOADING_MAIN_MENU, StageStatus.STARTED, line.trim().take(140))
        line.contains("Sound engine started") ->
            Hit(Stage.GAME_STARTED, StageStatus.COMPLETED, "Sound engine started (client finished loading)")
        line.contains("Starting integrated minecraft server") || line.contains("Preparing level") || Regex("Loaded \\d+ advancements").containsMatchIn(line) ->
            Hit(Stage.WORLD_LOADED, StageStatus.COMPLETED, line.trim().take(140))
        else -> null
    }
}
