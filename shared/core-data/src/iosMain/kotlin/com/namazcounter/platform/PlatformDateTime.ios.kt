package com.namazcounter.platform

import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitHour
import platform.Foundation.NSCalendarUnitMinute
import platform.Foundation.NSCalendarUnitWeekday
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.currentLocale
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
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
    fmts.dateFormatter.stringFromDate(date) to fmts.timeFormatter.stringFromDate(date)
}

actual fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

actual fun currentLocalClock(): LocalClockSnapshot = dateTimeLock.withLock {
    val now = NSDate()
    val tz = NSTimeZone.localTimeZone
    val cal = NSCalendar.autoupdatingCurrentCalendar
    val comps = cal.components(
        NSCalendarUnitHour or NSCalendarUnitMinute or NSCalendarUnitWeekday,
        fromDate = now,
    )
    val hour24 = comps.hour.toInt().coerceIn(0, 23)
    val minute = comps.minute.toInt().coerceIn(0, 59)
    val appleWeekday = comps.weekday.toInt()
    val isoDay = if (appleWeekday == 1) 7 else (appleWeekday - 1).coerceIn(1, 6)
    val fmts = formattersForCurrentLocaleLocked()
    fmts.timeFormatter.timeZone = tz
    val formatted = fmts.timeFormatter.stringFromDate(now)
    val abbrev = tz.abbreviationForDate(now)?.trim()?.takeIf { it.isNotEmpty() } ?: tz.name
    LocalClockSnapshot(
        hour24 = hour24,
        minute = minute,
        dayOfWeekIso = isoDay,
        formattedTime = formatted,
        timeZoneAbbrev = abbrev,
    )
}
