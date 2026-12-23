package com.narostudios.engine.profiles

import com.narostudios.engine.storage.EnginePaths
import com.narostudios.engine.versions.EngineJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.util.UUID

@Serializable
enum class AccountKind { OFFLINE, MICROSOFT }

@Serializable
data class PlayerProfile(
    val uuid: String,
    val username: String,
    val kind: AccountKind,
    val skinPath: String? = null,
    val skinModel: String = "classic",
    /** Local cape path for offline preview/local use only; never claimed as an official Mojang cape. */
    val localCapePath: String? = null,
)

data class GameAuthSession(
    val name: String,
    val uuid: String,
    val accessToken: String,
    val userType: String,
)

object OfflineUuid {
    private val NAME_REGEX = Regex("^[a-zA-Z0-9_]{3,16}$")

    fun isValidUsername(name: String): Boolean = NAME_REGEX.matches(name)

    fun forUsername(username: String): String =
        UUID.nameUUIDFromBytes("OfflinePlayer:$username".toByteArray(Charsets.UTF_8))
            .toString()
            .replace("-", "")
}

/**
 * Manages local offline profiles and Microsoft profile metadata in `accounts/profiles.json`.
 */
class ProfileManager(private val paths: EnginePaths) {
    private val storeFile: File get() = File(paths.accountsDir, "profiles.json")

    fun list(): List<PlayerProfile> {
        if (!storeFile.isFile) return emptyList()
        return try {
            EngineJson.decodeFromString(ListSerializer(PlayerProfile.serializer()), storeFile.readText())
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun createOffline(username: String): PlayerProfile {
        val trimmed = username.trim()
        require(OfflineUuid.isValidUsername(trimmed)) {
            "Offline username must be 3-16 characters (letters, numbers, underscore)."
        }
        val profile = PlayerProfile(
            uuid = OfflineUuid.forUsername(trimmed),
            username = trimmed,
            kind = AccountKind.OFFLINE,
        )
        upsert(profile)
        return profile
    }

    fun upsert(profile: PlayerProfile) {
        val updated = list().filterNot { it.uuid == profile.uuid } + profile
        saveAll(updated)
    }

    fun remove(uuid: String) {
        saveAll(list().filterNot { it.uuid == uuid })
    }

    fun toOfflineSession(profile: PlayerProfile): GameAuthSession {
        require(profile.kind == AccountKind.OFFLINE) { "Not an offline profile" }
        return GameAuthSession(
            name = profile.username,
            uuid = profile.uuid,
            accessToken = "0",
            userType = "legacy",
        )
    }

    private fun saveAll(profiles: List<PlayerProfile>) {
        storeFile.parentFile?.mkdirs()
        storeFile.writeText(EngineJson.encodeToString(ListSerializer(PlayerProfile.serializer()), profiles))
    }
}
