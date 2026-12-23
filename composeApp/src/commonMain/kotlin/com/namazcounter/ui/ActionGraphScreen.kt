package com.namazcounter.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.trace.ActionGraphLane
import com.namazcounter.domain.fusion.trace.ActionGraphLaneId
import com.namazcounter.domain.fusion.trace.ActionGraphLayout
import com.namazcounter.domain.fusion.trace.ActionGraphSummary
import com.namazcounter.domain.fusion.trace.FusionTraceSnapshot
import com.namazcounter.domain.fusion.trace.MarkerStyle
import com.namazcounter.domain.fusion.trace.TraceEvent
import com.namazcounter.domain.fusion.trace.TraceSampleFlags
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Review Action Graph entry point is enabled across all 4 tracking modes in all build variants. */
internal fun canShowActionGraphInReview(mode: TrackingMode): Boolean =
    mode == TrackingMode.CAMERA ||
        mode == TrackingMode.POCKET_CHEST ||
        mode == TrackingMode.POCKET_TROUSER ||
        mode == TrackingMode.PRAYER_MAT

/** Formats a single sample cursor readout cleanly for inspection & unit testing. */
internal fun formatActionGraphCursorSummary(
    snapshot: FusionTraceSnapshot,
    sampleIndex: Int,
): String {
    if (sampleIndex !in 0 until snapshot.sampleCount) return ""
    val relMs = (snapshot.tMs[sampleIndex] - snapshot.startMs).coerceAtLeast(0L)
    val tLabel = ActionGraphLayout.formatTimeSec(relMs)
    val phase = snapshot.phaseAt(sampleIndex).name
    val gate = snapshot.activityAt(sampleIndex).name
    val gateReason = FusionTraceSnapshot.describeActivityReasons(snapshot.activityReasonBits[sampleIndex])
    val pQ = safeRoundPercent(snapshot.pQiyam[sampleIndex])
    val pR = safeRoundPercent(snapshot.pRuku[sampleIndex])
    val pS = safeRoundPercent(snapshot.pSajda[sampleIndex])
    val pJ = safeRoundPercent(snapshot.pJalsa[sampleIndex])
    val modeDetail = when (snapshot.mode) {
        TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER ->
            "flex=${safeRoundDeg(snapshot.flexionDeg[sampleIndex])} lat=${safeRoundDeg(snapshot.lateralDeg[sampleIndex])} h=${ActionGraphLayout.format2(snapshot.heightRelQiyamM[sampleIndex])}m"
        TrackingMode.PRAYER_MAT -> {
            val lux = snapshot.lightLux[sampleIndex]
            val luxTxt = if (lux.isFinite()) "${lux.roundToInt()} lx" else "-"
            val prox = if (snapshot.flagSetAt(sampleIndex, TraceSampleFlags.PROXIMITY_NEAR)) "NEAR" else "FAR"
            "lux=$luxTxt prox=$prox"
        }
        TrackingMode.CAMERA ->
            "occ=${snapshot.occlusionAt(sampleIndex).name} torso=${safeRoundDeg(snapshot.flexionDeg[sampleIndex])} conf=${safeRoundPercent(snapshot.beliefConf[sampleIndex])}%"
    }
    return buildString {
        append("t=$tLabel • $phase • $gate")
        if (gateReason.isNotEmpty()) append(" ($gateReason)")
        append("\nP[Q=$pQ% R=$pR% S=$pS% J=$pJ%] • $modeDetail")
    }
}

private fun safeRoundPercent(v: Float): Int = if (v.isFinite()) (v * 100f).roundToInt() else 0

private fun safeRoundDeg(v: Float): String = if (v.isFinite()) "${v.roundToInt()}°" else "-"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActionGraphScreen(
    snapshot: FusionTraceSnapshot,
    liveUpdates: Boolean = false,
    onRefreshLive: (() -> FusionTraceSnapshot)? = null,
    onShare: (suspend (FusionTraceSnapshot) -> Boolean)? = null,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler { onClose() }

    val strings = LocalAppStrings.current
    val coroutineScope = rememberCoroutineScope()
    val currentOnRefreshLive by rememberUpdatedState(onRefreshLive)
    var activeSnapshot by remember(snapshot) { mutableStateOf(snapshot) }
    var shareError by remember { mutableStateOf(false) }
    var isSharing by remember { mutableStateOf(false) }

    // Live mode polls <= 2 Hz (every 600 ms) without restarting on parent recompositions
    LaunchedEffect(liveUpdates) {
        if (liveUpdates) {
            while (true) {
                val refresher = currentOnRefreshLive ?: break
                activeSnapshot = refresher()
                delay(600L)
            }
        }
    }

    val fullStart = activeSnapshot.startMs
    val fullEnd = max(activeSnapshot.endMs, fullStart + 1_000L)
    val fullSpan = (fullEnd - fullStart).coerceAtLeast(1_000L)

    var isFollowingLive by remember(liveUpdates) { mutableStateOf(liveUpdates) }
    var viewStartMs by remember(snapshot.startMs, liveUpdates) {
        mutableLongStateOf(
            if (liveUpdates && fullSpan > 60_000L) fullEnd - 60_000L else fullStart,
        )
    }
    var viewEndMs by remember(snapshot.startMs, liveUpdates) {
        mutableLongStateOf(fullEnd)
    }

    // Advance trailing 60s window only when following live; preserve manual zoom/pan otherwise
    if (liveUpdates && isFollowingLive) {
        val desiredStart = if (fullSpan > 60_000L) fullEnd - 60_000L else fullStart
        if (viewStartMs != desiredStart || viewEndMs != fullEnd) {
            viewStartMs = desiredStart
            viewEndMs = fullEnd
        }
    }

    // Keep view clamped when new samples arrive
    val clampedStart = viewStartMs.coerceIn(fullStart, (fullEnd - 1_000L).coerceAtLeast(fullStart))
    val clampedEnd = viewEndMs.coerceIn(clampedStart + 1_000L, fullEnd)

    var visibleLanes by remember { mutableStateOf(ActionGraphLaneId.entries.toSet()) }
    var cursorTimeMs by remember { mutableStateOf<Long?>(null) }

    val model = remember(activeSnapshot, clampedStart, clampedEnd) {
        ActionGraphLayout.build(
            snapshot = activeSnapshot,
            windowStartMs = clampedStart,
            windowEndMs = clampedEnd,
            maxPolylinePoints = 1_200,
        )
    }
    val displayedLanes = remember(model.lanes, visibleLanes) {
        model.lanes.filter { it.id in visibleLanes }
    }

    val surfaceBg = AppTheme.BackgroundDark
    val cardBg = AppTheme.SlateDark
    val borderCol = AppTheme.PillBorder
    val textPrimary = AppTheme.TextPrimary
    val textSecondary = AppTheme.TextSecondary

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("action_graph_screen")
            .background(surfaceBg)
            .safeDrawingPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = strings.actionGraphTitle,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (liveUpdates) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(AppTheme.AccentEmerald.copy(alpha = 0.2f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = strings.actionGraphLiveWindowBadge,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AppTheme.AccentEmerald,
                                )
                            }
                        }
                    }
                    Text(
                        text = "${activeSnapshot.mode.label} • ${ActionGraphLayout.formatTimeSec(activeSnapshot.durationMs)} • ${activeSnapshot.countedRakats}" +
                            if (activeSnapshot.expectedRakats > 0) "/${activeSnapshot.expectedRakats}R" else "R",
                        fontSize = 12.sp,
                        color = textSecondary,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onShare != null && activeSnapshot.sampleCount > 0) {
                        ActionGraphPillButton(
                            label = strings.actionGraphShareButton,
                            testTag = "action_graph_share_button",
                            accent = AppTheme.SanctuaryTeal,
                            onClick = {
                                if (!isSharing) {
                                    isSharing = true
                                    shareError = false
                                    val snapToShare = activeSnapshot
                                    coroutineScope.launch {
                                        val ok = try {
                                            onShare(snapToShare)
                                        } catch (_: Throwable) {
                                            false
                                        } finally {
                                            isSharing = false
                                        }
                                        shareError = !ok
                                    }
                                }
                            },
                        )
                    }
                    ActionGraphPillButton(
                        label = strings.debugClose,
                        testTag = "action_graph_close_button",
                        accent = textPrimary,
                        onClick = onClose,
                    )
                }
            }

            if (shareError) {
                Text(
                    text = strings.actionGraphShareFailed,
                    fontSize = 12.sp,
                    color = AppTheme.AccentRose,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (activeSnapshot.sampleCount == 0) {
                ActionGraphEmptyCard(
                    title = strings.actionGraphEmptyTitle,
                    hint = strings.actionGraphEmptyHint,
                    cardBg = cardBg,
                    borderCol = borderCol,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                )
                return@Column
            }

            // Summary diagnostic header
            ActionGraphSummaryCard(
                summary = model.summary,
                truncatedText = strings.actionGraphTruncatedNotice,
                cardBg = cardBg,
                borderCol = borderCol,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
            )

            // Controls: Fit all + lane toggles
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ActionGraphPillButton(
                    label = strings.actionGraphFitAll,
                    testTag = "action_graph_fit_all_button",
                    accent = AppTheme.SanctuaryGold,
                    onClick = {
                        isFollowingLive = liveUpdates
                        viewStartMs = fullStart
                        viewEndMs = fullEnd
                        cursorTimeMs = null
                    },
                )
                for (lane in model.lanes) {
                    val selected = lane.id in visibleLanes
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("action_graph_lane_chip_${lane.id.name.lowercase()}")
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (selected) AppTheme.SanctuaryTeal.copy(alpha = 0.22f)
                                else cardBg,
                            )
                            .border(
                                1.dp,
                                if (selected) AppTheme.SanctuaryTeal else borderCol,
                                RoundedCornerShape(12.dp),
                            )
                            .clickable {
                                visibleLanes = if (selected && visibleLanes.size > 1) {
                                    visibleLanes - lane.id
                                } else {
                                    visibleLanes + lane.id
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = lane.title,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) textPrimary else textSecondary,
                        )
                    }
                }
            }

            // Multi-lane interactive Canvas (FORCED LTR so RTL locales never mirror the time axis)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                ActionGraphCanvasCard(
                    lanes = displayedLanes,
                    windowStartMs = clampedStart,
                    windowEndMs = clampedEnd,
                    sessionStartMs = fullStart,
                    cursorTimeMs = cursorTimeMs,
                    isDark = AppTheme.isDark,
                    cardBg = cardBg,
                    borderCol = borderCol,
                    hintText = strings.actionGraphTapToInspect,
                    onZoomPan = { zoomFactor, panFraction ->
                        val curSpan = (clampedEnd - clampedStart).coerceAtLeast(1_000L)
                        val newSpan = (curSpan / zoomFactor.coerceIn(0.5f, 2.5f))
                            .toLong()
                            .coerceIn(2_000L, fullSpan)
                        val center = (clampedStart + clampedEnd) / 2L - (panFraction * curSpan).toLong()
                        var nextStart = center - newSpan / 2L
                        var nextEnd = nextStart + newSpan
                        if (nextStart < fullStart) {
                            nextStart = fullStart
                            nextEnd = (fullStart + newSpan).coerceAtMost(fullEnd)
                        }
                        if (nextEnd > fullEnd) {
                            nextEnd = fullEnd
                            nextStart = (fullEnd - newSpan).coerceAtLeast(fullStart)
                        }
                        isFollowingLive = false
                        viewStartMs = nextStart
                        viewEndMs = nextEnd
                    },
                    onTapTime = { tappedMs ->
                        cursorTimeMs = tappedMs
                    },
                )
            }

            // Tap cursor inspector card
            val inspectedMs = cursorTimeMs
            if (inspectedMs != null) {
                ActionGraphCursorInspector(
                    snapshot = activeSnapshot,
                    cursorMs = inspectedMs,
                    windowSpanMs = (clampedEnd - clampedStart).coerceAtLeast(1_000L),
                    cardBg = cardBg,
                    borderCol = borderCol,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ActionGraphPillButton(
    label: String,
    testTag: String,
    accent: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .testTag(testTag)
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
        )
    }
}

@Composable
private fun ActionGraphEmptyCard(
    title: String,
    hint: String,
    cardBg: Color,
    borderCol: Color,
    textPrimary: Color,
    textSecondary: Color,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("action_graph_empty_state")
            .clip(RoundedCornerShape(16.dp))
            .background(cardBg)
            .border(1.dp, borderCol, RoundedCornerShape(16.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = textPrimary,
        )
        Text(
            text = hint,
            fontSize = 13.sp,
            color = textSecondary,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionGraphSummaryCard(
    summary: ActionGraphSummary,
    truncatedText: String,
    cardBg: Color,
    borderCol: Color,
    textPrimary: Color,
    textSecondary: Color,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("action_graph_summary_card")
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .border(1.dp, borderCol, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SummaryBadge(
                text = "Counted ${summary.countedRakats}" + if (summary.expectedRakats > 0) "/${summary.expectedRakats}" else "",
                accent = AppTheme.AccentEmerald,
            )
            if (summary.uncertainCount > 0) {
                SummaryBadge("Uncertain ${summary.uncertainCount}", AppTheme.AccentAmber)
            }
            if (summary.rejectedCount > 0) {
                SummaryBadge("Rejected ${summary.rejectedCount}", AppTheme.AccentRose)
            }
            if (summary.calibrationSummary.isNotEmpty()) {
                SummaryBadge(summary.calibrationSummary, AppTheme.SanctuaryTeal)
            }
        }

        if (summary.gateTimeEntries.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (entry in summary.gateTimeEntries) {
                    val col = Color(ActionGraphLayout.activityColor(entry.state))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(col),
                        )
                        Text(
                            text = "${entry.state.name} ${entry.percent.roundToInt()}%",
                            fontSize = 11.sp,
                            color = textSecondary,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }

        if (summary.topRejections.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (rej in summary.topRejections) {
                    SummaryBadge(
                        text = "${rej.reason.shortLabel} (${rej.count}×)",
                        accent = AppTheme.AccentRose,
                    )
                }
            }
        }

        for (callout in summary.diagnosticCallouts) {
            Text(
                text = "• $callout",
                fontSize = 12.sp,
                color = AppTheme.AccentAmber,
                fontWeight = FontWeight.Medium,
            )
        }
        if (summary.truncated) {
            Text(
                text = truncatedText,
                fontSize = 11.sp,
                color = textSecondary,
            )
        }
    }
}

@Composable
private fun SummaryBadge(text: String, accent: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(accent.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ActionGraphCanvasCard(
    lanes: List<ActionGraphLane>,
    windowStartMs: Long,
    windowEndMs: Long,
    sessionStartMs: Long,
    cursorTimeMs: Long?,
    isDark: Boolean,
    cardBg: Color,
    borderCol: Color,
    hintText: String,
    onZoomPan: (zoom: Float, panFraction: Float) -> Unit,
    onTapTime: (Long) -> Unit,
) {
    val spanMs = (windowEndMs - windowStartMs).coerceAtLeast(1_000L)
    val relStart = (windowStartMs - sessionStartMs).coerceAtLeast(0L)
    val relMid = ((windowStartMs + windowEndMs) / 2L - sessionStartMs).coerceAtLeast(0L)
    val relEnd = (windowEndMs - sessionStartMs).coerceAtLeast(0L)

    val gridColor = AppTheme.GraphGrid
    val frameColor = AppTheme.GraphFrame
    val laneBg = AppTheme.GraphSurface
    val cursorColor = AppTheme.GraphCursor
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f) }
    val reusablePath = remember { Path() }
    val frameStroke = remember { Stroke(width = 1f) }
    val strokeCache = remember { HashMap<Long, Stroke>() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("action_graph_canvas_card")
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .border(1.dp, borderCol, RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = hintText,
            fontSize = 11.sp,
            color = AppTheme.TextSecondary,
        )

        for (lane in lanes) {
            val laneHeightDp = when (lane.id) {
                ActionGraphLaneId.PHASE, ActionGraphLaneId.ACTIVITY_GATE -> 34.dp
                ActionGraphLaneId.POSTURE_PROBS -> 84.dp
                ActionGraphLaneId.MODE_SIGNAL -> 108.dp
                ActionGraphLaneId.MOTION -> 72.dp
                ActionGraphLaneId.DECISIONS -> 60.dp
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = lane.title,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextPrimary,
                    )
                    if (lane.polylines.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            for (pl in lane.polylines) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(Color(pl.argb)),
                                    )
                                    Text(
                                        text = pl.name,
                                        fontSize = 10.sp,
                                        color = AppTheme.TextSecondary,
                                    )
                                }
                            }
                        }
                    } else if (lane.yUnit.isNotEmpty()) {
                        Text(
                            text = "${lane.yMin.roundToInt()}..${lane.yMax.roundToInt()}${lane.yUnit}",
                            fontSize = 10.sp,
                            color = AppTheme.TextSecondary,
                        )
                    }
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(laneHeightDp)
                        .testTag("action_graph_lane_canvas_${lane.id.name.lowercase()}")
                        .clip(RoundedCornerShape(8.dp))
                        .background(laneBg)
                        .pointerInput(windowStartMs, windowEndMs) {
                            detectTapGestures { offset ->
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val frac = (offset.x / w).coerceIn(0f, 1f)
                                onTapTime(windowStartMs + (frac * spanMs).toLong())
                            }
                        }
                        .pointerInput(windowStartMs, windowEndMs) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                var gestureLockedHorizontal = false
                                do {
                                    val event = awaitPointerEvent()
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount == 0) break
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    if (pressedCount > 1) {
                                        gestureLockedHorizontal = true
                                    } else if (!gestureLockedHorizontal && abs(pan.x) > 4f && abs(pan.x) > abs(pan.y) * 1.2f) {
                                        gestureLockedHorizontal = true
                                    }
                                    if (gestureLockedHorizontal && (abs(zoom - 1f) > 0.01f || abs(pan.x) > 1.5f)) {
                                        onZoomPan(zoom, pan.x / w)
                                        event.changes.forEach { if (it.pressed) it.consume() }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        },
                ) {
                    drawLane(
                        lane = lane,
                        windowStartMs = windowStartMs,
                        spanMs = spanMs,
                        cursorTimeMs = cursorTimeMs,
                        gridColor = gridColor,
                        frameColor = frameColor,
                        cursorColor = cursorColor,
                        dashEffect = dashEffect,
                        reusablePath = reusablePath,
                        frameStroke = frameStroke,
                        strokeCache = strokeCache,
                    )
                }
            }
        }

        // Synchronized LTR time axis ticks
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = ActionGraphLayout.formatTimeSec(relStart),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = AppTheme.TextSecondary,
            )
            Text(
                text = ActionGraphLayout.formatTimeSec(relMid),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = AppTheme.TextSecondary,
            )
            Text(
                text = ActionGraphLayout.formatTimeSec(relEnd),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = AppTheme.TextSecondary,
            )
        }
    }
}

private fun DrawScope.drawLane(
    lane: ActionGraphLane,
    windowStartMs: Long,
    spanMs: Long,
    cursorTimeMs: Long?,
    gridColor: Color,
    frameColor: Color,
    cursorColor: Color,
    dashEffect: PathEffect,
    reusablePath: Path,
    frameStroke: Stroke,
    strokeCache: MutableMap<Long, Stroke>,
) {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return

    fun xOf(tMs: Long): Float {
        val frac = ((tMs - windowStartMs).toDouble() / spanMs.toDouble()).toFloat().coerceIn(0f, 1f)
        return frac * w
    }

    fun yOf(value: Float, useSecondary: Boolean): Float {
        val lo = if (useSecondary && lane.hasSecondaryAxis) lane.secondaryYMin else lane.yMin
        val hi = if (useSecondary && lane.hasSecondaryAxis) lane.secondaryYMax else lane.yMax
        val span = (hi - lo).let { if (abs(it) < 1e-4f) 1f else it }
        val norm = ((value - lo) / span).coerceIn(0f, 1f)
        return h - norm * h
    }

    // Subtle vertical quarter gridlines
    for (q in 1..3) {
        val gx = w * (q / 4f)
        drawLine(gridColor, Offset(gx, 0f), Offset(gx, h), strokeWidth = 1f)
    }

    // Horizontal shaded anchor bands
    for (hb in lane.hBands) {
        val yTop = yOf(hb.yMax, hb.useSecondaryAxis)
        val yBot = yOf(hb.yMin, hb.useSecondaryAxis)
        drawRect(
            color = Color(hb.argb),
            topLeft = Offset(0f, min(yTop, yBot)),
            size = Size(w, abs(yBot - yTop).coerceAtLeast(1f)),
        )
    }

    // Time-span bands (clipped to visible window)
    val windowEndMs = windowStartMs + spanMs
    for (b in lane.bands) {
        if (b.endMs <= windowStartMs || b.startMs >= windowEndMs) continue
        val x1 = xOf(b.startMs)
        val x2 = max(xOf(b.endMs), x1 + 2f)
        val alpha = if (lane.id == ActionGraphLaneId.PHASE || lane.id == ActionGraphLaneId.ACTIVITY_GATE) 0.80f else 0.32f
        drawRect(
            color = Color(b.argb).copy(alpha = alpha),
            topLeft = Offset(x1, 0f),
            size = Size(x2 - x1, h),
        )
    }

    // Horizontal threshold reference lines
    for (hl in lane.hLines) {
        val y = yOf(hl.yValue, hl.useSecondaryAxis)
        drawLine(
            color = Color(hl.argb).copy(alpha = 0.72f),
            start = Offset(0f, y),
            end = Offset(w, y),
            strokeWidth = 1.5f,
            pathEffect = if (hl.dashed) dashEffect else null,
        )
    }

    // Polylines
    for (pl in lane.polylines) {
        if (pl.tMs.isEmpty()) continue
        reusablePath.reset()
        var started = false
        for (i in pl.tMs.indices) {
            val v = pl.values[i]
            if (!v.isFinite()) {
                started = false
                continue
            }
            val px = xOf(pl.tMs[i])
            val py = yOf(v, pl.useSecondaryAxis)
            if (!started) {
                reusablePath.moveTo(px, py)
                started = true
            } else {
                reusablePath.lineTo(px, py)
            }
        }
        val strokeW = pl.strokeWidthPx.dp.toPx() * 0.8f
        val strokeKey = (strokeW.toRawBits().toLong() shl 1) or if (pl.dashed) 1L else 0L
        val stroke = strokeCache.getOrPut(strokeKey) {
            Stroke(
                width = strokeW,
                pathEffect = if (pl.dashed) dashEffect else null,
            )
        }
        drawPath(
            path = reusablePath,
            color = Color(pl.argb),
            style = stroke,
        )
    }

    // Markers (clipped to visible window)
    val r = 5.dp.toPx()
    for (m in lane.markers) {
        if (m.tMs < windowStartMs || m.tMs > windowEndMs) continue
        val mx = xOf(m.tMs)
        val my = h - m.yNorm.coerceIn(0.10f, 0.90f) * h
        val col = Color(m.argb)
        when (m.style) {
            MarkerStyle.CIRCLE -> drawCircle(col, radius = r, center = Offset(mx, my))
            MarkerStyle.STAR -> {
                drawCircle(col, radius = r * 1.1f, center = Offset(mx, my))
                drawCircle(Color.White, radius = r * 0.45f, center = Offset(mx, my))
            }
            MarkerStyle.SQUARE -> drawRect(col, Offset(mx - r, my - r), Size(r * 2f, r * 2f))
            MarkerStyle.DIAMOND -> {
                reusablePath.reset()
                reusablePath.moveTo(mx, my - r * 1.15f)
                reusablePath.lineTo(mx + r * 1.15f, my)
                reusablePath.lineTo(mx, my + r * 1.15f)
                reusablePath.lineTo(mx - r * 1.15f, my)
                reusablePath.close()
                drawPath(reusablePath, col)
            }
            MarkerStyle.TRIANGLE -> {
                reusablePath.reset()
                reusablePath.moveTo(mx, my - r * 1.15f)
                reusablePath.lineTo(mx + r, my + r)
                reusablePath.lineTo(mx - r, my + r)
                reusablePath.close()
                drawPath(reusablePath, col)
            }
            MarkerStyle.CROSS -> {
                val s = r * 0.95f
                drawLine(col, Offset(mx - s, my - s), Offset(mx + s, my + s), strokeWidth = 2.4.dp.toPx())
                drawLine(col, Offset(mx + s, my - s), Offset(mx - s, my + s), strokeWidth = 2.4.dp.toPx())
            }
        }
    }

    // Vertical tap cursor
    if (cursorTimeMs != null) {
        val cx = xOf(cursorTimeMs)
        drawLine(
            color = cursorColor.copy(alpha = 0.85f),
            start = Offset(cx, 0f),
            end = Offset(cx, h),
            strokeWidth = 1.5.dp.toPx(),
            pathEffect = dashEffect,
        )
    }

    // Subtle border
    drawRect(color = frameColor.copy(alpha = 0.5f), style = frameStroke)
}

@Composable
private fun ActionGraphCursorInspector(
    snapshot: FusionTraceSnapshot,
    cursorMs: Long,
    windowSpanMs: Long,
    cardBg: Color,
    borderCol: Color,
    textPrimary: Color,
    textSecondary: Color,
) {
    val sampleIdx = snapshot.nearestSampleIndex(cursorMs)
    val toleranceMs = (windowSpanMs / 35L).coerceIn(500L, 4_000L)
    val nearbyEvents = remember(snapshot.events, cursorMs, toleranceMs) {
        snapshot.events.filter { abs(it.tMs - cursorMs) <= toleranceMs }.take(5)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("action_graph_cursor_inspector")
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .border(1.dp, AppTheme.SanctuaryTeal.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (sampleIdx >= 0) {
            Text(
                text = formatActionGraphCursorSummary(snapshot, sampleIdx),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = textPrimary,
            )
        }
        for (ev in nearbyEvents) {
            val rel = ActionGraphLayout.formatTimeSec((ev.tMs - snapshot.startMs).coerceAtLeast(0L))
            Text(
                text = "[$rel] ${formatInspectorEvent(ev)}",
                fontSize = 11.sp,
                color = if (ev is TraceEvent.TransitionRejected) AppTheme.AccentRose else textSecondary,
            )
        }
    }
}

private fun formatInspectorEvent(ev: TraceEvent): String = when (ev) {
    is TraceEvent.PhaseChange -> "Phase ${ev.from.name} → ${ev.to.name}"
    is TraceEvent.GateHoldStart -> "Gate hold ${ev.state.name} (${FusionTraceSnapshot.describeActivityReasons(ev.reasonBits)})"
    is TraceEvent.GateHoldEnd -> "Gate released ${ev.state.name} (${ev.durationMs} ms)"
    is TraceEvent.TransitionRejected ->
        "Rejected ${ev.from.name}→${ev.wanted.name}: ${ev.reason.shortLabel} (${ActionGraphLayout.formatRejectDetail(ev.reason, ev.detailValue, ev.detailBits)})"
    is TraceEvent.RakatCounted -> "Counted Rakat #${ev.rakatNumber} (score=${ActionGraphLayout.format2(ev.score)})"
    is TraceEvent.RakatUncertain -> "Uncertain rakat (score=${ActionGraphLayout.format2(ev.score)}, ${FusionTraceSnapshot.describeUncertainReasons(ev.reasonBits)})"
    is TraceEvent.SajdaSahw -> "Sajda Sahw #${ev.sahwCount}"
    is TraceEvent.GapFrozen -> "Sensor gap frozen (${ev.gapDurationMs} ms)"
    is TraceEvent.OcclusionChange -> "Occlusion ${ev.from.name} → ${ev.to.name}"
    is TraceEvent.ManualAdjust -> "Manual adjust ${if (ev.delta >= 0) "+${ev.delta}" else "${ev.delta}"} → ${ev.newCompleted}"
    is TraceEvent.CalibrationApplied -> "Calibration: ${ev.summary}"
    is TraceEvent.MoveSegment ->
        "Move ${ev.transition}: Δh=${ActionGraphLayout.format2(ev.deltaHM)}m, g=${ActionGraphLayout.format2(ev.gravAngleDeg)}°, ${ev.durMs}ms${if (ev.slip) " [SLIP]" else ""}${if (ev.rejectReason.isNotEmpty()) " (${ev.rejectReason})" else ""}"
}
