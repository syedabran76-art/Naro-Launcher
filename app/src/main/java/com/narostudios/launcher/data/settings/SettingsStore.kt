package com.narostudios.launcher.data.settings

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.narostudios.engine.rendering.RendererBackend
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("naro_settings")

data class AppSettings(
    val selectedAccountUuid: String? = null,
    val selectedInstanceId: String? = null,
    val wifiOnlyDownloads: Boolean = true,
    val reduceMotion: Boolean = false,
    val showPerformanceHud: Boolean = false,
    val globalRamMb: Int = 0,
    val renderer: RendererBackend = RendererBackend.MOBILEGLUES,
    val selectedRendererId: String = renderer.id,
    val resolutionScale: Float = 0.75f,
    val touchSensitivity: Float = 1.0f,
    val controlsOpacity: Float = 0.75f,
    val controlsScale: Float = 1.0f,
    val showHotbar: Boolean = true,
    val selectedControlLayout: String = "default",
    val javaOverrides: Map<String, Int> = emptyMap(),
) {
    fun javaOverrideFor(instanceId: String): Int? = javaOverrides[instanceId]?.takeIf { it > 0 }
}

class SettingsStore(private val context: Context) {
    private object K {
        val account = stringPreferencesKey("account")
        val instance = stringPreferencesKey("instance")
        val wifiOnly = booleanPreferencesKey("wifi_only")
        val reduceMotion = booleanPreferencesKey("reduce_motion")
        val hud = booleanPreferencesKey("hud")
        val ram = intPreferencesKey("ram")
        val renderer = stringPreferencesKey("renderer")
        val resScale = floatPreferencesKey("resolution_scale")
        val touchSens = floatPreferencesKey("touch_sensitivity")
        val ctrlOpacity = floatPreferencesKey("controls_opacity")
        val ctrlScale = floatPreferencesKey("controls_scale")
        val showHotbar = booleanPreferencesKey("show_hotbar")
        val controlLayout = stringPreferencesKey("control_layout")
        const val JAVA_OVERRIDE_PREFIX = "java_override:"
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        val rawRenderer = p[K.renderer]
        val r = RendererBackend.fromId(rawRenderer)
        val overrides = buildMap {
            p.asMap().forEach { (key, value) ->
                if (key.name.startsWith(K.JAVA_OVERRIDE_PREFIX) && value is Int && value > 0) {
                    put(key.name.removePrefix(K.JAVA_OVERRIDE_PREFIX), value)
                }
            }
        }
        AppSettings(
            selectedAccountUuid = p[K.account],
            selectedInstanceId = p[K.instance],
            wifiOnlyDownloads = p[K.wifiOnly] ?: true,
            reduceMotion = p[K.reduceMotion] ?: false,
            showPerformanceHud = p[K.hud] ?: false,
            globalRamMb = p[K.ram] ?: 0,
            renderer = r,
            selectedRendererId = rawRenderer ?: r.id,
            resolutionScale = (p[K.resScale] ?: 0.75f).coerceIn(0.25f, 1.0f),
            touchSensitivity = (p[K.touchSens] ?: 1.0f).coerceIn(0.2f, 3.0f),
            controlsOpacity = (p[K.ctrlOpacity] ?: 0.75f).coerceIn(0.1f, 1.0f),
            controlsScale = (p[K.ctrlScale] ?: 1.0f).coerceIn(0.5f, 2.0f),
            showHotbar = p[K.showHotbar] ?: true,
            selectedControlLayout = p[K.controlLayout] ?: "default",
            javaOverrides = overrides,
        )
    }

    private suspend fun edit(block: (MutablePreferences) -> Unit) {
        context.dataStore.edit { block(it) }
    }

    suspend fun selectAccount(uuid: String?) = edit { if (uuid == null) it.remove(K.account) else it[K.account] = uuid }
    suspend fun selectInstance(id: String?) = edit { if (id == null) it.remove(K.instance) else it[K.instance] = id }
    suspend fun setWifiOnly(v: Boolean) = edit { it[K.wifiOnly] = v }
    suspend fun setReduceMotion(v: Boolean) = edit { it[K.reduceMotion] = v }
    suspend fun setHud(v: Boolean) = edit { it[K.hud] = v }
    suspend fun setGlobalRam(mb: Int) = edit { it[K.ram] = mb }
    suspend fun setRenderer(r: RendererBackend) = edit { it[K.renderer] = r.id }
    suspend fun setRendererId(id: String) = edit { it[K.renderer] = id }
    suspend fun setResolutionScale(v: Float) = edit { it[K.resScale] = v.coerceIn(0.25f, 1.0f) }
    suspend fun setTouchSensitivity(v: Float) = edit { it[K.touchSens] = v.coerceIn(0.2f, 3.0f) }
    suspend fun setControlsOpacity(v: Float) = edit { it[K.ctrlOpacity] = v.coerceIn(0.1f, 1.0f) }
    suspend fun setControlsScale(v: Float) = edit { it[K.ctrlScale] = v.coerceIn(0.5f, 2.0f) }
    suspend fun setShowHotbar(v: Boolean) = edit { it[K.showHotbar] = v }
    suspend fun setControlLayout(name: String) = edit { it[K.controlLayout] = name.ifBlank { "default" } }
    suspend fun setInstanceJavaOverride(instanceId: String, major: Int?) = edit {
        val k = intPreferencesKey(K.JAVA_OVERRIDE_PREFIX + instanceId)
        if (major == null || major <= 0) it.remove(k) else it[k] = major
    }
}
