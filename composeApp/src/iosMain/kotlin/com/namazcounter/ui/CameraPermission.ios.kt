package com.namazcounter.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import platform.AVFoundation.AVAuthorizationStatus
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusDenied
import platform.AVFoundation.AVAuthorizationStatusRestricted
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

private fun currentIosCameraAuthStatus(): AVAuthorizationStatus =
    AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)

internal fun openIosAppSettings() {
    dispatch_async(dispatch_get_main_queue()) {
        val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return@dispatch_async
        if (UIApplication.sharedApplication.canOpenURL(url)) {
            UIApplication.sharedApplication.openURL(
                url = url,
                options = emptyMap<Any?, Any>(),
                completionHandler = null,
            )
        }
    }
}

@Composable
actual fun rememberCameraPermissionState(): CameraPermissionState {
    var status by remember { mutableStateOf(currentIosCameraAuthStatus()) }

    // Refresh authorization status whenever the user returns from iOS Settings
    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        val observer = center.addObserverForName(
            name = UIApplicationWillEnterForegroundNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { _ ->
            status = currentIosCameraAuthStatus()
        }
        onDispose {
            center.removeObserver(observer)
        }
    }

    return remember(status) {
        object : CameraPermissionState {
            override val isGranted: Boolean
                get() = status == AVAuthorizationStatusAuthorized

            override val isPermanentlyDenied: Boolean
                get() = status == AVAuthorizationStatusDenied || status == AVAuthorizationStatusRestricted

            override fun launchPermissionRequest() {
                val latest = currentIosCameraAuthStatus()
                status = latest
                if (latest == AVAuthorizationStatusDenied || latest == AVAuthorizationStatusRestricted) {
                    openIosAppSettings()
                    return
                }
                AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { _ ->
                    dispatch_async(dispatch_get_main_queue()) {
                        status = currentIosCameraAuthStatus()
                    }
                }
            }

            override fun openAppSettings() {
                openIosAppSettings()
            }
        }
    }
}
