package com.narostudios.launcher.launcher.engine

import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.narostudios.engine.EngineLaunchRequest
import com.narostudios.engine.EngineListener
import com.narostudios.engine.FclEngine
import com.narostudios.launcher.core.LauncherPaths
import com.narostudios.launcher.launcher.versions.NaroJson
import com.tungsten.fclauncher.keycodes.AndroidKeycodeMap
import com.tungsten.fclauncher.keycodes.FCLKeycodes
import java.io.File
import java.util.ArrayDeque

/**
 * Hosts the render surface in the isolated `:game` process and starts the real engine on it.
 *
 * Process model: a JVM can only be created once per process, so when the game ends (or crashes) this process
 * is killed after the user dismisses the result panel. The launcher UI lives in another process and is unaffected.
 * No success is ever shown unless the engine reports a clean exit; failures show the real log tail.
 */
class GameActivity : ComponentActivity() {
    private var engine: FclEngine? = null
    private var request: EngineLaunchRequest? = null
    private var started = false
    private val logTail = ArrayDeque<String>()
    private lateinit var controls: TouchControlsView
    private lateinit var root: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars()); systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val planPath = intent.getStringExtra(EXTRA_PLAN)
        val instanceId = intent.getStringExtra(EXTRA_INSTANCE)
        if (planPath == null || instanceId == null) return fail("Missing launch data.")
        val plan = try { NaroJson.decodeFromString(LaunchPlan.serializer(), File(planPath).readText()) }
        catch (e: Exception) { return fail("Launch plan unreadable: ${e.message}") }
        val paths = LauncherPaths(this)
        val gameDir = paths.instanceDir(instanceId)
        request = EngineLaunchRequest(
            javaMajor = plan.javaMajor, classpath = plan.classpath, mainClass = plan.mainClass,
            jvmArgs = plan.jvmArgs, gameArgs = plan.gameArgs, gameDir = gameDir, logFile = File(gameDir, "logs/naro-engine.log"),
        )
        engine = FclEngine(this)

        val surfaceView = SurfaceView(this)
        root.addView(surfaceView, FrameLayout.LayoutParams(-1, -1))
        controls = TouchControlsView(this) { engine }
        root.addView(controls, FrameLayout.LayoutParams(-1, -1))
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {}
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
                if (!started) { started = true; startEngine(holder, w, h) } else engine?.windowSize(w, h)
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) {}
        })
    }

    private fun startEngine(holder: SurfaceHolder, w: Int, h: Int) {
        val e = engine ?: return
        val req = request ?: return
        e.start(this, holder.surface, w, h, req, object : EngineListener {
            override fun onLog(line: String) { synchronized(logTail) { logTail.add(line.trimEnd()); while (logTail.size > 200) logTail.removeFirst() } }
            override fun onCursorModeChange(grabbed: Boolean) { runOnUiThread { controls.grabbed = grabbed; applyPointerCapture(grabbed) } }
            override fun onExit(code: Int, reason: String?) { runOnUiThread { showResult(code, reason, req.logFile) } }
        })
    }

    private fun applyPointerCapture(grab: Boolean) {
        if (Build.VERSION.SDK_INT < 26) return
        if (grab) root.requestPointerCapture() else root.releasePointerCapture()
    }

    private fun fail(message: String) {
        showResult(-1, message, null)
    }

    /** Never pretends: a clean exit just closes; anything else shows the reason and the log tail. */
    private fun showResult(code: Int, reason: String?, logFile: File?) {
        if (code == 0 && reason == null) { finishAndRemoveTask(); Process.killProcess(Process.myPid()); return }
        val tail = buildString {
            synchronized(logTail) { logTail.toList().takeLast(40) }.forEach { appendLine(it) }
            if (logFile != null && logFile.isFile) {
                appendLine("--- ${logFile.name} (last lines) ---")
                logFile.readLines().takeLast(60).forEach { appendLine(it) }
            }
        }
        val title = TextView(this).apply { text = reason ?: "The game stopped."; setTextColor(Color.WHITE); textSize = 18f; setTypeface(null, Typeface.BOLD) }
        val body = TextView(this).apply { text = tail; setTextColor(0xFFCCCCCC.toInt()); textSize = 11f; typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        val btn = Button(this).apply { text = "Back to launcher"; setOnClickListener { finishAndRemoveTask(); Process.killProcess(Process.myPid()) } }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(48, 48, 48, 48); setBackgroundColor(0xEE0E1311.toInt())
            addView(title); addView(ScrollView(this@GameActivity).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f)); addView(btn)
        }
        root.addView(col, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
    }

    // ---- hardware keyboard / mouse / pointer capture ------------------------------------------------------
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val e = engine ?: return super.onKeyDown(keyCode, event)
        if (keyCode == KeyEvent.KEYCODE_BACK) { e.key(FCLKeycodes.KEY_ESC, 0, true); return true }
        if (event.source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD) return super.onKeyDown(keyCode, event) // controllers: not implemented
        val fcl = AndroidKeycodeMap.convertKeycode(keyCode)
        e.key(fcl, event.unicodeChar, true)
        if (event.unicodeChar != 0 && !event.isCtrlPressed) e.typedChar(event.unicodeChar.toChar())
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val e = engine ?: return super.onKeyUp(keyCode, event)
        if (keyCode == KeyEvent.KEYCODE_BACK) { e.key(FCLKeycodes.KEY_ESC, 0, false); return true }
        if (event.source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD) return super.onKeyUp(keyCode, event)
        e.key(AndroidKeycodeMap.convertKeycode(keyCode), event.unicodeChar, false)
        return true
    }

    private var lastButtons = 0
    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        val e = engine ?: return super.dispatchGenericMotionEvent(ev)
        if (ev.isFromSource(InputDevice.SOURCE_MOUSE) || ev.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE)) {
            if (ev.actionMasked == MotionEvent.ACTION_SCROLL) { e.scroll(ev.getAxisValue(MotionEvent.AXIS_VSCROLL) > 0); return true }
            if (Build.VERSION.SDK_INT >= 26 && ev.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE)) { e.lookDelta(ev.x, ev.y); return true }
            e.pointer(ev.x, ev.y); trackButtons(e, ev.buttonState); return true
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val e = engine
        if (e != null && ev.isFromSource(InputDevice.SOURCE_MOUSE)) {
            e.pointer(ev.x, ev.y); trackButtons(e, ev.buttonState); return true
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun trackButtons(e: FclEngine, state: Int) {
        val changed = state xor lastButtons
        if (changed and MotionEvent.BUTTON_PRIMARY != 0) e.mouseButton(true, state and MotionEvent.BUTTON_PRIMARY != 0)
        if (changed and MotionEvent.BUTTON_SECONDARY != 0) e.mouseButton(false, state and MotionEvent.BUTTON_SECONDARY != 0)
        lastButtons = state
    }

    companion object {
        const val EXTRA_PLAN = "plan"
        const val EXTRA_INSTANCE = "instance"
    }
}
