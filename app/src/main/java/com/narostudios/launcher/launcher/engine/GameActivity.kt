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
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import com.tungsten.fcl.FCLApp
import com.narostudios.engine.EngineStage
import com.narostudios.engine.StageState
import com.narostudios.launcher.GameSessionHolder
import com.narostudios.launcher.MainActivity
import com.narostudios.launcher.NaroApp
import com.narostudios.launcher.diag.CauseAnalysis
import com.narostudios.launcher.diag.NaroLog
import com.narostudios.launcher.diag.SessionStatus
import com.narostudios.launcher.diag.SessionTracker
import com.narostudios.launcher.diag.Severity
import com.narostudios.launcher.diag.Stage
import com.narostudios.launcher.diag.StageDetector
import com.narostudios.launcher.diag.StageStatus
import com.narostudios.launcher.diag.StdoutWatcher
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hosts the render surface in the isolated `:game` process and starts the real engine on it.
 *
 * Process model: a JVM can only be created once per process, so when the game ends (or crashes) this process is
 * killed after the user leaves the result screen. The launcher UI lives in another process and is unaffected.
 * Nothing is reported as started unless a real signal says so (engine callback or Minecraft's own log output),
 * and every failure shows the recorded stage, an identified cause if one exists (otherwise "Unknown") and the log tail.
 */
class GameActivity : ComponentActivity() {
    private var engine: FclEngine? = null
    private var request: EngineLaunchRequest? = null
    private var started = false
    private val exited = AtomicBoolean(false)
    private val logTail = ArrayDeque<String>()
    private lateinit var controls: TouchControlsView
    private lateinit var root: FrameLayout
    private lateinit var hud: TextView
    private val ui = Handler(Looper.getMainLooper())
    private var sessionId: String = ""
    private var instanceId: String = ""
    private var watcher: StdoutWatcher? = null
    private var lastStallReported: Stage? = null

    private val container get() = (application as NaroApp).container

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
        val inst = intent.getStringExtra(EXTRA_INSTANCE)
        val sid = intent.getStringExtra(EXTRA_SESSION)
        if (planPath == null || inst == null || sid == null) { NaroLog.e("Game", "GameActivity started without launch data"); return failEarly(sid, "Missing launch data.") }
        sessionId = sid; instanceId = inst
        GameSessionHolder.sessionId = sid
        NaroLog.attachSession(container.sessions.sessionLog(sid))
        container.sessions.meta(sid)?.let { container.sessions.updateMeta(it.copy(gamePid = Process.myPid())) }
        NaroLog.i("Game", "GameActivity created in process ${Process.myPid()} for session $sid")

        val plan = try { NaroJson.decodeFromString(LaunchPlan.serializer(), File(planPath).readText()) }
        catch (e: Exception) { NaroLog.e("Game", "Launch plan unreadable", e); return failEarly(sid, "Launch plan unreadable: ${e.message}") }
        val paths = LauncherPaths(this)
        val gameDir = paths.instanceDir(instanceId)
        request = EngineLaunchRequest(
            javaMajor = plan.javaMajor, classpath = plan.classpath, mainClass = plan.mainClass,
            jvmArgs = plan.jvmArgs, gameArgs = plan.gameArgs, gameDir = gameDir, logFile = container.sessions.gameOutput(sid),
        )
        engine = FclEngine(this)

        val surfaceView = SurfaceView(this)
        root.addView(surfaceView, FrameLayout.LayoutParams(-1, -1))
        controls = TouchControlsView(this) { engine }
        root.addView(controls, FrameLayout.LayoutParams(-1, -1))
        hud = TextView(this).apply { setTextColor(0xCCFFFFFF.toInt()); textSize = 11f; typeface = Typeface.MONOSPACE; setPadding(24, 12, 24, 12); setBackgroundColor(0x88000000.toInt()); text = "Launch: starting…" }
        root.addView(hud, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) { NaroLog.d("Surface", "surfaceCreated") }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
                NaroLog.d("Surface", "surfaceChanged ${w}x$h format=$format started=$started")
                if (!started) { started = true; startEngine(holder, w, h) } else engine?.windowSize(w, h)
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) { NaroLog.w("Surface", "surfaceDestroyed (game running=${started && !exited.get()})") }
        })
        ui.postDelayed(watchdog, 5000)
    }

    private val watchdog = object : Runnable {
        override fun run() {
            if (exited.get() || sessionId.isEmpty()) return
            val state = SessionTracker.derive(container.sessions.events(sessionId))
            val cur = state.current
            hud.text = if (state.launched) "" else "Launch: ${cur?.label ?: state.lastCompleted?.label?.let { "after $it" } ?: "starting"}"
            hud.visibility = if (state.launched) View.GONE else View.VISIBLE
            val stalled = SessionTracker.stalled(state, System.currentTimeMillis())
            if (stalled != null && stalled != lastStallReported) {
                lastStallReported = stalled
                NaroLog.w("Watchdog", "Stage '${stalled.label}' has made no progress for over ${stalled.timeoutSec}s (launch may be stuck)")
                hud.text = "Launch stage '${stalled.label}' is taking unusually long (> ${stalled.timeoutSec}s). Logs have details."
            }
            ui.postDelayed(this, 5000)
        }
    }

    private fun startEngine(holder: SurfaceHolder, w: Int, h: Int) {
        val e = engine ?: return
        val req = request ?: return
        val sessions = container.sessions
        watcher = StdoutWatcher(req.logFile, onLine = { line -> onGameLine(line) },
            onFirstOutput = { sessions.appendStage(sessionId, Stage.START_JVM, StageStatus.COMPLETED, "JVM produced output") }).also { it.start() }
        e.start(this, holder.surface, w, h, req, object : EngineListener {
            override fun onStage(stage: EngineStage, state: StageState, detail: String?) {
                val s = if (stage == EngineStage.INIT_FCL) Stage.INIT_FCL else Stage.START_JVM
                val st = when (state) { StageState.STARTED -> StageStatus.STARTED; StageState.COMPLETED -> StageStatus.COMPLETED; StageState.FAILED -> StageStatus.FAILED }
                sessions.appendStage(sessionId, s, st, detail)
            }
            override fun onEngineLog(level: String, message: String, t: Throwable?) {
                NaroLog.log(when (level) { "DEBUG" -> Severity.DEBUG; "WARNING" -> Severity.WARNING; "ERROR" -> Severity.ERROR; else -> Severity.INFO }, "Engine", message, t)
            }
            override fun onLog(line: String) {
                NaroLog.d("Bridge", line)
                synchronized(logTail) { logTail.add(line.trimEnd()); while (logTail.size > 200) logTail.removeFirst() }
            }
            override fun onCursorModeChange(grabbed: Boolean) { runOnUiThread { controls.grabbed = grabbed; applyPointerCapture(grabbed) } }
            override fun onExit(code: Int, reason: String?) { handleExit(code, reason) }
        })
    }

    private fun onGameLine(line: String) {
        val sev = when {
            Regex("/(ERROR|FATAL)]|\\bFATAL\\b|^Exception in thread|^\\s+at |Caused by:|\\bError:").containsMatchIn(line) -> Severity.ERROR
            Regex("/WARN]|\\bWARNING\\b").containsMatchIn(line) -> Severity.WARNING
            else -> Severity.INFO
        }
        NaroLog.log(sev, "Minecraft", line)
        StageDetector.onLine(line)?.let { hit -> container.sessions.appendStage(sessionId, hit.stage, hit.status, hit.detail) }
    }

    /** Called once when the JVM returns, the engine fails to start, or the native layer reports exit. */
    private fun handleExit(code: Int, reason: String?) {
        if (!exited.compareAndSet(false, true)) return
        NaroLog.i("Game", "Engine reported exit: code=$code reason=${reason ?: "none"}")
        Thread({
            watcher?.stop()
            val state = container.sessions.state(sessionId)
            val jvmRan = state.stages.first { it.stage == Stage.START_JVM }.status == StageStatus.COMPLETED
            val (status, why) = when {
                code == 0 && state.launched -> SessionStatus.SUCCESS to null
                code == 0 -> SessionStatus.FAILED to "The game exited normally before finishing loading (it never reached 'Game started')."
                jvmRan -> SessionStatus.CRASHED to (reason ?: "The game exited with code $code")
                else -> SessionStatus.FAILED to (reason ?: "The game failed to start (exit code $code)")
            }
            container.crashReporter.finalize(sessionId, status, code, why, null, null)
            NaroLog.flush()
            runOnUiThread {
                ui.removeCallbacks(watchdog)
                if (status == SessionStatus.SUCCESS) leave(null) else showResult()
            }
        }, "naro-finalize").start()
    }

    private fun applyPointerCapture(grab: Boolean) {
        if (Build.VERSION.SDK_INT < 26) return
        if (grab) root.requestPointerCapture() else root.releasePointerCapture()
    }

    private fun failEarly(sid: String?, message: String) {
        if (sid != null) { sessionId = sid; exited.set(true); container.crashReporter.finalize(sid, SessionStatus.FAILED, null, message, null, null) }
        showResult(message)
    }

    /** Result/crash screen. Buttons act on the recorded session; "Retry" and "Return" end this process (a JVM cannot be restarted in-process). */
    private fun showResult(fallbackMessage: String? = null) {
        val sessions = container.sessions
        val result = if (sessionId.isNotEmpty()) sessions.result(sessionId) else null
        val report = if (sessionId.isNotEmpty() && sessions.crashReport(sessionId).isFile) sessions.crashReport(sessionId).readText() else (fallbackMessage ?: "No report available.")
        val state = if (sessionId.isNotEmpty()) sessions.state(sessionId) else null
        val cause = result?.causeLabel ?: "Unknown"
        val identified = result?.causeIdentified == true
        val title = TextView(this).apply { text = when (result?.status) { "CRASHED" -> "The game crashed"; "FAILED" -> "The game could not start"; else -> "The game stopped" }
            setTextColor(Color.WHITE); textSize = 20f; setTypeface(null, Typeface.BOLD) }
        val summary = TextView(this).apply {
            text = buildString {
                appendLine(result?.reason ?: fallbackMessage ?: "No further detail was reported.")
                appendLine()
                appendLine("Last completed stage: ${state?.lastCompleted?.label ?: "none"}")
                state?.failed?.let { appendLine("Failed stage: ${it.stage.label}${it.detail?.let { d -> " - $d" } ?: ""}") }
                    ?: state?.current?.let { appendLine("Stage in progress when it ended: ${it.label}") }
                appendLine("Cause: $cause${if (identified) "" else " (not identified)"}")
            }
            setTextColor(0xFFE0E0E0.toInt()); textSize = 13f
        }
        val body = TextView(this).apply { text = report.takeLast(12000); setTextColor(0xFFAAAAAA.toInt()); textSize = 10f; typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        fun btn(label: String, action: () -> Unit) = Button(this).apply { text = label; isAllCaps = false; setOnClickListener { action() } }
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(btn("View full logs") { leave(MainActivity.EXTRA_OPEN_SESSION to sessionId) })
            addView(btn("Copy details") { (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("NARO crash report", report.take(100_000))) })
            addView(btn("Export report") { shareReport() })
        }
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(btn("Retry launch") { leave(MainActivity.EXTRA_RETRY_INSTANCE to instanceId) })
            addView(btn("Return to launcher") { leave(null) })
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(40, 40, 40, 24); setBackgroundColor(0xF20E1311.toInt())
            addView(title); addView(summary)
            addView(ScrollView(this@GameActivity).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(row1); addView(row2)
        }
        root.addView(col, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
    }

    private fun shareReport() {
        val f = container.sessions.crashReport(sessionId)
        if (!f.isFile) return
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "NARO Launcher crash report").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share crash report"))
    }

    /** Opens the launcher (optionally with an action) and ends this process so the engine/JVM state is fully released. */
    private fun leave(extra: Pair<String, String>?) {
        NaroLog.i("Game", "Leaving game process (${extra?.first ?: "return"})")
        NaroLog.flush()
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        extra?.let { i.putExtra(it.first, it.second) }
        startActivity(i)
        finishAndRemoveTask()
        ui.postDelayed({ Process.killProcess(Process.myPid()) }, 400)
    }

    override fun onDestroy() {
        NaroLog.i("Game", "GameActivity.onDestroy (finishing=$isFinishing, engineExited=${exited.get()})")
        ui.removeCallbacks(watchdog); watcher?.stop()
        FCLApp.detach(this)
        super.onDestroy()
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
        const val EXTRA_SESSION = "session"
    }
}
