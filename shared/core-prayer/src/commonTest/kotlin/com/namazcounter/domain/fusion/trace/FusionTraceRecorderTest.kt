package com.namazcounter.domain.fusion.trace

import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.ActivityGateReason
import com.namazcounter.domain.fusion.ActivityGateStatus
import com.namazcounter.domain.fusion.ActivityState
import com.namazcounter.domain.fusion.EvidenceReason
import com.namazcounter.domain.fusion.FusionEngine
import com.namazcounter.domain.fusion.OcclusionState
import com.namazcounter.domain.fusion.PostureBelief
import com.namazcounter.domain.fusion.PrayerPhaseState
import com.namazcounter.domain.fusion.PrayerStateMachine
import com.namazcounter.domain.fusion.UncertainRakatReason
import com.namazcounter.domain.fusion.VerticalKinematicsState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FusionTraceRecorderTest {

    private fun recordDummySample(
        rec: FusionTraceRecorder,
        tMs: Long,
        phase: PrayerPhaseState = PrayerPhaseState.QIYAM,
        act: ActivityState = ActivityState.STILL,
        isCamera: Boolean = false,
        flex: Float = 10f,
        lux: Float = 120f,
        steps: Int = 0,
    ) {
        rec.beginFrame(steps)
        rec.maybeRecordSample(
            isCameraFrame = isCamera,
            tMs = tMs,
            phase = phase,
            activityState = act,
            activityReasonBits = ActivityGateReason.NONE,
            occlusionState = OcclusionState.FULL,
            evidenceReasonBits = EvidenceReason.NONE,
            flags = TraceSampleFlags.IS_STILL or TraceSampleFlags.BODY_SETTLED,
            stillDurationMs = 1500L,
            qiyamCandMs = 500L,
            rukuCandMs = 0L,
            sajdaCandMs = 0L,
            jalsaCandMs = 0L,
            pQiyam = 0.92f,
            pRuku = 0.03f,
            pSajda = 0.02f,
            pJalsa = 0.03f,
            beliefConf = 0.90f,
            flexionDeg = flex,
            lateralDeg = 1.5f,
            twistDeg = -2.0f,
            heightRelQiyamM = -0.05f,
            lastTransitionDeltaM = 0f,
            gyroMag = 0.04f,
            linMag = 0.12f,
            lightLux = lux,
        )
    }

    private fun snap(rec: FusionTraceRecorder, lastWindowMs: Long = 0L): FusionTraceSnapshot =
        rec.snapshot(
            mode = TrackingMode.POCKET_TROUSER,
            appVersion = "1.0.0",
            calibrationSummary = "Default Q=0° S=52°±14° J=96°±14°",
            isUserCalibrated = false,
            expectedRakats = 2,
            countedRakats = 1,
            sajdaSahwCount = 0,
            qiyamFlexDeg = 0f,
            rukuFlexDeg = 20f,
            sajdaFlexDeg = 52f,
            jalsaFlexDeg = 96f,
            qiyamFlexSigmaDeg = 14f,
            rukuFlexSigmaDeg = 14f,
            sajdaFlexSigmaDeg = 14f,
            jalsaFlexSigmaDeg = 14f,
            qiyamHeightM = 0f,
            rukuHeightM = 0f,
            sajdaHeightM = -0.60f,
            jalsaHeightM = -0.35f,
            roomLux = 120f,
            enterP = 0.70f,
            trouserSajdaMinDropM = 0.30f,
            matShadowEnter = 0.38f,
            matShadowExit = 0.62f,
            handlingLeanDeg = 45f,
            lastWindowMs = lastWindowMs,
        )

    @Test
    fun ringBufferWrapSetsTruncatedAndPreservesNewestChronologicalOrder() {
        val rec = FusionTraceRecorder(capacitySamples = 10, capacityEvents = 5, enabled = true)
        // Record 15 forced samples (every 5th sensor frame = 75 frames -> 15 samples)
        for (i in 0 until 75) {
            val tMs = 1_000L + i * 20L
            recordDummySample(rec, tMs = tMs, flex = i.toFloat())
        }
        assertTrue(rec.truncated, "Sample ring wrap must set truncated=true")
        assertEquals(10, rec.sampleCount)

        val s = snap(rec)
        assertTrue(s.truncated)
        assertEquals(10, s.sampleCount)
        for (i in 1 until s.sampleCount) {
            assertTrue(s.tMs[i] > s.tMs[i - 1], "Samples must remain strictly chronological after wrap")
        }
        // Newest sample timestamp should be near the end of the 75-frame run
        assertTrue(s.tMs.last() >= 1_000L + 70 * 20L)

        // Wrap events ring as well
        for (e in 0 until 8) {
            rec.recordSajdaSahw(tMs = 5_000L + e * 100L, sahwCount = e + 1)
        }
        val s2 = snap(rec)
        assertEquals(5, s2.events.size)
        val sahwCounts = s2.events.filterIsInstance<TraceEvent.SajdaSahw>().map { it.sahwCount }
        assertEquals(listOf(4, 5, 6, 7, 8), sahwCounts)
    }

    @Test
    fun downsamplesSensorAt10HzButAlwaysCapturesEventFrames() {
        val rec = FusionTraceRecorder(capacitySamples = 100, capacityEvents = 100, enabled = true)
        // Feed 50 frames at 50 Hz (1 second) with NO events -> should record 10 samples (stride 5)
        for (i in 0 until 50) {
            recordDummySample(rec, tMs = 1_000L + i * 20L)
        }
        assertEquals(10, rec.sampleCount)

        // Frame 51 (normally skipped by stride 5) fires an event -> MUST be recorded immediately
        rec.beginFrame(0)
        rec.recordPhaseChange(2_020L, PrayerPhaseState.QIYAM, PrayerPhaseState.SAJDA_1)
        rec.maybeRecordSample(
            isCameraFrame = false,
            tMs = 2_020L,
            phase = PrayerPhaseState.SAJDA_1,
            activityState = ActivityState.STILL,
            activityReasonBits = 0,
            occlusionState = OcclusionState.FULL,
            evidenceReasonBits = 0,
            flags = TraceSampleFlags.IS_STILL,
            stillDurationMs = 1000L,
            qiyamCandMs = 0L,
            rukuCandMs = 0L,
            sajdaCandMs = 1200L,
            jalsaCandMs = 0L,
            pQiyam = 0.05f,
            pRuku = 0.05f,
            pSajda = 0.85f,
            pJalsa = 0.05f,
            beliefConf = 0.88f,
            flexionDeg = 52f,
            lateralDeg = 0f,
            twistDeg = 0f,
            heightRelQiyamM = -0.55f,
            lastTransitionDeltaM = -0.55f,
            gyroMag = 0.02f,
            linMag = 0.05f,
            lightLux = 2f,
        )
        assertEquals(11, rec.sampleCount)
        assertEquals(2_020L, snap(rec).tMs.last())
    }

    @Test
    fun transitionRejectedRateLimitsPerTupleToOncePerSecond() {
        val rec = FusionTraceRecorder(capacitySamples = 64, capacityEvents = 64, enabled = true)
        // Spam identical (QIYAM, SAJDA_1, TROUSER_DROP_TOO_SMALL) every 20 ms for 2.5 seconds
        for (i in 0..125) {
            val t = 1_000L + i * 20L
            rec.recordTransitionRejected(
                tMs = t,
                from = PrayerPhaseState.QIYAM,
                wanted = PrayerPhaseState.SAJDA_1,
                reason = RejectReason.TROUSER_DROP_TOO_SMALL,
                detailValue = -0.15f,
            )
        }
        // Also emit a different reason at t=1_040 ms -> must NOT be suppressed by the first key
        rec.recordTransitionRejected(
            tMs = 1_040L,
            from = PrayerPhaseState.QIYAM,
            wanted = PrayerPhaseState.SAJDA_1,
            reason = RejectReason.NOT_SETTLED,
            detailValue = 120f,
        )
        val events = snap(rec).events.filterIsInstance<TraceEvent.TransitionRejected>()
        val dropEvents = events.filter { it.reason == RejectReason.TROUSER_DROP_TOO_SMALL }
        val settleEvents = events.filter { it.reason == RejectReason.NOT_SETTLED }
        assertEquals(3, dropEvents.size, "2.5 s span at <= 1/sec should emit at t=1000, 2000, 3000")
        assertEquals(1, settleEvents.size)
    }

    @Test
    fun csvEncodeDecodeRoundTripsAllSamplesAndAllElevenEventTypesLosslessly() {
        val rec = FusionTraceRecorder(capacitySamples = 64, capacityEvents = 64, enabled = true)
        recordDummySample(rec, tMs = 10_000L, phase = PrayerPhaseState.IDLE, flex = 0f, lux = Float.NaN, steps = 2)
        recordDummySample(rec, tMs = 10_100L, phase = PrayerPhaseState.QIYAM, flex = 5f, lux = 85.5f, steps = 0)
        // Force a second recorded sample
        for (k in 1..5) {
            recordDummySample(rec, tMs = 10_100L + k * 20L, phase = PrayerPhaseState.QIYAM, flex = 5f + k, lux = 80f)
        }

        rec.recordCalibrationApplied(10_000L, true, "User, Q=0° \"quoted\"")
        rec.recordPhaseChange(10_020L, PrayerPhaseState.IDLE, PrayerPhaseState.QIYAM)
        rec.recordGateHoldStart(10_040L, ActivityState.WALKING, ActivityGateReason.WALK_STEP_DETECTOR)
        rec.recordGateHoldEnd(10_060L, ActivityState.WALKING, 1_400L)
        rec.recordTransitionRejected(
            10_080L,
            PrayerPhaseState.QIYAM,
            PrayerPhaseState.SAJDA_1,
            RejectReason.TROUSER_DROP_TOO_SMALL,
            -0.15f,
            ActivityGateReason.NONE,
        )
        rec.recordRakatCounted(10_100L, 1, 0.88f, CounterConfidence.HIGH, bridged = true, withoutRuku = true)
        rec.recordRakatUncertain(10_120L, 0.45f, UncertainRakatReason.LOW_SCORE or UncertainRakatReason.OCCLUDED)
        rec.recordSajdaSahw(10_140L, 1)
        rec.recordGapFrozen(10_160L, 620L)
        rec.recordOcclusionChange(10_180L, OcclusionState.FULL, OcclusionState.TARGET_OCCLUDED)
        rec.recordManualAdjust(10_200L, +1, 2, "review, \"confirmed\"")

        val original = snap(rec)
        val csv = original.encodeCsv()
        val decoded = FusionTraceSnapshot.decodeCsv(csv)
        assertNotNull(decoded)

        assertEquals(original.mode, decoded.mode)
        assertEquals(original.appVersion, decoded.appVersion)
        assertEquals(original.calibrationSummary, decoded.calibrationSummary)
        assertEquals(original.expectedRakats, decoded.expectedRakats)
        assertEquals(original.countedRakats, decoded.countedRakats)
        assertEquals(original.sampleCount, decoded.sampleCount)
        assertEquals(original.events.size, decoded.events.size)

        for (i in 0 until original.sampleCount) {
            assertEquals(original.tMs[i], decoded.tMs[i])
            assertEquals(original.phaseOrd[i], decoded.phaseOrd[i])
            assertEquals(original.activityOrd[i], decoded.activityOrd[i])
            assertEquals(original.flags[i], decoded.flags[i])
            assertEquals(original.stepEvents[i], decoded.stepEvents[i])
            assertEquals(original.flexionDeg[i], decoded.flexionDeg[i], 1e-3f)
            if (original.lightLux[i].isNaN()) {
                assertTrue(decoded.lightLux[i].isNaN())
            } else {
                assertEquals(original.lightLux[i], decoded.lightLux[i], 1e-3f)
            }
        }
        assertEquals(original.events, decoded.events)
    }

    @Test
    fun lastWindowMsSlicesLiveWindowCleanly() {
        val rec = FusionTraceRecorder(capacitySamples = 2000, capacityEvents = 500, enabled = true)
        // 120 seconds at 50 Hz = 6000 frames -> 1200 recorded samples
        for (i in 0 until 6000) {
            recordDummySample(rec, tMs = 1_000L + i * 20L)
        }
        val full = snap(rec, lastWindowMs = 0L)
        val last60s = snap(rec, lastWindowMs = 60_000L)
        assertFalse(full.truncated)
        assertTrue(last60s.sampleCount in 590..615, "Expected ~600 samples in 60s @ 10Hz, got ${last60s.sampleCount}")
        assertTrue(last60s.durationMs <= 60_500L)
    }

    @Test
    fun disabledRecorderSafelyIgnoresWrites() {
        val rec = FusionTraceRecorder(capacitySamples = 16, capacityEvents = 16, enabled = false)
        assertFalse(rec.enabled)
        recordDummySample(rec, tMs = 1_000L)
        rec.recordPhaseChange(1_000L, PrayerPhaseState.IDLE, PrayerPhaseState.QIYAM)
        rec.recordTransitionRejected(1_020L, PrayerPhaseState.IDLE, PrayerPhaseState.SAJDA_1, RejectReason.NOT_SETTLED, 50f)
        val snapshot = snap(rec)
        assertEquals(0, snapshot.sampleCount)
        assertTrue(snapshot.events.isEmpty())
    }

    @Test
    fun gateHoldClosesCleanlyOnSensorGapWithoutSpuriousPostGapEnd() {
        val rec = FusionTraceRecorder(capacitySamples = 32, capacityEvents = 32, enabled = true)
        val sm = PrayerStateMachine()
        sm.traceRecorder = rec
        val act = ActivityGateStatus().apply {
            state = ActivityState.WALKING
            reasonBits = ActivityGateReason.WALK_STEP_DETECTOR
            blockingDurationMs = 200L
        }
        val belief = PostureBelief()
        val kin = VerticalKinematicsState()

        sm.step(TrackingMode.POCKET_TROUSER, 1_000L, gapDetected = false, act, belief, 0f, kin)
        sm.step(TrackingMode.POCKET_TROUSER, 1_500L, gapDetected = true, act, belief, 0f, kin, gapDurationMs = 400L)

        // Recover to STILL — must NOT emit a second GateHoldEnd spanning the gap
        act.state = ActivityState.STILL
        act.reasonBits = ActivityGateReason.NONE
        act.blockingDurationMs = 0L
        sm.step(TrackingMode.POCKET_TROUSER, 2_000L, gapDetected = false, act, belief, 0f, kin)

        val holdEnds = snap(rec).events.filterIsInstance<TraceEvent.GateHoldEnd>()
        assertEquals(1, holdEnds.size)
        assertEquals(1_500L, holdEnds[0].tMs)
        assertEquals(500L, holdEnds[0].durationMs)
    }

    @Test
    fun fusionEngineEmitsCalibrationAppliedAfterResetAndNewSessionTraceReset() {
        val engine = FusionEngine(initialMode = TrackingMode.POCKET_TROUSER)
        engine.reset(keepCalibration = true)
        val afterReset = engine.snapshotTrace(appVersion = "test", expectedRakats = 4)
        assertTrue(afterReset.events.any { it is TraceEvent.CalibrationApplied })

        engine.resetTraceForNewSession()
        val afterQueueReset = engine.snapshotTrace(appVersion = "test", expectedRakats = 2)
        assertEquals(1, afterQueueReset.events.count { it is TraceEvent.CalibrationApplied })
    }
}
