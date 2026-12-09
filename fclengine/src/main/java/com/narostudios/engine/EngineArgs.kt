package com.narostudios.engine

import java.io.File

/** Pure construction of the JVM argv, mirroring FoldCraftLauncher's DefaultLauncher/FCLauncher argument rules. */
object EngineArgs {
    const val GL_LIB = "libgl4es_114.so"
    const val EGL_LIB = "libEGL.so"
    const val WRAPPER_MAIN = "mio.Wrapper"
    private val JNA = Regex("jna-(\\d+\\.\\d+\\.\\d+)\\.jar")

    fun build(
        req: EngineLaunchRequest, javaHome: File, libraryPath: String, nativeDir: String,
        lwjglJars: List<String>, lwjglNatives: File, jnaDir: File, wrapperJar: File, tmpDir: String, osVersion: String,
    ): List<String> {
        require(req.classpath.isNotEmpty()) { "Classpath is empty" }
        val clientJar = req.classpath.last()
        val gameCp = req.classpath.dropLast(1)
        val jnaVersion = JNA.find(req.classpath.joinToString(":"))?.groupValues?.get(1)
        val jnaPath = jnaVersion?.let { File(jnaDir, "$it/natives/arm64-v8a") }?.takeIf { it.isDirectory } ?: lwjglNatives

        val fixed = listOf(
            "-Dfile.encoding=UTF-8", "-Dsun.stdout.encoding=UTF-8", "-Dsun.stderr.encoding=UTF-8",
            "-Djava.rmi.server.useCodebaseOnly=true",
            "-Dcom.sun.jndi.rmi.object.trustURLCodebase=false",
            "-Dcom.sun.jndi.cosnaming.object.trustURLCodebase=false",
            "-Dlog4j2.formatMsgNoLookups=true",
            "-Dminecraft.client.jar=$clientJar",
            "-Djava.io.tmpdir=$tmpDir",
            "-Duser.home=${req.gameDir.absolutePath}",
            "-Dos.name=Linux", "-Dos.version=Android-$osVersion",
            "-Dorg.lwjgl.opengl.libname=$GL_LIB", "-Dorg.lwjgl.egl.libname=$EGL_LIB",
            "-Dorg.lwjgl.openal.libname=$nativeDir/libopenal.so",
            "-Dorg.lwjgl.freetype.libname=$lwjglNatives/libfreetype.so",
            "-Dorg.lwjgl.librarypath=$lwjglNatives",
            "-Dorg.lwjgl.system.allocator=system",
            "-Djna.boot.library.path=$jnaPath",
            "-Dfml.earlyprogresswindow=false", "-Dloader.disable_forked_guis=true",
            "-Dglfwstub.initEgl=false",
            "-Djdk.lang.Process.launchMechanism=FORK",
            "-Djava.library.path=$libraryPath",
        )

        // The engine owns the classpath and native path; everything else from the version JSON is kept.
        val passthrough = ArrayList<String>()
        var skipNext = false
        for (a in req.jvmArgs) {
            if (skipNext) { skipNext = false; continue }
            when {
                a == "-cp" || a == "-classpath" -> skipNext = true
                a.startsWith("-Djava.library.path=") -> Unit
                else -> passthrough += a
            }
        }
        val cp = (lwjglJars + gameCp + wrapperJar.absolutePath + clientJar).joinToString(":")
        val pkg = req.mainClass.substringBeforeLast('.', "")
        val exports = if (req.javaMajor > 8 && pkg.isNotEmpty()) listOf("--add-exports", "$pkg/$pkg=ALL-UNNAMED") else emptyList()

        // argv[0] is the program name only (Pojav/Amethyst/FCL pattern).
        // An absolute path under app_runtime triggers JLI ExecJRE → execve, which
        // Android 10+ rejects for files in the writable app data directory (W^X).
        // JAVA_HOME + PATH select the runtime; libjli is already dlopen'd in-process.
        return listOf("java") + fixed + passthrough + listOf("-cp", cp) + exports +
            listOf(WRAPPER_MAIN, req.mainClass) + req.gameArgs
    }
}

/** Pure runtime selection: the smallest bundled Java that satisfies the requirement; never an older one. */
object JavaSelect {
    fun resolve(bundled: List<Int>, required: Int): Int? = bundled.sorted().firstOrNull { it >= required }
}
