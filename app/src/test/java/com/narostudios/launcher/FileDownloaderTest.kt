package com.narostudios.launcher

import com.narostudios.launcher.core.Hashing
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.launcher.downloads.Checksums
import com.narostudios.launcher.launcher.downloads.DownloadOptions
import com.narostudios.launcher.launcher.downloads.FileDownloader
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import kotlinx.coroutines.launch

class FileDownloaderTest {
    private fun tmp() = File(System.getProperty("java.io.tmpdir"), "naro-dl-" + System.nanoTime()).apply { mkdirs() }
    private val body = "hello naro".repeat(1000)

    @Test fun downloadsVerifiesAndReportsBytes() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(body))
            val dest = File(tmp(), "a/b.bin"); var bytes = 0L
            val sha1 = Hashing.hex(java.security.MessageDigest.getInstance("SHA-1").digest(body.toByteArray()))
            runSuspend { FileDownloader(testHttpClient()).download(server.url("/f").toString(), dest, Checksums(sha1 = sha1), DownloadOptions(attempts = 1), onProgressDelta = { bytes += it }) }
            assertEquals(body, dest.readText()); assertEquals(body.length.toLong(), bytes)
            assertFalse(File(dest.path + ".part").exists())
        }
    }

    @Test fun checksumMismatchLeavesNoFileAndRollsBackProgress() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(body))
            val dest = File(tmp(), "bad.bin"); var bytes = 0L
            try {
                runSuspend { FileDownloader(testHttpClient()).download(server.url("/f").toString(), dest, Checksums(sha1 = "0".repeat(40)), DownloadOptions(attempts = 1), onProgressDelta = { bytes += it }) }
                fail("expected Integrity")
            } catch (e: NaroException.Integrity) { /* expected */ }
            assertFalse(dest.exists()); assertFalse(File(dest.path + ".part").exists())
            assertEquals(0L, bytes) // Failed checksum must roll back reported progress.
        }
    }

    @Test fun skipsNetworkWhenValidFileAlreadyPresent() {
        MockWebServer().use { server ->
            val dest = File(tmp(), "ok.bin").apply { writeText(body) }
            val sha1 = Hashing.sha1(dest)
            runSuspend { FileDownloader(testHttpClient()).download(server.url("/f").toString(), dest, Checksums(sha1 = sha1), DownloadOptions(attempts = 1)) }
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun retriesAfterServerError() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(500)); server.enqueue(MockResponse().setBody(body))
            val dest = File(tmp(), "r.bin")
            runSuspend { FileDownloader(testHttpClient()).download(server.url("/f").toString(), dest, options = DownloadOptions(attempts = 2)) }
            assertTrue(dest.isFile); assertEquals(2, server.requestCount)
        }
    }

    @Test fun cancellationStopsDownloadAndLeavesNoFiles() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("x".repeat(200_000)).throttleBody(2_000, 100, java.util.concurrent.TimeUnit.MILLISECONDS))
            val dest = File(tmp(), "c.bin"); var cancelled = false
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeout(15_000) {
                val job = launch(kotlinx.coroutines.Dispatchers.IO) { FileDownloader(testHttpClient()).download(server.url("/f").toString(), dest) }
                kotlinx.coroutines.delay(600)
                job.cancel(); job.join(); cancelled = job.isCancelled
            }
                }
            assertTrue(cancelled); assertFalse(dest.exists())
        }
    }

    @Test fun resumesFromPartialWithRange() {
        MockWebServer().use { server ->
            val full = body
            val half = full.substring(0, full.length / 2)
            val rest = full.substring(full.length / 2)
            // First response: full body for initial partial write simulation is done offline
            val url = server.url("/f").toString()
            server.enqueue(
                MockResponse().setResponseCode(206).setBody(rest)
                    .addHeader("Content-Range", "bytes ${half.length}-${full.length - 1}/${full.length}")
                    .addHeader("ETag", "\"resume-v1\"")
            )
            val dest = File(tmp(), "resume.bin")
            val part = File(dest.path + ".part").apply { writeText(half) }
            File(dest.path + ".part.meta").writeText("url:$url\netag:\"resume-v1\"\n")
            runSuspend { FileDownloader(testHttpClient()).download(url, dest, options = DownloadOptions(attempts = 1)) }
            assertEquals(full, dest.readText())
            assertFalse(part.exists())
            val req = (server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS) ?: error("MockWebServer did not receive request within 5 seconds"))
            assertEquals("bytes=${half.length}-", req.getHeader("Range"))
        }
    }

    @Test fun parsesContentRange() {
        val dl = FileDownloader(testHttpClient())
        val r = dl.parseContentRange("bytes 100-199/1000")!!
        assertEquals(100L, r.start)
        assertEquals(199L, r.end)
        assertEquals(1000L, r.total)
        assertEquals(null, dl.parseContentRange("bytes 0-10/*")!!.total)
    }

    @Test fun http200AfterRangeRestartsClean() {
        MockWebServer().use { server ->
            // Server ignores Range and returns 200 full body
            server.enqueue(MockResponse().setResponseCode(200).setBody(body))
            val dest = File(tmp(), "r200.bin")
            File(dest.path + ".part").writeText("PARTIAL")
            runSuspend {
                FileDownloader(testHttpClient()).download(
                    server.url("/f").toString(), dest, options = DownloadOptions(attempts = 1),
                )
            }
            assertEquals(body, dest.readText())
        }
    }

    @Test fun http416WithBadPartialDeletesAndFails() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(416))
            val dest = File(tmp(), "r416.bin")
            File(dest.path + ".part").writeText("PARTIAL")
            try {
                runSuspend {
                    FileDownloader(testHttpClient()).download(
                        server.url("/f").toString(), dest,
                        options = DownloadOptions(attempts = 1, expectedSize = 9999),
                    )
                }
                fail("expected Network")
            } catch (e: NaroException.Network) { /* expected */ }
            assertFalse(dest.exists())
            assertFalse(File(dest.path + ".part").exists())
        }
    }
}
