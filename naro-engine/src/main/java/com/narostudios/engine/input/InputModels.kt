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
    val buttons: List<ControlButtonSpec> = defaultButtons(),
) {
    companion object {
        fun defaultButtons(): List<ControlButtonSpec> = listOf(
            ControlButtonSpec("w", "W", ControlAction.Key(GlfwKeycodes.KEY_W), 0.13f, 0.62f),
            ControlButtonSpec("a", "A", ControlAction.Key(GlfwKeycodes.KEY_A), 0.07f, 0.76f),
            ControlButtonSpec("s", "S", ControlAction.Key(GlfwKeycodes.KEY_S), 0.13f, 0.76f),
            ControlButtonSpec("d", "D", ControlAction.Key(GlfwKeycodes.KEY_D), 0.19f, 0.76f),
            ControlButtonSpec("jump", "JUMP", ControlAction.Key(GlfwKeycodes.KEY_SPACE), 0.90f, 0.78f, 76f, 76f),
            ControlButtonSpec("sneak", "SNEAK", ControlAction.ToggleKey(GlfwKeycodes.KEY_LEFT_SHIFT), 0.80f, 0.80f),
            ControlButtonSpec("hit", "HIT", ControlAction.MouseButton(GlfwKeycodes.MOUSE_BUTTON_LEFT), 0.90f, 0.56f),
            ControlButtonSpec("use", "USE", ControlAction.MouseButton(GlfwKeycodes.MOUSE_BUTTON_RIGHT), 0.80f, 0.56f),
            ControlButtonSpec("inv", "INV", ControlAction.Key(GlfwKeycodes.KEY_E), 0.93f, 0.24f),
            ControlButtonSpec("chat", "CHAT", ControlAction.Key(GlfwKeycodes.KEY_T), 0.85f, 0.24f),
            ControlButtonSpec("esc", "ESC", ControlAction.Key(GlfwKeycodes.KEY_ESCAPE), 0.93f, 0.09f),
            ControlButtonSpec("drop", "Q", ControlAction.Key(GlfwKeycodes.KEY_Q), 0.77f, 0.24f),
            ControlButtonSpec("f3", "F3", ControlAction.Key(GlfwKeycodes.KEY_F3), 0.85f, 0.09f),
            ControlButtonSpec("f5", "F5", ControlAction.Key(GlfwKeycodes.KEY_F5), 0.77f, 0.09f),
            ControlButtonSpec("hot_prev", "◀", ControlAction.Scroll(1f), 0.44f, 0.90f, 48f, 44f),
            ControlButtonSpec("hot_next", "▶", ControlAction.Scroll(-1f), 0.56f, 0.90f, 48f, 44f),
        )
    }
}
