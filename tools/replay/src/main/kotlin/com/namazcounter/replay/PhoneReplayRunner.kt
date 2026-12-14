package com.namazcounter.replay

import com.namazcounter.domain.Posture
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.FusionConfig
import com.namazcounter.domain.fusion.FusionEngine
import com.namazcounter.domain.fusion.FusionEventType
import com.namazcounter.domain.fusion.PrayerPhaseState
import com.namazcounter.domain.fusion.RawSensorEvent
import com.namazcounter.domain.fusion.StateMachineStepOutput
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

/** Per-tag group summary (mode, tempo, occlusion, placement) in [PhoneReplayReport]. */
data class TagGroupSummary(
    val tag: String,
    val sessions: Int,
    val exactMatches: Int,
    val falseRakats: Int,
    val missedRakats: Int,
    val silentMisses: Int,
) {
    val exactAccuracy: Double
        get() = if (sessions > 0) exactMatches.toDouble() / sessions.toDouble() else 1.0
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
    val missedSujoodWarnings: Int = 0,
    val bridgedRakats: Int = 0,
    val sajdaSahwEvents: Int = 0,
    val silentMisses: Int = 0,
    val mode: TrackingMode = TrackingMode.POCKET_CHEST,
    val tempo: String = "normal",
    val occlusion: String = "none",
    val placement: String = mode.storageKey,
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
    val totalUncertainEvents: Int = 0,
    val totalSilentMisses: Int = 0,
    val byTag: Map<String, TagGroupSummary> = emptyMap(),
)

/**
 * Deterministic JVM replay runner evaluating Detection V3 [FusionEngine] on recorded phone
 * sensor CSVs (Pocket Chest, Pocket Trouser, Prayer Mat) AND Camera pose CSVs (`POSE` / `POSE_OCCLUDED`).
 *
 * Reports exact accuracy, false/missed rakats, per-step precision & recall, UNCERTAIN count,
 * silent misses (missed rakats without any UNCERTAIN or missed-sujood event), and tag-grouped summaries.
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

        var uncertainCount = 0
        var missedSujoodCount = 0
        var bridgedCount = 0
        var sajdaSahwCount = 0
        var prevObservedPosture = Posture.UNKNOWN
        var prevEmittedPhase: PrayerPhaseState? = null
        val predictedOnsets = mutableListOf<Pair<Long, Posture>>()

        fun recordStepOutput(nowMs: Long, out: StateMachineStepOutput) {
            when (out.eventType) {
                FusionEventType.UNCERTAIN_RAKAT -> uncertainCount += 1
                FusionEventType.MISSED_SUJOOD_WARNING -> missedSujoodCount += 1
                FusionEventType.SAJDA_SAHW_DETECTED -> sajdaSahwCount += 1
                FusionEventType.RAKAT_COUNTED -> if (out.isBridgedOcclusion) bridgedCount += 1
                else -> Unit
            }
            val obs = out.uiPosture
            if (obs != Posture.UNKNOWN) {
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

        val isCameraPoseReplay = meta.mode == TrackingMode.CAMERA || session.poseFrames.isNotEmpty()
        if (isCameraPoseReplay && session.poseFrames.isNotEmpty()) {
            for (poseRow in session.poseFrames) {
                val out = if (poseRow.frame != null) {
                    engine.stepCameraPose(
                        poseFrame = poseRow.frame,
                        gravityX = poseRow.gravityX,
                        gravityY = poseRow.gravityY,
                        gravityZ = poseRow.gravityZ,
                        targetMemoryActive = poseRow.targetMemoryActive,
                    )
                } else {
                    engine.stepCameraTargetOccluded(
                        timestampMs = poseRow.timestampNanos / 1_000_000L,
                        targetMemoryActive = poseRow.targetMemoryActive,
                    )
                }
                recordStepOutput(engine.lastFrameTimestampMs, out)
            }
        } else {
            val rawEv = RawSensorEvent()
            val stepListener = FusionEngine.StepListener { out ->
                recordStepOutput(engine.lastFrameTimestampMs, out)
            }
            for (row in session.events) {
                rawEv.set(row.type, row.v0, row.v1, row.v2, row.v3, row.timestampNanos, row.accuracy)
                engine.onRawEvent(rawEv, stepListener)
            }
        }
        engine.stopSession()

        val predicted = engine.stateMachine.completedRakats
        val expected = meta.expectedRakats
        val falseRakats = (predicted - expected).coerceAtLeast(0)
        val missedRakats = (expected - predicted).coerceAtLeast(0)
        val surfacedMissEvents = uncertainCount + missedSujoodCount
        val silentMisses = (missedRakats - surfacedMissEvents).coerceAtLeast(0)

        val durationMs = if (isCameraPoseReplay && session.poseFrames.size >= 2) {
            ((session.poseFrames.last().timestampNanos - session.poseFrames.first().timestampNanos) / 1_000_000L).coerceAtLeast(0L)
        } else if (session.events.size >= 2) {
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
            missedSujoodWarnings = missedSujoodCount,
            bridgedRakats = bridgedCount,
            sajdaSahwEvents = sajdaSahwCount,
            silentMisses = silentMisses,
            mode = meta.mode,
            tempo = meta.tempo,
            occlusion = meta.occlusion,
            placement = meta.placement,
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
        val totalUncertain = outcomes.sumOf { it.uncertainRakatEvents }
        val totalSilentMisses = outcomes.sumOf { it.silentMisses }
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

        // Group results by metadata tags (mode, tempo, occlusion, placement)
        val tagBuckets = LinkedHashMap<String, MutableList<PhoneSessionReplayOutcome>>()
        for (o in outcomes) {
            val tags = listOf(
                "mode:${o.mode.storageKey}",
                "tempo:${o.tempo}",
                "occlusion:${o.occlusion}",
                "placement:${o.placement}",
            )
            for (tag in tags) {
                tagBuckets.getOrPut(tag) { mutableListOf() }.add(o)
            }
        }
        val byTag = tagBuckets.mapValues { (tag, list) ->
            TagGroupSummary(
                tag = tag,
                sessions = list.size,
                exactMatches = list.count { it.exactMatch },
                falseRakats = list.sumOf { it.falseRakats },
                missedRakats = list.sumOf { it.missedRakats },
                silentMisses = list.sumOf { it.silentMisses },
            )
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
            totalUncertainEvents = totalUncertain,
            totalSilentMisses = totalSilentMisses,
            byTag = byTag,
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
