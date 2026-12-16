package com.kayanne.retrocrate

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.kayanne.retrocrate.data.download.DownloadCoordinator
import com.kayanne.retrocrate.domain.model.DownloadState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
        askToRunInBackgroundOnFirstDownload()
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

    // Handheld firmware is quick to freeze or kill background apps to save battery, which stalls a
    // download once the screen turns off or the player switches to a game. The first time a download
    // starts, ask once (Android's own "let RetroCrate always run in the background?" dialog) — asked
    // at that moment, the reason is obvious. Never at launch, never twice.
    private fun askToRunInBackgroundOnFirstDownload() {
        val prefs = getSharedPreferences("retrocrate_prompts", MODE_PRIVATE)
        if (prefs.getBoolean(KEY_ASKED_BACKGROUND, false) || isExemptFromBatteryOptimization()) return
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                DownloadCoordinator.downloads.first { downloads ->
                    downloads.values.any { it is DownloadState.Queued || it is DownloadState.Preparing || it is DownloadState.InProgress }
                }
                if (!prefs.getBoolean(KEY_ASKED_BACKGROUND, false) && !isExemptFromBatteryOptimization()) {
                    prefs.edit().putBoolean(KEY_ASKED_BACKGROUND, true).apply()
                    requestBatteryExemption()
                }
            }
        }
    }

    private fun isExemptFromBatteryOptimization(): Boolean =
        (getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)

    @SuppressLint("BatteryLife") // sideloaded download manager: staying alive in the background is the point
    private fun requestBatteryExemption() {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
        runCatching { startActivity(intent) }.onFailure { Log.w("MainActivity", "No battery exemption screen", it) }
    }

    // The download progress notification (and a visible foreground service on Android 13+) needs
    // this runtime permission. Downloads still run if it's denied — only the notification is hidden.
    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private companion object {
        const val KEY_ASKED_BACKGROUND = "asked_background_downloads"
    }
}
