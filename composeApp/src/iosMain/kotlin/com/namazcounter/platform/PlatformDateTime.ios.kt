package com.namazcounter.platform

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.dateWithTimeIntervalSince1970

actual fun formatHistoryDateTime(timestampMillis: Long): Pair<String, String> {
    val date = NSDate.dateWithTimeIntervalSince1970(timestampMillis / 1000.0)
    val dateFmt = NSDateFormatter().apply { dateFormat = "MMM d, yyyy" }
    val timeFmt = NSDateFormatter().apply { dateFormat = "h:mm a" }
    return (dateFmt.stringFromDate(date) ?: "") to (timeFmt.stringFromDate(date) ?: "")
}
