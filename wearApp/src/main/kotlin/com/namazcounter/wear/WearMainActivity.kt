package com.namazcounter.wear

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.namazcounter.platform.AppPreferences
import com.namazcounter.wear.service.WearPrayerSensorService
import com.namazcounter.wear.session.WearSessionCoordinator
import com.namazcounter.wear.ui.WearAppRoot

/**
 * Minimal Wear OS entry Activity.
 * Initializes [AppPreferences.init] on create (matching [WearPrayerSensorService.onCreate])
 * and delegates all continuous sensor execution to the `specialUse` foreground service.
 */
class WearMainActivity : ComponentActivity() {

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        // Ongoing notification visibility is best-effort; foreground sensing continues regardless
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Mandatory initialization in BOTH Activity and Service
        AppPreferences.init(applicationContext)
        WearSessionCoordinator.loadPreferences(filesDir)
        requestNotificationPermissionIfNeeded()

        setContent {
            val state by WearSessionCoordinator.state.collectAsStateWithLifecycle()
            WearAppRoot(
                state = state,
                onStartPrayer = { prayer ->
                    WearPrayerSensorService.start(
                        context = this,
                        prayer = prayer,
                        recordCsv = state.debugRecorderEnabled && state.debugRecorderAvailable,
                    )
                },
                onStopPrayer = {
                    WearPrayerSensorService.stop(this)
                },
                onAdjustRakats = { delta ->
                    WearSessionCoordinator.requestManualAdjust(delta)
                },
                onToggleWrist = {
                    WearSessionCoordinator.toggleWristSide()
                },
                onToggleCrown = {
                    WearSessionCoordinator.toggleCrownOrientation()
                },
                onToggleDebugRecorder = { enabled ->
                    WearSessionCoordinator.setDebugRecorderEnabled(enabled)
                },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        WearSessionCoordinator.loadPreferences(filesDir)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
