package com.namazcounter.platform

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.google.android.play.core.review.ReviewManagerFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference
import java.util.Locale

actual object PlatformStoreActions {
    private val lock = Any()
    private var appContext: Context? = null
    private var activityRef: WeakReference<Activity>? = null
    private var updateLauncherRef: WeakReference<ActivityResultLauncher<IntentSenderRequest>>? = null
    private var appUpdateManager: AppUpdateManager? = null
    private var listenerRegistered = false

    private val _isUpdateDownloaded = MutableStateFlow(false)
    actual val isUpdateDownloaded: StateFlow<Boolean> = _isUpdateDownloaded.asStateFlow()

    actual val isIosPlatform: Boolean = false

    private val installStateListener = InstallStateUpdatedListener { state ->
        when (state.installStatus()) {
            InstallStatus.DOWNLOADED -> _isUpdateDownloaded.value = true
            InstallStatus.INSTALLED,
            InstallStatus.CANCELED,
            InstallStatus.FAILED -> _isUpdateDownloaded.value = false
        }
    }

    fun init(context: Context) {
        synchronized(lock) {
            appContext = context.applicationContext
            if (appUpdateManager == null) {
                appUpdateManager = try {
                    AppUpdateManagerFactory.create(context.applicationContext)
                } catch (_: Throwable) {
                    null
                }
            }
        }
    }

    fun attachActivity(
        activity: Activity,
        launcher: ActivityResultLauncher<IntentSenderRequest>,
    ) {
        val manager = synchronized(lock) {
            appContext = activity.applicationContext
            activityRef = WeakReference(activity)
            updateLauncherRef = WeakReference(launcher)
            if (appUpdateManager == null) {
                appUpdateManager = try {
                    AppUpdateManagerFactory.create(activity.applicationContext)
                } catch (_: Throwable) {
                    null
                }
            }
            val mgr = appUpdateManager
            if (mgr != null && !listenerRegistered) {
                try {
                    mgr.registerListener(installStateListener)
                    listenerRegistered = true
                } catch (_: Throwable) {}
            }
            mgr
        }

        // Surface restart banner immediately if an update finished downloading while backgrounded.
        if (manager != null) {
            refreshDownloadedUpdateState()
        }
    }

    fun detachActivity(activity: Activity) {
        synchronized(lock) {
            val current = activityRef?.get()
            if (current == null || current === activity) {
                if (listenerRegistered) {
                    try {
                        appUpdateManager?.unregisterListener(installStateListener)
                    } catch (_: Throwable) {}
                    listenerRegistered = false
                }
                activityRef = null
                updateLauncherRef = null
            }
        }
    }

    actual fun checkForFlexibleUpdate() {
        val (manager, launcher) = synchronized(lock) {
            appUpdateManager to updateLauncherRef?.get()
        }
        if (manager == null) return

        try {
            manager.appUpdateInfo.addOnSuccessListener { info ->
                if (info.installStatus() == InstallStatus.DOWNLOADED) {
                    _isUpdateDownloaded.value = true
                    return@addOnSuccessListener
                }
                val isAvailable = info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE &&
                    info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)
                if (isAvailable && launcher != null) {
                    try {
                        manager.startUpdateFlowForResult(
                            info,
                            launcher,
                            AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build(),
                        )
                    } catch (_: Throwable) {
                        // Non-fatal if Activity is finishing or Play Store flow is unavailable.
                    }
                }
            }
        } catch (_: Throwable) {
            // Gracefully ignore on devices without Google Play Store.
        }
    }

    actual fun refreshDownloadedUpdateState() {
        val manager = synchronized(lock) { appUpdateManager } ?: return
        try {
            manager.appUpdateInfo.addOnSuccessListener { info ->
                _isUpdateDownloaded.value = info.installStatus() == InstallStatus.DOWNLOADED
            }
        } catch (_: Throwable) {
            // Gracefully ignore when Play Store is unavailable (e.g., emulator/sideload).
        }
    }

    actual fun completeFlexibleUpdate() {
        val manager = synchronized(lock) { appUpdateManager } ?: return
        try {
            manager.completeUpdate()
            _isUpdateDownloaded.value = false
        } catch (_: Throwable) {
            _isUpdateDownloaded.value = false
        }
    }

    actual fun requestInAppReview(userInitiated: Boolean) {
        val (ctx, activity) = synchronized(lock) {
            appContext to activityRef?.get()
        }
        if (ctx == null || activity == null || activity.isFinishing || activity.isDestroyed) {
            if (userInitiated) openPlayStoreListing()
            return
        }

        try {
            val reviewManager = ReviewManagerFactory.create(ctx)
            reviewManager.requestReviewFlow()
                .addOnSuccessListener { reviewInfo ->
                    val active = synchronized(lock) { activityRef?.get() }
                    if (active != null && !active.isFinishing && !active.isDestroyed) {
                        try {
                            reviewManager.launchReviewFlow(active, reviewInfo)
                                .addOnFailureListener {
                                    if (userInitiated) openPlayStoreListing()
                                }
                        } catch (_: Throwable) {
                            if (userInitiated) openPlayStoreListing()
                        }
                    } else if (userInitiated) {
                        openPlayStoreListing()
                    }
                }
                .addOnFailureListener {
                    if (userInitiated) openPlayStoreListing()
                }
        } catch (_: Throwable) {
            if (userInitiated) openPlayStoreListing()
        }
    }

    actual fun openStoreForUpdates() {
        openPlayStoreListing()
    }

    private fun openPlayStoreListing() {
        val ctx = synchronized(lock) { appContext } ?: return
        val pkg = ctx.packageName
        try {
            val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(marketIntent)
        } catch (_: Throwable) {
            try {
                val webIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=$pkg"),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(webIntent)
            } catch (_: Throwable) {
                // Gracefully ignore when no store or browser is installed (e.g. emulator)
            }
        }
    }
}

actual fun detectSystemLanguageCode(): String {
    return try {
        Locale.getDefault().language.lowercase(Locale.ROOT)
    } catch (_: Throwable) {
        "en"
    }
}
