package com.namazcounter.platform

import androidx.compose.runtime.Composable
import com.namazcounter.domain.SensorHealthReport
import com.namazcounter.domain.SensorSnapshot
import com.namazcounter.domain.fusion.CalibrationWizardProgress
import com.namazcounter.domain.fusion.FusionEngine
import com.namazcounter.domain.fusion.FusionStatus

/**
 * Thread-safe host pairing a [FusionEngine] with a [PlatformLock] so platform sensor worker
 * threads can run the 50 Hz V3 fusion pipeline off the main thread while UI actions safely
 * trigger calibration, resets, or manual rakat sync.
 *
 * Units: delegates to [FusionEngine] (`deg`, `m`, `m/s²`, `rad/s`, `ms`).
 * Frame: device -> world -> body-segment.
 */
class FusionPipelineHost(
    val engine: FusionEngine,
    val lock: PlatformLock = PlatformLock(),
) {
    inline fun <T> withEngine(crossinline block: (FusionEngine) -> T): T = lock.withLock { block(engine) }
}

/**
 * Streams real-time hardware sensors while [enabled] is true:
 * - Legacy [SensorSnapshot] via [onSample] (used by `LEGACY` engine, `CameraContextGuard`, and health UI).
 * - Detection V3 multi-sensor pipeline via [fusionHost] (processed off the main thread at 50 Hz,
 *   emitting [FusionStatus] to [onFusionStatus] at ~10 Hz for UI and immediately on discrete prayer events,
 *   plus [CalibrationWizardProgress] to [onWizardProgress] during guided calibration).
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
    walkingGuardEnabled: Boolean = false,
    fusionHost: FusionPipelineHost? = null,
    onFusionStatus: ((FusionStatus) -> Unit)? = null,
    onWizardProgress: ((CalibrationWizardProgress) -> Unit)? = null,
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
