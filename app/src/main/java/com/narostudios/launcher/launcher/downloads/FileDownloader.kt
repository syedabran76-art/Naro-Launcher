package com.narostudios.launcher.launcher.downloads

import com.narostudios.launcher.core.Hashing
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.network.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class Checksums(val sha1: String? = null, val sha256: String? = null, val sha512: String? = null) {
    fun verify(file: File): Boolean {
        sha1?.let { if (!Hashing.sha1(file).equals(it, true)) return false }
        sha256?.let { if (!Hashing.sha256(file).equals(it, true)) return false }
        sha512?.let { if (!Hashing.sha512(file).equals(it, true)) return false }
        return true
    }
    val any get() = sha1 != null || sha256 != null || sha512 != null
}

data class DownloadOptions(
    val attempts: Int = 3,
    val expectedSize: Long? = null,
)

data class AttemptOutcome(val progressDeltaToRollback: Long, val partialDiscarded: Boolean)

/**
 * Single-file downloader with validated Range resume and progress/network separation.
 *
 * [onProgressDelta]: disk progress (positive on write/credit, negative on discard) — may include cached size.
 * [onNetworkBytes]: only bytes read from the socket (never cache hits).
 */
class FileDownloader(private val client: OkHttpClient) {

    private class PathLock {
        val mutex = Mutex()
        /** Holders still needing the lock; protected together with map removal. */
        val holders = AtomicInteger(0)
    }

    private val pathLocks = ConcurrentHashMap<String, PathLock>()

    /**
     * Race-safe acquire: only returns a lock that is still mapped.
     * Increment happens only after the map entry is confirmed live.
     */
    private fun acquireLock(path: String): PathLock {
        while (true) {
            val existing = pathLocks[path]
            if (existing != null) {
                // Bump holders first; if map lost this entry, retry.
                existing.holders.incrementAndGet()
                if (pathLocks[path] === existing) return existing
                existing.holders.decrementAndGet()
                continue
            }
            val created = PathLock()
            created.holders.set(1)
            val raced = pathLocks.putIfAbsent(path, created)
            if (raced == null) return created
            // Lost race: drop our pre-set and retry with winner
            created.holders.set(0)
        }
    }

    /**
     * Decrement holders; remove from map only if still zero under the map's CAS semantics.
     * Another acquire may interleave: if holders goes >0 again, leave the entry in the map.
     */
    private fun releaseLock(path: String, lock: PathLock) {
        val left = lock.holders.decrementAndGet()
        if (left > 0) return
        // holders == 0: try remove only if still this lock and still zero.
        if (lock.holders.get() == 0) {
            pathLocks.remove(path, lock)
            // If someone acquired between get==0 and remove, they either:
            // - re-inserted a new lock (fine), or
            // - incremented this lock after we removed it (then their acquire loop retries).
            if (lock.holders.get() > 0) {
                // Re-publish if we removed while a new holder appeared on same instance.
                pathLocks.putIfAbsent(path, lock)
            }
        }
    }

    suspend fun download(
        url: String,
        dest: File,
        checksums: Checksums = Checksums(),
        options: DownloadOptions = DownloadOptions(),
        onProgressDelta: (Long) -> Unit = {},
        onNetworkBytes: (bytes: Long, latencyMs: Long) -> Unit = { _, _ -> },
        onAttemptFinished: (AttemptOutcome) -> Unit = {},
    ) {
        val attempts = options.attempts.coerceIn(1, 8)
        val key = try { dest.canonicalFile.absolutePath } catch (_: Exception) { dest.absolutePath }
        val lock = acquireLock(key)
        try {
            lock.mutex.withLock {
                downloadLocked(url, dest, checksums, options.copy(attempts = attempts), onProgressDelta, onNetworkBytes, onAttemptFinished)
            }
        } finally {
            releaseLock(key, lock)
        }
    }

    /** Back-compat adapter for older call sites. */
    suspend fun download(
        url: String,
        dest: File,
        checksums: Checksums = Checksums(),
        options: DownloadOptions = DownloadOptions(),
        onBytes: (Long) -> Unit,
        onAttemptFinished: (AttemptOutcome) -> Unit,
    ) = download(url, dest, checksums, options, onProgressDelta = onBytes, onNetworkBytes = { b, _ -> onBytes(b) }, onAttemptFinished = onAttemptFinished)

    private suspend fun downloadLocked(
        url: String,
        dest: File,
        checksums: Checksums,
        options: DownloadOptions,
        onProgressDelta: (Long) -> Unit,
        onNetworkBytes: (Long, Long) -> Unit,
        onAttemptFinished: (AttemptOutcome) -> Unit,
    ) {
        if (dest.isFile) {
            val ok = when {
                checksums.any -> withContext(Dispatchers.IO) { checksums.verify(dest) }
                options.expectedSize != null -> dest.length() == options.expectedSize
                else -> dest.length() > 0L
            }
            if (ok) {
                // Cache hit: progress only, zero network.
                onProgressDelta(dest.length())
                return
            }
            withContext(Dispatchers.IO) { dest.delete() }
        }

        val part = File(dest.path + ".part")
        val meta = File(dest.path + ".part.meta")
        var creditedPartial = if (part.isFile) part.length() else 0L
        if (creditedPartial > 0L) onProgressDelta(creditedPartial)

        var lastError: Exception? = null
        for (attempt in 1..options.attempts) {
            var writtenNetwork = 0L
            try {
                val result = attemptOnce(url, dest, part, meta, checksums, options, onProgressDelta) { n, lat ->
                    writtenNetwork += n
                    onNetworkBytes(n, lat)
                }
                if (result.discardedPriorPartialBytes > 0) {
                    // Already applied progress rollback inside attemptOnce for 200-at-start
                    creditedPartial = 0L
                }
                onAttemptFinished(AttemptOutcome(0, partialDiscarded = false))
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val mustDiscard = e is NaroException.Integrity || shouldDiscardPartial(e)
                if (mustDiscard) {
                    val before = if (part.isFile) part.length() else 0L
                    withContext(Dispatchers.IO) { part.delete(); meta.delete() }
                    val rollback = before.coerceAtLeast(creditedPartial)
                    if (rollback > 0) onProgressDelta(-rollback)
                    onAttemptFinished(AttemptOutcome(rollback, partialDiscarded = true))
                    creditedPartial = 0L
                } else {
                    creditedPartial = if (part.isFile) part.length() else 0L
                    onAttemptFinished(AttemptOutcome(0, partialDiscarded = false))
                }
                lastError = e
                if (e is NaroException.Unsupported || e is NaroException.Integrity) break
                if (attempt < options.attempts) {
                    delay(800L * (1L shl (attempt - 1)).coerceAtMost(8))
                }
            }
        }
        throw lastError ?: NaroException.Network("Download failed: $url")
    }

    private fun shouldDiscardPartial(e: Exception): Boolean {
        val msg = e.message.orEmpty()
        return "ETag" in msg || "Last-Modified" in msg || "source URL" in msg ||
            "Content-Range start" in msg || "validator" in msg.lowercase()
    }

    private data class AttemptResult(val discardedPriorPartialBytes: Long = 0)

    private suspend fun attemptOnce(
        url: String,
        dest: File,
        part: File,
        meta: File,
        checksums: Checksums,
        options: DownloadOptions,
        onProgressDelta: (Long) -> Unit,
        onNetwork: (Long, Long) -> Unit,
    ): AttemptResult {
        dest.parentFile?.mkdirs()
        var existing = if (part.isFile) part.length() else 0L
        var discardedPrior = 0L

        if (options.expectedSize != null && existing > options.expectedSize) {
            discardedPrior = existing
            withContext(Dispatchers.IO) { part.delete(); meta.delete() }
            onProgressDelta(-existing)
            existing = 0L
        }

        val saved = readMeta(meta)

        // Resume only when partial matches same source URL and has a usable validator.
        val canResume = existing > 0L &&
            saved.url == url &&
            (saved.etag != null || saved.lastModified != null)

        if (existing > 0L && !canResume) {
            discardedPrior = existing
            withContext(Dispatchers.IO) { part.delete(); meta.delete() }
            onProgressDelta(-existing)
            existing = 0L
        }

        val requestBuilder = Request.Builder().url(url)
        if (canResume && existing > 0L) {
            requestBuilder.header("Range", "bytes=$existing-")
            when {
                saved.etag != null -> requestBuilder.header("If-Range", saved.etag)
                saved.lastModified != null -> requestBuilder.header("If-Range", saved.lastModified)
            }
        }

        val t0 = System.nanoTime()
        client.await(requestBuilder.build()).use { resp ->
            val latencyMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(0)
            val etag = resp.header("ETag")
            val lastMod = resp.header("Last-Modified")

            when (resp.code) {
                200 -> {
                    if (existing > 0L) {
                        discardedPrior = existing
                        withContext(Dispatchers.IO) { part.delete(); meta.delete() }
                        onProgressDelta(-existing)
                        existing = 0L
                    }
                    writeMetaAtomic(meta, url, etag, lastMod)
                    val stream = resp.body?.byteStream() ?: throw NaroException.Network("Empty body for $url")
                    val written = streamBody(stream, part, append = false, onProgressDelta, onNetwork, latencyMs)
                    val totalHint = resp.header("Content-Length")?.toLongOrNull()?.takeIf { it >= 0 }
                    validateFinalSize(part, options.expectedSize ?: totalHint)
                    if (totalHint != null && written != totalHint) {
                        throw NaroException.Network("Streamed $written bytes, Content-Length $totalHint for $url")
                    }
                }
                206 -> {
                    if (!canResume) {
                        throw NaroException.Network("Unexpected HTTP 206 without resume context for $url")
                    }
                    val contentRange = resp.header("Content-Range")
                        ?: throw NaroException.Network("HTTP 206 without Content-Range for $url")
                    val parsed = parseContentRange(contentRange)
                        ?: throw NaroException.Network("Invalid Content-Range '$contentRange' for $url")
                    if (parsed.start != existing) {
                        discardedPrior = existing
                        withContext(Dispatchers.IO) { part.delete(); meta.delete() }
                        onProgressDelta(-existing)
                        throw NaroException.Network("Content-Range start ${parsed.start} != partial size $existing for $url")
                    }
                    // Server must echo a matching validator when we had one
                    if (saved.etag != null && (etag == null || etag != saved.etag)) {
                        discardedPrior = existing
                        withContext(Dispatchers.IO) { part.delete(); meta.delete() }
                        onProgressDelta(-existing)
                        throw NaroException.Network("ETag mismatch or missing on resume for $url")
                    }
                    if (saved.etag == null && saved.lastModified != null &&
                        (lastMod == null || lastMod != saved.lastModified)
                    ) {
                        discardedPrior = existing
                        withContext(Dispatchers.IO) { part.delete(); meta.delete() }
                        onProgressDelta(-existing)
                        throw NaroException.Network("Last-Modified mismatch or missing on resume for $url")
                    }
                    val expectedChunk = parsed.end - parsed.start + 1
                    val bodyLen = resp.body?.contentLength()?.takeIf { it >= 0 }
                    if (bodyLen != null && bodyLen != expectedChunk) {
                        throw NaroException.Network("Content-Length $bodyLen != range length $expectedChunk for $url")
                    }
                    if (parsed.total != null && options.expectedSize != null && parsed.total != options.expectedSize) {
                        discardedPrior = existing
                        withContext(Dispatchers.IO) { part.delete(); meta.delete() }
                        onProgressDelta(-existing)
                        throw NaroException.Integrity("Content-Range total ${parsed.total} != expected ${options.expectedSize}")
                    }
                    val stream = resp.body?.byteStream() ?: throw NaroException.Network("Empty body for $url")
                    val written = streamBody(stream, part, append = true, onProgressDelta, onNetwork, latencyMs)
                    if (written != expectedChunk) {
                        throw NaroException.Network("Streamed $written bytes, expected range length $expectedChunk for $url")
                    }
                    writeMetaAtomic(meta, url, etag ?: saved.etag, lastMod ?: saved.lastModified)
                    validateFinalSize(part, options.expectedSize ?: parsed.total)
                }
                416 -> {
                    if (options.expectedSize != null && existing == options.expectedSize) {
                        // complete
                    } else if (checksums.any && part.isFile && withContext(Dispatchers.IO) { checksums.verify(part) }) {
                        // ok
                    } else {
                        discardedPrior = existing
                        withContext(Dispatchers.IO) { part.delete(); meta.delete() }
                        onProgressDelta(-existing)
                        throw NaroException.Network("HTTP 416 Range Not Satisfiable for $url")
                    }
                }
                else -> throw NaroException.Network("HTTP ${resp.code} for $url")
            }
        }

        if (!part.isFile) throw NaroException.Network("No data written for $url")
        if (checksums.any && !withContext(Dispatchers.IO) { checksums.verify(part) }) {
            val len = part.length()
            part.delete(); meta.delete()
            onProgressDelta(-len)
            throw NaroException.Integrity("Checksum mismatch for ${dest.name}")
        }

        replaceAtomically(part, dest)
        meta.delete()
        return AttemptResult(discardedPriorPartialBytes = discardedPrior)
    }

    enum class ReplaceFailStage { NONE, AFTER_BACKUP, DURING_MOVE, DURING_COPY }

    /**
     * Safe replacement: never destroy [dest] until [part] is verified and moved.
     * Backup is only deleted after dest is confirmed present with content.
     */
    internal fun replaceAtomically(part: File, dest: File, failStage: ReplaceFailStage = ReplaceFailStage.NONE) {
        dest.parentFile?.mkdirs()
        val backup = File(dest.path + ".bak")
        var movedAside = false
        try {
            if (dest.exists()) {
                if (backup.exists()) backup.delete()
                if (dest.renameTo(backup)) {
                    movedAside = true
                } else {
                    dest.copyTo(backup, overwrite = true)
                    movedAside = true
                    // Leave dest in place until successful install; will overwrite via move.
                }
            }
            if (failStage == ReplaceFailStage.AFTER_BACKUP) {
                throw NaroException.Network("Injected failure after backup")
            }
            try {
                if (failStage == ReplaceFailStage.DURING_MOVE) {
                    throw java.io.IOException("Injected move failure")
                }
                Files.move(part.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (moveEx: Exception) {
                if (failStage == ReplaceFailStage.DURING_MOVE) throw moveEx
                // Non-atomic fallback: only if ATOMIC_MOVE unsupported — still protect original
                if (failStage == ReplaceFailStage.DURING_COPY) {
                    // Restore dest from backup before failing; do not leave corrupt dest
                    restoreFromBackup(dest, backup, movedAside)
                    throw NaroException.Network("Injected copy failure; original restored")
                }
                if (!part.renameTo(dest)) {
                    try {
                        part.copyTo(dest, overwrite = true)
                        part.delete()
                    } catch (e: Exception) {
                        restoreFromBackup(dest, backup, movedAside)
                        throw e
                    }
                }
            }
            // Success: dest exists
            if (!dest.isFile) {
                restoreFromBackup(dest, backup, movedAside)
                throw NaroException.Network("Replacement produced no file for ${dest.name}")
            }
            if (backup.exists()) backup.delete()
        } catch (e: Exception) {
            restoreFromBackup(dest, backup, movedAside)
            if (!dest.exists() && backup.exists()) {
                throw NaroException.Network("Failed to install ${dest.name}; original preserved in backup: ${e.message}")
            }
            if (e is NaroException) throw e
            throw NaroException.Network("Failed to install ${dest.name}: ${e.message}")
        }
    }

    private fun restoreFromBackup(dest: File, backup: File, movedAside: Boolean) {
        if (!backup.exists()) return
        try {
            if (dest.exists() && movedAside) {
                // dest may be partial/corrupt from failed copy — prefer backup
                dest.delete()
            }
            if (!dest.exists()) {
                if (!backup.renameTo(dest)) {
                    backup.copyTo(dest, overwrite = true)
                }
            }
        } catch (_: Exception) {
            // leave backup file for manual recovery
        }
    }

    private data class Validators(val url: String?, val etag: String?, val lastModified: String?)

    private fun readMeta(meta: File): Validators {
        if (!meta.isFile) return Validators(null, null, null)
        return try {
            val lines = meta.readLines()
            Validators(
                url = lines.find { it.startsWith("url:") }?.removePrefix("url:")?.trim()?.ifEmpty { null },
                etag = lines.find { it.startsWith("etag:") }?.removePrefix("etag:")?.trim()?.ifEmpty { null },
                lastModified = lines.find { it.startsWith("last-modified:") }?.removePrefix("last-modified:")?.trim()?.ifEmpty { null },
            )
        } catch (_: Exception) {
            Validators(null, null, null)
        }
    }

    private fun writeMetaAtomic(meta: File, url: String?, etag: String?, lastModified: String?) {
        try {
            val tmp = File(meta.path + ".tmp")
            tmp.writeText(buildString {
                if (url != null) append("url:").append(url).append('\n')
                if (etag != null) append("etag:").append(etag).append('\n')
                if (lastModified != null) append("last-modified:").append(lastModified).append('\n')
            })
            if (!tmp.renameTo(meta)) {
                tmp.copyTo(meta, overwrite = true)
                tmp.delete()
            }
        } catch (_: Exception) { }
    }

    private fun validateFinalSize(part: File, expected: Long?) {
        if (expected == null || expected < 0) return
        if (part.length() != expected) {
            throw NaroException.Network("Incomplete download: got ${part.length()} bytes, expected $expected")
        }
    }

    internal fun parseContentRange(header: String): ContentRange? {
        val re = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)
        val m = re.matchEntire(header.trim()) ?: return null
        val start = m.groupValues[1].toLongOrNull() ?: return null
        val end = m.groupValues[2].toLongOrNull() ?: return null
        if (end < start) return null
        val total = m.groupValues[3].let { if (it == "*") null else it.toLongOrNull() }
        if (total != null && end >= total) return null
        return ContentRange(start, end, total)
    }

    data class ContentRange(val start: Long, val end: Long, val total: Long?)

    private suspend fun streamBody(
        input: java.io.InputStream,
        part: File,
        append: Boolean,
        onProgressDelta: (Long) -> Unit,
        onNetwork: (Long, Long) -> Unit,
        latencyMs: Long,
    ): Long = withContext(Dispatchers.IO) {
        var total = 0L
        val buf = ByteArray(64 * 1024)
        input.use { stream ->
            if (append) {
                RandomAccessFile(part, "rw").use { raf ->
                    raf.seek(raf.length())
                    while (true) {
                        ensureActive()
                        val n = stream.read(buf)
                        if (n < 0) break
                        raf.write(buf, 0, n)
                        total += n
                        onProgressDelta(n.toLong())
                        onNetwork(n.toLong(), latencyMs)
                    }
                }
            } else {
                part.outputStream().buffered().use { out ->
                    while (true) {
                        ensureActive()
                        val n = stream.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        total += n
                        onProgressDelta(n.toLong())
                        onNetwork(n.toLong(), latencyMs)
                    }
                }
            }
        }
        total
    }
}
