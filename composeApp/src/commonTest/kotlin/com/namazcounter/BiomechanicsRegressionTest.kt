package com.namazcounter

import com.namazcounter.domain.MatchStatus
import com.namazcounter.domain.PocketEnclosureDetector
import com.namazcounter.domain.Posture
import com.namazcounter.domain.PrayerSession
import com.namazcounter.domain.Prayers
import com.namazcounter.domain.SensorCapabilities
import com.namazcounter.domain.SensorFusionPostureClassifier
import com.namazcounter.domain.SensorSnapshot
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BiomechanicsRegressionTest {
    private val allCaps = SensorCapabilities(
        hasGravity = true,
        hasLinearAcceleration = true,
        hasGyroscope = true,
        hasRotationVector = true,
        hasProximity = true,
        hasLight = true,
        hasBarometer = true,
    )

    private fun gravityAtTilt(tiltDeg: Float): Vec3 {
        val rad = tiltDeg * PI / 180.0
        val y = (9.81 * cos(rad)).toFloat()
        val z = (9.81 * sin(rad)).toFloat()
        return Vec3(0f, y, z)
    }

    private fun feedWindow(
        classifier: SensorFusionPostureClassifier,
        session: PrayerSession,
        startMs: Long,
        durationMs: Long,
        stepMs: Long = 100L,
        snapshotAt: (Long) -> SensorSnapshot,
    ): Long {
        var t = startMs
        val end = startMs + durationMs
        while (t < end) {
            val raw = classifier.process(snapshotAt(t))
            val st = classifier.status
            session.onSensorPosture(raw, t, isSensorReady = st.isCalibrated && !st.isModeBlocked)
            t += stepMs
        }
        return t
    }

    @Test
    fun shirtPocketRealTashahhudHoldStaysLockedInJalsaAndNeverAutoFlipsToQiyam() {
        val classifier = SensorFusionPostureClassifier(TrackingMode.POCKET_CHEST)
        val session = PrayerSession(Prayers.all.first { it.name == "Dhuhr" })
        var t = 1_000L

        // Calibrate + arm Qiyam
        t = feedWindow(classifier, session, t, 2_200L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), proximityNear = true, lightLux = 2f, capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 900L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
        }

        // Complete 1 rakat (Ruku -> Qiyam -> Sajda 1 -> Jalsa -> Sajda 2)
        t = feedWindow(classifier, session, t, 1_300L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(75f), capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_200L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_500L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(115f), capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_400L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_500L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(115f), capabilities = allCaps, timestampMs = ts)
        }

        // Sit still upright in Tashahhud for 5 full seconds (no barometer, zero stand-up acceleration)
        t = feedWindow(classifier, session, t, 5_000L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
        }

        assertEquals(1, session.state.value.counter.completed)
        assertEquals(Posture.JALSA, session.state.value.posture, "5s still Tashahhud must remain JALSA")
        assertTrue(session.state.value.counter.inTashahhudLock, "Tashahhud lock must engage after 2.5s")
        assertFalse(session.state.value.counter.qiyamSeenInCurrent, "Must NOT falsely arm QIYAM while seated in Tashahhud")
    }

    @Test
    fun trouserPocketRealTashahhudHoldLocksJalsaAndReleasesOnStanding() {
        val classifier = SensorFusionPostureClassifier(TrackingMode.POCKET_TROUSER)
        val session = PrayerSession(Prayers.all.first { it.name == "Dhuhr" })
        var t = 1_000L

        t = feedWindow(classifier, session, t, 2_200L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 900L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
        }
        // Sajda 1 -> Jalsa -> Sajda 2
        t = feedWindow(classifier, session, t, 1_600L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(58f), capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_400L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(90f), capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_600L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(58f), capabilities = allCaps, timestampMs = ts)
        }

        // Hold horizontal thigh (90 deg) in Tashahhud for 4.5s
        t = feedWindow(classifier, session, t, 4_500L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(90f), capabilities = allCaps, timestampMs = ts)
        }
        assertEquals(1, session.state.value.counter.completed)
        assertEquals(Posture.JALSA, session.state.value.posture)
        assertTrue(session.state.value.counter.inTashahhudLock)
        assertFalse(session.state.value.counter.qiyamSeenInCurrent)

        // Stand back up (thigh vertical 0 deg) -> releases Tashahhud lock and arms Qiyam cleanly
        t = feedWindow(classifier, session, t, 1_200L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
        }
        assertEquals(Posture.QIYAM, session.state.value.posture)
        assertFalse(session.state.value.counter.inTashahhudLock)
        assertTrue(session.state.value.counter.qiyamSeenInCurrent)
    }

    @Test
    fun prayerMatTashahhudHoldLocksJalsaAndHandWavesCountZero() {
        val classifier = SensorFusionPostureClassifier(TrackingMode.PRAYER_MAT)
        val session = PrayerSession(Prayers.all.first { it.name == "Fajr" })
        val flatG = Vec3(0f, 0.1f, 9.81f)
        var t = 1_000L

        // Flat on mat -> arm Qiyam
        t = feedWindow(classifier, session, t, 1_200L) { ts ->
            SensorSnapshot(gravity = flatG, proximityNear = false, lightLux = 180f, capabilities = allCaps, timestampMs = ts)
        }
        assertEquals(Posture.QIYAM, session.state.value.posture)

        // Three quick hand waves over the phone (300ms each) -> must count 0 sajdas & 0 rakats!
        repeat(3) {
            t = feedWindow(classifier, session, t, 300L) { ts ->
                SensorSnapshot(gravity = flatG, proximityNear = true, lightLux = 10f, capabilities = allCaps, timestampMs = ts)
            }
            t = feedWindow(classifier, session, t, 900L) { ts ->
                SensorSnapshot(gravity = flatG, proximityNear = false, lightLux = 180f, capabilities = allCaps, timestampMs = ts)
            }
        }
        assertEquals(0, session.state.value.counter.sajdasInCurrent)
        assertEquals(0, session.state.value.counter.completed)

        // Now complete 1 real rakat on Prayer Mat
        t = feedWindow(classifier, session, t, 1_500L) { ts ->
            SensorSnapshot(gravity = flatG, proximityNear = true, lightLux = 5f, capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_200L) { ts ->
            SensorSnapshot(gravity = flatG, proximityNear = false, lightLux = 180f, capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_500L) { ts ->
            SensorSnapshot(gravity = flatG, proximityNear = true, lightLux = 5f, capabilities = allCaps, timestampMs = ts)
        }
        // Sit in Tashahhud for 4.5s -> MUST stay JALSA & engage inTashahhudLock (not auto-flip at 1.1s!)
        t = feedWindow(classifier, session, t, 4_500L) { ts ->
            SensorSnapshot(gravity = flatG, proximityNear = false, lightLux = 180f, capabilities = allCaps, timestampMs = ts)
        }
        assertEquals(1, session.state.value.counter.completed)
        assertEquals(Posture.JALSA, session.state.value.posture)
        assertTrue(session.state.value.counter.inTashahhudLock)
        assertFalse(session.state.value.counter.qiyamSeenInCurrent)
    }

    @Test
    fun pocketSingleShoeTieBendAndChairSittingCountZeroRakats() {
        val chest = SensorFusionPostureClassifier(TrackingMode.POCKET_CHEST)
        val chestSession = PrayerSession(Prayers.all.first { it.name == "Fajr" })
        var t = 1_000L

        t = feedWindow(chest, chestSession, t, 2_200L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(chest, chestSession, t, 900L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
        }
        // Bend once to tie shoes (110 deg for 1.6s) then stand back up with vertical rise impulse -> 0 rakats
        t = feedWindow(chest, chestSession, t, 1_600L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(110f), capabilities = allCaps, timestampMs = ts)
        }
        val standStart = t
        t = feedWindow(chest, chestSession, t, 2_000L) { ts ->
            val riseAccel = if (ts - standStart in 100L..500L) Vec3(0f, 1.45f, 0f) else Vec3()
            SensorSnapshot(gravity = gravityAtTilt(0f), linearAccel = riseAccel, capabilities = allCaps, timestampMs = ts)
        }
        assertEquals(0, chestSession.state.value.counter.completed)
        assertEquals(0, chestSession.state.value.counter.sajdasInCurrent)
        assertEquals(MatchStatus.NOT_STARTED, chestSession.state.value.counter.match)

        // Trouser pocket sitting down into a chair (0 -> 55 deg for 300ms -> 90 deg for 5s -> stand 0 deg) -> 0 rakats
        val trouser = SensorFusionPostureClassifier(TrackingMode.POCKET_TROUSER)
        val trouserSession = PrayerSession(Prayers.all.first { it.name == "Fajr" })
        var tt = 1_000L
        tt = feedWindow(trouser, trouserSession, tt, 2_200L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
        }
        tt = feedWindow(trouser, trouserSession, tt, 900L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
        }
        tt = feedWindow(trouser, trouserSession, tt, 300L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(55f), capabilities = allCaps, timestampMs = ts)
        }
        tt = feedWindow(trouser, trouserSession, tt, 5_000L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(90f), capabilities = allCaps, timestampMs = ts)
        }
        tt = feedWindow(trouser, trouserSession, tt, 300L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(55f), capabilities = allCaps, timestampMs = ts)
        }
        tt = feedWindow(trouser, trouserSession, tt, 2_000L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
        }
        assertEquals(0, trouserSession.state.value.counter.completed)
        assertEquals(0, trouserSession.state.value.counter.sajdasInCurrent)
    }

    @Test
    fun trouserPocketDeepHorizontalThighCountsTwoFullRakats() {
        val classifier = SensorFusionPostureClassifier(TrackingMode.POCKET_TROUSER)
        val session = PrayerSession(Prayers.all.first { it.name == "Fajr" })
        var t = 1_000L
        val standingPressure = 1013.25f
        val floorPressure = 1013.33f // +0.08 hPa => ~0.67m lower elevation (floor cue)

        // 1. Calibrate standing upright inside trouser pocket
        t = feedWindow(classifier, session, t, 2_200L) { ts ->
            SensorSnapshot(
                gravity = gravityAtTilt(0f),
                pressureHpa = standingPressure,
                proximityNear = true,
                lightLux = 0f,
                capabilities = allCaps,
                timestampMs = ts,
            )
        }
        assertTrue(classifier.status.isCalibrated)
        assertEquals(1, classifier.status.calibrationEpoch)

        repeat(2) { rakatIdx ->
            // Standing Qiyam (0 deg)
            t = feedWindow(classifier, session, t, 1_000L) { ts ->
                SensorSnapshot(
                    gravity = gravityAtTilt(0f),
                    pressureHpa = standingPressure,
                    proximityNear = true,
                    lightLux = 0f,
                    capabilities = allCaps,
                    timestampMs = ts,
                )
            }
            // Ruku (30 deg thigh angle)
            t = feedWindow(classifier, session, t, 1_000L) { ts ->
                SensorSnapshot(
                    gravity = gravityAtTilt(30f),
                    pressureHpa = standingPressure + 0.02f,
                    proximityNear = true,
                    lightLux = 0f,
                    capabilities = allCaps,
                    timestampMs = ts,
                )
            }
            // Brief upright recovery before Sajda
            t = feedWindow(classifier, session, t, 800L) { ts ->
                SensorSnapshot(
                    gravity = gravityAtTilt(0f),
                    pressureHpa = standingPressure,
                    proximityNear = true,
                    lightLux = 0f,
                    capabilities = allCaps,
                    timestampMs = ts,
                )
            }
            // Deep horizontal-thigh Sajda 1 (80 deg with floor pressure drop)
            t = feedWindow(classifier, session, t, 1_600L) { ts ->
                SensorSnapshot(
                    gravity = gravityAtTilt(80f),
                    pressureHpa = floorPressure,
                    proximityNear = true,
                    lightLux = 0f,
                    capabilities = allCaps,
                    timestampMs = ts,
                )
            }
            assertEquals(Posture.SAJDA, session.state.value.posture, "Rakat ${rakatIdx + 1} Sajda 1 must classify as SAJDA at 80 deg")

            // Seated Jalsa (95 deg) held for 1.8s — stationary Jalsa must NOT misfire into Sajda 2
            t = feedWindow(classifier, session, t, 1_800L) { ts ->
                SensorSnapshot(
                    gravity = gravityAtTilt(95f),
                    pressureHpa = floorPressure,
                    proximityNear = true,
                    lightLux = 0f,
                    capabilities = allCaps,
                    timestampMs = ts,
                )
            }
            assertEquals(Posture.JALSA, session.state.value.posture, "Rakat ${rakatIdx + 1} seated Jalsa at 95 deg must stay JALSA")
            assertEquals(1, session.state.value.counter.sajdasInCurrent, "Stationary Jalsa at 95 deg must not double-count Sajda")

            // Deep horizontal-thigh Sajda 2 (80 deg, >= 10 deg below 95 deg Jalsa peak + floor cue)
            t = feedWindow(classifier, session, t, 1_600L) { ts ->
                SensorSnapshot(
                    gravity = gravityAtTilt(80f),
                    pressureHpa = floorPressure,
                    proximityNear = true,
                    lightLux = 0f,
                    capabilities = allCaps,
                    timestampMs = ts,
                )
            }
            assertEquals(Posture.SAJDA, session.state.value.posture, "Rakat ${rakatIdx + 1} Sajda 2 must classify as SAJDA at 80 deg")

            // Seated Jalsa after Sajda 2 (95 deg)
            t = feedWindow(classifier, session, t, 1_400L) { ts ->
                SensorSnapshot(
                    gravity = gravityAtTilt(95f),
                    pressureHpa = floorPressure,
                    proximityNear = true,
                    lightLux = 0f,
                    capabilities = allCaps,
                    timestampMs = ts,
                )
            }
            // Stand back up to Qiyam (0 deg, standing pressure restored)
            t = feedWindow(classifier, session, t, 1_200L) { ts ->
                SensorSnapshot(
                    gravity = gravityAtTilt(0f),
                    pressureHpa = standingPressure,
                    proximityNear = true,
                    lightLux = 0f,
                    capabilities = allCaps,
                    timestampMs = ts,
                )
            }
            assertEquals(rakatIdx + 1, session.state.value.counter.completed)
        }
        assertEquals(2, session.state.value.counter.completed)
        assertEquals(0, session.state.value.counter.rakatsWithoutRuku)
    }

    @Test
    fun pocketOutsideCalibrationReanchorsInsidePocketAndIncrementsEpoch() {
        val classifier = SensorFusionPostureClassifier(TrackingMode.POCKET_CHEST)
        val session = PrayerSession(Prayers.all.first { it.name == "Fajr" })
        var t = 1_000L

        // 1. Initial calibration completes while handheld OUTSIDE the pocket (40 deg hand viewing angle, bright light)
        val handheldG = gravityAtTilt(40f)
        t = feedWindow(classifier, session, t, 2_200L) { ts ->
            SensorSnapshot(
                gravity = handheldG,
                pressureHpa = 1013.10f,
                proximityNear = false,
                lightLux = 240f,
                capabilities = allCaps,
                timestampMs = ts,
            )
        }
        assertTrue(classifier.status.isCalibrated)
        assertEquals(1, classifier.status.calibrationEpoch, "Initial calibration must bump epoch to 1")
        assertFalse(classifier.status.isPhoneEnclosed)

        // 2. Slip phone into shirt pocket (0 deg upright inside pocket, proximity near + dark + subtle living motion)
        val pocketUprightG = gravityAtTilt(0f)
        t = feedWindow(classifier, session, t, 900L) { ts ->
            SensorSnapshot(
                gravity = pocketUprightG,
                linearAccel = Vec3(0.05f, 0.02f, 0.01f),
                pressureHpa = 1013.25f,
                proximityNear = true,
                lightLux = 0f,
                capabilities = allCaps,
                timestampMs = ts,
            )
        }
        assertTrue(classifier.status.isPhoneEnclosed)
        assertEquals(2, classifier.status.calibrationEpoch, "Placing phone inside pocket must re-anchor baseline and bump epoch to 2")

        // 3. Subsequent steady ticks inside pocket stay anchored at ~0 deg and do NOT increment epoch again
        t = feedWindow(classifier, session, t, 1_000L) { ts ->
            SensorSnapshot(
                gravity = pocketUprightG,
                linearAccel = Vec3(0.05f, 0.02f, 0.01f),
                pressureHpa = 1013.25f,
                proximityNear = true,
                lightLux = 0f,
                capabilities = allCaps,
                timestampMs = ts,
            )
        }
        assertEquals(2, classifier.status.calibrationEpoch, "Re-anchor must happen once per calibration cycle")
        assertTrue(classifier.status.tiltFromBaselineDeg < 3f, "Tilt relative to new inside-pocket baseline should be near 0 deg")
    }

    @Test
    fun pocketEnclosureDetectorCachesSteadyStateResultWithoutReallocating() {
        val detector = PocketEnclosureDetector()
        val snap1 = SensorSnapshot(
            gravity = Vec3(0.2f, 9.75f, 0.5f),
            linearAccel = Vec3(0.06f, 0.02f, 0.01f),
            proximityNear = true,
            lightLux = 0f,
            capabilities = allCaps,
            timestampMs = 1_000L,
        )
        val r1 = detector.evaluate(snap1)
        val r2 = detector.evaluate(snap1.copy(timestampMs = 1_045L))
        assertTrue(r1.isInPocket)
        assertTrue(r1.matchedSignals.size >= 3)
        assertTrue(r1.summary.isNotBlank())
        assertTrue(r1 === r2, "Steady-state 22 Hz ticks must reuse cached PocketDetectionResult without allocations")
    }

    @Test
    fun trouserPocketHandCalibratedLoosePocketAndBriskJalsaCountsTwoRakats() {
        val classifier = SensorFusionPostureClassifier(TrackingMode.POCKET_TROUSER)
        val session = PrayerSession(Prayers.all.first { it.name == "Fajr" })
        var t = 1_000L

        // 1. User holds phone angled at 38° in hand outside pocket during first 2.2s
        t = feedWindow(classifier, session, t, 2_200L) { ts ->
            SensorSnapshot(
                gravity = gravityAtTilt(38f),
                proximityNear = false,
                lightLux = 250f,
                capabilities = allCaps,
                timestampMs = ts,
            )
        }
        assertTrue(classifier.status.isCalibrated)

        // 2. Slides phone into pocket & stands still vertically (0°) -> auto-reanchors baseline cleanly
        t = feedWindow(classifier, session, t, 1_500L) { ts ->
            SensorSnapshot(
                gravity = gravityAtTilt(0f),
                proximityNear = true,
                lightLux = 2f,
                capabilities = allCaps,
                timestampMs = ts,
            )
        }

        // Loose pocket cloth settles at 24° when standing -> must remain QIYAM
        t = feedWindow(classifier, session, t, 1_000L) { ts ->
            SensorSnapshot(
                gravity = gravityAtTilt(24f),
                proximityNear = true,
                lightLux = 2f,
                capabilities = allCaps,
                timestampMs = ts,
            )
        }
        assertEquals(Posture.QIYAM, session.state.value.posture)

        repeat(2) { rakatIdx ->
            // Brisk descent burst (300ms at 2.6 m/s^2) must NOT wipe posture tracking
            t = feedWindow(classifier, session, t, 300L) { ts ->
                SensorSnapshot(
                    gravity = gravityAtTilt(48f),
                    linearAccel = Vec3(0f, 2.6f, 0f),
                    proximityNear = true,
                    lightLux = 2f,
                    capabilities = allCaps,
                    timestampMs = ts,
                )
            }
            // Sajda 1 at 48°
            t = feedWindow(classifier, session, t, 1_400L) { ts ->
                SensorSnapshot(
                    gravity = gravityAtTilt(48f),
                    proximityNear = true,
                    lightLux = 2f,
                    capabilities = allCaps,
                    timestampMs = ts,
                )
            }
            // Brisk Jalsa sitting back on heels at 68°
            t = feedWindow(classifier, session, t, 1_000L) { ts ->
                SensorSnapshot(
                    gravity = gravityAtTilt(68f),
                    proximityNear = true,
                    lightLux = 2f,
                    capabilities = allCaps,
                    timestampMs = ts,
                )
            }
            // Sajda 2 at 48°
            t = feedWindow(classifier, session, t, 1_500L) { ts ->
                SensorSnapshot(
                    gravity = gravityAtTilt(48f),
                    proximityNear = true,
                    lightLux = 2f,
                    capabilities = allCaps,
                    timestampMs = ts,
                )
            }
            // Stand up into loose pocket at 25°
            t = feedWindow(classifier, session, t, 2_400L) { ts ->
                SensorSnapshot(
                    gravity = gravityAtTilt(25f),
                    proximityNear = true,
                    lightLux = 2f,
                    capabilities = allCaps,
                    timestampMs = ts,
                )
            }
            assertEquals(rakatIdx + 1, session.state.value.counter.completed)
        }
        assertEquals(2, session.state.value.counter.completed)
        assertEquals(MatchStatus.MATCHED, session.state.value.counter.match)
    }

    @Test
    fun chestPocketFlatBackSajdaWithoutBarometerAndSlowStandupCountsTwoFullRakats() {
        val noBaroCaps = allCaps.copy(hasBarometer = false)
        val classifier = SensorFusionPostureClassifier(TrackingMode.POCKET_CHEST)
        val session = PrayerSession(Prayers.all.first { it.name == "Fajr" })
        var t = 1_000L

        t = feedWindow(classifier, session, t, 2_200L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), proximityNear = true, lightLux = 2f, capabilities = noBaroCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 900L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), proximityNear = true, lightLux = 2f, capabilities = noBaroCaps, timestampMs = ts)
        }

        // Rakat 1: Ruku (60°) -> Qiyam (0°) -> Flat-back Sajda 1 (91°) -> Quick Jalsa (0°) -> Sajda 2 (82°)
        t = feedWindow(classifier, session, t, 1_200L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(60f), proximityNear = true, lightLux = 2f, capabilities = noBaroCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_000L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), proximityNear = true, lightLux = 2f, capabilities = noBaroCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_500L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(91f), proximityNear = true, lightLux = 2f, capabilities = noBaroCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_000L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), proximityNear = true, lightLux = 2f, capabilities = noBaroCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_500L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(82f), proximityNear = true, lightLux = 2f, capabilities = noBaroCaps, timestampMs = ts)
        }
        // Slow unhurried stand-up -> bow into Rakat 2 Ruku (60°) completes Rakat 1
        t = feedWindow(classifier, session, t, 1_800L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), proximityNear = true, lightLux = 2f, capabilities = noBaroCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_300L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(60f), proximityNear = true, lightLux = 2f, capabilities = noBaroCaps, timestampMs = ts)
        }
        assertEquals(1, session.state.value.counter.completed)

        // Finish Rakat 2 -> Tashahhud sitting (2.6s)
        t = feedWindow(classifier, session, t, 1_000L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), proximityNear = true, lightLux = 2f, capabilities = noBaroCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_500L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(91f), proximityNear = true, lightLux = 2f, capabilities = noBaroCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_000L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), proximityNear = true, lightLux = 2f, capabilities = noBaroCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_500L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(82f), proximityNear = true, lightLux = 2f, capabilities = noBaroCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 2_800L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), proximityNear = true, lightLux = 2f, capabilities = noBaroCaps, timestampMs = ts)
        }

        assertEquals(2, session.state.value.counter.completed)
        assertEquals(0, session.state.value.counter.rakatsWithoutRuku)
        assertEquals(MatchStatus.MATCHED, session.state.value.counter.match)
    }
}
