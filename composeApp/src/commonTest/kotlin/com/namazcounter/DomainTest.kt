package com.namazcounter

import com.namazcounter.domain.CounterState
import com.namazcounter.domain.MatchStatus
import com.namazcounter.domain.Phase
import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PersonFittingDetector
import com.namazcounter.domain.Posture
import com.namazcounter.domain.PostureClassifier
import com.namazcounter.domain.PostureStabilizer
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.PoseIndex
import com.namazcounter.domain.PrayerSession
import com.namazcounter.domain.Prayers
import com.namazcounter.domain.RakatCounter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
