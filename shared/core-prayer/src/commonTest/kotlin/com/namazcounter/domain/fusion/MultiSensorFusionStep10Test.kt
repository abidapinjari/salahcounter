package com.namazcounter.domain.fusion

import com.namazcounter.domain.SensorAvailabilityState
import com.namazcounter.domain.SensorHealthReport
import com.namazcounter.domain.TrackingMode
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Step 10 multi-sensor fusion tests (written test-first before production edits).
 * Simulates independent world-frame body physics (NEVER built from detector thresholds).
 */
class MultiSensorFusionStep10Test {

    private data class BodyStep(
        val bodyAngleDeg: Float,
        val heightM: Float,
        val holdMs: Long,
        val moveMs: Long = 900L,
        val rollDeg: Float = 0f,
        val yawDeg: Float = 0f,
        val bodyNoiseMps2: Float = 0.04f,
        val proxNear: Boolean = true,
        val lightLux: Float = 2f,
        val falseStepsOnMove: Int = 0,
        val sigMotionOnMove: Boolean = false,
        val baroJumpHpa: Float = 0f,
    )

    private data class SensorMask(
        val includeRotVec: Boolean = true,
        val includeGyro: Boolean = true,
        val includeGravity: Boolean = true,
        val includeLinAccel: Boolean = true,
        val includeBaro: Boolean = true,
        val includeProx: Boolean = true,
        val includeLight: Boolean = true,
        val dropRotVecAtMs: Long = Long.MAX_VALUE,
        val stuckGyroRad: Float? = null,
        val proxAlwaysFar: Boolean = false,
        val lightFlicker: Boolean = false,
        val baroNoiseHpa: Float = 0.01f,
        val baroDriftHpaPerMin: Float = 0f,
        val baroDoorSlamAtMs: Long = Long.MAX_VALUE,
    )

    private data class RunOutcome(
        val certain: Int,
        val uncertain: Int,
        val extra: Int,
        val missed: Int,
        val uncertainReasons: List<Int> = emptyList(),
        val baroUsedInHold: Boolean = false,
    ) {
        val totalVisible: Int get() = certain + uncertain
    }

    private fun qMul(a: Quat, b: Quat): Quat = Quat(
        x = a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
        y = a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
        z = a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w,
        w = a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z,
    ).normalized()

    private fun worldToDevice(q: Quat, vx: Float, vy: Float, vz: Float): FloatArray {
        val cx = -q.x; val cy = -q.y; val cz = -q.z; val cw = q.w
        val ix = cw * vx + cy * vz - cz * vy
        val iy = cw * vy + cz * vx - cx * vz
        val iz = cw * vz + cx * vy - cy * vx
        val iw = -cx * vx - cy * vy - cz * vz
        return floatArrayOf(
            ix * cw + iw * (-cx) + iy * (-cz) - iz * (-cy),
            iy * cw + iw * (-cy) + iz * (-cx) - ix * (-cz),
            iz * cw + iw * (-cz) + ix * (-cy) - iy * (-cx),
        )
    }

    private fun runBody(
        mode: TrackingMode,
        steps: List<BodyStep>,
        mask: SensorMask = SensorMask(),
        seed: Long = 1L,
        expectedRakats: Int = 4,
        initOrient: Quat = Quat.fromAxisAngle(1f, 0f, 0f, (PI / 2.0).toFloat()),
    ): RunOutcome {
        val rng = Random(seed)
        fun gauss(sigma: Float): Float {
            if (sigma <= 0f) return 0f
            val u1 = rng.nextDouble().coerceIn(1e-6, 1.0)
            val u2 = rng.nextDouble()
            return (sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2) * sigma).toFloat()
        }

        val engine = FusionEngine(mode, FusionConfig.DEFAULT)
        engine.motionFirstEnabled = true
        engine.setTargetRakats(expectedRakats.coerceAtLeast(1))
        val ev = RawSensorEvent()
        val g = 9.80665f
        val d2r = (PI / 180.0).toFloat()
        val dtMs = 20L
        val dtNs = dtMs * 1_000_000L
        var tsNs = 1_000_000_000L
        val startMs = tsNs / 1_000_000L

        var uncertain = 0
        val reasons = mutableListOf<Int>()
        val cb = FusionEngine.StepListener { out ->
            if (out.eventType == FusionEventType.UNCERTAIN_RAKAT) {
                uncertain += 1
                reasons.add(out.uncertainReasonBits)
            }
        }

        fun orient(angleDeg: Float, rollDeg: Float, yawDeg: Float): Quat {
            val qP = Quat.fromAxisAngle(1f, 0f, 0f, -angleDeg * d2r)
            val qR = Quat.fromAxisAngle(0f, 0f, 1f, rollDeg * d2r)
            val qY = Quat.fromAxisAngle(0f, 0f, 1f, yawDeg * d2r)
            return qMul(qY, qMul(qP, qMul(initOrient, qR)))
        }

        var prevQ = initOrient
        var baroUsed = false

        fun push(
            angleDeg: Float, rollDeg: Float, yawDeg: Float,
            hM: Float, azWorld: Float, noise: Float,
            proxNear: Boolean, lightLux: Float, baroJump: Float,
            stepPulse: Boolean, sigMotion: Boolean,
        ) {
            val nowMs = tsNs / 1_000_000L
            val elapsedMin = (nowMs - startMs) / 60_000f
            val q = orient(angleDeg, rollDeg, yawDeg)
            val dq = qMul(Quat(-prevQ.x, -prevQ.y, -prevQ.z, prevQ.w), q)
            val halfAngle = acos(dq.w.coerceIn(-1f, 1f))
            val s = sin(halfAngle)
            val wMag = (2f * halfAngle) / 0.02f
            val wx = if (s > 1e-4f) (dq.x / s) * wMag else 0f
            val wy = if (s > 1e-4f) (dq.y / s) * wMag else 0f
            val wz = if (s > 1e-4f) (dq.z / s) * wMag else 0f
            prevQ = q

            val gDev = worldToDevice(q, 0f, 0f, g)
            val lDev = worldToDevice(q, 0f, 0f, azWorld)
            val nx = gauss(noise); val ny = gauss(noise); val nz = gauss(noise)
            val gx = gDev[0] + gauss(0.015f); val gy = gDev[1] + gauss(0.015f); val gz = gDev[2] + gauss(0.015f)
            val lx = lDev[0] + nx; val ly = lDev[1] + ny; val lz = lDev[2] + nz

            if (mask.includeProx) {
                val pNear = if (mask.proxAlwaysFar) false else proxNear
                ev.set(RawSensorType.PROXIMITY, if (pNear) 0f else 5f, if (pNear) 1f else 0f, 0f, 0f, tsNs, 3)
                engine.onRawEvent(ev, cb)
            }
            if (mask.includeLight) {
                val lux = if (mask.lightFlicker && ((nowMs / 100L) % 2L == 0L)) 200f else lightLux
                ev.set(RawSensorType.LIGHT, lux, 0f, 0f, 0f, tsNs, 3)
                engine.onRawEvent(ev, cb)
            }
            if (mask.includeBaro && (nowMs % 100L == 0L)) {
                val slam = if (nowMs in mask.baroDoorSlamAtMs..(mask.baroDoorSlamAtMs + 400L)) 0.30f else 0f
                val pHpa = 1013.25f - (hM / 8.3f) + elapsedMin * mask.baroDriftHpaPerMin + baroJump + slam + gauss(mask.baroNoiseHpa)
                ev.set(RawSensorType.PRESSURE, pHpa, 0f, 0f, 0f, tsNs, 3)
                engine.onRawEvent(ev, cb)
                if (engine.kinematics.state.baroValid) baroUsed = true
            }
            if (stepPulse) {
                ev.set(RawSensorType.STEP, 1f, 0f, 0f, 0f, tsNs, 3)
                engine.onRawEvent(ev, cb)
            }
            if (sigMotion) {
                ev.set(RawSensorType.SIGNIFICANT_MOTION, 1f, 0f, 0f, 0f, tsNs, 3)
                engine.onRawEvent(ev, cb)
            }
            if (mask.includeRotVec && nowMs < mask.dropRotVecAtMs) {
                ev.set(RawSensorType.GAME_ROTATION_VECTOR, q.x, q.y, q.z, q.w, tsNs, 3)
                engine.onRawEvent(ev, cb)
            }
            if (mask.includeGyro) {
                val sg = mask.stuckGyroRad
                val ox = sg ?: (wx + gauss(0.01f))
                val oy = sg ?: (wy + gauss(0.01f))
                val oz = sg ?: (wz + gauss(0.01f))
                ev.set(RawSensorType.GYRO, ox, oy, oz, 0f, tsNs, 3)
                engine.onRawEvent(ev, cb)
            }
            if (mask.includeGravity) {
                ev.set(RawSensorType.GRAVITY, gx, gy, gz, 0f, tsNs, 3)
                engine.onRawEvent(ev, cb)
            }
            if (mask.includeLinAccel) {
                ev.set(RawSensorType.LINEAR_ACCEL, lx, ly, lz, 0f, tsNs, 3)
                engine.onRawEvent(ev, cb)
            }
            // Raw accel drives the clock (available on all phones)
            ev.set(RawSensorType.ACCEL, gx + lx, gy + ly, gz + lz, 0f, tsNs, 3)
            engine.onRawEvent(ev, cb)
            tsNs += dtNs
        }

        var cA = 0f; var cR = 0f; var cY = 0f; var cH = 0f
        if (steps.isNotEmpty()) {
            cA = steps[0].bodyAngleDeg; cR = steps[0].rollDeg; cY = steps[0].yawDeg; cH = steps[0].heightM
            prevQ = orient(cA, cR, cY)
        }
        // 2.6 s calm pocket lock at standing
        val lockN = 130
        repeat(lockN) {
            push(cA, cR, cY, cH, 0f, 0.02f, steps.firstOrNull()?.proxNear ?: true, steps.firstOrNull()?.lightLux ?: 2f, 0f, false, false)
        }
        for (st in steps) {
            val nMove = (st.moveMs / dtMs).toInt().coerceAtLeast(1)
            val dSec = nMove * 0.02f
            val stepInterval = if (st.falseStepsOnMove > 0) (nMove / st.falseStepsOnMove).coerceAtLeast(1) else 0
            for (i in 1..nMove) {
                val u = i.toFloat() / nMove.toFloat()
                val s = 10f * u * u * u - 15f * u * u * u * u + 6f * u * u * u * u * u
                val sdd = (60f * u - 180f * u * u + 120f * u * u * u) / (dSec * dSec)
                val sp = stepInterval > 0 && (i % stepInterval == 0)
                push(
                    cA + (st.bodyAngleDeg - cA) * s,
                    cR + (st.rollDeg - cR) * s,
                    cY + (st.yawDeg - cY) * s,
                    cH + (st.heightM - cH) * s,
                    (st.heightM - cH) * sdd,
                    st.bodyNoiseMps2,
                    st.proxNear,
                    st.lightLux,
                    st.baroJumpHpa,
                    sp,
                    st.sigMotionOnMove && i == 1,
                )
            }
            cA = st.bodyAngleDeg; cR = st.rollDeg; cY = st.yawDeg; cH = st.heightM
            val nHold = (st.holdMs / dtMs).toInt().coerceAtLeast(1)
            repeat(nHold) {
                push(cA, cR, cY, cH, 0f, st.bodyNoiseMps2, st.proxNear, st.lightLux, st.baroJumpHpa, false, false)
            }
        }
        val counted = engine.stateMachine.completedRakats
        val extra = (counted - expectedRakats).coerceAtLeast(0)
        val missed = (expectedRakats - (counted + uncertain)).coerceAtLeast(0)
        return RunOutcome(counted, uncertain, extra, missed, reasons, baroUsed)
    }

    private fun build4Rakats(
        rukuAngle: Float, rukuH: Float,
        sajdaAngle: Float, sajdaH: Float,
        jalsaAngle: Float, jalsaH: Float,
        includeRuku: Boolean = true,
        sajdaMs: Long = 2_400L,
        jalsaMs: Long = 1_400L,
        moveMs: Long = 900L,
        slipRollAtR2: Float = 0f,
        slipTiltAtR2: Float = 0f,
        falseSteps: Int = 0,
        sigMotion: Boolean = false,
        baroJumpAtR2: Float = 0f,
    ): List<BodyStep> {
        val list = mutableListOf<BodyStep>()
        var roll = 0f
        var tiltBias = 0f
        for (r in 1..4) {
            if (r == 2) {
                roll = slipRollAtR2
                tiltBias = slipTiltAtR2
            }
            val bJump = if (r == 2) baroJumpAtR2 else 0f
            list.add(BodyStep(tiltBias, 0f, 3_000L, moveMs, rollDeg = roll, baroJumpHpa = bJump))
            if (includeRuku) {
                list.add(BodyStep(rukuAngle + tiltBias, rukuH, 2_000L, moveMs, rollDeg = roll, falseStepsOnMove = falseSteps, sigMotionOnMove = sigMotion, baroJumpHpa = bJump))
                list.add(BodyStep(tiltBias, 0f, 1_500L, moveMs, rollDeg = roll, baroJumpHpa = bJump))
            }
            list.add(BodyStep(sajdaAngle + tiltBias, sajdaH, sajdaMs, moveMs, rollDeg = roll, falseStepsOnMove = falseSteps, sigMotionOnMove = sigMotion, baroJumpHpa = bJump))
            list.add(BodyStep(jalsaAngle + tiltBias, jalsaH, jalsaMs, moveMs, rollDeg = roll, falseStepsOnMove = falseSteps, baroJumpHpa = bJump))
            list.add(BodyStep(sajdaAngle + tiltBias, sajdaH, sajdaMs, moveMs, rollDeg = roll, falseStepsOnMove = falseSteps, baroJumpHpa = bJump))
            if (r == 4) {
                list.add(BodyStep(jalsaAngle + tiltBias, jalsaH, 4_000L, moveMs, rollDeg = roll, baroJumpHpa = bJump))
            } else if (r == 2) {
                list.add(BodyStep(jalsaAngle + tiltBias, jalsaH, 4_500L, moveMs, rollDeg = roll, baroJumpHpa = bJump))
                list.add(BodyStep(tiltBias, 0f, 2_000L, moveMs, rollDeg = roll, baroJumpHpa = bJump))
            } else {
                list.add(BodyStep(tiltBias, 0f, 2_000L, moveMs, rollDeg = roll, baroJumpHpa = bJump))
            }
        }
        return list
    }

    // --- 1. Complementary filter sign bug (must stay within a few deg of gravity for 60 s across orientations) ---
    @Test
    fun orientationWithoutRotVecStaysNearGravity60s() {
        val orientations = listOf(
            Quat.IDENTITY,
            Quat.fromAxisAngle(1f, 0f, 0f, (PI / 2.0).toFloat()),
            Quat.fromAxisAngle(1f, 0f, 0f, (PI / 3.0).toFloat()),
            qMul(Quat.fromAxisAngle(0f, 1f, 0f, (PI / 2.0).toFloat()), Quat.fromAxisAngle(1f, 0f, 0f, 0.4f)),
        )
        for ((idx, qTrue) in orientations.withIndex()) {
            val est = OrientationEstimator(FusionConfig.DEFAULT)
            val gDev = worldToDevice(qTrue, 0f, 0f, 9.80665f)
            val frame = FusedFrame()
            var tMs = 1_000L
            // Start slightly perturbed (5 deg) to verify filter CONVERGES toward measured gravity instead of diverging to 176 deg!
            var maxErrDeg = 0f
            repeat(3_000) { i ->
                frame.reset()
                frame.timestampMs = tMs
                frame.hasRotationVector = false
                frame.hasGyro = true
                frame.gyroAgeMs = 0L
                frame.wx = 0.005f // tiny bias simulating real MEMS gyro drift
                frame.wy = -0.004f
                frame.wz = 0.003f
                frame.hasGravity = true
                frame.gravityAgeMs = 0L
                frame.gx = gDev[0]; frame.gy = gDev[1]; frame.gz = gDev[2]
                est.step(frame)
                if (i > 100) {
                    val pred = worldToDevice(Quat(est.qx, est.qy, est.qz, est.qw), 0f, 0f, 1f)
                    val mMag = sqrt(gDev[0] * gDev[0] + gDev[1] * gDev[1] + gDev[2] * gDev[2])
                    val dot = ((pred[0] * gDev[0] + pred[1] * gDev[1] + pred[2] * gDev[2]) / mMag).coerceIn(-1f, 1f)
                    val err = acos(dot) * (180f / PI.toFloat())
                    if (err > maxErrDeg) maxErrDeg = err
                }
                tMs += 20L
            }
            assertTrue(maxErrDeg < 10f, "Orientation idx=$idx diverged without rotVec: maxErrDeg=$maxErrDeg")
        }
    }

    // --- 2. Sensor loss: no rotVec, accel+gyro only, accel only, rotVec stops mid-Sajda ---
    @Test
    fun sensorLossTrouserAndChest5Seeds() {
        val trouserSteps = build4Rakats(10f, -0.05f, 52f, -0.46f, 88f, -0.52f, includeRuku = false)
        val chestSteps = build4Rakats(68f, -0.18f, 122f, -0.92f, 10f, -0.46f)
        val masks = listOf(
            "ALL" to SensorMask(),
            "NO_ROTVEC" to SensorMask(includeRotVec = false),
            "NO_GYRO" to SensorMask(includeGyro = false),
            "NO_LIN_ACCEL" to SensorMask(includeLinAccel = false),
            "NO_BARO" to SensorMask(includeBaro = false),
            "NO_PROX" to SensorMask(includeProx = false),
            "NO_LIGHT" to SensorMask(includeLight = false),
            "ACCEL_GYRO_ONLY" to SensorMask(includeRotVec = false, includeGravity = false, includeLinAccel = false, includeBaro = false, includeProx = false, includeLight = false),
            "ACCEL_ONLY" to SensorMask(includeRotVec = false, includeGyro = false, includeGravity = false, includeLinAccel = false, includeBaro = false, includeProx = false, includeLight = false),
            "ROTVEC_DROPS_MID_SAJDA" to SensorMask(dropRotVecAtMs = 8_000L),
        )
        for ((name, m) in masks) {
            for (seed in 1L..5L) {
                val tr = runBody(TrackingMode.POCKET_TROUSER, trouserSteps, m, seed = seed)
                assertTrue(tr.missed == 0 && tr.extra == 0, "TROUSER $name seed=$seed -> $tr")
                val ch = runBody(TrackingMode.POCKET_CHEST, chestSteps, m, seed = 100L + seed)
                assertTrue(ch.missed == 0 && ch.extra == 0, "CHEST $name seed=$seed -> $ch")
            }
        }
    }

    // --- 3. One wrong sensor must NOT change counts ---
    @Test
    fun oneWrongSensorDoesNotChangeCounts() {
        val trouser = build4Rakats(10f, -0.05f, 52f, -0.46f, 88f, -0.52f, includeRuku = false)
        val base = runBody(TrackingMode.POCKET_TROUSER, trouser, seed = 10L)
        assertEquals(4, base.certain)

        val cases = listOf(
            "BARO_JUMP_0_3" to (build4Rakats(10f, -0.05f, 52f, -0.46f, 88f, -0.52f, includeRuku = false, baroJumpAtR2 = 0.30f) to SensorMask()),
            "PROX_ALWAYS_FAR" to (trouser to SensorMask(proxAlwaysFar = true)),
            "LIGHT_FLICKER" to (trouser to SensorMask(lightFlicker = true)),
            "FALSE_STEPS" to (build4Rakats(10f, -0.05f, 52f, -0.46f, 88f, -0.52f, includeRuku = false, falseSteps = 4) to SensorMask()),
            "FALSE_SIG_MOTION" to (build4Rakats(10f, -0.05f, 52f, -0.46f, 88f, -0.52f, includeRuku = false, sigMotion = true) to SensorMask()),
            "STUCK_GYRO" to (trouser to SensorMask(stuckGyroRad = 0f)),
        )
        for ((name, pair) in cases) {
            val r = runBody(TrackingMode.POCKET_TROUSER, pair.first, pair.second, seed = 10L)
            assertTrue(r.certain == 4 && r.extra == 0, "Corrupted $name changed count: $r")
        }
    }

    // --- 4. Different bodies (trouser: sitting lower/level/above Sajda, thin/large thighs, back pocket, no Ruku) ---
    @Test
    fun trouserDiverseBodiesAndStandingSlips5Seeds() {
        val configs = listOf(
            "SIT_0_18_LOWER" to build4Rakats(0f, 0f, 45f, -0.42f, 88f, -0.60f, includeRuku = false),
            "HALF_SIT_0_08_LOWER" to build4Rakats(0f, 0f, 48f, -0.44f, 76f, -0.52f, includeRuku = false),
            "SIT_LEVEL" to build4Rakats(0f, 0f, 42f, -0.45f, 84f, -0.45f, includeRuku = false),
            "SIT_ABOVE" to build4Rakats(0f, 0f, 50f, -0.48f, 92f, -0.35f, includeRuku = false),
            "THIN_THIGH_0_DEG" to build4Rakats(0f, 0f, 10f, -0.46f, 82f, -0.55f, includeRuku = false),
            "LARGE_THIGH_50_DEG" to build4Rakats(0f, 0f, 50f, -0.42f, 95f, -0.56f, includeRuku = false),
            "BACK_POCKET_85_20" to build4Rakats(0f, 0f, 85f, -0.45f, 20f, -0.55f, includeRuku = false),
            "SLIP_20_DEG" to build4Rakats(0f, 0f, 50f, -0.46f, 90f, -0.54f, includeRuku = false, slipTiltAtR2 = 20f),
            "SLIP_35_DEG" to build4Rakats(0f, 0f, 50f, -0.46f, 90f, -0.54f, includeRuku = false, slipTiltAtR2 = 35f),
            "SLIP_60_DEG" to build4Rakats(0f, 0f, 50f, -0.46f, 90f, -0.54f, includeRuku = false, slipRollAtR2 = 60f),
        )
        for ((name, steps) in configs) {
            for (seed in 1L..5L) {
                val r = runBody(TrackingMode.POCKET_TROUSER, steps, seed = 200L + seed)
                assertTrue(r.missed == 0 && r.extra == 0, "TROUSER $name seed=$seed -> $r")
            }
        }
    }

    // --- 5. Different bodies (chest: bow 45-95, leaning sit, height x 0.8..1.2) ---
    @Test
    fun chestDiverseBodies5Seeds() {
        val configs = listOf(
            "BOW_45" to build4Rakats(45f, -0.14f, 120f, -0.90f, 10f, -0.46f),
            "BOW_95" to build4Rakats(95f, -0.24f, 125f, -0.92f, 10f, -0.46f),
            "SIT_LEAN_FWD_25" to build4Rakats(70f, -0.18f, 122f, -0.92f, 25f, -0.48f),
            "SIT_LEAN_BACK_25" to build4Rakats(70f, -0.18f, 122f, -0.92f, -20f, -0.44f),
            "SMALL_0_8X" to build4Rakats(68f, -0.14f, 120f, -0.74f, 8f, -0.37f),
            "TALL_1_2X" to build4Rakats(68f, -0.22f, 122f, -1.10f, 8f, -0.55f),
        )
        for ((name, steps) in configs) {
            for (seed in 1L..5L) {
                val r = runBody(TrackingMode.POCKET_CHEST, steps, seed = 300L + seed)
                assertTrue(r.missed == 0 && r.extra == 0, "CHEST $name seed=$seed -> $r")
            }
        }
    }

    // --- 6. Sitting with phone angle close to standing MUST NOT count as standing ---
    @Test
    fun sittingNearStandingAngleDoesNotCountAsStanding() {
        val steps = listOf(
            BodyStep(0f, 0f, 3_000L, 600L),
            BodyStep(52f, -0.46f, 2_200L, 900L),
            // Sitting upright with angle 5 deg (close to standing 0 deg) but height STILL -0.50 m!
            BodyStep(5f, -0.50f, 3_500L, 800L),
            BodyStep(52f, -0.46f, 2_200L, 800L),
            BodyStep(5f, -0.50f, 4_000L, 800L),
        )
        val r = runBody(TrackingMode.POCKET_TROUSER, steps, seed = 40L, expectedRakats = 1)
        assertEquals(1, r.certain, "Sitting near standing angle must complete exactly 1 rakat (not split into 2)")
        assertEquals(0, r.extra)
    }

    // --- 7. Barometer noise, drift, door slam -> identical count with & without ---
    @Test
    fun barometerNoiseDriftAndDoorSlamDoNotChangeCount() {
        val steps = build4Rakats(68f, -0.18f, 122f, -0.92f, 10f, -0.46f)
        val noBaro = runBody(TrackingMode.POCKET_CHEST, steps, SensorMask(includeBaro = false), seed = 50L)
        val noisy = runBody(TrackingMode.POCKET_CHEST, steps, SensorMask(baroNoiseHpa = 0.06f, baroDriftHpaPerMin = 0.12f, baroDoorSlamAtMs = 15_000L), seed = 50L)
        assertEquals(noBaro.certain, noisy.certain, "Barometer noise/drift/slam changed count: base=$noBaro noisy=$noisy")
        assertEquals(0, noisy.extra)
    }

    // --- 8. Fast prayer (Sajda 1.5s, Jalsa 0.5s, moves 0.6/0.9s) ---
    @Test
    fun fastPrayerSajda1500Jalsa500() {
        val trouser = build4Rakats(0f, 0f, 52f, -0.46f, 90f, -0.52f, includeRuku = false, sajdaMs = 1_500L, jalsaMs = 500L, moveMs = 600L)
        val r1 = runBody(TrackingMode.POCKET_TROUSER, trouser, seed = 61L)
        assertEquals(4, r1.certain, "Fast trouser 1.5/0.5/0.6: $r1")
        val trouserSlowMove = build4Rakats(0f, 0f, 52f, -0.46f, 90f, -0.52f, includeRuku = false, sajdaMs = 1_500L, jalsaMs = 500L, moveMs = 900L)
        val r2 = runBody(TrackingMode.POCKET_TROUSER, trouserSlowMove, seed = 62L)
        assertEquals(4, r2.certain, "Fast trouser 1.5/0.5/0.9: $r2")
    }

    // --- 9. Negatives: MUST give 0 certain counts ---
    @Test
    fun negativesGiveZeroCertainCounts() {
        val cases = mapOf(
            "SLIP_WHILE_STANDING" to listOf(
                BodyStep(0f, 0f, 3_000L, 600L),
                BodyStep(40f, 0f, 2_000L, 500L, rollDeg = 45f),
                BodyStep(0f, 0f, 3_000L, 500L, rollDeg = 45f),
            ),
            "TAP_POCKET" to listOf(
                BodyStep(0f, 0f, 3_000L, 600L),
                BodyStep(2f, 0f, 2_000L, 200L, bodyNoiseMps2 = 0.8f),
                BodyStep(0f, 0f, 3_000L, 200L),
            ),
            "PHONE_OUT_AND_BACK" to listOf(
                BodyStep(0f, 0f, 3_000L, 600L),
                BodyStep(60f, 0.25f, 3_000L, 800L, proxNear = false, lightLux = 180f),
                BodyStep(0f, 0f, 4_000L, 800L, proxNear = true, lightLux = 2f),
            ),
            "SINGLE_SAJDA_TILAWAT" to listOf(
                BodyStep(0f, 0f, 3_000L, 600L),
                BodyStep(52f, -0.46f, 2_500L, 900L),
                BodyStep(0f, 0f, 3_000L, 900L),
            ),
            "PICK_UP_TWICE" to listOf(
                BodyStep(0f, 0f, 3_000L, 600L),
                BodyStep(35f, -0.35f, 800L, 600L),
                BodyStep(0f, 0f, 1_500L, 600L),
                BodyStep(35f, -0.35f, 800L, 600L),
                BodyStep(0f, 0f, 3_000L, 600L),
            ),
        )
        for ((name, steps) in cases) {
            val r = runBody(TrackingMode.POCKET_TROUSER, steps, seed = 70L, expectedRakats = 0)
            assertEquals(0, r.certain, "Negative $name must give 0 certain counts: $r")
        }
    }

    // --- 10. Mat mode warns when neither proximity nor light exists; allows prox-only & light-only ---
    @Test
    fun matModeBlockedWithoutProxAndLight() {
        val neither = SensorHealthReport(
            gravity = SensorAvailabilityState.WORKING,
            proximity = SensorAvailabilityState.MISSING,
            light = SensorAvailabilityState.MISSING,
        )
        assertTrue(neither.isModeBlocked(TrackingMode.PRAYER_MAT))
        val msg = neither.warningForMode(TrackingMode.PRAYER_MAT).orEmpty()
        assertTrue(msg.contains("pocket", ignoreCase = true) || msg.contains("camera", ignoreCase = true), "Mat warning should suggest pocket or camera: $msg")

        val proxOnly = SensorHealthReport(
            gravity = SensorAvailabilityState.WORKING,
            proximity = SensorAvailabilityState.WORKING,
            light = SensorAvailabilityState.MISSING,
        )
        assertFalse(proxOnly.isModeBlocked(TrackingMode.PRAYER_MAT))

        val lightOnly = SensorHealthReport(
            gravity = SensorAvailabilityState.WORKING,
            proximity = SensorAvailabilityState.MISSING,
            light = SensorAvailabilityState.WORKING,
        )
        assertFalse(lightOnly.isModeBlocked(TrackingMode.PRAYER_MAT))
    }

    // --- 11. JALSA_NOT_CLEAR emitted when sitting barely differs from Sajda in every group ---
    @Test
    fun jalsaNotClearEmitsSpecificUncertainReason() {
        val steps = listOf(
            BodyStep(0f, 0f, 3_000L, 600L),
            BodyStep(52f, -0.46f, 2_000L, 900L),
            // Barely shifts: +4 deg and +0.02 m (indistinct Jalsa)
            BodyStep(56f, -0.44f, 1_500L, 600L),
            BodyStep(52f, -0.46f, 2_000L, 600L),
            BodyStep(0f, 0f, 3_000L, 900L),
        )
        val r = runBody(TrackingMode.POCKET_TROUSER, steps, seed = 81L, expectedRakats = 1)
        assertEquals(0, r.certain)
        assertTrue(
            r.uncertainReasons.any { (it and UncertainRakatReason.JALSA_NOT_CLEAR) != 0 },
            "Expected JALSA_NOT_CLEAR in uncertainReasons, got $r",
        )
    }

    // --- 12. Barometer hold-to-hold confirmation: real descent is NOT rejected as noise ---
    @Test
    fun barometerHoldToHoldConfirmsRealDescent() {
        val vk = VerticalKinematics(FusionConfig.DEFAULT)
        val f = FusedFrame()
        var ts = 1_000L
        // Calm standing hold @ 1013.25 hPa
        repeat(40) {
            f.reset(); f.timestampMs = ts; f.hasPressure = true; f.pressureAgeMs = 0L; f.pressureHpa = 1013.25f
            vk.step(f, OrientationEstimator(FusionConfig.DEFAULT))
            ts += 50L
        }
        vk.resetHeightToQiyam()
        // Active descent (not still -> pressure rises as phone drops 0.9m)
        repeat(10) { i ->
            f.reset(); f.timestampMs = ts; f.hasPressure = true; f.pressureAgeMs = 0L
            f.hasLinearAccel = true; f.linDevZ = -2.0f
            f.pressureHpa = 1013.25f + (i + 1) * 0.011f
            vk.step(f, OrientationEstimator(FusionConfig.DEFAULT))
            ts += 50L
        }
        // Calm floor hold @ 1013.36 hPa (~0.91 m lower)
        repeat(40) {
            f.reset(); f.timestampMs = ts; f.hasPressure = true; f.pressureAgeMs = 0L; f.pressureHpa = 1013.36f
            vk.step(f, OrientationEstimator(FusionConfig.DEFAULT))
            ts += 50L
        }
        assertTrue(vk.state.baroHoldValid, "Real descent must NOT invalidate hold-to-hold barometer: std=${vk.state.baroNoiseStdHpa}")
        assertTrue(vk.state.baroHoldDeltaM < -0.5f, "Expected raw hold delta < -0.5 m, got ${vk.state.baroHoldDeltaM}")
    }

    // --- 13. Camera phone moved/bumped mid-prayer pauses counting and re-references ---
    @Test
    fun cameraPhoneMoveGuardPausesCounting() {
        val engine = FusionEngine(TrackingMode.CAMERA, FusionConfig.DEFAULT)
        val lm = com.namazcounter.domain.PoseFrame(
            timestampMs = 1_000L,
            landmarks = emptyList(),
        )
        val out = engine.stepCameraPose(lm, phoneGyroMagRad = 1.2f, phoneLinMagMps2 = 0.1f)
        assertEquals(ActivityState.NOT_IN_PLACE, engine.activityGate.status.state)
        assertTrue((engine.activityGate.status.reasonBits and ActivityGateReason.NOT_IN_PLACE_CAMERA_GUARD) != 0)
        assertEquals(FusionEventType.NONE, out.eventType)
        // Still paused within cameraPhoneRerefMs (1.2 s)
        val during = com.namazcounter.domain.PoseFrame(timestampMs = 1_600L, landmarks = emptyList())
        engine.stepCameraPose(during, phoneGyroMagRad = 0f, phoneLinMagMps2 = 0f)
        assertEquals(ActivityState.NOT_IN_PLACE, engine.activityGate.status.state)
        // Released after 1.2 s
        val after = com.namazcounter.domain.PoseFrame(timestampMs = 2_400L, landmarks = emptyList())
        engine.stepCameraPose(after, phoneGyroMagRad = 0f, phoneLinMagMps2 = 0f)
        assertEquals(ActivityState.STILL, engine.activityGate.status.state)
    }

    // --- 14. Standing tilt variation across rakats + Sajda Sahw adds 0 ---
    @Test
    fun standingVariationAndSajdaSahwAddZero() {
        val steps = build4Rakats(0f, 0f, 52f, -0.46f, 88f, -0.52f, includeRuku = false).toMutableList()
        // Add Sajda Sahw (extra Sajda-Jalsa-Sajda-Tashahhud) in the same low phase after rakat 4
        steps.add(BodyStep(52f, -0.46f, 2_200L, 900L))
        steps.add(BodyStep(88f, -0.52f, 1_400L, 900L))
        steps.add(BodyStep(52f, -0.46f, 2_200L, 900L))
        steps.add(BodyStep(88f, -0.52f, 3_500L, 900L))
        val r = runBody(TrackingMode.POCKET_TROUSER, steps, seed = 91L, expectedRakats = 4)
        assertEquals(4, r.certain, "Sajda Sahw must add 0 rakats: $r")
        assertEquals(0, r.extra)
    }

    // --- 15. One Sajda with small shifts gives 0 certain counts ---
    @Test
    fun singleSajdaWithSmallShiftsGivesZero() {
        val steps = listOf(
            BodyStep(0f, 0f, 3_000L, 600L),
            BodyStep(52f, -0.46f, 1_800L, 900L),
            BodyStep(55f, -0.45f, 1_200L, 400L),
            BodyStep(49f, -0.47f, 1_800L, 400L),
            BodyStep(0f, 0f, 3_000L, 900L),
        )
        val r = runBody(TrackingMode.POCKET_TROUSER, steps, seed = 92L, expectedRakats = 0)
        assertEquals(0, r.certain, "Single Sajda with small shifts must give 0 certain: $r")
    }

    // --- 16. Standing slight tilt shift on each rakat still counts all 4 ---
    @Test
    fun slightlyDifferentStandingEachRakatCountsAll4() {
        val steps = mutableListOf<BodyStep>()
        val tilts = floatArrayOf(0f, 8f, -7f, 10f)
        for (i in 0 until 4) {
            val t = tilts[i]
            steps.add(BodyStep(t, 0f, 2_500L, 800L))
            steps.add(BodyStep(52f + t * 0.3f, -0.46f, 2_200L, 900L))
            steps.add(BodyStep(88f + t * 0.3f, -0.52f, 1_400L, 900L))
            steps.add(BodyStep(52f + t * 0.3f, -0.46f, 2_200L, 900L))
            if (i == 3) {
                steps.add(BodyStep(88f + t * 0.3f, -0.52f, 3_500L, 900L))
            }
        }
        val r = runBody(TrackingMode.POCKET_TROUSER, steps, seed = 93L, expectedRakats = 4)
        assertEquals(4, r.certain, "Slight standing tilt variation must count 4/4: $r")
    }

    // --- 17. Look-alikes (reported honestly, NOT tuned to fake) ---
    @Test
    fun reportLookAlikesHonestly() {
        val crossLegs = listOf(
            BodyStep(85f, -0.40f, 3_000L, 600L),
            BodyStep(60f, -0.38f, 2_000L, 700L),
            BodyStep(85f, -0.40f, 2_000L, 700L),
            BodyStep(60f, -0.38f, 2_000L, 700L),
            BodyStep(85f, -0.40f, 3_000L, 700L),
        )
        val kneelSitKneel = listOf(
            BodyStep(0f, 0f, 3_000L, 600L),
            BodyStep(48f, -0.45f, 2_000L, 900L),
            BodyStep(88f, -0.50f, 1_800L, 900L),
            BodyStep(48f, -0.45f, 2_000L, 900L),
            BodyStep(0f, 0f, 3_000L, 900L),
        )
        val rCross = runBody(TrackingMode.POCKET_TROUSER, crossLegs, seed = 94L, expectedRakats = 0)
        val rKneel = runBody(TrackingMode.POCKET_TROUSER, kneelSitKneel, seed = 95L, expectedRakats = 0)
        // Cross legs started seated (no descent from standing) -> must be 0
        assertEquals(0, rCross.certain, "Chair cross-legs without standing descent must be 0: $rCross")
        // Note: kneel-sit-kneel-stand matches the exact physical A->B->A2 geometry of a trouser rakat; report honestly
        println("LOOK_ALIKE crossLegs=$rCross kneelSitKneelStand=$rKneel")
    }
}

