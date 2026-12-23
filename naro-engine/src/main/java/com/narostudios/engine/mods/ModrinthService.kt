package com.narostudios.engine.mods

import com.narostudios.engine.core.EngineException
import com.narostudios.engine.core.SafePath
import com.narostudios.engine.downloader.ChecksumSpec
import com.narostudios.engine.downloader.ParallelDownloader
import com.narostudios.engine.versions.EngineJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

@Serializable
data class ModrinthSearchResponse(
    val hits: List<ModrinthProjectHit> = emptyList(),
)

@Serializable
data class ModrinthProjectHit(
    @SerialName("project_id") val projectId: String,
    val slug: String = "",
    val title: String,
    val description: String = "",
    val author: String = "",
    val downloads: Long = 0,
    @SerialName("icon_url") val iconUrl: String? = null,
)

@Serializable
data class ModrinthVersion(
    val id: String,
    @SerialName("project_id") val projectId: String,
    @SerialName("version_number") val versionNumber: String = "",
    @SerialName("game_versions") val gameVersions: List<String> = emptyList(),
    val loaders: List<String> = emptyList(),
    val files: List<ModrinthFile> = emptyList(),
    val dependencies: List<ModrinthDependency> = emptyList(),
)

@Serializable
data class ModrinthFile(
    val url: String,
    val filename: String,
    val primary: Boolean = false,
    val size: Long = 0,
    val hashes: Map<String, String> = emptyMap(),
)

@Serializable
data class ModrinthDependency(
    @SerialName("project_id") val projectId: String? = null,
    @SerialName("dependency_type") val dependencyType: String = "",
)

data class InstalledModArtifact(
    val projectId: String,
    val versionId: String,
    val file: File,
    val sha512: String?,
)

/**
 * Integrates the official Modrinth v2 API with loader/version filtering,
 * required dependency resolution, and SHA-512 verified installation.
 */
class ModrinthService(
    private val http: OkHttpClient,
    private val downloader: ParallelDownloader,
) {
    private val apiBase = "https://api.modrinth.com/v2"

    suspend fun search(
        query: String,
        mcVersion: String,
        loader: String?,
        limit: Int = 20,
    ): List<ModrinthProjectHit> {
        val facets = buildList {
            add("[\"project_type:mod\"]")
            add("[\"versions:$mcVersion\"]")
            if (!loader.isNullOrBlank() && loader != "vanilla") {
                add("[\"categories:$loader\"]")
            }
        }.joinToString(",", prefix = "[", postfix = "]")

        val url = "$apiBase/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("facets", facets)
            .addQueryParameter("limit", limit.toString())
            .build()
        val text = fetchText(url.toString())
        return EngineJson.decodeFromString(ModrinthSearchResponse.serializer(), text).hits
    }

    suspend fun compatibleVersions(
        projectId: String,
        mcVersion: String,
        loader: String?,
    ): List<ModrinthVersion> {
        val builder = "$apiBase/project/${SafePath.fileName(projectId)}/version".toHttpUrl().newBuilder()
            .addQueryParameter("game_versions", "[\"$mcVersion\"]")
        if (!loader.isNullOrBlank() && loader != "vanilla") {
            builder.addQueryParameter("loaders", "[\"$loader\"]")
        }
        val text = fetchText(builder.build().toString())
        return EngineJson.decodeFromString(ListSerializer(ModrinthVersion.serializer()), text)
    }

    suspend fun installWithDependencies(
        projectId: String,
        mcVersion: String,
        loader: String,
        modsDir: File,
        alreadyInstalledProjects: Set<String> = emptySet(),
    ): List<InstalledModArtifact> {
        modsDir.mkdirs()
        val queue = ArrayDeque<String>()
        val visited = HashSet(alreadyInstalledProjects)
        val installed = mutableListOf<InstalledModArtifact>()
        queue.add(projectId)

        while (queue.isNotEmpty()) {
            val pid = queue.removeFirst()
            if (!visited.add(pid)) continue
            val versions = compatibleVersions(pid, mcVersion, loader)
            val chosen = versions.firstOrNull()
                ?: throw EngineException.Unsupported("No Modrinth version of '$pid' supports $mcVersion ($loader).")
            val file = chosen.files.firstOrNull { it.primary } ?: chosen.files.firstOrNull()
                ?: throw EngineException.Unsupported("Modrinth version ${chosen.id} has no downloadable file.")
            val sha512 = file.hashes["sha512"]
            val dest = SafePath.resolve(modsDir, SafePath.fileName(file.filename))
            downloader.download(file.url, dest, ChecksumSpec(sha512 = sha512), file.size)
            installed += InstalledModArtifact(pid, chosen.id, dest, sha512)

            for (dep in chosen.dependencies) {
                if (dep.dependencyType == "required" && dep.projectId != null && dep.projectId !in visited) {
                    queue.add(dep.projectId)
                }
            }
        }
        return installed
    }

    private suspend fun fetchText(url: String): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw EngineException.Network("Modrinth HTTP ${resp.code} for $url")
            resp.body?.string() ?: throw EngineException.Network("Empty Modrinth response")
        }
    }
}
