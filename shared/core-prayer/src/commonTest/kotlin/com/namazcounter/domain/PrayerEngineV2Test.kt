package com.namazcounter.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PrayerEngineV2Test {

    private fun holdLabel(
        engine: PrayerRecognitionEngine,
        label: PostureLabel,
        startMs: Long,
        durationMs: Long = 1000L,
        stepMs: Long = 200L,
    ): Pair<EngineStepResult, Long> {
        var t = startMs
        var last = engine.stepPosture(label, t)
        val endMs = startMs + durationMs
        while (t < endMs) {
            t += stepMs
            last = engine.stepPosture(label, t)
        }
        return last to (t + stepMs)
    }

    @Test
    fun completesFullTwoRakatFajrSessionUsingV2Labels() {
        val fajr = Prayers.all.first { it.id == "fajr_fard" }
        val engine = PrayerRecognitionEngine(
            SessionConfig(
                prayer = fajr,
                captureSource = CaptureSource.WATCH_WRIST,
                handStyle = PrayerHandStyle.FOLDED_CHEST,
            )
        )

        var t = 1_000L
        var completedEvents = 0

        repeat(2) {
            val (_, t1) = holdLabel(engine, PostureLabel.QIYAM, t)
            val (_, t2) = holdLabel(engine, PostureLabel.RUKU, t1)
            val (_, t3) = holdLabel(engine, PostureLabel.ITIDAL, t2)
            val (_, t4) = holdLabel(engine, PostureLabel.SAJDA, t3)
            val (_, t5) = holdLabel(engine, PostureLabel.JALSA, t4)
            val (_, t6) = holdLabel(engine, PostureLabel.SAJDA, t5)
            // Rising to Jalsa (Rakat 1) / Tashahhud (Rakat 2) completes the rakat cleanly
            val riseLabel = if (it == 1) PostureLabel.TASHAHHUD else PostureLabel.JALSA
            val endStep = holdLabel(engine, riseLabel, t6)
            if (engine.currentSnapshot.counter.completed > completedEvents) {
                completedEvents = engine.currentSnapshot.counter.completed
            }
            t = endStep.second
        }

        val result = engine.finish(endedAtMs = t)
        assertEquals(2, completedEvents)
        assertEquals(2, result.completedRakats)
        assertEquals(2, result.targetRakats)
        assertEquals(0, result.missedRukuCount)
        assertEquals(CaptureSource.WATCH_WRIST, result.captureSource)
        assertTrue(result.reachedTarget)
        assertTrue(result.durationMs > 0L)
    }

    @Test
    fun gapAndGuardBlockingPreserveCompletedRakatsWithoutFalseTriggers() {
        val fajr = Prayers.all.first { it.id == "fajr_fard" }
        val engine = PrayerRecognitionEngine(
            SessionConfig(
                prayer = fajr,
                captureSource = CaptureSource.CAMERA,
                maxSensorGapMs = 1500L,
            )
        )

        // Start with 1 completed rakat via Masbuq / manual setup
        engine.startFrom(2)
        assertEquals(1, engine.currentSnapshot.counter.completed)

        // Establish Qiyam then experience a 3-second sensor gap mid-Sajda candidate
        val (_, t1) = holdLabel(engine, PostureLabel.QIYAM, 1_000L)
        engine.stepPosture(PostureLabel.SAJDA, t1)
        val afterGap = engine.stepPosture(PostureLabel.SAJDA, t1 + 3_000L)
        assertTrue(afterGap.snapshot.gapDetected)
        // Hold timer was reset by gap, so Sajda should NOT immediately become stable on the gap sample
        assertEquals(Posture.UNKNOWN, afterGap.snapshot.uiPosture)
        assertEquals(1, afterGap.snapshot.counter.completed)

        // Guard blocking freezes transitions while preserving count
        val blocked = engine.stepPosture(PostureLabel.RUKU, t1 + 3_200L, guardBlocking = true)
        assertTrue(blocked.snapshot.guardBlocking)
        assertEquals(Posture.UNKNOWN, blocked.snapshot.uiPosture)
        assertEquals(1, blocked.snapshot.counter.completed)

        // Out-of-order timestamp is safely ignored
        val outOfOrder = engine.stepPosture(PostureLabel.SAJDA, t1 + 2_000L)
        assertFalse(outOfOrder.postureChanged)
        assertEquals(1, outOfOrder.snapshot.counter.completed)

        // Manual adjust & reset
        engine.adjust(+1)
        assertEquals(2, engine.currentSnapshot.counter.completed)
        engine.reset()
        assertEquals(0, engine.currentSnapshot.counter.completed)
    }

    @Test
    fun preservesGranularStableLabelDuringGraceWindow() {
        val fajr = Prayers.all.first { it.id == "fajr_fard" }
        val engine = PrayerRecognitionEngine(
            SessionConfig(prayer = fajr, captureSource = CaptureSource.WATCH_WRIST, graceMs = 1200L)
        )

        val (settled, nextMs) = holdLabel(engine, PostureLabel.TASHAHHUD, 1_000L)
        assertEquals(PostureLabel.TASHAHHUD, settled.snapshot.stableLabel)
        assertEquals(Posture.JALSA, settled.snapshot.uiPosture)

        // A transient UNKNOWN frame within graceMs must NOT downgrade TASHAHHUD -> JALSA
        val duringGrace = engine.stepPosture(PostureLabel.UNKNOWN, nextMs)
        assertEquals(Posture.JALSA, duringGrace.snapshot.uiPosture)
        assertEquals(PostureLabel.TASHAHHUD, duringGrace.snapshot.stableLabel)
    }
}
