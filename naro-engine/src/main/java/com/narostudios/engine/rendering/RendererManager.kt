package com.narostudios.engine.rendering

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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipInputStream

@Serializable
data class RendererMetadata(
    val backendId: String,
    val libName: String,
    val version: String,
    val source: String,
    val sha256: String? = null,
    val installedAtMs: Long,
    val sizeBytes: Long = 0L,
)

sealed interface RendererStatus {
    data class Ready(
        val backend: RendererBackend,
        val file: File,
        val version: String? = null,
        val source: String? = null,
        val sizeBytes: Long = 0L,
    ) : RendererStatus

    data class IncompatibleArch(val backend: RendererBackend, val file: File, val arch: String) : RendererStatus
    data class Missing(val backend: RendererBackend) : RendererStatus
}

/**
 * Manages installation, validation, removal, and atomic updates of Android ARM64
 * OpenGL-to-GLES renderer libraries (MobileGlues, GL4ES, ANGLE, Custom libGL).
 */
class RendererManager(
    private val paths: EnginePaths,
    private val downloader: ParallelDownloader? = null,
) {
    fun inspect(backend: RendererBackend, appNativeDir: File? = null): RendererStatus {
        val searchDirs = listOfNotNull(appNativeDir, paths.nativesDir)
        for (dir in searchDirs) {
            if (!dir.isDirectory) continue
            for (name in backend.candidateLibNames) {
                val f = File(dir, name)
                if (!f.isFile) continue
                val info = ElfInspector.inspect(f)
                if (!info.isAndroidArm64) {
                    return RendererStatus.IncompatibleArch(backend, f, info.archName)
                }
                val meta = readMetadata(backend)
                return RendererStatus.Ready(
                    backend = backend,
                    file = f,
                    version = meta?.version,
                    source = meta?.source,
                    sizeBytes = f.length(),
                )
            }
        }
        return RendererStatus.Missing(backend)
    }

    fun requireReady(backend: RendererBackend, appNativeDir: File? = null): RendererStatus.Ready =
        when (val s = inspect(backend, appNativeDir)) {
            is RendererStatus.Ready -> s
            is RendererStatus.IncompatibleArch -> throw EngineException.Blocked(
                EngineBlockReason.INCOMPATIBLE_ARCHITECTURE,
                "${backend.displayName} (${s.file.name}) is ${s.arch}; Android ARM64 (arm64-v8a) is required.",
            )
            is RendererStatus.Missing -> {
                val hint = if (RendererCatalog.forBackend(backend) != null) {
                    "Download it in Tune > Renderers (ARM64) or import a local ARM64 build."
                } else {
                    "Import a compatible Android ARM64 build (${backend.candidateLibNames.joinToString()}) in Tune > Renderers (ARM64)."
                }
                throw EngineException.Blocked(
                    EngineBlockReason.MISSING_GL_TRANSLATION,
                    "${backend.displayName} is not installed in ${paths.nativesDir.absolutePath}. $hint",
                )
            }
        }

    suspend fun downloadAndInstall(
        backend: RendererBackend,
        onProgress: suspend (EngineProgress) -> Unit = {},
    ): RendererStatus.Ready {
        val dl = downloader ?: throw EngineException.Unsupported(
            "Automatic renderer download is unavailable (no downloader configured).",
        )
        val dist = RendererCatalog.forBackend(backend) ?: throw EngineException.Unsupported(
            "No official catalog download is configured for ${backend.displayName}. Use Import instead.",
        )

        paths.downloadCacheDir.mkdirs()
        val archiveFile = File(paths.downloadCacheDir, "${backend.id}-${dist.releaseVersion}.apk")
        return try {
            onProgress(EngineProgress("Downloading ${dist.displayName}", 0L, dist.sizeBytes))
            val startedAt = System.currentTimeMillis()
            val downloaded = AtomicLong(0L)
            coroutineScope {
                val ticker = async {
                    while (true) {
                        delay(250L)
                        val done = downloaded.get()
                        val sec = ((System.currentTimeMillis() - startedAt) / 1000.0).coerceAtLeast(0.1)
                        onProgress(EngineProgress("Downloading ${dist.displayName}", done, dist.sizeBytes, (done / sec).toLong()))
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
            onProgress(EngineProgress("Extracting ${dist.targetLibName}", dist.sizeBytes, dist.sizeBytes))
            val ready = archiveFile.inputStream().use { stream ->
                installFromArchiveEntry(
                    backend = backend,
                    input = stream,
                    entryNameFilter = dist.archiveEntryPath,
                    targetLibName = dist.targetLibName,
                    version = dist.releaseVersion,
                    source = "catalog:${dist.sourceRepo}",
                    sha256 = dist.sha256,
                )
            }
            onProgress(EngineProgress("${dist.displayName} ready", dist.sizeBytes, dist.sizeBytes))
            ready
        } finally {
            archiveFile.delete()
        }
    }

    /**
     * Installs an Android ARM64 renderer library from a raw `.so` stream or `.zip`/`.apk` archive.
     * Existing working library is preserved if validation fails.
     */
    suspend fun importLibrary(
        backend: RendererBackend,
        input: InputStream,
        source: String = "manual-import",
    ): RendererStatus.Ready = withContext(Dispatchers.IO) {
        val targetName = backend.candidateLibNames.first()
        val buf = BufferedInputStream(input, 64 * 1024)
        buf.mark(4)
        val magic = ByteArray(4)
        val read = buf.read(magic)
        buf.reset()

        val isZip = read >= 2 && magic[0] == 'P'.code.toByte() && magic[1] == 'K'.code.toByte()
        if (isZip) {
            installFromArchiveEntry(
                backend = backend,
                input = buf,
                entryNameFilter = null,
                targetLibName = targetName,
                version = "imported",
                source = source,
                sha256 = null,
            )
        } else {
            installRawSo(backend, buf, targetName, version = "imported", source = source, sha256 = null)
        }
    }

    fun remove(backend: RendererBackend): Boolean {
        var removed = false
        for (name in backend.candidateLibNames) {
            val f = File(paths.nativesDir, name)
            if (f.isFile && f.delete()) removed = true
        }
        val meta = metaFile(backend)
        if (meta.isFile) meta.delete()
        return removed
    }

    private suspend fun installFromArchiveEntry(
        backend: RendererBackend,
        input: InputStream,
        entryNameFilter: String?,
        targetLibName: String,
        version: String,
        source: String,
        sha256: String?,
    ): RendererStatus.Ready = withContext(Dispatchers.IO) {
        paths.nativesDir.mkdirs()
        val candidates = backend.candidateLibNames.toSet()
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            var entries = 0
            while (entry != null) {
                entries++
                require(entries <= MAX_ARCHIVE_ENTRIES) { "Renderer archive has too many entries (>$MAX_ARCHIVE_ENTRIES)." }
                val normalized = entry.name.replace('\\', '/').removePrefix("./")
                val matches = if (entryNameFilter != null) {
                    normalized == entryNameFilter
                } else {
                    !entry.isDirectory &&
                        normalized.endsWith(".so") &&
                        (normalized.contains("arm64-v8a") || !normalized.contains("armeabi") && !normalized.contains("x86")) &&
                        SafePath.fileName(normalized) in candidates
                }
                if (matches) {
                    val outName = if (entryNameFilter != null) targetLibName else SafePath.fileName(normalized)
                    return@withContext installRawSo(backend, zip, outName, version, source, sha256)
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        throw EngineException.Unsupported(
            "Archive did not contain an Android ARM64 library for ${backend.displayName} (${backend.candidateLibNames.joinToString()}).",
        )
    }

    private fun installRawSo(
        backend: RendererBackend,
        input: InputStream,
        targetLibName: String,
        version: String,
        source: String,
        sha256: String?,
    ): RendererStatus.Ready {
        paths.nativesDir.mkdirs()
        val dest = SafePath.resolve(paths.nativesDir, targetLibName)
        val tmp = File(paths.nativesDir, ".$targetLibName.tmp")
        val backup = File(paths.nativesDir, ".$targetLibName.bak")
        try {
            tmp.outputStream().buffered().use { out ->
                val buf = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    require(total <= MAX_LIB_BYTES) { "Renderer library exceeds maximum size limit." }
                    out.write(buf, 0, n)
                }
            }
            val elf = ElfInspector.inspect(tmp)
            if (!elf.isAndroidArm64) {
                throw EngineException.Blocked(
                    EngineBlockReason.INCOMPATIBLE_ARCHITECTURE,
                    "Rejected $targetLibName: detected ${elf.archName}, expected Android arm64-v8a ELF64.",
                )
            }
            // Atomic swap with rollback
            backup.delete()
            val hadPrev = dest.exists()
            if (hadPrev && !dest.renameTo(backup)) {
                throw EngineException.LaunchFailure("Could not back up existing $targetLibName before update.")
            }
            if (!tmp.renameTo(dest)) {
                try {
                    tmp.copyTo(dest, overwrite = true)
                } catch (e: Throwable) {
                    dest.delete()
                    if (hadPrev) backup.renameTo(dest)
                    throw e
                }
            }
            backup.delete()
            tmp.delete()

            val meta = RendererMetadata(
                backendId = backend.id,
                libName = targetLibName,
                version = version,
                source = source,
                sha256 = sha256,
                installedAtMs = System.currentTimeMillis(),
                sizeBytes = dest.length(),
            )
            metaFile(backend).writeText(EngineJson.encodeToString(RendererMetadata.serializer(), meta))
            return RendererStatus.Ready(backend, dest, version, source, dest.length())
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }

    private fun metaFile(backend: RendererBackend): File =
        File(paths.nativesDir, ".naro-renderer-${backend.id}.json")

    private fun readMetadata(backend: RendererBackend): RendererMetadata? {
        val f = metaFile(backend)
        if (!f.isFile) return null
        return try {
            EngineJson.decodeFromString(RendererMetadata.serializer(), f.readText())
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val MAX_ARCHIVE_ENTRIES = 5_000
        private const val MAX_LIB_BYTES = 128L * 1024L * 1024L
    }
}
