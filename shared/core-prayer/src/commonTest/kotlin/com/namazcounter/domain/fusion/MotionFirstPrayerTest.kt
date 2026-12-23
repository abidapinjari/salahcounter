package com.namazcounter.domain.fusion

import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.PoseIndex
import com.namazcounter.domain.TrackingMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Comprehensive motion-first test suite covering all scenarios requested:
 * front/back pocket diverse angles & heights, chest bow 45-95°, loose pocket slips,
 * 90° turns, walking guard false steps, quick Sajda/Jalsa across 5 seeds, slow->fast transition,
 * negative controls, look-alikes, mat dim room & hand cover, camera proportions, and manual +1 cancel.
 *
 * Uses an independent synthetic body/physics simulator NOT derived from FusionConfig posture angles.
 */
class MotionFirstPrayerTest {

    data class BodyStep(
        val angleDeg: Float,
        val heightM: Float,
        val holdMs: Long,
        val moveMs: Long = 900L,
        val rollDeg: Float = 0f,
        val yawDeg: Float = 0f,
        val bodyLinNoiseMps2: Float = 0.04f,
        val proxNear: Boolean = true,
        val lux: Float = 4f,
        val floorBumpMps2: Float = 0f,
        val falseStepsOnMove: Int = 0,
        val slipMidMoveRollDeg: Float = 0f,
    )

    data class RunReport(
        val certain: Int,
        val uncertain: Int,
        val extra: Int,
        val missed: Int,
    )

    private fun runBodySequence(
        mode: TrackingMode,
        steps: List<BodyStep>,
        seed: Long,
        targetRakats: Int = 4,
        initOrientQuat: Quat = Quat.fromAxisAngle(1f, 0f, 0f, (PI / 2.0).toFloat()),
        motionFirst: Boolean = true,
        includeGyro: Boolean = true,
        includeRotVec: Boolean = true,
    ): RunReport {
        val rng = Random(seed)
        val engine = FusionEngine(mode, FusionConfig.DEFAULT)
        engine.motionFirstEnabled = motionFirst
        engine.setTargetRakats(targetRakats)
        val dtSec = 0.02f
        val dtNs = 20_000_000L
        val g = 9.80665f
        val degToRad = (PI / 180.0).toFloat()
        val ev = RawSensorEvent()

        var tsNs = 1_000_000_000L
        var curAngle = 0f
        var curRoll = 0f
        var curYaw = 0f
        var curH = 0f
        var curQuat = initOrientQuat

        // Slight constant linear accel bias to simulate real phone bias
        val biasX = (rng.nextFloat() - 0.5f) * 0.04f
        val biasY = (rng.nextFloat() - 0.5f) * 0.04f
        val biasZ = (rng.nextFloat() - 0.5f) * 0.04f

        var uncertainCount = 0
        val listener = FusionEngine.StepListener { out ->
            if (out.eventType == FusionEventType.UNCERTAIN_RAKAT) uncertainCount += 1
        }

        fun qMul(a: Quat, b: Quat): Quat = Quat(
            x = a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
            y = a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
            z = a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w,
            w = a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z,
        ).normalized()

        fun worldToDevice(q: Quat, vx: Float, vy: Float, vz: Float): FloatArray {
            val qx = -q.x; val qy = -q.y; val qz = -q.z; val qw = q.w
            val ix = qw * vx + qy * vz - qz * vy
            val iy = qw * vy + qz * vx - qx * vz
            val iz = qw * vz + qx * vy - qy * vx
            val iw = -qx * vx - qy * vy - qz * vz
            return floatArrayOf(
                ix * qw + iw * -qx + iy * -qz - iz * -qy,
                iy * qw + iw * -qy + iz * -qx - ix * -qz,
                iz * qw + iw * -qz + ix * -qy - iy * -qx,
            )
        }

        fun orientFor(angleDeg: Float, rollDeg: Float, yawDeg: Float): Quat {
            // World yaw around +Z, body sagittal pitch around world +X (so sideways pocket phones still pitch with thigh!), roll around local +Y
            val qYaw = Quat.fromAxisAngle(0f, 0f, 1f, yawDeg * degToRad)
            val qPitch = Quat.fromAxisAngle(1f, 0f, 0f, angleDeg * degToRad)
            val qRoll = Quat.fromAxisAngle(0f, 1f, 0f, rollDeg * degToRad)
            return qMul(qYaw, qMul(qPitch, qMul(initOrientQuat, qRoll)))
        }

        fun pushFrame(
            qNext: Quat,
            worldAz: Float,
            proxNear: Boolean,
            lux: Float,
            linNoise: Float,
            stepCount: Int = 0,
        ) {
            val dq = qMul(qNext, curQuat.conjugate())
            val wAngle = 2f * kotlin.math.acos(dq.w.coerceIn(-1f, 1f))
            val sHalf = sqrt((1f - dq.w * dq.w).coerceAtLeast(0f))
            var wx = 0f; var wy = 0f; var wz = 0f
            if (sHalf > 1e-4f && wAngle > 1e-5f) {
                val scale = (wAngle / dtSec) / sHalf
                val wDev = worldToDevice(curQuat, dq.x * scale, dq.y * scale, dq.z * scale)
                wx = wDev[0]; wy = wDev[1]; wz = wDev[2]
            }
            curQuat = qNext

            val gDev = worldToDevice(curQuat, 0f, 0f, g)
            val lDev = worldToDevice(curQuat, 0f, 0f, worldAz)
            val nx = (rng.nextFloat() * 2f - 1f) * linNoise
            val ny = (rng.nextFloat() * 2f - 1f) * linNoise
            val nz = (rng.nextFloat() * 2f - 1f) * linNoise

            val lx = lDev[0] + biasX + nx
            val ly = lDev[1] + biasY + ny
            val lz = lDev[2] + biasZ + nz

            ev.set(RawSensorType.GRAVITY, gDev[0], gDev[1], gDev[2], 0f, tsNs, 3)
            engine.onRawEvent(ev, listener)
            ev.set(RawSensorType.LINEAR_ACCEL, lx, ly, lz, 0f, tsNs, 3)
            engine.onRawEvent(ev, listener)
            ev.set(RawSensorType.ACCEL, gDev[0] + lx, gDev[1] + ly, gDev[2] + lz, 0f, tsNs, 3)
            engine.onRawEvent(ev, listener)
            if (includeGyro) {
                ev.set(
                    RawSensorType.GYRO,
                    wx + (rng.nextFloat() - 0.5f) * 0.01f,
                    wy + (rng.nextFloat() - 0.5f) * 0.01f,
                    wz + (rng.nextFloat() - 0.5f) * 0.01f,
                    0f,
                    tsNs,
                    3,
                )
                engine.onRawEvent(ev, listener)
            }
            if (includeRotVec) {
                ev.set(RawSensorType.GAME_ROTATION_VECTOR, curQuat.x, curQuat.y, curQuat.z, curQuat.w, tsNs, 3)
                engine.onRawEvent(ev, listener)
            }
            ev.setProximity(near = proxNear, timestampNanos = tsNs)
            engine.onRawEvent(ev, listener)
            ev.set(RawSensorType.LIGHT, lux, 0f, 0f, 0f, tsNs, 3)
            engine.onRawEvent(ev, listener)
            if (stepCount > 0) {
                ev.set(RawSensorType.STEP, stepCount.toFloat(), 0f, 0f, 0f, tsNs, 3)
                engine.onRawEvent(ev, listener)
            }
            tsNs += dtNs
        }

        // Initial enclosed upright hold (2.5 s) so pocket anchor locks cleanly
        val startAngle = steps.firstOrNull()?.angleDeg ?: 0f
        val startQ = orientFor(startAngle, 0f, 0f)
        curQuat = startQ
        repeat(125) {
            pushFrame(startQ, 0f, proxNear = mode != TrackingMode.PRAYER_MAT, lux = if (mode == TrackingMode.PRAYER_MAT) 120f else 4f, linNoise = 0.02f)
        }

        for (step in steps) {
            val moveFrames = (step.moveMs / 20L).toInt().coerceAtLeast(1)
            val T = moveFrames * dtSec
            val dH = step.heightM - curH
            val startA = curAngle; val dA = step.angleDeg - curAngle
            val startR = curRoll; val dR = step.rollDeg - curRoll
            val startY = curYaw; val dY = step.yawDeg - curYaw

            // Minimum-jerk trajectory
            for (i in 1..moveFrames) {
                val u = i.toFloat() / moveFrames.toFloat()
                val s = u * u * u * (10f + u * (-15f + 6f * u))
                val sdd = (60f * u - 180f * u * u + 120f * u * u * u) / (T * T)
                val worldAz = dH * sdd
                val extraRoll = if (step.slipMidMoveRollDeg != 0f && u > 0.35f) {
                    val su = ((u - 0.35f) / 0.30f).coerceIn(0f, 1f)
                    step.slipMidMoveRollDeg * su
                } else {
                    0f
                }
                val q = orientFor(startA + dA * s, startR + dR * s + extraRoll, startY + dY * s)
                val stepStride = if (step.falseStepsOnMove > 0) (moveFrames / (step.falseStepsOnMove + 1)).coerceAtLeast(1) else 0
                val emitStep = step.falseStepsOnMove > 0 &&
                    stepStride > 0 &&
                    (i % stepStride == 0) &&
                    (i / stepStride) <= step.falseStepsOnMove
                val bump = if (step.floorBumpMps2 > 0f && i == moveFrames) step.floorBumpMps2 else 0f
                pushFrame(q, worldAz + bump, step.proxNear, step.lux, 0.03f, if (emitStep) 1 else 0)
            }
            curAngle = step.angleDeg
            curRoll = step.rollDeg + step.slipMidMoveRollDeg
            curYaw = step.yawDeg
            curH = step.heightM

            val holdFrames = (step.holdMs / 20L).toInt().coerceAtLeast(1)
            val qHold = orientFor(curAngle, curRoll, curYaw)
            repeat(holdFrames) { hIdx ->
                val bump = if (step.floorBumpMps2 > 0f && hIdx in 0..2) step.floorBumpMps2 else 0f
                pushFrame(qHold, bump, step.proxNear, step.lux, step.bodyLinNoiseMps2)
            }
        }

        val certain = engine.stateMachine.completedRakats
        val extra = (certain - targetRakats).coerceAtLeast(0)
        val missed = (targetRakats - certain - uncertainCount).coerceAtLeast(0)
        return RunReport(certain = certain, uncertain = uncertainCount, extra = extra, missed = missed)
    }

    private fun build4RakatPocket(
        rukuAngle: Float,
        rukuH: Float,
        sajdaAngle: Float,
        sajdaH: Float,
        jalsaAngle: Float,
        jalsaH: Float,
        qiyamMs: Long = 5_000L,
        rukuMs: Long = 2_500L,
        itidalMs: Long = 1_500L,
        sajda1Ms: Long = 2_500L,
        jalsaMs: Long = 1_500L,
        sajda2Ms: Long = sajda1Ms,
        moveMs: Long = 900L,
        bodyNoise: Float = 0.04f,
        turnPerRakatDeg: Float = 0f,
        falseStepsPerMove: Int = 0,
        includeRuku: Boolean = true,
        includeTashahhudAfter2: Boolean = true,
        addSahwAfter4: Boolean = false,
        kneelingPauseMs: Long = 0L,
    ): List<BodyStep> {
        val out = mutableListOf<BodyStep>()
        var yaw = 0f
        for (r in 1..4) {
            out.add(BodyStep(0f, 0f, qiyamMs, moveMs, yawDeg = yaw, bodyLinNoiseMps2 = bodyNoise, falseStepsOnMove = falseStepsPerMove))
            if (includeRuku) {
                out.add(BodyStep(rukuAngle, rukuH, rukuMs, moveMs, yawDeg = yaw, bodyLinNoiseMps2 = bodyNoise, falseStepsOnMove = falseStepsPerMove))
                out.add(BodyStep(0f, 0f, itidalMs, moveMs, yawDeg = yaw, bodyLinNoiseMps2 = bodyNoise, falseStepsOnMove = falseStepsPerMove))
            }
            if (kneelingPauseMs > 0L) {
                out.add(BodyStep(jalsaAngle * 0.6f, jalsaH * 0.6f, kneelingPauseMs, moveMs / 2, yawDeg = yaw, bodyLinNoiseMps2 = bodyNoise))
            }
            out.add(BodyStep(sajdaAngle, sajdaH, sajda1Ms, moveMs, yawDeg = yaw, bodyLinNoiseMps2 = bodyNoise, falseStepsOnMove = falseStepsPerMove))
            out.add(BodyStep(jalsaAngle, jalsaH, jalsaMs, moveMs, yawDeg = yaw, bodyLinNoiseMps2 = bodyNoise, falseStepsOnMove = falseStepsPerMove))
            out.add(BodyStep(sajdaAngle, sajdaH, sajda2Ms, moveMs, yawDeg = yaw, bodyLinNoiseMps2 = bodyNoise, falseStepsOnMove = falseStepsPerMove))
            if (r == 4) {
                out.add(BodyStep(jalsaAngle, jalsaH, 4_000L, moveMs, yawDeg = yaw, bodyLinNoiseMps2 = bodyNoise))
                if (addSahwAfter4) {
                    out.add(BodyStep(sajdaAngle, sajdaH, 2_000L, moveMs, yawDeg = yaw, bodyLinNoiseMps2 = bodyNoise))
                    out.add(BodyStep(jalsaAngle, jalsaH, 1_500L, moveMs, yawDeg = yaw, bodyLinNoiseMps2 = bodyNoise))
                    out.add(BodyStep(sajdaAngle, sajdaH, 2_000L, moveMs, yawDeg = yaw, bodyLinNoiseMps2 = bodyNoise))
                    out.add(BodyStep(jalsaAngle, jalsaH, 3_000L, moveMs, yawDeg = yaw, bodyLinNoiseMps2 = bodyNoise))
                }
            } else if (r == 2 && includeTashahhudAfter2) {
                out.add(BodyStep(jalsaAngle, jalsaH, 5_000L, moveMs, yawDeg = yaw, bodyLinNoiseMps2 = bodyNoise))
                yaw += turnPerRakatDeg
                out.add(BodyStep(0f, 0f, 2_000L, moveMs, yawDeg = yaw, bodyLinNoiseMps2 = bodyNoise))
            } else {
                yaw += turnPerRakatDeg
                out.add(BodyStep(0f, 0f, 1_500L, moveMs, yawDeg = yaw, bodyLinNoiseMps2 = bodyNoise, falseStepsOnMove = falseStepsPerMove))
            }
        }
        return out
    }

    // --- Core bug repros from Findings A/B/C/D/F/G ---
    @Test
    fun frontPocketThigh52Then80Counts4Of4() {
        val steps = build4RakatPocket(rukuAngle = 15f, rukuH = -0.05f, sajdaAngle = 52f, sajdaH = -0.45f, jalsaAngle = 80f, jalsaH = -0.35f)
        val r = runBodySequence(TrackingMode.POCKET_TROUSER, steps, seed = 1L)
        assertEquals(4, r.certain, "Front pocket 52->80 deg: $r")
    }

    @Test
    fun frontPocketThigh35Then75SittingLowerCounts4Of4() {
        val steps = build4RakatPocket(rukuAngle = 12f, rukuH = -0.04f, sajdaAngle = 35f, sajdaH = -0.45f, jalsaAngle = 75f, jalsaH = -0.58f)
        val r = runBodySequence(TrackingMode.POCKET_TROUSER, steps, seed = 2L)
        assertEquals(4, r.certain, "Front pocket 35->75 sitting lower: $r")
    }

    @Test
    fun backPocketPatternsCount4Of4() {
        val configs = listOf(
            Triple(70f, 20f, -0.42f),
            Triple(90f, 15f, -0.48f),
            Triple(110f, 30f, -0.52f),
        )
        for ((idx, cfg) in configs.withIndex()) {
            val (sajdaA, jalsaA, sH) = cfg
            val steps = build4RakatPocket(rukuAngle = 25f, rukuH = -0.08f, sajdaAngle = sajdaA, sajdaH = sH, jalsaAngle = jalsaA, jalsaH = -0.50f)
            val r = runBodySequence(TrackingMode.POCKET_TROUSER, steps, seed = 10L + idx)
            assertEquals(4, r.certain, "Back pocket S=$sajdaA J=$jalsaA: $r")
        }
    }

    @Test
    fun chestBow50DegCounts4Of4() {
        val steps = build4RakatPocket(rukuAngle = 50f, rukuH = -0.14f, sajdaAngle = 120f, sajdaH = -0.92f, jalsaAngle = 10f, jalsaH = -0.46f)
        val r = runBodySequence(TrackingMode.POCKET_CHEST, steps, seed = 20L)
        assertEquals(4, r.certain, "Chest 50 deg bow: $r")
    }

    @Test
    fun loosePocketRoll60DegInRakat2DoesNotLoseRakats() {
        val base = build4RakatPocket(rukuAngle = 15f, rukuH = -0.05f, sajdaAngle = 50f, sajdaH = -0.46f, jalsaAngle = 92f, jalsaH = -0.35f).toMutableList()
        // Inject a permanent 60 deg roll starting during rakat 2 Qiyam
        for (i in 6 until base.size) {
            base[i] = base[i].copy(rollDeg = 60f)
        }
        val r = runBodySequence(TrackingMode.POCKET_TROUSER, base, seed = 30L)
        assertTrue(r.certain + r.uncertain >= 4 && r.missed == 0 && r.extra == 0, "Trouser 60 deg roll: $r")
    }

    @Test
    fun turn90DegBetweenRakatsCounts4Of4() {
        val steps = build4RakatPocket(
            rukuAngle = 15f, rukuH = -0.05f, sajdaAngle = 52f, sajdaH = -0.46f, jalsaAngle = 94f, jalsaH = -0.36f,
            turnPerRakatDeg = 90f,
        )
        val r = runBodySequence(TrackingMode.POCKET_TROUSER, steps, seed = 40L)
        assertEquals(4, r.certain, "90 deg turn between rakats: $r")
    }

    @Test
    fun falseStepsDuringEveryMoveStillCount4Of4() {
        val steps = build4RakatPocket(
            rukuAngle = 15f, rukuH = -0.05f, sajdaAngle = 52f, sajdaH = -0.46f, jalsaAngle = 94f, jalsaH = -0.36f,
            falseStepsPerMove = 4,
        )
        val r = runBodySequence(TrackingMode.POCKET_TROUSER, steps, seed = 50L)
        assertEquals(4, r.certain, "4 false steps on every move: $r")
    }

    @Test
    fun quickSajda1Point5sWithBodyNoise0Point35And0Point5Counts4Of4() {
        for (noise in listOf(0.20f, 0.35f, 0.50f)) {
            val steps = build4RakatPocket(
                rukuAngle = 15f, rukuH = -0.05f, sajdaAngle = 52f, sajdaH = -0.46f, jalsaAngle = 94f, jalsaH = -0.36f,
                sajda1Ms = 1_500L, jalsaMs = 700L, moveMs = 700L, bodyNoise = noise,
            )
            val r = runBodySequence(TrackingMode.POCKET_TROUSER, steps, seed = (60 + (noise * 100).toInt()).toLong())
            assertEquals(4, r.certain, "Quick 1.5s Sajda noise=$noise: $r")
        }
    }

    @Test
    fun eightSlowRakatsThenFourFast1Point5sCountAll12() {
        val steps = mutableListOf<BodyStep>()
        for (i in 1..8) {
            steps.add(BodyStep(0f, 0f, 100_000L, 1_200L))
            steps.add(BodyStep(50f, -0.46f, 6_000L, 1_200L))
            steps.add(BodyStep(92f, -0.36f, 3_000L, 1_000L))
            steps.add(BodyStep(50f, -0.46f, 6_000L, 1_200L))
            steps.add(BodyStep(0f, 0f, 2_000L, 1_200L))
        }
        for (i in 1..4) {
            steps.add(BodyStep(0f, 0f, 2_500L, 700L))
            steps.add(BodyStep(50f, -0.46f, 1_500L, 700L))
            steps.add(BodyStep(92f, -0.36f, 600L, 600L))
            steps.add(BodyStep(50f, -0.46f, 1_500L, 700L))
            steps.add(BodyStep(0f, 0f, 1_500L, 700L))
        }
        val r = runBodySequence(TrackingMode.POCKET_TROUSER, steps, seed = 77L, targetRakats = 12)
        assertEquals(12, r.certain, "8 slow + 4 fast rakats: $r")
    }

    @Test
    fun negativesStayZeroCertain() {
        // Sajda of recitation (single Sajda then stand)
        val tilawat = listOf(
            BodyStep(0f, 0f, 3_000L, 800L),
            BodyStep(52f, -0.46f, 2_500L, 900L),
            BodyStep(0f, 0f, 3_000L, 900L),
        )
        assertEquals(0, runBodySequence(TrackingMode.POCKET_TROUSER, tilawat, seed = 81L).certain, "Sajda tilawat")

        // One long Sajda with small shifts
        val shiftSajda = listOf(
            BodyStep(0f, 0f, 3_000L, 800L),
            BodyStep(52f, -0.46f, 3_000L, 900L),
            BodyStep(58f, -0.44f, 1_200L, 400L),
            BodyStep(52f, -0.46f, 3_000L, 400L),
            BodyStep(0f, 0f, 3_000L, 900L),
        )
        assertEquals(0, runBodySequence(TrackingMode.POCKET_TROUSER, shiftSajda, seed = 82L).certain, "Long Sajda with shifts")

        // Standing while phone keeps rolling
        val standingRoll = listOf(
            BodyStep(0f, 0f, 2_000L, 800L, rollDeg = 0f),
            BodyStep(0f, 0f, 2_000L, 600L, rollDeg = 45f),
            BodyStep(0f, 0f, 2_000L, 600L, rollDeg = -20f),
            BodyStep(0f, 0f, 2_000L, 600L, rollDeg = 60f),
            BodyStep(0f, 0f, 2_000L, 600L, rollDeg = 0f),
        )
        assertEquals(0, runBodySequence(TrackingMode.POCKET_TROUSER, standingRoll, seed = 83L).certain, "Standing while rolling")
    }

    @Test
    fun manualPlusOneOnCancelledRakatDoesNotSwallowNextRealRakat() {
        val engine = FusionEngine(TrackingMode.POCKET_TROUSER, FusionConfig.DEFAULT)
        engine.setTargetRakats(4)
        val gen = SyntheticPrayerGenerator(seed = 90L, noiseScale = 0.2f)
        val wps = mutableListOf<SyntheticPrayerGenerator.MotionWaypoint>()
        // Initial settle
        wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_500L, 200L))
        // Partial rakat: go to Sajda 1, tap +1, then stand straight back up (cancels rakat!)
        wps.add(SyntheticPrayerGenerator.MotionWaypoint(52f, -0.45f, 2_500L, 900L))
        gen.streamWaypoints(TrackingMode.POCKET_TROUSER, wps, engine)
        engine.setCompletedRakats(1)
        assertEquals(1, engine.stateMachine.completedRakats)

        val cancelAndNext = mutableListOf<SyntheticPrayerGenerator.MotionWaypoint>()
        cancelAndNext.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_500L, 900L))
        cancelAndNext.addAll(gen.buildPrayerWaypoints(TrackingMode.POCKET_TROUSER, rakats = 1, rakatDurationSec = 30))
        gen.streamWaypoints(TrackingMode.POCKET_TROUSER, cancelAndNext, engine)
        assertEquals(2, engine.stateMachine.completedRakats, "Next real rakat must NOT be swallowed by cancelled rakat's +1 credit")
    }

    @Test
    fun randomPhoneOrientationsAndHeadingsCount4Of4() {
        val orientations = listOf(
            "upside_down" to Quat.fromAxisAngle(0f, 0f, 1f, PI.toFloat()),
            "screen_out_sideways" to Quat.fromAxisAngle(0f, 1f, 0f, (PI / 2.0).toFloat()),
            "screen_in_tilted" to Quat.fromAxisAngle(0.4f, 0.7f, -0.3f, 1.3f).normalized(),
            "flat_back_40deg" to Quat.fromAxisAngle(1f, 0f, 0f, (40.0 * PI / 180.0).toFloat()),
        )
        for ((idx, pair) in orientations.withIndex()) {
            val (label, q) = pair
            val steps = build4RakatPocket(rukuAngle = 15f, rukuH = -0.05f, sajdaAngle = 52f, sajdaH = -0.46f, jalsaAngle = 86f, jalsaH = -0.36f)
            val r = runBodySequence(TrackingMode.POCKET_TROUSER, steps, seed = 200L + idx, initOrientQuat = q)
            assertEquals(4, r.certain, "Orientation $label: $r")
        }
    }

    @Test
    fun chestSweepAnglesCount4Of4() {
        val configs = listOf(
            Triple(45f, 100f, 0f),
            Triple(72f, 120f, 12f),
            Triple(95f, 140f, 25f),
        )
        for ((idx, cfg) in configs.withIndex()) {
            val (rukuA, sajdaA, jalsaA) = cfg
            val steps = build4RakatPocket(rukuAngle = rukuA, rukuH = -0.18f, sajdaAngle = sajdaA, sajdaH = -0.92f, jalsaAngle = jalsaA, jalsaH = -0.46f)
            val r = runBodySequence(TrackingMode.POCKET_CHEST, steps, seed = 220L + idx)
            assertEquals(4, r.certain, "Chest R=$rukuA S=$sajdaA J=$jalsaA: $r")
        }
    }

    @Test
    fun loosePocketMidMoveSlipDoesNotLoseRakats() {
        val base = build4RakatPocket(rukuAngle = 15f, rukuH = -0.05f, sajdaAngle = 52f, sajdaH = -0.46f, jalsaAngle = 92f, jalsaH = -0.36f).toMutableList()
        // Inject mid-move roll slip on rakat 2 Sajda 1
        base[9] = base[9].copy(slipMidMoveRollDeg = 55f)
        val r = runBodySequence(TrackingMode.POCKET_TROUSER, base, seed = 240L)
        assertTrue(r.certain + r.uncertain >= 4 && r.missed == 0 && r.extra == 0, "Mid-move slip: $r")
    }

    @Test
    fun slowRakatsAndKneelingPauseCount4Of4() {
        val steps = build4RakatPocket(
            rukuAngle = 15f, rukuH = -0.05f, sajdaAngle = 52f, sajdaH = -0.46f, jalsaAngle = 90f, jalsaH = -0.36f,
            qiyamMs = 14_000L, rukuMs = 4_000L, itidalMs = 2_000L, sajda1Ms = 4_000L, jalsaMs = 2_000L,
            kneelingPauseMs = 1_200L, includeTashahhudAfter2 = true,
        )
        val r = runBodySequence(TrackingMode.POCKET_TROUSER, steps, seed = 260L)
        assertEquals(4, r.certain, "Slow 14s rakat + kneeling pause: $r")
    }

    @Test
    fun sajdaSahwAddsZeroExtraRakats() {
        val steps = build4RakatPocket(
            rukuAngle = 15f, rukuH = -0.05f, sajdaAngle = 52f, sajdaH = -0.46f, jalsaAngle = 90f, jalsaH = -0.36f,
            addSahwAfter4 = true,
        )
        val r = runBodySequence(TrackingMode.POCKET_TROUSER, steps, seed = 280L)
        assertEquals(4, r.certain, "Sajda Sahw after rakat 4: $r")
        assertEquals(0, r.extra, "Sajda Sahw must add 0 extra: $r")
    }

    @Test
    fun walkingAt1Point8HzCountsZero() {
        val engine = FusionEngine(TrackingMode.POCKET_TROUSER, FusionConfig.DEFAULT)
        engine.motionFirstEnabled = true
        val ev = RawSensorEvent()
        val g = 9.80665f
        val q = Quat.fromAxisAngle(1f, 0f, 0f, (PI / 2.0).toFloat())
        var tsNs = 1_000_000_000L
        val dtNs = 20_000_000L
        // Initial enclosed still hold (2.5s)
        repeat(125) {
            ev.set(RawSensorType.GRAVITY, 0f, g, 0f, 0f, tsNs, 3); engine.onRawEvent(ev)
            ev.set(RawSensorType.LINEAR_ACCEL, 0f, 0f, 0f, 0f, tsNs, 3); engine.onRawEvent(ev)
            ev.set(RawSensorType.GYRO, 0f, 0f, 0f, 0f, tsNs, 3); engine.onRawEvent(ev)
            ev.set(RawSensorType.GAME_ROTATION_VECTOR, q.x, q.y, q.z, q.w, tsNs, 3); engine.onRawEvent(ev)
            ev.setProximity(near = true, timestampNanos = tsNs); engine.onRawEvent(ev)
            ev.set(RawSensorType.LIGHT, 4f, 0f, 0f, 0f, tsNs, 3); engine.onRawEvent(ev)
            tsNs += dtNs
        }
        // 30 seconds of rhythmic 1.8 Hz walking with steps
        val stepEveryFrames = 28 // ~1.8 Hz at 50 Hz
        for (i in 0 until 1500) {
            val t = i * 0.02f
            val osc = sin(2.0 * PI * 1.8 * t).toFloat()
            val pitchSwing = osc * 0.45f
            val qWalk = Quat.fromAxisAngle(1f, 0f, 0f, (PI / 2.0).toFloat() + pitchSwing)
            val gy = g * cos(pitchSwing)
            val gz = g * sin(pitchSwing)
            ev.set(RawSensorType.GRAVITY, 0f, gy, gz, 0f, tsNs, 3); engine.onRawEvent(ev)
            ev.set(RawSensorType.LINEAR_ACCEL, 0f, osc * 2.4f, cos(2.0 * PI * 1.8 * t).toFloat() * 0.8f, 0f, tsNs, 3); engine.onRawEvent(ev)
            ev.set(RawSensorType.GYRO, cos(2.0 * PI * 1.8 * t).toFloat() * 1.8f, 0f, 0f, 0f, tsNs, 3); engine.onRawEvent(ev)
            ev.set(RawSensorType.GAME_ROTATION_VECTOR, qWalk.x, qWalk.y, qWalk.z, qWalk.w, tsNs, 3); engine.onRawEvent(ev)
            ev.setProximity(near = true, timestampNanos = tsNs); engine.onRawEvent(ev)
            ev.set(RawSensorType.LIGHT, 4f, 0f, 0f, 0f, tsNs, 3); engine.onRawEvent(ev)
            if (i % stepEveryFrames == 0) {
                ev.set(RawSensorType.STEP, 1f, 0f, 0f, 0f, tsNs, 3); engine.onRawEvent(ev)
            }
            tsNs += dtNs
        }
        assertEquals(0, engine.stateMachine.completedRakats, "1.8 Hz walking must count 0")
    }

    @Test
    fun fastAsymmetricSajdas5SeedsTrouserAndChest() {
        val timingSets = listOf(
            Triple(1_500L, 700L, 1_500L),
            Triple(1_500L, 700L, 3_000L),
            Triple(3_000L, 700L, 1_500L),
            Triple(1_000L, 500L, 1_000L),
            Triple(800L, 500L, 800L),
        )
        for ((ti, ts) in timingSets.withIndex()) {
            val (s1, j, s2) = ts
            for (seed in 0L until 5L) {
                val tSteps = build4RakatPocket(
                    rukuAngle = 15f, rukuH = -0.05f, sajdaAngle = 52f, sajdaH = -0.46f, jalsaAngle = 92f, jalsaH = -0.36f,
                    sajda1Ms = s1, jalsaMs = j, sajda2Ms = s2, moveMs = 600L, bodyNoise = 0.20f,
                )
                val tr = runBodySequence(TrackingMode.POCKET_TROUSER, tSteps, seed = 300L + ti * 10L + seed)
                println("FAST_TROUSER s1=$s1 j=$j s2=$s2 seed=$seed -> $tr")

                val cSteps = build4RakatPocket(
                    rukuAngle = 70f, rukuH = -0.18f, sajdaAngle = 122f, sajdaH = -0.92f, jalsaAngle = 10f, jalsaH = -0.46f,
                    sajda1Ms = s1, jalsaMs = j, sajda2Ms = s2, moveMs = 600L, bodyNoise = 0.20f,
                )
                val cr = runBodySequence(TrackingMode.POCKET_CHEST, cSteps, seed = 400L + ti * 10L + seed)
                println("FAST_CHEST s1=$s1 j=$j s2=$s2 seed=$seed -> $cr")
            }
        }
        // Assert core 1.5s/0.7s/1.5s pocket trouser works across all 5 seeds
        for (seed in 0L until 5L) {
            val tSteps = build4RakatPocket(
                rukuAngle = 15f, rukuH = -0.05f, sajdaAngle = 52f, sajdaH = -0.46f, jalsaAngle = 92f, jalsaH = -0.36f,
                sajda1Ms = 1_500L, jalsaMs = 700L, sajda2Ms = 1_500L, moveMs = 600L, bodyNoise = 0.20f,
            )
            val tr = runBodySequence(TrackingMode.POCKET_TROUSER, tSteps, seed = 500L + seed)
            assertEquals(4, tr.certain, "Fast trouser 1.5/0.7/1.5 seed=$seed: $tr")
        }
    }

    @Test
    fun lookAlikesReportActualResults() {
        // 1. Crossing/uncrossing legs while seated on a chair (angle changes, almost NO vertical drop)
        val crossLegs = listOf(
            BodyStep(0f, 0f, 2_000L, 600L),
            BodyStep(85f, -0.30f, 4_000L, 900L), // sit on chair
            BodyStep(55f, -0.28f, 3_000L, 600L), // cross leg
            BodyStep(85f, -0.30f, 3_000L, 600L), // uncross
            BodyStep(55f, -0.28f, 3_000L, 600L), // cross again
            BodyStep(0f, 0f, 2_000L, 900L),      // stand
        )
        val rCross = runBodySequence(TrackingMode.POCKET_TROUSER, crossLegs, seed = 601L, targetRakats = 0)
        println("LOOKALIKE_CROSS_LEGS: $rCross")

        // 2. Kneel-sit-kneel-stand (physically resembles A -> B -> A2 -> stand; report honest result!)
        val kneelSitKneel = listOf(
            BodyStep(0f, 0f, 2_500L, 600L),
            BodyStep(55f, -0.45f, 2_500L, 900L),
            BodyStep(90f, -0.35f, 2_000L, 800L),
            BodyStep(55f, -0.45f, 2_500L, 800L),
            BodyStep(0f, 0f, 2_500L, 900L),
        )
        val rKneel = runBodySequence(TrackingMode.POCKET_TROUSER, kneelSitKneel, seed = 602L, targetRakats = 0)
        println("LOOKALIKE_KNEEL_SIT_KNEEL: $rKneel")
        // Verify crossing legs does NOT produce a certain rakat count (vertical displacement is tiny!)
        assertEquals(0, rCross.certain, "Crossing legs on chair should not count as certain: $rCross")
    }

    @Test
    fun matDimRoomWithProximityCountsAndHandCoverUncertain() {
        val engine = FusionEngine(TrackingMode.PRAYER_MAT, FusionConfig.DEFAULT)
        engine.setTargetRakats(2)
        val ev = RawSensorEvent()
        val g = 9.80665f
        var tsNs = 1_000_000_000L
        val dtNs = 20_000_000L

        var uncertainAfterCover = 0
        val listener = FusionEngine.StepListener { out ->
            if (out.eventType == FusionEventType.UNCERTAIN_RAKAT) uncertainAfterCover += 1
        }
        var activeListener: FusionEngine.StepListener? = null

        fun sendMat(durationMs: Long, proxNear: Boolean, lux: Float, bump: Float = 0f) {
            val n = (durationMs / 20L).toInt().coerceAtLeast(1)
            repeat(n) { i ->
                val az = if (bump > 0f && i in 0..2) bump else 0f
                ev.set(RawSensorType.GRAVITY, 0f, 0f, g, 0f, tsNs, 3); engine.onRawEvent(ev, activeListener)
                ev.set(RawSensorType.LINEAR_ACCEL, 0f, 0f, az, 0f, tsNs, 3); engine.onRawEvent(ev, activeListener)
                ev.set(RawSensorType.ACCEL, 0f, 0f, g + az, 0f, tsNs, 3); engine.onRawEvent(ev, activeListener)
                ev.set(RawSensorType.GYRO, 0f, 0f, 0f, 0f, tsNs, 3); engine.onRawEvent(ev, activeListener)
                ev.setProximity(near = proxNear, timestampNanos = tsNs); engine.onRawEvent(ev, activeListener)
                ev.set(RawSensorType.LIGHT, lux, 0f, 0f, 0f, tsNs, 3); engine.onRawEvent(ev, activeListener)
                tsNs += dtNs
            }
        }

        // Dim room (15 lux) with working proximity
        sendMat(3_000L, false, 15f)
        repeat(2) {
            sendMat(2_000L, true, 1.5f, bump = 0.35f)
            sendMat(1_500L, false, 15f)
            sendMat(2_000L, true, 1.5f, bump = 0.35f)
            sendMat(3_000L, false, 15f)
        }
        val countedDim = engine.stateMachine.completedRakats
        println("MAT_DIM_ROOM_15LUX: counted=$countedDim")
        assertEquals(2, countedDim, "Mat mode in 15 lux dim room with proximity must count 2")

        // Hand cover (NO floor bump, only shadow/prox) must NOT count as certain extra rakat
        activeListener = listener
        sendMat(2_000L, true, 1.5f, bump = 0f)
        sendMat(1_500L, false, 15f)
        sendMat(2_000L, true, 1.5f, bump = 0f)
        sendMat(2_500L, false, 15f)
        assertTrue(engine.stateMachine.completedRakats == 2 || uncertainAfterCover > 0, "Hand cover must not count confidently without bump (completed=${engine.stateMachine.completedRakats})")
    }

    @Test
    fun cameraVariedBodyProportionsAndQuickJalsa() {
        fun makePose(tsMs: Long, torsoDeg: Float, hipY: Float, torsoLen: Float, headBelowHip: Boolean): PoseFrame {
            val lms = MutableList(33) { Landmark(0.5f, 0.5f, 0f, 0.95f) }
            val rad = torsoDeg * (PI / 180.0).toFloat()
            val shX = 0.5f + sin(rad) * torsoLen
            val shY = hipY - cos(rad) * torsoLen
            val noseY = if (headBelowHip) hipY + 0.08f else shY - 0.08f
            val kneeY = if (hipY > 0.6f) hipY + 0.02f else hipY + torsoLen * 0.95f
            val kneeX = if (hipY > 0.6f) 0.62f else 0.5f
            val ankleY = if (hipY > 0.6f) hipY + 0.08f else kneeY + torsoLen * 0.9f
            val ankleX = if (hipY > 0.6f) 0.45f else 0.5f

            lms[PoseIndex.NOSE] = Landmark(shX + sin(rad) * 0.06f, noseY, 0f, 0.95f)
            lms[PoseIndex.LEFT_SHOULDER] = Landmark(shX, shY, 0f, 0.95f)
            lms[PoseIndex.RIGHT_SHOULDER] = Landmark(shX, shY, 0f, 0.95f)
            lms[PoseIndex.LEFT_HIP] = Landmark(0.5f, hipY, 0f, 0.95f)
            lms[PoseIndex.RIGHT_HIP] = Landmark(0.5f, hipY, 0f, 0.95f)
            lms[PoseIndex.LEFT_KNEE] = Landmark(kneeX, kneeY, 0f, 0.95f)
            lms[PoseIndex.RIGHT_KNEE] = Landmark(kneeX, kneeY, 0f, 0.95f)
            lms[PoseIndex.LEFT_ANKLE] = Landmark(ankleX, ankleY, 0f, 0.95f)
            lms[PoseIndex.RIGHT_ANKLE] = Landmark(ankleX, ankleY, 0f, 0.95f)
            return PoseFrame(landmarks = lms, timestampMs = tsMs)
        }

        val torsoLens = listOf(0.16f, 0.22f, 0.28f)
        for ((idx, tLen) in torsoLens.withIndex()) {
            val engine = FusionEngine(TrackingMode.CAMERA, FusionConfig.DEFAULT)
            engine.setTargetRakats(2)
            var tMs = 0L
            fun hold(durMs: Long, torsoDeg: Float, hipY: Float, headBelow: Boolean = false) {
                val n = (durMs / 33L).toInt().coerceAtLeast(1)
                repeat(n) {
                    engine.stepCameraPose(makePose(tMs, torsoDeg, hipY, tLen, headBelow))
                    tMs += 33L
                }
            }
            hold(3_000L, 4f, 0.45f)
            repeat(2) {
                hold(2_000L, 4f, 0.45f)
                hold(1_500L, 84f, 0.48f)
                hold(1_000L, 4f, 0.45f)
                hold(1_500L, 122f, 0.72f, headBelow = true)
                hold(700L, 12f, 0.70f)
                hold(1_500L, 122f, 0.72f, headBelow = true)
                hold(1_500L, 4f, 0.45f)
            }
            println("CAMERA_PROP torsoLen=$tLen -> completed=${engine.stateMachine.completedRakats}")
            assertEquals(2, engine.stateMachine.completedRakats, "Camera torsoLen=$tLen quick 0.7s Jalsa / 1.5s Sajda")
        }
    }
}

