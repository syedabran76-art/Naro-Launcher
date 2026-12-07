package com.narostudios.launcher

import com.narostudios.launcher.core.Hashing
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.launcher.downloads.Checksums
import com.narostudios.launcher.launcher.downloads.FileDownloader
import com.narostudios.launcher.network.buildHttpClient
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
            runSuspend { FileDownloader(buildHttpClient(), attempts = 1).download(server.url("/f").toString(), dest, Checksums(sha1 = sha1)) { bytes += it } }
            assertEquals(body, dest.readText()); assertEquals(body.length.toLong(), bytes)
            assertFalse(File(dest.path + ".part").exists())
        }
    }

    @Test fun checksumMismatchLeavesNoFileAndRollsBackProgress() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(body))
            val dest = File(tmp(), "bad.bin"); var bytes = 0L
            try {
                runSuspend { FileDownloader(buildHttpClient(), attempts = 1).download(server.url("/f").toString(), dest, Checksums(sha1 = "0".repeat(40))) { bytes += it } }
                fail("expected Integrity")
            } catch (e: NaroException.Integrity) { /* expected */ }
            assertFalse(dest.exists()); assertFalse(File(dest.path + ".part").exists()); assertEquals(0L, bytes)
        }
    }

    @Test fun skipsNetworkWhenValidFileAlreadyPresent() {
        MockWebServer().use { server ->
            val dest = File(tmp(), "ok.bin").apply { writeText(body) }
            val sha1 = Hashing.sha1(dest)
            runSuspend { FileDownloader(buildHttpClient(), attempts = 1).download(server.url("/f").toString(), dest, Checksums(sha1 = sha1)) }
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun retriesAfterServerError() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(500)); server.enqueue(MockResponse().setBody(body))
            val dest = File(tmp(), "r.bin")
            runSuspend { FileDownloader(buildHttpClient(), attempts = 2).download(server.url("/f").toString(), dest) }
            assertTrue(dest.isFile); assertEquals(2, server.requestCount)
        }
    }

    @Test fun cancellationStopsDownloadAndLeavesNoFiles() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("x".repeat(200_000)).throttleBody(2_000, 100, java.util.concurrent.TimeUnit.MILLISECONDS))
            val dest = File(tmp(), "c.bin"); var cancelled = false
            kotlinx.coroutines.runBlocking {
                val job = launch(kotlinx.coroutines.Dispatchers.IO) { FileDownloader(buildHttpClient(), attempts = 3).download(server.url("/f").toString(), dest) }
                kotlinx.coroutines.delay(600)
                job.cancel(); job.join(); cancelled = job.isCancelled
            }
            assertTrue(cancelled); assertFalse(dest.exists())
        }
    }
}
