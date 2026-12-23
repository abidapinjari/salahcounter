package com.namazcounter.domain.fusion

import com.namazcounter.domain.TrackingMode
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * High-level physical activity state produced by [ActivityGate].
 * Only [STILL] and [PRAYER_MOVE] may advance the prayer state machine.
 */
enum class ActivityState {
    /** Device is stationary and properly placed for the active tracking mode. */
    STILL,
    /** Device is undergoing a clean prayer posture transition within allowed bounds. */
    PRAYER_MOVE,
    /** Brief transient pocket bump (< 400 ms, <= 15 deg orientation shift); does not contaminate cycle. */
    BUMP,
    /** Walking detected via hardware STEP events or 1.4-2.4 Hz acceleration cadence autocorrelation. */
    WALKING,
    /** Phone is being handled, twisted, leaned sideways, or pulled out of pocket. */
    HANDLING,
    /** Phone is out of pocket > 5 s, not flat on prayer mat, or camera guard blocked. */
    NOT_IN_PLACE;

    val allowsStateAdvance: Boolean
        get() = this == STILL || this == PRAYER_MOVE || this == BUMP
}

/**
 * Bitmask reason flags explaining why [ActivityGate] held or contaminated a cycle.
 */
object ActivityGateReason {
    const val NONE: Int = 0
    const val WALK_STEP_DETECTOR: Int = 1 shl 0
    const val WALK_CADENCE_ACF: Int = 1 shl 1
    const val HANDLING_LATERAL_LEAN: Int = 1 shl 2
    const val HANDLING_TWIST: Int = 1 shl 3
    const val HANDLING_POCKET_REMOVED: Int = 1 shl 4
    const val HANDLING_SIG_MOTION: Int = 1 shl 5
    const val NOT_IN_PLACE_POCKET: Int = 1 shl 6
    const val NOT_IN_PLACE_MAT_TILT: Int = 1 shl 7
    const val NOT_IN_PLACE_CAMERA_GUARD: Int = 1 shl 8
    const val POCKET_BUMP: Int = 1 shl 9
}

/**
 * Reusable output updated in-place by [ActivityGate.step].
 *
 * Units: cadence peak in `[0, 1]`, timestamps/durations in `ms`.
 * Frame: device/body/world activity classification.
 */
class ActivityGateStatus {
    var state: ActivityState = ActivityState.STILL
    var reasonBits: Int = ActivityGateReason.NONE
    var cadencePeakAcf: Float = 0f
    var stepsInWindow: Int = 0
    var blockingDurationMs: Long = 0L
    var cycleContaminated: Boolean = false
    var isPocketEnclosed: Boolean = true

    fun reset() {
        state = ActivityState.STILL
        reasonBits = ActivityGateReason.NONE
        cadencePeakAcf = 0f
        stepsInWindow = 0
        blockingDurationMs = 0L
        cycleContaminated = false
        isPocketEnclosed = true
    }
}

/**
 * Gates the prayer state machine against non-prayer activities: walking (STEP_DETECTOR +
 * 1.4-2.4 Hz cadence autocorrelation fallback), phone handling (lateral lean, twist, pocket
 * removal, significant motion + gyro), and out-of-place conditions.
 *
 * Marks the active rakat cycle contaminated if any blocking state persists longer than
 * `config.contaminateMs` (default 1.5 s).
 *
 * Units: angular rates in `rad/s`, angles in `deg`, acceleration in `m/s²`, time in `ms`, frequency in `Hz`.
 * Frame: uses device-frame accel/gyro/gravity and body-frame [BodyAngles].
 *
 * Zero heap allocations on the hot `step(...)` path.
 */
class ActivityGate(
    private val config: FusionConfig = FusionConfig.DEFAULT,
) {
    // 4-second circular buffer of (|accel| - g) at motionRateHz (200 samples @ 50 Hz)
    private val cadenceWindowSamples: Int = ((config.walkStepWindowMs / config.frameStepMs).toInt()).coerceIn(50, 400)
    private val accelResidualRing = FloatArray(cadenceWindowSamples)
    private var ringHead: Int = 0
    private var ringCount: Int = 0
    private var framesSinceAcf: Int = 0

    // Lag bounds corresponding to cadenceBandMinHz..cadenceBandMaxHz (1.4..2.4 Hz)
    private val minLag: Int = (config.motionRateHz.toFloat() / config.cadenceBandMaxHz).toInt().coerceAtLeast(4)
    private val maxLag: Int = (config.motionRateHz.toFloat() / config.cadenceBandMinHz).toInt().coerceAtMost(cadenceWindowSamples / 2)

    // Circular buffer of recent hardware STEP timestamps (ms)
    private val stepTimestamps = LongArray(16)
    private var stepHead: Int = 0
    private var stepCount: Int = 0

    // Latched walking hold & blocking timers
    private var lastWalkTriggerMs: Long = Long.MIN_VALUE
    private var lastWalkReasonBit: Int = ActivityGateReason.WALK_CADENCE_ACF
    private var notEnclosedSinceMs: Long = Long.MIN_VALUE
    private var blockingSinceMs: Long = Long.MIN_VALUE
    private var pocketBaselineLux: Float = 8f

    // Transient pocket bump tracker (e.g., keys jingling or light touch in pocket < 400 ms, <= 15 deg)
    private var bumpStartMs: Long = Long.MIN_VALUE
    private var bumpRefFlexDeg: Float = 0f
    private var bumpRefLatDeg: Float = 0f
    private var bumpRefTwistDeg: Float = 0f

    /** Reusable status updated in-place by [step]. */
    val status: ActivityGateStatus = ActivityGateStatus()

    /** Updates baseline pocket ambient lux (e.g., from calibrated profile or initial pocket settle). */
    fun setPocketBaselineLux(lux: Float) {
        pocketBaselineLux = lux.coerceAtLeast(3f)
    }

    /** Clears the per-cycle contamination latch (called at the start of a clean rakat cycle). */
    fun clearCycleContamination() {
        status.cycleContaminated = false
    }

    /**
     * Evaluates activity gating for one uniform-rate [FusedFrame].
     * Allocation-free on the hot path.
     */
    fun step(
        mode: TrackingMode,
        frame: FusedFrame,
        angles: BodyAngles,
        cameraGuardBlocked: Boolean = false,
        inLowPhase: Boolean = false,
    ): ActivityGateStatus {
        val nowMs = frame.timestampMs
        var reasons = ActivityGateReason.NONE

        val rawGyroMag = if (frame.hasGyro && frame.wx.isFinite() && frame.wy.isFinite() && frame.wz.isFinite()) {
            sqrt(frame.wx * frame.wx + frame.wy * frame.wy + frame.wz * frame.wz)
        } else {
            0f
        }
        val gyroMag = if (rawGyroMag.isFinite()) rawGyroMag else 0f
        val rawLinMag = if (frame.hasLinearAccel && frame.linDevX.isFinite() && frame.linDevY.isFinite() && frame.linDevZ.isFinite()) {
            sqrt(frame.linDevX * frame.linDevX + frame.linDevY * frame.linDevY + frame.linDevZ * frame.linDevZ)
        } else {
            0f
        }
        val linMag = if (rawLinMag.isFinite()) rawLinMag else 0f

        // 1. Update walking detectors (STEP_DETECTOR + 4 s cadence autocorrelation).
        // Step events alone MUST NEVER block, cancel, or spoil a rakat once a descent has started;
        // treat the user as WALKING only when NOT in a low phase AND sustained walking rhythm (ACF)
        // agrees with steps (or strong sustained cadence ACF alone when upright).
        if (frame.stepEventsSinceLastFrame > 0) {
            val stepsToAdd = frame.stepEventsSinceLastFrame.coerceAtMost(stepTimestamps.size)
            for (i in 0 until stepsToAdd) {
                stepTimestamps[stepHead] = nowMs
                stepHead = (stepHead + 1) % stepTimestamps.size
                if (stepCount < stepTimestamps.size) stepCount += 1
            }
        }
        val recentSteps = countStepsInWindow(nowMs)
        status.stepsInWindow = recentSteps

        // Push (|accel| - g) into 4 s cadence buffer
        val residual = if (frame.hasAccel) {
            sqrt(frame.ax * frame.ax + frame.ay * frame.ay + frame.az * frame.az) - config.gravityEarthMps2
        } else if (frame.hasLinearAccel) {
            frame.linWorldZ
        } else {
            0f
        }
        accelResidualRing[ringHead] = if (residual.isFinite()) residual else 0f
        ringHead = (ringHead + 1) % cadenceWindowSamples
        if (ringCount < cadenceWindowSamples) ringCount += 1

        // Evaluate autocorrelation at 10 Hz (every 5 frames @ 50 Hz) to keep hot path ultra-fast
        framesSinceAcf += 1
        if (ringCount >= cadenceWindowSamples && framesSinceAcf >= 5) {
            framesSinceAcf = 0
            val peakAcf = computeCadenceAcfPeak()
            status.cadencePeakAcf = peakAcf
        }

        val cadenceAgreed = status.cadencePeakAcf > config.cadenceAcfMin
        val uprightEnough = !inLowPhase && abs(angles.flexionDeg) < 40f
        if (mode.isPocket && uprightEnough && (cadenceAgreed && (recentSteps >= config.walkSteps || status.cadencePeakAcf > config.cadenceAcfMin + 0.12f))) {
            lastWalkTriggerMs = nowMs
            lastWalkReasonBit = if (recentSteps >= config.walkSteps) {
                ActivityGateReason.WALK_STEP_DETECTOR or ActivityGateReason.WALK_CADENCE_ACF
            } else {
                ActivityGateReason.WALK_CADENCE_ACF
            }
            reasons = reasons or lastWalkReasonBit
        } else if (inLowPhase) {
            // Once a descent has started, never hold or spoil the rakat from walking triggers
            lastWalkTriggerMs = Long.MIN_VALUE
        }

        val isWalking = mode.isPocket &&
            !inLowPhase &&
            lastWalkTriggerMs != Long.MIN_VALUE &&
            (nowMs - lastWalkTriggerMs) < config.walkReleaseMs
        if (isWalking && (reasons and (ActivityGateReason.WALK_STEP_DETECTOR or ActivityGateReason.WALK_CADENCE_ACF)) == 0) {
            reasons = reasons or lastWalkReasonBit
        }

        // 2. Pocket enclosure evaluation (only when prox or light hardware is actually present)
        val hasEnclosureSensors = frame.hasProximity || frame.hasLight
        val isEnclosed = if (!mode.isPocket || !hasEnclosureSensors) {
            true
        } else {
            val proxCovered = frame.hasProximity && frame.proximityNear
            val darkLux = frame.hasLight && frame.lightLux <= (pocketBaselineLux * 2.5f).coerceAtLeast(20f)
            proxCovered || darkLux
        }
        status.isPocketEnclosed = isEnclosed

        if (mode.isPocket && hasEnclosureSensors) {
            if (!isEnclosed) {
                if (notEnclosedSinceMs == Long.MIN_VALUE) notEnclosedSinceMs = nowMs
            } else {
                notEnclosedSinceMs = Long.MIN_VALUE
                // Slowly adapt pocket baseline lux while cleanly enclosed
                if (frame.hasLight && frame.lightLux < 30f) {
                    pocketBaselineLux = (pocketBaselineLux * 0.995f + frame.lightLux * 0.005f).coerceAtLeast(3f)
                }
            }
        } else {
            notEnclosedSinceMs = Long.MIN_VALUE
        }

        // 3. HANDLING evaluation
        // Part 4: twist or lateral lean alone while enclosed MUST NOT trigger HANDLING (loose pockets
        // routinely roll/slide 20-90 deg). Require evidence that the phone left the pocket (proximity
        // far or bright lux) together with handling movement (or lack of enclosure sensors + high gyro).
        var isHandling = false
        if (mode.isPocket) {
            val proxFar = !frame.hasProximity || !frame.proximityNear
            val brightLux = frame.hasLight && frame.lightLux > pocketBaselineLux * config.handlingLuxRatio
            val leftPocketEvidence = !isEnclosed && (proxFar || brightLux)
            if (leftPocketEvidence && gyroMag > config.handlingGyro) {
                isHandling = true
                reasons = reasons or ActivityGateReason.HANDLING_POCKET_REMOVED
            }
            val recentSigMotion = frame.lastSignificantMotionMs != Long.MIN_VALUE &&
                (nowMs - frame.lastSignificantMotionMs) in 0L..config.handlingSigMotionWindowMs
            if (leftPocketEvidence && recentSigMotion && gyroMag > config.handlingGyro) {
                isHandling = true
                reasons = reasons or ActivityGateReason.HANDLING_SIG_MOTION
            }
            // Note: lateral lean and twist while enclosed are intentionally treated as loose-pocket
            // slips inside MotionPatternRecognizer rather than HANDLING holds.
        }

        // 4. NOT_IN_PLACE evaluation
        // Never allow a single stuck-far proximity or flickering light sensor alone to block prayer
        // counting while the phone is sitting still in a pocket.
        var isNotInPlace = false
        when (mode) {
            TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER -> {
                val bothEnvPresent = frame.hasProximity && frame.hasLight
                val envStronglyOut = if (bothEnvPresent) {
                    !frame.proximityNear && frame.lightLux > (pocketBaselineLux * config.handlingLuxRatio).coerceAtLeast(30f)
                } else {
                    !isEnclosed && (gyroMag > config.stillGyro || linMag > config.stillLin)
                }
                if (notEnclosedSinceMs != Long.MIN_VALUE &&
                    (nowMs - notEnclosedSinceMs) > config.notInPlaceTimeoutMs &&
                    envStronglyOut
                ) {
                    isNotInPlace = true
                    reasons = reasons or ActivityGateReason.NOT_IN_PLACE_POCKET
                }
            }
            TrackingMode.PRAYER_MAT -> {
                val flatOk = !frame.hasGravity || frame.gz >= config.matFlatMinGravityZ
                val movedHard = gyroMag > config.handlingGyro || linMag > 2.5f
                if (!flatOk || movedHard) {
                    isNotInPlace = true
                    reasons = reasons or ActivityGateReason.NOT_IN_PLACE_MAT_TILT
                }
            }
            TrackingMode.CAMERA -> {
                if (cameraGuardBlocked) {
                    isNotInPlace = true
                    reasons = reasons or ActivityGateReason.NOT_IN_PLACE_CAMERA_GUARD
                }
            }
        }

        // 3b. Transient pocket bump classification (< pocketBumpMaxMs with <= pocketBumpMaxOrientDeg shift while enclosed)
        var isTransientBump = false
        if (mode.isPocket && isEnclosed && !isNotInPlace && !isWalking) {
            val flex = if (angles.flexionDeg.isFinite()) angles.flexionDeg else 0f
            val lat = if (angles.lateralDeg.isFinite()) angles.lateralDeg else 0f
            val twist = if (angles.twistDeg.isFinite()) angles.twistDeg else 0f
            val spikeActive = gyroMag >= config.stillGyro || linMag >= BUMP_LIN_THRESHOLD || isHandling
            if (spikeActive) {
                if (bumpStartMs == Long.MIN_VALUE) {
                    bumpStartMs = nowMs
                    bumpRefFlexDeg = flex
                    bumpRefLatDeg = lat
                    bumpRefTwistDeg = twist
                }
                val bumpElapsed = (nowMs - bumpStartMs).coerceAtLeast(0L)
                val orientShiftDeg = maxOf(
                    abs(flex - bumpRefFlexDeg),
                    abs(lat - bumpRefLatDeg),
                    abs(twist - bumpRefTwistDeg),
                )
                val withinBumpBounds = bumpElapsed < config.pocketBumpMaxMs &&
                    orientShiftDeg <= config.pocketBumpMaxOrientDeg
                val strongImpulse = linMag >= BUMP_LIN_THRESHOLD || gyroMag > config.handlingGyro
                if (withinBumpBounds && strongImpulse && (reasons and ActivityGateReason.HANDLING_POCKET_REMOVED) == 0) {
                    // Brief enclosed impulse without significant orientation shift -> BUMP (not sustained handling)
                    isTransientBump = true
                    isHandling = false
                    reasons = (reasons and ActivityGateReason.HANDLING_SIG_MOTION.inv()) or ActivityGateReason.POCKET_BUMP
                }
            } else {
                bumpStartMs = Long.MIN_VALUE
            }
        } else {
            bumpStartMs = Long.MIN_VALUE
        }

        // 5. Prioritize blocking state over prayer states
        val newState = when {
            isNotInPlace -> ActivityState.NOT_IN_PLACE
            isWalking -> ActivityState.WALKING
            isHandling -> ActivityState.HANDLING
            isTransientBump -> ActivityState.BUMP
            gyroMag < config.stillGyro && linMag < config.stillLin -> ActivityState.STILL
            else -> ActivityState.PRAYER_MOVE
        }

        // 6. Track continuous blocking duration & cycle contamination (> contaminateMs = 1.5 s)
        if (!newState.allowsStateAdvance) {
            if (blockingSinceMs == Long.MIN_VALUE) blockingSinceMs = nowMs
            val blockElapsed = (nowMs - blockingSinceMs).coerceAtLeast(0L)
            status.blockingDurationMs = blockElapsed
            if (blockElapsed > config.contaminateMs) {
                status.cycleContaminated = true
            }
        } else {
            blockingSinceMs = Long.MIN_VALUE
            status.blockingDurationMs = 0L
        }

        status.state = newState
        status.reasonBits = reasons
        return status
    }

    private fun countStepsInWindow(nowMs: Long): Int {
        var c = 0
        for (i in 0 until stepCount) {
            val ts = stepTimestamps[i]
            val age = nowMs - ts
            if (age in 0L..config.walkStepWindowMs) {
                c += 1
            }
        }
        return c
    }

    /**
     * Computes maximum normalized autocorrelation of `(|accel| - g)` across lags corresponding to
     * `config.cadenceBandMinHz..config.cadenceBandMaxHz` (1.4..2.4 Hz) over the 4 s ring buffer.
     * Requires minimum signal RMS (`>= 0.65 m/s²`) so stationary sensor noise never triggers walking.
     */
    private fun computeCadenceAcfPeak(): Float {
        val n = cadenceWindowSamples
        // Compute mean & variance in chronological order without allocating an array
        var sum = 0f
        for (i in 0 until n) sum += accelResidualRing[i]
        val mean = sum / n.toFloat()

        var energy = 0f
        for (i in 0 until n) {
            val d = accelResidualRing[i] - mean
            energy += d * d
        }
        val rms = sqrt(energy / n.toFloat())
        if (rms < 0.65f || energy < 1e-4f) return 0f

        var bestAcf = 0f
        // Start index of oldest sample in ring is ringHead
        val start = ringHead
        for (lag in minLag..maxLag) {
            var num = 0f
            val limit = n - lag
            var idxA = start
            var idxB = start + lag
            if (idxB >= n) idxB -= n
            for (k in 0 until limit) {
                val a = accelResidualRing[idxA] - mean
                val b = accelResidualRing[idxB] - mean
                num += a * b
                idxA += 1
                if (idxA == n) idxA = 0
                idxB += 1
                if (idxB == n) idxB = 0
            }
            // Normalize by full signal energy (biased ACF naturally down-weights high lags & bounds to <= 1)
            val acf = num / energy
            if (acf > bestAcf) bestAcf = acf
        }
        return bestAcf
    }

    fun reset() {
        for (i in accelResidualRing.indices) accelResidualRing[i] = 0f
        ringHead = 0
        ringCount = 0
        framesSinceAcf = 0
        for (i in stepTimestamps.indices) stepTimestamps[i] = Long.MIN_VALUE
        stepHead = 0
        stepCount = 0
        lastWalkTriggerMs = Long.MIN_VALUE
        lastWalkReasonBit = ActivityGateReason.WALK_CADENCE_ACF
        notEnclosedSinceMs = Long.MIN_VALUE
        blockingSinceMs = Long.MIN_VALUE
        bumpStartMs = Long.MIN_VALUE
        bumpRefFlexDeg = 0f
        bumpRefLatDeg = 0f
        bumpRefTwistDeg = 0f
        status.reset()
    }

    companion object {
        private const val TROUSER_ENCLOSED_HANDLING_LEAN_DEG: Float = 48f
        private const val BUMP_LIN_THRESHOLD: Float = 1.2f
    }
}
