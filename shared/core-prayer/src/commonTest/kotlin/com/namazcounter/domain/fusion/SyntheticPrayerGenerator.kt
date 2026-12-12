package com.namazcounter.domain.fusion

import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.PoseIndex
import com.namazcounter.domain.TrackingMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Deterministic 50 Hz synthetic multi-sensor and camera pose generator used across Part D tests.
 *
 * Produces realistic quaternion trajectories (minimum-jerk transitions about a configurable hinge axis),
 * world-frame vertical minimum-jerk acceleration profiles, seeded Gaussian noise, optional barometer,
 * proximity/light cues for prayer mat, walking artefacts (1.8 Hz cadence + STEP), handling spikes,
 * and sensor gaps.
 */
class SyntheticPrayerGenerator(
    private val seed: Long = 42L,
    val rateHz: Int = 50,
    val includeRotVec: Boolean = true,
    val includeGyro: Boolean = true,
    val includeBarometer: Boolean = true,
    val pocketRotationDeg: Float = 0f,
    val noiseScale: Float = 1.0f,
) {
    private val rng = Random(seed)
    private val dtSec = 1f / rateHz.toFloat()
    private val dtNs = 1_000_000_000L / rateHz.toLong()
    private val g = 9.80665f
    private val degToRad = (PI / 180.0).toFloat()

    // Base upright portrait quaternion (+90 deg about X) optionally rotated by pocketRotationDeg around vertical Y
    val qQiyam: Quat = mulQuat(
        Quat.fromAxisAngle(1f, 0f, 0f, (PI / 2.0).toFloat()),
        Quat.fromAxisAngle(0f, 1f, 0f, pocketRotationDeg * degToRad),
    )

    // Physical sagittal hinge axis in Qiyam device frame (rotates opposite to pocketRotationDeg so forward world motion stays consistent)
    private val hingeX = cos(-pocketRotationDeg * degToRad)
    private val hingeY = 0f
    private val hingeZ = sin(-pocketRotationDeg * degToRad)

    data class MotionWaypoint(
        val flexDeg: Float,
        val heightM: Float,
        val holdMs: Long,
        val transitionMs: Long = 1_200L,
        val lateralDeg: Float = 0f,
        val twistDeg: Float = 0f,
        val proxNear: Boolean = true,
        val lightLux: Float = 5f,
        val floorImpulseMps2: Float = 0f,
        val sigMotionAtStart: Boolean = false,
        val holdLinNoiseMps2: Float = 0f,
    )

    private var currentNs: Long = 1_000_000_000L
    private var curFlexDeg: Float = 0f
    private var curHeightM: Float = 0f
    private var curLatDeg: Float = 0f
    private var curTwistDeg: Float = 0f
    private val eventBuf = RawSensorEvent()

    val currentTimeMs: Long
        get() = currentNs / 1_000_000L

    fun advanceGapMs(gapMs: Long) {
        currentNs += gapMs * 1_000_000L
    }

    /** Generates a calibrated full-prayer sequence of waypoints for [mode] with [rakats] at [rakatDurationSec]. */
    fun buildPrayerWaypoints(
        mode: TrackingMode,
        rakats: Int,
        rakatDurationSec: Int,
        includeMiddleTashahhud: Boolean = rakats >= 3,
        finalTashahhudSec: Int = 8,
    ): List<MotionWaypoint> {
        val out = mutableListOf<MotionWaypoint>()
        val scale = rakatDurationSec / 35.0
        val qiyamMs = (9_000 * scale).toLong().coerceAtLeast(3_000L)
        val rukuMs = (3_500 * scale).toLong().coerceAtLeast(1_500L)
        val itidalMs = (2_200 * scale).toLong().coerceAtLeast(1_100L)
        val sajdaMs = (3_800 * scale).toLong().coerceAtLeast(1_500L)
        val jalsaMs = (2_200 * scale).toLong().coerceAtLeast(1_000L)
        val transMs = (1_100 * scale).toLong().coerceIn(700L, 1_800L)

        // Initial Qiyam settle
        out.add(waypointFor(mode, "QIYAM", holdMs = 2_000L, transitionMs = 200L))

        for (r in 1..rakats) {
            out.add(waypointFor(mode, "QIYAM", holdMs = qiyamMs, transitionMs = transMs))
            out.add(waypointFor(mode, "RUKU", holdMs = rukuMs, transitionMs = transMs))
            out.add(waypointFor(mode, "ITIDAL", holdMs = itidalMs, transitionMs = transMs))
            out.add(waypointFor(mode, "SAJDA", holdMs = sajdaMs, transitionMs = transMs))
            out.add(waypointFor(mode, "JALSA", holdMs = jalsaMs, transitionMs = transMs))
            out.add(waypointFor(mode, "SAJDA", holdMs = sajdaMs, transitionMs = transMs))

            val isFinal = r == rakats
            val isMiddleTashahhud = includeMiddleTashahhud && r == 2 && rakats >= 3
            if (isFinal) {
                out.add(waypointFor(mode, "JALSA", holdMs = finalTashahhudSec * 1_000L, transitionMs = transMs))
            } else if (isMiddleTashahhud) {
                out.add(waypointFor(mode, "JALSA", holdMs = (5_000 * scale).toLong().coerceAtLeast(2_000L), transitionMs = transMs))
            } else {
                // Direct rise to next rakat's Qiyam
                out.add(waypointFor(mode, "QIYAM", holdMs = 1_200L, transitionMs = transMs))
            }
        }
        return out
    }

    fun waypointFor(
        mode: TrackingMode,
        posture: String,
        holdMs: Long,
        transitionMs: Long = 1_000L,
    ): MotionWaypoint = when (mode) {
        TrackingMode.POCKET_CHEST -> when (posture) {
            "QIYAM", "ITIDAL" -> MotionWaypoint(0f, 0f, holdMs, transitionMs)
            "RUKU" -> MotionWaypoint(84f, -0.20f, holdMs, transitionMs)
            "SAJDA" -> MotionWaypoint(126f, -0.95f, holdMs, transitionMs)
            "JALSA" -> MotionWaypoint(12f, -0.46f, holdMs, transitionMs)
            else -> MotionWaypoint(0f, 0f, holdMs, transitionMs)
        }
        TrackingMode.POCKET_TROUSER -> when (posture) {
            "QIYAM", "ITIDAL" -> MotionWaypoint(0f, 0f, holdMs, transitionMs)
            "RUKU" -> MotionWaypoint(18f, -0.04f, holdMs, transitionMs)
            "SAJDA" -> MotionWaypoint(52f, -0.45f, holdMs, transitionMs)
            "JALSA" -> MotionWaypoint(96f, -0.32f, holdMs, transitionMs)
            else -> MotionWaypoint(0f, 0f, holdMs, transitionMs)
        }
        TrackingMode.PRAYER_MAT -> when (posture) {
            "SAJDA" -> MotionWaypoint(
                flexDeg = 0f, heightM = 0f, holdMs = holdMs, transitionMs = 200L,
                proxNear = true, lightLux = 10f, floorImpulseMps2 = 0.25f,
            )
            else -> MotionWaypoint(
                flexDeg = 0f, heightM = 0f, holdMs = holdMs, transitionMs = 200L,
                proxNear = false, lightLux = 120f, floorImpulseMps2 = 0f,
            )
        }
        TrackingMode.CAMERA -> MotionWaypoint(0f, 0f, holdMs, transitionMs)
    }

    /** Streams a sequence of waypoints directly into [engine] at 50 Hz. */
    fun streamWaypoints(
        mode: TrackingMode,
        waypoints: List<MotionWaypoint>,
        engine: FusionEngine,
        onStep: ((StateMachineStepOutput) -> Unit)? = null,
    ) {
        val cb = FusionEngine.StepListener { out -> onStep?.invoke(out) }
        for (wp in waypoints) {
            if (wp.sigMotionAtStart) {
                eventBuf.set(RawSensorType.SIGNIFICANT_MOTION, 1f, 0f, 0f, 0f, currentNs, 3)
                engine.onRawEvent(eventBuf, cb)
            }
            // Minimum-jerk transition from current state to waypoint
            val transSteps = (wp.transitionMs / (1000L / rateHz)).toInt().coerceAtLeast(1)
            val f0 = curFlexDeg; val df = wp.flexDeg - f0
            val h0 = curHeightM; val dh = wp.heightM - h0
            val l0 = curLatDeg; val dl = wp.lateralDeg - l0
            val tw0 = curTwistDeg; val dtw = wp.twistDeg - tw0
            val durSec = (transSteps * dtSec).coerceAtLeast(0.05f)

            for (i in 1..transSteps) {
                val u = i.toFloat() / transSteps.toFloat()
                val s = 10f * u * u * u - 15f * u * u * u * u + 6f * u * u * u * u * u
                val sDot = (30f * u * u - 60f * u * u * u + 30f * u * u * u * u) / durSec
                val sDDot = (60f * u - 180f * u * u + 120f * u * u * u) / (durSec * durSec)

                val flex = f0 + df * s
                val flexRateRad = (df * degToRad) * sDot
                val height = h0 + dh * s
                val azWorld = dh * sDDot
                val lat = l0 + dl * s
                val twist = tw0 + dtw * s

                val impulse = if (i == transSteps && wp.floorImpulseMps2 > 0f) wp.floorImpulseMps2 else 0f
                emitOneSample(
                    mode = mode,
                    flexDeg = flex,
                    flexRateRad = flexRateRad,
                    latDeg = lat,
                    twistDeg = twist,
                    heightM = height,
                    azWorldMps2 = azWorld + impulse,
                    proxNear = if (u > 0.85f) wp.proxNear else false,
                    lightLux = if (u > 0.85f) wp.lightLux else 120f,
                    engine = engine,
                    cb = cb,
                )
            }
            curFlexDeg = wp.flexDeg
            curHeightM = wp.heightM
            curLatDeg = wp.lateralDeg
            curTwistDeg = wp.twistDeg

            // Hold phase
            val holdSteps = (wp.holdMs / (1000L / rateHz)).toInt().coerceAtLeast(1)
            for (i in 1..holdSteps) {
                val holdMotion = if (wp.holdLinNoiseMps2 > 0f) {
                    if ((i / 5) % 2 == 0) wp.holdLinNoiseMps2 else -wp.holdLinNoiseMps2
                } else {
                    0f
                }
                emitOneSample(
                    mode = mode,
                    flexDeg = curFlexDeg,
                    flexRateRad = 0f,
                    latDeg = curLatDeg,
                    twistDeg = curTwistDeg,
                    heightM = curHeightM,
                    azWorldMps2 = holdMotion,
                    proxNear = wp.proxNear,
                    lightLux = wp.lightLux,
                    engine = engine,
                    cb = cb,
                )
            }
        }
    }

    /** Streams realistic 1.8 Hz walking with stride bounce (and optional STEP events) for [durationSec]. */
    fun streamWalking(
        mode: TrackingMode,
        durationSec: Int,
        engine: FusionEngine,
        withStepEvents: Boolean = false,
        stepHz: Float = 1.8f,
        onStep: ((StateMachineStepOutput) -> Unit)? = null,
    ) {
        val cb = FusionEngine.StepListener { out -> onStep?.invoke(out) }
        val totalSteps = durationSec * rateHz
        val stepPeriodFrames = (rateHz / stepHz).toInt().coerceAtLeast(10)
        for (i in 0 until totalSteps) {
            val t = i * dtSec
            val phase = (2.0 * PI * stepHz * t).toFloat()
            // Trouser thigh swings +/-28 deg at stride frequency (0.9 Hz); chest bounces vertically at 1.8 Hz
            val flex = if (mode == TrackingMode.POCKET_TROUSER) 22f * sin(phase * 0.5f) else 6f * sin(phase)
            val flexRate = if (mode == TrackingMode.POCKET_TROUSER) {
                (22f * degToRad) * (PI.toFloat() * stepHz) * cos(phase * 0.5f)
            } else 0f
            val bounceAz = 2.4f * sin(phase) + 0.6f * sin(2f * phase)
            if (withStepEvents && i > 0 && i % stepPeriodFrames == 0) {
                eventBuf.set(RawSensorType.STEP, 1f, 0f, 0f, 0f, currentNs, 3)
                engine.onRawEvent(eventBuf, cb)
            }
            emitOneSample(
                mode = mode,
                flexDeg = flex,
                flexRateRad = flexRate,
                latDeg = 4f * sin(phase * 0.5f),
                twistDeg = 3f * cos(phase * 0.5f),
                heightM = 0.03f * sin(phase),
                azWorldMps2 = bounceAz,
                proxNear = true,
                lightLux = 5f,
                engine = engine,
                cb = cb,
            )
        }
    }

    /** Builds a synthetic 33-point camera [PoseFrame] with optional 15-deg camera roll. */
    fun buildCameraPoseFrame(
        posture: String,
        tsMs: Long,
        cameraRollDeg: Float = 0f,
    ): PoseFrame {
        val (torsoDeg, hipDropNorm, kneeFolded, headBelowHip) = when (posture) {
            "QIYAM", "ITIDAL" -> Quad(6f, 0.0f, false, false)
            "RUKU" -> Quad(84f, 0.12f, false, false)
            "SAJDA" -> Quad(124f, 0.92f, true, true)
            "JALSA" -> Quad(14f, 0.88f, true, false)
            else -> Quad(6f, 0.0f, false, false)
        }
        val rollRad = cameraRollDeg * degToRad
        val lms = MutableList(PoseIndex.COUNT) { Landmark(0.5f, 0.5f, 0f, 0.95f) }
        val trueHipY = 0.48f + hipDropNorm * 0.22f
        val torsoLen = 0.22f
        val rad = torsoDeg * degToRad
        val shTrueX = 0.50f + torsoLen * sin(rad)
        val shTrueY = trueHipY - torsoLen * cos(rad)
        val noseTrueX = shTrueX + 0.06f * sin(rad)
        val noseTrueY = if (headBelowHip) trueHipY + 0.05f else shTrueY - 0.06f * cos(rad)
        val kneeTrueX = if (kneeFolded) 0.50f + 0.14f else 0.50f
        val kneeTrueY = if (kneeFolded) trueHipY + 0.08f else trueHipY + 0.18f
        val ankleTrueX = if (kneeFolded) 0.50f - 0.04f else 0.50f
        val ankleTrueY = if (kneeFolded) trueHipY + 0.12f else trueHipY + 0.36f

        fun rot(x: Float, y: Float): Landmark {
            val dx = x - 0.5f
            val dy = y - 0.5f
            val rx = 0.5f + dx * cos(rollRad) + dy * sin(rollRad) + gaussianNoise(0.002f)
            val ry = 0.5f - dx * sin(rollRad) + dy * cos(rollRad) + gaussianNoise(0.002f)
            return Landmark(rx.coerceIn(0f, 1f), ry.coerceIn(0f, 1f), 0f, 0.95f)
        }

        lms[PoseIndex.NOSE] = rot(noseTrueX, noseTrueY)
        lms[PoseIndex.LEFT_SHOULDER] = rot(shTrueX - 0.03f, shTrueY)
        lms[PoseIndex.RIGHT_SHOULDER] = rot(shTrueX + 0.03f, shTrueY)
        lms[PoseIndex.LEFT_HIP] = rot(0.47f, trueHipY)
        lms[PoseIndex.RIGHT_HIP] = rot(0.53f, trueHipY)
        lms[PoseIndex.LEFT_KNEE] = rot(kneeTrueX - 0.02f, kneeTrueY)
        lms[PoseIndex.RIGHT_KNEE] = rot(kneeTrueX + 0.02f, kneeTrueY)
        lms[PoseIndex.LEFT_ANKLE] = rot(ankleTrueX - 0.02f, ankleTrueY)
        lms[PoseIndex.RIGHT_ANKLE] = rot(ankleTrueX + 0.02f, ankleTrueY)
        return PoseFrame(lms, tsMs)
    }

    private data class Quad(val a: Float, val b: Float, val c: Boolean, val d: Boolean)

    private fun emitOneSample(
        mode: TrackingMode,
        flexDeg: Float,
        flexRateRad: Float,
        latDeg: Float,
        twistDeg: Float,
        heightM: Float,
        azWorldMps2: Float,
        proxNear: Boolean,
        lightLux: Float,
        engine: FusionEngine,
        cb: FusionEngine.StepListener,
    ) {
        val q: Quat = if (mode == TrackingMode.PRAYER_MAT) {
            Quat.IDENTITY
        } else {
            val qFlex = Quat.fromAxisAngle(hingeX, hingeY, hingeZ, flexDeg * degToRad)
            val latAxisX = -hingeZ; val latAxisZ = hingeX
            val qLat = Quat.fromAxisAngle(latAxisX, 0f, latAxisZ, latDeg * degToRad)
            val qTwist = Quat.fromAxisAngle(0f, 1f, 0f, twistDeg * degToRad)
            mulQuat(qQiyam, mulQuat(qFlex, mulQuat(qLat, qTwist)))
        }

        // Device gravity = conj(q) * (0, 0, +g)
        val gx = 2f * (q.x * q.z - q.w * q.y) * g + gaussianNoise(0.02f)
        val gy = 2f * (q.y * q.z + q.w * q.x) * g + gaussianNoise(0.02f)
        val gz = (1f - 2f * (q.x * q.x + q.y * q.y)) * g + gaussianNoise(0.02f)

        // Device linear accel = conj(q) * (0, 0, azWorld)
        val lx = 2f * (q.x * q.z - q.w * q.y) * azWorldMps2 + gaussianNoise(0.03f)
        val ly = 2f * (q.y * q.z + q.w * q.x) * azWorldMps2 + gaussianNoise(0.03f)
        val lz = (1f - 2f * (q.x * q.x + q.y * q.y)) * azWorldMps2 + gaussianNoise(0.03f)

        // Emit optional env channels first so aligned frame carries them on the same timestamp
        eventBuf.set(RawSensorType.PROXIMITY, if (proxNear) 0f else 5f, if (proxNear) 1f else 0f, 0f, 0f, currentNs, 3)
        engine.onRawEvent(eventBuf, cb)
        eventBuf.set(RawSensorType.LIGHT, lightLux, 0f, 0f, 0f, currentNs, 3)
        engine.onRawEvent(eventBuf, cb)

        if (includeBarometer) {
            val pressureHpa = 1013.25f - (heightM / 8.3f) + gaussianNoise(0.01f)
            eventBuf.set(RawSensorType.PRESSURE, pressureHpa, 0f, 0f, 0f, currentNs, 3)
            engine.onRawEvent(eventBuf, cb)
        }
        if (includeRotVec) {
            eventBuf.set(RawSensorType.GAME_ROTATION_VECTOR, q.x, q.y, q.z, q.w, currentNs, 3)
            engine.onRawEvent(eventBuf, cb)
        }
        if (includeGyro) {
            val wx = hingeX * flexRateRad + gaussianNoise(0.01f)
            val wy = hingeY * flexRateRad + gaussianNoise(0.01f)
            val wz = hingeZ * flexRateRad + gaussianNoise(0.01f)
            eventBuf.set(RawSensorType.GYRO, wx, wy, wz, 0f, currentNs, 3)
            engine.onRawEvent(eventBuf, cb)
        }
        eventBuf.set(RawSensorType.GRAVITY, gx, gy, gz, 0f, currentNs, 3)
        engine.onRawEvent(eventBuf, cb)
        eventBuf.set(RawSensorType.LINEAR_ACCEL, lx, ly, lz, 0f, currentNs, 3)
        engine.onRawEvent(eventBuf, cb)
        // ACCEL drives the uniform frame clock
        eventBuf.set(RawSensorType.ACCEL, gx + lx, gy + ly, gz + lz, 0f, currentNs, 3)
        engine.onRawEvent(eventBuf, cb)

        currentNs += dtNs
    }

    private fun gaussianNoise(sigma: Float): Float {
        if (noiseScale <= 0f || sigma <= 0f) return 0f
        val u1 = rng.nextDouble().coerceIn(1e-6, 1.0)
        val u2 = rng.nextDouble()
        val z0 = sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)
        return (z0 * sigma * noiseScale).toFloat()
    }

    companion object {
        fun mulQuat(a: Quat, b: Quat): Quat = Quat(
            x = a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
            y = a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
            z = a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w,
            w = a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z,
        ).normalized()
    }
}
