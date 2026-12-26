package com.narostudios.engine

import com.narostudios.engine.input.ControlAction
import com.narostudios.engine.input.GlfwKeycodes
import com.narostudios.engine.input.ZalithControlImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZalithControlImporterTest {
    @Test
    fun parsesZalithCustomControlsJsonWithDynamicCoordsAndSpecialKeys() {
        val sample = """
            {
              "mControlDataList": [
                {
                  "bgColor": 1291845632,
                  "cornerRadius": 22.0,
                  "displayInGame": true,
                  "displayInMenu": true,
                  "dynamicX": "0.0 * ${'$'}{screen_width}",
                  "dynamicY": "0.0 * ${'$'}{screen_height} + (px(30.0) /100 * ${'$'}{preferred_scale}) + ${'$'}{margin}",
                  "height": 29.0,
                  "isToggle": false,
                  "keycodes": [-1, 0, 0, 0],
                  "name": "keyboard",
                  "opacity": 0.25,
                  "passThruEnabled": false,
                  "strokeColor": -1,
                  "strokeWidth": 2.8,
                  "width": 79.5
                },
                {
                  "bgColor": 1306990359,
                  "cornerRadius": 14.0,
                  "displayInGame": true,
                  "displayInMenu": false,
                  "dynamicX": "0.9 * ${'$'}{screen_width} - ${'$'}{width}",
                  "dynamicY": "0.5 * ${'$'}{screen_height} - ${'$'}{height}",
                  "height": 110.5,
                  "isToggle": false,
                  "keycodes": [-3, 0, 0, 0],
                  "name": "hit",
                  "opacity": 0.16,
                  "passThruEnabled": false,
                  "strokeColor": -1,
                  "strokeWidth": 5.2,
                  "width": 148.0
                },
                {
                  "dynamicX": "0.5 * ${'$'}{screen_width}",
                  "dynamicY": "0.2 * ${'$'}{screen_height}",
                  "height": 36.0,
                  "isToggle": false,
                  "keycodes": [292, 66, 0, 0],
                  "name": "hitbox",
                  "width": 28.5
                },
                {
                  "dynamicX": "0.3 * ${'$'}{screen_width}",
                  "dynamicY": "0.1 * ${'$'}{screen_height}",
                  "height": 38.5,
                  "isToggle": true,
                  "keycodes": [341, 0, 0, 0],
                  "name": "sprint",
                  "width": 28.5
                }
              ],
              "mControlInfoDataList": {
                "author": "null",
                "desc": "null",
                "name": "null",
                "version": "null"
              },
              "mJoystickDataList": [
                {
                  "dynamicX": "0.04 * ${'$'}{screen_width}",
                  "dynamicY": "0.98 * ${'$'}{screen_height} - ${'$'}{height}",
                  "height": 152.0,
                  "width": 152.0
                }
              ],
              "scaledAt": 100.0,
              "version": 8
            }
        """.trimIndent()

        val profile = ZalithControlImporter.parse(sample, "barerwave")
        assertEquals("barerwave", profile.name)
        assertTrue(profile.useVirtualJoystick)
        assertFalse(profile.showHotbar)
        assertEquals(4, profile.buttons.size)

        assertEquals(ControlAction.OpenKeyboard, profile.buttons[0].action)
        assertEquals(22f, profile.buttons[0].cornerRadiusDp, 0.01f)
        assertEquals(ControlAction.MouseButton(GlfwKeycodes.MOUSE_BUTTON_LEFT), profile.buttons[1].action)
        assertFalse(profile.buttons[1].displayInMenu)
        assertEquals(ControlAction.MultiKey(listOf(292, 66)), profile.buttons[2].action)
        assertEquals(ControlAction.ToggleKey(341), profile.buttons[3].action)
    }

    @Test
    fun parsesGenericButtonArrayDrawersAndStringKeycodes() {
        val raw = """
            {
              "name": "FCL Pack",
              "controlDataList": [
                {
                  "name": "Forward",
                  "x": 0.2,
                  "y": 0.7,
                  "width": 52,
                  "height": 52,
                  "key": "W",
                  "isSwipeable": true
                }
              ],
              "mDrawerDataList": [
                {
                  "buttonList": [
                    {
                      "name": "Debug",
                      "x": 100,
                      "y": 20,
                      "width": 48,
                      "height": 32,
                      "keycode": "KEY_F3"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val profile = ZalithControlImporter.parse(raw, "fallback")
        assertEquals("FCL_Pack", profile.name)
        assertEquals(2, profile.buttons.size)
        assertEquals(ControlAction.Key(GlfwKeycodes.KEY_W), profile.buttons[0].action)
        assertTrue(profile.buttons[0].swipeable)
        assertEquals(ControlAction.Key(GlfwKeycodes.KEY_F3), profile.buttons[1].action)
    }
}
