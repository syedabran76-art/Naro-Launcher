package com.narostudios.launcher.launcher.versions

import com.narostudios.launcher.core.LauncherPaths
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.network.await
import com.narostudios.launcher.network.getJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

const val MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"

data class ManifestResult(val manifest: VersionManifest, val fromCache: Boolean)

@Serializable data class LoaderEntry(val loader: LoaderInfo)
@Serializable data class LoaderInfo(val version: String, val stable: Boolean = true)

enum class LoaderType(val id: String, val displayName: String, val metaBase: String) {
    FABRIC("fabric", "Fabric", "https://meta.fabricmc.net/v2"),
    QUILT("quilt", "Quilt", "https://meta.quiltmc.org/v3"),
}

class VersionRepository(private val http: OkHttpClient, private val paths: LauncherPaths) {
    private val cacheFile get() = File(paths.versionsDir, "version_manifest_v2.json")

    /** Fetches the live manifest; falls back to the last good copy when offline. */
    suspend fun manifest(): ManifestResult = try {
        val text = fetchText(MANIFEST_URL)
        val parsed = NaroJson.decodeFromString(VersionManifest.serializer(), text)
        withContext(Dispatchers.IO) { cacheFile.writeText(text) }
        ManifestResult(parsed, false)
    } catch (e: NaroException.Network) {
        val cached = withContext(Dispatchers.IO) { if (cacheFile.isFile) cacheFile.readText() else null }
            ?: throw e
        ManifestResult(NaroJson.decodeFromString(VersionManifest.serializer(), cached), true)
    }

    /** Raw text is returned too so the exact upstream JSON can be stored on disk. */
    suspend fun versionJson(entry: ManifestEntry): Pair<String, VersionJson> {
        val text = fetchText(entry.url)
        return text to NaroJson.decodeFromString(VersionJson.serializer(), text)
    }

    suspend fun loaderVersions(type: LoaderType, mcVersion: String): List<LoaderInfo> =
        http.getJson("${type.metaBase}/versions/loader/$mcVersion", ListSerializer(LoaderEntry.serializer()))
            .map { it.loader }

    suspend fun loaderProfile(type: LoaderType, mcVersion: String, loaderVersion: String): Pair<String, VersionJson> {
        val text = fetchText("${type.metaBase}/versions/loader/$mcVersion/$loaderVersion/profile/json")
        return text to NaroJson.decodeFromString(VersionJson.serializer(), text)
    }

    suspend fun fetchText(url: String): String {
        http.await(Request.Builder().url(url).build()).use { r ->
            if (!r.isSuccessful) throw NaroException.Network("HTTP ${r.code} for $url")
            return withContext(Dispatchers.IO) { r.body?.string() } ?: throw NaroException.Network("Empty response: $url")
        }
    }
}
