package com.namazcounter.domain.fusion

import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.PoseIndex
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.WorshipperTracker
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Targeted tests reproducing reliability bugs in :shared:core-detection before fixing them.
 */
class ReliabilityFixesDetectionTest {

    // --- Issue 3 (pocket STAND requires enclosure) ---
    @Test
    fun pocketCalibrationStandStepDoesNotAdvanceWhenUncovered() {
        val orient = OrientationEstimator(FusionConfig.DEFAULT)
        val kin = VerticalKinematics(FusionConfig.DEFAULT)
        val wizard = CalibrationWizardController(mode = TrackingMode.POCKET_TROUSER)
        val frame = FusedFrame().apply {
            hasGravity = true; gx = 0f; gy = 9.80665f; gz = 0f; gravityAgeMs = 0L
            hasGyro = true; wx = 0f; wy = 0f; wz = 0f; gyroAgeMs = 0L
            hasLinearAccel = true; linDevX = 0f; linDevY = 0f; linDevZ = 0f; linAccelAgeMs = 0L
            hasProximity = true; proximityNear = false; proximityDistanceCm = 5f
            hasLight = true; lightLux = 200f
        }
        var lastProg: CalibrationWizardProgress? = null
        var tMs = 1_000L
        repeat(200) { // 4 s completely still but in the open hand (not enclosed)
            frame.timestampMs = tMs
            orient.step(frame)
            kin.step(frame, orient)
            lastProg = wizard.step(frame, orient, kin)
            tMs += 20L
        }
        assertNotNull(lastProg)
        assertEquals(
            CalibrationStep.STAND,
            lastProg!!.step,
            "Pocket STAND step must NOT complete when phone is uncovered in the open hand",
        )
    }

    // --- Issue 3b (validation failure restarts from STAND and falls back after 2 failures) ---
    @Test
    fun pocketCalibrationValidationFailureRestartsFromStand() {
        val orient = OrientationEstimator(FusionConfig.DEFAULT)
        val kin = VerticalKinematics(FusionConfig.DEFAULT)
        val wizard = CalibrationWizardController(mode = TrackingMode.POCKET_TROUSER)
        val frame = FusedFrame().apply {
            hasRotationVector = true; isGameRotationVector = true; rotVecAgeMs = 0L
            hasGravity = true; gravityAgeMs = 0L
            hasGyro = true; gyroAgeMs = 0L
            hasLinearAccel = true; linAccelAgeMs = 0L
            hasProximity = true; proximityNear = true; proximityDistanceCm = 0f
            hasLight = true; lightLux = 5f
        }
        val qUp = Quat.fromAxisAngle(1f, 0f, 0f, (PI / 2.0).toFloat())
        var tMs = 1_000L
        var redoProg: CalibrationWizardProgress? = null
        // Hold identical upright pose for all 4 steps -> validation must fail (Sajda too close to Qiyam)
        for (attempt in 0 until 700) {
            frame.timestampMs = tMs
            frame.qx = qUp.x; frame.qy = qUp.y; frame.qz = qUp.z; frame.qw = qUp.w
            frame.gx = 0f; frame.gy = 9.80665f; frame.gz = 0f
            orient.step(frame)
            kin.step(frame, orient)
            val prog = wizard.step(frame, orient, kin)
            if (prog.needsRedoStep != null) {
                redoProg = prog
                break
            }
            tMs += 20L
        }
        assertNotNull(redoProg, "Expected calibration validation failure when all holds are identical")
        assertEquals(
            CalibrationStep.STAND,
            redoProg!!.step,
            "Failed pocket calibration must restart from STAND, not jump back only to ${redoProg!!.step}",
        )
    }

    // --- Issue 4 (FrameAligner strictly follows RawSensorEvent contract: v0=cm, v1>0.5 => near) ---
    @Test
    fun frameAlignerReadsSwappedAndroidProximityAsFar() {
        val aligner = FrameAligner(FusionConfig.DEFAULT)
        val ev = RawSensorEvent()
        // Old buggy Android sender passed (v0 = 1f, v1 = 0f) for near.
        ev.set(RawSensorType.PROXIMITY, 1f, 0f, 0f, 0f, 1_000_000_000L, 3)
        aligner.onEvent(ev) { }
        ev.set(RawSensorType.ACCEL, 0f, 0f, 9.80665f, 0f, 1_020_000_000L, 3)
        var nearFromSwapped = true
        aligner.onEvent(ev) { f -> nearFromSwapped = f.proximityNear }
        assertFalse(nearFromSwapped, "Swapped (1,0) MUST read far under the documented RawSensorEvent contract")

        // Correct contract: (v0 = 0f, v1 = 1f) reads near.
        ev.set(RawSensorType.PROXIMITY, 0f, 1f, 0f, 0f, 1_040_000_000L, 3)
        aligner.onEvent(ev) { }
        ev.set(RawSensorType.ACCEL, 0f, 0f, 9.80665f, 0f, 1_060_000_000L, 3)
        var nearFromValid = false
        aligner.onEvent(ev) { f -> nearFromValid = f.proximityNear }
        assertTrue(nearFromValid, "Contract (0,1) MUST read near")
    }

    // --- Issue 5d (WorshipperTracker keeps solo lock once locked, flags needsSelection when unlocked + 2 people) ---
    @Test
    fun worshipperTrackerKeepsLockWhenSecondPersonAppearsAfterSoloLock() {
        val tracker = WorshipperTracker()
        val p1 = makeStandingPose(centerX = 0.35f, tsMs = 0L)
        tracker.update(listOf(p1), nowMs = 0L)
        val locked = tracker.update(listOf(makeStandingPose(0.35f, 1_600L)), nowMs = 1_600L)
        assertNotNull(locked.lockedTrackId, "Solo worshipper should auto-lock after 1.5 s")

        val p2 = makeStandingPose(centerX = 0.72f, tsMs = 2_000L)
        val twoPeople = tracker.update(listOf(makeStandingPose(0.35f, 2_000L), p2), nowMs = 2_000L)
        assertFalse(twoPeople.needsSelection, "Already-locked worshipper must NOT trigger needsSelection")
        assertNotNull(twoPeople.lockedFrame, "Locked worshipper frame must remain active")
    }

    // --- Issue 5a (mapGravityForCamera across all 4 display rotations and front/rear cameras) ---
    @Test
    fun mapGravityForCameraHandlesAllRotationsAndFrontZFlip() {
        val out = FloatArray(3)
        val g = 9.80665f

        // 0 deg portrait upright: (0, +g, 0) -> (0, +g, 0) rear & front
        CameraPoseEvidenceEvaluator.mapGravityForCamera(0f, g, 0f, 0, isFrontCamera = false, out)
        assertEquals(0f, out[0], 1e-4f)
        assertEquals(g, out[1], 1e-4f)
        assertEquals(0f, out[2], 1e-4f)

        // 90 deg landscape upright (top left, +X_dev points up): (+g, 0, 0) -> (0, +g, 0)
        CameraPoseEvidenceEvaluator.mapGravityForCamera(g, 0f, 0f, 90, isFrontCamera = false, out)
        assertEquals(0f, out[0], 1e-4f)
        assertEquals(g, out[1], 1e-4f)

        // 180 deg upside-down portrait: (0, -g, 0) -> (0, +g, 0)
        CameraPoseEvidenceEvaluator.mapGravityForCamera(0f, -g, 0f, 180, isFrontCamera = false, out)
        assertEquals(0f, out[0], 1e-4f)
        assertEquals(g, out[1], 1e-4f)

        // 270 deg landscape upright (top right, -X_dev points up): (-g, 0, 0) -> (0, +g, 0)
        CameraPoseEvidenceEvaluator.mapGravityForCamera(-g, 0f, 0f, 270, isFrontCamera = false, out)
        assertEquals(0f, out[0], 1e-4f)
        assertEquals(g, out[1], 1e-4f)

        // Front camera leaning back: X is NOT double-negated (mirrored preview), Z IS negated.
        CameraPoseEvidenceEvaluator.mapGravityForCamera(-2.0f, 8.0f, 5.0f, 0, isFrontCamera = true, out)
        assertEquals(-2.0f, out[0], 1e-4f)
        assertEquals(8.0f, out[1], 1e-4f)
        assertEquals(-5.0f, out[2], 1e-4f)

        // Rear camera leaning back keeps Z sign.
        CameraPoseEvidenceEvaluator.mapGravityForCamera(-2.0f, 8.0f, 5.0f, 0, isFrontCamera = false, out)
        assertEquals(5.0f, out[2], 1e-4f)
    }

    // --- Issue 3b (2 validation failures fall back to defaults without stalling forever) ---
    @Test
    fun pocketCalibrationFallsBackToDefaultsAfterTwoValidationFailures() {
        val orient = OrientationEstimator(FusionConfig.DEFAULT)
        val kin = VerticalKinematics(FusionConfig.DEFAULT)
        val wizard = CalibrationWizardController(mode = TrackingMode.POCKET_TROUSER)
        val frame = FusedFrame().apply {
            hasRotationVector = true; isGameRotationVector = true; rotVecAgeMs = 0L
            hasGravity = true; gravityAgeMs = 0L
            hasGyro = true; gyroAgeMs = 0L
            hasLinearAccel = true; linAccelAgeMs = 0L
            hasProximity = true; proximityNear = true; proximityDistanceCm = 0f
            hasLight = true; lightLux = 5f
        }
        val qUp = Quat.fromAxisAngle(1f, 0f, 0f, (PI / 2.0).toFloat())
        var tMs = 1_000L
        var fallbackProg: CalibrationWizardProgress? = null
        var redoCount = 0
        for (i in 0 until 2_000) {
            frame.timestampMs = tMs
            frame.qx = qUp.x; frame.qy = qUp.y; frame.qz = qUp.z; frame.qw = qUp.w
            frame.gx = 0f; frame.gy = 9.80665f; frame.gz = 0f
            orient.step(frame)
            kin.step(frame, orient)
            val prog = wizard.step(frame, orient, kin)
            if (prog.needsRedoStep != null) redoCount += 1
            if (prog.fellBackToDefaults) {
                fallbackProg = prog
                break
            }
            tMs += 20L
        }
        assertNotNull(fallbackProg, "Wizard must fall back to defaults after MAX_VALIDATION_FAILURES")
        assertNotNull(fallbackProg!!.completedProfile, "Fallback must supply default CalibrationProfile")
        assertTrue(redoCount >= 1, "First failure should request redo before falling back on second failure")
    }

    // --- Issue 4 (setProximity helper matches FrameAligner contract) ---
    @Test
    fun rawSensorEventSetProximityFollowsContract() {
        val aligner = FrameAligner(FusionConfig.DEFAULT)
        val ev = RawSensorEvent()
        ev.setProximity(near = true, timestampNanos = 1_000_000_000L)
        assertEquals(0f, ev.v0)
        assertEquals(RawSensorEvent.NEAR_FLAG, ev.v1)
        aligner.onEvent(ev) { }
        ev.set(RawSensorType.ACCEL, 0f, 0f, 9.80665f, 0f, 1_020_000_000L, 3)
        var near = false
        aligner.onEvent(ev) { f -> near = f.proximityNear }
        assertTrue(near)

        ev.setProximity(near = false, timestampNanos = 1_040_000_000L)
        assertEquals(RawSensorEvent.DEFAULT_FAR_CM, ev.v0)
        assertEquals(RawSensorEvent.FAR_FLAG, ev.v1)
        aligner.onEvent(ev) { }
        ev.set(RawSensorType.ACCEL, 0f, 0f, 9.80665f, 0f, 1_060_000_000L, 3)
        aligner.onEvent(ev) { f -> near = f.proximityNear }
        assertFalse(near)
    }

    private fun makeStandingPose(centerX: Float, tsMs: Long): PoseFrame {
        val lms = MutableList(PoseIndex.COUNT) { Landmark(centerX, 0.5f, 0f, 0.95f) }
        lms[PoseIndex.NOSE] = Landmark(centerX, 0.22f, 0f, 0.95f)
        lms[PoseIndex.LEFT_SHOULDER] = Landmark(centerX - 0.04f, 0.30f, 0f, 0.95f)
        lms[PoseIndex.RIGHT_SHOULDER] = Landmark(centerX + 0.04f, 0.30f, 0f, 0.95f)
        lms[PoseIndex.LEFT_HIP] = Landmark(centerX - 0.03f, 0.50f, 0f, 0.95f)
        lms[PoseIndex.RIGHT_HIP] = Landmark(centerX + 0.03f, 0.50f, 0f, 0.95f)
        lms[PoseIndex.LEFT_KNEE] = Landmark(centerX - 0.03f, 0.68f, 0f, 0.95f)
        lms[PoseIndex.RIGHT_KNEE] = Landmark(centerX + 0.03f, 0.68f, 0f, 0.95f)
        lms[PoseIndex.LEFT_ANKLE] = Landmark(centerX - 0.03f, 0.85f, 0f, 0.95f)
        lms[PoseIndex.RIGHT_ANKLE] = Landmark(centerX + 0.03f, 0.85f, 0f, 0.95f)
        return PoseFrame(lms, tsMs)
    }
}
