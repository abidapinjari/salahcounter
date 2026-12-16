package com.namazcounter.platform

/**
 * Local device wall-clock snapshot in the user's active timezone (100% offline, zero permissions).
 *
 * @property hour24 Local hour in `0..23`.
 * @property minute Local minute in `0..59`.
 * @property dayOfWeekIso ISO-8601 day of week (`1` = Monday .. `5` = Friday .. `7` = Sunday).
 * @property formattedTime Locale-formatted short time (e.g. `"12:15 PM"`).
 * @property timeZoneAbbrev Short timezone label (e.g. `"PST"`, `"IST"`, `"AST"`, `"GMT+5"`).
 */
data class LocalClockSnapshot(
    val hour24: Int,
    val minute: Int,
    val dayOfWeekIso: Int,
    val formattedTime: String,
    val timeZoneAbbrev: String,
)

/**
 * Returns (dateLabel, timeLabel) formatted for user locale from a millisecond epoch timestamp.
 */
expect fun formatHistoryDateTime(timestampMillis: Long): Pair<String, String>

/** Returns current wall-clock epoch time in milliseconds. */
expect fun currentTimeMillis(): Long

/** Returns the current local wall-clock time and timezone abbreviation without network or location access. */
expect fun currentLocalClock(): LocalClockSnapshot
