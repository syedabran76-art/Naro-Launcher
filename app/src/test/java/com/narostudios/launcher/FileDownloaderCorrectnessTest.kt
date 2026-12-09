package com.narostudios.launcher

import com.narostudios.launcher.core.Hashing
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.launcher.downloads.Checksums
import com.narostudios.launcher.launcher.downloads.DownloadOptions
import com.narostudios.launcher.launcher.downloads.DownloadStats
import com.narostudios.launcher.launcher.downloads.FileDownloader
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicLong

class FileDownloaderCorrectnessTest {
    private fun tmp() = File(System.getProperty("java.io.tmpdir"), "naro-c7-" + System.nanoTime()).apply { mkdirs() }
    private val body = "ABCDEFGHIJ".repeat(100) // 1000 bytes

    @Test fun cacheHitAddsProgressZeroNetwork() {
        MockWebServer().use { server ->
            val dest = File(tmp(), "cache.bin").apply { writeText(body) }
            val progress = AtomicLong(0)
            val network = AtomicLong(0)
            runSuspend {
                FileDownloader(testHttpClient()).download(
                    server.url("/never").toString(), dest,
                    options = DownloadOptions(attempts = 1, expectedSize = body.length.toLong()),
                    onProgressDelta = { progress.addAndGet(it) },
                    onNetworkBytes = { n, _ -> network.addAndGet(n) },
                )
            }
            assertEquals(body.length.toLong(), progress.get())
            assertEquals(0L, network.get())
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun resumeWithExactUrlAndValidator() {
        MockWebServer().use { server ->
            val half = body.length / 2
            val rest = body.substring(half)
            val url = server.url("/f").toString()
            server.enqueue(
                MockResponse().setResponseCode(206).setBody(rest)
                    .addHeader("Content-Range", "bytes $half-${body.length - 1}/${body.length}")
                    .addHeader("Content-Length", rest.length.toString())
                    .addHeader("ETag", "\"v1\""),
            )
            val dest = File(tmp(), "res.bin")
            File(dest.path + ".part").writeText(body.substring(0, half))
            File(dest.path + ".part.meta").writeText("url:$url\netag:\"v1\"\n")
            val progress = AtomicLong(0)
            runSuspend {
                FileDownloader(testHttpClient()).download(
                    url, dest,
                    options = DownloadOptions(attempts = 1, expectedSize = body.length.toLong()),
                    onProgressDelta = { progress.addAndGet(it) },
                )
            }
            assertEquals(body, dest.readText())
            assertEquals(body.length.toLong(), progress.get())
            val req = (server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS) ?: error("MockWebServer did not receive request within 5 seconds"))
            assertTrue(req.getHeader("Range")!!.startsWith("bytes=$half-"))
        }
    }

    @Test fun partialWithMismatchedUrlIsDiscardedAndRedownloaded() {
        MockWebServer().use { server ->
            val url = server.url("/f").toString()
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(body)
                    .addHeader("Content-Length", body.length.toString())
                    .addHeader("ETag", "\"v2\""),
            )
            val dest = File(tmp(), "badurl.bin")
            File(dest.path + ".part").writeText("OLDPARTIAL")
            File(dest.path + ".part.meta").writeText("url:https://other.example/file\netag:\"v1\"\n")
            runSuspend {
                FileDownloader(testHttpClient()).download(
                    url, dest,
                    options = DownloadOptions(attempts = 1, expectedSize = body.length.toLong()),
                )
            }
            assertEquals(body, dest.readText())
            val req = (server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS) ?: error("MockWebServer did not receive request within 5 seconds"))
            assertEquals(null, req.getHeader("Range")) // full GET, not resume
        }
    }

    @Test fun replacementFailureAfterBackupPreservesOriginal() {
        val dir = tmp()
        val dest = File(dir, "keep.bin").apply { writeText("ORIGINAL") }
        val part = File(dir, "keep.bin.part").apply { writeText("NEWDATA!") }
        val dl = FileDownloader(testHttpClient())
        try {
            dl.replaceAtomically(part, dest, FileDownloader.ReplaceFailStage.AFTER_BACKUP)
            fail("expected failure")
        } catch (_: NaroException.Network) { }
        assertEquals("ORIGINAL", dest.readText())
    }

    @Test fun replacementFailureDuringMovePreservesOriginal() {
        val dir = tmp()
        val dest = File(dir, "keep2.bin").apply { writeText("ORIGINAL2") }
        val part = File(dir, "keep2.bin.part").apply { writeText("NEWDATA2") }
        val dl = FileDownloader(testHttpClient())
        try {
            dl.replaceAtomically(part, dest, FileDownloader.ReplaceFailStage.DURING_MOVE)
            fail("expected failure")
        } catch (_: Exception) { }
        assertEquals("ORIGINAL2", dest.readText())
    }

    @Test fun concurrentSamePathSingleWinner() {
        MockWebServer().use { server ->
            val payload = "SAME-PATH-CONTENT-OK"
            val sha1 = Hashing.hex(java.security.MessageDigest.getInstance("SHA-1").digest(payload.toByteArray()))
            repeat(8) { server.enqueue(MockResponse().setBody(payload)) }
            val dest = File(tmp(), "same.bin")
            val dl = FileDownloader(testHttpClient())
            runSuspend {
                coroutineScope {
                    (1..8).map {
                        async {
                            dl.download(
                                server.url("/x").toString(), dest,
                                Checksums(sha1 = sha1),
                                DownloadOptions(attempts = 2, expectedSize = payload.length.toLong()),
                            )
                        }
                    }.awaitAll()
                }
            }
            assertEquals(payload, dest.readText())
            assertTrue(Checksums(sha1 = sha1).verify(dest))
        }
    }

    @Test fun invalidContentRangeRejected() {
        val dl = FileDownloader(testHttpClient())
        assertEquals(null, dl.parseContentRange("bytes 0-999/500"))
    }

    @Test fun unknownSizeKeepsIndeterminate() {
        val stats = DownloadStats()
        stats.reset(expectedKnownBytes = 100, fileCount = 3, unknownFileCount = 1)
        stats.onProgressDelta(100)
        stats.onFileFinished(true)
        stats.onFileFinished(true)
        val snap = stats.snapshot()
        assertTrue(snap.indeterminate)
        assertTrue(snap.percent < 100 || snap.indeterminate)
    }
}
