package com.namazcounter.domain.fusion

import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.TrackingMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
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
        // 4a. Two quick covers/bends < 8 s apart in MAT and TROUSER
        for (mode in listOf(TrackingMode.POCKET_TROUSER, TrackingMode.PRAYER_MAT)) {
            val gen = SyntheticPrayerGenerator(seed = 401L)
            val engine = FusionEngine(mode)
            val wps = listOf(
                gen.waypointFor(mode, "QIYAM", 800L, 200L),
                gen.waypointFor(mode, "SAJDA", 1_000L, 400L),
                gen.waypointFor(mode, "JALSA", 900L, 400L),
                gen.waypointFor(mode, "SAJDA", 1_000L, 400L),
                gen.waypointFor(mode, "QIYAM", 1_200L, 400L),
            )
            gen.streamWaypoints(mode, wps, engine)
            assertEquals(0, engine.stateMachine.completedRakats, "Quick cycle < 8s in $mode must count 0 rakats")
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
            assertEquals(4, engineNoGyro.stateMachine.completedRakats, "No-gyro/no-rotvec $mode must count 4 rakats")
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
        val engine = FusionEngine(TrackingMode.POCKET_CHEST)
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
            val engine = FusionEngine(TrackingMode.POCKET_TROUSER)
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
            val engine = FusionEngine(TrackingMode.POCKET_TROUSER)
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
}
