package com.namazcounter.platform

import androidx.compose.runtime.Composable
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.RawSensorEvent

/**
 * Multiplatform opt-in permission state for hardware step detection ("Walking guard").
 * - On Android 10+ (API 29+), requests `android.permission.ACTIVITY_RECOGNITION` ONLY when the user
 *   enables "Walking guard (recommended)" in Pocket mode. Never blocks prayer counting if denied.
 * - On Android < 29 and iOS, reports hardware availability / current authorization cleanly.
 */
interface ActivityRecognitionPermissionState {
    val isRequiredOnPlatform: Boolean
    val isGranted: Boolean
    fun launchPermissionRequest()
}

@Composable
expect fun rememberActivityRecognitionPermissionState(): ActivityRecognitionPermissionState

/**
 * Debug-only raw sensor CSV + metadata JSON recorder (`files/recordings/<sessionId>.csv` and
 * `<sessionId>.meta.json`) for offline V3 replay evaluation in `:tools:replay`.
 *
 * Units: timestamps in monotonic `ns`, sensor values in native SI units (`m/s²`, `rad/s`, `hPa`, `lux`, unit quat).
 * Frame: device hardware sensor frame (`RawSensorEvent`).
 */
expect object PhoneDebugRecorder {
    val isDebugBuild: Boolean
    val isRecording: Boolean
    val lastRecordingPath: String?

    fun startRecording(
        mode: TrackingMode,
        prayerName: String,
        expectedRakats: Int,
        calibrationProfileEncoded: String,
    ): Boolean

    fun recordRawEvent(event: RawSensorEvent)

    fun markGroundTruth(label: String)

    fun stopRecording(): String?

    fun shareLastRecording(): Boolean
}
