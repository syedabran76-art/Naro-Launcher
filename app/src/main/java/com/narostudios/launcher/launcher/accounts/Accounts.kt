package com.narostudios.launcher.launcher.accounts

import com.narostudios.launcher.core.BlockReason
import com.narostudios.launcher.core.NaroException
import com.narostudios.launcher.data.db.AccountDao
import com.narostudios.launcher.data.db.AccountEntity
import com.narostudios.launcher.data.security.SecureStore
import com.narostudios.launcher.data.settings.SettingsStore
import kotlinx.coroutines.flow.first

/** What the game process receives. `userType` is "msa" or "legacy". */
data class GameSession(val name: String, val uuid: String, val accessToken: String, val userType: String)

class AccountRepository(
    private val dao: AccountDao,
    private val secure: SecureStore,
    private val settings: SettingsStore,
    private val auth: MicrosoftAuth,
) {
    val accounts = dao.observeAll()
    val microsoftConfigured get() = auth.isConfigured

    suspend fun createOffline(name: String): AccountEntity {
        val trimmed = name.trim()
        require(OfflineIdentity.isValidName(trimmed)) { "Use 3-16 letters, numbers or underscores" }
        val account = AccountEntity(OfflineIdentity.uuidFor(trimmed), trimmed, "offline")
        dao.upsert(account)
        settings.selectAccount(account.uuid)
        return account
    }

    /**
     * Offline UUIDs are derived from the name, so renaming creates a new identity: the old profile row is replaced.
     * Singleplayer worlds stay, but per-player data keyed by the old UUID (inventory in existing worlds) does not follow.
     */
    suspend fun renameOffline(uuid: String, newName: String): AccountEntity {
        val old = dao.get(uuid) ?: throw IllegalArgumentException("Profile no longer exists")
        require(old.type == "offline") { "Only offline profiles can be renamed" }
        val trimmed = newName.trim()
        require(OfflineIdentity.isValidName(trimmed)) { "Use 3-16 letters, numbers or underscores" }
        val newUuid = OfflineIdentity.uuidFor(trimmed)
        if (newUuid == uuid) return old
        require(dao.get(newUuid) == null) { "A profile named '$trimmed' already exists" }
        val renamed = old.copy(uuid = newUuid, name = trimmed)
        dao.upsert(renamed)
        dao.delete(uuid)
        java.io.File(old.skinPath ?: "").takeIf { old.skinPath != null && it.isFile }?.let { f ->
            val moved = java.io.File(f.parentFile, "$newUuid.png"); if (f.renameTo(moved)) dao.upsert(renamed.copy(skinPath = moved.absolutePath))
        }
        if (settings.settings.first().selectedAccountUuid == uuid) settings.selectAccount(newUuid)
        return dao.get(newUuid) ?: renamed
    }

    suspend fun beginMicrosoft(): DeviceCode = auth.requestDeviceCode()

    suspend fun completeMicrosoft(code: DeviceCode): AccountEntity {
        val tokens = auth.pollForTokens(code)
        val session = auth.minecraftSession(tokens)
        persistTokens(session, tokens)
        val account = AccountEntity(session.uuid, session.name, "microsoft")
        dao.upsert(account)
        settings.selectAccount(account.uuid)
        return account
    }

    suspend fun remove(uuid: String) {
        dao.delete(uuid)
        secure.remove("ms_refresh:$uuid"); secure.remove("ms_mc:$uuid"); secure.remove("ms_exp:$uuid")
    }

    suspend fun select(uuid: String) = settings.selectAccount(uuid)

    /** Produces a valid session, silently refreshing Microsoft tokens when they are near expiry. */
    suspend fun sessionFor(account: AccountEntity): GameSession {
        if (account.type == "offline") return GameSession(account.name, account.uuid, "0", "legacy")
        val exp = secure.get("ms_exp:${account.uuid}")?.toLongOrNull() ?: 0L
        val token = secure.get("ms_mc:${account.uuid}")
        if (token != null && exp - System.currentTimeMillis() > 5 * 60_000) {
            return GameSession(account.name, account.uuid, token, "msa")
        }
        val refresh = secure.get("ms_refresh:${account.uuid}")
            ?: throw NaroException.Blocked(BlockReason.NOT_SIGNED_IN, "Sign in to ${account.name} again")
        val tokens = auth.refresh(refresh)
        val session = auth.minecraftSession(tokens)
        persistTokens(session, tokens)
        return GameSession(account.name, session.uuid, session.accessToken, "msa")
    }

    /** Bearer token for Minecraft Services calls (skin/cape upload). Null for offline accounts. */
    suspend fun bearerFor(account: AccountEntity): String? =
        if (account.type == "microsoft") sessionFor(account).accessToken else null

    private fun persistTokens(session: MinecraftSession, tokens: MsTokens) {
        secure.put("ms_refresh:${session.uuid}", tokens.refreshToken)
        secure.put("ms_mc:${session.uuid}", session.accessToken)
        secure.put("ms_exp:${session.uuid}", session.expiresAtMs.toString())
    }
}
