package com.namazcounter.platform

/**
 * Platform-native App Store / Google Play actions (zero background network calls).
 *
 * - In-app review uses StoreKit 2 `AppStore.requestReview(in:)` on iOS 16+ (with
 *   `SKStoreReviewController.requestReview(in:)` fallback on iOS 15) and native Play Store
 *   intent on Android without requesting any `INTERNET` permission.
 * - Update checking on iOS strictly honors the Zero-Network policy: no background HTTP calls
 *   to iTunes/App Store endpoints; instead the user can explicitly tap "Check App Store for
 *   Updates" in Settings to open the native App Store app via `itms-apps://`.
 */
expect object PlatformStoreActions {
    val isIosPlatform: Boolean
    fun requestInAppReview(userInitiated: Boolean)
    fun openStoreForUpdates()
}

/**
 * Detects the device's preferred primary ISO-639-1 language code (e.g. `"en"`, `"ar"`, `"hi"`, `"ur"`)
 * for first-launch locale seeding before the user manually selects a language.
 */
expect fun detectSystemLanguageCode(): String
