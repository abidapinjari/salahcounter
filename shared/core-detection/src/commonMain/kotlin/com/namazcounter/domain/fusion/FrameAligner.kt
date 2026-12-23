package com.namazcounter.domain.fusion

import com.namazcounter.domain.SensorGapDetector
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Time-aligned uniform-rate (default 50 Hz) sensor frame produced by [FrameAligner].
 *
 * Units & frames:
 * - [timestampMs]: monotonic milliseconds derived from boot-relative sensor timestamps.
 * - Quaternion ([qx], [qy], [qz], [qw]): unit quaternion rotating device frame to world frame (`+Z` up).
 * - Gravity ([gx], [gy], [gz]): device-frame gravity in `m/s²`.
 * - Raw accelerometer ([ax], [ay], [az]): device-frame specific force in `m/s²`.
 * - Linear acceleration ([linDevX], [linDevY], [linDevZ]): device-frame linear acceleration in `m/s²`.
 * - World linear acceleration ([linWorldX], [linWorldY], [linWorldZ]): world-frame linear acceleration in `m/s²` (`+Z` up).
 * - Gyroscope ([wx], [wy], [wz]): device-frame angular velocity in `rad/s`.
 * - [pressureHpa]: barometric pressure in `hPa` (valid when [hasPressure] is true).
 * - [proximityNear]: true when proximity sensor is covered/near (valid when [hasProximity] is true).
 * - [lightLux]: ambient light in `lux` (valid when [hasLight] is true).
 * - `*AgeMs`: elapsed ms since the latest raw event on each channel (`Long.MAX_VALUE` if never received).
 *
 * Ownership contract:
 * [FrameAligner] reuses a single mutable [FusedFrame] instance on the hot path to avoid per-frame
 * allocations. Downstream stages read fields synchronously during `step(frame)`.
 */
class FusedFrame {
    var timestampMs: Long = 0L

    // Device -> world unit quaternion (from GAME_ROTATION_VECTOR or ROTATION_VECTOR)
    var hasRotationVector: Boolean = false
    var isGameRotationVector: Boolean = false
    var qx: Float = 0f
    var qy: Float = 0f
    var qz: Float = 0f
    var qw: Float = 1f
    var rotVecAgeMs: Long = Long.MAX_VALUE

    // Device-frame gravity (m/s^2)
    var hasGravity: Boolean = false
    var gx: Float = 0f
    var gy: Float = 9.80665f
    var gz: Float = 0f
    var gravityAgeMs: Long = Long.MAX_VALUE

    // Device-frame raw accelerometer (m/s^2)
    var hasAccel: Boolean = false
    var ax: Float = 0f
    var ay: Float = 9.80665f
    var az: Float = 0f
    var accelAgeMs: Long = Long.MAX_VALUE

    // Device-frame linear acceleration (m/s^2)
    var hasLinearAccel: Boolean = false
    var isAccelOnlyLinAccel: Boolean = false
    var linDevX: Float = 0f
    var linDevY: Float = 0f
    var linDevZ: Float = 0f
    var linAccelAgeMs: Long = Long.MAX_VALUE

    // World-frame linear acceleration (m/s^2, +Z up)
    var linWorldX: Float = 0f
    var linWorldY: Float = 0f
    var linWorldZ: Float = 0f

    // Device-frame gyroscope (rad/s)
    var hasGyro: Boolean = false
    var wx: Float = 0f
    var wy: Float = 0f
    var wz: Float = 0f
    var gyroAgeMs: Long = Long.MAX_VALUE

    // Environmental channels (hold-last with age)
    var hasPressure: Boolean = false
    var pressureHpa: Float = 0f
    var pressureAgeMs: Long = Long.MAX_VALUE

    var hasProximity: Boolean = false
    var proximityNear: Boolean = false
    var proximityDistanceCm: Float = 5f
    var proximityAgeMs: Long = Long.MAX_VALUE

    var hasLight: Boolean = false
    var lightLux: Float = 0f
    var lightAgeMs: Long = Long.MAX_VALUE

    // Discrete event pulses accumulated since previous emitted frame
    var stepEventsSinceLastFrame: Int = 0
    var lastStepTimestampMs: Long = Long.MIN_VALUE
    var significantMotionSinceLastFrame: Boolean = false
    var lastSignificantMotionMs: Long = Long.MIN_VALUE

    // Gap / sample-rate status
    var gapDetected: Boolean = false
    var gapDurationMs: Long = 0L
    var effectiveMotionHz: Float = 0f

    // Per-channel accuracies (reused primitive fields to avoid object allocation)
    var accelAccuracy: SensorChannelAccuracy = SensorChannelAccuracy.HIGH
    var gravityAccuracy: SensorChannelAccuracy = SensorChannelAccuracy.HIGH
    var linearAccelAccuracy: SensorChannelAccuracy = SensorChannelAccuracy.HIGH
    var gyroAccuracy: SensorChannelAccuracy = SensorChannelAccuracy.HIGH
    var rotVecAccuracy: SensorChannelAccuracy = SensorChannelAccuracy.HIGH
    var pressureAccuracy: SensorChannelAccuracy = SensorChannelAccuracy.HIGH
    var proximityAccuracy: SensorChannelAccuracy = SensorChannelAccuracy.HIGH
    var lightAccuracy: SensorChannelAccuracy = SensorChannelAccuracy.HIGH

    fun snapshotAccuracyState(): SensorAccuracyState = SensorAccuracyState(
        accel = accelAccuracy,
        gravity = gravityAccuracy,
        linearAccel = linearAccelAccuracy,
        gyro = gyroAccuracy,
        rotationVector = rotVecAccuracy,
        pressure = pressureAccuracy,
        proximity = proximityAccuracy,
        light = lightAccuracy,
    )

    fun reset() {
        timestampMs = 0L
        hasRotationVector = false
        isGameRotationVector = false
        qx = 0f; qy = 0f; qz = 0f; qw = 1f
        rotVecAgeMs = Long.MAX_VALUE
        hasGravity = false
        gx = 0f; gy = 9.80665f; gz = 0f
        gravityAgeMs = Long.MAX_VALUE
        hasAccel = false
        ax = 0f; ay = 9.80665f; az = 0f
        accelAgeMs = Long.MAX_VALUE
        hasLinearAccel = false
        isAccelOnlyLinAccel = false
        linDevX = 0f; linDevY = 0f; linDevZ = 0f
        linAccelAgeMs = Long.MAX_VALUE
        linWorldX = 0f; linWorldY = 0f; linWorldZ = 0f
        hasGyro = false
        wx = 0f; wy = 0f; wz = 0f
        gyroAgeMs = Long.MAX_VALUE
        hasPressure = false; pressureHpa = 0f; pressureAgeMs = Long.MAX_VALUE
        hasProximity = false; proximityNear = false; proximityDistanceCm = 5f; proximityAgeMs = Long.MAX_VALUE
        hasLight = false; lightLux = 0f; lightAgeMs = Long.MAX_VALUE
        stepEventsSinceLastFrame = 0
        lastStepTimestampMs = Long.MIN_VALUE
        significantMotionSinceLastFrame = false
        lastSignificantMotionMs = Long.MIN_VALUE
        gapDetected = false
        gapDurationMs = 0L
        effectiveMotionHz = 0f
        accelAccuracy = SensorChannelAccuracy.HIGH
        gravityAccuracy = SensorChannelAccuracy.HIGH
        linearAccelAccuracy = SensorChannelAccuracy.HIGH
        gyroAccuracy = SensorChannelAccuracy.HIGH
        rotVecAccuracy = SensorChannelAccuracy.HIGH
        pressureAccuracy = SensorChannelAccuracy.HIGH
        proximityAccuracy = SensorChannelAccuracy.HIGH
        lightAccuracy = SensorChannelAccuracy.HIGH
    }
}

/**
 * Time-aligns asynchronous [RawSensorEvent] streams onto a uniform `config.motionRateHz` (default 50 Hz)
 * grid using linear interpolation for motion channels (and shortest-path nlerp for quaternions) and
 * hold-last with age tracking for environmental channels.
 *
 * Also runs [SensorGapDetector] on the motion stream (`> frameGapFreezeMs` or `< lowRateHz` for
 * `> lowRateDurationMs`) and signals gaps on emitted [FusedFrame]s without fabricating intermediate frames.
 *
 * Units: timestamps in nanoseconds in (`timestampNanos`), emitted frames in milliseconds (`timestampMs`).
 * Frame: device frame for raw motion channels; world frame (`+Z` up) for `linWorld*` when quaternion is known.
 *
 * Zero heap allocations per sample after construction.
 */
class FrameAligner(
    private val config: FusionConfig = FusionConfig.DEFAULT,
    enforceMinRate: Boolean = true,
) {
    private val stepNs: Long = 1_000_000_000L / config.motionRateHz.coerceAtLeast(1)
    private val gapDetector = SensorGapDetector(
        maxGapMs = config.frameGapFreezeMs,
        minRateHz = config.lowRateHz,
        lowRateDurationMs = config.lowRateDurationMs,
        enforceMinRate = enforceMinRate,
    )

    private val outFrame = FusedFrame()

    // Reusable 2-point interpolation slots per motion channel (prev + curr)
    private class Vec3Channel {
        var hasPrev = false
        var hasCurr = false
        var prevNs = 0L
        var currNs = 0L
        var px = 0f; var py = 0f; var pz = 0f
        var cx = 0f; var cy = 0f; var cz = 0f

        fun push(ns: Long, x: Float, y: Float, z: Float) {
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return
            if (hasCurr && ns < currNs) return
            if (hasCurr) {
                hasPrev = true
                prevNs = currNs
                px = cx; py = cy; pz = cz
            }
            hasCurr = true
            currNs = ns
            cx = x; cy = y; cz = z
        }

        fun interpX(tNs: Long): Float = interp(px, cx, tNs)
        fun interpY(tNs: Long): Float = interp(py, cy, tNs)
        fun interpZ(tNs: Long): Float = interp(pz, cz, tNs)

        private fun interp(a: Float, b: Float, tNs: Long): Float {
            if (!hasPrev || currNs <= prevNs) return b
            if (tNs >= currNs) return b
            if (tNs <= prevNs) return a
            val alpha = (tNs - prevNs).toFloat() / (currNs - prevNs).toFloat()
            return a + (b - a) * alpha
        }

        fun reset() {
            hasPrev = false; hasCurr = false
            prevNs = 0L; currNs = 0L
            px = 0f; py = 0f; pz = 0f
            cx = 0f; cy = 0f; cz = 0f
        }
    }

    private class QuatChannel {
        var hasPrev = false
        var hasCurr = false
        var isGame = false
        var prevNs = 0L
        var currNs = 0L
        var px = 0f; var py = 0f; var pz = 0f; var pw = 1f
        var cx = 0f; var cy = 0f; var cz = 0f; var cw = 1f

        fun push(ns: Long, x: Float, y: Float, z: Float, w: Float, game: Boolean) {
            // Reject non-finite or degenerate quaternion samples before poisoning interpolation state
            if (!x.isFinite() || !y.isFinite() || !z.isFinite() || !w.isFinite()) return
            // Prefer GAME_ROTATION_VECTOR over magnetic ROTATION_VECTOR once seen
            if (isGame && !game) return
            if (hasCurr && ns < currNs) return
            var nx = x; var ny = y; var nz = z; var nw = w
            val magSq = nx * nx + ny * ny + nz * nz + nw * nw
            if (!magSq.isFinite() || magSq < 1e-6f) return
            val inv = 1f / sqrt(magSq)
            if (!inv.isFinite()) return
            nx *= inv; ny *= inv; nz *= inv; nw *= inv
            if (hasCurr) {
                hasPrev = true
                prevNs = currNs
                px = cx; py = cy; pz = cz; pw = cw
            }
            hasCurr = true
            if (game) isGame = true
            currNs = ns
            cx = nx; cy = ny; cz = nz; cw = nw
        }

        fun interpInto(tNs: Long, frame: FusedFrame) {
            if (!hasCurr) return
            if (!hasPrev || currNs <= prevNs || tNs >= currNs) {
                frame.qx = cx; frame.qy = cy; frame.qz = cz; frame.qw = cw
                return
            }
            if (tNs <= prevNs) {
                frame.qx = px; frame.qy = py; frame.qz = pz; frame.qw = pw
                return
            }
            val alpha = (tNs - prevNs).toFloat() / (currNs - prevNs).toFloat()
            // Shortest-path nlerp (flip second quaternion if dot < 0)
            val dot = px * cx + py * cy + pz * cz + pw * cw
            val sign = if (dot < 0f) -1f else 1f
            val rx = px + (cx * sign - px) * alpha
            val ry = py + (cy * sign - py) * alpha
            val rz = pz + (cz * sign - pz) * alpha
            val rw = pw + (cw * sign - pw) * alpha
            val mag = sqrt(rx * rx + ry * ry + rz * rz + rw * rw)
            if (!mag.isFinite() || mag < 1e-6f) {
                frame.qx = cx; frame.qy = cy; frame.qz = cz; frame.qw = cw
                return
            }
            frame.qx = rx / mag
            frame.qy = ry / mag
            frame.qz = rz / mag
            frame.qw = rw / mag
        }

        fun reset() {
            hasPrev = false; hasCurr = false; isGame = false
            prevNs = 0L; currNs = 0L
            px = 0f; py = 0f; pz = 0f; pw = 1f
            cx = 0f; cy = 0f; cz = 0f; cw = 1f
        }
    }

    private val accelCh = Vec3Channel()
    private val gravityCh = Vec3Channel()
    private val linAccelCh = Vec3Channel()
    private val gyroCh = Vec3Channel()
    private val quatCh = QuatChannel()

    // Fallback LPF gravity synthesized from raw ACCEL when hardware GRAVITY is absent
    private var synthGravityInit = false
    private var synthGx = 0f
    private var synthGy = 9.80665f
    private var synthGz = 0f

    // Environmental hold-last states
    private var hasPressure = false
    private var pressureHpa = 0f
    private var pressureNs = 0L

    private var hasProximity = false
    private var proximityNear = false
    private var proximityDistCm = 5f
    private var proximityNs = 0L

    private var hasLight = false
    private var lightLux = 0f
    private var lightNs = 0L

    // Discrete event accumulators
    private var pendingSteps = 0
    private var lastStepMs = Long.MIN_VALUE
    private var pendingSigMotion = false
    private var lastSigMotionMs = Long.MIN_VALUE

    // Per-channel accuracies
    private var accelAcc = SensorChannelAccuracy.HIGH
    private var gravityAcc = SensorChannelAccuracy.HIGH
    private var linAcc = SensorChannelAccuracy.HIGH
    private var gyroAcc = SensorChannelAccuracy.HIGH
    private var rotVecAcc = SensorChannelAccuracy.HIGH
    private var pressureAcc = SensorChannelAccuracy.HIGH
    private var proxAcc = SensorChannelAccuracy.HIGH
    private var lightAcc = SensorChannelAccuracy.HIGH

    // Uniform clock state
    private var clockInitialized = false
    private var nextEmitNs = 0L
    private var lastMotionTickNs = Long.MIN_VALUE
    private var lastPrimaryTickNs = Long.MIN_VALUE
    private var primaryClockSource: RawSensorType? = null
    // Asymmetric-batching failover confirmation state (prevents single batched secondary packets from stealing clock)
    private var failoverCandSource: RawSensorType? = null
    private var failoverCandTicks = 0
    private var failoverCandLastNs = Long.MIN_VALUE

    // Gap state latched for the next emitted frame
    private var pendingGap = false
    private var pendingGapDurationMs = 0L
    private var lastEffectiveHz = config.motionRateHz.toFloat()

    /** Total motion gaps detected since construction or last [reset]. */
    val totalGapsDetected: Int
        get() = gapDetector.totalGapsDetected

    internal val activePrimaryClockSource: RawSensorType?
        get() = primaryClockSource

    /** Updates channel accuracy from platform `onAccuracyChanged` callbacks. */
    fun onAccuracyChanged(type: RawSensorType, accuracyCode: Int) {
        val level = SensorChannelAccuracy.fromPlatformCode(accuracyCode)
        when (type) {
            RawSensorType.ACCEL -> accelAcc = level
            RawSensorType.GRAVITY -> gravityAcc = level
            RawSensorType.LINEAR_ACCEL -> linAcc = level
            RawSensorType.GYRO -> gyroAcc = level
            RawSensorType.GAME_ROTATION_VECTOR, RawSensorType.ROTATION_VECTOR -> rotVecAcc = level
            RawSensorType.PRESSURE -> pressureAcc = level
            RawSensorType.PROXIMITY -> proxAcc = level
            RawSensorType.LIGHT -> lightAcc = level
            RawSensorType.STEP, RawSensorType.SIGNIFICANT_MOTION -> Unit
        }
    }

    /**
     * Allocation-free listener invoked synchronously by [FrameAligner.onEvent] for each uniform-grid
     * [FusedFrame]. Implementations MUST NOT retain the [FusedFrame] reference beyond [onFrame].
     */
    fun interface FusedFrameListener {
        fun onFrame(frame: FusedFrame)
    }

    /**
     * Ingests one raw sensor event and invokes [listener] zero, one, or multiple times with
     * uniform-grid aligned [FusedFrame]s up to the event's timestamp.
     */
    fun onEvent(event: RawSensorEvent, listener: FusedFrameListener) {
        val tsNs = event.timestampNanos
        val tsMs = tsNs / 1_000_000L
        onAccuracyChanged(event.type, event.accuracy)

        when (event.type) {
            RawSensorType.ACCEL -> {
                if (!event.v0.isFinite() || !event.v1.isFinite() || !event.v2.isFinite()) return
                val hadPrevAccel = accelCh.hasCurr
                val prevAccelNs = accelCh.currNs
                accelCh.push(tsNs, event.v0, event.v1, event.v2)
                if (!synthGravityInit) {
                    synthGravityInit = true
                    synthGx = event.v0; synthGy = event.v1; synthGz = event.v2
                } else {
                    val dtSec = if (hadPrevAccel && tsNs > prevAccelNs) {
                        ((tsNs - prevAccelNs) / 1_000_000_000f).coerceIn(0.002f, 0.25f)
                    } else {
                        config.frameStepSec
                    }
                    val aMag = sqrt(event.v0 * event.v0 + event.v1 * event.v1 + event.v2 * event.v2)
                    val devFromG = kotlin.math.abs(aMag - config.gravityEarthMps2)
                    // When gyro is fresh, propagate synthetic gravity by body angular velocity (-w x g * dt)
                    // so fast bows do not inject gravity-rotation lag into synthLin = accel - synthG.
                    var predGx = synthGx
                    var predGy = synthGy
                    var predGz = synthGz
                    if (gyroCh.hasCurr && (tsNs - gyroCh.currNs) in -50_000_000L..200_000_000L) {
                        val wx = gyroCh.cx
                        val wy = gyroCh.cy
                        val wz = gyroCh.cz
                        if (wx.isFinite() && wy.isFinite() && wz.isFinite()) {
                            predGx = synthGx - (wy * synthGz - wz * synthGy) * dtSec
                            predGy = synthGy - (wz * synthGx - wx * synthGz) * dtSec
                            predGz = synthGz - (wx * synthGy - wy * synthGx) * dtSec
                            val pMag = sqrt(predGx * predGx + predGy * predGy + predGz * predGz)
                            if (pMag > 1e-3f && pMag.isFinite()) {
                                val scale = config.gravityEarthMps2 / pMag
                                predGx *= scale; predGy *= scale; predGz *= scale
                            }
                        }
                    }
                    val tau = if (devFromG >= config.stillLin) {
                        config.accelOnlyGravLpfTauSec
                    } else {
                        config.accelOnlyGravStillTauSec
                    }
                    val alpha = (tau / (tau + dtSec)).coerceIn(0.50f, 0.995f)
                    synthGx = alpha * predGx + (1f - alpha) * event.v0
                    synthGy = alpha * predGy + (1f - alpha) * event.v1
                    synthGz = alpha * predGz + (1f - alpha) * event.v2
                }
            }
            RawSensorType.GRAVITY -> {
                if (!event.v0.isFinite() || !event.v1.isFinite() || !event.v2.isFinite()) return
                gravityCh.push(tsNs, event.v0, event.v1, event.v2)
            }
            RawSensorType.LINEAR_ACCEL -> {
                if (!event.v0.isFinite() || !event.v1.isFinite() || !event.v2.isFinite()) return
                linAccelCh.push(tsNs, event.v0, event.v1, event.v2)
            }
            RawSensorType.GYRO -> {
                if (!event.v0.isFinite() || !event.v1.isFinite() || !event.v2.isFinite()) return
                gyroCh.push(tsNs, event.v0, event.v1, event.v2)
            }
            RawSensorType.GAME_ROTATION_VECTOR -> {
                if (!event.v0.isFinite() || !event.v1.isFinite() || !event.v2.isFinite() || !event.v3.isFinite()) return
                quatCh.push(tsNs, event.v0, event.v1, event.v2, event.v3, game = true)
            }
            RawSensorType.ROTATION_VECTOR -> {
                if (!event.v0.isFinite() || !event.v1.isFinite() || !event.v2.isFinite() || !event.v3.isFinite()) return
                quatCh.push(tsNs, event.v0, event.v1, event.v2, event.v3, game = false)
            }
            RawSensorType.PRESSURE -> {
                if (!event.v0.isFinite()) return
                if (tsNs >= pressureNs || !hasPressure) {
                    hasPressure = true
                    pressureHpa = event.v0
                    pressureNs = tsNs
                }
            }
            RawSensorType.PROXIMITY -> {
                if (!event.v0.isFinite() || !event.v1.isFinite()) return
                if (tsNs >= proximityNs || !hasProximity) {
                    hasProximity = true
                    proximityDistCm = event.v0
                    proximityNear = event.v1 > 0.5f
                    proximityNs = tsNs
                }
            }
            RawSensorType.LIGHT -> {
                if (!event.v0.isFinite()) return
                if (tsNs >= lightNs || !hasLight) {
                    hasLight = true
                    lightLux = event.v0.coerceAtLeast(0f)
                    lightNs = tsNs
                }
            }
            RawSensorType.STEP -> {
                pendingSteps += 1
                lastStepMs = tsMs
            }
            RawSensorType.SIGNIFICANT_MOTION -> {
                pendingSigMotion = true
                lastSigMotionMs = tsMs
            }
        }

        // Advance uniform clock on motion events, or on env events if no motion channel has arrived yet
        val shouldDriveClock = event.type.isMotionChannel ||
            (!clockInitialized && (event.type == RawSensorType.PROXIMITY || event.type == RawSensorType.LIGHT))
        if (!shouldDriveClock) return

        // Feed the gap detector using the primary motion pacing channel.
        // Guard against asymmetric HAL batching: require both primary inactivity (> frameGapFreezeMs)
        // AND bounded continuous secondary ticks before failing over primaryClockSource.
        if (event.type.isMotionChannel) {
            val paceSource = primaryClockSource
            val freezeNs = config.frameGapFreezeMs * 1_000_000L
            var failoverJustCompleted = false
            val isPaceEvent = if (paceSource == null) {
                primaryClockSource = event.type
                lastPrimaryTickNs = tsNs
                failoverCandSource = null
                failoverCandTicks = 0
                failoverCandLastNs = Long.MIN_VALUE
                true
            } else if (event.type == paceSource) {
                lastPrimaryTickNs = tsNs
                failoverCandSource = null
                failoverCandTicks = 0
                failoverCandLastNs = Long.MIN_VALUE
                true
            } else if (lastPrimaryTickNs != Long.MIN_VALUE && (tsNs - lastPrimaryTickNs) > freezeNs) {
                if (failoverCandSource == event.type &&
                    failoverCandLastNs != Long.MIN_VALUE &&
                    (tsNs - failoverCandLastNs) in 1L..FAILOVER_MAX_TICK_GAP_NS
                ) {
                    failoverCandTicks += 1
                    failoverCandLastNs = tsNs
                } else {
                    failoverCandSource = event.type
                    failoverCandTicks = 1
                    failoverCandLastNs = tsNs
                }
                if (failoverCandTicks >= FAILOVER_CONFIRM_TICKS) {
                    primaryClockSource = event.type
                    lastPrimaryTickNs = tsNs
                    failoverCandSource = null
                    failoverCandTicks = 0
                    failoverCandLastNs = Long.MIN_VALUE
                    failoverJustCompleted = true
                    true
                } else {
                    false
                }
            } else {
                failoverCandSource = null
                failoverCandTicks = 0
                failoverCandLastNs = Long.MIN_VALUE
                false
            }
            if (isPaceEvent) {
                // If secondary channel was continuously delivering motion frames during primary stall,
                // re-seed gapDetector cleanly so failover does not emit a spurious GAP_FROZEN.
                if (failoverJustCompleted && clockInitialized && (tsNs - nextEmitNs) <= freezeNs) {
                    gapDetector.reset()
                }
                val gapStatus = gapDetector.onSample(tsMs)
                if (!gapStatus.isOutOfOrder) {
                    lastEffectiveHz = gapStatus.effectiveHz
                    lastMotionTickNs = tsNs
                    if (gapStatus.hasGap) {
                        pendingGap = true
                        pendingGapDurationMs = gapStatus.gapDurationMs
                        clockInitialized = true
                        nextEmitNs = tsNs
                    }
                }
            }
        }

        if (!clockInitialized) {
            clockInitialized = true
            nextEmitNs = tsNs
        }

        val maxSpanNs = config.frameGapFreezeMs * 1_000_000L
        if (tsNs - nextEmitNs > maxSpanNs) {
            pendingGap = true
            pendingGapDurationMs = (tsNs - nextEmitNs) / 1_000_000L
            nextEmitNs = tsNs
        }

        while (nextEmitNs <= tsNs) {
            populateFrame(nextEmitNs)
            listener.onFrame(outFrame)
            pendingSteps = 0
            pendingSigMotion = false
            pendingGap = false
            pendingGapDurationMs = 0L
            nextEmitNs += stepNs
        }
    }

    private fun populateFrame(tNs: Long) {
        val f = outFrame
        val tMs = tNs / 1_000_000L
        f.timestampMs = tMs

        // Rotation vector
        f.hasRotationVector = quatCh.hasCurr
        f.isGameRotationVector = quatCh.isGame
        if (quatCh.hasCurr) {
            quatCh.interpInto(tNs, f)
            f.rotVecAgeMs = ((tNs - quatCh.currNs) / 1_000_000L).coerceAtLeast(0L)
        } else {
            f.qx = 0f; f.qy = 0f; f.qz = 0f; f.qw = 1f
            f.rotVecAgeMs = Long.MAX_VALUE
        }

        // Raw accel
        f.hasAccel = accelCh.hasCurr
        if (accelCh.hasCurr) {
            f.ax = accelCh.interpX(tNs)
            f.ay = accelCh.interpY(tNs)
            f.az = accelCh.interpZ(tNs)
            f.accelAgeMs = ((tNs - accelCh.currNs) / 1_000_000L).coerceAtLeast(0L)
        } else {
            f.accelAgeMs = Long.MAX_VALUE
        }

        // Gravity (prefer dedicated hardware gravity; synthesize from raw accel when absent)
        if (gravityCh.hasCurr) {
            f.hasGravity = true
            f.gx = gravityCh.interpX(tNs)
            f.gy = gravityCh.interpY(tNs)
            f.gz = gravityCh.interpZ(tNs)
            f.gravityAgeMs = ((tNs - gravityCh.currNs) / 1_000_000L).coerceAtLeast(0L)
        } else if (accelCh.hasCurr) {
            f.hasGravity = true
            f.gx = synthGx
            f.gy = synthGy
            f.gz = synthGz
            f.gravityAgeMs = f.accelAgeMs
        } else {
            f.hasGravity = false
            f.gravityAgeMs = Long.MAX_VALUE
        }

        // Linear acceleration (prefer dedicated hardware linear accel; synthesize accel - gravity when absent)
        if (linAccelCh.hasCurr) {
            f.hasLinearAccel = true
            f.isAccelOnlyLinAccel = false
            f.linDevX = linAccelCh.interpX(tNs)
            f.linDevY = linAccelCh.interpY(tNs)
            f.linDevZ = linAccelCh.interpZ(tNs)
            f.linAccelAgeMs = ((tNs - linAccelCh.currNs) / 1_000_000L).coerceAtLeast(0L)
        } else if (accelCh.hasCurr && f.hasGravity) {
            f.hasLinearAccel = true
            f.isAccelOnlyLinAccel = !gravityCh.hasCurr && !gyroCh.hasCurr
            f.linDevX = f.ax - f.gx
            f.linDevY = f.ay - f.gy
            f.linDevZ = f.az - f.gz
            f.linAccelAgeMs = f.accelAgeMs
        } else {
            f.hasLinearAccel = false
            f.isAccelOnlyLinAccel = false
            f.linDevX = 0f; f.linDevY = 0f; f.linDevZ = 0f
            f.linAccelAgeMs = Long.MAX_VALUE
        }

        // World-frame linear acceleration (+Z up)
        if (f.hasRotationVector && f.hasLinearAccel) {
            rotateDeviceToWorld(f.qx, f.qy, f.qz, f.qw, f.linDevX, f.linDevY, f.linDevZ, f)
        } else if (f.hasGravity && f.hasLinearAccel) {
            // Project linear acceleration along world up (-gravity_hat) when quaternion is absent
            val gMag = sqrt(f.gx * f.gx + f.gy * f.gy + f.gz * f.gz)
            if (gMag.isFinite() && gMag > 1e-3f) {
                // On Android/iOS, gravity vector points along apparent up (+9.81 along vertical axis pointing up)
                val ux = f.gx / gMag
                val uy = f.gy / gMag
                val uz = f.gz / gMag
                val linUp = f.linDevX * ux + f.linDevY * uy + f.linDevZ * uz
                f.linWorldX = 0f
                f.linWorldY = 0f
                f.linWorldZ = linUp
            } else {
                f.linWorldX = 0f; f.linWorldY = 0f; f.linWorldZ = 0f
            }
        } else {
            f.linWorldX = 0f; f.linWorldY = 0f; f.linWorldZ = 0f
        }

        // Gyroscope
        f.hasGyro = gyroCh.hasCurr
        if (gyroCh.hasCurr) {
            f.wx = gyroCh.interpX(tNs)
            f.wy = gyroCh.interpY(tNs)
            f.wz = gyroCh.interpZ(tNs)
            f.gyroAgeMs = ((tNs - gyroCh.currNs) / 1_000_000L).coerceAtLeast(0L)
        } else {
            f.wx = 0f; f.wy = 0f; f.wz = 0f
            f.gyroAgeMs = Long.MAX_VALUE
        }

        // Environmental channels (hold-last with age)
        f.hasPressure = hasPressure
        if (hasPressure) {
            f.pressureHpa = pressureHpa
            f.pressureAgeMs = ((tNs - pressureNs) / 1_000_000L).coerceAtLeast(0L)
        } else {
            f.pressureAgeMs = Long.MAX_VALUE
        }

        f.hasProximity = hasProximity
        if (hasProximity) {
            f.proximityNear = proximityNear
            f.proximityDistanceCm = proximityDistCm
            f.proximityAgeMs = ((tNs - proximityNs) / 1_000_000L).coerceAtLeast(0L)
        } else {
            f.proximityAgeMs = Long.MAX_VALUE
        }

        f.hasLight = hasLight
        if (hasLight) {
            f.lightLux = lightLux
            f.lightAgeMs = ((tNs - lightNs) / 1_000_000L).coerceAtLeast(0L)
        } else {
            f.lightAgeMs = Long.MAX_VALUE
        }

        // Discrete events
        f.stepEventsSinceLastFrame = pendingSteps
        f.lastStepTimestampMs = lastStepMs
        f.significantMotionSinceLastFrame = pendingSigMotion
        f.lastSignificantMotionMs = lastSigMotionMs

        // Gap state
        f.gapDetected = pendingGap
        f.gapDurationMs = pendingGapDurationMs
        f.effectiveMotionHz = lastEffectiveHz

        // Accuracies
        f.accelAccuracy = accelAcc
        f.gravityAccuracy = gravityAcc
        f.linearAccelAccuracy = linAcc
        f.gyroAccuracy = gyroAcc
        f.rotVecAccuracy = rotVecAcc
        f.pressureAccuracy = pressureAcc
        f.proximityAccuracy = proxAcc
        f.lightAccuracy = lightAcc
    }

    private fun rotateDeviceToWorld(
        qx: Float, qy: Float, qz: Float, qw: Float,
        vx: Float, vy: Float, vz: Float,
        out: FusedFrame,
    ) {
        // v' = q * (0, v) * q^-1 using cross-product form (allocation-free)
        val tx = 2f * (qy * vz - qz * vy)
        val ty = 2f * (qz * vx - qx * vz)
        val tz = 2f * (qx * vy - qy * vx)
        out.linWorldX = vx + qw * tx + (qy * tz - qz * ty)
        out.linWorldY = vy + qw * ty + (qz * tx - qx * tz)
        out.linWorldZ = vz + qw * tz + (qx * ty - qy * tx)
    }

    fun reset() {
        accelCh.reset()
        gravityCh.reset()
        linAccelCh.reset()
        gyroCh.reset()
        quatCh.reset()
        synthGravityInit = false
        synthGx = 0f; synthGy = config.gravityEarthMps2; synthGz = 0f
        hasPressure = false; pressureHpa = 0f; pressureNs = 0L
        hasProximity = false; proximityNear = false; proximityDistCm = 5f; proximityNs = 0L
        hasLight = false; lightLux = 0f; lightNs = 0L
        pendingSteps = 0; lastStepMs = Long.MIN_VALUE
        pendingSigMotion = false; lastSigMotionMs = Long.MIN_VALUE
        clockInitialized = false
        nextEmitNs = 0L
        lastMotionTickNs = Long.MIN_VALUE
        lastPrimaryTickNs = Long.MIN_VALUE
        primaryClockSource = null
        failoverCandSource = null
        failoverCandTicks = 0
        failoverCandLastNs = Long.MIN_VALUE
        pendingGap = false
        pendingGapDurationMs = 0L
        lastEffectiveHz = config.motionRateHz.toFloat()
        gapDetector.reset()
        outFrame.reset()
    }

    companion object {
        private const val FAILOVER_CONFIRM_TICKS: Int = 5
        private const val FAILOVER_MAX_TICK_GAP_NS: Long = 250_000_000L
    }
}
