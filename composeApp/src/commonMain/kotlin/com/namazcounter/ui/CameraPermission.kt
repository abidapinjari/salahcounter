package com.namazcounter.ui

import androidx.compose.runtime.Composable

interface CameraPermissionState {
    val isGranted: Boolean
    val isPermanentlyDenied: Boolean
        get() = false
    fun launchPermissionRequest()
    fun openAppSettings() {}
}

@Composable
expect fun rememberCameraPermissionState(): CameraPermissionState
