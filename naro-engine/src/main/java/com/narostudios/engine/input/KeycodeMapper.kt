package com.narostudios.engine.input

import android.view.KeyEvent

/**
 * Standard GLFW 3 keycodes and mouse button constants.
 */
object GlfwKeycodes {
    const val MOUSE_BUTTON_LEFT = 0
    const val MOUSE_BUTTON_RIGHT = 1
    const val MOUSE_BUTTON_MIDDLE = 2

    const val KEY_SPACE = 32
    const val KEY_APOSTROPHE = 39
    const val KEY_COMMA = 44
    const val KEY_MINUS = 45
    const val KEY_PERIOD = 46
    const val KEY_SLASH = 47
    const val KEY_0 = 48
    const val KEY_1 = 49
    const val KEY_2 = 50
    const val KEY_3 = 51
    const val KEY_4 = 52
    const val KEY_5 = 53
    const val KEY_6 = 54
    const val KEY_7 = 55
    const val KEY_8 = 56
    const val KEY_9 = 57
    const val KEY_SEMICOLON = 59
    const val KEY_EQUAL = 61
    const val KEY_A = 65
    const val KEY_B = 66
    const val KEY_C = 67
    const val KEY_D = 68
    const val KEY_E = 69
    const val KEY_F = 70
    const val KEY_G = 71
    const val KEY_H = 72
    const val KEY_I = 73
    const val KEY_J = 74
    const val KEY_K = 75
    const val KEY_L = 76
    const val KEY_M = 77
    const val KEY_N = 78
    const val KEY_O = 79
    const val KEY_P = 80
    const val KEY_Q = 81
    const val KEY_R = 82
    const val KEY_S = 83
    const val KEY_T = 84
    const val KEY_U = 85
    const val KEY_V = 86
    const val KEY_W = 87
    const val KEY_X = 88
    const val KEY_Y = 89
    const val KEY_Z = 90
    const val KEY_LEFT_BRACKET = 91
    const val KEY_BACKSLASH = 92
    const val KEY_RIGHT_BRACKET = 93
    const val KEY_GRAVE_ACCENT = 96

    const val KEY_ESCAPE = 256
    const val KEY_ENTER = 257
    const val KEY_TAB = 258
    const val KEY_BACKSPACE = 259
    const val KEY_INSERT = 260
    const val KEY_DELETE = 261
    const val KEY_RIGHT = 262
    const val KEY_LEFT = 263
    const val KEY_DOWN = 264
    const val KEY_UP = 265
    const val KEY_PAGE_UP = 266
    const val KEY_PAGE_DOWN = 267
    const val KEY_HOME = 268
    const val KEY_END = 269
    const val KEY_F1 = 290
    const val KEY_F2 = 291
    const val KEY_F3 = 292
    const val KEY_F4 = 293
    const val KEY_F5 = 294
    const val KEY_F6 = 295
    const val KEY_F7 = 296
    const val KEY_F8 = 297
    const val KEY_F9 = 298
    const val KEY_F10 = 299
    const val KEY_F11 = 300
    const val KEY_F12 = 301
    const val KEY_LEFT_SHIFT = 340
    const val KEY_LEFT_CONTROL = 341
    const val KEY_LEFT_ALT = 342
    const val KEY_RIGHT_SHIFT = 344
    const val KEY_RIGHT_CONTROL = 345
    const val KEY_RIGHT_ALT = 346
}

object KeycodeMapper {
    fun toGlfw(androidKeyCode: Int): Int = when (androidKeyCode) {
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> GlfwKeycodes.KEY_A + (androidKeyCode - KeyEvent.KEYCODE_A)
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> GlfwKeycodes.KEY_0 + (androidKeyCode - KeyEvent.KEYCODE_0)
        KeyEvent.KEYCODE_SPACE -> GlfwKeycodes.KEY_SPACE
        KeyEvent.KEYCODE_ENTER -> GlfwKeycodes.KEY_ENTER
        KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BACK -> GlfwKeycodes.KEY_ESCAPE
        KeyEvent.KEYCODE_DEL -> GlfwKeycodes.KEY_BACKSPACE
        KeyEvent.KEYCODE_FORWARD_DEL -> GlfwKeycodes.KEY_DELETE
        KeyEvent.KEYCODE_TAB -> GlfwKeycodes.KEY_TAB
        KeyEvent.KEYCODE_SHIFT_LEFT -> GlfwKeycodes.KEY_LEFT_SHIFT
        KeyEvent.KEYCODE_SHIFT_RIGHT -> GlfwKeycodes.KEY_RIGHT_SHIFT
        KeyEvent.KEYCODE_CTRL_LEFT -> GlfwKeycodes.KEY_LEFT_CONTROL
        KeyEvent.KEYCODE_CTRL_RIGHT -> GlfwKeycodes.KEY_RIGHT_CONTROL
        KeyEvent.KEYCODE_ALT_LEFT -> GlfwKeycodes.KEY_LEFT_ALT
        KeyEvent.KEYCODE_ALT_RIGHT -> GlfwKeycodes.KEY_RIGHT_ALT
        KeyEvent.KEYCODE_DPAD_UP -> GlfwKeycodes.KEY_UP
        KeyEvent.KEYCODE_DPAD_DOWN -> GlfwKeycodes.KEY_DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> GlfwKeycodes.KEY_LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> GlfwKeycodes.KEY_RIGHT
        KeyEvent.KEYCODE_F1 -> GlfwKeycodes.KEY_F1
        KeyEvent.KEYCODE_F2 -> GlfwKeycodes.KEY_F2
        KeyEvent.KEYCODE_F3 -> GlfwKeycodes.KEY_F3
        KeyEvent.KEYCODE_F4 -> GlfwKeycodes.KEY_F4
        KeyEvent.KEYCODE_F5 -> GlfwKeycodes.KEY_F5
        KeyEvent.KEYCODE_F6 -> GlfwKeycodes.KEY_F6
        KeyEvent.KEYCODE_F7 -> GlfwKeycodes.KEY_F7
        KeyEvent.KEYCODE_F8 -> GlfwKeycodes.KEY_F8
        KeyEvent.KEYCODE_F9 -> GlfwKeycodes.KEY_F9
        KeyEvent.KEYCODE_F10 -> GlfwKeycodes.KEY_F10
        KeyEvent.KEYCODE_F11 -> GlfwKeycodes.KEY_F11
        KeyEvent.KEYCODE_F12 -> GlfwKeycodes.KEY_F12
        KeyEvent.KEYCODE_GRAVE -> GlfwKeycodes.KEY_GRAVE_ACCENT
        KeyEvent.KEYCODE_MINUS -> GlfwKeycodes.KEY_MINUS
        KeyEvent.KEYCODE_EQUALS -> GlfwKeycodes.KEY_EQUAL
        KeyEvent.KEYCODE_LEFT_BRACKET -> GlfwKeycodes.KEY_LEFT_BRACKET
        KeyEvent.KEYCODE_RIGHT_BRACKET -> GlfwKeycodes.KEY_RIGHT_BRACKET
        KeyEvent.KEYCODE_BACKSLASH -> GlfwKeycodes.KEY_BACKSLASH
        KeyEvent.KEYCODE_SEMICOLON -> GlfwKeycodes.KEY_SEMICOLON
        KeyEvent.KEYCODE_APOSTROPHE -> GlfwKeycodes.KEY_APOSTROPHE
        KeyEvent.KEYCODE_COMMA -> GlfwKeycodes.KEY_COMMA
        KeyEvent.KEYCODE_PERIOD -> GlfwKeycodes.KEY_PERIOD
        KeyEvent.KEYCODE_SLASH -> GlfwKeycodes.KEY_SLASH
        KeyEvent.KEYCODE_INSERT -> GlfwKeycodes.KEY_INSERT
        KeyEvent.KEYCODE_MOVE_HOME -> GlfwKeycodes.KEY_HOME
        KeyEvent.KEYCODE_MOVE_END -> GlfwKeycodes.KEY_END
        KeyEvent.KEYCODE_PAGE_UP -> GlfwKeycodes.KEY_PAGE_UP
        KeyEvent.KEYCODE_PAGE_DOWN -> GlfwKeycodes.KEY_PAGE_DOWN
        else -> 0
    }

    fun gamepadButtonToAction(androidKeyCode: Int): ControlAction? = when (androidKeyCode) {
        KeyEvent.KEYCODE_BUTTON_A -> ControlAction.Key(GlfwKeycodes.KEY_SPACE)
        KeyEvent.KEYCODE_BUTTON_B -> ControlAction.Key(GlfwKeycodes.KEY_Q)
        KeyEvent.KEYCODE_BUTTON_X -> ControlAction.Key(GlfwKeycodes.KEY_E)
        KeyEvent.KEYCODE_BUTTON_Y -> ControlAction.Key(GlfwKeycodes.KEY_F5)
        KeyEvent.KEYCODE_BUTTON_L1 -> ControlAction.Scroll(1f)
        KeyEvent.KEYCODE_BUTTON_R1 -> ControlAction.Scroll(-1f)
        KeyEvent.KEYCODE_BUTTON_L2 -> ControlAction.MouseButton(GlfwKeycodes.MOUSE_BUTTON_RIGHT)
        KeyEvent.KEYCODE_BUTTON_R2 -> ControlAction.MouseButton(GlfwKeycodes.MOUSE_BUTTON_LEFT)
        KeyEvent.KEYCODE_BUTTON_THUMBL -> ControlAction.Key(GlfwKeycodes.KEY_LEFT_CONTROL)
        KeyEvent.KEYCODE_BUTTON_THUMBR -> ControlAction.ToggleKey(GlfwKeycodes.KEY_LEFT_SHIFT)
        KeyEvent.KEYCODE_BUTTON_START -> ControlAction.Key(GlfwKeycodes.KEY_ESCAPE)
        KeyEvent.KEYCODE_BUTTON_SELECT -> ControlAction.Key(GlfwKeycodes.KEY_TAB)
        else -> null
    }
}
