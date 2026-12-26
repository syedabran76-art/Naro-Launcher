package com.narostudios.engine.configuration

import com.narostudios.engine.rendering.RendererBackend
import kotlinx.serialization.Serializable

/**
 * Configuration passed to NARO ENGINE at initialization and per-launch.
 */
@Serializable
data class EngineConfig(
    val microsoftClientId: String = "",
    val defaultRenderer: RendererBackend = RendererBackend.MOBILEGLUES,
    val resolutionScale: Float = 0.75f,
    val touchSensitivity: Float = 1.0f,
    val controlsOpacity: Float = 0.75f,
    val controlsScale: Float = 1.0f,
    val showPerformanceHud: Boolean = false,
    val maxConcurrentDownloads: Int = 8,
    val userAgent: String = "NARO-ENGINE/1.0 (NARO STUDIOS)",
) {
    init {
        require(resolutionScale in 0.25f..1.0f) { "resolutionScale must be between 0.25 and 1.0" }
        require(touchSensitivity in 0.2f..3.0f) { "touchSensitivity must be between 0.2 and 3.0" }
        require(controlsOpacity in 0.1f..1.0f) { "controlsOpacity must be between 0.1 and 1.0" }
        require(controlsScale in 0.5f..2.0f) { "controlsScale must be between 0.5 and 2.0" }
    }
}

@Serializable
data class GameLaunchConfig(
    val instanceId: String,
    val versionId: String,
    val ramMb: Int = 2048,
    val extraJvmArgs: List<String> = emptyList(),
    val renderer: RendererBackend = RendererBackend.MOBILEGLUES,
    val selectedRendererId: String = renderer.id,
    val resolutionScale: Float = 0.75f,
    val customWidth: Int? = null,
    val customHeight: Int? = null,
    val javaOverride: Int? = null,
)
