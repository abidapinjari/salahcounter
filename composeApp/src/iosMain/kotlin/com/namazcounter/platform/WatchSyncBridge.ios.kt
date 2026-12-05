package com.namazcounter.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Graceful no-op iOS stub until Phase 8 (WatchConnectivity / watchOS companion).
 * Guarantees zero Play Services Wearable dependencies in iOS builds.
 */
actual object PhoneWatchSyncBridge {
    private val _state = MutableStateFlow(
        WatchConnectionState(
            isSupported = false,
            isConnected = false,
            connectedNodeName = null,
            liveMirror = null,
            syncedSessionCount = 0,
            receivedTraceCount = 0,
            lastStatusMessage = "Apple Watch companion sync planned in Phase 8",
        ),
    )

    actual val state: StateFlow<WatchConnectionState> = _state.asStateFlow()

    actual fun refreshConnection() {
        // No-op on iOS until Phase 8
    }

    actual fun launchPrayerOnWatch(
        prayerId: String,
        prayerName: String,
        targetRakats: Int,
        masbuqOffset: Int,
    ) {
        // No-op on iOS until Phase 8
    }

    actual fun openWatchCalibrationCoach() {
        // No-op on iOS until Phase 8
    }

    actual fun speakCoachPrompt(text: String) {
        // Visual prompts remain active on screen; iOS AVSpeechSynthesizer wired in Phase 8
    }

    actual fun stopCoachSpeech() {
        // No-op
    }

    actual fun exportTextToLocalFile(filename: String, content: String): String? =
        "Ready ($filename, ${content.length} chars)"

    actual fun clearSyncedStateAndFiles() {
        // No-op on iOS until Phase 8
    }
}
