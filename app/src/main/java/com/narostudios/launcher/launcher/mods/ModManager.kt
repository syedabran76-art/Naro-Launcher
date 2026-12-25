package com.narostudios.launcher.launcher.mods

import com.narostudios.launcher.core.Hashing
import com.narostudios.launcher.core.LauncherPaths
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.core.SafePath
import com.narostudios.launcher.data.db.InstalledModEntity
import com.narostudios.launcher.data.db.ModDao
import com.narostudios.launcher.launcher.downloads.Checksums
import com.narostudios.launcher.launcher.downloads.FileDownloader
import com.narostudios.launcher.launcher.versions.NaroJson
import com.narostudios.launcher.network.await
import com.narostudios.launcher.network.getJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

class ModrinthRepository(private val http: OkHttpClient) {
    private val base = "https://api.modrinth.com/v2"

    suspend fun search(
        query: String,
        mcVersion: String?,
        loader: String?,
        offset: Int = 0,
        limit: Int = 20,
        sortIndex: String = if (query.isBlank()) "downloads" else "relevance",
        category: String? = null,
    ): SearchResponse {
        val facets = buildList {
            add("[\"project_type:mod\"]")
            if (mcVersion != null) add("[\"versions:$mcVersion\"]")
            if (loader != null) add(ModCompat.acceptedLoaders(loader).joinToString(",", "[", "]") { "\"categories:$it\"" })
            if (!category.isNullOrBlank()) add("[\"categories:$category\"]")
        }.joinToString(",", "[", "]")
        val url = "$base/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", query).addQueryParameter("facets", facets)
            .addQueryParameter("limit", limit.toString()).addQueryParameter("offset", offset.toString())
            .addQueryParameter("index", sortIndex).build()
        return http.getJson(url.toString(), SearchResponse.serializer())
    }

    suspend fun project(idOrSlug: String): ModProject = http.getJson("$base/project/$idOrSlug", ModProject.serializer())
    suspend fun version(id: String): ModVersion = http.getJson("$base/version/$id", ModVersion.serializer())

    suspend fun versions(projectId: String, mcVersion: String, loader: String): List<ModVersion> {
        val loaders = ModCompat.acceptedLoaders(loader).joinToString(",", "[", "]") { "\"$it\"" }
        val url = "$base/project/$projectId/version".toHttpUrl().newBuilder()
            .addQueryParameter("loaders", loaders).addQueryParameter("game_versions", "[\"$mcVersion\"]").build()
        return http.getJson(url.toString(), ListSerializer(ModVersion.serializer()))
    }

    /** Asks Modrinth for the newest compatible version of each installed file, keyed by file sha512. */
    suspend fun latestFor(hashes: List<String>, mcVersion: String, loader: String): Map<String, ModVersion> {
        if (hashes.isEmpty()) return emptyMap()
        val body = NaroJson.encodeToString(UpdateRequest.serializer(),
            UpdateRequest(hashes, "sha512", ModCompat.acceptedLoaders(loader).toList(), listOf(mcVersion)))
        val req = Request.Builder().url("$base/version_files/update").post(body.toRequestBody("application/json".toMediaType())).build()
        http.await(req).use { r ->
            val text = withContext(Dispatchers.IO) { r.body?.string().orEmpty() }
            if (!r.isSuccessful) throw NaroException.Network("Modrinth update check failed (HTTP ${r.code})")
            return NaroJson.decodeFromString(MapSerializer(String.serializer(), ModVersion.serializer()), text)
        }
    }
}

class ModManager(
    private val paths: LauncherPaths,
    private val repo: ModrinthRepository,
    private val downloader: FileDownloader,
    private val dao: ModDao,
) {
    /** Installs [projectId] (latest compatible version) and its required dependencies into the instance. */
    suspend fun install(instanceId: String, projectId: String, mcVersion: String, loader: String): List<InstalledModEntity> {
        if (loader == "vanilla") throw NaroException.Unsupported("Mods need a Fabric or Quilt version. Install one first.")
        val installed = dao.list(instanceId).map { it.projectId }.toSet()
        if (projectId in installed) return emptyList()
        val root = ModCompat.pickBest(repo.versions(projectId, mcVersion, loader), mcVersion, loader)
            ?: throw NaroException.Unsupported("No build of this mod supports Minecraft $mcVersion on $loader")
        return installVersion(instanceId, root, mcVersion, loader)
    }

    /**
     * Installs a specific [root] [ModVersion], all of its required transitive dependencies,
     * and any user-selected [extraOptionalProjectIds].
     */
    suspend fun installVersion(
        instanceId: String,
        root: ModVersion,
        mcVersion: String,
        loader: String,
        extraOptionalProjectIds: Set<String> = emptySet(),
    ): List<InstalledModEntity> {
        if (loader == "vanilla") throw NaroException.Unsupported("Mods need a Fabric or Quilt version. Install one first.")
        val installed = dao.list(instanceId).map { it.projectId }.toMutableSet()
        val resolver = ModResolver({ id -> repo.version(id) }) { pid -> repo.versions(pid, mcVersion, loader) }
        val plan = LinkedHashMap<String, PlannedMod>()
        for (p in resolver.plan(root, mcVersion, loader, installed)) {
            plan[p.projectId] = p
        }
        for (optPid in extraOptionalProjectIds) {
            if (optPid in installed || optPid in plan) continue
            val optBest = ModCompat.pickBest(repo.versions(optPid, mcVersion, loader), mcVersion, loader) ?: continue
            for (p in resolver.plan(optBest, mcVersion, loader, installed + plan.keys)) {
                plan.putIfAbsent(p.projectId, p.copy(isDependency = true))
            }
        }
        val dir = paths.modsDir(instanceId).apply { mkdirs() }
        val result = mutableListOf<InstalledModEntity>()
        val written = mutableListOf<File>()
        try {
            for (p in plan.values) {
                val name = SafePath.fileName(p.file.filename)
                val dest = SafePath.resolve(dir, name)
                downloader.download(p.file.url, dest, Checksums(sha512 = p.file.hashes.sha512, sha1 = p.file.hashes.sha1.takeIf { p.file.hashes.sha512 == null }))
                written += dest
                val meta = runCatching { repo.project(p.projectId) }.getOrNull()
                val sha = withContext(Dispatchers.IO) { Hashing.sha512(dest) }
                result += InstalledModEntity(instanceId, p.projectId, p.version.id, meta?.title ?: p.version.name.ifEmpty { p.projectId },
                    name, sha, true, p.isDependency, meta?.iconUrl)
            }
        } catch (e: Exception) {
            written.forEach { it.delete() }   // all-or-nothing: no half-installed dependency sets
            throw e
        }
        result.forEach { dao.upsert(it) }
        return result
    }

    fun listLocalModFiles(instanceId: String): List<File> {
        val dir = paths.modsDir(instanceId)
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles { f -> f.isFile && (f.name.endsWith(".jar") || f.name.endsWith(".jar.disabled")) }
            ?.sortedBy { it.name.lowercase() }
            .orEmpty()
    }

    suspend fun remove(m: InstalledModEntity) = withContext(Dispatchers.IO) {
        val dir = paths.modsDir(m.instanceId)
        SafePath.resolve(dir, m.fileName).delete()
        SafePath.resolve(dir, m.fileName + ".disabled").delete()
        dao.delete(m.instanceId, m.projectId)
    }

    /** Disabling renames to *.jar.disabled so the loader ignores the file but nothing is lost. */
    suspend fun setEnabled(m: InstalledModEntity, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            val dir = paths.modsDir(m.instanceId)
            val on = SafePath.resolve(dir, m.fileName)
            val off = SafePath.resolve(dir, m.fileName + ".disabled")
            if (enabled && off.exists()) off.renameTo(on)
            if (!enabled && on.exists()) on.renameTo(off)
        }
        dao.upsert(m.copy(enabled = enabled))
    }

    /** Returns installed mods that have a newer compatible version on Modrinth. */
    suspend fun updatesAvailable(instanceId: String, mcVersion: String, loader: String): Map<InstalledModEntity, ModVersion> {
        val mods = dao.list(instanceId)
        val latest = repo.latestFor(mods.map { it.sha512 }, mcVersion, loader)
        return mods.mapNotNull { m -> latest[m.sha512]?.takeIf { it.id != m.versionId }?.let { m to it } }.toMap()
    }
}
