package com.namazcounter.platform

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

actual fun formatHistoryDateTime(timestampMillis: Long): Pair<String, String> {
    val date = Date(timestampMillis)
    val dateFmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
    val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
    return dateFmt.format(date) to timeFmt.format(date)
}

actual fun currentTimeMillis(): Long = System.currentTimeMillis()
