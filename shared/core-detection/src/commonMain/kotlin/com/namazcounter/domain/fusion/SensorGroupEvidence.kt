package com.namazcounter.domain.fusion

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Classification of a candidate move segment produced by [SensorGroupEvidence].
 * Zero-allocation pure Kotlin stdlib enum.
 */
enum class MoveEvidenceKind {
    NONE,
    /** Real body posture move supported by >= 2 agreeing groups (or strong vertical-only exception). */
    BODY_MOVE,
    /** Single-group move with insufficient corroboration; lowers confidence and never counts alone. */
    POSSIBLE_MOVE,
    /** Abrupt pocket twist/tilt/roll without vertical body displacement; refreshes reference if quiet. */
    SLIP,
}

/**
 * Hardware-independent sensor quality & freshness snapshot for one frame.
 * Populated in-place with zero heap allocations.
 */
class SensorGroupSnapshot {
    // Per-sensor quality in [0, 1] (0 = missing/stale/unusable)
    var qAccel: Float = 0f
    var qLinAccel: Float = 0f
    var qGyro: Float = 0f
    var qGravity: Float = 0f
    var qRotVec: Float = 0f
    var qBaro: Float = 0f
    var qProx: Float = 0f
    var qLight: Float = 0f
    var qStep: Float = 0f
    var qSigMotion: Float = 0f

    // Per-sensor usable flags
    var hasAccel: Boolean = false
    var hasLinAccel: Boolean = false
    var hasGyro: Boolean = false
    var hasGravity: Boolean = false
    var hasRotVec: Boolean = false
    var hasBaro: Boolean = false
    var hasProx: Boolean = false
    var hasLight: Boolean = false
    var hasStep: Boolean = false
    var hasSigMotion: Boolean = false

    // Per-sensor age (ms)
    var accelAgeMs: Long = Long.MAX_VALUE
    var linAccelAgeMs: Long = Long.MAX_VALUE
    var gyroAgeMs: Long = Long.MAX_VALUE
    var gravityAgeMs: Long = Long.MAX_VALUE
    var rotVecAgeMs: Long = Long.MAX_VALUE
    var baroAgeMs: Long = Long.MAX_VALUE
    var proxAgeMs: Long = Long.MAX_VALUE
    var lightAgeMs: Long = Long.MAX_VALUE

    // Aggregated group qualities in [0, 1]
    var verticalGroupQuality: Float = 0f
    var rotationGroupQuality: Float = 0f
    var environmentGroupQuality: Float = 0f

    var activeSensorCount: Int = 0
    var activeGroupCount: Int = 0

    fun reset() {
        qAccel = 0f; qLinAccel = 0f; qGyro = 0f; qGravity = 0f; qRotVec = 0f
        qBaro = 0f; qProx = 0f; qLight = 0f; qStep = 0f; qSigMotion = 0f
        hasAccel = false; hasLinAccel = false; hasGyro = false; hasGravity = false; hasRotVec = false
        hasBaro = false; hasProx = false; hasLight = false; hasStep = false; hasSigMotion = false
        accelAgeMs = Long.MAX_VALUE; linAccelAgeMs = Long.MAX_VALUE; gyroAgeMs = Long.MAX_VALUE
        gravityAgeMs = Long.MAX_VALUE; rotVecAgeMs = Long.MAX_VALUE; baroAgeMs = Long.MAX_VALUE
        proxAgeMs = Long.MAX_VALUE; lightAgeMs = Long.MAX_VALUE
        verticalGroupQuality = 0f; rotationGroupQuality = 0f; environmentGroupQuality = 0f
        activeSensorCount = 0; activeGroupCount = 0
    }
}

/**
 * Reusable zero-allocation breakdown of the most recent multi-sensor move/decision for UI debug & trace.
 */
class DecisionDebugSummary {
    var moveKind: MoveEvidenceKind = MoveEvidenceKind.NONE
    var vertLogOdds: Float = 0f
    var rotLogOdds: Float = 0f
    var envLogOdds: Float = 0f
    var totalLogOdds: Float = 0f
    var vertScore: Float = 0f
    var rotScore: Float = 0f
    var envScore: Float = 0f
    var agreeingGroups: Int = 0
    var baroDeltaM: Float = 0f
    var baroBonus: Float = 0f
    var standMatchHeight: Boolean = false
    var standMatchTilt: Boolean = false
    var slipFlag: Boolean = false
    var reasonCode: Int = 0

    fun reset() {
        moveKind = MoveEvidenceKind.NONE
        vertLogOdds = 0f; rotLogOdds = 0f; envLogOdds = 0f; totalLogOdds = 0f
        vertScore = 0f; rotScore = 0f; envScore = 0f
        agreeingGroups = 0
        baroDeltaM = 0f; baroBonus = 0f
        standMatchHeight = false; standMatchTilt = false
        slipFlag = false
        reasonCode = 0
    }

    fun copyFrom(other: DecisionDebugSummary) {
        moveKind = other.moveKind
        vertLogOdds = other.vertLogOdds
        rotLogOdds = other.rotLogOdds
        envLogOdds = other.envLogOdds
        totalLogOdds = other.totalLogOdds
        vertScore = other.vertScore
        rotScore = other.rotScore
        envScore = other.envScore
        agreeingGroups = other.agreeingGroups
        baroDeltaM = other.baroDeltaM
        baroBonus = other.baroBonus
        standMatchHeight = other.standMatchHeight
        standMatchTilt = other.standMatchTilt
        slipFlag = other.slipFlag
        reasonCode = other.reasonCode
    }
}

/**
 * Pure Kotlin stdlib, zero-allocation **3-group additive log-odds evidence layer** (Step 10).
 *
 * Groups every available phone sensor into at most 3 hardware-independent evidence groups:
 * 1. **Vertical movement**: linear accel / ZUPT height delta (+ optional hold-to-hold barometer bonus).
 * 2. **Rotation / Tilt**: gravity direction change + gyro angular rate/energy (+ preferred game rotVec).
 * 3. **Environment**: pocket enclosure (proximity + ambient light), step cadence, significant motion.
 *
 * Rules enforced structurally:
 * - Every group's log-odds contribution is **clamped** to `[-mfGroupLogOddsCap, +mfGroupLogOddsCap]` so no
 *   single sensor or group can impose an unlimited veto or cause a count alone.
 * - Missing/stale sensors contribute `0f` log-odds (neutral) and lower overall `activeGroupCount` / confidence.
 * - Additive combination (never raw probability multiplication).
 */
class SensorGroupEvidence(
    private val config: FusionConfig = FusionConfig.DEFAULT,
) {
    val snapshot: SensorGroupSnapshot = SensorGroupSnapshot()
    val lastDecision: DecisionDebugSummary = DecisionDebugSummary()

    private var stepSeenEver: Boolean = false
    private var sigMotionSeenEver: Boolean = false

    /** Updates [snapshot] with per-sensor quality, freshness, and group availability for [frame]. */
    fun updateSnapshot(frame: FusedFrame, baroNoiseStdHpa: Float = 0f, baroDriftHpaPerMin: Float = 0f) {
        val maxAge = config.sensorMaxAgeMs.coerceAtLeast(250L)

        snapshot.hasAccel = frame.hasAccel && frame.ax.isFinite() && frame.ay.isFinite() && frame.az.isFinite()
        snapshot.accelAgeMs = if (snapshot.hasAccel) frame.accelAgeMs else Long.MAX_VALUE
        snapshot.qAccel = if (snapshot.hasAccel) ageToQuality(frame.accelAgeMs, maxAge, frame.accelAccuracy) else 0f

        snapshot.hasLinAccel = frame.hasLinearAccel && frame.linDevX.isFinite() && frame.linDevY.isFinite() && frame.linDevZ.isFinite()
        snapshot.linAccelAgeMs = if (snapshot.hasLinAccel) frame.linAccelAgeMs else Long.MAX_VALUE
        snapshot.qLinAccel = if (snapshot.hasLinAccel) ageToQuality(frame.linAccelAgeMs, maxAge, frame.linearAccelAccuracy) else 0f

        snapshot.hasGyro = frame.hasGyro && frame.wx.isFinite() && frame.wy.isFinite() && frame.wz.isFinite()
        snapshot.gyroAgeMs = if (snapshot.hasGyro) frame.gyroAgeMs else Long.MAX_VALUE
        snapshot.qGyro = if (snapshot.hasGyro) ageToQuality(frame.gyroAgeMs, maxAge, frame.gyroAccuracy) else 0f

        snapshot.hasGravity = frame.hasGravity && frame.gx.isFinite() && frame.gy.isFinite() && frame.gz.isFinite()
        snapshot.gravityAgeMs = if (snapshot.hasGravity) frame.gravityAgeMs else Long.MAX_VALUE
        snapshot.qGravity = if (snapshot.hasGravity) ageToQuality(frame.gravityAgeMs, maxAge, frame.gravityAccuracy) else 0f

        snapshot.hasRotVec = frame.hasRotationVector && frame.qx.isFinite() && frame.qy.isFinite() && frame.qz.isFinite() && frame.qw.isFinite()
        snapshot.rotVecAgeMs = if (snapshot.hasRotVec) frame.rotVecAgeMs else Long.MAX_VALUE
        // Prefer game rotation vector (immune to magnetic interference) over magnetometer rotation vector
        val baseRotQ = if (snapshot.hasRotVec) ageToQuality(frame.rotVecAgeMs, maxAge, frame.rotVecAccuracy) else 0f
        snapshot.qRotVec = if (frame.isGameRotationVector) baseRotQ else baseRotQ * 0.85f

        val baroFresh = frame.hasPressure && frame.pressureHpa.isFinite() && frame.pressureAgeMs <= maxAge
        snapshot.hasBaro = baroFresh
        snapshot.baroAgeMs = if (baroFresh) frame.pressureAgeMs else Long.MAX_VALUE
        snapshot.qBaro = if (baroFresh) {
            val ageQ = ageToQuality(frame.pressureAgeMs, maxAge, frame.pressureAccuracy)
            val noisePenalty = if (baroNoiseStdHpa > config.baroNoiseMaxHpa) 0.45f else 1.0f
            val driftPenalty = if (abs(baroDriftHpaPerMin) > config.baroMaxDriftHpaPerMin) 0.5f else 1.0f
            (ageQ * noisePenalty * driftPenalty).coerceIn(0f, 1f)
        } else 0f

        snapshot.hasProx = frame.hasProximity && frame.proximityDistanceCm.isFinite()
        snapshot.proxAgeMs = if (snapshot.hasProx) frame.proximityAgeMs else Long.MAX_VALUE
        snapshot.qProx = if (snapshot.hasProx) ageToQuality(frame.proximityAgeMs, maxAge * 4L, frame.proximityAccuracy) else 0f

        snapshot.hasLight = frame.hasLight && frame.lightLux.isFinite()
        snapshot.lightAgeMs = if (snapshot.hasLight) frame.lightAgeMs else Long.MAX_VALUE
        snapshot.qLight = if (snapshot.hasLight) ageToQuality(frame.lightAgeMs, maxAge * 4L, frame.lightAccuracy) else 0f

        if (frame.stepEventsSinceLastFrame > 0) stepSeenEver = true
        if (frame.lastSignificantMotionMs != Long.MIN_VALUE) sigMotionSeenEver = true
        snapshot.hasStep = stepSeenEver
        snapshot.qStep = if (stepSeenEver) 0.7f else 0f
        snapshot.hasSigMotion = sigMotionSeenEver
        snapshot.qSigMotion = if (sigMotionSeenEver) 0.6f else 0f

        // Aggregate 3 hardware-independent group qualities
        snapshot.verticalGroupQuality = maxOf(snapshot.qLinAccel, snapshot.qBaro * 0.6f)
        snapshot.rotationGroupQuality = maxOf(snapshot.qGravity, snapshot.qGyro, snapshot.qRotVec)
        snapshot.environmentGroupQuality = maxOf(snapshot.qProx, snapshot.qLight)

        var sensors = 0
        if (snapshot.qAccel > 0f) sensors++
        if (snapshot.qLinAccel > 0f) sensors++
        if (snapshot.qGyro > 0f) sensors++
        if (snapshot.qGravity > 0f) sensors++
        if (snapshot.qRotVec > 0f) sensors++
        if (snapshot.qBaro > 0f) sensors++
        if (snapshot.qProx > 0f) sensors++
        if (snapshot.qLight > 0f) sensors++
        snapshot.activeSensorCount = sensors

        var groups = 0
        if (snapshot.verticalGroupQuality > 0.1f) groups++
        if (snapshot.rotationGroupQuality > 0.1f) groups++
        if (snapshot.environmentGroupQuality > 0.1f) groups++
        snapshot.activeGroupCount = groups
    }

    /**
     * Classifies a completed MOVE segment using bounded additive log-odds across the 3 groups.
     * Mutates and returns [lastDecision] (zero heap allocations).
     */
    fun classifyMove(
        deltaHM: Float,
        hasLinAccel: Boolean,
        gravAngleDeg: Float,
        rotEnergyRad: Float,
        peakGyroRad: Float,
        slipSuspected: Boolean,
        enclosed: Boolean,
        baroDeltaM: Float = 0f,
        baroConfirms: Boolean = false,
        baroValidForHold: Boolean = false,
    ): DecisionDebugSummary {
        val cap = config.mfGroupLogOddsCap
        val vFloor = config.mfMinVertMoveFloorM
        val gFloor = config.mfMinGravChangeFloorDeg
        val absH = abs(deltaHM)

        // Group 1: Vertical movement log-odds (clamped to [-cap, +cap])
        val vertLo = if (hasLinAccel) {
            val raw = ((absH - vFloor) / vFloor.coerceAtLeast(0.02f)) * 1.4f
            raw.coerceIn(-cap, cap)
        } else {
            0f // Missing sensor contributes neutral 0 (never vetoes!)
        }

        // Group 2: Rotation / tilt log-odds (clamped to [-cap, +cap])
        val hasRot = snapshot.rotationGroupQuality > 0.05f || gravAngleDeg > 0f || rotEnergyRad > 0f
        val rotLo = if (hasRot) {
            val gravPart = (gravAngleDeg - gFloor) / gFloor.coerceAtLeast(4f)
            val rotPart = (rotEnergyRad - 0.15f) / 0.25f
            (maxOf(gravPart, rotPart) * 1.25f).coerceIn(-cap, cap)
        } else {
            0f
        }

        // Group 3: Environment log-odds (weak supporting signal only — bounded to +/- 1.0, never vetoes!)
        val envLo = if (snapshot.environmentGroupQuality > 0.05f) {
            if (enclosed) 0.5f else -0.6f
        } else {
            0f
        }

        // Optional barometer hold-to-hold confirmation (bounded, never causes/blocks alone)
        val baroBonus = if (baroValidForHold && abs(baroDeltaM) >= config.baroConfirmDeltaM) {
            if (baroConfirms) config.baroConfidenceBonus else -config.baroConfidenceBonus
        } else {
            0f
        }

        val totalLo = (vertLo + rotLo + envLo).coerceIn(-cap * 2f, cap * 2f)

        val vertAgrees = hasLinAccel && absH >= vFloor
        val rotAgrees = gravAngleDeg >= gFloor || rotEnergyRad >= 0.20f
        val envAgrees = snapshot.environmentGroupQuality > 0.05f && enclosed
        val agreeing = (if (vertAgrees) 1 else 0) + (if (rotAgrees) 1 else 0) + (if (envAgrees) 1 else 0)

        val strongVertSolo = hasLinAccel && absH >= vFloor * config.mfStrongVertSoloMult
        val kind = when {
            slipSuspected && !vertAgrees -> MoveEvidenceKind.SLIP
            (vertAgrees && rotAgrees) || strongVertSolo -> MoveEvidenceKind.BODY_MOVE
            agreeing >= 2 && (vertAgrees || rotAgrees) -> MoveEvidenceKind.BODY_MOVE
            vertAgrees || rotAgrees -> MoveEvidenceKind.POSSIBLE_MOVE
            else -> MoveEvidenceKind.NONE
        }

        lastDecision.vertLogOdds = vertLo
        lastDecision.rotLogOdds = rotLo
        lastDecision.envLogOdds = envLo
        lastDecision.totalLogOdds = totalLo
        lastDecision.vertScore = logOddsToScore(vertLo)
        lastDecision.rotScore = logOddsToScore(rotLo)
        lastDecision.envScore = logOddsToScore(envLo)
        lastDecision.agreeingGroups = agreeing
        lastDecision.baroDeltaM = baroDeltaM
        lastDecision.baroBonus = baroBonus
        lastDecision.slipFlag = slipSuspected || kind == MoveEvidenceKind.SLIP
        lastDecision.moveKind = kind
        return lastDecision
    }

    private fun ageToQuality(ageMs: Long, maxAgeMs: Long, accuracy: SensorChannelAccuracy): Float {
        if (ageMs < 0L || ageMs > maxAgeMs) return 0f
        val freshness = (1f - ageMs.toFloat() / maxAgeMs.toFloat()).coerceIn(0.15f, 1f)
        val accFactor = accuracy.weight
        return (freshness * accFactor).coerceIn(0f, 1f)
    }

    private fun logOddsToScore(lo: Float): Float {
        // Fast rational sigmoid mapping [-3, +3] -> [0, 1] without allocating or slow exp calls
        val x = lo.coerceIn(-4f, 4f)
        return (0.5f + 0.5f * (x / (1.5f + abs(x)))).coerceIn(0f, 1f)
    }

    fun reset() {
        snapshot.reset()
        lastDecision.reset()
        stepSeenEver = false
        sigMotionSeenEver = false
    }
}
