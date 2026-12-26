package com.narostudios.engine.natives

import com.narostudios.engine.core.ElfInspector
import com.narostudios.engine.core.EngineBlockReason
import com.narostudios.engine.core.EngineException
import com.narostudios.engine.core.EngineProgress
import com.narostudios.engine.core.Hashing
import com.narostudios.engine.core.SafePath
import com.narostudios.engine.downloader.ChecksumSpec
import com.narostudios.engine.downloader.ParallelDownloader
import com.narostudios.engine.storage.EnginePaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipInputStream

sealed interface LwjglBundleStatus {
    data class Ready(val jarCount: Int, val nativeCount: Int, val hasOpenAl: Boolean) : LwjglBundleStatus
    data class Incomplete(val missingJars: List<String>, val missingNatives: List<String>) : LwjglBundleStatus
    data object Missing : LwjglBundleStatus
}

/**
 * Downloads, SHA-256-verifies, and validates Android ARM64 LWJGL 3.3.3 JARs + native `.so` libraries
 * (plus OpenAL Soft `libopenal.so`) required for Minecraft 1.21.
 */
class LwjglManager(
    private val paths: EnginePaths,
    private val downloader: ParallelDownloader? = null,
    private val appNativeDir: File? = null,
) {
    fun inspect(): LwjglBundleStatus {
        val jarsPresent = paths.lwjglDir.listFiles()?.filter { it.isFile && it.name.endsWith(".jar") }?.map { it.name }?.toSet().orEmpty()
        val nativesPresent = buildSet {
            for (dir in listOfNotNull(appNativeDir, paths.nativesDir)) {
                if (!dir.isDirectory) continue
                dir.listFiles()
                    ?.filter { it.isFile && it.name.endsWith(".so") && ElfInspector.inspect(it).isAndroidArm64 }
                    ?.forEach { add(it.name) }
            }
        }

        if (jarsPresent.isEmpty() && nativesPresent.none { it.startsWith("liblwjgl") }) {
            return LwjglBundleStatus.Missing
        }

        val missingJars = LwjglCatalog.requiredMc121Jars.filter { it !in jarsPresent }
        val missingNatives = LwjglCatalog.requiredMc121Natives.filter { it !in nativesPresent }
        return if (missingJars.isEmpty() && missingNatives.isEmpty()) {
            LwjglBundleStatus.Ready(
                jarCount = jarsPresent.size,
                nativeCount = nativesPresent.count { it.startsWith("liblwjgl") || it == "libfreetype.so" },
                hasOpenAl = "libopenal.so" in nativesPresent,
            )
        } else {
            LwjglBundleStatus.Incomplete(missingJars, missingNatives)
        }
    }

    suspend fun installFromAssetsIfNeeded(context: android.content.Context): LwjglBundleStatus = withContext(Dispatchers.IO) {
        paths.ensureBaseDirs()
        val assetFiles = runCatching { context.assets.list("lwjgl3")?.toSet().orEmpty() }.getOrDefault(emptySet())
        for (jar in LwjglCatalog.jars) {
            if (jar.fileName !in assetFiles) continue
            val dest = SafePath.resolve(paths.lwjglDir, jar.fileName)
            if (dest.isFile && dest.length() == jar.sizeBytes && Hashing.sha256(dest).equals(jar.sha256, ignoreCase = true)) {
                continue
            }
            val tmp = File(paths.lwjglDir, ".${jar.fileName}.tmp")
            try {
                context.assets.open("lwjgl3/${jar.fileName}").use { input ->
                    tmp.outputStream().buffered().use { out -> input.copyTo(out) }
                }
                val actualSha = Hashing.sha256(tmp)
                if (!actualSha.equals(jar.sha256, ignoreCase = true)) {
                    throw EngineException.Integrity("SHA-256 mismatch for bundled ${jar.fileName}")
                }
                if (dest.exists()) dest.delete()
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
            } finally {
                if (tmp.exists()) tmp.delete()
            }
        }
        inspect()
    }

    suspend fun downloadAndInstall(onProgress: suspend (EngineProgress) -> Unit = {}): LwjglBundleStatus.Ready {
        val dl = downloader ?: throw EngineException.Unsupported("Downloader is not configured.")
        paths.ensureBaseDirs()

        val totalJarBytes = LwjglCatalog.jars.sumOf { it.sizeBytes }
        val totalBytes = totalJarBytes + LwjglCatalog.NATIVES_ARCHIVE_SIZE_BYTES
        val doneBytes = AtomicLong(0L)

        // 1. Download all 8 verified LWJGL 3.3.3 JARs into staging, then move atomically
        for (jar in LwjglCatalog.jars) {
            onProgress(EngineProgress("Downloading ${jar.fileName}", doneBytes.get(), totalBytes))
            val dest = SafePath.resolve(paths.lwjglDir, jar.fileName)
            dl.download(
                url = jar.downloadUrl,
                dest = dest,
                checksum = ChecksumSpec(sha256 = jar.sha256),
                expectedSize = jar.sizeBytes,
                onBytes = { n -> doneBytes.addAndGet(n) },
            )
        }

        // 2. Download verified upstream release archive for ARM64 .so natives + libopenal.so
        val tmpApk = File(paths.downloadCacheDir, "lwjgl-3.3.3-arm64-natives.apk")
        try {
            val startedAt = System.currentTimeMillis()
            coroutineScope {
                val ticker = async {
                    while (true) {
                        delay(250L)
                        val cur = doneBytes.get()
                        val sec = ((System.currentTimeMillis() - startedAt) / 1000.0).coerceAtLeast(0.1)
                        onProgress(EngineProgress("Downloading ARM64 LWJGL3 natives", cur, totalBytes, ((cur - totalJarBytes).coerceAtLeast(0L) / sec).toLong()))
                    }
                }
                try {
                    dl.download(
                        url = LwjglCatalog.NATIVES_ARCHIVE_URL,
                        dest = tmpApk,
                        checksum = ChecksumSpec(sha256 = LwjglCatalog.NATIVES_ARCHIVE_SHA256),
                        expectedSize = LwjglCatalog.NATIVES_ARCHIVE_SIZE_BYTES,
                        onBytes = { n -> doneBytes.addAndGet(n) },
                    )
                } finally {
                    ticker.cancel()
                }
            }

            onProgress(EngineProgress("Extracting & verifying ARM64 LWJGL3 .so libraries", totalBytes, totalBytes))
            extractVerifiedNatives(tmpApk)
        } finally {
            tmpApk.delete()
        }

        return when (val st = inspect()) {
            is LwjglBundleStatus.Ready -> st
            is LwjglBundleStatus.Incomplete -> throw EngineException.LaunchFailure(
                "LWJGL 3.3.3 installation incomplete: missing jars=${st.missingJars}, natives=${st.missingNatives}",
            )
            LwjglBundleStatus.Missing -> throw EngineException.LaunchFailure("LWJGL 3.3.3 installation failed.")
        }
    }

    private suspend fun extractVerifiedNatives(archive: File) = withContext(Dispatchers.IO) {
        val wanted = LwjglCatalog.natives.associateBy { it.archiveEntryPath }
        val extracted = mutableSetOf<String>()

        ZipInputStream(archive.inputStream().buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val spec = wanted[entry.name]
                if (spec != null && !entry.isDirectory) {
                    val tmp = File(paths.nativesDir, ".${spec.libName}.tmp")
                    try {
                        tmp.outputStream().buffered().use { out -> zip.copyTo(out) }
                        val actualSha = Hashing.sha256(tmp)
                        if (!actualSha.equals(spec.sha256, ignoreCase = true)) {
                            throw EngineException.Integrity("SHA-256 mismatch for ${spec.libName}")
                        }
                        val elf = ElfInspector.inspect(tmp)
                        if (!elf.isAndroidArm64) {
                            throw EngineException.Blocked(
                                EngineBlockReason.INCOMPATIBLE_ARCHITECTURE,
                                "${spec.libName} is ${elf.archName}; expected arm64-v8a.",
                            )
                        }
                        val dest = SafePath.resolve(paths.nativesDir, spec.libName)
                        if (dest.exists()) dest.delete()
                        if (!tmp.renameTo(dest)) {
                            tmp.copyTo(dest, overwrite = true)
                            tmp.delete()
                        }
                        extracted += spec.libName
                    } finally {
                        if (tmp.exists()) tmp.delete()
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        val missingRequired = LwjglCatalog.requiredMc121Natives.filter { it !in extracted }
        if (missingRequired.isNotEmpty()) {
            throw EngineException.LaunchFailure("Archive missing required ARM64 LWJGL3 libraries: ${missingRequired.joinToString()}")
        }
    }
}
