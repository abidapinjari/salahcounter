package com.namazcounter.wear.session

import com.namazcounter.domain.CorrectionEvent
import com.namazcounter.domain.CrownOrientation
import com.namazcounter.domain.PrayerHandStyle
import com.namazcounter.domain.SessionCheckpoint
import com.namazcounter.domain.Vec3
import com.namazcounter.domain.WatchPostureAnchors
import com.namazcounter.domain.WristSide
import com.namazcounter.platform.AppPreferences
import com.namazcounter.wear.haptics.WearHapticMode
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 4-language parity for standalone Wear OS UI (English, Arabic RTL, Hindi, Urdu RTL).
 */
enum class WearLanguage(
    val code: String,
    val nativeLabel: String,
    val isRtl: Boolean,
) {
    EN("en", "English", false),
    AR("ar", "العربية", true),
    HI("hi", "हिन्दी", false),
    UR("ur", "اردو", true);

    fun next(): WearLanguage {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    companion object {
        fun fromCode(code: String?): WearLanguage =
            entries.firstOrNull { it.code == code } ?: EN
    }
}

/**
 * Persisted standalone Wear OS user preferences (zero network calls).
 */
data class WearUserSettings(
    val hapticMode: WearHapticMode = WearHapticMode.SINGLE_PULSE,
    val quickStartEnabled: Boolean = false,
    val missedSujoodWarningEnabled: Boolean = true,
    val language: WearLanguage = WearLanguage.EN,
    val wristSide: WristSide = WristSide.LEFT,
    val crownOrientation: CrownOrientation = CrownOrientation.CROWN_RIGHT,
    val handStyle: PrayerHandStyle = PrayerHandStyle.FOLDED_CHEST,
    val witrRakats: Int = 3,
    val taraweehSetSize: Int = 2,
    val customRakats: Int = 2,
    val lastPrayerId: String = "fajr_fard",
)

/**
 * Snapshot of a persisted personal 4-posture IMU calibration.
 */
data class WearCalibrationRecord(
    val anchors: WatchPostureAnchors,
    val wristSide: WristSide,
    val crownOrientation: CrownOrientation,
    val minPairSeparationDeg: Float,
    val calibratedAtMs: Long,
)

/**
 * Local offline settings store backed by [AppPreferences].
 */
object WearSettingsStore {
    private const val KEY_HAPTIC_MODE = "wear_haptic_mode"
    private const val KEY_QUICK_START = "wear_quick_start_enabled"
    private const val KEY_MISSED_SUJOOD_WARN = "wear_missed_sujood_warn_enabled"
    private const val KEY_LANGUAGE = "wear_language_code"
    private const val KEY_WRIST_SIDE = "wear_wrist_side"
    private const val KEY_CROWN_ORIENTATION = "wear_crown_orientation"
    private const val KEY_HAND_STYLE = "wear_hand_style"
    private const val KEY_WITR_RAKATS = "wear_witr_rakats"
    private const val KEY_TARAWEEH_SET_SIZE = "wear_taraweeh_set_size"
    private const val KEY_CUSTOM_RAKATS = "wear_custom_rakats"
    private const val KEY_LAST_PRAYER_ID = "wear_last_prayer_id"

    fun load(): WearUserSettings {
        val witr = AppPreferences.getString(KEY_WITR_RAKATS, "3").toIntOrNull() ?: 3
        val taraweeh = AppPreferences.getString(KEY_TARAWEEH_SET_SIZE, "2").toIntOrNull() ?: 2
        val custom = AppPreferences.getString(KEY_CUSTOM_RAKATS, "2").toIntOrNull() ?: 2
        return WearUserSettings(
            hapticMode = WearHapticMode.fromStorageKey(
                AppPreferences.getString(KEY_HAPTIC_MODE, WearHapticMode.SINGLE_PULSE.storageKey),
            ),
            quickStartEnabled = AppPreferences.getBoolean(KEY_QUICK_START, false),
            missedSujoodWarningEnabled = AppPreferences.getBoolean(KEY_MISSED_SUJOOD_WARN, true),
            language = WearLanguage.fromCode(AppPreferences.getString(KEY_LANGUAGE, WearLanguage.EN.code)),
            wristSide = WristSide.fromStorageKey(
                AppPreferences.getString(KEY_WRIST_SIDE, WristSide.LEFT.storageKey),
            ),
            crownOrientation = CrownOrientation.fromStorageKey(
                AppPreferences.getString(KEY_CROWN_ORIENTATION, CrownOrientation.CROWN_RIGHT.storageKey),
            ),
            handStyle = PrayerHandStyle.fromStorageKey(
                AppPreferences.getString(KEY_HAND_STYLE, PrayerHandStyle.FOLDED_CHEST.storageKey),
            ),
            witrRakats = if (witr == 1) 1 else 3,
            taraweehSetSize = if (taraweeh == 4) 4 else 2,
            customRakats = custom.coerceIn(1, 12),
            lastPrayerId = AppPreferences.getString(KEY_LAST_PRAYER_ID, "fajr_fard"),
        )
    }

    fun save(settings: WearUserSettings) {
        AppPreferences.setString(KEY_HAPTIC_MODE, settings.hapticMode.storageKey)
        AppPreferences.setBoolean(KEY_QUICK_START, settings.quickStartEnabled)
        AppPreferences.setBoolean(KEY_MISSED_SUJOOD_WARN, settings.missedSujoodWarningEnabled)
        AppPreferences.setString(KEY_LANGUAGE, settings.language.code)
        AppPreferences.setString(KEY_WRIST_SIDE, settings.wristSide.storageKey)
        AppPreferences.setString(KEY_CROWN_ORIENTATION, settings.crownOrientation.storageKey)
        AppPreferences.setString(KEY_HAND_STYLE, settings.handStyle.storageKey)
        AppPreferences.setString(KEY_WITR_RAKATS, settings.witrRakats.toString())
        AppPreferences.setString(KEY_TARAWEEH_SET_SIZE, settings.taraweehSetSize.toString())
        AppPreferences.setString(KEY_CUSTOM_RAKATS, settings.customRakats.coerceIn(1, 12).toString())
        AppPreferences.setString(KEY_LAST_PRAYER_ID, settings.lastPrayerId)
    }
}

/**
 * Crash-recovery checkpoint store persisted across process kills.
 * Checkpoints younger than [MAX_RECOVERY_AGE_MS] (2 hours) auto-redirect W1 -> W7.
 */
object WearCheckpointStore {
    const val MAX_RECOVERY_AGE_MS: Long = 2L * 60L * 60L * 1_000L

    private const val KEY_ACTIVE_CHECKPOINT = "wear_active_session_checkpoint_json"
    private const val KEY_CHECKPOINT_MASBUQ = "wear_checkpoint_masbuq_offset"
    private const val KEY_CHECKPOINT_TARAWEEH_SET = "wear_checkpoint_taraweeh_set_index"
    private const val KEY_CHECKPOINT_TARAWEEH_PRIOR_RAKATS = "wear_checkpoint_taraweeh_prior_rakats"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    data class StoredCheckpoint(
        val checkpoint: SessionCheckpoint,
        val masbuqOffset: Int = 0,
        val taraweehSetIndex: Int = 0,
        val taraweehPriorCompletedRakats: Int = 0,
    )

    fun save(
        checkpoint: SessionCheckpoint,
        masbuqOffset: Int = 0,
        taraweehSetIndex: Int = 0,
        taraweehPriorCompletedRakats: Int = 0,
    ) {
        AppPreferences.setString(KEY_ACTIVE_CHECKPOINT, json.encodeToString(checkpoint))
        AppPreferences.setString(KEY_CHECKPOINT_MASBUQ, masbuqOffset.coerceIn(0, 3).toString())
        AppPreferences.setString(KEY_CHECKPOINT_TARAWEEH_SET, taraweehSetIndex.coerceAtLeast(0).toString())
        AppPreferences.setString(
            KEY_CHECKPOINT_TARAWEEH_PRIOR_RAKATS,
            taraweehPriorCompletedRakats.coerceAtLeast(0).toString(),
        )
    }

    /**
     * Loads the persisted checkpoint if it exists and is strictly younger than [MAX_RECOVERY_AGE_MS].
     * Expired or corrupt checkpoints are cleared automatically.
     */
    fun loadRecoverable(nowMs: Long = System.currentTimeMillis()): StoredCheckpoint? {
        val raw = AppPreferences.getString(KEY_ACTIVE_CHECKPOINT, "")
        if (raw.isBlank()) return null
        val parsed = try {
            json.decodeFromString<SessionCheckpoint>(raw)
        } catch (_: Throwable) {
            clear()
            return null
        }
        val ageMs = nowMs - parsed.updatedAtMs
        if (ageMs < 0L || ageMs >= MAX_RECOVERY_AGE_MS) {
            clear()
            return null
        }
        val masbuq = AppPreferences.getString(KEY_CHECKPOINT_MASBUQ, "0").toIntOrNull()?.coerceIn(0, 3) ?: 0
        val setIdx = AppPreferences.getString(KEY_CHECKPOINT_TARAWEEH_SET, "0").toIntOrNull()?.coerceAtLeast(0) ?: 0
        val priorRakats = AppPreferences.getString(KEY_CHECKPOINT_TARAWEEH_PRIOR_RAKATS, "0")
            .toIntOrNull()?.coerceAtLeast(0) ?: 0
        return StoredCheckpoint(
            checkpoint = parsed,
            masbuqOffset = masbuq,
            taraweehSetIndex = setIdx,
            taraweehPriorCompletedRakats = priorRakats,
        )
    }

    fun clear() {
        AppPreferences.setString(KEY_ACTIVE_CHECKPOINT, "")
        AppPreferences.setString(KEY_CHECKPOINT_MASBUQ, "0")
        AppPreferences.setString(KEY_CHECKPOINT_TARAWEEH_SET, "0")
        AppPreferences.setString(KEY_CHECKPOINT_TARAWEEH_PRIOR_RAKATS, "0")
    }
}

/**
 * Non-destructive append-only local store for [CorrectionEvent] records created on W4 Review.
 */
object WearCorrectionStore {
    private const val KEY_CORRECTION_EVENTS = "wear_correction_events_json"
    private const val MAX_STORED_EVENTS = 250

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun loadAll(): List<CorrectionEvent> {
        val raw = AppPreferences.getString(KEY_CORRECTION_EVENTS, "")
        if (raw.isBlank()) return emptyList()
        return try {
            json.decodeFromString<List<CorrectionEvent>>(raw)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun loadForSession(sessionId: String): List<CorrectionEvent> =
        loadAll().filter { it.sessionId == sessionId }

    fun appendAll(events: List<CorrectionEvent>) {
        if (events.isEmpty()) return
        val existing = loadAll()
        val existingIds = existing.mapTo(HashSet()) { it.eventId }
        val merged = (existing + events.filter { it.eventId !in existingIds }).takeLast(MAX_STORED_EVENTS)
        AppPreferences.setString(KEY_CORRECTION_EVENTS, json.encodeToString(merged))
    }

    fun clearAll() {
        AppPreferences.setString(KEY_CORRECTION_EVENTS, "")
    }
}

/**
 * Persists calibrated 4-posture canonical [WatchPostureAnchors] locally without any network calls.
 */
object WearCalibrationStore {
    private const val KEY_CALIBRATION_PAYLOAD = "wear_calibrated_anchors_v1"

    fun save(record: WearCalibrationRecord) {
        val a = record.anchors
        val serialized = listOf(
            a.qiyam.x, a.qiyam.y, a.qiyam.z,
            a.ruku.x, a.ruku.y, a.ruku.z,
            a.sajda.x, a.sajda.y, a.sajda.z,
            a.jalsa.x, a.jalsa.y, a.jalsa.z,
        ).joinToString(",") + "|" +
            a.handStyle.storageKey + "|" +
            record.wristSide.storageKey + "|" +
            record.crownOrientation.storageKey + "|" +
            record.minPairSeparationDeg.toString() + "|" +
            record.calibratedAtMs.toString()
        AppPreferences.setString(KEY_CALIBRATION_PAYLOAD, serialized)
    }

    fun load(): WearCalibrationRecord? {
        val raw = AppPreferences.getString(KEY_CALIBRATION_PAYLOAD, "")
        if (raw.isBlank()) return null
        val parts = raw.split("|")
        if (parts.size < 6) return null
        val nums = parts[0].split(",").mapNotNull { it.toFloatOrNull() }
        if (nums.size != 12) return null
        val handStyle = PrayerHandStyle.fromStorageKey(parts[1])
        val wrist = WristSide.fromStorageKey(parts[2])
        val crown = CrownOrientation.fromStorageKey(parts[3])
        val minSep = parts[4].toFloatOrNull() ?: return null
        val calibratedAt = parts[5].toLongOrNull() ?: 0L
        val anchors = WatchPostureAnchors(
            qiyam = Vec3(nums[0], nums[1], nums[2]).normalized(),
            ruku = Vec3(nums[3], nums[4], nums[5]).normalized(),
            sajda = Vec3(nums[6], nums[7], nums[8]).normalized(),
            jalsa = Vec3(nums[9], nums[10], nums[11]).normalized(),
            handStyle = handStyle,
        )
        return WearCalibrationRecord(
            anchors = anchors,
            wristSide = wrist,
            crownOrientation = crown,
            minPairSeparationDeg = minSep,
            calibratedAtMs = calibratedAt,
        )
    }

    fun loadAnchorsOrDefault(handStyle: PrayerHandStyle): WatchPostureAnchors {
        val saved = load()
        return if (saved != null && saved.anchors.handStyle == handStyle) {
            saved.anchors
        } else {
            WatchPostureAnchors.defaultFor(handStyle)
        }
    }

    fun clear() {
        AppPreferences.setString(KEY_CALIBRATION_PAYLOAD, "")
    }
}
