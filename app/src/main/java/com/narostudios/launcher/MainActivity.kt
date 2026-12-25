package com.narostudios.launcher

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.narostudios.launcher.ui.NaroRoot

/** Requests delivered by the game process (crash screen buttons) to the launcher UI. */
sealed interface MainRequest {
    data class OpenSession(val id: String) : MainRequest
    data class Retry(val instanceId: String) : MainRequest
}

class MainActivity : ComponentActivity() {
    private var pending by mutableStateOf<MainRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        applyImmersiveSystemBars()
        val container = (application as NaroApp).container
        handle(intent)
        setContent { NaroRoot(container, pending) { pending = null } }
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        val open = i?.getStringExtra(EXTRA_OPEN_SESSION); val retry = i?.getStringExtra(EXTRA_RETRY_INSTANCE)
        pending = when { open != null -> MainRequest.OpenSession(open); retry != null -> MainRequest.Retry(retry); else -> pending }
        i?.removeExtra(EXTRA_OPEN_SESSION); i?.removeExtra(EXTRA_RETRY_INSTANCE)
    }

    companion object {
        const val EXTRA_OPEN_SESSION = "open_session"
        const val EXTRA_RETRY_INSTANCE = "retry_instance"
    }
}
