package com.namazcounter.domain.fusion

import com.namazcounter.domain.CameraContextGuard
import com.namazcounter.domain.CameraGuardReason
import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.PoseIndex
import com.namazcounter.domain.Posture
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.WorshipperTracker
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/**
 * Full Part D Detection V3 acceptance test suite covering all 10 required scenarios across
 * CHEST, TROUSER, PRAYER_MAT, and CAMERA modes plus the 1-hour hot-path benchmark.
 */
class FusionScenarioAcceptanceTest {

    // Scenario 1: 2, 3, and 4 rakat prayers at fast (20s), normal (35s), slow Taraweeh (70s) across all 4 modes
    @Test
    fun scenario1_exactRakatsAcrossTemposAndModes() {
        val rakatCounts = listOf(2, 3, 4)
        val temposSec = listOf(20, 35, 70)
        val sensorModes = listOf(TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER, TrackingMode.PRAYER_MAT)

        for (mode in sensorModes) {
            for (rakats in rakatCounts) {
                for (tempo in temposSec) {
                    val gen = SyntheticPrayerGenerator(seed = 100L + rakats * 10L + tempo)
                    val engine = FusionEngine(mode)
                    val rakatConfidences = mutableListOf<CounterConfidence>()
                    val waypoints = gen.buildPrayerWaypoints(mode, rakats, tempo)
                    gen.streamWaypoints(mode, waypoints, engine) { out ->
                        if (out.eventType == FusionEventType.RAKAT_COUNTED) {
                            rakatConfidences.add(out.rakatConfidence)
                        }
                    }
                    assertEquals(
                        rakats,
                        engine.stateMachine.completedRakats,
                        "Mode=$mode rakats=$rakats tempo=${tempo}s mismatch (endState=${engine.stateMachine.currentState}, h=${engine.kinematics.state.heightRelQiyamM})",
                    )
                    assertEquals(rakats, rakatConfidences.size)
                    for (c in rakatConfidences) {
                        if (mode == TrackingMode.POCKET_TROUSER) {
                            assertTrue(c == CounterConfidence.HIGH || c == CounterConfidence.MEDIUM)
                        } else {
                            assertEquals(CounterConfidence.HIGH, c, "Expected HIGH for $mode rakats=$rakats tempo=${tempo}s")
                        }
                    }
                }
            }
        }

        // Camera mode across 2, 3, 4 rakats at fast/normal/slow
        for (rakats in rakatCounts) {
            for (tempo in temposSec) {
                val gen = SyntheticPrayerGenerator(seed = 500L + rakats * 10L + tempo)
                val engine = FusionEngine(TrackingMode.CAMERA)
                val confs = mutableListOf<CounterConfidence>()
                runSyntheticCameraPrayer(gen, engine, rakats, tempo, cameraRollDeg = 0f, confs = confs)
                assertEquals(rakats, engine.stateMachine.completedRakats, "CAMERA rakats=$rakats tempo=${tempo}s")
                assertTrue(confs.all { it == CounterConfidence.HIGH })
            }
        }
    }

    // Scenario 2: Final Tashahhud of 60 s then stop -> no extra rakat; Tashahhud state held
    @Test
    fun scenario2_finalTashahhud60sHeldAndNoExtraRakatOnStop() {
        for (mode in listOf(TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER)) {
            val gen = SyntheticPrayerGenerator(seed = 202L)
            val engine = FusionEngine(mode)
            val waypoints = gen.buildPrayerWaypoints(mode, rakats = 2, rakatDurationSec = 35, finalTashahhudSec = 60)
            gen.streamWaypoints(mode, waypoints, engine)

            assertEquals(2, engine.stateMachine.completedRakats, "Mode=$mode should count exactly 2 rakats")
            assertEquals(PrayerPhaseState.TASHAHHUD, engine.stateMachine.currentState, "Mode=$mode should hold TASHAHHUD for 60 s")
            engine.stopSession()
            assertEquals(2, engine.stateMachine.completedRakats, "stopSession must not add an extra rakat")
            assertEquals(PrayerPhaseState.IDLE, engine.stateMachine.currentState)
        }
    }

    // Scenario 3: All 8 negative scenarios -> ZERO rakats
    @Test
    fun scenario3_negativesProduceZeroRakats() {
        // 3a. 10 minutes walking with phone in pocket (both CHEST and TROUSER, cadence only without STEP)
        for (mode in listOf(TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER)) {
            val gen = SyntheticPrayerGenerator(seed = 301L)
            val engine = FusionEngine(mode)
            gen.streamWaypoints(mode, listOf(gen.waypointFor(mode, "QIYAM", 1_500L, 200L)), engine)
            gen.streamWalking(mode, durationSec = 600, engine = engine, withStepEvents = false)
            assertEquals(0, engine.stateMachine.completedRakats, "10 min walking in $mode must count 0 rakats")
        }

        // 3b. Sitting down on a chair and standing up 10x (CHEST and TROUSER)
        for (mode in listOf(TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER)) {
            val gen = SyntheticPrayerGenerator(seed = 302L)
            val engine = FusionEngine(mode)
            val wps = mutableListOf(gen.waypointFor(mode, "QIYAM", 1_500L, 200L))
            repeat(10) {
                wps.add(
                    if (mode == TrackingMode.POCKET_CHEST) {
                        SyntheticPrayerGenerator.MotionWaypoint(8f, -0.45f, 3_000L, 900L)
                    } else {
                        SyntheticPrayerGenerator.MotionWaypoint(92f, -0.35f, 3_000L, 600L)
                    }
                )
                wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 3_000L, 600L))
            }
            gen.streamWaypoints(mode, wps, engine)
            assertEquals(0, engine.stateMachine.completedRakats, "10x chair sit/stand in $mode must count 0 rakats")
        }

        // 3c. Bending to pick up an object 10x (single bend)
        for (mode in listOf(TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER)) {
            val gen = SyntheticPrayerGenerator(seed = 303L)
            val engine = FusionEngine(mode)
            val wps = mutableListOf(gen.waypointFor(mode, "QIYAM", 1_500L, 200L))
            repeat(10) {
                wps.add(SyntheticPrayerGenerator.MotionWaypoint(85f, -0.30f, 1_000L, 700L))
                wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 4_000L, 700L))
            }
            gen.streamWaypoints(mode, wps, engine)
            assertEquals(0, engine.stateMachine.completedRakats, "10x bend pick up in $mode must count 0 rakats")
        }

        // 3d. Tying shoes (crouch 20 s then stand)
        for (mode in listOf(TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER)) {
            val gen = SyntheticPrayerGenerator(seed = 304L)
            val engine = FusionEngine(mode)
            val wps = listOf(
                gen.waypointFor(mode, "QIYAM", 1_500L, 200L),
                SyntheticPrayerGenerator.MotionWaypoint(if (mode == TrackingMode.POCKET_CHEST) 115f else 55f, -0.75f, 20_000L, 1_000L),
                gen.waypointFor(mode, "QIYAM", 3_000L, 1_000L),
            )
            gen.streamWaypoints(mode, wps, engine)
            assertEquals(0, engine.stateMachine.completedRakats, "20s shoe tie crouch in $mode must count 0 rakats")
        }

        // 3e. Waving a hand over the prayer mat 20x (brief 250 ms covers)
        run {
            val gen = SyntheticPrayerGenerator(seed = 305L)
            val engine = FusionEngine(TrackingMode.PRAYER_MAT)
            val wps = mutableListOf(
                SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_000L, 200L, proxNear = false, lightLux = 120f)
            )
            repeat(20) {
                wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 250L, 60L, proxNear = true, lightLux = 12f))
                wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 800L, 60L, proxNear = false, lightLux = 120f))
            }
            gen.streamWaypoints(TrackingMode.PRAYER_MAT, wps, engine)
            assertEquals(0, engine.stateMachine.completedRakats, "20x mat hand wave must count 0 rakats")
        }

        // 3f. Room light switched off/on 5x on prayer mat (prox far, zero floor impulse, instant lux drop)
        run {
            val gen = SyntheticPrayerGenerator(seed = 306L)
            val engine = FusionEngine(TrackingMode.PRAYER_MAT)
            val wps = mutableListOf(
                SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_000L, 200L, proxNear = false, lightLux = 150f)
            )
            repeat(5) {
                wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 3_000L, 20L, proxNear = false, lightLux = 2f, floorImpulseMps2 = 0f))
                wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 3_000L, 20L, proxNear = false, lightLux = 150f, floorImpulseMps2 = 0f))
            }
            gen.streamWaypoints(TrackingMode.PRAYER_MAT, wps, engine)
            assertEquals(0, engine.stateMachine.completedRakats, "5x room light off/on must count 0 rakats")
        }

        // 3g. Phone taken out of pocket, used (twisted/tilted/bright), put back 5x
        for (mode in listOf(TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER)) {
            val gen = SyntheticPrayerGenerator(seed = 307L)
            val engine = FusionEngine(mode)
            val wps = mutableListOf(gen.waypointFor(mode, "QIYAM", 1_500L, 200L))
            repeat(5) {
                wps.add(
                    SyntheticPrayerGenerator.MotionWaypoint(
                        flexDeg = 55f, heightM = 0.05f, holdMs = 3_000L, transitionMs = 600L,
                        lateralDeg = 42f, twistDeg = 55f, proxNear = false, lightLux = 240f, sigMotionAtStart = true,
                    )
                )
                wps.add(gen.waypointFor(mode, "QIYAM", 2_500L, 600L))
            }
            gen.streamWaypoints(mode, wps, engine)
            assertEquals(0, engine.stateMachine.completedRakats, "5x phone out/use/in pocket in $mode must count 0 rakats")
        }

        // 3h. Lying down on a sofa (reclined backward -75 deg / sideways)
        for (mode in listOf(TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER)) {
            val gen = SyntheticPrayerGenerator(seed = 308L)
            val engine = FusionEngine(mode)
            val wps = listOf(
                gen.waypointFor(mode, "QIYAM", 1_500L, 200L),
                SyntheticPrayerGenerator.MotionWaypoint(-75f, -0.55f, 15_000L, 1_500L, lateralDeg = 20f),
                gen.waypointFor(mode, "QIYAM", 3_000L, 1_500L),
            )
            gen.streamWaypoints(mode, wps, engine)
            assertEquals(0, engine.stateMachine.completedRakats, "Lying on sofa in $mode must count 0 rakats")
        }
    }

    // Scenario 4: Two quick bends < 8 s apart -> 0 rakats; single sajda (Sujood al-Tilawah) -> 0 rakats, no warning
    @Test
    fun scenario4_quickBendsUnder8sAndSingleSujoodTilawah() {
        // 4a. Sub-physiological quick bends (< 4.0 s full rakat floor / < 1.8 s mat pair floor) -> 0 rakats
        for (mode in listOf(TrackingMode.POCKET_TROUSER, TrackingMode.PRAYER_MAT)) {
            val gen = SyntheticPrayerGenerator(seed = 401L)
            val engine = FusionEngine(mode)
            val wps = if (mode == TrackingMode.PRAYER_MAT) {
                listOf(
                    SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 800L, transitionMs = 100L, proxNear = false, lightLux = 120f),
                    SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 360L, transitionMs = 60L, proxNear = true, lightLux = 10f, floorImpulseMps2 = 0.25f),
                    SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 360L, transitionMs = 60L, proxNear = false, lightLux = 120f),
                    SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 360L, transitionMs = 60L, proxNear = true, lightLux = 10f, floorImpulseMps2 = 0.25f),
                    SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 1_000L, transitionMs = 60L, proxNear = false, lightLux = 120f),
                )
            } else {
                listOf(
                    gen.waypointFor(mode, "QIYAM", 600L, 200L),
                    gen.waypointFor(mode, "SAJDA", 550L, 250L),
                    gen.waypointFor(mode, "JALSA", 450L, 250L),
                    gen.waypointFor(mode, "SAJDA", 550L, 250L),
                    gen.waypointFor(mode, "QIYAM", 1_000L, 250L),
                )
            }
            gen.streamWaypoints(mode, wps, engine)
            assertEquals(0, engine.stateMachine.completedRakats, "Sub-floor quick cycle in $mode must count 0 rakats")
        }

        // 4b. Single Sajda (Sujood al-Tilawah) without Ruku -> 0 rakats, ZERO missed-sujood warnings
        for (mode in listOf(TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER, TrackingMode.PRAYER_MAT)) {
            val gen = SyntheticPrayerGenerator(seed = 402L)
            val engine = FusionEngine(mode)
            var warnings = 0
            val wps = listOf(
                gen.waypointFor(mode, "QIYAM", 2_000L, 200L),
                gen.waypointFor(mode, "SAJDA", 3_000L, 1_000L),
                gen.waypointFor(mode, "QIYAM", 22_000L, 1_000L),
            )
            gen.streamWaypoints(mode, wps, engine) { out ->
                if (out.eventType == FusionEventType.MISSED_SUJOOD_WARNING) warnings += 1
            }
            assertEquals(0, engine.stateMachine.completedRakats, "Sujood al-Tilawah in $mode must count 0 rakats")
            assertEquals(0, warnings, "Sujood al-Tilawah in $mode must emit 0 missed-sujood warnings")
        }
    }

    // Scenario 5: Ruku -> only 1 sajda -> stand -> 0 rakats + missed-sujood warning
    @Test
    fun scenario5_rukuThenSingleSajdaThenStandEmitsMissedSujoodWarning() {
        val gen = SyntheticPrayerGenerator(seed = 501L)
        val engine = FusionEngine(TrackingMode.POCKET_CHEST)
        var warnings = 0
        val wps = listOf(
            gen.waypointFor(TrackingMode.POCKET_CHEST, "QIYAM", 3_000L, 200L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "RUKU", 3_000L, 1_000L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "ITIDAL", 2_000L, 1_000L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", 3_000L, 1_000L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "QIYAM", 4_000L, 1_200L),
        )
        gen.streamWaypoints(TrackingMode.POCKET_CHEST, wps, engine) { out ->
            if (out.eventType == FusionEventType.MISSED_SUJOOD_WARNING) warnings += 1
        }
        assertEquals(0, engine.stateMachine.completedRakats, "Missed 2nd sajda must count 0 rakats")
        assertEquals(1, warnings, "Must emit 1 missed-sujood warning after Ruku + 1 Sajda + stand")
    }

    // Scenario 6: 1.5 s sensor gap mid-Jalsa -> freezeOnGap, UNCERTAIN, no rakat invented across gap
    @Test
    fun scenario6_sensorGapMidJalsaFreezesWithoutInventingRakat() {
        val gen = SyntheticPrayerGenerator(seed = 601L)
        val engine = FusionEngine(TrackingMode.POCKET_CHEST)
        var gapFrozenEvents = 0

        val beforeGap = listOf(
            gen.waypointFor(TrackingMode.POCKET_CHEST, "QIYAM", 5_000L, 200L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "RUKU", 3_000L, 1_000L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "ITIDAL", 2_000L, 1_000L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", 3_000L, 1_000L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "JALSA", 1_200L, 900L),
        )
        gen.streamWaypoints(TrackingMode.POCKET_CHEST, beforeGap, engine)

        // Inject 1.5 s sensor stall mid-Jalsa!
        gen.advanceGapMs(1_500L)

        val afterGap = listOf(
            gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", 3_000L, 900L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "QIYAM", 3_000L, 1_000L),
        )
        gen.streamWaypoints(TrackingMode.POCKET_CHEST, afterGap, engine) { out ->
            if (out.eventType == FusionEventType.GAP_FROZEN) gapFrozenEvents += 1
        }

        assertTrue(gapFrozenEvents >= 1, "1.5 s gap mid-Jalsa must trigger GAP_FROZEN")
        assertEquals(CounterConfidence.UNCERTAIN, engine.stateMachine.lastConfidence)
        assertEquals(0, engine.stateMachine.completedRakats, "Must NOT invent a rakat across a 1.5 s gap")
    }

    // Scenario 7: No gyro / no rotvec still counts 4-rakat normal chest+trouser with MEDIUM+; no barometer identical
    @Test
    fun scenario7_degradedNoGyroNoRotVecAndNoBarometerStillCount() {
        for (mode in listOf(TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER)) {
            // 7a. Gravity + linear accel ONLY (no gyro, no rotvec)
            val genNoGyro = SyntheticPrayerGenerator(
                seed = 701L,
                includeRotVec = false,
                includeGyro = false,
                includeBarometer = false,
            )
            val engineNoGyro = FusionEngine(mode)
            val confs = mutableListOf<CounterConfidence>()
            val wps = genNoGyro.buildPrayerWaypoints(mode, rakats = 4, rakatDurationSec = 35)
            genNoGyro.streamWaypoints(mode, wps, engineNoGyro) { out ->
                if (out.eventType == FusionEventType.RAKAT_COUNTED) confs.add(out.rakatConfidence)
            }
            assertEquals(
                4,
                engineNoGyro.stateMachine.completedRakats,
                "No-gyro/no-rotvec $mode must count 4 rakats",
            )
            assertTrue(confs.all { it == CounterConfidence.HIGH || it == CounterConfidence.MEDIUM })

            // 7b. With barometer vs without barometer -> identical exact counts
            val genWithBaro = SyntheticPrayerGenerator(seed = 702L, includeBarometer = true)
            val genNoBaro = SyntheticPrayerGenerator(seed = 702L, includeBarometer = false)
            val engineWithBaro = FusionEngine(mode)
            val engineNoBaro = FusionEngine(mode)
            genWithBaro.streamWaypoints(mode, genWithBaro.buildPrayerWaypoints(mode, 4, 35), engineWithBaro)
            genNoBaro.streamWaypoints(mode, genNoBaro.buildPrayerWaypoints(mode, 4, 35), engineNoBaro)
            assertEquals(4, engineWithBaro.stateMachine.completedRakats)
            assertEquals(engineWithBaro.stateMachine.completedRakats, engineNoBaro.stateMachine.completedRakats)
        }
    }

    // Scenario 8: Pocket rotated 90 deg after calibration -> quick re-anchor recovers & counts
    @Test
    fun scenario8_pocketRotated90DegRecoversAfterQuickReanchor() {
        for (mode in listOf(TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER)) {
            // Calibrated profile saved at 0 deg pocket orientation
            val calGen = SyntheticPrayerGenerator(seed = 801L, pocketRotationDeg = 0f)
            val savedProfile = CalibrationProfile.defaultFor(mode).copy(
                qiyamQuat = calGen.qQiyam,
                rukuQuat = SyntheticPrayerGenerator.mulQuat(calGen.qQiyam, Quat.fromAxisAngle(1f, 0f, 0f, 1.45f)),
                isUserCalibrated = true,
            )

            // Next prayer: phone placed in pocket rotated 90 deg about vertical axis!
            val rotGen = SyntheticPrayerGenerator(seed = 802L, pocketRotationDeg = 90f)
            val engine = FusionEngine(mode)
            engine.configure(mode, savedProfile)

            // Quick 2-second Qiyam re-anchor at the new 90-deg pocket orientation
            rotGen.streamWaypoints(mode, listOf(rotGen.waypointFor(mode, "QIYAM", 2_000L, 100L)), engine)
            engine.quickReanchorQiyam()

            // Now pray 2 full rakats -> online hinge re-learning + calibrated scalar anchors count accurately
            val prayerWps = rotGen.buildPrayerWaypoints(mode, rakats = 2, rakatDurationSec = 35)
            rotGen.streamWaypoints(mode, prayerWps, engine)

            assertEquals(2, engine.stateMachine.completedRakats, "90-deg rotated $mode must count 2 rakats after quick re-anchor")
        }
    }

    // Scenario 9: Phone propped with 15 deg roll in camera mode -> full 2-rakat prayer counted accurately
    @Test
    fun scenario9_cameraMode15DegProppedPhoneRollCountsAccurately() {
        val gen = SyntheticPrayerGenerator(seed = 901L)
        val engine = FusionEngine(TrackingMode.CAMERA)
        val confs = mutableListOf<CounterConfidence>()
        runSyntheticCameraPrayer(gen, engine, rakats = 2, rakatDurationSec = 35, cameraRollDeg = 15f, confs = confs)
        assertEquals(2, engine.stateMachine.completedRakats, "15-deg rolled camera must count 2 rakats")
        assertTrue(confs.all { it == CounterConfidence.HIGH })
    }

    // Scenario 10: Hot-path micro-benchmark -> 1 hour of 50 Hz frames (180,000 frames) runs in < 2 s on JVM
    @Test
    fun scenario10_oneHour50HzHotPathBenchmarkUnder2Seconds() {
        val engine = FusionEngine(TrackingMode.POCKET_CHEST)
        val frame = FusedFrame().apply {
            hasRotationVector = true; isGameRotationVector = true; rotVecAgeMs = 0L
            qx = 0.70710677f; qy = 0f; qz = 0f; qw = 0.70710677f
            hasGravity = true; gx = 0f; gy = 9.80665f; gz = 0f; gravityAgeMs = 0L
            hasAccel = true; ax = 0f; ay = 9.80665f; az = 0f; accelAgeMs = 0L
            hasLinearAccel = true; linDevX = 0f; linDevY = 0f; linDevZ = 0f; linAccelAgeMs = 0L
            hasGyro = true; wx = 0f; wy = 0f; wz = 0f; gyroAgeMs = 0L
            hasPressure = true; pressureHpa = 1013.25f; pressureAgeMs = 0L
            hasProximity = true; proximityNear = true; proximityAgeMs = 0L
            hasLight = true; lightLux = 4f; lightAgeMs = 0L
        }

        // Warm-up JIT (2,000 frames)
        var tMs = 1_000L
        repeat(2_000) {
            frame.timestampMs = tMs
            engine.step(frame)
            tMs += 20L
        }

        // Timed 1 hour @ 50 Hz = 180,000 frames reusing single FusedFrame instance
        // Hot-path review: FusionEngine.step() allocates ZERO lists, strings, or data classes.
        val mark = TimeSource.Monotonic.markNow()
        repeat(180_000) { idx ->
            frame.timestampMs = tMs
            // Mild sinusoidal variation so branch predictors exercise realistic math
            val s = ((idx % 100) - 50) * 0.0005f
            frame.linDevZ = s
            frame.wx = s
            engine.step(frame)
            tMs += 20L
        }
        val elapsedMs = mark.elapsedNow().inWholeMilliseconds
        assertTrue(
            elapsedMs < 2_000L,
            "180,000 frames (1 hour @ 50 Hz) took ${elapsedMs} ms, exceeding 2000 ms hot-path budget",
        )
    }

    // Regression: Zuhr/Asr/Isha where Rakats 1-2 have long Qiyam recitation (90s) and Rakats 3-4 are Fatiha-only (20s)
    @Test
    fun regression_longQiyamFirstTwoRakatsFollowedByShortFatihaRakatsCountsAllFour() {
        for (mode in listOf(TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER)) {
            val gen = SyntheticPrayerGenerator(seed = 1101L)
            val engine = FusionEngine(mode)
            val wps = mutableListOf(gen.waypointFor(mode, "QIYAM", 2_000L, 200L))
            // Rakats 1-2: 90s each (long Surah recitation in Qiyam)
            repeat(2) {
                wps.add(gen.waypointFor(mode, "QIYAM", 65_000L, 1_000L))
                wps.add(gen.waypointFor(mode, "RUKU", 4_000L, 1_100L))
                wps.add(gen.waypointFor(mode, "ITIDAL", 2_500L, 1_100L))
                wps.add(gen.waypointFor(mode, "SAJDA", 4_500L, 1_200L))
                wps.add(gen.waypointFor(mode, "JALSA", 2_500L, 1_000L))
                wps.add(gen.waypointFor(mode, "SAJDA", 4_500L, 1_000L))
                wps.add(gen.waypointFor(mode, "QIYAM", 2_000L, 1_200L))
            }
            // Rakats 3-4: 20s each (Fatiha only)
            repeat(2) { idx ->
                wps.add(gen.waypointFor(mode, "QIYAM", 5_500L, 800L))
                wps.add(gen.waypointFor(mode, "RUKU", 2_200L, 900L))
                wps.add(gen.waypointFor(mode, "ITIDAL", 1_500L, 900L))
                wps.add(gen.waypointFor(mode, "SAJDA", 2_400L, 900L))
                wps.add(gen.waypointFor(mode, "JALSA", 1_500L, 800L))
                wps.add(gen.waypointFor(mode, "SAJDA", 2_400L, 800L))
                if (idx == 0) {
                    wps.add(gen.waypointFor(mode, "QIYAM", 1_500L, 900L))
                } else {
                    wps.add(gen.waypointFor(mode, "JALSA", 6_000L, 800L))
                }
            }
            gen.streamWaypoints(mode, wps, engine)
            assertEquals(
                4,
                engine.stateMachine.completedRakats,
                "Mode=$mode must count all 4 rakats when Rakats 1-2 are 90s and Rakats 3-4 are 20s",
            )
        }
    }

    // Regression: Prayer mat 1-2 Hz light sensor (instant lux drop) WITH real floor impulse must still count Sajda
    @Test
    fun regression_prayerMatInstantLuxDropWithFloorImpulseCountsRakats() {
        val gen = SyntheticPrayerGenerator(seed = 1102L)
        val engine = FusionEngine(TrackingMode.PRAYER_MAT)
        val wps = mutableListOf(
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_000L, 200L, proxNear = false, lightLux = 150f)
        )
        repeat(2) {
            wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 8_000L, 200L, proxNear = false, lightLux = 150f))
            // Instant 20ms lux drop (simulating slow 1-2 Hz light sensor) paired with real floor impulse (0.35 m/s^2)
            wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 3_000L, 20L, proxNear = false, lightLux = 10f, floorImpulseMps2 = 0.35f))
            wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_200L, 20L, proxNear = false, lightLux = 150f))
            wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 3_000L, 20L, proxNear = false, lightLux = 10f, floorImpulseMps2 = 0.35f))
            wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 4_000L, 20L, proxNear = false, lightLux = 150f))
        }
        gen.streamWaypoints(TrackingMode.PRAYER_MAT, wps, engine)
        assertEquals(
            2,
            engine.stateMachine.completedRakats,
            "Slow-sampled lux drop accompanied by floor impulse must count both rakats on Prayer Mat",
        )
    }

    // Review Fix 1a: Prayer Mat 10s idle + 10x 1.0s hand covers with 2s gaps, prox near, lux 40% room, no floor impulse -> 0 rakats
    @Test
    fun prayerMatHandCovers1sWith40PctLuxAndNoFloorImpulseCountZeroRakats() {
        val gen = SyntheticPrayerGenerator(seed = 1201L)
        val engine = FusionEngine(TrackingMode.PRAYER_MAT)
        val roomLux = 120f
        val coverLux = roomLux * 0.40f // 48 lux (> matShadowEnter 38% = 45.6 lux)
        val wps = mutableListOf(
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 10_000L, 100L, proxNear = false, lightLux = roomLux)
        )
        repeat(10) {
            wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 1_000L, 60L, proxNear = true, lightLux = coverLux, floorImpulseMps2 = 0f))
            wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_000L, 60L, proxNear = false, lightLux = roomLux, floorImpulseMps2 = 0f))
        }
        gen.streamWaypoints(TrackingMode.PRAYER_MAT, wps, engine)
        assertEquals(0, engine.stateMachine.completedRakats, "10x 1.0s uncorroborated hand covers must count 0 rakats")
    }

    // Review Fix 1b: Prayer Mat 10s idle + 10x 1.5s hand covers with 2s gaps, prox near, lux 40% room, no floor impulse -> 0 counted (UNCERTAIN allowed)
    @Test
    fun prayerMatHandCovers1_5sWith40PctLuxAndNoFloorImpulseCountZeroRakats() {
        val gen = SyntheticPrayerGenerator(seed = 1202L)
        val engine = FusionEngine(TrackingMode.PRAYER_MAT)
        val roomLux = 120f
        val coverLux = roomLux * 0.40f
        var uncertainCount = 0
        val wps = mutableListOf(
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 10_000L, 100L, proxNear = false, lightLux = roomLux)
        )
        repeat(10) {
            wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 1_500L, 60L, proxNear = true, lightLux = coverLux, floorImpulseMps2 = 0f))
            wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_000L, 60L, proxNear = false, lightLux = roomLux, floorImpulseMps2 = 0f))
        }
        gen.streamWaypoints(TrackingMode.PRAYER_MAT, wps, engine) { out ->
            if (out.eventType == FusionEventType.UNCERTAIN_RAKAT) uncertainCount += 1
        }
        assertEquals(0, engine.stateMachine.completedRakats, "10x 1.5s uncorroborated hand covers must count 0 rakats")
        assertTrue(uncertainCount >= 1, "Proximity-only 1.5s hand cover pairs should emit UNCERTAIN_RAKAT rather than counting")
    }

    // Review Fix 1c: Prayer Mat real pattern (2s sajda, 1.5s jalsa, 2s sajda, floor impulse at onset, prox + shadow) -> counts HIGH
    @Test
    fun prayerMatRealPattern2sSajda1_5sJalsa2sSajdaWithImpulseAndShadowCountsHigh() {
        val gen = SyntheticPrayerGenerator(seed = 1203L)
        val engine = FusionEngine(TrackingMode.PRAYER_MAT)
        val confs = mutableListOf<CounterConfidence>()
        val wps = listOf(
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 1_000L, 100L, proxNear = false, lightLux = 120f),
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_000L, 100L, proxNear = true, lightLux = 10f, floorImpulseMps2 = 0.28f),
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 1_500L, 100L, proxNear = false, lightLux = 120f, floorImpulseMps2 = 0f),
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_000L, 100L, proxNear = true, lightLux = 10f, floorImpulseMps2 = 0.28f),
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 1_500L, 100L, proxNear = false, lightLux = 120f, floorImpulseMps2 = 0f),
        )
        gen.streamWaypoints(TrackingMode.PRAYER_MAT, wps, engine) { out ->
            if (out.eventType == FusionEventType.RAKAT_COUNTED) confs.add(out.rakatConfidence)
        }
        assertEquals(1, engine.stateMachine.completedRakats, "Real 2s-1.5s-2s Prayer Mat pattern with impulse + shadow must count 1 rakat")
        assertEquals(listOf(CounterConfidence.HIGH), confs, "Real Prayer Mat pattern must score HIGH confidence")
    }

    // Review Fix 2: Chest 2-rakat prayer where rakat 2 has no Ruku -> completedRakats == 1 and exactly one UNCERTAIN_RAKAT with RUKU_NOT_OBSERVED
    @Test
    fun chestTwoRakatPrayerWithNoRukuOnRakat2CountsOneAndEmitsUncertainRukuNotObserved() {
        val gen = SyntheticPrayerGenerator(seed = 1204L)
        // Asserts legacy rule rejecting chest rakats without Ruku; motion-first counts A->B->A2 and treats Ruku as optional bonus.
        val engine = FusionEngine(TrackingMode.POCKET_CHEST).apply { motionFirstEnabled = false }
        val uncertainReasons = mutableListOf<Int>()
        val wps = listOf(
            // Initial Qiyam + Rakat 1 (full with Ruku)
            gen.waypointFor(TrackingMode.POCKET_CHEST, "QIYAM", 4_000L, 200L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "RUKU", 3_000L, 1_000L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "ITIDAL", 2_000L, 1_000L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", 3_500L, 1_000L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "JALSA", 2_000L, 1_000L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", 3_500L, 1_000L),
            // Stand up for Rakat 2 (Rakat 1 counted)
            gen.waypointFor(TrackingMode.POCKET_CHEST, "QIYAM", 5_000L, 1_100L),
            // Rakat 2: Ruku missed -> goes straight to Sajda 1 -> Jalsa -> Sajda 2 -> Tashahhud
            gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", 3_500L, 1_000L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "JALSA", 2_000L, 1_000L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", 3_500L, 1_000L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "JALSA", 6_000L, 1_000L),
        )
        gen.streamWaypoints(TrackingMode.POCKET_CHEST, wps, engine) { out ->
            if (out.eventType == FusionEventType.UNCERTAIN_RAKAT) {
                uncertainReasons.add(out.uncertainReasonBits)
            }
        }
        assertEquals(1, engine.stateMachine.completedRakats, "Rakat 1 must be counted and missed-Ruku rakat 2 must NOT be counted")
        assertEquals(1, uncertainReasons.size, "Expected exactly 1 UNCERTAIN_RAKAT event for missed-Ruku rakat 2")
        assertTrue(
            (uncertainReasons[0] and UncertainRakatReason.RUKU_NOT_OBSERVED) != 0,
            "Expected RUKU_NOT_OBSERVED bit on UNCERTAIN_RAKAT, got ${uncertainReasons[0]}",
        )
        assertTrue(
            UncertainRakatReason.describe(UncertainRakatReason.RUKU_NOT_OBSERVED).contains("Ruku", ignoreCase = true),
            "UncertainRakatReason.describe must describe RUKU_NOT_OBSERVED",
        )
    }

    // Review Fix 3: Trouser kneeling chores ("kneel 3s -> half-rise to 30 deg for 2s -> kneel 3s -> stand") with continuous motion (0.4 m/s^2) -> 0 rakats
    @Test
    fun trouserKneelingChoresWithHalfRiseTo30DegAndContinuousMotionCountZeroRakats() {
        // 3a. With continuous small motion (0.4 m/s^2, no 1.2s stillness)
        run {
            val gen = SyntheticPrayerGenerator(seed = 1205L)
            // Asserts legacy fixed Jalsa angle band (30 deg rejected) and unfiltered isStill (0.40 m/s^2 rejected).
            val engine = FusionEngine(TrackingMode.POCKET_TROUSER).apply { motionFirstEnabled = false }
            val wps = listOf(
                gen.waypointFor(TrackingMode.POCKET_TROUSER, "QIYAM", 3_000L, 200L),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 52f, heightM = -0.45f, holdMs = 3_000L, transitionMs = 900L, holdLinNoiseMps2 = 0.40f),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 30f, heightM = -0.22f, holdMs = 2_000L, transitionMs = 700L, holdLinNoiseMps2 = 0.40f),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 52f, heightM = -0.45f, holdMs = 3_000L, transitionMs = 700L, holdLinNoiseMps2 = 0.40f),
                gen.waypointFor(TrackingMode.POCKET_TROUSER, "QIYAM", 4_000L, 900L),
            )
            gen.streamWaypoints(TrackingMode.POCKET_TROUSER, wps, engine)
            assertEquals(0, engine.stateMachine.completedRakats, "Trouser kneeling chore with 0.4 m/s^2 motion must count 0 rakats")
        }

        // 3b. Even if kneeling holds are still, half-rising to 30 deg (not entering Jalsa band) must count 0 rakats
        run {
            val gen = SyntheticPrayerGenerator(seed = 1206L)
            val engine = FusionEngine(TrackingMode.POCKET_TROUSER).apply { motionFirstEnabled = false }
            val wps = listOf(
                gen.waypointFor(TrackingMode.POCKET_TROUSER, "QIYAM", 3_000L, 200L),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 52f, heightM = -0.45f, holdMs = 3_000L, transitionMs = 900L),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 30f, heightM = -0.22f, holdMs = 2_000L, transitionMs = 700L),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 52f, heightM = -0.45f, holdMs = 3_000L, transitionMs = 700L),
                gen.waypointFor(TrackingMode.POCKET_TROUSER, "QIYAM", 4_000L, 900L),
            )
            gen.streamWaypoints(TrackingMode.POCKET_TROUSER, wps, engine)
            assertEquals(0, engine.stateMachine.completedRakats, "Trouser kneel + half-rise to 30 deg + kneel must count 0 rakats")
        }
    }

    private fun runSyntheticCameraPrayer(
        gen: SyntheticPrayerGenerator,
        engine: FusionEngine,
        rakats: Int,
        rakatDurationSec: Int,
        cameraRollDeg: Float,
        confs: MutableList<CounterConfidence>,
    ) {
        val rollRad = (cameraRollDeg * PI / 180.0).toFloat()
        val gx = -9.80665f * sin(rollRad)
        val gy = 9.80665f * cos(rollRad)
        val scale = rakatDurationSec / 35.0
        val qiyamMs = (9_000 * scale).toLong().coerceAtLeast(3_000L)
        val rukuMs = (3_500 * scale).toLong().coerceAtLeast(1_500L)
        val itidalMs = (2_200 * scale).toLong().coerceAtLeast(1_100L)
        val sajdaMs = (3_800 * scale).toLong().coerceAtLeast(1_500L)
        val jalsaMs = (2_200 * scale).toLong().coerceAtLeast(1_000L)
        val stepMs = 50L
        var tsMs = 1_000L

        fun feed(posture: String, durationMs: Long) {
            val frames = (durationMs / stepMs).toInt().coerceAtLeast(1)
            repeat(frames) {
                val pose = gen.buildCameraPoseFrame(posture, tsMs, cameraRollDeg)
                val out = engine.stepCameraPose(pose, gravityX = gx, gravityY = gy, gravityZ = 0f)
                if (out.eventType == FusionEventType.RAKAT_COUNTED) {
                    confs.add(out.rakatConfidence)
                }
                tsMs += stepMs
            }
        }

        feed("QIYAM", 2_000L)
        for (r in 1..rakats) {
            feed("QIYAM", qiyamMs)
            feed("RUKU", rukuMs)
            feed("ITIDAL", itidalMs)
            feed("SAJDA", sajdaMs)
            feed("JALSA", jalsaMs)
            feed("SAJDA", sajdaMs)
            if (r == rakats) {
                feed("JALSA", 4_000L)
            } else {
                feed("QIYAM", 1_500L)
            }
        }
    }

    // PART A Test 1: 10 s idle + 10x 2.0 s hand covers with 2 s gaps, prox near, lux 8% room, no floor impulse -> 0 rakats, >= 1 UNCERTAIN_RAKAT
    @Test
    fun prayerMatHandCovers2sWith8PctLuxAndNoFloorImpulseCountZeroAndEmitUncertain() {
        val gen = SyntheticPrayerGenerator(seed = 1301L)
        val engine = FusionEngine(TrackingMode.PRAYER_MAT)
        val roomLux = 120f
        val coverLux = roomLux * 0.08f // 9.6 lux (deep shadow well below 38% matShadowEnter)
        var uncertainCount = 0
        val wps = mutableListOf(
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 10_000L, 100L, proxNear = false, lightLux = roomLux)
        )
        repeat(10) {
            wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_000L, 60L, proxNear = true, lightLux = coverLux, floorImpulseMps2 = 0f))
            wps.add(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_000L, 60L, proxNear = false, lightLux = roomLux, floorImpulseMps2 = 0f))
        }
        gen.streamWaypoints(TrackingMode.PRAYER_MAT, wps, engine) { out ->
            if (out.eventType == FusionEventType.UNCERTAIN_RAKAT) uncertainCount += 1
        }
        assertEquals(0, engine.stateMachine.completedRakats, "10x 2.0s deep-shadow hand covers without floor impulse must count 0 rakats")
        assertTrue(uncertainCount >= 1, "Uncorroborated 2.0s hand cover pairs must emit at least 1 UNCERTAIN_RAKAT")
    }

    // PART A Test 2: Real pattern with floor impulse at ONLY the first sajda -> 1 rakat, MEDIUM
    @Test
    fun prayerMatRealPatternImpulseOnlyAtFirstSajdaCountsMedium() {
        val gen = SyntheticPrayerGenerator(seed = 1302L)
        val engine = FusionEngine(TrackingMode.PRAYER_MAT)
        val confs = mutableListOf<CounterConfidence>()
        val roomLux = 120f
        val coverLux = roomLux * 0.08f
        val wps = listOf(
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 1_500L, 100L, proxNear = false, lightLux = roomLux),
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_000L, 100L, proxNear = true, lightLux = coverLux, floorImpulseMps2 = 0.28f),
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 1_500L, 100L, proxNear = false, lightLux = roomLux, floorImpulseMps2 = 0f),
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_000L, 100L, proxNear = true, lightLux = coverLux, floorImpulseMps2 = 0f),
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 1_500L, 100L, proxNear = false, lightLux = roomLux, floorImpulseMps2 = 0f),
        )
        gen.streamWaypoints(TrackingMode.PRAYER_MAT, wps, engine) { out ->
            if (out.eventType == FusionEventType.RAKAT_COUNTED) confs.add(out.rakatConfidence)
        }
        assertEquals(1, engine.stateMachine.completedRakats, "Real pattern with floor impulse on first sajda only must count 1 rakat")
        assertEquals(listOf(CounterConfidence.MEDIUM), confs, "Single-impulse Prayer Mat rakat must score MEDIUM confidence")
    }

    // PART A Test 3: Real pattern on thick carpet (no floor impulse at either sajda, prox + 8% lux) -> 0 counted, UNCERTAIN_RAKAT emitted
    @Test
    fun prayerMatThickCarpetNoImpulseAtEitherSajdaEmitsUncertainAndZeroCount() {
        val gen = SyntheticPrayerGenerator(seed = 1303L)
        val engine = FusionEngine(TrackingMode.PRAYER_MAT)
        var uncertainCount = 0
        val roomLux = 120f
        val coverLux = roomLux * 0.08f
        val wps = listOf(
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 1_500L, 100L, proxNear = false, lightLux = roomLux),
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_200L, 100L, proxNear = true, lightLux = coverLux, floorImpulseMps2 = 0f),
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 1_500L, 100L, proxNear = false, lightLux = roomLux, floorImpulseMps2 = 0f),
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_200L, 100L, proxNear = true, lightLux = coverLux, floorImpulseMps2 = 0f),
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 1_500L, 100L, proxNear = false, lightLux = roomLux, floorImpulseMps2 = 0f),
        )
        gen.streamWaypoints(TrackingMode.PRAYER_MAT, wps, engine) { out ->
            if (out.eventType == FusionEventType.UNCERTAIN_RAKAT) uncertainCount += 1
        }
        assertEquals(0, engine.stateMachine.completedRakats, "Thick-carpet pair with zero floor impulses must not auto-count")
        assertTrue(uncertainCount >= 1, "Thick-carpet pair with zero floor impulses must emit UNCERTAIN_RAKAT")
    }

    // PART B Test 1: Seated Jalsa/Tashahhud close to camera (torso = 0.60, ankles hidden, hips y = 0.75) for 60 s
    // -> CameraContextGuard stays CLEAR and posture is JALSA, never QIYAM.
    @Test
    fun cameraCloseRangeSeatedJalsa60sStaysClearAndClassifiesJalsaNeverQiyam() {
        val guard = CameraContextGuard()
        val engine = FusionEngine(TrackingMode.CAMERA)

        var tsMs = 1_000L
        val stepMs = 50L
        val frames = (60_000L / stepMs).toInt()
        repeat(frames) {
            val pose = buildCloseRangePose(
                posture = "JALSA",
                tsMs = tsMs,
                torsoLen = 0.60f,
                hipY = 0.75f,
                anklesVisible = false,
                kneesVisible = false,
            )
            val gs = guard.onPoseFrame(pose, tsMs, isLockedTarget = true)
            assertEquals(CameraGuardReason.CLEAR, gs.reason, "60 s seated Jalsa at torso=0.60 must stay CLEAR (t=$tsMs)")
            assertFalse(gs.isBlockingCounting)

            engine.stepCameraPose(pose, cameraGuardBlocked = false)
            val belief = engine.cameraEvidence.belief
            assertTrue(
                belief.pJalsa > belief.pQiyam && belief.pJalsa >= 0.70f,
                "Seated close-range Jalsa must classify as JALSA (pJalsa=${belief.pJalsa}, pQiyam=${belief.pQiyam}, t=$tsMs)",
            )
            assertNotEquals(
                PrayerPhaseState.QIYAM,
                engine.stateMachine.currentState,
                "Seated close-range Jalsa must NEVER enter QIYAM",
            )
            assertFalse(
                engine.cameraEvidence.hasStandingCalibration,
                "Seated frames with hidden ankles must never auto-capture standing calibration",
            )
            tsMs += stepMs
        }
    }

    // PART B Test 2: Child walks up (torso 0.2 -> 0.7 in 1 s, hips rise), stays 10 s, leaves;
    // worshipper continues close-range prayer -> guard releases within 2 s, original target re-locks, and rakat counts.
    @Test
    fun cameraChildWalkUp10sOcclusionReleasesGuardWithin2sRelocksTargetAndCountsRakat() {
        val tracker = WorshipperTracker()
        val guard = CameraContextGuard()
        val engine = FusionEngine(TrackingMode.CAMERA)
        var tsMs = 1_000L
        val stepMs = 50L

        // 1. Worshipper stands still for 2.5 s at close range (auto-locks track & silently captures standing ref)
        repeat(50) {
            val adult = buildCloseRangePose(
                posture = "QIYAM",
                tsMs = tsMs,
                torsoLen = 0.48f,
                hipY = 0.56f,
                anklesVisible = true,
                kneesVisible = true,
                centerX = 0.50f,
            )
            val tr = tracker.update(listOf(adult), tsMs)
            val target = tr.lockedFrame
            val gs = guard.onPoseFrame(target, tsMs, isLockedTarget = tr.lockedTrackId != null && target != null)
            assertEquals(CameraGuardReason.CLEAR, gs.reason)
            if (target != null) {
                engine.stepCameraPose(target, cameraGuardBlocked = gs.isBlockingCounting)
            }
            tsMs += stepMs
        }
        val originalLockId = tracker.currentState().lockedTrackId
        assertTrue(originalLockId != null, "Solo adult must auto-lock within 2.5 s")
        assertTrue(engine.cameraEvidence.hasStandingCalibration, "Adult standing 2.5 s with legs visible must auto-capture standing calibration")

        // 2. Child walks up from far (torso 0.20, hipY 0.86) to very close (torso 0.70, hipY 0.73) over 1.0 s
        //    First enter while adult is still briefly visible so child gets its own track (and cannot steal adult lock),
        //    then child occludes adult for 10 s.
        var guardTriggeredDuringChildApproach = false
        for (i in 0 until 20) {
            val frac = i / 19f
            val childTorso = 0.20f + 0.50f * frac
            val childHipY = 0.86f - 0.13f * frac
            val child = buildCloseRangePose(
                posture = "QIYAM",
                tsMs = tsMs,
                torsoLen = childTorso,
                hipY = childHipY,
                anklesVisible = false,
                kneesVisible = false,
                centerX = 0.52f,
                shoulderHalfWidth = (0.04f + 0.14f * frac),
            )
            // Adult visible on initial entry frame (child torso=0.20 < 0.6*0.48 must NOT steal lock), then occluded
            val poses = if (i == 0) {
                listOf(
                    buildCloseRangePose("QIYAM", tsMs, torsoLen = 0.48f, hipY = 0.56f, anklesVisible = true, kneesVisible = true, centerX = 0.50f),
                    child,
                )
            } else {
                listOf(child)
            }
            val tr = tracker.update(poses, tsMs)
            assertEquals(originalLockId, tr.lockedTrackId, "Child must never steal original lockedTrackId")
            // Feed the foreground child pose to the camera guard as an unlocked close-up approaching the lens
            val gs = guard.onPoseFrame(child, tsMs, isLockedTarget = false)
            if (gs.reason == CameraGuardReason.CHECKING_SCREEN) {
                guardTriggeredDuringChildApproach = true
            }
            tsMs += stepMs
        }
        assertTrue(guardTriggeredDuringChildApproach, "Child walking up (torso 0.2->0.7, hips rising) must trigger CHECKING_SCREEN")

        // 3. Child stays close in front of lens for 10 s (occluding adult)
        repeat(200) {
            val childFront = buildCloseRangePose(
                posture = "QIYAM",
                tsMs = tsMs,
                torsoLen = 0.70f,
                hipY = 0.73f,
                anklesVisible = false,
                kneesVisible = false,
                centerX = 0.52f,
                shoulderHalfWidth = 0.18f,
                includeFrontalLargeFace = true,
            )
            val tr = tracker.update(listOf(childFront), tsMs)
            assertEquals(originalLockId, tr.lockedTrackId, "Locked adult ID must remain preserved during 10 s child occlusion")
            assertTrue(tr.isTargetTemporarilyLost, "Adult must be marked temporarily lost while occluded by child")
            guard.onPoseFrame(childFront, tsMs, isLockedTarget = false)
            tsMs += stepMs
        }
        assertEquals(CameraGuardReason.CHECKING_SCREEN, guard.state.reason, "Guard should still be CHECKING_SCREEN while child stands in front of lens")

        // 4. Child leaves; adult worshipper reappears close to the camera (torso=0.58)
        val childLeftAtMs = tsMs
        var guardReleasedAtMs = -1L
        var relockedOriginal = false

        fun stepAdultCloseRange(posture: String, durationMs: Long) {
            val count = (durationMs / stepMs).toInt().coerceAtLeast(1)
            repeat(count) {
                val ankles = posture == "QIYAM" || posture == "ITIDAL"
                val knees = ankles
                val torso = when (posture) {
                    "QIYAM", "ITIDAL" -> 0.52f
                    "RUKU" -> 0.46f
                    "SAJDA" -> 0.45f
                    else -> 0.58f
                }
                val hipY = when (posture) {
                    "QIYAM", "ITIDAL" -> 0.56f
                    "RUKU" -> 0.58f
                    "SAJDA" -> 0.78f
                    else -> 0.75f
                }
                val adult = buildCloseRangePose(
                    posture = posture,
                    tsMs = tsMs,
                    torsoLen = torso,
                    hipY = hipY,
                    anklesVisible = ankles,
                    kneesVisible = knees,
                    centerX = 0.50f,
                )
                val tr = tracker.update(listOf(adult), tsMs)
                if (tr.lockedTrackId == originalLockId && tr.lockedFrame != null) {
                    relockedOriginal = true
                }
                val target = tr.lockedFrame
                val gs = guard.onPoseFrame(target, tsMs, isLockedTarget = tr.lockedTrackId != null && target != null)
                if (guardReleasedAtMs < 0L && gs.reason == CameraGuardReason.CLEAR) {
                    guardReleasedAtMs = tsMs
                }
                if (target != null) {
                    engine.stepCameraPose(target, cameraGuardBlocked = gs.isBlockingCounting)
                }
                tsMs += stepMs
            }
        }

        // Adult resumes close-range rakat immediately after child leaves
        stepAdultCloseRange("QIYAM", 4_000L)
        assertTrue(relockedOriginal, "Original adult worshipper must re-lock after 10 s child occlusion")
        assertTrue(
            guardReleasedAtMs >= 0L && (guardReleasedAtMs - childLeftAtMs) <= 2_000L,
            "CameraContextGuard must release within 2 s of child leaving (elapsed=${guardReleasedAtMs - childLeftAtMs} ms)",
        )

        stepAdultCloseRange("RUKU", 3_000L)
        stepAdultCloseRange("ITIDAL", 2_000L)
        stepAdultCloseRange("SAJDA", 3_000L)
        stepAdultCloseRange("JALSA", 2_000L)
        stepAdultCloseRange("SAJDA", 3_000L)
        stepAdultCloseRange("JALSA", 3_500L)

        assertEquals(1, engine.stateMachine.completedRakats, "Rakat performed after child leaves must count accurately")
    }

    // PART B Test 3: Full 3-rakat Witr at close range (torso = 0.45-0.65, ankles visible only while standing) -> 3 rakats
    @Test
    fun cameraCloseRangeFull3RakatWitrCountsThreeRakats() {
        val tracker = WorshipperTracker()
        val guard = CameraContextGuard()
        val engine = FusionEngine(TrackingMode.CAMERA)
        var tsMs = 1_000L
        val stepMs = 50L

        fun feedWitr(posture: String, durationMs: Long) {
            val frames = (durationMs / stepMs).toInt().coerceAtLeast(1)
            val ankles = posture == "QIYAM" || posture == "ITIDAL"
            val knees = ankles
            val torso = when (posture) {
                "QIYAM", "ITIDAL" -> 0.50f
                "RUKU" -> 0.45f
                "SAJDA" -> 0.46f
                else -> 0.62f // close-range seated Jalsa/Tashahhud torso = 0.62 (within 0.45..0.65)
            }
            val hipY = when (posture) {
                "QIYAM", "ITIDAL" -> 0.54f
                "RUKU" -> 0.56f
                "SAJDA" -> 0.78f
                else -> 0.76f
            }
            repeat(frames) {
                val pose = buildCloseRangePose(
                    posture = posture,
                    tsMs = tsMs,
                    torsoLen = torso,
                    hipY = hipY,
                    anklesVisible = ankles,
                    kneesVisible = knees,
                    centerX = 0.50f,
                )
                val tr = tracker.update(listOf(pose), tsMs)
                val target = tr.lockedFrame
                val gs = guard.onPoseFrame(target, tsMs, isLockedTarget = tr.lockedTrackId != null && target != null)
                assertEquals(CameraGuardReason.CLEAR, gs.reason, "Close-range Witr $posture must stay CLEAR (t=$tsMs)")
                if (target != null) {
                    engine.stepCameraPose(target, cameraGuardBlocked = false)
                }
                tsMs += stepMs
            }
        }

        // Initial standing settle (2.5 s -> auto-locks & auto-calibrates standingHipY)
        feedWitr("QIYAM", 2_500L)
        assertTrue(engine.cameraEvidence.hasStandingCalibration, "Witr initial standing must auto-capture standing calibration")

        for (rakat in 1..3) {
            feedWitr("QIYAM", 6_000L)
            feedWitr("RUKU", 3_000L)
            feedWitr("ITIDAL", 2_000L)
            feedWitr("SAJDA", 3_000L)
            feedWitr("JALSA", 2_000L)
            feedWitr("SAJDA", 3_000L)
            when (rakat) {
                1 -> feedWitr("QIYAM", 1_500L)
                2 -> {
                    // Middle Tashahhud (seated 12 s) -> must hold TASHAHHUD, never jump to QIYAM until standing up
                    feedWitr("JALSA", 12_000L)
                    assertEquals(PrayerPhaseState.TASHAHHUD, engine.stateMachine.currentState)
                    assertEquals(2, engine.stateMachine.completedRakats)
                }
                3 -> {
                    // Final Tashahhud (seated 15 s) -> must hold TASHAHHUD and stop cleanly at 3 rakats
                    feedWitr("JALSA", 15_000L)
                    assertEquals(PrayerPhaseState.TASHAHHUD, engine.stateMachine.currentState)
                }
            }
        }

        assertEquals(3, engine.stateMachine.completedRakats, "Full 3-rakat close-range Witr must count exactly 3 rakats")
        engine.stopSession()
        assertEquals(3, engine.stateMachine.completedRakats, "stopSession must not invent a 4th rakat")
    }

    private fun buildCloseRangePose(
        posture: String,
        tsMs: Long,
        torsoLen: Float,
        hipY: Float,
        anklesVisible: Boolean,
        kneesVisible: Boolean,
        centerX: Float = 0.50f,
        shoulderHalfWidth: Float = 0.08f,
        includeFrontalLargeFace: Boolean = false,
    ): PoseFrame {
        val lms = MutableList(PoseIndex.COUNT) { Landmark(0.5f, 0.5f, 0f, 0.02f) }
        val torsoDeg = when (posture) {
            "QIYAM", "ITIDAL" -> 6f
            "RUKU" -> 84f
            "SAJDA" -> 124f
            "JALSA" -> 10f
            else -> 6f
        }
        val rad = (torsoDeg * PI / 180.0).toFloat()
        val shX = (centerX + torsoLen * sin(rad)).coerceIn(0.05f, 0.95f)
        val shY = (hipY - torsoLen * cos(rad)).coerceIn(0.03f, 0.96f)
        val headBelowHip = posture == "SAJDA"
        val noseX = (shX + 0.04f * sin(rad)).coerceIn(0.05f, 0.95f)
        val noseY = if (headBelowHip) (hipY + 0.05f).coerceAtMost(0.97f) else (shY - 0.05f).coerceAtLeast(0.02f)

        lms[PoseIndex.NOSE] = Landmark(noseX, noseY, 0f, 0.95f)
        if (includeFrontalLargeFace) {
            lms[PoseIndex.LEFT_EYE] = Landmark((noseX - 0.08f).coerceIn(0f, 1f), (noseY - 0.02f).coerceIn(0f, 1f), 0f, 0.95f)
            lms[PoseIndex.RIGHT_EYE] = Landmark((noseX + 0.08f).coerceIn(0f, 1f), (noseY - 0.02f).coerceIn(0f, 1f), 0f, 0.95f)
            lms[PoseIndex.LEFT_EAR] = Landmark((noseX - 0.14f).coerceIn(0f, 1f), noseY, 0f, 0.95f)
            lms[PoseIndex.RIGHT_EAR] = Landmark((noseX + 0.14f).coerceIn(0f, 1f), noseY, 0f, 0.95f)
        }
        lms[PoseIndex.LEFT_SHOULDER] = Landmark((shX - shoulderHalfWidth).coerceIn(0.02f, 0.98f), shY, 0f, 0.95f)
        lms[PoseIndex.RIGHT_SHOULDER] = Landmark((shX + shoulderHalfWidth).coerceIn(0.02f, 0.98f), shY, 0f, 0.95f)
        val elbowY = ((shY + hipY) * 0.5f).coerceIn(0.05f, 0.96f)
        lms[PoseIndex.LEFT_ELBOW] = Landmark((shX - shoulderHalfWidth - 0.02f).coerceIn(0.02f, 0.98f), elbowY, 0f, 0.90f)
        lms[PoseIndex.RIGHT_ELBOW] = Landmark((shX + shoulderHalfWidth + 0.02f).coerceIn(0.02f, 0.98f), elbowY, 0f, 0.90f)
        lms[PoseIndex.LEFT_WRIST] = Landmark((shX - shoulderHalfWidth * 0.6f).coerceIn(0.02f, 0.98f), (elbowY + 0.05f).coerceAtMost(0.97f), 0f, 0.88f)
        lms[PoseIndex.RIGHT_WRIST] = Landmark((shX + shoulderHalfWidth * 0.6f).coerceIn(0.02f, 0.98f), (elbowY + 0.05f).coerceAtMost(0.97f), 0f, 0.88f)
        lms[PoseIndex.LEFT_HIP] = Landmark((centerX - shoulderHalfWidth * 0.7f).coerceIn(0.02f, 0.98f), hipY, 0f, 0.95f)
        lms[PoseIndex.RIGHT_HIP] = Landmark((centerX + shoulderHalfWidth * 0.7f).coerceIn(0.02f, 0.98f), hipY, 0f, 0.95f)
        if (kneesVisible) {
            val kneeY = (hipY + 0.20f).coerceAtMost(0.94f)
            lms[PoseIndex.LEFT_KNEE] = Landmark((centerX - shoulderHalfWidth * 0.6f).coerceIn(0.02f, 0.98f), kneeY, 0f, 0.95f)
            lms[PoseIndex.RIGHT_KNEE] = Landmark((centerX + shoulderHalfWidth * 0.6f).coerceIn(0.02f, 0.98f), kneeY, 0f, 0.95f)
        }
        if (anklesVisible) {
            val ankleY = (hipY + 0.40f).coerceAtMost(0.98f)
            lms[PoseIndex.LEFT_ANKLE] = Landmark((centerX - shoulderHalfWidth * 0.6f).coerceIn(0.02f, 0.98f), ankleY, 0f, 0.95f)
            lms[PoseIndex.RIGHT_ANKLE] = Landmark((centerX + shoulderHalfWidth * 0.6f).coerceIn(0.02f, 0.98f), ankleY, 0f, 0.95f)
        }
        return PoseFrame(lms, tsMs)
    }

    // P1 #2: POCKET_TROUSER 32-36 deg Sajda -> Jalsa & Sajda 2 -> Tashahhud transitions do not deadlock
    @Test
    fun trouserPocket34DegSajdaToJalsaRiseCountsRakatWithoutDeadlock() {
        // 34 deg flex rise (56 -> 90 deg) with small height rise (+0.08 m < 0.25 m) must transition and count 1 rakat
        run {
            val gen = SyntheticPrayerGenerator(seed = 1401L)
            val engine = FusionEngine(TrackingMode.POCKET_TROUSER)
            val wps = listOf(
                gen.waypointFor(TrackingMode.POCKET_TROUSER, "QIYAM", 4_000L, 200L),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 56f, heightM = -0.45f, holdMs = 3_000L, transitionMs = 900L),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 90f, heightM = -0.37f, holdMs = 2_200L, transitionMs = 800L),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 56f, heightM = -0.45f, holdMs = 3_000L, transitionMs = 800L),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 90f, heightM = -0.37f, holdMs = 4_000L, transitionMs = 800L),
            )
            gen.streamWaypoints(TrackingMode.POCKET_TROUSER, wps, engine)
            assertEquals(1, engine.stateMachine.completedRakats, "34 deg trouser Sajda->Jalsa rise must count 1 rakat")
            assertEquals(PrayerPhaseState.TASHAHHUD, engine.stateMachine.currentState)
        }

        // 16 deg fidget (56 -> 72 deg) must NOT trigger Jalsa rise or count a rakat
        run {
            val gen = SyntheticPrayerGenerator(seed = 1402L)
            val engine = FusionEngine(TrackingMode.POCKET_TROUSER)
            val wps = listOf(
                gen.waypointFor(TrackingMode.POCKET_TROUSER, "QIYAM", 4_000L, 200L),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 56f, heightM = -0.45f, holdMs = 3_000L, transitionMs = 900L),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 72f, heightM = -0.40f, holdMs = 2_000L, transitionMs = 700L),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 56f, heightM = -0.45f, holdMs = 3_000L, transitionMs = 700L),
                gen.waypointFor(TrackingMode.POCKET_TROUSER, "QIYAM", 3_000L, 900L),
            )
            gen.streamWaypoints(TrackingMode.POCKET_TROUSER, wps, engine)
            assertEquals(0, engine.stateMachine.completedRakats, "16 deg trouser fidget must count 0 rakats")
        }
    }

    // P2 #8: POCKET_TROUSER trouserSajdaMinDropM (0.30 m) height-drop guard + no-linear-accel 1.2 s stillness
    @Test
    fun trouserPocketHeightDropGuardAndNoLinearAccelStillness() {
        // 1. With linear accel present, shallow height drop (-0.18 m > -0.30 m) must block Sajda entry
        run {
            val gen = SyntheticPrayerGenerator(seed = 1403L)
            // Asserts legacy fixed trouserSajdaMinDropM (0.30 m); motion-first uses learned descent with 0.14 m safety floor.
            val engine = FusionEngine(TrackingMode.POCKET_TROUSER).apply { motionFirstEnabled = false }
            val wps = listOf(
                gen.waypointFor(TrackingMode.POCKET_TROUSER, "QIYAM", 4_000L, 200L),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 52f, heightM = -0.18f, holdMs = 3_000L, transitionMs = 900L),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 94f, heightM = -0.10f, holdMs = 2_200L, transitionMs = 800L),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 52f, heightM = -0.18f, holdMs = 3_000L, transitionMs = 800L),
                SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 94f, heightM = -0.10f, holdMs = 4_000L, transitionMs = 800L),
            )
            gen.streamWaypoints(TrackingMode.POCKET_TROUSER, wps, engine)
            assertEquals(0, engine.stateMachine.completedRakats, "Trouser height drop < 0.30 m with linear accel must count 0 rakats")
        }

        // 2. Without linear accel (degraded hardware), 1.2 s stillness requirement still distinguishes calm prayer from jitter
        run {
            val sm = PrayerStateMachine(FusionConfig.DEFAULT)
            val act = ActivityGateStatus().apply { state = ActivityState.STILL }
            val stillKin = VerticalKinematicsState().apply { isStill = true; stillDurationMs = 1_500L; heightRelQiyamM = 0f }
            val movingKin = VerticalKinematicsState().apply { isStill = false; stillDurationMs = 0L; heightRelQiyamM = 0f }
            val trouserMask = PostureObservedMask.QIYAM or PostureObservedMask.SAJDA or PostureObservedMask.JALSA
            val qiyamBelief = PostureBelief().apply {
                pQiyam = 0.92f; confidence = 0.92f; observedMask = trouserMask
            }
            val sajdaBelief = PostureBelief().apply {
                pSajda = 0.90f; confidence = 0.90f; observedMask = trouserMask
            }
            val jalsaBelief = PostureBelief().apply {
                pJalsa = 0.90f; confidence = 0.90f; observedMask = trouserMask
            }

            var tMs = 1_000L
            // Enter QIYAM
            repeat(80) {
                sm.step(TrackingMode.POCKET_TROUSER, tMs, false, act, qiyamBelief, 0f, stillKin, hasLinearAccel = false)
                tMs += 20L
            }
            assertEquals(PrayerPhaseState.QIYAM, sm.currentState)

            // Non-still Sajda hold (1.8 s) must NOT enter SAJDA_1
            repeat(90) {
                sm.step(TrackingMode.POCKET_TROUSER, tMs, false, act, sajdaBelief, 52f, movingKin, hasLinearAccel = false)
                tMs += 20L
            }
            assertEquals(PrayerPhaseState.QIYAM, sm.currentState, "Non-still trouser Sajda without linear accel must not enter SAJDA_1")

            // Still Sajda >= 1.2 s without linear accel enters SAJDA_1 -> JALSA -> SAJDA_2 -> TASHAHHUD (1 rakat)
            repeat(100) {
                sm.step(TrackingMode.POCKET_TROUSER, tMs, false, act, sajdaBelief, 52f, stillKin, hasLinearAccel = false)
                tMs += 20L
            }
            assertEquals(PrayerPhaseState.SAJDA_1, sm.currentState)
            repeat(100) {
                sm.step(TrackingMode.POCKET_TROUSER, tMs, false, act, jalsaBelief, 90f, stillKin, hasLinearAccel = false)
                tMs += 20L
            }
            assertEquals(PrayerPhaseState.JALSA, sm.currentState)
            repeat(100) {
                sm.step(TrackingMode.POCKET_TROUSER, tMs, false, act, sajdaBelief, 52f, stillKin, hasLinearAccel = false)
                tMs += 20L
            }
            assertEquals(PrayerPhaseState.SAJDA_2, sm.currentState)
            repeat(120) {
                sm.step(TrackingMode.POCKET_TROUSER, tMs, false, act, jalsaBelief, 90f, stillKin, hasLinearAccel = false)
                tMs += 20L
            }
            assertEquals(1, sm.completedRakats, "Still trouser prayer without linear accel must count 1 rakat")
            assertEquals(PrayerPhaseState.TASHAHHUD, sm.currentState)
        }
    }

    // P2 #8: CAMERA missed-Ruku (RUKU_NOT_OBSERVED) recovery standing directly back to QIYAM
    @Test
    fun cameraMissedRukuStandBackToQiyamEmitsUncertainAndRecovers() {
        val gen = SyntheticPrayerGenerator(seed = 1404L)
        val engine = FusionEngine(TrackingMode.CAMERA)
        val uncertainReasons = mutableListOf<Int>()
        var tsMs = 1_000L
        val stepMs = 50L

        fun feed(posture: String, durationMs: Long) {
            val frames = (durationMs / stepMs).toInt().coerceAtLeast(1)
            repeat(frames) {
                val pose = gen.buildCameraPoseFrame(posture, tsMs, cameraRollDeg = 0f)
                val out = engine.stepCameraPose(pose, gravityX = 0f, gravityY = 9.80665f, gravityZ = 0f)
                if (out.eventType == FusionEventType.UNCERTAIN_RAKAT) {
                    uncertainReasons.add(out.uncertainReasonBits)
                }
                tsMs += stepMs
            }
        }

        // Standing -> skip Ruku -> Sajda 1 -> Jalsa -> Sajda 2 -> stand directly back to QIYAM
        feed("QIYAM", 5_000L)
        feed("SAJDA", 3_500L)
        feed("JALSA", 2_000L)
        feed("SAJDA", 3_500L)
        feed("QIYAM", 3_000L)

        assertEquals(0, engine.stateMachine.completedRakats, "Missed-Ruku camera rakat must not auto-count")
        assertEquals(1, uncertainReasons.size, "Missed-Ruku camera rakat must emit UNCERTAIN_RAKAT on stand-up")
        assertTrue((uncertainReasons[0] and UncertainRakatReason.RUKU_NOT_OBSERVED) != 0)
        assertEquals(PrayerPhaseState.QIYAM, engine.stateMachine.currentState, "Engine must recover cleanly to QIYAM")

        // Next complete rakat WITH Ruku must count cleanly as 1
        feed("QIYAM", 4_000L)
        feed("RUKU", 3_000L)
        feed("ITIDAL", 2_000L)
        feed("SAJDA", 3_500L)
        feed("JALSA", 2_000L)
        feed("SAJDA", 3_500L)
        feed("JALSA", 4_000L)
        assertEquals(1, engine.stateMachine.completedRakats, "Subsequent full rakat after missed-Ruku recovery must count")
    }

    // P2 #4 & #8: Prayer Mat optical-only, impulse-only, < 3.5 s pair span, and 260 ms lift release
    @Test
    fun prayerMatEdgeCasesOpticalOnlyImpulseOnlyShortSpanAndCleanReleaseLift() {
        // 1. Isolated optical-only (prox far, deep shadow, no impulse) -> 0 rakats
        run {
            val gen = SyntheticPrayerGenerator(seed = 1405L)
            val engine = FusionEngine(TrackingMode.PRAYER_MAT)
            val wps = listOf(
                SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 3_000L, 100L, proxNear = false, lightLux = 120f),
                SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_500L, 100L, proxNear = false, lightLux = 8f, floorImpulseMps2 = 0f),
                SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 1_500L, 100L, proxNear = false, lightLux = 120f),
                SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_500L, 100L, proxNear = false, lightLux = 8f, floorImpulseMps2 = 0f),
                SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_000L, 100L, proxNear = false, lightLux = 120f),
            )
            gen.streamWaypoints(TrackingMode.PRAYER_MAT, wps, engine)
            assertEquals(0, engine.stateMachine.completedRakats, "Optical-only without proximity/impulse must count 0 rakats")
        }

        // 2. Isolated impulse-only (prox far, normal room lux, floor impulses) -> 0 rakats
        run {
            val gen = SyntheticPrayerGenerator(seed = 1406L)
            val engine = FusionEngine(TrackingMode.PRAYER_MAT)
            val wps = listOf(
                SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 3_000L, 100L, proxNear = false, lightLux = 120f),
                SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_500L, 100L, proxNear = false, lightLux = 120f, floorImpulseMps2 = 0.45f),
                SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 1_500L, 100L, proxNear = false, lightLux = 120f),
                SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_500L, 100L, proxNear = false, lightLux = 120f, floorImpulseMps2 = 0.45f),
                SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, 2_000L, 100L, proxNear = false, lightLux = 120f),
            )
            gen.streamWaypoints(TrackingMode.PRAYER_MAT, wps, engine)
            assertEquals(0, engine.stateMachine.completedRakats, "Floor-impulse-only without proximity/shadow must count 0 rakats")
        }

        // 3. Pair span < 1.8 s (TempoModel.MIN_MAT_PAIR_SPAN_FLOOR_MS) -> rejected (0 rakats)
        run {
            val sm = PrayerStateMachine(FusionConfig.DEFAULT)
            val act = ActivityGateStatus().apply { state = ActivityState.STILL }
            val kin = VerticalKinematicsState()
            val sajdaBelief = PostureBelief().apply {
                pSajda = 0.96f; confidence = 0.98f; observedMask = PostureObservedMask.SAJDA
                matFloorCorroborated = true; matLuxRecovered = false; matProximityFar = false
            }
            val releaseBelief = PostureBelief().apply {
                pSajda = 0.05f; confidence = 0.85f; observedMask = PostureObservedMask.SAJDA
                matLuxRecovered = true; matProximityFar = true
            }
            var tMs = 1_000L
            // Sajda 1: 400 ms hold + 260 ms release = 660 ms
            repeat(20) { sm.step(TrackingMode.PRAYER_MAT, tMs, false, act, sajdaBelief, 0f, kin); tMs += 20L }
            repeat(20) { sm.step(TrackingMode.PRAYER_MAT, tMs, false, act, releaseBelief, 0f, kin); tMs += 20L }
            // Sajda 2: 400 ms hold + 260 ms release -> total pair span ~ 1.46 s < 1.8 s physiological floor
            repeat(20) { sm.step(TrackingMode.PRAYER_MAT, tMs, false, act, sajdaBelief, 0f, kin); tMs += 20L }
            repeat(15) { sm.step(TrackingMode.PRAYER_MAT, tMs, false, act, releaseBelief, 0f, kin); tMs += 20L }
            assertEquals(0, sm.completedRakats, "Prayer Mat pair span < 1.8 s floor must be rejected")
        }

        // 4. P2 #4: 260 ms clean release into JALSA (matRiseReleaseMs = 260 < 300 ms) + 600 ms total gap -> must NOT stall
        run {
            val sm = PrayerStateMachine(FusionConfig.DEFAULT)
            val act = ActivityGateStatus().apply { state = ActivityState.STILL }
            val kin = VerticalKinematicsState()
            val sajdaBelief = PostureBelief().apply {
                pSajda = 0.96f; confidence = 0.98f; observedMask = PostureObservedMask.SAJDA
                matFloorCorroborated = true; matLuxRecovered = false; matProximityFar = false
            }
            val releaseBelief = PostureBelief().apply {
                pSajda = 0.05f; confidence = 0.85f; observedMask = PostureObservedMask.SAJDA
                matLuxRecovered = true; matProximityFar = true
            }
            val ambiguousGapBelief = PostureBelief().apply {
                pSajda = 0.50f; confidence = 0.50f; observedMask = PostureObservedMask.SAJDA
                matLuxRecovered = false; matProximityFar = false
            }
            var tMs = 1_000L
            // Sajda 1: 1.6 s
            repeat(80) { sm.step(TrackingMode.PRAYER_MAT, tMs, false, act, sajdaBelief, 0f, kin); tMs += 20L }
            assertEquals(PrayerPhaseState.SAJDA_1, sm.currentState)
            // Exact 260 ms release (13 frames * 20 ms) -> enters JALSA with matRiseReleaseMs = 260 (< 300 ms riseMinMs)
            repeat(13) { sm.step(TrackingMode.PRAYER_MAT, tMs, false, act, releaseBelief, 0f, kin); tMs += 20L }
            assertEquals(PrayerPhaseState.JALSA, sm.currentState)
            // 340 ms mid-lift gap (total gap 600 ms >= 500 ms) without incrementing matRiseReleaseMs further
            repeat(17) { sm.step(TrackingMode.PRAYER_MAT, tMs, false, act, ambiguousGapBelief, 0f, kin); tMs += 20L }
            // Sajda 2: 1.6 s + 300 ms release -> must enter SAJDA_2 and count 1 rakat instead of stalling
            repeat(80) { sm.step(TrackingMode.PRAYER_MAT, tMs, false, act, sajdaBelief, 0f, kin); tMs += 20L }
            assertEquals(PrayerPhaseState.SAJDA_2, sm.currentState, "Clean 260 ms release + 600 ms gap must enter SAJDA_2")
            repeat(15) { sm.step(TrackingMode.PRAYER_MAT, tMs, false, act, releaseBelief, 0f, kin); tMs += 20L }
            assertEquals(1, sm.completedRakats, "Clean release + valid gap must count 1 rakat without matRiseReleaseMs stall")
        }
    }

    // P2 #5: FusionEngine.applyCalibrationProfile falls back to sajdaQuat when rukuQuat fails setHingeFromBowAnchor
    @Test
    fun fusionEngineCalibrationProfileFallsBackToSajdaQuatWhenRukuQuatTooSmall() {
        val qiyamQ = Quat.fromAxisAngle(1f, 0f, 0f, (PI.toFloat() * 0.5f))
        val sajdaRad = (55.0 * PI / 180.0).toFloat()
        val sajdaQ = Quat.fromAxisAngle(1f, 0f, 0f, (PI.toFloat() * 0.5f) - sajdaRad)
        val profile = CalibrationProfile.defaultFor(TrackingMode.POCKET_TROUSER).copy(
            isUserCalibrated = true,
            qiyamQuat = qiyamQ,
            rukuQuat = qiyamQ, // 0 deg delta -> setHingeFromBowAnchor(rukuQuat) returns false
            sajdaQuat = sajdaQ, // 55 deg delta -> fallback must learn hinge from sajdaQuat
        )
        val engine = FusionEngine(TrackingMode.POCKET_TROUSER)
        engine.applyCalibrationProfile(profile, applyOrientationAnchor = true)

        val frame = FusedFrame().apply {
            timestampMs = 1_000L
            hasRotationVector = true; isGameRotationVector = true; rotVecAgeMs = 0L
            qx = sajdaQ.x; qy = sajdaQ.y; qz = sajdaQ.z; qw = sajdaQ.w
            hasGravity = true; gx = 0f; gy = 9.80665f * cos(sajdaRad); gz = 9.80665f * sin(sajdaRad); gravityAgeMs = 0L
        }
        val angles = engine.orientation.step(frame)
        assertTrue(
            angles.flexionDeg in 45f..65f,
            "Expected positive ~55 deg flexion from sajdaQuat hinge fallback, got ${angles.flexionDeg}",
        )
    }

    // Combined scenario: Witr 3-rakat at close-range camera + 2 s bystander pass during Jalsa of Rakat 2 + Sahw at end
    @Test
    fun scenario_combinedWitrCloseRangeCameraWithJalsaBystanderOcclusionAndEndSahw() {
        val tracker = WorshipperTracker()
        val guard = CameraContextGuard()
        val engine = FusionEngine(TrackingMode.CAMERA)
        engine.setTargetRakats(3)
        var tsMs = 1_000L
        val stepMs = 50L
        var bridgedCount = 0
        val bridgedConfidences = mutableListOf<CounterConfidence>()
        var sahwEvents = 0
        var uncertainEvents = 0

        fun recordOutput(out: StateMachineStepOutput) {
            when (out.eventType) {
                FusionEventType.RAKAT_COUNTED -> {
                    if (out.isBridgedOcclusion) {
                        bridgedCount++
                        bridgedConfidences.add(out.rakatConfidence)
                    }
                }
                FusionEventType.SAJDA_SAHW_DETECTED -> sahwEvents++
                FusionEventType.UNCERTAIN_RAKAT -> uncertainEvents++
                else -> Unit
            }
        }

        fun feedWitr(posture: String, durationMs: Long) {
            val frames = (durationMs / stepMs).toInt().coerceAtLeast(1)
            val ankles = posture == "QIYAM" || posture == "ITIDAL"
            val knees = ankles
            val torso = when (posture) {
                "QIYAM", "ITIDAL" -> 0.50f
                "RUKU" -> 0.45f
                "SAJDA" -> 0.46f
                else -> 0.62f
            }
            val hipY = when (posture) {
                "QIYAM", "ITIDAL" -> 0.54f
                "RUKU" -> 0.56f
                "SAJDA" -> 0.78f
                else -> 0.76f
            }
            repeat(frames) {
                val pose = buildCloseRangePose(
                    posture = posture,
                    tsMs = tsMs,
                    torsoLen = torso,
                    hipY = hipY,
                    anklesVisible = ankles,
                    kneesVisible = knees,
                    centerX = 0.50f,
                )
                val tr = tracker.update(listOf(pose), tsMs)
                val target = tr.lockedFrame
                val gs = guard.onPoseFrame(target, tsMs, isLockedTarget = tr.lockedTrackId != null && target != null)
                assertEquals(CameraGuardReason.CLEAR, gs.reason, "Close-range Witr $posture must stay CLEAR (t=$tsMs)")
                if (target != null) {
                    val out = engine.stepCameraPose(target, cameraGuardBlocked = false)
                    recordOutput(out)
                }
                tsMs += stepMs
            }
        }

        // Initial standing settle (2.5 s -> auto-locks & auto-calibrates standingHipY)
        feedWitr("QIYAM", 2_500L)
        assertTrue(engine.cameraEvidence.hasStandingCalibration)

        // Rakat 1 (normal close-range) -> teaches TempoModel JALSA ~ 2.0 s -> bridge max = 3.0 s
        feedWitr("QIYAM", 6_000L)
        feedWitr("RUKU", 3_000L)
        feedWitr("ITIDAL", 2_000L)
        feedWitr("SAJDA", 3_000L)
        feedWitr("JALSA", 2_000L)
        feedWitr("SAJDA", 3_000L)
        feedWitr("QIYAM", 1_500L)
        assertEquals(1, engine.stateMachine.completedRakats, "Rakat 1 must count cleanly")

        // Rakat 2 with a 2.0 s bystander occlusion pass during Jalsa -> bridged cleanly as MEDIUM
        feedWitr("QIYAM", 5_000L)
        feedWitr("RUKU", 3_000L)
        feedWitr("ITIDAL", 2_000L)
        feedWitr("SAJDA", 3_000L)
        val occFrames = (2_000L / stepMs).toInt()
        repeat(occFrames) {
            // Bystander blocks worshipper while WorshipperTracker holds target memory
            val tr = tracker.update(emptyList(), tsMs)
            val out = engine.stepCameraTargetOccluded(tsMs, targetMemoryActive = tr.lockedTrackId != null)
            recordOutput(out)
            tsMs += stepMs
        }
        // Worshipper reappears in Sajda 2, then sits in middle Tashahhud
        feedWitr("SAJDA", 3_000L)
        feedWitr("JALSA", 6_000L)
        assertEquals(2, engine.stateMachine.completedRakats, "Rakat 2 with 2s Jalsa occlusion must bridge and count")

        // Rakat 3 (normal close-range) -> enters final Tashahhud at 3 of 3
        feedWitr("QIYAM", 6_000L)
        feedWitr("RUKU", 3_000L)
        feedWitr("ITIDAL", 2_000L)
        feedWitr("SAJDA", 3_000L)
        feedWitr("JALSA", 2_000L)
        feedWitr("SAJDA", 3_000L)
        feedWitr("JALSA", 5_000L)
        assertEquals(3, engine.stateMachine.completedRakats, "Rakat 3 must complete at 3 of 3")
        assertEquals(PrayerPhaseState.TASHAHHUD, engine.stateMachine.currentState)

        // Sajda Sahw at the end (2 prostrations from final Tashahhud without standing up)
        feedWitr("SAJDA", 2_600L)
        feedWitr("JALSA", 2_000L)
        feedWitr("SAJDA", 2_600L)
        feedWitr("JALSA", 4_000L)

        assertEquals(3, engine.stateMachine.completedRakats, "Combined Witr must finish with exactly 3 counted rakats")
        assertEquals(1, bridgedCount, "Exactly 1 rakat (Rakat 2) must be bridged")
        assertEquals(listOf(CounterConfidence.MEDIUM), bridgedConfidences, "Bridged Rakat 2 must be capped at MEDIUM")
        assertEquals(1, sahwEvents, "End Sajda Sahw must emit SAJDA_SAHW_DETECTED once")
        assertEquals(0, uncertainEvents, "Combined Witr must emit 0 uncertain events")
    }
}
