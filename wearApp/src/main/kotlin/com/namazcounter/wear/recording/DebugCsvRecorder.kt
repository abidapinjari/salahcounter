package com.namazcounter.wear.recording

import com.namazcounter.domain.CrownOrientation
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.PrayerHandStyle
import com.namazcounter.domain.WatchPostureAnchors
import com.namazcounter.domain.WristSide
import com.namazcounter.wear.BuildConfig
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.util.Locale
import java.util.UUID

/**
 * Lightweight monotonic timestamp-gap telemetry tracker driven by
 * `SystemClock.elapsedRealtimeNanos()` on the dedicated sensor HandlerThread.
 */
class SensorTimingStats(
    private val gapThresholdMs: Long = 1_000L,
) {
    private var firstNanos: Long = -1L
    private var lastNanos: Long = -1L

    var sampleCount: Long = 0L
        private set
    var maxGapMs: Long = 0L
        private set
    var gapsOverThreshold: Int = 0
        private set

    val elapsedMs: Long
        get() = if (firstNanos >= 0L && lastNanos >= firstNanos) {
            (lastNanos - firstNanos) / 1_000_000L
        } else {
            0L
        }

    fun onSampleNanos(elapsedRealtimeNanos: Long): Long {
        if (firstNanos < 0L) {
            firstNanos = elapsedRealtimeNanos
            lastNanos = elapsedRealtimeNanos
            sampleCount = 1L
            return 0L
        }
        val deltaNanos = elapsedRealtimeNanos - lastNanos
        if (deltaNanos < 0L) {
            // Ignore out-of-order monotonic glitch
            return 0L
        }
        val deltaMs = deltaNanos / 1_000_000L
        lastNanos = elapsedRealtimeNanos
        sampleCount++
        if (deltaMs > maxGapMs) {
            maxGapMs = deltaMs
        }
        if (deltaMs > gapThresholdMs) {
            gapsOverThreshold++
        }
        return deltaMs
    }

    fun reset() {
        firstNanos = -1L
        lastNanos = -1L
        sampleCount = 0L
        maxGapMs = 0L
        gapsOverThreshold = 0
    }
}

/** Final summary emitted when a Stage 1 debug CSV recording finishes. */
data class DebugRecordingSummary(
    val sessionUuid: String,
    val csvFile: File,
    val metaFile: File,
    val sampleCount: Long,
    val durationMs: Long,
    val maxGapMs: Long,
    val gapsOver1Sec: Int,
)

/**
 * Stage 1 labeled prayer dataset recorder for Wear OS.
 *
 * - Strictly gated behind `BuildConfig.DEBUG || BuildConfig.INTERNAL_BETA_RECORDER` (OFF by default).
 * - Writes `<uuid>.csv` and `<uuid>.meta.json` into app-private `filesDir/debug_recordings/`.
 * - Output schema matches `:tools:replay` (`ReplayLoader`) 1:1 with zero post-processing needed.
 * - All disk writes are intended to execute on the service's dedicated `HandlerThread`.
 */
class DebugCsvRecorder(
    private val baseFilesDir: File,
    private val featureAllowed: Boolean = isFeatureAvailable,
    private val deviceModel: String = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim(),
    private val androidSdkInt: Int = android.os.Build.VERSION.SDK_INT,
) {
    private var writer: BufferedWriter? = null
    private var activeUuid: String? = null
    private var activeCsvFile: File? = null
    private var activeMetaFile: File? = null
    private var activePrayer: Prayer? = null
    private var activeWrist: WristSide = WristSide.LEFT
    private var activeCrown: CrownOrientation = CrownOrientation.CROWN_RIGHT
    private var activeHandStyle: PrayerHandStyle = PrayerHandStyle.FOLDED_CHEST
    private var activeAnchors: WatchPostureAnchors? = null
    private var activeNominalHz: Int = 50
    private var startedAtEpochMs: Long = 0L
    private var firstSampleNanos: Long = -1L
    private var samplesSinceFlush: Int = 0
    private val timingStats = SensorTimingStats(gapThresholdMs = 1_000L)

    val isRecording: Boolean
        get() = writer != null

    val currentSessionUuid: String?
        get() = activeUuid

    fun recordingsDir(): File = File(baseFilesDir, RECORDINGS_SUBDIR)

    fun savedRecordingCount(): Int {
        val dir = recordingsDir()
        if (!dir.isDirectory) return 0
        return dir.listFiles { f -> f.isFile && f.name.endsWith(".csv") }?.size ?: 0
    }

    /**
     * Begins recording `<uuid>.csv` and initial `<uuid>.meta.json`.
     * Returns the generated UUID, or `null` if recording is gated off in release builds.
     */
    fun start(
        prayer: Prayer,
        wristSide: WristSide,
        crownOrientation: CrownOrientation,
        handStyle: PrayerHandStyle,
        anchors: WatchPostureAnchors,
        nominalHz: Int = 50,
        startedEpochMs: Long = System.currentTimeMillis(),
        sessionUuid: String = UUID.randomUUID().toString(),
    ): String? {
        if (!featureAllowed) return null
        if (isRecording) stop(expectedRakats = activePrayer?.rakats ?: prayer.rakats)

        val dir = recordingsDir()
        if (!dir.exists()) {
            dir.mkdirs()
        }

        val csvFile = File(dir, "$sessionUuid.csv")
        val metaFile = File(dir, "$sessionUuid.meta.json")

        val bw = BufferedWriter(FileWriter(csvFile, false), 16 * 1024)
        bw.write("timestamp_ms,gx,gy,gz,ax,ay,az,wx,wy,wz\n")
        bw.flush()

        writer = bw
        activeUuid = sessionUuid
        activeCsvFile = csvFile
        activeMetaFile = metaFile
        activePrayer = prayer
        activeWrist = wristSide
        activeCrown = crownOrientation
        activeHandStyle = handStyle
        activeAnchors = anchors
        activeNominalHz = nominalHz
        startedAtEpochMs = startedEpochMs
        firstSampleNanos = -1L
        samplesSinceFlush = 0
        timingStats.reset()

        // Write initial metadata immediately so even an abrupt kill leaves a valid companion file
        writeMetaJson(
            file = metaFile,
            expectedRakats = prayer.rakats,
            endedEpochMs = startedEpochMs,
        )
        return sessionUuid
    }

    /**
     * Appends one 9-axis IMU sample using monotonic `elapsedRealtimeNanos`.
     * Timestamps are stored as zero-based relative milliseconds (`(nanos - firstNanos) / 1_000_000L`).
     */
    fun appendSample(
        elapsedRealtimeNanos: Long,
        gx: Float,
        gy: Float,
        gz: Float,
        ax: Float,
        ay: Float,
        az: Float,
        wx: Float,
        wy: Float,
        wz: Float,
    ) {
        val bw = writer ?: return
        if (firstSampleNanos < 0L) {
            firstSampleNanos = elapsedRealtimeNanos
        }
        timingStats.onSampleNanos(elapsedRealtimeNanos)
        val relMs = ((elapsedRealtimeNanos - firstSampleNanos) / 1_000_000L).coerceAtLeast(0L)

        bw.write(
            String.format(
                Locale.US,
                "%d,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f\n",
                relMs, gx, gy, gz, ax, ay, az, wx, wy, wz,
            )
        )
        samplesSinceFlush++
        if (samplesSinceFlush >= FLUSH_INTERVAL_SAMPLES) {
            bw.flush()
            samplesSinceFlush = 0
        }
    }

    /**
     * Flushes and closes the active CSV file and writes final `.meta.json` with exact sample count,
     * duration, and monotonic gap telemetry.
     */
    fun stop(
        expectedRakats: Int? = null,
        endedEpochMs: Long = System.currentTimeMillis(),
    ): DebugRecordingSummary? {
        val bw = writer ?: return null
        val uuid = activeUuid ?: return null
        val csvFile = activeCsvFile ?: return null
        val metaFile = activeMetaFile ?: return null
        val prayer = activePrayer

        try {
            bw.flush()
        } finally {
            try {
                bw.close()
            } catch (_: Throwable) {
                // Ignore close failure after flush
            }
            writer = null
        }

        val finalExpected = expectedRakats ?: prayer?.rakats ?: 2
        writeMetaJson(
            file = metaFile,
            expectedRakats = finalExpected,
            endedEpochMs = endedEpochMs,
        )

        val summary = DebugRecordingSummary(
            sessionUuid = uuid,
            csvFile = csvFile,
            metaFile = metaFile,
            sampleCount = timingStats.sampleCount,
            durationMs = timingStats.elapsedMs,
            maxGapMs = timingStats.maxGapMs,
            gapsOver1Sec = timingStats.gapsOverThreshold,
        )

        activeUuid = null
        activeCsvFile = null
        activeMetaFile = null
        activePrayer = null
        activeAnchors = null
        return summary
    }

    private fun writeMetaJson(
        file: File,
        expectedRakats: Int,
        endedEpochMs: Long,
    ) {
        val uuid = activeUuid ?: return
        val prayer = activePrayer ?: return
        val anchors = activeAnchors ?: WatchPostureAnchors.defaultFor(activeHandStyle)
        val escapedModel = escapeJson(deviceModel)
        val escapedName = escapeJson(prayer.name)
        val escapedPrayerId = escapeJson(prayer.id)

        val json = buildString {
            appendLine("{")
            appendLine("""  "sessionId": "$uuid",""")
            appendLine("""  "prayerId": "$escapedPrayerId",""")
            appendLine("""  "prayerName": "$escapedName",""")
            appendLine("""  "targetRakats": ${prayer.rakats},""")
            appendLine("""  "expectedRakats": $expectedRakats,""")
            appendLine("""  "wristSide": "${activeWrist.storageKey}",""")
            appendLine("""  "crownOrientation": "${activeCrown.storageKey}",""")
            appendLine("""  "handStyle": "${activeHandStyle.storageKey}",""")
            appendLine("""  "nominalHz": $activeNominalHz,""")
            appendLine("""  "startedAtEpochMs": $startedAtEpochMs,""")
            appendLine("""  "endedAtEpochMs": $endedEpochMs,""")
            appendLine("""  "durationMs": ${timingStats.elapsedMs},""")
            appendLine("""  "sampleCount": ${timingStats.sampleCount},""")
            appendLine("""  "maxGapMs": ${timingStats.maxGapMs},""")
            appendLine("""  "gapsOver1Sec": ${timingStats.gapsOverThreshold},""")
            appendLine("""  "deviceModel": "$escapedModel",""")
            appendLine("""  "androidSdkInt": $androidSdkInt,""")
            appendLine("""  "anchors": {""")
            appendLine(
                String.format(
                    Locale.US,
                    """    "qiyam": [%.5f, %.5f, %.5f],""",
                    anchors.qiyam.x, anchors.qiyam.y, anchors.qiyam.z,
                )
            )
            appendLine(
                String.format(
                    Locale.US,
                    """    "ruku": [%.5f, %.5f, %.5f],""",
                    anchors.ruku.x, anchors.ruku.y, anchors.ruku.z,
                )
            )
            appendLine(
                String.format(
                    Locale.US,
                    """    "sajda": [%.5f, %.5f, %.5f],""",
                    anchors.sajda.x, anchors.sajda.y, anchors.sajda.z,
                )
            )
            appendLine(
                String.format(
                    Locale.US,
                    """    "jalsa": [%.5f, %.5f, %.5f]""",
                    anchors.jalsa.x, anchors.jalsa.y, anchors.jalsa.z,
                )
            )
            appendLine("  }")
            appendLine("}")
        }
        file.writeText(json)
    }

    private fun escapeJson(value: String): String = value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", " ")
        .replace("\r", " ")

    companion object {
        const val RECORDINGS_SUBDIR: String = "debug_recordings"
        private const val FLUSH_INTERVAL_SAMPLES: Int = 50

        /** True ONLY in debug builds or explicit internal-beta builds (`-PwearInternalBetaRecorder=true`). */
        val isFeatureAvailable: Boolean
            get() = BuildConfig.DEBUG || BuildConfig.INTERNAL_BETA_RECORDER
    }
}
