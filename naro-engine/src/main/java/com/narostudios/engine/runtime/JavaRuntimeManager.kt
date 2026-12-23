package com.narostudios.engine.runtime

import com.narostudios.engine.core.ElfInspector
import com.narostudios.engine.core.EngineBlockReason
import com.narostudios.engine.core.EngineException
import com.narostudios.engine.core.SafePath
import com.narostudios.engine.storage.EnginePaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Paths
import java.util.zip.ZipInputStream

sealed interface JavaRuntimeStatus {
    data class Ready(val major: Int, val home: File, val libJvm: File, val libJli: File?) : JavaRuntimeStatus
    data class IncompatibleArch(val major: Int, val detectedArch: String) : JavaRuntimeStatus
    data class Missing(val requiredMajor: Int, val installedMajors: List<Int>) : JavaRuntimeStatus
}

/**
 * Manages Android ARM64 Java runtimes for NARO ENGINE.
 * Never bundles or accepts incompatible desktop x86/x86_64 runtimes:
 * every runtime is verified via [ElfInspector] before selection.
 */
class JavaRuntimeManager(private val paths: EnginePaths) {

    fun installedMajors(): List<Int> {
        val dir = paths.javaRuntimesDir
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.mapNotNull { f ->
                if (!f.isDirectory) return@mapNotNull null
                val major = f.name.removePrefix("jre").toIntOrNull() ?: return@mapNotNull null
                if (findLib(f, "libjvm.so") != null) major else null
            }
            ?.sorted()
            .orEmpty()
    }

    fun selectMajor(requiredMajor: Int): Int? =
        installedMajors().firstOrNull { it >= requiredMajor }

    fun inspect(requiredMajor: Int): JavaRuntimeStatus {
        val installed = installedMajors()
        val chosen = selectMajor(requiredMajor)
            ?: return JavaRuntimeStatus.Missing(requiredMajor, installed)
        val home = paths.javaHome(chosen)
        val libJvm = findLib(home, "libjvm.so")
            ?: return JavaRuntimeStatus.Missing(requiredMajor, installed)
        val elf = ElfInspector.inspect(libJvm)
        if (!elf.isAndroidArm64) {
            return JavaRuntimeStatus.IncompatibleArch(chosen, elf.archName)
        }
        val libJli = findLib(home, "libjli.so")
        return JavaRuntimeStatus.Ready(chosen, home, libJvm, libJli)
    }

    fun requireReady(requiredMajor: Int): JavaRuntimeStatus.Ready = when (val s = inspect(requiredMajor)) {
        is JavaRuntimeStatus.Ready -> s
        is JavaRuntimeStatus.IncompatibleArch -> throw EngineException.Blocked(
            EngineBlockReason.INCOMPATIBLE_ARCHITECTURE,
            "Java ${s.major} runtime is ${s.detectedArch}; Android ARM64 (arm64-v8a) is required.",
        )
        is JavaRuntimeStatus.Missing -> throw EngineException.Blocked(
            EngineBlockReason.NO_JAVA_RUNTIME,
            "Minecraft requires Java $requiredMajor (installed ARM64 runtimes: ${
                if (s.installedMajors.isEmpty()) "none" else s.installedMajors.joinToString()
            }). Import an Android ARM64 JRE in Tune > Java runtimes.",
        )
    }

    /**
     * Installs an Android ARM64 Java runtime from a `.tar.xz` or `.zip` stream into `runtimes/java/jre<major>`.
     * Validates ELF architecture after extraction and deletes incompatible archives.
     */
    suspend fun installFromArchive(
        major: Int,
        input: InputStream,
        isZip: Boolean = false,
        onProgress: (String) -> Unit = {},
    ): JavaRuntimeStatus.Ready = withContext(Dispatchers.IO) {
        val target = paths.javaHome(major)
        val staging = File(paths.javaRuntimesDir, ".staging-jre$major")
        staging.deleteRecursively()
        staging.mkdirs()

        try {
            onProgress("Extracting Java $major runtime")
            if (isZip) extractZip(input, staging) else extractTarXz(input, staging)

            // Handle archives that wrap everything in a single top-level directory (e.g. jdk-21/...)
            val children = staging.listFiles()?.toList().orEmpty()
            val effectiveRoot = if (children.size == 1 && children[0].isDirectory && findLib(children[0], "libjvm.so") != null) {
                children[0]
            } else {
                staging
            }

            val libJvm = findLib(effectiveRoot, "libjvm.so")
                ?: throw EngineException.Unsupported("Archive does not contain libjvm.so")
            val elf = ElfInspector.inspect(libJvm)
            if (!elf.isAndroidArm64) {
                throw EngineException.Blocked(
                    EngineBlockReason.INCOMPATIBLE_ARCHITECTURE,
                    "Rejected Java $major archive: libjvm.so is ${elf.archName}, expected arm64-v8a.",
                )
            }

            target.deleteRecursively()
            if (effectiveRoot != staging) {
                if (!effectiveRoot.renameTo(target)) {
                    effectiveRoot.copyRecursively(target, overwrite = true)
                }
            } else {
                if (!staging.renameTo(target)) {
                    staging.copyRecursively(target, overwrite = true)
                }
            }
            staging.deleteRecursively()
            requireReady(major)
        } catch (t: Throwable) {
            staging.deleteRecursively()
            throw t
        }
    }

    fun buildLibraryPath(javaHome: File, appNativeDir: String): String {
        val dirs = listOfNotNull(
            findLib(javaHome, "libjava.so")?.parentFile?.absolutePath,
            findLib(javaHome, "libjli.so")?.parentFile?.absolutePath,
            findLib(javaHome, "libjvm.so")?.parentFile?.absolutePath,
            paths.nativesDir.absolutePath,
            appNativeDir,
            "/system/lib64",
            "/vendor/lib64",
        ).distinct()
        return dirs.joinToString(":")
    }

    fun defaultJvmFlags(javaMajor: Int): List<String> = buildList {
        add("-XX:+UseSerialGC")
        add("-Dfile.encoding=UTF-8")
        add("-Djava.awt.headless=true")
        if (javaMajor >= 11) add("-XX:-UsePerfData")
    }

    private suspend fun extractTarXz(input: InputStream, into: File) {
        val root = into.canonicalFile
        TarArchiveInputStream(XZCompressorInputStream(input.buffered())).use { tar ->
            var entry = tar.nextEntry as TarArchiveEntry?
            while (entry != null) {
                currentCoroutineContext().ensureActive()
                val name = entry.name.removePrefix("./")
                if (name.isNotEmpty()) {
                    val out = SafePath.resolve(root, name)
                    when {
                        entry.isDirectory -> out.mkdirs()
                        entry.isSymbolicLink -> {
                            out.parentFile?.mkdirs()
                            Files.deleteIfExists(out.toPath())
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

    private suspend fun extractZip(input: InputStream, into: File) {
        val root = into.canonicalFile
        ZipInputStream(input.buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                currentCoroutineContext().ensureActive()
                val name = entry.name.removePrefix("./")
                if (name.isNotEmpty()) {
                    val out = SafePath.resolve(root, name)
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        out.outputStream().buffered().use { zip.copyTo(it) }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
    }

    companion object {
        fun findLib(home: File, name: String): File? =
            home.walkTopDown().firstOrNull { it.isFile && it.name == name }
    }
}
