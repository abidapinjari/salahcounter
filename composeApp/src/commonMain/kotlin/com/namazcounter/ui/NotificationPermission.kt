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
    fun launchPermissionRequest()
    fun openAppSettings() {}
}

@Composable
expect fun rememberNotificationPermissionState(): NotificationPermissionState
