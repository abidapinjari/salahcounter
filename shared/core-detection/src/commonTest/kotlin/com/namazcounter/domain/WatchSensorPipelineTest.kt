package com.namazcounter.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class WatchSensorPipelineTest {

    private fun rotateAroundZ(v: Vec3, deg: Float): Vec3 {
        val rad = deg * PI / 180.0
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return Vec3(
            x = v.x * c - v.y * s,
            y = v.x * s + v.y * c,
            z = v.z,
        ).normalized()
    }

    private fun rotateFromTowards(from: Vec3, target: Vec3, deg: Float): Vec3 {
        val u = from.normalized()
        val dot = (u.x * target.x + u.y * target.y + u.z * target.z).coerceIn(-1f, 1f)
        val perp = Vec3(
            x = target.x - dot * u.x,
            y = target.y - dot * u.y,
            z = target.z - dot * u.z,
        ).normalized()
        val rad = deg * PI / 180.0
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return Vec3(
            x = u.x * c + perp.x * s,
            y = u.y * c + perp.y * s,
            z = u.z * c + perp.z * s,
        ).normalized()
    }

    @Test
    fun wristAndCrownNormalizationCoversAllFourOrientationsAndUnitScaling() {
        val canonical = Vec3(0.35f, 0.90f, 0.25f).normalized()

        // Same physical vector observed under all 4 (wrist, crown) configurations and both m/s² (9.81) and g (1.0)
        val leftCrownRight = normalizeWristGravity(
            gx = canonical.x * 9.81f,
            gy = canonical.y * 9.81f,
            gz = canonical.z * 9.81f,
            wrist = WristSide.LEFT,
            crown = CrownOrientation.CROWN_RIGHT,
        )
        val rightCrownRight = normalizeWristGravity(
            gx = -canonical.x,
            gy = canonical.y,
            gz = canonical.z,
            wrist = WristSide.RIGHT,
            crown = CrownOrientation.CROWN_RIGHT,
        )
        val leftCrownLeft = normalizeWristGravity(
            gx = -canonical.x * 9.81f,
            gy = -canonical.y * 9.81f,
            gz = canonical.z * 9.81f,
            wrist = WristSide.LEFT,
            crown = CrownOrientation.CROWN_LEFT,
        )
        val rightCrownLeft = normalizeWristGravity(
            gx = canonical.x,
            gy = -canonical.y,
            gz = canonical.z,
            wrist = WristSide.RIGHT,
            crown = CrownOrientation.CROWN_LEFT,
        )

        for (v in listOf(leftCrownRight, rightCrownRight, leftCrownLeft, rightCrownLeft)) {
            val mag = sqrt(v.x * v.x + v.y * v.y + v.z * v.z)
            assertTrue(abs(mag - 1f) < 0.001f, "Expected unit gravity vector, got magnitude $mag")
            assertTrue(v.angleDegreesTo(canonical) < 0.1f, "Expected canonical match, angle=${v.angleDegreesTo(canonical)}")
        }
    }

    @Test
    fun sensorGapDetectorFlagsOneSecondDeltaAndSustainedSub10HzRate() {
        val detector = SensorGapDetector(
            maxGapMs = 1_000L,
            minRateHz = 10f,
            lowRateDurationMs = 2_000L,
            enforceMinRate = true,
        )

        // 1. Healthy 25 Hz stream (40 ms steps) for 1.5s -> zero gaps
        var t = 1_000L
        var lastSampleTs = t
        repeat(38) {
            val st = detector.onSample(t)
            assertFalse(st.hasGap, "25Hz stream must not trigger gap at t=$t")
            assertFalse(st.isLowSampleRate)
            lastSampleTs = t
            t += 40L
        }
        assertEquals(0, detector.totalGapsDetected)

        // 2. Single sudden delta > 1.0s (1_200 ms) -> immediate gap
        t = lastSampleTs + 1_200L
        val stallStatus = detector.onSample(t)
        assertTrue(stallStatus.hasGap)
        assertEquals(1_200L, stallStatus.gapDurationMs)
        assertEquals(1, detector.totalGapsDetected)

        // 3. Out-of-order timestamp ignored cleanly
        val ooo = detector.onSample(t - 50L)
        assertTrue(ooo.isOutOfOrder)
        assertFalse(ooo.hasGap)

        // 4. Sustained 5 Hz (200 ms steps) for > 2.0s triggers low sample rate gap
        var sawLowRateGap = false
        repeat(18) {
            t += 200L
            val st = detector.onSample(t)
            if (st.isLowSampleRate) {
                sawLowRateGap = true
                assertTrue(st.hasGap)
                assertTrue(st.effectiveHz < 10f)
            }
        }
        assertTrue(sawLowRateGap, "Sustained 5Hz for >2s must flag isLowSampleRate + hasGap")
        assertEquals(2, detector.totalGapsDetected)

        // 5. Recovery to 25 Hz clears low sample rate
        var recovered = false
        repeat(20) {
            t += 40L
            val st = detector.onSample(t)
            if (!st.isLowSampleRate && !st.hasGap && st.effectiveHz >= 20f) {
                recovered = true
            }
        }
        assertTrue(recovered, "Returning to 25Hz must clear low sample rate state")
    }

    @Test
    fun calibratedAngularClassifierEnforces25DegEntryAnd32DegExitHysteresis() {
        val anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)
        val features = WindowedMotionFeatures(capacity = 32, windowDurationMs = 120L)
        val classifier = CalibratedAngularClassifier(
            anchors = anchors,
            entryThresholdDeg = 25f,
            exitThresholdDeg = 32f,
        )

        var t = 1_000L
        fun feedStillVector(vec: Vec3): PostureLabel {
            var label = PostureLabel.UNKNOWN
            repeat(6) {
                val view = features.push(
                    gx = vec.x * 9.81f, gy = vec.y * 9.81f, gz = vec.z * 9.81f,
                    ax = 0f, ay = 0f, az = 0f,
                    wx = 0f, wy = 0f, wz = 0f,
                    timestampMs = t,
                )
                label = classifier.classify(view)
                t += 40L
            }
            return label
        }

        // Rotate along QIYAM -> SAJDA axis (~128 deg apart) so 36 deg stays strictly outside all entry cones
        // 1. 20 deg from QIYAM (<= 25 deg entry threshold) -> enters QIYAM
        val q20 = rotateFromTowards(anchors.qiyam, anchors.sajda, 20f)
        assertEquals(PostureLabel.QIYAM, feedStillVector(q20))

        // 2. 29 deg from QIYAM (inside 25..32 deg hysteresis band) -> stays locked in QIYAM
        val q29 = rotateFromTowards(anchors.qiyam, anchors.sajda, 29f)
        assertEquals(PostureLabel.QIYAM, feedStillVector(q29))

        // 3. 36 deg from QIYAM (> 32 deg exit threshold, ~92 deg from SAJDA) -> exits to TRANSITION
        val q36 = rotateFromTowards(anchors.qiyam, anchors.sajda, 36f)
        assertEquals(PostureLabel.TRANSITION, feedStillVector(q36))

        // 4. Move back to 28 deg from QIYAM (> 25 deg entry threshold) -> must NOT re-enter QIYAM yet
        val q28 = rotateFromTowards(anchors.qiyam, anchors.sajda, 28f)
        assertEquals(PostureLabel.TRANSITION, feedStillVector(q28))

        // 5. Move within 22 deg of QIYAM (<= 25 deg) -> cleanly re-enters QIYAM
        val q22 = rotateFromTowards(anchors.qiyam, anchors.sajda, 22f)
        assertEquals(PostureLabel.QIYAM, feedStillVector(q22))
    }

    @Test
    fun calibrationSessionTrims2sEntryRejectsHighVarianceAndEnforces20DegGate() {
        val anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)

        // 1. Verify 2s entry trim ignores early wild jitter and accepts clean post-trim hold (6.5s)
        val session = CalibrationSession(
            wrist = WristSide.LEFT,
            crown = CrownOrientation.CROWN_RIGHT,
            handStyle = PrayerHandStyle.FOLDED_CHEST,
        )

        fun capturePosture(posture: Posture, targetVec: Vec3, startMs: Long, injectEntryNoise: Boolean = false): Long {
            session.startPosture(posture, startMs)
            var t = startMs
            while (t <= startMs + 6_500L) {
                val elapsed = t - startMs
                if (injectEntryNoise && elapsed < 1_900L) {
                    // Wild movement during the first 2 seconds must be trimmed out
                    val status = session.addSample(
                        gx = -9.8f, gy = 0f, gz = 0f,
                        ax = 4.5f, ay = 3.0f, az = 2.0f,
                        wx = 3.5f, wy = 2.0f, wz = 1.0f,
                        nowMs = t,
                    )
                    assertTrue(status.inEntryTrim)
                    assertEquals(0, status.acceptedSamples)
                } else {
                    session.addSample(
                        gx = targetVec.x * 9.81f,
                        gy = targetVec.y * 9.81f,
                        gz = targetVec.z * 9.81f,
                        nowMs = t,
                    )
                }
                t += 50L
            }
            val res = session.finishPosture(t)
            assertIs<PostureCalibrationResult.Accepted>(res)
            assertTrue(res.anchor.angleDegreesTo(targetVec) < 1f)
            return t + 500L
        }

        var now = 1_000L
        now = capturePosture(Posture.QIYAM, anchors.qiyam, now, injectEntryNoise = true)
        now = capturePosture(Posture.RUKU, anchors.ruku, now)
        now = capturePosture(Posture.SAJDA, anchors.sajda, now)
        now = capturePosture(Posture.JALSA, anchors.jalsa, now)

        val ready = assertIs<CalibrationSessionResult.Ready>(session.finalize())
        assertTrue(ready.minPairSeparationDeg >= 20f)

        // 2. Verify high stillness variance during post-trim window is rejected
        val noisySession = CalibrationSession()
        noisySession.startPosture(Posture.QIYAM, 0L)
        var nt = 0L
        var toggle = false
        while (nt <= 6_500L) {
            val v = if (toggle) anchors.qiyam else rotateAroundZ(anchors.qiyam, 65f)
            toggle = !toggle
            noisySession.addSample(
                gx = v.x * 9.81f, gy = v.y * 9.81f, gz = v.z * 9.81f,
                nowMs = nt,
            )
            nt += 50L
        }
        val rejectedNoisy = assertIs<PostureCalibrationResult.Rejected>(noisySession.finishPosture(nt))
        assertTrue(rejectedNoisy.reason.contains("variance", ignoreCase = true))

        // 3. Verify < 20 deg pairwise separation gate rejects colliding postures
        val closeSession = CalibrationSession()
        val closeRuku = rotateFromTowards(anchors.qiyam, anchors.ruku, 12f)
        fun feedClean(p: Posture, vec: Vec3, start: Long) {
            closeSession.startPosture(p, start)
            var t = start
            while (t <= start + 6_500L) {
                closeSession.addSample(gx = vec.x, gy = vec.y, gz = vec.z, nowMs = t)
                t += 50L
            }
            assertIs<PostureCalibrationResult.Accepted>(closeSession.finishPosture(t))
        }
        feedClean(Posture.QIYAM, anchors.qiyam, 0L)
        feedClean(Posture.RUKU, closeRuku, 10_000L)
        feedClean(Posture.SAJDA, anchors.sajda, 20_000L)
        feedClean(Posture.JALSA, anchors.jalsa, 30_000L)

        val rejectedGate = assertIs<CalibrationSessionResult.Rejected>(closeSession.finalize())
        assertTrue(rejectedGate.minPairSeparationDeg < 20f)
        assertNotNull(rejectedGate.collidingPair)
        assertEquals(Posture.QIYAM to Posture.RUKU, rejectedGate.collidingPair)
    }

    @Test
    fun upwardLinearAccelAlongPositiveGravityProducesPositiveVerticalAccelMean() {
        val features = WindowedMotionFeatures(capacity = 16, windowDurationMs = 200L)
        // Android TYPE_GRAVITY points UP (+9.81 m/s² on Y); rising upward yields +Y TYPE_LINEAR_ACCELERATION
        val view = features.push(
            gx = 0f, gy = 9.81f, gz = 0f,
            ax = 0f, ay = 1.5f, az = 0f,
            wx = 0f, wy = 0f, wz = 0f,
            timestampMs = 100L,
        )
        assertTrue(view.verticalAccelMean > 1.0f, "Expected positive verticalAccelMean for upward rise, got ${view.verticalAccelMean}")

        features.reset()
        val downView = features.push(
            gx = 0f, gy = 9.81f, gz = 0f,
            ax = 0f, ay = -1.5f, az = 0f,
            wx = 0f, wy = 0f, wz = 0f,
            timestampMs = 200L,
        )
        assertTrue(downView.verticalAccelMean < -1.0f, "Expected negative verticalAccelMean for downward motion, got ${downView.verticalAccelMean}")
    }

    @Test
    fun closeCalibratedAnchors22DegApartDoNotTrapHysteresisClassifier() {
        val base = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)
        val closeRuku = rotateFromTowards(base.qiyam, base.ruku, 22f)
        val anchors = base.copy(ruku = closeRuku)
        assertTrue(anchors.minPairwiseSeparationDeg() >= 20f)

        val features = WindowedMotionFeatures(capacity = 16, windowDurationMs = 120L)
        val classifier = CalibratedAngularClassifier(anchors = anchors, entryThresholdDeg = 25f, exitThresholdDeg = 32f)

        var t = 1_000L
        fun feed(vec: Vec3): PostureLabel {
            var label = PostureLabel.UNKNOWN
            repeat(5) {
                val view = features.push(
                    gx = vec.x * 9.81f, gy = vec.y * 9.81f, gz = vec.z * 9.81f,
                    ax = 0f, ay = 0f, az = 0f,
                    wx = 0f, wy = 0f, wz = 0f,
                    timestampMs = t,
                )
                label = classifier.classify(view)
                t += 40L
            }
            return label
        }

        assertEquals(PostureLabel.QIYAM, feed(anchors.qiyam))
        // Moving directly onto closeRuku (22 deg from Qiyam <= 32 deg exit threshold) must switch cleanly to RUKU
        assertEquals(PostureLabel.RUKU, feed(closeRuku))
    }

    @Test
    fun calibrationSessionRejectsNaNZeroGravityAndShortPostTrimSpan() {
        val anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)

        // 1. NaN and zero-gravity samples rejected
        val nanSession = CalibrationSession()
        nanSession.startPosture(Posture.QIYAM, 0L)
        var t = 0L
        while (t <= 6_500L) {
            if (t >= 2_000L) {
                nanSession.addSample(gx = Float.NaN, gy = 9.81f, gz = 0f, nowMs = t)
                nanSession.addSample(gx = 0f, gy = 0.02f, gz = 0f, nowMs = t + 10L)
            } else {
                nanSession.addSample(gx = anchors.qiyam.x * 9.81f, gy = anchors.qiyam.y * 9.81f, gz = anchors.qiyam.z * 9.81f, nowMs = t)
            }
            t += 50L
        }
        assertIs<PostureCalibrationResult.Rejected>(nanSession.finishPosture(t))

        // 2. Burst of 20 samples inside only 500ms (< 2000ms valid post-trim span) rejected even if elapsed >= 6s
        val shortSpanSession = CalibrationSession()
        shortSpanSession.startPosture(Posture.QIYAM, 0L)
        var st = 2_100L
        repeat(20) {
            shortSpanSession.addSample(
                gx = anchors.qiyam.x * 9.81f,
                gy = anchors.qiyam.y * 9.81f,
                gz = anchors.qiyam.z * 9.81f,
                nowMs = st,
            )
            st += 25L // 475ms total span
        }
        val rejectedSpan = assertIs<PostureCalibrationResult.Rejected>(shortSpanSession.finishPosture(6_500L))
        assertTrue(rejectedSpan.reason.contains("span", ignoreCase = true))
    }

    @Test
    fun sensorGapDetectorHandlesZeroAndNegativeTimestampsExplicitly() {
        val detector = SensorGapDetector(maxGapMs = 1_000L, enforceMinRate = false)
        assertFalse(detector.onSample(0L).hasGap)
        assertFalse(detector.onSample(40L).hasGap)
        assertTrue(detector.onSample(1_200L).hasGap)

        detector.reset()
        assertFalse(detector.onSample(-500L).hasGap)
        assertFalse(detector.onSample(-460L).hasGap)
        assertTrue(detector.onSample(700L).hasGap)
    }
}
