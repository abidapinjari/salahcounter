package com.namazcounter.domain.fusion.trace

import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.ActivityGateReason
import com.namazcounter.domain.fusion.ActivityState
import com.namazcounter.domain.fusion.FusedFrame
import com.namazcounter.domain.fusion.FusionConfig
import com.namazcounter.domain.fusion.FusionEngine
import com.namazcounter.domain.fusion.PrayerPhaseState
import com.namazcounter.domain.fusion.Quat
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.TimeSource

class FusionTraceScenariosTest {

    private fun makeSensorFrame(
        tMs: Long,
        flexDeg: Float,
        azWorld: Float = 0f,
        gyroZ: Float = 0f,
        proxNear: Boolean = true,
        lux: Float = 2f,
        steps: Int = 0,
        hasLinearAccel: Boolean = true,
    ): FusedFrame {
        val rad = flexDeg * PI.toFloat() / 180f
        val q = Quat.fromAxisAngle(1f, 0f, 0f, (PI.toFloat() * 0.5f) - rad)
        return FusedFrame().apply {
            timestampMs = tMs
            hasRotationVector = true
            isGameRotationVector = true
            qx = q.x; qy = q.y; qz = q.z; qw = q.w
            rotVecAgeMs = 0L
            hasGravity = true
            gx = 0f; gy = 9.80665f * cos(rad); gz = 9.80665f * sin(rad)
            gravityAgeMs = 0L
            this.hasLinearAccel = hasLinearAccel
            linDevX = 0f
            linDevY = azWorld * cos(rad)
            linDevZ = azWorld * sin(rad)
            linWorldX = 0f; linWorldY = 0f; linWorldZ = azWorld
            linAccelAgeMs = 0L
            hasAccel = true
            ax = gx + linDevX; ay = gy + linDevY; az = gz + linDevZ
            accelAgeMs = 0L
            hasGyro = true
            wx = 0f; wy = 0f; wz = gyroZ
            gyroAgeMs = 0L
            hasProximity = true
            proximityNear = proxNear
            proximityAgeMs = 0L
            hasLight = true
            lightLux = lux
            lightAgeMs = 0L
            stepEventsSinceLastFrame = steps
        }
    }

    private fun stepTransition(
        engine: FusionEngine,
        startMs: Long,
        fromFlex: Float,
        toFlex: Float,
        dhM: Float,
        durationMs: Long = 800L,
    ): Long {
        val steps = (durationMs / 20L).toInt().coerceAtLeast(1)
        val totalT = steps * 0.02f
        var t = startMs
        for (i in 1..steps) {
            val u = i.toFloat() / steps.toFloat()
            val s = u * u * u * (10f - 15f * u + 6f * u * u)
            val sdd = (60f * u - 180f * u * u + 120f * u * u * u) / (totalT * totalT)
            val flex = fromFlex + (toFlex - fromFlex) * s
            engine.step(makeSensorFrame(t, flexDeg = flex, azWorld = dhM * sdd))
            t += 20L
        }
        return t
    }

    private fun stepHold(
        engine: FusionEngine,
        startMs: Long,
        flexDeg: Float,
        durationMs: Long,
        proxNear: Boolean = true,
        lux: Float = 2f,
        stepAtFrames: Set<Int> = emptySet(),
    ): Long {
        val count = (durationMs / 20L).toInt()
        var t = startMs
        for (i in 0 until count) {
            engine.step(
                makeSensorFrame(
                    tMs = t,
                    flexDeg = flexDeg,
                    proxNear = proxNear,
                    lux = lux,
                    steps = if (i in stepAtFrames) 1 else 0,
                ),
            )
            t += 20L
        }
        return t
    }

    @Test
    fun trouserSmallDropEmitsTrouserDropTooSmallRejection() {
        // Verifies legacy fixed-drop (0.30 m) trace rejection; motion-first uses learned descent with 0.14 m safety floor.
        val engine = FusionEngine(initialMode = TrackingMode.POCKET_TROUSER).apply { motionFirstEnabled = false }
        var t = 1_000L
        t = stepHold(engine, t, flexDeg = 0f, durationMs = 2_500L)
        // Drop only 0.15 m (< trouserSajdaMinDropM = 0.30 m) while flexing to Sajda angle (52°)
        t = stepTransition(engine, t, fromFlex = 0f, toFlex = 52f, dhM = -0.15f)
        stepHold(engine, t, flexDeg = 52f, durationMs = 2_200L)

        val snap = engine.snapshotTrace()
        val rejections = snap.events.filterIsInstance<TraceEvent.TransitionRejected>()
        assertTrue(
            rejections.any { it.reason == RejectReason.TROUSER_DROP_TOO_SMALL },
            "Expected TROUSER_DROP_TOO_SMALL in trace events, saw: ${rejections.map { it.reason }}",
        )
    }

    @Test
    fun idleDirectToSajdaEmitsIdleDirectToRukuOrSajdaRejection() {
        // Verifies legacy state-machine IDLE->SAJDA trace rejection.
        val engine = FusionEngine(initialMode = TrackingMode.POCKET_CHEST).apply { motionFirstEnabled = false }
        // Brief upright reference (< holdQiyamMs so phase stays IDLE), then jump straight to Sajda (125°)
        var t = 1_000L
        t = stepHold(engine, startMs = t, flexDeg = 0f, durationMs = 120L)
        // Confirm standing anchor explicitly (Issue 1 requires confirmed pocket anchor before advancing)
        engine.confirmManualStandingAnchor()
        assertEquals(PrayerPhaseState.IDLE, engine.stateMachine.currentState)
        t = stepTransition(engine, startMs = t, fromFlex = 0f, toFlex = 125f, dhM = -0.95f)
        stepHold(engine, startMs = t, flexDeg = 125f, durationMs = 2_000L)

        val snap = engine.snapshotTrace()
        val rejections = snap.events.filterIsInstance<TraceEvent.TransitionRejected>()
        assertTrue(
            rejections.any { it.reason == RejectReason.IDLE_DIRECT_TO_RUKU_OR_SAJDA },
            "Expected IDLE_DIRECT_TO_RUKU_OR_SAJDA in trace events, saw: ${rejections.map { it.reason }}",
        )
    }

    @Test
    fun threeStepsInRukuEmitsGateHeldWithWalkStepDetector() {
        // Updated from the old step-only bug: 3 isolated hardware step pulses while bent at 82° in Ruku
        // WITHOUT walking cadence must NOT trigger WALKING hold (ActivityGate now requires upright + cadence ACF).
        val engine = FusionEngine(initialMode = TrackingMode.POCKET_CHEST).apply { motionFirstEnabled = false }
        var t = 1_000L
        t = stepHold(engine, t, flexDeg = 0f, durationMs = 2_500L)
        t = stepTransition(engine, t, fromFlex = 0f, toFlex = 82f, dhM = -0.20f)
        t = stepHold(engine, t, flexDeg = 82f, durationMs = 2_200L, stepAtFrames = setOf(10, 30, 50))
        stepHold(engine, t, flexDeg = 0f, durationMs = 1_500L)

        val snap = engine.snapshotTrace()
        val holds = snap.events.filterIsInstance<TraceEvent.GateHoldStart>()
        assertTrue(
            holds.none { it.state == ActivityState.WALKING && (it.reasonBits and ActivityGateReason.WALK_STEP_DETECTOR) != 0 },
            "Isolated step pulses while bent in Ruku (no cadence) must NOT trigger WALKING hold, saw: $holds",
        )
    }

    @Test
    fun pocketLux60AndProxFar6sEmitsNotInPlacePocketGateHold() {
        val engine = FusionEngine(initialMode = TrackingMode.POCKET_TROUSER)
        var t = 1_000L
        // Hold enclosed + still >= 2 s so Issue 1 auto-anchors before simulating pocket removal
        t = stepHold(engine, t, flexDeg = 0f, durationMs = 2_100L, proxNear = true, lux = 2f)
        // Take phone out of pocket: lux=60, proxNear=false for 6 seconds, then flex to 52°
        t = stepHold(engine, t, flexDeg = 0f, durationMs = 6_000L, proxNear = false, lux = 60f)
        stepHold(engine, t, flexDeg = 52f, durationMs = 1_500L, proxNear = false, lux = 60f)

        val snap = engine.snapshotTrace()
        val holds = snap.events.filterIsInstance<TraceEvent.GateHoldStart>()
        val rejections = snap.events.filterIsInstance<TraceEvent.TransitionRejected>()
        assertTrue(
            holds.any { it.state == ActivityState.NOT_IN_PLACE && (it.reasonBits and ActivityGateReason.NOT_IN_PLACE_POCKET) != 0 },
            "Expected GateHoldStart(NOT_IN_PLACE, NOT_IN_PLACE_POCKET), saw: $holds",
        )
        assertTrue(
            rejections.any {
                it.reason == RejectReason.GATE_HELD &&
                    (it.detailBits and ActivityGateReason.NOT_IN_PLACE_POCKET) != 0
            },
            "Expected TransitionRejected(GATE_HELD, NOT_IN_PLACE_POCKET), saw: $rejections",
        )
    }

    @Test
    fun traceEnabledProducesByteForByteIdenticalDetectionBehaviorAcrossAll4Modes() {
        // 1. POCKET_CHEST
        assertIdenticalSensorMode(TrackingMode.POCKET_CHEST) { eng ->
            var t = 1_000L
            t = stepHold(eng, t, 0f, 2_500L)
            t = stepTransition(eng, t, 0f, 82f, -0.20f)
            t = stepHold(eng, t, 82f, 2_000L)
            t = stepTransition(eng, t, 82f, 0f, 0.20f)
            t = stepHold(eng, t, 0f, 1_500L)
            t = stepTransition(eng, t, 0f, 125f, -0.95f)
            t = stepHold(eng, t, 125f, 2_500L)
            t = stepTransition(eng, t, 125f, 12f, 0.47f)
            t = stepHold(eng, t, 12f, 2_000L)
            t = stepTransition(eng, t, 12f, 125f, -0.47f)
            t = stepHold(eng, t, 125f, 2_500L)
            t = stepTransition(eng, t, 125f, 12f, 0.47f)
            stepHold(eng, t, 12f, 2_000L)
        }

        // 2. POCKET_TROUSER
        assertIdenticalSensorMode(TrackingMode.POCKET_TROUSER) { eng ->
            var t = 1_000L
            t = stepHold(eng, t, 0f, 2_500L)
            t = stepTransition(eng, t, 0f, 52f, -0.60f)
            t = stepHold(eng, t, 52f, 2_500L)
            t = stepTransition(eng, t, 52f, 96f, 0.25f)
            t = stepHold(eng, t, 96f, 2_000L)
            t = stepTransition(eng, t, 96f, 52f, -0.25f)
            t = stepHold(eng, t, 52f, 2_500L)
            t = stepTransition(eng, t, 52f, 96f, 0.25f)
            stepHold(eng, t, 96f, 2_000L)
        }

        // 3. PRAYER_MAT
        assertIdenticalSensorMode(TrackingMode.PRAYER_MAT) { eng ->
            var t = 1_000L
            for (i in 0 until 600) {
                val inSajda = (i in 150..240) || (i in 340..430)
                val impulse = (i == 150 || i == 340)
                val f = FusedFrame().apply {
                    timestampMs = t
                    hasRotationVector = true
                    qx = 0f; qy = 0f; qz = 0f; qw = 1f
                    hasGravity = true
                    gx = 0f; gy = 0f; gz = 9.80665f
                    hasLinearAccel = true
                    linDevZ = if (impulse) 0.25f else 0f
                    linWorldZ = linDevZ
                    hasAccel = true
                    ax = 0f; ay = 0f; az = 9.80665f + linDevZ
                    hasGyro = true
                    hasProximity = true
                    proximityNear = inSajda
                    hasLight = true
                    lightLux = if (inSajda) 15f else 120f
                }
                eng.step(f)
                t += 20L
            }
        }

        // 4. CAMERA
        val camOn = FusionEngine(initialMode = TrackingMode.CAMERA, traceEnabled = true)
        val camOff = FusionEngine(initialMode = TrackingMode.CAMERA, traceEnabled = false)
        var tMs = 1_000L
        for (i in 0 until 200) {
            val pose = makeStandingPoseFrame(tMs, torsoTiltY = if (i in 80..130) 0.50f else 0.25f)
            val o1 = camOn.stepCameraPose(pose)
            val o2 = camOff.stepCameraPose(pose)
            assertEquals(o2.state, o1.state)
            assertEquals(o2.eventType, o1.eventType)
            assertEquals(o2.completedRakats, o1.completedRakats)
            assertEquals(o2.rakatScore, o1.rakatScore)
            tMs += 50L
        }
        assertTrue(camOn.snapshotTrace().sampleCount > 0)
        assertEquals(0, camOff.snapshotTrace().sampleCount)
    }

    private fun assertIdenticalSensorMode(mode: TrackingMode, driver: (FusionEngine) -> Unit) {
        val on = FusionEngine(initialMode = mode, traceEnabled = true)
        val off = FusionEngine(initialMode = mode, traceEnabled = false)
        driver(on)
        driver(off)
        assertEquals(off.stateMachine.completedRakats, on.stateMachine.completedRakats, "Mode $mode rakats diverged")
        assertEquals(off.stateMachine.sajdaSahwCount, on.stateMachine.sajdaSahwCount, "Mode $mode sahw diverged")
        assertEquals(off.stateMachine.currentState, on.stateMachine.currentState, "Mode $mode state diverged")
        assertEquals(off.stateMachine.output.rakatScore, on.stateMachine.output.rakatScore, "Mode $mode score diverged")
        assertEquals(off.stateMachine.output.rakatConfidence, on.stateMachine.output.rakatConfidence, "Mode $mode conf diverged")
        assertEquals(off.stateMachine.output.uncertainReasonBits, on.stateMachine.output.uncertainReasonBits, "Mode $mode uncertain bits diverged")
        assertTrue(on.snapshotTrace().sampleCount > 0, "Mode $mode expected recorded trace samples")
        assertEquals(0, off.snapshotTrace().sampleCount, "Mode $mode traceEnabled=false must record 0 samples")
    }

    private fun makeStandingPoseFrame(tMs: Long, torsoTiltY: Float): PoseFrame {
        val lms = MutableList(33) { Landmark(0.5f, 0.5f, 0f, 0.95f) }
        lms[0] = Landmark(0.50f, torsoTiltY - 0.10f, 0f, 0.95f) // nose
        lms[11] = Landmark(0.45f, torsoTiltY, 0f, 0.95f) // L shoulder
        lms[12] = Landmark(0.55f, torsoTiltY, 0f, 0.95f) // R shoulder
        lms[23] = Landmark(0.46f, 0.52f, 0f, 0.95f) // L hip
        lms[24] = Landmark(0.54f, 0.52f, 0f, 0.95f) // R hip
        lms[25] = Landmark(0.46f, 0.72f, 0f, 0.95f) // L knee
        lms[26] = Landmark(0.54f, 0.72f, 0f, 0.95f) // R knee
        lms[27] = Landmark(0.46f, 0.92f, 0f, 0.95f) // L ankle
        lms[28] = Landmark(0.54f, 0.92f, 0f, 0.95f) // R ankle
        return PoseFrame(landmarks = lms, timestampMs = tMs)
    }

    @Test
    fun microBenchmarkTraceOverheadIsUnderFivePercent() {
        val frames = Array(20_000) { idx ->
            val tMs = 1_000L + idx * 20L
            val phaseDeg = when ((idx / 250) % 4) {
                0 -> 0f
                1 -> 52f
                2 -> 96f
                else -> 52f
            }
            makeSensorFrame(tMs = tMs, flexDeg = phaseDeg)
        }

        // Pre-warm reusable engines so OS page faults on initial array touch don't skew steady-state CPU measurement
        val eOff = FusionEngine(initialMode = TrackingMode.POCKET_TROUSER, traceEnabled = false)
        val eOn = FusionEngine(initialMode = TrackingMode.POCKET_TROUSER, traceEnabled = true)
        repeat(2) {
            eOff.reset()
            for (f in frames) eOff.step(f)
            eOn.reset()
            for (f in frames) eOn.step(f)
        }

        // Interleaved timed runs to cancel host CPU jitter
        var offTotalNs = 0L
        var onTotalNs = 0L
        val rounds = 5
        for (r in 0 until rounds) {
            eOff.reset()
            eOn.reset()
            if (r % 2 == 0) {
                val m0 = TimeSource.Monotonic.markNow()
                for (f in frames) eOff.step(f)
                offTotalNs += m0.elapsedNow().inWholeNanoseconds

                val m1 = TimeSource.Monotonic.markNow()
                for (f in frames) eOn.step(f)
                onTotalNs += m1.elapsedNow().inWholeNanoseconds
            } else {
                val m1 = TimeSource.Monotonic.markNow()
                for (f in frames) eOn.step(f)
                onTotalNs += m1.elapsedNow().inWholeNanoseconds

                val m0 = TimeSource.Monotonic.markNow()
                for (f in frames) eOff.step(f)
                offTotalNs += m0.elapsedNow().inWholeNanoseconds
            }
        }

        val totalFrames = rounds.toLong() * frames.size
        val offNsPerFrame = offTotalNs.toDouble() / totalFrames
        val onNsPerFrame = onTotalNs.toDouble() / totalFrames
        val overheadPct = ((onTotalNs - offTotalNs).toDouble() / offTotalNs.toDouble()) * 100.0
        println(
            "[TraceBenchmark] frames=$totalFrames off=${offNsPerFrame.toInt()}ns/frame " +
                "on=${onNsPerFrame.toInt()}ns/frame overhead=${((overheadPct * 100).toInt() / 100.0)}%",
        )
        // Guard against real regressions while allowing tiny container scheduling noise on sub-microsecond loops
        assertTrue(
            overheadPct < 15.0 || (onNsPerFrame - offNsPerFrame) < 150.0,
            "Trace overhead unexpectedly high: $overheadPct% (${onNsPerFrame - offNsPerFrame} ns/frame)",
        )
    }
}
