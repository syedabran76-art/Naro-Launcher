package com.narostudios.engine.input

import kotlinx.serialization.Serializable

@Serializable
sealed interface ControlAction {
    @Serializable
    data class Key(val glfwKeycode: Int, val charCode: Int = 0) : ControlAction

    @Serializable
    data class ToggleKey(val glfwKeycode: Int) : ControlAction

    @Serializable
    data class MouseButton(val button: Int) : ControlAction

    @Serializable
    data class Scroll(val yDelta: Float) : ControlAction

    @Serializable
    data class MultiKey(val keycodes: List<Int>) : ControlAction

    @Serializable
    data object ToggleHud : ControlAction

    @Serializable
    data object ToggleVirtualMouse : ControlAction

    @Serializable
    data object OpenKeyboard : ControlAction
}

@Serializable
data class ControlButtonSpec(
    val id: String,
    val label: String,
    val action: ControlAction,
    /** Normalized center X (0.0..1.0) on screen */
    val normX: Float,
    /** Normalized center Y (0.0..1.0) on screen */
    val normY: Float,
    val widthDp: Float = 56f,
    val heightDp: Float = 56f,
    val bgColor: Int? = null,
    val strokeColor: Int? = null,
    val strokeWidthDp: Float = 1.4f,
    val cornerRadiusDp: Float = 10f,
    val opacity: Float = 1.0f,
    val displayInGame: Boolean = true,
    val displayInMenu: Boolean = true,
    val passThru: Boolean = false,
    val swipeable: Boolean = false,
)

@Serializable
data class ControlLayoutProfile(
    val name: String = "default",
    val sensitivity: Float = 1.0f,
    val opacity: Float = 0.75f,
    val scale: Float = 1.0f,
    val showHotbar: Boolean = true,
    val useVirtualJoystick: Boolean = false,
    val virtualMouseMode: Boolean = false,
    val joystickNormX: Float = 0.13f,
    val joystickNormY: Float = 0.72f,
    val joystickSizeDp: Float = 124f,
    val buttons: List<ControlButtonSpec> = defaultButtons(),
) {
    companion object {
        fun defaultButtons(): List<ControlButtonSpec> = listOf(
            // Top-left utility grid (Zalith Launcher style)
            ControlButtonSpec("esc", "ESC", ControlAction.Key(GlfwKeycodes.KEY_ESCAPE), 0.055f, 0.06f, 52f, 36f),
            ControlButtonSpec("f3", "F3", ControlAction.Key(GlfwKeycodes.KEY_F3), 0.125f, 0.06f, 52f, 36f),
            ControlButtonSpec("f5", "F5", ControlAction.Key(GlfwKeycodes.KEY_F5), 0.195f, 0.06f, 52f, 36f),
            ControlButtonSpec("tab", "TAB", ControlAction.Key(GlfwKeycodes.KEY_TAB), 0.055f, 0.145f, 52f, 36f),
            ControlButtonSpec("chat", "T", ControlAction.Key(GlfwKeycodes.KEY_T), 0.125f, 0.145f, 52f, 36f),
            ControlButtonSpec("input", "Input", ControlAction.OpenKeyboard, 0.195f, 0.145f, 52f, 36f),
            ControlButtonSpec("ctrl", "Ctrl", ControlAction.ToggleKey(GlfwKeycodes.KEY_LEFT_CONTROL), 0.09f, 0.25f, 56f, 34f),
            ControlButtonSpec("alt", "Alt", ControlAction.ToggleKey(GlfwKeycodes.KEY_LEFT_ALT), 0.17f, 0.25f, 56f, 34f),

            // Top-right HUD & Mouse toggles
            ControlButtonSpec("gui", "GUI", ControlAction.ToggleHud, 0.84f, 0.06f, 56f, 36f),
            ControlButtonSpec("mouse", "Mouse", ControlAction.ToggleVirtualMouse, 0.925f, 0.06f, 60f, 36f),

            // Bottom-left movement D-pad (non-overlapping)
            ControlButtonSpec("w", "W", ControlAction.Key(GlfwKeycodes.KEY_W), 0.135f, 0.61f, 50f, 50f),
            ControlButtonSpec("a", "A", ControlAction.Key(GlfwKeycodes.KEY_A), 0.065f, 0.76f, 50f, 50f),
            ControlButtonSpec("s", "S", ControlAction.Key(GlfwKeycodes.KEY_S), 0.135f, 0.76f, 50f, 50f),
            ControlButtonSpec("d", "D", ControlAction.Key(GlfwKeycodes.KEY_D), 0.205f, 0.76f, 50f, 50f),

            // Right-side combat & interaction cluster
            ControlButtonSpec("inv", "INV", ControlAction.Key(GlfwKeycodes.KEY_E), 0.925f, 0.34f, 52f, 44f),
            ControlButtonSpec("drop", "Q", ControlAction.Key(GlfwKeycodes.KEY_Q), 0.84f, 0.34f, 50f, 44f),
            ControlButtonSpec("hit", "PRI", ControlAction.MouseButton(GlfwKeycodes.MOUSE_BUTTON_LEFT), 0.80f, 0.54f, 58f, 48f),
            ControlButtonSpec("use", "SEC", ControlAction.MouseButton(GlfwKeycodes.MOUSE_BUTTON_RIGHT), 0.905f, 0.54f, 58f, 48f),
            ControlButtonSpec("sneak", "SNEAK", ControlAction.ToggleKey(GlfwKeycodes.KEY_LEFT_SHIFT), 0.80f, 0.74f, 58f, 52f),
            ControlButtonSpec("jump", "JUMP", ControlAction.Key(GlfwKeycodes.KEY_SPACE), 0.905f, 0.74f, 64f, 64f),
        )
    }
}
