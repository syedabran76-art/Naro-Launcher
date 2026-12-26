package com.narostudios.launcher

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.room.Room
import com.narostudios.launcher.core.LauncherPaths
import com.narostudios.launcher.data.db.NaroDatabase
import com.narostudios.launcher.data.security.SecureStore
import com.narostudios.launcher.data.settings.SettingsStore
import com.narostudios.launcher.launcher.InstanceRepository
import com.narostudios.launcher.launcher.accounts.AccountRepository
import com.narostudios.launcher.launcher.accounts.MicrosoftAuth
import com.narostudios.launcher.launcher.customization.MinecraftServices
import com.narostudios.launcher.launcher.customization.SkinRepository
import com.narostudios.launcher.launcher.downloads.DownloadTracker
import com.narostudios.launcher.launcher.downloads.FileDownloader
import com.narostudios.launcher.launcher.engine.LaunchController
import com.narostudios.launcher.launcher.mods.ModManager
import com.narostudios.launcher.launcher.mods.ModrinthRepository
import com.narostudios.launcher.launcher.performance.DeviceProbe
import com.narostudios.launcher.launcher.runtime.JavaRuntimeManager
import com.narostudios.launcher.launcher.versions.VersionInstaller
import com.narostudios.launcher.launcher.versions.VersionRepository
import com.narostudios.launcher.diag.CrashReporter
import com.narostudios.launcher.diag.NaroLog
import com.narostudios.launcher.diag.SessionStatus
import com.narostudios.launcher.diag.SessionStore
import com.narostudios.launcher.network.buildHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class NaroApp : Application() {
    lateinit var container: AppContainer
        private set

    private val startedActivities = java.util.concurrent.atomic.AtomicInteger(0)
    private val watchdogPong = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var watchdogReported = false

    override fun onCreate() {
        super.onCreate()
        val main = isMainProcess()
        val tag = if (main) "main" else "game"
        container = AppContainer(this)
        NaroLog.init(container.logsDir, tag)
        NaroLog.mirror = { e ->
            if (e.component != "Minecraft") {
                android.util.Log.println(
                    when (e.severity) {
                        com.narostudios.launcher.diag.Severity.DEBUG -> android.util.Log.DEBUG
                        com.narostudios.launcher.diag.Severity.INFO -> android.util.Log.INFO
                        com.narostudios.launcher.diag.Severity.WARNING -> android.util.Log.WARN
                        else -> android.util.Log.ERROR
                    },
                    "Naro/${e.component}",
                    e.message,
                )
            }
        }
        val pkg = packageManager.getPackageInfo(packageName, 0)
        NaroLog.i("App", "Process started: $tag (pid ${android.os.Process.myPid()}), NARO ${pkg.versionName}, Android ${Build.VERSION.RELEASE} SDK ${Build.VERSION.SDK_INT}, ${Build.MANUFACTURER} ${Build.MODEL}, ABIs ${Build.SUPPORTED_ABIS.joinToString()}")
        installCrashHandler(tag)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private fun l(a: android.app.Activity, ev: String) = NaroLog.d("Lifecycle", "${a.javaClass.simpleName} $ev")
            override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) = l(a, "created${if (b != null) " (restored)" else ""}")
            override fun onActivityStarted(a: android.app.Activity) {
                if (startedActivities.getAndIncrement() == 0) {
                    watchdogPong.set(android.os.SystemClock.elapsedRealtime())
                    watchdogReported = false
                }
                l(a, "started")
            }
            override fun onActivityResumed(a: android.app.Activity) {
                watchdogPong.set(android.os.SystemClock.elapsedRealtime())
                watchdogReported = false
                l(a, "resumed")
            }
            override fun onActivityPaused(a: android.app.Activity) = l(a, "paused")
            override fun onActivityStopped(a: android.app.Activity) {
                startedActivities.updateAndGet { (it - 1).coerceAtLeast(0) }
                l(a, "stopped")
            }
            override fun onActivitySaveInstanceState(a: android.app.Activity, o: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) = l(a, if (a.isFinishing) "destroyed (finishing)" else "destroyed (recreation or system)")
        })
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_DOWNLOADS, getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_LOW))
        }
        if (main) {
            // Only the launcher process owns download state and session recovery; the isolated :game process must not touch them.
            container.appScope.launch {
                container.db.downloads().failStale()
                logPreviousExit()
                val n = container.crashReporter.recoverDeadSessions()
                if (n > 0) NaroLog.w("Crash", "Recovered $n launch session(s) whose game process ended without a result")
                runCatching {
                    container.naroEngine.lwjgl.installFromAssetsIfNeeded(this@NaroApp)
                }.onFailure { e ->
                    NaroLog.w("LWJGL", "Failed to extract bundled LWJGL 3.3.3 JARs: ${e.message}")
                }
                com.narostudios.launcher.launcher.runtimes.BundledRuntimeExtractor.extractMissing(
                    this@NaroApp,
                    container.naroEngine.runtimes,
                )
            }
            startMainThreadWatchdog()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        when {
            level == TRIM_MEMORY_UI_HIDDEN -> {
                NaroLog.d("Memory", "onTrimMemory level=$level (UI hidden; releasing image cache)")
                clearImageMemoryCache()
            }
            level == TRIM_MEMORY_BACKGROUND -> {
                NaroLog.i("Memory", "onTrimMemory level=$level (background LRU; releasing caches)")
                clearImageMemoryCache()
                NaroLog.flush()
            }
            level > TRIM_MEMORY_BACKGROUND -> {
                NaroLog.w("Memory", "onTrimMemory level=$level (memory pressure; releasing caches)")
                clearImageMemoryCache()
                NaroLog.flush()
            }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        NaroLog.w("Memory", "onLowMemory (releasing caches)")
        clearImageMemoryCache()
        NaroLog.flush()
    }

    private fun clearImageMemoryCache() {
        try {
            coil.Coil.imageLoader(this).memoryCache?.clear()
        } catch (_: Throwable) {}
    }

    private fun installCrashHandler(tag: String) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                NaroLog.f("Crash", "Unhandled exception in thread '${t.name}' (process $tag)", e)
                val sid = GameSessionHolder.sessionId
                if (tag == "game" && sid != null) container.crashReporter.finalize(sid, SessionStatus.CRASHED, null, "Unhandled exception in the game process: ${e.javaClass.simpleName}: ${e.message}", e, null)
                NaroLog.flush()
            } catch (_: Throwable) {}
            previous?.uncaughtException(t, e)
        }
    }

    private fun logPreviousExit() {
        if (Build.VERSION.SDK_INT < 30) return
        try {
            val am = getSystemService(android.app.ActivityManager::class.java)
            val last = am.getHistoricalProcessExitReasons(packageName, 0, 3).firstOrNull { it.processName == packageName }
            if (last != null) NaroLog.i("App", "Previous launcher process ended: reason=${last.reason} status=${last.status} description=${last.description ?: "-"}" +
                if (last.reason == android.app.ApplicationExitInfo.REASON_ANR) "  (ANR)" else "")
        } catch (_: Throwable) {}
    }

    /**
     * Detects a blocked UI thread **only while an activity is in the foreground**, avoiding false ANR warnings
     * when Android stops/freezes background processes (which previously logged 39s–121s stalls at `nativePollOnce`).
     */
    private fun startMainThreadWatchdog() {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        watchdogPong.set(android.os.SystemClock.elapsedRealtime())
        Thread({
            var wasForeground = false
            while (true) {
                val fg = startedActivities.get() > 0
                if (!fg) {
                    wasForeground = false
                    watchdogReported = false
                    try { Thread.sleep(2000) } catch (_: InterruptedException) { return@Thread }
                    continue
                }
                val now = android.os.SystemClock.elapsedRealtime()
                if (!wasForeground) {
                    // Fresh transition to foreground: reset baseline before checking for stalls.
                    wasForeground = true
                    watchdogPong.set(now)
                    watchdogReported = false
                }
                handler.post { watchdogPong.set(android.os.SystemClock.elapsedRealtime()) }
                try { Thread.sleep(2000) } catch (_: InterruptedException) { return@Thread }
                if (startedActivities.get() <= 0) continue
                val stalled = android.os.SystemClock.elapsedRealtime() - watchdogPong.get()
                if (stalled > 6000 && !watchdogReported) {
                    watchdogReported = true
                    val stack = android.os.Looper.getMainLooper().thread.stackTrace
                    val isIdlePoll = stack.firstOrNull()?.let {
                        it.className == "android.os.MessageQueue" && it.methodName == "nativePollOnce"
                    } == true
                    if (!isIdlePoll) {
                        val st = stack.joinToString("\n") { "    at $it" }
                        NaroLog.w("Watchdog", "Main thread has not responded for ${stalled / 1000}s while in foreground (possible ANR). Main thread stack:\n$st")
                    } else {
                        NaroLog.d("Watchdog", "Ignored ${stalled / 1000}s main-thread delay while idle in nativePollOnce (scheduler/freezer pause)")
                    }
                } else if (stalled <= 6000) {
                    watchdogReported = false
                }
            }
        }, "naro-main-watchdog").apply { isDaemon = true; start() }
    }

    private fun isMainProcess(): Boolean = try {
        java.io.File("/proc/self/cmdline").readText().trimEnd('\u0000') == packageName
    } catch (e: Exception) { true }

    companion object { const val CHANNEL_DOWNLOADS = "downloads" }
}

/** Set by GameActivity so the process-wide crash handler can attribute a Java crash to the right launch session. */
object GameSessionHolder { @Volatile var sessionId: String? = null }

/** Manual dependency graph: explicit, no reflection, trivial to read. */
class AppContainer(val app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val paths = LauncherPaths(app)
    val logsDir = java.io.File(app.filesDir, "logs")
    val sessions = SessionStore(java.io.File(logsDir, "sessions"))
    val crashReporter = CrashReporter(app, sessions) { id -> try { paths.instanceDir(id) } catch (_: Exception) { null } }
    val db: NaroDatabase = Room.databaseBuilder(app, NaroDatabase::class.java, "naro.db").build()
    val settings = SettingsStore(app)
    val secure = SecureStore(app)
    val http = buildHttpClient()
    val downloader = FileDownloader(http)
    val downloadTracker = DownloadTracker(db.downloads())
    val device by lazy { DeviceProbe.read(app) }

    val versionRepo = VersionRepository(http, paths)
    val versionInstaller = VersionInstaller(paths, versionRepo, downloader, db.versions())
    val installValidator = com.narostudios.launcher.diag.InstallValidator(paths, versionInstaller)
    val profileStore by lazy { com.narostudios.launcher.launcher.accounts.RoomProfileStore(db.accounts(), settings) }
    val naroEngine by lazy {
        com.narostudios.engine.core.NaroEngine(
            context = app,
            config = com.narostudios.engine.configuration.EngineConfig(
                microsoftClientId = BuildConfig.MS_CLIENT_ID,
            ),
            tokenStorage = object : com.narostudios.engine.authentication.TokenStorage {
                override fun put(key: String, value: String) = secure.put(key, value)
                override fun get(key: String): String? = secure.get(key)
                override fun remove(key: String) = secure.remove(key)
            },
            profileStore = profileStore,
        ).also { it.initialize() }
    }
    val runtimeManager by lazy { JavaRuntimeManager(naroEngine.runtimes) }

    val microsoftAuth = MicrosoftAuth(http)
    val accounts by lazy { AccountRepository(db.accounts(), settings, naroEngine.auth, naroEngine.profiles) }
    val instances = InstanceRepository(db.instances(), paths, settings)
    val minecraftServices = MinecraftServices(http)
    val skins = SkinRepository(app.contentResolver, paths, db.accounts(), db.capes())

    val modrinth = ModrinthRepository(http)
    val mods = ModManager(paths, modrinth, downloader, db.mods())

    val launchController = LaunchController(
        app, paths, db.instances(), db.versions(), db.accounts(), accounts, versionInstaller, runtimeManager,
        sessions, crashReporter, settings, selectedAccount = { settings.settings.first().selectedAccountUuid },
    )
}
