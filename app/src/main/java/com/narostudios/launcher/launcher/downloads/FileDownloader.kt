package com.narostudios.launcher.launcher.downloads

import com.narostudios.launcher.core.Hashing
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.network.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

data class Checksums(val sha1: String? = null, val sha256: String? = null, val sha512: String? = null) {
    fun verify(file: File): Boolean {
        sha1?.let { if (!Hashing.sha1(file).equals(it, true)) return false }
        sha256?.let { if (!Hashing.sha256(file).equals(it, true)) return false }
        sha512?.let { if (!Hashing.sha512(file).equals(it, true)) return false }
        return true
    }
    val any get() = sha1 != null || sha256 != null || sha512 != null
}

/** Atomic, verified, retrying file download. `onBytes` receives deltas (negative when a failed attempt is rolled back). */
class FileDownloader(private val client: OkHttpClient, private val attempts: Int = 3) {

    suspend fun download(url: String, dest: File, checksums: Checksums = Checksums(), onBytes: (Long) -> Unit = {}) {
        if (dest.isFile && checksums.any && withContext(Dispatchers.IO) { checksums.verify(dest) }) {
            onBytes(dest.length()); return
        }
        var lastError: Exception? = null
        for (attempt in 1..attempts) {
            var reported = 0L
            try {
                attemptOnce(url, dest, checksums) { d -> reported += d; onBytes(d) }
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onBytes(-reported)
                lastError = e
                if (e is NaroException.Unsupported) break
                if (attempt < attempts) delay(800L * attempt)
            }
        }
        throw lastError ?: NaroException.Network("Download failed: $url")
    }

    private suspend fun attemptOnce(url: String, dest: File, checksums: Checksums, onBytes: (Long) -> Unit) {
        dest.parentFile?.mkdirs()
        val part = File(dest.path + ".part")
        client.await(Request.Builder().url(url).build()).use { resp ->
            if (!resp.isSuccessful) throw NaroException.Network("HTTP ${resp.code} for $url")
            val body = resp.body ?: throw NaroException.Network("Empty body for $url")
            withContext(Dispatchers.IO) {
                try {
                    body.byteStream().use { input ->
                        part.outputStream().buffered().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                onBytes(n.toLong())
                            }
                        }
                    }
                } catch (e: Exception) {
                    part.delete(); throw e
                }
            }
        }
        if (checksums.any && !withContext(Dispatchers.IO) { checksums.verify(part) }) {
            part.delete()
            throw NaroException.Integrity("Checksum mismatch for ${dest.name}")
        }
        withContext(Dispatchers.IO) {
            if (dest.exists()) dest.delete()
            if (!part.renameTo(dest)) { part.copyTo(dest, overwrite = true); part.delete() }
        }
    }
}
