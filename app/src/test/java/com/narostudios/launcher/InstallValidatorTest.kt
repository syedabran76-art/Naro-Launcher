package com.narostudios.launcher

import com.narostudios.launcher.core.Hashing
import com.narostudios.launcher.diag.InstallState
import com.narostudios.launcher.diag.InstallValidator
import com.narostudios.launcher.launcher.versions.AssetIndexRef
import com.narostudios.launcher.launcher.versions.DownloadRef
import com.narostudios.launcher.launcher.versions.Library
import com.narostudios.launcher.launcher.versions.LibraryArtifact
import com.narostudios.launcher.launcher.versions.LibraryDownloads
import com.narostudios.launcher.launcher.versions.VersionDownloads
import com.narostudios.launcher.launcher.versions.VersionJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class InstallValidatorTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private class Fixture(root: File) {
        val versions = File(root, "versions").apply { mkdirs() }
        val libraries = File(root, "libraries").apply { mkdirs() }
        val assets = File(root, "assets").apply { mkdirs() }

        val clientBytes = "client-jar-data".toByteArray()
        val libBytes = "library-jar-data".toByteArray()
        val assetBytes = "asset-sound-data".toByteArray()

        val clientFile = File(versions, "1.21/1.21.jar").apply { parentFile?.mkdirs(); writeBytes(clientBytes) }
        val libFile = File(libraries, "com/example/lib/1.0/lib-1.0.jar").apply { parentFile?.mkdirs(); writeBytes(libBytes) }
        val assetHash = Hashing.sha1(File(root, "tmp-asset").apply { writeBytes(assetBytes) })
        val assetFile = File(assets, "objects/${assetHash.take(2)}/$assetHash").apply { parentFile?.mkdirs(); writeBytes(assetBytes) }

        val indexJson = """{"objects":{"minecraft/sounds/click.ogg":{"hash":"$assetHash","size":${assetBytes.size}}}}"""
        val indexFile = File(assets, "indexes/17.json").apply { parentFile?.mkdirs(); writeText(indexJson) }

        val version = VersionJson(
            id = "1.21",
            downloads = VersionDownloads(
                client = DownloadRef(sha1 = Hashing.sha1(clientFile), size = clientBytes.size.toLong(), url = "https://example.invalid/client.jar"),
            ),
            libraries = listOf(
                Library(
                    name = "com.example:lib:1.0",
                    downloads = LibraryDownloads(
                        artifact = LibraryArtifact(
                            path = "com/example/lib/1.0/lib-1.0.jar",
                            sha1 = Hashing.sha1(libFile),
                            size = libBytes.size.toLong(),
                            url = "https://example.invalid/lib-1.0.jar",
                        ),
                    ),
                ),
            ),
            assetIndex = AssetIndexRef(
                id = "17",
                sha1 = Hashing.sha1(indexFile),
                size = indexFile.length(),
                url = "https://example.invalid/17.json",
            ),
        )

        suspend fun validate(deep: Boolean) = InstallValidator.validateFiles(
            versionId = "1.21",
            versionsDir = versions,
            librariesDir = libraries,
            assetsDir = assets,
            deep = deep,
            loadLocal = { version },
            baseOf = { "1.21" },
        )
    }

    @Test
    fun deepValidationPassesWhenAllSha1Match() = runSuspend {
        val f = Fixture(tmp.newFolder("ok"))
        val r = f.validate(deep = true)
        assertEquals(InstallState.VERIFIED, r.state)
        assertTrue(r.deep)
        assertTrue(r.problems.isEmpty())
        assertEquals(4, r.checkedFiles) // jar + lib + index + asset object
    }

    @Test
    fun deepValidationCatchesSameSizeCorruptedAssetObject() = runSuspend {
        val f = Fixture(tmp.newFolder("bad-asset"))
        val corrupted = f.assetBytes.copyOf()
        corrupted[0] = (corrupted[0].toInt() xor 0xFF).toByte()
        f.assetFile.writeBytes(corrupted)
        assertEquals(f.assetBytes.size.toLong(), f.assetFile.length())

        // Shallow check only sees size
        val shallow = f.validate(deep = false)
        assertEquals(InstallState.VERIFIED, shallow.state)

        // Deep check catches SHA-1 corruption
        val deep = f.validate(deep = true)
        assertEquals(InstallState.INCOMPLETE, deep.state)
        assertTrue(deep.problems.any { it.contains("asset checksum mismatch") && it.contains("click.ogg") })
    }

    @Test
    fun deepValidationCatchesSameSizeCorruptedClientLibAndIndex() = runSuspend {
        val f = Fixture(tmp.newFolder("bad-core"))
        f.clientFile.writeBytes("X".repeat(f.clientBytes.size).toByteArray())
        f.libFile.writeBytes("Y".repeat(f.libBytes.size).toByteArray())
        f.indexFile.writeText(f.indexJson.replace("click.ogg", "clock.ogg"))

        val r = f.validate(deep = true)
        assertEquals(InstallState.INCOMPLETE, r.state)
        assertTrue(r.problems.any { it.contains("client jar checksum mismatch") })
        assertTrue(r.problems.any { it.contains("library checksum mismatch") })
        assertTrue(r.problems.any { it.contains("asset index checksum mismatch") })
    }
}
