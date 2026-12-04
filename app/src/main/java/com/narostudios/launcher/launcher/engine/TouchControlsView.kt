package com.narostudios.launcher.launcher.engine

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.narostudios.engine.FclEngine
import com.tungsten.fclauncher.keycodes.FCLKeycodes

/**
 * Multi-touch overlay: movement pad, action buttons, and a free area that looks around (cursor grabbed)
 * or acts as a mouse (menus). Fixed layout; a customisable layout editor is not implemented.
 */
class TouchControlsView(context: Context, private val engine: () -> FclEngine?) : View(context) {
    @Volatile var grabbed = false

    private sealed interface Action {
        data class Key(val code: Int, val ch: Int = 0) : Action
        data class Mouse(val left: Boolean) : Action
        data class Scroll(val up: Boolean) : Action
        data class ToggleKey(val code: Int) : Action
    }

    private class Btn(val label: String, val action: Action, val rect: RectF = RectF())

    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
    private val pressedFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FF7A3D.toInt() }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 2 * d }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; textSize = 13 * d }

    private val buttons = listOf(
        Btn("W", Action.Key(FCLKeycodes.KEY_W)), Btn("A", Action.Key(FCLKeycodes.KEY_A)),
        Btn("S", Action.Key(FCLKeycodes.KEY_S)), Btn("D", Action.Key(FCLKeycodes.KEY_D)),
        Btn("JUMP", Action.Key(FCLKeycodes.KEY_SPACE)), Btn("SNEAK", Action.ToggleKey(FCLKeycodes.KEY_LEFTSHIFT)),
        Btn("HIT", Action.Mouse(true)), Btn("USE", Action.Mouse(false)),
        Btn("INV", Action.Key(FCLKeycodes.KEY_E)), Btn("ESC", Action.Key(FCLKeycodes.KEY_ESC)),
        Btn("CHAT", Action.Key(FCLKeycodes.KEY_T)), Btn("◀", Action.Scroll(false)), Btn("▶", Action.Scroll(true)),
    )
    private val held = HashMap<Int, Btn>()              // pointerId -> button held
    private val toggled = HashSet<Int>()               // latched keys (sneak)
    private var lookPointer = -1
    private var lastX = 0f; private var lastY = 0f
    private var lookDownAt = 0L; private var lookMoved = false; private var lookHeld = false

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val u = 56 * d; val g = 6 * d
        fun place(label: String, x: Float, y: Float, wMul: Float = 1f) { buttons.first { it.label == label }.rect.set(x, y, x + u * wMul, y + u) }
        val padX = 24 * d; val padY = h - 24 * d - u * 2 - g
        place("W", padX + u + g, padY); place("A", padX, padY + u + g); place("S", padX + u + g, padY + u + g); place("D", padX + 2 * (u + g), padY + u + g)
        place("JUMP", w - 24 * d - u * 1.4f, h - 24 * d - u * 1.4f, 1.4f); buttons.first { it.label == "JUMP" }.rect.set(w - 24 * d - u * 1.4f, h - 24 * d - u * 1.4f, w - 24 * d, h - 24 * d)
        place("SNEAK", w - 24 * d - u * 1.4f - g - u, h - 24 * d - u)
        place("HIT", w - 24 * d - u * 1.4f, h - 24 * d - u * 2.4f - g)
        place("USE", w - 24 * d - u * 1.4f - g - u, h - 24 * d - u * 2.4f - g)
        place("INV", w - 24 * d - u, 24 * d + u * 1.2f + g); place("CHAT", w - 24 * d - u - g - u, 24 * d + u * 1.2f + g)
        place("ESC", w - 24 * d - u, 24 * d)
        place("◀", w / 2f - u - g / 2f, h - 12 * d - u * 0.8f); place("▶", w / 2f + g / 2f, h - 12 * d - u * 0.8f)
    }

    override fun onDraw(c: Canvas) {
        for (b in buttons) {
            val on = held.containsValue(b) || (b.action is Action.ToggleKey && (b.action as Action.ToggleKey).code in toggled)
            c.drawRoundRect(b.rect, 10 * d, 10 * d, if (on) pressedFill else fill)
            c.drawRoundRect(b.rect, 10 * d, 10 * d, stroke)
            c.drawText(b.label, b.rect.centerX(), b.rect.centerY() + text.textSize / 3, text)
        }
    }

    private fun hit(x: Float, y: Float) = buttons.firstOrNull { it.rect.contains(x, y) }

    private fun press(b: Btn) {
        val e = engine() ?: return
        when (val a = b.action) {
            is Action.Key -> e.key(a.code, a.ch, true)
            is Action.Mouse -> e.mouseButton(a.left, true)
            is Action.Scroll -> e.scroll(a.up)
            is Action.ToggleKey -> { val on = toggled.add(a.code); if (!on) toggled.remove(a.code); e.key(a.code, 0, on) }
        }
        invalidate()
    }

    private fun release(b: Btn) {
        val e = engine() ?: return
        when (val a = b.action) {
            is Action.Key -> e.key(a.code, a.ch, false)
            is Action.Mouse -> e.mouseButton(a.left, false)
            else -> Unit
        }
        invalidate()
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val e = engine() ?: return true
        val idx = ev.actionIndex; val id = ev.getPointerId(idx)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = ev.getX(idx); val y = ev.getY(idx)
                val b = hit(x, y)
                if (b != null) { held[id] = b; press(b) }
                else if (lookPointer == -1) {
                    lookPointer = id; lastX = x; lastY = y; lookDownAt = ev.eventTime; lookMoved = false; lookHeld = false
                    if (!grabbed) { e.pointer(x, y); e.mouseButton(true, true) }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until ev.pointerCount) if (ev.getPointerId(i) == lookPointer) {
                    val x = ev.getX(i); val y = ev.getY(i)
                    if (grabbed) {
                        val dx = x - lastX; val dy = y - lastY
                        if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > 4 * d) lookMoved = true
                        e.lookDelta(dx, dy)
                        // long press without moving = hold attack (break blocks)
                        if (!lookMoved && !lookHeld && ev.eventTime - lookDownAt > 350) { lookHeld = true; e.mouseButton(true, true) }
                    } else e.pointer(x, y)
                    lastX = x; lastY = y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                held.remove(id)?.let { release(it) }
                if (id == lookPointer) {
                    if (!grabbed) e.mouseButton(true, false)
                    else if (lookHeld) e.mouseButton(true, false)
                    else if (!lookMoved) { e.mouseButton(true, true); e.mouseButton(true, false) }   // tap = single attack/click
                    lookPointer = -1
                }
                if (ev.actionMasked == MotionEvent.ACTION_CANCEL) { held.values.toList().forEach { release(it) }; held.clear() }
            }
        }
        return true
    }
}
