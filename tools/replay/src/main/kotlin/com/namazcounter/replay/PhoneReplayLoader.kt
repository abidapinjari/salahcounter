package com.namazcounter.replay

import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.Posture
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.CalibrationProfile
import com.namazcounter.domain.fusion.RawSensorType
import java.io.File

/**
 * Single parsed row from a recorded Detection V3 phone CSV (`t_ns,type,v0,v1,v2,v3,accuracy`).
 *
 * Units: [timestampNanos] in monotonic `ns`; values in SI units (`m/s²`, `rad/s`, `hPa`, `lux`, unit quat).
 * Frame: device hardware sensor frame.
 */
data class PhoneReplayRawRow(
    val timestampNanos: Long,
    val type: RawSensorType,
    val v0: Float,
    val v1: Float,
    val v2: Float,
    val v3: Float,
    val accuracy: Int = 3,
)

/**
 * Single parsed Camera-mode pose row (`t_ns,POSE,gx,gy,gz,hasWorld,<33*4 x,y,z,vis>[,<33*3 wx,wy,wz>]`)
 * or occluded-frame marker (`t_ns,POSE_OCCLUDED,<targetMemoryActive>`).
 */
data class PhoneReplayPoseRow(
    val timestampNanos: Long,
    val frame: PoseFrame?,
    val gravityX: Float = 0f,
    val gravityY: Float = 9.80665f,
    val gravityZ: Float = 0f,
    val targetMemoryActive: Boolean = true,
)

/**
 * Ground-truth marker row (`t_ns,gt,<Q|R|S|J|M|RAKAT_DONE>,0,0,0,3`).
 * Generic manual event markers (`M`, `RAKAT_DONE`) are preserved with `posture = null`
 * and excluded from posture-specific step precision/recall scoring.
 */
data class PhoneGroundTruthMarker(
    val timestampMs: Long,
    val label: String,
    val posture: Posture?,
)

/** Parsed metadata from `<sessionId>.meta.json` accompanying a recorded phone CSV. */
data class PhoneReplayMetadata(
    val sessionId: String,
    val mode: TrackingMode = TrackingMode.POCKET_CHEST,
    val prayer: String = "Fajr",
    val expectedRakats: Int = 2,
    val isNegative: Boolean = false,
    val deviceModel: String = "unknown",
    val calibrationProfile: CalibrationProfile? = null,
    val tempo: String = "normal",
    val placement: String = mode.storageKey,
    val occlusion: String = "none",
    val participant: String = "unknown",
)

/** Complete recorded phone session (metadata + raw sensor events + optional camera poses + ground-truth markers). */
data class RecordedPhoneSession(
    val metadata: PhoneReplayMetadata,
    val events: List<PhoneReplayRawRow>,
    val groundTruth: List<PhoneGroundTruthMarker>,
    val poseFrames: List<PhoneReplayPoseRow> = emptyList(),
)

/**
 * Pure Kotlin stdlib loader for Detection V3 phone debug recordings (`<sessionId>.csv` + `<sessionId>.meta.json`).
 * Supports both sensor-mode recordings and Camera-mode `POSE` / `POSE_OCCLUDED` recordings.
 *
 * Units: `t_ns` in monotonic `ns`, sensor values in SI units, pose coords normalized `[0, 1]`.
 * Frame: device hardware sensor frame & camera image/world pose frame.
 */
object PhoneReplayLoader {

    fun loadDirectory(directory: File): List<RecordedPhoneSession> {
        if (!directory.isDirectory) return emptyList()
        val csvFiles = directory.walkTopDown()
            .filter { f -> f.isFile && f.name.endsWith(".csv") }
            .sortedBy { it.path }
            .toList()
        return csvFiles.map { csvFile ->
            val baseName = csvFile.name.removeSuffix(".csv")
            val metaFile = File(csvFile.parentFile, "$baseName.meta.json")
            loadFromFiles(csvFile, metaFile)
        }
    }

    fun loadFromFiles(csvFile: File, metaFile: File): RecordedPhoneSession {
        val fallbackId = csvFile.name.removeSuffix(".csv")
        val metadata = if (metaFile.isFile) {
            parseMetaJson(metaFile.readText(), fallbackSessionId = fallbackId)
        } else {
            PhoneReplayMetadata(sessionId = fallbackId)
        }
        val parsed = parseCsvFull(csvFile.readText())
        return RecordedPhoneSession(
            metadata = metadata,
            events = parsed.events,
            groundTruth = parsed.groundTruth,
            poseFrames = parsed.poseFrames,
        )
    }

    /** Full parsed CSV bundle including raw sensors, camera pose frames, and ground-truth markers. */
    data class ParsedPhoneCsv(
        val events: List<PhoneReplayRawRow>,
        val groundTruth: List<PhoneGroundTruthMarker>,
        val poseFrames: List<PhoneReplayPoseRow>,
    )

    /**
     * Backward-compatible helper returning `(rawEvents, groundTruthMarkers)`.
     */
    fun parseCsv(content: String): Pair<List<PhoneReplayRawRow>, List<PhoneGroundTruthMarker>> {
        val parsed = parseCsvFull(content)
        return parsed.events to parsed.groundTruth
    }

    /**
     * Parses CSV content including raw sensor rows, `POSE` rows (33 landmarks + optional world landmarks),
     * `POSE_OCCLUDED` rows, and `gt` ground-truth markers (`Q|R|S|J|M|RAKAT_DONE`).
     */
    fun parseCsvFull(content: String): ParsedPhoneCsv {
        val events = ArrayList<PhoneReplayRawRow>()
        val markers = ArrayList<PhoneGroundTruthMarker>()
        val poses = ArrayList<PhoneReplayPoseRow>()

        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val cols = line.split(",")
            if (cols.size < 3) continue
            val tsNs = cols[0].trim().toLongOrNull() ?: continue
            val typeStr = cols[1].trim()

            if (typeStr.equals("gt", ignoreCase = true)) {
                val label = cols[2].trim().uppercase()
                val posture = when (label) {
                    "Q", "QIYAM" -> Posture.QIYAM
                    "R", "RUKU" -> Posture.RUKU
                    "S", "SAJDA" -> Posture.SAJDA
                    "J", "JALSA" -> Posture.JALSA
                    "M", "RAKAT_DONE" -> null
                    else -> null
                }
                markers.add(
                    PhoneGroundTruthMarker(
                        timestampMs = tsNs / 1_000_000L,
                        label = label,
                        posture = posture,
                    )
                )
                continue
            }

            if (typeStr.equals("POSE", ignoreCase = true)) {
                parsePoseRow(tsNs, cols)?.let { poses.add(it) }
                continue
            }

            if (typeStr.equals("POSE_OCCLUDED", ignoreCase = true)) {
                val mem = cols.getOrNull(2)?.trim() != "0"
                poses.add(
                    PhoneReplayPoseRow(
                        timestampNanos = tsNs,
                        frame = null,
                        targetMemoryActive = mem,
                    )
                )
                continue
            }

            val sensorType = parseRawSensorType(typeStr) ?: continue
            val reqAxes = requiredAxisCount(sensorType)
            val v0 = parseFiniteFloatOrNull(cols, 2, required = reqAxes >= 1) ?: continue
            val v1 = parseFiniteFloatOrNull(cols, 3, required = reqAxes >= 2) ?: continue
            val v2 = parseFiniteFloatOrNull(cols, 4, required = reqAxes >= 3) ?: continue
            val v3 = parseFiniteFloatOrNull(cols, 5, required = reqAxes >= 4) ?: continue
            val acc = cols.getOrNull(6)?.trim()?.toIntOrNull() ?: 3
            events.add(
                PhoneReplayRawRow(
                    timestampNanos = tsNs,
                    type = sensorType,
                    v0 = v0,
                    v1 = v1,
                    v2 = v2,
                    v3 = v3,
                    accuracy = acc,
                )
            )
        }

        if (events.size > 1) {
            var sorted = true
            for (i in 1 until events.size) {
                if (events[i].timestampNanos < events[i - 1].timestampNanos) {
                    sorted = false
                    break
                }
            }
            if (!sorted) events.sortBy { it.timestampNanos }
        }
        if (poses.size > 1) {
            poses.sortBy { it.timestampNanos }
        }
        if (markers.size > 1) {
            markers.sortBy { it.timestampMs }
        }

        return ParsedPhoneCsv(events = events, groundTruth = markers, poseFrames = poses)
    }

    private fun parsePoseRow(tsNs: Long, cols: List<String>): PhoneReplayPoseRow? {
        // Format: t_ns,POSE,gx,gy,gz,hasWorld,<33*4 x,y,z,vis>[,<33*3 wx,wy,wz>]
        if (cols.size < 6 + 33 * 4) return null
        val gx = parseFiniteFloatOrNull(cols, 2, required = true) ?: return null
        val gy = parseFiniteFloatOrNull(cols, 3, required = true) ?: return null
        val gz = parseFiniteFloatOrNull(cols, 4, required = true) ?: return null
        val hasWorldFlag = cols[5].trim() == "1"

        val landmarks = ArrayList<Landmark>(33)
        var offset = 6
        for (i in 0 until 33) {
            val x = parseFiniteFloatOrNull(cols, offset, required = true) ?: return null
            val y = parseFiniteFloatOrNull(cols, offset + 1, required = true) ?: return null
            val z = parseFiniteFloatOrNull(cols, offset + 2, required = true) ?: return null
            val vis = parseFiniteFloatOrNull(cols, offset + 3, required = true) ?: return null
            landmarks.add(Landmark(x = x, y = y, z = z, visibility = vis))
            offset += 4
        }

        val worldLandmarks = if (hasWorldFlag && cols.size >= offset + 33 * 3) {
            val world = ArrayList<Landmark>(33)
            var ok = true
            for (i in 0 until 33) {
                val wx = parseFiniteFloatOrNull(cols, offset, required = true)
                val wy = parseFiniteFloatOrNull(cols, offset + 1, required = true)
                val wz = parseFiniteFloatOrNull(cols, offset + 2, required = true)
                if (wx == null || wy == null || wz == null) {
                    ok = false
                    break
                }
                world.add(Landmark(x = wx, y = wy, z = wz, visibility = landmarks[i].visibility))
                offset += 3
            }
            if (ok) world else null
        } else {
            null
        }

        return PhoneReplayPoseRow(
            timestampNanos = tsNs,
            frame = PoseFrame(
                timestampMs = tsNs / 1_000_000L,
                landmarks = landmarks,
                worldLandmarks = worldLandmarks,
            ),
            gravityX = gx,
            gravityY = gy,
            gravityZ = gz,
            targetMemoryActive = true,
        )
    }

    fun parseMetaJson(content: String, fallbackSessionId: String = "phone_session"): PhoneReplayMetadata {
        val sessionId = extractString(content, "sessionId")
            ?: extractString(content, "session_id")
            ?: fallbackSessionId
        val modeRaw = extractString(content, "mode") ?: "POCKET_CHEST"
        val mode = TrackingMode.entries.firstOrNull {
            it.name.equals(modeRaw, ignoreCase = true) || it.storageKey.equals(modeRaw, ignoreCase = true)
        } ?: TrackingMode.POCKET_CHEST
        val prayer = extractString(content, "prayer") ?: "Fajr"
        val expectedRakats = extractInt(content, "expectedRakats")
            ?: extractInt(content, "expected_rakats")
            ?: 2
        val isNegative = extractBoolean(content, "negative")
            ?: extractBoolean(content, "isNegative")
            ?: extractBoolean(content, "is_negative")
            ?: (expectedRakats == 0)
        val deviceModel = extractString(content, "deviceModel")
            ?: extractString(content, "device_model")
            ?: "unknown"
        val profileEncoded = extractString(content, "calibrationProfile")
            ?: extractString(content, "calibration_profile")
        val profile = profileEncoded?.takeIf { it.isNotBlank() }?.let { CalibrationProfile.decodeFromString(it) }
        val tempo = extractString(content, "tempo")?.lowercase() ?: "normal"
        val placement = extractString(content, "placement")?.lowercase() ?: mode.storageKey
        val occlusion = extractString(content, "occlusion")?.lowercase() ?: "none"
        val participant = extractString(content, "participant") ?: "unknown"

        return PhoneReplayMetadata(
            sessionId = sessionId,
            mode = mode,
            prayer = prayer,
            expectedRakats = expectedRakats,
            isNegative = isNegative,
            deviceModel = deviceModel,
            calibrationProfile = profile,
            tempo = tempo,
            placement = placement,
            occlusion = occlusion,
            participant = participant,
        )
    }

    private fun requiredAxisCount(type: RawSensorType): Int = when (type) {
        RawSensorType.GAME_ROTATION_VECTOR, RawSensorType.ROTATION_VECTOR -> 4
        RawSensorType.ACCEL, RawSensorType.GRAVITY, RawSensorType.LINEAR_ACCEL, RawSensorType.GYRO -> 3
        RawSensorType.PROXIMITY, RawSensorType.LIGHT, RawSensorType.PRESSURE, RawSensorType.STEP, RawSensorType.SIGNIFICANT_MOTION -> 1
    }

    private fun parseFiniteFloatOrNull(cols: List<String>, index: Int, required: Boolean): Float? {
        val raw = cols.getOrNull(index)?.trim()
        if (raw.isNullOrEmpty()) {
            return if (required) null else 0f
        }
        val parsed = raw.toFloatOrNull() ?: return null
        return if (parsed.isFinite()) parsed else null
    }

    private fun parseRawSensorType(raw: String): RawSensorType? {
        val norm = raw.uppercase()
        return RawSensorType.entries.firstOrNull { it.name == norm }
    }

    private fun extractString(json: String, key: String): String? {
        val regex = Regex("\"$key\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
        val raw = regex.find(json)?.groupValues?.getOrNull(1) ?: return null
        return unescapeJsonString(raw)
    }

    private fun unescapeJsonString(raw: String): String {
        if (!raw.contains('\\')) return raw
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                when (val next = raw[i + 1]) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(c)
                i += 1
            }
        }
        return sb.toString()
    }

    private fun extractInt(json: String, key: String): Int? {
        val regex = Regex("\"$key\"\\s*:\\s*(-?\\d+)")
        return regex.find(json)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun extractBoolean(json: String, key: String): Boolean? {
        val regex = Regex("\"$key\"\\s*:\\s*(true|false)", RegexOption.IGNORE_CASE)
        return regex.find(json)?.groupValues?.getOrNull(1)?.lowercase()?.toBooleanStrictOrNull()
    }
}
