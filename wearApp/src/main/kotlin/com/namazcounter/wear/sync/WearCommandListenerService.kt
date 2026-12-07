package com.namazcounter.wear.sync

import android.annotation.SuppressLint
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
                val clampedMasbuq = cmd.masbuqOffset.coerceIn(0, (targetRakats - 1).coerceAtLeast(0))
                // Defer coordinator W2/W3 transition & FGS launch until WearMainActivity actually opens
                // so a background activity launch (BAL) denial never leaves stale W3_ACTIVE state.
                launchWatchActivity {
                    putExtra(WearMainActivity.EXTRA_REMOTE_LAUNCH, true)
                    putExtra(WearMainActivity.EXTRA_REMOTE_PRAYER_ID, prayer.id)
                    putExtra(WearMainActivity.EXTRA_REMOTE_PRAYER_NAME, prayer.name)
                    putExtra(WearMainActivity.EXTRA_REMOTE_TARGET_RAKATS, targetRakats)
                    putExtra(WearMainActivity.EXTRA_REMOTE_MASBUQ_OFFSET, clampedMasbuq)
                }
            }
            WearDataLayerPaths.CALIBRATION_COACH_PATH -> {
                if (shouldIgnoreRemoteCommand(WearSessionCoordinator.state.value)) {
                    return
                }
                launchWatchActivity {
                    putExtra(WearMainActivity.EXTRA_REMOTE_OPEN_CALIBRATION, true)
                }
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

    // FLAG_ACTIVITY_NEW_TASK is required by Android whenever starting an Activity from a Service
    // context; WearMainActivity declares launchMode="singleTop" and taskAffinity="" in the
    // manifest so Wear Recents never duplicates tasks.
    @SuppressLint("WearRecents")
    private fun launchWatchActivity(configureExtras: Intent.() -> Unit): Boolean {
        val intent = Intent(this, WearMainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            configureExtras()
        }
        return try {
            startActivity(intent)
            true
        } catch (_: Throwable) {
            // Background Activity Launch (BAL) restricted on this Wear OS build; leave coordinator untouched.
            false
        }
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
