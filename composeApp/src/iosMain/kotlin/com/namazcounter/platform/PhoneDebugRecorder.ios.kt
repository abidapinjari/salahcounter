package com.namazcounter.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.RawSensorEvent
import platform.CoreMotion.CMAuthorizationStatusAuthorized
import platform.CoreMotion.CMPedometer

@Composable
actual fun rememberActivityRecognitionPermissionState(): ActivityRecognitionPermissionState {
    return remember {
        val available = CMPedometer.isPedometerEventTrackingAvailable()
        val authorized = available && CMPedometer.authorizationStatus() == CMAuthorizationStatusAuthorized
        object : ActivityRecognitionPermissionState {
            override val isRequiredOnPlatform: Boolean = false
            override val isGranted: Boolean = authorized
            override fun launchPermissionRequest() = Unit
        }
    }
}

actual object PhoneDebugRecorder {
    actual val isDebugBuild: Boolean = false
    actual val isRecording: Boolean = false
    actual val lastRecordingPath: String? = null

    actual fun startRecording(
        mode: TrackingMode,
        prayerName: String,
        expectedRakats: Int,
        calibrationProfileEncoded: String,
        tempo: String,
        placement: String,
        occlusion: String,
        negative: Boolean,
        participant: String,
    ): Boolean = false

    actual fun recordRawEvent(event: RawSensorEvent) = Unit

    actual fun recordPoseFrame(
        frame: PoseFrame,
        gravityX: Float,
        gravityY: Float,
        gravityZ: Float,
    ) = Unit

    actual fun recordPoseOccluded(
        timestampMs: Long,
        targetMemoryActive: Boolean,
    ) = Unit

    actual fun markGroundTruth(label: String) = Unit

    actual fun stopRecording(): String? = null

    actual fun shareLastRecording(): Boolean = false
}
