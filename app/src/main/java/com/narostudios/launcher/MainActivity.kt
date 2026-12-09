package com.narostudios.launcher

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.narostudios.launcher.launcher.notifications.NotificationHelper
import com.narostudios.launcher.ui.NaroRoot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Requests delivered by the game process (crash screen buttons) to the launcher UI. */
sealed interface MainRequest {
    data class OpenSession(val id: String) : MainRequest
    data class Retry(val instanceId: String) : MainRequest
}

class MainActivity : ComponentActivity() {
    private var pending by mutableStateOf<MainRequest?>(null)

    private val notifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val container = (application as NaroApp).container
        lifecycleScope.launch {
            container.settings.setNotificationPermissionAsked(true)
            if (!granted) {
                container.settings.setNotificationsEnabled(false)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as NaroApp).container
        NotificationHelper.ensureChannels(this)
        handle(intent)
        maybeRequestNotificationPermission(container)
        setContent { NaroRoot(container, pending) { pending = null } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun maybeRequestNotificationPermission(container: AppContainer) {
        if (Build.VERSION.SDK_INT < 33) return
        lifecycleScope.launch {
            val s = container.settings.settings.first()
            if (s.notificationPermissionAsked) return@launch
            if (!s.notificationsEnabled) return@launch
            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED
            ) {
                container.settings.setNotificationPermissionAsked(true)
                return@launch
            }
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun handle(i: Intent?) {
        val open = i?.getStringExtra(EXTRA_OPEN_SESSION)
        val retry = i?.getStringExtra(EXTRA_RETRY_INSTANCE)
        pending = when {
            open != null -> MainRequest.OpenSession(open)
            retry != null -> MainRequest.Retry(retry)
            else -> pending
        }
        i?.removeExtra(EXTRA_OPEN_SESSION)
        i?.removeExtra(EXTRA_RETRY_INSTANCE)
    }

    companion object {
        const val EXTRA_OPEN_SESSION = "open_session"
        const val EXTRA_RETRY_INSTANCE = "retry_instance"
    }
}
