package com.namazcounter.platform

import kotlinx.coroutines.flow.StateFlow

/**
 * Platform-native App Store / Google Play actions (zero background network calls).
 *
 * - In-app review uses StoreKit 2 `AppStore.requestReview(in:)` on iOS 16+ (with
 *   `SKStoreReviewController.requestReview(in:)` fallback on iOS 15) and Google Play
 *   In-App Review API on Android via Play Store IPC without requesting any `INTERNET` permission.
 * - Update checking uses Google Play Flexible In-App Updates via Play Store IPC on Android
 *   (surface restart banner when downloaded) and hands off to `itms-apps://` on iOS when tapped.
 */
expect object PlatformStoreActions {
    val isIosPlatform: Boolean
    val isUpdateDownloaded: StateFlow<Boolean>
    fun requestInAppReview(userInitiated: Boolean)
    fun openStoreForUpdates()
    fun checkForFlexibleUpdate()
    fun refreshDownloadedUpdateState()
    fun completeFlexibleUpdate()
}

/**
 * Detects the device's preferred primary ISO-639-1 language code (e.g. `"en"`, `"ar"`, `"hi"`, `"ur"`)
 * for first-launch locale seeding before the user manually selects a language.
 */
expect fun detectSystemLanguageCode(): String
