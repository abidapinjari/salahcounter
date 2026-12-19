package com.namazcounter.replay

import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.FusionConfig
import com.namazcounter.domain.fusion.FusionEngine
import com.namazcounter.domain.fusion.RawSensorEvent
import com.namazcounter.domain.fusion.trace.ActionGraphHtml
import com.namazcounter.domain.fusion.trace.ActionGraphLayout
import com.namazcounter.domain.fusion.trace.FusionTraceSnapshot
import java.io.File

data class GeneratedGraphResult(
    val sessionId: String,
    val mode: TrackingMode,
    val expectedRakats: Int,
    val countedRakats: Int,
    val sampleCount: Int,
    val eventCount: Int,
    val htmlFile: File,
    val traceCsvFile: File,
    val htmlBytes: Long,
    val topRejectionLabel: String,
    val durationMs: Long,
)

data class BatchGraphResult(
    val skippedReason: String?,
    val results: List<GeneratedGraphResult>,
    val indexHtmlFile: File?,
)

/**
 * Offline Action Graph CLI & programmatic generator for `:tools:replay`.
 *
 * Runs Detection V3 [FusionEngine] identically to [PhoneReplayRunner] and emits a standalone
 * `<name>.action-graph.html` + `<name>.trace.csv` pair (and `index.html` for batch runs).
 */
object ActionGraphCli {

    fun replayToSnapshot(
        session: RecordedPhoneSession,
        modeOverride: TrackingMode? = null,
        config: FusionConfig = FusionConfig.DEFAULT,
    ): FusionTraceSnapshot {
        val meta = session.metadata
        val activeMode = modeOverride ?: meta.mode
        val engine = FusionEngine(initialMode = activeMode, config = config, traceEnabled = true)
        if (meta.calibrationProfile != null && meta.calibrationProfile.mode == activeMode) {
            engine.applyCalibrationProfile(meta.calibrationProfile)
        }
        if (meta.expectedRakats > 0) {
            engine.setTargetRakats(meta.expectedRakats)
        }

        val isCameraPoseReplay = activeMode == TrackingMode.CAMERA || session.poseFrames.isNotEmpty()
        if (isCameraPoseReplay && session.poseFrames.isNotEmpty()) {
            for (poseRow in session.poseFrames) {
                if (poseRow.frame != null) {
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
            }
        } else {
            val rawEv = RawSensorEvent()
            for (row in session.events) {
                rawEv.set(row.type, row.v0, row.v1, row.v2, row.v3, row.timestampNanos, row.accuracy)
                engine.onRawEvent(rawEv)
            }
        }
        engine.stopSession()
        return engine.snapshotTrace(
            appVersion = ActionGraphCli::class.java.`package`?.implementationVersion ?: "replay-cli",
            expectedRakats = meta.expectedRakats,
        )
    }

    fun generateGraphForRecording(
        csvFile: File,
        modeOverride: TrackingMode? = null,
        outputHtmlOverride: File? = null,
        config: FusionConfig = FusionConfig.DEFAULT,
    ): GeneratedGraphResult {
        require(csvFile.isFile) { "Input recording CSV not found: ${csvFile.absolutePath}" }
        val baseName = csvFile.name.removeSuffix(".csv")
        val metaFile = File(csvFile.parentFile, "$baseName.meta.json")
        val session = PhoneReplayLoader.loadFromFiles(csvFile, metaFile)
        val snapshot = replayToSnapshot(session, modeOverride = modeOverride, config = config)

        val htmlFile = outputHtmlOverride ?: File(csvFile.parentFile ?: File("."), "$baseName.action-graph.html")
        htmlFile.parentFile?.mkdirs()
        val traceBase = htmlFile.name.removeSuffix(".action-graph.html").removeSuffix(".html")
        val traceCsvFile = File(htmlFile.parentFile ?: File("."), "$traceBase.trace.csv")

        val title = "Action Graph — ${session.metadata.sessionId} (${snapshot.mode.name})"
        val html = ActionGraphHtml.render(snapshot, title = title)
        htmlFile.writeText(html, Charsets.UTF_8)
        traceCsvFile.writeText(snapshot.encodeCsv(), Charsets.UTF_8)

        val summary = ActionGraphLayout.build(snapshot, maxPolylinePoints = 0).summary
        val topRej = summary.topRejections.firstOrNull()?.let { "${it.reason.shortLabel} (${it.count}x)" } ?: "none"

        val result = GeneratedGraphResult(
            sessionId = session.metadata.sessionId,
            mode = snapshot.mode,
            expectedRakats = session.metadata.expectedRakats,
            countedRakats = snapshot.countedRakats,
            sampleCount = snapshot.sampleCount,
            eventCount = snapshot.events.size,
            htmlFile = htmlFile,
            traceCsvFile = traceCsvFile,
            htmlBytes = htmlFile.length(),
            topRejectionLabel = topRej,
            durationMs = snapshot.durationMs,
        )
        println(
            "[ActionGraph] ${result.sessionId} mode=${result.mode.name} " +
                "counted=${result.countedRakats}/${result.expectedRakats} " +
                "samples=${result.sampleCount} events=${result.eventCount} " +
                "topReject=$topRej html=${result.htmlBytes}B -> ${htmlFile.path}",
        )
        return result
    }

    fun generateGraphsForDirectory(
        recordingsDir: File,
        outputDir: File,
        config: FusionConfig = FusionConfig.DEFAULT,
    ): BatchGraphResult {
        if (!recordingsDir.isDirectory) {
            val msg = "Recordings directory not found (${recordingsDir.path}); skipping cleanly."
            println("[ActionGraph] $msg")
            return BatchGraphResult(skippedReason = msg, results = emptyList(), indexHtmlFile = null)
        }
        val csvFiles = recordingsDir.walkTopDown()
            .filter { f -> f.isFile && f.name.endsWith(".csv") && !f.name.endsWith(".trace.csv") }
            .sortedBy { it.path }
            .toList()
        if (csvFiles.isEmpty()) {
            val msg = "No .csv recordings found in ${recordingsDir.path}; skipping cleanly."
            println("[ActionGraph] $msg")
            return BatchGraphResult(skippedReason = msg, results = emptyList(), indexHtmlFile = null)
        }

        outputDir.mkdirs()
        val results = mutableListOf<GeneratedGraphResult>()
        val usedNames = HashSet<String>()
        for (csv in csvFiles) {
            val rel = csv.relativeTo(recordingsDir).path
                .removeSuffix(".csv")
                .replace(File.separatorChar, '_')
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
            var unique = rel
            var suffix = 2
            while (!usedNames.add(unique)) {
                unique = "${rel}_$suffix"
                suffix += 1
            }
            val outHtml = File(outputDir, "$unique.action-graph.html")
            results.add(generateGraphForRecording(csv, outputHtmlOverride = outHtml, config = config))
        }

        val indexFile = File(outputDir, "index.html")
        indexFile.writeText(renderIndexHtml(results), Charsets.UTF_8)
        println("[ActionGraph] Wrote batch index (${results.size} recordings) -> ${indexFile.path}")
        return BatchGraphResult(skippedReason = null, results = results, indexHtmlFile = indexFile)
    }

    private fun renderIndexHtml(results: List<GeneratedGraphResult>): String {
        val sb = StringBuilder(4096)
        sb.append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n")
        sb.append("<title>Namaz Counter — Action Graph Index</title>\n")
        sb.append("<style>")
        sb.append("body{margin:0;padding:20px;font-family:system-ui,-apple-system,sans-serif;background:#0b1120;color:#e2e8f0}")
        sb.append("h1{margin:0 0 14px;font-size:20px}table{width:100%;border-collapse:collapse;background:#111827;border-radius:10px;overflow:hidden}")
        sb.append("th,td{padding:10px 12px;text-align:left;border-bottom:1px solid #1f2937;font-size:13px}")
        sb.append("th{color:#94a3b8;font-weight:600}a{color:#38bdf8;text-decoration:none}a:hover{text-decoration:underline}")
        sb.append(".ok{color:#34d399;font-weight:700}.miss{color:#f87171;font-weight:700}")
        sb.append("</style>\n</head>\n<body>\n")
        sb.append("<h1>Namaz Counter — Action Graphs (").append(results.size).append(")</h1>\n")
        sb.append("<table><thead><tr><th>Session</th><th>Mode</th><th>Counted / Expected</th><th>Duration</th><th>Top Rejection</th><th>Files</th></tr></thead><tbody>\n")
        for (r in results) {
            val match = r.countedRakats == r.expectedRakats
            val cls = if (match) "ok" else "miss"
            sb.append("<tr>")
            sb.append("<td><a href=\"").append(ActionGraphHtml.escapeHtml(r.htmlFile.name)).append("\">")
            sb.append(ActionGraphHtml.escapeHtml(r.sessionId)).append("</a></td>")
            sb.append("<td>").append(ActionGraphHtml.escapeHtml(r.mode.name)).append("</td>")
            sb.append("<td class=\"").append(cls).append("\">").append(r.countedRakats).append(" / ").append(r.expectedRakats).append("</td>")
            sb.append("<td>").append(ActionGraphHtml.escapeHtml(ActionGraphLayout.formatTimeSec(r.durationMs))).append("</td>")
            sb.append("<td>").append(ActionGraphHtml.escapeHtml(r.topRejectionLabel)).append("</td>")
            sb.append("<td><a href=\"").append(ActionGraphHtml.escapeHtml(r.htmlFile.name)).append("\">HTML</a> &middot; ")
            sb.append("<a href=\"").append(ActionGraphHtml.escapeHtml(r.traceCsvFile.name)).append("\">CSV</a></td>")
            sb.append("</tr>\n")
        }
        sb.append("</tbody></table>\n</body>\n</html>\n")
        return sb.toString()
    }

    internal fun parseModeOrNull(raw: String?): TrackingMode? {
        val clean = raw?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
        return TrackingMode.entries.firstOrNull {
            it.name.equals(clean, ignoreCase = true) || it.storageKey.equals(clean, ignoreCase = true)
        } ?: throw IllegalArgumentException("Unknown tracking mode '$raw'. Expected one of: ${TrackingMode.entries.joinToString { it.name }}")
    }

    @JvmStatic
    fun main(args: Array<String>) {
        if (args.isEmpty()) {
            System.err.println(
                "Usage:\n" +
                    "  graph <input.csv> [--mode MODE] [--output out.html]\n" +
                    "  graphAll [recordingsDir] [outputDir]",
            )
            return
        }
        when (args[0]) {
            "graph" -> {
                var inputPath: String? = null
                var modeArg: String? = null
                var outputPath: String? = null
                var i = 1
                while (i < args.size) {
                    when (args[i]) {
                        "--mode" -> {
                            modeArg = args.getOrNull(i + 1)
                            i += 2
                        }
                        "--output" -> {
                            outputPath = args.getOrNull(i + 1)
                            i += 2
                        }
                        else -> {
                            if (inputPath == null) inputPath = args[i]
                            i += 1
                        }
                    }
                }
                require(!inputPath.isNullOrBlank()) {
                    "Missing -Pinput=<path/to/recording.csv> for :tools:replay:graph"
                }
                val csvFile = File(inputPath)
                val outFile = outputPath?.takeIf { it.isNotBlank() }?.let { File(it) }
                generateGraphForRecording(
                    csvFile = csvFile,
                    modeOverride = parseModeOrNull(modeArg),
                    outputHtmlOverride = outFile,
                )
            }
            "graphAll" -> {
                val recDir = File(args.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "recordings")
                val outDir = File(args.getOrNull(2)?.takeIf { it.isNotBlank() } ?: "build/action-graphs")
                generateGraphsForDirectory(recDir, outDir)
            }
            else -> throw IllegalArgumentException("Unknown ActionGraphCli subcommand: ${args[0]}")
        }
    }
}
