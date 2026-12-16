package com.namazcounter.platform

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

actual fun formatHistoryDateTime(timestampMillis: Long): Pair<String, String> {
    val date = Date(timestampMillis)
    val dateFmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
    val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
    return dateFmt.format(date) to timeFmt.format(date)
}

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

actual fun currentLocalClock(): LocalClockSnapshot {
    val tz = TimeZone.getDefault()
    val cal = Calendar.getInstance(tz)
    val now = cal.time
    val hour24 = cal.get(Calendar.HOUR_OF_DAY).coerceIn(0, 23)
    val minute = cal.get(Calendar.MINUTE).coerceIn(0, 59)
    val dow = cal.get(Calendar.DAY_OF_WEEK)
    val isoDay = if (dow == Calendar.SUNDAY) 7 else (dow - 1).coerceIn(1, 6)
    val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault()).apply { timeZone = tz }
    val tzAbbrev = tz.getDisplayName(tz.inDaylightTime(now), TimeZone.SHORT, Locale.getDefault())
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: tz.id
    return LocalClockSnapshot(
        hour24 = hour24,
        minute = minute,
        dayOfWeekIso = isoDay,
        formattedTime = timeFmt.format(now),
        timeZoneAbbrev = tzAbbrev,
    )
}
