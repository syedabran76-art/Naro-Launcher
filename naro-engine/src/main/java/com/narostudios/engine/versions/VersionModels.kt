package com.narostudios.engine.versions

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

val EngineJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    explicitNulls = false
    encodeDefaults = true
}

@Serializable
data class VersionManifest(
    val latest: LatestVersions,
    val versions: List<ManifestEntry>,
)

@Serializable
data class LatestVersions(
    val release: String,
    val snapshot: String,
)

@Serializable
data class ManifestEntry(
    val id: String,
    val type: String,
    val url: String,
    val sha1: String? = null,
    val releaseTime: String = "",
)

@Serializable
data class VersionJson(
    val id: String,
    val type: String = "release",
    val mainClass: String = "",
    val minecraftArguments: String? = null,
    val arguments: Arguments? = null,
    val assetIndex: AssetIndexRef? = null,
    val assets: String? = null,
    val downloads: VersionDownloads? = null,
    val libraries: List<Library> = emptyList(),
    val javaVersion: JavaVersionRef? = null,
    val inheritsFrom: String? = null,
)

@Serializable
data class Arguments(
    val game: List<Argument> = emptyList(),
    val jvm: List<Argument> = emptyList(),
)

@Serializable
data class AssetIndexRef(
    val id: String,
    val sha1: String? = null,
    val size: Long = 0,
    val totalSize: Long = 0,
    val url: String,
)

@Serializable
data class VersionDownloads(val client: DownloadRef? = null)

@Serializable
data class DownloadRef(
    val sha1: String? = null,
    val size: Long = 0,
    val url: String,
)

@Serializable
data class JavaVersionRef(
    val component: String = "",
    val majorVersion: Int = 8,
)

@Serializable
data class Library(
    val name: String,
    val downloads: LibraryDownloads? = null,
    val rules: List<Rule>? = null,
    val natives: Map<String, String>? = null,
    val url: String? = null,
    val sha1: String? = null,
    val size: Long = 0,
)

@Serializable
data class LibraryDownloads(
    val artifact: LibraryArtifact? = null,
    val classifiers: Map<String, LibraryArtifact>? = null,
)

@Serializable
data class LibraryArtifact(
    val path: String? = null,
    val sha1: String? = null,
    val size: Long = 0,
    val url: String = "",
)

@Serializable
data class Rule(
    val action: String,
    val os: OsRule? = null,
    val features: Map<String, Boolean>? = null,
)

@Serializable
data class OsRule(
    val name: String? = null,
    val arch: String? = null,
    val version: String? = null,
)

@Serializable
data class AssetIndex(
    val objects: Map<String, AssetObject>,
    val virtual: Boolean = false,
    val map_to_resources: Boolean = false,
)

@Serializable
data class AssetObject(
    val hash: String,
    val size: Long,
)

@Serializable(with = ArgumentSerializer::class)
data class Argument(
    val values: List<String>,
    val rules: List<Rule> = emptyList(),
)

object ArgumentSerializer : KSerializer<Argument> {
    override val descriptor: SerialDescriptor = JsonElement.serializer().descriptor

    override fun deserialize(decoder: Decoder): Argument {
        val jd = decoder as? JsonDecoder ?: throw SerializationException("Argument requires JSON")
        return when (val el = jd.decodeJsonElement()) {
            is JsonPrimitive -> Argument(listOf(el.content))
            is JsonObject -> {
                val rules = el["rules"]?.let { jd.json.decodeFromJsonElement(ListSerializer(Rule.serializer()), it) }.orEmpty()
                val values = when (val v = el["value"]) {
                    is JsonPrimitive -> listOf(v.content)
                    is JsonArray -> v.map { (it as JsonPrimitive).content }
                    else -> emptyList()
                }
                Argument(values, rules)
            }
            else -> Argument(emptyList())
        }
    }

    override fun serialize(encoder: Encoder, value: Argument) {
        throw SerializationException("Argument serialization is not supported")
    }
}
