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
                }
                if (cmd != null) {
                    val prayer = Prayers.all.firstOrNull { it.id == cmd.prayerId }
                        ?.copy(rakats = cmd.targetRakats.coerceIn(1, 12))
                        ?: Prayer(cmd.prayerId, cmd.prayerName, cmd.targetRakats.coerceIn(1, 12))
                    val selection = PrayerSelection(
                        prayer = prayer,
                        masbuqOffset = cmd.masbuqOffset.coerceIn(0, 3),
                        isTaraweeh = prayer.id == "taraweeh",
                        taraweehSetSize = prayer.rakats,
                    )
                    val shouldStartImmediately = WearSessionCoordinator.onSelectPrayerFromW1(selection)
                    if (shouldStartImmediately) {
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
                }
                launchWatchActivity()
            }
            WearDataLayerPaths.CALIBRATION_COACH_PATH -> {
                if (shouldIgnoreRemoteCommand(WearSessionCoordinator.state.value)) {
                    return
                }
                WearSessionCoordinator.openCalibration()
                launchWatchActivity()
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

    private fun launchWatchActivity() {
        val intent = Intent(this, WearMainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    companion object {
        /**
         * Returns `true` when remote Phone launch/calibration commands MUST be ignored so they never
         * overwrite an in-progress prayer (W3), an unreviewed prayer draft (W4), or a recovery modal (W7).
         */
        fun shouldIgnoreRemoteCommand(state: WearSessionUiState): Boolean {
            if (state.isTracking) return true
            return when (state.nav.currentRoute) {
                WearRoute.W3_ACTIVE,
                WearRoute.W4_REVIEW,
                WearRoute.W7_INTERRUPTION,
                -> true
                else -> false
            }
        }
    }
}
