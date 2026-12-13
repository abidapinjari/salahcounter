package com.namazcounter.replay

import com.namazcounter.domain.Posture
import com.namazcounter.domain.fusion.FusionConfig
import com.namazcounter.domain.fusion.FusionEngine
import com.namazcounter.domain.fusion.FusionEventType
import com.namazcounter.domain.fusion.PrayerPhaseState
import com.namazcounter.domain.fusion.RawSensorEvent
import kotlin.math.abs

/** Per-posture precision & recall stats against recorded `gt` ground-truth markers. */
data class StepPrecisionRecall(
    val posture: Posture,
    val truePositives: Int,
    val falsePositives: Int,
    val falseNegatives: Int,
) {
    val precision: Double
        get() = if (truePositives + falsePositives == 0) 1.0 else truePositives.toDouble() / (truePositives + falsePositives).toDouble()

    val recall: Double
        get() = if (truePositives + falseNegatives == 0) 1.0 else truePositives.toDouble() / (truePositives + falseNegatives).toDouble()
}

/** Replay outcome for a single recorded phone session fed through Detection V3 [FusionEngine]. */
data class PhoneSessionReplayOutcome(
    val sessionId: String,
    val expectedRakats: Int,
    val predictedRakats: Int,
    val exactMatch: Boolean,
    val falseRakats: Int,
    val missedRakats: Int,
    val uncertainRakatEvents: Int,
    val durationMs: Long,
    val isNegative: Boolean,
    val stepStats: Map<Posture, StepPrecisionRecall>,
)

/** Aggregate report across a batch of recorded phone sessions. */
data class PhoneReplayReport(
    val totalSessions: Int,
    val positiveSessions: Int,
    val negativeSessions: Int,
    val exactMatches: Int,
    val exactSessionAccuracy: Double,
    val totalFalseRakats: Int,
    val totalMissedRakats: Int,
    val negativeFalseRakats: Int,
    val negativeDurationHours: Double,
    val falseRakatsPerHourOnNegatives: Double,
    val aggregateStepStats: Map<Posture, StepPrecisionRecall>,
    val outcomes: List<PhoneSessionReplayOutcome>,
)

/**
 * Deterministic JVM replay runner evaluating Detection V3 [FusionEngine] (`FrameAligner` ->
 * `OrientationEstimator` -> `VerticalKinematics` -> `ActivityGate` -> `PostureEvidenceEvaluator` ->
 * `PrayerStateMachine`) on recorded phone raw sensor CSVs.
 *
 * Units: timestamps in `ns`/`ms`, duration in `ms`/`h`, accuracy/precision/recall in `[0, 1]`.
 * Frame: device raw events -> V3 world/body fusion.
 */
object PhoneReplayRunner {

    private val EVALUATED_POSTURES = listOf(Posture.QIYAM, Posture.RUKU, Posture.SAJDA, Posture.JALSA)
    private const val GT_MATCH_WINDOW_MS = 1800L

    fun replaySession(
        session: RecordedPhoneSession,
        config: FusionConfig = FusionConfig.DEFAULT,
    ): PhoneSessionReplayOutcome {
        val meta = session.metadata
        val engine = FusionEngine(initialMode = meta.mode, config = config)
        if (meta.calibrationProfile != null) {
            engine.applyCalibrationProfile(meta.calibrationProfile)
        }

        val rawEv = RawSensorEvent()
        var uncertainCount = 0
        var prevObservedPosture = Posture.UNKNOWN
        var prevEmittedPhase: PrayerPhaseState? = null
        val predictedOnsets = mutableListOf<Pair<Long, Posture>>()

        val stepListener = FusionEngine.StepListener { out ->
            val nowMs = engine.lastFrameTimestampMs
            if (out.eventType == FusionEventType.UNCERTAIN_RAKAT) {
                uncertainCount += 1
            }
            val obs = out.uiPosture
            if (obs != Posture.UNKNOWN) {
                // Ignore Posture.UNKNOWN so SAJDA -> UNKNOWN -> SAJDA flicker does not emit duplicate onsets,
                // while still emitting distinct Prayer Mat Sajda 1 vs Sajda 2 phases where Jalsa maps to UNKNOWN.
                val isDistinctMatSajda = obs == Posture.SAJDA &&
                    prevEmittedPhase != null &&
                    out.state != prevEmittedPhase
                if (obs != prevObservedPosture || isDistinctMatSajda) {
                    predictedOnsets.add(nowMs to obs)
                    prevObservedPosture = obs
                    prevEmittedPhase = out.state
                }
            }
        }

        for (row in session.events) {
            rawEv.set(row.type, row.v0, row.v1, row.v2, row.v3, row.timestampNanos, row.accuracy)
            engine.onRawEvent(rawEv, stepListener)
        }
        engine.stopSession()

        val predicted = engine.stateMachine.completedRakats
        val expected = meta.expectedRakats
        val falseRakats = (predicted - expected).coerceAtLeast(0)
        val missedRakats = (expected - predicted).coerceAtLeast(0)
        val durationMs = if (session.events.size >= 2) {
            ((session.events.last().timestampNanos - session.events.first().timestampNanos) / 1_000_000L).coerceAtLeast(0L)
        } else {
            0L
        }

        val stepStats = evaluateGroundTruth(session.groundTruth, predictedOnsets)

        return PhoneSessionReplayOutcome(
            sessionId = meta.sessionId,
            expectedRakats = expected,
            predictedRakats = predicted,
            exactMatch = predicted == expected,
            falseRakats = falseRakats,
            missedRakats = missedRakats,
            uncertainRakatEvents = uncertainCount,
            durationMs = durationMs,
            isNegative = meta.isNegative,
            stepStats = stepStats,
        )
    }

    fun evaluateBatch(
        sessions: List<RecordedPhoneSession>,
        config: FusionConfig = FusionConfig.DEFAULT,
    ): PhoneReplayReport {
        val outcomes = sessions.map { replaySession(it, config) }
        val total = outcomes.size
        val positives = outcomes.filter { !it.isNegative }
        val negatives = outcomes.filter { it.isNegative }
        val exact = outcomes.count { it.exactMatch }
        val accuracy = if (total > 0) exact.toDouble() / total.toDouble() else 1.0
        val totalFalse = outcomes.sumOf { it.falseRakats }
        val totalMissed = outcomes.sumOf { it.missedRakats }
        val negFalse = negatives.sumOf { it.falseRakats }
        val negHours = negatives.sumOf { it.durationMs }.toDouble() / 3_600_000.0
        val falsePerHour = if (negHours > 1e-6) negFalse.toDouble() / negHours else 0.0

        val aggSteps = EVALUATED_POSTURES.associateWith { p ->
            var tp = 0
            var fp = 0
            var fn = 0
            for (o in outcomes) {
                val s = o.stepStats[p] ?: continue
                tp += s.truePositives
                fp += s.falsePositives
                fn += s.falseNegatives
            }
            StepPrecisionRecall(posture = p, truePositives = tp, falsePositives = fp, falseNegatives = fn)
        }

        return PhoneReplayReport(
            totalSessions = total,
            positiveSessions = positives.size,
            negativeSessions = negatives.size,
            exactMatches = exact,
            exactSessionAccuracy = accuracy,
            totalFalseRakats = totalFalse,
            totalMissedRakats = totalMissed,
            negativeFalseRakats = negFalse,
            negativeDurationHours = negHours,
            falseRakatsPerHourOnNegatives = falsePerHour,
            aggregateStepStats = aggSteps,
            outcomes = outcomes,
        )
    }

    internal fun evaluateGroundTruth(
        gtMarkers: List<PhoneGroundTruthMarker>,
        predictedOnsets: List<Pair<Long, Posture>>,
    ): Map<Posture, StepPrecisionRecall> {
        val postureMarkers = gtMarkers.filter { it.posture != null }
        if (postureMarkers.isEmpty()) {
            return EVALUATED_POSTURES.associateWith { StepPrecisionRecall(it, 0, 0, 0) }
        }

        return EVALUATED_POSTURES.associateWith { target ->
            val gtTimes = postureMarkers.filter { it.posture == target }.map { it.timestampMs }
            val predTimes = predictedOnsets.filter { it.second == target }.map { it.first }
            val matchedPred = BooleanArray(predTimes.size)
            var tp = 0
            var fn = 0

            for (gtT in gtTimes) {
                var bestIdx = -1
                var bestDist = Long.MAX_VALUE
                for (i in predTimes.indices) {
                    if (matchedPred[i]) continue
                    val dist = abs(predTimes[i] - gtT)
                    if (dist <= GT_MATCH_WINDOW_MS && dist < bestDist) {
                        bestDist = dist
                        bestIdx = i
                    }
                }
                if (bestIdx >= 0) {
                    matchedPred[bestIdx] = true
                    tp += 1
                } else {
                    fn += 1
                }
            }
            val fp = matchedPred.count { !it }
            StepPrecisionRecall(posture = target, truePositives = tp, falsePositives = fp, falseNegatives = fn)
        }
    }
}
