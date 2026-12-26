package com.narostudios.engine.input

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.narostudios.engine.launch.NativeBridge
import kotlin.math.abs

/**
 * Customizable multi-touch control overlay for NARO ENGINE.
 * Supports normal gameplay, menu cursor mode, hotbar 1-9 strip, and drag-to-edit layout mode.
 */
class TouchControlsView(
    context: Context,
    private val bridgeProvider: () -> NativeBridge?,
    private val onProfileChanged: (ControlLayoutProfile) -> Unit = {},
) : View(context) {

    @Volatile var grabbed = false
        set(value) {
            if (field != value) {
                field = value
                if (!value && width > 0 && height > 0 && !cursorInitialized) {
                    cursorViewX = width / 2f
                    cursorViewY = height / 2f
                    cursorInitialized = true
                }
                postInvalidate()
            }
        }
    var controlsVisible = true
        set(value) { field = value; invalidate() }
    var editMode = false
        set(value) { field = value; invalidate() }
    var profile: ControlLayoutProfile = ControlLayoutProfile()
        set(value) {
            field = value
            rebuildButtons()
            invalidate()
        }

    private class ActiveButton(var spec: ControlButtonSpec, val rect: RectF = RectF())

    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pressedFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val editFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * d }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 12 * d }

    private val activeButtons = mutableListOf<ActiveButton>()
    private val hotbarRects = Array(9) { RectF() }
    private val held = HashMap<Int, ActiveButton>()
    private val toggled = HashSet<Int>()

    private var lookPointer = -1
    private var lastX = 0f
    private var lastY = 0f
    private var lookDownAt = 0L
    private var lookMoved = false
    private var lookHeld = false

    private var dragButton: ActiveButton? = null
    private var dragOffsetX = 0f
    private var dragOffsetY = 0f
    var selectedButtonId: String? = null
        set(value) { field = value; invalidate() }
    var onButtonSelected: ((ControlButtonSpec?) -> Unit)? = null

    // Zalith-style 8-way virtual joystick & virtual mouse pointer state
    private var joyCenterX = 0f
    private var joyCenterY = 0f
    private var joyRadius = 0f
    private var joyPointer = -1
    private var joyKnobX = 0f
    private var joyKnobY = 0f
    private var joyW = false; private var joyA = false; private var joyS = false; private var joyD = false; private var joySprint = false

    private var cursorViewX = 0f
    private var cursorViewY = 0f
    private var cursorInitialized = false
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.FILL
    }
    private val cursorBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF141816.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    init {
        rebuildButtons()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        layoutButtons(w, h)
        if (!cursorInitialized && w > 0 && h > 0) {
            cursorViewX = w / 2f
            cursorViewY = h / 2f
            cursorInitialized = true
        }
    }

    private fun rebuildButtons() {
        activeButtons.clear()
        profile.buttons.forEach { activeButtons += ActiveButton(it) }
        if (width > 0 && height > 0) layoutButtons(width, height)
    }

    private fun layoutButtons(w: Int, h: Int) {
        val s = profile.scale
        for (b in activeButtons) {
            val bw = b.spec.widthDp * d * s
            val bh = b.spec.heightDp * d * s
            val cx = b.spec.normX * w
            val cy = b.spec.normY * h
            b.rect.set(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f)
        }
        joyCenterX = profile.joystickNormX * w
        joyCenterY = profile.joystickNormY * h
        joyRadius = (profile.joystickSizeDp / 2f) * d * s
        if (joyPointer == -1) {
            joyKnobX = joyCenterX
            joyKnobY = joyCenterY
        }
        val slotW = 34 * d * s
        val slotH = 34 * d * s
        val gap = 3 * d
        val totalW = 9 * slotW + 8 * gap
        val startX = (w - totalW) / 2f
        val y = h - 10 * d - slotH
        for (i in 0 until 9) {
            val x = startX + i * (slotW + gap)
            hotbarRects[i].set(x, y, x + slotW, y + slotH)
        }
    }

    private fun isMovementButton(b: ActiveButton): Boolean =
        profile.useVirtualJoystick && b.spec.id in setOf("w", "a", "s", "d")

    private fun isButtonVisible(b: ActiveButton): Boolean {
        if (isMovementButton(b)) return false
        if (editMode) return true
        return if (grabbed) b.spec.displayInGame else b.spec.displayInMenu
    }

    private val customFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val customStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    override fun onDraw(c: Canvas) {
        if (!controlsVisible && !editMode) {
            if (!grabbed || profile.virtualMouseMode) drawVirtualCursor(c)
            return
        }
        val baseAlpha = (profile.opacity * 255).toInt().coerceIn(25, 255)
        fill.color = (baseAlpha shl 24) or 0x222624
        pressedFill.color = (baseAlpha shl 24) or 0xFF7A3D
        editFill.color = (baseAlpha shl 24) or 0x3D9EFF
        stroke.color = (baseAlpha shl 24) or 0xFFFFFF
        textPaint.color = (baseAlpha shl 24) or 0xFFFFFF
        textPaint.textSize = 12 * d * profile.scale

        for (b in activeButtons) {
            if (!isButtonVisible(b)) continue
            val act = b.spec.action
            val isOn = held.containsValue(b) ||
                (act is ControlAction.ToggleKey && act.glfwKeycode in toggled)
            val btnAlpha = ((profile.opacity * b.spec.opacity) * 255f).toInt().coerceIn(20, 255)
            val paint = when {
                editMode && b.spec.id == selectedButtonId -> pressedFill
                editMode -> editFill
                isOn -> pressedFill
                b.spec.bgColor != null -> {
                    val rgb = b.spec.bgColor!! and 0x00FFFFFF
                    val srcA = (b.spec.bgColor!! ushr 24) and 0xFF
                    val effA = if (srcA == 0) btnAlpha else ((srcA * profile.opacity * b.spec.opacity).toInt().coerceIn(20, 255))
                    customFill.color = (effA shl 24) or rgb
                    customFill
                }
                else -> fill
            }
            val radius = (b.spec.cornerRadiusDp * d * profile.scale)
                .coerceAtMost(minOf(b.rect.width(), b.rect.height()) / 2f)
            c.drawRoundRect(b.rect, radius, radius, paint)
            val sw = b.spec.strokeWidthDp * d
            if (sw > 0.1f) {
                val sc = b.spec.strokeColor
                if (sc != null) {
                    customStroke.color = (btnAlpha shl 24) or (sc and 0x00FFFFFF)
                    customStroke.strokeWidth = sw
                    c.drawRoundRect(b.rect, radius, radius, customStroke)
                } else {
                    c.drawRoundRect(b.rect, radius, radius, stroke)
                }
            }
            textPaint.color = (btnAlpha.coerceAtLeast(120) shl 24) or 0xFFFFFF
            c.drawText(b.spec.label, b.rect.centerX(), b.rect.centerY() + textPaint.textSize / 3f, textPaint)
        }

        if (profile.useVirtualJoystick && !editMode && joyRadius > 0f) {
            c.drawCircle(joyCenterX, joyCenterY, joyRadius, fill)
            c.drawCircle(joyCenterX, joyCenterY, joyRadius, stroke)
            val knobPaint = if (joyPointer != -1) pressedFill else fill
            c.drawCircle(joyKnobX, joyKnobY, joyRadius * 0.42f, knobPaint)
            c.drawCircle(joyKnobX, joyKnobY, joyRadius * 0.42f, stroke)
        }

        if (profile.showHotbar && !editMode) {
            for (i in 0 until 9) {
                val r = hotbarRects[i]
                c.drawRoundRect(r, 6 * d, 6 * d, fill)
                c.drawRoundRect(r, 6 * d, 6 * d, stroke)
                c.drawText((i + 1).toString(), r.centerX(), r.centerY() + textPaint.textSize / 3f, textPaint)
            }
        }
        if (!grabbed || profile.virtualMouseMode) {
            drawVirtualCursor(c)
        }
    }

    var onOpenKeyboard: (() -> Unit)? = null

    private val cursorPath = android.graphics.Path()
    private val arrowBitmap: android.graphics.Bitmap? by lazy {
        val id = resources.getIdentifier("img_mouse_pointer_arrow", "drawable", context.packageName)
        if (id != 0) android.graphics.BitmapFactory.decodeResource(resources, id) else null
    }
    private val cursorDestRect = RectF()

    private fun drawVirtualCursor(c: Canvas) {
        if (!cursorInitialized) return
        val bmp = arrowBitmap
        if (bmp != null) {
            val size = 22f * d
            cursorDestRect.set(cursorViewX, cursorViewY, cursorViewX + size, cursorViewY + size)
            c.drawBitmap(bmp, null, cursorDestRect, null)
            return
        }
        val s = 14f * d
        cursorPath.reset()
        cursorPath.moveTo(cursorViewX, cursorViewY)
        cursorPath.lineTo(cursorViewX, cursorViewY + s)
        cursorPath.lineTo(cursorViewX + s * 0.28f, cursorViewY + s * 0.74f)
        cursorPath.lineTo(cursorViewX + s * 0.52f, cursorViewY + s * 1.12f)
        cursorPath.lineTo(cursorViewX + s * 0.68f, cursorViewY + s * 1.03f)
        cursorPath.lineTo(cursorViewX + s * 0.44f, cursorViewY + s * 0.66f)
        cursorPath.lineTo(cursorViewX + s * 0.76f, cursorViewY + s * 0.64f)
        cursorPath.close()
        cursorPaint.color = 0xFF101010.toInt()
        cursorBorder.color = 0xFFFFFFFF.toInt()
        cursorBorder.strokeWidth = 1.6f * d
        c.drawPath(cursorPath, cursorPaint)
        c.drawPath(cursorPath, cursorBorder)
    }

    private fun hitButton(x: Float, y: Float): ActiveButton? =
        activeButtons.lastOrNull {
            isButtonVisible(it) && (editMode || !it.spec.passThru) && it.rect.contains(x, y)
        }

    private fun hitHotbar(x: Float, y: Float): Int {
        if (!profile.showHotbar) return -1
        for (i in 0 until 9) {
            if (hotbarRects[i].contains(x, y)) return i
        }
        return -1
    }

    private fun triggerAction(action: ControlAction, pressed: Boolean) {
        when (action) {
            ControlAction.ToggleHud -> {
                if (pressed) controlsVisible = !controlsVisible
                return
            }
            ControlAction.ToggleVirtualMouse -> {
                if (pressed) {
                    val updated = profile.copy(virtualMouseMode = !profile.virtualMouseMode)
                    profile = updated
                    onProfileChanged(updated)
                }
                return
            }
            ControlAction.OpenKeyboard -> {
                if (pressed) onOpenKeyboard?.invoke()
                return
            }
            else -> Unit
        }
        val b = bridgeProvider() ?: return
        when (action) {
            is ControlAction.Key -> {
                b.nativePushKey(action.glfwKeycode, 0, pressed)
                if (pressed && action.charCode != 0) b.nativePushChar(action.charCode)
            }
            is ControlAction.MultiKey -> {
                val seq = if (pressed) action.keycodes else action.keycodes.asReversed()
                seq.forEach { kc -> b.nativePushKey(kc, 0, pressed) }
            }
            is ControlAction.ToggleKey -> {
                if (pressed) {
                    val on = toggled.add(action.glfwKeycode)
                    if (!on) toggled.remove(action.glfwKeycode)
                    b.nativePushKey(action.glfwKeycode, 0, on)
                }
            }
            is ControlAction.MouseButton -> b.nativePushMouseButton(action.button, pressed)
            is ControlAction.Scroll -> if (pressed) b.nativePushScroll(0f, action.yDelta)
            ControlAction.ToggleHud, ControlAction.ToggleVirtualMouse, ControlAction.OpenKeyboard -> Unit
        }
    }

    var pointerScale: Float = 1.0f
    private var longPressRunnable: Runnable? = null

    private fun cancelLookLongPress() {
        longPressRunnable?.let { removeCallbacks(it) }
        longPressRunnable = null
    }

    private fun hitJoystick(x: Float, y: Float): Boolean {
        if (!profile.useVirtualJoystick || joyRadius <= 0f) return false
        val dx = x - joyCenterX
        val dy = y - joyCenterY
        return (dx * dx + dy * dy) <= (joyRadius * 1.25f) * (joyRadius * 1.25f)
    }

    private fun updateJoystick(x: Float, y: Float) {
        val b = bridgeProvider() ?: return
        val dx = x - joyCenterX
        val dy = y - joyCenterY
        val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
        val maxDist = joyRadius.coerceAtLeast(1f)
        if (dist > maxDist) {
            joyKnobX = joyCenterX + dx * (maxDist / dist)
            joyKnobY = joyCenterY + dy * (maxDist / dist)
        } else {
            joyKnobX = x
            joyKnobY = y
        }
        val nx = dx / maxDist
        val ny = dy / maxDist
        val newW = ny < -0.22f
        val newS = ny > 0.22f
        val newA = nx < -0.22f
        val newD = nx > 0.22f
        val newSprint = newW && dist >= maxDist * 0.85f
        if (newW != joyW) { joyW = newW; b.nativePushKey(GlfwKeycodes.KEY_W, 0, newW) }
        if (newS != joyS) { joyS = newS; b.nativePushKey(GlfwKeycodes.KEY_S, 0, newS) }
        if (newA != joyA) { joyA = newA; b.nativePushKey(GlfwKeycodes.KEY_A, 0, newA) }
        if (newD != joyD) { joyD = newD; b.nativePushKey(GlfwKeycodes.KEY_D, 0, newD) }
        if (newSprint != joySprint) { joySprint = newSprint; b.nativePushKey(GlfwKeycodes.KEY_LEFT_CONTROL, 0, newSprint) }
    }

    private fun releaseJoystick() {
        val b = bridgeProvider()
        joyPointer = -1
        joyKnobX = joyCenterX
        joyKnobY = joyCenterY
        if (b != null) {
            if (joyW) b.nativePushKey(GlfwKeycodes.KEY_W, 0, false)
            if (joyS) b.nativePushKey(GlfwKeycodes.KEY_S, 0, false)
            if (joyA) b.nativePushKey(GlfwKeycodes.KEY_A, 0, false)
            if (joyD) b.nativePushKey(GlfwKeycodes.KEY_D, 0, false)
            if (joySprint) b.nativePushKey(GlfwKeycodes.KEY_LEFT_CONTROL, 0, false)
        }
        joyW = false; joyS = false; joyA = false; joyD = false; joySprint = false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (editMode) return handleEditTouch(ev)

        val b = bridgeProvider() ?: return true
        val idx = ev.actionIndex
        val id = ev.getPointerId(idx)

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = ev.getX(idx)
                val y = ev.getY(idx)
                val btn = if (controlsVisible) hitButton(x, y) else null
                val hotIdx = if (controlsVisible && btn == null) hitHotbar(x, y) else -1
                when {
                    btn != null -> {
                        held[id] = btn
                        triggerAction(btn.spec.action, true)
                        invalidate()
                    }
                    hotIdx >= 0 -> {
                        val key = GlfwKeycodes.KEY_1 + hotIdx
                        b.nativePushKey(key, 0, true)
                        b.nativePushKey(key, 0, false)
                    }
                    controlsVisible && joyPointer == -1 && hitJoystick(x, y) -> {
                        joyPointer = id
                        updateJoystick(x, y)
                        invalidate()
                    }
                    lookPointer == -1 -> {
                        lookPointer = id
                        lastX = x
                        lastY = y
                        lookDownAt = ev.eventTime
                        lookMoved = false
                        lookHeld = false
                        if (!grabbed && !profile.virtualMouseMode) {
                            cursorViewX = x
                            cursorViewY = y
                            b.nativePushPointer(x * pointerScale, y * pointerScale)
                            invalidate()
                        }
                        if (profile.virtualMouseMode || !grabbed || grabbed) {
                            cancelLookLongPress()
                            val r = Runnable {
                                if (lookPointer == id && !lookMoved && !lookHeld) {
                                    lookHeld = true
                                    b.nativePushMouseButton(GlfwKeycodes.MOUSE_BUTTON_LEFT, true)
                                }
                            }
                            longPressRunnable = r
                            postDelayed(r, 320L)
                        }
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until ev.pointerCount) {
                    val pid = ev.getPointerId(i)
                    val x = ev.getX(i)
                    val y = ev.getY(i)
                    if (pid == joyPointer) {
                        updateJoystick(x, y)
                        invalidate()
                    } else if (held[pid]?.spec?.swipeable == true) {
                        val cur = held[pid]
                        val next = if (controlsVisible) hitButton(x, y) else null
                        if (next != null && next !== cur && next.spec.swipeable) {
                            if (cur != null) triggerAction(cur.spec.action, false)
                            held[pid] = next
                            triggerAction(next.spec.action, true)
                            invalidate()
                        }
                    } else if (pid == lookPointer) {
                        if (profile.virtualMouseMode) {
                            val dx = (x - lastX) * profile.sensitivity
                            val dy = (y - lastY) * profile.sensitivity
                            if (abs(dx) + abs(dy) > 4 * d) {
                                lookMoved = true
                                cancelLookLongPress()
                            }
                            cursorViewX = (cursorViewX + dx).coerceIn(0f, width.toFloat().coerceAtLeast(1f))
                            cursorViewY = (cursorViewY + dy).coerceIn(0f, height.toFloat().coerceAtLeast(1f))
                            b.nativePushPointer(cursorViewX * pointerScale, cursorViewY * pointerScale)
                            invalidate()
                        } else if (grabbed) {
                            val dx = (x - lastX) * profile.sensitivity
                            val dy = (y - lastY) * profile.sensitivity
                            if (abs(dx) + abs(dy) > 4 * d) {
                                lookMoved = true
                                cancelLookLongPress()
                            }
                            b.nativePushLookDelta(dx, dy)
                        } else {
                            val dx = x - lastX
                            val dy = y - lastY
                            if (abs(dx) + abs(dy) > 4 * d) {
                                lookMoved = true
                                cancelLookLongPress()
                            }
                            cursorViewX = x
                            cursorViewY = y
                            b.nativePushPointer(x * pointerScale, y * pointerScale)
                            invalidate()
                        }
                        lastX = x
                        lastY = y
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                held.remove(id)?.let {
                    triggerAction(it.spec.action, false)
                    invalidate()
                }
                if (id == joyPointer) {
                    releaseJoystick()
                    invalidate()
                }
                if (id == lookPointer) {
                    cancelLookLongPress()
                    if (lookHeld) {
                        b.nativePushMouseButton(GlfwKeycodes.MOUSE_BUTTON_LEFT, false)
                    } else if (!lookMoved) {
                        if (!grabbed || profile.virtualMouseMode) {
                            b.nativePushPointer(cursorViewX * pointerScale, cursorViewY * pointerScale)
                        }
                        b.nativePushMouseButton(GlfwKeycodes.MOUSE_BUTTON_LEFT, true)
                        postDelayed({
                            bridgeProvider()?.nativePushMouseButton(GlfwKeycodes.MOUSE_BUTTON_LEFT, false)
                        }, 30L)
                    }
                    lookHeld = false
                    lookPointer = -1
                }
                if (ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                    cancelLookLongPress()
                    releaseJoystick()
                    held.values.toList().forEach { triggerAction(it.spec.action, false) }
                    held.clear()
                    invalidate()
                }
            }
        }
        return true
    }

    private fun handleEditTouch(ev: MotionEvent): Boolean {
        val x = ev.x
        val y = ev.y
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = hitButton(x, y)
                if (hit == null) {
                    selectedButtonId = null
                    onButtonSelected?.invoke(null)
                    return true
                }
                selectedButtonId = hit.spec.id
                onButtonSelected?.invoke(hit.spec)
                dragButton = hit
                dragOffsetX = x - hit.rect.centerX()
                dragOffsetY = y - hit.rect.centerY()
            }
            MotionEvent.ACTION_MOVE -> {
                val db = dragButton ?: return true
                if (width <= 0 || height <= 0) return true
                val nx = ((x - dragOffsetX) / width).coerceIn(0.04f, 0.96f)
                val ny = ((y - dragOffsetY) / height).coerceIn(0.06f, 0.94f)
                db.spec = db.spec.copy(normX = nx, normY = ny)
                layoutButtons(width, height)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragButton != null) {
                    dragButton = null
                    val updated = profile.copy(buttons = activeButtons.map { it.spec })
                    profile = updated
                    onProfileChanged(updated)
                }
            }
        }
        return true
    }
}
