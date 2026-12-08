package com.narostudios.launcher.launcher.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.narostudios.launcher.MainActivity
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Download / install notifications.
 * Progress IDs are allocated from a process-wide counter and bound to jobId for stability
 * within the process (and across updates of the same job). Completion uses a separate offset.
 *
 * Foreground service notifications (InstallWorker) may still appear when the system requires
 * them even if the user disabled optional alerts — that is an Android platform constraint.
 */
object NotificationHelper {
    const val CHANNEL_DOWNLOADS = "naro_downloads"
    private const val BASE = 50_000
    private const val COMPLETE_OFFSET = 100_000
    private val nextId = AtomicInteger(BASE)
    private val jobToProgressId = ConcurrentHashMap<String, Int>()

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(
            CHANNEL_DOWNLOADS,
            "Downloads",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Minecraft version and mod download progress. A system foreground notification may still appear while an install runs."
            setShowBadge(false)
        }
        mgr.createNotificationChannel(ch)
    }

    fun hasPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun canNotify(context: Context, userEnabled: Boolean): Boolean =
        userEnabled && hasPermission(context)

    /** Stable progress notification ID for a job within this process. */
    fun progressId(jobId: String): Int =
        jobToProgressId.getOrPut(jobId) { nextId.getAndIncrement() }

    fun completeId(jobId: String): Int = progressId(jobId) + COMPLETE_OFFSET

    fun releaseJobIds(jobId: String) {
        jobToProgressId.remove(jobId)
    }

    fun showCompleted(context: Context, jobId: String, title: String, success: Boolean, userEnabled: Boolean) {
        // Clear ongoing progress id if we posted one (foreground may own it during work).
        try {
            NotificationManagerCompat.from(context).cancel(progressId(jobId))
        } catch (_: Exception) { }
        if (!canNotify(context, userEnabled)) {
            releaseJobIds(jobId)
            return
        }
        ensureChannels(context)
        val open = openLauncher(context)
        val notif = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(
                if (success) android.R.drawable.stat_sys_download_done
                else android.R.drawable.stat_notify_error,
            )
            .setContentTitle(title.take(60))
            .setContentText(if (success) "Tap to open NARO Launcher" else "See Downloads for details")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOngoing(false)
            .setProgress(0, 0, false)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(completeId(jobId), notif)
        } catch (_: SecurityException) {
        } finally {
            // Keep mapping briefly so cancel can still find completeId; release after cancel path.
        }
    }

    fun cancel(context: Context, jobId: String) {
        val nm = NotificationManagerCompat.from(context)
        val pid = jobToProgressId[jobId]
        if (pid != null) {
            nm.cancel(pid)
            nm.cancel(pid + COMPLETE_OFFSET)
        } else {
            // Best-effort if ID was never allocated
            nm.cancel(progressId(jobId))
            nm.cancel(completeId(jobId))
        }
        releaseJobIds(jobId)
    }

    private fun openLauncher(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
