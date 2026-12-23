package com.namazcounter.domain.fusion.trace

import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.ActivityState
import com.namazcounter.domain.fusion.EvidenceReason
import com.namazcounter.domain.fusion.OcclusionState
import com.namazcounter.domain.fusion.PrayerPhaseState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Canonical lane identifiers rendered in top-to-bottom order across Canvas and SVG. */
enum class ActionGraphLaneId {
    PHASE,
    ACTIVITY_GATE,
    POSTURE_PROBS,
    MODE_SIGNAL,
    MOTION,
    DECISIONS,
}

/** Renderer-agnostic marker glyph shapes. */
enum class MarkerStyle {
    CIRCLE,
    DIAMOND,
    CROSS,
    TRIANGLE,
    STAR,
    SQUARE,
}

/** Time-span colored band drawn behind polylines (e.g. phase, gate state, occlusion, stillness). */
data class GraphBand(
    val startMs: Long,
    val endMs: Long,
    val argb: Long,
    val label: String,
    val detail: String = "",
)

/** Horizontal shaded value band (e.g. calibration anchor +/- sigma). */
data class GraphHBand(
    val yMin: Float,
    val yMax: Float,
    val argb: Long,
    val label: String,
    val useSecondaryAxis: Boolean = false,
)

/** Horizontal reference threshold line. */
data class GraphHLine(
    val yValue: Float,
    val argb: Long,
    val dashed: Boolean,
    val label: String,
    val useSecondaryAxis: Boolean = false,
)

/** Time-series polyline (primitive arrays for compact memory and fast drawing). */
data class GraphPolyline(
    val name: String,
    val argb: Long,
    val dashed: Boolean,
    val strokeWidthPx: Float,
    val tMs: LongArray,
    val values: FloatArray,
    val unit: String,
    val useSecondaryAxis: Boolean = false,
)

/** Discrete point marker (decision event, floor impulse, hardware step). */
data class GraphMarker(
    val tMs: Long,
    val yNorm: Float,
    val argb: Long,
    val style: MarkerStyle,
    val label: String,
    val detail: String,
)

/** Text annotation placed at a specific time & normalized height inside a lane. */
data class GraphLabel(
    val tMs: Long,
    val yNorm: Float,
    val argb: Long,
    val text: String,
)

/** One horizontal lane in the multi-lane Action Graph. */
data class ActionGraphLane(
    val id: ActionGraphLaneId,
    val title: String,
    val yMin: Float,
    val yMax: Float,
    val yUnit: String,
    val secondaryYMin: Float = 0f,
    val secondaryYMax: Float = 0f,
    val secondaryYUnit: String = "",
    val hasSecondaryAxis: Boolean = false,
    val bands: List<GraphBand>,
    val hBands: List<GraphHBand>,
    val hLines: List<GraphHLine>,
    val polylines: List<GraphPolyline>,
    val markers: List<GraphMarker>,
    val labels: List<GraphLabel>,
)

data class GateTimeEntry(
    val state: ActivityState,
    val durationMs: Long,
    val percent: Float,
)

data class RejectCountEntry(
    val reason: RejectReason,
    val count: Int,
)

/** Summary diagnostics displayed above both the Compose Canvas and standalone HTML graph. */
data class ActionGraphSummary(
    val mode: TrackingMode,
    val durationMs: Long,
    val sampleCount: Int,
    val eventCount: Int,
    val countedRakats: Int,
    val expectedRakats: Int,
    val sajdaSahwCount: Int,
    val uncertainCount: Int,
    val rejectedCount: Int,
    val truncated: Boolean,
    val isUserCalibrated: Boolean,
    val calibrationSummary: String,
    val gateTimeEntries: List<GateTimeEntry>,
    val topRejections: List<RejectCountEntry>,
    val minFlexDeg: Float,
    val maxFlexDeg: Float,
    val minHeightM: Float,
    val maxHeightM: Float,
    val diagnosticCallouts: List<String>,
)

/** Complete renderer-agnostic graph layout consumed by Canvas and HTML/SVG renderers. */
data class ActionGraphModel(
    val windowStartMs: Long,
    val windowEndMs: Long,
    val lanes: List<ActionGraphLane>,
    val summary: ActionGraphSummary,
)

/**
 * Pure Kotlin renderer-agnostic Action Graph layout engine.
 * Converts a [FusionTraceSnapshot] into 6 synchronized lanes and a diagnostic summary.
 */
object ActionGraphLayout {

    // Palette (ARGB hex, high-contrast on both dark & light themes via alpha-blended fills)
    const val COL_IDLE = 0xFF64748BL
    const val COL_QIYAM = 0xFF2563EBL
    const val COL_RUKU = 0xFFD97706L
    const val COL_ITIDAL = 0xFF0891B2L
    const val COL_SAJDA = 0xFF059669L
    const val COL_JALSA = 0xFF7C3AEDL
    const val COL_TASHAHHUD = 0xFF4F46E5L

    const val COL_ACT_STILL = 0xFF10B981L
    const val COL_ACT_PRAYER_MOVE = 0xFF3B82F6L
    const val COL_ACT_BUMP = 0xFFF59E0BL
    const val COL_ACT_WALKING = 0xFFEF4444L
    const val COL_ACT_HANDLING = 0xFFDC2626L
    const val COL_ACT_NOT_IN_PLACE = 0xFF991B1BL

    const val COL_OCC_FULL = 0xFF10B981L
    const val COL_OCC_LOWER = 0xFF0EA5E9L
    const val COL_OCC_UPPER = 0xFFF59E0BL
    const val COL_OCC_TARGET = 0xFFEF4444L
    const val COL_OCC_LOST = 0xFF6B7280L

    const val COL_FLEX = 0xFF2563EBL
    const val COL_LATERAL = 0xFF9333EAL
    const val COL_TWIST = 0xFF64748BL
    const val COL_HEIGHT = 0xFF0D9488L
    const val COL_LUX = 0xFFD97706L
    const val COL_PROX = 0xFF059669L
    const val COL_COVERED = 0xFFDC2626L
    const val COL_GYRO = 0xFF2563EBL
    const val COL_LIN = 0xFFEA580CL
    const val COL_STEP = 0xFFEF4444L
    const val COL_THRESH = 0xFF94A3B8L

    const val COL_COUNTED = 0xFF16A34AL
    const val COL_BRIDGED = 0xFFD97706L
    const val COL_UNCERTAIN = 0xFFF59E0BL
    const val COL_REJECTED = 0xFFDC2626L
    const val COL_SAHW = 0xFF2563EBL
    const val COL_GAP = 0xFF64748BL
    const val COL_MANUAL = 0xFF9333EAL
    const val COL_CALIB = 0xFF0891B2L

    fun phaseColor(phase: PrayerPhaseState): Long = when (phase) {
        PrayerPhaseState.IDLE -> COL_IDLE
        PrayerPhaseState.QIYAM -> COL_QIYAM
        PrayerPhaseState.RUKU -> COL_RUKU
        PrayerPhaseState.ITIDAL -> COL_ITIDAL
        PrayerPhaseState.SAJDA_1 -> COL_SAJDA
        PrayerPhaseState.JALSA -> COL_JALSA
        PrayerPhaseState.SAJDA_2 -> COL_SAJDA
        PrayerPhaseState.TASHAHHUD -> COL_TASHAHHUD
    }

    fun activityColor(state: ActivityState): Long = when (state) {
        ActivityState.STILL -> COL_ACT_STILL
        ActivityState.PRAYER_MOVE -> COL_ACT_PRAYER_MOVE
        ActivityState.BUMP -> COL_ACT_BUMP
        ActivityState.WALKING -> COL_ACT_WALKING
        ActivityState.HANDLING -> COL_ACT_HANDLING
        ActivityState.NOT_IN_PLACE -> COL_ACT_NOT_IN_PLACE
    }

    fun occlusionColor(state: OcclusionState): Long = when (state) {
        OcclusionState.FULL -> COL_OCC_FULL
        OcclusionState.LOWER_OCCLUDED -> COL_OCC_LOWER
        OcclusionState.UPPER_ONLY -> COL_OCC_UPPER
        OcclusionState.TARGET_OCCLUDED -> COL_OCC_TARGET
        OcclusionState.LOST -> COL_OCC_LOST
    }

    /**
     * Builds the complete 6-lane [ActionGraphModel] for `[windowStartMs, windowEndMs]`.
     * When [maxPolylinePoints] > 0, each polyline is envelope-downsampled (min/max per bucket)
     * to at most [maxPolylinePoints] points while preserving every discrete event marker.
     */
    fun build(
        snapshot: FusionTraceSnapshot,
        windowStartMs: Long = snapshot.startMs,
        windowEndMs: Long = snapshot.endMs,
        maxPolylinePoints: Int = 0,
    ): ActionGraphModel {
        val wStart = min(windowStartMs, windowEndMs)
        val wEnd = max(windowStartMs, windowEndMs).let { if (it <= wStart) wStart + 1_000L else it }

        val idxRange = findSampleRange(snapshot.tMs, wStart, wEnd)
        val startIdx = idxRange.first
        val endIdxExclusive = idxRange.second
        val windowEvents = snapshot.events.filter { it.tMs in wStart..wEnd }

        val summary = buildSummary(snapshot)
        val lanes = listOf(
            buildPhaseLane(snapshot, startIdx, endIdxExclusive, wStart, wEnd),
            buildActivityGateLane(snapshot, startIdx, endIdxExclusive, wStart, wEnd),
            buildPostureProbsLane(snapshot, startIdx, endIdxExclusive, maxPolylinePoints),
            buildModeSignalLane(snapshot, startIdx, endIdxExclusive, wStart, wEnd, maxPolylinePoints),
            buildMotionLane(snapshot, startIdx, endIdxExclusive, wStart, wEnd, maxPolylinePoints),
            buildDecisionsLane(windowEvents),
        )

        return ActionGraphModel(
            windowStartMs = wStart,
            windowEndMs = wEnd,
            lanes = lanes,
            summary = summary,
        )
    }

    private fun buildPhaseLane(
        s: FusionTraceSnapshot,
        startIdx: Int,
        endIdx: Int,
        wStart: Long,
        wEnd: Long,
    ): ActionGraphLane {
        val bands = mutableListOf<GraphBand>()
        val labels = mutableListOf<GraphLabel>()
        if (endIdx > startIdx) {
            var runStart = s.tMs[startIdx].coerceAtLeast(wStart)
            var runPhase = s.phaseAt(startIdx)
            for (i in (startIdx + 1) until endIdx) {
                val p = s.phaseAt(i)
                if (p != runPhase) {
                    val t = s.tMs[i]
                    bands.add(GraphBand(runStart, t, phaseColor(runPhase), runPhase.name))
                    labels.add(GraphLabel(t, 0.5f, phaseColor(p), p.name))
                    runStart = t
                    runPhase = p
                }
            }
            val finalEnd = max(s.tMs[endIdx - 1], runStart + 100L).coerceAtMost(wEnd)
            bands.add(GraphBand(runStart, finalEnd, phaseColor(runPhase), runPhase.name))
        }
        return ActionGraphLane(
            id = ActionGraphLaneId.PHASE,
            title = "Phase",
            yMin = 0f,
            yMax = 1f,
            yUnit = "",
            bands = bands,
            hBands = emptyList(),
            hLines = emptyList(),
            polylines = emptyList(),
            markers = emptyList(),
            labels = labels,
        )
    }

    private fun buildActivityGateLane(
        s: FusionTraceSnapshot,
        startIdx: Int,
        endIdx: Int,
        wStart: Long,
        wEnd: Long,
    ): ActionGraphLane {
        val bands = mutableListOf<GraphBand>()
        val labels = mutableListOf<GraphLabel>()
        if (endIdx > startIdx) {
            var runStart = s.tMs[startIdx].coerceAtLeast(wStart)
            var runState = s.activityAt(startIdx)
            var runBits = s.activityReasonBits[startIdx]
            for (i in (startIdx + 1) until endIdx) {
                val st = s.activityAt(i)
                val bits = s.activityReasonBits[i]
                if (st != runState) {
                    val t = s.tMs[i]
                    val detail = FusionTraceSnapshot.describeActivityReasons(runBits)
                    bands.add(GraphBand(runStart, t, activityColor(runState), runState.name, detail))
                    if (isHoldState(runState)) {
                        val txt = if (detail.isNotEmpty()) "${runState.name}: $detail" else runState.name
                        labels.add(GraphLabel(runStart, 0.5f, activityColor(runState), txt))
                    }
                    runStart = t
                    runState = st
                    runBits = bits
                } else {
                    runBits = runBits or bits
                }
            }
            val finalEnd = max(s.tMs[endIdx - 1], runStart + 100L).coerceAtMost(wEnd)
            val detail = FusionTraceSnapshot.describeActivityReasons(runBits)
            bands.add(GraphBand(runStart, finalEnd, activityColor(runState), runState.name, detail))
            if (isHoldState(runState)) {
                val txt = if (detail.isNotEmpty()) "${runState.name}: $detail" else runState.name
                labels.add(GraphLabel(runStart, 0.5f, activityColor(runState), txt))
            }
        }
        return ActionGraphLane(
            id = ActionGraphLaneId.ACTIVITY_GATE,
            title = "ActivityGate",
            yMin = 0f,
            yMax = 1f,
            yUnit = "",
            bands = bands,
            hBands = emptyList(),
            hLines = emptyList(),
            polylines = emptyList(),
            markers = emptyList(),
            labels = labels,
        )
    }

    private fun buildPostureProbsLane(
        s: FusionTraceSnapshot,
        startIdx: Int,
        endIdx: Int,
        maxPts: Int,
    ): ActionGraphLane {
        val polylines = if (endIdx > startIdx) {
            listOf(
                makePolyline("pQiyam", COL_QIYAM, false, 2.0f, s.tMs, s.pQiyam, startIdx, endIdx, "", maxPts),
                makePolyline("pRuku", COL_RUKU, false, 2.0f, s.tMs, s.pRuku, startIdx, endIdx, "", maxPts),
                makePolyline("pSajda", COL_SAJDA, false, 2.2f, s.tMs, s.pSajda, startIdx, endIdx, "", maxPts),
                makePolyline("pJalsa", COL_JALSA, false, 2.0f, s.tMs, s.pJalsa, startIdx, endIdx, "", maxPts),
            )
        } else {
            emptyList()
        }
        val hLines = listOf(
            GraphHLine(s.enterP, COL_THRESH, true, "enterP ${format2(s.enterP)}"),
        )
        return ActionGraphLane(
            id = ActionGraphLaneId.POSTURE_PROBS,
            title = "Posture Probs",
            yMin = 0f,
            yMax = 1.05f,
            yUnit = "P",
            bands = emptyList(),
            hBands = emptyList(),
            hLines = hLines,
            polylines = polylines,
            markers = emptyList(),
            labels = emptyList(),
        )
    }

    private fun buildModeSignalLane(
        s: FusionTraceSnapshot,
        startIdx: Int,
        endIdx: Int,
        wStart: Long,
        wEnd: Long,
        maxPts: Int,
    ): ActionGraphLane = when (s.mode) {
        TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER ->
            buildPocketSignalLane(s, startIdx, endIdx, maxPts)
        TrackingMode.PRAYER_MAT ->
            buildPrayerMatSignalLane(s, startIdx, endIdx, wStart, wEnd, maxPts)
        TrackingMode.CAMERA ->
            buildCameraSignalLane(s, startIdx, endIdx, wStart, wEnd, maxPts)
    }

    private fun buildPocketSignalLane(
        s: FusionTraceSnapshot,
        startIdx: Int,
        endIdx: Int,
        maxPts: Int,
    ): ActionGraphLane {
        val isTrouser = s.mode == TrackingMode.POCKET_TROUSER
        var minDeg = -35f
        var maxDeg = if (isTrouser) 130f else 155f
        var minH = -1.25f
        var maxH = 0.30f
        for (i in startIdx until endIdx) {
            val f = s.flexionDeg[i]
            val l = s.lateralDeg[i]
            val tw = s.twistDeg[i]
            val h = s.heightRelQiyamM[i]
            if (f.isFinite()) {
                if (f < minDeg) minDeg = f - 5f
                if (f > maxDeg) maxDeg = f + 10f
            }
            if (l.isFinite()) {
                if (l < minDeg) minDeg = l - 5f
                if (l > maxDeg) maxDeg = l + 5f
            }
            if (tw.isFinite()) {
                if (tw < minDeg) minDeg = tw - 5f
                if (tw > maxDeg) maxDeg = tw + 5f
            }
            if (h.isFinite()) {
                if (h < minH) minH = h - 0.1f
                if (h > maxH) maxH = h + 0.1f
            }
        }
        minDeg = minDeg.coerceAtLeast(-180f)
        maxDeg = maxDeg.coerceAtMost(200f)

        val hBands = mutableListOf<GraphHBand>()
        val hLines = mutableListOf<GraphHLine>()

        fun addAnchor(label: String, center: Float, sigma: Float, color: Long) {
            hBands.add(GraphHBand(center - sigma, center + sigma, (color and 0x00FFFFFFL) or 0x22000000L, "$label ±${sigma.roundToInt()}°"))
            hLines.add(GraphHLine(center, color, true, "$label ${center.roundToInt()}°"))
        }

        addAnchor("Q", s.qiyamFlexDeg, s.qiyamFlexSigmaDeg, COL_QIYAM)
        if (!isTrouser) {
            addAnchor("R", s.rukuFlexDeg, s.rukuFlexSigmaDeg, COL_RUKU)
        }
        addAnchor("S", s.sajdaFlexDeg, s.sajdaFlexSigmaDeg, COL_SAJDA)
        addAnchor("J", s.jalsaFlexDeg, s.jalsaFlexSigmaDeg, COL_JALSA)

        hLines.add(GraphHLine(s.handlingLeanDeg, COL_ACT_HANDLING, true, "+lean ${s.handlingLeanDeg.roundToInt()}°"))
        hLines.add(GraphHLine(-s.handlingLeanDeg, COL_ACT_HANDLING, true, "-lean ${(-s.handlingLeanDeg).roundToInt()}°"))
        if (isTrouser) {
            hLines.add(
                GraphHLine(
                    yValue = -s.trouserSajdaMinDropM,
                    argb = COL_HEIGHT,
                    dashed = true,
                    label = "drop -${format2(s.trouserSajdaMinDropM)}m",
                    useSecondaryAxis = true,
                ),
            )
        }

        val polylines = if (endIdx > startIdx) {
            listOf(
                makePolyline("flexion", COL_FLEX, false, 2.4f, s.tMs, s.flexionDeg, startIdx, endIdx, "°", maxPts),
                makePolyline("lateral", COL_LATERAL, false, 1.5f, s.tMs, s.lateralDeg, startIdx, endIdx, "°", maxPts),
                makePolyline("twist", COL_TWIST, true, 1.3f, s.tMs, s.twistDeg, startIdx, endIdx, "°", maxPts),
                makePolyline("height", COL_HEIGHT, false, 2.0f, s.tMs, s.heightRelQiyamM, startIdx, endIdx, "m", maxPts, useSecondaryAxis = true),
            )
        } else {
            emptyList()
        }

        return ActionGraphLane(
            id = ActionGraphLaneId.MODE_SIGNAL,
            title = if (isTrouser) "Trouser Angles & Height" else "Chest Angles & Height",
            yMin = minDeg,
            yMax = maxDeg,
            yUnit = "°",
            secondaryYMin = minH,
            secondaryYMax = maxH,
            secondaryYUnit = "m",
            hasSecondaryAxis = true,
            bands = emptyList(),
            hBands = hBands,
            hLines = hLines,
            polylines = polylines,
            markers = emptyList(),
            labels = emptyList(),
        )
    }

    private fun buildPrayerMatSignalLane(
        s: FusionTraceSnapshot,
        startIdx: Int,
        endIdx: Int,
        wStart: Long,
        wEnd: Long,
        maxPts: Int,
    ): ActionGraphLane {
        val roomLux = s.roomLux.coerceAtLeast(10f)
        val n = (endIdx - startIdx).coerceAtLeast(0)
        val ratios = FloatArray(n)
        val bands = mutableListOf<GraphBand>()
        val markers = mutableListOf<GraphMarker>()

        var proxActive = false
        var proxStart = wStart
        var coveredActive = false
        var coveredStart = wStart
        var prevImpulse = false

        for (i in 0 until n) {
            val idx = startIdx + i
            val t = s.tMs[idx]
            val lux = s.lightLux[idx]
            ratios[i] = if (lux.isFinite()) (lux / roomLux).coerceIn(0f, 1.4f) else Float.NaN

            val isProx = s.flagSetAt(idx, TraceSampleFlags.PROXIMITY_NEAR)
            if (isProx && !proxActive) {
                proxActive = true
                proxStart = t
            } else if (!isProx && proxActive) {
                proxActive = false
                bands.add(GraphBand(proxStart, t, (COL_PROX and 0x00FFFFFFL) or 0x44000000L, "PROX NEAR"))
            }

            val isCov = s.flagSetAt(idx, TraceSampleFlags.MAT_PHONE_COVERED)
            if (isCov && !coveredActive) {
                coveredActive = true
                coveredStart = t
            } else if (!isCov && coveredActive) {
                coveredActive = false
                bands.add(GraphBand(coveredStart, t, (COL_COVERED and 0x00FFFFFFL) or 0x44000000L, "COVERED"))
            }

            val hasImpulse = ((s.evidenceReasonBits[idx] and EvidenceReason.MAT_FLOOR_IMPULSE) != 0) ||
                s.flagSetAt(idx, TraceSampleFlags.MAT_FLOOR_CORROBORATED)
            if (hasImpulse && !prevImpulse) {
                markers.add(
                    GraphMarker(
                        tMs = t,
                        yNorm = 0.85f,
                        argb = COL_SAJDA,
                        style = MarkerStyle.TRIANGLE,
                        label = "Impulse",
                        detail = "Floor impulse corroborated",
                    ),
                )
            }
            prevImpulse = hasImpulse
        }
        if (proxActive && endIdx > startIdx) {
            bands.add(GraphBand(proxStart, max(s.tMs[endIdx - 1], proxStart + 100L).coerceAtMost(wEnd), (COL_PROX and 0x00FFFFFFL) or 0x44000000L, "PROX NEAR"))
        }
        if (coveredActive && endIdx > startIdx) {
            bands.add(GraphBand(coveredStart, max(s.tMs[endIdx - 1], coveredStart + 100L).coerceAtMost(wEnd), (COL_COVERED and 0x00FFFFFFL) or 0x44000000L, "COVERED"))
        }

        val windowT = if (n > 0) LongArray(n) { s.tMs[startIdx + it] } else LongArray(0)
        val polylines = if (n > 0) {
            listOf(
                makePolylineFromWindow("lux/room", COL_LUX, false, 2.2f, windowT, ratios, "×", maxPts),
            )
        } else {
            emptyList()
        }

        val hLines = listOf(
            GraphHLine(s.matShadowEnter, COL_ACT_WALKING, true, "shadowEnter ${format2(s.matShadowEnter)}"),
            GraphHLine(s.matShadowExit, COL_QIYAM, true, "shadowExit ${format2(s.matShadowExit)}"),
        )

        return ActionGraphLane(
            id = ActionGraphLaneId.MODE_SIGNAL,
            title = "Mat Lux, Prox & Floor",
            yMin = 0f,
            yMax = 1.4f,
            yUnit = "×",
            bands = bands,
            hBands = emptyList(),
            hLines = hLines,
            polylines = polylines,
            markers = markers,
            labels = emptyList(),
        )
    }

    private fun buildCameraSignalLane(
        s: FusionTraceSnapshot,
        startIdx: Int,
        endIdx: Int,
        wStart: Long,
        wEnd: Long,
        maxPts: Int,
    ): ActionGraphLane {
        val bands = mutableListOf<GraphBand>()
        if (endIdx > startIdx) {
            var runStart = s.tMs[startIdx].coerceAtLeast(wStart)
            var runOcc = s.occlusionAt(startIdx)
            for (i in (startIdx + 1) until endIdx) {
                val occ = s.occlusionAt(i)
                if (occ != runOcc) {
                    val t = s.tMs[i]
                    bands.add(GraphBand(runStart, t, (occlusionColor(runOcc) and 0x00FFFFFFL) or 0x44000000L, runOcc.name))
                    runStart = t
                    runOcc = occ
                }
            }
            val finalEnd = max(s.tMs[endIdx - 1], runStart + 100L).coerceAtMost(wEnd)
            bands.add(GraphBand(runStart, finalEnd, (occlusionColor(runOcc) and 0x00FFFFFFL) or 0x44000000L, runOcc.name))
        }

        val polylines = if (endIdx > startIdx) {
            listOf(
                makePolyline("beliefConf", COL_QIYAM, false, 2.0f, s.tMs, s.beliefConf, startIdx, endIdx, "", maxPts),
                makePolyline("torsoDeg", COL_SAJDA, false, 2.0f, s.tMs, s.flexionDeg, startIdx, endIdx, "°", maxPts, useSecondaryAxis = true),
            )
        } else {
            emptyList()
        }

        return ActionGraphLane(
            id = ActionGraphLaneId.MODE_SIGNAL,
            title = "Camera Occlusion & Pose",
            yMin = 0f,
            yMax = 1.05f,
            yUnit = "conf",
            secondaryYMin = 0f,
            secondaryYMax = 150f,
            secondaryYUnit = "°",
            hasSecondaryAxis = true,
            bands = bands,
            hBands = emptyList(),
            hLines = emptyList(),
            polylines = polylines,
            markers = emptyList(),
            labels = emptyList(),
        )
    }

    private fun buildMotionLane(
        s: FusionTraceSnapshot,
        startIdx: Int,
        endIdx: Int,
        wStart: Long,
        wEnd: Long,
        maxPts: Int,
    ): ActionGraphLane {
        val bands = mutableListOf<GraphBand>()
        val markers = mutableListOf<GraphMarker>()
        var yMax = 4.0f

        var stillActive = false
        var stillStart = wStart
        for (i in startIdx until endIdx) {
            val t = s.tMs[i]
            val g = s.gyroMag[i]
            val l = s.linMag[i]
            if (g.isFinite() && g > yMax) yMax = g * 1.1f
            if (l.isFinite() && l > yMax) yMax = l * 1.1f

            val isStill = s.flagSetAt(i, TraceSampleFlags.IS_STILL)
            if (isStill && !stillActive) {
                stillActive = true
                stillStart = t
            } else if (!isStill && stillActive) {
                stillActive = false
                bands.add(GraphBand(stillStart, t, (COL_ACT_STILL and 0x00FFFFFFL) or 0x26000000L, "STILL"))
            }

            val steps = s.stepEvents[i]
            if (steps > 0) {
                markers.add(
                    GraphMarker(
                        tMs = t,
                        yNorm = 0.88f,
                        argb = COL_STEP,
                        style = MarkerStyle.TRIANGLE,
                        label = "Step +$steps",
                        detail = "$steps hardware step event(s)",
                    ),
                )
            }
        }
        if (stillActive && endIdx > startIdx) {
            bands.add(GraphBand(stillStart, max(s.tMs[endIdx - 1], stillStart + 100L).coerceAtMost(wEnd), (COL_ACT_STILL and 0x00FFFFFFL) or 0x26000000L, "STILL"))
        }
        yMax = yMax.coerceAtMost(30f)

        val linLabel = if (s.mode == TrackingMode.CAMERA) "bodySpeed" else "linMag"
        val linUnit = if (s.mode == TrackingMode.CAMERA) "t/s" else "m/s²"
        val polylines = if (endIdx > startIdx) {
            if (s.mode == TrackingMode.CAMERA) {
                listOf(
                    makePolyline(linLabel, COL_LIN, false, 2.0f, s.tMs, s.linMag, startIdx, endIdx, linUnit, maxPts),
                )
            } else {
                listOf(
                    makePolyline("gyroMag", COL_GYRO, false, 1.8f, s.tMs, s.gyroMag, startIdx, endIdx, "rad/s", maxPts),
                    makePolyline(linLabel, COL_LIN, false, 1.8f, s.tMs, s.linMag, startIdx, endIdx, linUnit, maxPts),
                )
            }
        } else {
            emptyList()
        }

        return ActionGraphLane(
            id = ActionGraphLaneId.MOTION,
            title = "Motion & Steps",
            yMin = 0f,
            yMax = yMax,
            yUnit = if (s.mode == TrackingMode.CAMERA) "t/s" else "rad/s | m/s²",
            bands = bands,
            hBands = emptyList(),
            hLines = emptyList(),
            polylines = polylines,
            markers = markers,
            labels = emptyList(),
        )
    }

    private fun buildDecisionsLane(events: List<TraceEvent>): ActionGraphLane {
        val markers = mutableListOf<GraphMarker>()
        for (ev in events) {
            when (ev) {
                is TraceEvent.RakatCounted -> {
                    val col = if (ev.bridged) COL_BRIDGED else COL_COUNTED
                    val style = if (ev.bridged) MarkerStyle.DIAMOND else MarkerStyle.CIRCLE
                    val tags = buildString {
                        append("score=${format2(ev.score)} ${ev.confidence.name}")
                        if (ev.bridged) append(" [bridged]")
                        if (ev.withoutRuku) append(" [no-ruku]")
                    }
                    markers.add(
                        GraphMarker(
                            tMs = ev.tMs,
                            yNorm = 0.78f,
                            argb = col,
                            style = style,
                            label = "R#${ev.rakatNumber}",
                            detail = "Rakat #${ev.rakatNumber} counted ($tags)",
                        ),
                    )
                }
                is TraceEvent.RakatUncertain -> {
                    val why = FusionTraceSnapshot.describeUncertainReasons(ev.reasonBits)
                    markers.add(
                        GraphMarker(
                            tMs = ev.tMs,
                            yNorm = 0.56f,
                            argb = COL_UNCERTAIN,
                            style = MarkerStyle.TRIANGLE,
                            label = "Uncertain",
                            detail = "Uncertain rakat (score=${format2(ev.score)})${if (why.isNotEmpty()) ": $why" else ""}",
                        ),
                    )
                }
                is TraceEvent.TransitionRejected -> {
                    val extra = if (ev.reason == RejectReason.GATE_HELD && ev.detailBits != 0) {
                        val r = FusionTraceSnapshot.describeActivityReasons(ev.detailBits)
                        if (r.isNotEmpty()) " [$r]" else ""
                    } else {
                        ""
                    }
                    val detailVal = formatRejectDetail(ev.reason, ev.detailValue, ev.detailBits)
                    markers.add(
                        GraphMarker(
                            tMs = ev.tMs,
                            yNorm = 0.28f,
                            argb = COL_REJECTED,
                            style = MarkerStyle.CROSS,
                            label = ev.reason.shortLabel,
                            detail = "${ev.from.name}->${ev.wanted.name}: ${ev.reason.name} ($detailVal)$extra",
                        ),
                    )
                }
                is TraceEvent.SajdaSahw -> {
                    markers.add(
                        GraphMarker(
                            tMs = ev.tMs,
                            yNorm = 0.72f,
                            argb = COL_SAHW,
                            style = MarkerStyle.STAR,
                            label = "Sahw #${ev.sahwCount}",
                            detail = "Sajda Sahw #${ev.sahwCount} detected",
                        ),
                    )
                }
                is TraceEvent.GapFrozen -> {
                    markers.add(
                        GraphMarker(
                            tMs = ev.tMs,
                            yNorm = 0.45f,
                            argb = COL_GAP,
                            style = MarkerStyle.SQUARE,
                            label = "Gap ${ev.gapDurationMs}ms",
                            detail = "Sensor gap frozen (${ev.gapDurationMs} ms)",
                        ),
                    )
                }
                is TraceEvent.ManualAdjust -> {
                    val sign = if (ev.delta >= 0) "+${ev.delta}" else "${ev.delta}"
                    markers.add(
                        GraphMarker(
                            tMs = ev.tMs,
                            yNorm = 0.86f,
                            argb = COL_MANUAL,
                            style = MarkerStyle.DIAMOND,
                            label = "Manual $sign",
                            detail = "Manual adjust $sign -> ${ev.newCompleted} (${ev.reason})",
                        ),
                    )
                }
                is TraceEvent.CalibrationApplied -> {
                    markers.add(
                        GraphMarker(
                            tMs = ev.tMs,
                            yNorm = 0.14f,
                            argb = COL_CALIB,
                            style = MarkerStyle.CIRCLE,
                            label = if (ev.isUserCalibrated) "User Cal" else "Default Cal",
                            detail = "Calibration applied: ${ev.summary}",
                        ),
                    )
                }
                is TraceEvent.MoveSegment -> {
                    val slipTag = if (ev.slip) " [SLIP]" else ""
                    val rejTag = if (ev.rejectReason.isNotEmpty()) " rej=${ev.rejectReason}" else ""
                    markers.add(
                        GraphMarker(
                            tMs = ev.tMs,
                            yNorm = 0.56f,
                            argb = if (ev.slip) COL_UNCERTAIN else COL_CALIB,
                            style = MarkerStyle.CIRCLE,
                            label = if (ev.transition.isNotEmpty()) ev.transition else "Move",
                            detail = "dH=${ActionGraphLayout.format2(ev.deltaHM)}m g=${ActionGraphLayout.format2(ev.gravAngleDeg)}° ${ev.durMs}ms$slipTag S=[${ActionGraphLayout.format2(ev.s1)},${ActionGraphLayout.format2(ev.s2)},${ActionGraphLayout.format2(ev.s3)},${ActionGraphLayout.format2(ev.s4)},${ActionGraphLayout.format2(ev.s5)}]$rejTag",
                        ),
                    )
                }
                is TraceEvent.PhaseChange,
                is TraceEvent.GateHoldStart,
                is TraceEvent.GateHoldEnd,
                is TraceEvent.OcclusionChange,
                -> Unit
            }
        }

        return ActionGraphLane(
            id = ActionGraphLaneId.DECISIONS,
            title = "Decisions",
            yMin = 0f,
            yMax = 1f,
            yUnit = "",
            bands = emptyList(),
            hBands = emptyList(),
            hLines = emptyList(),
            polylines = emptyList(),
            markers = markers,
            labels = emptyList(),
        )
    }

    private fun buildSummary(s: FusionTraceSnapshot): ActionGraphSummary {
        val stateDurations = LongArray(ActivityState.entries.size)
        var totalSampleSpanMs = 0L
        var minFlex = Float.POSITIVE_INFINITY
        var maxFlex = Float.NEGATIVE_INFINITY
        var minH = Float.POSITIVE_INFINITY
        var maxH = Float.NEGATIVE_INFINITY
        var occludedMs = 0L

        val n = s.sampleCount
        for (i in 0 until n) {
            val f = s.flexionDeg[i]
            if (f.isFinite()) {
                if (f < minFlex) minFlex = f
                if (f > maxFlex) maxFlex = f
            }
            val h = s.heightRelQiyamM[i]
            if (h.isFinite()) {
                if (h < minH) minH = h
                if (h > maxH) maxH = h
            }
            if (i + 1 < n) {
                val dt = (s.tMs[i + 1] - s.tMs[i]).coerceAtLeast(0L)
                stateDurations[s.activityAt(i).ordinal] += dt
                totalSampleSpanMs += dt
                val occ = s.occlusionAt(i)
                if (occ == OcclusionState.TARGET_OCCLUDED || occ == OcclusionState.LOST) {
                    occludedMs += dt
                }
            }
        }
        if (!minFlex.isFinite()) { minFlex = 0f; maxFlex = 0f }
        if (!minH.isFinite()) { minH = 0f; maxH = 0f }

        val gateEntries = ActivityState.entries.mapNotNull { st ->
            val dur = stateDurations[st.ordinal]
            if (dur <= 0L) return@mapNotNull null
            val pct = if (totalSampleSpanMs > 0L) (dur * 100f / totalSampleSpanMs) else 0f
            GateTimeEntry(st, dur, pct)
        }.sortedByDescending { it.durationMs }

        val rejectCounts = IntArray(RejectReason.entries.size)
        var uncertainCount = 0
        var rejectedTotal = 0
        for (ev in s.events) {
            when (ev) {
                is TraceEvent.TransitionRejected -> {
                    rejectCounts[ev.reason.ordinal] += 1
                    rejectedTotal += 1
                }
                is TraceEvent.RakatUncertain -> uncertainCount += 1
                else -> Unit
            }
        }

        val topRejections = RejectReason.entries
            .mapNotNull { r ->
                val c = rejectCounts[r.ordinal]
                if (c > 0) RejectCountEntry(r, c) else null
            }
            .sortedByDescending { it.count }
            .take(3)

        val callouts = mutableListOf<String>()
        if (s.mode == TrackingMode.POCKET_TROUSER && n > 0) {
            if (maxFlex < s.sajdaFlexDeg - s.sajdaFlexSigmaDeg) {
                callouts.add(
                    "Sajda anchor ${s.sajdaFlexDeg.roundToInt()}° (±${s.sajdaFlexSigmaDeg.roundToInt()}°), " +
                        "max thigh flex seen ${maxFlex.roundToInt()}° — sajda never reachable",
                )
            }
            if (rejectCounts[RejectReason.TROUSER_DROP_TOO_SMALL.ordinal] > 0) {
                callouts.add(
                    "Trouser vertical drop stayed above -${format2(s.trouserSajdaMinDropM)} m " +
                        "(min seen ${format2(minH)} m) — blocked Sajda ${rejectCounts[RejectReason.TROUSER_DROP_TOO_SMALL.ordinal]}×",
                )
            }
        } else if (s.mode == TrackingMode.POCKET_CHEST && n > 0) {
            if (maxFlex < s.sajdaFlexDeg - s.sajdaFlexSigmaDeg) {
                callouts.add(
                    "Sajda anchor ${s.sajdaFlexDeg.roundToInt()}° (±${s.sajdaFlexSigmaDeg.roundToInt()}°), " +
                        "max torso flex seen ${maxFlex.roundToInt()}° — sajda never reachable",
                )
            }
        } else if (s.mode == TrackingMode.PRAYER_MAT) {
            val noImp = rejectCounts[RejectReason.MAT_NO_FLOOR_IMPULSE.ordinal]
            if (noImp > 0) {
                callouts.add("No floor impulse corroborated ($noImp×) — phone may be on thick padding or hand-covered")
            }
        } else if (s.mode == TrackingMode.CAMERA && totalSampleSpanMs > 0L) {
            val occPct = occludedMs * 100f / totalSampleSpanMs
            if (occPct >= 10f || rejectCounts[RejectReason.OCCLUDED_TOO_LONG.ordinal] > 0) {
                callouts.add("Target occluded ${occPct.roundToInt()}% of session")
            }
        }

        for (entry in gateEntries) {
            if (isHoldState(entry.state) && entry.percent >= 10f) {
                callouts.add("ActivityGate held ${entry.percent.roundToInt()}% in ${entry.state.name}")
            }
        }
        if (s.truncated) {
            callouts.add("Trace buffer wrapped — showing newest ${s.sampleCount} samples")
        }

        return ActionGraphSummary(
            mode = s.mode,
            durationMs = s.durationMs,
            sampleCount = s.sampleCount,
            eventCount = s.events.size,
            countedRakats = s.countedRakats,
            expectedRakats = s.expectedRakats,
            sajdaSahwCount = s.sajdaSahwCount,
            uncertainCount = uncertainCount,
            rejectedCount = rejectedTotal,
            truncated = s.truncated,
            isUserCalibrated = s.isUserCalibrated,
            calibrationSummary = s.calibrationSummary,
            gateTimeEntries = gateEntries,
            topRejections = topRejections,
            minFlexDeg = minFlex,
            maxFlexDeg = maxFlex,
            minHeightM = minH,
            maxHeightM = maxH,
            diagnosticCallouts = callouts,
        )
    }

    private fun isHoldState(st: ActivityState): Boolean =
        st == ActivityState.WALKING || st == ActivityState.HANDLING || st == ActivityState.NOT_IN_PLACE

    fun formatRejectDetail(reason: RejectReason, value: Float, detailBits: Int = RejectDetailUnit.UNSPECIFIED): String {
        if (!value.isFinite()) return "-"
        return when (reason) {
            RejectReason.TROUSER_DROP_TOO_SMALL -> "${format2(value)}m"
            RejectReason.GATE_HELD,
            RejectReason.NOT_SETTLED,
            RejectReason.FLOOR_NOT_MET,
            RejectReason.MAT_PAIR_TOO_FAST,
            RejectReason.MAT_GAP_BETWEEN_PAIRS,
            RejectReason.OCCLUDED_TOO_LONG,
            -> "${value.toDouble().roundToLong()}ms"
            RejectReason.STAND_UP_NOT_CONFIRMED -> when (detailBits) {
                RejectDetailUnit.DEGREES -> "${format2(value)}°"
                RejectDetailUnit.METERS -> "${format2(value)}m"
                else -> format2(value)
            }
            RejectReason.SCORE_BELOW_THRESHOLD -> "score=${format2(value)}"
            else -> format2(value)
        }
    }

    private fun findSampleRange(tMs: LongArray, wStart: Long, wEnd: Long): Pair<Int, Int> {
        val n = tMs.size
        if (n == 0) return 0 to 0
        var lo = 0
        var hi = n
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (tMs[mid] < wStart) lo = mid + 1 else hi = mid
        }
        val startIdx = (lo - 1).coerceAtLeast(0)

        lo = startIdx
        hi = n
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (tMs[mid] <= wEnd) lo = mid + 1 else hi = mid
        }
        val endIdx = (lo + 1).coerceAtMost(n)
        return startIdx to endIdx
    }

    private fun makePolyline(
        name: String,
        argb: Long,
        dashed: Boolean,
        strokeWidthPx: Float,
        allT: LongArray,
        allV: FloatArray,
        startIdx: Int,
        endIdx: Int,
        unit: String,
        maxPoints: Int,
        useSecondaryAxis: Boolean = false,
    ): GraphPolyline {
        val n = (endIdx - startIdx).coerceAtLeast(0)
        if (maxPoints <= 0 || n <= maxPoints) {
            val outT = LongArray(n) { allT[startIdx + it] }
            val outV = FloatArray(n) { allV[startIdx + it] }
            return GraphPolyline(name, argb, dashed, strokeWidthPx, outT, outV, unit, useSecondaryAxis)
        }
        return envelopeDownsample(name, argb, dashed, strokeWidthPx, allT, allV, startIdx, endIdx, unit, maxPoints, useSecondaryAxis)
    }

    private fun makePolylineFromWindow(
        name: String,
        argb: Long,
        dashed: Boolean,
        strokeWidthPx: Float,
        windowT: LongArray,
        windowV: FloatArray,
        unit: String,
        maxPoints: Int,
        useSecondaryAxis: Boolean = false,
    ): GraphPolyline {
        val n = windowT.size
        if (maxPoints <= 0 || n <= maxPoints) {
            return GraphPolyline(name, argb, dashed, strokeWidthPx, windowT, windowV, unit, useSecondaryAxis)
        }
        return envelopeDownsample(name, argb, dashed, strokeWidthPx, windowT, windowV, 0, n, unit, maxPoints, useSecondaryAxis)
    }

    /**
     * Min-max envelope downsampling preserving every peak/trough within at most [maxPoints] points.
     */
    private fun envelopeDownsample(
        name: String,
        argb: Long,
        dashed: Boolean,
        strokeWidthPx: Float,
        srcT: LongArray,
        srcV: FloatArray,
        startIdx: Int,
        endIdx: Int,
        unit: String,
        maxPoints: Int,
        useSecondaryAxis: Boolean,
    ): GraphPolyline {
        val n = endIdx - startIdx
        val buckets = (maxPoints / 2).coerceAtLeast(2)
        val outT = LongArray(buckets * 2)
        val outV = FloatArray(buckets * 2)
        var outSize = 0
        for (b in 0 until buckets) {
            val bStart = startIdx + ((b.toLong() * n) / buckets).toInt()
            val bEnd = startIdx + (((b + 1).toLong() * n) / buckets).toInt()
            if (bStart >= bEnd) continue
            var minIdx = bStart
            var maxIdx = bStart
            var minVal = Float.POSITIVE_INFINITY
            var maxVal = Float.NEGATIVE_INFINITY
            for (i in bStart until bEnd) {
                val v = srcV[i]
                if (!v.isFinite()) continue
                if (v < minVal) { minVal = v; minIdx = i }
                if (v > maxVal) { maxVal = v; maxIdx = i }
            }
            if (!minVal.isFinite()) {
                outT[outSize] = srcT[bStart]
                outV[outSize] = Float.NaN
                outSize += 1
            } else if (minIdx == maxIdx) {
                outT[outSize] = srcT[minIdx]
                outV[outSize] = srcV[minIdx]
                outSize += 1
            } else if (minIdx < maxIdx) {
                outT[outSize] = srcT[minIdx]
                outV[outSize] = srcV[minIdx]
                outSize += 1
                outT[outSize] = srcT[maxIdx]
                outV[outSize] = srcV[maxIdx]
                outSize += 1
            } else {
                outT[outSize] = srcT[maxIdx]
                outV[outSize] = srcV[maxIdx]
                outSize += 1
                outT[outSize] = srcT[minIdx]
                outV[outSize] = srcV[minIdx]
                outSize += 1
            }
        }
        return GraphPolyline(
            name = name,
            argb = argb,
            dashed = dashed,
            strokeWidthPx = strokeWidthPx,
            tMs = outT.copyOf(outSize),
            values = outV.copyOf(outSize),
            unit = unit,
            useSecondaryAxis = useSecondaryAxis,
        )
    }

    fun format2(v: Float): String {
        if (!v.isFinite()) return "-"
        val d = v.toDouble() * 100.0
        if (d >= 9.0e18 || d <= -9.0e18) return if (d > 0.0) ">9e16" else "<-9e16"
        val scaled = d.roundToLong()
        val sign = if (scaled < 0L) "-" else ""
        val absScaled = abs(scaled)
        val whole = absScaled / 100L
        val frac = absScaled % 100L
        val fracStr = if (frac < 10L) "0$frac" else "$frac"
        return "$sign$whole.$fracStr"
    }

    fun formatTimeSec(relMs: Long): String {
        val totalSec = (relMs / 1000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        val secStr = if (secs < 10L) "0$secs" else "$secs"
        return "${mins}:$secStr"
    }
}
