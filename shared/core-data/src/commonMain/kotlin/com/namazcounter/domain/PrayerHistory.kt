package com.namazcounter.domain

import com.namazcounter.platform.AppPreferences
import com.namazcounter.platform.PlatformLock
import com.namazcounter.platform.currentTimeMillis
import com.namazcounter.platform.formatHistoryDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Record of a tracked prayer session persisted in local device storage.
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
) {
    val reachedTarget: Boolean
        get() = completedRakats >= targetRakats && targetRakats > 0
}

/**
 * Aggregated summary of saved prayer sessions from local storage.
 */
data class SessionHistorySummary(
    val totalRakats: Int,
    val totalSessions: Int,
    val todayRakats: Int,
    val completedTargetSessions: Int,
    val averageRakatsPerSession: Float,
    val lastSession: PrayerHistoryRecord?
)

/**
 * Thread-safe cross-platform local storage repository for saving, updating, and summarizing
 * rakats performed across prayer sessions.
 */
object PrayerHistoryRepository {
    private const val PREFS_KEY = "prayer_history_records"
    private const val TOTAL_RAKATS_KEY = "prayer_history_total_rakats"
    private const val DELIMITER = ";;"

    private val lock = PlatformLock()
    private val records = mutableListOf<PrayerHistoryRecord>()
    private var isLoaded = false
    private var nextSequence = 0
    private val _history = MutableStateFlow<List<PrayerHistoryRecord>>(emptyList())

    val history: StateFlow<List<PrayerHistoryRecord>>
        get() {
            lock.withLock { ensureLoadedLocked() }
            return _history.asStateFlow()
        }

    private fun sanitize(value: String): String =
        value.replace(DELIMITER, " ").replace("\n", " ").replace("\r", " ").trim()

    internal fun sanitizeId(value: String): String = sanitize(value)

    private fun ensureLoadedLocked() {
        if (isLoaded) return
        isLoaded = true
        records.clear()
        val raw = AppPreferences.getString(PREFS_KEY, "")
        if (raw.isNotBlank()) {
            val lines = raw.split("\n")
            for (line in lines) {
                if (line.isBlank()) continue
                val parts = line.split(DELIMITER)
                if (parts.size >= 8) {
                    try {
                        val completed = parts[2].toInt()
                        if (completed > 0) {
                            records.add(
                                PrayerHistoryRecord(
                                    id = parts[0],
                                    prayerName = parts[1],
                                    completedRakats = completed,
                                    targetRakats = parts[3].toInt(),
                                    missedRukuCount = parts[4].toInt(),
                                    timestampMillis = parts[5].toLong(),
                                    dateLabel = parts[6],
                                    timeLabel = parts[7]
                                )
                            )
                        }
                    } catch (_: Throwable) {}
                }
            }
        }
        for (rec in records) {
            val suffix = rec.id.substringAfterLast('_', "").toIntOrNull()
            if (suffix != null && suffix > nextSequence) {
                nextSequence = suffix
            }
        }
        _history.value = records.toList().reversed()
    }

    private fun persistLocked() {
        val serialized = records.joinToString("\n") { rec ->
            listOf(
                sanitize(rec.id),
                sanitize(rec.prayerName),
                rec.completedRakats.toString(),
                rec.targetRakats.toString(),
                rec.missedRukuCount.toString(),
                rec.timestampMillis.toString(),
                sanitize(rec.dateLabel),
                sanitize(rec.timeLabel)
            ).joinToString(DELIMITER)
        }
        AppPreferences.setString(PREFS_KEY, serialized)
        AppPreferences.setString(TOTAL_RAKATS_KEY, records.sumOf { it.completedRakats }.toString())
        _history.value = records.toList().reversed()
    }

    fun getAll(): List<PrayerHistoryRecord> = lock.withLock {
        ensureLoadedLocked()
        records.toList().reversed()
    }

    /**
     * Saves a new session record or updates an active session in place by [sessionId].
     * If [completedRakats] drops back to 0 (e.g., via manual adjustment), any previously
     * saved entry for [sessionId] is removed so empty sessions are never stored.
     */
    fun upsertSession(
        sessionId: String,
        prayerName: String,
        completedRakats: Int,
        targetRakats: Int,
        missedRukuCount: Int,
        timestampMillis: Long
    ) = lock.withLock {
        ensureLoadedLocked()
        val safeId = sanitize(sessionId)
        val existingIdx = records.indexOfFirst { it.id == safeId }
        if (completedRakats <= 0) {
            if (existingIdx >= 0) {
                records.removeAt(existingIdx)
                persistLocked()
            }
            return@withLock
        }

        val (dateStr, timeStr) = formatHistoryDateTime(timestampMillis)
        val record = PrayerHistoryRecord(
            id = safeId,
            prayerName = sanitize(prayerName),
            completedRakats = completedRakats,
            targetRakats = targetRakats,
            missedRukuCount = missedRukuCount.coerceAtLeast(0),
            timestampMillis = timestampMillis,
            dateLabel = sanitize(dateStr),
            timeLabel = sanitize(timeStr)
        )
        if (existingIdx >= 0) {
            records[existingIdx] = record
        } else {
            records.add(record)
        }
        persistLocked()
    }

    fun recordSession(
        prayerName: String,
        completedRakats: Int,
        targetRakats: Int,
        missedRukuCount: Int,
        timestampMillis: Long
    ) = lock.withLock {
        if (completedRakats <= 0) return@withLock
        ensureLoadedLocked()
        var candidateId: String
        do {
            nextSequence += 1
            candidateId = "${timestampMillis}_$nextSequence"
        } while (records.any { it.id == candidateId })
        upsertSession(
            sessionId = candidateId,
            prayerName = prayerName,
            completedRakats = completedRakats,
            targetRakats = targetRakats,
            missedRukuCount = missedRukuCount,
            timestampMillis = timestampMillis
        )
    }

    fun totalRakatsPrayed(): Int = lock.withLock {
        ensureLoadedLocked()
        records.sumOf { it.completedRakats }
    }

    fun summary(
        recordsList: List<PrayerHistoryRecord> = getAll(),
        nowMillis: Long = currentTimeMillis()
    ): SessionHistorySummary {
        val todayLabel = sanitize(formatHistoryDateTime(nowMillis).first)
        val totalRakats = recordsList.sumOf { it.completedRakats }
        val totalSessions = recordsList.size
        val todayRakats = recordsList
            .filter { it.dateLabel == todayLabel }
            .sumOf { it.completedRakats }
        val completedTarget = recordsList.count { it.reachedTarget }
        val avg = if (totalSessions > 0) totalRakats.toFloat() / totalSessions else 0f
        return SessionHistorySummary(
            totalRakats = totalRakats,
            totalSessions = totalSessions,
            todayRakats = todayRakats,
            completedTargetSessions = completedTarget,
            averageRakatsPerSession = avg,
            lastSession = recordsList.firstOrNull()
        )
    }

    fun deleteSession(id: String) = lock.withLock {
        ensureLoadedLocked()
        val safeId = sanitize(id)
        val removed = records.removeAll { it.id == safeId || it.id == id }
        if (removed) {
            persistLocked()
        }
    }

    fun clearAll() = lock.withLock {
        ensureLoadedLocked()
        records.clear()
        persistLocked()
    }

    /** Forces a fresh reload from underlying local storage (useful for persistence verification). */
    fun reloadFromStorage() = lock.withLock {
        isLoaded = false
        ensureLoadedLocked()
    }
}
