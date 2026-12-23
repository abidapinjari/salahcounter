package com.namazcounter.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.domain.CameraGuardState
import com.namazcounter.domain.PocketDetectionResult
import com.namazcounter.domain.Posture
import com.namazcounter.domain.SensorAvailabilityState
import com.namazcounter.domain.SensorDebugLogEntry
import com.namazcounter.domain.SensorEngineStatus
import com.namazcounter.domain.SensorHealthReport
import com.namazcounter.domain.SensorSnapshot
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.ActivityState
import com.namazcounter.domain.fusion.DetectionEngineVersion
import com.namazcounter.domain.fusion.FusionStatus
import com.namazcounter.domain.fusion.PostureObservedMask
import com.namazcounter.platform.PhoneDebugRecorder
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Prominent inline warning banner shown whenever any hardware sensor required or helpful
 * for the selected mode is missing or stopped reporting data.
 */
@Composable
fun SensorHealthBanner(
    warning: String?,
    isBlocked: Boolean,
    onInspectSensors: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = warning != null,
        modifier = modifier,
        enter = fadeIn(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
            expandVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)),
        exit = fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
            shrinkVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)),
    ) {
        val accent = if (isBlocked) AppTheme.AccentRose else AppTheme.AccentAmber
        val bg = if (isBlocked) {
            if (AppTheme.isDark) Color(0xFF2D1216).copy(alpha = 0.90f) else Color(0xFFFFF1F2)
        } else {
            if (AppTheme.isDark) Color(0xFF261C0E).copy(alpha = 0.90f) else Color(0xFFFFFBEB)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sensor_health_banner")
                .clip(RoundedCornerShape(14.dp))
                .background(bg)
                .border(1.2.dp, accent.copy(alpha = 0.72f), RoundedCornerShape(14.dp))
                .clickable(onClick = onInspectSensors)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (isBlocked) "⛔" else "⚠️",
                fontSize = 14.sp
            )
            Text(
                text = warning.orEmpty(),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = AppTheme.TextPrimary,
                lineHeight = 15.sp,
                modifier = Modifier.weight(1f)
            )
            val strings = LocalAppStrings.current
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.18f))
                    .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = strings.sensorInspect,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = accent
                )
            }
        }
    }
}

/**
 * Real-time multi-sensor diagnostic overlay & rolling event log.
 * Visualizes live gravity, linear acceleration, gyroscope, rotation vector, proximity, ambient light,
 * barometer, multi-signal pocket confidence, per-sensor hardware health, and posture transition logs.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SensorDebugOverlay(
    mode: TrackingMode,
    snapshot: SensorSnapshot?,
    health: SensorHealthReport,
    status: SensorEngineStatus?,
    guardState: CameraGuardState?,
    pocketDetection: PocketDetectionResult,
    posture: Posture,
    logs: List<SensorDebugLogEntry>,
    onClearLogs: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    engineVersion: DetectionEngineVersion = DetectionEngineVersion.V3,
    onEngineVersionChange: ((DetectionEngineVersion) -> Unit)? = null,
    motionFirstEnabled: Boolean = true,
    onMotionFirstEnabledChange: ((Boolean) -> Unit)? = null,
    fusionStatus: FusionStatus? = null,
    isRecordingCsv: Boolean = false,
    hasRecordedCsv: Boolean = false,
    onToggleRecordCsv: (() -> Unit)? = null,
    onMarkGroundTruth: ((String) -> Unit)? = null,
    onShareRecordedCsv: (() -> Unit)? = null,
    onOpenLiveGraph: (() -> Unit)? = null,
    sensorEventsPerSec: Int = 0,
    cameraFps: Int = 0,
) {
    BackHandler { onClose() }

    val activeHealth = snapshot?.health ?: health
    val modeWarning = activeHealth.warningForMode(mode)
    val isBlocked = activeHealth.isModeBlocked(mode)
    val pocketPct by animateFloatAsState(
        targetValue = pocketDetection.confidence.coerceIn(0f, 1f),
        animationSpec = tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("sensor_debug_overlay")
            .background(Color(0xFF040B12).copy(alpha = 0.94f))
            .safeDrawingPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val strings = LocalAppStrings.current
            // Header bar (title + Close on top, secondary actions wrapped below to prevent crowding in verbose locales)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (snapshot != null) AppTheme.AccentEmerald else AppTheme.AccentAmber)
                            )
                            Text(
                                text = strings.debugTitle,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = AppTheme.ElectricBlueTop,
                                letterSpacing = 1.sp,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "${mode.label} • ${strings.getPostureName(posture)}",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("sensor_debug_close_button")
                            .clip(RoundedCornerShape(12.dp))
                            .background(AppTheme.ElectricBlueTop.copy(alpha = 0.22f))
                            .border(1.2.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(12.dp))
                            .clickable(onClick = onClose)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = strings.debugClose,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (onOpenLiveGraph != null) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("debug_live_graph_button")
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppTheme.AccentEmerald.copy(alpha = 0.20f))
                                .border(1.dp, AppTheme.AccentEmerald.copy(alpha = 0.72f), RoundedCornerShape(12.dp))
                                .clickable(onClick = onOpenLiveGraph)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = strings.actionGraphLiveButton,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.AccentEmerald
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("sensor_debug_clear_button")
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                            .clickable(onClick = onClearLogs)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = strings.debugClearLog,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFCBD5E1)
                        )
                    }
                }
            }

            // Scrollable telemetry & hardware diagnostics
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Mode-level hardware health warning if any sensor is missing or silent
                if (modeWarning != null) {
                    val accent = if (isBlocked) AppTheme.AccentRose else AppTheme.AccentAmber
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(accent.copy(alpha = 0.14f))
                            .border(1.2.dp, accent.copy(alpha = 0.72f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(text = if (isBlocked) "⛔" else "⚠️", fontSize = 14.sp)
                        Text(
                            text = modeWarning,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            lineHeight = 16.sp
                        )
                    }
                }

                // 0. Detection Engine Switch (debug builds only) & Live V3 Telemetry
                val showEngineToggle = PhoneDebugRecorder.isDebugBuild && onEngineVersionChange != null
                if (showEngineToggle || fusionStatus != null) {
                    DebugSectionCard(title = strings.debugSectionV3Engine) {
                        if (PhoneDebugRecorder.isDebugBuild && onEngineVersionChange != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val isV3Selected = engineVersion == DetectionEngineVersion.V3
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("debug_engine_v3")
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (isV3Selected) AppTheme.AccentEmerald.copy(alpha = 0.20f)
                                            else Color.White.copy(alpha = 0.05f)
                                        )
                                        .border(
                                            1.2.dp,
                                            if (isV3Selected) AppTheme.AccentEmerald else Color.White.copy(alpha = 0.14f),
                                            RoundedCornerShape(10.dp),
                                        )
                                        .clickable { onEngineVersionChange(DetectionEngineVersion.V3) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = strings.debugEngineToggleV3,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (isV3Selected) AppTheme.AccentEmerald else Color(0xFF94A3B8),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("debug_engine_legacy")
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (!isV3Selected) AppTheme.ElectricBlueTop.copy(alpha = 0.20f)
                                            else Color.White.copy(alpha = 0.05f)
                                        )
                                        .border(
                                            1.2.dp,
                                            if (!isV3Selected) AppTheme.ElectricBlueTop else Color.White.copy(alpha = 0.14f),
                                            RoundedCornerShape(10.dp),
                                        )
                                        .clickable { onEngineVersionChange(DetectionEngineVersion.LEGACY) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = strings.debugEngineToggleLegacy,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (!isV3Selected) AppTheme.ElectricBlueTop else Color(0xFF94A3B8),
                                    )
                                }
                            }
                        }
                        if (PhoneDebugRecorder.isDebugBuild && mode.isPocket && onMotionFirstEnabledChange != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = strings.motionFirstModeLabel,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF94A3B8),
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("debug_pocket_motion_first")
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (motionFirstEnabled) AppTheme.AccentEmerald.copy(alpha = 0.20f)
                                            else Color.White.copy(alpha = 0.05f)
                                        )
                                        .border(
                                            1.2.dp,
                                            if (motionFirstEnabled) AppTheme.AccentEmerald else Color.White.copy(alpha = 0.14f),
                                            RoundedCornerShape(10.dp),
                                        )
                                        .clickable { onMotionFirstEnabledChange(true) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = strings.motionFirstModeOn,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (motionFirstEnabled) AppTheme.AccentEmerald else Color(0xFF94A3B8),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("debug_pocket_legacy_angles")
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (!motionFirstEnabled) AppTheme.AccentAmber.copy(alpha = 0.20f)
                                            else Color.White.copy(alpha = 0.05f)
                                        )
                                        .border(
                                            1.2.dp,
                                            if (!motionFirstEnabled) AppTheme.AccentAmber else Color.White.copy(alpha = 0.14f),
                                            RoundedCornerShape(10.dp),
                                        )
                                        .clickable { onMotionFirstEnabledChange(false) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = strings.motionFirstModeOff,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (!motionFirstEnabled) AppTheme.AccentAmber else Color(0xFF94A3B8),
                                    )
                                }
                            }
                        }

                        if (fusionStatus != null) {
                            Spacer(Modifier.height(4.dp))
                            val observedSummary = buildString {
                                if ((fusionStatus.observedMask and PostureObservedMask.QIYAM) != 0) append("Q ")
                                if ((fusionStatus.observedMask and PostureObservedMask.RUKU) != 0) append("R ")
                                if ((fusionStatus.observedMask and PostureObservedMask.SAJDA) != 0) append("S ")
                                if ((fusionStatus.observedMask and PostureObservedMask.JALSA) != 0) append("J ")
                            }.trim().ifEmpty { "-" }
                            val actHolding = fusionStatus.activityState == ActivityState.WALKING ||
                                fusionStatus.activityState == ActivityState.HANDLING ||
                                fusionStatus.activityState == ActivityState.NOT_IN_PLACE
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                DebugMetricChip(
                                    title = strings.debugV3State,
                                    value = fusionStatus.currentState.name,
                                    valueColor = AppTheme.ElectricBlueTop,
                                )
                                DebugMetricChip(
                                    title = strings.debugV3Activity,
                                    value = fusionStatus.activityState.name,
                                    valueColor = if (actHolding) AppTheme.AccentAmber else AppTheme.AccentEmerald,
                                )
                                DebugMetricChip(
                                    title = strings.debugV3Angles,
                                    value = "F ${fusionStatus.flexionDeg.roundToInt()}° L ${fusionStatus.lateralDeg.roundToInt()}° T ${fusionStatus.twistDeg.roundToInt()}°",
                                    valueColor = AppTheme.SanctuaryGold,
                                )
                                DebugMetricChip(
                                    title = strings.debugV3Height,
                                    value = "h ${fmt2(fusionStatus.heightRelQiyamM)}m Δ ${fmt2(fusionStatus.lastTransitionDeltaM)}m",
                                    valueColor = Color(0xFFBAE6FD),
                                )
                                DebugMetricChip(
                                    title = strings.debugV3Observed,
                                    value = observedSummary,
                                    valueColor = Color.White,
                                )
                                if (mode.usesCamera) {
                                    DebugMetricChip(
                                        title = "FPS",
                                        value = "$cameraFps fps",
                                        valueColor = if (cameraFps >= 12) AppTheme.AccentEmerald else AppTheme.AccentAmber,
                                    )
                                    DebugMetricChip(
                                        title = "View",
                                        value = fusionStatus.occlusionState.name,
                                        valueColor = if (fusionStatus.occlusionState.name == "FULL") AppTheme.AccentEmerald else AppTheme.AccentAmber,
                                    )
                                } else {
                                    DebugMetricChip(
                                        title = "Rate",
                                        value = "$sensorEventsPerSec ev/s",
                                        valueColor = if (sensorEventsPerSec >= 30) AppTheme.AccentEmerald else AppTheme.AccentAmber,
                                    )
                                }
                            }

                            Spacer(Modifier.height(4.dp))
                            TelemetryMeterRow(
                                label = "pQiyam",
                                reading = "${(fusionStatus.pQiyam * 100f).roundToInt()}%",
                                fraction = fusionStatus.pQiyam,
                                accent = AppTheme.ElectricBlueTop,
                            )
                            TelemetryMeterRow(
                                label = "pRuku",
                                reading = "${(fusionStatus.pRuku * 100f).roundToInt()}%",
                                fraction = fusionStatus.pRuku,
                                accent = AppTheme.SanctuaryGold,
                            )
                            TelemetryMeterRow(
                                label = "pSajda",
                                reading = "${(fusionStatus.pSajda * 100f).roundToInt()}%",
                                fraction = fusionStatus.pSajda,
                                accent = AppTheme.AccentEmerald,
                            )
                            TelemetryMeterRow(
                                label = "pJalsa",
                                reading = "${(fusionStatus.pJalsa * 100f).roundToInt()}%",
                                fraction = fusionStatus.pJalsa,
                                accent = Color(0xFFA78BFA),
                            )
                            TelemetryMeterRow(
                                label = "pTransition",
                                reading = "${(fusionStatus.pTransition * 100f).roundToInt()}%",
                                fraction = fusionStatus.pTransition,
                                accent = AppTheme.AccentAmber,
                            )
                            TelemetryMeterRow(
                                label = "pUnknown",
                                reading = "${(fusionStatus.pUnknown * 100f).roundToInt()}%",
                                fraction = fusionStatus.pUnknown,
                                accent = Color(0xFF94A3B8),
                            )

                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = strings.debugEvidenceSection,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = AppTheme.ElectricBlueTop,
                                letterSpacing = 0.8.sp,
                            )
                            Text(
                                text = "${strings.debugActiveSensorsLabel}: ${fusionStatus.activeSensorCount} (${fusionStatus.activeGroupCount}/3) • " +
                                    "Acc=${fmtQ(fusionStatus.qAccel)} Lin=${fmtQ(fusionStatus.qLinAccel)} Gyr=${fmtQ(fusionStatus.qGyro)} " +
                                    "Grv=${fmtQ(fusionStatus.qGravity)} Rot=${fmtQ(fusionStatus.qRotVec)} Bar=${fmtQ(fusionStatus.qBaro)} " +
                                    "Prx=${fmtQ(fusionStatus.qProx)} Lux=${fmtQ(fusionStatus.qLight)}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = Color(0xFFCBD5E1),
                            )
                            if (fusionStatus.lastMoveKind.isNotEmpty() && fusionStatus.lastMoveKind != "NONE") {
                                Text(
                                    text = "${strings.debugLastDecisionLabel}: ${fusionStatus.lastMoveKind} • " +
                                        "V=${fmtQ(fusionStatus.lastVertScore)} R=${fmtQ(fusionStatus.lastRotScore)} E=${fmtQ(fusionStatus.lastEnvScore)} • " +
                                        "ΔBaro=${((fusionStatus.lastBaroDeltaM * 100f).roundToInt() / 100f)}m • " +
                                        "Stand[H=${if (fusionStatus.lastStandMatchHeight) "Y" else "N"},T=${if (fusionStatus.lastStandMatchTilt) "Y" else "N"}]",
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = AppTheme.AccentEmerald,
                                )
                            }
                        }
                    }
                }

                // Debug-only raw sensor CSV recorder & ground-truth label buttons
                if (PhoneDebugRecorder.isDebugBuild && onToggleRecordCsv != null) {
                    DebugSectionCard(title = strings.debugRecorderSection) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("debug_record_toggle_button")
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isRecordingCsv) AppTheme.AccentRose.copy(alpha = 0.24f)
                                        else AppTheme.AccentEmerald.copy(alpha = 0.20f)
                                    )
                                    .border(
                                        1.2.dp,
                                        if (isRecordingCsv) AppTheme.AccentRose else AppTheme.AccentEmerald,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable(onClick = onToggleRecordCsv)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (isRecordingCsv) strings.debugRecordStop else strings.debugRecordStart,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (isRecordingCsv) AppTheme.AccentRose else AppTheme.AccentEmerald,
                                )
                            }

                            if (onShareRecordedCsv != null) {
                                val canShare = !isRecordingCsv && hasRecordedCsv
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                        .testTag("debug_record_share_button")
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (canShare) AppTheme.ElectricBlueTop.copy(alpha = 0.20f)
                                            else Color.White.copy(alpha = 0.04f)
                                        )
                                        .border(
                                            1.dp,
                                            if (canShare) AppTheme.ElectricBlueTop else Color.White.copy(alpha = 0.12f),
                                            RoundedCornerShape(10.dp),
                                        )
                                        .then(if (canShare) Modifier.clickable(onClick = onShareRecordedCsv) else Modifier)
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = strings.debugRecordShare,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (canShare) AppTheme.ElectricBlueTop else Color(0xFF64748B),
                                    )
                                }
                            }
                        }

                        if (onMarkGroundTruth != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf("Q", "R", "S", "J").forEach { code ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("debug_gt_$code")
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                if (isRecordingCsv) AppTheme.SanctuaryGold.copy(alpha = 0.22f)
                                                else Color.White.copy(alpha = 0.04f)
                                            )
                                            .border(
                                                1.dp,
                                                if (isRecordingCsv) AppTheme.SanctuaryGold else Color.White.copy(alpha = 0.12f),
                                                RoundedCornerShape(10.dp),
                                            )
                                            .then(if (isRecordingCsv) Modifier.clickable { onMarkGroundTruth(code) } else Modifier)
                                            .padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = code,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (isRecordingCsv) AppTheme.SanctuaryGold else Color(0xFF64748B),
                                        )
                                    }
                                }
                            }
                            Text(
                                text = strings.debugRecordGtHint,
                                fontSize = 10.sp,
                                color = Color(0xFF94A3B8),
                            )
                        }
                    }
                }

                // 1. Multi-Signal Pocket Detection Confidence Card
                DebugSectionCard(title = strings.debugSectionPocket) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (pocketDetection.isInPocket) strings.debugInPocketConfirmed else strings.debugNotInPocket,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (pocketDetection.isInPocket) AppTheme.AccentEmerald else Color(0xFF94A3B8)
                        )
                        Text(
                            text = "${(pocketDetection.confidence * 100f).roundToInt()}%",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                            color = if (pocketDetection.isInPocket) AppTheme.AccentEmerald else AppTheme.ElectricBlueTop
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.White.copy(alpha = 0.10f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(pocketPct.coerceAtLeast(0.02f))
                                .height(7.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (pocketDetection.isInPocket) AppTheme.AccentEmerald else AppTheme.ElectricBlueTop
                                )
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    if (pocketDetection.matchedSignals.isEmpty()) {
                        Text(
                            text = strings.debugNoPocketSignals,
                            fontSize = 11.sp,
                            color = Color(0xFF94A3B8)
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            pocketDetection.matchedSignals.forEach { sig ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(AppTheme.ElectricBlueTop.copy(alpha = 0.16f))
                                        .border(1.dp, AppTheme.ElectricBlueTop.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = "✓ $sig",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFFBAE6FD)
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Live Raw & Fused Telemetry Bars
                DebugSectionCard(title = strings.debugSectionTelemetry) {
                    val snap = snapshot
                    if (snap == null) {
                        Text(
                            text = strings.debugWaitingStream,
                            fontSize = 12.sp,
                            color = Color(0xFF94A3B8)
                        )
                    } else {
                        val grav = snap.gravity
                        val lin = snap.linearAccel
                        val gyro = snap.gyroscope
                        val linMag = lin.magnitude()
                        val gyroMag = gyro.magnitude()

                        TelemetryMeterRow(
                            label = strings.debugLabelGravity,
                            reading = "x=${fmt1(grav.x)}  y=${fmt1(grav.y)}  z=${fmt1(grav.z)}",
                            fraction = (grav.magnitude() / 12f).coerceIn(0f, 1f),
                            accent = AppTheme.ElectricBlueTop
                        )
                        TelemetryMeterRow(
                            label = strings.debugLabelLinearAccel,
                            reading = "|a|=${fmt2(linMag)}  (x=${fmt1(lin.x)} y=${fmt1(lin.y)} z=${fmt1(lin.z)})",
                            fraction = (linMag / 4.5f).coerceIn(0f, 1f),
                            accent = if (linMag > 1.35f) AppTheme.AccentAmber else AppTheme.AccentEmerald
                        )
                        TelemetryMeterRow(
                            label = strings.debugLabelGyroscope,
                            reading = "|ω|=${fmt2(gyroMag)}  (x=${fmt1(gyro.x)} y=${fmt1(gyro.y)} z=${fmt1(gyro.z)})",
                            fraction = (gyroMag / 3.5f).coerceIn(0f, 1f),
                            accent = if (gyroMag > 0.65f) AppTheme.AccentAmber else Color(0xFF38BDF8)
                        )

                        Spacer(Modifier.height(4.dp))

                        // Compact key-value readout grid for orientation, proximity, light, barometer, fusion status
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val pitchDeg = snap.rotationPitchDeg
                            val rollDeg = snap.rotationRollDeg
                            DebugMetricChip(
                                title = strings.debugChipRotation,
                                value = if (pitchDeg != null && rollDeg != null) {
                                    "P ${pitchDeg.roundToInt()}° / R ${rollDeg.roundToInt()}°"
                                } else {
                                    "N/A"
                                }
                            )
                            DebugMetricChip(
                                title = strings.debugChipProximity,
                                value = when (snap.proximityNear) {
                                    true -> "NEAR"
                                    false -> "FAR"
                                    null -> "N/A"
                                },
                                valueColor = when (snap.proximityNear) {
                                    true -> AppTheme.AccentEmerald
                                    false -> Color(0xFFCBD5E1)
                                    null -> AppTheme.AccentRose
                                }
                            )
                            val lightLux = snap.lightLux
                            DebugMetricChip(
                                title = strings.debugChipLight,
                                value = lightLux?.let { "${it.roundToInt()} lux" } ?: "N/A",
                                valueColor = when {
                                    lightLux == null -> AppTheme.AccentRose
                                    lightLux < 15f -> AppTheme.ElectricBlueTop
                                    else -> AppTheme.SanctuaryGold
                                }
                            )
                            DebugMetricChip(
                                title = strings.debugChipBarometer,
                                value = snap.pressureHpa?.let { "${fmt1(it)} hPa" } ?: "N/A"
                            )
                            if (status != null && !mode.usesCamera) {
                                DebugMetricChip(
                                    title = strings.debugChipTiltDelta,
                                    value = "${status.tiltFromBaselineDeg.roundToInt()}°",
                                    valueColor = AppTheme.SanctuaryGold
                                )
                                DebugMetricChip(
                                    title = strings.debugChipCalib,
                                    value = if (status.isCalibrated) "LOCKED" else "${(status.calibrationProgress * 100).roundToInt()}%",
                                    valueColor = if (status.isCalibrated) AppTheme.AccentEmerald else AppTheme.AccentAmber
                                )
                                DebugMetricChip(
                                    title = strings.debugChipWalkFilter,
                                    value = if (status.isWalkingRejected) "BLOCKING" else "CLEAR",
                                    valueColor = if (status.isWalkingRejected) AppTheme.AccentAmber else AppTheme.AccentEmerald
                                )
                            } else if (guardState != null) {
                                DebugMetricChip(
                                    title = strings.debugChipCamGuard,
                                    value = guardState.reason.name,
                                    valueColor = if (guardState.isBlockingCounting) AppTheme.AccentAmber else AppTheme.AccentEmerald
                                )
                            }
                        }
                    }
                }

                // 3. Per-Sensor Hardware Availability & Health Grid
                DebugSectionCard(title = strings.debugSectionHealth.replace("%1", activeHealth.usableCount.toString())) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        activeHealth.items().forEach { item ->
                            val badgeColor = when (item.state) {
                                SensorAvailabilityState.WORKING -> AppTheme.AccentEmerald
                                SensorAvailabilityState.FALLBACK -> AppTheme.ElectricBlueTop
                                SensorAvailabilityState.NOT_REPORTING -> AppTheme.AccentAmber
                                SensorAvailabilityState.MISSING -> AppTheme.AccentRose
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.04f))
                                    .border(1.dp, badgeColor.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                    Text(
                                        text = item.detail,
                                        fontSize = 10.sp,
                                        color = Color(0xFF94A3B8)
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(badgeColor.copy(alpha = 0.18f))
                                        .border(1.dp, badgeColor.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = item.state.shortLabel.uppercase(),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = badgeColor
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. Live Rolling Event Log
                DebugSectionCard(title = strings.debugSectionEventLog.replace("%1", logs.size.toString())) {
                    if (logs.isEmpty()) {
                        Text(
                            text = strings.debugEmptyLogHint,
                            fontSize = 11.5.sp,
                            color = Color(0xFF94A3B8)
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 120.dp, max = 220.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            items(logs, key = { it.id }) { entry ->
                                val catColor = when (entry.category) {
                                    "RAKAT" -> AppTheme.AccentEmerald
                                    "POSTURE" -> AppTheme.ElectricBlueTop
                                    "POCKET" -> Color(0xFFA78BFA)
                                    "GUARD", "HEALTH" -> AppTheme.AccentAmber
                                    "CALIB" -> AppTheme.SanctuaryGold
                                    else -> Color(0xFF94A3B8)
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.04f))
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = formatTimeSeconds(entry.timestampMs),
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = Color(0xFF64748B)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(catColor.copy(alpha = 0.18f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = entry.category,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontFamily = FontFamily.Monospace,
                                            color = catColor
                                        )
                                    }
                                    Text(
                                        text = entry.message,
                                        fontSize = 11.sp,
                                        color = Color(0xFFE2E8F0),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DebugSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF0B1622))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color(0xFF94A3B8),
            letterSpacing = 0.9.sp
        )
        content()
    }
}

@Composable
private fun TelemetryMeterRow(
    label: String,
    reading: String,
    fraction: Float,
    accent: Color,
) {
    val animatedFrac by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = tween(120)
    )
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Text(
                text = reading,
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
                color = Color(0xFFCBD5E1)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color.White.copy(alpha = 0.10f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedFrac.coerceAtLeast(0.02f))
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(accent)
            )
        }
    }
}

@Composable
private fun DebugMetricChip(
    title: String,
    value: String,
    valueColor: Color = Color.White,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(
            text = title.uppercase(),
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF64748B)
        )
        Text(
            text = value,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace,
            color = valueColor
        )
    }
}

private fun fmt1(v: Float): String {
    val scaled = (v * 10f).roundToInt()
    val sign = if (scaled < 0) "-" else ""
    val absVal = abs(scaled)
    return "$sign${absVal / 10}.${absVal % 10}"
}

private fun fmt2(v: Float): String {
    val scaled = (v * 100f).roundToInt()
    val sign = if (scaled < 0) "-" else ""
    val absVal = abs(scaled)
    val frac = absVal % 100
    val fracStr = if (frac < 10) "0$frac" else "$frac"
    return "$sign${absVal / 100}.$fracStr"
}

private fun formatTimeSeconds(timestampMs: Long): String {
    val totalSec = ((timestampMs / 1000L) % 86400L).coerceAtLeast(0L)
    val mins = (totalSec / 60L) % 60L
    val secs = totalSec % 60L
    val mStr = if (mins < 10) "0$mins" else "$mins"
    val sStr = if (secs < 10) "0$secs" else "$secs"
    return "$mStr:$sStr"
}

private fun fmtQ(v: Float): String = fmt2(v.coerceIn(0f, 1f))

