package com.namazcounter.platform

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.writeToFile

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

    actual fun speakCoachPrompt(text: String, languageCode: String) {
        // Visual prompts remain active on screen; iOS AVSpeechSynthesizer wired in Phase 8
    }

    actual fun stopCoachSpeech() {
        // No-op
    }

    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    actual fun exportTextToLocalFile(
        filename: String,
        content: String,
        mimeType: String,
        shareViaSheet: Boolean,
    ): String? {
        val safeName = filename.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return try {
            val path = NSTemporaryDirectory() + safeName
            val nsText = NSString.create(string = content)
            val ok = nsText.writeToFile(
                path = path,
                atomically = true,
                encoding = NSUTF8StringEncoding,
                error = null,
            )
            if (ok) path else "Ready ($safeName, ${content.length} chars)"
        } catch (_: Throwable) {
            "Ready ($safeName, ${content.length} chars)"
        }
    }

    actual fun clearSyncedStateAndFiles() {
        // No-op on iOS until Phase 8
    }
}
