package com.narostudios.launcher.launcher.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.narostudios.launcher.R

/**
 * Zalith-style foreground service notification shown while Minecraft is running,
 * with a "Terminate" action button to cleanly force-close the game process.
 */
class GameForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_TERMINATE) {
            sendBroadcast(Intent(ACTION_TERMINATE_BROADCAST).setPackage(packageName))
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val label = intent?.getStringExtra(EXTRA_LABEL) ?: "Minecraft"
        ensureChannel()
        val notification = buildNotification(label)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }
        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Game Service", NotificationManager.IMPORTANCE_LOW),
                )
            }
        }
    }

    private fun buildNotification(label: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, GameActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val terminateIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, GameForegroundService::class.java).setAction(ACTION_TERMINATE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("NARO Launcher")
            .setContentText("Game is running · $label")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Terminate", terminateIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "naro_game_service"
        private const val NOTIF_ID = 4201
        const val EXTRA_LABEL = "label"
        const val ACTION_TERMINATE = "com.narostudios.launcher.ACTION_TERMINATE_GAME"
        const val ACTION_TERMINATE_BROADCAST = "com.narostudios.launcher.BROADCAST_TERMINATE_GAME"

        fun start(context: Context, label: String) {
            val i = Intent(context, GameForegroundService::class.java).putExtra(EXTRA_LABEL, label)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(i)
                } else {
                    context.startService(i)
                }
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, GameForegroundService::class.java)) }
        }
    }
}
