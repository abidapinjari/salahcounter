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

    actual fun speakCoachPrompt(text: String, languageCode: String) {
        AndroidPhoneWatchSyncAdapter.speakCoachPrompt(text, languageCode)
    }

    actual fun stopCoachSpeech() {
        AndroidPhoneWatchSyncAdapter.stopCoachSpeech()
    }

    actual fun exportTextToLocalFile(
        filename: String,
        content: String,
        mimeType: String,
        shareViaSheet: Boolean,
    ): String? = AndroidPhoneWatchSyncAdapter.exportTextToLocalFile(
        filename = filename,
        content = content,
        mimeType = mimeType,
        shareViaSheet = shareViaSheet,
    )

    actual fun exportTextToLocalFileAsync(
        filename: String,
        content: String,
        mimeType: String,
        shareViaSheet: Boolean,
        onComplete: (String?) -> Unit,
    ) {
        AndroidPhoneWatchSyncAdapter.exportTextToLocalFileAsync(
            filename = filename,
            content = content,
            mimeType = mimeType,
            shareViaSheet = shareViaSheet,
            onComplete = onComplete,
        )
    }

    actual fun clearSyncedStateAndFiles() {
        AndroidPhoneWatchSyncAdapter.clearAllSyncedStateAndFiles()
    }
}
