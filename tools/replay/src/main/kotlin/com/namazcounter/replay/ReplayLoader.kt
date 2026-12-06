package com.namazcounter.replay

import com.namazcounter.domain.CrownOrientation
import com.namazcounter.domain.PrayerHandStyle
import com.namazcounter.domain.Vec3
import com.namazcounter.domain.WatchPostureAnchors
import com.namazcounter.domain.WristSide
import java.io.File

/**
 * Pure Kotlin stdlib loader for recorded IMU `.csv` + `.meta.json` pairs.
 * Requires zero external JSON/CSV libraries so `:tools:replay` depends ONLY on
 * `:shared:core-detection` and `:shared:core-prayer`.
 */
object ReplayLoader {

    fun loadDirectory(directory: File): List<RecordedSession> {
        if (!directory.isDirectory) return emptyList()
        val csvFiles = directory.listFiles { f -> f.isFile && f.name.endsWith(".csv") }
            ?.sortedBy { it.name }
            ?: return emptyList()

        return csvFiles.map { csvFile ->
            val baseName = csvFile.name.removeSuffix(".csv")
            val metaFile = File(directory, "$baseName.meta.json")
            loadFromFiles(csvFile, metaFile)
        }
    }

    fun loadFromFiles(csvFile: File, metaFile: File): RecordedSession {
        val samples = parseCsv(csvFile.readText())
        val fallbackId = csvFile.name.removeSuffix(".csv")
        val metadata = if (metaFile.isFile) {
            parseMetaJson(metaFile.readText(), fallbackSessionId = fallbackId)
        } else {
            ReplayMetadata(sessionId = fallbackId)
        }
        return RecordedSession(metadata = metadata, samples = samples)
    }

    /**
     * Parses IMU CSV rows with columns `timestamp_ms,gx,gy,gz,ax,ay,az,wx,wy,wz`
     * (optional header row, skips blank lines and `#` comments).
     */
    fun parseCsv(content: String): List<ReplaySample> {
        val out = mutableListOf<ReplaySample>()
        var headerIndex: Map<String, Int>? = null

        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val cols = line.split(",").map { it.trim() }
            if (cols.size < 10) continue

            // Detect header row
            if (headerIndex == null && cols[0].toLongOrNull() == null) {
                headerIndex = cols.withIndex().associate { it.value.lowercase() to it.index }
                continue
            }

            fun idx(names: List<String>, fallback: Int): Int {
                val map = headerIndex ?: return fallback
                for (name in names) {
                    val found = map[name]
                    if (found != null) return found
                }
                return fallback
            }
            val map = headerIndex
            val isNanosTs = map != null &&
                (map.containsKey("ts_ns") || map.containsKey("timestamp_ns") || map.containsKey("elapsed_realtime_ns")) &&
                !map.containsKey("timestamp_ms") && !map.containsKey("ts_ms")
            val rawTs = cols.getOrNull(
                idx(
                    listOf("timestamp_ms", "ts_ms", "timestamp", "time_ms", "ts_ns", "timestamp_ns", "elapsed_realtime_ns"),
                    0,
                )
            )?.toLongOrNull() ?: continue
            val ts = if (isNanosTs) rawTs / 1_000_000L else rawTs
            val gx = cols.getOrNull(idx(listOf("gx", "grav_x", "gravity_x"), 1))?.toFloatOrNull() ?: continue
            val gy = cols.getOrNull(idx(listOf("gy", "grav_y", "gravity_y"), 2))?.toFloatOrNull() ?: continue
            val gz = cols.getOrNull(idx(listOf("gz", "grav_z", "gravity_z"), 3))?.toFloatOrNull() ?: continue
            val ax = cols.getOrNull(idx(listOf("ax", "lin_ax", "linear_ax", "lin_accel_x", "accel_x"), 4))?.toFloatOrNull() ?: 0f
            val ay = cols.getOrNull(idx(listOf("ay", "lin_ay", "linear_ay", "lin_accel_y", "accel_y"), 5))?.toFloatOrNull() ?: 0f
            val az = cols.getOrNull(idx(listOf("az", "lin_az", "linear_az", "lin_accel_z", "accel_z"), 6))?.toFloatOrNull() ?: 0f
            val wx = cols.getOrNull(idx(listOf("wx", "gyro_x", "gyr_x"), 7))?.toFloatOrNull() ?: 0f
            val wy = cols.getOrNull(idx(listOf("wy", "gyro_y", "gyr_y"), 8))?.toFloatOrNull() ?: 0f
            val wz = cols.getOrNull(idx(listOf("wz", "gyro_z", "gyr_z"), 9))?.toFloatOrNull() ?: 0f

            out.add(ReplaySample(ts, gx, gy, gz, ax, ay, az, wx, wy, wz))
        }
        return out
    }

    /**
     * Parses a `.meta.json` object containing session metadata, participant ID, and optional calibrated posture anchors.
     */
    fun parseMetaJson(content: String, fallbackSessionId: String = "session"): ReplayMetadata {
        val sessionId = extractString(content, "sessionId")
            ?: extractString(content, "session_id")
            ?: fallbackSessionId
        val participantId = extractString(content, "participantId")
            ?: extractString(content, "participant_id")
            ?: "P01"
        val prayerId = extractString(content, "prayerId")
            ?: extractString(content, "prayer_id")
            ?: "fajr_fard"
        val prayerName = extractString(content, "prayerName")
            ?: extractString(content, "prayer_name")
            ?: "Fajr"
        val targetRakats = extractInt(content, "targetRakats")
            ?: extractInt(content, "target_rakats")
            ?: 2
        val expectedRakats = extractInt(content, "expectedRakats")
            ?: extractInt(content, "expected_rakats")
            ?: targetRakats
        val wristSide = WristSide.fromStorageKey(
            extractString(content, "wristSide") ?: extractString(content, "wrist_side")
        )
        val crownOrientation = CrownOrientation.fromStorageKey(
            extractString(content, "crownOrientation") ?: extractString(content, "crown_orientation")
        )
        val handStyle = PrayerHandStyle.fromStorageKey(
            extractString(content, "handStyle") ?: extractString(content, "hand_style")
        )
        val nominalHz = extractInt(content, "nominalHz")
            ?: extractInt(content, "sample_rate_hz")
            ?: 50
        val expectedMissedSujoodWarnings = extractInt(content, "expectedMissedSujoodWarnings")
            ?: extractInt(content, "expected_missed_sujood_warnings")
        val expectUncertainConfidence = extractBoolean(content, "expectUncertainConfidence")
            ?: extractBoolean(content, "expect_uncertain_confidence")
            ?: false
        val expectGapEvents = extractBoolean(content, "expectGapEvents")
            ?: extractBoolean(content, "expect_gap_events")
            ?: false

        val qiyam = extractVec3(content, "qiyam")
        val ruku = extractVec3(content, "ruku")
        val sajda = extractVec3(content, "sajda")
        val jalsa = extractVec3(content, "jalsa")
        val anchors = if (qiyam != null && ruku != null && sajda != null && jalsa != null) {
            WatchPostureAnchors(
                qiyam = qiyam.normalized(),
                ruku = ruku.normalized(),
                sajda = sajda.normalized(),
                jalsa = jalsa.normalized(),
                handStyle = handStyle,
            )
        } else {
            null
        }

        return ReplayMetadata(
            sessionId = sessionId,
            participantId = participantId,
            prayerId = prayerId,
            prayerName = prayerName,
            targetRakats = targetRakats,
            expectedRakats = expectedRakats,
            wristSide = wristSide,
            crownOrientation = crownOrientation,
            handStyle = handStyle,
            nominalHz = nominalHz,
            expectedMissedSujoodWarnings = expectedMissedSujoodWarnings,
            expectUncertainConfidence = expectUncertainConfidence,
            expectGapEvents = expectGapEvents,
            anchors = anchors,
        )
    }

    private fun extractString(json: String, key: String): String? {
        val regex = Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"")
        return regex.find(json)?.groupValues?.getOrNull(1)
    }

    private fun extractInt(json: String, key: String): Int? {
        val regex = Regex("\"$key\"\\s*:\\s*(-?\\d+)")
        return regex.find(json)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun extractBoolean(json: String, key: String): Boolean? {
        val regex = Regex("\"$key\"\\s*:\\s*(true|false)")
        return regex.find(json)?.groupValues?.getOrNull(1)?.toBooleanStrictOrNull()
    }

    private fun extractVec3(json: String, key: String): Vec3? {
        val regex = Regex("\"$key\"\\s*:\\s*\\[\\s*([^\\]]+)\\s*]")
        val raw = regex.find(json)?.groupValues?.getOrNull(1) ?: return null
        val parts = raw.split(",").mapNotNull { it.trim().toFloatOrNull() }
        if (parts.size < 3) return null
        return Vec3(parts[0], parts[1], parts[2])
    }
}
