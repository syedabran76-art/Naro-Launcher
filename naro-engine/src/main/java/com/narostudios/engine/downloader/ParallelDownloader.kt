package com.narostudios.engine.downloader

import com.narostudios.engine.core.EngineException
import com.narostudios.engine.core.Hashing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ChecksumSpec(
    val sha1: String? = null,
    val sha256: String? = null,
    val sha512: String? = null,
) {
    fun matches(file: File): Boolean {
        if (!file.isFile) return false
        sha1?.let { if (!Hashing.sha1(file).equals(it, ignoreCase = true)) return false }
        sha256?.let { if (!Hashing.sha256(file).equals(it, ignoreCase = true)) return false }
        sha512?.let { if (!Hashing.sha512(file).equals(it, ignoreCase = true)) return false }
        return true
    }
}

/**
 * Parallel-safe HTTP downloader with:
 * - HTTP Range resumption for interrupted `.part` files
 * - SHA-1 / SHA-256 / SHA-512 integrity verification
 * - Atomic `.part` -> destination rename
 * - Automatic retry with backoff on transient network errors
 */
class ParallelDownloader(
    private val http: OkHttpClient,
    private val maxRetries: Int = 3,
) {
    suspend fun download(
        url: String,
        dest: File,
        checksum: ChecksumSpec = ChecksumSpec(),
        expectedSize: Long = -1L,
        onBytes: (Long) -> Unit = {},
    ) {
        val alreadyValid = withContext(Dispatchers.IO) {
            when {
                !dest.isFile -> false
                checksum.hasAny() -> checksum.matches(dest)
                expectedSize > 0 -> dest.length() == expectedSize
                else -> false
            }
        }
        if (alreadyValid) {
            onBytes(dest.length())
            return
        }

        dest.parentFile?.mkdirs()
        val part = File(dest.parentFile, "${dest.name}.part")

        var lastErr: Exception? = null
        for (attempt in 0 until maxRetries) {
            currentCoroutineContext().ensureActive()
            try {
                downloadOnce(url, part, dest, checksum, onBytes)
                return
            } catch (e: EngineException.Integrity) {
                part.delete()
                lastErr = e
            } catch (e: IOException) {
                lastErr = e
            }
            if (attempt + 1 < maxRetries) {
                delay(400L * (1 shl attempt))
            }
        }
        throw lastErr ?: EngineException.Network("Failed to download $url")
    }

    private suspend fun downloadOnce(
        url: String,
        part: File,
        dest: File,
        checksum: ChecksumSpec,
        onBytes: (Long) -> Unit,
    ) {
        val existingBytes = if (part.isFile) part.length() else 0L
        val reqBuilder = Request.Builder().url(url)
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        http.awaitResponse(reqBuilder.build()).use { resp ->
            val append = resp.code == 206 && existingBytes > 0L
            if (!resp.isSuccessful && resp.code != 416) {
                throw IOException("HTTP ${resp.code} for $url")
            }
            if (resp.code == 416) {
                // Range not satisfiable: discard partial and retry fresh.
                part.delete()
                throw IOException("HTTP 416 Range Not Satisfiable for $url")
            }

            if (append) {
                onBytes(existingBytes)
            } else if (existingBytes > 0L) {
                part.delete()
            }

            val body = resp.body ?: throw IOException("Empty body for $url")
            withContext(Dispatchers.IO) {
                val buf = STREAM_BUF.get()!!
                body.byteStream().use { input ->
                    FileOutputStream(part, append).use { out ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            onBytes(n.toLong())
                        }
                    }
                }
            }
        }

        if (checksum.hasAny() && !checksum.matches(part)) {
            throw EngineException.Integrity("Checksum mismatch for ${dest.name}")
        }
        if (dest.exists() && !dest.delete()) {
            throw IOException("Could not replace ${dest.absolutePath}")
        }
        if (!part.renameTo(dest)) {
            part.copyTo(dest, overwrite = true)
            part.delete()
        }
    }

    private fun ChecksumSpec.hasAny(): Boolean = sha1 != null || sha256 != null || sha512 != null

    private suspend fun OkHttpClient.awaitResponse(request: Request): Response =
        suspendCancellableCoroutine { cont ->
            val call = newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (cont.isActive) cont.resume(response) else response.close()
                }
            })
        }

    companion object {
        private val STREAM_BUF = ThreadLocal.withInitial { ByteArray(64 * 1024) }
    }
}
