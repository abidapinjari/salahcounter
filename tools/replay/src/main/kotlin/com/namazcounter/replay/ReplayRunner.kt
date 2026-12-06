package com.namazcounter.replay

import com.namazcounter.domain.CaptureSource
import com.namazcounter.domain.PostureLabel
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.SessionConfig
import com.namazcounter.domain.WatchPostureAnchors
import com.namazcounter.domain.WatchPrayerRecognitionEngine
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Deterministic offline replay, sensor ablation, and Leave-One-Subject-Out (LOSO) tuning harness
 * evaluating [WatchPrayerRecognitionEngine] over recorded `.csv` + `.meta.json` watch sessions.
 */
object ReplayRunner {

    val DEFAULT_TUNING = ReplayTuningConfig()

    /**
     * Conservative candidate tuning grid evaluated ONLY on `N-1` training folds during LOSO;
     * production defaults (`25° / 32° / 600 ms`) are preferred on ties.
     */
    val DEFAULT_TUNING_GRID: List<ReplayTuningConfig> = listOf(
        ReplayTuningConfig(entryThresholdDeg = 25f, exitThresholdDeg = 32f, minHoldMs = 600L),
        ReplayTuningConfig(entryThresholdDeg = 22f, exitThresholdDeg = 30f, minHoldMs = 600L),
        ReplayTuningConfig(entryThresholdDeg = 28f, exitThresholdDeg = 35f, minHoldMs = 600L),
        ReplayTuningConfig(entryThresholdDeg = 25f, exitThresholdDeg = 32f, minHoldMs = 500L),
        ReplayTuningConfig(entryThresholdDeg = 25f, exitThresholdDeg = 32f, minHoldMs = 700L),
    )

    /**
     * Replays one [RecordedSession] with optional integer downsampling [decimationFactor]
     * (`1` = full rate e.g. 50 Hz; `2` = half rate e.g. 50 Hz -> 25 Hz ablation),
     * [channelMode] sensor ablation masking, and classifier [tuning].
     */
    fun replaySession(
        session: RecordedSession,
        decimationFactor: Int = 1,
        channelMode: SensorChannelMode = SensorChannelMode.GRAVITY_LINACCEL_GYRO,
        tuning: ReplayTuningConfig = DEFAULT_TUNING,
    ): SessionReplayOutcome {
        require(decimationFactor >= 1) { "decimationFactor must be >= 1" }
        val meta = session.metadata
        val prayer = Prayer(
            id = meta.prayerId,
            name = meta.prayerName,
            rakats = meta.targetRakats.coerceIn(1, 20),
        )
        val config = SessionConfig(
            prayer = prayer,
            captureSource = CaptureSource.WATCH_WRIST,
            wristSide = meta.wristSide,
            crownOrientation = meta.crownOrientation,
            handStyle = meta.handStyle,
            minHoldMs = tuning.minHoldMs,
            graceMs = tuning.graceMs,
        )
        val anchors = meta.anchors ?: WatchPostureAnchors.defaultFor(meta.handStyle)
        val engine = WatchPrayerRecognitionEngine(
            config = config,
            anchors = anchors,
            entryThresholdDeg = tuning.entryThresholdDeg,
            exitThresholdDeg = tuning.exitThresholdDeg,
        )

        val useLinAccel = channelMode != SensorChannelMode.GRAVITY_ONLY
        val useGyro = channelMode == SensorChannelMode.GRAVITY_LINACCEL_GYRO

        var processed = 0
        var gapEvents = 0
        var lastTimestamp = 0L
        var inSajda2 = false
        var sujud2ExitTimestampMs = -1L
        val exitSujud2Latencies = mutableListOf<Long>()

        for (i in session.samples.indices) {
            if (i % decimationFactor != 0) continue
            val s = session.samples[i]
            val step = engine.processSample(
                gx = s.gx,
                gy = s.gy,
                gz = s.gz,
                ax = if (useLinAccel) s.ax else 0f,
                ay = if (useLinAccel) s.ay else 0f,
                az = if (useLinAccel) s.az else 0f,
                wx = if (useGyro) s.wx else 0f,
                wy = if (useGyro) s.wy else 0f,
                wz = if (useGyro) s.wz else 0f,
                nowMs = s.timestampMs,
            )
            processed++
            if (step.snapshot.gapDetected) gapEvents++
            val c = step.snapshot.counter
            if (c.sajdasInCurrent >= 2) {
                inSajda2 = true
                if (step.snapshot.rawLabel != PostureLabel.SAJDA && sujud2ExitTimestampMs < 0L) {
                    sujud2ExitTimestampMs = s.timestampMs
                } else if (step.snapshot.rawLabel == PostureLabel.SAJDA) {
                    sujud2ExitTimestampMs = -1L
                }
            }
            if (step.rakatCompleted) {
                if (inSajda2 && sujud2ExitTimestampMs >= 0L) {
                    exitSujud2Latencies += (s.timestampMs - sujud2ExitTimestampMs).coerceAtLeast(0L)
                }
                inSajda2 = false
                sujud2ExitTimestampMs = -1L
            } else if (c.sajdasInCurrent < 2 && inSajda2) {
                inSajda2 = false
                sujud2ExitTimestampMs = -1L
            }
            lastTimestamp = s.timestampMs
        }

        val finalResult = engine.stopSession(endedAtMs = lastTimestamp)
        val predicted = finalResult.completedRakats
        val expected = meta.expectedRakats
        val falseExtra = (predicted - expected).coerceAtLeast(0)
        val miss = (expected - predicted).coerceAtLeast(0)

        return SessionReplayOutcome(
            sessionId = meta.sessionId,
            participantId = meta.participantId,
            expectedRakats = expected,
            predictedRakats = predicted,
            exactMatch = predicted == expected,
            falseExtraCount = falseExtra,
            missCount = miss,
            confidence = finalResult.confidence,
            missedSujoodWarnings = finalResult.missedSujoodWarnings,
            gapEvents = gapEvents,
            processedSamples = processed,
            exitSujud2LatenciesMs = exitSujud2Latencies,
        )
    }

    /** Evaluates a batch of sessions and aggregates exact-session accuracy, false extras, and misses. */
    fun evaluateBatch(
        sessions: List<RecordedSession>,
        decimationFactor: Int = 1,
        channelMode: SensorChannelMode = SensorChannelMode.GRAVITY_LINACCEL_GYRO,
        tuning: ReplayTuningConfig = DEFAULT_TUNING,
    ): ReplayMetrics {
        val outcomes = sessions.map {
            replaySession(
                session = it,
                decimationFactor = decimationFactor,
                channelMode = channelMode,
                tuning = tuning,
            )
        }
        return aggregateOutcomes(outcomes)
    }

    /** Runs full-rate (50 Hz, decimation = 1) vs downsampled (25 Hz, decimation = 2) ablation. */
    fun run50HzTo25HzAblation(
        sessions: List<RecordedSession>,
        channelMode: SensorChannelMode = SensorChannelMode.GRAVITY_LINACCEL_GYRO,
        tuning: ReplayTuningConfig = DEFAULT_TUNING,
    ): DownsamplingAblationReport {
        val fullRate = evaluateBatch(sessions, decimationFactor = 1, channelMode = channelMode, tuning = tuning)
        val halfRate = evaluateBatch(sessions, decimationFactor = 2, channelMode = channelMode, tuning = tuning)
        return DownsamplingAblationReport(
            fullRateMetrics = fullRate,
            downsampled25HzMetrics = halfRate,
        )
    }

    /**
     * Executes the complete 2x3 ablation matrix:
     * `{50 Hz (1x), 25 Hz (2x)} x {Gravity, Gravity+LinAccel, Gravity+LinAccel+Gyro}`.
     */
    fun runFullSensorAndRateAblation(
        sessions: List<RecordedSession>,
        tuning: ReplayTuningConfig = DEFAULT_TUNING,
    ): FullAblationMatrixReport {
        val rates = listOf("50Hz" to 1, "25Hz" to 2)
        val rows = buildList {
            for ((rateLabel, decimation) in rates) {
                for (mode in SensorChannelMode.entries) {
                    add(
                        SensorAblationRow(
                            rateLabel = rateLabel,
                            decimationFactor = decimation,
                            channelMode = mode,
                            metrics = evaluateBatch(
                                sessions = sessions,
                                decimationFactor = decimation,
                                channelMode = mode,
                                tuning = tuning,
                            ),
                        ),
                    )
                }
            }
        }
        return FullAblationMatrixReport(rows = rows)
    }

    /**
     * Executes Leave-One-Subject-Out (LOSO) cross-validation split strictly by [ReplayMetadata.participantId].
     * For each held-out participant:
     * - Tunes candidate [ReplayTuningConfig] strictly on the `N - 1` training participants
     *   (heavily penalizing false extras over misses, tie-breaking toward [DEFAULT_TUNING]).
     * - Evaluates the selected config ONLY on the unseen held-out participant's sessions.
     */
    fun runLosoTuning(
        sessions: List<RecordedSession>,
        candidateGrid: List<ReplayTuningConfig> = DEFAULT_TUNING_GRID,
        decimationFactor: Int = 1,
        channelMode: SensorChannelMode = SensorChannelMode.GRAVITY_LINACCEL_GYRO,
    ): LosoReport {
        require(candidateGrid.isNotEmpty()) { "candidateGrid must not be empty" }
        val byParticipant = sessions.groupBy { it.metadata.participantId }.toSortedMap()
        if (byParticipant.size <= 1) {
            val metrics = evaluateBatch(sessions, decimationFactor, channelMode, candidateGrid.first())
            val pid = byParticipant.keys.firstOrNull() ?: "P01"
            return LosoReport(
                folds = listOf(
                    LosoFoldOutcome(
                        heldOutParticipant = pid,
                        selectedConfig = candidateGrid.first(),
                        trainMetrics = metrics,
                        heldOutMetrics = metrics,
                    ),
                ),
                aggregateHeldOutMetrics = metrics,
            )
        }

        val folds = mutableListOf<LosoFoldOutcome>()
        val heldOutOutcomes = mutableListOf<SessionReplayOutcome>()

        for ((heldOutParticipant, testSessions) in byParticipant) {
            val trainSessions = sessions.filter { it.metadata.participantId != heldOutParticipant }

            var bestConfig = candidateGrid.first()
            var bestTrainMetrics = evaluateBatch(trainSessions, decimationFactor, channelMode, bestConfig)
            var bestScore = trainingObjectiveCost(bestTrainMetrics, bestConfig)

            for (i in 1 until candidateGrid.size) {
                val cfg = candidateGrid[i]
                val m = evaluateBatch(trainSessions, decimationFactor, channelMode, cfg)
                val cost = trainingObjectiveCost(m, cfg)
                if (cost < bestScore) {
                    bestScore = cost
                    bestConfig = cfg
                    bestTrainMetrics = m
                }
            }

            val heldOutMetrics = evaluateBatch(testSessions, decimationFactor, channelMode, bestConfig)
            heldOutOutcomes += heldOutMetrics.outcomes
            folds += LosoFoldOutcome(
                heldOutParticipant = heldOutParticipant,
                selectedConfig = bestConfig,
                trainMetrics = bestTrainMetrics,
                heldOutMetrics = heldOutMetrics,
            )
        }

        return LosoReport(
            folds = folds,
            aggregateHeldOutMetrics = aggregateOutcomes(heldOutOutcomes),
        )
    }

    /**
     * Safety-first objective: false extra rakats carry 10x penalty vs misses, and ties strictly prefer
     * configs closest to production defaults (`25° / 32° / 600 ms`) to prevent overfitting.
     */
    private fun trainingObjectiveCost(metrics: ReplayMetrics, cfg: ReplayTuningConfig): Double {
        val errorCost = metrics.totalFalseExtras * 10.0 + metrics.totalMisses * 1.0 +
            (metrics.totalSessions - metrics.exactMatches) * 0.5
        val regularization = (
            abs(cfg.entryThresholdDeg - DEFAULT_TUNING.entryThresholdDeg) +
                abs(cfg.exitThresholdDeg - DEFAULT_TUNING.exitThresholdDeg) +
                abs(cfg.minHoldMs - DEFAULT_TUNING.minHoldMs) / 100.0
            ) * 1e-4
        return errorCost + regularization
    }

    private fun aggregateOutcomes(outcomes: List<SessionReplayOutcome>): ReplayMetrics {
        val total = outcomes.size
        val exact = outcomes.count { it.exactMatch }
        val accuracy = if (total > 0) exact.toDouble() / total.toDouble() else 0.0
        val extraSessions = outcomes.count { it.falseExtraCount > 0 }
        val totalExtras = outcomes.sumOf { it.falseExtraCount }
        val missSessions = outcomes.count { it.missCount > 0 }
        val totalMisses = outcomes.sumOf { it.missCount }
        val allLatencies = outcomes.flatMap { it.exitSujud2LatenciesMs }.sorted()

        return ReplayMetrics(
            totalSessions = total,
            exactMatches = exact,
            exactSessionAccuracy = accuracy,
            sessionsWithFalseExtras = extraSessions,
            totalFalseExtras = totalExtras,
            sessionsWithMisses = missSessions,
            totalMisses = totalMisses,
            outcomes = outcomes,
            exitSujud2LatencyP50Ms = percentile(allLatencies, 0.50),
            exitSujud2LatencyP95Ms = percentile(allLatencies, 0.95),
        )
    }

    private fun percentile(sorted: List<Long>, p: Double): Long {
        if (sorted.isEmpty()) return 0L
        val idx = (ceil(p * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }
}

fun main(args: Array<String>) {
    val dirPath = args.firstOrNull() ?: "."
    val sessions = ReplayLoader.loadDirectory(File(dirPath))
    if (sessions.isEmpty()) {
        println("No recorded *.csv sessions found in $dirPath")
        return
    }

    println("Namaz Counter Replay & Sensor Ablation Harness — ${sessions.size} session(s)")
    val matrix = ReplayRunner.runFullSensorAndRateAblation(sessions)
    println("--- 2x3 Rate x Sensor Ablation Matrix (Default 25°/32°/600ms) ---")
    for (row in matrix.rows) {
        val m = row.metrics
        println(
            "${row.rateLabel} | ${row.channelMode.label.padEnd(22)} | " +
                "exact=${m.exactMatches}/${m.totalSessions} (${(m.exactSessionAccuracy * 100).toInt()}%) | " +
                "falseExtras=${m.totalFalseExtras} | misses=${m.totalMisses} | " +
                "exitS2 p50=${m.exitSujud2LatencyP50Ms}ms p95=${m.exitSujud2LatencyP95Ms}ms",
        )
    }

    val loso = ReplayRunner.runLosoTuning(sessions, decimationFactor = 2)
    println("--- LOSO Held-Out Evaluation (25 Hz, Gravity+LinAccel+Gyro) ---")
    for (fold in loso.folds) {
        val hm = fold.heldOutMetrics
        println(
            "Fold ${fold.heldOutParticipant}: cfg=(${fold.selectedConfig.entryThresholdDeg}°/${fold.selectedConfig.exitThresholdDeg}°/${fold.selectedConfig.minHoldMs}ms) " +
                "heldOut=${hm.exactMatches}/${hm.totalSessions} (${(hm.exactSessionAccuracy * 100).toInt()}%) " +
                "falseExtras=${hm.totalFalseExtras} misses=${hm.totalMisses} " +
                "exitS2 p50=${hm.exitSujud2LatencyP50Ms}ms p95=${hm.exitSujud2LatencyP95Ms}ms",
        )
    }
    val agg = loso.aggregateHeldOutMetrics
    println(
        "Aggregate Held-Out LOSO: exact=${agg.exactMatches}/${agg.totalSessions} " +
            "(${(agg.exactSessionAccuracy * 100).toInt()}%), falseExtras=${agg.totalFalseExtras}, " +
            "misses=${agg.totalMisses}, exitS2 p50=${agg.exitSujud2LatencyP50Ms}ms, p95=${agg.exitSujud2LatencyP95Ms}ms",
    )
}
