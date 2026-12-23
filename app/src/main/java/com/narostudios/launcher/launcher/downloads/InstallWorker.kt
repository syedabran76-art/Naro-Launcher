package com.narostudios.launcher.launcher.downloads

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.narostudios.launcher.NaroApp
import com.narostudios.launcher.launcher.runtime.RuntimeStatus
import com.narostudios.launcher.launcher.versions.InstallProgress
import com.narostudios.launcher.launcher.versions.LoaderType
import kotlinx.coroutines.CancellationException

/** Installs a Minecraft version or loader profile in the background with a visible notification. */
class InstallWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val c = (applicationContext as NaroApp).container
        val kind = inputData.getString(KIND) ?: return Result.failure()
        val version = inputData.getString(VERSION) ?: return Result.failure()
        val id = trackerId(kind, version, inputData.getString(LOADER_VERSION))
        val label = when (kind) {
            KIND_LOADER -> "${inputData.getString(LOADER)?.replaceFirstChar { it.uppercase() }} ${inputData.getString(LOADER_VERSION)} for $version"
            else -> "Minecraft $version"
        }
        c.downloadTracker.start(id, label)
        setForeground(foregroundInfo(label, 0))
        return try {
            val progress = InstallProgress { done, total, stage ->
                c.downloadTracker.progress(id, "$label · $stage", done, total)
                if (total > 0) setForeground(foregroundInfo(label, (done * 100 / total).toInt()))
            }
            val installed = when (kind) {
                KIND_LOADER -> c.versionInstaller.installLoader(
                    LoaderType.valueOf(inputData.getString(LOADER)!!.uppercase()),
                    version, inputData.getString(LOADER_VERSION)!!, progress)
                else -> c.versionInstaller.installVanilla(version, progress)
            }
            val note = when (val s = c.runtimeManager.status(installed.javaMajor)) {
                is RuntimeStatus.Unavailable -> " (needs Java ${s.requiredMajor}: download in Tune > Java runtimes)"
                is RuntimeStatus.Corrupted -> " (Java ${s.major} runtime corrupted: repair in Tune > Java runtimes)"
                is RuntimeStatus.IncompatibleArch -> " (Java ${s.major} is ${s.arch}: ARM64 required)"
                else -> ""
            }
            c.instances.ensureFor(installed, com.narostudios.launcher.launcher.performance.PerformanceProfiles.recommendedRamMb(c.device))
            try { c.installValidator.validate(installed.id, deep = false) } catch (e: Exception) { com.narostudios.launcher.diag.NaroLog.w("Install", "Post-install validation could not run: ${e.message}") }
            com.narostudios.launcher.diag.NaroLog.i("Install", "Installed ${installed.id}")
            c.downloadTracker.done(id, label + note, 1)
            Result.success()
        } catch (e: CancellationException) {
            c.downloadTracker.cancelled(id, label); throw e
        } catch (e: Exception) {
            c.downloadTracker.failed(id, label, e.message ?: e.javaClass.simpleName)
            Result.failure()
        }
    }

    private fun foregroundInfo(label: String, percent: Int): ForegroundInfo {
        val n: Notification = NotificationCompat.Builder(applicationContext, NaroApp.CHANNEL_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Installing $label")
            .setProgress(100, percent, percent == 0)
            .setOngoing(true).setOnlyAlertOnce(true).build()
        return if (Build.VERSION.SDK_INT >= 29)
            ForegroundInfo(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(NOTIF_ID, n)
    }

    companion object {
        const val KIND = "kind"; const val VERSION = "version"; const val LOADER = "loader"; const val LOADER_VERSION = "loaderVersion"
        const val KIND_VANILLA = "vanilla"; const val KIND_LOADER = "loader"
        private const val NOTIF_ID = 4401

        fun trackerId(kind: String, version: String, loaderVersion: String?) =
            if (kind == KIND_LOADER) "install:$version:$loaderVersion" else "install:$version"

        fun vanillaInput(version: String): Data = Data.Builder().putString(KIND, KIND_VANILLA).putString(VERSION, version).build()
        fun loaderInput(type: LoaderType, mc: String, loaderVersion: String): Data = Data.Builder()
            .putString(KIND, KIND_LOADER).putString(VERSION, mc).putString(LOADER, type.name).putString(LOADER_VERSION, loaderVersion).build()
    }
}
