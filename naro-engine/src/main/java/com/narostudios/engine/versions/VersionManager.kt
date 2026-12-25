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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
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

    fun loadLocal(versionId: String): VersionJson {
        val file = paths.versionJson(versionId)
        if (!file.isFile) throw EngineException.Unsupported("Version metadata missing for $versionId")
        val json = EngineJson.decodeFromString(VersionJson.serializer(), file.readText())
        val parentId = json.inheritsFrom ?: return json
        return VersionMerger.merge(loadLocal(parentId), json)
    }

    fun baseOf(versionId: String): String {
        val file = paths.versionJson(versionId)
        val json = EngineJson.decodeFromString(VersionJson.serializer(), file.readText())
        return json.inheritsFrom?.let { baseOf(it) } ?: versionId
    }

    private suspend fun writeVersionJson(id: String, raw: String) = withContext(Dispatchers.IO) {
        val f = paths.versionJson(id)
        f.parentFile?.mkdirs()
        f.writeText(raw)
    }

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
        val sem = Semaphore(concurrency)
        val startedAt = System.currentTimeMillis()

        suspend fun report(stage: String) {
            val done = doneBytes.get()
            val elapsedSec = ((System.currentTimeMillis() - startedAt) / 1000.0).coerceAtLeast(0.1)
            onProgress(EngineProgress(stage, done, totalBytes, (done / elapsedSec).toLong()))
        }

        report("Downloading Minecraft files")
        coroutineScope {
            val jobs = mutableListOf<kotlinx.coroutines.Deferred<Unit>>()
            if (clientDl != null) {
                jobs += async {
                    sem.withPermit {
                        downloader.download(
                            url = clientDl.url,
                            dest = paths.versionJar(jarOwner),
                            checksum = ChecksumSpec(sha1 = clientDl.sha1),
                            expectedSize = clientDl.size,
                            onBytes = { doneBytes.addAndGet(it) },
                        )
                    }
                }
            }
            for (lib in libs) {
                jobs += async {
                    sem.withPermit {
                        val dest = SafePath.resolve(paths.librariesDir, lib.path)
                        downloader.download(
                            url = lib.url,
                            dest = dest,
                            checksum = ChecksumSpec(sha1 = lib.sha1),
                            expectedSize = lib.size,
                            onBytes = { doneBytes.addAndGet(it) },
                        )
                    }
                }
            }
            for (obj in uniqueAssets) {
                jobs += async {
                    sem.withPermit {
                        val url = assets.objectUrl(obj.hash)
                        val dest = assets.objectFile(obj.hash)
                        downloader.download(
                            url = url,
                            dest = dest,
                            checksum = ChecksumSpec(sha1 = obj.hash),
                            expectedSize = obj.size,
                            onBytes = { doneBytes.addAndGet(it) },
                        )
                    }
                }
            }
            val ticker = async {
                while (true) {
                    delay(250)
                    report("Downloading Minecraft files")
                }
            }
            try {
                jobs.awaitAll()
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
