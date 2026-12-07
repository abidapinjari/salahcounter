package com.namazcounter.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.namazcounter.platform.AppPreferences

private const val PREF_NOTIF_PERM_REQUESTED = "phone_notif_perm_requested_once"

@Composable
actual fun rememberNotificationPermissionState(): NotificationPermissionState {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isRequired = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun checkGranted(): Boolean {
        if (!isRequired) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    var granted by remember { mutableStateOf(checkGranted()) }
    var requestedOnce by remember {
        mutableStateOf(AppPreferences.getBoolean(PREF_NOTIF_PERM_REQUESTED, false))
    }

    // Refresh permission state when returning from Android Notification Settings
    DisposableEffect(lifecycleOwner, isRequired) {
        if (!isRequired) return@DisposableEffect onDispose { }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = checkGranted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isOk ->
        granted = isOk
        requestedOnce = true
        AppPreferences.setBoolean(PREF_NOTIF_PERM_REQUESTED, true)
    }

    return remember(isRequired, granted, requestedOnce) {
        object : NotificationPermissionState {
            override val isRequiredOnPlatform: Boolean get() = isRequired
            override val isGranted: Boolean get() = granted
            override val hasRequestedOnce: Boolean get() = requestedOnce

            override fun launchPermissionRequest() {
                if (!isRequired || granted) return
                requestedOnce = true
                AppPreferences.setBoolean(PREF_NOTIF_PERM_REQUESTED, true)
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }

            override fun openAppSettings() {
                val notifIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    context.startActivity(notifIntent)
                } catch (_: Throwable) {
                    val fallback = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(fallback)
                    } catch (_: Throwable) { }
                }
            }
        }
    }
}
