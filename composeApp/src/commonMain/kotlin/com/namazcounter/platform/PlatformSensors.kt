package com.namazcounter.platform

import androidx.compose.runtime.Composable
import com.namazcounter.domain.SensorHealthReport
import com.namazcounter.domain.SensorSnapshot

/**
 * Streams real-time fused hardware sensor snapshots (gravity, linear acceleration, gyroscope,
 * rotation vector, optional barometer, proximity, and ambient light) while [enabled] is true.
 *
 * When [keepAliveWhenLocked] is true (Pocket Mode / Prayer Mat Mode), Android runs an explicit
 * foreground sensor service with a partial wake lock so posture detection, rakat counting, and
 * haptic feedback continue uninterrupted even after the user locks their phone screen.
 */
@Composable
expect fun SensorStreamEffect(
    enabled: Boolean,
    keepAliveWhenLocked: Boolean = false,
    sessionLabel: String = "",
    onSample: (SensorSnapshot) -> Unit,
)

/**
 * Updates the live lock-screen / foreground service notification during active Pocket or Mat sessions.
 * Pass [immediate] = true for critical milestones (rakat completion, calibration/re-anchor) to bypass
 * notification debounce coalescing.
 */
expect fun updateLockScreenSensorStatus(title: String, detail: String, immediate: Boolean = false)

/** Immediately probes device hardware sensor availability so missing sensors can be flagged up front. */
expect fun probeDeviceSensorHealth(): SensorHealthReport
