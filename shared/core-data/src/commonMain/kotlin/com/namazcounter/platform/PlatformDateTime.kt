package com.namazcounter.platform

/**
 * Returns (dateLabel, timeLabel) formatted for user locale from a millisecond epoch timestamp.
 */
expect fun formatHistoryDateTime(timestampMillis: Long): Pair<String, String>

/** Returns current wall-clock epoch time in milliseconds. */
expect fun currentTimeMillis(): Long
