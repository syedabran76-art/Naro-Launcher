package com.narostudios.launcher

import com.narostudios.launcher.launcher.downloads.BatchDownloader
import com.narostudios.launcher.launcher.downloads.ConcurrencyMode
import com.narostudios.launcher.launcher.downloads.DownloadTask
import com.narostudios.launcher.launcher.downloads.FileDownloader
import com.narostudios.launcher.launcher.downloads.SourceFailover
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class BatchDownloaderTest {
    private fun tmp() = File(System.getProperty("java.io.tmpdir"), "naro-b7-" + System.nanoTime()).apply { mkdirs() }

    @Test fun peakBodyTransfersNeverExceedTargetWorkers() {
        MockWebServer().use { server ->
            // Slow body so transfers overlap for a sustained interval
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    return MockResponse().setBody("x".repeat(2000)).throttleBody(200, 20, java.util.concurrent.TimeUnit.MILLISECONDS)
                }
            }
            val dir = tmp()
            val tasks = (1..20).map { i ->
                DownloadTask("f$i", listOf(server.url("/$i").toString()), File(dir, "$i.bin"), expectedSize = 2000)
            }
            val batch = BatchDownloader(FileDownloader(testHttpClient()))
            runSuspend {
                batch.downloadAll(tasks, ConcurrencyMode.LOW, attempts = 1)
            }
            // LOW = 2 workers; allow tiny race of +1
            assertTrue(
                "peak body transfers ${batch.peakBodyTransfers.get()} should be <= 3",
                batch.peakBodyTransfers.get() <= 3,
            )
            assertEquals(20, dir.listFiles()?.count { it.isFile } ?: 0)
        }
    }

    @Test fun resource404DoesNotBlockSiblingOnSameHost() {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    return when (request.path) {
                        "/missing" -> MockResponse().setResponseCode(404)
                        "/other" -> MockResponse().setBody("OKOK")
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            val f = SourceFailover()
            f.markResourceMissing(server.url("/missing").toString())
            assertTrue(f.isUrlBlocked(server.url("/missing").toString()))
            assertFalse(f.isUrlBlocked(server.url("/other").toString()))
            val dest = File(tmp(), "sib.bin")
            runSuspend {
                BatchDownloader(FileDownloader(testHttpClient()), f).downloadAll(
                    listOf(DownloadTask("sib", listOf(server.url("/other").toString()), dest, expectedSize = 4)),
                    ConcurrencyMode.LOW, attempts = 1,
                )
            }
            assertEquals("OKOK", dest.readText())
        }
    }

    @Test fun fallbackWhenMultipleUrls() {
        MockWebServer().use { bad ->
            MockWebServer().use { good ->
                bad.enqueue(MockResponse().setResponseCode(404))
                good.enqueue(MockResponse().setBody("GOOD"))
                val dest = File(tmp(), "fb.bin")
                runSuspend {
                    BatchDownloader(FileDownloader(testHttpClient())).downloadAll(
                        listOf(
                            DownloadTask(
                                "fb",
                                listOf(bad.url("/x").toString(), good.url("/x").toString()),
                                dest,
                                expectedSize = 4,
                            ),
                        ),
                        ConcurrencyMode.LOW, attempts = 1,
                    )
                }
                assertEquals("GOOD", dest.readText())
            }
        }
    }
}
