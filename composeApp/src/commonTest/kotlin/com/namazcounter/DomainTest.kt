package com.namazcounter

import com.namazcounter.domain.CameraContextGuard
import com.namazcounter.domain.CameraGuardReason
import com.namazcounter.domain.CounterState
import com.namazcounter.domain.MatchStatus
import com.namazcounter.domain.Phase
import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PersonFittingDetector
import com.namazcounter.domain.PocketEnclosureDetector
import com.namazcounter.domain.Posture
import com.namazcounter.domain.PostureClassifier
import com.namazcounter.domain.PostureStabilizer
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.PoseIndex
import com.namazcounter.domain.PrayerHistoryRepository
import com.namazcounter.domain.PrayerSession
import com.namazcounter.domain.Prayers
import com.namazcounter.domain.RakatCounter
import com.namazcounter.domain.SensorAvailabilityState
import com.namazcounter.domain.SensorCapabilities
import com.namazcounter.domain.SensorDebugLogBuffer
import com.namazcounter.domain.SensorFusionPostureClassifier
import com.namazcounter.domain.SensorHealthReport
import com.namazcounter.domain.SensorSnapshot
import com.namazcounter.domain.SessionEvent
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.Vec3
import com.namazcounter.ui.getPrayerName
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RakatCounterTest {
    private fun RakatCounter.rakat(withRuku: Boolean = true) {
        onPosture(Posture.QIYAM)
        if (withRuku) { onPosture(Posture.RUKU); onPosture(Posture.QIYAM) }
        onPosture(Posture.SAJDA); onPosture(Posture.JALSA)
        onPosture(Posture.SAJDA); onPosture(Posture.JALSA)
    }

    @Test fun twoRakats() {
        val c = RakatCounter(2)
        c.rakat(); assertEquals(1, c.state.completed)
        c.rakat(); assertEquals(2, c.state.completed)
        assertEquals(MatchStatus.MATCHED, c.state.match)
        assertEquals(Phase.TARGET_REACHED, c.state.phase)
    }

    @Test fun fourRakatsMatchesFour() {
        val c = RakatCounter(4)
        repeat(4) { c.rakat() }
        assertEquals(4, c.state.completed)
        assertEquals(MatchStatus.MATCHED, c.state.match)
    }

    @Test fun fewerThanTarget() {
        val c = RakatCounter(4)
        repeat(3) { c.rakat() }
        assertEquals(MatchStatus.FEWER, c.state.match)
        assertEquals(Phase.IN_PROGRESS, c.state.phase)
    }

    @Test fun overshootIsFlagged() {
        val c = RakatCounter(3)
        repeat(4) { c.rakat() }
        assertEquals(MatchStatus.EXTRA, c.state.match)
        assertEquals(Phase.OVERSHOOT, c.state.phase)
    }

    @Test fun singleSajdaDoesNotCount() {
        val c = RakatCounter(2)
        c.onPosture(Posture.QIYAM); c.onPosture(Posture.SAJDA); c.onPosture(Posture.JALSA)
        assertEquals(0, c.state.completed)
        assertEquals(1, c.state.sajdasInCurrent)
    }

    @Test fun adjustIncrementsAndDecrements() {
        val c = RakatCounter(2)
        c.adjust(+1); assertEquals(1, c.state.completed)
        c.adjust(+1); assertEquals(2, c.state.completed)
        c.adjust(-1); assertEquals(1, c.state.completed)
        c.adjust(-1); assertEquals(0, c.state.completed)
        c.adjust(-1); assertEquals(0, c.state.completed)
    }

    @Test fun resetClearsProgress() {
        val c = RakatCounter(2)
        c.rakat()
        c.reset()
        assertEquals(0, c.state.completed)
        assertEquals(MatchStatus.NOT_STARTED, c.state.match)
    }

    @Test fun sequentialActionsTrackAccurately() {
        val c = RakatCounter(2)
        assertFalse(c.state.qiyamSeenInCurrent)
        assertFalse(c.state.rukuSeenInCurrent)
        assertFalse(c.state.jalsaSeenInCurrent)
        assertEquals(0, c.state.sajdasInCurrent)

        // 1. Qiyam
        c.onPosture(Posture.QIYAM)
        assertTrue(c.state.qiyamSeenInCurrent)

        // 2. Ruku
        c.onPosture(Posture.RUKU)
        assertTrue(c.state.rukuSeenInCurrent)

        // Return to upright
        c.onPosture(Posture.QIYAM)

        // 3. First Sajda
        c.onPosture(Posture.SAJDA)
        assertEquals(1, c.state.sajdasInCurrent)

        // 4. Jalsa between sajdas
        c.onPosture(Posture.JALSA)
        assertTrue(c.state.jalsaSeenInCurrent)

        // 5. Second Sajda
        c.onPosture(Posture.SAJDA)
        assertEquals(2, c.state.sajdasInCurrent)

        // Rise to complete Rakat 1
        c.onPosture(Posture.JALSA)
        assertEquals(1, c.state.completed)
        assertFalse(c.state.qiyamSeenInCurrent)
        assertFalse(c.state.rukuSeenInCurrent)
        assertFalse(c.state.jalsaSeenInCurrent)
        assertEquals(0, c.state.sajdasInCurrent)
    }

    @Test fun emptyRoomOscillationDoesNotCountRakat() {
        val c = RakatCounter(2)
        // Empty room noise flickers between Sajda and Jalsa repeatedly without Qiyam
        repeat(5) {
            c.onPosture(Posture.SAJDA)
            c.onPosture(Posture.JALSA)
        }
        assertEquals(0, c.state.completed, "Empty room noise without Qiyam must never count a rakat")
        assertEquals(0, c.state.sajdasInCurrent)
    }

    @Test fun sajdaWithoutJalsaDoesNotCountSecondSajda() {
        val c = RakatCounter(2)
        c.onPosture(Posture.QIYAM)
        c.onPosture(Posture.SAJDA)
        assertEquals(1, c.state.sajdasInCurrent)
        // Repeated Sajda without sitting in Jalsa must be ignored
        c.onPosture(Posture.SAJDA)
        assertEquals(1, c.state.sajdasInCurrent, "Second sajda must require Jalsa in between")
    }
}

class PostureClassifierTest {
    private val c = PostureClassifier()

    private fun frame(
        shoulder: Pair<Float, Float>,
        hip: Pair<Float, Float>,
        ankle: Pair<Float, Float>,
    ): PoseFrame {
        val landmarks = MutableList(PoseIndex.COUNT) { Landmark(0.5f, 0.5f, 0f, 0.1f) }
        landmarks[PoseIndex.LEFT_SHOULDER] = Landmark(shoulder.first, shoulder.second, 0f, 0.9f)
        landmarks[PoseIndex.RIGHT_SHOULDER] = Landmark(shoulder.first, shoulder.second, 0f, 0.9f)
        landmarks[PoseIndex.LEFT_HIP] = Landmark(hip.first, hip.second, 0f, 0.9f)
        landmarks[PoseIndex.RIGHT_HIP] = Landmark(hip.first, hip.second, 0f, 0.9f)
        landmarks[PoseIndex.LEFT_ANKLE] = Landmark(ankle.first, ankle.second, 0f, 0.9f)
        landmarks[PoseIndex.RIGHT_ANKLE] = Landmark(ankle.first, ankle.second, 0f, 0.9f)
        return PoseFrame(landmarks, 0)
    }

    @Test fun qiyam() =
        assertEquals(Posture.QIYAM, c.classify(frame(0.5f to 0.2f, 0.5f to 0.5f, 0.5f to 0.9f)))

    @Test fun ruku() =
        assertEquals(Posture.RUKU, c.classify(frame(0.8f to 0.45f, 0.5f to 0.5f, 0.5f to 0.9f)))

    @Test fun jalsa() =
        assertEquals(Posture.JALSA, c.classify(frame(0.5f to 0.55f, 0.5f to 0.8f, 0.55f to 0.9f)))

    @Test fun sajda() =
        assertEquals(Posture.SAJDA, c.classify(frame(0.3f to 0.85f, 0.55f to 0.7f, 0.7f to 0.85f)))

    @Test fun nullFrameIsUnknown() = assertEquals(Posture.UNKNOWN, c.classify(null))

    @Test fun lowVisibilityIsUnknown() {
        val l = List(PoseIndex.COUNT) { Landmark(0.5f, 0.5f, 0f, 0.1f) }
        assertEquals(Posture.UNKNOWN, c.classify(PoseFrame(l, 0)))
    }

    @Test fun insufficientLandmarksRejectedAsUnknown() {
        val landmarks = MutableList(PoseIndex.COUNT) { Landmark(0.5f, 0.5f, 0f, 0.1f) }
        landmarks[PoseIndex.LEFT_SHOULDER] = Landmark(0.5f, 0.2f, 0f, 0.9f)
        landmarks[PoseIndex.RIGHT_SHOULDER] = Landmark(0.5f, 0.2f, 0f, 0.9f)
        landmarks[PoseIndex.LEFT_HIP] = Landmark(0.5f, 0.5f, 0f, 0.9f)
        // Only 3 landmarks visible -> must return UNKNOWN
        assertEquals(Posture.UNKNOWN, c.classify(PoseFrame(landmarks, 0)))
    }

    @Test fun tinyTorsoRejectedAsNoise() {
        val landmarks = MutableList(PoseIndex.COUNT) { Landmark(0.5f, 0.5f, 0f, 0.1f) }
        landmarks[PoseIndex.LEFT_SHOULDER] = Landmark(0.5f, 0.50f, 0f, 0.9f)
        landmarks[PoseIndex.RIGHT_SHOULDER] = Landmark(0.5f, 0.50f, 0f, 0.9f)
        landmarks[PoseIndex.LEFT_HIP] = Landmark(0.5f, 0.52f, 0f, 0.9f) // torso length only 0.02!
        landmarks[PoseIndex.RIGHT_HIP] = Landmark(0.5f, 0.52f, 0f, 0.9f)
        landmarks[PoseIndex.LEFT_ANKLE] = Landmark(0.5f, 0.54f, 0f, 0.9f)
        landmarks[PoseIndex.RIGHT_ANKLE] = Landmark(0.5f, 0.54f, 0f, 0.9f)
        assertEquals(Posture.UNKNOWN, c.classify(PoseFrame(landmarks, 0)), "Tiny speck/noise must be rejected")
    }
}

class PrayerSessionTest {
    @Test fun targetsMatchCatalogue() {
        assertEquals(4, Prayers.all.first { it.name == "Dhuhr" }.rakats)
        assertEquals(3, Prayers.all.first { it.name == "Maghrib" }.rakats)
        assertEquals(2, Prayers.all.first { it.name == "Fajr" }.rakats)
    }

    @Test fun customIsClamped() {
        assertEquals(12, Prayers.custom(99).rakats)
        assertEquals(1, Prayers.custom(0).rakats)
    }

    @Test fun sessionWithoutPersonStaysIdle() {
        val s = PrayerSession(Prayers.all.first())
        s.onFrame(null, 0); s.onFrame(null, 5000)
        assertEquals(0, s.state.value.counter.completed)
        assertTrue(!s.state.value.personVisible)
        assertEquals(Posture.UNKNOWN, s.state.value.posture)
    }

    private fun poseFrame(
        shoulder: Pair<Float, Float>,
        hip: Pair<Float, Float>,
        ankle: Pair<Float, Float>,
        timestampMs: Long = 0L,
    ): PoseFrame {
        val landmarks = MutableList(PoseIndex.COUNT) { Landmark(0.5f, 0.5f, 0f, 0.1f) }
        landmarks[PoseIndex.LEFT_SHOULDER] = Landmark(shoulder.first, shoulder.second, 0f, 0.9f)
        landmarks[PoseIndex.RIGHT_SHOULDER] = Landmark(shoulder.first, shoulder.second, 0f, 0.9f)
        landmarks[PoseIndex.LEFT_HIP] = Landmark(hip.first, hip.second, 0f, 0.9f)
        landmarks[PoseIndex.RIGHT_HIP] = Landmark(hip.first, hip.second, 0f, 0.9f)
        landmarks[PoseIndex.LEFT_ANKLE] = Landmark(ankle.first, ankle.second, 0f, 0.9f)
        landmarks[PoseIndex.RIGHT_ANKLE] = Landmark(ankle.first, ankle.second, 0f, 0.9f)
        return PoseFrame(landmarks, timestampMs)
    }

    @Test fun pauseThenResumeDoesNotAddRakat() {
        val qiyam = poseFrame(0.5f to 0.2f, 0.5f to 0.5f, 0.5f to 0.9f)
        val ruku = poseFrame(0.8f to 0.45f, 0.5f to 0.5f, 0.5f to 0.9f)
        val jalsa = poseFrame(0.5f to 0.55f, 0.5f to 0.8f, 0.55f to 0.9f)
        val sajda = poseFrame(0.3f to 0.85f, 0.55f to 0.7f, 0.7f to 0.85f)

        val session = PrayerSession(Prayers.all.first { it.name == "Fajr" })

        fun hold(frame: PoseFrame, startMs: Long, durationMs: Long = 800L): Long {
            session.onFrame(frame, startMs)
            session.onFrame(frame, startMs + durationMs)
            return startMs + durationMs + 100L
        }

        var t = 1_000L
        // Reach the middle of the 2nd sajda (just before rising would normally count a rakat)
        t = hold(qiyam, t)
        t = hold(ruku, t)
        t = hold(qiyam, t)
        t = hold(sajda, t)
        t = hold(jalsa, t)
        t = hold(sajda, t)
        assertEquals(0, session.state.value.counter.completed)
        assertEquals(2, session.state.value.counter.sajdasInCurrent)
        assertEquals(Posture.SAJDA, session.state.value.posture)

        // Pause when backgrounded / interrupted
        session.pause()
        assertTrue(session.state.value.paused)
        assertFalse(session.state.value.running)
        assertFalse(session.state.value.personVisible)

        // Frames arriving while paused must be ignored and keep counter frozen
        session.onFrame(jalsa, t + 1_000L)
        session.onFrame(qiyam, t + 2_000L)
        assertEquals(0, session.state.value.counter.completed)

        // Resume after a large time gap (30 seconds)
        val resumedAt = t + 30_000L
        session.resume()
        assertFalse(session.state.value.paused)
        assertTrue(session.state.value.running)

        // Returning in Jalsa/Qiyam after the pause gap must NOT complete a rakat from the stale pre-pause sajda
        session.onFrame(jalsa, resumedAt)
        session.onFrame(jalsa, resumedAt + 800L)
        session.onFrame(qiyam, resumedAt + 1_000L)
        session.onFrame(qiyam, resumedAt + 1_800L)
        assertEquals(0, session.state.value.counter.completed, "Pause then resume must not add a rakat from the time gap")

        // Also verify hold timers reset: partial sajda hold before pause cannot instantly trigger on resume
        session.onFrame(sajda, resumedAt + 2_000L) // starts candidate at +2000ms (not yet held 700ms)
        session.pause()
        session.resume()
        session.onFrame(sajda, resumedAt + 20_000L) // single frame after gap must NOT satisfy hold timer
        assertEquals(Posture.UNKNOWN, session.state.value.posture)
        assertEquals(0, session.state.value.counter.completed)
    }

    @Test fun resumeResetsStabilizerHoldTimers() {
        val qiyam = poseFrame(0.5f to 0.2f, 0.5f to 0.5f, 0.5f to 0.9f)
        val sajda = poseFrame(0.3f to 0.85f, 0.55f to 0.7f, 0.7f to 0.85f)
        val session = PrayerSession(Prayers.all.first { it.name == "Fajr" })

        // Establish Qiyam first
        session.onFrame(qiyam, 1_000L)
        session.onFrame(qiyam, 1_700L)
        assertEquals(Posture.QIYAM, session.state.value.posture)

        // Start entering Sajda (400ms < 700ms required hold)
        session.onFrame(sajda, 2_000L)
        session.onFrame(sajda, 2_400L)
        assertEquals(0, session.state.value.counter.sajdasInCurrent)

        // App goes to ON_STOP -> pause()
        session.pause()
        assertTrue(session.state.value.paused)
        assertEquals(Posture.UNKNOWN, session.state.value.posture)

        // App returns -> resume(); a single Sajda frame 5s later + 500ms more must NOT complete the 700ms hold
        session.resume()
        session.onFrame(sajda, 7_000L)
        session.onFrame(sajda, 7_500L)
        assertEquals(Posture.UNKNOWN, session.state.value.posture, "Stabilizer hold timer must restart from zero on resume")
        assertEquals(0, session.state.value.counter.sajdasInCurrent)

        // Only after a full 700ms continuous hold post-resume does Sajda stabilize
        session.onFrame(sajda, 7_750L)
        assertEquals(Posture.SAJDA, session.state.value.posture)
        assertEquals(1, session.state.value.counter.sajdasInCurrent)
    }
}

class PersonFittingDetectorTest {
    private fun makeFrame(
        landmarks: Map<Int, Pair<Float, Float>>,
        defaultVisibility: Float = 0.9f,
    ): PoseFrame {
        val list = MutableList(PoseIndex.COUNT) { Landmark(0.5f, 0.5f, 0f, 0.1f) }
        landmarks.forEach { (idx, pos) ->
            list[idx] = Landmark(pos.first, pos.second, 0f, defaultVisibility)
        }
        return PoseFrame(list, 0)
    }

    @Test fun wellFramedPersonFits() {
        // Person comfortably in center (x: 0.45..0.55, y: 0.15..0.85)
        val frame = makeFrame(
            mapOf(
                PoseIndex.NOSE to (0.5f to 0.15f),
                PoseIndex.LEFT_SHOULDER to (0.45f to 0.25f),
                PoseIndex.RIGHT_SHOULDER to (0.55f to 0.25f),
                PoseIndex.LEFT_HIP to (0.47f to 0.55f),
                PoseIndex.RIGHT_HIP to (0.53f to 0.55f),
                PoseIndex.LEFT_ANKLE to (0.46f to 0.85f),
                PoseIndex.RIGHT_ANKLE to (0.54f to 0.85f),
            )
        )
        assertFalse(PersonFittingDetector.isPersonNotFitting(frame))
    }

    @Test fun headTouchingTopBorderNeedsZoomOut() {
        // Nose at y = 0.03 (clipping top edge)
        val frame = makeFrame(
            mapOf(
                PoseIndex.NOSE to (0.5f to 0.03f),
                PoseIndex.LEFT_SHOULDER to (0.45f to 0.2f),
                PoseIndex.RIGHT_SHOULDER to (0.55f to 0.2f),
                PoseIndex.LEFT_HIP to (0.48f to 0.5f),
                PoseIndex.RIGHT_HIP to (0.52f to 0.5f),
                PoseIndex.LEFT_ANKLE to (0.48f to 0.85f),
                PoseIndex.RIGHT_ANKLE to (0.52f to 0.85f),
            )
        )
        assertTrue(PersonFittingDetector.isPersonNotFitting(frame))
    }

    @Test fun feetTouchingBottomBorderNeedsZoomOut() {
        // Feet at y = 0.96 (clipping bottom edge)
        val frame = makeFrame(
            mapOf(
                PoseIndex.NOSE to (0.5f to 0.2f),
                PoseIndex.LEFT_SHOULDER to (0.45f to 0.3f),
                PoseIndex.RIGHT_SHOULDER to (0.55f to 0.3f),
                PoseIndex.LEFT_HIP to (0.48f to 0.6f),
                PoseIndex.RIGHT_HIP to (0.52f to 0.6f),
                PoseIndex.LEFT_ANKLE to (0.48f to 0.96f),
                PoseIndex.RIGHT_ANKLE to (0.52f to 0.96f),
            )
        )
        assertTrue(PersonFittingDetector.isPersonNotFitting(frame))
    }

    @Test fun horizontalClippingInBowingOrProstratingNeedsZoomOut() {
        // In Ruku or Sajda, body reaches x = 0.03
        val frame = makeFrame(
            mapOf(
                PoseIndex.NOSE to (0.03f to 0.5f),
                PoseIndex.LEFT_SHOULDER to (0.2f to 0.5f),
                PoseIndex.RIGHT_SHOULDER to (0.25f to 0.5f),
                PoseIndex.LEFT_HIP to (0.55f to 0.55f),
                PoseIndex.RIGHT_HIP to (0.6f to 0.55f),
                PoseIndex.LEFT_ANKLE to (0.8f to 0.85f),
                PoseIndex.RIGHT_ANKLE to (0.85f to 0.85f),
            )
        )
        assertTrue(PersonFittingDetector.isPersonNotFitting(frame))
    }

    @Test fun lowerBodyTruncatedNearBottomNeedsZoomOut() {
        // Hips visible at y = 0.84, but ankles missing/invisible
        val frame = makeFrame(
            mapOf(
                PoseIndex.NOSE to (0.5f to 0.3f),
                PoseIndex.LEFT_SHOULDER to (0.45f to 0.45f),
                PoseIndex.RIGHT_SHOULDER to (0.55f to 0.45f),
                PoseIndex.LEFT_HIP to (0.47f to 0.84f),
                PoseIndex.RIGHT_HIP to (0.53f to 0.84f),
            )
        )
        assertTrue(PersonFittingDetector.isPersonNotFitting(frame))
    }

    @Test fun upperBodyTruncatedNearTopNeedsZoomOut() {
        // Shoulders visible at y = 0.12, but nose missing/invisible
        val frame = makeFrame(
            mapOf(
                PoseIndex.LEFT_SHOULDER to (0.45f to 0.12f),
                PoseIndex.RIGHT_SHOULDER to (0.55f to 0.12f),
                PoseIndex.LEFT_HIP to (0.47f to 0.55f),
                PoseIndex.RIGHT_HIP to (0.53f to 0.55f),
                PoseIndex.LEFT_ANKLE to (0.48f to 0.85f),
                PoseIndex.RIGHT_ANKLE to (0.52f to 0.85f),
            )
        )
        assertTrue(PersonFittingDetector.isPersonNotFitting(frame))
    }

    @Test fun nullOrEmptyFrameDoesNotTrigger() {
        assertFalse(PersonFittingDetector.isPersonNotFitting(null))
        val emptyFrame = PoseFrame(List(PoseIndex.COUNT) { Landmark(0.5f, 0.5f, 0f, 0.05f) }, 0)
        assertFalse(PersonFittingDetector.isPersonNotFitting(emptyFrame))
    }

    @Test fun ampleGapAroundPersonPreventsZoomOut() {
        // Person centered with >15% margin on sides and >12% top/bottom
        val frame = makeFrame(
            mapOf(
                PoseIndex.NOSE to (0.5f to 0.20f),
                PoseIndex.LEFT_SHOULDER to (0.45f to 0.30f),
                PoseIndex.RIGHT_SHOULDER to (0.55f to 0.30f),
                PoseIndex.LEFT_HIP to (0.47f to 0.55f),
                PoseIndex.RIGHT_HIP to (0.53f to 0.55f),
                PoseIndex.LEFT_ANKLE to (0.46f to 0.82f),
                PoseIndex.RIGHT_ANKLE to (0.54f to 0.82f),
            )
        )
        assertTrue(PersonFittingDetector.hasExcessiveGap(frame))
        assertFalse(PersonFittingDetector.shouldZoomOut(frame), "Should not zoom out when ample focus margin exists")
    }

    @Test fun safeZoomRatioPreservesFocus() {
        val zoom = PersonFittingDetector.calculateSafeZoomRatio(
            currentZoom = 1.0f,
            minHardwareZoom = 0.5f,
            frame = null
        )
        assertEquals(0.90f, zoom)
        // Even if stepped down multiple times, never drops below SAFE_MIN_ZOOM_RATIO (0.70f)
        var z = 1.0f
        repeat(10) {
            z = PersonFittingDetector.calculateSafeZoomRatio(z, 0.5f, null)
        }
        assertTrue(z >= PersonFittingDetector.SAFE_MIN_ZOOM_RATIO)
    }
}

class PrayerHistoryRepositoryTest {
    @Test fun upsertPersistsUpdatesInPlaceAndRemovesOnZero() {
        PrayerHistoryRepository.clearAll()
        try {
            val ts = 1_700_000_000_000L
            PrayerHistoryRepository.upsertSession(
                sessionId = "sess_1",
                prayerName = "Fajr",
                completedRakats = 1,
                targetRakats = 2,
                missedRukuCount = 0,
                timestampMillis = ts
            )
            assertEquals(1, PrayerHistoryRepository.history.value.size)
            assertEquals(1, PrayerHistoryRepository.totalRakatsPrayed())
            assertFalse(PrayerHistoryRepository.history.value.first().reachedTarget)

            // Updating the same session ID must update in place without duplicating
            PrayerHistoryRepository.upsertSession(
                sessionId = "sess_1",
                prayerName = "Fajr",
                completedRakats = 2,
                targetRakats = 2,
                missedRukuCount = 0,
                timestampMillis = ts
            )
            assertEquals(1, PrayerHistoryRepository.history.value.size)
            assertEquals(2, PrayerHistoryRepository.totalRakatsPrayed())
            assertTrue(PrayerHistoryRepository.history.value.first().reachedTarget)

            // Reload from underlying local storage to verify serialization round-trip
            PrayerHistoryRepository.reloadFromStorage()
            assertEquals(1, PrayerHistoryRepository.history.value.size)
            assertEquals(2, PrayerHistoryRepository.totalRakatsPrayed())
            assertEquals("Fajr", PrayerHistoryRepository.history.value.first().prayerName)

            // Adjusting completed rakats back to 0 must remove the empty session
            PrayerHistoryRepository.upsertSession(
                sessionId = "sess_1",
                prayerName = "Fajr",
                completedRakats = 0,
                targetRakats = 2,
                missedRukuCount = 0,
                timestampMillis = ts
            )
            assertEquals(0, PrayerHistoryRepository.history.value.size)
            assertEquals(0, PrayerHistoryRepository.totalRakatsPrayed())
        } finally {
            PrayerHistoryRepository.clearAll()
        }
    }

    @Test fun summaryAggregatesTotalsTodayCompletedAndAverage() {
        PrayerHistoryRepository.clearAll()
        try {
            // 2023-11-15 12:00:00 UTC so +1 min / +2 min stays on the same calendar day in all common timezones
            val day1 = 1_700_049_600_000L
            val day2 = day1 + 86_400_000L * 2L // 2 days later

            PrayerHistoryRepository.upsertSession("s_1", "Fajr", 2, 2, 0, day1)
            PrayerHistoryRepository.upsertSession("s_2", "Dhuhr", 3, 4, 1, day2)
            PrayerHistoryRepository.upsertSession("s_3", "Maghrib", 3, 3, 0, day2 + 60_000L)

            val summaryOnDay2 = PrayerHistoryRepository.summary(
                recordsList = PrayerHistoryRepository.getAll(),
                nowMillis = day2 + 120_000L
            )
            assertEquals(8, summaryOnDay2.totalRakats)
            assertEquals(3, summaryOnDay2.totalSessions)
            assertEquals(6, summaryOnDay2.todayRakats)
            assertEquals(2, summaryOnDay2.completedTargetSessions)
            assertTrue(summaryOnDay2.averageRakatsPerSession in 2.66f..2.67f)
            assertEquals("Maghrib", summaryOnDay2.lastSession?.prayerName)

            // Deleting a single session updates both history and summary
            PrayerHistoryRepository.deleteSession("s_2")
            val afterDelete = PrayerHistoryRepository.summary(nowMillis = day2 + 120_000L)
            assertEquals(5, afterDelete.totalRakats)
            assertEquals(2, afterDelete.totalSessions)
            assertEquals(3, afterDelete.todayRakats)
            assertEquals(2, afterDelete.completedTargetSessions)

            // Clearing all empties both memory and local storage
            PrayerHistoryRepository.clearAll()
            PrayerHistoryRepository.reloadFromStorage()
            val emptySummary = PrayerHistoryRepository.summary(nowMillis = day2)
            assertEquals(0, emptySummary.totalRakats)
            assertEquals(0, emptySummary.totalSessions)
            assertNull(emptySummary.lastSession)
        } finally {
            PrayerHistoryRepository.clearAll()
        }
    }

    @Test fun delimiterCharactersInPrayerNameAreSanitized() {
        PrayerHistoryRepository.clearAll()
        try {
            val ts = 1_700_100_000_000L
            PrayerHistoryRepository.upsertSession("id;;1\n", "Custom;;Prayer\nName", 4, 4, 0, ts)
            PrayerHistoryRepository.reloadFromStorage()
            assertEquals(1, PrayerHistoryRepository.history.value.size)
            assertEquals(4, PrayerHistoryRepository.history.value.first().completedRakats)
        } finally {
            PrayerHistoryRepository.clearAll()
        }
    }
}

class CameraContextGuardTest {
    private val caps = SensorCapabilities(
        hasGravity = true,
        hasLinearAcceleration = true,
        hasGyroscope = true,
        hasRotationVector = true,
        hasProximity = true,
        hasLight = true,
        hasBarometer = false,
    )

    private fun uprightSensor(
        ts: Long,
        linAccel: Vec3 = Vec3(),
        gyro: Vec3 = Vec3(),
        proxNear: Boolean = false,
        lux: Float = 120f,
        gravity: Vec3 = Vec3(0f, 9.6f, 1.9f),
    ) = SensorSnapshot(
        gravity = gravity,
        linearAccel = linAccel,
        gyroscope = gyro,
        proximityNear = proxNear,
        lightLux = lux,
        capabilities = caps,
        timestampMs = ts,
    )

    private fun poseFrame(
        shoulder: Pair<Float, Float>,
        hip: Pair<Float, Float>,
        ankle: Pair<Float, Float>?,
    ): PoseFrame {
        val list = MutableList(PoseIndex.COUNT) { Landmark(0.5f, 0.5f, 0f, 0.05f) }
        list[PoseIndex.LEFT_SHOULDER] = Landmark(shoulder.first, shoulder.second, 0f, 0.9f)
        list[PoseIndex.RIGHT_SHOULDER] = Landmark(shoulder.first, shoulder.second, 0f, 0.9f)
        list[PoseIndex.LEFT_HIP] = Landmark(hip.first, hip.second, 0f, 0.9f)
        list[PoseIndex.RIGHT_HIP] = Landmark(hip.first, hip.second, 0f, 0.9f)
        if (ankle != null) {
            list[PoseIndex.LEFT_ANKLE] = Landmark(ankle.first, ankle.second, 0f, 0.9f)
            list[PoseIndex.RIGHT_ANKLE] = Landmark(ankle.first, ankle.second, 0f, 0.9f)
        }
        return PoseFrame(list, 0L)
    }

    @Test fun approachingScreenMidPrayerHoldsCountAndSelfHeals() {
        val guard = CameraContextGuard()
        val session = PrayerSession(Prayers.all.first { it.name == "Dhuhr" })

        val normalQiyam = poseFrame(0.5f to 0.22f, 0.5f to 0.50f, 0.5f to 0.84f)
        // Close-up torso crowding screen with ankles out of frame (user walking up to check rakats)
        val checkingCloseUp = poseFrame(0.5f to 0.14f, 0.5f to 0.72f, null)

        // Start upright and steady
        guard.onSensorSample(uprightSensor(1_000L))
        assertEquals(CameraGuardReason.CLEAR, guard.onPoseFrame(normalQiyam, 1_000L).reason)
        session.onFrame(normalQiyam, 1_000L)
        session.onFrame(normalQiyam, 1_800L)
        assertEquals(Posture.QIYAM, session.state.value.posture)

        // Manually credit 1 rakat to verify it is preserved during screen check
        session.adjust(+1)
        assertEquals(1, session.state.value.counter.completed)

        // User walks up close to check count -> CHECKING_SCREEN blocks counting & freezes stabilizer
        val approachState = guard.onPoseFrame(checkingCloseUp, 2_200L)
        assertEquals(CameraGuardReason.CHECKING_SCREEN, approachState.reason)
        assertTrue(approachState.isBlockingCounting)
        session.holdForContextGuard()
        assertEquals(1, session.state.value.counter.completed)
        assertEquals(Posture.UNKNOWN, session.state.value.posture)

        // User taps +1/-1 on HUD -> still held during interaction guard window
        val tappedState = guard.onUserInteracted(2_500L)
        assertEquals(CameraGuardReason.CHECKING_SCREEN, tappedState.reason)

        // 500ms after tapping, still settling
        assertEquals(CameraGuardReason.CHECKING_SCREEN, guard.onPoseFrame(normalQiyam, 3_000L).reason)

        // Once user returns to mat and settle window (>1500ms) elapses, guard self-heals to CLEAR
        val healed = guard.onPoseFrame(normalQiyam, 4_200L)
        assertEquals(CameraGuardReason.CLEAR, healed.reason)
        assertFalse(healed.isBlockingCounting)
        assertEquals(1, session.state.value.counter.completed)
    }

    @Test fun phoneBumpFlatAndCoveredWithPocketSuggestion() {
        val guard = CameraContextGuard()

        // Steady upright baseline
        assertEquals(CameraGuardReason.CLEAR, guard.onSensorSample(uprightSensor(1_000L)).reason)

        // Phone bumped / picked up -> PHONE_MOVING
        val bumped = guard.onSensorSample(uprightSensor(1_500L, gyro = Vec3(0.9f, 0f, 0f)))
        assertEquals(CameraGuardReason.PHONE_MOVING, bumped.reason)
        // Still settling 600ms later
        assertEquals(CameraGuardReason.PHONE_MOVING, guard.onSensorSample(uprightSensor(2_100L)).reason)
        // Settled after >1200ms
        assertEquals(CameraGuardReason.CLEAR, guard.onSensorSample(uprightSensor(2_900L)).reason)

        // Phone placed flat face-up -> PHONE_FLAT
        val flat = guard.onSensorSample(uprightSensor(4_500L, gravity = Vec3(0f, 0.2f, 9.8f)))
        // Wait past motion settle triggered by tilt jump
        assertEquals(CameraGuardReason.PHONE_FLAT, guard.onSensorSample(uprightSensor(6_000L, gravity = Vec3(0f, 0.2f, 9.8f))).reason)

        // Phone placed in pocket (proximity near + dark lux) for >= 3s -> SENSOR_COVERED + suggestPocketMode
        val coveredStart = guard.onSensorSample(uprightSensor(7_000L, proxNear = true, lux = 2f))
        assertEquals(CameraGuardReason.SENSOR_COVERED, coveredStart.reason)
        assertFalse(coveredStart.suggestPocketMode)

        val covered3s = guard.onSensorSample(uprightSensor(10_200L, proxNear = true, lux = 2f))
        assertEquals(CameraGuardReason.SENSOR_COVERED, covered3s.reason)
        assertTrue(covered3s.suggestPocketMode)
    }
}

class SensorFusionPostureClassifierTest {
    private val allCaps = SensorCapabilities(
        hasGravity = true,
        hasLinearAcceleration = true,
        hasGyroscope = true,
        hasRotationVector = true,
        hasProximity = true,
        hasLight = true,
        hasBarometer = true,
    )

    private fun gravityAtTilt(deg: Float, upsideDown: Boolean = false): Vec3 {
        val rad = deg * PI / 180.0
        val sign = if (upsideDown) -1f else 1f
        return Vec3(
            x = 0f,
            y = (9.81 * cos(rad)).toFloat() * sign,
            z = (9.81 * sin(rad)).toFloat(),
        )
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
        while (t <= startMs + durationMs) {
            val snap = snapshotAt(t)
            val raw = classifier.process(snap)
            val st = classifier.status
            session.onSensorPosture(raw, t, isSensorReady = st.isCalibrated && !st.isWalkingRejected)
            t += stepMs
        }
        return t
    }

    @Test fun chestPocketCountsTwoFullRakatsWithRuku() {
        val classifier = SensorFusionPostureClassifier(TrackingMode.POCKET_CHEST)
        val session = PrayerSession(Prayers.all.first { it.name == "Fajr" })
        var t = 1_000L

        // 2.2s upright calibration (Qiyam)
        t = feedWindow(classifier, session, t, 2_200L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), proximityNear = true, lightLux = 3f, capabilities = allCaps, timestampMs = ts)
        }
        assertTrue(classifier.status.isCalibrated)
        assertTrue(classifier.status.isPhoneEnclosed)

        // Hold Qiyam to arm Rakat 1
        t = feedWindow(classifier, session, t, 900L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
        }
        assertEquals(Posture.QIYAM, session.state.value.posture)

        repeat(2) { rakatIdx ->
            // Ruku (~75 deg)
            t = feedWindow(classifier, session, t, 1_300L) { ts ->
                SensorSnapshot(gravity = gravityAtTilt(75f), capabilities = allCaps, timestampMs = ts)
            }
            // Return upright Qiyam
            t = feedWindow(classifier, session, t, 1_300L) { ts ->
                SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
            }
            // Sajda 1 (~115 deg)
            t = feedWindow(classifier, session, t, 1_600L) { ts ->
                SensorSnapshot(gravity = gravityAtTilt(115f), capabilities = allCaps, timestampMs = ts)
            }
            // Jalsa (upright between sajdas)
            t = feedWindow(classifier, session, t, 1_400L) { ts ->
                SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
            }
            // Sajda 2 (~115 deg)
            t = feedWindow(classifier, session, t, 1_600L) { ts ->
                SensorSnapshot(gravity = gravityAtTilt(115f), capabilities = allCaps, timestampMs = ts)
            }
            // Rise upright with realistic vertical stand-up impulse -> completes rakat via Jalsa then arms Qiyam for next rakat
            val riseStartMs = t
            t = feedWindow(classifier, session, t, 2_600L) { ts ->
                val standPulse = if (ts - riseStartMs in 900L..1_300L) Vec3(0f, 1.45f, 0f) else Vec3()
                SensorSnapshot(
                    gravity = gravityAtTilt(0f),
                    linearAccel = standPulse,
                    capabilities = allCaps,
                    timestampMs = ts,
                )
            }
            assertEquals(rakatIdx + 1, session.state.value.counter.completed)
        }

        assertEquals(2, session.state.value.counter.completed)
        assertEquals(0, session.state.value.counter.rakatsWithoutRuku)
        assertEquals(MatchStatus.MATCHED, session.state.value.counter.match)
    }

    @Test fun chestPocketUpsideDownCalibrationAndWalkingRejection() {
        val classifier = SensorFusionPostureClassifier(TrackingMode.POCKET_CHEST)
        val session = PrayerSession(Prayers.all.first { it.name == "Fajr" })
        var t = 1_000L

        // Calibrate with phone upside-down in pocket (gravity.y = -9.81) + sea-level barometer baseline
        t = feedWindow(classifier, session, t, 2_200L) { ts ->
            SensorSnapshot(
                gravity = gravityAtTilt(0f, upsideDown = true),
                pressureHpa = 1013.00f,
                capabilities = allCaps,
                timestampMs = ts,
            )
        }
        assertTrue(classifier.status.isCalibrated)

        // Arm Qiyam
        t = feedWindow(classifier, session, t, 900L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f, upsideDown = true), capabilities = allCaps, timestampMs = ts)
        }

        // Simulate walking / fidgeting bursts with large linear acceleration & gyro -> must reject and count 0
        t = feedWindow(classifier, session, t, 2_000L) { ts ->
            SensorSnapshot(
                gravity = gravityAtTilt(115f, upsideDown = true),
                linearAccel = Vec3(0f, 3.8f, 1.5f),
                gyroscope = Vec3(2.8f, 0.6f, 0f),
                capabilities = allCaps,
                timestampMs = ts,
            )
        }
        assertTrue(classifier.status.isWalkingRejected)
        assertEquals(0, session.state.value.counter.completed)
        assertEquals(0, session.state.value.counter.sajdasInCurrent)

        // Brief 200ms tilt noise blip must not corrupt cycle state
        t = feedWindow(classifier, session, t, 900L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f, upsideDown = true), capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 200L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(115f, upsideDown = true), capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_200L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f, upsideDown = true), capabilities = allCaps, timestampMs = ts)
        }
        assertEquals(Posture.QIYAM, session.state.value.posture)

        // Now perform 1 clean rakat with barometer corroboration (88 deg + 0.08 hPa drop = 0.67m)
        t = feedWindow(classifier, session, t, 1_500L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(88f, upsideDown = true), pressureHpa = 1013.08f, capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_400L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f, upsideDown = true), pressureHpa = 1013.00f, capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 1_500L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(88f, upsideDown = true), pressureHpa = 1013.08f, capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 2_600L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f, upsideDown = true), pressureHpa = 1013.00f, capabilities = allCaps, timestampMs = ts)
        }
        assertEquals(1, session.state.value.counter.completed)
    }

    @Test fun trouserPocketCountsFullRakat() {
        val classifier = SensorFusionPostureClassifier(TrackingMode.POCKET_TROUSER)
        val session = PrayerSession(Prayers.all.first { it.name == "Fajr" })
        var t = 1_000L

        // Calibrate standing (thigh vertical)
        t = feedWindow(classifier, session, t, 2_200L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
        }
        t = feedWindow(classifier, session, t, 900L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
        }
        // Sajda 1 (thigh ~58 deg)
        t = feedWindow(classifier, session, t, 1_600L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(58f), capabilities = allCaps, timestampMs = ts)
        }
        // Jalsa (thigh horizontal ~90 deg)
        t = feedWindow(classifier, session, t, 1_400L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(90f), capabilities = allCaps, timestampMs = ts)
        }
        // Sajda 2 (thigh ~58 deg)
        t = feedWindow(classifier, session, t, 1_600L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(58f), capabilities = allCaps, timestampMs = ts)
        }
        // Stand back up directly to Qiyam -> completes rakat via Jalsa transition
        t = feedWindow(classifier, session, t, 2_400L) { ts ->
            SensorSnapshot(gravity = gravityAtTilt(0f), capabilities = allCaps, timestampMs = ts)
        }
        assertEquals(1, session.state.value.counter.completed)
    }

    @Test fun prayerMatCountsTwoProstrationsAndBlocksWhenTilted() {
        val classifier = SensorFusionPostureClassifier(TrackingMode.PRAYER_MAT)
        val session = PrayerSession(Prayers.all.first { it.name == "Fajr" })
        val flatG = Vec3(0f, 0.1f, 9.81f)
        val tiltedG = Vec3(0f, 8.5f, 4.5f)
        var t = 1_000L

        // Tilted phone must block counting even if proximity triggers
        t = feedWindow(classifier, session, t, 1_000L) { ts ->
            SensorSnapshot(gravity = tiltedG, proximityNear = true, capabilities = allCaps, timestampMs = ts)
        }
        assertFalse(classifier.status.isMatFlatAndStill)
        assertEquals(0, session.state.value.counter.sajdasInCurrent)

        // Place flat face-up on prayer mat -> arms Qiyam
        t = feedWindow(classifier, session, t, 1_200L) { ts ->
            SensorSnapshot(gravity = flatG, proximityNear = false, lightLux = 150f, capabilities = allCaps, timestampMs = ts)
        }
        assertTrue(classifier.status.isMatFlatAndStill)
        assertEquals(Posture.QIYAM, session.state.value.posture)

        // Sajda 1 over top of phone
        t = feedWindow(classifier, session, t, 1_400L) { ts ->
            SensorSnapshot(gravity = flatG, proximityNear = true, lightLux = 5f, capabilities = allCaps, timestampMs = ts)
        }
        // Jalsa clear
        t = feedWindow(classifier, session, t, 1_200L) { ts ->
            SensorSnapshot(gravity = flatG, proximityNear = false, lightLux = 150f, capabilities = allCaps, timestampMs = ts)
        }
        // Sajda 2 over top of phone
        t = feedWindow(classifier, session, t, 1_400L) { ts ->
            SensorSnapshot(gravity = flatG, proximityNear = true, lightLux = 5f, capabilities = allCaps, timestampMs = ts)
        }
        // Clear -> completes 1 rakat
        t = feedWindow(classifier, session, t, 2_200L) { ts ->
            SensorSnapshot(gravity = flatG, proximityNear = false, lightLux = 150f, capabilities = allCaps, timestampMs = ts)
        }
        assertEquals(1, session.state.value.counter.completed)
    }
}

class PocketEnclosureDetectorTest {
    private val caps = SensorCapabilities(
        hasGravity = true,
        hasLinearAcceleration = true,
        hasGyroscope = true,
        hasRotationVector = true,
        hasProximity = true,
        hasLight = true,
        hasBarometer = false,
    )

    @Test fun singleSignalNeverTriggersPocketDetection() {
        val detector = PocketEnclosureDetector()

        // 1. Only proximity near, but bright ambient light (>= 35 lux) -> vetoed
        val proxOnlyBright = detector.evaluate(
            SensorSnapshot(
                gravity = Vec3(0f, 9.7f, 1.2f),
                proximityNear = true,
                lightLux = 85f,
                capabilities = caps,
                timestampMs = 1_000L,
            )
        )
        assertFalse(proxOnlyBright.isInPocket, "Proximity alone in bright room must not claim in-pocket")

        // 2. Dark room, phone lying flat face-up on prayer mat/table -> vetoed even with proximity near
        val flatOnMatDark = detector.evaluate(
            SensorSnapshot(
                gravity = Vec3(0f, 0.2f, 9.8f),
                proximityNear = true,
                lightLux = 1f,
                capabilities = caps,
                timestampMs = 2_000L,
            )
        )
        assertFalse(flatOnMatDark.isInPocket, "Flat face-up phone on prayer mat must never claim in-pocket")

        // 3. Upright pocket angle only in bright room, proximity far -> false
        val uprightOpen = detector.evaluate(
            SensorSnapshot(
                gravity = Vec3(0f, 9.7f, 1.0f),
                proximityNear = false,
                lightLux = 140f,
                capabilities = caps,
                timestampMs = 3_000L,
            )
        )
        assertFalse(uprightOpen.isInPocket)
    }

    @Test fun multiSignalPocketInsertionConfirmsHighConfidence() {
        val detector = PocketEnclosureDetector()

        // Establish room ambient light baseline (~160 lux) while holding phone in hand
        detector.evaluate(
            SensorSnapshot(
                gravity = Vec3(0f, 8.8f, 4.3f),
                proximityNear = false,
                lightLux = 160f,
                capabilities = caps,
                timestampMs = 1_000L,
            )
        )

        // User slides phone into trouser pocket: handling motion spike -> dark drop + proximity near + pocket angle + body motion
        val inserted = detector.evaluate(
            SensorSnapshot(
                gravity = Vec3(0.4f, 9.5f, 2.0f),
                linearAccel = Vec3(0.2f, 1.5f, 0.3f),
                gyroscope = Vec3(0.8f, 0.1f, 0.1f),
                proximityNear = true,
                lightLux = 2f,
                capabilities = caps,
                timestampMs = 1_600L,
            )
        )
        assertTrue(inserted.isInPocket, "Multi-signal pocket insertion must confirm in-pocket")
        assertTrue(inserted.confidence >= 0.85f, "Confidence expected >= 0.85, was ${inserted.confidence}")
        assertTrue(inserted.matchedSignals.size >= 4)

        // Taking phone back out into bright room clears in-pocket immediately
        val removed = detector.evaluate(
            SensorSnapshot(
                gravity = Vec3(0f, 8.5f, 4.9f),
                proximityNear = false,
                lightLux = 150f,
                capabilities = caps,
                timestampMs = 4_000L,
            )
        )
        assertFalse(removed.isInPocket)
    }
}

class SensorHealthReportTest {
    @Test fun missingGravityBlocksPocketAndMatButNotCamera() {
        val noMotion = SensorHealthReport(
            gravity = SensorAvailabilityState.MISSING,
            linearAcceleration = SensorAvailabilityState.MISSING,
            gyroscope = SensorAvailabilityState.MISSING,
            rotationVector = SensorAvailabilityState.MISSING,
            proximity = SensorAvailabilityState.WORKING,
            light = SensorAvailabilityState.WORKING,
            barometer = SensorAvailabilityState.MISSING,
        )
        assertFalse(noMotion.isModeBlocked(TrackingMode.CAMERA))
        assertTrue(noMotion.warningForMode(TrackingMode.CAMERA) != null)
        assertTrue(noMotion.isModeBlocked(TrackingMode.POCKET_CHEST))
        assertTrue(noMotion.isModeBlocked(TrackingMode.POCKET_TROUSER))
        assertTrue(noMotion.isModeBlocked(TrackingMode.PRAYER_MAT))
        assertTrue(noMotion.warningForMode(TrackingMode.POCKET_TROUSER)!!.contains("missing", ignoreCase = true))
    }

    @Test fun prayerMatFallsBackToLightWhenProximityMissingAndBlocksWhenBothMissing() {
        val lightOnlyMat = SensorHealthReport(
            gravity = SensorAvailabilityState.FALLBACK,
            linearAcceleration = SensorAvailabilityState.FALLBACK,
            gyroscope = SensorAvailabilityState.MISSING,
            rotationVector = SensorAvailabilityState.MISSING,
            proximity = SensorAvailabilityState.MISSING,
            light = SensorAvailabilityState.WORKING,
            barometer = SensorAvailabilityState.MISSING,
        )
        assertFalse(lightOnlyMat.isModeBlocked(TrackingMode.PRAYER_MAT))
        assertTrue(lightOnlyMat.warningForMode(TrackingMode.PRAYER_MAT)!!.contains("Ambient Light", ignoreCase = true))

        val neitherProxNorLight = lightOnlyMat.copy(light = SensorAvailabilityState.MISSING)
        assertTrue(neitherProxNorLight.isModeBlocked(TrackingMode.PRAYER_MAT))
    }

    @Test fun stalledMotionSensorReportsNotReportingWarning() {
        val stalled = SensorHealthReport(
            gravity = SensorAvailabilityState.NOT_REPORTING,
            linearAcceleration = SensorAvailabilityState.NOT_REPORTING,
            gyroscope = SensorAvailabilityState.WORKING,
            rotationVector = SensorAvailabilityState.WORKING,
            proximity = SensorAvailabilityState.WORKING,
            light = SensorAvailabilityState.WORKING,
            barometer = SensorAvailabilityState.MISSING,
        )
        assertTrue(stalled.isModeBlocked(TrackingMode.POCKET_CHEST))
        assertTrue(stalled.warningForMode(TrackingMode.POCKET_CHEST)!!.contains("not reporting", ignoreCase = true))
    }
}

class SessionEventAndDebugLogTest {
    @Test fun sessionEmitsPostureChangedAndRakatCompletedInSensorAndSimulationModes() {
        val session = PrayerSession(Prayers.all.first { it.name == "Fajr" })
        val events = mutableListOf<SessionEvent>()
        session.onEvent = { events += it }

        // Drive a complete rakat via onSensorPosture (same pipeline as locked-screen Pocket Mode)
        var t = 1_000L
        fun holdSensor(p: Posture, holdMs: Long = 900L) {
            session.onSensorPosture(p, t, isSensorReady = true)
            session.onSensorPosture(p, t + holdMs, isSensorReady = true)
            t += holdMs + 100L
        }

        holdSensor(Posture.QIYAM)
        holdSensor(Posture.RUKU)
        holdSensor(Posture.QIYAM)
        holdSensor(Posture.SAJDA)
        holdSensor(Posture.JALSA)
        holdSensor(Posture.SAJDA)
        holdSensor(Posture.JALSA) // Completes Rakat 1

        val postureEvents = events.filterIsInstance<SessionEvent.PostureChanged>()
        val rakatEvents = events.filterIsInstance<SessionEvent.RakatCompleted>()
        assertTrue(postureEvents.any { it.current == Posture.QIYAM })
        assertTrue(postureEvents.any { it.current == Posture.RUKU })
        assertTrue(postureEvents.any { it.current == Posture.SAJDA })
        assertTrue(postureEvents.any { it.current == Posture.JALSA })
        assertEquals(1, rakatEvents.size)
        assertEquals(1, rakatEvents.first().completed)
        assertFalse(rakatEvents.first().reachedTarget)

        // Drive Rakat 2 via simulatePosture -> emits RakatCompleted(reachedTarget = true)
        session.simulatePosture(Posture.QIYAM, t)
        session.simulatePosture(Posture.RUKU, t + 1_000L)
        session.simulatePosture(Posture.QIYAM, t + 2_000L)
        session.simulatePosture(Posture.SAJDA, t + 3_000L)
        session.simulatePosture(Posture.JALSA, t + 4_500L)
        session.simulatePosture(Posture.SAJDA, t + 6_000L)
        session.simulatePosture(Posture.JALSA, t + 7_500L)

        val allRakats = events.filterIsInstance<SessionEvent.RakatCompleted>()
        assertEquals(2, allRakats.size)
        assertEquals(2, allRakats.last().completed)
        assertTrue(allRakats.last().reachedTarget)
    }

    @Test fun debugLogBufferDeduplicatesCapsAndClears() {
        val buf = SensorDebugLogBuffer(maxEntries = 3)
        buf.add("POSTURE", "QIYAM -> RUKU", 1_000L)
        // Duplicate within 400ms must be deduplicated
        buf.add("POSTURE", "QIYAM -> RUKU", 1_250L)
        assertEquals(1, buf.snapshot().size)

        // Same message after >= 400ms is allowed
        buf.add("POSTURE", "QIYAM -> RUKU", 1_500L)
        buf.add("RAKAT", "Rakat 1/2", 2_000L)
        buf.add("POCKET", "In Pocket 88%", 2_500L)

        val snap = buf.snapshot()
        assertEquals(3, snap.size, "Buffer must enforce maxEntries cap")
        assertEquals("POCKET", snap.first().category, "Newest entry must be first")
        assertEquals("POSTURE", snap.last().category)

        assertTrue(buf.clear().isEmpty())
        assertTrue(buf.snapshot().isEmpty())
    }

    @Test fun shortChartDayLabelExtractsMonthAndDayInsteadOfYear() {
        assertEquals("Dec 4", com.namazcounter.ui.shortChartDayLabel("Dec 4, 2026", "D1"))
        assertEquals("Nov 30", com.namazcounter.ui.shortChartDayLabel("Nov 30, 2026", "D2"))
        assertEquals("4", com.namazcounter.ui.shortChartDayLabel("December 04, 2026", "D3"))
        assertEquals("D4", com.namazcounter.ui.shortChartDayLabel("", "D4"))
    }
}

class SettingsLocalizationParityTest {
    @Test fun allSettingsStringsNonBlankAcrossFourLocales() {
        val locales = listOf(
            "en" to com.namazcounter.ui.EnglishStrings,
            "ur" to com.namazcounter.ui.UrduStrings,
            "hi" to com.namazcounter.ui.HindiStrings,
            "ar" to com.namazcounter.ui.ArabicStrings,
        )

        locales.forEach { (code, strings) ->
            val fields = listOf(
                "settingsTitle" to strings.settingsTitle,
                "settingsAppearanceSection" to strings.settingsAppearanceSection,
                "settingsAppearanceTitle" to strings.settingsAppearanceTitle,
                "settingsThemeDark" to strings.settingsThemeDark,
                "settingsThemeLight" to strings.settingsThemeLight,
                "settingsLanguageTitle" to strings.settingsLanguageTitle,
                "settingsSetupGuideTitle" to strings.settingsSetupGuideTitle,
                "settingsSetupGuideSubtitle" to strings.settingsSetupGuideSubtitle,
                "settingsOfflineGuarantee" to strings.settingsOfflineGuarantee,
                "settingsSyncedWatchCalibration" to strings.settingsSyncedWatchCalibration,
                "settingsExportHistoryTitle" to strings.settingsExportHistoryTitle,
                "settingsExportJson" to strings.settingsExportJson,
                "settingsExportCsv" to strings.settingsExportCsv,
                "settingsExportReady" to strings.settingsExportReady,
                "settingsExportGenerated" to strings.settingsExportGenerated,
                "settingsOptInDiagnosticsTitle" to strings.settingsOptInDiagnosticsTitle,
                "settingsOptInDiagnosticsDesc" to strings.settingsOptInDiagnosticsDesc,
                "settingsDeleteAllData" to strings.settingsDeleteAllData,
                "settingsDeleteAllConfirm" to strings.settingsDeleteAllConfirm,
                "settingsDeleteAllDone" to strings.settingsDeleteAllDone,
                "settingsDone" to strings.settingsDone,
                "openSettings" to strings.openSettings,
                "cameraDeniedHint" to strings.cameraDeniedHint,
                "watchSyncIosPlanned" to strings.watchSyncIosPlanned,
                "settingsRateApp" to strings.settingsRateApp,
                "settingsRateAppSubtitle" to strings.settingsRateAppSubtitle,
                "settingsCheckAppStoreUpdates" to strings.settingsCheckAppStoreUpdates,
                "settingsCheckAppStoreSubtitle" to strings.settingsCheckAppStoreSubtitle,
                "religiousAidTitle" to strings.religiousAidTitle,
                "religiousAidDisclaimer" to strings.religiousAidDisclaimer,
                // Dynamic Witr / Taraweeh & Multi-Set
                "witrDetailDynamic" to strings.witrDetailDynamic,
                "taraweehDetailDynamic" to strings.taraweehDetailDynamic,
                "taraweehSetBadge" to strings.taraweehSetBadge,
                "taraweehNextSetButton" to strings.taraweehNextSetButton,
                // Feedback Mode & Play Flexible Update
                "settingsFeedbackModeTitle" to strings.settingsFeedbackModeTitle,
                "settingsFeedbackVibrateChime" to strings.settingsFeedbackVibrateChime,
                "settingsFeedbackVibrateOnly" to strings.settingsFeedbackVibrateOnly,
                "settingsFeedbackSilent" to strings.settingsFeedbackSilent,
                "updateDownloadedPill" to strings.updateDownloadedPill,
                "updateRestartAction" to strings.updateRestartAction,
                // Onboarding Primary Mode Preference
                "onboardingPrimaryModeLabel" to strings.onboardingPrimaryModeLabel,
                "onboardingPrimaryWatch" to strings.onboardingPrimaryWatch,
                "onboardingPrimaryPhone" to strings.onboardingPrimaryPhone,
                // Watch Companion & Live Mirror
                "watchTitle" to strings.watchTitle,
                "watchCompanionTitle" to strings.watchCompanionTitle,
                "watchConnectedPrefix" to strings.watchConnectedPrefix,
                "watchOfflineReady" to strings.watchOfflineReady,
                "watchIosPhase8" to strings.watchIosPhase8,
                "watchLaunchPrefix" to strings.watchLaunchPrefix,
                "watchCalibrationCoachButton" to strings.watchCalibrationCoachButton,
                "watchLiveMirrorHeader" to strings.watchLiveMirrorHeader,
                "watchMirrorCountingIndependently" to strings.watchMirrorCountingIndependently,
                "watchPosturePrefix" to strings.watchPosturePrefix,
                "watchNotCalibrated" to strings.watchNotCalibrated,
                "watchSyncedSessionsCount" to strings.watchSyncedSessionsCount,
                // Review Modal
                "reviewModalTitle" to strings.reviewModalTitle,
                "reviewDetectedEdits" to strings.reviewDetectedEdits,
                "reviewRawUnchanged" to strings.reviewRawUnchanged,
                "reviewDiscard" to strings.reviewDiscard,
                "reviewSaveSession" to strings.reviewSaveSession,
                "reviewResumePrayer" to strings.reviewResumePrayer,
                // History Tab, Chart, Detail & Manual Entry
                "historySessionsStat" to strings.historySessionsStat,
                "historyTodayStat" to strings.historyTodayStat,
                "historyCompletedStat" to strings.historyCompletedStat,
                "historyAvgPerSession" to strings.historyAvgPerSession,
                "historyOfflineLog" to strings.historyOfflineLog,
                "historyLogButton" to strings.historyLogButton,
                "historyClearAll" to strings.historyClearAll,
                "historyConfirmClear" to strings.historyConfirmClear,
                "historyEmptyMessage" to strings.historyEmptyMessage,
                "historyDailyChartTitle" to strings.historyDailyChartTitle,
                "historyWeeklyChartTitle" to strings.historyWeeklyChartTitle,
                "historyDailyChip" to strings.historyDailyChip,
                "historyWeeklyChip" to strings.historyWeeklyChip,
                "historyThisWeek" to strings.historyThisWeek,
                "historyBadgeUncertain" to strings.historyBadgeUncertain,
                "historyBadgeAdjusted" to strings.historyBadgeAdjusted,
                "historyDetailFinalCount" to strings.historyDetailFinalCount,
                "historyDetailRawDetected" to strings.historyDetailRawDetected,
                "historyDetailSource" to strings.historyDetailSource,
                "historyDetailConfidence" to strings.historyDetailConfidence,
                "historyDetailMasbuqOffset" to strings.historyDetailMasbuqOffset,
                "historyDetailAuditTitle" to strings.historyDetailAuditTitle,
                "historyDetailNoEdits" to strings.historyDetailNoEdits,
                "historyDetailDelete" to strings.historyDetailDelete,
                "historyDetailClose" to strings.historyDetailClose,
                "historyDetailEditCount" to strings.historyDetailEditCount,
                "historyDetailSaveEdit" to strings.historyDetailSaveEdit,
                "manualEntryTitle" to strings.manualEntryTitle,
                "manualEntryCancel" to strings.manualEntryCancel,
                "manualEntrySave" to strings.manualEntrySave,
                "sourceManual" to strings.sourceManual,
                "sourceWatch" to strings.sourceWatch,
                "sourceCamera" to strings.sourceCamera,
                "sourceChest" to strings.sourceChest,
                "sourceTrouser" to strings.sourceTrouser,
                "sourceMat" to strings.sourceMat,
                // Calibration Coach
                "coachModalTitle" to strings.coachModalTitle,
                "coachSpeakPrompt" to strings.coachSpeakPrompt,
                "coachOpenOnWatch" to strings.coachOpenOnWatch,
                "coachAutoSpeak" to strings.coachAutoSpeak,
                "coachClose" to strings.coachClose,
                "coachNextPosture" to strings.coachNextPosture,
                "coachStep1Title" to strings.coachStep1Title,
                "coachStep1Prompt" to strings.coachStep1Prompt,
                "coachStep2Title" to strings.coachStep2Title,
                "coachStep2Prompt" to strings.coachStep2Prompt,
                "coachStep3Title" to strings.coachStep3Title,
                "coachStep3Prompt" to strings.coachStep3Prompt,
                "coachStep4Title" to strings.coachStep4Title,
                "coachStep4Prompt" to strings.coachStep4Prompt,
                "coachStep5Title" to strings.coachStep5Title,
                "coachStep5Prompt" to strings.coachStep5Prompt,
                "coachHoldSeconds" to strings.coachHoldSeconds,
                "coachTwoRakats" to strings.coachTwoRakats,
                // Sensor Mode Components, Debug Overlay & Camera Error
                "modeCameraShort" to strings.modeCameraShort,
                "modeChestShort" to strings.modeChestShort,
                "modeTrouserShort" to strings.modeTrouserShort,
                "modeMatShort" to strings.modeMatShort,
                "modeWatchShort" to strings.modeWatchShort,
                "modeHintWatch" to strings.modeHintWatch,
                "modeHintCamera" to strings.modeHintCamera,
                "modeHintChest" to strings.modeHintChest,
                "modeHintTrouser" to strings.modeHintTrouser,
                "modeHintMat" to strings.modeHintMat,
                "guardSwitchPocket" to strings.guardSwitchPocket,
                "sensorMatReady" to strings.sensorMatReady,
                "sensorPlaceFlat" to strings.sensorPlaceFlat,
                "sensorCalibrating" to strings.sensorCalibrating,
                "sensorMatDefaultHint" to strings.sensorMatDefaultHint,
                "sensorPocketDefaultHint" to strings.sensorPocketDefaultHint,
                "sensorActiveCount" to strings.sensorActiveCount,
                "sensorInPocketPct" to strings.sensorInPocketPct,
                "sensorPocketPct" to strings.sensorPocketPct,
                "sensorLockReady" to strings.sensorLockReady,
                "sensorFlatOk" to strings.sensorFlatOk,
                "sensorTiltFlat" to strings.sensorTiltFlat,
                "sensorRecalibrate" to strings.sensorRecalibrate,
                "sensorDebug" to strings.sensorDebug,
                "sensorShield" to strings.sensorShield,
                "pocketShieldActive" to strings.pocketShieldActive,
                "pocketHoldToUnlock" to strings.pocketHoldToUnlock,
                "pocketUnlocking" to strings.pocketUnlocking,
                "pocketToUnlock" to strings.pocketToUnlock,
                "sensorInspect" to strings.sensorInspect,
                "debugTitle" to strings.debugTitle,
                "debugClearLog" to strings.debugClearLog,
                "debugClose" to strings.debugClose,
                "cameraErrorTitle" to strings.cameraErrorTitle,
                "cameraErrorRetry" to strings.cameraErrorRetry,
                "sessionStatusScreenCheck" to strings.sessionStatusScreenCheck,
                "sessionStatusPhoneMoving" to strings.sessionStatusPhoneMoving,
                "sessionStatusPropUpright" to strings.sessionStatusPropUpright,
                "sessionStatusCovered" to strings.sessionStatusCovered,
                "sessionStatusMoving" to strings.sessionStatusMoving,
                "sessionStatusSensorsLive" to strings.sessionStatusSensorsLive,
                "sessionStatusCalibrating" to strings.sessionStatusCalibrating,
                "pickerRakatUnitShort" to strings.pickerRakatUnitShort,
                "pickerTaraweehSetPill" to strings.pickerTaraweehSetPill,
                "watchLastSyncedPrefix" to strings.watchLastSyncedPrefix,
                "historyWeekAgoShort" to strings.historyWeekAgoShort,
                "cameraInitErrorLifecycle" to strings.cameraInitErrorLifecycle,
                "cameraInitErrorModelMissing" to strings.cameraInitErrorModelMissing,
                "cameraInitErrorModelFailed" to strings.cameraInitErrorModelFailed,
                "cameraInitErrorCode" to strings.cameraInitErrorCode,
                "cameraInitErrorOpen" to strings.cameraInitErrorOpen,
                "debugSectionPocket" to strings.debugSectionPocket,
                "debugInPocketConfirmed" to strings.debugInPocketConfirmed,
                "debugNotInPocket" to strings.debugNotInPocket,
                "debugNoPocketSignals" to strings.debugNoPocketSignals,
                "debugSectionTelemetry" to strings.debugSectionTelemetry,
                "debugWaitingStream" to strings.debugWaitingStream,
                "debugLabelGravity" to strings.debugLabelGravity,
                "debugLabelLinearAccel" to strings.debugLabelLinearAccel,
                "debugLabelGyroscope" to strings.debugLabelGyroscope,
                "debugChipRotation" to strings.debugChipRotation,
                "debugChipProximity" to strings.debugChipProximity,
                "debugChipLight" to strings.debugChipLight,
                "debugChipBarometer" to strings.debugChipBarometer,
                "debugChipTiltDelta" to strings.debugChipTiltDelta,
                "debugChipCalib" to strings.debugChipCalib,
                "debugChipWalkFilter" to strings.debugChipWalkFilter,
                "debugChipCamGuard" to strings.debugChipCamGuard,
                "debugSectionHealth" to strings.debugSectionHealth,
                "debugSectionEventLog" to strings.debugSectionEventLog,
                "debugEmptyLogHint" to strings.debugEmptyLogHint,
                // Android 13+ Notification Permission Rationale
                "notificationPermissionHint" to strings.notificationPermissionHint,
                "notificationPermissionAllow" to strings.notificationPermissionAllow,
                // Camera Multi-Person Selection & Worshipper Lock
                "cameraSelectPersonPrompt" to strings.cameraSelectPersonPrompt,
                "cameraPersonLockedBadge" to strings.cameraPersonLockedBadge,
                "cameraSwitchPersonAction" to strings.cameraSwitchPersonAction,
                "cameraTargetLostHint" to strings.cameraTargetLostHint,
                "cameraPersonLabel" to strings.cameraPersonLabel,
            )

            fields.forEach { (key, value) ->
                assertTrue(value.isNotBlank(), "Locale '$code' has blank value for AppStrings.$key")
            }

            // Ensure format placeholders are intact across all 4 locales
            assertTrue(
                strings.settingsSyncedWatchCalibration.contains("%1") &&
                    strings.settingsSyncedWatchCalibration.contains("%2"),
                "Locale '$code' settingsSyncedWatchCalibration missing %1/%2 placeholders",
            )
            assertTrue(
                strings.settingsExportReady.contains("%1") &&
                    strings.settingsExportReady.contains("%2") &&
                    strings.settingsExportReady.contains("%3"),
                "Locale '$code' settingsExportReady missing %1/%2/%3 placeholders",
            )
            assertTrue(
                strings.settingsExportGenerated.contains("%1") &&
                    strings.settingsExportGenerated.contains("%2"),
                "Locale '$code' settingsExportGenerated missing %1/%2 placeholders",
            )
            assertTrue(
                strings.witrDetailDynamic.contains("%d"),
                "Locale '$code' witrDetailDynamic missing %d placeholder",
            )
            assertTrue(
                strings.taraweehDetailDynamic.contains("%d"),
                "Locale '$code' taraweehDetailDynamic missing %d placeholder",
            )
            assertTrue(
                strings.taraweehSetBadge.contains("%1") &&
                    strings.taraweehSetBadge.contains("%2"),
                "Locale '$code' taraweehSetBadge missing %1/%2 placeholders",
            )
            assertTrue(
                strings.reviewDetectedEdits.contains("%1") &&
                    strings.reviewDetectedEdits.contains("%2"),
                "Locale '$code' reviewDetectedEdits missing %1/%2 placeholders",
            )
            assertTrue(
                strings.watchSyncedSessionsCount.contains("%d"),
                "Locale '$code' watchSyncedSessionsCount missing %d placeholder",
            )
            assertTrue(
                strings.pickerTaraweehSetPill.contains("%d"),
                "Locale '$code' pickerTaraweehSetPill missing %d placeholder",
            )
            assertTrue(
                strings.historyWeekAgoShort.contains("%d"),
                "Locale '$code' historyWeekAgoShort missing %d placeholder",
            )
            assertTrue(
                strings.watchLastSyncedPrefix.contains("%1"),
                "Locale '$code' watchLastSyncedPrefix missing %1 placeholder",
            )
            assertTrue(
                strings.debugSectionHealth.contains("%1") && strings.debugSectionEventLog.contains("%1"),
                "Locale '$code' debug section titles missing %1 placeholder",
            )

            // Ensure non-English locales actually localized core Settings, Companion, Coach & Error labels
            if (code != "en") {
                assertTrue(strings.settingsTitle != com.namazcounter.ui.EnglishStrings.settingsTitle, "Locale '$code' settingsTitle not translated")
                assertTrue(strings.settingsLanguageTitle != com.namazcounter.ui.EnglishStrings.settingsLanguageTitle, "Locale '$code' settingsLanguageTitle not translated")
                assertTrue(strings.settingsSetupGuideTitle != com.namazcounter.ui.EnglishStrings.settingsSetupGuideTitle, "Locale '$code' settingsSetupGuideTitle not translated")
                assertTrue(strings.settingsDeleteAllData != com.namazcounter.ui.EnglishStrings.settingsDeleteAllData, "Locale '$code' settingsDeleteAllData not translated")
                assertTrue(strings.settingsDone != com.namazcounter.ui.EnglishStrings.settingsDone, "Locale '$code' settingsDone not translated")
                assertTrue(strings.openSettings != com.namazcounter.ui.EnglishStrings.openSettings, "Locale '$code' openSettings not translated")
                assertTrue(strings.settingsRateApp != com.namazcounter.ui.EnglishStrings.settingsRateApp, "Locale '$code' settingsRateApp not translated")
                assertTrue(strings.settingsCheckAppStoreUpdates != com.namazcounter.ui.EnglishStrings.settingsCheckAppStoreUpdates, "Locale '$code' settingsCheckAppStoreUpdates not translated")
                assertTrue(strings.settingsFeedbackModeTitle != com.namazcounter.ui.EnglishStrings.settingsFeedbackModeTitle, "Locale '$code' settingsFeedbackModeTitle not translated")
                assertTrue(strings.reviewModalTitle != com.namazcounter.ui.EnglishStrings.reviewModalTitle, "Locale '$code' reviewModalTitle not translated")
                assertTrue(strings.coachModalTitle != com.namazcounter.ui.EnglishStrings.coachModalTitle, "Locale '$code' coachModalTitle not translated")
                assertTrue(strings.cameraErrorTitle != com.namazcounter.ui.EnglishStrings.cameraErrorTitle, "Locale '$code' cameraErrorTitle not translated")
                assertTrue(strings.taraweehNextSetButton != com.namazcounter.ui.EnglishStrings.taraweehNextSetButton, "Locale '$code' taraweehNextSetButton not translated")
                assertTrue(strings.debugSectionPocket != com.namazcounter.ui.EnglishStrings.debugSectionPocket, "Locale '$code' debugSectionPocket not translated")
                assertTrue(strings.watchLastSyncedPrefix != com.namazcounter.ui.EnglishStrings.watchLastSyncedPrefix, "Locale '$code' watchLastSyncedPrefix not translated")
                assertTrue(strings.notificationPermissionHint != com.namazcounter.ui.EnglishStrings.notificationPermissionHint, "Locale '$code' notificationPermissionHint not translated")
                assertTrue(strings.notificationPermissionAllow != com.namazcounter.ui.EnglishStrings.notificationPermissionAllow, "Locale '$code' notificationPermissionAllow not translated")
                assertTrue(strings.cameraSelectPersonPrompt != com.namazcounter.ui.EnglishStrings.cameraSelectPersonPrompt, "Locale '$code' cameraSelectPersonPrompt not translated")
                assertTrue(strings.cameraPersonLockedBadge != com.namazcounter.ui.EnglishStrings.cameraPersonLockedBadge, "Locale '$code' cameraPersonLockedBadge not translated")
                assertTrue(strings.cameraSwitchPersonAction != com.namazcounter.ui.EnglishStrings.cameraSwitchPersonAction, "Locale '$code' cameraSwitchPersonAction not translated")
                assertTrue(strings.cameraTargetLostHint != com.namazcounter.ui.EnglishStrings.cameraTargetLostHint, "Locale '$code' cameraTargetLostHint not translated")
                assertTrue(strings.cameraPersonLabel != com.namazcounter.ui.EnglishStrings.cameraPersonLabel, "Locale '$code' cameraPersonLabel not translated")
            }
            assertTrue(
                strings.cameraPersonLabel.contains("%d"),
                "Locale '$code' cameraPersonLabel missing %d placeholder",
            )
        }
    }

    @Test fun taraweehSetNumberSuffixPreservedAcrossAllLocales() {
        val locales = listOf(
            "en" to com.namazcounter.ui.EnglishStrings,
            "ar" to com.namazcounter.ui.ArabicStrings,
            "hi" to com.namazcounter.ui.HindiStrings,
            "ur" to com.namazcounter.ui.UrduStrings,
        )
        locales.forEach { (code, strings) ->
            val fromWatchOrHistory = strings.getPrayerName("Taraweeh #3", "Taraweeh #3")
            assertEquals(
                "${strings.taraweehName} #3",
                fromWatchOrHistory,
                "Locale '$code' must preserve #3 set suffix for history/watch Taraweeh records",
            )
            val fromPhoneSession = strings.getPrayerName("taraweeh", "Taraweeh #2")
            assertEquals(
                "${strings.taraweehName} #2",
                fromPhoneSession,
                "Locale '$code' must preserve #2 set suffix when id == 'taraweeh'",
            )
            val plainTaraweeh = strings.getPrayerName("taraweeh", "Taraweeh")
            assertEquals(
                strings.taraweehName,
                plainTaraweeh,
                "Locale '$code' must not add spurious suffix for plain Taraweeh",
            )
        }
    }
}

class PhoneFeedbackPreferencesTest {
    @Test fun feedbackModePersistsAcrossReload() {
        val original = com.namazcounter.platform.PhoneFeedbackPreferences.mode.value
        try {
            com.namazcounter.platform.AppPreferences.setString("phone_feedback_mode", "")
            com.namazcounter.platform.PhoneFeedbackPreferences.reloadFromStorage()
            assertEquals(
                com.namazcounter.platform.FeedbackMode.VIBRATE_AND_CHIME,
                com.namazcounter.platform.PhoneFeedbackPreferences.mode.value,
            )

            com.namazcounter.platform.PhoneFeedbackPreferences.setMode(
                com.namazcounter.platform.FeedbackMode.VIBRATE_ONLY,
            )
            com.namazcounter.platform.PhoneFeedbackPreferences.reloadFromStorage()
            assertEquals(
                com.namazcounter.platform.FeedbackMode.VIBRATE_ONLY,
                com.namazcounter.platform.PhoneFeedbackPreferences.mode.value,
            )

            com.namazcounter.platform.PhoneFeedbackPreferences.setMode(
                com.namazcounter.platform.FeedbackMode.SILENT,
            )
            com.namazcounter.platform.PhoneFeedbackPreferences.reloadFromStorage()
            assertEquals(
                com.namazcounter.platform.FeedbackMode.SILENT,
                com.namazcounter.platform.PhoneFeedbackPreferences.mode.value,
            )
        } finally {
            com.namazcounter.platform.PhoneFeedbackPreferences.setMode(original)
        }
    }
}

class NotificationPermissionFallbackTest {
    @Test fun opensSettingsOnlyWhenRequestedOnceAndRationaleNotShown() {
        assertFalse(
            com.namazcounter.ui.shouldOpenNotificationSettingsInsteadOfPrompt(
                hasRequestedOnce = false,
                shouldShowRationale = false,
            ),
            "First-time request must use the system permission prompt",
        )
        assertFalse(
            com.namazcounter.ui.shouldOpenNotificationSettingsInsteadOfPrompt(
                hasRequestedOnce = false,
                shouldShowRationale = true,
            ),
            "Unrequested state with rationale must still use the system permission prompt",
        )
        assertFalse(
            com.namazcounter.ui.shouldOpenNotificationSettingsInsteadOfPrompt(
                hasRequestedOnce = true,
                shouldShowRationale = true,
            ),
            "After a single denial (shouldShowRationale == true), allow Android's second-chance system prompt",
        )
            assertTrue(
                com.namazcounter.ui.shouldOpenNotificationSettingsInsteadOfPrompt(
                    hasRequestedOnce = true,
                    shouldShowRationale = false,
                ),
                "After permanent denial (hasRequestedOnce && !shouldShowRationale), route directly to OS Notification Settings",
            )
    }
}

class OnboardingSlidesParityTest {
    @Test fun allEightOnboardingSlidesAndModeTagsLocalizedAcrossFourLocales() {
        assertEquals(
            8,
            com.namazcounter.ui.ONBOARDING_V2_PAGE_COUNT,
            "Onboarding must expose all 8 dedicated single-purpose slides (Precision, Posture, Camera, Pocket, Mat, Watch, Privacy, Quick Setup)",
        )
        assertFalse(
            com.namazcounter.ui.ONBOARDING_FINISH_FORCES_CAMERA_PROMPT,
            "Finishing onboarding on Slide 8 must NOT force a camera permission popup",
        )
        val locales = listOf(
            "en" to com.namazcounter.ui.EnglishStrings,
            "ar" to com.namazcounter.ui.ArabicStrings,
            "hi" to com.namazcounter.ui.HindiStrings,
            "ur" to com.namazcounter.ui.UrduStrings,
        )
        locales.forEach { (code, strings) ->
            val keys = listOf(
                "slide1Title" to strings.slide1Title,
                "slide2Title" to strings.slide2Title,
                "slide3Title" to strings.slide3Title,
                "slide3Tag1" to strings.slide3Tag1,
                "slide3Tag2" to strings.slide3Tag2,
                "onboardingPocketTitle" to strings.onboardingPocketTitle,
                "onboardingPocketDesc" to strings.onboardingPocketDesc,
                "onboardingPocketTag1" to strings.onboardingPocketTag1,
                "onboardingPocketTag2" to strings.onboardingPocketTag2,
                "onboardingMatTitle" to strings.onboardingMatTitle,
                "onboardingMatDesc" to strings.onboardingMatDesc,
                "onboardingMatTag1" to strings.onboardingMatTag1,
                "onboardingMatTag2" to strings.onboardingMatTag2,
                "onboardingModeWatch" to strings.onboardingModeWatch,
                "onboardingWatchTitle" to strings.onboardingWatchTitle,
                "onboardingWatchDesc" to strings.onboardingWatchDesc,
                "onboardingWatchTag1" to strings.onboardingWatchTag1,
                "onboardingWatchTag2" to strings.onboardingWatchTag2,
                "onboardingWatchBadgeCalibrated" to strings.onboardingWatchBadgeCalibrated,
                "onboardingWatchBadgeSynced" to strings.onboardingWatchBadgeSynced,
                "onboardingWatchFooterQiyam" to strings.onboardingWatchFooterQiyam,
                "onboardingWatchFooterRuku" to strings.onboardingWatchFooterRuku,
                "onboardingWatchFooterSajda" to strings.onboardingWatchFooterSajda,
                "onboardingWatchFooterJalsa" to strings.onboardingWatchFooterJalsa,
                "onboardingWatchFooterIncrement" to strings.onboardingWatchFooterIncrement,
                "onboardingPrivacyTitle" to strings.onboardingPrivacyTitle,
                "onboardingPrivacyDesc" to strings.onboardingPrivacyDesc,
                "slide4Title" to strings.slide4Title,
                "slide4Tag1" to strings.slide4Tag1,
                "slide4Tag2" to strings.slide4Tag2,
                "onboardingEyebrowSetup" to strings.onboardingEyebrowSetup,
                "onboardingSetupTitle" to strings.onboardingSetupTitle,
                "onboardingSetupDesc" to strings.onboardingSetupDesc,
                "onboardingPrimaryWatchHint" to strings.onboardingPrimaryWatchHint,
                "onboardingPrimaryPhoneHint" to strings.onboardingPrimaryPhoneHint,
                "onboardingWatchStatusStandby" to strings.onboardingWatchStatusStandby,
                "onboardingCameraOptionalTitle" to strings.onboardingCameraOptionalTitle,
                "onboardingCameraOptionalDesc" to strings.onboardingCameraOptionalDesc,
            )
            keys.forEach { (name, value) ->
                assertTrue(value.isNotBlank(), "Locale '$code' has blank onboarding field '$name'")
            }
            if (code != "en") {
                assertTrue(
                    strings.onboardingPocketTag1 != com.namazcounter.ui.EnglishStrings.onboardingPocketTag1,
                    "Locale '$code' onboardingPocketTag1 not translated",
                )
                assertTrue(
                    strings.onboardingMatTag1 != com.namazcounter.ui.EnglishStrings.onboardingMatTag1,
                    "Locale '$code' onboardingMatTag1 not translated",
                )
                assertTrue(
                    strings.onboardingWatchTitle != com.namazcounter.ui.EnglishStrings.onboardingWatchTitle,
                    "Locale '$code' onboardingWatchTitle not translated",
                )
                assertTrue(
                    strings.onboardingPrivacyTitle != com.namazcounter.ui.EnglishStrings.onboardingPrivacyTitle,
                    "Locale '$code' onboardingPrivacyTitle not translated",
                )
                assertTrue(
                    strings.onboardingSetupTitle != com.namazcounter.ui.EnglishStrings.onboardingSetupTitle,
                    "Locale '$code' onboardingSetupTitle not translated",
                )
                assertTrue(
                    strings.onboardingCameraOptionalDesc != com.namazcounter.ui.EnglishStrings.onboardingCameraOptionalDesc,
                    "Locale '$code' onboardingCameraOptionalDesc not translated",
                )
            }
        }
    }

    @Test fun setupSlidePersistsPrimaryDeviceAndFinishesCleanlyWithoutForcingCameraPrompt() {
        val original = com.namazcounter.ui.isOnboardingPrimaryWatchSelected()
        try {
            com.namazcounter.ui.persistOnboardingPrimaryDevice(true)
            assertTrue(com.namazcounter.ui.isOnboardingPrimaryWatchSelected())
            assertTrue(com.namazcounter.platform.AppPreferences.getBoolean("picker_watch_selected", false))

            com.namazcounter.ui.persistOnboardingPrimaryDevice(false)
            assertFalse(com.namazcounter.ui.isOnboardingPrimaryWatchSelected())
            assertFalse(com.namazcounter.platform.AppPreferences.getBoolean("picker_watch_selected", true))

            // Primary CTA advances on slides 0..6 and finishes directly on slide 7
            var nextTarget = -1
            var finishCount = 0
            com.namazcounter.ui.resolveOnboardingPrimaryAction(
                currentPage = 5,
                onNextPage = { nextTarget = it },
                onFinish = { finishCount++ },
            )
            assertEquals(6, nextTarget)
            assertEquals(0, finishCount)

            com.namazcounter.ui.resolveOnboardingPrimaryAction(
                currentPage = com.namazcounter.ui.ONBOARDING_V2_PAGE_COUNT - 1,
                onNextPage = { nextTarget = it },
                onFinish = { finishCount++ },
            )
            assertEquals(1, finishCount)
        } finally {
            com.namazcounter.ui.persistOnboardingPrimaryDevice(original)
        }
    }

    @Test fun setupSlideWatchSelectionRespectsPlatformSupportWithoutSelfRevertingOnIos() {
        // Android (watch supported): user can freely toggle between Phone and Wear OS Watch
        assertTrue(
            com.namazcounter.ui.resolveOnboardingPrimaryDeviceSelection(
                requestedWatch = true,
                isWatchSupported = true,
            ),
        )
        assertFalse(
            com.namazcounter.ui.resolveOnboardingPrimaryDeviceSelection(
                requestedWatch = false,
                isWatchSupported = true,
            ),
        )

        // iOS / unsupported platform: Watch chip is disabled and selection always resolves cleanly to Phone
        assertFalse(
            com.namazcounter.ui.resolveOnboardingPrimaryDeviceSelection(
                requestedWatch = true,
                isWatchSupported = false,
            ),
        )
        assertFalse(
            com.namazcounter.ui.resolveOnboardingPrimaryDeviceSelection(
                requestedWatch = false,
                isWatchSupported = false,
            ),
        )
    }
}

class CameraPersonOverlayGeometryTest {
    @Test fun aspectFillMappingRoundTripsPortraitAndLandscapeCenterCrop() {
        // Portrait 3:4 camera buffer on tall 9:20 viewport -> horizontal center crop
        val srcPortrait = 3f / 4f
        val viewPortrait = 9f / 20f
        val (vxP, vyP) = com.namazcounter.ui.mapSensorToViewport(0.35f, 0.42f, srcPortrait, viewPortrait)
        // scaleX = 0.75 / 0.45 = 1.6667 -> vx = (0.35 - 0.5) * 1.6667 + 0.5 = 0.25
        assertEquals(0.25f, vxP, 0.002f)
        assertEquals(0.42f, vyP, 0.001f)
        val (sxP, syP) = com.namazcounter.ui.mapViewportToSensor(vxP, vyP, srcPortrait, viewPortrait)
        assertEquals(0.35f, sxP, 0.002f)
        assertEquals(0.42f, syP, 0.001f)

        // Landscape 4:3 camera buffer on wide 20:9 viewport -> vertical center crop
        val srcLandscape = 4f / 3f
        val viewLandscape = 20f / 9f
        val (vxL, vyL) = com.namazcounter.ui.mapSensorToViewport(0.60f, 0.65f, srcLandscape, viewLandscape)
        // scaleY = (20/9)/(4/3) = 1.6667 -> vy = (0.65 - 0.5) * 1.6667 + 0.5 = 0.75
        assertEquals(0.60f, vxL, 0.001f)
        assertEquals(0.75f, vyL, 0.002f)
        val (sxL, syL) = com.namazcounter.ui.mapViewportToSensor(vxL, vyL, srcLandscape, viewLandscape)
        assertEquals(0.60f, sxL, 0.001f)
        assertEquals(0.65f, syL, 0.002f)

        // Null aspect ratio falls back to clean identity
        val (vxId, vyId) = com.namazcounter.ui.mapSensorToViewport(0.22f, 0.81f, null, viewPortrait)
        assertEquals(0.22f, vxId, 0.0001f)
        assertEquals(0.81f, vyId, 0.0001f)
    }

    @Test fun badgeClampingRespectsHighDpiPortraitAndCompactLandscapeLtrRtlAndAntiCollision() {
        // 1. High-DPI (3x) portrait phone (1080x2400 px): verify top & bottom HUD safe clamping
        val density = 3f
        val badgeW = 108f * density // 324 px
        val badgeH = 48f * density  // 144 px
        val gap = 6f * density      // 18 px
        val portraitMinY = 72f + 128f * density // safeTop 72px + 128dp = 456 px
        val portraitMaxY = 2400f - 96f - 250f * density - badgeH // 2400 - 96 - 750 - 144 = 1410 px
        val portraitOffsets = com.namazcounter.ui.computePersonBadgeOffsetsPx(
            viewportAnchors = listOf(0.50f to 0.02f, 0.50f to 0.98f),
            viewportWidthPx = 1080f,
            viewportHeightPx = 2400f,
            badgeWidthPx = badgeW,
            badgeHeightPx = badgeH,
            minXPx = 24f,
            maxXPx = 1080f - badgeW - 24f,
            minYPx = portraitMinY,
            maxYPx = portraitMaxY,
            verticalGapPx = gap,
        )
        assertEquals(portraitMinY.toInt(), portraitOffsets[0].y)
        assertEquals(portraitMaxY.toInt(), portraitOffsets[1].y)

        // 2. Compact landscape LTR (2400x1080 px) with right HUD rail reserve (276dp = 828px)
        val railPx = 276f * density
        val ltrMaxX = 2400f - railPx - badgeW - 24f
        val ltrOffsets = com.namazcounter.ui.computePersonBadgeOffsetsPx(
            viewportAnchors = listOf(0.95f to 0.45f),
            viewportWidthPx = 2400f,
            viewportHeightPx = 1080f,
            badgeWidthPx = badgeW,
            badgeHeightPx = badgeH,
            minXPx = 24f,
            maxXPx = ltrMaxX,
            minYPx = 108f * density,
            maxYPx = 1080f - 12f * density - badgeH,
            verticalGapPx = gap,
        )
        assertTrue(ltrOffsets[0].x + badgeW <= 2400f - railPx, "LTR badge must never slide under right HUD rail")

        // 3. Compact landscape RTL (2400x1080 px) with left HUD rail reserve (276dp = 828px)
        val rtlMinX = railPx + 24f
        val rtlOffsets = com.namazcounter.ui.computePersonBadgeOffsetsPx(
            viewportAnchors = listOf(0.05f to 0.45f),
            viewportWidthPx = 2400f,
            viewportHeightPx = 1080f,
            badgeWidthPx = badgeW,
            badgeHeightPx = badgeH,
            minXPx = rtlMinX,
            maxXPx = 2400f - badgeW - 24f,
            minYPx = 108f * density,
            maxYPx = 1080f - 12f * density - badgeH,
            verticalGapPx = gap,
        )
        assertTrue(rtlOffsets[0].x >= railPx, "RTL badge must never slide under left HUD rail")

        // 4. Side-by-side close people (same Y, close X) must vertically anti-collide by >= badgeH + gap
        val crowded = com.namazcounter.ui.computePersonBadgeOffsetsPx(
            viewportAnchors = listOf(0.45f to 0.40f, 0.52f to 0.40f),
            viewportWidthPx = 1080f,
            viewportHeightPx = 2400f,
            badgeWidthPx = badgeW,
            badgeHeightPx = badgeH,
            minXPx = 24f,
            maxXPx = 1080f - badgeW - 24f,
            minYPx = portraitMinY,
            maxYPx = portraitMaxY,
            verticalGapPx = gap,
        )
        val verticalSeparation = kotlin.math.abs(crowded[1].y - crowded[0].y)
        assertTrue(
            verticalSeparation >= (badgeH + gap - 1f),
            "Adjacent overlapping badges must separate vertically (got $verticalSeparation px, need >= ${badgeH + gap})",
        )
    }

    @Test fun sahwPromotionKeyDeduplicatesAcrossReviewModalResumeAndReopen() {
        val ts1 = 1_750_000_050_000L
        val ts2 = 1_750_000_090_000L
        val key0 = com.namazcounter.ui.sahwPromotionReasonKey(entryIndex = 2, timestampMs = ts1)
        assertFalse(com.namazcounter.ui.isSahwEntryPromoted(emptyList(), entryIndex = 2, timestampMs = ts1))

        val correctionsAfterResume = listOf(
            com.namazcounter.domain.CorrectionEvent(
                eventId = "sess_1_corr_1",
                sessionId = "sess_1",
                timestampMs = ts1 + 500L,
                deltaRakats = +1,
                previousCompleted = 2,
                newCompleted = 3,
                reason = key0,
            )
        )
        // Reopening the modal with persisted corrections must keep entry 2 marked promoted
        assertTrue(com.namazcounter.ui.isSahwEntryPromoted(correctionsAfterResume, entryIndex = 2, timestampMs = ts1))
        // A distinct Sahw entry at a different index/timestamp remains promotable
        assertFalse(com.namazcounter.ui.isSahwEntryPromoted(correctionsAfterResume, entryIndex = 4, timestampMs = ts2))
    }
}





