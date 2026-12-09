package com.namazcounter.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MovementGraphAndFalsePositiveTest {

    @Test
    fun midSajdaGlitchHealsCleanlyWithoutDoubleCountOrFalseMissedSujoodWarning() {
        val fajr = Prayers.all.first { it.id == "fajr_fard" }
        val engine = DefaultPrayerRecognitionEngine(
            SessionConfig(
                prayer = fajr,
                captureSource = CaptureSource.CAMERA,
                minHoldMs = 600L,
                graceMs = 1_200L,
            ),
        )

        var t = 1_000L
        fun hold(label: PostureLabel, durationMs: Long, confidence: Float = 0.95f) {
            val end = t + durationMs
            while (t <= end) {
                engine.stepPosture(label, t, confidence = confidence)
                t += 100L
            }
        }

        // Qiyam -> Ruku -> Qawmah -> Sajda 1
        hold(PostureLabel.QIYAM, 1_000L)
        hold(PostureLabel.RUKU, 1_000L)
        hold(PostureLabel.QIYAM, 1_000L)
        hold(PostureLabel.SAJDA, 1_200L)
        assertEquals(1, engine.currentSnapshot.counter.sajdasInCurrent)

        // Inject 350ms mid-Sajda occlusion + noisy low-confidence JALSA glitch -> MUST heal into Sajda 1!
        hold(PostureLabel.UNKNOWN, 150L, confidence = 0f)
        hold(PostureLabel.JALSA, 200L, confidence = 0.25f)
        hold(PostureLabel.SAJDA, 900L, confidence = 0.95f)

        assertEquals(1, engine.currentSnapshot.counter.sajdasInCurrent, "Glitch must NOT double-count Sajda 1 as Sajda 2")
        assertEquals(0, engine.currentSnapshot.counter.missedSujoodWarnings)
        assertTrue(engine.adaptiveTempo.glitchesHealed >= 1)

        // Complete genuine Jalsa -> Sajda 2 -> Jalsa -> completes exactly 1 rakat
        hold(PostureLabel.JALSA, 1_000L)
        hold(PostureLabel.SAJDA, 1_200L)
        hold(PostureLabel.JALSA, 1_000L)

        assertEquals(1, engine.currentSnapshot.counter.completed)
        assertEquals(0, engine.currentSnapshot.counter.missedSujoodWarnings)
        assertEquals(CounterConfidence.HIGH, engine.currentSnapshot.counter.confidence)
    }

    @Test
    fun watchTakbirQunootAndWatchCheckHandRaisesCountZeroRakats() {
        val anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)
        val engine = WatchPrayerRecognitionEngine(
            config = SessionConfig(
                prayer = Prayers.all.first { it.id == "dhuhr_fard" },
                captureSource = CaptureSource.WATCH_WRIST,
                handStyle = PrayerHandStyle.FOLDED_CHEST,
                minHoldMs = 600L,
                graceMs = 1_200L,
            ),
            anchors = anchors,
        )

        var t = 1_000L
        fun feedVec(vec: Vec3, durationMs: Long, ax: Float = 0f, ay: Float = 0f, az: Float = 0f, wx: Float = 0f) {
            val end = t + durationMs
            while (t <= end) {
                engine.processSample(
                    gx = vec.x * 9.81f, gy = vec.y * 9.81f, gz = vec.z * 9.81f,
                    ax = ax, ay = ay, az = az, wx = wx, wy = 0f, wz = 0f, nowMs = t,
                )
                t += 40L
            }
        }

        // Stand in Qiyam
        feedVec(anchors.qiyam, 2_000L)
        // Perform 3 Takbir / Qunoot hand raises & watch-checks (raised arm / tilted wrist with motion, then back to Qiyam)
        val raisedHands = Vec3(-0.10f, 0.45f, 0.88f).normalized()
        repeat(3) {
            feedVec(raisedHands, 900L, ax = 0.6f, ay = 0.9f, wx = 1.6f)
            feedVec(anchors.qiyam, 2_000L)
        }
        assertEquals(0, engine.currentSnapshot.counter.completed)
        assertEquals(0, engine.currentSnapshot.counter.sajdasInCurrent)
        assertFalse(engine.currentSnapshot.counter.rukuSeenInCurrent)
    }

    @Test
    fun fastPrayerAndSlowTaraweehWitrQunootCountAccurately() {
        val fajr = Prayers.all.first { it.id == "fajr_fard" }

        // 1. Fast prayer (~20s per rakat)
        val fastEngine = DefaultPrayerRecognitionEngine(
            SessionConfig(prayer = fajr, captureSource = CaptureSource.CAMERA, maxSensorGapMs = 5_000L),
        )
        var t = 0L
        fun stepFast(label: PostureLabel, holdMs: Long) {
            val end = t + holdMs
            while (t <= end) {
                fastEngine.stepPosture(label, t)
                t += 200L
            }
        }
        repeat(2) {
            stepFast(PostureLabel.QIYAM, 6_000L)
            stepFast(PostureLabel.RUKU, 2_000L)
            stepFast(PostureLabel.QIYAM, 1_500L)
            stepFast(PostureLabel.SAJDA, 2_500L)
            stepFast(PostureLabel.JALSA, 1_500L)
            stepFast(PostureLabel.SAJDA, 2_500L)
            stepFast(PostureLabel.JALSA, 2_000L)
        }
        assertEquals(2, fastEngine.currentSnapshot.counter.completed)
        assertEquals(0, fastEngine.currentSnapshot.counter.rakatsWithoutRuku)

        // 2. Slow Taraweeh / Witr prayer with 35s Qiyam + 30s Qunoot standing after Ruku (ruku expires after 25s
        // per safety guard, yet complete 2 Sajdas + Jalsa still cleanly completes the Witr rakat!)
        val slowEngine = DefaultPrayerRecognitionEngine(
            SessionConfig(prayer = fajr, captureSource = CaptureSource.CAMERA, maxSensorGapMs = 5_000L),
        )
        var ts = 0L
        fun stepSlow(label: PostureLabel, holdMs: Long) {
            val end = ts + holdMs
            while (ts <= end) {
                slowEngine.stepPosture(label, ts)
                ts += 500L
            }
        }
        stepSlow(PostureLabel.QIYAM, 35_000L)
        stepSlow(PostureLabel.RUKU, 5_000L)
        stepSlow(PostureLabel.QIYAM, 30_000L) // Long Witr Qunoot standing (> 25s)
        stepSlow(PostureLabel.SAJDA, 5_000L)
        stepSlow(PostureLabel.JALSA, 3_000L)
        stepSlow(PostureLabel.SAJDA, 5_000L)
        stepSlow(PostureLabel.JALSA, 4_000L)
        assertEquals(1, slowEngine.currentSnapshot.counter.completed)
        assertTrue(slowEngine.currentSnapshot.counter.inTashahhudLock, "4s post-Sajda 2 Jalsa must lock Tashahhud")
    }

    @Test
    fun standingFromJalsaOrSajdaDirectlyIntoRukuRecoversWithoutDeadlockInEngineV2() {
        val dhuhr = Prayers.all.first { it.id == "dhuhr_fard" }
        val engine = DefaultPrayerRecognitionEngine(
            SessionConfig(
                prayer = dhuhr,
                captureSource = CaptureSource.CAMERA,
                minHoldMs = 600L,
                graceMs = 1_200L,
            ),
        )

        var t = 1_000L
        fun hold(label: PostureLabel, durationMs: Long, confidence: Float = 0.95f) {
            val end = t + durationMs
            while (t <= end) {
                engine.stepPosture(label, t, confidence = confidence)
                t += 100L
            }
        }

        // Complete Rakat 1 and sit in Jalsa / Tashahhud
        hold(PostureLabel.QIYAM, 1_000L)
        hold(PostureLabel.RUKU, 1_000L)
        hold(PostureLabel.QIYAM, 1_000L)
        hold(PostureLabel.SAJDA, 1_200L)
        hold(PostureLabel.JALSA, 1_000L)
        hold(PostureLabel.SAJDA, 1_200L)
        hold(PostureLabel.JALSA, 2_000L)
        assertEquals(1, engine.currentSnapshot.counter.completed)
        assertEquals(PostureLabel.JALSA, engine.currentSnapshot.stableLabel)

        // Stand from Jalsa straight into Ruku (missed 600ms Qiyam hold) -> MUST recover via inferred Qiyam bridge!
        hold(PostureLabel.RUKU, 1_200L)
        assertEquals(PostureLabel.RUKU, engine.currentSnapshot.stableLabel, "JALSA -> RUKU must not deadlock at JALSA")
        assertTrue(engine.currentSnapshot.counter.rukuSeenInCurrent)
        hold(PostureLabel.SAJDA, 1_200L)
        hold(PostureLabel.JALSA, 1_000L)
        hold(PostureLabel.SAJDA, 1_200L)
        assertEquals(2, engine.currentSnapshot.counter.sajdasInCurrent, "Sajda 2 of Rakat 2 must be active after JALSA -> RUKU recovery")

        // Now go from SAJDA 2 straight into RUKU (fast rise without 600ms Qiyam hold) -> after the
        // ~550ms mid-Sajda glitch heal window + 600ms stabilizer hold, inferred Qiyam bridge MUST
        // end Sajda 2 (completing Rakat 2) AND enter Ruku for Rakat 3 without deadlocking at SAJDA!
        hold(PostureLabel.RUKU, 1_500L)
        assertEquals(2, engine.currentSnapshot.counter.completed, "Rakat 2 must complete when SAJDA 2 exits via inferred Qiyam bridge into RUKU")
        assertEquals(PostureLabel.RUKU, engine.currentSnapshot.stableLabel, "SAJDA -> RUKU must not deadlock at SAJDA")
        assertTrue(engine.currentSnapshot.counter.rukuSeenInCurrent)
        hold(PostureLabel.SAJDA, 1_200L)
        hold(PostureLabel.JALSA, 1_000L)
        hold(PostureLabel.SAJDA, 1_200L)
        hold(PostureLabel.QIYAM, 1_000L)
        assertEquals(3, engine.currentSnapshot.counter.completed, "Rakat 3 must complete after SAJDA -> RUKU recovery")
        assertEquals(0, engine.currentSnapshot.counter.rakatsWithoutRuku)
    }

    @Test
    fun watchEngineRecoversFromJalsaStraightIntoRukuWithoutDeadlock() {
        val anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)
        val engine = WatchPrayerRecognitionEngine(
            config = SessionConfig(
                prayer = Prayers.all.first { it.id == "dhuhr_fard" },
                captureSource = CaptureSource.WATCH_WRIST,
                handStyle = PrayerHandStyle.FOLDED_CHEST,
                minHoldMs = 600L,
                graceMs = 1_200L,
            ),
            anchors = anchors,
        )

        var t = 1_000L
        fun holdVec(vec: Vec3, durationMs: Long) {
            val end = t + durationMs
            while (t <= end) {
                engine.processSample(
                    gx = vec.x * 9.81f, gy = vec.y * 9.81f, gz = vec.z * 9.81f,
                    ax = 0f, ay = 0f, az = 0f, wx = 0f, wy = 0f, wz = 0f, nowMs = t,
                )
                t += 40L
            }
        }

        // Complete Rakat 1 and hold Jalsa
        holdVec(anchors.qiyam, 1_200L)
        holdVec(anchors.ruku, 1_200L)
        holdVec(anchors.qiyam, 1_000L)
        holdVec(anchors.sajda, 1_400L)
        holdVec(anchors.jalsa, 1_200L)
        holdVec(anchors.sajda, 1_400L)
        holdVec(anchors.jalsa, 1_600L)
        assertEquals(1, engine.currentSnapshot.counter.completed)
        assertEquals(PostureLabel.JALSA, engine.currentSnapshot.stableLabel)

        // Transition straight from Jalsa to Ruku without holding Qiyam for 600ms
        holdVec(anchors.ruku, 1_400L)
        assertEquals(PostureLabel.RUKU, engine.currentSnapshot.stableLabel, "Watch JALSA -> RUKU must not deadlock")
        holdVec(anchors.sajda, 1_400L)
        holdVec(anchors.jalsa, 1_200L)
        holdVec(anchors.sajda, 1_400L)
        holdVec(anchors.qiyam, 1_200L)
        assertEquals(2, engine.currentSnapshot.counter.completed, "Watch must complete Rakat 2 cleanly after JALSA -> RUKU")
    }

    @Test
    fun sharedGraphBridgeHelperAdvancesJalsaAndSajdaToRukuWithExactObservedRakats() {
        val counter = RakatCounter(target = 4)
        val graph = PostureMovementGraph()
        var prev = Posture.UNKNOWN
        var t = 1_000L

        fun step(next: Posture): CounterState {
            val res = advanceCounterWithMovementGraph(
                counter = counter,
                movementGraph = graph,
                prevUiPosture = prev,
                stableUiPosture = next,
                prevCompleted = counter.state.completed,
                validatedConfidence = 0.9f,
                nowMs = t,
            )
            prev = next
            t += 1_200L
            return res
        }

        // Complete Rakat 1 -> sit in JALSA
        step(Posture.QIYAM)
        step(Posture.RUKU)
        step(Posture.QIYAM)
        step(Posture.SAJDA)
        step(Posture.JALSA)
        step(Posture.SAJDA)
        step(Posture.JALSA)
        assertEquals(1, counter.state.completed)
        assertEquals(1, graph.tempoSnapshot().observedRakats)

        // JALSA -> RUKU via inferred QIYAM bridge: enters Ruku without double-counting Rakat 1
        step(Posture.RUKU)
        assertEquals(1, counter.state.completed)
        assertTrue(counter.state.rukuSeenInCurrent)
        assertEquals(1, graph.tempoSnapshot().observedRakats)

        // Complete Sajda 1 -> Jalsa -> Sajda 2
        step(Posture.SAJDA)
        step(Posture.JALSA)
        step(Posture.SAJDA)
        assertEquals(2, counter.state.sajdasInCurrent)

        // SAJDA 2 -> RUKU via inferred QIYAM bridge: completes Rakat 2 exactly once AND enters Ruku for Rakat 3
        step(Posture.RUKU)
        assertEquals(2, counter.state.completed)
        assertTrue(counter.state.rukuSeenInCurrent)
        assertEquals(2, graph.tempoSnapshot().observedRakats, "Bridge completion must increment observedRakats exactly once")
    }
}
