package com.narostudios.launcher.launcher.accounts

import com.narostudios.engine.authentication.DeviceCodePrompt
import com.narostudios.engine.authentication.MicrosoftAuthService
import com.narostudios.engine.core.EngineBlockReason
import com.narostudios.engine.core.EngineException
import com.narostudios.engine.profiles.AccountKind
import com.narostudios.engine.profiles.PlayerProfile
import com.narostudios.engine.profiles.ProfileManager
import com.narostudios.engine.profiles.ProfileStore
import com.narostudios.launcher.core.BlockReason
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.data.db.AccountDao
import com.narostudios.launcher.data.db.AccountEntity
import com.narostudios.launcher.data.settings.SettingsStore
import kotlinx.coroutines.flow.first

/** What the game process receives. `userType` is "msa" or "legacy". */
data class GameSession(val name: String, val uuid: String, val accessToken: String, val userType: String)

/**
 * Room-backed [ProfileStore] so NARO ENGINE and the Android launcher UI share one profile database.
 */
class RoomProfileStore(
    private val dao: AccountDao,
    private val settings: SettingsStore,
) : ProfileStore {
    override suspend fun list(): List<PlayerProfile> =
        dao.observeAll().first().map { it.toProfile() }

    override suspend fun get(uuid: String): PlayerProfile? =
        dao.get(uuid)?.toProfile()

    override suspend fun upsert(profile: PlayerProfile) {
        val existing = dao.get(profile.uuid)
        dao.upsert(
            AccountEntity(
                uuid = profile.uuid,
                name = profile.username,
                type = if (profile.kind == AccountKind.MICROSOFT) "microsoft" else "offline",
                skinPath = profile.skinPath ?: existing?.skinPath,
                skinModel = profile.skinModel,
                createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            ),
        )
    }

    override suspend fun delete(uuid: String) = dao.delete(uuid)

    override suspend fun getSelectedUuid(): String? =
        settings.settings.first().selectedAccountUuid

    override suspend fun setSelectedUuid(uuid: String?) =
        settings.selectAccount(uuid)

    private fun AccountEntity.toProfile(): PlayerProfile = PlayerProfile(
        uuid = uuid,
        username = name,
        kind = if (type == "microsoft") AccountKind.MICROSOFT else AccountKind.OFFLINE,
        skinPath = skinPath,
        skinModel = skinModel,
    )
}

/**
 * Unified account repository backed by Room + NARO ENGINE's [ProfileManager] and [MicrosoftAuthService].
 */
class AccountRepository(
    private val dao: AccountDao,
    private val settings: SettingsStore,
    private val authService: MicrosoftAuthService,
    private val profileManager: ProfileManager,
) {
    val accounts = dao.observeAll()
    val microsoftConfigured get() = authService.isConfigured

    suspend fun createOffline(name: String): AccountEntity {
        val profile = profileManager.createOffline(name)
        return dao.get(profile.uuid) ?: AccountEntity(profile.uuid, profile.username, "offline")
    }

    suspend fun renameOffline(uuid: String, newName: String): AccountEntity {
        val renamed = profileManager.renameOffline(uuid, newName)
        return dao.get(renamed.uuid) ?: AccountEntity(renamed.uuid, renamed.username, "offline", renamed.skinPath, renamed.skinModel)
    }

    suspend fun beginMicrosoft(): DeviceCode = try {
        val p: DeviceCodePrompt = authService.requestDeviceCode()
        DeviceCode(p.deviceCode, p.userCode, p.verificationUri, p.expiresInSec, p.intervalSec)
    } catch (e: EngineException.Blocked) {
        throw e.toAppException()
    } catch (e: EngineException.Network) {
        throw NaroException.Network(e.message ?: "Microsoft sign-in failed", e)
    }

    suspend fun completeMicrosoft(code: DeviceCode): AccountEntity {
        return try {
            val prompt = DeviceCodePrompt(code.deviceCode, code.userCode, code.verificationUri, code.expiresInSec, code.intervalSec)
            val tokens = authService.pollForTokens(prompt)
            val mc = authService.authenticateMinecraft(tokens)
            val profile = profileManager.upsertMicrosoft(mc.uuid, mc.username)
            dao.get(profile.uuid) ?: AccountEntity(profile.uuid, profile.username, "microsoft")
        } catch (e: EngineException.Blocked) {
            throw e.toAppException()
        } catch (e: EngineException.Network) {
            throw NaroException.Network(e.message ?: "Microsoft sign-in failed", e)
        }
    }

    suspend fun remove(uuid: String) = profileManager.remove(uuid)

    suspend fun select(uuid: String) = settings.selectAccount(uuid)

    suspend fun sessionFor(account: AccountEntity): GameSession {
        val profile = PlayerProfile(
            uuid = account.uuid,
            username = account.name,
            kind = if (account.type == "microsoft") AccountKind.MICROSOFT else AccountKind.OFFLINE,
            skinPath = account.skinPath,
            skinModel = account.skinModel,
        )
        return try {
            val s = profileManager.sessionFor(profile)
            GameSession(s.name, s.uuid, s.accessToken, s.userType)
        } catch (e: EngineException.Blocked) {
            throw e.toAppException()
        } catch (e: EngineException.Network) {
            throw NaroException.Network(e.message ?: "Session refresh failed", e)
        }
    }

    suspend fun bearerFor(account: AccountEntity): String? =
        if (account.type == "microsoft") sessionFor(account).accessToken else null

    private fun EngineException.Blocked.toAppException(): NaroException.Blocked {
        val mapped = when (reason) {
            EngineBlockReason.NO_MS_CLIENT_ID -> BlockReason.NO_MS_CLIENT_ID
            EngineBlockReason.NOT_SIGNED_IN -> BlockReason.NOT_SIGNED_IN
            EngineBlockReason.NO_ACCOUNT -> BlockReason.NO_ACCOUNT
            else -> BlockReason.NO_ACCOUNT
        }
        return NaroException.Blocked(mapped, message ?: "Blocked")
    }
}
