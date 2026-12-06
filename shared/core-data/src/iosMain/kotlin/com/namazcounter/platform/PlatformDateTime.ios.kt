package com.namazcounter.platform

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localeIdentifier
import platform.Foundation.localeWithLocaleIdentifier
import platform.Foundation.timeIntervalSince1970

private const val PREF_APP_LANGUAGE = "app_selected_language"

private data class CachedIosFormatters(
    val localeId: String,
    val dateFormatter: NSDateFormatter,
    val timeFormatter: NSDateFormatter,
)

private val dateTimeLock = PlatformLock()
private var cachedFormatters: CachedIosFormatters? = null

private fun resolveActiveLocaleIdentifier(): String {
    val saved = AppPreferences.getString(PREF_APP_LANGUAGE, "").trim()
    return when (saved) {
        "en", "ar", "hi", "ur" -> saved
        else -> NSLocale.currentLocale.localeIdentifier
    }
}

private fun formattersForCurrentLocaleLocked(): CachedIosFormatters {
    val targetLocaleId = resolveActiveLocaleIdentifier()
    val existing = cachedFormatters
    if (existing != null && existing.localeId == targetLocaleId) {
        return existing
    }
    val nsLocale = NSLocale.localeWithLocaleIdentifier(targetLocaleId)
    val dateFmt = NSDateFormatter().apply {
        locale = nsLocale
        dateFormat = "MMM d, yyyy"
    }
    val timeFmt = NSDateFormatter().apply {
        locale = nsLocale
        dateFormat = "h:mm a"
    }
    return CachedIosFormatters(
        localeId = targetLocaleId,
        dateFormatter = dateFmt,
        timeFormatter = timeFmt,
    ).also { cachedFormatters = it }
}

actual fun formatHistoryDateTime(timestampMillis: Long): Pair<String, String> = dateTimeLock.withLock {
    val date = NSDate.dateWithTimeIntervalSince1970(timestampMillis / 1000.0)
    val fmts = formattersForCurrentLocaleLocked()
    (fmts.dateFormatter.stringFromDate(date) ?: "") to (fmts.timeFormatter.stringFromDate(date) ?: "")
}

actual fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()
