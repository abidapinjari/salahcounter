package com.namazcounter.ui

interface CameraPermissionState {
    val isGranted: Boolean
    fun launchPermissionRequest()
}
