package com.namazcounter.domain

/**
 * Unified v2 capture source covering phone camera, phone pockets, prayer mat, and wearable wrist sensors.
 * Pure Kotlin stdlib contract (no serialization or platform dependencies).
 */
enum class CaptureSource(
    val storageKey: String,
    val label: String,
    val shortLabel: String,
) {
    CAMERA("camera", "Camera Vision", "Camera"),
    POCKET_CHEST("pocket_chest", "Shirt Pocket", "Chest"),
    POCKET_TROUSER("pocket_trouser", "Trouser Pocket", "Trouser"),
    PRAYER_MAT("prayer_mat", "Prayer Mat", "Mat"),
    WATCH_WRIST("watch_wrist", "Smartwatch Wrist", "Watch");

    val isWearable: Boolean
        get() = this == WATCH_WRIST

    val isPocket: Boolean
        get() = this == POCKET_CHEST || this == POCKET_TROUSER

    fun toTrackingModeOrNull(): TrackingMode? = when (this) {
        CAMERA -> TrackingMode.CAMERA
        POCKET_CHEST -> TrackingMode.POCKET_CHEST
        POCKET_TROUSER -> TrackingMode.POCKET_TROUSER
        PRAYER_MAT -> TrackingMode.PRAYER_MAT
        WATCH_WRIST -> null
    }

    companion object {
        fun fromTrackingMode(mode: TrackingMode): CaptureSource = when (mode) {
            TrackingMode.CAMERA -> CAMERA
            TrackingMode.POCKET_CHEST -> POCKET_CHEST
            TrackingMode.POCKET_TROUSER -> POCKET_TROUSER
            TrackingMode.PRAYER_MAT -> PRAYER_MAT
        }

        fun fromStorageKey(key: String?): CaptureSource {
            val normalized = key?.trim() ?: return CAMERA
            return entries.firstOrNull {
                it.storageKey.equals(normalized, ignoreCase = true) ||
                    it.name.equals(normalized, ignoreCase = true)
            } ?: CAMERA
        }
    }
}

/** Wrist placement for watch-based posture normalization. */
enum class WristSide(val storageKey: String) {
    LEFT("left"),
    RIGHT("right");

    companion object {
        fun fromStorageKey(key: String?): WristSide {
            val normalized = key?.trim() ?: return LEFT
            return entries.firstOrNull {
                it.storageKey.equals(normalized, ignoreCase = true) ||
                    it.name.equals(normalized, ignoreCase = true)
            } ?: LEFT
        }
    }
}

/** Watch digital crown / button side orientation for canonical axis mirroring. */
enum class CrownOrientation(val storageKey: String) {
    CROWN_LEFT("crown_left"),
    CROWN_RIGHT("crown_right");

    companion object {
        fun fromStorageKey(key: String?): CrownOrientation {
            val normalized = key?.trim() ?: return CROWN_RIGHT
            return entries.firstOrNull {
                it.storageKey.equals(normalized, ignoreCase = true) ||
                    it.name.equals(normalized, ignoreCase = true)
            } ?: CROWN_RIGHT
        }
    }
}

/**
 * Normalizes a raw watch gravity vector `(gx, gy, gz)` into a canonical unit-length gravity vector
 * expressed in the left-wrist, crown-right coordinate frame.
 *
 * Invariant to sensor gravity unit scaling (Android `m/s²` vs watchOS `g`), wrist side, and crown flip.
 */
fun normalizeWristGravity(
    gx: Float,
    gy: Float,
    gz: Float,
    wrist: WristSide,
    crown: CrownOrientation,
): Vec3 {
    val mirrorX = if (wrist == WristSide.RIGHT) -1f else 1f
    val flipCrown = if (crown == CrownOrientation.CROWN_LEFT) -1f else 1f
    return Vec3(
        x = gx * mirrorX * flipCrown,
        y = gy * flipCrown,
        z = gz,
    ).normalized()
}

/** Worshipper hand placement style during Qiyam (affects wrist template priors). */
enum class PrayerHandStyle(val storageKey: String) {
    FOLDED_CHEST("folded_chest"),
    FOLDED_NAVEL("folded_navel"),
    HANDS_AT_SIDES("hands_at_sides");

    companion object {
        fun fromStorageKey(key: String?): PrayerHandStyle {
            val normalized = key?.trim() ?: return FOLDED_CHEST
            return entries.firstOrNull {
                it.storageKey.equals(normalized, ignoreCase = true) ||
                    it.name.equals(normalized, ignoreCase = true)
            } ?: FOLDED_CHEST
        }
    }
}

/**
 * Granular v2 posture label supporting finer prayer phases (Itidal, Tashahhud, Transition)
 * while mapping deterministically onto the existing [Posture] enum via [toUiPosture].
 */
enum class PostureLabel(val displayName: String) {
    UNKNOWN("Searching…"),
    QIYAM("Qiyam (standing)"),
    RUKU("Ruku (bowing)"),
    ITIDAL("I'tidal (rising)"),
    SAJDA("Sajda (prostration)"),
    JALSA("Jalsa (sitting)"),
    TASHAHHUD("Tashahhud (sitting)"),
    TRANSITION("Transitioning…");

    /** Maps granular v2 posture labels onto the existing UI/counter [Posture] enum without altering it. */
    fun toUiPosture(): Posture = when (this) {
        UNKNOWN, TRANSITION -> Posture.UNKNOWN
        QIYAM, ITIDAL -> Posture.QIYAM
        RUKU -> Posture.RUKU
        SAJDA -> Posture.SAJDA
        JALSA, TASHAHHUD -> Posture.JALSA
    }

    companion object {
        fun fromUiPosture(posture: Posture): PostureLabel = when (posture) {
            Posture.UNKNOWN -> UNKNOWN
            Posture.QIYAM -> QIYAM
            Posture.RUKU -> RUKU
            Posture.SAJDA -> SAJDA
            Posture.JALSA -> JALSA
        }
    }
}

/**
 * Plain Kotlin stdlib calibration template describing expected tilt angle envelope and hold timing
 * for a specific [CaptureSource] and [PrayerHandStyle].
 */
data class CalibrationTemplates(
    val source: CaptureSource,
    val handStyle: PrayerHandStyle = PrayerHandStyle.FOLDED_CHEST,
    val qiyamMaxTiltDeg: Float,
    val rukuMinTiltDeg: Float,
    val rukuMaxTiltDeg: Float,
    val sajdaMinTiltDeg: Float,
    val jalsaMinTiltDeg: Float,
    val jalsaMaxTiltDeg: Float,
    val minHoldMs: Long = 600L,
    val sajdaConfirmHoldMs: Long = 700L,
    // Detection V3 default posture anchors (deg, meters) and Gaussian sigmas
    val qiyamFlexDeg: Float = 0f,
    val rukuFlexDeg: Float = 82f,
    val sajdaFlexDeg: Float = 125f,
    val jalsaFlexDeg: Float = 12f,
    val qiyamHeightM: Float = 0f,
    val rukuHeightM: Float = -0.20f,
    val sajdaHeightM: Float = -0.95f,
    val jalsaHeightM: Float = -0.48f,
    val flexSigmaDeg: Float = 18f,
    val heightSigmaM: Float = 0.22f,
) {
    companion object {
        fun defaultFor(
            source: CaptureSource,
            handStyle: PrayerHandStyle = PrayerHandStyle.FOLDED_CHEST,
        ): CalibrationTemplates = when (source) {
            CaptureSource.POCKET_CHEST -> CalibrationTemplates(
                source = source,
                handStyle = handStyle,
                qiyamMaxTiltDeg = 32f,
                rukuMinTiltDeg = 70f,
                rukuMaxTiltDeg = 95f,
                sajdaMinTiltDeg = 100f,
                jalsaMinTiltDeg = 0f,
                jalsaMaxTiltDeg = 25f,
                qiyamFlexDeg = 0f,
                rukuFlexDeg = 82f,
                sajdaFlexDeg = 125f,
                jalsaFlexDeg = 12f,
                qiyamHeightM = 0f,
                rukuHeightM = -0.20f,
                sajdaHeightM = -0.95f,
                jalsaHeightM = -0.48f,
                flexSigmaDeg = 18f,
                heightSigmaM = 0.22f,
            )
            CaptureSource.POCKET_TROUSER -> CalibrationTemplates(
                source = source,
                handStyle = handStyle,
                qiyamMaxTiltDeg = 22f,
                rukuMinTiltDeg = 10f,
                rukuMaxTiltDeg = 30f,
                sajdaMinTiltDeg = 42f,
                jalsaMinTiltDeg = 75f,
                jalsaMaxTiltDeg = 115f,
                qiyamFlexDeg = 0f,
                rukuFlexDeg = 20f,
                sajdaFlexDeg = 52f,
                jalsaFlexDeg = 96f,
                qiyamHeightM = 0f,
                rukuHeightM = -0.05f,
                sajdaHeightM = -0.45f,
                jalsaHeightM = -0.32f,
                flexSigmaDeg = 14f,
                heightSigmaM = 0.20f,
            )
            CaptureSource.PRAYER_MAT -> CalibrationTemplates(
                source = source,
                handStyle = handStyle,
                qiyamMaxTiltDeg = 15f,
                rukuMinTiltDeg = 15f,
                rukuMaxTiltDeg = 15f,
                sajdaMinTiltDeg = 0f,
                jalsaMinTiltDeg = 0f,
                jalsaMaxTiltDeg = 15f,
                qiyamFlexDeg = 0f,
                rukuFlexDeg = 0f,
                sajdaFlexDeg = 0f,
                jalsaFlexDeg = 0f,
                qiyamHeightM = 0f,
                rukuHeightM = 0f,
                sajdaHeightM = 0f,
                jalsaHeightM = 0f,
                flexSigmaDeg = 15f,
                heightSigmaM = 0.25f,
            )
            CaptureSource.WATCH_WRIST -> {
                val qiyamMax = when (handStyle) {
                    PrayerHandStyle.FOLDED_CHEST -> 35f
                    PrayerHandStyle.FOLDED_NAVEL -> 40f
                    PrayerHandStyle.HANDS_AT_SIDES -> 28f
                }
                CalibrationTemplates(
                    source = source,
                    handStyle = handStyle,
                    qiyamMaxTiltDeg = qiyamMax,
                    rukuMinTiltDeg = 48f,
                    rukuMaxTiltDeg = 95f,
                    sajdaMinTiltDeg = 105f,
                    jalsaMinTiltDeg = 25f,
                    jalsaMaxTiltDeg = 70f,
                )
            }
            CaptureSource.CAMERA -> CalibrationTemplates(
                source = source,
                handStyle = handStyle,
                qiyamMaxTiltDeg = 35f,
                rukuMinTiltDeg = 55f,
                rukuMaxTiltDeg = 100f,
                sajdaMinTiltDeg = 36f,
                jalsaMinTiltDeg = 0f,
                jalsaMaxTiltDeg = 35f,
                qiyamFlexDeg = 8f,
                rukuFlexDeg = 82f,
                sajdaFlexDeg = 125f,
                jalsaFlexDeg = 15f,
                qiyamHeightM = 0f,
                rukuHeightM = -0.15f,
                sajdaHeightM = -0.85f,
                jalsaHeightM = -0.50f,
                flexSigmaDeg = 20f,
                heightSigmaM = 0.22f,
            )
        }
    }
}

/**
 * Canonical orientation-normalized motion sample shared across phone pocket, prayer mat,
 * camera guard, and wearable wrist pipelines. Pure Kotlin stdlib.
 */
data class CanonicalMotionSample(
    val timestampMs: Long,
    val source: CaptureSource,
    val gravity: Vec3 = Vec3(0f, 9.81f, 0f),
    val linearAccel: Vec3 = Vec3(),
    val gyroscope: Vec3 = Vec3(),
    val rotationPitchDeg: Float? = null,
    val rotationRollDeg: Float? = null,
    val pressureHpa: Float? = null,
    val proximityNear: Boolean? = null,
    val lightLux: Float? = null,
    val wristSide: WristSide? = null,
    val crownOrientation: CrownOrientation? = null,
) {
    /**
     * Returns gravity vector mirrored into a canonical left-wrist, crown-right coordinate frame
     * for [CaptureSource.WATCH_WRIST], or unchanged for phone sources.
     */
    fun canonicalGravity(): Vec3 = canonicalPolar(gravity)

    /**
     * Returns linear acceleration mirrored into the canonical left-wrist, crown-right frame
     * for [CaptureSource.WATCH_WRIST], or unchanged for phone sources.
     */
    fun canonicalLinearAccel(): Vec3 = canonicalPolar(linearAccel)

    /**
     * Returns gyroscope angular rate transformed into the canonical left-wrist, crown-right frame.
     * Note: gyroscope is an axial vector (pseudovector), so X-mirroring flips (y, z) while
     * 180-degree Z-rotation (crown flip) flips (x, y).
     */
    fun canonicalGyroscope(): Vec3 {
        if (source != CaptureSource.WATCH_WRIST) return gyroscope
        val isRightWrist = wristSide == WristSide.RIGHT
        val flipCrown = if (crownOrientation == CrownOrientation.CROWN_LEFT) -1f else 1f
        val gx = gyroscope.x * flipCrown
        val gy = (if (isRightWrist) -gyroscope.y else gyroscope.y) * flipCrown
        val gz = if (isRightWrist) -gyroscope.z else gyroscope.z
        return Vec3(x = gx, y = gy, z = gz)
    }

    private fun canonicalPolar(v: Vec3): Vec3 {
        if (source != CaptureSource.WATCH_WRIST) return v
        val mirrorX = if (wristSide == WristSide.RIGHT) -1f else 1f
        val flipCrown = if (crownOrientation == CrownOrientation.CROWN_LEFT) -1f else 1f
        return Vec3(
            x = v.x * mirrorX * flipCrown,
            y = v.y * flipCrown,
            z = v.z,
        )
    }

    companion object {
        fun fromSensorSnapshot(
            snapshot: SensorSnapshot,
            source: CaptureSource,
            wristSide: WristSide? = null,
            crownOrientation: CrownOrientation? = null,
        ): CanonicalMotionSample = CanonicalMotionSample(
            timestampMs = snapshot.timestampMs,
            source = source,
            gravity = snapshot.gravity,
            linearAccel = snapshot.linearAccel,
            gyroscope = snapshot.gyroscope,
            rotationPitchDeg = snapshot.rotationPitchDeg,
            rotationRollDeg = snapshot.rotationRollDeg,
            pressureHpa = snapshot.pressureHpa,
            proximityNear = snapshot.proximityNear,
            lightLux = snapshot.lightLux,
            wristSide = wristSide,
            crownOrientation = crownOrientation,
        )
    }
}

/** Result of evaluating sample timestamp continuity and rate health in [SensorGapDetector]. */
data class SensorGapStatus(
    val hasGap: Boolean = false,
    val gapDurationMs: Long = 0L,
    val isOutOfOrder: Boolean = false,
    val isLowSampleRate: Boolean = false,
    val effectiveHz: Float = 0f,
)

/**
 * Pure Kotlin stdlib detector for stalled sensor streams (`delta > maxGapMs`, default 1.0s),
 * sustained low sample rates (`< minRateHz` for `> lowRateDurationMs`, default `< 10 Hz` for `> 2s`),
 * and out-of-order timestamps.
 *
 * Uses a fixed primitive `LongArray` ring buffer with zero per-sample heap allocations.
 */
class SensorGapDetector(
    private val maxGapMs: Long = 1_000L,
    private val minRateHz: Float = 10f,
    private val lowRateDurationMs: Long = 2_000L,
    private val enforceMinRate: Boolean = true,
) {
    init {
        require(maxGapMs > 0L) { "maxGapMs must be > 0" }
        require(minRateHz > 0f) { "minRateHz must be > 0" }
        require(lowRateDurationMs > 0L) { "lowRateDurationMs must be > 0" }
    }

    private val rateWindowMs: Long = 500L
    private val tsBuf = LongArray(128)
    private var head = 0
    private var count = 0

    private var hasSample: Boolean = false
    private var lastTimestampMs: Long = 0L
    private var streamStartMs: Long = 0L
    private var hasLowRateSince: Boolean = false
    private var lowRateSinceMs: Long = 0L
    private var inLowRateState: Boolean = false

    var totalGapsDetected: Int = 0
        private set

    fun onSample(timestampMs: Long): SensorGapStatus {
        if (!hasSample) {
            hasSample = true
            lastTimestampMs = timestampMs
            streamStartMs = timestampMs
            pushTs(timestampMs)
            return SensorGapStatus()
        }
        val prev = lastTimestampMs
        val delta = timestampMs - prev
        if (delta < 0L) {
            return SensorGapStatus(hasGap = false, gapDurationMs = 0L, isOutOfOrder = true)
        }
        lastTimestampMs = timestampMs

        if (delta > maxGapMs) {
            totalGapsDetected += 1
            resetWindow(timestampMs)
            return SensorGapStatus(
                hasGap = true,
                gapDurationMs = delta,
                isOutOfOrder = false,
                isLowSampleRate = false,
                effectiveHz = 0f,
            )
        }

        pushTs(timestampMs)
        evictOlderThan(timestampMs - rateWindowMs)

        val oldestTs = tsBuf[head]
        val windowSpanMs = (timestampMs - oldestTs).coerceAtLeast(1L)
        val effectiveHz = if (count >= 2) {
            (count - 1) * 1000f / windowSpanMs
        } else if (delta > 0L) {
            1000f / delta
        } else {
            0f
        }

        var isLowRateNow = false
        if (enforceMinRate && (timestampMs - streamStartMs) >= rateWindowMs) {
            if (effectiveHz < minRateHz) {
                if (!hasLowRateSince) {
                    // Anchor start of low-rate episode to the start of the degraded window
                    hasLowRateSince = true
                    lowRateSinceMs = oldestTs
                }
                val lowElapsed = timestampMs - lowRateSinceMs
                if (lowElapsed > lowRateDurationMs) {
                    isLowRateNow = true
                    if (!inLowRateState) {
                        inLowRateState = true
                        totalGapsDetected += 1
                    }
                }
            } else {
                hasLowRateSince = false
                lowRateSinceMs = 0L
                inLowRateState = false
            }
        }

        return SensorGapStatus(
            hasGap = isLowRateNow,
            gapDurationMs = delta,
            isOutOfOrder = false,
            isLowSampleRate = isLowRateNow,
            effectiveHz = effectiveHz,
        )
    }

    fun reset() {
        head = 0
        count = 0
        hasSample = false
        lastTimestampMs = 0L
        streamStartMs = 0L
        hasLowRateSince = false
        lowRateSinceMs = 0L
        inLowRateState = false
        totalGapsDetected = 0
    }

    private fun resetWindow(timestampMs: Long) {
        head = 0
        count = 0
        streamStartMs = timestampMs
        hasLowRateSince = false
        lowRateSinceMs = 0L
        inLowRateState = false
        pushTs(timestampMs)
    }

    private fun pushTs(timestampMs: Long) {
        val cap = tsBuf.size
        if (count < cap) {
            tsBuf[(head + count) % cap] = timestampMs
            count++
        } else {
            tsBuf[head] = timestampMs
            head = (head + 1) % cap
        }
    }

    private fun evictOlderThan(cutoffMs: Long) {
        val cap = tsBuf.size
        while (count > 2 && tsBuf[head] < cutoffMs) {
            head = (head + 1) % cap
            count--
        }
    }
}
