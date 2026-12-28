package com.narostudios.engine.runtime

import com.narostudios.engine.core.ElfInspector
import com.narostudios.engine.core.EngineBlockReason
import com.narostudios.engine.core.EngineException
import com.narostudios.engine.core.EngineProgress
import com.narostudios.engine.core.SafePath
import com.narostudios.engine.downloader.ChecksumSpec
import com.narostudios.engine.downloader.ParallelDownloader
import com.narostudios.engine.storage.EnginePaths
import com.narostudios.engine.versions.EngineJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Paths
import java.util.zip.ZipInputStream

@Serializable
data class JavaRuntimeMetadata(
    val major: Int,
    val detectedVersion: String,
    val arch: String,
    val source: String,
    val sha256: String? = null,
    val installedAtMs: Long,
    val sizeBytes: Long = 0L,
)

sealed interface JavaRuntimeStatus {
    data class Ready(
        val major: Int,
        val home: File,
        val libJvm: File,
        val libJli: File?,
        val detectedVersion: String? = null,
        val source: String? = null,
        val sizeBytes: Long = 0L,
    ) : JavaRuntimeStatus

    data class IncompatibleArch(val major: Int, val detectedArch: String) : JavaRuntimeStatus
    data class Corrupted(val major: Int, val reason: String) : JavaRuntimeStatus
    data class Missing(val requiredMajor: Int, val installedMajors: List<Int>) : JavaRuntimeStatus
}

/**
 * Manages Android ARM64 Java runtimes (8, 17, 21) for NARO ENGINE:
 * - Automatic download from [JavaRuntimeCatalog] with SHA-256 verification and atomic staging swap
 * - Manual `.tar.xz` and `.zip` archive import with magic-byte format detection and safety guards
 * - Independent install, update (preserving previous runtime on failure), selection, and removal
 * - ELF64 AArch64 architecture check, required library checks, and `release` version detection
 */
class JavaRuntimeManager(
    private val paths: EnginePaths,
    private val downloader: ParallelDownloader? = null,
) {
    /** Installed runtimes that pass presence checks (sorted ascending). */
    fun installedMajors(): List<Int> {
        val dir = paths.javaRuntimesDir
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.mapNotNull { f ->
                if (!f.isDirectory || f.name.startsWith(".")) return@mapNotNull null
                val major = f.name.removePrefix("jre").toIntOrNull() ?: return@mapNotNull null
                if (findLib(f, "libjvm.so") != null) major else null
            }
            ?.sorted()
            .orEmpty()
    }

    /** Picks the smallest installed runtime that satisfies [requiredMajor], or null if none does. */
    fun selectMajor(requiredMajor: Int, preferredMajor: Int? = null): Int? {
        if (preferredMajor != null && preferredMajor > 0) {
            if (preferredMajor < requiredMajor) return null
            if (inspectExact(preferredMajor) is JavaRuntimeStatus.Ready) return preferredMajor
            return null
        }
        return installedMajors().firstOrNull { it >= requiredMajor }
    }

    /** Inspects one exact runtime slot (e.g., Java 8 only — never substitutes Java 21). */
    fun inspectExact(major: Int): JavaRuntimeStatus {
        val home = paths.javaHome(major)
        if (!home.isDirectory) return JavaRuntimeStatus.Missing(major, installedMajors())
        val libJvm = findLib(home, "libjvm.so")
            ?: return JavaRuntimeStatus.Corrupted(major, "Missing libjvm.so in ${home.name}")
        val elf = ElfInspector.inspect(libJvm)
        if (!elf.isAndroidArm64) {
            return JavaRuntimeStatus.IncompatibleArch(major, elf.archName)
        }
        val libJli = findLib(home, "libjli.so")
            ?: return JavaRuntimeStatus.Corrupted(major, "Missing libjli.so in ${home.name}")
        val libJava = findLib(home, "libjava.so")
            ?: return JavaRuntimeStatus.Corrupted(major, "Missing libjava.so in ${home.name}")
        if (!ElfInspector.inspect(libJli).isAndroidArm64 || !ElfInspector.inspect(libJava).isAndroidArm64) {
            return JavaRuntimeStatus.IncompatibleArch(major, "non-arm64 core library")
        }
        val detectedVersion = detectJavaVersion(home)
        val detectedMajor = detectedVersion?.let(::parseMajorVersion)
        if (detectedMajor != null && detectedMajor != major) {
            return JavaRuntimeStatus.Corrupted(
                major,
                "Directory jre$major contains Java $detectedMajor ($detectedVersion)",
            )
        }
        val meta = readMetadata(home)
        val sizeBytes = meta?.sizeBytes?.takeIf { it > 0L } ?: dirSize(home)
        return JavaRuntimeStatus.Ready(
            major = major,
            home = home,
            libJvm = libJvm,
            libJli = libJli,
            detectedVersion = detectedVersion ?: meta?.detectedVersion,
            source = meta?.source,
            sizeBytes = sizeBytes,
        )
    }

    /** Inspects the best runtime satisfying [requiredMajor] (allowing a newer installed runtime). */
    fun inspect(requiredMajor: Int, preferredMajor: Int? = null): JavaRuntimeStatus {
        val installed = installedMajors()
        if (preferredMajor != null && preferredMajor > 0) {
            if (preferredMajor < requiredMajor) {
                return JavaRuntimeStatus.Missing(requiredMajor, installed)
            }
            return inspectExact(preferredMajor)
        }
        val chosen = selectMajor(requiredMajor)
            ?: return JavaRuntimeStatus.Missing(requiredMajor, installed)
        return inspectExact(chosen)
    }

    fun requireReady(requiredMajor: Int, preferredMajor: Int? = null): JavaRuntimeStatus.Ready =
        when (val s = inspect(requiredMajor, preferredMajor)) {
            is JavaRuntimeStatus.Ready -> s
            is JavaRuntimeStatus.IncompatibleArch -> throw EngineException.Blocked(
                EngineBlockReason.INCOMPATIBLE_ARCHITECTURE,
                "Java ${s.major} runtime is ${s.detectedArch}; Android ARM64 (arm64-v8a) is required.",
            )
            is JavaRuntimeStatus.Corrupted -> throw EngineException.Blocked(
                EngineBlockReason.NO_JAVA_RUNTIME,
                "Java ${s.major} runtime is corrupted or incomplete (${s.reason}). Reinstall or repair it in Tune > Java runtimes.",
            )
            is JavaRuntimeStatus.Missing -> {
                val prefHint = if (preferredMajor != null && preferredMajor > 0) {
                    " Selected override Java $preferredMajor is missing or older than required Java $requiredMajor."
                } else ""
                throw EngineException.Blocked(
                    EngineBlockReason.NO_JAVA_RUNTIME,
                    "Minecraft requires Java $requiredMajor (installed ARM64 runtimes: ${
                        if (s.installedMajors.isEmpty()) "none" else s.installedMajors.joinToString()
                    }).$prefHint Install or import an Android ARM64 JRE in Tune > Java runtimes.",
                )
            }
        }

    /**
     * Automatically downloads, SHA-256-verifies, validates, and atomically installs
     * an official Android ARM64 OpenJDK runtime from [JavaRuntimeCatalog].
     * Existing runtime data is preserved if download, verification, or extraction fails.
     */
    suspend fun downloadAndInstall(
        major: Int,
        onProgress: suspend (EngineProgress) -> Unit = {},
    ): JavaRuntimeStatus.Ready {
        val dl = downloader ?: throw EngineException.Unsupported(
            "Automatic runtime download is unavailable (no downloader configured).",
        )
        val dist = JavaRuntimeCatalog.forMajor(major) ?: throw EngineException.Unsupported(
            "No official Android ARM64 distribution is cataloged for Java $major.",
        )

        paths.downloadCacheDir.mkdirs()
        val archiveFile = File(paths.downloadCacheDir, "jre$major-android-arm64.tar.xz")
        return try {
            onProgress(EngineProgress("Downloading Java $major (${dist.releaseVersion})", 0L, dist.sizeBytes))
            val startedAt = System.currentTimeMillis()
            val downloaded = java.util.concurrent.atomic.AtomicLong(0L)
            coroutineScope {
                val ticker = async {
                    while (true) {
                        delay(250L)
                        val done = downloaded.get()
                        val sec = ((System.currentTimeMillis() - startedAt) / 1000.0).coerceAtLeast(0.1)
                        onProgress(EngineProgress("Downloading Java $major (${dist.releaseVersion})", done, dist.sizeBytes, (done / sec).toLong()))
                    }
                }
                try {
                    dl.download(
                        url = dist.downloadUrl,
                        dest = archiveFile,
                        checksum = ChecksumSpec(sha256 = dist.sha256),
                        expectedSize = dist.sizeBytes,
                        onBytes = { n -> downloaded.addAndGet(n) },
                    )
                } finally {
                    ticker.cancel()
                }
            }
            onProgress(EngineProgress("Verifying & extracting Java $major", dist.sizeBytes, dist.sizeBytes))
            val ready = archiveFile.inputStream().use { stream ->
                installFromArchive(
                    major = major,
                    input = stream,
                    isZip = false,
                    source = "catalog:${dist.sourceRepo}",
                    expectedSha256 = dist.sha256,
                    onProgress = { msg -> },
                )
            }
            onProgress(EngineProgress("Java $major ready (${ready.detectedVersion ?: dist.releaseVersion})", dist.sizeBytes, dist.sizeBytes))
            ready
        } finally {
            archiveFile.delete()
        }
    }

    /**
     * Installs an Android ARM64 Java runtime from split `.tar.xz` streams (`universal.tar.xz` + `bin-arm64.tar.xz`)
     * bundled in APK assets.
     */
    suspend fun installFromSplitTarXz(
        major: Int,
        streams: List<InputStream>,
        source: String = "bundled-assets",
        onProgress: (String) -> Unit = {},
    ): JavaRuntimeStatus.Ready = withContext(Dispatchers.IO) {
        paths.javaRuntimesDir.mkdirs()
        val target = paths.javaHome(major)
        val staging = File(paths.javaRuntimesDir, ".staging-jre$major")
        val backup = File(paths.javaRuntimesDir, ".backup-jre$major")
        staging.deleteRecursively()
        staging.mkdirs()

        try {
            streams.forEachIndexed { idx, raw ->
                onProgress("Extracting Java $major runtime (${idx + 1}/${streams.size})")
                extractTarXz(BufferedInputStream(raw, 64 * 1024), staging)
            }

            val children = staging.listFiles()?.toList().orEmpty()
            val effectiveRoot = if (children.size == 1 && children[0].isDirectory && findLib(children[0], "libjvm.so") != null) {
                children[0]
            } else {
                staging
            }

            val libJvm = findLib(effectiveRoot, "libjvm.so")
                ?: throw EngineException.Unsupported("Bundled Java $major archive does not contain libjvm.so")
            val jvmElf = ElfInspector.inspect(libJvm)
            if (!jvmElf.isAndroidArm64) {
                throw EngineException.Blocked(
                    EngineBlockReason.INCOMPATIBLE_ARCHITECTURE,
                    "Rejected bundled Java $major: libjvm.so is ${jvmElf.archName}, expected arm64-v8a.",
                )
            }
            val detectedVersion = detectJavaVersion(effectiveRoot)
            val meta = JavaRuntimeMetadata(
                major = major,
                detectedVersion = detectedVersion ?: "java-$major",
                arch = "arm64-v8a",
                source = source,
                sha256 = null,
                installedAtMs = System.currentTimeMillis(),
                sizeBytes = dirSize(effectiveRoot),
            )
            File(effectiveRoot, META_FILE).writeText(EngineJson.encodeToString(JavaRuntimeMetadata.serializer(), meta))

            backup.deleteRecursively()
            if (target.exists() && !target.renameTo(backup)) {
                target.deleteRecursively()
            }
            if (!effectiveRoot.renameTo(target)) {
                effectiveRoot.copyRecursively(target, overwrite = true)
            }
            backup.deleteRecursively()
            staging.deleteRecursively()
            inspectExact(major) as? JavaRuntimeStatus.Ready
                ?: throw EngineException.Unsupported("Bundled Java $major validation failed")
        } catch (t: Throwable) {
            if (!target.exists() && backup.exists()) {
                backup.renameTo(target)
            }
            staging.deleteRecursively()
            throw t
        }
    }

    /**
     * Installs an Android ARM64 Java runtime from a `.tar.xz` or `.zip` stream into `runtimes/java/jre<major>`.
     * Auto-detects format by magic bytes (when [isZip] is null), verifies archive safety, ELF64 AArch64 libs,
     * and Java major version, and swaps atomically so an existing working runtime is preserved on failure.
     */
    suspend fun installFromArchive(
        major: Int,
        input: InputStream,
        isZip: Boolean? = null,
        source: String = "manual-import",
        expectedSha256: String? = null,
        onProgress: (String) -> Unit = {},
    ): JavaRuntimeStatus.Ready = withContext(Dispatchers.IO) {
        paths.javaRuntimesDir.mkdirs()
        val target = paths.javaHome(major)
        val staging = File(paths.javaRuntimesDir, ".staging-jre$major")
        val backup = File(paths.javaRuntimesDir, ".backup-jre$major")
        staging.deleteRecursively()
        staging.mkdirs()

        try {
            val buffered = BufferedInputStream(input, 64 * 1024)
            val detectedZip = isZip ?: detectIsZip(buffered)
            onProgress("Extracting Java $major runtime (${if (detectedZip) "zip" else "tar.xz"})")
            if (detectedZip) extractZip(buffered, staging) else extractTarXz(buffered, staging)

            val children = staging.listFiles()?.toList().orEmpty()
            val effectiveRoot = if (children.size == 1 && children[0].isDirectory && findLib(children[0], "libjvm.so") != null) {
                children[0]
            } else {
                staging
            }

            onProgress("Validating Java $major architecture and libraries")
            val libJvm = findLib(effectiveRoot, "libjvm.so")
                ?: throw EngineException.Unsupported("Archive does not contain libjvm.so")
            val jvmElf = ElfInspector.inspect(libJvm)
            if (!jvmElf.isAndroidArm64) {
                throw EngineException.Blocked(
                    EngineBlockReason.INCOMPATIBLE_ARCHITECTURE,
                    "Rejected Java $major archive: libjvm.so is ${jvmElf.archName}, expected arm64-v8a.",
                )
            }
            val libJli = findLib(effectiveRoot, "libjli.so")
                ?: throw EngineException.Unsupported("Archive does not contain libjli.so")
            val libJava = findLib(effectiveRoot, "libjava.so")
                ?: throw EngineException.Unsupported("Archive does not contain libjava.so")
            if (!ElfInspector.inspect(libJli).isAndroidArm64 || !ElfInspector.inspect(libJava).isAndroidArm64) {
                throw EngineException.Blocked(
                    EngineBlockReason.INCOMPATIBLE_ARCHITECTURE,
                    "Rejected Java $major archive: core native libraries are not arm64-v8a.",
                )
            }

            val detectedVersion = detectJavaVersion(effectiveRoot)
            val detectedMajor = detectedVersion?.let(::parseMajorVersion)
            if (detectedMajor != null && detectedMajor != major) {
                throw EngineException.Unsupported(
                    "Archive contains Java $detectedMajor ($detectedVersion), not Java $major.",
                )
            }

            val sizeBytes = dirSize(effectiveRoot)
            val meta = JavaRuntimeMetadata(
                major = major,
                detectedVersion = detectedVersion ?: "java-$major",
                arch = "arm64-v8a",
                source = source,
                sha256 = expectedSha256,
                installedAtMs = System.currentTimeMillis(),
                sizeBytes = sizeBytes,
            )
            File(effectiveRoot, META_FILE).writeText(
                EngineJson.encodeToString(JavaRuntimeMetadata.serializer(), meta),
            )

            // Atomic swap with rollback so an existing healthy runtime is never lost on failure.
            backup.deleteRecursively()
            val hadPrevious = target.exists()
            if (hadPrevious && !target.renameTo(backup)) {
                throw EngineException.LaunchFailure("Could not move existing Java $major runtime aside for safe update.")
            }
            val moved = if (effectiveRoot != staging) {
                effectiveRoot.renameTo(target)
            } else {
                staging.renameTo(target)
            }
            if (!moved) {
                try {
                    effectiveRoot.copyRecursively(target, overwrite = true)
                } catch (e: Throwable) {
                    target.deleteRecursively()
                    if (hadPrevious) backup.renameTo(target)
                    throw e
                }
            }
            backup.deleteRecursively()
            staging.deleteRecursively()

            val verified = inspectExact(major)
            if (verified !is JavaRuntimeStatus.Ready) {
                throw EngineException.Unsupported("Post-install validation failed for Java $major: $verified")
            }
            verified
        } catch (t: Throwable) {
            staging.deleteRecursively()
            throw t
        }
    }

    /** Removes a single installed Java runtime without touching other runtimes or game data. */
    fun remove(major: Int): Boolean {
        val dir = paths.javaHome(major)
        return if (dir.exists()) dir.deleteRecursively() else false
    }

    /** Returns persisted metadata for an installed runtime, or null. */
    fun metadata(major: Int): JavaRuntimeMetadata? = readMetadata(paths.javaHome(major))

    fun buildLibraryPath(javaHome: File, appNativeDir: String): String {
        // OpenJDK libjli CreateExecutionEnvironment() checks whether LD_LIBRARY_PATH
        // already starts with the JVM/JRE lib directories; if not, it calls ExecJRE
        // (execv .../bin/java) which Android 10-16 SELinux rejects with EACCES.
        val dirs = listOfNotNull(
            findLib(javaHome, "libjvm.so")?.parentFile?.absolutePath,
            findLib(javaHome, "libjava.so")?.parentFile?.absolutePath,
            findLib(javaHome, "libjli.so")?.parentFile?.absolutePath,
            paths.nativesDir.absolutePath,
            appNativeDir,
            "/system/lib64",
            "/vendor/lib64",
        ).distinct()
        return dirs.joinToString(":")
    }

    /**
     * Collects core JRE native libraries in deterministic preload order for Android Bionic,
     * followed by remaining runtime `.so` libraries so `JLI_Launch` resolves symbols in-process.
     */
    fun collectRuntimeNativeLibs(javaHome: File): List<File> {
        val priorityNames = listOf(
            "libjli.so",
            "libjvm.so",
            "libfreetype.so",
            "libverify.so",
            "libjava.so",
            "libnet.so",
            "libnio.so",
            "libawt.so",
            "libawt_headless.so",
            "libfontmanager.so",
        )
        val ordered = LinkedHashMap<String, File>()
        for (name in priorityNames) {
            findLib(javaHome, name)?.let { ordered[it.absolutePath] = it }
        }
        javaHome.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".so") }
            .sortedBy { it.absolutePath }
            .forEach { ordered.putIfAbsent(it.absolutePath, it) }
        return ordered.values.toList()
    }

    fun defaultJvmFlags(javaMajor: Int): List<String> = buildList {
        if (javaMajor >= 17) {
            add("-XX:+UseG1GC")
            add("-XX:+ParallelRefProcEnabled")
            add("-XX:MaxGCPauseMillis=35")
            add("-XX:+UnlockExperimentalVMOptions")
            add("-XX:G1ReservePercent=15")
            add("-XX:G1HeapWastePercent=5")
            add("-XX:G1MixedGCCountTarget=4")
            add("-XX:ReservedCodeCacheSize=256m")
        } else {
            add("-XX:+UseSerialGC")
        }
        add("-Djava.net.preferIPv4Stack=true")
        add("-Dfile.encoding=UTF-8")
        add("-Djava.awt.headless=true")
        if (javaMajor >= 11) add("-XX:-UsePerfData")
    }

    private fun readMetadata(home: File): JavaRuntimeMetadata? {
        val f = File(home, META_FILE)
        if (!f.isFile) return null
        return try {
            EngineJson.decodeFromString(JavaRuntimeMetadata.serializer(), f.readText())
        } catch (_: Exception) {
            null
        }
    }

    private fun detectIsZip(stream: BufferedInputStream): Boolean {
        stream.mark(6)
        val header = ByteArray(6)
        val n = stream.read(header)
        stream.reset()
        if (n >= 2 && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte()) return true
        if (n >= 6 &&
            header[0] == 0xFD.toByte() &&
            header[1] == '7'.code.toByte() &&
            header[2] == 'z'.code.toByte() &&
            header[3] == 'X'.code.toByte() &&
            header[4] == 'Z'.code.toByte() &&
            header[5] == 0x00.toByte()
        ) return false
        throw EngineException.Unsupported("Unsupported runtime archive format. Provide a valid .tar.xz or .zip archive.")
    }

    private suspend fun extractTarXz(input: InputStream, into: File) {
        val root = into.canonicalFile
        var entries = 0
        var totalBytes = 0L
        TarArchiveInputStream(XZCompressorInputStream(input)).use { tar ->
            var entry = tar.nextEntry as TarArchiveEntry?
            while (entry != null) {
                currentCoroutineContext().ensureActive()
                entries++
                require(entries <= MAX_ARCHIVE_ENTRIES) { "Runtime archive has too many entries (>$MAX_ARCHIVE_ENTRIES)." }
                val name = entry.name.removePrefix("./")
                if (name.isNotEmpty()) {
                    val out = SafePath.resolve(root, name)
                    when {
                        entry.isDirectory -> out.mkdirs()
                        entry.isSymbolicLink -> {
                            val linkTarget = entry.linkName
                            require(!linkTarget.startsWith("/")) { "Rejected absolute symlink in archive: $name -> $linkTarget" }
                            val resolved = File(out.parentFile ?: root, linkTarget).canonicalFile
                            require(resolved.path == root.path || resolved.path.startsWith(root.path + File.separator)) {
                                "Symlink escapes runtime directory: $name -> $linkTarget"
                            }
                            out.parentFile?.mkdirs()
                            Files.deleteIfExists(out.toPath())
                            Files.createSymbolicLink(out.toPath(), Paths.get(linkTarget))
                        }
                        else -> {
                            out.parentFile?.mkdirs()
                            out.outputStream().buffered().use { dest ->
                                totalBytes += copyBounded(tar, dest, MAX_ARCHIVE_BYTES - totalBytes)
                            }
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
        var entries = 0
        var totalBytes = 0L
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                currentCoroutineContext().ensureActive()
                entries++
                require(entries <= MAX_ARCHIVE_ENTRIES) { "Runtime archive has too many entries (>$MAX_ARCHIVE_ENTRIES)." }
                val name = entry.name.removePrefix("./")
                if (name.isNotEmpty()) {
                    val out = SafePath.resolve(root, name)
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        out.outputStream().buffered().use { dest ->
                            totalBytes += copyBounded(zip, dest, MAX_ARCHIVE_BYTES - totalBytes)
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
    }

    private fun copyBounded(input: InputStream, out: java.io.OutputStream, remaining: Long): Long {
        val buf = ByteArray(32 * 1024)
        var written = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            written += n
            require(written <= remaining) { "Runtime archive exceeds maximum extracted size limit." }
            out.write(buf, 0, n)
        }
        return written
    }

    companion object {
        const val META_FILE = ".naro-runtime.json"
        private const val MAX_ARCHIVE_ENTRIES = 10_000
        private const val MAX_ARCHIVE_BYTES = 1_024L * 1024L * 1024L // 1 GiB safety cap

        private val STANDARD_LIB_DIRS = arrayOf(
            "lib",
            "lib/server",
            "lib/jli",
            "lib/aarch64",
            "lib/aarch64/server",
            "lib/aarch64/jli",
            "jre/lib/aarch64",
            "jre/lib/aarch64/server",
            "jre/lib/aarch64/jli",
        )

        fun findLib(home: File, name: String): File? {
            for (rel in STANDARD_LIB_DIRS) {
                val candidate = File(home, "$rel/$name")
                if (candidate.isFile) return candidate
            }
            return home.walkTopDown().firstOrNull { it.isFile && it.name == name }
        }

        fun detectJavaVersion(home: File): String? {
            val rel = File(home, "release")
            if (!rel.isFile) return null
            val line = rel.useLines { lines ->
                lines.firstOrNull { it.startsWith("JAVA_VERSION=") }
            } ?: return null
            return line.substringAfter("JAVA_VERSION=").trim().trim('"').ifEmpty { null }
        }

        fun parseMajorVersion(version: String): Int? {
            val clean = version.trim().trim('"')
            if (clean.startsWith("1.")) {
                return clean.removePrefix("1.").substringBefore('.').toIntOrNull()
            }
            return clean.substringBefore('.').substringBefore('-').substringBefore('+').toIntOrNull()
        }

        private fun dirSize(dir: File): Long =
            dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
