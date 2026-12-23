package com.narostudios.engine.profiles

import com.narostudios.engine.authentication.MicrosoftAuthService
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

    /**
     * Exact Minecraft vanilla offline-mode UUIDv3 derivation (`OfflinePlayer:<username>`).
     */
    fun forUsername(username: String): String =
        UUID.nameUUIDFromBytes("OfflinePlayer:$username".toByteArray(Charsets.UTF_8))
            .toString()
            .replace("-", "")
}

/**
 * Storage abstraction so NARO ENGINE and the host Android app share a single profile database
 * (e.g. Room in the app, or JSON standalone).
 */
interface ProfileStore {
    suspend fun list(): List<PlayerProfile>
    suspend fun get(uuid: String): PlayerProfile?
    suspend fun upsert(profile: PlayerProfile)
    suspend fun delete(uuid: String)
    suspend fun getSelectedUuid(): String?
    suspend fun setSelectedUuid(uuid: String?)
}

class JsonProfileStore(private val paths: EnginePaths) : ProfileStore {
    private val storeFile: File get() = File(paths.accountsDir, "profiles.json")
    private val selectedFile: File get() = File(paths.accountsDir, "selected_profile.txt")

    override suspend fun list(): List<PlayerProfile> {
        if (!storeFile.isFile) return emptyList()
        return try {
            EngineJson.decodeFromString(ListSerializer(PlayerProfile.serializer()), storeFile.readText())
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun get(uuid: String): PlayerProfile? = list().firstOrNull { it.uuid == uuid }

    override suspend fun upsert(profile: PlayerProfile) {
        val updated = list().filterNot { it.uuid == profile.uuid } + profile
        storeFile.parentFile?.mkdirs()
        storeFile.writeText(EngineJson.encodeToString(ListSerializer(PlayerProfile.serializer()), updated))
    }

    override suspend fun delete(uuid: String) {
        val updated = list().filterNot { it.uuid == uuid }
        storeFile.parentFile?.mkdirs()
        storeFile.writeText(EngineJson.encodeToString(ListSerializer(PlayerProfile.serializer()), updated))
        if (getSelectedUuid() == uuid) setSelectedUuid(null)
    }

    override suspend fun getSelectedUuid(): String? =
        if (selectedFile.isFile) selectedFile.readText().trim().ifEmpty { null } else null

    override suspend fun setSelectedUuid(uuid: String?) {
        selectedFile.parentFile?.mkdirs()
        if (uuid == null) selectedFile.delete() else selectedFile.writeText(uuid)
    }
}

/**
 * Unified profile and session manager for both Offline and Microsoft accounts.
 */
class ProfileManager(
    private val store: ProfileStore,
    private val auth: MicrosoftAuthService? = null,
) {
    suspend fun list(): List<PlayerProfile> = store.list()

    suspend fun get(uuid: String): PlayerProfile? = store.get(uuid)

    suspend fun selected(): PlayerProfile? {
        val id = store.getSelectedUuid()
        val all = store.list()
        return (id?.let { u -> all.firstOrNull { it.uuid == u } }) ?: all.firstOrNull()
    }

    suspend fun select(uuid: String?) = store.setSelectedUuid(uuid)

    suspend fun createOffline(username: String): PlayerProfile {
        val trimmed = username.trim()
        require(OfflineUuid.isValidUsername(trimmed)) {
            "Offline username must be 3-16 characters (letters, numbers, underscore)."
        }
        val profile = PlayerProfile(
            uuid = OfflineUuid.forUsername(trimmed),
            username = trimmed,
            kind = AccountKind.OFFLINE,
        )
        store.upsert(profile)
        store.setSelectedUuid(profile.uuid)
        return profile
    }

    suspend fun renameOffline(uuid: String, newUsername: String): PlayerProfile {
        val existing = store.get(uuid) ?: throw IllegalArgumentException("Profile does not exist")
        require(existing.kind == AccountKind.OFFLINE) { "Only offline profiles can be renamed" }
        val trimmed = newUsername.trim()
        require(OfflineUuid.isValidUsername(trimmed)) {
            "Offline username must be 3-16 characters (letters, numbers, underscore)."
        }
        val newUuid = OfflineUuid.forUsername(trimmed)
        if (newUuid == uuid) return existing
        require(store.get(newUuid) == null) { "A profile named '$trimmed' already exists" }

        val movedSkin = existing.skinPath?.let { path ->
            val oldFile = File(path)
            if (oldFile.isFile) {
                val dest = File(oldFile.parentFile, "$newUuid.png")
                if (oldFile.renameTo(dest)) dest.absolutePath else path
            } else path
        }
        val renamed = existing.copy(uuid = newUuid, username = trimmed, skinPath = movedSkin)
        store.upsert(renamed)
        store.delete(uuid)
        if (store.getSelectedUuid() == uuid) store.setSelectedUuid(newUuid)
        return renamed
    }

    suspend fun upsertMicrosoft(uuid: String, username: String): PlayerProfile {
        val existing = store.get(uuid)
        val profile = PlayerProfile(
            uuid = uuid,
            username = username,
            kind = AccountKind.MICROSOFT,
            skinPath = existing?.skinPath,
            skinModel = existing?.skinModel ?: "classic",
            localCapePath = existing?.localCapePath,
        )
        store.upsert(profile)
        store.setSelectedUuid(profile.uuid)
        return profile
    }

    suspend fun remove(uuid: String) {
        val profile = store.get(uuid)
        if (profile?.kind == AccountKind.MICROSOFT) {
            auth?.logout(uuid)
        }
        store.delete(uuid)
        if (store.getSelectedUuid() == uuid) {
            store.setSelectedUuid(null)
        }
    }

    suspend fun sessionFor(profile: PlayerProfile): GameAuthSession = when (profile.kind) {
        AccountKind.OFFLINE -> GameAuthSession(
            name = profile.username,
            uuid = profile.uuid,
            accessToken = "0",
            userType = "legacy",
        )
        AccountKind.MICROSOFT -> {
            val svc = auth ?: error("MicrosoftAuthService is not configured")
            val token = svc.getValidAccessToken(profile.uuid)
            GameAuthSession(
                name = profile.username,
                uuid = profile.uuid,
                accessToken = token,
                userType = "msa",
            )
        }
    }
}
