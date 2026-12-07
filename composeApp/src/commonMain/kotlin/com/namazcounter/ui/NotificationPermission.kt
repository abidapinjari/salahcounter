package com.namazcounter.ui

import androidx.compose.runtime.Composable

/**
 * Multiplatform notification permission state for Android 13+ (API 33+) lock-screen tracking
 * progress and sensor-gap alerts. Counting always continues gracefully even if declined.
 */
interface NotificationPermissionState {
    val isRequiredOnPlatform: Boolean
    val isGranted: Boolean
    val hasRequestedOnce: Boolean
    val shouldShowRationale: Boolean
    fun launchPermissionRequest()
    fun openAppSettings() {}
}

/**
 * Android 13+ grants users a second system prompt after a single denial (when
 * [shouldShowRationale] is `true`), and only requires routing to OS Notification Settings once
 * permanently denied ([hasRequestedOnce] is `true` and [shouldShowRationale] is `false`).
 */
internal fun shouldOpenNotificationSettingsInsteadOfPrompt(
    hasRequestedOnce: Boolean,
    shouldShowRationale: Boolean,
): Boolean = hasRequestedOnce && !shouldShowRationale

@Composable
expect fun rememberNotificationPermissionState(): NotificationPermissionState
