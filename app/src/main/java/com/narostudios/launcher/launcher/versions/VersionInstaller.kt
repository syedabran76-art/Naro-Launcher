package com.narostudios.launcher.launcher.versions

import com.narostudios.launcher.core.LauncherPaths
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.core.SafePath
import com.narostudios.launcher.data.db.InstalledVersionEntity
import com.narostudios.launcher.data.db.VersionDao
import com.narostudios.launcher.launcher.downloads.Checksums
import com.narostudios.launcher.launcher.downloads.FileDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong

fun interface InstallProgress { suspend fun report(done: Long, total: Long, stage: String) }

class VersionInstaller(
    private val paths: LauncherPaths,
    private val repo: VersionRepository,
    private val downloader: FileDownloader,
    private val versionDao: VersionDao,
) {
    private val resourcesBase = "https://resources.download.minecraft.net"

    suspend fun installVanilla(versionId: String, progress: InstallProgress): InstalledVersionEntity {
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
        installFiles(json, jarOwner = versionId, progress = progress)
        val installed = InstalledVersionEntity(versionId, versionId, "vanilla", null, javaMajor = json.javaVersion?.majorVersion ?: 8)
        versionDao.upsert(installed)
        return installed
    }

    suspend fun installLoader(type: LoaderType, mcVersion: String, loaderVersion: String, progress: InstallProgress): InstalledVersionEntity {
        if (versionDao.get(mcVersion) == null) installVanilla(mcVersion, progress)
        progress.report(0, 0, "Fetching ${type.displayName} profile")
        val (raw, profile) = repo.loaderProfile(type, mcVersion, loaderVersion)
        val profileId = profile.id
        writeVersionJson(profileId, raw)
        val parent = loadLocal(mcVersion)
        val merged = VersionMerger.merge(parent, profile)
        installFiles(merged, jarOwner = mcVersion, progress = progress)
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

    private suspend fun installFiles(version: VersionJson, jarOwner: String, progress: InstallProgress) {
        val clientDl = version.downloads?.client
        val libs = LibrarySelector.select(version, RuleEnvironment())
        val assetRef = version.assetIndex ?: throw NaroException.Unsupported("Version has no asset index")

        progress.report(0, 0, "Fetching asset index")
        val indexFile = File(paths.assetsDir, "indexes/${SafePath.fileName(assetRef.id)}.json")
        downloader.download(assetRef.url, indexFile, Checksums(sha1 = assetRef.sha1))
        val index = NaroJson.decodeFromString(AssetIndex.serializer(), withContext(Dispatchers.IO) { indexFile.readText() })
        if (index.virtual || index.map_to_resources)
            throw NaroException.Unsupported("This version uses legacy virtual assets, which are not supported yet")

        val uniqueAssets = index.objects.values.distinctBy { it.hash }
        val total = (clientDl?.size ?: 0) + libs.sumOf { it.size } + uniqueAssets.sumOf { it.size }
        val done = AtomicLong(0)
        val onBytes: (Long) -> Unit = { done.addAndGet(it) }
        val sem = Semaphore(8)

        suspend fun report(stage: String) = progress.report(done.get(), total, stage)
        report("Downloading game")

        coroutineScope {
            val jobs = mutableListOf<kotlinx.coroutines.Deferred<Unit>>()
            if (clientDl != null) jobs += async {
                sem.withPermit { downloader.download(clientDl.url, paths.versionJar(jarOwner), Checksums(sha1 = clientDl.sha1), onBytes) }
            }
            for (lib in libs) jobs += async {
                sem.withPermit {
                    val dest = SafePath.resolve(paths.librariesDir, lib.path)
                    downloader.download(lib.url, dest, Checksums(sha1 = lib.sha1), onBytes)
                }
            }
            for (obj in uniqueAssets) jobs += async {
                sem.withPermit {
                    val prefix = obj.hash.take(2)
                    val dest = SafePath.resolve(paths.assetsDir, "objects/$prefix/${obj.hash}")
                    downloader.download("$resourcesBase/$prefix/${obj.hash}", dest, Checksums(sha1 = obj.hash), onBytes)
                }
            }
            // Progress pump: reports aggregate bytes while workers run.
            val pump = async {
                while (true) { kotlinx.coroutines.delay(300); report("Downloading game") }
            }
            try { jobs.awaitAll() } finally { pump.cancel() }
        }
        progress.report(total, total, "Verifying")
    }
}
