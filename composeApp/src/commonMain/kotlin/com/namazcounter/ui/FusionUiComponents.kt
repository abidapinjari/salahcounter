package com.namazcounter.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.ActivityState
import com.namazcounter.domain.fusion.CalibrationProfile
import com.namazcounter.domain.fusion.CalibrationStep
import com.namazcounter.domain.fusion.CalibrationWizardProgress
import com.namazcounter.domain.fusion.DetectionEngineVersion
import com.namazcounter.domain.fusion.FusionStatus
import com.namazcounter.domain.fusion.UncertainRakatReason
import com.namazcounter.platform.AppPreferences
import com.namazcounter.platform.rememberActivityRecognitionPermissionState
import kotlin.math.roundToInt

/**
 * Persistence helpers for Detection V3 settings (`DetectionEngineVersion`, per-mode
 * [CalibrationProfile], per-mode [com.namazcounter.domain.fusion.TempoModel], and opt-in
 * Pocket Walking Guard).
 */
object FusionPreferences {
    private const val PREF_ENGINE_VERSION = "detection_engine_version"
    private const val PREF_WALKING_GUARD = "pocket_walking_guard_enabled"
    private const val PREF_CALIB_PREFIX = "fusion_calib_v1_"
    private const val PREF_TEMPO_PREFIX = "fusion_tempo_v1_"
    private const val PREF_BODY_MODEL_PREFIX = "fusion_body_model_v1_"
    private const val PREF_MOTION_FIRST = "detection_motion_first_enabled"

    /** Defaults to [DetectionEngineVersion.V3] for both new installs and existing users. */
    fun loadEngineVersion(): DetectionEngineVersion =
        DetectionEngineVersion.fromStorageKey(
            AppPreferences.getString(PREF_ENGINE_VERSION, DetectionEngineVersion.V3.storageKey)
        )

    fun saveEngineVersion(version: DetectionEngineVersion) {
        AppPreferences.setString(PREF_ENGINE_VERSION, version.storageKey)
    }

    fun loadWalkingGuardEnabled(): Boolean =
        AppPreferences.getBoolean(PREF_WALKING_GUARD, false)

    fun saveWalkingGuardEnabled(enabled: Boolean) {
        AppPreferences.setBoolean(PREF_WALKING_GUARD, enabled)
    }

    fun loadCalibrationProfile(mode: TrackingMode): CalibrationProfile {
        val raw = AppPreferences.getString(PREF_CALIB_PREFIX + mode.storageKey, "")
        return CalibrationProfile.decodeFromString(raw)?.takeIf { it.mode == mode }
            ?: CalibrationProfile.defaultFor(mode)
    }

    fun saveCalibrationProfile(profile: CalibrationProfile) {
        AppPreferences.setString(PREF_CALIB_PREFIX + profile.mode.storageKey, profile.encodeToString())
    }

    fun loadTempoModelEncoded(mode: TrackingMode): String =
        AppPreferences.getString(PREF_TEMPO_PREFIX + mode.storageKey, "")

    fun saveTempoModelEncoded(mode: TrackingMode, encoded: String) {
        AppPreferences.setString(PREF_TEMPO_PREFIX + mode.storageKey, encoded)
    }

    /** Defaults to `true` (motion-first HOLD/MOVE detection); false is debug-only legacy fixed-angle comparison. */
    fun loadMotionFirstEnabled(): Boolean =
        AppPreferences.getBoolean(PREF_MOTION_FIRST, true)

    fun saveMotionFirstEnabled(enabled: Boolean) {
        AppPreferences.setBoolean(PREF_MOTION_FIRST, enabled)
    }

    fun loadBodyModelEncoded(mode: TrackingMode): String =
        AppPreferences.getString(PREF_BODY_MODEL_PREFIX + mode.storageKey, "")

    fun saveBodyModelEncoded(mode: TrackingMode, encoded: String) {
        AppPreferences.setString(PREF_BODY_MODEL_PREFIX + mode.storageKey, encoded)
    }
}

/**
 * Small confidence indicator dot shown next to the HUD posture label in Detection V3:
 * green = HIGH, amber = MEDIUM, grey = UNCERTAIN.
 */
@Composable
fun FusionConfidenceDot(
    confidence: CounterConfidence,
    modifier: Modifier = Modifier,
) {
    val dotColor = when (confidence) {
        CounterConfidence.HIGH -> AppTheme.AccentEmerald
        CounterConfidence.MEDIUM -> AppTheme.AccentAmber
        CounterConfidence.UNCERTAIN -> Color(0xFF94A3B8)
    }
    Box(
        modifier = modifier
            .size(8.dp)
            .testTag("fusion_confidence_dot_${confidence.name.lowercase()}")
            .clip(CircleShape)
            .background(dotColor)
    )
}

/**
 * Returns the localized activity-gate hold message when [status] is actively holding the prayer
 * state machine (`WALKING`, `HANDLING`, `NOT_IN_PLACE`), or `null` when clear.
 */
fun localizedActivityHoldReason(status: FusionStatus?, strings: AppStrings): String? {
    val act = status?.activityState ?: return null
    return when (act) {
        ActivityState.WALKING -> strings.fusionHoldWalking
        ActivityState.HANDLING -> strings.fusionHoldPhoneMoved
        ActivityState.NOT_IN_PLACE -> strings.fusionHoldNotInPlace
        ActivityState.STILL, ActivityState.PRAYER_MOVE, ActivityState.BUMP -> null
    }
}

/**
 * Returns a localized, user-facing explanation for an [UncertainRakatReason] bitmask so every
 * uncertain or bridged rakat surfaces a clear reason rather than failing silently.
 */
fun localizedUncertainReason(bits: Int, strings: AppStrings): String? = when {
    (bits and UncertainRakatReason.JALSA_NOT_CLEAR) != 0 -> strings.fusionUncertainJalsaNotClear
    (bits and UncertainRakatReason.STAND_UP_NOT_OBSERVED) != 0 -> strings.fusionUncertainStandUpNotObserved
    (bits and UncertainRakatReason.OCCLUDED) != 0 -> strings.fusionUncertainOccluded
    (bits and UncertainRakatReason.BRIDGED_OCCLUSION) != 0 -> strings.fusionBridgedOcclusionLabel
    (bits and UncertainRakatReason.RUKU_NOT_OBSERVED) != 0 -> strings.fusionUncertainRukuNotObserved
    (bits and UncertainRakatReason.CONTAMINATED) != 0 -> strings.fusionUncertainContaminated
    bits != UncertainRakatReason.NONE -> strings.fusionUncertainLowScore
    else -> null
}

/**
 * Returns the localized confidence badge string for lock-screen notification text
 * (`HIGH` / `MEDIUM` only on counted rakats).
 */
fun localizedCountedConfidenceLabel(confidence: CounterConfidence, strings: AppStrings): String? = when (confidence) {
    CounterConfidence.HIGH -> strings.fusionConfidenceHigh
    CounterConfidence.MEDIUM -> strings.fusionConfidenceMedium
    CounterConfidence.UNCERTAIN -> null
}

/**
 * Compact, accessible HUD notice banner for non-blocking session advisories (lower-body
 * obstruction tip, prayer-mat phone-covered alert, extra rakat beyond target, or tappable
 * worker recovery).
 */
@Composable
fun SessionNoticeBanner(
    visible: Boolean,
    text: String,
    accent: Color,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    AnimatedVisibility(
        visible = visible && text.isNotBlank(),
        modifier = modifier,
        enter = fadeIn(tween(AppTheme.MotionFastMs)) + expandVertically(tween(AppTheme.MotionFastMs)),
        exit = fadeOut(tween(AppTheme.MotionFastMs)) + shrinkVertically(tween(AppTheme.MotionFastMs)),
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 400.dp)
                .then(if (onClick != null) Modifier.defaultMinSize(minHeight = 48.dp) else Modifier)
                .testTag(testTag)
                .clip(RoundedCornerShape(14.dp))
                .background(if (AppTheme.isDark) Color(0xEE111827) else Color(0xF5FFFBEB))
                .border(1.2.dp, accent.copy(alpha = 0.82f), RoundedCornerShape(14.dp))
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text(
                text = text,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (AppTheme.isDark) Color.White else AppTheme.TextPrimary,
                lineHeight = 16.sp,
            )
        }
    }
}

/**
 * Compact HUD banner shown when Detection V3's [com.namazcounter.domain.fusion.ActivityGate]
 * pauses counting due to walking, handling, or phone not in place.
 */
@Composable
fun ActivityGateHoldBanner(
    holdText: String?,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = holdText != null,
        modifier = modifier,
        enter = fadeIn(tween(AppTheme.MotionFastMs)) + expandVertically(tween(AppTheme.MotionFastMs)),
        exit = fadeOut(tween(AppTheme.MotionFastMs)) + shrinkVertically(tween(AppTheme.MotionFastMs)),
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .testTag("fusion_activity_hold_banner")
                .clip(RoundedCornerShape(14.dp))
                .background(if (AppTheme.isDark) Color(0xEE221A0E) else Color(0xF5FFFBEB))
                .border(1.2.dp, AppTheme.AccentAmber.copy(alpha = 0.78f), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(AppTheme.AccentAmber)
            )
            Text(
                text = holdText.orEmpty(),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = AppTheme.TextPrimary,
            )
        }
    }
}

/**
 * 6-second non-blocking toast shown when Detection V3 emits [com.namazcounter.domain.SessionEvent.UncertainRakat]:
 * `"Possible rakat not counted — tap +1 if you prayed it"`.
 */
@Composable
fun UncertainRakatToast(
    visible: Boolean,
    onAddOne: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    reasonHint: String? = null,
) {
    val strings = LocalAppStrings.current
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(AppTheme.MotionFastMs)) + expandVertically(tween(AppTheme.MotionFastMs)),
        exit = fadeOut(tween(AppTheme.MotionFastMs)) + shrinkVertically(tween(AppTheme.MotionFastMs)),
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .testTag("uncertain_rakat_toast")
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xEE111827))
                .border(1.2.dp, AppTheme.AccentAmber.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = strings.fusionUncertainRakatToast,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    lineHeight = 16.sp,
                )
                if (!reasonHint.isNullOrBlank()) {
                    Text(
                        text = reasonHint,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = AppTheme.AccentAmber,
                        lineHeight = 14.sp,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .testTag("uncertain_rakat_add_one_button")
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppTheme.AccentEmerald.copy(alpha = 0.24f))
                    .border(1.2.dp, AppTheme.AccentEmerald, RoundedCornerShape(12.dp))
                    .clickable {
                        onAddOne()
                        onDismiss()
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "+1",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AppTheme.AccentEmerald,
                )
            }
        }
    }
}

/**
 * Opt-in "Walking guard (recommended)" toggle shown in Pocket mode setup.
 * Requests `ACTIVITY_RECOGNITION` on Android 10+ ONLY when the user turns it on;
 * seamlessly falls back to the built-in cadence detector if denied or turned off.
 */
@Composable
fun WalkingGuardOptInRow(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val permState = rememberActivityRecognitionPermissionState()
    val active = enabled && (!permState.isRequiredOnPlatform || permState.isGranted)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("walking_guard_opt_in_row")
            .clip(RoundedCornerShape(12.dp))
            .background(AppTheme.PillBackground)
            .border(
                1.dp,
                if (active) AppTheme.AccentEmerald.copy(alpha = 0.55f) else AppTheme.PillBorder,
                RoundedCornerShape(12.dp),
            )
            .clickable {
                if (!enabled) {
                    onToggle(true)
                    if (permState.isRequiredOnPlatform && !permState.isGranted) {
                        permState.launchPermissionRequest()
                    }
                } else {
                    onToggle(false)
                }
            }
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = "🚶", fontSize = 14.sp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = strings.walkingGuardTitle,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = AppTheme.TextPrimary,
            )
            Text(
                text = strings.walkingGuardSubtitle,
                fontSize = 10.sp,
                color = AppTheme.TextSecondary,
                lineHeight = 13.sp,
            )
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(
                    if (active) AppTheme.AccentEmerald.copy(alpha = 0.22f)
                    else Color.White.copy(alpha = 0.08f)
                )
                .border(
                    1.dp,
                    if (active) AppTheme.AccentEmerald else AppTheme.PillBorder,
                    RoundedCornerShape(10.dp),
                )
                .padding(horizontal = 10.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (active) "ON" else "OFF",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (active) AppTheme.AccentEmerald else AppTheme.TextSecondary,
            )
        }
    }
}

/**
 * Guided per-mode Calibration Wizard overlay (B8) reusing the app's neo-tactile concentric
 * progress ring. Enforces stillness (`|gyro| < 0.15 rad/s`, `|lin| < 0.35 m/s²` for `1.0 s`)
 * before accumulating each 3-second hold (or 2-second quick Qiyam re-anchor).
 */
@Composable
fun CalibrationWizardOverlay(
    mode: TrackingMode,
    progress: CalibrationWizardProgress?,
    quickReanchorOnly: Boolean,
    onSwitchToFullCalibration: (() -> Unit)? = null,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler { onSkip() }
    val strings = LocalAppStrings.current
    val step = progress?.step ?: when {
        quickReanchorOnly -> CalibrationStep.QUICK_REANCHOR
        mode.isPocket -> CalibrationStep.STAND
        mode == TrackingMode.PRAYER_MAT -> CalibrationStep.PLACE_FLAT
        else -> CalibrationStep.CAMERA_STAND
    }
    val stepIndex = (progress?.stepIndex ?: 0) + 1
    val totalSteps = progress?.totalSteps ?: when {
        quickReanchorOnly -> 1
        mode.isPocket -> 4
        mode == TrackingMode.PRAYER_MAT -> 3
        else -> 1
    }
    val ringProgress by animateFloatAsState(
        targetValue = (progress?.progress ?: 0f).coerceIn(0.04f, 1f),
        animationSpec = tween(120),
    )
    val isStill = progress?.isStill ?: false
    val needsRedo = progress?.needsRedoStep != null

    val stepInstruction = when (step) {
        CalibrationStep.STAND -> strings.calibStepStand
        CalibrationStep.BOW_RUKU -> strings.calibStepRuku
        CalibrationStep.PROSTRATE_SAJDA -> strings.calibStepSajda
        CalibrationStep.SIT_JALSA -> strings.calibStepJalsa
        CalibrationStep.PLACE_FLAT -> strings.calibStepMatFlat
        CalibrationStep.MAT_PROSTRATE -> strings.calibStepMatProstrate
        CalibrationStep.MAT_SIT_BACK -> strings.calibStepMatSitBack
        CalibrationStep.CAMERA_STAND -> strings.calibStepCameraStand
        CalibrationStep.QUICK_REANCHOR -> strings.calibStepQuickReanchor
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("calibration_wizard_overlay")
            .background(Color(0xEB040B12))
            .safeDrawingPadding()
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF0B1622))
                .border(1.2.dp, AppTheme.ElectricBlueTop.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = if (quickReanchorOnly) strings.calibWizardQuickTitle else strings.calibWizardTitle,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                textAlign = TextAlign.Center,
            )

            Text(
                text = strings.notifCalibratingNotCounting,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = AppTheme.AccentAmber,
                textAlign = TextAlign.Center,
            )

            Text(
                text = "$stepIndex / $totalSteps",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = AppTheme.ElectricBlueTop,
            )

            // Concentric stillness progress ring
            Box(
                modifier = Modifier.size(144.dp),
                contentAlignment = Alignment.Center,
            ) {
                val accent = if (isStill) AppTheme.AccentEmerald else AppTheme.ElectricBlueTop
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeW = 7.dp.toPx()
                    val pad = strokeW
                    val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
                    drawArc(
                        color = accent.copy(alpha = 0.18f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(pad, pad),
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round),
                    )
                    drawArc(
                        brush = Brush.sweepGradient(listOf(AppTheme.ElectricBlueTop, accent, AppTheme.SanctuaryGold)),
                        startAngle = -90f,
                        sweepAngle = 360f * ringProgress,
                        useCenter = false,
                        topLeft = Offset(pad, pad),
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round),
                    )
                }
                Text(
                    text = "${((progress?.progress ?: 0f) * 100f).roundToInt()}%",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                )
            }

            Text(
                text = stepInstruction,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
                lineHeight = 20.sp,
            )

            Text(
                text = if (isStill) strings.calibHoldStill else strings.calibMoveIntoPosition,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isStill) AppTheme.AccentEmerald else Color(0xFF94A3B8),
                textAlign = TextAlign.Center,
            )

            if (needsRedo) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppTheme.AccentAmber.copy(alpha = 0.16f))
                        .border(1.dp, AppTheme.AccentAmber.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = strings.calibRedoPrompt,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.AccentAmber,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (quickReanchorOnly && onSwitchToFullCalibration != null) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("calib_full_button")
                            .clip(RoundedCornerShape(14.dp))
                            .background(AppTheme.ElectricBlueTop.copy(alpha = 0.16f))
                            .border(1.2.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(14.dp))
                            .clickable(onClick = onSwitchToFullCalibration)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = strings.calibFullRecalibrate,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppTheme.ElectricBlueTop,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("calib_skip_button")
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                        .clickable(onClick = onSkip)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = strings.calibSkip,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFCBD5E1),
                    )
                }
            }
        }
    }
}
