package com.namazcounter.platform

import com.namazcounter.domain.LiveMirrorPayload
import kotlinx.coroutines.flow.StateFlow

/**
 * Snapshot of Phone <-> Watch companion link state exposed to shared Compose UI.
 * On iOS, [isSupported] is `false` with a graceful Phase 8 placeholder status.
 */
data class WatchConnectionState(
    val isSupported: Boolean = false,
    val isConnected: Boolean = false,
    val connectedNodeName: String? = null,
    val liveMirror: LiveMirrorPayload? = null,
    val lastMirrorReceivedAtMs: Long? = null,
    val lastSyncedAtMs: Long? = null,
    val syncedSessionCount: Int = 0,
    val receivedTraceCount: Int = 0,
    val lastStatusMessage: String? = null,
)

/**
 * Cross-platform bridge for Phone <-> Wear OS Data Layer sync, Calibration Audio Coach TTS,
 * and offline local History JSON/CSV export.
 *
 * - Android (`androidMain`): Uses `play-services-wearable` DataClient, MessageClient, ChannelClient,
 *   and on-device `TextToSpeech` (strictly offline, zero network).
 * - iOS (`iosMain`): Graceful no-op stub until Phase 8 WatchKit/WCSession support.
 */
expect object PhoneWatchSyncBridge {
    val state: StateFlow<WatchConnectionState>
    fun refreshConnection()
    fun launchPrayerOnWatch(prayerId: String, prayerName: String, targetRakats: Int, masbuqOffset: Int)
    fun openWatchCalibrationCoach()
    fun speakCoachPrompt(text: String, languageCode: String = "en")
    fun stopCoachSpeech()
    fun exportTextToLocalFile(
        filename: String,
        content: String,
        mimeType: String = "text/plain",
        shareViaSheet: Boolean = true,
    ): String?
    fun exportTextToLocalFileAsync(
        filename: String,
        content: String,
        mimeType: String = "text/plain",
        shareViaSheet: Boolean = true,
        onComplete: (String?) -> Unit,
    )
    fun clearSyncedStateAndFiles()
}
