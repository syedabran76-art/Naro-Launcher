package com.narostudios.engine.versions

import com.narostudios.engine.assets.AssetManager
import com.narostudios.engine.core.EngineException
import com.narostudios.engine.core.EngineProgress
import com.narostudios.engine.core.Hashing
import com.narostudios.engine.core.SafePath
import com.narostudios.engine.downloader.ChecksumSpec
import com.narostudios.engine.downloader.ParallelDownloader
import com.narostudios.engine.libraries.LibraryResolver
import com.narostudios.engine.storage.EnginePaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

enum class ModLoader(val id: String, val displayName: String, val metaBaseUrl: String?) {
    VANILLA("vanilla", "Vanilla", null),
    FABRIC("fabric", "Fabric", "https://meta.fabricmc.net/v2"),
    QUILT("quilt", "Quilt", "https://meta.quiltmc.org/v3"),
    FORGE("forge", "Forge", null),
    NEOFORGE("neoforge", "NeoForge", null),
}

data class ManifestResult(val manifest: VersionManifest, val fromCache: Boolean)

@kotlinx.serialization.Serializable
data class LoaderEntry(val loader: LoaderVersionInfo)

@kotlinx.serialization.Serializable
data class LoaderVersionInfo(val version: String, val stable: Boolean = true)

data class InstalledVersionMeta(
    val id: String,
    val baseVersion: String,
    val loader: ModLoader,
    val loaderVersion: String?,
    val javaMajor: Int,
)

/**
 * Manages Mojang version manifests, metadata parsing, `inheritsFrom` resolution,
 * Fabric/Quilt loader profiles, and verified game file installation.
 */
class VersionManager(
    private val http: OkHttpClient,
    private val paths: EnginePaths,
    private val downloader: ParallelDownloader,
    private val assets: AssetManager,
    private val concurrency: Int = 8,
) {
    private val manifestUrl = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
    private val manifestCache get() = File(paths.versionsDir, "version_manifest_v2.json")

    suspend fun fetchManifest(): ManifestResult = try {
        val text = fetchText(manifestUrl)
        val parsed = EngineJson.decodeFromString(VersionManifest.serializer(), text)
        withContext(Dispatchers.IO) {
            manifestCache.parentFile?.mkdirs()
            manifestCache.writeText(text)
        }
        ManifestResult(parsed, fromCache = false)
    } catch (e: EngineException.Network) {
        val cached = withContext(Dispatchers.IO) { if (manifestCache.isFile) manifestCache.readText() else null }
            ?: throw e
        ManifestResult(EngineJson.decodeFromString(VersionManifest.serializer(), cached), fromCache = true)
    }

    suspend fun fetchLoaderVersions(loader: ModLoader, mcVersion: String): List<LoaderVersionInfo> {
        val base = loader.metaBaseUrl ?: throw EngineException.Unsupported(
            "${loader.displayName} requires running its installer on an Android ARM64 Java runtime."
        )
        val text = fetchText("$base/versions/loader/$mcVersion")
        return EngineJson.decodeFromString(
            kotlinx.serialization.builtins.ListSerializer(LoaderEntry.serializer()),
            text,
        ).map { it.loader }
    }

    suspend fun installVanilla(
        versionId: String,
        onProgress: suspend (EngineProgress) -> Unit = {},
    ): InstalledVersionMeta {
        onProgress(EngineProgress("Fetching version manifest"))
        val entry = fetchManifest().manifest.versions.firstOrNull { it.id == versionId }
            ?: throw EngineException.Unsupported("Minecraft $versionId was not found in Mojang's manifest.")
        val raw = fetchText(entry.url)
        entry.sha1?.let { expectedSha1 ->
            val actual = Hashing.bytes(raw.toByteArray(), "SHA-1")
            if (!actual.equals(expectedSha1, ignoreCase = true)) {
                throw EngineException.Integrity("Version JSON for $versionId failed SHA-1 verification.")
            }
        }
        val json = EngineJson.decodeFromString(VersionJson.serializer(), raw)
        writeVersionJson(versionId, raw)
        installResolvedFiles(json, jarOwner = versionId, onProgress = onProgress)
        return InstalledVersionMeta(
            id = versionId,
            baseVersion = versionId,
            loader = ModLoader.VANILLA,
            loaderVersion = null,
            javaMajor = json.javaVersion?.majorVersion ?: 8,
        )
    }

    suspend fun installLoader(
        loader: ModLoader,
        mcVersion: String,
        loaderVersion: String,
        onProgress: suspend (EngineProgress) -> Unit = {},
    ): InstalledVersionMeta {
        val base = loader.metaBaseUrl ?: throw EngineException.Unsupported(
            "${loader.displayName} installation requires executing its installer jar with an installed Java runtime."
        )
        if (!paths.versionJson(mcVersion).isFile) {
            installVanilla(mcVersion, onProgress)
        }
        onProgress(EngineProgress("Fetching ${loader.displayName} profile"))
        val raw = fetchText("$base/versions/loader/$mcVersion/$loaderVersion/profile/json")
        val profile = EngineJson.decodeFromString(VersionJson.serializer(), raw)
        writeVersionJson(profile.id, raw)
        val merged = VersionMerger.merge(loadLocal(mcVersion), profile)
        installResolvedFiles(merged, jarOwner = mcVersion, onProgress = onProgress)
        return InstalledVersionMeta(
            id = profile.id,
            baseVersion = mcVersion,
            loader = loader,
            loaderVersion = loaderVersion,
            javaMajor = merged.javaVersion?.majorVersion ?: 8,
        )
    }

    private data class CachedJson(val mtime: Long, val len: Long, val rawJson: VersionJson)
    private val jsonCache = ConcurrentHashMap<String, CachedJson>()

    private fun readRawVersionJson(versionId: String): VersionJson {
        val file = paths.versionJson(versionId)
        if (!file.isFile) throw EngineException.Unsupported("Version metadata missing for $versionId")
        val mtime = file.lastModified()
        val len = file.length()
        jsonCache[versionId]?.let { cached ->
            if (cached.mtime == mtime && cached.len == len) return cached.rawJson
        }
        val parsed = EngineJson.decodeFromString(VersionJson.serializer(), file.readText())
        jsonCache[versionId] = CachedJson(mtime, len, parsed)
        return parsed
    }

    fun loadLocal(versionId: String): VersionJson {
        val json = readRawVersionJson(versionId)
        val parentId = json.inheritsFrom ?: return json
        return VersionMerger.merge(loadLocal(parentId), json)
    }

    fun baseOf(versionId: String): String {
        val json = readRawVersionJson(versionId)
        return json.inheritsFrom?.let { baseOf(it) } ?: versionId
    }

    private suspend fun writeVersionJson(id: String, raw: String) = withContext(Dispatchers.IO) {
        val f = paths.versionJson(id)
        f.parentFile?.mkdirs()
        f.writeText(raw)
        jsonCache.remove(id)
    }

    private data class DownloadTask(
        val url: String,
        val dest: File,
        val sha1: String?,
        val size: Long,
    )

    private suspend fun installResolvedFiles(
        version: VersionJson,
        jarOwner: String,
        onProgress: suspend (EngineProgress) -> Unit,
    ) {
        val clientDl = version.downloads?.client
        val libs = LibraryResolver.select(version, RuleEnvironment())
        val assetRef = version.assetIndex ?: throw EngineException.Unsupported("Version ${version.id} has no asset index.")
        val index = assets.fetchAndParseIndex(assetRef)

        val uniqueAssets = index.objects.values.distinctBy { it.hash }
        val totalBytes = (clientDl?.size ?: 0L) + libs.sumOf { it.size } + uniqueAssets.sumOf { it.size }
        val doneBytes = AtomicLong(0L)
        val startedAt = System.currentTimeMillis()

        suspend fun report(stage: String) {
            val done = doneBytes.get()
            val elapsedSec = ((System.currentTimeMillis() - startedAt) / 1000.0).coerceAtLeast(0.1)
            onProgress(EngineProgress(stage, done, totalBytes, (done / elapsedSec).toLong()))
        }

        report("Downloading Minecraft files")
        val tasks = ArrayList<DownloadTask>(1 + libs.size + uniqueAssets.size)
        if (clientDl != null) {
            tasks += DownloadTask(clientDl.url, paths.versionJar(jarOwner), clientDl.sha1, clientDl.size)
        }
        for (lib in libs) {
            tasks += DownloadTask(lib.url, SafePath.resolve(paths.librariesDir, lib.path), lib.sha1, lib.size)
        }
        for (obj in uniqueAssets) {
            tasks += DownloadTask(assets.objectUrl(obj.hash), assets.objectFile(obj.hash), obj.hash, obj.size)
        }

        coroutineScope {
            val channel = Channel<DownloadTask>(Channel.UNLIMITED)
            for (t in tasks) channel.trySend(t)
            channel.close()

            val workerCount = concurrency.coerceIn(1, tasks.size.coerceAtLeast(1))
            val workers = List(workerCount) {
                async {
                    for (task in channel) {
                        downloader.download(
                            url = task.url,
                            dest = task.dest,
                            checksum = ChecksumSpec(sha1 = task.sha1),
                            expectedSize = task.size,
                            onBytes = { doneBytes.addAndGet(it) },
                        )
                    }
                }
            }
            val ticker = launch {
                while (true) {
                    delay(250)
                    report("Downloading Minecraft files")
                }
            }
            try {
                workers.awaitAll()
            } finally {
                ticker.cancel()
            }
        }
        onProgress(EngineProgress("Verified", totalBytes, totalBytes))
    }

    private suspend fun fetchText(url: String): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw EngineException.Network("HTTP ${resp.code} for $url")
            resp.body?.string() ?: throw EngineException.Network("Empty response for $url")
        }
    }
}
