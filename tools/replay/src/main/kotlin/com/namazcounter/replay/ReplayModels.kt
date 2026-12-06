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
    val participantId: String = "P01",
    val prayerId: String = "fajr_fard",
    val prayerName: String = "Fajr",
    val targetRakats: Int = 2,
    val expectedRakats: Int = 2,
    val wristSide: WristSide = WristSide.LEFT,
    val crownOrientation: CrownOrientation = CrownOrientation.CROWN_RIGHT,
    val handStyle: PrayerHandStyle = PrayerHandStyle.FOLDED_CHEST,
    val nominalHz: Int = 50,
    val expectedMissedSujoodWarnings: Int? = null,
    val expectUncertainConfidence: Boolean = false,
    val expectGapEvents: Boolean = false,
    val anchors: WatchPostureAnchors? = null,
)

data class RecordedSession(
    val metadata: ReplayMetadata,
    val samples: List<ReplaySample>,
)

/** Sensor channel ablation modes (strictly zero barometer/altimeter across all modes). */
enum class SensorChannelMode(val label: String) {
    GRAVITY_ONLY("Gravity"),
    GRAVITY_AND_LINACCEL("Gravity+LinAccel"),
    GRAVITY_LINACCEL_GYRO("Gravity+LinAccel+Gyro"),
}

/** Tunable classifier hysteresis and dwell bounds evaluated exclusively via held-out LOSO splits. */
data class ReplayTuningConfig(
    val entryThresholdDeg: Float = 25f,
    val exitThresholdDeg: Float = 32f,
    val minHoldMs: Long = 600L,
    val graceMs: Long = 1200L,
) {
    init {
        require(entryThresholdDeg > 0f && exitThresholdDeg > entryThresholdDeg) {
            "exitThresholdDeg ($exitThresholdDeg) must be > entryThresholdDeg ($entryThresholdDeg) > 0"
        }
        require(minHoldMs >= 200L && graceMs >= 100L) {
            "Invalid dwell bounds: minHoldMs=$minHoldMs, graceMs=$graceMs"
        }
    }
}

data class SessionReplayOutcome(
    val sessionId: String,
    val participantId: String = "P01",
    val expectedRakats: Int,
    val predictedRakats: Int,
    val exactMatch: Boolean,
    val falseExtraCount: Int,
    val missCount: Int,
    val confidence: CounterConfidence,
    val missedSujoodWarnings: Int,
    val gapEvents: Int,
    val processedSamples: Int,
    val exitSujud2LatenciesMs: List<Long> = emptyList(),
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
    val exitSujud2LatencyP50Ms: Long = 0L,
    val exitSujud2LatencyP95Ms: Long = 0L,
)

/** Side-by-side 50 Hz full-rate vs 25 Hz downsampled ablation metrics. */
data class DownsamplingAblationReport(
    val fullRateMetrics: ReplayMetrics,
    val downsampled25HzMetrics: ReplayMetrics,
) {
    val accuracyDelta: Double
        get() = downsampled25HzMetrics.exactSessionAccuracy - fullRateMetrics.exactSessionAccuracy
}

/** One cell of the `{50 Hz, 25 Hz} x {Gravity, Gravity+LinAccel, Gravity+LinAccel+Gyro}` matrix. */
data class SensorAblationRow(
    val rateLabel: String,
    val decimationFactor: Int,
    val channelMode: SensorChannelMode,
    val metrics: ReplayMetrics,
)

/** Complete 2x3 rate-and-sensor ablation report. */
data class FullAblationMatrixReport(
    val rows: List<SensorAblationRow>,
) {
    fun rowFor(decimationFactor: Int, channelMode: SensorChannelMode): SensorAblationRow? =
        rows.firstOrNull { it.decimationFactor == decimationFactor && it.channelMode == channelMode }
}

/** Result of one Leave-One-Subject-Out (LOSO) cross-validation fold. */
data class LosoFoldOutcome(
    val heldOutParticipant: String,
    val selectedConfig: ReplayTuningConfig,
    val trainMetrics: ReplayMetrics,
    val heldOutMetrics: ReplayMetrics,
)

/** Aggregated Leave-One-Subject-Out (LOSO) held-out evaluation report. */
data class LosoReport(
    val folds: List<LosoFoldOutcome>,
    val aggregateHeldOutMetrics: ReplayMetrics,
)
