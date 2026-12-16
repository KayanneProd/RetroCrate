package com.kayanne.retrocrate

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.kayanne.retrocrate.core.designsystem.RetroCrateTheme
import com.kayanne.retrocrate.navigation.RetroCrateApp
import com.kayanne.retrocrate.data.library.LocalLibrary

class MainActivity : ComponentActivity() {

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ensureNotificationPermission()
        enableEdgeToEdge()
        setContent {
            RetroCrateTheme {
                RetroCrateApp()
            }
        }
        hideSystemBars()
    }

    // Pick up files added outside the app (copied over USB, another downloader) when we come back.
    override fun onResume() {
        super.onResume()
        LocalLibrary.rescan(this)
    }

    // Dialogs and the keyboard can bring the bars back; hide them again whenever we regain focus.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    // Fullscreen, like a console store: the whole 1080p screen is the app. The top bar shows its own
    // clock and battery; a swipe from the edge still reveals the system bars for a moment.
    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    // The download progress notification (and a visible foreground service on Android 13+) needs
    // this runtime permission. Downloads still run if it's denied — only the notification is hidden.
    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
