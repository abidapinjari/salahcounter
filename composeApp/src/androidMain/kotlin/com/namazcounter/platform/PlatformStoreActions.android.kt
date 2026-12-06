package com.namazcounter.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.Locale

actual object PlatformStoreActions {
    private var appContext: Context? = null

    actual val isIosPlatform: Boolean = false

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    actual fun requestInAppReview(userInitiated: Boolean) {
        // On Android we keep zero-network / zero Play Core bloat: only open Play Store listing
        // when explicitly tapped by the user in Settings ("Rate App").
        if (!userInitiated) return
        openPlayStoreListing()
    }

    actual fun openStoreForUpdates() {
        openPlayStoreListing()
    }

    private fun openPlayStoreListing() {
        val ctx = appContext ?: return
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
