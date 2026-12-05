package com.namazcounter.platform

import kotlinx.coroutines.flow.StateFlow

actual object PhoneWatchSyncBridge {
    actual val state: StateFlow<WatchConnectionState>
        get() = AndroidPhoneWatchSyncAdapter.state

    actual fun refreshConnection() {
        AndroidPhoneWatchSyncAdapter.refreshConnection()
    }

    actual fun launchPrayerOnWatch(
        prayerId: String,
        prayerName: String,
        targetRakats: Int,
        masbuqOffset: Int,
    ) {
        AndroidPhoneWatchSyncAdapter.launchPrayerOnWatch(
            prayerId = prayerId,
            prayerName = prayerName,
            targetRakats = targetRakats,
            masbuqOffset = masbuqOffset,
        )
    }

    actual fun openWatchCalibrationCoach() {
        AndroidPhoneWatchSyncAdapter.openWatchCalibrationCoach()
    }

    actual fun speakCoachPrompt(text: String) {
        AndroidPhoneWatchSyncAdapter.speakCoachPrompt(text)
    }

    actual fun stopCoachSpeech() {
        AndroidPhoneWatchSyncAdapter.stopCoachSpeech()
    }

    actual fun exportTextToLocalFile(filename: String, content: String): String? =
        AndroidPhoneWatchSyncAdapter.exportTextToLocalFile(filename, content)

    actual fun clearSyncedStateAndFiles() {
        AndroidPhoneWatchSyncAdapter.clearAllSyncedStateAndFiles()
    }
}
