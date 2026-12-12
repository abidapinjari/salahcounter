package com.namazcounter.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

/**
 * Callback notified by the platform camera layer when the camera stream is interrupted (true)
 * or recovers (false), allowing the active PrayerSession to pause and resume safely.
 */
val LocalOnCameraInterrupted = compositionLocalOf<(Boolean) -> Unit> { {} }

/**
 * Observes platform host lifecycle background/foreground transitions so an active prayer session
 * pauses when backgrounded and resumes safely on return.
 */
@Composable
expect fun SessionLifecycleObserver(
    onPause: () -> Unit,
    onResume: () -> Unit,
)

/**
 * Returns true on platforms that lack a background foreground-service wake lock for Pocket Mode
 * (iOS) so the app keeps the idle timer disabled behind the pure-black OLED pocket shield instead
 * of letting auto-lock freeze CoreMotion mid-prayer. Returns false on Android where
 * PrayerSensorForegroundService + PARTIAL_WAKE_LOCK keeps sensors streaming with screen off.
 */
expect fun shouldKeepScreenAwakeInPocket(): Boolean

/**
 * Pure policy deciding whether the screen awake flag should be active for the current session.
 */
internal fun shouldKeepScreenAwakeForSession(
    isPaused: Boolean,
    isPocketMode: Boolean,
    isCameraOrMatMode: Boolean,
    pocketShieldActive: Boolean,
    keepAwakeInPocket: Boolean = shouldKeepScreenAwakeInPocket(),
    isDebugRecording: Boolean = false,
): Boolean {
    if (isPaused) return false
    if (isDebugRecording) return true
    if (isPocketMode && keepAwakeInPocket) return true
    return !pocketShieldActive && isCameraOrMatMode
}

/**
 * Keeps the screen awake while [enabled] is true (used for active Camera and Prayer Mat sessions,
 * and on iOS during active Pocket sessions behind the OLED-black touch shield so CoreMotion does
 * not freeze when auto-lock triggers).
 */
@Composable
expect fun KeepScreenAwakeEffect(enabled: Boolean)
