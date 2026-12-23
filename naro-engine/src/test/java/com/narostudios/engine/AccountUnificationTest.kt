package com.narostudios.engine

import com.narostudios.engine.authentication.MicrosoftAuthService
import com.narostudios.engine.authentication.TokenStorage
import com.narostudios.engine.core.EngineBlockReason
import com.narostudios.engine.core.EngineException
import com.narostudios.engine.profiles.AccountKind
import com.narostudios.engine.profiles.JsonProfileStore
import com.narostudios.engine.profiles.OfflineUuid
import com.narostudios.engine.profiles.ProfileManager
import com.narostudios.engine.storage.EnginePaths
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AccountUnificationTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private class InMemoryTokenStorage : TokenStorage {
        val map = LinkedHashMap<String, String>()
        override fun put(key: String, value: String) { map[key] = value }
        override fun get(key: String): String? = map[key]
        override fun remove(key: String) { map.remove(key) }
    }

    @Test
    fun offlineAccountCreationUuidAndLegacySession() = runTest {
        val paths = EnginePaths(tmp.root, tmp.newFolder("cache"))
        val store = JsonProfileStore(paths)
        val mgr = ProfileManager(store, null)

        val p = mgr.createOffline("Notch")
        assertEquals(AccountKind.OFFLINE, p.kind)
        assertEquals("b50ad385829d3141a2167e7d7539ba7f", p.uuid)

        val session = mgr.sessionFor(p)
        assertEquals("Notch", session.name)
        assertEquals("b50ad385829d3141a2167e7d7539ba7f", session.uuid)
        assertEquals("0", session.accessToken)
        assertEquals("legacy", session.userType)
    }

    @Test
    fun offlineUsernameValidationRejectsInvalidNames() = runTest {
        val paths = EnginePaths(tmp.root, tmp.newFolder("cache"))
        val mgr = ProfileManager(JsonProfileStore(paths), null)

        val bad = listOf("ab", "way_too_long_username_123", "bad name", "bad!name")
        for (name in bad) {
            var threw = false
            try { mgr.createOffline(name) } catch (_: IllegalArgumentException) { threw = true }
            assertTrue("Expected rejection for '$name'", threw)
        }
    }

    @Test
    fun profilePersistenceRestorationSelectionAndSwitching() = runTest {
        val paths = EnginePaths(tmp.root, tmp.newFolder("cache"))
        val tokens = InMemoryTokenStorage()
        val auth = MicrosoftAuthService(OkHttpClient(), "test-client-id", tokens)

        // Create both offline and Microsoft profiles in one unified store
        val mgr1 = ProfileManager(JsonProfileStore(paths), auth)
        val off = mgr1.createOffline("Alex_99")
        val ms = mgr1.upsertMicrosoft("0123456789abcdef0123456789abcdef", "MsPlayer")
        tokens.put("ms_mc:${ms.uuid}", "mc-jwt-token")
        tokens.put("ms_exp:${ms.uuid}", (System.currentTimeMillis() + 3600_000L).toString())

        // Restore from disk in a fresh ProfileManager instance
        val mgr2 = ProfileManager(JsonProfileStore(paths), auth)
        assertEquals(2, mgr2.list().size)
        assertEquals(ms.uuid, mgr2.selected()?.uuid)

        // Switch to offline and verify session isolation
        mgr2.select(off.uuid)
        val selectedOff = mgr2.selected()!!
        assertEquals(AccountKind.OFFLINE, selectedOff.kind)
        val offSession = mgr2.sessionFor(selectedOff)
        assertEquals("0", offSession.accessToken)
        assertEquals("legacy", offSession.userType)

        // Switch to Microsoft and verify MSA session
        mgr2.select(ms.uuid)
        val selectedMs = mgr2.selected()!!
        assertEquals(AccountKind.MICROSOFT, selectedMs.kind)
        val msSession = mgr2.sessionFor(selectedMs)
        assertEquals("mc-jwt-token", msSession.accessToken)
        assertEquals("msa", msSession.userType)
    }

    @Test
    fun renameOfflinePreservesSkinAndUpdatesSelection() = runTest {
        val paths = EnginePaths(tmp.root, tmp.newFolder("cache"))
        val store = JsonProfileStore(paths)
        val mgr = ProfileManager(store, null)

        val orig = mgr.createOffline("PlayerOne")
        val skinFile = File(paths.skinsDir, "${orig.uuid}.png").apply {
            parentFile?.mkdirs()
            writeText("png-data")
        }
        store.upsert(orig.copy(skinPath = skinFile.absolutePath, localCapePath = "/capes/local.png"))

        val renamed = mgr.renameOffline(orig.uuid, "PlayerTwo")
        assertEquals(OfflineUuid.forUsername("PlayerTwo"), renamed.uuid)
        assertEquals("PlayerTwo", renamed.username)
        assertEquals(renamed.uuid, mgr.selected()?.uuid)
        assertTrue(File(renamed.skinPath!!).isFile)
        assertNull(mgr.get(orig.uuid))
    }

    @Test
    fun removeMicrosoftClearsTokensWithoutDeletingGameData() = runTest {
        val paths = EnginePaths(tmp.root, tmp.newFolder("cache"))
        val worldFile = File(paths.instanceDir("inst-1"), "saves/world/level.dat").apply {
            parentFile?.mkdirs()
            writeText("world-data")
        }
        val tokens = InMemoryTokenStorage()
        val auth = MicrosoftAuthService(OkHttpClient(), "test-client-id", tokens)
        val mgr = ProfileManager(JsonProfileStore(paths), auth)

        val ms = mgr.upsertMicrosoft("abcdef0123456789abcdef0123456789", "MsUser")
        tokens.put("ms_refresh:${ms.uuid}", "refresh-tok")
        tokens.put("ms_mc:${ms.uuid}", "mc-tok")
        tokens.put("ms_exp:${ms.uuid}", "9999999999999")

        mgr.remove(ms.uuid)
        assertNull(mgr.get(ms.uuid))
        assertNull(tokens.get("ms_refresh:${ms.uuid}"))
        assertNull(tokens.get("ms_mc:${ms.uuid}"))
        assertTrue(worldFile.isFile)
    }

    @Test
    fun microsoftSessionWithoutTokensBlocksWithNotSignedIn() = runTest {
        val paths = EnginePaths(tmp.root, tmp.newFolder("cache"))
        val tokens = InMemoryTokenStorage()
        val auth = MicrosoftAuthService(OkHttpClient(), "test-client-id", tokens)
        val mgr = ProfileManager(JsonProfileStore(paths), auth)

        val ms = mgr.upsertMicrosoft("abcdef0123456789abcdef0123456789", "ExpiredUser")
        var blocked: EngineBlockReason? = null
        try {
            mgr.sessionFor(ms)
        } catch (e: EngineException.Blocked) {
            blocked = e.reason
        }
        assertEquals(EngineBlockReason.NOT_SIGNED_IN, blocked)
    }

    @Test
    fun upsertMicrosoftPreservesExistingSkinAndCapeMetadata() = runTest {
        val paths = EnginePaths(tmp.root, tmp.newFolder("cache"))
        val store = JsonProfileStore(paths)
        val mgr = ProfileManager(store, null)
        val uuid = "abcdef0123456789abcdef0123456789"
        store.upsert(
            com.narostudios.engine.profiles.PlayerProfile(
                uuid = uuid,
                username = "OldName",
                kind = AccountKind.MICROSOFT,
                skinPath = "/skins/$uuid.png",
                skinModel = "slim",
                localCapePath = "/capes/c1.png",
            ),
        )
        val updated = mgr.upsertMicrosoft(uuid, "NewName")
        assertEquals("NewName", updated.username)
        assertEquals("/skins/$uuid.png", updated.skinPath)
        assertEquals("slim", updated.skinModel)
        assertEquals("/capes/c1.png", updated.localCapePath)
    }
}
