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
import androidx.wear.ambient.AmbientLifecycleObserver
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.Prayers
import com.namazcounter.platform.AppPreferences
import com.namazcounter.wear.service.WearPrayerSensorService
import com.namazcounter.wear.session.PrayerSelection
import com.namazcounter.wear.session.WearAmbientState
import com.namazcounter.wear.session.WearSessionCoordinator
import com.namazcounter.wear.sync.WearSyncManager
import com.namazcounter.wear.ui.WearAppRoot

/**
 * Standalone Wear OS entry Activity hosting W1–W8 screens.
 *
 * - Initializes [AppPreferences.init] on create (matching [WearPrayerSensorService.onCreate]).
 * - Registers [AmbientLifecycleObserver] so W3 Active Prayer transitions cleanly into a low-bit
 *   pure `#000000` OLED Ambient Mode face when the screen dims.
 * - Delegates all continuous wrist IMU sensing to the `specialUse` foreground service.
 */
class WearMainActivity : ComponentActivity() {

    private val ambientCallback = object : AmbientLifecycleObserver.AmbientLifecycleCallback {
        override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
            WearSessionCoordinator.updateAmbientState(
                WearAmbientState(
                    isAmbient = true,
                    isLowBitAmbient = ambientDetails.deviceHasLowBitAmbient,
                    doBurnInProtection = ambientDetails.burnInProtectionRequired,
                ),
            )
        }

        override fun onExitAmbient() {
            WearSessionCoordinator.updateAmbientState(WearAmbientState(isAmbient = false))
        }

        override fun onUpdateAmbient() {
            // Compose state already holds the latest rakat & Sujood dots from the foreground service
        }
    }

    private lateinit var ambientObserver: AmbientLifecycleObserver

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

        ambientObserver = AmbientLifecycleObserver(this, ambientCallback)
        lifecycle.addObserver(ambientObserver)

        setContent {
            val state by WearSessionCoordinator.state.collectAsStateWithLifecycle()
            WearAppRoot(
                state = state,
                onSelectPrayer = { selection ->
                    val shouldStartImmediately = WearSessionCoordinator.onSelectPrayerFromW1(selection)
                    if (shouldStartImmediately) {
                        startPrayerService(selection)
                    }
                },
                onConfirmStartFromW2 = {
                    val selection = WearSessionCoordinator.onConfirmStartFromW2()
                    if (selection != null) {
                        startPrayerService(selection)
                    }
                },
                onStopPrayer = {
                    WearPrayerSensorService.stop(this, routeToReview = true)
                },
                onTaraweehNextSet = {
                    WearPrayerSensorService.nextTaraweehSet(this)
                },
                onCycleMasbuq = {
                    WearSessionCoordinator.cycleMasbuqOffset()
                },
                onCycleWitr = {
                    WearSessionCoordinator.cycleWitrRakats()
                },
                onCycleTaraweeh = {
                    WearSessionCoordinator.cycleTaraweehSetSize()
                },
                onAdjustCustomRakats = { delta ->
                    WearSessionCoordinator.adjustCustomRakats(delta)
                },
                onOpenCalibration = {
                    WearSessionCoordinator.openCalibration()
                },
                onOpenSettings = {
                    WearSessionCoordinator.openSettings()
                },
                onBackOrSwipeDismiss = {
                    WearSessionCoordinator.onBackOrSwipeDismiss()
                },
                onSaveCalibration = { record ->
                    WearSessionCoordinator.onCalibrationSaved(record)
                    WearSyncManager.pushCalibrationProfile(this, record)
                },
                onResumeFromW7 = {
                    val modal = WearSessionCoordinator.onResumeFromW7()
                    if (modal != null) {
                        val cp = modal.checkpoint
                        val prayer = Prayers.all.firstOrNull { it.id == cp.prayerId }
                            ?.copy(rakats = cp.targetRakats)
                            ?: Prayer(cp.prayerId, cp.prayerName, cp.targetRakats)
                        val recordCsv = state.debugRecorderEnabled && state.debugRecorderAvailable
                        WearPrayerSensorService.start(
                            context = this,
                            prayer = prayer,
                            masbuqOffset = modal.masbuqOffset,
                            initialCompleted = cp.completedRakats,
                            resumeSessionId = cp.sessionId,
                            isTaraweeh = cp.prayerId == "taraweeh",
                            taraweehSetIndex = modal.taraweehSetIndex.coerceAtLeast(1),
                            taraweehPriorCompletedRakats = modal.taraweehPriorCompletedRakats,
                            wasInterruptedUncertain = true,
                            recordCsv = recordCsv,
                        )
                    }
                },
                onReviewFromW7 = {
                    WearSessionCoordinator.onReviewFromW7()
                },
                onDiscardFromW7 = {
                    WearSessionCoordinator.onDiscardFromW7()
                },
                onAdjustReviewRakats = { delta ->
                    WearSessionCoordinator.onAdjustReviewRakats(delta)
                },
                onSetReviewAccuracy = { feedback ->
                    WearSessionCoordinator.onSetReviewAccuracy(feedback)
                },
                onSaveReview = {
                    val saved = WearSessionCoordinator.onSaveReview()
                    if (saved != null && saved.adjustedCompletedRakats > 0) {
                        WearSyncManager.pushCompletedSession(this, saved)
                    }
                },
                onDiscardReview = {
                    WearSessionCoordinator.onDiscardReview()
                },
                onSavedAutoReturn = {
                    WearSessionCoordinator.onSavedAutoReturn()
                },
                onCycleHapticMode = {
                    WearSessionCoordinator.cycleHapticMode()
                },
                onToggleQuickStart = { enabled ->
                    WearSessionCoordinator.setQuickStartEnabled(enabled)
                },
                onToggleMissedSujoodWarning = { enabled ->
                    WearSessionCoordinator.setMissedSujoodWarningEnabled(enabled)
                },
                onCycleLanguage = {
                    WearSessionCoordinator.cycleLanguage()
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

    private fun startPrayerService(selection: PrayerSelection) {
        val current = WearSessionCoordinator.state.value
        val recordCsv = current.debugRecorderEnabled && current.debugRecorderAvailable
        WearPrayerSensorService.start(
            context = this,
            prayer = selection.prayer,
            masbuqOffset = selection.masbuqOffset,
            isTaraweeh = selection.isTaraweeh,
            taraweehSetIndex = selection.taraweehSetIndex,
            recordCsv = recordCsv,
        )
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
