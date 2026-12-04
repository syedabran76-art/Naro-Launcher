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
        container = AppContainer(this)
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_DOWNLOADS, getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_LOW))
        }
        // Rows left RUNNING by a killed process cannot be running any more.
        // Only the launcher process owns download state; the isolated :game process must not touch it.
        if (isMainProcess()) container.appScope.launch { container.db.downloads().failStale() }
    }

    private fun isMainProcess(): Boolean = try {
        java.io.File("/proc/self/cmdline").readText().trimEnd('\u0000') == packageName
    } catch (e: Exception) { true }

    companion object { const val CHANNEL_DOWNLOADS = "downloads" }
}

/** Manual dependency graph: explicit, no reflection, trivial to read. */
class AppContainer(val app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val paths = LauncherPaths(app)
    val db: NaroDatabase = Room.databaseBuilder(app, NaroDatabase::class.java, "naro.db").build()
    val settings = SettingsStore(app)
    val secure = SecureStore(app)
    val http = buildHttpClient()
    val downloader = FileDownloader(http)
    val downloadTracker = DownloadTracker(db.downloads())
    val device by lazy { DeviceProbe.read(app) }

    val versionRepo = VersionRepository(http, paths)
    val versionInstaller = VersionInstaller(paths, versionRepo, downloader, db.versions())
    val engineRuntime = com.narostudios.engine.EngineRuntime(app)
    val runtimeManager = JavaRuntimeManager(engineRuntime)

    val microsoftAuth = MicrosoftAuth(http)
    val accounts = AccountRepository(db.accounts(), secure, settings, microsoftAuth)
    val instances = InstanceRepository(db.instances(), paths, settings)
    val minecraftServices = MinecraftServices(http)
    val skins = SkinRepository(app.contentResolver, paths, db.accounts(), db.capes())

    val modrinth = ModrinthRepository(http)
    val mods = ModManager(paths, modrinth, downloader, db.mods())

    val launchController = LaunchController(
        app, paths, db.instances(), db.versions(), db.accounts(), accounts, versionInstaller, runtimeManager,
        selectedAccount = { settings.settings.first().selectedAccountUuid },
    )
}
