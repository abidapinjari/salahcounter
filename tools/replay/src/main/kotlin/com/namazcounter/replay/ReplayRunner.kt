package com.namazcounter.replay

import com.namazcounter.domain.CaptureSource
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.SessionConfig
import com.namazcounter.domain.WatchPostureAnchors
import com.namazcounter.domain.WatchPrayerRecognitionEngine
import java.io.File

/**
 * Deterministic offline replay & ablation engine evaluating [WatchPrayerRecognitionEngine]
 * over recorded CSV + `.meta.json` watch sessions.
 */
object ReplayRunner {

    /**
     * Replays one [RecordedSession] with optional integer downsampling [decimationFactor]
     * (`1` = full rate e.g. 50 Hz; `2` = half rate e.g. 50 Hz -> 25 Hz ablation).
     */
    fun replaySession(
        session: RecordedSession,
        decimationFactor: Int = 1,
    ): SessionReplayOutcome {
        require(decimationFactor >= 1) { "decimationFactor must be >= 1" }
        val meta = session.metadata
        val prayer = Prayer(
            id = meta.prayerId,
            name = meta.prayerName,
            rakats = meta.targetRakats.coerceIn(1, 12),
        )
        val config = SessionConfig(
            prayer = prayer,
            captureSource = CaptureSource.WATCH_WRIST,
            wristSide = meta.wristSide,
            crownOrientation = meta.crownOrientation,
            handStyle = meta.handStyle,
        )
        val anchors = meta.anchors ?: WatchPostureAnchors.defaultFor(meta.handStyle)
        val engine = WatchPrayerRecognitionEngine(
            config = config,
            anchors = anchors,
        )

        var processed = 0
        var gapEvents = 0
        var lastTimestamp = 0L

        for (i in session.samples.indices) {
            if (i % decimationFactor != 0) continue
            val s = session.samples[i]
            val step = engine.processSample(
                gx = s.gx, gy = s.gy, gz = s.gz,
                ax = s.ax, ay = s.ay, az = s.az,
                wx = s.wx, wy = s.wy, wz = s.wz,
                nowMs = s.timestampMs,
            )
            processed++
            if (step.snapshot.gapDetected) gapEvents++
            lastTimestamp = s.timestampMs
        }

        val finalResult = engine.stopSession(endedAtMs = lastTimestamp)
        val predicted = finalResult.completedRakats
        val expected = meta.expectedRakats
        val falseExtra = (predicted - expected).coerceAtLeast(0)
        val miss = (expected - predicted).coerceAtLeast(0)

        return SessionReplayOutcome(
            sessionId = meta.sessionId,
            expectedRakats = expected,
            predictedRakats = predicted,
            exactMatch = predicted == expected,
            falseExtraCount = falseExtra,
            missCount = miss,
            confidence = finalResult.confidence,
            missedSujoodWarnings = finalResult.missedSujoodWarnings,
            gapEvents = gapEvents,
            processedSamples = processed,
        )
    }

    /** Evaluates a batch of sessions and aggregates exact-session accuracy, false extras, and misses. */
    fun evaluateBatch(
        sessions: List<RecordedSession>,
        decimationFactor: Int = 1,
    ): ReplayMetrics {
        val outcomes = sessions.map { replaySession(it, decimationFactor = decimationFactor) }
        val total = outcomes.size
        val exact = outcomes.count { it.exactMatch }
        val accuracy = if (total > 0) exact.toDouble() / total.toDouble() else 0.0
        val extraSessions = outcomes.count { it.falseExtraCount > 0 }
        val totalExtras = outcomes.sumOf { it.falseExtraCount }
        val missSessions = outcomes.count { it.missCount > 0 }
        val totalMisses = outcomes.sumOf { it.missCount }

        return ReplayMetrics(
            totalSessions = total,
            exactMatches = exact,
            exactSessionAccuracy = accuracy,
            sessionsWithFalseExtras = extraSessions,
            totalFalseExtras = totalExtras,
            sessionsWithMisses = missSessions,
            totalMisses = totalMisses,
            outcomes = outcomes,
        )
    }

    /** Runs full-rate (50 Hz, decimation = 1) vs downsampled (25 Hz, decimation = 2) ablation. */
    fun run50HzTo25HzAblation(sessions: List<RecordedSession>): DownsamplingAblationReport {
        val fullRate = evaluateBatch(sessions, decimationFactor = 1)
        val halfRate = evaluateBatch(sessions, decimationFactor = 2)
        return DownsamplingAblationReport(
            fullRateMetrics = fullRate,
            downsampled25HzMetrics = halfRate,
        )
    }
}

fun main(args: Array<String>) {
    val dirPath = args.firstOrNull() ?: "."
    val sessions = ReplayLoader.loadDirectory(File(dirPath))
    if (sessions.isEmpty()) {
        println("No recorded *.csv sessions found in $dirPath")
        return
    }
    val report = ReplayRunner.run50HzTo25HzAblation(sessions)
    println("Namaz Counter Replay Harness — ${sessions.size} session(s)")
    println(
        "50Hz Full-Rate: exact=${report.fullRateMetrics.exactMatches}/${report.fullRateMetrics.totalSessions} " +
            "(${(report.fullRateMetrics.exactSessionAccuracy * 100).toInt()}%), " +
            "falseExtras=${report.fullRateMetrics.totalFalseExtras}, misses=${report.fullRateMetrics.totalMisses}"
    )
    println(
        "25Hz Ablation : exact=${report.downsampled25HzMetrics.exactMatches}/${report.downsampled25HzMetrics.totalSessions} " +
            "(${(report.downsampled25HzMetrics.exactSessionAccuracy * 100).toInt()}%), " +
            "falseExtras=${report.downsampled25HzMetrics.totalFalseExtras}, misses=${report.downsampled25HzMetrics.totalMisses}"
    )
}
