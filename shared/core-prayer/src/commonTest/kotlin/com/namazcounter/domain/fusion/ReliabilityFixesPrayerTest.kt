package com.namazcounter.domain.fusion

import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.PoseIndex
import com.namazcounter.domain.TrackingMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Targeted reproduction tests for real-world counting failures (Issues 1, 2, 3c, 4, 5c, 6b)
 * executed against the current code BEFORE applying fixes.
 */
class ReliabilityFixesPrayerTest {

    // --- Issue 1: phone held 40 deg back in hand, then pocketed ---
    @Test
    fun trouserHandTilted40DegThenPocketedCountsAll4Rakats() {
        val engine = FusionEngine(TrackingMode.POCKET_TROUSER, FusionConfig.DEFAULT)
        engine.setTargetRakats(4)
        val gen = SyntheticPrayerGenerator(seed = 101L, pocketRotationDeg = 0f, noiseScale = 0.4f)
        val waypoints = mutableListOf<SyntheticPrayerGenerator.MotionWaypoint>()
        // Phone held 40 deg tilted back in the open hand (uncovered, bright)
        waypoints.add(
            SyntheticPrayerGenerator.MotionWaypoint(
                flexDeg = -40f, heightM = 0.15f, holdMs = 1_500L, transitionMs = 200L,
                proxNear = false, lightLux = 250f,
            )
        )
        // Phone placed into pocket standing upright, still for 2.5 s
        waypoints.add(
            SyntheticPrayerGenerator.MotionWaypoint(
                flexDeg = 0f, heightM = 0f, holdMs = 2_500L, transitionMs = 800L,
                proxNear = true, lightLux = 5f,
            )
        )
        waypoints.addAll(gen.buildPrayerWaypoints(TrackingMode.POCKET_TROUSER, rakats = 4, rakatDurationSec = 30))

        gen.streamWaypoints(TrackingMode.POCKET_TROUSER, waypoints, engine)
        assertEquals(
            4,
            engine.stateMachine.completedRakats,
            "Trouser phone held 40 deg back in hand then pocketed must count 4/4 rakats (got ${engine.stateMachine.completedRakats})",
        )
    }

    @Test
    fun chestHandTilted40DegThenPocketedCountsAll4Rakats() {
        val engine = FusionEngine(TrackingMode.POCKET_CHEST, FusionConfig.DEFAULT)
        engine.setTargetRakats(4)
        val gen = SyntheticPrayerGenerator(seed = 102L, pocketRotationDeg = 0f, noiseScale = 0.4f)
        val waypoints = mutableListOf<SyntheticPrayerGenerator.MotionWaypoint>()
        waypoints.add(
            SyntheticPrayerGenerator.MotionWaypoint(
                flexDeg = -40f, heightM = 0.15f, holdMs = 1_500L, transitionMs = 200L,
                proxNear = false, lightLux = 250f,
            )
        )
        waypoints.add(
            SyntheticPrayerGenerator.MotionWaypoint(
                flexDeg = 0f, heightM = 0f, holdMs = 2_500L, transitionMs = 800L,
                proxNear = true, lightLux = 5f,
            )
        )
        waypoints.addAll(gen.buildPrayerWaypoints(TrackingMode.POCKET_CHEST, rakats = 4, rakatDurationSec = 30))

        gen.streamWaypoints(TrackingMode.POCKET_CHEST, waypoints, engine)
        assertEquals(
            4,
            engine.stateMachine.completedRakats,
            "Chest phone held 40 deg back in hand then pocketed must count 4/4 rakats (got ${engine.stateMachine.completedRakats})",
        )
    }

    // --- Issue 2: saved calibration profile reused when user faces a new heading ---
    @Test
    fun savedChestProfileFacingNewHeading90DegStillCounts4Rakats() {
        val savedQiyam = Quat.fromAxisAngle(1f, 0f, 0f, (PI / 2.0).toFloat())
        val savedRuku = SyntheticPrayerGenerator.mulQuat(
            savedQiyam,
            Quat.fromAxisAngle(1f, 0f, 0f, (84.0 * PI / 180.0).toFloat()),
        )
        val savedSajda = SyntheticPrayerGenerator.mulQuat(
            savedQiyam,
            Quat.fromAxisAngle(1f, 0f, 0f, (126.0 * PI / 180.0).toFloat()),
        )
        val savedProfile = CalibrationProfile.defaultFor(TrackingMode.POCKET_CHEST).copy(
            qiyamQuat = savedQiyam,
            rukuQuat = savedRuku,
            sajdaQuat = savedSajda,
            isUserCalibrated = true,
        )

        val engine = FusionEngine(TrackingMode.POCKET_CHEST, FusionConfig.DEFAULT)
        engine.setTargetRakats(4)
        engine.applyCalibrationProfile(savedProfile)

        // Pray facing a heading rotated 90 deg around world vertical Z (device +Y)
        val gen = SyntheticPrayerGenerator(seed = 201L, pocketRotationDeg = 90f, noiseScale = 0.4f)
        val waypoints = gen.buildPrayerWaypoints(TrackingMode.POCKET_CHEST, rakats = 4, rakatDurationSec = 30)
        gen.streamWaypoints(TrackingMode.POCKET_CHEST, waypoints, engine)
        assertEquals(
            4,
            engine.stateMachine.completedRakats,
            "Saved chest profile reused at 90 deg heading must count 4/4 rakats (got ${engine.stateMachine.completedRakats})",
        )
    }

    @Test
    fun savedTrouserProfileFacingNewHeading90DegStillCounts4Rakats() {
        val savedQiyam = Quat.fromAxisAngle(1f, 0f, 0f, (PI / 2.0).toFloat())
        val savedRuku = SyntheticPrayerGenerator.mulQuat(
            savedQiyam,
            Quat.fromAxisAngle(1f, 0f, 0f, (18.0 * PI / 180.0).toFloat()),
        )
        val savedSajda = SyntheticPrayerGenerator.mulQuat(
            savedQiyam,
            Quat.fromAxisAngle(1f, 0f, 0f, (52.0 * PI / 180.0).toFloat()),
        )
        val savedJalsa = SyntheticPrayerGenerator.mulQuat(
            savedQiyam,
            Quat.fromAxisAngle(1f, 0f, 0f, (96.0 * PI / 180.0).toFloat()),
        )
        val savedProfile = CalibrationProfile.defaultFor(TrackingMode.POCKET_TROUSER).copy(
            qiyamQuat = savedQiyam,
            rukuQuat = savedRuku,
            sajdaQuat = savedSajda,
            jalsaQuat = savedJalsa,
            isUserCalibrated = true,
        )

        val engine = FusionEngine(TrackingMode.POCKET_TROUSER, FusionConfig.DEFAULT)
        engine.setTargetRakats(4)
        engine.applyCalibrationProfile(savedProfile)

        val gen = SyntheticPrayerGenerator(seed = 202L, pocketRotationDeg = 90f, noiseScale = 0.4f)
        val waypoints = gen.buildPrayerWaypoints(TrackingMode.POCKET_TROUSER, rakats = 4, rakatDurationSec = 30)
        gen.streamWaypoints(TrackingMode.POCKET_TROUSER, waypoints, engine)
        assertEquals(
            4,
            engine.stateMachine.completedRakats,
            "Saved trouser profile reused at 90 deg heading must count 4/4 rakats (got ${engine.stateMachine.completedRakats})",
        )
    }

    // --- Issue 3c: camera calibration must reject sitting & moving poses ---
    @Test
    fun cameraCalibrationRejectsSittingPose() {
        val engine = FusionEngine(TrackingMode.CAMERA, FusionConfig.DEFAULT)
        engine.startCalibrationWizard()
        val gen = SyntheticPrayerGenerator(seed = 301L, noiseScale = 0f)
        var tMs = 1_000L
        var completed: CalibrationProfile? = null
        repeat(150) { // 5 s sitting in Jalsa
            val pf = gen.buildCameraPoseFrame("JALSA", tMs)
            val prog = engine.stepCameraCalibration(pf)
            if (prog?.completedProfile != null) completed = prog.completedProfile
            tMs += 33L
        }
        assertEquals(
            null,
            completed,
            "Camera STAND calibration must reject a sitting (JALSA) pose",
        )
    }

    @Test
    fun cameraCalibrationRejectsMovingStandingPose() {
        val engine = FusionEngine(TrackingMode.CAMERA, FusionConfig.DEFAULT)
        engine.startCalibrationWizard()
        var tMs = 1_000L
        var completed: CalibrationProfile? = null
        repeat(150) { i ->
            // Oscillate horizontally rapidly while upright
            val shift = 0.14f * sin(i * 0.6f)
            val lms = MutableList(PoseIndex.COUNT) { Landmark(0.5f + shift, 0.5f, 0f, 0.95f) }
            lms[PoseIndex.NOSE] = Landmark(0.5f + shift, 0.22f, 0f, 0.95f)
            lms[PoseIndex.LEFT_SHOULDER] = Landmark(0.46f + shift, 0.30f, 0f, 0.95f)
            lms[PoseIndex.RIGHT_SHOULDER] = Landmark(0.54f + shift, 0.30f, 0f, 0.95f)
            lms[PoseIndex.LEFT_HIP] = Landmark(0.47f + shift, 0.50f, 0f, 0.95f)
            lms[PoseIndex.RIGHT_HIP] = Landmark(0.53f + shift, 0.50f, 0f, 0.95f)
            lms[PoseIndex.LEFT_KNEE] = Landmark(0.47f + shift, 0.68f, 0f, 0.95f)
            lms[PoseIndex.RIGHT_KNEE] = Landmark(0.53f + shift, 0.68f, 0f, 0.95f)
            lms[PoseIndex.LEFT_ANKLE] = Landmark(0.47f + shift, 0.85f, 0f, 0.95f)
            lms[PoseIndex.RIGHT_ANKLE] = Landmark(0.53f + shift, 0.85f, 0f, 0.95f)
            val prog = engine.stepCameraCalibration(PoseFrame(lms, tMs))
            if (prog?.completedProfile != null) completed = prog.completedProfile
            tMs += 33L
        }
        assertEquals(
            null,
            completed,
            "Camera STAND calibration must reject a rapidly moving person",
        )
    }

    // --- Issue 5c: 2.5 s camera guard hold inside one posture must NOT contaminate the rakat ---
    @Test
    fun cameraGuardHoldOf2Point5SecondsInsideQiyamStillCounts4Rakats() {
        val engine = FusionEngine(TrackingMode.CAMERA, FusionConfig.DEFAULT)
        engine.setTargetRakats(4)
        val gen = SyntheticPrayerGenerator(seed = 503L, noiseScale = 0.2f)
        var tMs = 1_000L
        var uncertainEvents = 0

        fun emitPose(posture: String, durationMs: Long, blocked: Boolean = false) {
            val steps = (durationMs / 33L).toInt().coerceAtLeast(1)
            repeat(steps) {
                val out = engine.stepCameraPose(
                    poseFrame = gen.buildCameraPoseFrame(posture, tMs),
                    cameraGuardBlocked = blocked,
                )
                if (out.eventType == FusionEventType.UNCERTAIN_RAKAT) uncertainEvents += 1
                tMs += 33L
            }
        }

        // Auto-calibrate standing first
        emitPose("QIYAM", 2_500L)
        for (r in 1..4) {
            emitPose("QIYAM", 2_000L)
            if (r == 2) {
                // 2.5 s brief guard hold while still in QIYAM (no posture missed!)
                emitPose("QIYAM", 2_500L, blocked = true)
                emitPose("QIYAM", 1_500L, blocked = false)
            }
            emitPose("RUKU", 2_500L)
            emitPose("QIYAM", 1_500L)
            emitPose("SAJDA", 2_500L)
            emitPose("JALSA", 1_800L)
            emitPose("SAJDA", 2_500L)
            emitPose(if (r == 4 || r == 2) "JALSA" else "QIYAM", 2_500L)
        }
        assertEquals(4, engine.stateMachine.completedRakats, "2.5 s guard hold inside QIYAM must not lose rakat 2")
        assertEquals(0, uncertainEvents, "2.5 s guard hold with no missed step must not emit UNCERTAIN_RAKAT")
    }

    // --- Issue 6b: +1 during Sajda 2 then stand up must yield +1 total, not +2 ---
    @Test
    fun manualPlusOneDuringSajda2ThenStandUpCountsPlusOneTotalNotTwo() {
        val engine = FusionEngine(TrackingMode.CAMERA, FusionConfig.DEFAULT)
        engine.setTargetRakats(4)
        val gen = SyntheticPrayerGenerator(seed = 602L, noiseScale = 0.1f)
        var tMs = 1_000L

        fun emitPose(posture: String, durationMs: Long) {
            val steps = (durationMs / 33L).toInt().coerceAtLeast(1)
            repeat(steps) {
                engine.stepCameraPose(gen.buildCameraPoseFrame(posture, tMs))
                tMs += 33L
            }
        }

        emitPose("QIYAM", 2_500L)
        emitPose("RUKU", 2_500L)
        emitPose("QIYAM", 1_500L)
        emitPose("SAJDA", 2_500L)
        emitPose("JALSA", 1_800L)
        emitPose("SAJDA", 2_500L)

        // User taps +1 during Sajda 2 (completed becomes 1).
        engine.setCompletedRakats(1)
        assertEquals(1, engine.stateMachine.completedRakats)

        // User stands up into rakat 2's Qiyam -> must NOT double-count to 2!
        emitPose("QIYAM", 2_500L)
        assertEquals(
            1,
            engine.stateMachine.completedRakats,
            "After manual +1 in Sajda 2, standing up must stay at 1 (not double-count to ${engine.stateMachine.completedRakats})",
        )
    }

    // --- Issue 4: Mat mode with real contract proximity counts 4/4; uncovered = 0 ---
    @Test
    fun prayerMatCounts4Of4WithContractProximityAndZeroWhenUncovered() {
        val engine = FusionEngine(TrackingMode.PRAYER_MAT, FusionConfig.DEFAULT)
        engine.setTargetRakats(4)
        val gen = SyntheticPrayerGenerator(seed = 401L, noiseScale = 0.2f)
        val waypoints = gen.buildPrayerWaypoints(TrackingMode.PRAYER_MAT, rakats = 4, rakatDurationSec = 30)
        gen.streamWaypoints(TrackingMode.PRAYER_MAT, waypoints, engine)
        assertEquals(4, engine.stateMachine.completedRakats, "Mat mode with contract proximity must count 4/4")

        val engineUncovered = FusionEngine(TrackingMode.PRAYER_MAT, FusionConfig.DEFAULT)
        engineUncovered.setTargetRakats(4)
        val uncoveredGen = SyntheticPrayerGenerator(seed = 402L, noiseScale = 0.2f)
        val uncoveredWps = List(4) {
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 3_000L, transitionMs = 200L, proxNear = false, lightLux = 120f)
        }
        uncoveredGen.streamWaypoints(TrackingMode.PRAYER_MAT, uncoveredWps, engineUncovered)
        assertEquals(0, engineUncovered.stateMachine.completedRakats, "Uncovered mat must count 0")
    }

    // --- Issue 6b: +1 then -1 during Sajda 2 cancels credit so standing up still counts 1 ---
    @Test
    fun manualPlusOneThenMinusOneCancelsCreditSoStandUpCountsOne() {
        val engine = FusionEngine(TrackingMode.CAMERA, FusionConfig.DEFAULT)
        engine.setTargetRakats(4)
        val gen = SyntheticPrayerGenerator(seed = 603L, noiseScale = 0.1f)
        var tMs = 1_000L

        fun emitPose(posture: String, durationMs: Long) {
            val steps = (durationMs / 33L).toInt().coerceAtLeast(1)
            repeat(steps) {
                engine.stepCameraPose(gen.buildCameraPoseFrame(posture, tMs))
                tMs += 33L
            }
        }

        emitPose("QIYAM", 2_500L)
        emitPose("RUKU", 2_500L)
        emitPose("QIYAM", 1_500L)
        emitPose("SAJDA", 2_500L)
        emitPose("JALSA", 1_800L)
        emitPose("SAJDA", 2_500L)

        // User taps +1 then immediately undoes with -1.
        engine.setCompletedRakats(1)
        engine.setCompletedRakats(0)
        assertEquals(0, engine.stateMachine.completedRakats)

        emitPose("QIYAM", 2_500L)
        assertEquals(
            1,
            engine.stateMachine.completedRakats,
            "Canceling +1 with -1 during Sajda 2 must clear pending credit so stand-up counts 1",
        )
    }

    // --- Issue 1: remove & re-pocket re-anchors while keeping completedRakats ---
    @Test
    fun pocketRemovalAndRepocketReanchorsWhileKeepingCompletedCount() {
        val engine = FusionEngine(TrackingMode.POCKET_TROUSER, FusionConfig.DEFAULT)
        engine.setTargetRakats(4)
        val gen = SyntheticPrayerGenerator(seed = 109L, pocketRotationDeg = 0f, noiseScale = 0.3f)
        val waypoints = mutableListOf<SyntheticPrayerGenerator.MotionWaypoint>()
        // Initial enclosed upright hold -> locks anchor #1
        waypoints.add(
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 2_500L, transitionMs = 200L, proxNear = true, lightLux = 5f)
        )
        // Complete 1 rakat
        waypoints.addAll(gen.buildPrayerWaypoints(TrackingMode.POCKET_TROUSER, rakats = 1, rakatDurationSec = 30))
        // Remove phone (> notInPlaceTimeoutMs = 5_000 ms)
        waypoints.add(
            SyntheticPrayerGenerator.MotionWaypoint(-35f, 0.25f, holdMs = 6_000L, transitionMs = 400L, proxNear = false, lightLux = 250f)
        )
        // Re-pocket upright still 2.5 s -> should lock anchor #2 and keep completed = 1
        waypoints.add(
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 2_500L, transitionMs = 400L, proxNear = true, lightLux = 5f)
        )
        gen.streamWaypoints(TrackingMode.POCKET_TROUSER, waypoints, engine)

        val status = engine.snapshotStatus()
        assertEquals(1, engine.stateMachine.completedRakats, "Re-pocket re-anchor must keep completedRakats")
        assertTrue(status.pocketAnchorConfirmed, "Phone must be re-anchored after re-pocketing upright and still")
        assertTrue(
            status.pocketAnchorLockedCount >= 2,
            "Expected at least 2 anchor locks (initial + post-removal), got ${status.pocketAnchorLockedCount}",
        )
    }

    // --- Issue 1: still Ruku/Sajda/Jalsa must NEVER trigger a re-anchor ---
    @Test
    fun stillSajdaAndJalsaNeverTriggerPocketReanchor() {
        val engine = FusionEngine(TrackingMode.POCKET_TROUSER, FusionConfig.DEFAULT)
        engine.setTargetRakats(4)
        val gen = SyntheticPrayerGenerator(seed = 110L, pocketRotationDeg = 0f, noiseScale = 0.2f)
        val initial = listOf(
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 2_500L, transitionMs = 200L, proxNear = true, lightLux = 5f),
            // Still in Sajda for 6 s
            SyntheticPrayerGenerator.MotionWaypoint(52f, -0.45f, holdMs = 6_000L, transitionMs = 600L, proxNear = true, lightLux = 5f),
            // Still in Jalsa for 6 s
            SyntheticPrayerGenerator.MotionWaypoint(96f, -0.35f, holdMs = 6_000L, transitionMs = 600L, proxNear = true, lightLux = 5f),
        )
        gen.streamWaypoints(TrackingMode.POCKET_TROUSER, initial, engine)
        val status = engine.snapshotStatus()
        assertEquals(
            1,
            status.pocketAnchorLockedCount,
            "Still Sajda/Jalsa must NEVER re-anchor standing reference (got ${status.pocketAnchorLockedCount})",
        )
    }

    // --- Issue 3c: camera calibration accepts still standing pose ---
    @Test
    fun cameraCalibrationAcceptsStillStandingPose() {
        val engine = FusionEngine(TrackingMode.CAMERA, FusionConfig.DEFAULT)
        engine.startCalibrationWizard()
        val gen = SyntheticPrayerGenerator(seed = 302L, noiseScale = 0f)
        var tMs = 1_000L
        var completed: CalibrationProfile? = null
        repeat(150) { // 5 s standing still
            val pf = gen.buildCameraPoseFrame("QIYAM", tMs)
            val prog = engine.stepCameraCalibration(pf)
            if (prog?.completedProfile != null) completed = prog.completedProfile
            tMs += 33L
        }
        assertNotNull(completed, "Camera STAND calibration must accept a still upright standing pose")
    }
}
