package com.narostudios.engine

import android.content.Context
import android.content.res.AssetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths

/**
 * Unpacks the arm64 Java runtimes, patched LWJGL, JNA and launch wrapper that scripts/prepare-engine-assets.sh
 * packaged into the APK (all taken from the pinned FoldCraftLauncher commit, GPL-3.0).
 */
class EngineRuntime(private val context: Context) {
    private val assets: AssetManager = context.assets

    /** Same location FoldCraftLauncher uses (`getDir("runtime")`). */
    val runtimeDir: File = context.getDir("runtime", Context.MODE_PRIVATE)
    val lwjglDir = File(runtimeDir, "lwjgl")
    val jnaDir = File(runtimeDir, "jna")
    val wrapperJar = File(runtimeDir, "game/MioLaunchWrapper.jar")
    val libPatcherJar = File(runtimeDir, "game/MioLibPatcher.jar")

    /** Java majors bundled in the APK. Requirements above 21 are not satisfiable. */
    val bundledJava: List<Int> get() = (assets.list("app_runtime/java") ?: emptyArray<String>())
        .mapNotNull { it.removePrefix("jre").toIntOrNull() }.sorted()

    /** Never silently substitutes a *lower* version; a higher bundled one is allowed (Java is backward compatible). */
    fun resolveJava(required: Int): Int? = bundledJava.firstOrNull { it >= required }

    fun javaHome(major: Int) = File(runtimeDir, "java/jre$major")

    private fun bundledVersion(major: Int): String? = try {
        assets.open("app_runtime/java/jre$major/version").bufferedReader().use { it.readText().trim() }
    } catch (e: Exception) { null }

    fun isJavaInstalled(major: Int): Boolean {
        val want = bundledVersion(major) ?: return false
        val have = File(javaHome(major), "version").takeIf { it.isFile }?.readText()?.trim()
        return have == want && findLib(javaHome(major), "libjvm.so") != null
    }

    fun isSupportInstalled(): Boolean {
        val marker = File(runtimeDir, ".support-installed")
        return marker.isFile && marker.readText().trim() == stamp() && wrapperJar.isFile &&
            File(lwjglDir, "3.3.3/natives/arm64-v8a").isDirectory
    }

    suspend fun installJava(major: Int, progress: (String) -> Unit = {}) = withContext(Dispatchers.IO) {
        val version = bundledVersion(major) ?: error("Java $major is not bundled in this build")
        val dir = javaHome(major)
        progress("Unpacking Java $major")
        dir.deleteRecursively(); dir.mkdirs()
        // Order matters: universal part first, then the arm64 binaries, like FoldCraftLauncher.
        for (part in listOf("universal.tar.xz", "bin-arm64.tar.xz")) {
            progress("Unpacking Java $major ($part)")
            assets.open("app_runtime/java/jre$major/$part").use { untarXz(it, dir) }
        }
        findLib(dir, "libjvm.so") ?: error("Java $major archive did not contain libjvm.so")
        File(dir, "version").writeText(version)
    }

    suspend fun installSupport(progress: (String) -> Unit = {}) = withContext(Dispatchers.IO) {
        progress("Unpacking LWJGL, JNA and launch wrapper")
        lwjglDir.deleteRecursively(); jnaDir.deleteRecursively(); File(runtimeDir, "game").deleteRecursively()
        copyAssets("app_runtime/lwjgl", lwjglDir)
        copyAssets("app_runtime/jna", jnaDir)
        copyAssets("game", File(runtimeDir, "game"))
        File(runtimeDir, ".support-installed").writeText(stamp())
    }

    /** Re-extract support files after the app is updated. */
    private fun stamp(): String = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()

    fun lwjglJars(version: String = "3.3.3"): List<File> =
        File(lwjglDir, version).listFiles { f -> f.name.endsWith(".jar") }?.sortedBy { it.name }.orEmpty()

    fun lwjglNativesDir(version: String = "3.3.3") = File(lwjglDir, "$version/natives/arm64-v8a")

    // --- internals -----------------------------------------------------------------------------

    private fun copyAssets(path: String, dest: File) {
        val children = assets.list(path)
        if (children.isNullOrEmpty()) {            // a file (or empty dir)
            dest.parentFile?.mkdirs()
            assets.open(path).use { input -> dest.outputStream().use { input.copyTo(it) } }
            return
        }
        dest.mkdirs()
        for (c in children) copyAssets("$path/$c", File(dest, c))
    }

    private suspend fun untarXz(input: java.io.InputStream, into: File) {
        val root = into.canonicalFile
        TarArchiveInputStream(XZCompressorInputStream(input.buffered())).use { tar ->
            var entry = tar.nextEntry as TarArchiveEntry?
            while (entry != null) {
                currentCoroutineContext().ensureActive()
                val name = entry.name.removePrefix("./")
                if (name.isNotEmpty()) {
                    val out = File(root, name).canonicalFile
                    require(out.path == root.path || out.path.startsWith(root.path + File.separator)) { "Archive entry escapes target: $name" }
                    when {
                        entry.isDirectory -> out.mkdirs()
                        entry.isSymbolicLink -> {
                            out.parentFile?.mkdirs(); Files.deleteIfExists(out.toPath())
                            Files.createSymbolicLink(out.toPath(), Paths.get(entry.linkName))
                        }
                        else -> {
                            out.parentFile?.mkdirs()
                            out.outputStream().buffered().use { tar.copyTo(it) }
                            if (entry.mode and 0b001_001_001 != 0) out.setExecutable(true, false)
                        }
                    }
                }
                entry = tar.nextEntry as TarArchiveEntry?
            }
        }
    }

    companion object {
        /** Finds a library by file name anywhere under [home]; layouts differ between Java 8 and 9+. */
        fun findLib(home: File, name: String): File? = home.walkTopDown().firstOrNull { it.isFile && it.name == name }
    }
}
