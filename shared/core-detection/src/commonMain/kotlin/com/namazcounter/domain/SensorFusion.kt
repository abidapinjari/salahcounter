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
        get() = listOf(
            hasGravity,
            hasLinearAcceleration,
            hasGyroscope,
            hasRotationVector,
            hasProximity,
            hasLight,
            hasBarometer,
        ).count { it }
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
        get() = listOf(
            gravity,
            linearAcceleration,
            gyroscope,
            rotationVector,
            proximity,
            light,
            barometer,
        ).count { it.isUsable }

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
                "Proximity & Light sensors unavailable — Prayer Mat Mode requires at least one"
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

    fun reset() {
        baselineRoomLux = null
        luxSamples = 0
        luxSum = 0f
        lastMotionSpikeMs = -1L
        lastLivingMotionMs = -1L
        enclosedSinceMs = -1L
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
        val signals = mutableListOf<String>()

        // Signal 1: Proximity sensor (skin / cloth directly against device) — weight 0.36
        if (snapshot.proximityNear != null) {
            availableWeight += 0.36f
            if (snapshot.proximityNear) {
                weightedScore += 0.36f
                signals += "Proximity Near"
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
                    signals += if (sharpDrop) "Darkness Drop (${lux.toInt()} lx)" else "Dark (${lux.toInt()} lx)"
                }
                lux < 30f -> {
                    weightedScore += 0.14f
                    signals += "Dim (${lux.toInt()} lx)"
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
                    signals += "Pocket Angle"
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
                signals += "Body Motion"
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
                signals += "Insertion Gesture"
            }
        }

        // Optional bonus signal when Camera Mode observes an occluded / dark camera frame simultaneously
        var normalized = if (availableWeight > 0.01f) (weightedScore / availableWeight) else 0f
        if (cameraOccluded && signals.isNotEmpty()) {
            normalized = (normalized + 0.14f).coerceAtMost(1f)
            signals += "Lens Occluded"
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
            signals.size >= 2 &&
            normalized >= 0.68f

        if (isInPocket) {
            if (enclosedSinceMs < 0L) enclosedSinceMs = now
        } else {
            enclosedSinceMs = -1L
        }

        val pct = (normalized * 100f).toInt().coerceIn(0, 100)
        val summary = when {
            isInPocket -> "In Pocket ($pct% • ${signals.take(3).joinToString(" + ")})"
            signals.isNotEmpty() -> "Not in pocket ($pct% • ${signals.take(2).joinToString(", ")})"
            else -> "Open / Handheld"
        }

        latest = PocketDetectionResult(
            isInPocket = isInPocket,
            confidence = normalized.coerceIn(0f, 1f),
            matchedSignals = signals,
            summary = summary,
        )
        return latest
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
        return recompute(nowMs, approachActive = true)
    }

    /**
     * Evaluates the live MediaPipe pose frame to detect if the worshipper walked close to the screen
     * to check their count (rapid body enlargement or crowding the lens with truncated feet).
     */
    fun onPoseFrame(frame: PoseFrame?, nowMs: Long): CameraGuardState {
        var crowdingScreen = false
        if (frame != null && frame.landmarks.size >= PoseIndex.COUNT) {
            val visible = frame.landmarks.filter { it.visibility >= PersonFittingDetector.MIN_VISIBILITY }
            if (visible.size >= 4) {
                lastPoseVisibleAt = nowMs
                val minX = visible.minOf { it.x }
                val maxX = visible.maxOf { it.x }
                val minY = visible.minOf { it.y }
                val maxY = visible.maxOf { it.y }
                val spanX = maxX - minX
                val spanY = maxY - minY

                val torso = computeTorsoSize(frame)
                val anklesVisible = (frame[PoseIndex.LEFT_ANKLE]?.visibility ?: 0f) >= PersonFittingDetector.MIN_VISIBILITY ||
                    (frame[PoseIndex.RIGHT_ANKLE]?.visibility ?: 0f) >= PersonFittingDetector.MIN_VISIBILITY

                // Signal 1: Body fills nearly the entire camera frame (>91% width or height)
                val extremeSpan = spanX > 0.91f || spanY > 0.92f

                // Signal 2: Large close-up torso looming in front of lens without ankles in view
                val closeUpTorso = torso > 0.45f && !anklesVisible

                // Signal 3: Rapid approach surge (+45% torso growth within 900ms while crowding top/bottom edge)
                val rapidApproach = lastBaselineTorso > 0.08f &&
                    lastTorsoSampleAt >= 0L &&
                    torso > lastBaselineTorso * 1.45f &&
                    (nowMs - lastTorsoSampleAt) <= 900L &&
                    (minY < 0.08f || !anklesVisible)

                crowdingScreen = extremeSpan || closeUpTorso || rapidApproach

                if (!crowdingScreen && torso in 0.08f..0.40f) {
                    // Gently adapt baseline torso size during normal ~1.5m framing
                    lastBaselineTorso = if (lastBaselineTorso <= 0f) torso else (lastBaselineTorso * 0.85f + torso * 0.15f)
                    lastTorsoSampleAt = nowMs
                }
            }
        }

        if (crowdingScreen) {
            lastApproachAt = nowMs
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

    private fun computeTorsoSize(frame: PoseFrame): Float {
        val sh = mid(frame[PoseIndex.LEFT_SHOULDER], frame[PoseIndex.RIGHT_SHOULDER]) ?: return 0f
        val hip = mid(frame[PoseIndex.LEFT_HIP], frame[PoseIndex.RIGHT_HIP]) ?: return 0f
        return hypot(hip.first - sh.first, hip.second - sh.second)
    }

    private fun mid(a: Landmark?, b: Landmark?): Pair<Float, Float>? {
        val ok = listOfNotNull(a, b).filter { it.visibility >= PersonFittingDetector.MIN_VISIBILITY }
        if (ok.isEmpty()) return null
        return ok.map { it.x }.average().toFloat() to ok.map { it.y }.average().toFloat()
    }
}

/** Calibration, multi-signal pocket assessment, health diagnostics, and live telemetry state. */
data class SensorEngineStatus(
    val mode: TrackingMode = TrackingMode.CAMERA,
    val isCalibrated: Boolean = false,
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

    // Cycle memory to cleanly separate upright Jalsa from standing Qiyam without requiring a barometer
    private var sajdasObservedInCycle = 0
    private var inSajdaNow = false
    private var sajdaSinceMs = -1L
    private var uprightAfterSajda2SinceMs = -1L
    private var lastDownwardImpulseAt = -1L

    // Prayer Mat mode state
    private var matNearSinceMs = -1L
    private var matInSajda = false
    private var matSajdaCount = 0
    private var matClearAfterSajda2SinceMs = -1L

    var status: SensorEngineStatus = SensorEngineStatus(mode = mode)
        private set

    fun reset() {
        calibrationStartMs = -1L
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
        uprightAfterSajda2SinceMs = -1L
        lastDownwardImpulseAt = -1L
        matNearSinceMs = -1L
        matInSajda = false
        matSajdaCount = 0
        matClearAfterSajda2SinceMs = -1L
        status = SensorEngineStatus(mode = mode)
    }

    /** Processes one [SensorSnapshot] and returns the raw inferred [Posture]. */
    fun process(snapshot: SensorSnapshot): Posture {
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
        lastSampleMs = now

        return when (mode) {
            TrackingMode.PRAYER_MAT -> processPrayerMat(snapshot, g, now)
            TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER -> processPocket(snapshot, g, linMag, gyroMag, now)
            TrackingMode.CAMERA -> Posture.UNKNOWN
        }
    }

    private fun processPocket(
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
        val pocket = pocketDetector.evaluate(snapshot)

        if (blocked) {
            status = SensorEngineStatus(
                mode = mode,
                isCalibrated = false,
                calibrationProgress = 0f,
                motionEnergy = smoothedLinMag,
                isPhoneEnclosed = pocket.isInPocket,
                pocketDetection = pocket,
                activeSensorCount = activeSensors,
                sensorHealth = health,
                healthWarning = warning,
                isModeBlocked = true,
                statusHint = warning ?: "Required motion sensor unavailable",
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
                    calibrationProgress = 0f,
                    motionEnergy = smoothedLinMag,
                    isPhoneEnclosed = pocket.isInPocket,
                    pocketDetection = pocket,
                    activeSensorCount = activeSensors,
                    sensorHealth = health,
                    healthWarning = warning,
                    statusHint = "Place phone in pocket & stand still (Qiyam)",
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
                status = SensorEngineStatus(
                    mode = mode,
                    isCalibrated = true,
                    calibrationProgress = 1f,
                    isPhoneEnclosed = pocket.isInPocket,
                    pocketDetection = pocket,
                    activeSensorCount = activeSensors,
                    sensorHealth = health,
                    healthWarning = warning,
                    statusHint = "Calibrated ✓ Safe to lock screen & pray",
                )
                return Posture.QIYAM
            }

            status = SensorEngineStatus(
                mode = mode,
                isCalibrated = false,
                calibrationProgress = progress,
                motionEnergy = smoothedLinMag,
                isPhoneEnclosed = pocket.isInPocket,
                pocketDetection = pocket,
                activeSensorCount = activeSensors,
                sensorHealth = health,
                healthWarning = warning,
                statusHint = "Calibrating upright Qiyam…",
            )
            return Posture.UNKNOWN
        }

        // 2. Compute fused biomechanical features
        val tiltDeg = smoothedG.angleDegreesTo(baseG)
        // World-vertical acceleration along calibrated gravity vector (positive = accelerating downward)
        val accelAlongGravity = snapshot.linearAccel.dot(baseG)
        if (accelAlongGravity > 1.8f) {
            lastDownwardImpulseAt = nowMs
        }
        val recentDownwardDrop = lastDownwardImpulseAt >= 0L && (nowMs - lastDownwardImpulseAt) <= 3500L

        // Optional barometric altitude drop (at sea level, +0.12 hPa ≈ 1 meter lower).
        // If the slow environmental barometer emits its first reading after calibration, latch it while upright.
        if (baselinePressureHpa == null && snapshot.pressureHpa != null && tiltDeg <= 20f && smoothedLinMag < 1.2f) {
            baselinePressureHpa = snapshot.pressureHpa
        }
        val baroDropMeters = if (snapshot.pressureHpa != null && baselinePressureHpa != null) {
            ((snapshot.pressureHpa - baselinePressureHpa!!) / 0.12f).coerceIn(-2f, 3f)
        } else {
            0f
        }

        // 3. Walking / heavy fidgeting rejection gate
        val walkingRejected = smoothedLinMag > 2.2f || smoothedGyroMag > 2.4f
        if (walkingRejected) {
            status = SensorEngineStatus(
                mode = mode,
                isCalibrated = true,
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
                statusHint = "Movement detected — waiting to settle",
            )
            return Posture.UNKNOWN
        }

        val posture = if (mode == TrackingMode.POCKET_CHEST) {
            classifyChestPocket(tiltDeg, baroDropMeters, recentDownwardDrop, nowMs)
        } else {
            classifyTrouserPocket(tiltDeg, baroDropMeters, nowMs)
        }

        status = SensorEngineStatus(
            mode = mode,
            isCalibrated = true,
            calibrationProgress = 1f,
            tiltFromBaselineDeg = tiltDeg,
            motionEnergy = smoothedLinMag,
            baroDropMeters = baroDropMeters,
            isWalkingRejected = false,
            isPhoneEnclosed = pocket.isInPocket,
            pocketDetection = pocket,
            activeSensorCount = activeSensors,
            sensorHealth = health,
            healthWarning = warning,
            statusHint = "${pocket.summary} • ${tiltDeg.toInt()}° tilt",
        )
        return posture
    }

    private fun classifyChestPocket(
        tiltDeg: Float,
        baroDropMeters: Float,
        recentDownwardDrop: Boolean,
        nowMs: Long,
    ): Posture {
        val isSajda = tiltDeg >= 100f ||
            (tiltDeg >= 85f && baroDropMeters >= 0.45f) ||
            (tiltDeg >= 93f && recentDownwardDrop)

        if (isSajda) {
            if (sajdaSinceMs < 0L) sajdaSinceMs = nowMs
            if (!inSajdaNow && (nowMs - sajdaSinceMs) >= sajdaConfirmHoldMs) {
                inSajdaNow = true
                sajdasObservedInCycle = (sajdasObservedInCycle + 1).coerceAtMost(2)
                uprightAfterSajda2SinceMs = -1L
            }
            return Posture.SAJDA
        }
        sajdaSinceMs = -1L

        val isUpright = tiltDeg <= 32f
        if (isUpright) {
            if (inSajdaNow) {
                inSajdaNow = false
            }
            return when {
                sajdasObservedInCycle == 1 -> Posture.JALSA
                sajdasObservedInCycle >= 2 -> {
                    // Emit JALSA first so RakatCounter cleanly completes the rakat, then re-arm QIYAM
                    if (uprightAfterSajda2SinceMs < 0L) {
                        uprightAfterSajda2SinceMs = nowMs
                        Posture.JALSA
                    } else if (nowMs - uprightAfterSajda2SinceMs < 1100L || baroDropMeters >= 0.35f) {
                        Posture.JALSA
                    } else {
                        sajdasObservedInCycle = 0
                        uprightAfterSajda2SinceMs = -1L
                        Posture.QIYAM
                    }
                }
                else -> Posture.QIYAM
            }
        }

        // Bowing range (~46°..92°) when standing (not mid-sajda cycle)
        if (tiltDeg in 46f..92f && sajdasObservedInCycle == 0) {
            return Posture.RUKU
        }

        return Posture.UNKNOWN
    }

    private fun classifyTrouserPocket(
        tiltDeg: Float,
        baroDropMeters: Float,
        nowMs: Long,
    ): Posture {
        // In a trouser pocket:
        // - Standing Qiyam: thigh vertical (<= 22°)
        // - Ruku: slight thigh angle (~23°..38°) before prostration
        // - Sajda (kneeling, hips lifted): thigh angled (~42°..72° or >= 112°, boosted by baro drop)
        // - Jalsa (sitting flat on heels): thigh horizontal (~76°..110°)
        val isSajda = (tiltDeg in 42f..72f) ||
            tiltDeg >= 112f ||
            (baroDropMeters >= 0.45f && tiltDeg in 38f..74f)

        if (isSajda) {
            if (sajdaSinceMs < 0L) sajdaSinceMs = nowMs
            if (!inSajdaNow && (nowMs - sajdaSinceMs) >= sajdaConfirmHoldMs) {
                inSajdaNow = true
                sajdasObservedInCycle = (sajdasObservedInCycle + 1).coerceAtMost(2)
                uprightAfterSajda2SinceMs = -1L
            }
            return Posture.SAJDA
        }
        sajdaSinceMs = -1L

        if (tiltDeg in 76f..110f) {
            if (inSajdaNow) inSajdaNow = false
            if (sajdasObservedInCycle >= 2 && uprightAfterSajda2SinceMs < 0L) {
                uprightAfterSajda2SinceMs = nowMs
            }
            return Posture.JALSA
        }

        if (tiltDeg <= 22f) {
            if (inSajdaNow) inSajdaNow = false
            if (sajdasObservedInCycle >= 2) {
                // Brief Jalsa transition so RakatCounter completes cleanly before arming Qiyam for next rakat
                if (uprightAfterSajda2SinceMs < 0L) {
                    uprightAfterSajda2SinceMs = nowMs
                    return Posture.JALSA
                } else if (nowMs - uprightAfterSajda2SinceMs < 1000L) {
                    return Posture.JALSA
                } else {
                    sajdasObservedInCycle = 0
                    uprightAfterSajda2SinceMs = -1L
                    return Posture.QIYAM
                }
            }
            sajdasObservedInCycle = 0
            return Posture.QIYAM
        }

        if (tiltDeg in 23f..38f && sajdasObservedInCycle == 0) {
            return Posture.RUKU
        }

        return Posture.UNKNOWN
    }

    private fun processPrayerMat(
        snapshot: SensorSnapshot,
        smoothedG: Vec3,
        nowMs: Long,
    ): Posture {
        val health = snapshot.health
        val activeSensors = health.usableCount
        val warning = health.warningForMode(mode)
        val blocked = health.isModeBlocked(mode)

        if (blocked) {
            matNearSinceMs = -1L
            status = SensorEngineStatus(
                mode = mode,
                isCalibrated = false,
                calibrationProgress = 0f,
                motionEnergy = smoothedLinMag,
                isMatFlatAndStill = false,
                activeSensorCount = activeSensors,
                sensorHealth = health,
                healthWarning = warning,
                isModeBlocked = true,
                statusHint = warning ?: "Required Prayer Mat sensors unavailable",
            )
            return Posture.UNKNOWN
        }

        val isFlat = smoothedG.z >= 8.2f && hypot(smoothedG.x, smoothedG.y) <= 4.6f
        val isStill = smoothedLinMag < 1.2f && smoothedGyroMag < 0.65f

        if (!isFlat || !isStill) {
            matNearSinceMs = -1L
            status = SensorEngineStatus(
                mode = mode,
                isCalibrated = false,
                calibrationProgress = 0f,
                motionEnergy = smoothedLinMag,
                isMatFlatAndStill = false,
                activeSensorCount = activeSensors,
                sensorHealth = health,
                healthWarning = warning,
                statusHint = if (!isFlat) "Place phone flat face-up at top of prayer mat" else "Keep phone still on prayer mat",
            )
            return Posture.UNKNOWN
        }

        // Capture room ambient light baseline while clear
        val lux = snapshot.lightLux
        if (snapshot.proximityNear != true && lux != null && lux > 5f && lightSamples < 25) {
            lightSum += lux
            lightSamples++
            baselineRoomLux = lightSum / lightSamples
        }

        // Detect Sajda via proximity sensor (primary) or clear shadow dip if proximity is absent
        val nearByProx = snapshot.proximityNear == true
        val nearByShadow = snapshot.proximityNear == null &&
            lux != null && baselineRoomLux != null && baselineRoomLux!! >= 15f &&
            lux < baselineRoomLux!! * 0.35f
        val isNear = nearByProx || nearByShadow

        status = SensorEngineStatus(
            mode = mode,
            isCalibrated = true,
            calibrationProgress = 1f,
            motionEnergy = smoothedLinMag,
            isMatFlatAndStill = true,
            isPhoneEnclosed = isNear,
            activeSensorCount = activeSensors,
            sensorHealth = health,
            healthWarning = warning,
            statusHint = if (isNear) "Prostration detected over mat ✓" else "Mat ready — prostrate over top of phone",
        )

        if (isNear) {
            if (matNearSinceMs < 0L) matNearSinceMs = nowMs
            if (!matInSajda && (nowMs - matNearSinceMs) >= sajdaConfirmHoldMs) {
                matInSajda = true
                matSajdaCount = (matSajdaCount + 1).coerceAtMost(2)
                matClearAfterSajda2SinceMs = -1L
            }
            return Posture.SAJDA
        } else {
            matNearSinceMs = -1L
            if (matInSajda) {
                matInSajda = false
            }
            return when {
                matSajdaCount == 0 -> Posture.QIYAM
                matSajdaCount == 1 -> Posture.JALSA
                else -> {
                    if (matClearAfterSajda2SinceMs < 0L) {
                        matClearAfterSajda2SinceMs = nowMs
                        Posture.JALSA
                    } else if (nowMs - matClearAfterSajda2SinceMs < 1100L) {
                        Posture.JALSA
                    } else {
                        matSajdaCount = 0
                        matClearAfterSajda2SinceMs = -1L
                        Posture.QIYAM
                    }
                }
            }
        }
    }
}
