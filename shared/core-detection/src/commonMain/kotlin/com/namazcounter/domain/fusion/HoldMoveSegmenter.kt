package com.namazcounter.domain.fusion

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Pure Kotlin stdlib, zero-allocation HOLD / MOVE segmenter for pocket modes.
 *
 * Splits the 50 Hz sensor stream into alternating:
 * - **HOLD**: still period near this phone's live-learned noise floor (with hysteresis & micro-jitter bridge),
 *   storing unit mean gravity direction in the device frame, relative height, duration, and turning-point flag.
 * - **MOVE**: transition between two holds, storing gravity angle change, ZUPT-integrated vertical displacement
 *   (projected onto current device gravity — zero compass heading and zero pocket-orientation assumption!),
 *   duration, rotation energy, peak angular rate, and loose-pocket slip suspicion.
 *
 * Never requires one unbroken stillness interval as long as the posture itself: small fidgeting or
 * breathing tremor during a Sajda is absorbed by the vector low-pass stillness filter and jitter bridge.
 *
 * If the user pauses too briefly for a full HOLD (fast Jalsa/Sajda), detects a velocity / rotation
 * reversal and emits a synthetic turning-point HOLD so the pattern matcher still sees both halves.
 */
class HoldMoveSegmenter(
    private val config: FusionConfig = FusionConfig.DEFAULT,
) {
    /** Listener invoked synchronously when a [HOLD] or [MOVE] closes (zero allocation). */
    interface SegmentListener {
        fun onHoldClosed(holdIdx: Int)
        fun onMoveClosed(moveIdx: Int)
    }

    // Ring buffer of HOLD records (primitive arrays — zero allocations)
    val holdStartMs = LongArray(HOLD_CAP)
    val holdEndMs = LongArray(HOLD_CAP)
    val holdDurMs = LongArray(HOLD_CAP)
    val holdGx = FloatArray(HOLD_CAP)
    val holdGy = FloatArray(HOLD_CAP)
    val holdGz = FloatArray(HOLD_CAP)
    val holdHeightM = FloatArray(HOLD_CAP)
    val holdMeanAz = FloatArray(HOLD_CAP)
    val holdIsTurningPoint = BooleanArray(HOLD_CAP)
    val holdIsStanding = BooleanArray(HOLD_CAP)
    var holdCount: Int = 0
        private set
    private var holdWriteIdx: Int = 0

    // Ring buffer of MOVE records (primitive arrays — zero allocations)
    val moveStartMs = LongArray(MOVE_CAP)
    val moveEndMs = LongArray(MOVE_CAP)
    val moveDurMs = LongArray(MOVE_CAP)
    val moveFromHold = IntArray(MOVE_CAP)
    val moveToHold = IntArray(MOVE_CAP)
    val moveGravAngleDeg = FloatArray(MOVE_CAP)
    val moveDeltaHM = FloatArray(MOVE_CAP)
    val moveRotEnergyRad = FloatArray(MOVE_CAP)
    val movePeakGyroRad = FloatArray(MOVE_CAP)
    val moveSlipSuspected = BooleanArray(MOVE_CAP)
    val moveHasLinAccel = BooleanArray(MOVE_CAP)
    var moveCount: Int = 0
        private set
    private var moveWriteIdx: Int = 0

    // Live-learned sensor noise floors (adapted slowly during quiet periods within safe bounds)
    var gyroNoiseFloorRad: Float = config.mfGyroNoiseMinRad
        private set
    var linNoiseFloorMps2: Float = config.mfLinNoiseMinMps2
        private set

    // Currently active state
    var inHold: Boolean = false
        private set
    var currentHoldStartMs: Long = Long.MIN_VALUE
        private set
    var currentRelHeightM: Float = 0f
        private set

    // Vector low-pass filter on linear accel for stillness (cancels zero-mean body shake / breathing!)
    private var lpLinX: Float = 0f
    private var lpLinY: Float = 0f
    private var lpLinZ: Float = 0f
    private var lpGyro: Float = 0f
    private var lpInitialized: Boolean = false

    // Latest smoothed unit gravity vector (device frame, +up per Android TYPE_GRAVITY)
    private var curGx: Float = 0f
    private var curGy: Float = 1f
    private var curGz: Float = 0f
    private var hasUnitGrav: Boolean = false

    // Active HOLD accumulators
    private var activeHoldGxSum: Double = 0.0
    private var activeHoldGySum: Double = 0.0
    private var activeHoldGzSum: Double = 0.0
    private var activeHoldAzSum: Double = 0.0
    private var activeHoldSamples: Int = 0
    private var activeHoldConfirmed: Boolean = false
    private var activeHoldEmittedIdx: Int = -1
    private var holdQuietStartMs: Long = Long.MIN_VALUE

    // Candidate move-exit jitter bridge inside an active hold
    private var jitterActive: Boolean = false
    private var jitterStartMs: Long = Long.MIN_VALUE
    private var jitterGx: Float = 0f
    private var jitterGy: Float = 1f
    private var jitterGz: Float = 0f

    // Pre-trigger ring (4 samples = ~80 ms) so slow move starts inside the preceding hold aren't clipped
    private val preAz = FloatArray(MARGIN_SAMPLES)
    private val preDt = FloatArray(MARGIN_SAMPLES)
    private val preGyro = FloatArray(MARGIN_SAMPLES)
    private val preGx = FloatArray(MARGIN_SAMPLES)
    private val preGy = FloatArray(MARGIN_SAMPLES)
    private val preGz = FloatArray(MARGIN_SAMPLES)
    private var preHead: Int = 0
    private var preCount: Int = 0

    // Active MOVE integration buffers
    private val moveMaxSamples: Int = ((config.mfMaxMoveMs / config.frameStepMs) + 16L).toInt().coerceIn(80, 500)
    private val mAz = FloatArray(moveMaxSamples)
    private val mDt = FloatArray(moveMaxSamples)
    private val mVel = FloatArray(moveMaxSamples)
    private val mGx = FloatArray(moveMaxSamples)
    private val mGy = FloatArray(moveMaxSamples)
    private val mGz = FloatArray(moveMaxSamples)
    private var mCount: Int = 0
    private var mStartMs: Long = Long.MIN_VALUE
    private var mFromHoldIdx: Int = -1
    private var mPrevHoldMeanAz: Float = 0f
    private var mPrevHoldGx: Float = 0f
    private var mPrevHoldGy: Float = 1f
    private var mPrevHoldGz: Float = 0f
    private var mRotEnergyRad: Float = 0f
    private var mPeakGyroRad: Float = 0f
    private var mHasLinAccel: Boolean = false
    private var mQuietRunMs: Long = 0L
    private var mArrivalAzSum: Double = 0.0
    private var mArrivalGxSum: Double = 0.0
    private var mArrivalGySum: Double = 0.0
    private var mArrivalGzSum: Double = 0.0
    private var mArrivalCount: Int = 0

    // Turning-point detector for fast moves without full 200 ms pause
    private var tpRefAxisX: Float = 0f
    private var tpRefAxisY: Float = 0f
    private var tpRefAxisZ: Float = 0f
    private var tpHasRefAxis: Boolean = false
    private var tpReversalMs: Long = 0L
    private var tpPeakGx: Float = 0f
    private var tpPeakGy: Float = 1f
    private var tpPeakGz: Float = 0f
    private var tpPeakSampleIdx: Int = -1
    private var tpReversalArmed: Boolean = false

    // Gravity-only angular rate fallback (when gyro is missing)
    private var prevRawGx: Float = 0f
    private var prevRawGy: Float = 1f
    private var prevRawGz: Float = 0f
    private var hasPrevRawG: Boolean = false

    private var prevTsMs: Long = Long.MIN_VALUE
    private var lastConfirmedHoldIdx: Int = -1

    /** Resets relative height accumulator to 0.0 m at a confirmed standing hold (prevents drift). */
    fun resetHeightToStanding() {
        currentRelHeightM = 0f
        if (lastConfirmedHoldIdx in 0 until HOLD_CAP) {
            holdHeightM[lastConfirmedHoldIdx] = 0f
            holdIsStanding[lastConfirmedHoldIdx] = true
        }
    }

    /** Seeds learned noise floors from persisted [PersonalBodyModel] when safe. */
    fun seedNoiseFloors(gyroFloor: Float, linFloor: Float) {
        if (gyroFloor.isFinite()) {
            gyroNoiseFloorRad = gyroFloor.coerceIn(config.mfGyroNoiseMinRad, config.mfGyroNoiseMaxRad)
        }
        if (linFloor.isFinite()) {
            linNoiseFloorMps2 = linFloor.coerceIn(config.mfLinNoiseMinMps2, config.mfLinNoiseMaxMps2)
        }
    }

    /** Returns true when a confirmed HOLD has just been running for at least [minDurMs]. */
    fun activeHoldDurationMs(nowMs: Long): Long {
        if (!inHold || currentHoldStartMs == Long.MIN_VALUE) return 0L
        return (nowMs - currentHoldStartMs).coerceAtLeast(0L)
    }

    /** Current unit gravity vector in device frame. */
    fun currentUnitGravX(): Float = curGx
    fun currentUnitGravY(): Float = curGy
    fun currentUnitGravZ(): Float = curGz

    /**
     * Ingests one aligned [FusedFrame] (allocation-free).
     * Invokes [listener] synchronously whenever a HOLD or MOVE closes.
     */
    fun step(frame: FusedFrame, listener: SegmentListener? = null) {
        val nowMs = frame.timestampMs
        val dtMs = if (prevTsMs != Long.MIN_VALUE && nowMs > prevTsMs) {
            (nowMs - prevTsMs).coerceIn(1L, 250L)
        } else {
            config.frameStepMs
        }
        val dtSec = dtMs / 1000f
        prevTsMs = nowMs

        if (frame.gapDetected) {
            // Do not bridge integration across sensor gaps
            jitterActive = false
            mCount = 0
            tpHasRefAxis = false
            tpReversalMs = 0L
            preCount = 0
            return
        }

        // 1. Update unit gravity direction in device frame (works with GRAVITY or fallback ACCEL)
        val rawGx: Float
        val rawGy: Float
        val rawGz: Float
        val hasG: Boolean
        when {
            frame.hasGravity && frame.gx.isFinite() && frame.gy.isFinite() && frame.gz.isFinite() -> {
                rawGx = frame.gx; rawGy = frame.gy; rawGz = frame.gz; hasG = true
            }
            frame.hasAccel && frame.ax.isFinite() && frame.ay.isFinite() && frame.az.isFinite() -> {
                rawGx = frame.ax; rawGy = frame.ay; rawGz = frame.az; hasG = true
            }
            else -> {
                rawGx = curGx; rawGy = curGy; rawGz = curGz; hasG = hasUnitGrav
            }
        }
        if (hasG) {
            val gMag = sqrt(rawGx * rawGx + rawGy * rawGy + rawGz * rawGz)
            if (gMag > 1.0f && gMag.isFinite()) {
                val ugx = rawGx / gMag
                val ugy = rawGy / gMag
                val ugz = rawGz / gMag
                if (!hasUnitGrav) {
                    curGx = ugx; curGy = ugy; curGz = ugz
                    hasUnitGrav = true
                } else {
                    val alphaG = if (frame.hasGravity) 0.35f else 0.12f
                    val nx = curGx + alphaG * (ugx - curGx)
                    val ny = curGy + alphaG * (ugy - curGy)
                    val nz = curGz + alphaG * (ugz - curGz)
                    val nm = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                    curGx = nx / nm; curGy = ny / nm; curGz = nz / nm
                }
            }
        }

        // 2. Linear acceleration projected onto unit gravity -> exact vertical accel (+Z up)
        val lx = if (frame.hasLinearAccel && frame.linDevX.isFinite()) frame.linDevX else 0f
        val ly = if (frame.hasLinearAccel && frame.linDevY.isFinite()) frame.linDevY else 0f
        val lz = if (frame.hasLinearAccel && frame.linDevZ.isFinite()) frame.linDevZ else 0f
        val az = if (frame.hasLinearAccel && hasUnitGrav) {
            lx * curGx + ly * curGy + lz * curGz
        } else {
            0f
        }

        // 3. Angular rate (gyroscope, or gravity-vector finite-difference fallback when gyro is missing or stuck)
        val gravRateRad = if (hasPrevRawG && hasUnitGrav) {
            val dot = (prevRawGx * curGx + prevRawGy * curGy + prevRawGz * curGz).coerceIn(-1f, 1f)
            acos(dot) / dtSec.coerceAtLeast(0.005f)
        } else {
            0f
        }
        val gyroMag = if (frame.hasGyro && frame.wx.isFinite() && frame.wy.isFinite() && frame.wz.isFinite()) {
            val rawG = sqrt(frame.wx * frame.wx + frame.wy * frame.wy + frame.wz * frame.wz)
            // Stuck-gyro resilience: if gyro reports ~0 while gravity clearly rotates, use gravity rate
            if (rawG < 0.01f && gravRateRad > 0.08f) gravRateRad else rawG
        } else {
            gravRateRad
        }
        prevRawGx = curGx; prevRawGy = curGy; prevRawGz = curGz
        hasPrevRawG = hasUnitGrav

        // 4. Vector low-pass filter on linear accel (tau ~ 0.10 s) so zero-mean body shaking cancels
        //    while sustained directional acceleration of a real move stays clearly visible.
        if (!lpInitialized) {
            lpLinX = lx; lpLinY = ly; lpLinZ = lz
            lpGyro = gyroMag
            lpInitialized = true
        } else {
            val aLin = (dtSec / (0.10f + dtSec)).coerceIn(0.05f, 0.45f)
            lpLinX += aLin * (lx - lpLinX)
            lpLinY += aLin * (ly - lpLinY)
            lpLinZ += aLin * (lz - lpLinZ)
            val aGyro = (dtSec / (0.06f + dtSec)).coerceIn(0.08f, 0.50f)
            lpGyro += aGyro * (gyroMag - lpGyro)
        }
        val smoothLinMag = sqrt(lpLinX * lpLinX + lpLinY * lpLinY + lpLinZ * lpLinZ)

        // Adaptive noise floor learning during genuinely calm periods
        val enterGyroThresh = (gyroNoiseFloorRad * config.mfHoldEnterMult)
            .coerceIn(config.mfGyroNoiseMinRad * config.mfHoldEnterMult, config.mfGyroNoiseMaxRad)
        val exitGyroThresh = (gyroNoiseFloorRad * config.mfHoldExitMult)
            .coerceIn(enterGyroThresh * 1.15f, config.mfGyroNoiseMaxRad * 1.35f)
        val enterLinThresh = (linNoiseFloorMps2 * config.mfHoldEnterMult)
            .coerceIn(config.mfLinNoiseMinMps2 * config.mfHoldEnterMult, config.mfLinNoiseMaxMps2)
        val exitLinThresh = (linNoiseFloorMps2 * config.mfHoldExitMult)
            .coerceIn(enterLinThresh * 1.15f, config.mfLinNoiseMaxMps2 * 1.35f)

        val quietNow = lpGyro <= enterGyroThresh && smoothLinMag <= enterLinThresh
        val clearlyMoving = lpGyro >= exitGyroThresh || smoothLinMag >= exitLinThresh

        if (quietNow && gyroMag < config.mfGyroNoiseMaxRad) {
            // Update noise floor slowly toward observed quiet RMS (bounded by safety min/max)
            val nAlpha = 0.006f
            gyroNoiseFloorRad = (gyroNoiseFloorRad * (1f - nAlpha) + gyroMag * nAlpha)
                .coerceIn(config.mfGyroNoiseMinRad, config.mfGyroNoiseMaxRad)
            linNoiseFloorMps2 = (linNoiseFloorMps2 * (1f - nAlpha) + smoothLinMag * nAlpha)
                .coerceIn(config.mfLinNoiseMinMps2, config.mfLinNoiseMaxMps2)
        }

        // 5. State machine: HOLD <-> MOVE with jitter bridge & turning-point detection
        if (inHold) {
            if (!clearlyMoving) {
                if (jitterActive) {
                    // Brief blip ended with minimal gravity shift -> bridge into same HOLD (never split Sajda!)
                    jitterActive = false
                    jitterStartMs = Long.MIN_VALUE
                }
                activeHoldGxSum += curGx.toDouble()
                activeHoldGySum += curGy.toDouble()
                activeHoldGzSum += curGz.toDouble()
                activeHoldAzSum += az.toDouble()
                activeHoldSamples += 1
                pushPreTrigger(az, dtSec, gyroMag, curGx, curGy, curGz)

                val dur = (nowMs - currentHoldStartMs).coerceAtLeast(0L)
                if (!activeHoldConfirmed && dur >= config.mfMinHoldMs) {
                    activeHoldConfirmed = true
                }
            } else {
                if (!jitterActive) {
                    jitterActive = true
                    jitterStartMs = nowMs
                    jitterGx = curGx; jitterGy = curGy; jitterGz = curGz
                }
                val jitterElapsed = (nowMs - jitterStartMs).coerceAtLeast(0L)
                val gravShiftDeg = angleBetweenUnitDeg(
                    meanHoldGx(), meanHoldGy(), meanHoldGz(),
                    curGx, curGy, curGz,
                )
                // Keep bridging if blip is brief AND gravity barely shifted; otherwise exit HOLD -> MOVE
                val shouldExitHold = jitterElapsed >= config.mfJitterBridgeMs ||
                    gravShiftDeg >= 8f ||
                    lpGyro >= exitGyroThresh * 1.4f
                if (shouldExitHold) {
                    val closedHoldIdx = closeActiveHold(jitterStartMs, isTurningPoint = false)
                    jitterActive = false
                    inHold = false
                    if (closedHoldIdx >= 0) {
                        listener?.onHoldClosed(closedHoldIdx)
                    }
                    openMove(
                        startMs = jitterStartMs,
                        fromHoldIdx = closedHoldIdx,
                        prevMeanAz = if (closedHoldIdx >= 0) holdMeanAz[closedHoldIdx] else 0f,
                        prevGx = if (closedHoldIdx >= 0) holdGx[closedHoldIdx] else curGx,
                        prevGy = if (closedHoldIdx >= 0) holdGy[closedHoldIdx] else curGy,
                        prevGz = if (closedHoldIdx >= 0) holdGz[closedHoldIdx] else curGz,
                    )
                    appendMoveSample(az, dtSec, gyroMag, curGx, curGy, curGz, frame.hasLinearAccel, frame)
                } else {
                    pushPreTrigger(az, dtSec, gyroMag, curGx, curGy, curGz)
                }
            }
        } else {
            // In MOVE (or startup before first hold)
            if (mCount == 0 && !activeHoldConfirmed && lastConfirmedHoldIdx < 0) {
                // Initial boot: wait for first quiet period to establish initial HOLD
                if (quietNow) {
                    if (holdQuietStartMs == Long.MIN_VALUE) {
                        holdQuietStartMs = nowMs
                        activeHoldGxSum = curGx.toDouble()
                        activeHoldGySum = curGy.toDouble()
                        activeHoldGzSum = curGz.toDouble()
                        activeHoldAzSum = az.toDouble()
                        activeHoldSamples = 1
                    } else {
                        activeHoldGxSum += curGx.toDouble()
                        activeHoldGySum += curGy.toDouble()
                        activeHoldGzSum += curGz.toDouble()
                        activeHoldAzSum += az.toDouble()
                        activeHoldSamples += 1
                        if ((nowMs - holdQuietStartMs) >= config.mfMinHoldMs) {
                            inHold = true
                            currentHoldStartMs = holdQuietStartMs
                            activeHoldConfirmed = true
                            holdQuietStartMs = Long.MIN_VALUE
                        }
                    }
                } else {
                    holdQuietStartMs = Long.MIN_VALUE
                    activeHoldSamples = 0
                }
                pushPreTrigger(az, dtSec, gyroMag, curGx, curGy, curGz)
                return
            }

            appendMoveSample(az, dtSec, gyroMag, curGx, curGy, curGz, frame.hasLinearAccel, frame)

            // Turning-point check: detects fast reversal (e.g. quick Jalsa without 200 ms full stop)
            val moveElapsedMs = (nowMs - mStartMs).coerceAtLeast(0L)
            if (moveElapsedMs >= 500L && frame.hasGyro && checkTurningPointReversal(frame, dtMs, nowMs)) {
                val tpMoveIdx = closeMoveWithTurningPoint(nowMs, listener)
                if (tpMoveIdx >= 0) {
                    // Open second half move starting from turning-point hold
                    val tpHoldIdx = moveToHold[tpMoveIdx]
                    openMove(
                        startMs = nowMs,
                        fromHoldIdx = tpHoldIdx,
                        prevMeanAz = 0f,
                        prevGx = holdGx[tpHoldIdx],
                        prevGy = holdGy[tpHoldIdx],
                        prevGz = holdGz[tpHoldIdx],
                    )
                    appendMoveSample(az, dtSec, gyroMag, curGx, curGy, curGz, frame.hasLinearAccel, frame)
                }
                return
            }

            if (quietNow) {
                if (mQuietRunMs == 0L) {
                    mArrivalAzSum = 0.0
                    mArrivalGxSum = 0.0
                    mArrivalGySum = 0.0
                    mArrivalGzSum = 0.0
                    mArrivalCount = 0
                }
                mQuietRunMs += dtMs
                mArrivalAzSum += az.toDouble()
                mArrivalGxSum += curGx.toDouble()
                mArrivalGySum += curGy.toDouble()
                mArrivalGzSum += curGz.toDouble()
                mArrivalCount += 1
            } else {
                mQuietRunMs = 0L
                mArrivalCount = 0
            }

            val shouldCloseMove = mQuietRunMs >= config.mfMinHoldMs ||
                moveElapsedMs >= config.mfMaxMoveMs ||
                mCount >= moveMaxSamples
            if (shouldCloseMove) {
                val arrivalStartMs = (nowMs - mQuietRunMs).coerceAtLeast(mStartMs)
                val meanArrAz = if (mArrivalCount > 0) (mArrivalAzSum / mArrivalCount).toFloat() else 0f
                val arrGx: Float
                val arrGy: Float
                val arrGz: Float
                if (mArrivalCount > 0) {
                    val gm = sqrt(
                        (mArrivalGxSum * mArrivalGxSum + mArrivalGySum * mArrivalGySum + mArrivalGzSum * mArrivalGzSum).toFloat()
                    ).coerceAtLeast(1e-5f)
                    arrGx = (mArrivalGxSum / gm).toFloat()
                    arrGy = (mArrivalGySum / gm).toFloat()
                    arrGz = (mArrivalGzSum / gm).toFloat()
                } else {
                    arrGx = curGx; arrGy = curGy; arrGz = curGz
                }

                // Integrate move with bias = average of both bounding holds + margin into arriving hold
                val deltaH = integrateMoveZupt(meanArrAz)
                currentRelHeightM = (currentRelHeightM + deltaH).coerceIn(-1.8f, 0.8f)

                val gravAngleDeg = angleBetweenUnitDeg(mPrevHoldGx, mPrevHoldGy, mPrevHoldGz, arrGx, arrGy, arrGz)
                val gravAngleRad = gravAngleDeg * DEG_TO_RAD
                val slipFlag = mHasLinAccel && (
                    (mPeakGyroRad >= config.mfSlipPeakGyroRad && gravAngleDeg >= 15f) ||
                        (mRotEnergyRad > gravAngleRad * 2.4f && gravAngleDeg >= 20f)
                    )

                // Allocate new HOLD entry (still open so future frames refine its duration & mean gravity)
                val toHoldIdx = writeHold(
                    startMs = arrivalStartMs,
                    endMs = nowMs,
                    gx = arrGx,
                    gy = arrGy,
                    gz = arrGz,
                    heightM = currentRelHeightM,
                    meanAz = meanArrAz,
                    isTurningPoint = false,
                )
                val moveIdx = writeMove(
                    startMs = mStartMs,
                    endMs = arrivalStartMs,
                    fromHoldIdx = mFromHoldIdx,
                    toHoldIdx = toHoldIdx,
                    gravAngleDeg = gravAngleDeg,
                    deltaHM = deltaH,
                    rotEnergyRad = mRotEnergyRad,
                    peakGyroRad = mPeakGyroRad,
                    slipSuspected = slipFlag,
                    hasLinAccel = mHasLinAccel,
                )
                lastConfirmedHoldIdx = toHoldIdx
                inHold = true
                currentHoldStartMs = arrivalStartMs
                activeHoldConfirmed = true
                activeHoldEmittedIdx = toHoldIdx
                activeHoldGxSum = mArrivalGxSum
                activeHoldGySum = mArrivalGySum
                activeHoldGzSum = mArrivalGzSum
                activeHoldAzSum = mArrivalAzSum
                activeHoldSamples = mArrivalCount.coerceAtLeast(1)
                jitterActive = false
                mCount = 0
                mQuietRunMs = 0L
                tpHasRefAxis = false
                tpReversalMs = 0L
                tpReversalArmed = false
                preCount = 0
                if (moveIdx >= 0) {
                    listener?.onMoveClosed(moveIdx)
                }
            }
        }
    }

    private fun openMove(
        startMs: Long,
        fromHoldIdx: Int,
        prevMeanAz: Float,
        prevGx: Float,
        prevGy: Float,
        prevGz: Float,
    ) {
        mStartMs = startMs
        mFromHoldIdx = fromHoldIdx
        mPrevHoldMeanAz = prevMeanAz
        mPrevHoldGx = prevGx
        mPrevHoldGy = prevGy
        mPrevHoldGz = prevGz
        mCount = 0
        mRotEnergyRad = 0f
        mPeakGyroRad = 0f
        mHasLinAccel = false
        mQuietRunMs = 0L
        mArrivalAzSum = 0.0
        mArrivalGxSum = 0.0
        mArrivalGySum = 0.0
        mArrivalGzSum = 0.0
        mArrivalCount = 0
        tpHasRefAxis = false
        tpReversalMs = 0L
        tpReversalArmed = false
        tpPeakSampleIdx = -1

        // Prepend margin samples from previous hold so slow starts are not clipped
        val startIdx = (preHead - preCount + MARGIN_SAMPLES) % MARGIN_SAMPLES
        for (i in 0 until preCount) {
            val k = (startIdx + i) % MARGIN_SAMPLES
            if (mCount < moveMaxSamples) {
                mAz[mCount] = preAz[k]
                mDt[mCount] = preDt[k]
                mGx[mCount] = preGx[k]
                mGy[mCount] = preGy[k]
                mGz[mCount] = preGz[k]
                mRotEnergyRad += preGyro[k] * preDt[k]
                if (preGyro[k] > mPeakGyroRad) mPeakGyroRad = preGyro[k]
                mCount += 1
            }
        }
        preCount = 0
    }

    private fun appendMoveSample(
        az: Float,
        dtSec: Float,
        gyroMag: Float,
        gx: Float,
        gy: Float,
        gz: Float,
        hasLin: Boolean,
        frame: FusedFrame,
    ) {
        if (mCount < moveMaxSamples) {
            mAz[mCount] = az
            mDt[mCount] = dtSec
            mGx[mCount] = gx
            mGy[mCount] = gy
            mGz[mCount] = gz
            mCount += 1
        }
        mRotEnergyRad += gyroMag * dtSec
        if (gyroMag > mPeakGyroRad) mPeakGyroRad = gyroMag
        if (hasLin) mHasLinAccel = true

        // Initialize dominant rotation axis for turning-point detection once move is clearly underway
        if (!tpHasRefAxis && frame.hasGyro && gyroMag >= config.mfGyroNoiseMaxRad * 1.1f) {
            tpRefAxisX = frame.wx / gyroMag
            tpRefAxisY = frame.wy / gyroMag
            tpRefAxisZ = frame.wz / gyroMag
            tpHasRefAxis = true
        }
    }

    private fun checkTurningPointReversal(frame: FusedFrame, dtMs: Long, nowMs: Long): Boolean {
        if (!tpHasRefAxis) return false
        val proj = frame.wx * tpRefAxisX + frame.wy * tpRefAxisY + frame.wz * tpRefAxisZ
        if (!tpReversalArmed && proj < -config.mfGyroNoiseMaxRad * 1.1f) {
            tpReversalArmed = true
            tpReversalMs = dtMs
            tpPeakGx = curGx; tpPeakGy = curGy; tpPeakGz = curGz
            tpPeakSampleIdx = mCount - 1
        } else if (tpReversalArmed) {
            if (proj < -config.mfGyroNoiseMaxRad * 0.7f) {
                tpReversalMs += dtMs
                if (tpReversalMs >= config.mfTurningPointMinMs) {
                    val swingDeg = angleBetweenUnitDeg(mPrevHoldGx, mPrevHoldGy, mPrevHoldGz, tpPeakGx, tpPeakGy, tpPeakGz)
                    return swingDeg >= config.mfMinGravChangeFloorDeg * 1.3f
                }
            } else {
                tpReversalArmed = false
                tpReversalMs = 0L
            }
        }
        return false
    }

    private fun closeMoveWithTurningPoint(nowMs: Long, listener: SegmentListener?): Int {
        val splitIdx = tpPeakSampleIdx.coerceIn(2, mCount)
        val savedCount = mCount
        mCount = splitIdx
        val deltaH = integrateMoveZupt(mPrevHoldMeanAz)
        mCount = savedCount
        currentRelHeightM = (currentRelHeightM + deltaH).coerceIn(-1.8f, 0.8f)

        val gravAngleDeg = angleBetweenUnitDeg(mPrevHoldGx, mPrevHoldGy, mPrevHoldGz, tpPeakGx, tpPeakGy, tpPeakGz)
        val tpHoldIdx = writeHold(
            startMs = nowMs - tpReversalMs,
            endMs = nowMs,
            gx = tpPeakGx,
            gy = tpPeakGy,
            gz = tpPeakGz,
            heightM = currentRelHeightM,
            meanAz = 0f,
            isTurningPoint = true,
        )
        val moveIdx = writeMove(
            startMs = mStartMs,
            endMs = nowMs - tpReversalMs,
            fromHoldIdx = mFromHoldIdx,
            toHoldIdx = tpHoldIdx,
            gravAngleDeg = gravAngleDeg,
            deltaHM = deltaH,
            rotEnergyRad = mRotEnergyRad,
            peakGyroRad = mPeakGyroRad,
            slipSuspected = false,
            hasLinAccel = mHasLinAccel,
        )
        lastConfirmedHoldIdx = tpHoldIdx
        tpHasRefAxis = false
        tpReversalArmed = false
        tpReversalMs = 0L
        if (tpHoldIdx >= 0) listener?.onHoldClosed(tpHoldIdx)
        if (moveIdx >= 0) listener?.onMoveClosed(moveIdx)
        return moveIdx
    }

    private fun closeActiveHold(endMs: Long, isTurningPoint: Boolean): Int {
        if (!activeHoldConfirmed) {
            activeHoldSamples = 0
            activeHoldEmittedIdx = -1
            return -1
        }
        val gx = meanHoldGx()
        val gy = meanHoldGy()
        val gz = meanHoldGz()
        val meanAz = if (activeHoldSamples > 0) (activeHoldAzSum / activeHoldSamples).toFloat() else 0f
        val idx = if (activeHoldEmittedIdx in 0 until HOLD_CAP) {
            val h = activeHoldEmittedIdx
            holdEndMs[h] = endMs
            holdDurMs[h] = (endMs - holdStartMs[h]).coerceAtLeast(0L)
            holdGx[h] = gx; holdGy[h] = gy; holdGz[h] = gz
            holdMeanAz[h] = meanAz
            holdIsTurningPoint[h] = isTurningPoint
            h
        } else {
            writeHold(currentHoldStartMs, endMs, gx, gy, gz, currentRelHeightM, meanAz, isTurningPoint)
        }
        lastConfirmedHoldIdx = idx
        activeHoldSamples = 0
        activeHoldEmittedIdx = -1
        activeHoldConfirmed = false
        return idx
    }

    /**
     * Integrates vertical acceleration projected on gravity with:
     * 1. Residual bias estimated from bounding holds on both sides (`0.5 * (prevMeanAz + nextMeanAz)`).
     * 2. Linear ZUPT velocity de-drift (`v(0) = 0`, `v(T) = 0`).
     */
    private fun integrateMoveZupt(nextHoldMeanAz: Float): Float {
        if (!mHasLinAccel || mCount < 2) return 0f
        // Include margin samples of arriving hold; subtract residual bias estimated from both holds
        val bias = 0.5f * (mPrevHoldMeanAz + nextHoldMeanAz)
        val n = mCount
        mVel[0] = 0f
        var totalT = 0f
        for (i in 1 until n) {
            val a0 = (mAz[i - 1] - bias)
            val a1 = (mAz[i] - bias)
            val dt = mDt[i].coerceIn(0.005f, 0.25f)
            mVel[i] = mVel[i - 1] + 0.5f * (a0 + a1) * dt
            totalT += dt
        }
        if (totalT <= 0.01f) return 0f
        val vEnd = mVel[n - 1]
        if (!vEnd.isFinite()) return 0f

        var tAcc = 0f
        var disp = 0f
        var prevV = 0f
        for (i in 1 until n) {
            val dt = mDt[i].coerceIn(0.005f, 0.25f)
            tAcc += dt
            val currV = mVel[i] - vEnd * (tAcc / totalT)
            disp += 0.5f * (prevV + currV) * dt
            prevV = currV
        }
        return if (disp.isFinite()) disp.coerceIn(-1.6f, 1.6f) else 0f
    }

    private fun pushPreTrigger(az: Float, dtSec: Float, gyroMag: Float, gx: Float, gy: Float, gz: Float) {
        preAz[preHead] = az
        preDt[preHead] = dtSec
        preGyro[preHead] = gyroMag
        preGx[preHead] = gx
        preGy[preHead] = gy
        preGz[preHead] = gz
        preHead = (preHead + 1) % MARGIN_SAMPLES
        if (preCount < MARGIN_SAMPLES) preCount += 1
    }

    private fun meanHoldGx(): Float {
        if (activeHoldSamples <= 0) return curGx
        val m = sqrt(
            (activeHoldGxSum * activeHoldGxSum + activeHoldGySum * activeHoldGySum + activeHoldGzSum * activeHoldGzSum).toFloat()
        ).coerceAtLeast(1e-5f)
        return (activeHoldGxSum / m).toFloat()
    }

    private fun meanHoldGy(): Float {
        if (activeHoldSamples <= 0) return curGy
        val m = sqrt(
            (activeHoldGxSum * activeHoldGxSum + activeHoldGySum * activeHoldGySum + activeHoldGzSum * activeHoldGzSum).toFloat()
        ).coerceAtLeast(1e-5f)
        return (activeHoldGySum / m).toFloat()
    }

    private fun meanHoldGz(): Float {
        if (activeHoldSamples <= 0) return curGz
        val m = sqrt(
            (activeHoldGxSum * activeHoldGxSum + activeHoldGySum * activeHoldGySum + activeHoldGzSum * activeHoldGzSum).toFloat()
        ).coerceAtLeast(1e-5f)
        return (activeHoldGzSum / m).toFloat()
    }

    private fun writeHold(
        startMs: Long,
        endMs: Long,
        gx: Float,
        gy: Float,
        gz: Float,
        heightM: Float,
        meanAz: Float,
        isTurningPoint: Boolean,
    ): Int {
        val idx = holdWriteIdx
        holdStartMs[idx] = startMs
        holdEndMs[idx] = endMs
        holdDurMs[idx] = (endMs - startMs).coerceAtLeast(0L)
        holdGx[idx] = gx
        holdGy[idx] = gy
        holdGz[idx] = gz
        holdHeightM[idx] = heightM
        holdMeanAz[idx] = meanAz
        holdIsTurningPoint[idx] = isTurningPoint
        holdIsStanding[idx] = false
        holdWriteIdx = (holdWriteIdx + 1) % HOLD_CAP
        if (holdCount < HOLD_CAP) holdCount += 1
        return idx
    }

    private fun writeMove(
        startMs: Long,
        endMs: Long,
        fromHoldIdx: Int,
        toHoldIdx: Int,
        gravAngleDeg: Float,
        deltaHM: Float,
        rotEnergyRad: Float,
        peakGyroRad: Float,
        slipSuspected: Boolean,
        hasLinAccel: Boolean,
    ): Int {
        val idx = moveWriteIdx
        moveStartMs[idx] = startMs
        moveEndMs[idx] = endMs
        moveDurMs[idx] = (endMs - startMs).coerceAtLeast(0L)
        moveFromHold[idx] = fromHoldIdx
        moveToHold[idx] = toHoldIdx
        moveGravAngleDeg[idx] = gravAngleDeg
        moveDeltaHM[idx] = deltaHM
        moveRotEnergyRad[idx] = rotEnergyRad
        movePeakGyroRad[idx] = peakGyroRad
        moveSlipSuspected[idx] = slipSuspected
        moveHasLinAccel[idx] = hasLinAccel
        moveWriteIdx = (moveWriteIdx + 1) % MOVE_CAP
        if (moveCount < MOVE_CAP) moveCount += 1
        return idx
    }

    fun reset() {
        holdCount = 0
        holdWriteIdx = 0
        moveCount = 0
        moveWriteIdx = 0
        inHold = false
        currentHoldStartMs = Long.MIN_VALUE
        currentRelHeightM = 0f
        lpInitialized = false
        hasUnitGrav = false
        activeHoldGxSum = 0.0; activeHoldGySum = 0.0; activeHoldGzSum = 0.0; activeHoldAzSum = 0.0
        activeHoldSamples = 0
        activeHoldConfirmed = false
        activeHoldEmittedIdx = -1
        holdQuietStartMs = Long.MIN_VALUE
        jitterActive = false
        jitterStartMs = Long.MIN_VALUE
        preHead = 0; preCount = 0
        mCount = 0; mQuietRunMs = 0L; mArrivalCount = 0
        tpHasRefAxis = false; tpReversalMs = 0L; tpReversalArmed = false; tpPeakSampleIdx = -1
        hasPrevRawG = false
        prevTsMs = Long.MIN_VALUE
        lastConfirmedHoldIdx = -1
    }

    companion object {
        const val HOLD_CAP: Int = 64
        const val MOVE_CAP: Int = 64
        const val MARGIN_SAMPLES: Int = 12
        private const val DEG_TO_RAD: Float = (PI / 180.0).toFloat()
        private const val RAD_TO_DEG: Float = (180.0 / PI).toFloat()

        fun angleBetweenUnitDeg(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float): Float {
            val dot = (ax * bx + ay * by + az * bz).coerceIn(-1f, 1f)
            return acos(dot) * RAD_TO_DEG
        }
    }
}
