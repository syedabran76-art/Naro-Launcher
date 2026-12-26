package com.narostudios.engine.input

import com.narostudios.engine.versions.EngineJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Parses both NARO [ControlLayoutProfile] JSONs and Zalith / Pojav / FCL
 * `CustomControls` JSONs (`mControlDataList`, `mJoystickDataList`, `dynamicX`, `dynamicY`).
 */
object ZalithControlImporter {

    // Canonical landscape dp reference matching standard Android phone screen aspect ratio (e.g. 1570x720 @ ~2dp).
    private const val REF_SCREEN_WIDTH = 850f
    private const val REF_SCREEN_HEIGHT = 400f
    private const val REF_MARGIN = 2f

    fun parse(rawJson: String, fallbackName: String): ControlLayoutProfile {
        val root = EngineJson.parseToJsonElement(rawJson).jsonObject
        if (root.containsKey("mControlDataList") || root.containsKey("mJoystickDataList")) {
            return parseZalithLayout(root, fallbackName)
        }
        if (root.containsKey("buttons")) {
            val decoded = EngineJson.decodeFromString(ControlLayoutProfile.serializer(), rawJson)
            val safeName = sanitizeName(decoded.name.ifBlank { fallbackName })
            return decoded.copy(name = safeName)
        }
        error("Unsupported control layout JSON format (expected mControlDataList or buttons)")
    }

    private fun parseZalithLayout(root: JsonObject, fallbackName: String): ControlLayoutProfile {
        val infoName = root["mControlInfoDataList"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        val layoutName = sanitizeName(infoName ?: fallbackName)
        val scaledAt = root["scaledAt"]?.jsonPrimitive?.floatOrNull ?: 100f

        val buttons = mutableListOf<ControlButtonSpec>()
        val controlList = root["mControlDataList"] as? JsonArray ?: JsonArray(emptyList())
        controlList.forEachIndexed { idx, el ->
            val obj = el.jsonObject
            val label = obj["name"]?.jsonPrimitive?.contentOrNull ?: "Btn$idx"
            val w = (obj["width"]?.jsonPrimitive?.floatOrNull ?: 50f).coerceAtLeast(16f)
            val h = (obj["height"]?.jsonPrimitive?.floatOrNull ?: 50f).coerceAtLeast(16f)
            val dynX = obj["dynamicX"]?.jsonPrimitive?.contentOrNull
            val dynY = obj["dynamicY"]?.jsonPrimitive?.contentOrNull

            val left = evalDynamicCoord(dynX, w, h, scaledAt, defaultVal = (idx % 6) * 60f)
            val top = evalDynamicCoord(dynY, w, h, scaledAt, defaultVal = (idx / 6) * 60f)
            val normX = ((left + w / 2f) / REF_SCREEN_WIDTH).coerceIn(0.02f, 0.98f)
            val normY = ((top + h / 2f) / REF_SCREEN_HEIGHT).coerceIn(0.02f, 0.98f)

            val keycodes = (obj["keycodes"] as? JsonArray)
                ?.mapNotNull { it.jsonPrimitive.intOrNull }
                ?: emptyList()
            val isToggle = obj["isToggle"]?.jsonPrimitive?.booleanOrNull ?: false
            val action = mapZalithAction(keycodes, isToggle)

            val bgColor = obj["bgColor"]?.jsonPrimitive?.intOrNull
            val strokeColor = obj["strokeColor"]?.jsonPrimitive?.intOrNull
            val strokeWidth = (obj["strokeWidth"]?.jsonPrimitive?.floatOrNull ?: 1.4f).coerceIn(0f, 8f)
            val cornerRadius = (obj["cornerRadius"]?.jsonPrimitive?.floatOrNull ?: 10f).coerceIn(0f, 100f)
            val opacity = (obj["opacity"]?.jsonPrimitive?.floatOrNull ?: 1.0f).coerceIn(0.05f, 1.0f)
            val displayInGame = obj["displayInGame"]?.jsonPrimitive?.booleanOrNull ?: true
            val displayInMenu = obj["displayInMenu"]?.jsonPrimitive?.booleanOrNull ?: true
            val passThru = obj["passThruEnabled"]?.jsonPrimitive?.booleanOrNull ?: false

            buttons += ControlButtonSpec(
                id = "z_${idx}_${label.replace(Regex("[^A-Za-z0-9]"), "").take(8)}",
                label = label,
                action = action,
                normX = normX,
                normY = normY,
                widthDp = w,
                heightDp = h,
                bgColor = bgColor,
                strokeColor = strokeColor,
                strokeWidthDp = strokeWidth,
                cornerRadiusDp = cornerRadius,
                opacity = opacity,
                displayInGame = displayInGame,
                displayInMenu = displayInMenu,
                passThru = passThru,
            )
        }

        val joystickList = root["mJoystickDataList"] as? JsonArray
        val firstJoy = joystickList?.firstOrNull()?.jsonObject
        val useJoy = firstJoy != null
        val joyW = firstJoy?.get("width")?.jsonPrimitive?.floatOrNull ?: 124f
        val joyH = firstJoy?.get("height")?.jsonPrimitive?.floatOrNull ?: 124f
        val joyLeft = if (firstJoy != null) {
            evalDynamicCoord(firstJoy["dynamicX"]?.jsonPrimitive?.contentOrNull, joyW, joyH, scaledAt, 40f)
        } else 40f
        val joyTop = if (firstJoy != null) {
            evalDynamicCoord(firstJoy["dynamicY"]?.jsonPrimitive?.contentOrNull, joyW, joyH, scaledAt, REF_SCREEN_HEIGHT - joyH - 20f)
        } else REF_SCREEN_HEIGHT - joyH - 20f
        val joyNormX = ((joyLeft + joyW / 2f) / REF_SCREEN_WIDTH).coerceIn(0.05f, 0.95f)
        val joyNormY = ((joyTop + joyH / 2f) / REF_SCREEN_HEIGHT).coerceIn(0.05f, 0.95f)

        return ControlLayoutProfile(
            name = layoutName,
            sensitivity = 1.0f,
            opacity = 1.0f,
            scale = 1.0f,
            showHotbar = false,
            useVirtualJoystick = useJoy,
            virtualMouseMode = false,
            joystickNormX = joyNormX,
            joystickNormY = joyNormY,
            joystickSizeDp = ((joyW + joyH) / 2f).coerceIn(64f, 220f),
            buttons = buttons,
        )
    }

    private fun mapZalithAction(rawKeycodes: List<Int>, isToggle: Boolean): ControlAction {
        val nonZero = rawKeycodes.filter { it != 0 }.distinct()
        if (nonZero.isEmpty()) return ControlAction.Key(0)
        val first = nonZero.first()
        return when (first) {
            -1 -> ControlAction.OpenKeyboard
            -2 -> ControlAction.ToggleHud
            -3 -> ControlAction.MouseButton(GlfwKeycodes.MOUSE_BUTTON_LEFT)
            -4 -> ControlAction.MouseButton(GlfwKeycodes.MOUSE_BUTTON_RIGHT)
            -5 -> ControlAction.ToggleVirtualMouse
            -6 -> ControlAction.MouseButton(GlfwKeycodes.MOUSE_BUTTON_MIDDLE)
            -7 -> ControlAction.Scroll(1f)
            -8 -> ControlAction.Scroll(-1f)
            -9 -> ControlAction.Key(GlfwKeycodes.KEY_ESCAPE)
            else -> when {
                nonZero.size > 1 -> ControlAction.MultiKey(nonZero)
                isToggle -> ControlAction.ToggleKey(first)
                else -> ControlAction.Key(first)
            }
        }
    }

    internal fun evalDynamicCoord(
        expr: String?,
        btnWidth: Float,
        btnHeight: Float,
        preferredScale: Float,
        defaultVal: Float,
    ): Float {
        if (expr.isNullOrBlank()) return defaultVal
        val expanded = expr
            .replace("\${screen_width}", REF_SCREEN_WIDTH.toString())
            .replace("\${screen_height}", REF_SCREEN_HEIGHT.toString())
            .replace("\${preferred_scale}", preferredScale.toString())
            .replace("\${width}", btnWidth.toString())
            .replace("\${height}", btnHeight.toString())
            .replace("\${margin}", REF_MARGIN.toString())
        return runCatching { ExprParser(expanded).parse().toFloat() }.getOrDefault(defaultVal)
    }

    private fun sanitizeName(raw: String): String =
        raw.trim().replace(Regex("[^A-Za-z0-9_-]"), "_")
            .ifEmpty { "imported_${System.currentTimeMillis()}" }

    private class ExprParser(private val s: String) {
        private var pos = 0

        fun parse(): Double {
            val v = parseExpr()
            return v
        }

        private fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        private fun parseExpr(): Double {
            var v = parseTerm()
            while (true) {
                skipWs()
                if (pos >= s.length) break
                when (s[pos]) {
                    '+' -> { pos++; v += parseTerm() }
                    '-' -> { pos++; v -= parseTerm() }
                    else -> break
                }
            }
            return v
        }

        private fun parseTerm(): Double {
            var v = parseFactor()
            while (true) {
                skipWs()
                if (pos >= s.length) break
                when (s[pos]) {
                    '*' -> { pos++; v *= parseFactor() }
                    '/' -> {
                        pos++
                        val d = parseFactor()
                        v = if (d == 0.0) 0.0 else v / d
                    }
                    else -> break
                }
            }
            return v
        }

        private fun parseFactor(): Double {
            skipWs()
            if (pos >= s.length) return 0.0
            if (s[pos] == '+') { pos++; return parseFactor() }
            if (s[pos] == '-') { pos++; return -parseFactor() }
            if (s[pos] == '(') {
                pos++
                val v = parseExpr()
                skipWs()
                if (pos < s.length && s[pos] == ')') pos++
                return v
            }
            if (s.startsWith("px(", pos, ignoreCase = true)) {
                pos += 3
                val v = parseExpr()
                skipWs()
                if (pos < s.length && s[pos] == ')') pos++
                return v
            }
            val start = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
            return if (pos > start) s.substring(start, pos).toDoubleOrNull() ?: 0.0 else 0.0
        }
    }
}
