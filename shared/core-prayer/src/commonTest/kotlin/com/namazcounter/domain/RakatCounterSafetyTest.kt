package com.namazcounter.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RakatCounterSafetyTest {

    private fun RakatCounter.completeTimedRakat(startMs: Long): Long {
        var t = startMs
        onPosture(Posture.QIYAM, t); t += 2_000L
        onPosture(Posture.RUKU, t); t += 2_000L
        onPosture(Posture.QIYAM, t); t += 1_500L
        onPosture(Posture.SAJDA, t); t += 2_000L
        onPosture(Posture.JALSA, t); t += 1_500L
        onPosture(Posture.SAJDA, t); t += 2_000L
        onPosture(Posture.JALSA, t)
        return t
    }

    @Test
    fun rukuExpiresAfter25SecondsInQiyam() {
        val c = RakatCounter(target = 4)

        c.onPosture(Posture.QIYAM, 1_000L)
        c.onPosture(Posture.RUKU, 5_000L)
        assertTrue(c.state.rukuSeenInCurrent)

        // Return to Qiyam (I'tidal) at t = 10_000 ms
        c.onPosture(Posture.QIYAM, 10_000L)
        assertTrue(c.state.rukuSeenInCurrent)

        // 24s in Qiyam -> still active
        c.onPosture(Posture.QIYAM, 34_000L)
        assertTrue(c.state.rukuSeenInCurrent)

        // 25s in Qiyam -> expired
        c.onPosture(Posture.QIYAM, 35_000L)
        assertFalse(c.state.rukuSeenInCurrent, "rukuSeenInCurrent must expire after 25_000 ms in QIYAM")
    }

    @Test
    fun tashahhudSittingLockEngagesAfter2500MsAndKeepsQiyamFalse() {
        val c = RakatCounter(target = 4)

        // Complete Rakat 1 into JALSA at t = 11_000 ms
        val jalsaStartMs = c.completeTimedRakat(0L)
        assertEquals(1, c.state.completed)
        assertFalse(c.state.qiyamSeenInCurrent)
        assertFalse(c.state.inTashahhudLock)

        // 2_000 ms sitting -> not locked yet
        c.onPosture(Posture.JALSA, jalsaStartMs + 2_000L)
        assertFalse(c.state.inTashahhudLock)
        assertFalse(c.state.qiyamSeenInCurrent)

        // 2_500 ms sitting -> explicit TASHAHHUD sitting lock engages
        c.onPosture(Posture.JALSA, jalsaStartMs + 2_500L)
        assertTrue(c.state.inTashahhudLock)
        assertFalse(c.state.qiyamSeenInCurrent)

        // Spurious Sajda dip while locked in Tashahhud cannot start Sajda 1
        c.onPosture(Posture.SAJDA, jalsaStartMs + 4_000L)
        assertEquals(0, c.state.sajdasInCurrent)
        assertTrue(c.state.inTashahhudLock)
        assertFalse(c.state.qiyamSeenInCurrent)

        // Standing up cleanly into QIYAM releases Tashahhud lock and arms next rakat
        c.onPosture(Posture.QIYAM, jalsaStartMs + 6_000L)
        assertFalse(c.state.inTashahhudLock)
        assertTrue(c.state.qiyamSeenInCurrent)
    }

    @Test
    fun standingAfterSingleSajdaWithRukuEmitsMissedSujoodWarningAndUncertain() {
        val c = RakatCounter(target = 4)
        val emitted = mutableListOf<MissedSujoodWarning>()
        c.onMissedSujoodWarning = { emitted.add(it) }

        c.onPosture(Posture.QIYAM, 1_000L)
        c.onPosture(Posture.RUKU, 3_000L)
        c.onPosture(Posture.QIYAM, 5_000L)
        c.onPosture(Posture.SAJDA, 7_000L)
        assertEquals(1, c.state.sajdasInCurrent)
        assertTrue(c.state.rukuSeenInCurrent)

        // Worshipper stands directly back up in QIYAM after only 1 Sajda
        val st = c.onPosture(Posture.QIYAM, 10_000L)
        assertEquals(0, st.completed, "Completed rakat count must stay unchanged")
        assertEquals(0, st.sajdasInCurrent, "Glitch reset clears sajdasInCurrent to 0")
        assertEquals(CounterConfidence.UNCERTAIN, st.confidence)
        assertEquals(1, st.missedSujoodWarnings)
        assertNotNull(st.lastWarning)
        assertEquals(1, emitted.size)
        assertEquals(10_000L, emitted.first().timestampMs)

        // Also verify standing in QIYAM after Sajda 1 -> JALSA (forgetting Sajda 2) emits warning
        c.onPosture(Posture.RUKU, 12_000L)
        c.onPosture(Posture.QIYAM, 14_000L)
        c.onPosture(Posture.SAJDA, 16_000L)
        c.onPosture(Posture.JALSA, 18_000L)
        val afterJalsaStand = c.onPosture(Posture.QIYAM, 20_000L)
        assertEquals(0, afterJalsaStand.completed)
        assertEquals(0, afterJalsaStand.sajdasInCurrent)
        assertEquals(2, afterJalsaStand.missedSujoodWarnings)
        assertEquals(CounterConfidence.UNCERTAIN, afterJalsaStand.confidence)
    }

    @Test
    fun sujoodAlTilawahWithoutRukuIsIgnoredCleanlyWithoutWarning() {
        val c = RakatCounter(target = 4)
        var warningFired = false
        c.onMissedSujoodWarning = { warningFired = true }

        // Qiyam -> single Sajda (no Ruku) -> back to Qiyam (Sujood al-Tilawah)
        c.onPosture(Posture.QIYAM, 1_000L)
        c.onPosture(Posture.SAJDA, 4_000L)
        assertEquals(1, c.state.sajdasInCurrent)
        assertFalse(c.state.rukuSeenInCurrent)

        val st = c.onPosture(Posture.QIYAM, 8_000L)
        assertEquals(0, st.completed)
        assertEquals(0, st.sajdasInCurrent)
        assertEquals(0, st.missedSujoodWarnings)
        assertNull(st.lastWarning)
        assertFalse(warningFired)
        assertEquals(CounterConfidence.HIGH, st.confidence)
    }

    @Test
    fun optInRiseRearmArmsSajda2After400MsUpwardRiseWithin60sAndBlockedWhenOptOut() {
        // 1. Watch IMU mode (allowRiseRearm = true)
        val watchCounter = RakatCounter(target = 2, allowRiseRearm = true)
        watchCounter.onPosture(Posture.QIYAM, 1_000L)
        watchCounter.onPosture(Posture.RUKU, 3_000L)
        watchCounter.onPosture(Posture.QIYAM, 5_000L)
        watchCounter.onPosture(Posture.SAJDA, 7_000L)
        assertEquals(1, watchCounter.state.sajdasInCurrent)

        // Too short (< 400 ms) must NOT arm Sajda 2
        watchCounter.onTransition(durationMs = 300L, isUpwardRise = true, nowMs = 9_300L)
        assertFalse(watchCounter.state.jalsaSeenInCurrent)
        assertFalse(watchCounter.state.riseRearmArmed)

        // Non-upward transition must NOT arm Sajda 2
        watchCounter.onTransition(durationMs = 500L, isUpwardRise = false, nowMs = 9_500L)
        assertFalse(watchCounter.state.jalsaSeenInCurrent)

        // Verified upward rise >= 400 ms within 60_000 ms DOES arm Sajda 2
        watchCounter.onTransition(durationMs = 450L, isUpwardRise = true, nowMs = 9_750L)
        assertTrue(watchCounter.state.jalsaSeenInCurrent)
        assertTrue(watchCounter.state.riseRearmArmed)

        // Re-entering SAJDA registers Sajda 2 and rising completes the rakat
        watchCounter.onPosture(Posture.SAJDA, 11_000L)
        assertEquals(2, watchCounter.state.sajdasInCurrent)
        watchCounter.onPosture(Posture.JALSA, 13_500L)
        assertEquals(1, watchCounter.state.completed)

        // 2. Exceeding 60_000 ms window since sujud1ExitMs must NOT arm
        val expiredRise = RakatCounter(target = 2, allowRiseRearm = true)
        expiredRise.onPosture(Posture.QIYAM, 1_000L)
        expiredRise.onPosture(Posture.SAJDA, 3_000L)
        // First brief transition establishes sujud1ExitMs at 4_000 ms
        expiredRise.onTransition(durationMs = 100L, isUpwardRise = true, nowMs = 4_100L)
        assertFalse(expiredRise.state.riseRearmArmed)
        // 61 seconds later (> 60_000 ms) must NOT arm
        expiredRise.onTransition(durationMs = 500L, isUpwardRise = true, nowMs = 65_000L)
        assertFalse(expiredRise.state.riseRearmArmed)
        assertFalse(expiredRise.state.jalsaSeenInCurrent)

        // 3. Camera / Phone mode (allowRiseRearm = false) strictly ignores rise-rearm
        val phoneCounter = RakatCounter(target = 2, allowRiseRearm = false)
        phoneCounter.onPosture(Posture.QIYAM, 1_000L)
        phoneCounter.onPosture(Posture.SAJDA, 3_000L)
        phoneCounter.onTransition(durationMs = 500L, isUpwardRise = true, nowMs = 5_000L)
        assertFalse(phoneCounter.state.jalsaSeenInCurrent)
        assertFalse(phoneCounter.state.riseRearmArmed)
    }

    @Test
    fun stopSessionNeverPromotesSingleSajdaToCompletedRakat() {
        val c = RakatCounter(target = 2)
        val afterRakat1 = c.completeTimedRakat(0L)
        assertEquals(1, c.state.completed)

        // Start Rakat 2 through Qiyam -> Ruku -> Qiyam -> Sajda 1 (incomplete)
        c.onPosture(Posture.QIYAM, afterRakat1 + 3_000L)
        c.onPosture(Posture.RUKU, afterRakat1 + 5_000L)
        c.onPosture(Posture.QIYAM, afterRakat1 + 7_000L)
        c.onPosture(Posture.SAJDA, afterRakat1 + 9_000L)
        assertEquals(1, c.state.sajdasInCurrent)
        assertEquals(1, c.state.completed)

        val stopped = c.stopSession()
        assertEquals(1, stopped.completed, "stopSession must NEVER promote sajdasInCurrent == 1 to +1")
        assertEquals(0, stopped.sajdasInCurrent)
        assertTrue(stopped.sessionStopped)

        // Postures arriving after stopSession are ignored until reset()
        c.onPosture(Posture.JALSA, afterRakat1 + 11_000L)
        c.onPosture(Posture.SAJDA, afterRakat1 + 13_000L)
        c.onPosture(Posture.JALSA, afterRakat1 + 15_000L)
        assertEquals(1, c.state.completed)
    }

    @Test
    fun freezeOnGapMarksUncertainWithoutLosingCompletedRakats() {
        val c = RakatCounter(target = 4)
        c.completeTimedRakat(0L)
        assertEquals(1, c.state.completed)
        assertEquals(CounterConfidence.HIGH, c.state.confidence)

        val frozen = c.freezeOnGap()
        assertEquals(1, frozen.completed)
        assertEquals(CounterConfidence.UNCERTAIN, frozen.confidence)
    }

    @Test
    fun watchPrayerRecognitionEngineCompletesFullSessionWithRiseRearmAndGapFreeze() {
        val anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)
        val config = SessionConfig(
            prayer = Prayers.all.first { it.name == "Fajr" },
            captureSource = CaptureSource.WATCH_WRIST,
            wristSide = WristSide.LEFT,
            crownOrientation = CrownOrientation.CROWN_RIGHT,
            handStyle = PrayerHandStyle.FOLDED_CHEST,
            minHoldMs = 500L,
            graceMs = 900L,
        )
        val engine = WatchPrayerRecognitionEngine(config = config, anchors = anchors)

        var t = 1_000L
        fun feedStill(vec: Vec3, durationMs: Long, ax: Float = 0f, ay: Float = 0f, az: Float = 0f, wx: Float = 0f) {
            val end = t + durationMs
            while (t <= end) {
                engine.processSample(
                    gx = vec.x * 9.81f, gy = vec.y * 9.81f, gz = vec.z * 9.81f,
                    ax = ax, ay = ay, az = az,
                    wx = wx, wy = 0f, wz = 0f,
                    nowMs = t,
                )
                t += 40L // 25 Hz
            }
        }

        // Rakat 1: Qiyam -> Ruku -> Qiyam -> Sajda 1 -> brief upward-rise TRANSITION (no full Jalsa) -> Sajda 2 -> Jalsa
        feedStill(anchors.qiyam, 1_400L)
        feedStill(anchors.ruku, 1_400L)
        feedStill(anchors.qiyam, 1_400L)
        feedStill(anchors.sajda, 1_600L)
        assertEquals(1, engine.currentSnapshot.counter.sajdasInCurrent)

        // Brief upward-rise transition midpoint between Sajda and Jalsa (>= 400 ms) with upward linear accel
        val midRise = Vec3(
            x = (anchors.sajda.x + anchors.jalsa.x) * 0.5f,
            y = (anchors.sajda.y + anchors.jalsa.y) * 0.5f,
            z = (anchors.sajda.z + anchors.jalsa.z) * 0.5f,
        ).normalized()
        feedStill(
            vec = midRise,
            durationMs = 700L,
            ax = midRise.x * 1.2f,
            ay = midRise.y * 1.2f,
            az = midRise.z * 1.2f,
            wx = 0.6f,
        )
        assertTrue(engine.currentSnapshot.counter.riseRearmArmed, "Watch engine must arm Sajda 2 via upward rise")

        // Sajda 2 -> Jalsa completes Rakat 1
        feedStill(anchors.sajda, 1_600L)
        feedStill(anchors.jalsa, 1_400L)
        assertEquals(1, engine.currentSnapshot.counter.completed)

        // Inject a 1.5s sensor gap -> freezes to UNCERTAIN while keeping completed = 1
        t += 1_500L
        val gapStep = engine.processSample(
            gx = anchors.qiyam.x * 9.81f, gy = anchors.qiyam.y * 9.81f, gz = anchors.qiyam.z * 9.81f,
            ax = 0f, ay = 0f, az = 0f,
            wx = 0f, wy = 0f, wz = 0f,
            nowMs = t,
        )
        assertTrue(gapStep.snapshot.gapDetected)
        assertEquals(CounterConfidence.UNCERTAIN, gapStep.snapshot.counter.confidence)
        assertEquals(1, gapStep.snapshot.counter.completed)

        // Finish session explicitly -> preserves completed = 1 and UNCERTAIN confidence
        val result = engine.stopSession(t + 100L)
        assertEquals(1, result.completedRakats)
        assertEquals(CounterConfidence.UNCERTAIN, result.confidence)
    }

    @Test
    fun directSajda2ToQiyamPreservesQiyamSeenForNextRakatWithZeroMissedRuku() {
        val c = RakatCounter(target = 20)
        assertEquals(20, c.state.target)
        c.setTarget(20)
        assertEquals(20, c.state.target)

        // Rakat 1 finishes directly SAJDA -> QIYAM (standing straight up for Rakat 2)
        c.onPosture(Posture.QIYAM, 1_000L)
        c.onPosture(Posture.RUKU, 3_000L)
        c.onPosture(Posture.QIYAM, 5_000L)
        c.onPosture(Posture.SAJDA, 7_000L)
        c.onPosture(Posture.JALSA, 9_000L)
        c.onPosture(Posture.SAJDA, 11_000L)
        val afterRakat1 = c.onPosture(Posture.QIYAM, 13_000L)
        assertEquals(1, afterRakat1.completed)
        assertTrue(afterRakat1.qiyamSeenInCurrent, "Direct SAJDA->QIYAM must keep qiyamSeenInCurrent=true for Rakat 2")

        // Rakat 2 immediately proceeds to RUKU -> QIYAM -> SAJDA -> JALSA -> SAJDA -> JALSA
        c.onPosture(Posture.RUKU, 15_000L)
        assertTrue(c.state.rukuSeenInCurrent, "Rakat 2 RUKU must be recognized immediately after direct SAJDA->QIYAM")
        c.onPosture(Posture.QIYAM, 17_000L)
        c.onPosture(Posture.SAJDA, 19_000L)
        c.onPosture(Posture.JALSA, 21_000L)
        c.onPosture(Posture.SAJDA, 23_000L)
        val afterRakat2 = c.onPosture(Posture.JALSA, 25_000L)

        assertEquals(2, afterRakat2.completed)
        assertEquals(0, afterRakat2.rakatsWithoutRuku)
    }

    @Test
    fun guardBlockingStillFreezesCounterOnSensorGapAndBriefJalsaPreservesRiseRearm() {
        val fajr = Prayers.all.first { it.id == "fajr_fard" }

        // 1. DefaultPrayerRecognitionEngine: gap + guardBlocking == true still marks UNCERTAIN
        val phoneEngine = DefaultPrayerRecognitionEngine(
            SessionConfig(prayer = fajr, captureSource = CaptureSource.CAMERA, maxSensorGapMs = 1_000L),
        )
        phoneEngine.stepPosture(PostureLabel.QIYAM, 1_000L)
        val gapBlocked = phoneEngine.stepPosture(PostureLabel.QIYAM, 2_500L, guardBlocking = true)
        assertTrue(gapBlocked.snapshot.gapDetected)
        assertTrue(gapBlocked.snapshot.guardBlocking)
        assertEquals(CounterConfidence.UNCERTAIN, gapBlocked.snapshot.counter.confidence)

        // 2. WatchPrayerRecognitionEngine: respects config.maxSensorGapMs & preserves riseRearm across <400ms transition + <600ms Jalsa dip
        val watchEngine = WatchPrayerRecognitionEngine(
            config = SessionConfig(
                prayer = fajr,
                captureSource = CaptureSource.WATCH_WRIST,
                minHoldMs = 600L,
                graceMs = 1_200L,
                maxSensorGapMs = 2_000L,
            ),
        )
        var t = 1_000L
        fun holdStep(label: PostureLabel, durationMs: Long, stepMs: Long = 100L) {
            val end = t + durationMs
            while (t <= end) {
                watchEngine.stepPosture(label, t)
                t += stepMs
            }
        }
        holdStep(PostureLabel.QIYAM, 700L)
        holdStep(PostureLabel.RUKU, 700L)
        holdStep(PostureLabel.QIYAM, 700L)
        holdStep(PostureLabel.SAJDA, 700L)
        assertEquals(1, watchEngine.currentSnapshot.counter.sajdasInCurrent)

        // 250ms upward TRANSITION + 250ms raw JALSA (< 600ms hold) = 500ms >= 400ms -> must arm riseRearm!
        holdStep(PostureLabel.TRANSITION, 250L, stepMs = 50L)
        holdStep(PostureLabel.JALSA, 250L, stepMs = 50L)
        assertTrue(watchEngine.currentSnapshot.counter.riseRearmArmed, "Short transition + brief Jalsa dip must still arm riseRearm")

        // 1.5s delta < config.maxSensorGapMs (2.0s) must NOT trigger gap
        t += 1_400L
        assertFalse(watchEngine.stepPosture(PostureLabel.SAJDA, t).snapshot.gapDetected)
        // 2.5s delta > config.maxSensorGapMs (2.0s) even with guardBlocking=true MUST freeze to UNCERTAIN
        t += 2_500L
        val watchGapBlocked = watchEngine.stepPosture(PostureLabel.SAJDA, t, guardBlocking = true)
        assertTrue(watchGapBlocked.snapshot.gapDetected)
        assertEquals(CounterConfidence.UNCERTAIN, watchGapBlocked.snapshot.counter.confidence)
    }
}
