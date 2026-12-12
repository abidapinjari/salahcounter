package com.namazcounter.domain.fusion

import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.PoseIndex
import com.namazcounter.domain.TrackingMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FusionDetectionUnitTest {

    @Test
    fun frameAlignerInterpolates50HzAndDetectsGap() {
        val aligner = FrameAligner(FusionConfig.DEFAULT)
        val ev = RawSensorEvent()
        val emittedTs = mutableListOf<Long>()
        var gapSeen = false

        // Feed 25 Hz samples for 500 ms -> FrameAligner emits uniform 50 Hz (20 ms) frames
        for (i in 0..12) {
            val tMs = 1_000L + i * 40L
            ev.set(RawSensorType.ACCEL, 0f, 9.80665f, 0f, 0f, tMs * 1_000_000L, 3)
            aligner.onEvent(ev) { f -> emittedTs.add(f.timestampMs) }
        }
        assertTrue(emittedTs.size >= 20, "Expected uniform 50 Hz frames, got ${emittedTs.size}")
        for (i in 1 until emittedTs.size) {
            assertEquals(20L, emittedTs[i] - emittedTs[i - 1])
        }

        // Inject a 1.5 s sensor gap -> must emit gapDetected = true without fabricating 75 fake frames
        val countBeforeGap = emittedTs.size
        ev.set(RawSensorType.ACCEL, 0f, 9.80665f, 0f, 0f, (1_480L + 1_500L) * 1_000_000L, 3)
        aligner.onEvent(ev) { f ->
            if (f.gapDetected) gapSeen = true
            emittedTs.add(f.timestampMs)
        }
        assertTrue(gapSeen, "1.5 s gap must trigger gapDetected")
        assertEquals(countBeforeGap + 1, emittedTs.size, "Must not fabricate frames across gap")
    }

    @Test
    fun orientationEstimatorSeparatesFlexionLateralAndTwistWithoutGimbalLock() {
        val est = OrientationEstimator(FusionConfig.DEFAULT)
        // Upright phone in chest pocket: +90 deg about X maps device +Y to world +Z
        val qQiyam = Quat.fromAxisAngle(1f, 0f, 0f, (PI / 2.0).toFloat())
        // Forward bow by +90 deg about device +X -> qBow = qQiyam * rotX(+90 deg)
        val qBow = mulQuat(qQiyam, Quat.fromAxisAngle(1f, 0f, 0f, (PI / 2.0).toFloat()))
        est.setQiyamAnchor(qQiyam, resetHinge = true)
        assertTrue(est.setHingeFromBowAnchor(qBow))

        val frame = FusedFrame().apply {
            hasRotationVector = true
            isGameRotationVector = true
            rotVecAgeMs = 0L
            hasGravity = true
            gravityAgeMs = 0L
        }

        // 1. Deep Sajda (+130 deg pure forward flexion): lateral and twist must be ~0 deg!
        val qSajda = mulQuat(qQiyam, Quat.fromAxisAngle(1f, 0f, 0f, (130.0 * PI / 180.0).toFloat()))
        frame.timestampMs = 100L
        frame.qx = qSajda.x; frame.qy = qSajda.y; frame.qz = qSajda.z; frame.qw = qSajda.w
        val aSajda = est.step(frame)
        assertTrue(abs(aSajda.flexionDeg - 130f) < 2.5f, "Expected ~130 deg flexion, got ${aSajda.flexionDeg}")
        assertTrue(abs(aSajda.lateralDeg) < 2.0f, "Pure Sajda should have ~0 lateral, got ${aSajda.lateralDeg}")
        assertTrue(abs(aSajda.twistDeg) < 2.0f, "Pure Sajda should have ~0 twist, got ${aSajda.twistDeg}")

        // 2. Pure twist (+50 deg about vertical device +Y): twist ~50 deg, flexion ~0 deg
        val qTwist = mulQuat(qQiyam, Quat.fromAxisAngle(0f, 1f, 0f, (50.0 * PI / 180.0).toFloat()))
        frame.timestampMs = 120L
        frame.qx = qTwist.x; frame.qy = qTwist.y; frame.qz = qTwist.z; frame.qw = qTwist.w
        val aTwist = est.step(frame)
        assertTrue(abs(aTwist.twistDeg - 50f) < 2.5f, "Expected ~50 deg twist, got ${aTwist.twistDeg}")
        assertTrue(abs(aTwist.flexionDeg) < 2.5f, "Pure twist should have ~0 flexion, got ${aTwist.flexionDeg}")
    }

    @Test
    fun verticalKinematicsIntegratesMinimumJerkDisplacementWithZupt() {
        val kin = VerticalKinematics(FusionConfig.DEFAULT)
        val orient = OrientationEstimator(FusionConfig.DEFAULT)
        val frame = FusedFrame().apply {
            hasRotationVector = true; isGameRotationVector = true; rotVecAgeMs = 0L
            qx = 0f; qy = 0f; qz = 0f; qw = 1f
            hasGravity = true; gx = 0f; gy = 0f; gz = 9.80665f; gravityAgeMs = 0L
            hasLinearAccel = true; linAccelAgeMs = 0L
            hasGyro = true; gyroAgeMs = 0L
        }

        // 1.5 s minimum-jerk drop of -0.95 m + small constant accel bias (+0.08 m/s^2)
        val durationSec = 1.5f
        val targetDisp = -0.95f
        var tMs = 1_000L
        // Still pre-window (200 ms)
        repeat(10) {
            frame.timestampMs = tMs
            frame.linDevZ = 0f; frame.linWorldZ = 0f
            orient.step(frame)
            kin.step(frame, orient)
            tMs += 20L
        }
        // Motion window (75 frames = 1.5 s)
        for (i in 0..75) {
            val u = (i * 0.02f / durationSec).coerceIn(0f, 1f)
            val a = targetDisp * (60f * u - 180f * u * u + 120f * u * u * u) / (durationSec * durationSec)
            frame.timestampMs = tMs
            frame.linDevZ = a + 0.08f // deliberate constant bias removed by ZUPT!
            frame.linWorldZ = frame.linDevZ
            orient.step(frame)
            kin.step(frame, orient)
            tMs += 20L
        }
        // Still settle window (600 ms -> closes ZUPT window after 400 ms still)
        repeat(30) {
            frame.timestampMs = tMs
            frame.linDevZ = 0f; frame.linWorldZ = 0f
            orient.step(frame)
            kin.step(frame, orient)
            tMs += 20L
        }

        assertTrue(
            kin.state.heightRelQiyamM in -1.10f..-0.80f,
            "Expected ZUPT height ~ -0.95 m, got ${kin.state.heightRelQiyamM}"
        )
    }

    @Test
    fun calibrationProfileRoundTripsStringEncodingAndValidatesSeparation() {
        val profile = CalibrationProfile(
            mode = TrackingMode.POCKET_CHEST,
            qiyamQuat = Quat.fromAxisAngle(1f, 0f, 0f, 1.57f),
            rukuQuat = Quat.fromAxisAngle(1f, 0f, 0f, 3.0f),
            sajdaQuat = Quat.fromAxisAngle(1f, 0f, 0f, 3.8f),
            qiyamFlexDeg = 0f,
            rukuFlexDeg = 84f,
            sajdaFlexDeg = 128f,
            jalsaFlexDeg = 14f,
            qiyamHeightM = 0f,
            rukuHeightM = -0.22f,
            sajdaHeightM = -0.96f,
            jalsaHeightM = -0.46f,
            roomLux = 210f,
            createdAtMs = 123_456L,
            isUserCalibrated = true,
        )
        assertTrue(profile.validate().isValid)
        val encoded = profile.encodeToString()
        val decoded = CalibrationProfile.decodeFromString(encoded)
        assertNotNull(decoded)
        assertEquals(profile.mode, decoded.mode)
        assertEquals(profile.isUserCalibrated, decoded.isUserCalibrated)
        assertTrue(abs(profile.sajdaFlexDeg - decoded.sajdaFlexDeg) < 0.01f)
        assertTrue(abs(profile.jalsaHeightM - decoded.jalsaHeightM) < 0.01f)
        assertTrue(abs(profile.roomLux - decoded.roomLux) < 0.01f)

        // Invalid profile where Ruku is too close to Qiyam (< 25 deg and < 0.25 m)
        val bad = profile.copy(rukuFlexDeg = 12f, rukuHeightM = -0.05f)
        val badRes = bad.validate()
        assertFalse(badRes.isValid)
        assertEquals(CalibrationStep.BOW_RUKU, badRes.failedStep)
    }

    @Test
    fun cameraPoseV3DeRotates15DegreeProppedPhoneRoll() {
        val cam = CameraPoseEvidenceEvaluator(FusionConfig.DEFAULT)
        // Phone propped with 15 deg clockwise roll: gx = -g sin(15), gy = +g cos(15)
        val rollRad = (15.0 * PI / 180.0).toFloat()
        val g = 9.80665f
        val gx = -g * sin(rollRad)
        val gy = g * cos(rollRad)

        // Build synthetic standing, ruku, and sajda poses rotated into the 15-deg-rolled image
        fun buildRolledPose(
            torsoDegFromTrueDown: Float,
            hipDropNorm: Float,
            kneeFolded: Boolean,
            headBelowHip: Boolean,
            tsMs: Long,
        ): PoseFrame {
            val lms = MutableList(PoseIndex.COUNT) { Landmark(0.5f, 0.5f, 0f, 0.95f) }
            val trueHipY = 0.50f + hipDropNorm * 0.22f
            val torsoLen = 0.22f
            val rad = (torsoDegFromTrueDown * PI / 180.0).toFloat()
            // Shoulder relative to hip in true gravity coordinates (right, down)
            val shTrueX = 0.50f + torsoLen * sin(rad)
            val shTrueY = trueHipY - torsoLen * cos(rad)
            val noseTrueX = shTrueX + 0.06f * sin(rad)
            val noseTrueY = if (headBelowHip) trueHipY + 0.05f else shTrueY - 0.06f * cos(rad)
            val kneeTrueX = if (kneeFolded) 0.50f + 0.14f else 0.50f
            val kneeTrueY = if (kneeFolded) trueHipY + 0.08f else trueHipY + 0.18f
            val ankleTrueX = if (kneeFolded) 0.50f - 0.04f else 0.50f
            val ankleTrueY = if (kneeFolded) trueHipY + 0.12f else trueHipY + 0.36f

            // Rotate around image center (0.5, 0.5) by camera roll so true-down maps onto d_img = (+sin 15, +cos 15)
            fun rot(x: Float, y: Float): Landmark {
                val dx = x - 0.5f
                val dy = y - 0.5f
                val rx = 0.5f + dx * cos(rollRad) + dy * sin(rollRad)
                val ry = 0.5f - dx * sin(rollRad) + dy * cos(rollRad)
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

        // Feed Qiyam frames -> establishes standing baseline despite 15 deg roll
        var t = 100L
        var belief = cam.belief
        repeat(15) {
            belief = cam.evaluate(buildRolledPose(4f, 0f, kneeFolded = false, headBelowHip = false, t), gx, gy, 0f)
            t += 33L
        }
        assertTrue(belief.pQiyam >= 0.70f, "Rolled Qiyam should have pQiyam >= 0.70, got ${belief.pQiyam}")
        assertTrue(cam.lastTorsoInclinationDeg < 12f, "De-rotated Qiyam torso should be < 12 deg, got ${cam.lastTorsoInclinationDeg}")

        // Feed Ruku frames (85 deg bow)
        repeat(20) {
            belief = cam.evaluate(buildRolledPose(85f, 0.10f, kneeFolded = false, headBelowHip = false, t), gx, gy, 0f)
            t += 33L
        }
        assertTrue(belief.pRuku >= 0.70f, "Rolled Ruku should have pRuku >= 0.70, got ${belief.pRuku}")

        // Feed Sajda frames (125 deg + head below hip)
        repeat(20) {
            belief = cam.evaluate(buildRolledPose(125f, 0.90f, kneeFolded = true, headBelowHip = true, t), gx, gy, 0f)
            t += 33L
        }
        assertTrue(belief.pSajda >= 0.70f, "Rolled Sajda should have pSajda >= 0.70, got ${belief.pSajda}")
    }

    @Test
    fun frameAlignerFailsOverWhenPrimaryChannelStallsPermanently() {
        val aligner = FrameAligner(FusionConfig.DEFAULT)
        val ev = RawSensorEvent()
        val postFailoverTs = mutableListOf<Long>()
        var postFailoverGaps = 0

        // Start with GAME_ROTATION_VECTOR + ACCEL both at 50 Hz for 400 ms
        for (i in 0..20) {
            val tNs = (1_000L + i * 20L) * 1_000_000L
            ev.set(RawSensorType.ACCEL, 0f, 9.80665f, 0f, 0f, tNs, 3)
            aligner.onEvent(ev) {}
            ev.set(RawSensorType.GAME_ROTATION_VECTOR, 0f, 0f, 0f, 1f, tNs, 3)
            aligner.onEvent(ev) {}
        }

        // Now GAME_ROTATION_VECTOR stalls permanently; only ACCEL continues at 50 Hz for 3 seconds
        for (i in 21..170) {
            val tMs = 1_000L + i * 20L
            ev.set(RawSensorType.ACCEL, 0f, 9.80665f, 0f, 0f, tMs * 1_000_000L, 3)
            aligner.onEvent(ev) { f ->
                if (f.timestampMs >= 2_600L) {
                    postFailoverTs.add(f.timestampMs)
                    if (f.gapDetected) postFailoverGaps += 1
                }
            }
        }
        assertTrue(postFailoverTs.size >= 80, "Expected 50 Hz failover after primary stall, got ${postFailoverTs.size}")
        assertEquals(0, postFailoverGaps, "Must not keep thrashing gapDetected after primary failover")
    }

    @Test
    fun verticalKinematicsCapsBarometerInfluenceAndIgnoresClosingFrameJitter() {
        val kin = VerticalKinematics(FusionConfig.DEFAULT)
        val orient = OrientationEstimator(FusionConfig.DEFAULT)
        val frame = FusedFrame().apply {
            hasRotationVector = true; isGameRotationVector = true; rotVecAgeMs = 0L
            qx = 0f; qy = 0f; qz = 0f; qw = 1f
            hasGravity = true; gx = 0f; gy = 0f; gz = 9.80665f; gravityAgeMs = 0L
            hasLinearAccel = true; linAccelAgeMs = 0L
            hasGyro = true; gyroAgeMs = 0L
            hasPressure = true; pressureHpa = 1013.25f; pressureAgeMs = 0L
        }

        // Hold completely still for 25 seconds while barometer drifts +0.18 hPa (~ -1.5 m pressure drop)
        var tMs = 1_000L
        repeat(1_250) { idx ->
            frame.timestampMs = tMs
            // Fresh 1 Hz barometer reading drifts gently by 0.000144 hPa/frame (std stays low)
            if (idx % 50 == 0) {
                frame.pressureHpa = 1013.25f + (idx / 50) * 0.0072f
                frame.pressureAgeMs = 0L
            } else {
                frame.pressureAgeMs = (idx % 50) * 20L
            }
            orient.step(frame)
            kin.step(frame, orient)
            tMs += 20L
        }
        // Pure ZUPT height is 0.0 m; with baroBlendMax = 0.10 and baroHeightM ~ -1.5 m, height must stay >= -0.20 m
        assertTrue(
            kin.state.heightRelQiyamM >= -0.22f,
            "Barometer weight must stay <= baroBlendMax (0.10), got height=${kin.state.heightRelQiyamM}"
        )

        // Reset and verify closing-frame timestamp jitter (80 ms gap on closing frame) does not blow up deltaH
        kin.reset()
        frame.hasPressure = false
        val durationSec = 1.2f
        val targetDisp = -0.85f
        tMs = 1_000L
        repeat(10) {
            frame.timestampMs = tMs; frame.linDevZ = 0f; frame.linWorldZ = 0f
            orient.step(frame); kin.step(frame, orient); tMs += 20L
        }
        for (i in 0..60) {
            val u = (i * 0.02f / durationSec).coerceIn(0f, 1f)
            val a = targetDisp * (60f * u - 180f * u * u + 120f * u * u * u) / (durationSec * durationSec)
            frame.timestampMs = tMs; frame.linDevZ = a; frame.linWorldZ = a
            orient.step(frame); kin.step(frame, orient); tMs += 20L
        }
        // 19 still frames at 20 ms, then a 100 ms closing jitter frame
        repeat(19) {
            frame.timestampMs = tMs; frame.linDevZ = 0f; frame.linWorldZ = 0f
            orient.step(frame); kin.step(frame, orient); tMs += 20L
        }
        tMs += 100L
        frame.timestampMs = tMs; frame.linDevZ = 0f; frame.linWorldZ = 0f
        orient.step(frame); kin.step(frame, orient)
        assertTrue(
            kin.state.heightRelQiyamM in -1.05f..-0.65f,
            "Closing-frame jitter must not distort ZUPT displacement (~ -0.85 m), got ${kin.state.heightRelQiyamM}"
        )
    }

    @Test
    fun cameraPoseV3OccludedLandmarkDoesNotPoisonOneEuroFilter() {
        val cam = CameraPoseEvidenceEvaluator(FusionConfig.DEFAULT)
        fun standingPose(tsMs: Long, occludeNose: Boolean = false): PoseFrame {
            val lms = MutableList(PoseIndex.COUNT) { Landmark(0.5f, 0.5f, 0f, 0.95f) }
            lms[PoseIndex.NOSE] = if (occludeNose) Landmark(0.99f, 0.99f, 0f, 0.05f) else Landmark(0.50f, 0.22f, 0f, 0.95f)
            lms[PoseIndex.LEFT_SHOULDER] = Landmark(0.47f, 0.30f, 0f, 0.95f)
            lms[PoseIndex.RIGHT_SHOULDER] = Landmark(0.53f, 0.30f, 0f, 0.95f)
            lms[PoseIndex.LEFT_HIP] = Landmark(0.47f, 0.54f, 0f, 0.95f)
            lms[PoseIndex.RIGHT_HIP] = Landmark(0.53f, 0.54f, 0f, 0.95f)
            lms[PoseIndex.LEFT_KNEE] = Landmark(0.47f, 0.72f, 0f, 0.95f)
            lms[PoseIndex.RIGHT_KNEE] = Landmark(0.53f, 0.72f, 0f, 0.95f)
            lms[PoseIndex.LEFT_ANKLE] = Landmark(0.47f, 0.90f, 0f, 0.95f)
            lms[PoseIndex.RIGHT_ANKLE] = Landmark(0.53f, 0.90f, 0f, 0.95f)
            return PoseFrame(lms, tsMs)
        }
        var t = 100L
        repeat(15) {
            cam.evaluate(standingPose(t, occludeNose = false), 0f, 9.80665f, 0f)
            t += 33L
        }
        // Inject 10 occluded nose frames jumping to bottom-right corner with visibility 0.05
        repeat(10) {
            cam.evaluate(standingPose(t, occludeNose = true), 0f, 9.80665f, 0f)
            t += 33L
        }
        // First visible frame back must stay cleanly in QIYAM without One-Euro lag from (0.99, 0.99)
        val b = cam.evaluate(standingPose(t, occludeNose = false), 0f, 9.80665f, 0f)
        assertTrue(b.pQiyam >= 0.70f, "Occluded landmark must not poison One-Euro filter, pQiyam=${b.pQiyam}")
        assertNotNull(cam.lastHipDown)
    }

    @Test
    fun calibrationProfileRejectsNaNDecodeAndEmptyCameraRoom() {
        val corrupted = "v=1;mode=POCKET_CHEST;user=1;ts=100;qq=NaN,0,0,1;rf=NaN;sf=Infinity;hs=NaN"
        val decoded = CalibrationProfile.decodeFromString(corrupted)
        assertNotNull(decoded)
        assertTrue(decoded.rukuFlexDeg.isFinite())
        assertTrue(decoded.sajdaFlexDeg.isFinite())
        assertTrue(decoded.heightSigmaM.isFinite())
        assertTrue(decoded.qiyamQuat.w.isFinite())

        // Empty camera room (cameraStandingHipY == null) must never advance CAMERA_STAND stillness
        val wizard = CalibrationWizardController(TrackingMode.CAMERA)
        val orient = OrientationEstimator(FusionConfig.DEFAULT)
        val kin = VerticalKinematics(FusionConfig.DEFAULT)
        val frame = FusedFrame().apply {
            hasGravity = true; gx = 0f; gy = 9.80665f; gz = 0f; gravityAgeMs = 0L
        }
        var lastProg = wizard.step(frame, orient, kin, cameraStandingHipY = null)
        for (i in 1..150) {
            frame.timestampMs = i * 20L
            lastProg = wizard.step(frame, orient, kin, cameraStandingHipY = null)
        }
        assertEquals(null, lastProg.completedProfile, "Empty camera room must not complete calibration")
        assertFalse(lastProg.isStill, "Empty camera room must not report stillness")
        assertEquals(0f, lastProg.progress, "Progress must remain 0 when no person is in frame")
    }

    @Test
    fun postureEvidenceChestWithoutLinearAccelDoesNotCrushJalsa() {
        val ev = PostureEvidenceEvaluator(FusionConfig.DEFAULT)
        val anchors = OnlineAnchorAdapter(FusionConfig.DEFAULT).apply {
            loadProfile(CalibrationProfile.defaultFor(TrackingMode.POCKET_CHEST))
        }
        val frame = FusedFrame().apply {
            timestampMs = 1_000L
            hasRotationVector = true; isGameRotationVector = true; rotVecAgeMs = 0L
            hasGravity = true; gravityAgeMs = 0L
            hasLinearAccel = false // degraded device without linear accel
            hasGyro = true; gyroAgeMs = 0L
        }
        val angles = BodyAngles().apply {
            flexionDeg = 12f
            lateralDeg = 0f
            twistDeg = 0f
            quality = OrientationQuality.HIGH
        }
        val kin = VerticalKinematicsState().apply {
            heightRelQiyamM = 0f
        }
        val belief = ev.evaluate(
            mode = TrackingMode.POCKET_CHEST,
            frame = frame,
            angles = angles,
            kinematics = kin,
            anchors = anchors,
            comingFromSajda = true,
        )
        assertTrue(
            belief.pJalsa >= 0.35f,
            "Without linear accel, comingFromSajda must not crush JALSA into QIYAM (pJalsa=${belief.pJalsa}, pQiyam=${belief.pQiyam})"
        )
    }

    private fun mulQuat(a: Quat, b: Quat): Quat = Quat(
        x = a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
        y = a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
        z = a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w,
        w = a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z,
    ).normalized()
}
