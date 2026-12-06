package com.namazcounter.wear.sync

import android.content.Intent
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.namazcounter.domain.DebugTraceAckPayload
import com.namazcounter.domain.LaunchWatchCommand
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.Prayers
import com.namazcounter.domain.WearDataLayerPaths
import com.namazcounter.platform.AppPreferences
import com.namazcounter.wear.WearMainActivity
import com.namazcounter.wear.service.WearPrayerSensorService
import com.namazcounter.wear.session.PrayerSelection
import com.namazcounter.wear.session.WearRoute
import com.namazcounter.wear.session.WearSessionCoordinator
import com.namazcounter.wear.session.WearSessionUiState
import kotlinx.serialization.json.Json

/**
 * Receives companion commands and debug-trace acknowledgements from Phone over Wear MessageClient.
 *
 * - `/rakaat/launch_watch`: Opens `WearMainActivity` with pre-selected prayer & Masbuq offset
 *   (strictly ignored if an active prayer, unreviewed W4 draft, or W7 interruption modal is open).
 * - `/rakaat/calibration_coach`: Opens `WearMainActivity` directly onto W6 Calibration Wizard
 *   (strictly ignored if an active prayer, unreviewed W4 draft, or W7 interruption modal is open).
 * - `/rakaat/debug_trace_ack`: Verifies checksum and auto-deletes acknowledged debug CSV on Watch.
 */
class WearCommandListenerService : WearableListenerService() {

    private val json = Json { ignoreUnknownKeys = true }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        AppPreferences.init(applicationContext)
        WearSessionCoordinator.loadPreferences(filesDir)
        when (messageEvent.path) {
            WearDataLayerPaths.LAUNCH_WATCH_PATH -> {
                if (shouldIgnoreRemoteCommand(WearSessionCoordinator.state.value)) {
                    return
                }
                val cmd = try {
                    json.decodeFromString<LaunchWatchCommand>(messageEvent.data.decodeToString())
                } catch (_: Throwable) {
                    null
                } ?: return
                val targetRakats = cmd.targetRakats.coerceIn(1, 20)
                val prayer = Prayers.all.firstOrNull { it.id == cmd.prayerId }
                    ?.copy(rakats = targetRakats)
                    ?: Prayer(cmd.prayerId, cmd.prayerName.ifBlank { "Prayer" }, targetRakats)
                val selection = PrayerSelection(
                    prayer = prayer,
                    masbuqOffset = cmd.masbuqOffset.coerceIn(0, (targetRakats - 1).coerceAtLeast(0)),
                    isTaraweeh = prayer.id == "taraweeh",
                    taraweehSetSize = targetRakats,
                )
                val shouldStartImmediately = WearSessionCoordinator.onSelectPrayerFromW1(selection)
                // Hand off Quick Start FGS launch to foreground WearMainActivity (avoids API 31+ background FGS restriction)
                launchWatchActivity(autoStartQuick = shouldStartImmediately)
            }
            WearDataLayerPaths.CALIBRATION_COACH_PATH -> {
                if (shouldIgnoreRemoteCommand(WearSessionCoordinator.state.value)) {
                    return
                }
                WearSessionCoordinator.openCalibration()
                launchWatchActivity(autoStartQuick = false)
            }
            WearDataLayerPaths.DEBUG_TRACE_ACK_PATH -> {
                val ack = try {
                    json.decodeFromString<DebugTraceAckPayload>(messageEvent.data.decodeToString())
                } catch (_: Throwable) {
                    null
                }
                if (ack != null) {
                    WearSyncManager.handleDebugTraceAck(filesDir, ack)
                    WearSessionCoordinator.loadPreferences(filesDir)
                }
            }
        }
    }

    private fun launchWatchActivity(autoStartQuick: Boolean) {
        val intent = Intent(this, WearMainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (autoStartQuick) {
                putExtra(WearMainActivity.EXTRA_AUTO_START_QUICK, true)
            }
        }
        startActivity(intent)
    }

    companion object {
        /**
         * Returns `true` when remote Phone launch/calibration commands MUST be ignored so they never
         * overwrite an in-progress prayer (W3), an unreviewed prayer draft (W4), an active calibration (W6),
         * or a recovery modal (W7).
         */
        fun shouldIgnoreRemoteCommand(state: WearSessionUiState): Boolean {
            if (state.isTracking) return true
            return when (state.nav.currentRoute) {
                WearRoute.W3_ACTIVE,
                WearRoute.W4_REVIEW,
                WearRoute.W6_CALIBRATION,
                WearRoute.W7_INTERRUPTION,
                -> true
                else -> false
            }
        }
    }
}
