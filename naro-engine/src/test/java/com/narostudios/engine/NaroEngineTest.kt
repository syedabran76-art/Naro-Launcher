package com.narostudios.engine

import com.narostudios.engine.core.ElfInspector
import com.narostudios.engine.core.Hashing
import com.narostudios.engine.downloader.ChecksumSpec
import com.narostudios.engine.downloader.ParallelDownloader
import com.narostudios.engine.launch.JvmArgBuilder
import com.narostudios.engine.launch.LaunchContext
import com.narostudios.engine.launch.LaunchPlanBuilder
import com.narostudios.engine.libraries.LibraryResolver
import com.narostudios.engine.logging.EngineLogger
import com.narostudios.engine.mods.ModrinthSearchResponse
import com.narostudios.engine.profiles.AccountKind
import com.narostudios.engine.profiles.OfflineUuid
import com.narostudios.engine.profiles.ProfileManager
import com.narostudios.engine.runtime.JavaRuntimeManager
import com.narostudios.engine.runtime.JavaRuntimeStatus
import com.narostudios.engine.storage.EnginePaths
import com.narostudios.engine.versions.EngineJson
import com.narostudios.engine.versions.VersionJson
import com.narostudios.engine.versions.VersionMerger
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NaroEngineTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun versionParsingAndInheritanceMerge() {
        val parent = EngineJson.decodeFromString(
            VersionJson.serializer(),
            """{"id":"1.21.1","mainClass":"net.minecraft.client.main.Main","libraries":[{"name":"com.google.guava:guava:32.1.2-jre"}],"javaVersion":{"majorVersion":21}}"""
        )
        val child = EngineJson.decodeFromString(
            VersionJson.serializer(),
            """{"id":"fabric-1.21.1","inheritsFrom":"1.21.1","mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient","libraries":[{"name":"net.fabricmc:fabric-loader:0.16.0"}]}"""
        )
        val merged = VersionMerger.merge(parent, child)
        assertEquals("net.fabricmc.loader.impl.launch.knot.KnotClient", merged.mainClass)
        assertEquals(21, merged.javaVersion?.majorVersion)
        assertEquals(2, merged.libraries.size)
    }

    @Test
    fun libraryResolutionExcludesDesktopLwjgl() {
        val v = EngineJson.decodeFromString(
            VersionJson.serializer(),
            """{"id":"1.21.1","libraries":[{"name":"org.lwjgl:lwjgl:3.3.3"},{"name":"com.mojang:text2speech:1.17.9"}]}"""
        )
        val libs = LibraryResolver.select(v)
        assertEquals(1, libs.size)
        assertEquals("com.mojang:text2speech:1.17.9", libs.first().name)
    }

    @Test
    fun downloaderVerifiesSha1AndResumesPartial() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val payload = "NARO-ENGINE-TEST-PAYLOAD"
            val sha1 = Hashing.bytes(payload.toByteArray(), "SHA-1")
            val dest = File(tmp.root, "artifact.jar")
            val part = File(tmp.root, "artifact.jar.part")
            part.writeText("NARO-ENGINE-")

            server.enqueue(MockResponse().setResponseCode(206).setBody("TEST-PAYLOAD"))
            val dl = ParallelDownloader(OkHttpClient())
            dl.download(server.url("/artifact.jar").toString(), dest, ChecksumSpec(sha1 = sha1))

            assertTrue(dest.isFile)
            assertEquals(payload, dest.readText())
            val req = server.takeRequest()
            assertEquals("bytes=12-", req.getHeader("Range"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun elfInspectorDetectsArm64VsX86_64() {
        val arm64 = File(tmp.root, "arm64.so")
        val hdrArm = ByteArray(20).apply {
            this[0] = 0x7F; this[1] = 'E'.code.toByte(); this[2] = 'L'.code.toByte(); this[3] = 'F'.code.toByte()
            this[4] = 2; this[5] = 1; this[18] = 183.toByte(); this[19] = 0
        }
        arm64.writeBytes(hdrArm)
        assertTrue(ElfInspector.inspect(arm64).isAndroidArm64)

        val x64 = File(tmp.root, "x64.so")
        val hdrX64 = hdrArm.copyOf().apply { this[18] = 62; this[19] = 0 }
        x64.writeBytes(hdrX64)
        val infoX64 = ElfInspector.inspect(x64)
        assertFalse(infoX64.isAndroidArm64)
        assertEquals("x86_64", infoX64.archName)
    }

    @Test
    fun runtimeManagerRejectsIncompatibleArch() {
        val paths = EnginePaths(tmp.root, tmp.newFolder("cache"))
        val jre21 = paths.javaHome(21)
        File(jre21, "lib/server").mkdirs()
        val libJvm = File(jre21, "lib/server/libjvm.so")
        libJvm.writeBytes(ByteArray(20).apply {
            this[0] = 0x7F; this[1] = 'E'.code.toByte(); this[2] = 'L'.code.toByte(); this[3] = 'F'.code.toByte()
            this[4] = 2; this[5] = 1; this[18] = 62; this[19] = 0 // x86_64
        })
        val mgr = JavaRuntimeManager(paths)
        val status = mgr.inspect(21)
        assertTrue(status is JavaRuntimeStatus.IncompatibleArch)
    }

    @Test
    fun profileManagerAndOfflineUuid() = runTest {
        val paths = EnginePaths(tmp.root, tmp.newFolder("cache2"))
        val mgr = ProfileManager(com.narostudios.engine.profiles.JsonProfileStore(paths))
        val p = mgr.createOffline("Notch")
        assertEquals(AccountKind.OFFLINE, p.kind)
        assertEquals("b50ad385829d3141a2167e7d7539ba7f", p.uuid)
        assertEquals(1, mgr.list().size)
    }

    @Test
    fun launchPlanAndJvmArgBuilder() {
        val v = EngineJson.decodeFromString(
            VersionJson.serializer(),
            """{"id":"1.21.1","mainClass":"net.minecraft.client.main.Main","minecraftArguments":"--username ${'$'}{auth_player_name} --uuid ${'$'}{auth_uuid}","javaVersion":{"majorVersion":21}}"""
        )
        val ctx = LaunchContext(
            playerName = "Steve", uuid = "1234", accessToken = "0", userType = "legacy",
            versionName = "1.21.1", versionType = "release", gameDir = "/data/game",
            assetsDir = "/data/assets", assetsIndexName = "17", nativesDir = "/data/natives",
            librariesDir = "/data/libs", classpath = listOf("/data/libs/a.jar", "/data/client.jar"),
            xmxMb = 2048, xmsMb = 512,
        )
        val plan = LaunchPlanBuilder.build(v, ctx)
        assertTrue(plan.unresolvedVariables.isEmpty())
        val argv = JvmArgBuilder.buildFinalArgv(
            plan = plan,
            javaHome = File("/data/jre21"),
            libraryPath = "/data/natives",
            tmpDir = "/data/tmp",
            gameDir = File("/data/game"),
            osVersion = "14",
            lwjglJars = listOf("/data/lwjgl.jar"),
            glLibName = "libgl4es.so",
            openAlLibPath = "/data/libopenal.so",
        )
        assertTrue(argv.contains("-Dorg.lwjgl.librarypath=/data/natives"))
        assertTrue(argv.contains("-Dorg.lwjgl.opengl.libname=libgl4es.so"))
        assertTrue(argv.contains("net.minecraft.client.main.Main"))
    }

    @Test
    fun modrinthParsingAndLogRedaction() {
        val json = """{"hits":[{"project_id":"AANobbMI","slug":"sodium","title":"Sodium","downloads":1000}]}"""
        val resp = EngineJson.decodeFromString(ModrinthSearchResponse.serializer(), json)
        assertEquals("AANobbMI", resp.hits.first().projectId)

        val redacted = EngineLogger.redact("""{"access_token":"SECRET123"} --accessToken TOK999""")
        assertFalse(redacted.contains("SECRET123"))
        assertFalse(redacted.contains("TOK999"))
        assertNotNull(redacted)
    }
}
