package com.narostudios.engine

import com.narostudios.engine.core.EngineBlockReason
import com.narostudios.engine.core.EngineException
import com.narostudios.engine.core.Hashing
import com.narostudios.engine.downloader.ChecksumSpec
import com.narostudios.engine.downloader.ParallelDownloader
import com.narostudios.engine.runtime.JavaRuntimeCatalog
import com.narostudios.engine.runtime.JavaRuntimeManager
import com.narostudios.engine.runtime.JavaRuntimeStatus
import com.narostudios.engine.storage.EnginePaths
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class JavaRuntimeManagerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun newPaths(): EnginePaths = EnginePaths(tmp.newFolder("files"), tmp.newFolder("cache"))

    private fun elfHeader(is64Bit: Boolean = true, machine: Int = 183): ByteArray {
        val bytes = ByteArray(64)
        bytes[0] = 0x7F
        bytes[1] = 'E'.code.toByte()
        bytes[2] = 'L'.code.toByte()
        bytes[3] = 'F'.code.toByte()
        bytes[4] = if (is64Bit) 2 else 1
        bytes[5] = 1 // little-endian
        bytes[18] = (machine and 0xFF).toByte()
        bytes[19] = ((machine ushr 8) and 0xFF).toByte()
        return bytes
    }

    private fun buildRuntimeTarXz(
        version: String,
        machine: Int = 183,
        includeJli: Boolean = true,
        prefix: String = "",
        extraEntry: Pair<String, ByteArray>? = null,
        symlink: Pair<String, String>? = null,
    ): ByteArray {
        val bos = ByteArrayOutputStream()
        XZCompressorOutputStream(bos).use { xz ->
            TarArchiveOutputStream(xz).use { tar ->
                tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                fun addFile(name: String, data: ByteArray) {
                    val entry = TarArchiveEntry(prefix + name)
                    entry.size = data.size.toLong()
                    entry.mode = 0b111_101_101
                    tar.putArchiveEntry(entry)
                    tar.write(data)
                    tar.closeArchiveEntry()
                }
                val libBase = if (version.startsWith("1.8")) "lib/aarch64" else "lib"
                addFile("release", "JAVA_VERSION=\"$version\"\n".toByteArray())
                addFile("$libBase/server/libjvm.so", elfHeader(machine = machine))
                addFile("$libBase/libjava.so", elfHeader(machine = machine))
                if (includeJli) addFile(if (version.startsWith("1.8")) "$libBase/jli/libjli.so" else "$libBase/libjli.so", elfHeader(machine = machine))
                extraEntry?.let { (name, data) -> addFile(name, data) }
                symlink?.let { (name, target) ->
                    val entry = TarArchiveEntry(prefix + name, TarArchiveEntry.LF_SYMLINK)
                    entry.linkName = target
                    tar.putArchiveEntry(entry)
                    tar.closeArchiveEntry()
                }
            }
        }
        return bos.toByteArray()
    }

    private fun buildRuntimeZip(version: String, machine: Int = 183): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zip ->
            fun addFile(name: String, data: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
            addFile("release", "JAVA_VERSION=\"$version\"\n".toByteArray())
            addFile("lib/server/libjvm.so", elfHeader(machine = machine))
            addFile("lib/libjava.so", elfHeader(machine = machine))
            addFile("lib/libjli.so", elfHeader(machine = machine))
        }
        return bos.toByteArray()
    }

    @Test
    fun catalogDefinesVerifiedAndroidArm64EntriesFor8_17_21_25() {
        assertEquals(listOf(8, 17, 21, 25), JavaRuntimeCatalog.supportedMajors)
        for (major in listOf(8, 17, 21, 25)) {
            val d = JavaRuntimeCatalog.forMajor(major)
            assertNotNull("Catalog entry missing for Java $major", d)
            assertEquals(major, d!!.major)
            assertTrue(d.downloadUrl.startsWith("https://"))
            assertTrue(d.downloadUrl.endsWith(".tar.xz"))
            assertEquals(64, d.sha256.length)
            assertTrue(d.sha256.all { it in '0'..'9' || it in 'a'..'f' })
            assertTrue(d.sizeBytes > 10_000_000L)
        }
        assertEquals(8, JavaRuntimeCatalog.recommendedMajor(8))
        assertEquals(17, JavaRuntimeCatalog.recommendedMajor(16))
        assertEquals(17, JavaRuntimeCatalog.recommendedMajor(17))
        assertEquals(21, JavaRuntimeCatalog.recommendedMajor(20))
        assertEquals(21, JavaRuntimeCatalog.recommendedMajor(21))
        assertEquals(25, JavaRuntimeCatalog.recommendedMajor(25))
    }

    @Test
    fun parseMajorVersionHandlesLegacyAndModernFormats() {
        assertEquals(8, JavaRuntimeManager.parseMajorVersion("1.8.0_482"))
        assertEquals(17, JavaRuntimeManager.parseMajorVersion("\"17.0.19\""))
        assertEquals(21, JavaRuntimeManager.parseMajorVersion("21.0.1"))
        assertEquals(21, JavaRuntimeManager.parseMajorVersion("21-ea"))
        assertNull(JavaRuntimeManager.parseMajorVersion("invalid"))
    }

    @Test
    fun installsJava8_17_21IndependentlyAndAutoSelectsCorrectRuntime() = runTest {
        val paths = newPaths()
        val mgr = JavaRuntimeManager(paths)

        val r8 = mgr.installFromArchive(8, ByteArrayInputStream(buildRuntimeTarXz("1.8.0_482")), isZip = null)
        val r17 = mgr.installFromArchive(17, ByteArrayInputStream(buildRuntimeZip("17.0.19")), isZip = null)
        val r21 = mgr.installFromArchive(21, ByteArrayInputStream(buildRuntimeTarXz("21.0.1", prefix = "jdk-21/")), isZip = null)

        assertEquals("1.8.0_482", r8.detectedVersion)
        assertEquals("17.0.19", r17.detectedVersion)
        assertEquals("21.0.1", r21.detectedVersion)
        assertEquals(listOf(8, 17, 21), mgr.installedMajors())

        assertEquals(8, mgr.selectMajor(8))
        assertEquals(17, mgr.selectMajor(17))
        assertEquals(21, mgr.selectMajor(21))

        // Per-instance override honors valid >= required, rejects older override
        assertEquals(21, mgr.selectMajor(requiredMajor = 17, preferredMajor = 21))
        assertNull(mgr.selectMajor(requiredMajor = 21, preferredMajor = 17))
        assertTrue(mgr.inspect(requiredMajor = 21, preferredMajor = 17) is JavaRuntimeStatus.Missing)
    }

    @Test
    fun exactInspectionNeverSubstitutesNewerRuntime() = runTest {
        val paths = newPaths()
        val mgr = JavaRuntimeManager(paths)
        mgr.installFromArchive(21, ByteArrayInputStream(buildRuntimeTarXz("21.0.1")))

        assertTrue(mgr.inspectExact(8) is JavaRuntimeStatus.Missing)
        assertTrue(mgr.inspectExact(17) is JavaRuntimeStatus.Missing)
        assertTrue(mgr.inspectExact(21) is JavaRuntimeStatus.Ready)
        assertEquals(21, mgr.selectMajor(17))
    }

    @Test
    fun rejectsNonArm64ArchiveAndWrongJavaMajorAndMissingCoreLib() = runTest {
        val paths = newPaths()
        val mgr = JavaRuntimeManager(paths)

        var threwArch = false
        try {
            mgr.installFromArchive(21, ByteArrayInputStream(buildRuntimeTarXz("21.0.1", machine = 62))) // x86_64
        } catch (e: EngineException.Blocked) {
            threwArch = e.reason == EngineBlockReason.INCOMPATIBLE_ARCHITECTURE
        }
        assertTrue("Expected x86_64 archive to be rejected", threwArch)

        var threwMajor = false
        try {
            mgr.installFromArchive(21, ByteArrayInputStream(buildRuntimeTarXz("17.0.19")))
        } catch (_: EngineException.Unsupported) {
            threwMajor = true
        }
        assertTrue("Expected Java 17 inside jre21 slot to be rejected", threwMajor)

        var threwJli = false
        try {
            mgr.installFromArchive(17, ByteArrayInputStream(buildRuntimeTarXz("17.0.19", includeJli = false)))
        } catch (_: EngineException.Unsupported) {
            threwJli = true
        }
        assertTrue("Expected archive missing libjli.so to be rejected", threwJli)
        assertTrue(mgr.installedMajors().isEmpty())
    }

    @Test
    fun rejectsPathTraversalAndEscapingSymlinks() = runTest {
        val paths = newPaths()
        val mgr = JavaRuntimeManager(paths)

        var threwTraversal = false
        try {
            mgr.installFromArchive(
                17,
                ByteArrayInputStream(buildRuntimeTarXz("17.0.19", extraEntry = "../escape.txt" to "bad".toByteArray())),
            )
        } catch (_: Throwable) {
            threwTraversal = true
        }
        assertTrue("Expected path traversal entry to be rejected", threwTraversal)

        var threwSymlink = false
        try {
            mgr.installFromArchive(
                17,
                ByteArrayInputStream(buildRuntimeTarXz("17.0.19", symlink = "lib/evil" to "../../etc/passwd")),
            )
        } catch (_: Throwable) {
            threwSymlink = true
        }
        assertTrue("Expected escaping symlink to be rejected", threwSymlink)
    }

    @Test
    fun failedUpdatePreservesExistingHealthyRuntimeAndRemoveIsIsolated() = runTest {
        val paths = newPaths()
        val mgr = JavaRuntimeManager(paths)
        mgr.installFromArchive(17, ByteArrayInputStream(buildRuntimeTarXz("17.0.19")))
        mgr.installFromArchive(21, ByteArrayInputStream(buildRuntimeTarXz("21.0.1")))
        val gameSave = File(paths.javaRuntimesDir.parentFile, "marker.txt").apply { writeText("keep") }

        var threw = false
        try {
            mgr.installFromArchive(17, ByteArrayInputStream(buildRuntimeTarXz("17.0.20", machine = 62)))
        } catch (_: EngineException.Blocked) {
            threw = true
        }
        assertTrue(threw)
        val afterFailedUpdate = mgr.inspectExact(17)
        assertTrue(afterFailedUpdate is JavaRuntimeStatus.Ready)
        assertEquals("17.0.19", (afterFailedUpdate as JavaRuntimeStatus.Ready).detectedVersion)

        assertTrue(mgr.remove(17))
        assertFalse(mgr.remove(17))
        assertTrue(mgr.inspectExact(17) is JavaRuntimeStatus.Missing)
        assertTrue(mgr.inspectExact(21) is JavaRuntimeStatus.Ready)
        assertTrue(gameSave.isFile)
    }

    @Test
    fun detectsCorruptedInstalledRuntimeMissingLibJli() = runTest {
        val paths = newPaths()
        val mgr = JavaRuntimeManager(paths)
        val ready = mgr.installFromArchive(21, ByteArrayInputStream(buildRuntimeTarXz("21.0.1")))
        ready.libJli!!.delete()

        val status = mgr.inspectExact(21)
        assertTrue("Expected Corrupted when libjli.so is deleted, got $status", status is JavaRuntimeStatus.Corrupted)
    }

    @Test
    fun parallelDownloaderVerifiesSha256AndRejectsMismatch() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val payload = buildRuntimeTarXz("21.0.1")
            val validFile = tmp.newFile("valid.tar.xz")
            validFile.writeBytes(payload)
            val validSha256 = Hashing.sha256(validFile)
            val dl = ParallelDownloader(OkHttpClient(), maxRetries = 1)

            server.enqueue(MockResponse().setBody(okio.Buffer().write(payload)))
            val destOk = File(tmp.root, "jre21-ok.tar.xz")
            dl.download(server.url("/jre21.tar.xz").toString(), destOk, ChecksumSpec(sha256 = validSha256))
            assertTrue(destOk.isFile)

            server.enqueue(MockResponse().setBody(okio.Buffer().write(payload)))
            val destBad = File(tmp.root, "jre21-bad.tar.xz")
            var threwIntegrity = false
            try {
                dl.download(server.url("/jre21.tar.xz").toString(), destBad, ChecksumSpec(sha256 = "0".repeat(64)))
            } catch (_: EngineException.Integrity) {
                threwIntegrity = true
            }
            assertTrue("Expected SHA-256 mismatch to throw EngineException.Integrity", threwIntegrity)
            assertFalse(destBad.exists())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun buildLibraryPathPutsJvmDirFirstAndCollectsPreloadOrder() = runTest {
        val paths = newPaths()
        val mgr = JavaRuntimeManager(paths)
        val ready = mgr.installFromArchive(21, ByteArrayInputStream(buildRuntimeTarXz("21.0.1")))

        val libPath = mgr.buildLibraryPath(ready.home, "/app/lib/arm64").split(':')
        val jvmDir = ready.libJvm!!.parentFile!!.absolutePath
        val javaDir = File(ready.home, "lib/libjava.so").parentFile!!.absolutePath
        assertEquals("libjvm.so dir must be first in LD_LIBRARY_PATH to prevent OpenJDK JLI re-exec", jvmDir, libPath.first())
        assertTrue(libPath.indexOf(javaDir) in 1 until libPath.indexOf("/app/lib/arm64"))

        val preloadNames = mgr.collectRuntimeNativeLibs(ready.home).map { it.name }
        assertTrue(preloadNames.indexOf("libjli.so") < preloadNames.indexOf("libjvm.so"))
        assertTrue(preloadNames.indexOf("libjvm.so") < preloadNames.indexOf("libjava.so"))
    }
}
