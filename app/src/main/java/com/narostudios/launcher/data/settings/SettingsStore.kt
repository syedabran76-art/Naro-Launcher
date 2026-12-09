package com.narostudios.launcher.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("naro_settings")

/** Download concurrency preset. Values map to parallel HTTP workers in VersionInstaller / InstallWorker. */
enum class DownloadConcurrency(val workers: Int, val label: String) {
    LOW(2, "Low"),
    BALANCED(4, "Balanced"),
    HIGH(8, "High"),
    MAXIMUM(12, "Maximum"),
    AUTO(0, "Automatic"),
}

enum class ThemeMode(val id: String, val label: String) {
    SYSTEM("system", "System"),
    DARK("dark", "Dark"),
    LIGHT("light", "Light"),
}

enum class UiDensity(val id: String, val label: String, val scale: Float) {
    COMPACT("compact", "Compact", 0.9f),
    DEFAULT("default", "Default", 1.0f),
    COMFORTABLE("comfortable", "Comfortable", 1.1f),
}

data class AppSettings(
    val selectedAccountUuid: String? = null,
    val selectedInstanceId: String? = null,
    val wifiOnlyDownloads: Boolean = true,
    val reduceMotion: Boolean = false,
    val showPerformanceHud: Boolean = false,
    val globalRamMb: Int = 0,           // 0 = automatic
    // 2.0 settings
    val themeMode: ThemeMode = ThemeMode.DARK,
    val uiDensity: UiDensity = UiDensity.DEFAULT,
    val downloadConcurrency: DownloadConcurrency = DownloadConcurrency.BALANCED,
    val notificationsEnabled: Boolean = true,
    val confirmDeleteInstall: Boolean = true,
    val autoSelectRuntime: Boolean = true,
    val preferredJavaMajor: Int = 0,    // 0 = automatic from version metadata
    val downloadRetries: Int = 3,
    val gameResolutionWidth: Int = 0,   // 0 = engine default
    val gameResolutionHeight: Int = 0,
    val extraJvmArgs: String = "",
    val externalGameDirUri: String? = null,
    val notificationPermissionAsked: Boolean = false,
)

class SettingsStore(private val context: Context) {
    private object K {
        val account = stringPreferencesKey("account")
        val instance = stringPreferencesKey("instance")
        val wifiOnly = booleanPreferencesKey("wifi_only")
        val reduceMotion = booleanPreferencesKey("reduce_motion")
        val hud = booleanPreferencesKey("hud")
        val ram = intPreferencesKey("ram")
        val theme = stringPreferencesKey("theme")
        val density = stringPreferencesKey("density")
        val concurrency = stringPreferencesKey("concurrency")
        val notifications = booleanPreferencesKey("notifications")
        val confirmDelete = booleanPreferencesKey("confirm_delete")
        val autoRuntime = booleanPreferencesKey("auto_runtime")
        val javaMajor = intPreferencesKey("java_major")
        val retries = intPreferencesKey("retries")
        val resW = intPreferencesKey("res_w")
        val resH = intPreferencesKey("res_h")
        val jvmArgs = stringPreferencesKey("jvm_args")
        val externalDir = stringPreferencesKey("external_dir")
        val notifAsked = booleanPreferencesKey("notif_asked")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            selectedAccountUuid = p[K.account],
            selectedInstanceId = p[K.instance],
            wifiOnlyDownloads = p[K.wifiOnly] ?: true,
            reduceMotion = p[K.reduceMotion] ?: false,
            showPerformanceHud = p[K.hud] ?: false,
            globalRamMb = p[K.ram] ?: 0,
            themeMode = ThemeMode.entries.find { it.id == p[K.theme] } ?: ThemeMode.DARK,
            uiDensity = UiDensity.entries.find { it.id == p[K.density] } ?: UiDensity.DEFAULT,
            downloadConcurrency = DownloadConcurrency.entries.find { it.name == p[K.concurrency] } ?: DownloadConcurrency.BALANCED,
            notificationsEnabled = p[K.notifications] ?: true,
            confirmDeleteInstall = p[K.confirmDelete] ?: true,
            autoSelectRuntime = p[K.autoRuntime] ?: true,
            preferredJavaMajor = p[K.javaMajor] ?: 0,
            downloadRetries = (p[K.retries] ?: 3).coerceIn(1, 8),
            gameResolutionWidth = p[K.resW] ?: 0,
            gameResolutionHeight = p[K.resH] ?: 0,
            extraJvmArgs = p[K.jvmArgs] ?: "",
            externalGameDirUri = p[K.externalDir],
            notificationPermissionAsked = p[K.notifAsked] ?: false,
        )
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
    suspend fun setThemeMode(m: ThemeMode) = edit { it[K.theme] = m.id }
    suspend fun setUiDensity(d: UiDensity) = edit { it[K.density] = d.id }
    suspend fun setDownloadConcurrency(c: DownloadConcurrency) = edit { it[K.concurrency] = c.name }
    suspend fun setNotificationsEnabled(v: Boolean) = edit { it[K.notifications] = v }
    suspend fun setConfirmDeleteInstall(v: Boolean) = edit { it[K.confirmDelete] = v }
    suspend fun setAutoSelectRuntime(v: Boolean) = edit { it[K.autoRuntime] = v }
    suspend fun setPreferredJavaMajor(v: Int) = edit { it[K.javaMajor] = v }
    suspend fun setDownloadRetries(v: Int) = edit { it[K.retries] = v.coerceIn(1, 8) }
    suspend fun setGameResolution(w: Int, h: Int) = edit { it[K.resW] = w; it[K.resH] = h }
    suspend fun setExtraJvmArgs(v: String) = edit { it[K.jvmArgs] = v.take(512) }
    suspend fun setExternalGameDirUri(uri: String?) = edit {
        if (uri == null) it.remove(K.externalDir) else it[K.externalDir] = uri
    }
    suspend fun setNotificationPermissionAsked(v: Boolean) = edit { it[K.notifAsked] = v }

    /** Effective worker count for the installer. AUTO uses a conservative default. */
    /** Worker count for fixed modes; returns 0 for AUTO (BatchDownloader adapts). */
    fun effectiveWorkers(settings: AppSettings): Int = when (settings.downloadConcurrency) {
        DownloadConcurrency.AUTO -> 0
        DownloadConcurrency.MAXIMUM -> 12
        else -> settings.downloadConcurrency.workers.coerceIn(1, 16)
    }

    fun concurrencyMode(settings: AppSettings): String = settings.downloadConcurrency.name
}
