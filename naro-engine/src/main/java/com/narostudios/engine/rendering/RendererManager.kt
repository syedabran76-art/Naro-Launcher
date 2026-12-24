package com.narostudios.engine.rendering

import android.content.Context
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

    private fun pluginsRootDir(): File = File(paths.nativesDir, "plugins")

    fun listImportedPlugins(): List<CustomRendererManifest> {
        val root = pluginsRootDir()
        if (!root.isDirectory) return emptyList()
        val out = ArrayList<CustomRendererManifest>()
        root.listFiles()?.forEach { dir ->
            if (!dir.isDirectory) return@forEach
            val mf = File(dir, PLUGIN_MANIFEST_FILE)
            if (!mf.isFile) return@forEach
            runCatching { EngineJson.decodeFromString(CustomRendererManifest.serializer(), mf.readText()) }
                .getOrNull()
                ?.let { m ->
                    val gl = File(dir, m.glLibName)
                    if (gl.isFile && ElfInspector.inspect(gl).isAndroidArm64) {
                        out += m
                    }
                }
        }
        return out.sortedBy { it.displayName.lowercase() }
    }

    fun listAllRenderers(context: Context? = null, appNativeDir: File? = null): List<AvailableRenderer> {
        val out = ArrayList<AvailableRenderer>()
        for (b in RendererBackend.entries) {
            val st = inspect(b, appNativeDir)
            val ready = st is RendererStatus.Ready
            val isBundled = st is RendererStatus.Ready && appNativeDir != null && st.file.parentFile == appNativeDir
            val label = when (st) {
                is RendererStatus.Ready -> if (isBundled) "ready (bundled)" else "ready"
                is RendererStatus.IncompatibleArch -> "wrong arch (${st.arch})"
                is RendererStatus.Missing -> "missing"
            }
            out += AvailableRenderer(
                id = b.id,
                displayName = b.displayName,
                description = b.description,
                license = b.license,
                sourceKind = RendererSourceKind.BUILTIN,
                backend = b,
                ready = ready,
                statusLabel = label,
                glLibName = (st as? RendererStatus.Ready)?.file?.name ?: b.candidateLibNames.firstOrNull(),
                eglLibName = if (b == RendererBackend.ANGLE_GLES3 && st is RendererStatus.Ready) {
                    File(st.file.parentFile ?: paths.nativesDir, "libEGL_angle.so").takeIf { it.isFile }?.name
                } else {
                    null
                },
                canDownload = RendererCatalog.forBackend(b) != null,
                canRemove = st !is RendererStatus.Missing && !isBundled,
            )
        }
        for (p in listImportedPlugins()) {
            out += AvailableRenderer(
                id = p.id,
                displayName = p.displayName,
                description = "Imported ARM64 renderer (${p.glLibName}${p.eglLibName?.let { ", EGL: $it" } ?: ""})",
                license = "Imported",
                sourceKind = RendererSourceKind.IMPORTED_PLUGIN,
                ready = true,
                statusLabel = "ready",
                glLibName = p.glLibName,
                eglLibName = p.eglLibName,
                canDownload = false,
                canRemove = true,
            )
        }
        if (context != null) {
            for (apk in RendererPluginScanner.scan(context)) {
                out += AvailableRenderer(
                    id = apk.id,
                    displayName = apk.displayName,
                    description = apk.summary,
                    license = "APK Plugin",
                    sourceKind = RendererSourceKind.APK_PLUGIN,
                    ready = true,
                    statusLabel = "plugin ready",
                    glLibName = apk.glLibName,
                    eglLibName = apk.eglLibName,
                    packageName = apk.packageName,
                    canDownload = false,
                    canRemove = false,
                )
            }
        }
        return out
    }

    /**
     * Imports ANY Android ARM64 renderer plugin from an `.apk`, `.zip`, or raw `.so` stream.
     * Supports arbitrary library filenames (MobileGlues, NGGL4ES, GL4ES, Kopper/Zink, ANGLE, etc.)
     * and multi-library bundles (GL + EGL + companion dependencies).
     */
    suspend fun importAnyRenderer(
        input: InputStream,
        fileNameHint: String? = null,
        displayNameHint: String? = null,
    ): CustomRendererManifest = withContext(Dispatchers.IO) {
        val buf = BufferedInputStream(input, 64 * 1024)
        buf.mark(4)
        val magic = ByteArray(4)
        val read = buf.read(magic)
        buf.reset()
        val isZip = read >= 2 && magic[0] == 'P'.code.toByte() && magic[1] == 'K'.code.toByte()

        val rawSlug = (fileNameHint ?: displayNameHint ?: "custom-renderer-${System.currentTimeMillis()}")
            .substringBeforeLast('.')
            .lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-')
            .ifEmpty { "custom-${System.currentTimeMillis()}" }
        val pluginId = "custom:$rawSlug"
        val pluginDir = SafePath.resolve(pluginsRootDir(), rawSlug)
        val stagingDir = File(pluginsRootDir(), ".$rawSlug.staging")
        stagingDir.deleteRecursively()
        stagingDir.mkdirs()

        try {
            val extractedLibs = mutableListOf<File>()
            if (isZip) {
                val arm64Entries = mutableListOf<File>()
                val genericSoEntries = mutableListOf<File>()
                ZipInputStream(buf).use { zip ->
                    var entry = zip.nextEntry
                    var count = 0
                    while (entry != null) {
                        count++
                        require(count <= MAX_ARCHIVE_ENTRIES) { "Renderer archive has too many entries (>$MAX_ARCHIVE_ENTRIES)." }
                        val norm = entry.name.replace('\\', '/').removePrefix("./")
                        if (!entry.isDirectory && norm.endsWith(".so")) {
                            val isOtherArch = norm.contains("armeabi") || norm.contains("x86") || norm.contains("mips")
                            if (!isOtherArch) {
                                val baseName = SafePath.fileName(norm)
                                val outFile = SafePath.resolve(stagingDir, baseName)
                                copyLimited(zip, outFile)
                                if (ElfInspector.inspect(outFile).isAndroidArm64) {
                                    if (norm.contains("arm64-v8a")) arm64Entries += outFile else genericSoEntries += outFile
                                } else {
                                    outFile.delete()
                                }
                            }
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
                extractedLibs += if (arm64Entries.isNotEmpty()) arm64Entries else genericSoEntries
            } else {
                val soName = (fileNameHint?.takeIf { it.endsWith(".so") } ?: "lib${rawSlug}.so")
                    .let { SafePath.fileName(it) }
                val outFile = SafePath.resolve(stagingDir, soName)
                copyLimited(buf, outFile)
                val elf = ElfInspector.inspect(outFile)
                if (!elf.isAndroidArm64) {
                    throw EngineException.Blocked(
                        EngineBlockReason.INCOMPATIBLE_ARCHITECTURE,
                        "Rejected $soName: detected ${elf.archName}, expected Android arm64-v8a ELF64.",
                    )
                }
                extractedLibs += outFile
            }

            if (extractedLibs.isEmpty()) {
                throw EngineException.Unsupported(
                    "No Android ARM64 (arm64-v8a) .so renderer libraries were found in the selected file.",
                )
            }

            val names = extractedLibs.map { it.name }
            val glLib = pickPrimaryGlLib(names)
            val eglLib = pickEglLib(names, glLib)
            val extraDlopen = names.filter { it != glLib && it != eglLib }
            val env = inferDefaultEnv(glLib, eglLib, pluginDir)
            val totalSize = extractedLibs.sumOf { it.length() }

            pluginDir.deleteRecursively()
            if (!stagingDir.renameTo(pluginDir)) {
                stagingDir.copyRecursively(pluginDir, overwrite = true)
                stagingDir.deleteRecursively()
            }

            val manifest = CustomRendererManifest(
                id = pluginId,
                displayName = displayNameHint?.takeIf { it.isNotBlank() } ?: prettifyName(rawSlug, glLib),
                glLibName = glLib,
                eglLibName = eglLib,
                dlopenLibs = extraDlopen,
                env = env,
                source = "imported:${fileNameHint ?: "stream"}",
                installedAtMs = System.currentTimeMillis(),
                sizeBytes = totalSize,
            )
            File(pluginDir, PLUGIN_MANIFEST_FILE).writeText(
                EngineJson.encodeToString(CustomRendererManifest.serializer(), manifest),
            )
            manifest
        } catch (t: Throwable) {
            stagingDir.deleteRecursively()
            throw t
        }
    }

    fun removeImportedPlugin(id: String): Boolean {
        val slug = id.removePrefix("custom:")
        val dir = runCatching { SafePath.resolve(pluginsRootDir(), slug) }.getOrNull() ?: return false
        return dir.isDirectory && dir.deleteRecursively()
    }

    fun resolveForLaunch(
        rendererId: String,
        context: Context? = null,
        appNativeDir: File? = null,
    ): ResolvedLaunchRenderer {
        if (rendererId.startsWith("apk:") && context != null) {
            val apk = RendererPluginScanner.scan(context).firstOrNull { it.id == rendererId }
                ?: throw EngineException.Blocked(
                    EngineBlockReason.MISSING_GL_TRANSLATION,
                    "Installed renderer plugin ($rendererId) was not found. Reinstall the plugin APK or choose another renderer.",
                )
            val glFile = if (apk.glLibName.startsWith("/")) File(apk.glLibName) else File(apk.nativeLibraryDir, apk.glLibName)
            if (!glFile.isFile) {
                throw EngineException.Blocked(
                    EngineBlockReason.MISSING_GL_TRANSLATION,
                    "Plugin ${apk.displayName} is missing ${apk.glLibName} in ${apk.nativeLibraryDir.absolutePath}.",
                )
            }
            val eglFile = apk.eglLibName?.let { e -> if (e.startsWith("/")) File(e) else File(apk.nativeLibraryDir, e) }?.takeIf { it.isFile }
            val esHint = if (apk.env["LIBGL_ES"] == "2") 2 else 3
            return ResolvedLaunchRenderer(
                id = apk.id,
                displayName = apk.displayName,
                backendHint = RendererBackend.CUSTOM_GL,
                glLibFile = glFile,
                eglLibFile = eglFile,
                libDir = apk.nativeLibraryDir,
                dlopenLibs = apk.dlopenLibs,
                env = apk.env,
                esVersionHint = esHint,
            )
        }

        if (rendererId.startsWith("custom:")) {
            val slug = rendererId.removePrefix("custom:")
            val dir = SafePath.resolve(pluginsRootDir(), slug)
            val mf = File(dir, PLUGIN_MANIFEST_FILE)
            if (!mf.isFile) {
                throw EngineException.Blocked(
                    EngineBlockReason.MISSING_GL_TRANSLATION,
                    "Imported renderer ($rendererId) is missing. Re-import it in Settings > Graphics & LWJGL.",
                )
            }
            val manifest = EngineJson.decodeFromString(CustomRendererManifest.serializer(), mf.readText())
            val glFile = SafePath.resolve(dir, manifest.glLibName)
            if (!glFile.isFile || !ElfInspector.inspect(glFile).isAndroidArm64) {
                throw EngineException.Blocked(
                    EngineBlockReason.MISSING_GL_TRANSLATION,
                    "Imported renderer ${manifest.displayName} (${manifest.glLibName}) is missing or not ARM64.",
                )
            }
            val eglFile = manifest.eglLibName?.let { SafePath.resolve(dir, it) }?.takeIf { it.isFile }
            val esHint = if (manifest.env["LIBGL_ES"] == "2") 2 else 3
            return ResolvedLaunchRenderer(
                id = manifest.id,
                displayName = manifest.displayName,
                backendHint = RendererBackend.CUSTOM_GL,
                glLibFile = glFile,
                eglLibFile = eglFile,
                libDir = dir,
                dlopenLibs = manifest.dlopenLibs,
                env = manifest.env,
                esVersionHint = esHint,
            )
        }

        val backend = RendererBackend.fromId(rendererId)
        val ready = requireReady(backend, appNativeDir)
        val libDir = ready.file.parentFile ?: paths.nativesDir
        val eglFile = if (backend == RendererBackend.ANGLE_GLES3) {
            File(libDir, "libEGL_angle.so").takeIf { it.isFile }
        } else {
            null
        }
        val extraDlopen = if (backend == RendererBackend.GLES_TRANSLATION) {
            listOf("libshaderconv.so").filter { File(libDir, it).isFile }
        } else {
            emptyList()
        }
        val esHint = if (backend == RendererBackend.GLES_TRANSLATION) 2 else 3
        return ResolvedLaunchRenderer(
            id = backend.id,
            displayName = backend.displayName,
            backendHint = backend,
            glLibFile = ready.file,
            eglLibFile = eglFile,
            libDir = libDir,
            dlopenLibs = extraDlopen,
            env = RendererCatalog.envFor(backend, ready.file.name),
            esVersionHint = esHint,
        )
    }

    private fun copyLimited(input: InputStream, dest: File) {
        dest.outputStream().buffered().use { out ->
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
    }

    private fun pickPrimaryGlLib(names: List<String>): String {
        val priorities = listOf("mobileglues", "nggl4es", "gl4es", "osmesa", "libgl.", "glesv2_angle", "gles")
        for (p in priorities) {
            names.firstOrNull { it.lowercase().contains(p) && !it.lowercase().contains("egl") }?.let { return it }
        }
        return names.firstOrNull { !it.lowercase().startsWith("libegl") && !it.lowercase().contains("c++_shared") } ?: names.first()
    }

    private fun pickEglLib(names: List<String>, glLib: String): String? =
        names.firstOrNull { it != glLib && it.lowercase().startsWith("libegl") }

    private fun inferDefaultEnv(glLib: String, eglLib: String?, pluginDir: File): Map<String, String> {
        val lower = glLib.lowercase()
        val eglLower = eglLib?.lowercase().orEmpty()
        return when {
            lower.contains("mobileglues") -> linkedMapOf("MG_DIR_PATH" to "mobileglues", "MG_DISABLE_ANGLE" to "1", "LIBGL_ES" to "3")
            lower.contains("gl4es") -> linkedMapOf("LIBGL_ES" to "2", "LIBGL_MIPMAP" to "3", "LIBGL_NORMALIZE" to "1", "LIBGL_SILENTSTUB" to "1")
            lower.contains("osmesa") || eglLower.contains("mesa") -> linkedMapOf(
                "LIBGL_ES" to "3",
                "MESA_LOADER_DRIVER_OVERRIDE" to "zink",
                "LIB_MESA_NAME" to File(pluginDir, glLib).absolutePath,
            )
            else -> linkedMapOf("LIBGL_ES" to "3")
        }
    }

    private fun prettifyName(slug: String, glLib: String): String =
        slug.split('-', '_').filter { it.isNotBlank() }.joinToString(" ") { w ->
            w.replaceFirstChar { it.uppercase() }
        }.ifBlank { glLib }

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
        private const val PLUGIN_MANIFEST_FILE = ".naro-plugin.json"
    }
}
