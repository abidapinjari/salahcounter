package com.namazcounter.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DetectionV2Test {

    @Test
    fun postureLabelMapsToExistingUiPostureWithoutMutatingPostureEnum() {
        assertEquals(Posture.UNKNOWN, PostureLabel.UNKNOWN.toUiPosture())
        assertEquals(Posture.UNKNOWN, PostureLabel.TRANSITION.toUiPosture())
        assertEquals(Posture.QIYAM, PostureLabel.QIYAM.toUiPosture())
        assertEquals(Posture.QIYAM, PostureLabel.ITIDAL.toUiPosture())
        assertEquals(Posture.RUKU, PostureLabel.RUKU.toUiPosture())
        assertEquals(Posture.SAJDA, PostureLabel.SAJDA.toUiPosture())
        assertEquals(Posture.JALSA, PostureLabel.JALSA.toUiPosture())
        assertEquals(Posture.JALSA, PostureLabel.TASHAHHUD.toUiPosture())

        assertEquals(PostureLabel.QIYAM, PostureLabel.fromUiPosture(Posture.QIYAM))
        assertEquals(PostureLabel.SAJDA, PostureLabel.fromUiPosture(Posture.SAJDA))
    }

    @Test
    fun captureSourceMapsCleanlyWithTrackingModeAndWatchSource() {
        assertEquals(CaptureSource.CAMERA, CaptureSource.fromTrackingMode(TrackingMode.CAMERA))
        assertEquals(CaptureSource.POCKET_CHEST, CaptureSource.fromTrackingMode(TrackingMode.POCKET_CHEST))
        assertEquals(CaptureSource.POCKET_TROUSER, CaptureSource.fromTrackingMode(TrackingMode.POCKET_TROUSER))
        assertEquals(CaptureSource.PRAYER_MAT, CaptureSource.fromTrackingMode(TrackingMode.PRAYER_MAT))

        assertEquals(TrackingMode.POCKET_TROUSER, CaptureSource.POCKET_TROUSER.toTrackingModeOrNull())
        assertNull(CaptureSource.WATCH_WRIST.toTrackingModeOrNull())
        assertTrue(CaptureSource.WATCH_WRIST.isWearable)
        assertTrue(CaptureSource.POCKET_CHEST.isPocket)
        assertEquals(CaptureSource.WATCH_WRIST, CaptureSource.fromStorageKey("watch_wrist"))
        assertEquals(CaptureSource.CAMERA, CaptureSource.fromStorageKey("unknown_key"))
    }

    @Test
    fun calibrationTemplatesExposeConsistentDefaultsPerSourceAndHandStyle() {
        val chest = CalibrationTemplates.defaultFor(CaptureSource.POCKET_CHEST)
        assertEquals(32f, chest.qiyamMaxTiltDeg)
        assertEquals(100f, chest.sajdaMinTiltDeg)

        val trouser = CalibrationTemplates.defaultFor(CaptureSource.POCKET_TROUSER)
        assertEquals(22f, trouser.qiyamMaxTiltDeg)
        assertEquals(42f, trouser.sajdaMinTiltDeg)

        val watchChest = CalibrationTemplates.defaultFor(CaptureSource.WATCH_WRIST, PrayerHandStyle.FOLDED_CHEST)
        val watchSides = CalibrationTemplates.defaultFor(CaptureSource.WATCH_WRIST, PrayerHandStyle.HANDS_AT_SIDES)
        assertTrue(watchSides.qiyamMaxTiltDeg < watchChest.qiyamMaxTiltDeg)
    }

    @Test
    fun canonicalMotionSampleNormalizesWatchWristAndCrownAxes() {
        val snapshot = SensorSnapshot(
            gravity = Vec3(2f, 9.5f, 1f),
            linearAccel = Vec3(0.1f, 0.2f, 0.3f),
            gyroscope = Vec3(0.01f, 0.02f, 0.03f),
            timestampMs = 5_000L,
        )

        val phoneSample = CanonicalMotionSample.fromSensorSnapshot(snapshot, CaptureSource.POCKET_CHEST)
        assertEquals(Vec3(2f, 9.5f, 1f), phoneSample.canonicalGravity())

        val rightWristCrownRight = CanonicalMotionSample.fromSensorSnapshot(
            snapshot = snapshot,
            source = CaptureSource.WATCH_WRIST,
            wristSide = WristSide.RIGHT,
            crownOrientation = CrownOrientation.CROWN_RIGHT,
        )
        assertEquals(Vec3(-2f, 9.5f, 1f), rightWristCrownRight.canonicalGravity())
        assertEquals(Vec3(-0.1f, 0.2f, 0.3f), rightWristCrownRight.canonicalLinearAccel())
        assertEquals(Vec3(0.01f, -0.02f, -0.03f), rightWristCrownRight.canonicalGyroscope())

        val leftWristCrownLeft = CanonicalMotionSample.fromSensorSnapshot(
            snapshot = snapshot,
            source = CaptureSource.WATCH_WRIST,
            wristSide = WristSide.LEFT,
            crownOrientation = CrownOrientation.CROWN_LEFT,
        )
        assertEquals(Vec3(-2f, -9.5f, 1f), leftWristCrownLeft.canonicalGravity())
        assertEquals(Vec3(-0.1f, -0.2f, 0.3f), leftWristCrownLeft.canonicalLinearAccel())
        assertEquals(Vec3(-0.01f, -0.02f, 0.03f), leftWristCrownLeft.canonicalGyroscope())
    }

    @Test
    fun sensorGapDetectorFlagsStallsRejectsOutOfOrderAndResets() {
        val detector = SensorGapDetector(maxGapMs = 1500L)

        val s0 = detector.onSample(1_000L)
        assertFalse(s0.hasGap)
        assertFalse(s0.isOutOfOrder)

        val s1 = detector.onSample(1_250L)
        assertFalse(s1.hasGap)
        assertEquals(250L, s1.gapDurationMs)

        val outOfOrder = detector.onSample(1_100L)
        assertTrue(outOfOrder.isOutOfOrder)
        assertFalse(outOfOrder.hasGap)
        assertEquals(0, detector.totalGapsDetected)

        val gap = detector.onSample(3_500L)
        assertTrue(gap.hasGap)
        assertEquals(2_250L, gap.gapDurationMs)
        assertEquals(1, detector.totalGapsDetected)

        detector.reset()
        assertEquals(0, detector.totalGapsDetected)
        assertFalse(detector.onSample(100L).isOutOfOrder)
    }
}
