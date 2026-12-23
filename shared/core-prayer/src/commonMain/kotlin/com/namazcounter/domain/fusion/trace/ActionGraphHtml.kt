package com.namazcounter.domain.fusion.trace

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Pure-Kotlin standalone HTML5 + inline SVG exporter for Detection V3 [FusionTraceSnapshot]s.
 *
 * Constraints guaranteed:
 * - Zero external URLs, scripts, fonts, or stylesheets (no `http://`, `https://`, or `<script src`).
 * - All interpolated text is HTML-escaped.
 * - Sessions > 10 minutes downsample polylines via min-max envelope to <= 4,000 points/series while
 *   retaining every single [TraceEvent] in both the Decisions lane and the event table.
 * - 30-minute session HTML stays well under 3 MB.
 */
object ActionGraphHtml {

    private const val LONG_SESSION_THRESHOLD_MS = 600_000L
    private const val LONG_SESSION_MAX_POLYLINE_PTS = 4_000

    fun render(snapshot: FusionTraceSnapshot, title: String = "Namaz Counter — Action Graph"): String {
        val maxPts = if (snapshot.durationMs > LONG_SESSION_THRESHOLD_MS) LONG_SESSION_MAX_POLYLINE_PTS else 0
        val model = ActionGraphLayout.build(snapshot, maxPolylinePoints = maxPts)
        val summary = model.summary

        val sb = StringBuilder(32_768)
        sb.append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n")
        sb.append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">\n")
        sb.append("<title>").append(escapeHtml(title)).append("</title>\n")
        sb.append("<style>\n")
        sb.append(CSS)
        sb.append("</style>\n</head>\n<body>\n")

        // Header & summary cards
        sb.append("<header class=\"hdr\">\n")
        sb.append("<div><h1>").append(escapeHtml(title)).append("</h1>")
        sb.append("<p class=\"sub\">Mode: <strong>").append(escapeHtml(summary.mode.name)).append("</strong>")
        sb.append(" &middot; Duration: <strong>").append(escapeHtml(ActionGraphLayout.formatTimeSec(summary.durationMs))).append("</strong>")
        sb.append(" &middot; Samples: ").append(summary.sampleCount)
        sb.append(" &middot; Events: ").append(summary.eventCount)
        sb.append(" &middot; App v").append(escapeHtml(snapshot.appVersion))
        sb.append("</p></div>\n")

        sb.append("<div class=\"badges\">")
        sb.append("<span class=\"badge ok\">Counted: ").append(summary.countedRakats)
        if (summary.expectedRakats > 0) sb.append(" / ").append(summary.expectedRakats)
        sb.append("</span>")
        if (summary.sajdaSahwCount > 0) {
            sb.append("<span class=\"badge info\">Sahw: ").append(summary.sajdaSahwCount).append("</span>")
        }
        if (summary.uncertainCount > 0) {
            sb.append("<span class=\"badge warn\">Uncertain: ").append(summary.uncertainCount).append("</span>")
        }
        if (summary.rejectedCount > 0) {
            sb.append("<span class=\"badge err\">Rejected: ").append(summary.rejectedCount).append("</span>")
        }
        sb.append("<span class=\"badge ").append(if (summary.isUserCalibrated) "ok" else "muted").append("\">")
        sb.append(escapeHtml(summary.calibrationSummary.ifEmpty { if (summary.isUserCalibrated) "User Calibrated" else "Default Anchors" }))
        sb.append("</span>")
        sb.append("</div>\n</header>\n")

        // Summary diagnostics grid
        sb.append("<section class=\"grid\">\n")

        // ActivityGate breakdown
        sb.append("<div class=\"card\"><h3>ActivityGate Time</h3><div class=\"pills\">")
        if (summary.gateTimeEntries.isEmpty()) {
            sb.append("<span class=\"muted\">No samples</span>")
        } else {
            for (g in summary.gateTimeEntries) {
                val hex = argbToHex(ActionGraphLayout.activityColor(g.state))
                sb.append("<span class=\"pill\" style=\"border-left:4px solid ").append(hex).append("\">")
                sb.append(escapeHtml(g.state.name)).append(": <strong>").append(format1(g.percent)).append("%</strong></span>")
            }
        }
        sb.append("</div></div>\n")

        // Top rejection reasons
        sb.append("<div class=\"card\"><h3>Top Rejection Reasons</h3><div class=\"pills\">")
        if (summary.topRejections.isEmpty()) {
            sb.append("<span class=\"muted\">None</span>")
        } else {
            for (r in summary.topRejections) {
                sb.append("<span class=\"pill err-pill\">")
                sb.append(escapeHtml(r.reason.shortLabel)).append(" (").append(escapeHtml(r.reason.name)).append("): <strong>")
                sb.append(r.count).append("&times;</strong></span>")
            }
        }
        sb.append("</div></div>\n")

        // Range & diagnostics
        sb.append("<div class=\"card\"><h3>Signal Range &amp; Diagnostics</h3>")
        sb.append("<p class=\"meta\">Flexion: ").append(format1(summary.minFlexDeg)).append("&deg; .. ").append(format1(summary.maxFlexDeg))
        sb.append("&deg; &middot; Height: ").append(ActionGraphLayout.format2(summary.minHeightM)).append("m .. ")
        sb.append(ActionGraphLayout.format2(summary.maxHeightM)).append("m</p>")
        if (summary.diagnosticCallouts.isNotEmpty()) {
            sb.append("<ul class=\"callouts\">")
            for (c in summary.diagnosticCallouts) {
                sb.append("<li>").append(escapeHtml(c)).append("</li>")
            }
            sb.append("</ul>")
        } else {
            sb.append("<p class=\"muted\">No anomalies flagged.</p>")
        }
        sb.append("</div>\n</section>\n")

        // Graph container (horizontally scrollable SVG)
        sb.append("<section class=\"chart-wrap\">\n")
        sb.append("<div class=\"chart-bar\"><span>Timeline (scroll horizontally for long sessions; hover to inspect time)</span>")
        sb.append("<span id=\"cursor-readout\" class=\"readout\">Hover graph for time</span></div>\n")
        sb.append("<div class=\"svg-scroll\">\n")
        appendSvg(sb, model)
        sb.append("</div>\n</section>\n")

        // Complete event table (1 <tr> per TraceEvent within the rendered window)
        val tableEvents = if (model.windowStartMs <= snapshot.startMs && model.windowEndMs >= snapshot.endMs) {
            snapshot.events
        } else {
            snapshot.events.filter { it.tMs in model.windowStartMs..model.windowEndMs }
        }
        sb.append("<section class=\"table-wrap\">\n")
        sb.append("<h2>Events (").append(tableEvents.size).append(")</h2>\n")
        sb.append("<table id=\"events\">\n<thead><tr><th>Time</th><th>Type</th><th>Details</th></tr></thead>\n<tbody>\n")
        val t0 = model.windowStartMs
        for (ev in tableEvents) {
            val relMs = (ev.tMs - t0).coerceAtLeast(0L)
            val pair = describeEventRow(ev)
            sb.append("<tr><td class=\"mono\">").append(escapeHtml(formatMsSec(relMs))).append("</td>")
            sb.append("<td><span class=\"etype\">").append(escapeHtml(pair.first)).append("</span></td>")
            sb.append("<td>").append(escapeHtml(pair.second)).append("</td></tr>\n")
        }
        sb.append("</tbody>\n</table>\n</section>\n")

        // Optional lightweight vanilla JS hover cursor (<= 35 lines)
        sb.append("<script>\n")
        sb.append(HOVER_SCRIPT)
        sb.append("</script>\n</body>\n</html>\n")
        return sb.toString()
    }

    private fun appendSvg(sb: StringBuilder, model: ActionGraphModel) {
        val durationMs = (model.windowEndMs - model.windowStartMs).coerceAtLeast(1_000L)
        val leftPad = 128f
        val rightPad = 56f
        val topPad = 24f
        val bottomPad = 32f
        val laneGap = 14f

        val pxPerSec = when {
            durationMs <= 120_000L -> 12f
            durationMs <= 600_000L -> 6f
            else -> 2.5f
        }
        val plotW = (durationMs / 1000f * pxPerSec).coerceIn(880f, 3_600f)
        val totalW = leftPad + plotW + rightPad

        val laneHeights = model.lanes.map { laneHeight(it.id) }
        val totalH = topPad + laneHeights.sum() + laneGap * (model.lanes.size - 1).coerceAtLeast(0) + bottomPad

        fun xOf(tMs: Long): Float {
            val frac = ((tMs - model.windowStartMs).toDouble() / durationMs.toDouble()).toFloat().coerceIn(0f, 1f)
            return leftPad + frac * plotW
        }

        sb.append("<svg id=\"action-svg\" width=\"").append(totalW.roundToInt()).append("\" height=\"").append(totalH.roundToInt())
        sb.append("\" viewBox=\"0 0 ").append(totalW.roundToInt()).append(' ').append(totalH.roundToInt())
        sb.append("\" data-left=\"").append(format1(leftPad)).append("\" data-plotw=\"").append(format1(plotW))
        sb.append("\" data-dur=\"").append(durationMs).append("\">\n")

        // Background
        sb.append("<rect x=\"0\" y=\"0\" width=\"").append(totalW.roundToInt()).append("\" height=\"").append(totalH.roundToInt())
        sb.append("\" fill=\"#0f172a\"/>\n")

        // Vertical time gridlines
        val tickStepMs = chooseTickStepMs(durationMs)
        var tickMs = 0L
        while (tickMs <= durationMs) {
            val x = xOf(model.windowStartMs + tickMs)
            sb.append("<line x1=\"").append(format1(x)).append("\" y1=\"").append(format1(topPad))
            sb.append("\" x2=\"").append(format1(x)).append("\" y2=\"").append(format1(totalH - bottomPad))
            sb.append("\" stroke=\"#1e293b\" stroke-width=\"1\"/>\n")
            sb.append("<text x=\"").append(format1(x)).append("\" y=\"").append(format1(totalH - 10f))
            sb.append("\" fill=\"#94a3b8\" font-size=\"11\" text-anchor=\"middle\">")
            sb.append(escapeHtml(ActionGraphLayout.formatTimeSec(tickMs))).append("</text>\n")
            tickMs += tickStepMs
        }

        var yCursor = topPad
        for ((idx, lane) in model.lanes.withIndex()) {
            val h = laneHeights[idx]
            val yTop = yCursor
            val yBot = yCursor + h

            // Lane frame & title
            sb.append("<rect x=\"").append(format1(leftPad)).append("\" y=\"").append(format1(yTop))
            sb.append("\" width=\"").append(format1(plotW)).append("\" height=\"").append(format1(h))
            sb.append("\" fill=\"#111827\" stroke=\"#334155\" stroke-width=\"1\"/>\n")

            sb.append("<text x=\"").append(format1(leftPad - 8f)).append("\" y=\"").append(format1(yTop + 16f))
            sb.append("\" fill=\"#e2e8f0\" font-size=\"12\" font-weight=\"600\" text-anchor=\"end\">")
            sb.append(escapeHtml(lane.title)).append("</text>\n")

            if (lane.yUnit.isNotEmpty()) {
                sb.append("<text x=\"").append(format1(leftPad - 8f)).append("\" y=\"").append(format1(yTop + 30f))
                sb.append("\" fill=\"#94a3b8\" font-size=\"10\" text-anchor=\"end\">")
                sb.append(format1(lane.yMax)).append(escapeHtml(lane.yUnit)).append("</text>\n")
                sb.append("<text x=\"").append(format1(leftPad - 8f)).append("\" y=\"").append(format1(yBot - 4f))
                sb.append("\" fill=\"#94a3b8\" font-size=\"10\" text-anchor=\"end\">")
                sb.append(format1(lane.yMin)).append(escapeHtml(lane.yUnit)).append("</text>\n")
            }
            if (lane.hasSecondaryAxis) {
                sb.append("<text x=\"").append(format1(leftPad + plotW + 6f)).append("\" y=\"").append(format1(yTop + 12f))
                sb.append("\" fill=\"#5eead4\" font-size=\"10\" text-anchor=\"start\">")
                sb.append(format1(lane.secondaryYMax)).append(escapeHtml(lane.secondaryYUnit)).append("</text>\n")
                sb.append("<text x=\"").append(format1(leftPad + plotW + 6f)).append("\" y=\"").append(format1(yBot - 4f))
                sb.append("\" fill=\"#5eead4\" font-size=\"10\" text-anchor=\"start\">")
                sb.append(format1(lane.secondaryYMin)).append(escapeHtml(lane.secondaryYUnit)).append("</text>\n")
            }

            fun yOf(value: Float, useSecondary: Boolean): Float {
                val lo = if (useSecondary && lane.hasSecondaryAxis) lane.secondaryYMin else lane.yMin
                val hi = if (useSecondary && lane.hasSecondaryAxis) lane.secondaryYMax else lane.yMax
                val span = (hi - lo).let { if (abs(it) < 1e-4f) 1f else it }
                val norm = ((value - lo) / span).coerceIn(0f, 1f)
                return yBot - norm * h
            }

            // Horizontal shaded bands (anchors +/- sigma)
            for (hb in lane.hBands) {
                val y1 = yOf(hb.yMax, hb.useSecondaryAxis)
                val y2 = yOf(hb.yMin, hb.useSecondaryAxis)
                val bh = (y2 - y1).coerceAtLeast(1f)
                sb.append("<rect x=\"").append(format1(leftPad)).append("\" y=\"").append(format1(y1))
                sb.append("\" width=\"").append(format1(plotW)).append("\" height=\"").append(format1(bh))
                sb.append("\" fill=\"").append(argbToHex(hb.argb)).append("\" fill-opacity=\"")
                sb.append(format2(argbAlpha(hb.argb))).append("\"/>\n")
            }

            // Time-span bands
            for (b in lane.bands) {
                val x1 = xOf(b.startMs)
                val x2 = max(xOf(b.endMs), x1 + 1.5f)
                val opacity = if (lane.id == ActionGraphLaneId.PHASE || lane.id == ActionGraphLaneId.ACTIVITY_GATE) 0.78f else argbAlpha(b.argb).coerceAtMost(0.42f)
                sb.append("<rect x=\"").append(format1(x1)).append("\" y=\"").append(format1(yTop + 1f))
                sb.append("\" width=\"").append(format1(x2 - x1)).append("\" height=\"").append(format1(h - 2f))
                sb.append("\" fill=\"").append(argbToHex(b.argb)).append("\" fill-opacity=\"").append(format2(opacity)).append("\">")
                val tip = if (b.detail.isNotEmpty()) "${b.label}: ${b.detail}" else b.label
                sb.append("<title>").append(escapeHtml(tip)).append("</title></rect>\n")
                if ((x2 - x1) >= 48f && (lane.id == ActionGraphLaneId.PHASE || lane.id == ActionGraphLaneId.ACTIVITY_GATE)) {
                    sb.append("<text x=\"").append(format1((x1 + x2) * 0.5f)).append("\" y=\"").append(format1(yTop + h * 0.62f))
                    sb.append("\" fill=\"#f8fafc\" font-size=\"10\" font-weight=\"600\" text-anchor=\"middle\">")
                    sb.append(escapeHtml(b.label)).append("</text>\n")
                }
            }

            // Horizontal reference lines
            for (hl in lane.hLines) {
                val y = yOf(hl.yValue, hl.useSecondaryAxis)
                sb.append("<line x1=\"").append(format1(leftPad)).append("\" y1=\"").append(format1(y))
                sb.append("\" x2=\"").append(format1(leftPad + plotW)).append("\" y2=\"").append(format1(y))
                sb.append("\" stroke=\"").append(argbToHex(hl.argb)).append("\" stroke-width=\"1\" stroke-opacity=\"0.65\"")
                if (hl.dashed) sb.append(" stroke-dasharray=\"4 3\"")
                sb.append("/>\n")
                sb.append("<text x=\"").append(format1(leftPad + 4f)).append("\" y=\"").append(format1((y - 2f).coerceAtLeast(yTop + 10f)))
                sb.append("\" fill=\"").append(argbToHex(hl.argb)).append("\" font-size=\"9\">")
                sb.append(escapeHtml(hl.label)).append("</text>\n")
            }

            // Polylines
            for (pl in lane.polylines) {
                if (pl.tMs.isEmpty()) continue
                var segOpen = false
                for (i in pl.tMs.indices) {
                    val v = pl.values[i]
                    if (!v.isFinite()) {
                        if (segOpen) {
                            sb.append("\"/>\n")
                            segOpen = false
                        }
                        continue
                    }
                    if (!segOpen) {
                        sb.append("<polyline fill=\"none\" stroke=\"").append(argbToHex(pl.argb))
                        sb.append("\" stroke-width=\"").append(format1(pl.strokeWidthPx)).append("\"")
                        if (pl.dashed) sb.append(" stroke-dasharray=\"5 3\"")
                        sb.append(" points=\"")
                        segOpen = true
                    }
                    sb.append(format1(xOf(pl.tMs[i]))).append(',').append(format1(yOf(v, pl.useSecondaryAxis))).append(' ')
                }
                if (segOpen) {
                    sb.append("\"/>\n")
                }
            }

            // Markers
            for (m in lane.markers) {
                val mx = xOf(m.tMs)
                val my = yBot - m.yNorm.coerceIn(0.08f, 0.92f) * h
                val col = argbToHex(m.argb)
                val tip = escapeHtml(m.detail)
                when (m.style) {
                    MarkerStyle.CIRCLE -> {
                        sb.append("<circle cx=\"").append(format1(mx)).append("\" cy=\"").append(format1(my))
                        sb.append("\" r=\"5\" fill=\"").append(col).append("\" stroke=\"#0f172a\" stroke-width=\"1\">")
                        sb.append("<title>").append(tip).append("</title></circle>\n")
                    }
                    MarkerStyle.DIAMOND -> {
                        sb.append("<polygon points=\"")
                        sb.append(format1(mx)).append(',').append(format1(my - 6f)).append(' ')
                        sb.append(format1(mx + 6f)).append(',').append(format1(my)).append(' ')
                        sb.append(format1(mx)).append(',').append(format1(my + 6f)).append(' ')
                        sb.append(format1(mx - 6f)).append(',').append(format1(my))
                        sb.append("\" fill=\"").append(col).append("\"><title>").append(tip).append("</title></polygon>\n")
                    }
                    MarkerStyle.TRIANGLE -> {
                        sb.append("<polygon points=\"")
                        sb.append(format1(mx)).append(',').append(format1(my - 6f)).append(' ')
                        sb.append(format1(mx + 5.5f)).append(',').append(format1(my + 5f)).append(' ')
                        sb.append(format1(mx - 5.5f)).append(',').append(format1(my + 5f))
                        sb.append("\" fill=\"").append(col).append("\"><title>").append(tip).append("</title></polygon>\n")
                    }
                    MarkerStyle.CROSS -> {
                        sb.append("<g stroke=\"").append(col).append("\" stroke-width=\"2\">")
                        sb.append("<title>").append(tip).append("</title>")
                        sb.append("<line x1=\"").append(format1(mx - 4.5f)).append("\" y1=\"").append(format1(my - 4.5f))
                        sb.append("\" x2=\"").append(format1(mx + 4.5f)).append("\" y2=\"").append(format1(my + 4.5f)).append("\"/>")
                        sb.append("<line x1=\"").append(format1(mx + 4.5f)).append("\" y1=\"").append(format1(my - 4.5f))
                        sb.append("\" x2=\"").append(format1(mx - 4.5f)).append("\" y2=\"").append(format1(my + 4.5f)).append("\"/></g>\n")
                    }
                    MarkerStyle.STAR -> {
                        sb.append("<circle cx=\"").append(format1(mx)).append("\" cy=\"").append(format1(my))
                        sb.append("\" r=\"5.5\" fill=\"").append(col).append("\" stroke=\"#f8fafc\" stroke-width=\"1.5\">")
                        sb.append("<title>").append(tip).append("</title></circle>\n")
                    }
                    MarkerStyle.SQUARE -> {
                        sb.append("<rect x=\"").append(format1(mx - 4.5f)).append("\" y=\"").append(format1(my - 4.5f))
                        sb.append("\" width=\"9\" height=\"9\" fill=\"").append(col).append("\"><title>")
                        sb.append(tip).append("</title></rect>\n")
                    }
                }
            }

            // Inline legend for polylines at top-right of lane
            if (lane.polylines.isNotEmpty()) {
                var lx = leftPad + plotW - 6f
                for (pl in lane.polylines.asReversed()) {
                    val labelW = (pl.name.length * 6.5f) + 14f
                    lx -= labelW
                    if (lx > leftPad + 60f) {
                        sb.append("<rect x=\"").append(format1(lx)).append("\" y=\"").append(format1(yTop + 4f))
                        sb.append("\" width=\"8\" height=\"8\" fill=\"").append(argbToHex(pl.argb)).append("\"/>")
                        sb.append("<text x=\"").append(format1(lx + 11f)).append("\" y=\"").append(format1(yTop + 11f))
                        sb.append("\" fill=\"#cbd5e1\" font-size=\"9.5\">").append(escapeHtml(pl.name)).append("</text>\n")
                    }
                }
            }

            yCursor += h + laneGap
        }

        // Hover crosshair line
        sb.append("<line id=\"crosshair\" x1=\"-10\" y1=\"").append(format1(topPad))
        sb.append("\" x2=\"-10\" y2=\"").append(format1(totalH - bottomPad))
        sb.append("\" stroke=\"#f8fafc\" stroke-width=\"1\" stroke-dasharray=\"3 3\" opacity=\"0\"/>\n")
        sb.append("</svg>\n")
    }

    private fun laneHeight(id: ActionGraphLaneId): Float = when (id) {
        ActionGraphLaneId.PHASE -> 34f
        ActionGraphLaneId.ACTIVITY_GATE -> 34f
        ActionGraphLaneId.POSTURE_PROBS -> 108f
        ActionGraphLaneId.MODE_SIGNAL -> 136f
        ActionGraphLaneId.MOTION -> 88f
        ActionGraphLaneId.DECISIONS -> 76f
    }

    private fun chooseTickStepMs(durationMs: Long): Long = when {
        durationMs <= 30_000L -> 5_000L
        durationMs <= 120_000L -> 15_000L
        durationMs <= 600_000L -> 30_000L
        durationMs <= 1_800_000L -> 60_000L
        else -> 120_000L
    }

    private fun describeEventRow(ev: TraceEvent): Pair<String, String> = when (ev) {
        is TraceEvent.PhaseChange -> "PHASE_CHANGE" to "${ev.from.name} -> ${ev.to.name}"
        is TraceEvent.GateHoldStart -> {
            val r = FusionTraceSnapshot.describeActivityReasons(ev.reasonBits)
            "GATE_HOLD_START" to "${ev.state.name}${if (r.isNotEmpty()) " ($r)" else ""}"
        }
        is TraceEvent.GateHoldEnd -> "GATE_HOLD_END" to "${ev.state.name} (${ev.durationMs} ms)"
        is TraceEvent.TransitionRejected -> {
            val extra = if (ev.reason == RejectReason.GATE_HELD && ev.detailBits != 0) {
                val r = FusionTraceSnapshot.describeActivityReasons(ev.detailBits)
                if (r.isNotEmpty()) " [$r]" else ""
            } else {
                ""
            }
            val detailText = ActionGraphLayout.formatRejectDetail(ev.reason, ev.detailValue, ev.detailBits)
            "TRANSITION_REJECTED" to "${ev.from.name} -> ${ev.wanted.name}: ${ev.reason.name} ($detailText)$extra"
        }
        is TraceEvent.RakatCounted -> {
            val flags = buildString {
                if (ev.bridged) append(" [bridged]")
                if (ev.withoutRuku) append(" [without_ruku]")
            }
            "RAKAT_COUNTED" to "Rakat #${ev.rakatNumber} score=${ActionGraphLayout.format2(ev.score)} ${ev.confidence.name}$flags"
        }
        is TraceEvent.RakatUncertain -> {
            val r = FusionTraceSnapshot.describeUncertainReasons(ev.reasonBits)
            "RAKAT_UNCERTAIN" to "score=${ActionGraphLayout.format2(ev.score)}${if (r.isNotEmpty()) " ($r)" else ""}"
        }
        is TraceEvent.SajdaSahw -> "SAJDA_SAHW" to "Sahw #${ev.sahwCount}"
        is TraceEvent.GapFrozen -> "GAP_FROZEN" to "gap=${ev.gapDurationMs} ms"
        is TraceEvent.OcclusionChange -> "OCCLUSION_CHANGE" to "${ev.from.name} -> ${ev.to.name}"
        is TraceEvent.ManualAdjust -> {
            val sign = if (ev.delta >= 0) "+${ev.delta}" else "${ev.delta}"
            "MANUAL_ADJUST" to "$sign -> ${ev.newCompleted} (${ev.reason})"
        }
        is TraceEvent.CalibrationApplied ->
            "CALIBRATION_APPLIED" to "${if (ev.isUserCalibrated) "User" else "Default"}: ${ev.summary}"
        is TraceEvent.MoveSegment -> {
            val slipTag = if (ev.slip) " SLIP" else ""
            val rejTag = if (ev.rejectReason.isNotEmpty()) " rej=${ev.rejectReason}" else ""
            "MOVE_SEGMENT" to "${ev.transition} dH=${ActionGraphLayout.format2(ev.deltaHM)}m g=${format1(ev.gravAngleDeg)}° ${ev.durMs}ms$slipTag S=[${ActionGraphLayout.format2(ev.s1)},${ActionGraphLayout.format2(ev.s2)},${ActionGraphLayout.format2(ev.s3)},${ActionGraphLayout.format2(ev.s4)},${ActionGraphLayout.format2(ev.s5)}]$rejTag"
        }
    }

    fun escapeHtml(raw: String): String {
        val sb = StringBuilder(raw.length + 8)
        for (ch in raw) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun argbToHex(argb: Long): String {
        val rgb = (argb and 0x00FFFFFFL).toInt()
        val hex = rgb.toString(16).padStart(6, '0')
        return "#$hex"
    }

    private fun argbAlpha(argb: Long): Float =
        (((argb ushr 24) and 0xFFL).toFloat() / 255f).coerceIn(0.05f, 1f)

    private fun format1(v: Float): String {
        if (!v.isFinite()) return "0.0"
        val d = v.toDouble() * 10.0
        if (d >= 9.0e18 || d <= -9.0e18) return if (d > 0.0) ">9e17" else "<-9e17"
        val scaled = d.roundToLong()
        val sign = if (scaled < 0L) "-" else ""
        val a = abs(scaled)
        return "$sign${a / 10L}.${a % 10L}"
    }

    private fun format2(v: Float): String = ActionGraphLayout.format2(v)

    private fun formatMsSec(relMs: Long): String {
        val sec = relMs / 1000L
        val tenths = (relMs % 1000L) / 100L
        val mins = sec / 60L
        val remSec = sec % 60L
        val secPad = if (remSec < 10L) "0$remSec" else "$remSec"
        return "$mins:$secPad.$tenths"
    }

    private const val CSS = """
*{box-sizing:border-box}
body{margin:0;padding:16px;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:#0b1120;color:#e2e8f0;line-height:1.45}
.hdr{display:flex;flex-wrap:wrap;justify-content:space-between;align-items:center;gap:12px;margin-bottom:14px}
h1{margin:0;font-size:20px;color:#f8fafc}
h2{margin:0 0 10px;font-size:16px;color:#f8fafc}
h3{margin:0 0 8px;font-size:13px;color:#94a3b8;text-transform:uppercase;letter-spacing:.04em}
.sub{margin:4px 0 0;font-size:13px;color:#94a3b8}
.badges{display:flex;flex-wrap:wrap;gap:8px}
.badge{padding:4px 10px;border-radius:999px;font-size:12px;font-weight:600;background:#1e293b;color:#e2e8f0}
.badge.ok{background:#064e3b;color:#6ee7b7}
.badge.info{background:#1e3a8a;color:#93c5fd}
.badge.warn{background:#78350f;color:#fcd34d}
.badge.err{background:#7f1d1d;color:#fca5a5}
.badge.muted{background:#1e293b;color:#94a3b8}
.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(240px,1fr));gap:12px;margin-bottom:14px}
.card{background:#111827;border:1px solid #1f2937;border-radius:10px;padding:12px}
.pills{display:flex;flex-wrap:wrap;gap:6px}
.pill{background:#1e293b;padding:4px 8px;border-radius:6px;font-size:12px}
.err-pill{border-left:4px solid #ef4444}
.meta{margin:0 0 6px;font-size:12px;color:#cbd5e1}
.callouts{margin:4px 0 0;padding-left:18px;font-size:12px;color:#fcd34d}
.muted{color:#64748b;font-size:12px}
.chart-wrap,.table-wrap{background:#111827;border:1px solid #1f2937;border-radius:10px;padding:12px;margin-bottom:14px}
.chart-bar{display:flex;justify-content:space-between;align-items:center;font-size:12px;color:#94a3b8;margin-bottom:8px}
.readout{font-family:ui-monospace,monospace;color:#f8fafc;background:#1e293b;padding:2px 8px;border-radius:4px}
.svg-scroll{overflow-x:auto;border-radius:6px}
table{width:100%;border-collapse:collapse;font-size:12px}
th,td{text-align:left;padding:6px 8px;border-bottom:1px solid #1f2937}
th{color:#94a3b8;font-weight:600;position:sticky;top:0;background:#111827}
.mono{font-family:ui-monospace,monospace;white-space:nowrap}
.etype{font-family:ui-monospace,monospace;font-size:11px;background:#1e293b;padding:2px 6px;border-radius:4px}
"""

    private const val HOVER_SCRIPT = """
(function(){
  var svg=document.getElementById('action-svg');
  var line=document.getElementById('crosshair');
  var out=document.getElementById('cursor-readout');
  if(!svg||!line||!out)return;
  var left=parseFloat(svg.getAttribute('data-left')||'0');
  var plotW=parseFloat(svg.getAttribute('data-plotw')||'1');
  var dur=parseFloat(svg.getAttribute('data-dur')||'1000');
  svg.addEventListener('mousemove',function(e){
    var r=svg.getBoundingClientRect();
    var sx=(e.clientX-r.left)*(svg.viewBox.baseVal.width/r.width);
    if(sx<left||sx>left+plotW){line.setAttribute('opacity','0');return;}
    line.setAttribute('x1',sx.toFixed(1));
    line.setAttribute('x2',sx.toFixed(1));
    line.setAttribute('opacity','0.85');
    var ms=Math.max(0,Math.round(((sx-left)/plotW)*dur));
    var s=Math.floor(ms/1000),m=Math.floor(s/60),rs=s%60,d=Math.floor((ms%1000)/100);
    out.textContent='t = '+m+':'+(rs<10?'0':'')+rs+'.'+d+' ('+ms+' ms)';
  });
  svg.addEventListener('mouseleave',function(){line.setAttribute('opacity','0');});
})();
"""
}
