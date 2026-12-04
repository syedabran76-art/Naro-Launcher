package com.narostudios.launcher.data.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("naro_settings")

data class AppSettings(
    val selectedAccountUuid: String? = null,
    val selectedInstanceId: String? = null,
    val wifiOnlyDownloads: Boolean = true,
    val reduceMotion: Boolean = false,
    val showPerformanceHud: Boolean = false,
    val globalRamMb: Int = 0,           // 0 = automatic
)

class SettingsStore(private val context: Context) {
    private object K {
        val account = stringPreferencesKey("account")
        val instance = stringPreferencesKey("instance")
        val wifiOnly = booleanPreferencesKey("wifi_only")
        val reduceMotion = booleanPreferencesKey("reduce_motion")
        val hud = booleanPreferencesKey("hud")
        val ram = intPreferencesKey("ram")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(p[K.account], p[K.instance], p[K.wifiOnly] ?: true, p[K.reduceMotion] ?: false, p[K.hud] ?: false, p[K.ram] ?: 0)
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit { block(it) }
    }

    suspend fun selectAccount(uuid: String?) = edit { if (uuid == null) it.remove(K.account) else it[K.account] = uuid }
    suspend fun selectInstance(id: String?) = edit { if (id == null) it.remove(K.instance) else it[K.instance] = id }
    suspend fun setWifiOnly(v: Boolean) = edit { it[K.wifiOnly] = v }
    suspend fun setReduceMotion(v: Boolean) = edit { it[K.reduceMotion] = v }
    suspend fun setHud(v: Boolean) = edit { it[K.hud] = v }
    suspend fun setGlobalRam(mb: Int) = edit { it[K.ram] = mb }
}
