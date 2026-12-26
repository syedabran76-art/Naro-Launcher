package com.narostudios.launcher.launcher.engine

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.narostudios.engine.input.ControlAction
import com.narostudios.engine.input.ControlLayoutProfile
import com.narostudios.engine.input.GlfwKeycodes
import com.narostudios.engine.input.KeycodeMapper
import com.narostudios.engine.input.TouchControlsView
import com.narostudios.engine.launch.LaunchListener
import com.narostudios.engine.launch.LaunchPipelineStep
import com.narostudios.engine.rendering.RendererBackend
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import com.narostudios.launcher.GameSessionHolder
import com.narostudios.launcher.MainActivity
import com.narostudios.launcher.NaroApp
import com.narostudios.launcher.core.LauncherPaths
import com.narostudios.launcher.diag.NaroLog
import com.narostudios.launcher.diag.ReportExport
import com.narostudios.launcher.diag.SessionMeta
import com.narostudios.launcher.diag.SessionState
import com.narostudios.launcher.diag.SessionStatus
import com.narostudios.launcher.diag.SessionTracker
import com.narostudios.launcher.diag.Severity
import com.narostudios.launcher.diag.Stage
import com.narostudios.launcher.diag.StageDetector
import com.narostudios.launcher.diag.StageStatus
import com.narostudios.launcher.diag.StdoutWatcher
import com.narostudios.launcher.launcher.versions.NaroJson
import com.narostudios.launcher.ui.logs.ConsoleLine
import com.narostudios.launcher.ui.logs.LaunchConsoleOverlay
import com.narostudios.launcher.ui.logs.LiveConsoleBuffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Isolated `:game` process activity hosting NARO ENGINE's render surface,
 * live streaming launch console, customizable touch controls, virtual keyboard, gamepad input, performance HUD, and crash isolation.
 */
class GameActivity : ComponentActivity() {
    private var started = false
    private val exited = AtomicBoolean(false)
    private lateinit var controls: TouchControlsView
    private lateinit var surfaceView: SurfaceView
    private lateinit var root: FrameLayout
    private lateinit var hud: TextView
    private lateinit var perfHud: TextView
    private lateinit var menuOverlay: LinearLayout
    private lateinit var hudEditBar: LinearLayout
    private val ui = Handler(Looper.getMainLooper())
    private var sessionId: String = ""
    private var instanceId: String = ""
    private var watcher: StdoutWatcher? = null
    private var lastStallReported: Stage? = null
    private var plan: LaunchPlan? = null
    private var sessionMeta: SessionMeta? = null
    private var resolutionScale = 1.0f
    private var showPerfHud = false
    private var lastButtons = 0
    private var stickW = false; private var stickS = false; private var stickA = false; private var stickD = false
    private var stickRx = 0f; private var stickRy = 0f
    private var stickLookRunning = false
    private val gamepadToggledKeys = mutableSetOf<Int>()
    private lateinit var imeInputView: View

    private val consoleBuffer = LiveConsoleBuffer(maxLines = 2000)
    private val consoleLines = mutableStateListOf<ConsoleLine>()
    private var consoleSessionState by mutableStateOf<SessionState?>(null)
    private var consoleMinimized by mutableStateOf(false)
    private var consoleExited by mutableStateOf(false)

    private val container get() = (application as NaroApp).container
    private val engine get() = container.naroEngine

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        if (Build.VERSION.SDK_INT >= 26) {
            root.setOnCapturedPointerListener { _, ev ->
                val b = engine.launchPipeline.inputBridge() ?: return@setOnCapturedPointerListener false
                when (ev.actionMasked) {
                    MotionEvent.ACTION_MOVE -> {
                        val dx = ev.getAxisValue(MotionEvent.AXIS_X)
                        val dy = ev.getAxisValue(MotionEvent.AXIS_Y)
                        if (dx != 0f || dy != 0f) b.nativePushLookDelta(dx, dy)
                    }
                    MotionEvent.ACTION_SCROLL -> {
                        b.nativePushScroll(0f, ev.getAxisValue(MotionEvent.AXIS_VSCROLL))
                    }
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP,
                    MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE -> {
                        trackButtons(ev.buttonState)
                    }
                }
                true
            }
        }
        setContentView(root, ViewGroup.LayoutParams(-1, -1))

        val planPath = intent.getStringExtra(EXTRA_PLAN)
        val inst = intent.getStringExtra(EXTRA_INSTANCE)
        val sid = intent.getStringExtra(EXTRA_SESSION)
        if (planPath == null || inst == null || sid == null) {
            NaroLog.e("Game", "GameActivity started without launch data")
            return failEarly(sid, "Missing launch data.")
        }
        sessionId = sid; instanceId = inst
        GameSessionHolder.sessionId = sid
        NaroLog.attachSession(container.sessions.sessionLog(sid))
        container.sessions.meta(sid)?.let {
            val updated = it.copy(gamePid = Process.myPid())
            container.sessions.updateMeta(updated)
            sessionMeta = updated
        }
        consoleSessionState = SessionTracker.derive(container.sessions.events(sid))
        NaroLog.i("Game", "GameActivity created in process ${Process.myPid()} for session $sid")

        val planFile = File(planPath)
        if (!planFile.isFile && (savedInstanceState != null || container.sessions.result(sid) != null)) {
            NaroLog.i("Game", "Skipping GameActivity restart for already-finished session $sid")
            finish()
            return
        }
        val decodedPlan = try {
            NaroJson.decodeFromString(LaunchPlan.serializer(), planFile.readText())
        } catch (e: Exception) {
            NaroLog.e("Game", "Launch plan unreadable", e)
            return failEarly(sid, "Launch plan unreadable: ${e.message}")
        } finally {
            runCatching { if (planFile.isFile) planFile.delete() }
        }
        plan = decodedPlan
        resolutionScale = decodedPlan.resolutionScale.coerceIn(0.25f, 1.0f)

        val appSettings = runBlocking { container.settings.settings.first() }
        showPerfHud = appSettings.showPerformanceHud
        val savedLayout = engine.controls.load(appSettings.selectedControlLayout).copy(
            sensitivity = appSettings.touchSensitivity,
            opacity = appSettings.controlsOpacity,
            scale = appSettings.controlsScale,
            showHotbar = appSettings.showHotbar,
        )

        surfaceView = SurfaceView(this)
        root.addView(surfaceView, FrameLayout.LayoutParams(-1, -1))

        imeInputView = object : View(this) {
            override fun onCheckIsTextEditor(): Boolean = true
            override fun onCreateInputConnection(outAttrs: android.view.inputmethod.EditorInfo): android.view.inputmethod.InputConnection {
                outAttrs.imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI or android.view.inputmethod.EditorInfo.IME_ACTION_SEND
                outAttrs.inputType = android.text.InputType.TYPE_CLASS_TEXT
                return object : android.view.inputmethod.BaseInputConnection(this, false) {
                    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                        val b = engine.launchPipeline.inputBridge()
                        if (b != null && text != null) {
                            var i = 0
                            while (i < text.length) {
                                val cp = Character.codePointAt(text, i)
                                b.nativePushChar(cp)
                                i += Character.charCount(cp)
                            }
                        }
                        return true
                    }
                    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                        val b = engine.launchPipeline.inputBridge()
                        if (b != null && beforeLength > 0) {
                            repeat(beforeLength) {
                                b.nativePushKey(GlfwKeycodes.KEY_BACKSPACE, 0, true)
                                b.nativePushKey(GlfwKeycodes.KEY_BACKSPACE, 0, false)
                            }
                        }
                        return true
                    }
                    override fun sendKeyEvent(event: KeyEvent): Boolean {
                        if (event.action == KeyEvent.ACTION_DOWN) return onKeyDown(event.keyCode, event)
                        if (event.action == KeyEvent.ACTION_UP) return onKeyUp(event.keyCode, event)
                        return super.sendKeyEvent(event)
                    }
                }
            }
        }.apply {
            isFocusable = true
            isFocusableInTouchMode = true
        }
        root.addView(imeInputView, FrameLayout.LayoutParams(1, 1))

        controls = TouchControlsView(
            context = this,
            bridgeProvider = { engine.launchPipeline.inputBridge() },
            onProfileChanged = { updated -> engine.controls.save(updated) },
        ).apply {
            profile = savedLayout
            pointerScale = resolutionScale
            onOpenKeyboard = {
                imeInputView.requestFocus()
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(imeInputView, InputMethodManager.SHOW_IMPLICIT)
            }
        }
        root.addView(controls, FrameLayout.LayoutParams(-1, -1))

        hud = TextView(this).apply {
            setTextColor(0xCCFFFFFF.toInt()); textSize = 11f; typeface = Typeface.MONOSPACE
            setPadding(24, 12, 24, 12); setBackgroundColor(0x88000000.toInt())
            visibility = View.GONE
        }
        root.addView(hud, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))

        perfHud = TextView(this).apply {
            setTextColor(0xFF9FFFCB.toInt()); textSize = 10f; typeface = Typeface.MONOSPACE
            setPadding(16, 8, 16, 8); setBackgroundColor(0x88000000.toInt())
            visibility = if (showPerfHud) View.VISIBLE else View.GONE
        }
        root.addView(perfHud, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = 92
        })

        val menuBtn = Button(this).apply {
            text = "⚙"
            textSize = 16f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(0xAA181818.toInt())
            setPadding(22, 4, 22, 4)
            setOnClickListener { toggleMenu() }
        }
        root.addView(menuBtn, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = 10
        })

        val consoleView = ComposeView(this).apply {
            setContent {
                LaunchConsoleOverlay(
                    meta = sessionMeta,
                    rendererName = plan?.renderer ?: "mobileglues",
                    javaMajor = plan?.javaOverride ?: plan?.javaMajor ?: 21,
                    sessionState = consoleSessionState,
                    lines = consoleLines,
                    minimized = consoleMinimized,
                    exited = consoleExited,
                    onToggleMinimize = { consoleMinimized = !consoleMinimized },
                    onCopyLogs = { txt ->
                        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("NARO Launch Console", txt))
                        Toast.makeText(this@GameActivity, "Copied console logs", Toast.LENGTH_SHORT).show()
                    },
                    onExportLogs = { txt ->
                        CoroutineScope(Dispatchers.Main).launch {
                            ReportExport.shareText(this@GameActivity, ReportExport.fileName("naro-live-console"), txt)
                        }
                    },
                    onCancelLaunch = {
                        if (exited.get()) leave(null)
                        else forceQuitAndLeave("Cancelled by user from launch console")
                    },
                )
            }
        }
        root.addView(consoleView, FrameLayout.LayoutParams(-1, -1))

        menuOverlay = buildInGameMenu()
        menuOverlay.visibility = View.GONE
        root.addView(menuOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))

        hudEditBar = buildHudEditBar()
        hudEditBar.visibility = View.GONE
        root.addView(hudEditBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) { NaroLog.d("Surface", "surfaceCreated") }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
                val baseW = if (surfaceView.width > 0) surfaceView.width else w
                val baseH = if (surfaceView.height > 0) surfaceView.height else h
                val scaledW = (baseW * resolutionScale).toInt().coerceAtLeast(320)
                val scaledH = (baseH * resolutionScale).toInt().coerceAtLeast(240)
                if (resolutionScale < 0.99f && (w != scaledW || h != scaledH)) {
                    holder.setFixedSize(scaledW, scaledH)
                }
                NaroLog.d("Surface", "surfaceChanged ${w}x$h (view ${baseW}x$baseH -> render ${scaledW}x$scaledH) started=$started")
                if (!started) {
                    started = true
                    startEngine(holder, scaledW, scaledH, decodedPlan)
                } else {
                    engine.launchPipeline.inputBridge()?.nativeAttachSurface(holder.surface, scaledW, scaledH)
                }
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                NaroLog.w("Surface", "surfaceDestroyed")
                engine.launchPipeline.inputBridge()?.nativeDetachSurface()
            }
        })
        ui.postDelayed(watchdog, 2000)
    }

    private fun forceQuitAndLeave(reason: String) {
        if (exited.compareAndSet(false, true)) {
            NaroLog.i("Game", "Force quitting game process: $reason")
            engine.logger.removeListener(engineLogListener)
            ui.removeCallbacks(watchdog)
            ui.removeCallbacks(stickLookRunnable)
            watcher?.stop()
            engine.stopGame()
            if (sessionId.isNotEmpty()) {
                val state = container.sessions.state(sessionId)
                val jvmRan = state.stages.first { it.stage == Stage.START_JVM }.status == StageStatus.COMPLETED
                val status = if (jvmRan) SessionStatus.CRASHED else SessionStatus.FAILED
                container.crashReporter.finalize(sessionId, status, -1, reason, null, null)
            }
            NaroLog.flush()
        }
        leave(null)
    }

    private fun toggleMenu() {
        menuOverlay.visibility = if (menuOverlay.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    private fun buildInGameMenu(): LinearLayout {
        fun mkBtn(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label; isAllCaps = false; setTextColor(Color.WHITE); setBackgroundColor(0xFF282828.toInt())
            textSize = 13f
            setPadding(24, 12, 24, 12)
            setOnClickListener { onClick() }
        }
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 18, 20, 18)
            addView(TextView(this@GameActivity).apply {
                text = "Game Menu"
                gravity = Gravity.CENTER_HORIZONTAL
                setTextColor(Color.WHITE); textSize = 15f; setTypeface(null, Typeface.BOLD)
                setPadding(0, 0, 0, 12)
            })
            addView(TextView(this@GameActivity).apply {
                text = "Debug"
                setTextColor(Color.LTGRAY); textSize = 12f; setTypeface(null, Typeface.BOLD)
                setPadding(0, 4, 0, 6)
            })
            addView(mkBtn("Force Close") {
                forceQuitAndLeave("Terminated by user from Game Menu")
            })
            addView(mkBtn("Log Output") {
                consoleMinimized = false
                toggleMenu()
            })
            addView(mkBtn("Send Custom Key Code") {
                toggleMenu()
                showCustomKeyDialog()
            })
            addView(TextView(this@GameActivity).apply {
                text = "Controls & HUD"
                setTextColor(Color.LTGRAY); textSize = 12f; setTypeface(null, Typeface.BOLD)
                setPadding(0, 12, 0, 6)
            })
            addView(mkBtn("Toggle Touch Controls") {
                controls.controlsVisible = !controls.controlsVisible; toggleMenu()
            })
            addView(mkBtn("Edit Control HUD") {
                controls.editMode = !controls.editMode
                controls.controlsVisible = true
                hudEditBar.visibility = if (controls.editMode) View.VISIBLE else View.GONE
                toggleMenu()
            })
            addView(mkBtn("Switch Control Layout") {
                toggleMenu()
                showSwitchLayoutDialog()
            })
            addView(mkBtn("Game Files (In-Game)") {
                toggleMenu()
                showInGameFileManager(LauncherPaths(this@GameActivity).instanceDir(instanceId))
            })
            addView(mkBtn("Reset Control Layout") {
                val def = ControlLayoutProfile(name = controls.profile.name)
                controls.profile = def
                engine.controls.save(def)
                toggleMenu()
            })
            addView(mkBtn("Virtual Keyboard (IME)") {
                toggleMenu()
                imeInputView.requestFocus()
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(imeInputView, InputMethodManager.SHOW_IMPLICIT)
            })
            addView(TextView(this@GameActivity).apply { text = "Touch Sensitivity"; setTextColor(Color.LTGRAY); textSize = 11f })
            addView(SeekBar(this@GameActivity).apply {
                max = 280
                progress = ((controls.profile.sensitivity - 0.2f) * 100f).toInt().coerceIn(0, 280)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                        if (fromUser) {
                            val updated = controls.profile.copy(sensitivity = 0.2f + p / 100f)
                            controls.profile = updated
                            engine.controls.save(updated)
                        }
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            })
            addView(CheckBox(this@GameActivity).apply {
                text = "Real-time Memory Info Display"
                setTextColor(Color.WHITE)
                isChecked = showPerfHud
                setOnCheckedChangeListener { _, checked ->
                    showPerfHud = checked
                    perfHud.visibility = if (checked) View.VISIBLE else View.GONE
                }
            })
            addView(CheckBox(this@GameActivity).apply {
                text = "Virtual Joystick (8-Way)"
                setTextColor(Color.WHITE)
                isChecked = controls.profile.useVirtualJoystick
                setOnCheckedChangeListener { _, checked ->
                    val updated = controls.profile.copy(useVirtualJoystick = checked)
                    controls.profile = updated
                    engine.controls.save(updated)
                }
            })
            addView(CheckBox(this@GameActivity).apply {
                text = "Virtual Mouse Pointer"
                setTextColor(Color.WHITE)
                isChecked = controls.profile.virtualMouseMode
                setOnCheckedChangeListener { _, checked ->
                    val updated = controls.profile.copy(virtualMouseMode = checked)
                    controls.profile = updated
                    engine.controls.save(updated)
                }
            })
            addView(mkBtn("Resume Game") { toggleMenu() })
        }
        val scroll = android.widget.ScrollView(this).apply {
            addView(inner)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xEE181818.toInt())
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    private fun showCustomKeyDialog() {
        val keys = listOf(
            "ESC" to GlfwKeycodes.KEY_ESCAPE,
            "F1 (Hide HUD)" to GlfwKeycodes.KEY_F1,
            "F2 (Screenshot)" to GlfwKeycodes.KEY_F2,
            "F3 (Debug)" to GlfwKeycodes.KEY_F3,
            "F5 (Perspective)" to GlfwKeycodes.KEY_F5,
            "F11 (Fullscreen)" to GlfwKeycodes.KEY_F11,
            "TAB" to GlfwKeycodes.KEY_TAB,
            "T (Chat)" to GlfwKeycodes.KEY_T,
            "E (Inventory)" to GlfwKeycodes.KEY_E,
            "Q (Drop)" to GlfwKeycodes.KEY_Q,
        )
        android.app.AlertDialog.Builder(this)
            .setTitle("Send Custom Key Code")
            .setItems(keys.map { it.first }.toTypedArray()) { _, which ->
                val code = keys[which].second
                engine.launchPipeline.inputBridge()?.let { b ->
                    b.nativePushKey(code, 0, true)
                    b.nativePushKey(code, 0, false)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun buildHudEditBar(): LinearLayout {
        fun barBtn(label: String, accent: Boolean = false, onClick: () -> Unit) = Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            setTextColor(Color.WHITE)
            setBackgroundColor(if (accent) 0xFFE65100.toInt() else 0xEE1F2823.toInt())
            setPadding(18, 8, 18, 8)
            setOnClickListener { onClick() }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xDD101513.toInt())
            setPadding(12, 8, 12, 8)
            addView(barBtn("Joystick") {
                val updated = controls.profile.copy(useVirtualJoystick = !controls.profile.useVirtualJoystick)
                controls.profile = updated
                engine.controls.save(updated)
            })
            addView(barBtn("Hotbar") {
                val updated = controls.profile.copy(showHotbar = !controls.profile.showHotbar)
                controls.profile = updated
                engine.controls.save(updated)
            })
            addView(barBtn("+ F3") {
                val btn = com.narostudios.engine.input.ControlButtonSpec(
                    id = "btn_f3_${System.currentTimeMillis()}",
                    label = "F3",
                    action = com.narostudios.engine.input.ControlAction.Key(GlfwKeycodes.KEY_F3),
                    normX = 0.5f,
                    normY = 0.25f,
                    widthDp = 52f,
                    heightDp = 42f,
                )
                val updated = controls.profile.copy(buttons = controls.profile.buttons + btn)
                controls.profile = updated
                engine.controls.save(updated)
            })
            addView(barBtn("Reset") {
                val def = ControlLayoutProfile(name = controls.profile.name)
                controls.profile = def
                engine.controls.save(def)
            })
            addView(barBtn("Save & Done", accent = true) {
                engine.controls.save(controls.profile)
                controls.editMode = false
                hudEditBar.visibility = View.GONE
            })
        }
    }

    private fun showSwitchLayoutDialog() {
        val profiles = engine.controls.listProfiles()
        val currentIdx = profiles.indexOf(controls.profile.name).coerceAtLeast(0)
        android.app.AlertDialog.Builder(this)
            .setTitle("Switch Control Layout")
            .setSingleChoiceItems(profiles.toTypedArray(), currentIdx) { dialog, which ->
                val chosen = profiles[which]
                val loaded = engine.controls.load(chosen).copy(
                    sensitivity = controls.profile.sensitivity,
                    opacity = controls.profile.opacity,
                    scale = controls.profile.scale,
                    showHotbar = controls.profile.showHotbar,
                )
                controls.profile = loaded
                CoroutineScope(Dispatchers.IO).launch { container.settings.setControlLayout(chosen) }
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showInGameFileManager(dir: File) {
        val rootDir = LauncherPaths(this).gameRoot
        val entries = dir.listFiles()
            ?.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
            .orEmpty()
        val labels = entries.map { f ->
            if (f.isDirectory) "[DIR] ${f.name}/" else "${f.name} (${f.length() / 1024} KB)"
        }.toTypedArray()

        val builder = android.app.AlertDialog.Builder(this)
            .setTitle(dir.name.ifEmpty { "Game Files" })
        if (entries.isEmpty()) {
            builder.setMessage("Empty folder:\n${dir.absolutePath}")
        } else {
            builder.setItems(labels) { _, which ->
                val f = entries[which]
                if (f.isDirectory) {
                    showInGameFileManager(f)
                } else {
                    val preview = if (f.length() <= 256 * 1024 && f.extension.lowercase() in setOf("txt", "log", "json", "cfg", "toml", "properties", "yml")) {
                        runCatching { f.readText().take(4000) }.getOrElse { f.absolutePath }
                    } else {
                        "Path: ${f.absolutePath}\nSize: ${f.length()} bytes"
                    }
                    android.app.AlertDialog.Builder(this)
                        .setTitle(f.name)
                        .setMessage(preview)
                        .setPositiveButton("Back") { _, _ -> showInGameFileManager(dir) }
                        .setNeutralButton("Delete") { _, _ ->
                            f.delete()
                            showInGameFileManager(dir)
                        }
                        .show()
                }
            }
        }
        if (dir.canonicalPath != rootDir.canonicalPath && dir.parentFile != null) {
            builder.setNeutralButton("Up") { _, _ -> showInGameFileManager(dir.parentFile ?: rootDir) }
        }
        builder.setNegativeButton("Main Dir") { _, _ -> showInGameFileManager(rootDir) }
        builder.setPositiveButton("Close", null)
        builder.show()
    }

    private val watchdog = object : Runnable {
        override fun run() {
            if (exited.get() || sessionId.isEmpty()) return
            val state = SessionTracker.derive(container.sessions.events(sessionId))
            consoleSessionState = state
            if (state.launched && !consoleMinimized) {
                consoleMinimized = true
            }
            val stalled = SessionTracker.stalled(state, System.currentTimeMillis())
            if (stalled != null && stalled != lastStallReported) {
                lastStallReported = stalled
                NaroLog.w("Watchdog", "Stage '${stalled.label}' has made no progress for over ${stalled.timeoutSec}s")
            }
            if (showPerfHud) {
                val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
                val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
                val usedMb = (mi.totalMem - mi.availMem) / 1_048_576
                val totalMb = mi.totalMem / 1_048_576
                perfHud.text = "NARO HUD | ${plan?.renderer ?: "gles"} | ${(resolutionScale * 100).toInt()}% | RAM ${usedMb}/${totalMb}MB"
            }
            ui.postDelayed(this, 1000)
        }
    }

    private val terminateReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            if (intent?.action == GameForegroundService.ACTION_TERMINATE_BROADCAST) {
                forceQuitAndLeave("Terminated from notification")
            }
        }
    }
    private var terminateReceiverRegistered = false

    private fun startEngine(holder: SurfaceHolder, w: Int, h: Int, appPlan: LaunchPlan) {
        if (!terminateReceiverRegistered) {
            val filter = android.content.IntentFilter(GameForegroundService.ACTION_TERMINATE_BROADCAST)
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(terminateReceiver, filter, RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(terminateReceiver, filter)
            }
            terminateReceiverRegistered = true
        }
        val gameLabel = sessionMeta?.let { "${it.instanceName} (${it.baseVersion})" } ?: "Minecraft"
        GameForegroundService.start(this, gameLabel)
        val sessions = container.sessions
        val logFile = sessions.gameOutput(sessionId)
        val gameDir = LauncherPaths(this).instanceDir(instanceId)
        val enginePlan = com.narostudios.engine.launch.LaunchPlan(
            javaMajor = appPlan.javaMajor,
            mainClass = appPlan.mainClass,
            jvmArgs = appPlan.jvmArgs,
            gameArgs = appPlan.gameArgs,
            classpath = appPlan.classpath,
            unresolvedVariables = appPlan.unresolvedVariables,
            renderer = RendererBackend.fromId(appPlan.renderer),
            selectedRendererId = appPlan.renderer,
            resolutionScale = appPlan.resolutionScale,
            javaOverride = appPlan.javaOverride,
        )

        watcher = StdoutWatcher(
            logFile,
            onLine = { line -> onGameLine(line) },
            onFirstOutput = {
                sessions.appendStage(sessionId, Stage.START_JVM, StageStatus.COMPLETED, "JVM produced output")
                sessions.appendStage(sessionId, Stage.INIT_MINECRAFT, StageStatus.STARTED, "Bootstrapping Minecraft")
                val updated = SessionTracker.derive(sessions.events(sessionId))
                ui.post { consoleSessionState = updated }
            },
        ).also { it.start() }

        sessions.appendStage(sessionId, Stage.INIT_NARO_ENGINE, StageStatus.STARTED, "Attaching surface ${w}x$h")
        consoleSessionState = SessionTracker.derive(sessions.events(sessionId))
        engine.logger.addListener(engineLogListener)
        engine.startGame(
            surface = holder.surface,
            widthPx = w,
            heightPx = h,
            gameDir = gameDir,
            logFile = logFile,
            plan = enginePlan,
            listener = object : LaunchListener {
                override fun onStep(step: LaunchPipelineStep) {
                    when (step) {
                        LaunchPipelineStep.CONFIGURE_ENV ->
                            sessions.appendStage(sessionId, Stage.INIT_NARO_ENGINE, StageStatus.COMPLETED, step.label)
                        LaunchPipelineStep.START_PROCESS ->
                            sessions.appendStage(sessionId, Stage.START_JVM, StageStatus.STARTED, step.label)
                        else -> Unit
                    }
                    val updated = SessionTracker.derive(sessions.events(sessionId))
                    ui.post { consoleSessionState = updated }
                }
                override fun onCursorModeChanged(grabbed: Boolean) {
                    runOnUiThread { controls.grabbed = grabbed; applyPointerCapture(grabbed) }
                }
                override fun onExit(code: Int, reason: String?) { handleExit(code, reason) }
            },
        )
    }

    private val consoleBatchLock = Any()
    private val pendingConsoleLines = ArrayDeque<ConsoleLine>(64)
    private var pendingSessionState: SessionState? = null
    private val consoleFlushScheduled = java.util.concurrent.atomic.AtomicBoolean(false)

    private val flushConsoleRunnable = Runnable {
        consoleFlushScheduled.set(false)
        val batch: List<ConsoleLine>
        val nextState: SessionState?
        synchronized(consoleBatchLock) {
            batch = if (pendingConsoleLines.isEmpty()) emptyList() else ArrayList(pendingConsoleLines)
            pendingConsoleLines.clear()
            nextState = pendingSessionState
            pendingSessionState = null
        }
        if (batch.isNotEmpty()) {
            val overflow = (consoleLines.size + batch.size) - consoleBuffer.maxLines
            if (overflow > 0) {
                val drop = overflow.coerceAtMost(consoleLines.size)
                repeat(drop) { consoleLines.removeAt(0) }
            }
            consoleLines.addAll(batch.takeLast(consoleBuffer.maxLines))
        }
        if (nextState != null) {
            consoleSessionState = nextState
            if (nextState.launched) {
                consoleMinimized = true
            }
        }
    }

    private fun enqueueConsoleUpdate(entry: ConsoleLine, updatedState: SessionState? = null) {
        synchronized(consoleBatchLock) {
            if (pendingConsoleLines.size >= consoleBuffer.maxLines) pendingConsoleLines.removeFirst()
            pendingConsoleLines.addLast(entry)
            if (updatedState != null) pendingSessionState = updatedState
        }
        if (consoleFlushScheduled.compareAndSet(false, true)) {
            ui.postDelayed(flushConsoleRunnable, 60L)
        }
    }

    private fun onGameLine(line: String) {
        val sev = LiveConsoleBuffer.classifySeverity(line)
        val entry = consoleBuffer.append(line, sev)
        NaroLog.log(sev, "Minecraft", line)
        val hit = StageDetector.onLine(line)
        if (hit != null) {
            container.sessions.appendStage(sessionId, hit.stage, hit.status, hit.detail)
        }
        val updatedState = if (hit != null) SessionTracker.derive(container.sessions.events(sessionId)) else null
        enqueueConsoleUpdate(entry, updatedState)
    }

    private val engineLogListener: (com.narostudios.engine.logging.EngineLogEntry) -> Unit = { entry ->
        val sev = when (entry.level) {
            com.narostudios.engine.logging.LogLevel.DEBUG -> Severity.DEBUG
            com.narostudios.engine.logging.LogLevel.INFO -> Severity.INFO
            com.narostudios.engine.logging.LogLevel.WARN -> Severity.WARNING
            com.narostudios.engine.logging.LogLevel.ERROR -> Severity.ERROR
        }
        NaroLog.log(sev, entry.tag, entry.message)
        val line = consoleBuffer.append("[${entry.tag}] ${entry.message}", sev)
        enqueueConsoleUpdate(line)
    }

    private fun handleExit(code: Int, reason: String?) {
        if (!exited.compareAndSet(false, true)) return
        ui.post(flushConsoleRunnable)
        NaroLog.i("Game", "Engine reported exit: code=$code reason=${reason ?: "none"}")
        engine.logger.removeListener(engineLogListener)
        val finalizeThread = Thread({
            watcher?.stop()
            val state = container.sessions.state(sessionId)
            val jvmRan = state.stages.first { it.stage == Stage.START_JVM }.status == StageStatus.COMPLETED
            val (status, why) = when {
                code == 0 && state.launched -> SessionStatus.SUCCESS to null
                code == 0 -> SessionStatus.FAILED to "The game exited normally before finishing loading."
                jvmRan -> SessionStatus.CRASHED to (reason ?: "The game exited with code $code")
                else -> SessionStatus.FAILED to (reason ?: "The game failed to start (exit code $code)")
            }
            container.crashReporter.finalize(sessionId, status, code, why, null, null)
            NaroLog.flush()
            runOnUiThread {
                consoleExited = true
                consoleSessionState = state
                ui.removeCallbacks(watchdog)
                if (status == SessionStatus.SUCCESS) leave(null) else showResult()
            }
        }, "naro-finalize")
        finalizeThread.start()
        // Wait up to 2.5s so crash report + NaroLog are flushed to disk before native nominal_exit calls System.exit(0)
        try {
            finalizeThread.join(2500)
        } catch (_: InterruptedException) {
        }
    }

    private fun applyPointerCapture(grab: Boolean) {
        if (Build.VERSION.SDK_INT < 26) return
        if (grab) root.requestPointerCapture() else root.releasePointerCapture()
    }

    private fun failEarly(sid: String?, message: String) {
        if (sid != null) {
            sessionId = sid
            exited.set(true)
            container.crashReporter.finalize(sid, SessionStatus.FAILED, null, message, null, null)
        }
        showResult(message)
    }

    private fun showResult(fallbackMessage: String? = null) {
        val sessions = container.sessions
        val result = if (sessionId.isNotEmpty()) sessions.result(sessionId) else null
        val report = if (sessionId.isNotEmpty() && sessions.crashReport(sessionId).isFile) sessions.crashReport(sessionId).readText()
        else (fallbackMessage ?: "No report available.")
        val state = if (sessionId.isNotEmpty()) sessions.state(sessionId) else null
        val cause = result?.causeLabel ?: "Unknown"
        val identified = result?.causeIdentified == true
        val title = TextView(this).apply {
            text = when (result?.status) { "CRASHED" -> "The game crashed"; "FAILED" -> "The game could not start"; else -> "The game stopped" }
            setTextColor(Color.WHITE); textSize = 20f; setTypeface(null, Typeface.BOLD)
        }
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
        val body = TextView(this).apply {
            text = report.takeLast(12000); setTextColor(0xFFAAAAAA.toInt()); textSize = 10f
            typeface = Typeface.MONOSPACE; setTextIsSelectable(true)
        }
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
            .putExtra(Intent.EXTRA_SUBJECT, "NARO ENGINE crash report").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share crash report"))
    }

    private fun leave(extra: Pair<String, String>?) {
        NaroLog.i("Game", "Leaving game process (${extra?.first ?: "return"})")
        NaroLog.flush()
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        extra?.let { i.putExtra(it.first, it.second) }
        startActivity(i)
        finishAndRemoveTask()
        ui.postDelayed({ Process.killProcess(Process.myPid()) }, 400)
    }

    override fun onPause() {
        engine.launchPipeline.clearInputQueue()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveSystemBars()
    }

    private fun applyImmersiveSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onDestroy() {
        ui.removeCallbacks(watchdog); watcher?.stop()
        engine.logger.removeListener(engineLogListener)
        if (terminateReceiverRegistered) {
            runCatching { unregisterReceiver(terminateReceiver) }
            terminateReceiverRegistered = false
        }
        GameForegroundService.stop(this)
        engine.stopGame()
        super.onDestroy()
    }

    private val stickLookRunnable = object : Runnable {
        override fun run() {
            if (exited.get() || (abs(stickRx) <= 0.15f && abs(stickRy) <= 0.15f)) {
                stickLookRunning = false
                return
            }
            engine.launchPipeline.inputBridge()?.nativePushLookDelta(
                stickRx * 18f * controls.profile.sensitivity,
                stickRy * 18f * controls.profile.sensitivity,
            )
            ui.postDelayed(this, 16L)
        }
    }

    // ---- Hardware Keyboard, Mouse & Gamepad Input ----------------------------------------------
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val b = engine.launchPipeline.inputBridge() ?: return super.onKeyDown(keyCode, event)
        if (event.source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD) {
            KeycodeMapper.gamepadButtonToAction(keyCode)?.let { dispatchGamepadAction(it, true); return true }
        }
        val glfw = KeycodeMapper.toGlfw(keyCode)
        val hasChar = event.unicodeChar != 0 && !event.isCtrlPressed
        if (glfw == 0 && !hasChar) return super.onKeyDown(keyCode, event)
        if (glfw != 0) b.nativePushKey(glfw, 0, true)
        if (hasChar) b.nativePushChar(event.unicodeChar)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val b = engine.launchPipeline.inputBridge() ?: return super.onKeyUp(keyCode, event)
        if (event.source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD) {
            KeycodeMapper.gamepadButtonToAction(keyCode)?.let { dispatchGamepadAction(it, false); return true }
        }
        val glfw = KeycodeMapper.toGlfw(keyCode)
        if (glfw == 0) return super.onKeyUp(keyCode, event)
        b.nativePushKey(glfw, 0, false)
        return true
    }

    private fun dispatchGamepadAction(action: ControlAction, pressed: Boolean) {
        val b = engine.launchPipeline.inputBridge() ?: return
        when (action) {
            is ControlAction.Key -> b.nativePushKey(action.glfwKeycode, 0, pressed)
            is ControlAction.MultiKey -> {
                val seq = if (pressed) action.keycodes else action.keycodes.asReversed()
                seq.forEach { kc -> b.nativePushKey(kc, 0, pressed) }
            }
            is ControlAction.MouseButton -> b.nativePushMouseButton(action.button, pressed)
            is ControlAction.Scroll -> if (pressed) b.nativePushScroll(0f, action.yDelta)
            is ControlAction.ToggleKey -> if (pressed) {
                val on = gamepadToggledKeys.add(action.glfwKeycode)
                if (!on) gamepadToggledKeys.remove(action.glfwKeycode)
                b.nativePushKey(action.glfwKeycode, 0, on)
            }
            ControlAction.ToggleHud -> if (pressed) controls.controlsVisible = !controls.controlsVisible
            ControlAction.ToggleVirtualMouse -> if (pressed) {
                val updated = controls.profile.copy(virtualMouseMode = !controls.profile.virtualMouseMode)
                controls.profile = updated
                engine.controls.save(updated)
            }
            ControlAction.OpenKeyboard -> if (pressed) {
                imeInputView.requestFocus()
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(imeInputView, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        val b = engine.launchPipeline.inputBridge() ?: return super.dispatchGenericMotionEvent(ev)
        if (ev.isFromSource(InputDevice.SOURCE_MOUSE) || ev.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE)) {
            if (ev.actionMasked == MotionEvent.ACTION_SCROLL) {
                b.nativePushScroll(0f, ev.getAxisValue(MotionEvent.AXIS_VSCROLL))
                return true
            }
            if (Build.VERSION.SDK_INT >= 26 && ev.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE)) {
                b.nativePushLookDelta(ev.x, ev.y); return true
            }
            b.nativePushPointer(ev.x * resolutionScale, ev.y * resolutionScale); trackButtons(ev.buttonState); return true
        }
        if (ev.isFromSource(InputDevice.SOURCE_JOYSTICK) && ev.action == MotionEvent.ACTION_MOVE) {
            val lx = ev.getAxisValue(MotionEvent.AXIS_X)
            val ly = ev.getAxisValue(MotionEvent.AXIS_Y)
            updateStickKey(GlfwKeycodes.KEY_A, lx < -0.35f, stickA) { stickA = it }
            updateStickKey(GlfwKeycodes.KEY_D, lx > 0.35f, stickD) { stickD = it }
            updateStickKey(GlfwKeycodes.KEY_W, ly < -0.35f, stickW) { stickW = it }
            updateStickKey(GlfwKeycodes.KEY_S, ly > 0.35f, stickS) { stickS = it }

            stickRx = ev.getAxisValue(MotionEvent.AXIS_Z)
            stickRy = ev.getAxisValue(MotionEvent.AXIS_RZ)
            if ((abs(stickRx) > 0.15f || abs(stickRy) > 0.15f) && !stickLookRunning) {
                stickLookRunning = true
                ui.post(stickLookRunnable)
            }
            return true
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    private inline fun updateStickKey(key: Int, active: Boolean, prev: Boolean, setPrev: (Boolean) -> Unit) {
        if (active != prev) {
            setPrev(active)
            engine.launchPipeline.inputBridge()?.nativePushKey(key, 0, active)
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val b = engine.launchPipeline.inputBridge()
        if (b != null && ev.isFromSource(InputDevice.SOURCE_MOUSE)) {
            b.nativePushPointer(ev.x * resolutionScale, ev.y * resolutionScale); trackButtons(ev.buttonState); return true
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun trackButtons(state: Int) {
        val b = engine.launchPipeline.inputBridge() ?: return
        val changed = state xor lastButtons
        if (changed and MotionEvent.BUTTON_PRIMARY != 0) b.nativePushMouseButton(GlfwKeycodes.MOUSE_BUTTON_LEFT, state and MotionEvent.BUTTON_PRIMARY != 0)
        if (changed and MotionEvent.BUTTON_SECONDARY != 0) b.nativePushMouseButton(GlfwKeycodes.MOUSE_BUTTON_RIGHT, state and MotionEvent.BUTTON_SECONDARY != 0)
        lastButtons = state
    }

    companion object {
        const val EXTRA_PLAN = "plan"
        const val EXTRA_INSTANCE = "instance"
        const val EXTRA_SESSION = "session"
    }
}
