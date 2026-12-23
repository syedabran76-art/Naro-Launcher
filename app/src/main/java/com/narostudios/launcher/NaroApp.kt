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

    override fun onCreate() {
        super.onCreate()
        val main = isMainProcess()
        val tag = if (main) "main" else "game"
        container = AppContainer(this)
        NaroLog.init(container.logsDir, tag)
        NaroLog.mirror = { e -> android.util.Log.println(when (e.severity) {
            com.narostudios.launcher.diag.Severity.DEBUG -> android.util.Log.DEBUG; com.narostudios.launcher.diag.Severity.INFO -> android.util.Log.INFO
            com.narostudios.launcher.diag.Severity.WARNING -> android.util.Log.WARN; else -> android.util.Log.ERROR }, "Naro/${e.component}", e.message) }
        val pkg = packageManager.getPackageInfo(packageName, 0)
        NaroLog.i("App", "Process started: $tag (pid ${android.os.Process.myPid()}), NARO ${pkg.versionName}, Android ${Build.VERSION.RELEASE} SDK ${Build.VERSION.SDK_INT}, ${Build.MANUFACTURER} ${Build.MODEL}, ABIs ${Build.SUPPORTED_ABIS.joinToString()}")
        installCrashHandler(tag)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private fun l(a: android.app.Activity, ev: String) = NaroLog.d("Lifecycle", "${a.javaClass.simpleName} $ev")
            override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) = l(a, "created${if (b != null) " (restored)" else ""}")
            override fun onActivityStarted(a: android.app.Activity) = l(a, "started")
            override fun onActivityResumed(a: android.app.Activity) = l(a, "resumed")
            override fun onActivityPaused(a: android.app.Activity) = l(a, "paused")
            override fun onActivityStopped(a: android.app.Activity) = l(a, "stopped")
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
            }
            startMainThreadWatchdog()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) NaroLog.w("Memory", "onTrimMemory level=$level (system is low on memory)")
    }

    override fun onLowMemory() { super.onLowMemory(); NaroLog.w("Memory", "onLowMemory") }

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

    /** Detects a blocked UI thread: posts a ping every 2 s and logs (once per episode) with the main thread's stack when unanswered for 5 s. */
    private fun startMainThreadWatchdog() {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val pong = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
        Thread({
            var reported = false
            while (true) {
                handler.post { pong.set(System.currentTimeMillis()) }
                try { Thread.sleep(2000) } catch (_: InterruptedException) { return@Thread }
                val stalled = System.currentTimeMillis() - pong.get()
                if (stalled > 5000 && !reported) {
                    reported = true
                    val st = android.os.Looper.getMainLooper().thread.stackTrace.joinToString("\n") { "    at $it" }
                    NaroLog.w("Watchdog", "Main thread has not responded for ${stalled / 1000}s (possible ANR). Main thread stack:\n$st")
                } else if (stalled <= 5000) reported = false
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
