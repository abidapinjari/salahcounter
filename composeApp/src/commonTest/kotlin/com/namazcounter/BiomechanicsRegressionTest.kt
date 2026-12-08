package com.namazcounter

import com.namazcounter.domain.MatchStatus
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
            session.onSensorPosture(raw, t, isSensorReady = st.isCalibrated && !st.isWalkingRejected)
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
}
