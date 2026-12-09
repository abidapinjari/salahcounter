package com.namazcounter.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RakatCounterAndEngineHardeningTest {

    @Test
    fun rapidNonPrayerDoubleBendWithoutRukuIsRejectedWhileLegitimateMatCycleCounts() {
        val counter = RakatCounter(target = 2)
        // Ultra-rapid double bend (< 2.4s between Sajda 1 entry and Sajda 2 exit, no Ruku)
        counter.onPosture(Posture.QIYAM, 0L)
        counter.onPosture(Posture.SAJDA, 1_000L)
        counter.onPosture(Posture.JALSA, 1_500L)
        counter.onPosture(Posture.SAJDA, 2_000L)
        val rejected = counter.onPosture(Posture.QIYAM, 2_400L)
        assertEquals(0, rejected.completed, "Ultra-rapid <2.4s double-bend without Ruku must not falsely complete a rakat")

        // Legitimate Prayer Mat / Sujood al-Tilawah cycle (>= 2.4s apart)
        val matCounter = RakatCounter(target = 2)
        matCounter.onPosture(Posture.QIYAM, 0L)
        matCounter.onPosture(Posture.SAJDA, 2_000L)
        matCounter.onPosture(Posture.JALSA, 4_200L)
        matCounter.onPosture(Posture.SAJDA, 5_600L)
        val accepted = matCounter.onPosture(Posture.JALSA, 7_200L)
        assertEquals(1, accepted.completed, "Legitimate >=2.4s two-sajda cycle without Ruku must still count")
    }

    @Test
    fun defaultEngineHealsTransientMidSajdaRukuAndRecoversFromSustainedTransitionWithoutDeadlock() {
        val fajr = Prayers.all.first { it.id == "fajr_fard" }
        val engine = DefaultPrayerRecognitionEngine(
            SessionConfig(
                prayer = fajr,
                captureSource = CaptureSource.CAMERA,
                minHoldMs = 200L,
                graceMs = 400L,
            )
        )
        var t = 0L
        fun hold(label: PostureLabel, steps: Int = 10) {
            repeat(steps) {
                engine.stepPosture(label, nowMs = t, confidence = 0.90f)
                t += 100L
            }
        }

        hold(PostureLabel.QIYAM)
        hold(PostureLabel.RUKU)
        hold(PostureLabel.QIYAM)
        hold(PostureLabel.SAJDA)
        assertEquals(Posture.SAJDA, engine.currentSnapshot.uiPosture)

        // 1. Brief transient mid-Sajda RUKU flicker (< adaptiveGlitchHealMs ~550ms) MUST heal to SAJDA
        hold(PostureLabel.RUKU, steps = 4)
        assertEquals(Posture.SAJDA, engine.currentSnapshot.uiPosture)
        assertEquals(0, engine.currentSnapshot.counter.completed)

        // Return to Sajda -> canonical SAJDA -> JALSA -> SAJDA -> QIYAM completes Rakat 1 cleanly
        hold(PostureLabel.SAJDA, steps = 6)
        hold(PostureLabel.JALSA)
        hold(PostureLabel.SAJDA)
        assertEquals(2, engine.currentSnapshot.counter.sajdasInCurrent)

        // 2. Sustained SAJDA 2 -> RUKU (> adaptiveGlitchHealMs + minHoldMs) recovers via inferred QIYAM
        //    bridge (completing Rakat 1 & entering Ruku for Rakat 2) instead of deadlocking at SAJDA
        hold(PostureLabel.RUKU, steps = 16)
        assertEquals(Posture.RUKU, engine.currentSnapshot.uiPosture)
        assertEquals(1, engine.currentSnapshot.counter.completed)
        assertTrue(engine.currentSnapshot.counter.rukuSeenInCurrent)
        assertTrue(engine.currentSnapshot.confidence > 0.7f)
    }
}
