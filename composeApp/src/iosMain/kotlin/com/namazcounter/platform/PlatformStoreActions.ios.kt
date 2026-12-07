package com.namazcounter.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.Foundation.NSLocale
import platform.Foundation.NSLog
import platform.Foundation.NSThread
import platform.Foundation.NSURL
import platform.Foundation.preferredLanguages
import platform.StoreKit.SKStoreReviewController
import platform.UIKit.UIApplication
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIWindowScene
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * Swift-to-Kotlin bridge registered by `iosApp/iosApp/AppDelegate.swift` so iOS 16+ invokes
 * modern StoreKit 2 `AppStore.requestReview(in: windowScene)` (avoiding deprecated
 * `SKStoreReviewController` APIs) with automatic fallback on iOS 15.
 */
object IosStoreReviewHook {
    private val lock = PlatformLock()
    private var handler: (() -> Unit)? = null

    fun register(requestReview: () -> Unit) {
        lock.withLock { handler = requestReview }
    }

    internal fun invoke(): Boolean {
        val fn = lock.withLock { handler } ?: return false
        return try {
            fn()
            true
        } catch (_: Throwable) {
            false
        }
    }
}

actual object PlatformStoreActions {
    /**
     * Pre-GA App Store Connect Numeric App ID placeholder.
     * Replace `""` with your numeric App Store Connect ID (e.g., `"6740123456"`) once the
     * App Store Connect record is created so `openStoreForUpdates()` deep-links directly to
     * `itms-apps://apps.apple.com/app/id<APP_STORE_CONNECT_APP_ID>` (falls back to native
     * App Store search while empty; strictly zero background HTTP/URLSession requests).
     */
    private const val APP_STORE_CONNECT_APP_ID = ""

    private val appStoreUpdateUrl: String
        get() = if (APP_STORE_CONNECT_APP_ID.isNotBlank()) {
            "itms-apps://apps.apple.com/app/id$APP_STORE_CONNECT_APP_ID"
        } else {
            "itms-apps://apps.apple.com/search?term=Namaz%20Counter"
        }

    private val _isUpdateDownloaded = MutableStateFlow(false)
    actual val isUpdateDownloaded: StateFlow<Boolean> = _isUpdateDownloaded.asStateFlow()

    actual val isIosPlatform: Boolean = true

    actual fun checkForFlexibleUpdate() {
        // iOS strictly honors Zero-Network policy; users check updates via native App Store link.
    }

    actual fun refreshDownloadedUpdateState() {
        // No-op on iOS.
    }

    actual fun completeFlexibleUpdate() {
        // No-op on iOS.
    }

    @OptIn(ExperimentalForeignApi::class)
    actual fun requestInAppReview(userInitiated: Boolean) {
        runOnMain {
            // Prefer Swift StoreKit 2 `AppStore.requestReview(in:)` registered at app launch.
            if (IosStoreReviewHook.invoke()) return@runOnMain

            // Fallback for iOS 15 or direct Kotlin-only harness without Swift bridge registration.
            try {
                val activeScene = findActiveWindowScene()
                if (activeScene != null) {
                    SKStoreReviewController.requestReviewInScene(activeScene)
                }
            } catch (_: Throwable) {
                // Non-fatal on simulator or restricted environments
            }
        }
    }

    private var loggedMissingAppStoreId = false

    @OptIn(ExperimentalForeignApi::class)
    actual fun openStoreForUpdates() {
        runOnMain {
            if (APP_STORE_CONNECT_APP_ID.isBlank() && !loggedMissingAppStoreId) {
                loggedMissingAppStoreId = true
                NSLog(
                    "%@",
                    "[NamazCounter] Pre-GA notice: APP_STORE_CONNECT_APP_ID is blank in PlatformStoreActions.ios.kt; falling back to App Store search URL until GA numeric App ID is populated.",
                )
            }
            try {
                val url = NSURL.URLWithString(appStoreUpdateUrl) ?: return@runOnMain
                UIApplication.sharedApplication.openURL(
                    url = url,
                    options = emptyMap<Any?, Any>(),
                    completionHandler = null,
                )
            } catch (_: Throwable) {
                // Non-fatal on simulator where App Store app is absent
            }
        }
    }

    private fun findActiveWindowScene(): UIWindowScene? {
        val scenes = UIApplication.sharedApplication.connectedScenes
        var fallback: UIWindowScene? = null
        for (scene in scenes) {
            val windowScene = scene as? UIWindowScene ?: continue
            if (windowScene.activationState == UISceneActivationStateForegroundActive) {
                return windowScene
            }
            if (fallback == null) {
                fallback = windowScene
            }
        }
        return fallback
    }

    private fun runOnMain(block: () -> Unit) {
        if (NSThread.isMainThread()) {
            block()
        } else {
            dispatch_async(dispatch_get_main_queue()) {
                block()
            }
        }
    }
}

actual fun detectSystemLanguageCode(): String {
    return try {
        val primary = NSLocale.preferredLanguages.firstOrNull() as? String ?: return "en"
        primary.substringBefore("-").substringBefore("_").lowercase()
    } catch (_: Throwable) {
        "en"
    }
}
