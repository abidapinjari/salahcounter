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
 * Keeps the screen awake while [enabled] is true (used for active Camera and Prayer Mat sessions
 * so the device does not auto-lock mid-prayer, while Pocket Mode remains free to dim/lock safely).
 */
@Composable
expect fun KeepScreenAwakeEffect(enabled: Boolean)
