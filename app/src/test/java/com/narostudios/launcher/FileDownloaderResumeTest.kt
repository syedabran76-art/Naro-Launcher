package com.narostudios.launcher

import com.narostudios.launcher.core.Hashing
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.launcher.downloads.Checksums
import com.narostudios.launcher.launcher.downloads.DownloadOptions
import com.narostudios.launcher.launcher.downloads.FileDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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

class FileDownloaderResumeTest {
    private fun tmp() = File(System.getProperty("java.io.tmpdir"), "naro-r7-" + System.nanoTime()).apply { mkdirs() }
    private val body = "ABCDEFGHIJ".repeat(1000) // 10_000 bytes

    @Test fun resumeFromPartialReachesFullSizeWithoutUndercount() {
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
            val dest = File(tmp(), "resume.bin")
            val part = File(dest.path + ".part").apply { writeText(body.substring(0, half)) }
            File(dest.path + ".part.meta").writeText("url:$url\netag:\"v1\"\n")
            val reported = AtomicLong(0)
            runSuspend {
                FileDownloader(testHttpClient()).download(
                    url, dest,
                    options = DownloadOptions(attempts = 1, expectedSize = body.length.toLong()),
                    onProgressDelta = { reported.addAndGet(it) },
                )
            }
            assertEquals(body, dest.readText())
            assertFalse(part.exists())
            assertEquals(body.length.toLong(), reported.get())
            val req = (server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS) ?: error("MockWebServer did not receive request within 5 seconds"))
            assertTrue(req.getHeader("Range")!!.contains("$half-"))
        }
    }

    @Test fun partialMissingUrlMetaRestartsFromZero() {
        MockWebServer().use { server ->
            val url = server.url("/f").toString()
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(body)
                    .addHeader("Content-Length", body.length.toString())
                    .addHeader("ETag", "\"v9\""),
            )
            val dest = File(tmp(), "nourl.bin")
            File(dest.path + ".part").writeText("PARTIAL")
            File(dest.path + ".part.meta").writeText("etag:\"v1\"\n") // no url:
            runSuspend {
                FileDownloader(testHttpClient()).download(
                    url, dest,
                    options = DownloadOptions(attempts = 1, expectedSize = body.length.toLong()),
                )
            }
            assertEquals(body, dest.readText())
            assertEquals(null, (server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS) ?: error("MockWebServer did not receive request within 5 seconds")).getHeader("Range"))
        }
    }

    @Test fun checksumFailureDiscardsPartial() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(body))
            val dest = File(tmp(), "bad.bin")
            try {
                runSuspend {
                    FileDownloader(testHttpClient()).download(
                        server.url("/f").toString(), dest,
                        Checksums(sha1 = "0".repeat(40)),
                        DownloadOptions(attempts = 1),
                    )
                }
                fail("expected Integrity")
            } catch (_: NaroException.Integrity) { }
            assertFalse(dest.exists())
            assertFalse(File(dest.path + ".part").exists())
        }
    }

    @Test fun concurrentDownloadsSamePathSerialize() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(body))
            server.enqueue(MockResponse().setBody(body))
            val dest = File(tmp(), "same.bin")
            val dl = FileDownloader(testHttpClient())
            val sha1 = Hashing.hex(java.security.MessageDigest.getInstance("SHA-1").digest(body.toByteArray()))
            runSuspend {
                kotlinx.coroutines.withTimeout(15_000) {
                    coroutineScope {
                    val j1 = async(Dispatchers.IO) {
                        dl.download(server.url("/a").toString(), dest, Checksums(sha1 = sha1), DownloadOptions(attempts = 1))
                    }
                    val j2 = async(Dispatchers.IO) {
                        dl.download(server.url("/b").toString(), dest, Checksums(sha1 = sha1), DownloadOptions(attempts = 1))
                    }
                    j1.await()
                    j2.await()
                    }
                }
            }
            assertEquals(body, dest.readText())
        }
    }
}
