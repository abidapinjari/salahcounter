package com.namazcounter.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Available tracking modes for Namaz Counter.
 * Every sensor mode uses zero-permission on-device sensors (no internet, no BODY_SENSORS).
 */
enum class TrackingMode(
    val storageKey: String,
    val label: String,
    val shortLabel: String,
) {
    CAMERA("camera", "Camera Vision", "Camera"),
    POCKET_CHEST("pocket_chest", "Shirt Pocket", "Chest"),
    POCKET_TROUSER("pocket_trouser", "Trouser Pocket", "Trouser"),
    PRAYER_MAT("prayer_mat", "Prayer Mat", "Mat");

    val isPocket: Boolean
        get() = this == POCKET_CHEST || this == POCKET_TROUSER

    val usesCamera: Boolean
        get() = this == CAMERA

    val supportsRukuCheck: Boolean
        get() = this == CAMERA || this == POCKET_CHEST

    companion object {
        fun fromStorageKey(key: String?): TrackingMode =
            entries.firstOrNull { it.storageKey == key } ?: CAMERA
    }
}

/** 3D vector helper for gravity, linear acceleration, and gyroscope readings. */
data class Vec3(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
) {
    fun magnitude(): Float = sqrt(x * x + y * y + z * z)

    fun normalized(): Vec3 {
        val m = magnitude()
        return if (m > 0.0001f) Vec3(x / m, y / m, z / m) else Vec3(0f, 1f, 0f)
    }

    fun dot(other: Vec3): Float = x * other.x + y * other.y + z * other.z

    /** Angle in degrees [0..180] between this vector and [other]. */
    fun angleDegreesTo(other: Vec3): Float {
        val a = normalized()
        val b = other.normalized()
        val cosTheta = a.dot(b).coerceIn(-1f, 1f)
        return (acos(cosTheta.toDouble()) * 180.0 / PI).toFloat()
    }
}

/** Hardware sensor availability reported by the current Android or iOS device. */
data class SensorCapabilities(
    val hasGravity: Boolean = false,
    val hasLinearAcceleration: Boolean = false,
    val hasGyroscope: Boolean = false,
    val hasRotationVector: Boolean = false,
    val hasProximity: Boolean = false,
    val hasLight: Boolean = false,
    val hasBarometer: Boolean = false,
) {
    val activeSensorCount: Int
        get() = (if (hasGravity) 1 else 0) +
            (if (hasLinearAcceleration) 1 else 0) +
            (if (hasGyroscope) 1 else 0) +
            (if (hasRotationVector) 1 else 0) +
            (if (hasProximity) 1 else 0) +
            (if (hasLight) 1 else 0) +
            (if (hasBarometer) 1 else 0)
}

/** Live hardware availability & runtime responsiveness state for each individual sensor. */
enum class SensorAvailabilityState(val shortLabel: String) {
    WORKING("OK"),
    FALLBACK("Fallback"),
    NOT_REPORTING("No Data"),
    MISSING("Missing");

    val isUsable: Boolean
        get() = this == WORKING || this == FALLBACK
}

data class SensorHealthItem(
    val id: String,
    val name: String,
    val state: SensorAvailabilityState,
    val detail: String,
)

/**
 * Per-sensor diagnostics report so the UI can clearly warn when any sensor is missing or not responding.
 */
data class SensorHealthReport(
    val gravity: SensorAvailabilityState = SensorAvailabilityState.MISSING,
    val linearAcceleration: SensorAvailabilityState = SensorAvailabilityState.MISSING,
    val gyroscope: SensorAvailabilityState = SensorAvailabilityState.MISSING,
    val rotationVector: SensorAvailabilityState = SensorAvailabilityState.MISSING,
    val proximity: SensorAvailabilityState = SensorAvailabilityState.MISSING,
    val light: SensorAvailabilityState = SensorAvailabilityState.MISSING,
    val barometer: SensorAvailabilityState = SensorAvailabilityState.MISSING,
) {
    val usableCount: Int
        get() = (if (gravity.isUsable) 1 else 0) +
            (if (linearAcceleration.isUsable) 1 else 0) +
            (if (gyroscope.isUsable) 1 else 0) +
            (if (rotationVector.isUsable) 1 else 0) +
            (if (proximity.isUsable) 1 else 0) +
            (if (light.isUsable) 1 else 0) +
            (if (barometer.isUsable) 1 else 0)

    fun items(): List<SensorHealthItem> = listOf(
        SensorHealthItem("gravity", "Gravity / Tilt", gravity, describe(gravity, "3-axis torso & mat tilt")),
        SensorHealthItem("lin_accel", "Linear Accel", linearAcceleration, describe(linearAcceleration, "Movement speed & drop impulse")),
        SensorHealthItem("gyro", "Gyroscope", gyroscope, describe(gyroscope, "Rotation rate & walking filter")),
        SensorHealthItem("rotation", "Rotation Vector", rotationVector, describe(rotationVector, "3D pitch & roll orientation")),
        SensorHealthItem("proximity", "Proximity", proximity, describe(proximity, "Pocket & Prayer Mat prostration")),
        SensorHealthItem("light", "Ambient Light", light, describe(light, "Pocket darkness & shadow dip")),
        SensorHealthItem("barometer", "Barometer", barometer, describe(barometer, "Optional vertical drop assist")),
    )

    fun isModeBlocked(mode: TrackingMode): Boolean = when (mode) {
        TrackingMode.CAMERA -> false
        TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER -> !gravity.isUsable
        TrackingMode.PRAYER_MAT -> !gravity.isUsable || (!proximity.isUsable && !light.isUsable)
    }

    /** Actionable warning banner message when a required or helpful sensor is missing or not responding. */
    fun warningForMode(mode: TrackingMode): String? = when (mode) {
        TrackingMode.CAMERA -> when {
            !gravity.isUsable && !gyroscope.isUsable ->
                "Motion sensors unavailable — phone bump & flat-angle guard disabled"
            !proximity.isUsable ->
                "Proximity sensor unavailable — cover detection disabled (vision guard active)"
            else -> null
        }
        TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER -> when {
            gravity == SensorAvailabilityState.MISSING ->
                "Gravity / Accelerometer missing on this device — Pocket Mode unavailable"
            gravity == SensorAvailabilityState.NOT_REPORTING ->
                "Motion sensor not reporting data — check battery optimization or restart"
            !proximity.isUsable && !light.isUsable ->
                "Proximity & Light sensors unavailable — tap Pocket Shield manually before locking"
            !gyroscope.isUsable ->
                "Gyroscope unavailable — using Gravity + Accelerometer fusion"
            else -> null
        }
        TrackingMode.PRAYER_MAT -> when {
            gravity == SensorAvailabilityState.MISSING ->
                "Gravity / Accelerometer missing — cannot verify flat placement on mat"
            gravity == SensorAvailabilityState.NOT_REPORTING ->
                "Motion sensor not reporting data — Prayer Mat Mode paused"
            !proximity.isUsable && !light.isUsable ->
                "Proximity & Light sensors unavailable — Prayer Mat Mode needs at least one. Switch to Pocket or Camera mode."
            !proximity.isUsable ->
                "Proximity sensor unavailable — using Ambient Light shadow-dip fallback"
            else -> null
        }
    }

    private fun describe(state: SensorAvailabilityState, purpose: String): String = when (state) {
        SensorAvailabilityState.WORKING -> purpose
        SensorAvailabilityState.FALLBACK -> "Synthesized via Accelerometer ($purpose)"
        SensorAvailabilityState.NOT_REPORTING -> "Sensor present but not emitting events"
        SensorAvailabilityState.MISSING -> "Hardware sensor not present on device"
    }

    companion object {
        fun fromCapabilities(caps: SensorCapabilities): SensorHealthReport = SensorHealthReport(
            gravity = if (caps.hasGravity) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
            linearAcceleration = if (caps.hasLinearAcceleration) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
            gyroscope = if (caps.hasGyroscope) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
            rotationVector = if (caps.hasRotationVector) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
            proximity = if (caps.hasProximity) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
            light = if (caps.hasLight) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
            barometer = if (caps.hasBarometer) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
        )
    }
}

/**
 * Multi-signal pocket enclosure assessment fusing Proximity, Ambient Light darkness/drop,
 * Gravity orientation geometry, Living body micro-motion, and Pocket-insertion temporal pattern.
 * Never decides "in pocket" from a single isolated signal.
 */
data class PocketDetectionResult(
    val isInPocket: Boolean = false,
    val confidence: Float = 0f,
    val matchedSignals: List<String> = emptyList(),
    val summary: String = "Open / Handheld",
)

/**
 * Multi-signal detector determining whether the phone is genuinely inside a trouser or shirt pocket.
 * Combines 5 independent physical patterns so a hand wave, dark room, or flat desk placement never
 * falsely claims the phone is in a pocket.
 */
class PocketEnclosureDetector {
    private var baselineRoomLux: Float? = null
    private var luxSamples = 0
    private var luxSum = 0f
    private var lastMotionSpikeMs = -1L
    private var lastLivingMotionMs = -1L
    private var enclosedSinceMs = -1L

    var latest: PocketDetectionResult = PocketDetectionResult()
        private set

    private var lastSignalMask = -1
    private var lastInPocket = false
    private var lastPct = -1
    private var lastLuxLabelInt = -1

    fun reset() {
        baselineRoomLux = null
        luxSamples = 0
        luxSum = 0f
        lastMotionSpikeMs = -1L
        lastLivingMotionMs = -1L
        enclosedSinceMs = -1L
        lastSignalMask = -1
        lastInPocket = false
        lastPct = -1
        lastLuxLabelInt = -1
        latest = PocketDetectionResult()
    }

    fun evaluate(snapshot: SensorSnapshot, cameraOccluded: Boolean = false): PocketDetectionResult {
        val now = snapshot.timestampMs
        val gyroMag = snapshot.gyroscope.magnitude()
        val linMag = snapshot.linearAccel.magnitude()

        // Track room ambient brightness while phone is clearly exposed
        val lux = snapshot.lightLux
        if (snapshot.proximityNear != true && lux != null && lux >= 15f && luxSamples < 30) {
            luxSum += lux
            luxSamples++
            baselineRoomLux = luxSum / luxSamples
        }

        // Track handling/insertion motion spikes and subtle living body micro-motion
        if (gyroMag > 0.65f || linMag > 1.25f) {
            lastMotionSpikeMs = now
        }
        if (gyroMag > 0.015f || linMag > 0.045f) {
            lastLivingMotionMs = now
        }

        var weightedScore = 0f
        var availableWeight = 0f
        var signalMask = 0
        var signalCount = 0

        // Signal 1: Proximity sensor (skin / cloth directly against device) — weight 0.36
        if (snapshot.proximityNear != null) {
            availableWeight += 0.36f
            if (snapshot.proximityNear) {
                weightedScore += 0.36f
                signalMask = signalMask or BIT_PROX
                signalCount++
            }
        }

        // Signal 2: Ambient light darkness & relative room-drop pattern — weight 0.26
        if (lux != null) {
            availableWeight += 0.26f
            val baseLux = baselineRoomLux
            val sharpDrop = baseLux != null && baseLux >= 25f && lux < baseLux * 0.22f
            when {
                lux < 12f || sharpDrop -> {
                    weightedScore += 0.26f
                    signalMask = signalMask or (if (sharpDrop) BIT_DARK_DROP else BIT_DARK)
                    signalCount++
                }
                lux < 30f -> {
                    weightedScore += 0.14f
                    signalMask = signalMask or BIT_DIM
                    signalCount++
                }
            }
        }

        // Signal 3: Gravity orientation geometry (vertical/angled in trouser or chest pocket, NOT flat face-up) — weight 0.20
        val hasValidGravity = snapshot.gravity.magnitude() > 5f
        if (hasValidGravity) {
            availableWeight += 0.20f
            when {
                !snapshot.isFlatFaceUp && !snapshot.isFaceDown -> {
                    weightedScore += 0.20f
                    signalMask = signalMask or BIT_ANGLE
                    signalCount++
                }
                snapshot.isFaceDown -> {
                    // Phone can face downward inside loose pocket during Sajda or sitting
                    weightedScore += 0.08f
                }
            }
        }

        // Signal 4: Living body micro-motion / cloth rustle (distinguishes pocket from stationary table) — weight 0.10
        val hasMotionHardware = snapshot.capabilities.hasGyroscope || snapshot.capabilities.hasLinearAcceleration
        if (hasMotionHardware) {
            availableWeight += 0.10f
            val recentBodyMotion = lastLivingMotionMs >= 0L && (now - lastLivingMotionMs) <= 8_000L
            if (recentBodyMotion) {
                weightedScore += 0.10f
                signalMask = signalMask or BIT_MOTION
                signalCount++
            } else if (enclosedSinceMs >= 0L) {
                // Already confirmed in pocket and standing very still in Qiyam
                weightedScore += 0.05f
            }
        }

        // Signal 5: Pocket-insertion temporal pattern (motion spike followed closely by enclosure) — weight 0.08
        if (hasMotionHardware) {
            availableWeight += 0.08f
            val recentlyInserted = lastMotionSpikeMs >= 0L && (now - lastMotionSpikeMs) <= 5_000L
            if (recentlyInserted && (snapshot.proximityNear == true || (lux != null && lux < 15f))) {
                weightedScore += 0.08f
                signalMask = signalMask or BIT_INSERT
                signalCount++
            }
        }

        // Optional bonus signal when Camera Mode observes an occluded / dark camera frame simultaneously
        var normalized = if (availableWeight > 0.01f) (weightedScore / availableWeight) else 0f
        if (cameraOccluded && signalCount > 0) {
            normalized = (normalized + 0.14f).coerceAtMost(1f)
            signalMask = signalMask or BIT_OCCLUDED
            signalCount++
        }

        // Hard anti-single-signal & physical veto guards:
        // - Cannot be in pocket while flat face-up on a mat/table
        // - Cannot be in pocket in bright light (>= 35 lux)
        // - Must have >= 2 independent corroborating signals (never trust a single sensor alone!)
        val brightAmbientVeto = lux != null && lux >= 35f
        val flatFaceUpVeto = hasValidGravity && snapshot.isFlatFaceUp
        val hasEnclosureCore = snapshot.proximityNear == true || (lux != null && lux < 15f) || cameraOccluded
        val isInPocket = !brightAmbientVeto &&
            !flatFaceUpVeto &&
            hasEnclosureCore &&
            signalCount >= 2 &&
            normalized >= 0.68f

        if (isInPocket) {
            if (enclosedSinceMs < 0L) enclosedSinceMs = now
        } else {
            enclosedSinceMs = -1L
        }

        val clampedConfidence = normalized.coerceIn(0f, 1f)
        val pct = (clampedConfidence * 100f).toInt().coerceIn(0, 100)
        val hasLightBit = (signalMask and (BIT_DARK_DROP or BIT_DARK or BIT_DIM)) != 0
        val luxLabelInt = if (hasLightBit && lux != null) lux.toInt() else -1

        // Steady-state hot-path fast return: zero list/string/result allocations when discrete state is unchanged.
        if (signalMask == lastSignalMask &&
            isInPocket == lastInPocket &&
            pct == lastPct &&
            luxLabelInt == lastLuxLabelInt
        ) {
            return latest
        }

        val signals = buildSignalLabels(signalMask, luxLabelInt)
        val summary = when {
            isInPocket -> buildSummary("In Pocket", pct, signals, 3, " + ")
            signals.isNotEmpty() -> buildSummary("Not in pocket", pct, signals, 2, ", ")
            else -> SUMMARY_OPEN_HANDHELD
        }

        lastSignalMask = signalMask
        lastInPocket = isInPocket
        lastPct = pct
        lastLuxLabelInt = luxLabelInt
        latest = PocketDetectionResult(
            isInPocket = isInPocket,
            confidence = clampedConfidence,
            matchedSignals = signals,
            summary = summary,
        )
        return latest
    }

    private fun buildSignalLabels(mask: Int, luxInt: Int): List<String> {
        if (mask == 0) return emptyList()
        val list = ArrayList<String>(6)
        if ((mask and BIT_PROX) != 0) list.add(LABEL_PROX)
        if ((mask and BIT_DARK_DROP) != 0) list.add("Darkness Drop ($luxInt lx)")
        if ((mask and BIT_DARK) != 0) list.add("Dark ($luxInt lx)")
        if ((mask and BIT_DIM) != 0) list.add("Dim ($luxInt lx)")
        if ((mask and BIT_ANGLE) != 0) list.add(LABEL_ANGLE)
        if ((mask and BIT_MOTION) != 0) list.add(LABEL_MOTION)
        if ((mask and BIT_INSERT) != 0) list.add(LABEL_INSERT)
        if ((mask and BIT_OCCLUDED) != 0) list.add(LABEL_OCCLUDED)
        return list
    }

    private fun buildSummary(
        prefix: String,
        pct: Int,
        signals: List<String>,
        maxItems: Int,
        separator: String,
    ): String {
        val sb = StringBuilder(48)
        sb.append(prefix).append(" (").append(pct).append("% • ")
        val count = minOf(signals.size, maxItems)
        for (i in 0 until count) {
            if (i > 0) sb.append(separator)
            sb.append(signals[i])
        }
        sb.append(')')
        return sb.toString()
    }

    private companion object {
        private const val BIT_PROX = 1 shl 0
        private const val BIT_DARK_DROP = 1 shl 1
        private const val BIT_DARK = 1 shl 2
        private const val BIT_DIM = 1 shl 3
        private const val BIT_ANGLE = 1 shl 4
        private const val BIT_MOTION = 1 shl 5
        private const val BIT_INSERT = 1 shl 6
        private const val BIT_OCCLUDED = 1 shl 7

        private const val LABEL_PROX = "Proximity Near"
        private const val LABEL_ANGLE = "Pocket Angle"
        private const val LABEL_MOTION = "Body Motion"
        private const val LABEL_INSERT = "Insertion Gesture"
        private const val LABEL_OCCLUDED = "Lens Occluded"
        private const val SUMMARY_OPEN_HANDHELD = "Open / Handheld"
    }
}

/** Timestamped entry in the real-time Sensor Debug & Verification Log. */
data class SensorDebugLogEntry(
    val id: Long,
    val timestampMs: Long,
    val category: String,
    val message: String,
)

/** Fixed-capacity rolling log buffer for real-time verification of multi-sensor posture detection. */
class SensorDebugLogBuffer(private val maxEntries: Int = 50) {
    private val entries = ArrayDeque<SensorDebugLogEntry>()
    private var nextId = 1L

    fun add(category: String, message: String, timestampMs: Long): List<SensorDebugLogEntry> {
        // Deduplicate identical consecutive messages within 400ms to keep log readable
        val head = entries.firstOrNull()
        if (head != null && head.category == category && head.message == message && (timestampMs - head.timestampMs) < 400L) {
            return entries.toList()
        }
        entries.addFirst(
            SensorDebugLogEntry(
                id = nextId++,
                timestampMs = timestampMs,
                category = category,
                message = message,
            )
        )
        while (entries.size > maxEntries) {
            entries.removeLast()
        }
        return entries.toList()
    }

    fun snapshot(): List<SensorDebugLogEntry> = entries.toList()

    fun clear(): List<SensorDebugLogEntry> {
        entries.clear()
        return emptyList()
    }
}

/**
 * Unified cross-platform hardware sensor frame combining gravity, linear acceleration (movement speed),
 * gyroscope angular rate, 3D rotation vector tilt, optional barometric pressure, proximity, ambient light,
 * and per-sensor hardware health diagnostics.
 */
data class SensorSnapshot(
    val gravity: Vec3 = Vec3(0f, 9.81f, 0f),
    val linearAccel: Vec3 = Vec3(),
    val gyroscope: Vec3 = Vec3(),
    val rotationPitchDeg: Float? = null,
    val rotationRollDeg: Float? = null,
    val pressureHpa: Float? = null,
    val proximityNear: Boolean? = null,
    val lightLux: Float? = null,
    val capabilities: SensorCapabilities = SensorCapabilities(),
    val timestampMs: Long = 0L,
    val health: SensorHealthReport = SensorHealthReport.fromCapabilities(capabilities),
) {
    /** Phone lying flat, screen facing up (e.g. resting on the prayer mat). */
    val isFlatFaceUp: Boolean
        get() = gravity.z >= 8.2f && hypot(gravity.x, gravity.y) <= 4.6f

    /** Phone lying flat, screen facing down. */
    val isFaceDown: Boolean
        get() = gravity.z <= -8.2f && hypot(gravity.x, gravity.y) <= 4.6f

    /** Phone propped roughly upright for Camera Mode (tolerates kickstand tilt up to ~45 deg). */
    val isUprightForCamera: Boolean
        get() = abs(gravity.y) >= 6.4f && abs(gravity.z) <= 7.4f

    /** Quick single-frame enclosure check (use [PocketEnclosureDetector] for full multi-signal confidence). */
    val isEnclosedInPocket: Boolean
        get() = proximityNear == true && (lightLux == null || lightLux < 20f) && !isFlatFaceUp
}

/** Context guard states protecting Camera Mode against false positives. */
enum class CameraGuardReason {
    CLEAR,
    PHONE_MOVING,
    PHONE_FLAT,
    SENSOR_COVERED,
    CHECKING_SCREEN,
}

data class CameraGuardState(
    val reason: CameraGuardReason = CameraGuardReason.CLEAR,
    val settleProgress: Float = 1f,
    val suggestPocketMode: Boolean = false,
    val detailHint: String = "",
) {
    val isBlockingCounting: Boolean
        get() = reason != CameraGuardReason.CLEAR
}

/**
 * Multi-sensor + Vision false-positive shield for Camera Mode.
 *
 * Separates genuine prayer postures (~1.5m framing, steady upright phone) from:
 * - Phone pickup, bump, or repositioning (gyroscope + linear acceleration + sudden tilt jump)
 * - Phone lying flat / face-down instead of propped upright (gravity vector)
 * - Hand or pocket covering the screen (proximity + ambient light)
 * - User walking up close to the screen to glance at the count or tap +1/-1 (body-scale surge / truncation)
 *
 * Automatically heals and resumes counting after a brief settle window once clear, without losing rakats.
 */
class CameraContextGuard(
    private val moveSettleMs: Long = 1200L,
    private val approachSettleMs: Long = 1000L,
    private val interactionGuardMs: Long = 1500L,
    private val pocketSuggestMs: Long = 3000L,
) {
    private var restingGravity: Vec3? = null
    private var lastMotionSpikeAt = -1L
    private var lastApproachAt = -1L
    private var lastInteractionAt = -1L
    private var coveredSinceAt = -1L
    private var lastBaselineTorso = 0f
    private var lastTorsoSampleAt = -1L
    private var prevUprightTorso = 0f
    private var prevUprightShY = Float.NaN
    private var prevUprightAtMs = -1L
    private var steadyVisibleNoApproachSinceMs = -1L
    // Zero-allocation rolling 1.5s ring buffer for approach surge & rising lowest-point detection
    private val histTorso = FloatArray(APPROACH_HIST_SIZE)
    private val histLowestY = FloatArray(APPROACH_HIST_SIZE)
    private val histAtMs = LongArray(APPROACH_HIST_SIZE)
    private var histHead = 0
    private var histCount = 0
    private var lastHistWriteMs = -1L
    private var latestSensor: SensorSnapshot? = null
    private var lastPoseVisibleAt = -1L
    private val pocketDetector = PocketEnclosureDetector()

    var state: CameraGuardState = CameraGuardState()
        private set

    val pocketDetection: PocketDetectionResult
        get() = pocketDetector.latest

    fun onSensorSample(snapshot: SensorSnapshot): CameraGuardState {
        latestSensor = snapshot
        val now = snapshot.timestampMs
        val gyroMag = snapshot.gyroscope.magnitude()
        val linMag = snapshot.linearAccel.magnitude()

        // Detect sudden tilt change against resting propped angle
        val prevRest = restingGravity
        val tiltJumpDeg = if (prevRest != null) snapshot.gravity.angleDegreesTo(prevRest) else 0f
        val isMoving = gyroMag > 0.55f || linMag > 1.35f || (prevRest != null && tiltJumpDeg > 14f)

        if (isMoving) {
            lastMotionSpikeAt = now
            // Re-anchor resting gravity once motion ends
            restingGravity = null
        } else if (restingGravity == null && snapshot.gravity.magnitude() > 5f) {
            restingGravity = snapshot.gravity
        }

        val cameraOccluded = lastPoseVisibleAt >= 0L && (now - lastPoseVisibleAt) > 1200L
        val pocket = pocketDetector.evaluate(snapshot, cameraOccluded = cameraOccluded)

        if (snapshot.proximityNear == true || pocket.isInPocket) {
            if (coveredSinceAt < 0L) coveredSinceAt = now
        } else {
            coveredSinceAt = -1L
        }

        return recompute(now, approachActive = false)
    }

    /** Call whenever the user taps HUD controls (+1, -1, flip camera) so leaning in never miscounts. */
    fun onUserInteracted(nowMs: Long): CameraGuardState {
        lastInteractionAt = nowMs
        steadyVisibleNoApproachSinceMs = -1L
        return recompute(nowMs, approachActive = true)
    }

    /**
     * Evaluates the live MediaPipe pose frame to detect if someone walked close to the screen
     * to check their count. Never triggers on a stationary close-up torso alone; requires an
     * active approach signal (rapid >=45% torso growth, rising hips/knees while torso grows,
     * or a large frontal upright face) and auto-releases after 2 s when the locked worshipper
     * is visible without any approach signal.
     */
    fun onPoseFrame(
        frame: PoseFrame?,
        nowMs: Long,
        isLockedTarget: Boolean = false,
    ): CameraGuardState {
        var crowdingScreen = false
        var visibleCount = 0
        if (frame != null && frame.landmarks.size >= PoseIndex.COUNT) {
            val landmarks = frame.landmarks
            var minY = Float.POSITIVE_INFINITY
            for (i in 0 until landmarks.size) {
                val lm = landmarks[i]
                if (lm.visibility >= PersonFittingDetector.MIN_VISIBILITY) {
                    visibleCount++
                    if (lm.y < minY) minY = lm.y
                }
            }
            if (visibleCount >= 4) {
                lastPoseVisibleAt = nowMs

                val ls = visibleOrNull(frame[PoseIndex.LEFT_SHOULDER])
                val rs = visibleOrNull(frame[PoseIndex.RIGHT_SHOULDER])
                val lh = visibleOrNull(frame[PoseIndex.LEFT_HIP])
                val rh = visibleOrNull(frame[PoseIndex.RIGHT_HIP])
                val lk = visibleOrNull(frame[PoseIndex.LEFT_KNEE])
                val rk = visibleOrNull(frame[PoseIndex.RIGHT_KNEE])

                val hasSh = ls != null || rs != null
                val hasHip = lh != null || rh != null
                val shX = if (hasSh) avgAxis(ls?.x, rs?.x) else Float.NaN
                val shY = if (hasSh) avgAxis(ls?.y, rs?.y) else Float.NaN
                val hipX = if (hasHip) avgAxis(lh?.x, rh?.x) else Float.NaN
                val hipY = if (hasHip) avgAxis(lh?.y, rh?.y) else Float.NaN

                val torso = if (hasSh && hasHip) hypot(shX - hipX, shY - hipY) else 0f
                val isUprightTorso = hasSh && hasHip && shY < hipY && abs(shX - hipX) <= (hipY - shY) * 0.70f

                var lowestBodyY = Float.NEGATIVE_INFINITY
                if (lh != null && lh.y > lowestBodyY) lowestBodyY = lh.y
                if (rh != null && rh.y > lowestBodyY) lowestBodyY = rh.y
                if (lk != null && lk.y > lowestBodyY) lowestBodyY = lk.y
                if (rk != null && rk.y > lowestBodyY) lowestBodyY = rk.y
                val hasLowestBodyY = lowestBodyY.isFinite()

                val anklesVisible = (frame[PoseIndex.LEFT_ANKLE]?.visibility ?: 0f) >= PersonFittingDetector.MIN_VISIBILITY ||
                    (frame[PoseIndex.RIGHT_ANKLE]?.visibility ?: 0f) >= PersonFittingDetector.MIN_VISIBILITY

                // Signal (a): Rapid approach surge (>=45% torso growth within 1.5 s)
                var rapidApproach = lastBaselineTorso > 0.08f &&
                    lastTorsoSampleAt >= 0L &&
                    torso > 0.54f &&
                    torso >= lastBaselineTorso * 1.45f &&
                    (nowMs - lastTorsoSampleAt) in 0L..APPROACH_WINDOW_MS &&
                    (minY < 0.08f || !anklesVisible)

                // Signal (b): Lowest visible point (hips or knees) moves UP (smaller Y) while torso grows
                var lowestPointRoseWhileGrowing = false
                for (i in 0 until histCount) {
                    val dt = nowMs - histAtMs[i]
                    if (dt in 1L..APPROACH_WINDOW_MS) {
                        val prevT = histTorso[i]
                        if (!rapidApproach && prevT > 0.08f && torso > 0.54f && torso >= prevT * 1.45f) {
                            rapidApproach = true
                        }
                        val prevLowY = histLowestY[i]
                        if (!lowestPointRoseWhileGrowing &&
                            hasLowestBodyY &&
                            prevLowY.isFinite() &&
                            torso > 0.52f &&
                            torso >= prevT + 0.06f &&
                            lowestBodyY <= prevLowY - 0.04f
                        ) {
                            lowestPointRoseWhileGrowing = true
                        }
                    }
                }

                // Signal (c): Frontal large upright face (NOSE, both eyes, both ears visible, inter-eye > 0.12)
                val nose = visibleOrNull(frame[PoseIndex.NOSE])
                val lEye = visibleOrNull(frame[PoseIndex.LEFT_EYE])
                val rEye = visibleOrNull(frame[PoseIndex.RIGHT_EYE])
                val lEar = visibleOrNull(frame[PoseIndex.LEFT_EAR])
                val rEar = visibleOrNull(frame[PoseIndex.RIGHT_EAR])
                val frontalLargeFace = if (nose != null && lEye != null && rEye != null && lEar != null && rEar != null) {
                    val interEyeDist = hypot(lEye.x - rEye.x, lEye.y - rEye.y)
                    val uprightForFace = (torso > 0f && isUprightTorso) ||
                        (torso <= 0f && abs(lEye.y - rEye.y) < interEyeDist * 0.5f)
                    interEyeDist > 0.12f && uprightForFace
                } else {
                    false
                }

                // Unlocked standing loom: someone standing upright (not locked seated target) surging closer
                val unlockedStandingLoom = !isLockedTarget &&
                    !anklesVisible &&
                    torso >= 0.56f &&
                    prevUprightAtMs >= 0L &&
                    (nowMs - prevUprightAtMs) in 1L..APPROACH_WINDOW_MS &&
                    prevUprightTorso >= 0.35f &&
                    torso >= prevUprightTorso * 1.20f &&
                    hasSh &&
                    prevUprightShY.isFinite() &&
                    shY <= prevUprightShY - 0.03f

                val hasApproachSignal = rapidApproach || lowestPointRoseWhileGrowing || frontalLargeFace || unlockedStandingLoom

                // A seated or prostrating locked worshipper whose hips remain in the lower half of the frame
                // (>= 0.50) without rising hips or frontal screen-checking face must never trigger CHECKING_SCREEN.
                val seatedOrProstratingLocked = isLockedTarget &&
                    hasHip &&
                    hipY >= 0.50f &&
                    !lowestPointRoseWhileGrowing &&
                    !frontalLargeFace

                crowdingScreen = hasApproachSignal && !seatedOrProstratingLocked

                // Record non-compressed sample in rolling 1.5 s history ring (time-decimated so 30–120 FPS never evicts the window)
                val isCompressedFloorSajda = hasSh && shY > 0.55f && torso < 0.25f
                val shouldSampleRing = lastHistWriteMs < 0L ||
                    nowMs < lastHistWriteMs ||
                    (nowMs - lastHistWriteMs) >= APPROACH_HIST_MIN_STEP_MS
                if (torso > 0.08f && !isCompressedFloorSajda && shouldSampleRing) {
                    histTorso[histHead] = torso
                    histLowestY[histHead] = if (hasLowestBodyY) lowestBodyY else Float.NaN
                    histAtMs[histHead] = nowMs
                    histHead = (histHead + 1) % APPROACH_HIST_SIZE
                    if (histCount < APPROACH_HIST_SIZE) histCount++
                    lastHistWriteMs = nowMs
                }

                if (!crowdingScreen && isUprightTorso && torso > 0.14f) {
                    prevUprightTorso = torso
                    prevUprightShY = shY
                    prevUprightAtMs = nowMs
                }

                if (!crowdingScreen && anklesVisible && torso in 0.14f..0.46f) {
                    // Gently adapt baseline torso size only during standing full-body framing with ankles visible
                    // (never adapt during compressed floor Sajda/Jalsa where ankles are hidden/tucked).
                    lastBaselineTorso = if (lastBaselineTorso <= 0f) torso else (lastBaselineTorso * 0.85f + torso * 0.15f)
                    lastTorsoSampleAt = nowMs
                }
            }
        }

        if (crowdingScreen) {
            lastApproachAt = nowMs
            steadyVisibleNoApproachSinceMs = -1L
        } else if (isLockedTarget && visibleCount >= 4) {
            if (steadyVisibleNoApproachSinceMs < 0L) {
                steadyVisibleNoApproachSinceMs = nowMs
            } else if ((nowMs - steadyVisibleNoApproachSinceMs) >= HARD_RELEASE_MS) {
                // Hard release: 2 s of locked worshipper visible with no approach signal clears CHECKING_SCREEN
                lastApproachAt = -1L
                lastInteractionAt = -1L
            }
        } else {
            steadyVisibleNoApproachSinceMs = -1L
        }
        return recompute(nowMs, approachActive = crowdingScreen)
    }

    fun reset() {
        restingGravity = null
        lastMotionSpikeAt = -1L
        lastApproachAt = -1L
        lastInteractionAt = -1L
        coveredSinceAt = -1L
        lastBaselineTorso = 0f
        lastTorsoSampleAt = -1L
        prevUprightTorso = 0f
        prevUprightShY = Float.NaN
        prevUprightAtMs = -1L
        steadyVisibleNoApproachSinceMs = -1L
        histHead = 0
        histCount = 0
        lastHistWriteMs = -1L
        lastPoseVisibleAt = -1L
        latestSensor = null
        pocketDetector.reset()
        state = CameraGuardState()
    }

    private fun recompute(nowMs: Long, approachActive: Boolean): CameraGuardState {
        val sensor = latestSensor
        val pocket = pocketDetector.latest

        // Priority 1: Sensor covered / hand over proximity / multi-signal pocket placement
        if (sensor?.proximityNear == true || pocket.isInPocket) {
            val coveredDuration = if (coveredSinceAt >= 0L) (nowMs - coveredSinceAt).coerceAtLeast(0L) else 0L
            val suggestPocket = coveredDuration >= pocketSuggestMs && (pocket.isInPocket || sensor?.isEnclosedInPocket == true)
            state = CameraGuardState(
                reason = CameraGuardReason.SENSOR_COVERED,
                settleProgress = 0f,
                suggestPocketMode = suggestPocket,
                detailHint = if (suggestPocket) "Phone in pocket (${(pocket.confidence * 100).toInt()}%) — switch to Pocket Mode?" else "Screen covered — count held",
            )
            return state
        }

        // Priority 2: Phone itself moved / picked up / bumped
        val sinceMove = if (lastMotionSpikeAt >= 0L) (nowMs - lastMotionSpikeAt).coerceAtLeast(0L) else Long.MAX_VALUE
        if (sinceMove < moveSettleMs) {
            state = CameraGuardState(
                reason = CameraGuardReason.PHONE_MOVING,
                settleProgress = (sinceMove.toFloat() / moveSettleMs).coerceIn(0f, 1f),
                detailHint = "Phone moved — stabilizing…",
            )
            return state
        }

        // Priority 3: Phone is lying flat or face-down (cannot frame standing worshipper)
        if (sensor != null && sensor.capabilities.hasGravity && (sensor.isFlatFaceUp || sensor.isFaceDown)) {
            state = CameraGuardState(
                reason = CameraGuardReason.PHONE_FLAT,
                settleProgress = 0f,
                detailHint = "Prop phone upright facing your prayer mat",
            )
            return state
        }

        // Priority 4: User walked close to screen to check count or tapped controls
        val sinceInteraction = if (lastInteractionAt >= 0L) (nowMs - lastInteractionAt).coerceAtLeast(0L) else Long.MAX_VALUE
        val sinceApproach = if (lastApproachAt >= 0L) (nowMs - lastApproachAt).coerceAtLeast(0L) else Long.MAX_VALUE
        if (approachActive || sinceInteraction < interactionGuardMs || sinceApproach < approachSettleMs) {
            val remainingFrac = when {
                approachActive -> 0f
                sinceInteraction < interactionGuardMs -> (sinceInteraction.toFloat() / interactionGuardMs).coerceIn(0f, 1f)
                else -> (sinceApproach.toFloat() / approachSettleMs).coerceIn(0f, 1f)
            }
            state = CameraGuardState(
                reason = CameraGuardReason.CHECKING_SCREEN,
                settleProgress = remainingFrac,
                detailHint = "Checking screen — count held",
            )
            return state
        }

        state = CameraGuardState(reason = CameraGuardReason.CLEAR, settleProgress = 1f)
        return state
    }

    private fun visibleOrNull(lm: Landmark?): Landmark? =
        if (lm != null && lm.visibility >= PersonFittingDetector.MIN_VISIBILITY) lm else null

    private fun avgAxis(a: Float?, b: Float?): Float = when {
        a != null && b != null -> (a + b) * 0.5f
        a != null -> a
        b != null -> b
        else -> 0f
    }

    companion object {
        private const val APPROACH_HIST_SIZE = 20
        private const val APPROACH_HIST_MIN_STEP_MS = 100L
        private const val APPROACH_WINDOW_MS = 1_500L
        private const val HARD_RELEASE_MS = 2_000L
    }
}

/** Calibration, multi-signal pocket assessment, health diagnostics, and live telemetry state. */
data class SensorEngineStatus(
    val mode: TrackingMode = TrackingMode.CAMERA,
    val isCalibrated: Boolean = false,
    val calibrationEpoch: Int = 0,
    val calibrationProgress: Float = 0f,
    val tiltFromBaselineDeg: Float = 0f,
    val motionEnergy: Float = 0f,
    val baroDropMeters: Float = 0f,
    val isWalkingRejected: Boolean = false,
    val isPhoneEnclosed: Boolean = false,
    val pocketDetection: PocketDetectionResult = PocketDetectionResult(),
    val isMatFlatAndStill: Boolean = false,
    val activeSensorCount: Int = 0,
    val sensorHealth: SensorHealthReport = SensorHealthReport(),
    val healthWarning: String? = null,
    val isModeBlocked: Boolean = false,
    val statusHint: String = "",
    val signalQuality: Float = 1f,
)

/**
 * Multi-sensor fusion posture classifier supporting:
 * - [TrackingMode.POCKET_CHEST]: Shirt / jacket / chest pocket (calibration-relative torso tilt + vertical impulse + gyro stillness + optional barometer)
 * - [TrackingMode.POCKET_TROUSER]: Front trouser / thigh pocket (thigh-angle profile + vertical impulse + gyro stillness + optional barometer)
 * - [TrackingMode.PRAYER_MAT]: Phone flat face-up on prayer mat (gravity flatness + proximity + ambient light shadow dip)
 *
 * Outputs standard [Posture] values directly into the shared [PostureStabilizer] + [RakatCounter] pipeline.
 */
class SensorFusionPostureClassifier(
    private val mode: TrackingMode,
    private val calibrationDurationMs: Long = 2000L,
    private val sajdaConfirmHoldMs: Long = 700L,
) {
    private var calibrationStartMs = -1L
    private var calibrationEpoch = 0
    private var calibratedOutsidePocket = false
    private var reanchorStartMs = -1L
    private var reanchorGravSumX = 0f
    private var reanchorGravSumY = 0f
    private var reanchorGravSumZ = 0f
    private var reanchorGravSamples = 0
    private var reanchorPressureSum = 0f
    private var reanchorPressureSamples = 0

    private var gravSumX = 0f
    private var gravSumY = 0f
    private var gravSumZ = 0f
    private var gravSamples = 0
    private var pressureSum = 0f
    private var pressureSamples = 0
    private var lightSum = 0f
    private var lightSamples = 0

    private var baselineGravity: Vec3? = null
    private var baselinePressureHpa: Float? = null
    private var baselineRoomLux: Float? = null

    private var smoothedGravity: Vec3? = null
    private var smoothedLinMag = 0f
    private var smoothedGyroMag = 0f
    private var lastSampleMs = -1L

    private val pocketDetector = PocketEnclosureDetector()

    // Cycle memory to cleanly separate seated Jalsa/Tashahhud from standing Qiyam
    private var sajdasObservedInCycle = 0
    private var inSajdaNow = false
    private var sajdaSinceMs = -1L
    private var sajda1ExitedAtMs = -1L
    private var singleBendRiseMs = 0L
    private var uprightAfterSajda2SinceMs = -1L
    private var lastDownwardImpulseAt = -1L
    private var lastGentleDownwardCueAt = -1L
    private var hadBaroDropInCycle = false
    private var postSajda2RiseSeen = false
    private var hadSeatedJalsaAfterSajda2 = false
    private var lastTrouserSeated = false
    private var trouserSajdaAnchorTiltDeg = -1f
    private var trouserJalsaPeakTiltDeg = -1f
    private var trouserSajda2CalmDropSinceMs = -1L
    private var standingDriftSinceMs = -1L
    private var lastStandingDriftBlendMs = -1L
    private var walkingActiveSinceMs = -1L

    // Prayer Mat multi-sensor state
    private var matNearSinceMs = -1L
    private var matInSajda = false
    private var matInShadowDip = false
    private var matSajdaCount = 0
    private var matSajda1ExitedAtMs = -1L
    private var matClearAfterSajda2SinceMs = -1L
    private var matSeatedShadowSeen = false
    private var lastMatLux: Float? = null
    private var matCalibratedOnce = false

    var status: SensorEngineStatus = SensorEngineStatus(mode = mode)
        private set

    fun reset() {
        calibrationStartMs = -1L
        calibrationEpoch = 0
        calibratedOutsidePocket = false
        reanchorStartMs = -1L
        reanchorGravSumX = 0f
        reanchorGravSumY = 0f
        reanchorGravSumZ = 0f
        reanchorGravSamples = 0
        reanchorPressureSum = 0f
        reanchorPressureSamples = 0
        gravSumX = 0f
        gravSumY = 0f
        gravSumZ = 0f
        gravSamples = 0
        pressureSum = 0f
        pressureSamples = 0
        lightSum = 0f
        lightSamples = 0
        baselineGravity = null
        baselinePressureHpa = null
        baselineRoomLux = null
        smoothedGravity = null
        smoothedLinMag = 0f
        smoothedGyroMag = 0f
        lastSampleMs = -1L
        pocketDetector.reset()
        sajdasObservedInCycle = 0
        inSajdaNow = false
        sajdaSinceMs = -1L
        sajda1ExitedAtMs = -1L
        singleBendRiseMs = 0L
        uprightAfterSajda2SinceMs = -1L
        lastDownwardImpulseAt = -1L
        lastGentleDownwardCueAt = -1L
        hadBaroDropInCycle = false
        postSajda2RiseSeen = false
        hadSeatedJalsaAfterSajda2 = false
        lastTrouserSeated = false
        trouserSajdaAnchorTiltDeg = -1f
        trouserJalsaPeakTiltDeg = -1f
        trouserSajda2CalmDropSinceMs = -1L
        standingDriftSinceMs = -1L
        lastStandingDriftBlendMs = -1L
        walkingActiveSinceMs = -1L
        matNearSinceMs = -1L
        matInSajda = false
        matInShadowDip = false
        matSajdaCount = 0
        matSajda1ExitedAtMs = -1L
        matClearAfterSajda2SinceMs = -1L
        matSeatedShadowSeen = false
        lastMatLux = null
        matCalibratedOnce = false
        status = SensorEngineStatus(mode = mode)
    }

    /**
     * Processes one [SensorSnapshot] and returns the raw inferred [Posture].
     * Set [buildDebugHint] to true only while a live diagnostics sheet is open so hot-path
     * ticks avoid per-frame string interpolation allocations.
     */
    fun process(snapshot: SensorSnapshot, buildDebugHint: Boolean = false): Posture {
        val now = snapshot.timestampMs
        val linMag = snapshot.linearAccel.magnitude()
        val gyroMag = snapshot.gyroscope.magnitude()

        // Smooth gravity & motion energy with responsive exponential moving average
        val prevG = smoothedGravity
        val g = if (prevG == null) {
            snapshot.gravity
        } else {
            Vec3(
                prevG.x * 0.50f + snapshot.gravity.x * 0.50f,
                prevG.y * 0.50f + snapshot.gravity.y * 0.50f,
                prevG.z * 0.50f + snapshot.gravity.z * 0.50f,
            )
        }
        smoothedGravity = g
        smoothedLinMag = smoothedLinMag * 0.55f + linMag * 0.45f
        smoothedGyroMag = smoothedGyroMag * 0.55f + gyroMag * 0.45f
        val prevSampleMs = lastSampleMs
        val deltaMs = if (prevSampleMs >= 0L) (now - prevSampleMs).coerceIn(0L, 500L) else 0L
        lastSampleMs = now

        return when (mode) {
            TrackingMode.PRAYER_MAT -> processPrayerMat(snapshot, g, linMag, gyroMag, now)
            TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER ->
                processPocket(snapshot, g, linMag, gyroMag, now, deltaMs, buildDebugHint)
            TrackingMode.CAMERA -> Posture.UNKNOWN
        }
    }

    private fun processPocket(
        snapshot: SensorSnapshot,
        smoothedG: Vec3,
        linMag: Float,
        gyroMag: Float,
        nowMs: Long,
        deltaMs: Long,
        buildDebugHint: Boolean,
    ): Posture {
        val health = snapshot.health
        val activeSensors = health.usableCount
        val warning = health.warningForMode(mode)
        val blocked = health.isModeBlocked(mode)
        val pocket = pocketDetector.evaluate(snapshot)

        if (blocked) {
            status = SensorEngineStatus(
                mode = mode,
                isCalibrated = false,
                calibrationEpoch = calibrationEpoch,
                calibrationProgress = 0f,
                motionEnergy = smoothedLinMag,
                isPhoneEnclosed = pocket.isInPocket,
                pocketDetection = pocket,
                activeSensorCount = activeSensors,
                sensorHealth = health,
                healthWarning = warning,
                isModeBlocked = true,
                statusHint = warning ?: HINT_MOTION_UNAVAILABLE,
            )
            return Posture.UNKNOWN
        }

        // 1. Auto-calibration: capture 2s upright Qiyam baseline while standing still
        val baseG = baselineGravity
        if (baseG == null) {
            val isSteady = gyroMag < 1.1f && linMag < 2.2f && smoothedG.magnitude() > 5f
            if (!isSteady) {
                calibrationStartMs = -1L
                gravSumX = 0f; gravSumY = 0f; gravSumZ = 0f; gravSamples = 0
                pressureSum = 0f; pressureSamples = 0
                status = SensorEngineStatus(
                    mode = mode,
                    isCalibrated = false,
                    calibrationEpoch = calibrationEpoch,
                    calibrationProgress = 0f,
                    motionEnergy = smoothedLinMag,
                    isPhoneEnclosed = pocket.isInPocket,
                    pocketDetection = pocket,
                    activeSensorCount = activeSensors,
                    sensorHealth = health,
                    healthWarning = warning,
                    statusHint = HINT_PLACE_IN_POCKET,
                )
                return Posture.UNKNOWN
            }

            if (calibrationStartMs < 0L) calibrationStartMs = nowMs
            gravSumX += smoothedG.x
            gravSumY += smoothedG.y
            gravSumZ += smoothedG.z
            gravSamples++
            snapshot.pressureHpa?.let {
                pressureSum += it
                pressureSamples++
            }

            val elapsed = (nowMs - calibrationStartMs).coerceAtLeast(0L)
            val progress = (elapsed.toFloat() / calibrationDurationMs).coerceIn(0f, 1f)
            if (elapsed >= calibrationDurationMs && gravSamples > 0) {
                baselineGravity = Vec3(
                    gravSumX / gravSamples,
                    gravSumY / gravSamples,
                    gravSumZ / gravSamples,
                ).normalized()
                if (pressureSamples > 0) {
                    baselinePressureHpa = pressureSum / pressureSamples
                }
                calibratedOutsidePocket = !pocket.isInPocket
                calibrationEpoch += 1
                status = SensorEngineStatus(
                    mode = mode,
                    isCalibrated = true,
                    calibrationEpoch = calibrationEpoch,
                    calibrationProgress = 1f,
                    isPhoneEnclosed = pocket.isInPocket,
                    pocketDetection = pocket,
                    activeSensorCount = activeSensors,
                    sensorHealth = health,
                    healthWarning = warning,
                    statusHint = HINT_CALIBRATED_READY,
                )
                return Posture.QIYAM
            }

            status = SensorEngineStatus(
                mode = mode,
                isCalibrated = false,
                calibrationEpoch = calibrationEpoch,
                calibrationProgress = progress,
                motionEnergy = smoothedLinMag,
                isPhoneEnclosed = pocket.isInPocket,
                pocketDetection = pocket,
                activeSensorCount = activeSensors,
                sensorHealth = health,
                healthWarning = warning,
                statusHint = HINT_CALIBRATING_QIYAM,
            )
            return Posture.UNKNOWN
        }

        // 1b. Automatic inside-pocket baseline re-anchor if initial calibration finished while handheld
        // before the worshipper slipped the phone into their pocket.
        if (calibratedOutsidePocket && pocket.isInPocket && sajdasObservedInCycle == 0 && !inSajdaNow) {
            val isSteady = gyroMag < 1.1f && linMag < 2.2f && smoothedG.magnitude() > 5f
            if (isSteady) {
                if (reanchorStartMs < 0L) reanchorStartMs = nowMs
                val reanchorElapsed = (nowMs - reanchorStartMs).coerceAtLeast(0L)
                // Allow smoothedGravity EMA to converge after slipping phone into pocket before averaging
                if (reanchorElapsed >= POCKET_REANCHOR_SETTLE_MS) {
                    reanchorGravSumX += smoothedG.x
                    reanchorGravSumY += smoothedG.y
                    reanchorGravSumZ += smoothedG.z
                    reanchorGravSamples++
                    snapshot.pressureHpa?.let {
                        reanchorPressureSum += it
                        reanchorPressureSamples++
                    }
                }
                if (reanchorElapsed >= POCKET_REANCHOR_HOLD_MS && reanchorGravSamples > 0) {
                    baselineGravity = Vec3(
                        reanchorGravSumX / reanchorGravSamples,
                        reanchorGravSumY / reanchorGravSamples,
                        reanchorGravSumZ / reanchorGravSamples,
                    ).normalized()
                    if (reanchorPressureSamples > 0) {
                        baselinePressureHpa = reanchorPressureSum / reanchorPressureSamples
                    }
                    calibratedOutsidePocket = false
                    reanchorStartMs = -1L
                    reanchorGravSumX = 0f; reanchorGravSumY = 0f; reanchorGravSumZ = 0f; reanchorGravSamples = 0
                    reanchorPressureSum = 0f; reanchorPressureSamples = 0
                    calibrationEpoch += 1
                    status = SensorEngineStatus(
                        mode = mode,
                        isCalibrated = true,
                        calibrationEpoch = calibrationEpoch,
                        calibrationProgress = 1f,
                        tiltFromBaselineDeg = 0f,
                        motionEnergy = smoothedLinMag,
                        baroDropMeters = 0f,
                        isWalkingRejected = false,
                        isPhoneEnclosed = true,
                        pocketDetection = pocket,
                        activeSensorCount = activeSensors,
                        sensorHealth = health,
                        healthWarning = warning,
                        statusHint = HINT_REANCHORED_READY,
                        signalQuality = 1f,
                    )
                    return Posture.QIYAM
                }
                // Guard against pre-reanchor 40 deg hand tilt prematurely tripping Sajda 1 during the 600ms settle window
                return Posture.QIYAM
            } else {
                reanchorStartMs = -1L
                reanchorGravSumX = 0f; reanchorGravSumY = 0f; reanchorGravSumZ = 0f; reanchorGravSamples = 0
                reanchorPressureSum = 0f; reanchorPressureSamples = 0
            }
        }

        // 2. Compute fused biomechanical features
        val activeBaseG = baselineGravity ?: baseG
        val tiltDeg = smoothedG.angleDegreesTo(activeBaseG)
        // World-vertical acceleration along calibrated gravity vector (positive = accelerating downward)
        val accelAlongGravity = snapshot.linearAccel.dot(activeBaseG)
        if (accelAlongGravity > 1.8f) {
            lastDownwardImpulseAt = nowMs
        }
        if (accelAlongGravity >= GENTLE_DOWNWARD_CUE_ACCEL) {
            lastGentleDownwardCueAt = nowMs
        }
        val recentDownwardDrop = lastDownwardImpulseAt >= 0L && (nowMs - lastDownwardImpulseAt) <= 3500L
        val recentGentleDownwardCue = lastGentleDownwardCueAt >= 0L &&
            (nowMs - lastGentleDownwardCueAt) <= GENTLE_DOWNWARD_CUE_WINDOW_MS

        // Optional barometric altitude drop (at sea level, +0.12 hPa ≈ 1 meter lower).
        // If the slow environmental barometer emits its first reading after calibration, latch it while upright.
        val pressureHpa = snapshot.pressureHpa
        if (baselinePressureHpa == null && pressureHpa != null && tiltDeg <= 20f && smoothedLinMag < 1.2f) {
            baselinePressureHpa = pressureHpa
        }
        val basePressure = baselinePressureHpa
        val baroDropMeters = if (pressureHpa != null && basePressure != null) {
            ((pressureHpa - basePressure) / 0.12f).coerceIn(-2f, 3f)
        } else {
            0f
        }

        // 3. Walking / heavy fidgeting rejection gate (requires >= 500ms sustained high motion or severe
        // impact so crisp normal Ruku/Sajda transitions never trigger motion cutouts)
        val highMotion = smoothedLinMag > 2.35f || smoothedGyroMag > 2.55f
        val walkingRejected = if (highMotion) {
            if (walkingActiveSinceMs < 0L) walkingActiveSinceMs = nowMs
            smoothedLinMag > 4.8f || smoothedGyroMag > 4.5f ||
                (nowMs - walkingActiveSinceMs).coerceAtLeast(0L) >= 500L
        } else {
            walkingActiveSinceMs = -1L
            false
        }
        if (walkingRejected) {
            standingDriftSinceMs = -1L
            lastStandingDriftBlendMs = -1L
            status = SensorEngineStatus(
                mode = mode,
                isCalibrated = true,
                calibrationEpoch = calibrationEpoch,
                calibrationProgress = 1f,
                tiltFromBaselineDeg = tiltDeg,
                motionEnergy = smoothedLinMag,
                baroDropMeters = baroDropMeters,
                isWalkingRejected = true,
                isPhoneEnclosed = pocket.isInPocket,
                pocketDetection = pocket,
                activeSensorCount = activeSensors,
                sensorHealth = health,
                healthWarning = warning,
                statusHint = HINT_WALKING_WAIT,
            )
            return Posture.UNKNOWN
        }

        val hasBaroNow = pressureHpa != null && basePressure != null
        val posture = if (mode == TrackingMode.POCKET_CHEST) {
            classifyChestPocket(
                tiltDeg = tiltDeg,
                baroDropMeters = baroDropMeters,
                hasBaroNow = hasBaroNow,
                accelAlongGravity = accelAlongGravity,
                gyroMag = gyroMag,
                recentDownwardDrop = recentDownwardDrop,
                nowMs = nowMs,
                deltaMs = deltaMs,
            )
        } else {
            classifyTrouserPocket(
                tiltDeg = tiltDeg,
                baroDropMeters = baroDropMeters,
                hasBaroNow = hasBaroNow,
                accelAlongGravity = accelAlongGravity,
                recentDownwardDrop = recentDownwardDrop,
                recentGentleDownwardCue = recentGentleDownwardCue,
                nowMs = nowMs,
            )
        }

        // 4. Long-prayer standing fabric drift compensation:
        // Gently re-align baselineGravity only when calmly standing in QIYAM for >= 4s with modest
        // fabric offset (8°..24°); never blends during RUKU/JALSA/SAJDA, outside-pocket hold, or motion,
        // and never increments calibrationEpoch.
        var reportedTiltDeg = tiltDeg
        val canAdaptStandingDrift = posture == Posture.QIYAM &&
            sajdasObservedInCycle == 0 &&
            !inSajdaNow &&
            !calibratedOutsidePocket &&
            tiltDeg in STANDING_DRIFT_MIN_DEG..STANDING_DRIFT_MAX_DEG &&
            gyroMag < STANDING_DRIFT_MAX_GYRO &&
            linMag < STANDING_DRIFT_MAX_LIN &&
            (!hasBaroNow || baroDropMeters < STANDING_DRIFT_MAX_BARO_DROP) &&
            smoothedG.magnitude() > 5f
        if (canAdaptStandingDrift) {
            if (standingDriftSinceMs < 0L) {
                standingDriftSinceMs = nowMs
                lastStandingDriftBlendMs = -1L
            } else {
                val driftElapsed = (nowMs - standingDriftSinceMs).coerceAtLeast(0L)
                if (
                    driftElapsed >= STANDING_DRIFT_HOLD_MS &&
                    (lastStandingDriftBlendMs < 0L || (nowMs - lastStandingDriftBlendMs) >= STANDING_DRIFT_BLEND_INTERVAL_MS)
                ) {
                    val gMag = smoothedG.magnitude()
                    val bx = activeBaseG.x * STANDING_DRIFT_KEEP_WEIGHT + (smoothedG.x / gMag) * STANDING_DRIFT_BLEND_WEIGHT
                    val by = activeBaseG.y * STANDING_DRIFT_KEEP_WEIGHT + (smoothedG.y / gMag) * STANDING_DRIFT_BLEND_WEIGHT
                    val bz = activeBaseG.z * STANDING_DRIFT_KEEP_WEIGHT + (smoothedG.z / gMag) * STANDING_DRIFT_BLEND_WEIGHT
                    val bMag = sqrt(bx * bx + by * by + bz * bz)
                    val blended = if (bMag > 1e-6f) {
                        Vec3(bx / bMag, by / bMag, bz / bMag)
                    } else {
                        activeBaseG
                    }
                    baselineGravity = blended
                    reportedTiltDeg = smoothedG.angleDegreesTo(blended)
                    lastStandingDriftBlendMs = nowMs
                }
            }
        } else {
            standingDriftSinceMs = -1L
            lastStandingDriftBlendMs = -1L
        }

        val fusionQuality = computePocketSignalQuality(
            posture = posture,
            snapshot = snapshot,
            baroDropMeters = baroDropMeters,
            hasBaroNow = hasBaroNow,
            pocket = pocket,
            recentDownwardDrop = recentDownwardDrop,
        )

        val hint = if (buildDebugHint) {
            "${pocket.summary} • ${reportedTiltDeg.toInt()}° tilt"
        } else if (pocket.isInPocket) {
            HINT_IN_POCKET_ACTIVE
        } else {
            HINT_TRACKING_ACTIVE
        }

        status = SensorEngineStatus(
            mode = mode,
            isCalibrated = true,
            calibrationEpoch = calibrationEpoch,
            calibrationProgress = 1f,
            tiltFromBaselineDeg = reportedTiltDeg,
            motionEnergy = smoothedLinMag,
            baroDropMeters = baroDropMeters,
            isWalkingRejected = false,
            isPhoneEnclosed = pocket.isInPocket,
            pocketDetection = pocket,
            activeSensorCount = activeSensors,
            sensorHealth = health,
            healthWarning = warning,
            statusHint = hint,
            signalQuality = fusionQuality,
        )
        return posture
    }

    private fun computePocketSignalQuality(
        posture: Posture,
        snapshot: SensorSnapshot,
        baroDropMeters: Float,
        hasBaroNow: Boolean,
        pocket: PocketDetectionResult,
        recentDownwardDrop: Boolean,
    ): Float {
        if (posture == Posture.UNKNOWN) return 0.25f
        var score = 0f
        var availWeight = 0f
        // Gravity tilt is core (0.45)
        availWeight += 0.45f
        score += 0.45f
        // Linear accel calm / corroboration (0.20)
        if (snapshot.capabilities.hasLinearAcceleration) {
            availWeight += 0.20f
            val linAgree = if (posture == Posture.SAJDA && recentDownwardDrop) 1.0f
            else (1f - (smoothedLinMag / 2.2f)).coerceIn(0.45f, 1.0f)
            score += 0.20f * linAgree
        }
        // Gyroscope stability (0.15)
        if (snapshot.capabilities.hasGyroscope) {
            availWeight += 0.15f
            val gyroAgree = (1f - (smoothedGyroMag / 2.4f)).coerceIn(0.45f, 1.0f)
            score += 0.15f * gyroAgree
        }
        // Barometer altitude corroboration when present (0.10)
        if (hasBaroNow) {
            availWeight += 0.10f
            val baroAgree = when (posture) {
                Posture.SAJDA -> if (baroDropMeters >= 0.30f) 1.0f else 0.65f
                Posture.QIYAM -> if (baroDropMeters < 0.30f) 1.0f else 0.60f
                else -> 0.85f
            }
            score += 0.10f * baroAgree
        }
        // Enclosure quorum bonus (0.10)
        if (snapshot.proximityNear != null || snapshot.lightLux != null) {
            availWeight += 0.10f
            score += 0.10f * (if (pocket.isInPocket) 1.0f else 0.70f)
        }
        return if (availWeight > 0.01f) (score / availWeight).coerceIn(0.45f, 1.0f) else 0.80f
    }

    private fun classifyChestPocket(
        tiltDeg: Float,
        baroDropMeters: Float,
        hasBaroNow: Boolean,
        accelAlongGravity: Float,
        gyroMag: Float,
        recentDownwardDrop: Boolean,
        nowMs: Long,
        deltaMs: Long,
    ): Posture {
        val isSajda = tiltDeg >= 90f ||
            (tiltDeg >= 78f && (baroDropMeters >= 0.32f || recentDownwardDrop)) ||
            (sajdasObservedInCycle >= 1 && tiltDeg >= 72f) ||
            (inSajdaNow && tiltDeg >= 82f)

        if (isSajda) {
            if (baroDropMeters >= 0.40f) hadBaroDropInCycle = true
            singleBendRiseMs = 0L
            if (sajdaSinceMs < 0L) sajdaSinceMs = nowMs
            val jalsaGapSatisfied = sajdasObservedInCycle != 1 ||
                sajda1ExitedAtMs < 0L ||
                (nowMs - sajda1ExitedAtMs) >= MIN_SAJDA_TO_SAJDA_GAP_MS
            if (!inSajdaNow && jalsaGapSatisfied && (nowMs - sajdaSinceMs) >= sajdaConfirmHoldMs) {
                inSajdaNow = true
                sajdasObservedInCycle = (sajdasObservedInCycle + 1).coerceAtMost(2)
                uprightAfterSajda2SinceMs = -1L
                postSajda2RiseSeen = false
            }
            return Posture.SAJDA
        }
        sajdaSinceMs = -1L

        val isUpright = tiltDeg <= 36f
        if (isUpright) {
            if (inSajdaNow) {
                inSajdaNow = false
                if (sajdasObservedInCycle == 1) {
                    sajda1ExitedAtMs = nowMs
                    singleBendRiseMs = 0L
                }
            }
            return when {
                sajdasObservedInCycle == 1 -> {
                    val sinceSajda1Exit = if (sajda1ExitedAtMs >= 0L) (nowMs - sajda1ExitedAtMs).coerceAtLeast(0L) else 0L
                    val baroStillLowOnMat = hasBaroNow && baroDropMeters >= 0.30f
                    val hasVerticalRiseAccel = abs(accelAlongGravity) >= STAND_UP_VERTICAL_ACCEL_THRESHOLD
                    if (hasVerticalRiseAccel && !baroStillLowOnMat) {
                        singleBendRiseMs += deltaMs.coerceAtLeast(50L)
                    } else if (singleBendRiseMs > 0L && !hasVerticalRiseAccel) {
                        singleBendRiseMs = (singleBendRiseMs - deltaMs / 2L).coerceAtLeast(0L)
                    }
                    // Stand-up recovery from a single bend (e.g. shoe tie / Sujood al-Tilawah):
                    // NEVER fires while barometer still confirms floor level, NEVER fires on a brisk
                    // brief (< 250ms) Sajda-1 -> Jalsa sit-up, and has NO premature 12s Jalsa timeout.
                    val stoodUpFromSingleBend = !baroStillLowOnMat && (
                        (sinceSajda1Exit >= POST_SAJDA2_HANDOFF_MS && hasVerticalRiseAccel) ||
                            singleBendRiseMs >= SINGLE_BEND_SUSTAINED_RISE_MS
                        )
                    if (stoodUpFromSingleBend) {
                        sajdasObservedInCycle = 0
                        sajda1ExitedAtMs = -1L
                        singleBendRiseMs = 0L
                        hadBaroDropInCycle = false
                        Posture.QIYAM
                    } else {
                        Posture.JALSA
                    }
                }
                sajdasObservedInCycle >= 2 -> {
                    if (uprightAfterSajda2SinceMs < 0L) {
                        uprightAfterSajda2SinceMs = nowMs
                    }
                    val uprightElapsed = (nowMs - uprightAfterSajda2SinceMs).coerceAtLeast(0L)
                    // Detect genuine physical stand-up (vertical linear acceleration pulse, deliberate
                    // pitch-up rise after sitting, or barometric altitude return to standing baseline).
                    // Sitting still in Tashahhud produces none of these and stays in JALSA indefinitely,
                    // allowing RakatCounter.TASHAHHUD_LOCK_MS (2.5s) to engage and hold.
                    val baroReturnedStanding = hadBaroDropInCycle && hasBaroNow && baroDropMeters < 0.25f
                    val verticalRisePulse = abs(accelAlongGravity) >= STAND_UP_VERTICAL_ACCEL_THRESHOLD ||
                        (uprightElapsed >= 350L && gyroMag >= STAND_UP_GYRO_THRESHOLD)
                    if (verticalRisePulse || baroReturnedStanding) {
                        postSajda2RiseSeen = true
                    }
                    val canTransitionToQiyam = postSajda2RiseSeen &&
                        uprightElapsed >= POST_SAJDA2_HANDOFF_MS &&
                        (!hasBaroNow || baroDropMeters < 0.30f)
                    if (canTransitionToQiyam) {
                        sajdasObservedInCycle = 0
                        sajda1ExitedAtMs = -1L
                        singleBendRiseMs = 0L
                        uprightAfterSajda2SinceMs = -1L
                        hadBaroDropInCycle = false
                        postSajda2RiseSeen = false
                        Posture.QIYAM
                    } else {
                        Posture.JALSA
                    }
                }
                else -> Posture.QIYAM
            }
        }

        // Bowing range (~40°..89°) when standing (not mid-sajda cycle), or after gentle Tashahhud stand-up
        if (tiltDeg in 40f..89f) {
            if (sajdasObservedInCycle == 0) {
                return Posture.RUKU
            }
            if (sajdasObservedInCycle >= 2 && uprightAfterSajda2SinceMs >= 0L &&
                (nowMs - uprightAfterSajda2SinceMs).coerceAtLeast(0L) >= 1500L
            ) {
                sajdasObservedInCycle = 0
                sajda1ExitedAtMs = -1L
                singleBendRiseMs = 0L
                uprightAfterSajda2SinceMs = -1L
                hadBaroDropInCycle = false
                postSajda2RiseSeen = false
                return Posture.RUKU
            }
        }

        return Posture.UNKNOWN
    }

    private fun classifyTrouserPocket(
        tiltDeg: Float,
        baroDropMeters: Float,
        hasBaroNow: Boolean,
        accelAlongGravity: Float,
        recentDownwardDrop: Boolean,
        recentGentleDownwardCue: Boolean,
        nowMs: Long,
    ): Posture {
        // In a trouser pocket:
        // - Standing Qiyam: thigh near vertical (<= 25.5°, tolerating natural pocket fold/creasing)
        // - Ruku: slight thigh angle (~26°..37°) before prostration
        // - Sajda (kneeling, hips lifted): typically ~38°..74° (or >= 110°), or deep horizontal thigh
        //   (~74°..95°) when corroborated by floor elevation/drop cue; Sajda 2 after deep horizontal
        //   Sajda 1 re-enters when thigh dips >= 10° below seated Jalsa peak with floor cue, or >= 15°
        //   with gentle downward cue / >= 700ms calm sustained hold on non-barometer devices.
        // - Jalsa / Tashahhud (sitting on heels): thigh horizontal (~76°..115°) or kneeling-seated
        //   rise >= (Sajda 1 anchor + 14°) in ~62°..115° (hysteresis down to 60° once seated).
        val floorCue = baroDropMeters >= 0.40f || recentDownwardDrop
        val seatedFloorRise = sajdasObservedInCycle >= 1 && trouserSajdaAnchorTiltDeg in 0f..71.9f && (
            (lastTrouserSeated && tiltDeg in 60f..115f &&
                tiltDeg > (trouserJalsaPeakTiltDeg - 12f).coerceAtMost(70f)) ||
                (!lastTrouserSeated &&
                    tiltDeg >= (trouserSajdaAnchorTiltDeg + 14f).coerceIn(62f, 74f) &&
                    tiltDeg <= 115f)
            )
        val normalSajdaAngle = !seatedFloorRise && (
            (tiltDeg in 38f..74f) ||
                tiltDeg >= 110f ||
                (lastTrouserSeated && sajdasObservedInCycle == 1 && trouserSajdaAnchorTiltDeg in 0f..71.9f &&
                    tiltDeg in 36f..(trouserJalsaPeakTiltDeg - 12f).coerceAtMost(70f))
            )
        val deepHorizontalSajda1 = floorCue &&
            !lastTrouserSeated &&
            sajdasObservedInCycle == 0 &&
            tiltDeg in 74f..95f
        val holdingDeepHorizontalSajda = inSajdaNow &&
            trouserSajdaAnchorTiltDeg >= 72f &&
            tiltDeg in 38f..(trouserSajdaAnchorTiltDeg + DEEP_SAJDA_HOLD_MARGIN_DEG)
        val deepSajda2Context = sajdasObservedInCycle == 1 &&
            !inSajdaNow &&
            trouserSajdaAnchorTiltDeg >= 72f &&
            trouserJalsaPeakTiltDeg >= 86f
        val sajda2FloorCued = deepSajda2Context &&
            floorCue &&
            tiltDeg in 38f..(trouserJalsaPeakTiltDeg - DEEP_SAJDA_REL_DROP_DEG)
        val inCalmSajda2DropZone = deepSajda2Context &&
            tiltDeg in 38f..(trouserJalsaPeakTiltDeg - DEEP_SAJDA_CALM_DROP_DEG)
        if (inCalmSajda2DropZone) {
            if (trouserSajda2CalmDropSinceMs < 0L) {
                trouserSajda2CalmDropSinceMs = nowMs
            }
        } else {
            trouserSajda2CalmDropSinceMs = -1L
        }
        val sajda2CalmFallback = inCalmSajda2DropZone && (
            recentGentleDownwardCue ||
                (trouserSajda2CalmDropSinceMs >= 0L &&
                    (nowMs - trouserSajda2CalmDropSinceMs) >= DEEP_SAJDA_CALM_HOLD_MS)
            )
        val sajda2FromSeated = sajda2FloorCued || sajda2CalmFallback
        val isSajda = normalSajdaAngle || deepHorizontalSajda1 || holdingDeepHorizontalSajda || sajda2FromSeated

        if (isSajda) {
            lastTrouserSeated = false
            if (sajdaSinceMs < 0L) sajdaSinceMs = nowMs
            val jalsaGapSatisfied = sajdasObservedInCycle != 1 ||
                sajda1ExitedAtMs < 0L ||
                (nowMs - sajda1ExitedAtMs) >= MIN_SAJDA_TO_SAJDA_GAP_MS
            if (!inSajdaNow && jalsaGapSatisfied && (nowMs - sajdaSinceMs) >= sajdaConfirmHoldMs) {
                inSajdaNow = true
                sajdasObservedInCycle = (sajdasObservedInCycle + 1).coerceAtMost(2)
                if (sajdasObservedInCycle == 1) {
                    trouserSajdaAnchorTiltDeg = tiltDeg
                    trouserJalsaPeakTiltDeg = -1f
                } else if (trouserSajdaAnchorTiltDeg >= 72f && tiltDeg > trouserSajdaAnchorTiltDeg) {
                    // Keep deep-thigh Sajda 2 latched even if thigh settles slightly flatter than Sajda 1
                    // (entry already guaranteed tiltDeg <= trouserJalsaPeakTiltDeg - DEEP_SAJDA_REL_DROP_DEG).
                    trouserSajdaAnchorTiltDeg = tiltDeg
                }
                uprightAfterSajda2SinceMs = -1L
                hadSeatedJalsaAfterSajda2 = false
                postSajda2RiseSeen = false
            } else if (inSajdaNow && sajdasObservedInCycle == 1 && trouserSajdaAnchorTiltDeg in 0f..71.9f) {
                trouserSajdaAnchorTiltDeg = trouserSajdaAnchorTiltDeg * 0.85f + tiltDeg * 0.15f
            }
            return Posture.SAJDA
        }
        sajdaSinceMs = -1L

        val seatMinDeg = when {
            trouserSajdaAnchorTiltDeg >= 72f -> (trouserSajdaAnchorTiltDeg + DEEP_SAJDA_REL_DROP_DEG).coerceAtLeast(86f)
            seatedFloorRise -> 60f
            lastTrouserSeated -> 72f
            else -> 76f
        }
        val isSeatedHorizontal = seatedFloorRise || tiltDeg in seatMinDeg..115f
        if (isSeatedHorizontal) {
            lastTrouserSeated = true
            if (inSajdaNow) {
                inSajdaNow = false
                if (sajdasObservedInCycle == 1) {
                    sajda1ExitedAtMs = nowMs
                }
            }
            if (sajdasObservedInCycle >= 1) {
                trouserJalsaPeakTiltDeg = if (trouserJalsaPeakTiltDeg < 0f) {
                    tiltDeg
                } else {
                    maxOf(trouserJalsaPeakTiltDeg, tiltDeg)
                }
            }
            if (sajdasObservedInCycle >= 2) {
                hadSeatedJalsaAfterSajda2 = true
                // Never advance the standing transition timer while thigh remains horizontal in Tashahhud.
                uprightAfterSajda2SinceMs = -1L
            }
            return Posture.JALSA
        }
        lastTrouserSeated = false

        val isStandingRecover = tiltDeg <= 25.5f ||
            (sajdasObservedInCycle >= 1 && tiltDeg <= 35f && (!hasBaroNow || baroDropMeters < 0.30f) && abs(accelAlongGravity) >= STAND_UP_VERTICAL_ACCEL_THRESHOLD)
        if (isStandingRecover) {
            if (inSajdaNow) {
                inSajdaNow = false
                if (sajdasObservedInCycle == 1) {
                    sajda1ExitedAtMs = nowMs
                }
            }
            if (abs(accelAlongGravity) >= STAND_UP_VERTICAL_ACCEL_THRESHOLD || smoothedGyroMag >= STAND_UP_GYRO_THRESHOLD) {
                postSajda2RiseSeen = true
            }
            val baroRecoveredOrAbsent = !hasBaroNow || baroDropMeters < 0.35f || postSajda2RiseSeen
            if (sajdasObservedInCycle >= 2) {
                if (hadSeatedJalsaAfterSajda2 && baroRecoveredOrAbsent) {
                    sajdasObservedInCycle = 0
                    sajda1ExitedAtMs = -1L
                    uprightAfterSajda2SinceMs = -1L
                    hadSeatedJalsaAfterSajda2 = false
                    postSajda2RiseSeen = false
                    trouserSajdaAnchorTiltDeg = -1f
                    trouserJalsaPeakTiltDeg = -1f
                    trouserSajda2CalmDropSinceMs = -1L
                    return Posture.QIYAM
                }
                if (uprightAfterSajda2SinceMs < 0L) {
                    uprightAfterSajda2SinceMs = nowMs
                    return Posture.JALSA
                } else if (nowMs - uprightAfterSajda2SinceMs < POST_SAJDA2_HANDOFF_MS || !baroRecoveredOrAbsent) {
                    return Posture.JALSA
                } else {
                    sajdasObservedInCycle = 0
                    sajda1ExitedAtMs = -1L
                    uprightAfterSajda2SinceMs = -1L
                    postSajda2RiseSeen = false
                    trouserSajdaAnchorTiltDeg = -1f
                    trouserJalsaPeakTiltDeg = -1f
                    trouserSajda2CalmDropSinceMs = -1L
                    return Posture.QIYAM
                }
            }
            sajdasObservedInCycle = 0
            sajda1ExitedAtMs = -1L
            postSajda2RiseSeen = false
            trouserSajdaAnchorTiltDeg = -1f
            trouserJalsaPeakTiltDeg = -1f
            trouserSajda2CalmDropSinceMs = -1L
            return Posture.QIYAM
        }

        if (tiltDeg in 26f..37f && sajdasObservedInCycle == 0) {
            return Posture.RUKU
        }

        return Posture.UNKNOWN
    }

    private fun processPrayerMat(
        snapshot: SensorSnapshot,
        smoothedG: Vec3,
        linMag: Float,
        gyroMag: Float,
        nowMs: Long,
    ): Posture {
        val health = snapshot.health
        val activeSensors = health.usableCount
        val warning = health.warningForMode(mode)
        val blocked = health.isModeBlocked(mode)

        if (blocked) {
            matNearSinceMs = -1L
            matInShadowDip = false
            status = SensorEngineStatus(
                mode = mode,
                isCalibrated = false,
                calibrationEpoch = calibrationEpoch,
                calibrationProgress = 0f,
                motionEnergy = smoothedLinMag,
                isMatFlatAndStill = false,
                activeSensorCount = activeSensors,
                sensorHealth = health,
                healthWarning = warning,
                isModeBlocked = true,
                statusHint = warning ?: HINT_MAT_UNAVAILABLE,
                signalQuality = 0f,
            )
            return Posture.UNKNOWN
        }

        val isFlat = smoothedG.z >= 8.2f && hypot(smoothedG.x, smoothedG.y) <= 4.6f
        val isStill = smoothedLinMag < 1.2f && smoothedGyroMag < 0.65f

        if (!isFlat || !isStill) {
            matNearSinceMs = -1L
            matInShadowDip = false
            status = SensorEngineStatus(
                mode = mode,
                isCalibrated = false,
                calibrationEpoch = calibrationEpoch,
                calibrationProgress = 0f,
                motionEnergy = smoothedLinMag,
                isMatFlatAndStill = false,
                activeSensorCount = activeSensors,
                sensorHealth = health,
                healthWarning = warning,
                statusHint = if (!isFlat) HINT_MAT_PLACE_FLAT else HINT_MAT_KEEP_STILL,
                signalQuality = 0f,
            )
            return Posture.UNKNOWN
        }

        if (!matCalibratedOnce) {
            matCalibratedOnce = true
            calibrationEpoch += 1
        }

        // Capture room ambient light baseline while clear — never fold a deep shadow (< 65% of
        // established baseline) into the ambient room baseline on light-only devices.
        val lux = snapshot.lightLux
        val currentBase = baselineRoomLux
        val looksUnshaded = currentBase == null || lightSamples < 8 || lux == null || lux >= currentBase * 0.65f
        if (snapshot.proximityNear != true && lux != null && lux > 5f && looksUnshaded && lightSamples < 25) {
            lightSum += lux
            lightSamples++
            baselineRoomLux = lightSum / lightSamples
        }

        // Multi-sensor Prayer Mat fusion:
        // Combines proximity sensor + calibrated ambient light gradual shadow-dip curve (with hysteresis)
        // + subtle flat-mat floor tremor cue so neither flaky proximity nor bright overhead lights stall counting.
        val hasProx = snapshot.proximityNear != null
        val nearByProx = snapshot.proximityNear == true
        val prevLux = lastMatLux
        if (lux != null) lastMatLux = lux
        val baseLux = baselineRoomLux
        val hasLuxCurve = lux != null && baseLux != null && baseLux >= 15f
        val shadowStable = prevLux == null || lux == null || baseLux == null ||
            abs(lux - prevLux) <= (baseLux * 0.28f).coerceAtLeast(15f)

        val enterShadowRatio = if (hasProx) 0.34f else 0.38f
        val exitShadowRatio = 0.62f
        val deepShadowDip = lux != null && baseLux != null && baseLux >= 15f && shadowStable && (
            if (matInShadowDip) lux < baseLux * exitShadowRatio
            else lux < baseLux * enterShadowRatio
            )
        // Gradual approach shadow (forehead 6-10cm above phone when case lip blocks binary proximity)
        val moderateCorroboratedShadow = lux != null && baseLux != null && baseLux >= 15f && shadowStable &&
            lux < baseLux * 0.48f &&
            (linMag >= 0.05f || gyroMag >= 0.02f || matInShadowDip)
        val nearByShadow = deepShadowDip || moderateCorroboratedShadow
        matInShadowDip = nearByShadow

        val isNear = nearByProx || nearByShadow

        // Compute multi-sensor mat confidence (0.55..1.0)
        val matQuality = when {
            nearByProx && nearByShadow -> 1.0f
            nearByProx -> if (hasLuxCurve) 0.90f else 0.85f
            nearByShadow -> if (!hasProx) 0.82f else 0.78f
            hasProx && hasLuxCurve -> 0.95f
            else -> 0.82f
        }

        status = SensorEngineStatus(
            mode = mode,
            isCalibrated = true,
            calibrationEpoch = calibrationEpoch,
            calibrationProgress = 1f,
            motionEnergy = smoothedLinMag,
            isMatFlatAndStill = true,
            isPhoneEnclosed = isNear,
            activeSensorCount = activeSensors,
            sensorHealth = health,
            healthWarning = warning,
            statusHint = if (isNear) HINT_MAT_SAJDA else HINT_MAT_READY,
            signalQuality = matQuality,
        )

        if (isNear) {
            if (matNearSinceMs < 0L) matNearSinceMs = nowMs
            val nearHeldMs = (nowMs - matNearSinceMs).coerceAtLeast(0L)
            // Reject ultra-brief hand-wave / shadow blips before wobbling the stabilizer
            if (!matInSajda && nearHeldMs < MAT_NEAR_DEGLITCH_MS) {
                return if (matSajdaCount == 0) Posture.QIYAM else Posture.JALSA
            }
            val requiredConfirmMs = when {
                nearByProx && nearByShadow -> sajdaConfirmHoldMs
                nearByProx -> sajdaConfirmHoldMs
                else -> sajdaConfirmHoldMs + 150L
            }
            val clearGapSatisfied = matSajdaCount != 1 ||
                matSajda1ExitedAtMs < 0L ||
                (nowMs - matSajda1ExitedAtMs) >= MIN_SAJDA_TO_SAJDA_GAP_MS
            if (!matInSajda && clearGapSatisfied && nearHeldMs >= requiredConfirmMs) {
                matInSajda = true
                matSajdaCount = (matSajdaCount + 1).coerceAtMost(2)
                matClearAfterSajda2SinceMs = -1L
                matSeatedShadowSeen = false
            }
            return Posture.SAJDA
        } else {
            matNearSinceMs = -1L
            if (matInSajda) {
                matInSajda = false
                if (matSajdaCount == 1) {
                    matSajda1ExitedAtMs = nowMs
                }
            }
            return when {
                matSajdaCount == 0 -> Posture.QIYAM
                matSajdaCount == 1 -> Posture.JALSA
                else -> {
                    if (matClearAfterSajda2SinceMs < 0L) {
                        matClearAfterSajda2SinceMs = nowMs
                        matSeatedShadowSeen = false
                        Posture.JALSA
                    } else {
                        val clearElapsed = (nowMs - matClearAfterSajda2SinceMs).coerceAtLeast(0L)
                        val seatedPartialShadow = lux != null && baseLux != null && baseLux >= 15f && lux < baseLux * 0.82f
                        if (seatedPartialShadow) {
                            matSeatedShadowSeen = true
                        }
                        // Hold JALSA cleanly through full 20-60s+ Tashahhud recitations even in bright
                        // or side-lit rooms (no premature 6s auto-flip!). Transition back to QIYAM only
                        // when genuine standing recovery is observed:
                        // 1) Floor/mat push-off tremor pulse (linMag >= 0.14 or gyroMag >= 0.06) after >= 1.5s clear
                        // 2) Seated partial shadow lifting back to bright room baseline (>= 92% lux) after >= 1.5s
                        val matStandUpTremor = (linMag >= MAT_STANDUP_TREMOR_LIN || gyroMag >= MAT_STANDUP_TREMOR_GYRO) &&
                            !seatedPartialShadow
                        val shadowRecoveredToStanding = matSeatedShadowSeen &&
                            lux != null && baseLux != null && baseLux >= 15f && lux >= baseLux * 0.92f
                        if (clearElapsed >= MAT_MIN_CLEAR_BEFORE_STANDUP_MS &&
                            (matStandUpTremor || shadowRecoveredToStanding)
                        ) {
                            matSajdaCount = 0
                            matSajda1ExitedAtMs = -1L
                            matClearAfterSajda2SinceMs = -1L
                            matSeatedShadowSeen = false
                            Posture.QIYAM
                        } else {
                            Posture.JALSA
                        }
                    }
                }
            }
        }
    }

    companion object {
        /** Brief settle delay after pocket entry so gravity EMA converges before averaging re-anchor baseline. */
        private const val POCKET_REANCHOR_SETTLE_MS = 200L
        /** Steady hold inside pocket before re-anchoring an outside-pocket initial baseline. */
        private const val POCKET_REANCHOR_HOLD_MS = 600L
        /** Relative thigh angle drop from seated Jalsa peak required to enter floor-cued deep horizontal Sajda 2. */
        private const val DEEP_SAJDA_REL_DROP_DEG = 10f
        /** Larger relative thigh angle drop from seated Jalsa peak for calm / non-barometer Sajda 2 fallback. */
        private const val DEEP_SAJDA_CALM_DROP_DEG = 15f
        /** Sustained downward hold duration confirming calm / non-barometer deep horizontal Sajda 2. */
        private const val DEEP_SAJDA_CALM_HOLD_MS = 700L
        /** Subtle downward vertical acceleration corroborating a calm deep-thigh Sajda 2 descent. */
        private const val GENTLE_DOWNWARD_CUE_ACCEL = 0.45f
        /** Rolling window carrying the initial gentle downward descent cue across gravity EMA settling. */
        private const val GENTLE_DOWNWARD_CUE_WINDOW_MS = 1_800L
        /** Hold margin above Sajda 1 anchor tilt before exiting a deep horizontal Sajda into seated Jalsa. */
        private const val DEEP_SAJDA_HOLD_MARGIN_DEG = 7f
        /** Standing Qiyam fabric-drift adaptation band, calm motion ceilings, and gentle blend cadence. */
        private const val STANDING_DRIFT_MIN_DEG = 8f
        private const val STANDING_DRIFT_MAX_DEG = 24f
        private const val STANDING_DRIFT_MAX_GYRO = 0.12f
        private const val STANDING_DRIFT_MAX_LIN = 0.22f
        private const val STANDING_DRIFT_MAX_BARO_DROP = 0.20f
        private const val STANDING_DRIFT_HOLD_MS = 4_000L
        private const val STANDING_DRIFT_BLEND_INTERVAL_MS = 500L
        private const val STANDING_DRIFT_KEEP_WEIGHT = 0.98f
        private const val STANDING_DRIFT_BLEND_WEIGHT = 0.02f
        /** Minimum clear/upright recovery between Sajda 1 exit and Sajda 2 confirmation. */
        private const val MIN_SAJDA_TO_SAJDA_GAP_MS = 500L
        /** Sustained vertical lift duration confirming full standing up from a single bend (shoe tie / Tilawah). */
        private const val SINGLE_BEND_SUSTAINED_RISE_MS = 300L
        /** Brief JALSA completion handoff after Sajda 2 when physical stand-up is confirmed. */
        private const val POST_SAJDA2_HANDOFF_MS = 850L
        /** Vertical linear acceleration magnitude indicating genuine standing up from Tashahhud/Sajda. */
        private const val STAND_UP_VERTICAL_ACCEL_THRESHOLD = 0.85f
        /** Deliberate torso pitch/rise gyro rate indicating standing up from Tashahhud. */
        private const val STAND_UP_GYRO_THRESHOLD = 0.50f
        /** Minimum near dwell on Prayer Mat before emitting SAJDA (filters quick hand waves). */
        private const val MAT_NEAR_DEGLITCH_MS = 180L
        /** Minimum clear duration after Sajda 2 before stand-up recovery cues can arm QIYAM on Prayer Mat. */
        private const val MAT_MIN_CLEAR_BEFORE_STANDUP_MS = 1_500L
        /** Subtle mat floor/fabric push-off tremor indicating standing up from Prayer Mat. */
        private const val MAT_STANDUP_TREMOR_LIN = 0.14f
        private const val MAT_STANDUP_TREMOR_GYRO = 0.06f

        private const val HINT_MOTION_UNAVAILABLE = "Required motion sensor unavailable"
        private const val HINT_PLACE_IN_POCKET = "Place phone in pocket & stand still (Qiyam)"
        private const val HINT_CALIBRATED_READY = "Calibrated ✓ Safe to lock screen & pray"
        private const val HINT_CALIBRATING_QIYAM = "Calibrating upright Qiyam…"
        private const val HINT_REANCHORED_READY = "Pocket baseline re-anchored ✓"
        private const val HINT_WALKING_WAIT = "Movement detected — waiting to settle"
        private const val HINT_IN_POCKET_ACTIVE = "In Pocket • Tracking active"
        private const val HINT_TRACKING_ACTIVE = "Sensors live • Tracking active"
        private const val HINT_MAT_UNAVAILABLE = "Required Prayer Mat sensors unavailable"
        private const val HINT_MAT_PLACE_FLAT = "Place phone flat face-up at top of prayer mat"
        private const val HINT_MAT_KEEP_STILL = "Keep phone still on prayer mat"
        private const val HINT_MAT_SAJDA = "Prostration detected over mat ✓"
        private const val HINT_MAT_READY = "Mat ready — prostrate over top of phone"
    }
}
