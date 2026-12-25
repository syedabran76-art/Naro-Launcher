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

    init {
        rebuildButtons()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        layoutButtons(w, h)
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

    override fun onDraw(c: Canvas) {
        if (!controlsVisible && !editMode) return
        val alpha = (profile.opacity * 255).toInt().coerceIn(25, 255)
        fill.color = (alpha shl 24) or 0x222624
        pressedFill.color = (alpha shl 24) or 0xFF7A3D
        editFill.color = (alpha shl 24) or 0x3D9EFF
        stroke.color = (alpha shl 24) or 0xFFFFFF
        textPaint.color = (alpha shl 24) or 0xFFFFFF
        textPaint.textSize = 12 * d * profile.scale

        for (b in activeButtons) {
            val act = b.spec.action
            val isOn = held.containsValue(b) ||
                (act is ControlAction.ToggleKey && act.glfwKeycode in toggled)
            val paint = when {
                editMode -> editFill
                isOn -> pressedFill
                else -> fill
            }
            c.drawRoundRect(b.rect, 10 * d, 10 * d, paint)
            c.drawRoundRect(b.rect, 10 * d, 10 * d, stroke)
            c.drawText(b.spec.label, b.rect.centerX(), b.rect.centerY() + textPaint.textSize / 3f, textPaint)
        }

        if (profile.showHotbar && !editMode) {
            for (i in 0 until 9) {
                val r = hotbarRects[i]
                c.drawRoundRect(r, 6 * d, 6 * d, fill)
                c.drawRoundRect(r, 6 * d, 6 * d, stroke)
                c.drawText((i + 1).toString(), r.centerX(), r.centerY() + textPaint.textSize / 3f, textPaint)
            }
        }
    }

    private fun hitButton(x: Float, y: Float): ActiveButton? =
        activeButtons.firstOrNull { it.rect.contains(x, y) }

    private fun hitHotbar(x: Float, y: Float): Int {
        if (!profile.showHotbar) return -1
        for (i in 0 until 9) {
            if (hotbarRects[i].contains(x, y)) return i
        }
        return -1
    }

    private fun triggerAction(action: ControlAction, pressed: Boolean) {
        val b = bridgeProvider() ?: return
        when (action) {
            is ControlAction.Key -> {
                b.nativePushKey(action.glfwKeycode, 0, pressed)
                if (pressed && action.charCode != 0) b.nativePushChar(action.charCode)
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
        }
    }

    var pointerScale: Float = 1.0f
    private var longPressRunnable: Runnable? = null

    private fun cancelLookLongPress() {
        longPressRunnable?.let { removeCallbacks(it) }
        longPressRunnable = null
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
                    lookPointer == -1 -> {
                        lookPointer = id
                        lastX = x
                        lastY = y
                        lookDownAt = ev.eventTime
                        lookMoved = false
                        lookHeld = false
                        if (!grabbed) {
                            b.nativePushPointer(x * pointerScale, y * pointerScale)
                            b.nativePushMouseButton(GlfwKeycodes.MOUSE_BUTTON_LEFT, true)
                        } else {
                            cancelLookLongPress()
                            val r = Runnable {
                                if (lookPointer == id && grabbed && !lookMoved && !lookHeld) {
                                    lookHeld = true
                                    b.nativePushMouseButton(GlfwKeycodes.MOUSE_BUTTON_LEFT, true)
                                }
                            }
                            longPressRunnable = r
                            postDelayed(r, 350L)
                        }
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until ev.pointerCount) {
                    if (ev.getPointerId(i) == lookPointer) {
                        val x = ev.getX(i)
                        val y = ev.getY(i)
                        if (grabbed) {
                            val dx = (x - lastX) * profile.sensitivity
                            val dy = (y - lastY) * profile.sensitivity
                            if (abs(dx) + abs(dy) > 4 * d) {
                                lookMoved = true
                                cancelLookLongPress()
                            }
                            b.nativePushLookDelta(dx, dy)
                        } else {
                            b.nativePushPointer(x * pointerScale, y * pointerScale)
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
                if (id == lookPointer) {
                    cancelLookLongPress()
                    if (!grabbed || lookHeld) {
                        b.nativePushMouseButton(GlfwKeycodes.MOUSE_BUTTON_LEFT, false)
                    } else if (!lookMoved) {
                        b.nativePushMouseButton(GlfwKeycodes.MOUSE_BUTTON_LEFT, true)
                        b.nativePushMouseButton(GlfwKeycodes.MOUSE_BUTTON_LEFT, false)
                    }
                    lookPointer = -1
                }
                if (ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                    cancelLongPress()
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
                val hit = hitButton(x, y) ?: return true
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
