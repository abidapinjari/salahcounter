package com.namazcounter.domain

import com.namazcounter.platform.AppPreferences
import com.namazcounter.platform.formatHistoryDateTime

/**
 * Record of a tracked prayer session.
 */
data class PrayerHistoryRecord(
    val id: String,
    val prayerName: String,
    val completedRakats: Int,
    val targetRakats: Int,
    val missedRukuCount: Int,
    val timestampMillis: Long,
    val dateLabel: String,
    val timeLabel: String
)

/**
 * Repository for recording, retrieving, and persisting completed prayer sessions.
 */
object PrayerHistoryRepository {
    private const val PREFS_KEY = "prayer_history_records"
    private val records = mutableListOf<PrayerHistoryRecord>()
    private var isLoaded = false

    private fun ensureLoaded() {
        if (isLoaded) return
        isLoaded = true
        records.clear()
        val raw = AppPreferences.getString(PREFS_KEY, "")
        if (raw.isNotBlank()) {
            val lines = raw.split("\n")
            for (line in lines) {
                if (line.isBlank()) continue
                val parts = line.split(";;")
                if (parts.size >= 8) {
                    try {
                        records.add(
                            PrayerHistoryRecord(
                                id = parts[0],
                                prayerName = parts[1],
                                completedRakats = parts[2].toInt(),
                                targetRakats = parts[3].toInt(),
                                missedRukuCount = parts[4].toInt(),
                                timestampMillis = parts[5].toLong(),
                                dateLabel = parts[6],
                                timeLabel = parts[7]
                            )
                        )
                    } catch (_: Throwable) {}
                }
            }
        }
    }

    private fun persist() {
        val serialized = records.joinToString("\n") { rec ->
            "${rec.id};;${rec.prayerName};;${rec.completedRakats};;${rec.targetRakats};;${rec.missedRukuCount};;${rec.timestampMillis};;${rec.dateLabel};;${rec.timeLabel}"
        }
        AppPreferences.setString(PREFS_KEY, serialized)
    }

    fun getAll(): List<PrayerHistoryRecord> {
        ensureLoaded()
        return records.toList().reversed()
    }

    fun recordSession(
        prayerName: String,
        completedRakats: Int,
        targetRakats: Int,
        missedRukuCount: Int,
        timestampMillis: Long
    ) {
        if (completedRakats <= 0) return
        ensureLoaded()
        val (dateStr, timeStr) = formatHistoryDateTime(timestampMillis)
        val record = PrayerHistoryRecord(
            id = "${timestampMillis}_${records.size}",
            prayerName = prayerName,
            completedRakats = completedRakats,
            targetRakats = targetRakats,
            missedRukuCount = missedRukuCount,
            timestampMillis = timestampMillis,
            dateLabel = dateStr,
            timeLabel = timeStr
        )
        records.add(record)
        persist()
    }

    fun totalRakatsPrayed(): Int {
        ensureLoaded()
        return records.sumOf { it.completedRakats }
    }

    fun clearAll() {
        records.clear()
        persist()
    }
}
