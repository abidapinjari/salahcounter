package com.namazcounter.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.domain.CameraGuardReason
import com.namazcounter.domain.CameraGuardState
import com.namazcounter.domain.MultiPersonTrackState
import com.namazcounter.domain.Posture
import com.namazcounter.domain.SensorEngineStatus
import com.namazcounter.domain.SensorHealthReport
import com.namazcounter.domain.TrackingMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Compact 4-mode tracking selector shown on the Prayer Picker screen.
 * Allows switching seamlessly between Camera Vision, Shirt Pocket, Trouser Pocket, and Prayer Mat.
 */
@Composable
fun TrackingModeSelectorBar(
    selectedMode: TrackingMode,
    onSelect: (TrackingMode) -> Unit,
    sensorHealth: SensorHealthReport = SensorHealthReport(),
    onInspectSensors: (() -> Unit)? = null,
    isWatchSelected: Boolean = false,
    onSelectWatch: (() -> Unit)? = null,
    walkingGuardEnabled: Boolean = false,
    onWalkingGuardChange: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(AppTheme.NeoGlassBackground)
            .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(18.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TrackingMode.entries.forEach { mode ->
                val isSelected = !isWatchSelected && mode == selectedMode
                val isModeBlocked = sensorHealth.isModeBlocked(mode)
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        if (AppTheme.isDark) Color(0xFF0C4A6E).copy(alpha = 0.72f) else Color(0xFFE0F2FE)
                    } else {
                        AppTheme.PillBackground
                    },
                    animationSpec = tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
                )
                val borderColor by animateColorAsState(
                    targetValue = when {
                        isSelected && isModeBlocked -> AppTheme.AccentRose
                        isSelected -> AppTheme.ElectricBlueTop
                        isModeBlocked -> AppTheme.AccentAmber.copy(alpha = 0.45f)
                        else -> AppTheme.PillBorder
                    },
                    animationSpec = tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
                )
                val textColor by animateColorAsState(
                    targetValue = when {
                        isSelected && isModeBlocked -> AppTheme.AccentRose
                        isSelected -> AppTheme.ElectricBlueTop
                        else -> AppTheme.TextSecondary
                    },
                    animationSpec = tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
                )
                val icon = when (mode) {
                    TrackingMode.CAMERA -> "📷"
                    TrackingMode.POCKET_CHEST -> "👔"
                    TrackingMode.POCKET_TROUSER -> "👖"
                    TrackingMode.PRAYER_MAT -> "🕌"
                }
                val modeShortLabel = when (mode) {
                    TrackingMode.CAMERA -> strings.modeCameraShort
                    TrackingMode.POCKET_CHEST -> strings.modeChestShort
                    TrackingMode.POCKET_TROUSER -> strings.modeTrouserShort
                    TrackingMode.PRAYER_MAT -> strings.modeMatShort
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("tracking_mode_${mode.storageKey}")
                        .clip(RoundedCornerShape(12.dp))
                        .background(bgColor)
                        .border(if (isSelected) 1.4.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
                        .clickable { onSelect(mode) }
                        .padding(horizontal = 3.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$icon $modeShortLabel",
                        fontSize = 10.5.sp,
                        fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                        color = textColor,
                        maxLines = 1
                    )
                }
            }

            if (onSelectWatch != null) {
                val bgColor by animateColorAsState(
                    targetValue = if (isWatchSelected) {
                        if (AppTheme.isDark) Color(0xFF0C4A6E).copy(alpha = 0.72f) else Color(0xFFE0F2FE)
                    } else {
                        AppTheme.PillBackground
                    },
                    animationSpec = tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
                )
                val borderColor by animateColorAsState(
                    targetValue = if (isWatchSelected) AppTheme.ElectricBlueTop else AppTheme.PillBorder,
                    animationSpec = tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
                )
                val textColor by animateColorAsState(
                    targetValue = if (isWatchSelected) AppTheme.ElectricBlueTop else AppTheme.TextSecondary,
                    animationSpec = tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("tracking_mode_watch")
                        .clip(RoundedCornerShape(12.dp))
                        .background(bgColor)
                        .border(if (isWatchSelected) 1.4.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
                        .clickable(onClick = onSelectWatch)
                        .padding(horizontal = 3.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "⌚ ${strings.modeWatchShort}",
                        fontSize = 10.5.sp,
                        fontWeight = if (isWatchSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                        color = textColor,
                        maxLines = 1
                    )
                }
            }
        }

        val hintText = if (isWatchSelected) {
            strings.modeHintWatch
        } else {
            when (selectedMode) {
                TrackingMode.CAMERA -> strings.modeHintCamera
                TrackingMode.POCKET_CHEST -> strings.modeHintChest
                TrackingMode.POCKET_TROUSER -> strings.modeHintTrouser
                TrackingMode.PRAYER_MAT -> strings.modeHintMat
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = hintText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = AppTheme.TextSecondary,
                modifier = Modifier.weight(1f)
            )
            if (onInspectSensors != null) {
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("picker_sensor_diagnostics_button")
                        .clip(RoundedCornerShape(10.dp))
                        .background(AppTheme.PillBackground)
                        .border(1.dp, AppTheme.ElectricBlueTop.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .clickable(onClick = onInspectSensors)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "📡 ${sensorHealth.usableCount}/7",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.ElectricBlueTop
                    )
                }
            }
        }

        if (!isWatchSelected) {
            val modeWarning = sensorHealth.warningForMode(selectedMode)
            if (modeWarning != null && onInspectSensors != null) {
                SensorHealthBanner(
                    warning = modeWarning,
                    isBlocked = sensorHealth.isModeBlocked(selectedMode),
                    onInspectSensors = onInspectSensors
                )
            }
            if (selectedMode.isPocket && onWalkingGuardChange != null) {
                WalkingGuardOptInRow(
                    enabled = walkingGuardEnabled,
                    onToggle = onWalkingGuardChange,
                )
            }
            if (!selectedMode.usesCamera) {
                val notificationPermission = rememberNotificationPermissionState()
                if (notificationPermission.isRequiredOnPlatform && !notificationPermission.isGranted) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("picker_notification_rationale_banner")
                            .clip(RoundedCornerShape(12.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.dp, AppTheme.ElectricBlueTop.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "🔔",
                            fontSize = 13.sp
                        )
                        Text(
                            text = strings.notificationPermissionHint,
                            fontSize = 10.5.sp,
                            lineHeight = 14.sp,
                            color = AppTheme.TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("picker_allow_notifications_button")
                                .clip(RoundedCornerShape(10.dp))
                                .background(AppTheme.ElectricBlueTop.copy(alpha = 0.16f))
                                .border(1.dp, AppTheme.ElectricBlueTop.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                                .clickable {
                                    if (
                                        shouldOpenNotificationSettingsInsteadOfPrompt(
                                            hasRequestedOnce = notificationPermission.hasRequestedOnce,
                                            shouldShowRationale = notificationPermission.shouldShowRationale,
                                        )
                                    ) {
                                        notificationPermission.openAppSettings()
                                    } else {
                                        notificationPermission.launchPermissionRequest()
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = strings.notificationPermissionAllow,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.ElectricBlueTop
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Contextual false-positive shield banner shown in Camera Mode when the phone moves, lies flat,
 * gets covered, or when the worshipper walks close to check the screen.
 */
@Composable
fun CameraGuardBanner(
    guard: CameraGuardState,
    onSwitchToPocket: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = guard.isBlockingCounting,
        modifier = modifier,
        enter = fadeIn(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
            expandVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)),
        exit = fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
            shrinkVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)),
    ) {
        val icon = when (guard.reason) {
            CameraGuardReason.CHECKING_SCREEN -> "👀"
            CameraGuardReason.PHONE_MOVING -> "✋"
            CameraGuardReason.PHONE_FLAT -> "📐"
            CameraGuardReason.SENSOR_COVERED -> "🛡️"
            CameraGuardReason.CLEAR -> "✓"
        }
        val accentColor = when (guard.reason) {
            CameraGuardReason.SENSOR_COVERED -> AppTheme.ElectricBlueTop
            else -> AppTheme.AccentAmber
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("camera_guard_banner")
                .clip(RoundedCornerShape(16.dp))
                .background(if (AppTheme.isDark) Color(0xFF1E1B10).copy(alpha = 0.88f) else Color(0xFFFFFBEB).copy(alpha = 0.94f))
                .border(1.2.dp, accentColor.copy(alpha = 0.72f), RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(text = icon, fontSize = 15.sp)
                    Text(
                        text = guard.detailHint,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextPrimary
                    )
                }

                if (guard.suggestPocketMode) {
                    val strings = LocalAppStrings.current
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("switch_to_pocket_button")
                            .clip(RoundedCornerShape(12.dp))
                            .background(AppTheme.AccentEmerald.copy(alpha = 0.22f))
                            .border(1.dp, AppTheme.AccentEmerald, RoundedCornerShape(12.dp))
                            .clickable(onClick = onSwitchToPocket)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = strings.guardSwitchPocket,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = AppTheme.AccentEmerald
                        )
                    }
                }
            }

            if (guard.settleProgress in 0.01f..0.99f) {
                val animatedProgress by animateFloatAsState(
                    targetValue = guard.settleProgress,
                    animationSpec = tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(accentColor.copy(alpha = 0.22f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedProgress)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(accentColor)
                    )
                }
            }
        }
    }
}

internal enum class SensorReadinessStage {
    BLOCKED,
    CALIBRATING,
    WALKING_PAUSED,
    READY_PRE_LOCK,
    ENCLOSED_READY,
    MAT_READY,
}

internal data class SensorReadinessSummary(
    val stage: SensorReadinessStage,
    val calibrationProgress: Float,
    val signalStrengthPercent: Int,
    val activeSensorCount: Int,
    val isPhoneEnclosed: Boolean,
    val isMatFlatAndStill: Boolean,
    val cueText: String,
)

/**
 * Pure state-mapping helper turning live [SensorEngineStatus] into a localized calibration,
 * signal strength, and pre-lock enclosure readiness summary for both Portrait and Landscape.
 */
internal fun computeSensorReadinessSummary(
    mode: TrackingMode,
    status: SensorEngineStatus,
    strings: AppStrings,
): SensorReadinessSummary {
    val progress = if (status.isCalibrated) 1f else status.calibrationProgress.coerceIn(0f, 1f)
    val calibPct = (progress * 100f).roundToInt().coerceIn(0, 100)
    val signalPct = if (status.isModeBlocked) {
        0
    } else if (!status.isCalibrated) {
        calibPct
    } else {
        (status.signalQuality * 100f).roundToInt().coerceIn(0, 100)
    }
    val stage = when {
        status.isModeBlocked -> SensorReadinessStage.BLOCKED
        !status.isCalibrated -> SensorReadinessStage.CALIBRATING
        status.isWalkingRejected -> SensorReadinessStage.WALKING_PAUSED
        mode == TrackingMode.PRAYER_MAT -> SensorReadinessStage.MAT_READY
        status.isPhoneEnclosed -> SensorReadinessStage.ENCLOSED_READY
        else -> SensorReadinessStage.READY_PRE_LOCK
    }
    val cueText = when (stage) {
        SensorReadinessStage.BLOCKED -> status.healthWarning
            ?: status.statusHint.ifEmpty {
                if (mode == TrackingMode.PRAYER_MAT) strings.sensorMatDefaultHint else strings.sensorPocketDefaultHint
            }
        SensorReadinessStage.CALIBRATING -> if (mode == TrackingMode.PRAYER_MAT) {
            strings.sensorReadinessCalibratingMat
        } else {
            strings.sensorReadinessCalibratingPocket.replace("%d", calibPct.toString())
        }
        SensorReadinessStage.WALKING_PAUSED -> strings.sensorReadinessWalkingPaused
        SensorReadinessStage.READY_PRE_LOCK -> strings.sensorReadinessSlipIntoPocket
        SensorReadinessStage.ENCLOSED_READY -> strings.sensorReadinessInPocketArmed
        SensorReadinessStage.MAT_READY -> strings.sensorReadinessMatArmed
    }
    return SensorReadinessSummary(
        stage = stage,
        calibrationProgress = progress,
        signalStrengthPercent = signalPct,
        activeSensorCount = status.activeSensorCount,
        isPhoneEnclosed = status.isPhoneEnclosed,
        isMatFlatAndStill = status.isMatFlatAndStill,
        cueText = cueText,
    )
}

/**
 * Serene multi-sensor backdrop rendered in Pocket Mode and Prayer Mat Mode (no camera stream required).
 * Displays calibration progress ring, live signal strength, enclosure readiness cue, and quick controls.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SensorSessionBackdrop(
    mode: TrackingMode,
    status: SensorEngineStatus,
    posture: Posture,
    onRecalibrate: () -> Unit,
    onEnablePocketShield: () -> Unit,
    onOpenDebug: () -> Unit = {},
    modifier: Modifier = Modifier,
    compactSideBySide: Boolean = false,
    includeBackground: Boolean = true,
    showNotificationHint: Boolean = false,
) {
    val strings = LocalAppStrings.current
    val readiness = computeSensorReadinessSummary(mode = mode, status = status, strings = strings)
    val ringProgress by animateFloatAsState(
        targetValue = if (status.isCalibrated) 1f else readiness.calibrationProgress.coerceIn(0.08f, 1f),
        animationSpec = tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)
    )
    val readinessAccent by animateColorAsState(
        targetValue = when (readiness.stage) {
            SensorReadinessStage.BLOCKED -> AppTheme.AccentRose
            SensorReadinessStage.CALIBRATING -> AppTheme.ElectricBlueTop
            SensorReadinessStage.WALKING_PAUSED -> AppTheme.AccentAmber
            SensorReadinessStage.READY_PRE_LOCK -> AppTheme.SanctuaryGold
            SensorReadinessStage.ENCLOSED_READY,
            SensorReadinessStage.MAT_READY -> AppTheme.AccentEmerald
        },
        animationSpec = tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut),
    )

    @Composable
    fun BackdropInner() {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .then(if (compactSideBySide) Modifier else Modifier.safeDrawingPadding()),
            contentAlignment = Alignment.Center
        ) {
            val isCompactHeight = compactSideBySide || maxHeight < 520.dp
            val haloSize = if (isCompactHeight) 68.dp else 136.dp
            val modeTitle = when (mode) {
                TrackingMode.CAMERA -> strings.modeCameraShort
                TrackingMode.POCKET_CHEST -> strings.modeChestShort
                TrackingMode.POCKET_TROUSER -> strings.modeTrouserShort
                TrackingMode.PRAYER_MAT -> strings.modeMatShort
            }

            @Composable
            fun SensorHalo() {
                var lastHaloPosture by remember { mutableStateOf(posture) }
                val haloPulseScale = remember { Animatable(1f) }
                val haloPulseGlow = remember { Animatable(0f) }

                LaunchedEffect(posture, status.isCalibrated) {
                    if (status.isCalibrated && shouldTriggerPosturePulse(lastHaloPosture, posture)) {
                        val peakScale = if (isCorePosturePulse(posture)) 1.09f else 1.05f
                        launch {
                            haloPulseScale.snapTo(1f)
                            haloPulseScale.animateTo(
                                targetValue = peakScale,
                                animationSpec = tween(durationMillis = 150, easing = AppTheme.SubtleEaseInOut),
                            )
                            haloPulseScale.animateTo(
                                targetValue = 1f,
                                animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow),
                            )
                        }
                        launch {
                            haloPulseGlow.snapTo(0f)
                            haloPulseGlow.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(durationMillis = 150, easing = AppTheme.SubtleEaseInOut),
                            )
                            haloPulseGlow.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(durationMillis = 360, easing = AppTheme.SubtleEaseInOut),
                            )
                        }
                    }
                    lastHaloPosture = posture
                }

                val targetAccent = when {
                    status.isWalkingRejected -> AppTheme.AccentAmber
                    status.isCalibrated && posture != Posture.UNKNOWN ->
                        postureSemanticAccent(posture = posture, personVisible = true)
                    status.isCalibrated -> AppTheme.AccentEmerald
                    else -> AppTheme.ElectricBlueTop
                }
                val accent by animateColorAsState(
                    targetValue = targetAccent,
                    animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut),
                )
                val glow = haloPulseGlow.value

                Box(
                    modifier = Modifier
                        .size(haloSize)
                        .graphicsLayer {
                            val s = haloPulseScale.value
                            scaleX = s
                            scaleY = s
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokeW = (if (isCompactHeight) 4.dp else 6.dp).toPx()
                        val pad = strokeW
                        val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
                        drawArc(
                            color = accent.copy(alpha = 0.16f + 0.24f * glow),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(pad, pad),
                            size = arcSize,
                            style = Stroke(width = strokeW * (1f + 0.25f * glow), cap = StrokeCap.Round)
                        )
                        drawArc(
                            brush = Brush.sweepGradient(listOf(AppTheme.ElectricBlueTop, accent, AppTheme.SanctuaryGold)),
                            startAngle = -90f,
                            sweepAngle = 360f * ringProgress,
                            useCenter = false,
                            topLeft = Offset(pad, pad),
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (status.isCalibrated) {
                            PostureMiniAvatar(
                                posture = posture,
                                modifier = Modifier
                                    .size(if (isCompactHeight) 24.dp else 44.dp)
                                    .graphicsLayer {
                                        val s = 1f + 0.12f * glow
                                        scaleX = s
                                        scaleY = s
                                    },
                                color = accent
                            )
                            Text(
                                text = if (mode == TrackingMode.PRAYER_MAT) strings.sensorMatReady else "${status.tiltFromBaselineDeg.toInt()}°",
                                fontSize = if (isCompactHeight) 10.sp else 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = AppTheme.TextPrimary
                            )
                        } else {
                            Text(
                                text = "${(readiness.calibrationProgress * 100f).roundToInt()}%",
                                fontSize = if (isCompactHeight) 14.sp else 24.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = AppTheme.ElectricBlueTop
                            )
                            if (!isCompactHeight) {
                                Text(
                                    text = if (mode == TrackingMode.PRAYER_MAT) strings.sensorPlaceFlat else strings.sensorCalibrating,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AppTheme.TextSecondary,
                                    letterSpacing = 0.8.sp
                                )
                            }
                        }
                    }
                }
            }

            @Composable
            fun PreLockReadinessBadge(compact: Boolean) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sensor_readiness_indicator")
                        .clip(RoundedCornerShape(14.dp))
                        .background(readinessAccent.copy(alpha = if (AppTheme.isDark) 0.14f else 0.10f))
                        .border(1.dp, readinessAccent.copy(alpha = 0.48f), RoundedCornerShape(14.dp))
                        .padding(
                            horizontal = if (compact) 10.dp else 14.dp,
                            vertical = if (compact) 6.dp else 9.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(readinessAccent),
                    )
                    Text(
                        text = readiness.cueText,
                        fontSize = if (compact) 11.sp else 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextPrimary,
                        lineHeight = if (compact) 14.sp else 17.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sensor_readiness_cue"),
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (isCompactHeight) 6.dp else 12.dp),
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = if (compactSideBySide) 6.dp else if (isCompactHeight) 16.dp else 24.dp,
                        end = if (compactSideBySide) 6.dp else if (isCompactHeight) 16.dp else 24.dp,
                        top = if (compactSideBySide) 4.dp else if (isCompactHeight) 56.dp else 0.dp,
                        bottom = if (compactSideBySide) 4.dp else if (isCompactHeight) 168.dp else 110.dp,
                    )
            ) {
                if (isCompactHeight) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SensorHalo()
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = modeTitle,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = AppTheme.TextPrimary
                            )
                            PreLockReadinessBadge(compact = true)
                        }
                    }
                } else {
                    // Live concentric sensor calibration / posture halo
                    SensorHalo()

                    // Mode Title + Localized Pre-Lock Calibration & Enclosure Readiness Cue
                    Text(
                        text = modeTitle,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AppTheme.TextPrimary
                    )
                    PreLockReadinessBadge(compact = false)
                }

                // Live Multi-Sensor Telemetry Pills (wrap cleanly on compact landscape halves)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TelemetryPill(
                        label = strings.sensorActiveCount.replace("%d", readiness.activeSensorCount.toString()),
                        accent = if (status.isModeBlocked) AppTheme.AccentRose else AppTheme.ElectricBlueTop
                    )
                    TelemetryPill(
                        label = strings.sensorSignalStrength.replace("%d", readiness.signalStrengthPercent.toString()),
                        accent = when {
                            readiness.signalStrengthPercent >= 75 -> AppTheme.AccentEmerald
                            readiness.signalStrengthPercent >= 45 -> AppTheme.SanctuaryGold
                            else -> AppTheme.AccentAmber
                        },
                        modifier = Modifier.testTag("sensor_signal_strength_pill"),
                    )
                    if (mode.isPocket) {
                        val pocketPct = (status.pocketDetection.confidence * 100f).toInt()
                        TelemetryPill(
                            label = if (status.isPhoneEnclosed) {
                                strings.sensorInPocketPct.replace("%d", pocketPct.toString())
                            } else {
                                strings.sensorPocketPct.replace("%d", pocketPct.toString())
                            },
                            accent = if (status.isPhoneEnclosed) AppTheme.AccentEmerald else AppTheme.SanctuaryGold
                        )
                    } else {
                        TelemetryPill(
                            label = if (status.isMatFlatAndStill) strings.sensorFlatOk else strings.sensorTiltFlat,
                            accent = if (status.isMatFlatAndStill) AppTheme.AccentEmerald else AppTheme.AccentAmber
                        )
                    }
                }

                // Calm non-blocking notification hint when Android 13+ notifications were declined
                if (showNotificationHint) {
                    Text(
                        text = strings.sessionNotificationDeclinedHint,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = AppTheme.TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("session_notification_declined_hint")
                            .clip(RoundedCornerShape(12.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }

                // Prominent warning banner if any required or supporting sensor is missing or stalled
                if (status.healthWarning != null) {
                    SensorHealthBanner(
                        warning = status.healthWarning,
                        isBlocked = status.isModeBlocked,
                        onInspectSensors = onOpenDebug
                    )
                }

                // Action Row: Recalibrate + Live Debug + Pocket Shield (>= 48dp accessible touch targets)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("recalibrate_sensors_button")
                            .clip(RoundedCornerShape(14.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.2.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                            .clickable(onClick = onRecalibrate)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = strings.sensorRecalibrate,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppTheme.TextPrimary
                        )
                    }

                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("sensor_backdrop_debug_button")
                            .clip(RoundedCornerShape(14.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.2.dp, AppTheme.ElectricBlueTop.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                            .clickable(onClick = onOpenDebug)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = strings.sensorDebug,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppTheme.ElectricBlueTop
                        )
                    }

                    if (mode.isPocket) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("pocket_lock_button")
                                .clip(RoundedCornerShape(14.dp))
                                .background(AppTheme.ElectricBlueTop.copy(alpha = 0.16f))
                                .border(1.2.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(14.dp))
                                .clickable(onClick = onEnablePocketShield)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = strings.sensorShield,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.ElectricBlueTop
                            )
                        }
                    }
                }
            }
        }
    }

    if (includeBackground) {
        NeoTactileBackground(modifier = modifier) {
            BackdropInner()
        }
    } else {
        Box(modifier = modifier) {
            BackdropInner()
        }
    }
}

@Composable
private fun TelemetryPill(label: String, accent: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(AppTheme.PillBackground)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = accent
        )
    }
}

/**
 * Dim OLED touch-lock shield for Pocket Mode.
 * Prevents fabric inside a pocket from accidentally tapping Reset, Back, or +1/-1
 * while keeping foreground sensor streaming active with minimal battery draw.
 * Requires a deliberate 1.5-second press-and-hold to unlock.
 */
@Composable
fun PocketTouchLockShield(
    prayerName: String,
    completed: Int,
    target: Int,
    postureLabel: String,
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    var holding by remember { mutableStateOf(false) }
    var holdProgress by remember { mutableStateOf(0f) }

    LaunchedEffect(holding) {
        if (!holding) {
            holdProgress = 0f
            return@LaunchedEffect
        }
        val stepMs = 30L
        val totalMs = 1500L
        var elapsed = 0L
        while (holding && elapsed < totalMs) {
            delay(stepMs)
            elapsed += stepMs
            holdProgress = (elapsed.toFloat() / totalMs).coerceIn(0f, 1f)
        }
        if (holding && holdProgress >= 1f) {
            holding = false
            holdProgress = 0f
            onUnlock()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("pocket_touch_lock_shield")
            .background(Color.Black)
            // Consume all stray pocket touches so underlying controls can never be tapped
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    waitForUpOrCancellation()
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(32.dp)
        ) {
            Text(
                text = strings.pocketShieldActive,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF38BDF8).copy(alpha = 0.75f),
                letterSpacing = 1.4.sp
            )

            Text(
                text = prayerName,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.55f)
            )

            Text(
                text = "$completed / $target",
                fontSize = 54.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White.copy(alpha = 0.78f),
                letterSpacing = (-1.5).sp
            )

            Text(
                text = postureLabel,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF10B981).copy(alpha = 0.75f)
            )

            Spacer(Modifier.height(24.dp))

            // Deliberate 1.5s press-and-hold unlock target
            Box(
                modifier = Modifier
                    .size(144.dp)
                    .testTag("pocket_unlock_hold_button")
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.05f))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            holding = true
                            waitForUpOrCancellation()
                            holding = false
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeW = 4.dp.toPx()
                    val pad = strokeW
                    val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
                    drawArc(
                        color = Color.White.copy(alpha = 0.16f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(pad, pad),
                        size = arcSize,
                        style = Stroke(width = strokeW)
                    )
                    if (holdProgress > 0f) {
                        drawArc(
                            color = Color(0xFF38BDF8),
                            startAngle = -90f,
                            sweepAngle = 360f * holdProgress,
                            useCenter = false,
                            topLeft = Offset(pad, pad),
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (holding) strings.pocketUnlocking else strings.pocketHoldToUnlock,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White.copy(alpha = 0.80f)
                    )
                    Text(
                        text = strings.pocketToUnlock,
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.45f)
                    )
                }
            }
        }
    }
}

/**
 * Pixel offset for a rendered person-selection badge inside [CameraPersonSelectorOverlay].
 */
internal data class BadgeOffsetPx(val x: Int, val y: Int)

/**
 * Maps a normalized camera-frame coordinate `(sx, sy)` (`0..1`) into normalized viewport
 * coordinates accounting for `FILL_CENTER` / `AVLayerVideoGravityResizeAspectFill` center-cropping.
 * Falls back to identity when [sourceAspectRatio] is unknown or matches [viewportAspectRatio].
 */
internal fun mapSensorToViewport(
    sx: Float,
    sy: Float,
    sourceAspectRatio: Float?,
    viewportAspectRatio: Float,
): Pair<Float, Float> {
    if (
        sourceAspectRatio == null ||
        !sourceAspectRatio.isFinite() ||
        sourceAspectRatio <= 0f ||
        !viewportAspectRatio.isFinite() ||
        viewportAspectRatio <= 0f ||
        abs(sourceAspectRatio - viewportAspectRatio) < 0.005f
    ) {
        return sx to sy
    }
    return if (sourceAspectRatio > viewportAspectRatio) {
        // Wider camera buffer on a taller viewport (e.g. 3:4 on 9:20) -> horizontal center crop
        val scaleX = sourceAspectRatio / viewportAspectRatio
        val vx = (sx - 0.5f) * scaleX + 0.5f
        vx to sy
    } else {
        // Taller camera buffer on a wider viewport (e.g. 4:3 on 20:9) -> vertical center crop
        val scaleY = viewportAspectRatio / sourceAspectRatio
        val vy = (sy - 0.5f) * scaleY + 0.5f
        sx to vy
    }
}

/**
 * Inverse of [mapSensorToViewport]: converts a normalized viewport tap `(vx, vy)` (`0..1`)
 * back into normalized camera-frame coordinates (`0..1`) for [com.namazcounter.domain.WorshipperTracker.selectPersonAt].
 */
internal fun mapViewportToSensor(
    vx: Float,
    vy: Float,
    sourceAspectRatio: Float?,
    viewportAspectRatio: Float,
): Pair<Float, Float> {
    if (
        sourceAspectRatio == null ||
        !sourceAspectRatio.isFinite() ||
        sourceAspectRatio <= 0f ||
        !viewportAspectRatio.isFinite() ||
        viewportAspectRatio <= 0f ||
        abs(sourceAspectRatio - viewportAspectRatio) < 0.005f
    ) {
        return vx.coerceIn(0f, 1f) to vy.coerceIn(0f, 1f)
    }
    return if (sourceAspectRatio > viewportAspectRatio) {
        val scaleX = sourceAspectRatio / viewportAspectRatio
        val sx = ((vx - 0.5f) / scaleX + 0.5f).coerceIn(0f, 1f)
        sx to vy.coerceIn(0f, 1f)
    } else {
        val scaleY = viewportAspectRatio / sourceAspectRatio
        val sy = ((vy - 0.5f) / scaleY + 0.5f).coerceIn(0f, 1f)
        vx.coerceIn(0f, 1f) to sy
    }
}

/**
 * Computes clamped, non-overlapping top-left pixel positions for person-selection badges.
 * Ensures every badge stays inside `[minXPx..maxXPx]` and `[minYPx..maxYPx]` (respecting
 * `WindowInsets.safeDrawing`, Top Dock, Bottom HUD, and compact-landscape HUD rail) and
 * vertically offsets adjacent badges that would otherwise overlap horizontally & vertically.
 */
internal fun computePersonBadgeOffsetsPx(
    viewportAnchors: List<Pair<Float, Float>>,
    viewportWidthPx: Float,
    viewportHeightPx: Float,
    badgeWidthPx: Float,
    badgeHeightPx: Float,
    minXPx: Float,
    maxXPx: Float,
    minYPx: Float,
    maxYPx: Float,
    verticalGapPx: Float,
): List<BadgeOffsetPx> {
    val safeMaxX = maxXPx.coerceAtLeast(minXPx)
    val safeMaxY = maxYPx.coerceAtLeast(minYPx)
    val stepY = badgeHeightPx + verticalGapPx
    val horizontalThreshold = badgeWidthPx + verticalGapPx
    val placed = ArrayList<BadgeOffsetPx>(viewportAnchors.size)

    fun collides(candX: Float, candY: Float): Boolean {
        for (prev in placed) {
            if (abs(candX - prev.x) < horizontalThreshold && abs(candY - prev.y) < stepY) {
                return true
            }
        }
        return false
    }

    for ((vx, vy) in viewportAnchors) {
        val clampedX = (vx * viewportWidthPx - badgeWidthPx * 0.5f).coerceIn(minXPx, safeMaxX)
        val baseY = (vy * viewportHeightPx - badgeHeightPx * 0.25f).coerceIn(minYPx, safeMaxY)
        var chosenY = baseY

        if (collides(clampedX, chosenY)) {
            var resolved = false
            // First try nudging downward in badge-height steps inside the safe vertical span
            for (step in 1..6) {
                val downY = baseY + step * stepY
                if (downY <= safeMaxY && !collides(clampedX, downY)) {
                    chosenY = downY
                    resolved = true
                    break
                }
            }
            // If lower space is tight, try nudging upward in badge-height steps
            if (!resolved) {
                for (step in 1..6) {
                    val upY = baseY - step * stepY
                    if (upY >= minYPx && !collides(clampedX, upY)) {
                        chosenY = upY
                        resolved = true
                        break
                    }
                }
            }
            // Final fallback: maximize separation within [minYPx, safeMaxY]
            if (!resolved) {
                val downClamped = (baseY + stepY).coerceIn(minYPx, safeMaxY)
                val upClamped = (baseY - stepY).coerceIn(minYPx, safeMaxY)
                chosenY = if (!collides(clampedX, downClamped)) {
                    downClamped
                } else if (!collides(clampedX, upClamped)) {
                    upClamped
                } else if (abs(downClamped - baseY) >= abs(upClamped - baseY)) {
                    downClamped
                } else {
                    upClamped
                }
            }
        }

        placed += BadgeOffsetPx(x = clampedX.roundToInt(), y = chosenY.roundToInt())
    }
    return placed
}

/**
 * Interactive multi-person worshipper selection & sticky-lock overlay for Camera Mode.
 * - When 2+ people appear with no lock yet (`needsSelection == true`), outlines each person
 *   and allows tapping directly on the person or their accessible `>= 48dp` numbered badge
 *   to lock tracking strictly onto the praying worshipper.
 * - When a worshipper is locked, draws a calm emerald frame around only that person (ignoring
 *   bystanders) and shows a hold-count notice if the locked person temporarily steps out of view.
 */
@Composable
fun CameraPersonSelectorOverlay(
    trackState: MultiPersonTrackState,
    onSelectPersonId: (Int) -> Unit,
    onSelectAtNormalized: (Float, Float) -> Unit,
    isCompactLandscape: Boolean = false,
    trailingHudReserve: Dp = 0.dp,
    sourceAspectRatio: Float? = null,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val latestOnSelectAt by rememberUpdatedState(onSelectAtNormalized)
    val latestSourceAspectRatio by rememberUpdatedState(sourceAspectRatio)
    val showSelectionUi = trackState.needsSelection && trackState.people.size >= 2
    val showLockedBracket = !showSelectionUi && trackState.lockedTrackId != null && trackState.people.isNotEmpty()
    val showLostNotice = trackState.isTargetTemporarilyLost

    if (!showSelectionUi && !showLockedBracket && !showLostNotice) return

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (showSelectionUi) {
                    Modifier.pointerInput(Unit) {
                        detectTapGestures { offset ->
                            if (size.width > 0 && size.height > 0) {
                                val vx = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                val vy = (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                                val viewportAspect = size.width.toFloat() / size.height.toFloat()
                                val (sx, sy) = mapViewportToSensor(
                                    vx = vx,
                                    vy = vy,
                                    sourceAspectRatio = latestSourceAspectRatio,
                                    viewportAspectRatio = viewportAspect,
                                )
                                latestOnSelectAt(sx, sy)
                            }
                        }
                    }
                } else {
                    Modifier
                }
            )
    ) {
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val safeDrawing = WindowInsets.safeDrawing
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val viewportAspectRatio = widthPx / heightPx

        // Draw crisp corner-bracket frames around detected people mapped to aspect-fill viewfinder space
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 2.5.dp.toPx()
            val cornerRadiusPx = 14.dp.toPx()
            val canvasAspect = if (size.height > 0f) size.width / size.height else viewportAspectRatio

            trackState.people.forEach { person ->
                val isLocked = person.isLockedTarget
                if (!showSelectionUi && !isLocked && trackState.people.size < 2) return@forEach

                val (vMinX, vMinY) = mapSensorToViewport(
                    sx = person.bounds.minX,
                    sy = person.bounds.minY,
                    sourceAspectRatio = sourceAspectRatio,
                    viewportAspectRatio = canvasAspect,
                )
                val (vMaxX, vMaxY) = mapSensorToViewport(
                    sx = person.bounds.maxX,
                    sy = person.bounds.maxY,
                    sourceAspectRatio = sourceAspectRatio,
                    viewportAspectRatio = canvasAspect,
                )

                val left = vMinX * size.width
                val top = vMinY * size.height
                val boxW = ((vMaxX - vMinX) * size.width).coerceAtLeast(48.dp.toPx())
                val boxH = ((vMaxY - vMinY) * size.height).coerceAtLeast(64.dp.toPx())

                val borderColor = when {
                    isLocked -> Color(0xFF10B981)
                    showSelectionUi -> Color(0xFF38BDF8)
                    else -> Color.White.copy(alpha = 0.24f)
                }
                val fillAlpha = when {
                    isLocked -> 0.08f
                    showSelectionUi -> 0.14f
                    else -> 0.0f
                }

                if (fillAlpha > 0f) {
                    drawRoundRect(
                        color = borderColor.copy(alpha = fillAlpha),
                        topLeft = Offset(left, top),
                        size = Size(boxW, boxH),
                        cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                    )
                }
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(left, top),
                    size = Size(boxW, boxH),
                    cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                    style = Stroke(width = if (isLocked || showSelectionUi) strokePx else 1.2.dp.toPx()),
                )
            }
        }

        // Tappable >= 48dp badges over each detected person when selecting who is praying
        if (showSelectionUi) {
            val badgeWidthPx = with(density) { 108.dp.toPx() }
            val badgeHeightPx = with(density) { 48.dp.toPx() }
            val edgePadPx = with(density) { 8.dp.toPx() }
            val verticalGapPx = with(density) { 6.dp.toPx() }
            val safeTopPx = safeDrawing.getTop(density).toFloat()
            val safeBottomPx = safeDrawing.getBottom(density).toFloat()
            val safeLeftPx = safeDrawing.getLeft(density, layoutDirection).toFloat()
            val safeRightPx = safeDrawing.getRight(density, layoutDirection).toFloat()
            val trailingReservePx = if (isCompactLandscape) with(density) { trailingHudReserve.toPx() } else 0f

            // absoluteOffset uses physical L->R coordinates: in LTR the trailing HUD rail is on the
            // right; in RTL it mirrors to the left.
            val minXPx = if (layoutDirection == LayoutDirection.Rtl) {
                safeLeftPx + trailingReservePx + edgePadPx
            } else {
                safeLeftPx + edgePadPx
            }
            val maxXPx = if (layoutDirection == LayoutDirection.Rtl) {
                (widthPx - safeRightPx - badgeWidthPx - edgePadPx).coerceAtLeast(minXPx)
            } else {
                (widthPx - safeRightPx - trailingReservePx - badgeWidthPx - edgePadPx).coerceAtLeast(minXPx)
            }
            val minYPx = safeTopPx + with(density) { (if (isCompactLandscape) 108.dp else 128.dp).toPx() }
            val bottomReservePx = with(density) { (if (isCompactLandscape) 12.dp else 250.dp).toPx() }
            val maxYPx = (heightPx - safeBottomPx - bottomReservePx - badgeHeightPx).coerceAtLeast(minYPx)

            val viewportAnchors = trackState.people.map { person ->
                mapSensorToViewport(
                    sx = person.bounds.centerX,
                    sy = person.bounds.minY,
                    sourceAspectRatio = sourceAspectRatio,
                    viewportAspectRatio = viewportAspectRatio,
                )
            }
            val badgeOffsets = computePersonBadgeOffsetsPx(
                viewportAnchors = viewportAnchors,
                viewportWidthPx = widthPx,
                viewportHeightPx = heightPx,
                badgeWidthPx = badgeWidthPx,
                badgeHeightPx = badgeHeightPx,
                minXPx = minXPx,
                maxXPx = maxXPx,
                minYPx = minYPx,
                maxYPx = maxYPx,
                verticalGapPx = verticalGapPx,
            )

            trackState.people.forEachIndexed { idx, person ->
                val offsetPx = badgeOffsets[idx]
                Box(
                    modifier = Modifier
                        .absoluteOffset { IntOffset(offsetPx.x, offsetPx.y) }
                        .defaultMinSize(minWidth = 104.dp, minHeight = 48.dp)
                        .widthIn(max = 128.dp)
                        .testTag("camera_person_badge_${idx + 1}")
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF0284C7).copy(alpha = 0.90f))
                        .border(1.4.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
                        .clickable { onSelectPersonId(person.trackId) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "✓ ${strings.cameraPersonLabel.replace("%d", "${idx + 1}")}",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Top prompt banner centered over the unobstructed viewfinder region (respects compact
        // landscape trailing HUD rail in both LTR and RTL via logical start/end padding).
        if (showSelectionUi || showLostNotice) {
            val accent = if (showSelectionUi) AppTheme.ElectricBlueTop else AppTheme.AccentAmber
            val bannerText = if (showSelectionUi) strings.cameraSelectPersonPrompt else strings.cameraTargetLostHint
            val bannerTag = if (showSelectionUi) "camera_select_person_prompt" else "camera_target_lost_banner"
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(
                        top = if (isCompactLandscape) 64.dp else 68.dp,
                        start = 16.dp,
                        end = if (isCompactLandscape) trailingHudReserve + 12.dp else 16.dp,
                    ),
                contentAlignment = Alignment.TopCenter,
            ) {
                Box(
                    modifier = Modifier
                        .widthIn(max = 420.dp)
                        .testTag(bannerTag)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF0B1320).copy(alpha = 0.88f))
                        .border(1.3.dp, accent.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    Text(
                        text = if (showSelectionUi) "👆 $bannerText" else "⏳ $bannerText",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}


