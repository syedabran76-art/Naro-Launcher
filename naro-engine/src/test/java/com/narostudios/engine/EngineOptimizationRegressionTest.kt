package com.narostudios.engine

import com.narostudios.engine.assets.AssetManager
import com.narostudios.engine.core.ElfInspector
import com.narostudios.engine.core.EngineException
import com.narostudios.engine.core.Hashing
import com.narostudios.engine.downloader.ChecksumSpec
import com.narostudios.engine.downloader.ParallelDownloader
import com.narostudios.engine.runtime.JavaRuntimeManager
import com.narostudios.engine.storage.EnginePaths
import com.narostudios.engine.versions.AssetIndex
import com.narostudios.engine.versions.AssetObject
import com.narostudios.engine.versions.EngineJson
import com.narostudios.engine.versions.VersionManager
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EngineOptimizationRegressionTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun arm64Elf(): ByteArray = ByteArray(64).apply {
        this[0] = 0x7F
        this[1] = 'E'.code.toByte()
        this[2] = 'L'.code.toByte()
        this[3] = 'F'.code.toByte()
        this[4] = 2
        this[5] = 1
        this[18] = 183.toByte()
    }

    @Test
    fun versionJsonCacheInvalidatesOnDiskModification() {
        val paths = EnginePaths(tmp.newFolder("files"), tmp.newFolder("cache")).apply { ensureBaseDirs() }
        val http = OkHttpClient()
        val dl = ParallelDownloader(http)
        val vm = VersionManager(http, paths, dl, AssetManager(paths, dl))
        val jsonFile = paths.versionJson("1.21.1").apply { parentFile?.mkdirs() }

        jsonFile.writeText("""{"id":"1.21.1","mainClass":"net.minecraft.client.main.Main"}""")
        assertEquals("net.minecraft.client.main.Main", vm.loadLocal("1.21.1").mainClass)

        // Update file with different length and timestamp
        jsonFile.writeText("""{"id":"1.21.1","mainClass":"net.custom.UpdatedMain","type":"snapshot"}""")
        jsonFile.setLastModified(System.currentTimeMillis() + 5_000L)
        val reloaded = vm.loadLocal("1.21.1")
        assertEquals("net.custom.UpdatedMain", reloaded.mainClass)
        assertEquals("snapshot", reloaded.type)
    }

    @Test
    fun assetDeduplicationStillDetectsCorruptedSha1() {
        val paths = EnginePaths(tmp.newFolder("files"), tmp.newFolder("cache")).apply { ensureBaseDirs() }
        val dl = ParallelDownloader(OkHttpClient())
        val assets = AssetManager(paths, dl)

        val goodBytes = "good-asset-data".toByteArray()
        val goodHash = Hashing.bytes(goodBytes, "SHA-1")
        val objFile = assets.objectFile(goodHash).apply {
            parentFile?.mkdirs()
            writeBytes("corrupted-bytes".toByteArray()) // same length = 15, wrong SHA-1
        }
        assertEquals(goodBytes.size.toLong(), objFile.length())

        val idx = AssetIndex(
            objects = mapOf(
                "a.ogg" to AssetObject(goodHash, goodBytes.size.toLong()),
                "b.ogg" to AssetObject(goodHash, goodBytes.size.toLong()),
            )
        )
        assets.indexFile("test-idx").apply {
            parentFile?.mkdirs()
            writeText(EngineJson.encodeToString(AssetIndex.serializer(), idx))
        }

        // Size-only passes, full SHA-1 catches corruption
        assertTrue(assets.verifyAssets("test-idx", verifySha1 = false).isEmpty())
        val shaProblems = assets.verifyAssets("test-idx", verifySha1 = true)
        assertEquals(1, shaProblems.size)
        assertTrue(shaProblems.first().contains("SHA-1 mismatch"))
    }

    @Test
    fun javaRuntimeFindLibSupportsCustomLayoutsViaFallback() {
        val home = tmp.newFolder("custom-jre")
        val customLib = File(home, "custom/nested/dir/libjvm.so").apply {
            parentFile?.mkdirs()
            writeBytes(arm64Elf())
        }
        val found = JavaRuntimeManager.findLib(home, "libjvm.so")
        assertNotNull(found)
        assertEquals(customLib.absolutePath, found!!.absolutePath)
    }

    @Test
    fun elfInspectorLruHandlesOver512FilesWithoutThrowing() {
        val dir = tmp.newFolder("elfs")
        val elf = arm64Elf()
        repeat(550) { i ->
            val f = File(dir, "lib_$i.so").apply { writeBytes(elf) }
            assertTrue(ElfInspector.inspect(f).isAndroidArm64)
        }
    }

    @Test
    fun downloaderRecoversFromCorruptPartAndResumes() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val payload = "NARO-ENGINE-VERIFIED-PAYLOAD"
            val sha256 = Hashing.bytes(payload.toByteArray(), "SHA-256")
            val dest = File(tmp.root, "dl.bin")
            val part = File(tmp.root, "dl.bin.part")
            part.writeText("CORRUPT-")

            // First attempt returns 206 with tail that fails SHA-256; second attempt gets full 200
            server.enqueue(MockResponse().setResponseCode(206).setBody("ENGINE-VERIFIED-PAYLOAD"))
            server.enqueue(MockResponse().setResponseCode(200).setBody(payload))

            val dl = ParallelDownloader(OkHttpClient(), maxRetries = 2)
            dl.download(server.url("/dl.bin").toString(), dest, ChecksumSpec(sha256 = sha256))
            assertEquals(payload, dest.readText())
        } finally {
            server.shutdown()
        }
    }
}
