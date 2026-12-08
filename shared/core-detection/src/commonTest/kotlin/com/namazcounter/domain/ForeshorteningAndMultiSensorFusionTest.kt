package com.namazcounter.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ForeshorteningAndMultiSensorFusionTest {

    private fun lm(x: Float, y: Float, z: Float = 0f, vis: Float = 0.92f) = Landmark(x, y, z, vis)

    private fun buildFrame(
        leftShoulder: Landmark? = null,
        rightShoulder: Landmark? = null,
        leftHip: Landmark? = null,
        rightHip: Landmark? = null,
        leftKnee: Landmark? = null,
        rightKnee: Landmark? = null,
        leftAnkle: Landmark? = null,
        rightAnkle: Landmark? = null,
        leftElbow: Landmark? = null,
        rightElbow: Landmark? = null,
        leftWrist: Landmark? = null,
        rightWrist: Landmark? = null,
        timestampMs: Long = 0L,
    ): PoseFrame {
        val list = MutableList(PoseIndex.COUNT) { Landmark(0f, 0f, 0f, 0f) }
        leftShoulder?.let { list[PoseIndex.LEFT_SHOULDER] = it }
        rightShoulder?.let { list[PoseIndex.RIGHT_SHOULDER] = it }
        leftHip?.let { list[PoseIndex.LEFT_HIP] = it }
        rightHip?.let { list[PoseIndex.RIGHT_HIP] = it }
        leftKnee?.let { list[PoseIndex.LEFT_KNEE] = it }
        rightKnee?.let { list[PoseIndex.RIGHT_KNEE] = it }
        leftAnkle?.let { list[PoseIndex.LEFT_ANKLE] = it }
        rightAnkle?.let { list[PoseIndex.RIGHT_ANKLE] = it }
        leftElbow?.let { list[PoseIndex.LEFT_ELBOW] = it }
        rightElbow?.let { list[PoseIndex.RIGHT_ELBOW] = it }
        leftWrist?.let { list[PoseIndex.LEFT_WRIST] = it }
        rightWrist?.let { list[PoseIndex.RIGHT_WRIST] = it }
        return PoseFrame(list, timestampMs)
    }

    private fun standingFrontFrame(
        shoulderY: Float = 0.24f,
        hipY: Float = 0.52f,
        kneeY: Float = 0.74f,
        ankleY: Float? = 0.92f,
    ): PoseFrame = buildFrame(
        leftShoulder = lm(0.41f, shoulderY, 0f),
        rightShoulder = lm(0.59f, shoulderY, 0f),
        leftHip = lm(0.44f, hipY, 0f),
        rightHip = lm(0.56f, hipY, 0f),
        leftKnee = lm(0.44f, kneeY, 0f),
        rightKnee = lm(0.56f, kneeY, 0f),
        leftAnkle = ankleY?.let { lm(0.44f, it, 0f) },
        rightAnkle = ankleY?.let { lm(0.56f, it, 0f) },
        leftElbow = lm(0.38f, 0.39f, -0.05f),
        rightElbow = lm(0.62f, 0.39f, -0.05f),
        leftWrist = lm(0.46f, 0.42f, -0.08f),
        rightWrist = lm(0.54f, 0.42f, -0.08f),
    )

    @Test
    fun frontFacingForeshortenedRukuWithCollapsed2dTorsoIsClassifiedAsRuku() {
        val classifier = PostureClassifier()
        // Calibrate standing torso reference (~0.28)
        repeat(4) {
            assertEquals(Posture.QIYAM, classifier.classify(standingFrontFrame()))
        }
        // Front-on Ruku: shoulders drop almost level with hips (2D torso ~0.03f!) and lean forward in z,
        // while hands rest on knees. Old code returned UNKNOWN because torso < 0.06f & shoulderWidth > 2.4 * torso.
        val frontRuku = buildFrame(
            leftShoulder = lm(0.39f, 0.50f, -0.24f),
            rightShoulder = lm(0.61f, 0.50f, -0.24f),
            leftHip = lm(0.43f, 0.53f, 0.06f),
            rightHip = lm(0.57f, 0.53f, 0.06f),
            leftKnee = lm(0.44f, 0.72f, -0.02f),
            rightKnee = lm(0.56f, 0.72f, -0.02f),
            leftAnkle = lm(0.44f, 0.91f, 0.02f),
            rightAnkle = lm(0.56f, 0.91f, 0.02f),
            leftElbow = lm(0.38f, 0.62f, -0.14f),
            rightElbow = lm(0.62f, 0.62f, -0.14f),
            leftWrist = lm(0.44f, 0.71f, -0.08f),
            rightWrist = lm(0.56f, 0.71f, -0.08f),
        )
        assertEquals(Posture.RUKU, classifier.classify(frontRuku))
        assertTrue(classifier.lastRigQuality >= 0.65f)
    }

    @Test
    fun frontFacingForeshortenedSajdaAndCroppedAnklesClassifyCleanly() {
        val classifier = PostureClassifier()
        // Calibrate standing even when ankles are cropped near bottom edge
        repeat(4) {
            assertEquals(Posture.QIYAM, classifier.classify(standingFrontFrame(ankleY = null)))
        }
        // Front-facing Sajda: shoulders dive below hips near the mat, compact 2D torso ~0.04f, ankles cropped
        val frontSajda = buildFrame(
            leftShoulder = lm(0.40f, 0.80f, -0.26f),
            rightShoulder = lm(0.60f, 0.80f, -0.26f),
            leftHip = lm(0.43f, 0.76f, 0.08f),
            rightHip = lm(0.57f, 0.76f, 0.08f),
            leftKnee = lm(0.44f, 0.86f, -0.05f),
            rightKnee = lm(0.56f, 0.86f, -0.05f),
            leftElbow = lm(0.36f, 0.84f, -0.20f),
            rightElbow = lm(0.64f, 0.84f, -0.20f),
            leftWrist = lm(0.38f, 0.87f, -0.24f),
            rightWrist = lm(0.62f, 0.87f, -0.24f),
        )
        assertEquals(Posture.SAJDA, classifier.classify(frontSajda))
    }

    @Test
    fun faceOnlyBustStillRejectedByClassifierAndWorshipperTracker() {
        val classifier = PostureClassifier()
        val tracker = WorshipperTracker()
        val bustOnly = buildFrame(
            leftShoulder = lm(0.40f, 0.60f),
            rightShoulder = lm(0.60f, 0.60f),
            leftElbow = lm(0.36f, 0.78f),
            rightElbow = lm(0.64f, 0.78f),
        )
        assertEquals(Posture.UNKNOWN, classifier.classify(bustOnly))
        val track = tracker.update(listOf(bustOnly), nowMs = 1_000L)
        assertTrue(track.people.isEmpty(), "Face/bust-only frame without hips/legs must be rejected")
    }

    @Test
    fun worshipperTrackerRetainsLockDuringForeshortenedFrontRuku() {
        val tracker = WorshipperTracker()
        val standing = standingFrontFrame()
        tracker.update(listOf(standing), nowMs = 1_000L)
        val locked = tracker.update(listOf(standing), nowMs = 2_600L)
        assertNotNull(locked.lockedTrackId, "Solo worshipper should auto-lock after 1.5s")

        val frontRuku = buildFrame(
            leftShoulder = lm(0.39f, 0.50f, -0.24f),
            rightShoulder = lm(0.61f, 0.50f, -0.24f),
            leftHip = lm(0.43f, 0.53f, 0.06f),
            rightHip = lm(0.57f, 0.53f, 0.06f),
            leftKnee = lm(0.44f, 0.72f, -0.02f),
            rightKnee = lm(0.56f, 0.72f, -0.02f),
            leftElbow = lm(0.38f, 0.62f, -0.14f),
            rightElbow = lm(0.62f, 0.62f, -0.14f),
            leftWrist = lm(0.44f, 0.71f, -0.08f),
            rightWrist = lm(0.56f, 0.71f, -0.08f),
        )
        val t1 = tracker.update(listOf(frontRuku), nowMs = 2_700L)
        assertNotNull(t1.lockedFrame, "Tracker must keep lock during foreshortened front-on Ruku")
        assertFalse(t1.isTargetTemporarilyLost)
    }

    @Test
    fun cameraContextGuardAllowsNormalSetupDistanceWhileBlockingCloseUpCheck() {
        val guard = CameraContextGuard()
        // Normal ~1.2m setup: torso = 0.48f, ankles cropped near bottom edge
        val normalSetup = standingFrontFrame(shoulderY = 0.16f, hipY = 0.64f, kneeY = 0.86f, ankleY = null)
        val s1 = guard.onPoseFrame(normalSetup, nowMs = 1_000L)
        assertFalse(s1.isBlockingCounting, "Normal 1.2m prayer framing with cropped ankles must NOT block counting")

        // Close-up screen check: torso = 0.59f, ankles cropped
        val closeUp = standingFrontFrame(shoulderY = 0.12f, hipY = 0.71f, kneeY = 0.90f, ankleY = null)
        val s2 = guard.onPoseFrame(closeUp, nowMs = 1_600L)
        assertTrue(s2.isBlockingCounting, "Close-up screen check must still pause counting")
    }

    @Test
    fun prayerMatWorksWithLightOnlyShadowDipAndHoldsLongTashahhud() {
        val classifier = SensorFusionPostureClassifier(TrackingMode.PRAYER_MAT)
        val lightOnlyCaps = SensorCapabilities(
            hasGravity = true,
            hasLinearAcceleration = true,
            hasGyroscope = true,
            hasProximity = false,
            hasLight = true,
        )
        fun matSample(
            t: Long,
            lux: Float,
            lin: Vec3 = Vec3(),
            gyro: Vec3 = Vec3(),
        ) = SensorSnapshot(
            gravity = Vec3(0f, 0f, 9.81f),
            linearAccel = lin,
            gyroscope = gyro,
            proximityNear = null,
            lightLux = lux,
            capabilities = lightOnlyCaps,
            timestampMs = t,
            health = SensorHealthReport.fromCapabilities(lightOnlyCaps),
        )

        var t = 0L
        // Calibrate flat on mat for 1.5s at 300 lux
        repeat(16) {
            classifier.process(matSample(t, lux = 300f))
            t += 100L
        }
        assertTrue(classifier.status.isCalibrated)

        // Sajda 1 via gradual light shadow dip (< 38% of 300 lux = 85 lux, held 1.2s)
        var lastPosture = Posture.UNKNOWN
        repeat(12) {
            lastPosture = classifier.process(matSample(t, lux = 85f))
            t += 100L
        }
        assertEquals(Posture.SAJDA, lastPosture, "Light-only shadow dip must detect Sajda on Prayer Mat")

        // Rise to Jalsa (300 lux)
        repeat(10) {
            lastPosture = classifier.process(matSample(t, lux = 300f))
            t += 100L
        }
        assertEquals(Posture.JALSA, lastPosture)

        // Sajda 2 (held 1.2s)
        repeat(12) {
            lastPosture = classifier.process(matSample(t, lux = 80f))
            t += 100L
        }
        assertEquals(Posture.SAJDA, lastPosture)

        // Rise to Tashahhud and stay sitting still in bright room for 28 seconds!
        repeat(280) {
            lastPosture = classifier.process(matSample(t, lux = 290f))
            t += 100L
        }
        assertEquals(Posture.JALSA, lastPosture, "28-second bright-room Tashahhud must remain locked in JALSA")

        // Now stand up (mat floor tremor detected) -> releases cleanly back to QIYAM
        lastPosture = classifier.process(matSample(t, lux = 300f, lin = Vec3(0.05f, 0.22f, 0.12f)))
        assertEquals(Posture.QIYAM, lastPosture, "Genuine standing mat tremor should release Tashahhud lock to QIYAM")
    }

    @Test
    fun shirtPocketBriskJalsaSitUpAndSlow15sJalsaCompleteRakatWithoutBarometer() {
        val classifier = SensorFusionPostureClassifier(TrackingMode.POCKET_CHEST)
        val noBaroCaps = SensorCapabilities(
            hasGravity = true,
            hasLinearAcceleration = true,
            hasGyroscope = true,
            hasRotationVector = true,
            hasProximity = true,
            hasLight = true,
            hasBarometer = false,
        )
        fun pocketSample(
            t: Long,
            gravity: Vec3,
            lin: Vec3 = Vec3(),
        ) = SensorSnapshot(
            gravity = gravity,
            linearAccel = lin,
            gyroscope = Vec3(),
            proximityNear = true,
            lightLux = 2f,
            pressureHpa = null,
            capabilities = noBaroCaps,
            timestampMs = t,
            health = SensorHealthReport.fromCapabilities(noBaroCaps),
        )

        val upright = Vec3(0f, 9.81f, 0f)
        val ruku = Vec3(0f, 1.8f, 9.64f) // ~79 deg forward
        val sajda = Vec3(0f, -1.8f, 9.64f) // ~100.6 deg face-down

        var t = 0L
        // Calibrate upright in shirt pocket (2.2s calibration window)
        repeat(24) {
            classifier.process(pocketSample(t, upright))
            t += 100L
        }
        assertTrue(classifier.status.isCalibrated)
        assertTrue(classifier.status.signalQuality >= 0.70f, "Multi-sensor signalQuality should degrade gracefully without barometer")

        // Ruku
        repeat(10) { classifier.process(pocketSample(t, ruku)); t += 100L }
        // Itidal
        repeat(10) { classifier.process(pocketSample(t, upright)); t += 100L }
        // Sajda 1 (allow gravity EMA to settle + >= 700ms confirm)
        var post = Posture.UNKNOWN
        repeat(14) {
            post = classifier.process(pocketSample(t, sajda))
            t += 100L
        }
        assertEquals(Posture.SAJDA, post)

        // Brisk sit-up into Jalsa with short 100ms upward bump (must NOT reset to QIYAM!)
        repeat(4) { idx ->
            val lin = if (idx == 0) Vec3(0f, 0.9f, 0f) else Vec3()
            post = classifier.process(pocketSample(t, upright, lin = lin))
            t += 100L
        }
        assertEquals(Posture.JALSA, post, "Brisk Sajda-1->Jalsa sit-up must remain JALSA")

        // Calm slow Jalsa for 15 full seconds (old 12s timeout would have aborted cycle to QIYAM!)
        repeat(150) {
            post = classifier.process(pocketSample(t, upright))
            t += 100L
        }
        assertEquals(Posture.JALSA, post, "15-second calm Jalsa between Sajda 1 and Sajda 2 must stay JALSA")

        // Sajda 2 -> completes cycle cleanly
        repeat(14) {
            post = classifier.process(pocketSample(t, sajda))
            t += 100L
        }
        assertEquals(Posture.SAJDA, post)
    }

    @Test
    fun watchClassifierGuardsViolentDownwardArmDropFromFalseSajda() {
        val anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)
        val classifier = CalibratedAngularClassifier(anchors = anchors)
        val dropView = MotionFeatureView().apply {
            meanGravityX = anchors.sajda.x
            meanGravityY = anchors.sajda.y
            meanGravityZ = anchors.sajda.z
            gravityVariance = 0.06f
            accelRms = 1.1f
            gyroRms = 0.25f
            verticalAccelMean = -2.4f
            sampleCount = 12
            windowSpanMs = 500L
            isStill = false
        }
        val label = classifier.classify(dropView)
        assertNotEquals(PostureLabel.SAJDA, label, "Violent downward arm drop must not trigger false SAJDA")
    }

    @Test
    fun movementGraphBlocksDirectSajdaToRukuAndModulatesConfidence() {
        val graph = PostureMovementGraph()
        assertFalse(graph.shouldAcceptStabilizedTransition(Posture.SAJDA, Posture.RUKU))
        assertTrue(graph.shouldAcceptStabilizedTransition(Posture.QIYAM, Posture.RUKU))
        assertTrue(graph.shouldAcceptStabilizedTransition(Posture.SAJDA, Posture.JALSA))

        val canonicalConf = graph.validateTransitionConfidence(Posture.QIYAM, Posture.RUKU, 0.85f)
        val nonCanonicalConf = graph.validateTransitionConfidence(Posture.SAJDA, Posture.RUKU, 0.85f)
        assertTrue(canonicalConf > nonCanonicalConf)
    }
}
