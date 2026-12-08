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
import com.narostudios.launcher.launcher.notifications.NotificationHelper
import com.narostudios.launcher.launcher.runtime.RuntimeStatus
import com.narostudios.launcher.launcher.versions.InstallProgress
import com.narostudios.launcher.launcher.versions.LoaderType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Installs a Minecraft version or loader profile in the background.
 * Job-scoped concurrency/retries from SettingsStore.
 * Notification strategy: one ongoing foreground notification during work;
 * a separate auto-cancel completion/failure notification when finished.
 */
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

        val settings = c.settings.settings.first()
        val workers = c.settings.effectiveWorkers(settings)
        val attempts = settings.downloadRetries.coerceIn(1, 8)
        val notify = settings.notificationsEnabled

        c.downloadTracker.start(id, label)
        NotificationHelper.ensureChannels(applicationContext)
        setForeground(foregroundInfo(id, label, 0, true, "Starting…"))

        var lastProgressAt = 0L
        return try {
            val progress = InstallProgress { done, total, stage ->
                val safeDone = done.coerceAtLeast(0L)
                val safeTotal = total.coerceAtLeast(0L)
                c.downloadTracker.progress(id, "$label · $stage", safeDone, safeTotal)
                val now = System.currentTimeMillis()
                if (now - lastProgressAt >= 500L || (safeTotal > 0 && safeDone >= safeTotal)) {
                    lastProgressAt = now
                    val percent = if (safeTotal > 0) {
                        ((safeDone * 100) / safeTotal).toInt().coerceIn(0, 100)
                    } else 0
                    val indeterminate = safeTotal <= 0
                    val text = buildProgressText(safeDone, safeTotal, stage)
                    setForeground(foregroundInfo(id, label, percent, indeterminate, text))
                }
            }
            val installed = when (kind) {
                KIND_LOADER -> c.versionInstaller.installLoader(
                    LoaderType.valueOf(inputData.getString(LOADER)!!.uppercase()),
                    version, inputData.getString(LOADER_VERSION)!!, progress, workers, attempts,
                )
                else -> c.versionInstaller.installVanilla(version, progress, workers, attempts)
            }
            val note = when (val s = c.runtimeManager.status(installed.javaMajor)) {
                is RuntimeStatus.Unavailable -> " (needs Java ${s.requiredMajor}: not bundled in this build)"
                else -> ""
            }
            c.instances.ensureFor(
                installed,
                com.narostudios.launcher.launcher.performance.PerformanceProfiles.recommendedRamMb(c.device),
            )
            try {
                c.installValidator.validate(installed.id, deep = false)
            } catch (e: Exception) {
                com.narostudios.launcher.diag.NaroLog.w("Install", "Post-install validation could not run: ${e.message}")
            }
            com.narostudios.launcher.diag.NaroLog.i("Install", "Installed ${installed.id}")
            c.downloadTracker.done(id, label + note, 1)
            NotificationHelper.showCompleted(applicationContext, id, "Installed $label", success = true, notify)
            Result.success()
        } catch (e: CancellationException) {
            c.downloadTracker.cancelled(id, label)
            NotificationHelper.cancel(applicationContext, id)
            throw e
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            c.downloadTracker.failed(id, label, msg)
            NotificationHelper.showCompleted(applicationContext, id, "Failed: $label", success = false, notify)
            com.narostudios.launcher.diag.NaroLog.e("Install", "Install failed: $label — $msg", e)
            Result.failure()
        }
    }

    private fun buildProgressText(done: Long, total: Long, stage: String): String {
        fun fmt(n: Long): String = when {
            n >= 1_000_000_000 -> "%.1f GB".format(n / 1e9)
            n >= 1_000_000 -> "%.1f MB".format(n / 1e6)
            n >= 1_000 -> "%.0f KB".format(n / 1e3)
            else -> "$n B"
        }
        return if (total > 0) "$stage · ${fmt(done)} / ${fmt(total)}" else "$stage · ${fmt(done)}"
    }

    private fun foregroundInfo(
        jobId: String,
        label: String,
        percent: Int,
        indeterminate: Boolean,
        contentText: String,
    ): ForegroundInfo {
        val n: Notification = NotificationCompat.Builder(applicationContext, NaroApp.CHANNEL_DOWNLOADS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Installing $label")
            .setContentText(contentText.take(80))
            .setProgress(100, percent.coerceIn(0, 100), indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        val nid = NotificationHelper.progressId(jobId)
        return if (Build.VERSION.SDK_INT >= 29)
            ForegroundInfo(nid, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(nid, n)
    }

    companion object {
        const val KIND = "kind"
        const val VERSION = "version"
        const val LOADER = "loader"
        const val LOADER_VERSION = "loaderVersion"
        const val KIND_VANILLA = "vanilla"
        const val KIND_LOADER = "loader"

        fun trackerId(kind: String, version: String, loaderVersion: String?) =
            if (kind == KIND_LOADER) "install:$version:$loaderVersion" else "install:$version"

        fun vanillaInput(version: String): Data =
            Data.Builder().putString(KIND, KIND_VANILLA).putString(VERSION, version).build()

        fun loaderInput(type: LoaderType, mc: String, loaderVersion: String): Data =
            Data.Builder()
                .putString(KIND, KIND_LOADER)
                .putString(VERSION, mc)
                .putString(LOADER, type.name)
                .putString(LOADER_VERSION, loaderVersion)
                .build()
    }
}
