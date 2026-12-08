package com.narostudios.launcher.launcher.versions

import com.narostudios.launcher.core.LauncherPaths
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.core.SafePath
import com.narostudios.launcher.data.db.InstalledVersionEntity
import com.narostudios.launcher.data.db.VersionDao
import com.narostudios.launcher.launcher.downloads.Checksums
import com.narostudios.launcher.launcher.downloads.DownloadOptions
import com.narostudios.launcher.launcher.downloads.BatchDownloader
import com.narostudios.launcher.launcher.downloads.ConcurrencyMode
import com.narostudios.launcher.launcher.downloads.DownloadTask
import com.narostudios.launcher.launcher.downloads.FileDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

fun interface InstallProgress { suspend fun report(done: Long, total: Long, stage: String) }

class VersionInstaller(
    private val paths: LauncherPaths,
    private val repo: VersionRepository,
    private val downloader: FileDownloader,
    private val versionDao: VersionDao,
) {
    private val resourcesBase = "https://resources.download.minecraft.net"

    suspend fun installVanilla(versionId: String, progress: InstallProgress, workers: Int = 4, attempts: Int = 3): InstalledVersionEntity {
        progress.report(0, 0, "Reading version manifest")
        val entry = repo.manifest().manifest.versions.firstOrNull { it.id == versionId }
            ?: throw NaroException.Unsupported("Minecraft $versionId is not in Mojang's manifest")
        val (raw, json) = repo.versionJson(entry)
        entry.sha1?.let { /* manifest sha1 covers the version json */
            val actual = java.security.MessageDigest.getInstance("SHA-1").digest(raw.toByteArray())
            if (!com.narostudios.launcher.core.Hashing.hex(actual).equals(it, true))
                throw NaroException.Integrity("Version JSON for $versionId failed its checksum")
        }
        writeVersionJson(versionId, raw)
        installFiles(json, jarOwner = versionId, progress = progress, workers = workers, attempts = attempts)
        val installed = InstalledVersionEntity(versionId, versionId, "vanilla", null, javaMajor = json.javaVersion?.majorVersion ?: 8)
        versionDao.upsert(installed)
        return installed
    }

    suspend fun installLoader(type: LoaderType, mcVersion: String, loaderVersion: String, progress: InstallProgress, workers: Int = 4, attempts: Int = 3): InstalledVersionEntity {
        if (versionDao.get(mcVersion) == null) installVanilla(mcVersion, progress, workers, attempts)
        progress.report(0, 0, "Fetching ${type.displayName} profile")
        val (raw, profile) = repo.loaderProfile(type, mcVersion, loaderVersion)
        val profileId = profile.id
        writeVersionJson(profileId, raw)
        val parent = loadLocal(mcVersion)
        val merged = VersionMerger.merge(parent, profile)
        installFiles(merged, jarOwner = mcVersion, progress = progress, workers = workers, attempts = attempts)
        val installed = InstalledVersionEntity(profileId, mcVersion, type.id, loaderVersion, javaMajor = merged.javaVersion?.majorVersion ?: 8)
        versionDao.upsert(installed)
        return installed
    }

    /** The vanilla version id whose client jar a profile uses (follows `inheritsFrom` to the root). */
    fun baseOf(id: String): String {
        val json = NaroJson.decodeFromString(VersionJson.serializer(), paths.versionJson(id).readText())
        return json.inheritsFrom?.let { baseOf(it) } ?: id
    }

    /** Reads an installed version JSON and resolves `inheritsFrom` chains. */
    fun loadLocal(id: String): VersionJson {
        val json = NaroJson.decodeFromString(VersionJson.serializer(), paths.versionJson(id).readText())
        val parentId = json.inheritsFrom ?: return json
        return VersionMerger.merge(loadLocal(parentId), json)
    }

    private suspend fun writeVersionJson(id: String, raw: String) = withContext(Dispatchers.IO) {
        val f = paths.versionJson(id); f.parentFile?.mkdirs(); f.writeText(raw)
    }

    private suspend fun installFiles(version: VersionJson, jarOwner: String, progress: InstallProgress, workers: Int = 4, attempts: Int = 3) {
        val clientDl = version.downloads?.client
        val libs = LibrarySelector.select(version, RuleEnvironment())
        val assetRef = version.assetIndex ?: throw NaroException.Unsupported("Version has no asset index")

        progress.report(0, 0, "Fetching asset index")
        val indexFile = File(paths.assetsDir, "indexes/${SafePath.fileName(assetRef.id)}.json")
        downloader.download(assetRef.url, indexFile, Checksums(sha1 = assetRef.sha1), DownloadOptions(attempts = attempts, expectedSize = assetRef.size.takeIf { it > 0 }))
        val index = NaroJson.decodeFromString(AssetIndex.serializer(), withContext(Dispatchers.IO) { indexFile.readText() })
        if (index.virtual || index.map_to_resources)
            throw NaroException.Unsupported("This version uses legacy virtual assets, which are not supported yet")

        val tasks = ArrayList<DownloadTask>()
        if (clientDl != null) {
            tasks += DownloadTask(
                id = "client:$jarOwner",
                urls = listOf(clientDl.url),
                dest = paths.versionJar(jarOwner),
                checksums = Checksums(sha1 = clientDl.sha1),
                expectedSize = clientDl.size.takeIf { it > 0 },
            )
        }
        for (lib in libs) {
            tasks += DownloadTask(
                id = "lib:${lib.path}",
                urls = listOf(lib.url),
                dest = SafePath.resolve(paths.librariesDir, lib.path),
                checksums = Checksums(sha1 = lib.sha1),
                expectedSize = lib.size.takeIf { it > 0 },
            )
        }
        for ((_, obj) in index.objects) {
            val prefix = obj.hash.take(2)
            val url = "$resourcesBase/$prefix/${obj.hash}"
            tasks += DownloadTask(
                id = "asset:${obj.hash}",
                urls = listOf(url),
                dest = SafePath.resolve(paths.assetsDir, "objects/$prefix/${obj.hash}"),
                checksums = Checksums(sha1 = obj.hash),
                expectedSize = obj.size.takeIf { it > 0 },
            )
        }

        val mode = when {
            workers <= 0 -> ConcurrencyMode.AUTO
            workers <= 2 -> ConcurrencyMode.LOW
            workers <= 4 -> ConcurrencyMode.BALANCED
            workers <= 8 -> ConcurrencyMode.HIGH
            else -> ConcurrencyMode.MAXIMUM
        }
        val batch = BatchDownloader(downloader)
        batch.downloadAll(tasks, mode = mode, attempts = attempts) { snap ->
            val stage = if (snap.indeterminate) {
                "Downloading ${snap.filesDone}/${snap.filesTotal} files · ${snap.formatSpeed()}"
            } else {
                "Downloading ${snap.filesDone}/${snap.filesTotal} · ${snap.formatSpeed()}"
            }
            val total = if (snap.indeterminate) 0L else maxOf(snap.totalBytes, 1L)
            val done = if (snap.indeterminate) snap.doneBytes else snap.doneBytes.coerceIn(0, total)
            progress.report(done, total, stage)
        }
        val finalSnap = batch.stats.snapshot()
        progress.report(
            if (finalSnap.totalBytes > 0) finalSnap.totalBytes else finalSnap.doneBytes,
            if (finalSnap.totalBytes > 0) finalSnap.totalBytes else finalSnap.doneBytes,
            "Verifying",
        )
    }
}
