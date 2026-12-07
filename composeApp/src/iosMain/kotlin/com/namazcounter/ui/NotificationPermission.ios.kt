package com.namazcounter.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
actual fun rememberNotificationPermissionState(): NotificationPermissionState {
    return remember {
        object : NotificationPermissionState {
            override val isRequiredOnPlatform: Boolean = false
            override val isGranted: Boolean = true
            override val hasRequestedOnce: Boolean = true
            override val shouldShowRationale: Boolean = false
            override fun launchPermissionRequest() {}
        }
    }
}
