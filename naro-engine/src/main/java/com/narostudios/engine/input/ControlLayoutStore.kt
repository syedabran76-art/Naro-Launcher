package com.narostudios.engine.input

import com.narostudios.engine.storage.EnginePaths
import com.narostudios.engine.versions.EngineJson

/**
 * Persists customizable touch control profiles in JSON under `controls/`.
 */
class ControlLayoutStore(private val paths: EnginePaths) {
    fun load(profileName: String = "default"): ControlLayoutProfile {
        val file = paths.controlProfileFile(profileName)
        if (!file.isFile) return ControlLayoutProfile(name = profileName)
        return try {
            EngineJson.decodeFromString(ControlLayoutProfile.serializer(), file.readText())
        } catch (_: Exception) {
            ControlLayoutProfile(name = profileName)
        }
    }

    fun save(profile: ControlLayoutProfile) {
        val file = paths.controlProfileFile(profile.name)
        file.parentFile?.mkdirs()
        file.writeText(EngineJson.encodeToString(ControlLayoutProfile.serializer(), profile))
    }

    fun listProfiles(): List<String> {
        val files = paths.controlsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?.map { it.name.removeSuffix(".json") }
            ?.sorted()
            .orEmpty()
        return if ("default" in files) files else listOf("default") + files
    }

    fun delete(profileName: String): Boolean {
        if (profileName == "default") return false
        val file = paths.controlProfileFile(profileName)
        return file.isFile && file.delete()
    }

    fun duplicate(fromName: String, toName: String): ControlLayoutProfile {
        val safeName = toName.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "custom" }
        val copied = load(fromName).copy(name = safeName)
        save(copied)
        return copied
    }
}
