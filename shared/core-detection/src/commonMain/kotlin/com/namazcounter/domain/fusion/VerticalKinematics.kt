package com.namazcounter.domain.fusion

import kotlin.math.sqrt

/**
 * Reusable vertical kinematics output owned by [VerticalKinematics].
 *
 * Units:
 * - [worldAzMps2]: vertical world-frame linear acceleration in `m/s²` (`+Z` up).
 * - [heightRelQiyamM]: estimated vertical height relative to confirmed Qiyam in `m` (negative = lower).
 * - [lastTransitionDeltaM]: ZUPT-corrected vertical displacement of the most recently closed transition in `m`.
 * - [baroHeightM]: low-pass filtered barometer relative height in `m` (valid only when [baroValid] is true).
 * - [baroNoiseStdHpa]: rolling 2 s pressure noise standard deviation in `hPa`.
 *
 * Frame: world frame (`+Z` up).
 */
class VerticalKinematicsState {
    var worldAzMps2: Float = 0f
    var heightRelQiyamM: Float = 0f
    var lastTransitionDeltaM: Float = 0f
    var lastTransitionEndMs: Long = Long.MIN_VALUE
    var transitionJustClosed: Boolean = false
    var inTransitionWindow: Boolean = false
    var isStill: Boolean = true
    var stillDurationMs: Long = 0L
    var baroValid: Boolean = false
    var baroHeightM: Float = 0f
    var baroNoiseStdHpa: Float = 0f
    var baroDriftHpaPerMin: Float = 0f
    var baroStandRefHpa: Float = 0f
    var baroHoldMeanHpa: Float = 0f
    var baroHoldSampleCount: Int = 0
    var baroHoldDeltaM: Float = 0f
    var baroHoldValid: Boolean = false

    fun reset() {
        worldAzMps2 = 0f
        heightRelQiyamM = 0f
        lastTransitionDeltaM = 0f
        lastTransitionEndMs = Long.MIN_VALUE
        transitionJustClosed = false
        inTransitionWindow = false
        isStill = true
        stillDurationMs = 0L
        baroValid = false
        baroHeightM = 0f
        baroNoiseStdHpa = 0f
        baroDriftHpaPerMin = 0f
        baroStandRefHpa = 0f
        baroHoldMeanHpa = 0f
        baroHoldSampleCount = 0
        baroHoldDeltaM = 0f
        baroHoldValid = false
    }
}

/**
 * Estimates vertical height displacement (`heightRelQiyamM`, `lastTransitionDeltaM`) by rotating
 * linear acceleration into the world vertical axis (`+Z` up), segmenting motion transitions
 * between still intervals, and applying Zero-Velocity Updates (ZUPT) with linear velocity de-drift.
 *
 * Optional barometer measurements are low-pass filtered (`tau = 2 s`) and blended with complementary
 * weight `<= baroBlendMax (0.10)` ONLY when rolling 2 s noise std `<= baroNoiseMaxHpa (0.04 hPa)`.
 * Barometer is never required and never used as a hard gate.
 *
 * Units: acceleration in `m/s²`, height in `m`, pressure in `hPa`, time in `ms`.
 * Frame: world frame (`+Z` up).
 *
 * Zero heap allocations on the hot `step(...)` path.
 */
class VerticalKinematics(
    private val config: FusionConfig = FusionConfig.DEFAULT,
) {
    private val maxWinSamples: Int = ((config.transitionMaxMs / config.frameStepMs) + 12L).toInt().coerceAtLeast(36)
    private val azBuf = FloatArray(maxWinSamples)
    private val velBuf = FloatArray(maxWinSamples)

    // 4-sample (80 ms) pre-trigger ring so fast transitions never clip the start of the accel ramp
    private val preBuf = FloatArray(4)
    private var preHead: Int = 0
    private var preCount: Int = 0

    // Circular buffer for 2-second barometer noise std estimation (fresh samples only)
    private val baroBufSize: Int = ((config.baroWindowMs / config.frameStepMs).toInt()).coerceIn(10, 200)
    private val baroRing = FloatArray(baroBufSize)
    private val baroTsRing = LongArray(baroBufSize)
    private var baroHead: Int = 0
    private var baroCount: Int = 0
    private var baroInitialized: Boolean = false
    private var baroFilteredHpa: Float = 0f
    private var baroRefHpa: Float = 0f
    private var lastBaroAgeMs: Long = Long.MAX_VALUE
    private var lastBaroSampleTsMs: Long = Long.MIN_VALUE
    // Hold-to-hold raw barometer baseline & accumulator (no 2 s LPF smoothing on hold comparison)
    private var holdBaroSum: Double = 0.0
    private var holdBaroCount: Int = 0
    private var wasStillForBaro: Boolean = true
    private var standBaroRefHpa: Float = 0f
    private var standBaroRefTsMs: Long = Long.MIN_VALUE
    private var hasStandBaroRef: Boolean = false

    // Transition segmentation state
    private var inWindow: Boolean = false
    private var winCount: Int = 0
    private var winStartMs: Long = 0L
    private var winStillRunMs: Long = 0L
    private var baseHeightM: Float = 0f
    private var zuptHeightM: Float = 0f
    private var committedHeightM: Float = 0f
    private var previewVel: Float = 0f
    private var previewDisp: Float = 0f

    private var prevTimestampMs: Long = Long.MIN_VALUE
    private var continuousStillMs: Long = 0L
    // Smoothed angular-rate fallback (rad/s) when hardware gyro is absent (zero allocations)
    private var fallbackRateRadEma: Float = 0f

    /** Reusable output state updated in-place on each [step]. */
    val state: VerticalKinematicsState = VerticalKinematicsState()

    /**
     * Advances vertical kinematics for one uniform-rate [FusedFrame] using the current quaternion
     * from [orientation]. Allocation-free on the hot path.
     */
    fun step(frame: FusedFrame, orientation: OrientationEstimator): VerticalKinematicsState {
        val dtMs = if (prevTimestampMs != Long.MIN_VALUE && frame.timestampMs > prevTimestampMs) {
            (frame.timestampMs - prevTimestampMs).coerceIn(1L, 250L)
        } else {
            config.frameStepMs
        }
        val dtSec = dtMs / 1000f
        prevTimestampMs = frame.timestampMs

        // Handle gap cleanly: abandon open window without committing corrupted integration
        if (frame.gapDetected) {
            inWindow = false
            winCount = 0
            winStillRunMs = 0L
            preCount = 0
            previewVel = 0f
            previewDisp = 0f
            state.inTransitionWindow = false
            state.transitionJustClosed = false
            return state
        }

        // World vertical linear acceleration (+Z up) guarded against non-finite corruption
        val linFinite = frame.linDevX.isFinite() && frame.linDevY.isFinite() && frame.linDevZ.isFinite() &&
            frame.linWorldZ.isFinite()
        val gyroFinite = frame.wx.isFinite() && frame.wy.isFinite() && frame.wz.isFinite()
        val rawAz = if (frame.hasLinearAccel && linFinite) {
            if (orientation.hasQuaternion) {
                orientation.rotateDeviceVectorWorldZ(frame.linDevX, frame.linDevY, frame.linDevZ)
            } else {
                frame.linWorldZ
            }
        } else {
            0f
        }
        val az = if (rawAz.isFinite()) rawAz else 0f

        val rawGyroMag = if (frame.hasGyro && gyroFinite) {
            sqrt(frame.wx * frame.wx + frame.wy * frame.wy + frame.wz * frame.wz)
        } else {
            0f
        }
        val gyroMag = if (rawGyroMag.isFinite()) rawGyroMag else 0f
        val gyroStill = if (frame.hasGyro && gyroFinite) {
            fallbackRateRadEma = 0f
            gyroMag < config.stillGyro
        } else {
            // No hardware gyro: smooth |flexionRateDps| to keep transition windows open during active rotation
            // while absorbing quiescent gravity-vector noise (< 0.08 rad/s after EMA).
            val instRad = if (orientation.angles.flexionRateDps.isFinite()) {
                kotlin.math.abs(orientation.angles.flexionRateDps) * DEG_TO_RAD
            } else {
                0f
            }
            val ema = 0.25f * instRad.coerceIn(0f, 8f) + 0.75f * fallbackRateRadEma
            fallbackRateRadEma = if (ema.isFinite()) ema else 0f
            fallbackRateRadEma < NO_GYRO_STILL_RAD_PER_SEC
        }
        val rawLinMag = if (frame.hasLinearAccel && linFinite) {
            sqrt(frame.linDevX * frame.linDevX + frame.linDevY * frame.linDevY + frame.linDevZ * frame.linDevZ)
        } else {
            0f
        }
        val linMag = if (rawLinMag.isFinite()) rawLinMag else 0f
        val isStill = gyroStill && linMag < config.stillLin
        if (isStill) {
            continuousStillMs += dtMs
        } else {
            continuousStillMs = 0L
        }

        // Update optional barometer LPF and 2 s rolling noise std
        updateBarometer(frame, dtSec)

        state.worldAzMps2 = az
        state.isStill = isStill
        state.stillDurationMs = continuousStillMs
        state.transitionJustClosed = false

        // Segment transition windows
        if (!inWindow) {
            if (!isStill) {
                inWindow = true
                winCount = 0
                winStartMs = frame.timestampMs
                winStillRunMs = 0L
                baseHeightM = zuptHeightM
                previewVel = 0f
                previewDisp = 0f
                // Prepend pre-trigger samples so fast ramps start cleanly from v = 0
                val startIdx = (preHead - preCount + preBuf.size) % preBuf.size
                for (i in 0 until preCount) {
                    appendSample(preBuf[(startIdx + i) % preBuf.size], config.frameStepSec)
                }
                preCount = 0
                appendSample(az, dtSec)
            } else {
                preBuf[preHead] = az
                preHead = (preHead + 1) % preBuf.size
                if (preCount < preBuf.size) preCount += 1
            }
        } else {
            appendSample(az, dtSec)
            if (isStill) {
                winStillRunMs += dtMs
            } else {
                winStillRunMs = 0L
            }

            val elapsedMs = frame.timestampMs - winStartMs
            val shouldClose = winStillRunMs >= config.transitionCloseStillMs ||
                elapsedMs >= config.transitionMaxMs ||
                winCount >= maxWinSamples

            if (shouldClose) {
                // Use uniform frame step so single closing-frame jitter cannot quadratically amplify deltaH
                val deltaH = integrateZuptWindow(config.frameStepSec)
                if (deltaH.isFinite()) {
                    zuptHeightM = (baseHeightM + deltaH).coerceIn(-1.6f, 0.5f)
                    committedHeightM = computeBlendedHeight(zuptHeightM)
                    state.lastTransitionDeltaM = deltaH
                }
                state.lastTransitionEndMs = frame.timestampMs
                state.transitionJustClosed = true
                inWindow = false
                winCount = 0
                winStillRunMs = 0L
                previewVel = 0f
                previewDisp = 0f
            }
        }

        // Bounded barometer complementary blend (mathematically capped at <= baroBlendMax regardless of hold duration)
        if (!inWindow) {
            committedHeightM = computeBlendedHeight(zuptHeightM)
        }

        state.inTransitionWindow = inWindow
        state.heightRelQiyamM = if (inWindow) {
            (baseHeightM + previewDisp).coerceIn(-1.6f, 0.5f)
        } else {
            committedHeightM
        }
        return state
    }

    private fun computeBlendedHeight(inertialHeightM: Float): Float {
        if (!state.baroValid) return inertialHeightM.coerceIn(-1.6f, 0.5f)
        return (inertialHeightM + config.baroBlendMax * (state.baroHeightM - inertialHeightM))
            .coerceIn(-1.6f, 0.5f)
    }

    /** Resets height reference to `0.0 m` upon confirmed Qiyam hold (eliminates long-term drift). */
    fun resetHeightToQiyam() {
        inWindow = false
        winCount = 0
        winStillRunMs = 0L
        preCount = 0
        zuptHeightM = 0f
        committedHeightM = 0f
        baseHeightM = 0f
        previewVel = 0f
        previewDisp = 0f
        state.inTransitionWindow = false
        state.heightRelQiyamM = 0f
        if (baroInitialized) {
            // Use raw hold mean when available so 2 s LPF lag never biases standing reference
            val rawRef = if (holdBaroCount >= config.baroHoldMinSamples) {
                (holdBaroSum / holdBaroCount.toDouble()).toFloat()
            } else {
                baroFilteredHpa
            }
            if (hasStandBaroRef && prevTimestampMs > standBaroRefTsMs && (prevTimestampMs - standBaroRefTsMs) >= 10_000L) {
                val mins = (prevTimestampMs - standBaroRefTsMs).toFloat() / 60_000f
                if (mins > 0.1f) {
                    val drift = (rawRef - standBaroRefHpa) / mins
                    if (drift.isFinite()) state.baroDriftHpaPerMin = drift
                }
            }
            standBaroRefHpa = rawRef
            standBaroRefTsMs = prevTimestampMs
            hasStandBaroRef = true
            state.baroStandRefHpa = rawRef
            baroRefHpa = rawRef
            state.baroHeightM = 0f
            state.baroHoldDeltaM = 0f
        }
    }

    private fun appendSample(az: Float, dtSec: Float) {
        if (!az.isFinite() || !dtSec.isFinite() || dtSec <= 0f) return
        if (winCount < maxWinSamples) {
            azBuf[winCount] = az
            winCount += 1
        }
        // Damped live preview during open transition (replaced by ZUPT value on close)
        val nextVel = (previewVel + az * dtSec) * 0.985f
        val nextDisp = (previewDisp + nextVel * dtSec).coerceIn(-1.6f, 1.6f)
        if (nextVel.isFinite() && nextDisp.isFinite()) {
            previewVel = nextVel
            previewDisp = nextDisp
        }
    }

    private fun integrateZuptWindow(dtSec: Float): Float {
        if (!dtSec.isFinite() || dtSec <= 0f) return 0f
        // Trim trailing still samples so ZUPT linear de-drift spans the active motion interval
        val stillTailSamples = (winStillRunMs / config.frameStepMs).toInt().coerceAtMost(winCount)
        val n = (winCount - (stillTailSamples - 2).coerceAtLeast(0)).coerceIn(2, winCount)
        if (n < 2) return 0f

        velBuf[0] = 0f
        for (i in 1 until n) {
            val aPrev = if (azBuf[i - 1].isFinite()) azBuf[i - 1] else 0f
            val aCurr = if (azBuf[i].isFinite()) azBuf[i] else 0f
            velBuf[i] = velBuf[i - 1] + 0.5f * (aPrev + aCurr) * dtSec
        }
        val vEnd = velBuf[n - 1]
        if (!vEnd.isFinite()) return 0f
        val invSpan = 1f / (n - 1).toFloat()

        // Linear velocity de-drift (ZUPT at both endpoints: v(0) = 0, v(T) = 0)
        for (i in 0 until n) {
            velBuf[i] -= vEnd * (i.toFloat() * invSpan)
        }

        // Trapezoidal integration of de-drifted velocity -> displacement (m)
        var disp = 0f
        for (i in 1 until n) {
            disp += 0.5f * (velBuf[i - 1] + velBuf[i]) * dtSec
        }
        return if (disp.isFinite()) disp.coerceIn(-1.6f, 1.6f) else 0f
    }

    private fun updateBarometer(frame: FusedFrame, dtSec: Float) {
        if (!frame.hasPressure || frame.pressureAgeMs > config.sensorMaxAgeMs || !frame.pressureHpa.isFinite()) {
            state.baroValid = false
            state.baroHoldValid = false
            return
        }
        val p = frame.pressureHpa
        if (!baroInitialized) {
            baroInitialized = true
            baroFilteredHpa = p
            baroRefHpa = p
        } else {
            val alpha = dtSec / (config.baroLpfTauSec + dtSec)
            baroFilteredHpa += alpha * (p - baroFilteredHpa)
        }

        // Reset raw hold accumulator when entering a new still hold
        if (state.isStill && !wasStillForBaro) {
            holdBaroSum = 0.0
            holdBaroCount = 0
        }
        wasStillForBaro = state.isStill

        // Record noise ring AND raw hold accumulator STRICTLY during still holds so active descents
        // are NEVER misclassified as barometer noise.
        val sampleTsMs = frame.timestampMs - frame.pressureAgeMs
        val isFreshSample = baroCount == 0 ||
            sampleTsMs > lastBaroSampleTsMs ||
            frame.pressureAgeMs < lastBaroAgeMs
        if (isFreshSample && state.isStill) {
            baroRing[baroHead] = p
            baroTsRing[baroHead] = sampleTsMs
            baroHead = (baroHead + 1) % baroBufSize
            if (baroCount < baroBufSize) baroCount += 1
            holdBaroSum += p.toDouble()
            holdBaroCount += 1
            lastBaroSampleTsMs = sampleTsMs
        } else if (isFreshSample) {
            lastBaroSampleTsMs = sampleTsMs
        }
        lastBaroAgeMs = frame.pressureAgeMs

        // Compute rolling std strictly over still-hold samples within config.baroWindowMs (zero alloc)
        val cutoffTsMs = frame.timestampMs - config.baroWindowMs
        var sum = 0.0
        var activeCount = 0
        for (i in 0 until baroCount) {
            if (baroTsRing[i] >= cutoffTsMs) {
                sum += baroRing[i]
                activeCount += 1
            }
        }
        val std = if (activeCount >= 2) {
            val mean = sum / activeCount
            var varSum = 0.0
            for (i in 0 until baroCount) {
                if (baroTsRing[i] >= cutoffTsMs) {
                    val d = baroRing[i] - mean
                    varSum += d * d
                }
            }
            sqrt(varSum / activeCount).toFloat()
        } else {
            state.baroNoiseStdHpa
        }
        if (!std.isFinite() || !baroFilteredHpa.isFinite()) {
            state.baroValid = false
            state.baroHoldValid = false
            return
        }
        state.baroNoiseStdHpa = std

        // Update raw hold-to-hold comparison (no LPF lag!)
        state.baroHoldSampleCount = holdBaroCount
        if (holdBaroCount >= config.baroHoldMinSamples) {
            val holdMean = (holdBaroSum / holdBaroCount.toDouble()).toFloat()
            state.baroHoldMeanHpa = holdMean
            val refFresh = hasStandBaroRef &&
                (standBaroRefTsMs == Long.MIN_VALUE || (frame.timestampMs - standBaroRefTsMs) <= config.baroHoldMaxAgeMs)
            val noiseOk = std <= config.baroNoiseMaxHpa
            val driftOk = kotlin.math.abs(state.baroDriftHpaPerMin) <= config.baroMaxDriftHpaPerMin
            state.baroHoldValid = refFresh && noiseOk && driftOk
            if (refFresh) {
                state.baroHoldDeltaM = ((standBaroRefHpa - holdMean) * config.baroMetersPerHpa).coerceIn(-2.0f, 2.0f)
            }
        } else {
            state.baroHoldValid = false
        }

        if (std <= config.baroNoiseMaxHpa) {
            state.baroValid = true
            // Lower pressure = higher altitude => heightRelQiyamM = (ref - curr) * 8.3 m/hPa
            state.baroHeightM = ((baroRefHpa - baroFilteredHpa) * config.baroMetersPerHpa).coerceIn(-2.0f, 2.0f)
        } else {
            state.baroValid = false
        }
    }

    /** Returns true if hold-to-hold barometer confirms a significant standing<->floor height change (never Sajda<->Jalsa). */
    fun baroConfirmsStandingToFloor(): Boolean =
        state.baroHoldValid && state.baroHoldDeltaM <= -config.baroConfirmDeltaM

    fun reset() {
        inWindow = false
        winCount = 0
        winStartMs = 0L
        winStillRunMs = 0L
        preHead = 0
        preCount = 0
        baseHeightM = 0f
        zuptHeightM = 0f
        committedHeightM = 0f
        previewVel = 0f
        previewDisp = 0f
        prevTimestampMs = Long.MIN_VALUE
        continuousStillMs = 0L
        fallbackRateRadEma = 0f
        baroHead = 0
        baroCount = 0
        baroInitialized = false
        baroFilteredHpa = 0f
        baroRefHpa = 0f
        lastBaroAgeMs = Long.MAX_VALUE
        lastBaroSampleTsMs = Long.MIN_VALUE
        holdBaroSum = 0.0
        holdBaroCount = 0
        wasStillForBaro = true
        standBaroRefHpa = 0f
        standBaroRefTsMs = Long.MIN_VALUE
        hasStandBaroRef = false
        state.reset()
    }

    companion object {
        private const val DEG_TO_RAD: Float = 0.017453292f
        private const val NO_GYRO_STILL_RAD_PER_SEC: Float = 0.30f
    }
}
