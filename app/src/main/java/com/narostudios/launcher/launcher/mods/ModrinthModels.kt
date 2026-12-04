package com.narostudios.launcher.launcher.mods

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable data class SearchResponse(val hits: List<ProjectHit>, @SerialName("total_hits") val totalHits: Int = 0)

@Serializable
data class ProjectHit(
    @SerialName("project_id") val projectId: String,
    val slug: String = "",
    val title: String,
    val description: String = "",
    @SerialName("icon_url") val iconUrl: String? = null,
    val author: String = "",
    val downloads: Long = 0,
    val categories: List<String> = emptyList(),
)

@Serializable
data class ModVersion(
    val id: String,
    @SerialName("project_id") val projectId: String,
    val name: String = "",
    @SerialName("version_number") val versionNumber: String = "",
    @SerialName("version_type") val versionType: String = "release",
    @SerialName("date_published") val datePublished: String = "",
    @SerialName("game_versions") val gameVersions: List<String> = emptyList(),
    val loaders: List<String> = emptyList(),
    val dependencies: List<ModDependency> = emptyList(),
    val files: List<ModFile> = emptyList(),
)

@Serializable
data class ModDependency(
    @SerialName("version_id") val versionId: String? = null,
    @SerialName("project_id") val projectId: String? = null,
    @SerialName("dependency_type") val type: String = "required",
)

@Serializable data class ModFile(val hashes: Hashes = Hashes(), val url: String, val filename: String, val primary: Boolean = false, val size: Long = 0)
@Serializable data class Hashes(val sha1: String? = null, val sha512: String? = null)

@Serializable data class ModProject(val id: String, val slug: String = "", val title: String, val description: String = "", @SerialName("icon_url") val iconUrl: String? = null)

@Serializable data class UpdateRequest(val hashes: List<String>, val algorithm: String, val loaders: List<String>, @SerialName("game_versions") val gameVersions: List<String>)
