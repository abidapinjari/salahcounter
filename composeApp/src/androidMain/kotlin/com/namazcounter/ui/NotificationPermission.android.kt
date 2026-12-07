package com.namazcounter.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.namazcounter.platform.AppPreferences

private const val PREF_NOTIF_PERM_REQUESTED = "phone_notif_perm_requested_once"

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
actual fun rememberNotificationPermissionState(): NotificationPermissionState {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val isRequired = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun checkGranted(): Boolean {
        if (!isRequired) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun checkShouldShowRationale(): Boolean {
        if (!isRequired || activity == null) return false
        return ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.POST_NOTIFICATIONS,
        )
    }

    var granted by remember { mutableStateOf(checkGranted()) }
    var shouldShowRationale by remember { mutableStateOf(checkShouldShowRationale()) }
    var requestedOnce by remember {
        mutableStateOf(AppPreferences.getBoolean(PREF_NOTIF_PERM_REQUESTED, false))
    }

    // Refresh permission and rationale state when returning from Android Notification Settings
    DisposableEffect(lifecycleOwner, isRequired, activity) {
        if (!isRequired) return@DisposableEffect onDispose { }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = checkGranted()
                shouldShowRationale = checkShouldShowRationale()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isOk ->
        granted = isOk
        shouldShowRationale = checkShouldShowRationale()
        requestedOnce = true
        AppPreferences.setBoolean(PREF_NOTIF_PERM_REQUESTED, true)
    }

    return remember(isRequired, granted, requestedOnce, shouldShowRationale) {
        object : NotificationPermissionState {
            override val isRequiredOnPlatform: Boolean get() = isRequired
            override val isGranted: Boolean get() = granted
            override val hasRequestedOnce: Boolean get() = requestedOnce
            override val shouldShowRationale: Boolean get() = shouldShowRationale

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
