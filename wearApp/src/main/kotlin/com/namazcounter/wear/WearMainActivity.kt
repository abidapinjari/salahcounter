package com.namazcounter.wear

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.ambient.AmbientLifecycleObserver
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.Prayers
import com.namazcounter.platform.AppPreferences
import com.namazcounter.wear.service.WearPrayerSensorService
import com.namazcounter.wear.session.PrayerSelection
import com.namazcounter.wear.session.WearAmbientState
import com.namazcounter.wear.session.WearRoute
import com.namazcounter.wear.session.WearSessionCoordinator
import com.namazcounter.wear.sync.WearCommandListenerService
import com.namazcounter.wear.sync.WearSyncManager
import com.namazcounter.wear.tile.WearQuickLaunchTileService
import com.namazcounter.wear.ui.WearAppRoot
import kotlinx.coroutines.delay

/**
 * Standalone Wear OS entry Activity hosting W1–W8 screens.
 *
 * - Initializes [AppPreferences.init] on create (matching [WearPrayerSensorService.onCreate]).
 * - Registers [AmbientLifecycleObserver] so W3 Active Prayer transitions cleanly into a low-bit
 *   pure `#000000` OLED Ambient Mode face with burn-in pixel shifting when dimmed.
 * - Handles warm Tile & Phone companion intents via [onNewIntent].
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
                    burnInTick = 0,
                ),
            )
        }

        override fun onExitAmbient() {
            WearSessionCoordinator.updateAmbientState(WearAmbientState(isAmbient = false))
        }

        override fun onUpdateAmbient() {
            // Advance burn-in protection shift on each ambient tick
            WearSessionCoordinator.incrementAmbientBurnInTick()
        }
    }

    private lateinit var ambientObserver: AmbientLifecycleObserver

    private var hasNotificationPermission by mutableStateOf(true)
    private var launchedRemotely by mutableStateOf(false)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotificationPermission = granted || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        // Ongoing notification visibility is best-effort; foreground sensing continues regardless
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Mandatory initialization in BOTH Activity and Service
        AppPreferences.init(applicationContext)
        refreshNotificationPermissionState()
        WearSessionCoordinator.registerTileRefreshHandler {
            WearQuickLaunchTileService.requestTileUpdate(applicationContext)
        }
        WearSessionCoordinator.loadPreferences(filesDir)
        handleLaunchIntent(intent)

        ambientObserver = AmbientLifecycleObserver(this, ambientCallback)
        lifecycle.addObserver(ambientObserver)

        setContent {
            val state by WearSessionCoordinator.state.collectAsStateWithLifecycle()
            // On W2 Pre-Check (interactive user flow, never during remote launch or active tracking),
            // let the visible rationale text render first before showing the one-time system dialog.
            // On W1 with Quick Start enabled, users have an explicit `Allow Alerts` chip instead of a
            // surprise cold-launch permission popup.
            LaunchedEffect(state.nav.currentRoute, state.isTracking, launchedRemotely) {
                if (state.nav.currentRoute == WearRoute.W1_PICKER && launchedRemotely) {
                    launchedRemotely = false
                }
                if (!state.isTracking && !launchedRemotely && state.nav.currentRoute == WearRoute.W2_PRECHECK) {
                    delay(450L)
                    val latest = WearSessionCoordinator.state.value
                    if (!latest.isTracking && latest.nav.currentRoute == WearRoute.W2_PRECHECK) {
                        requestNotificationPermissionIfNeeded(force = false)
                    }
                }
            }
            WearAppRoot(
                state = state,
                needsNotificationPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission,
                onRequestNotificationPermission = { requestNotificationPermissionIfNeeded(force = true) },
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
                            ?.copy(rakats = cp.targetRakats.coerceIn(1, 20))
                            ?: Prayer(cp.prayerId, cp.prayerName, cp.targetRakats.coerceIn(1, 20))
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
                onCycleHandStyle = {
                    WearSessionCoordinator.cycleHandStyle()
                },
                onToggleDebugRecorder = { enabled ->
                    WearSessionCoordinator.setDebugRecorderEnabled(enabled)
                },
                onDeleteAllWatchData = {
                    WearSessionCoordinator.deleteAllLocalWatchData(filesDir)
                },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        WearSessionCoordinator.loadPreferences(filesDir)
        handleLaunchIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshNotificationPermissionState()
        WearSessionCoordinator.loadPreferences(filesDir)
    }

    override fun onDestroy() {
        WearSessionCoordinator.registerTileRefreshHandler(null)
        super.onDestroy()
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(EXTRA_REMOTE_LAUNCH, false)) {
            intent.removeExtra(EXTRA_REMOTE_LAUNCH)
            launchedRemotely = true
            val current = WearSessionCoordinator.state.value
            if (!WearCommandListenerService.shouldIgnoreRemoteCommand(current)) {
                val prayerId = intent.getStringExtra(EXTRA_REMOTE_PRAYER_ID).orEmpty()
                val prayerName = intent.getStringExtra(EXTRA_REMOTE_PRAYER_NAME).orEmpty()
                val targetRakats = intent.getIntExtra(EXTRA_REMOTE_TARGET_RAKATS, 2).coerceIn(1, 20)
                val masbuqOffset = intent.getIntExtra(EXTRA_REMOTE_MASBUQ_OFFSET, 0)
                    .coerceIn(0, (targetRakats - 1).coerceAtLeast(0))
                val prayer = Prayers.all.firstOrNull { it.id == prayerId }
                    ?.copy(rakats = targetRakats)
                    ?: Prayer(prayerId.ifBlank { "custom_$targetRakats" }, prayerName.ifBlank { "Prayer" }, targetRakats)
                val selection = PrayerSelection(
                    prayer = prayer,
                    masbuqOffset = masbuqOffset,
                    isTaraweeh = prayer.id == "taraweeh",
                    taraweehSetSize = targetRakats,
                )
                val shouldStartImmediately = WearSessionCoordinator.onSelectPrayerFromW1(selection)
                if (shouldStartImmediately) {
                    startPrayerService(selection)
                }
            }
            return
        }
        if (intent.getBooleanExtra(EXTRA_REMOTE_OPEN_CALIBRATION, false)) {
            intent.removeExtra(EXTRA_REMOTE_OPEN_CALIBRATION)
            launchedRemotely = true
            val current = WearSessionCoordinator.state.value
            if (!WearCommandListenerService.shouldIgnoreRemoteCommand(current)) {
                WearSessionCoordinator.openCalibration()
            }
            return
        }
        if (intent.getBooleanExtra(EXTRA_AUTO_START_QUICK, false)) {
            intent.removeExtra(EXTRA_AUTO_START_QUICK)
            launchedRemotely = true
            val current = WearSessionCoordinator.state.value
            val pending = current.nav.pendingSelection
            if (!current.isTracking && pending != null) {
                startPrayerService(pending)
            }
        }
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

    private fun refreshNotificationPermissionState() {
        hasNotificationPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestNotificationPermissionIfNeeded(force: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        refreshNotificationPermissionState()
        if (hasNotificationPermission) return
        val requestedBefore = AppPreferences.getBoolean(PREF_WEAR_NOTIF_REQUESTED, false)
        if (!force && requestedBefore) return
        if (
            force &&
            requestedBefore &&
            !ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.POST_NOTIFICATIONS)
        ) {
            openNotificationSettings()
            return
        }
        AppPreferences.setBoolean(PREF_WEAR_NOTIF_REQUESTED, true)
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun openNotificationSettings() {
        val notifIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }
        try {
            startActivity(notifIntent)
        } catch (_: Throwable) {
            val fallback = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null),
            )
            try {
                startActivity(fallback)
            } catch (_: Throwable) { }
        }
    }

    companion object {
        private const val PREF_WEAR_NOTIF_REQUESTED = "wear_notif_perm_requested_once"
        const val EXTRA_AUTO_START_QUICK = "extra_auto_start_quick"
        const val EXTRA_REMOTE_LAUNCH = "extra_remote_launch"
        const val EXTRA_REMOTE_PRAYER_ID = "extra_remote_prayer_id"
        const val EXTRA_REMOTE_PRAYER_NAME = "extra_remote_prayer_name"
        const val EXTRA_REMOTE_TARGET_RAKATS = "extra_remote_target_rakats"
        const val EXTRA_REMOTE_MASBUQ_OFFSET = "extra_remote_masbuq_offset"
        const val EXTRA_REMOTE_OPEN_CALIBRATION = "extra_remote_open_calibration"
    }
}
