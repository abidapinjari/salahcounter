package com.namazcounter.replay

import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.CrownOrientation
import com.namazcounter.domain.PrayerHandStyle
import com.namazcounter.domain.WatchPostureAnchors
import com.namazcounter.domain.WristSide

/** One recorded 9-axis watch IMU sample from a CSV session file. */
data class ReplaySample(
    val timestampMs: Long,
    val gx: Float,
    val gy: Float,
    val gz: Float,
    val ax: Float,
    val ay: Float,
    val az: Float,
    val wx: Float,
    val wy: Float,
    val wz: Float,
)

/** Companion `.meta.json` descriptor for a recorded watch prayer session. */
data class ReplayMetadata(
    val sessionId: String,
    val prayerId: String = "fajr_fard",
    val prayerName: String = "Fajr",
    val targetRakats: Int = 2,
    val expectedRakats: Int = 2,
    val wristSide: WristSide = WristSide.LEFT,
    val crownOrientation: CrownOrientation = CrownOrientation.CROWN_RIGHT,
    val handStyle: PrayerHandStyle = PrayerHandStyle.FOLDED_CHEST,
    val nominalHz: Int = 50,
    val anchors: WatchPostureAnchors? = null,
)

data class RecordedSession(
    val metadata: ReplayMetadata,
    val samples: List<ReplaySample>,
)

data class SessionReplayOutcome(
    val sessionId: String,
    val expectedRakats: Int,
    val predictedRakats: Int,
    val exactMatch: Boolean,
    val falseExtraCount: Int,
    val missCount: Int,
    val confidence: CounterConfidence,
    val missedSujoodWarnings: Int,
    val gapEvents: Int,
    val processedSamples: Int,
)

data class ReplayMetrics(
    val totalSessions: Int,
    val exactMatches: Int,
    val exactSessionAccuracy: Double,
    val sessionsWithFalseExtras: Int,
    val totalFalseExtras: Int,
    val sessionsWithMisses: Int,
    val totalMisses: Int,
    val outcomes: List<SessionReplayOutcome>,
)

/** Side-by-side 50 Hz full-rate vs 25 Hz downsampled ablation metrics. */
data class DownsamplingAblationReport(
    val fullRateMetrics: ReplayMetrics,
    val downsampled25HzMetrics: ReplayMetrics,
) {
    val accuracyDelta: Double
        get() = downsampled25HzMetrics.exactSessionAccuracy - fullRateMetrics.exactSessionAccuracy
}
