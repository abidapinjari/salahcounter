package com.namazcounter.ui

import androidx.compose.runtime.Composable

interface CameraPermissionState {
    val isGranted: Boolean
    fun launchPermissionRequest()
}

@Composable
expect fun rememberCameraPermissionState(): CameraPermissionState
