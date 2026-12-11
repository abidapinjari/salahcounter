package com.namazcounter.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.Posture
import kotlinx.coroutines.launch

/** Minimum and maximum custom rakat targets matching [com.namazcounter.domain.Prayers.custom]. */
internal const val MIN_CUSTOM_RAKAT_TARGET: Int = 1
internal const val MAX_CUSTOM_RAKAT_TARGET: Int = 12

/** Common custom rakat goals offered in the one-tap session configuration selector. */
internal val QUICK_RAKAT_TARGET_PRESETS: List<Int> = listOf(1, 2, 3, 4, 6, 8, 10, 12)

/** Valid custom rakat range matching [com.namazcounter.domain.Prayers.custom]. */
internal fun clampCustomRakatTarget(target: Int): Int =
    target.coerceIn(MIN_CUSTOM_RAKAT_TARGET, MAX_CUSTOM_RAKAT_TARGET)

/**
 * Semantic accent color for each prayer posture using Sanctuary theme tokens so transitions
 * between Qiyam (Teal), Ruku (Lantern Gold), Sajda (Emerald), and Jalsa (Sky Cyan) are
 * unmistakably legible in both Dark and Light modes.
 */
internal fun postureSemanticAccent(posture: Posture, personVisible: Boolean): Color {
    if (!personVisible) return AppTheme.AccentAmber
    return when (posture) {
        Posture.QIYAM -> AppTheme.ElectricBlueTop
        Posture.RUKU -> AppTheme.SanctuaryGold
        Posture.SAJDA -> AppTheme.AccentEmerald
        Posture.JALSA -> AppTheme.NeonCyanCore
        Posture.UNKNOWN -> AppTheme.AccentAmber
    }
}

/**
 * Returns true when transitioning from [previous] to [current] should fire the posture scale
 * and color pulse animation (every confirmed transition into an active prayer posture).
 */
internal fun shouldTriggerPosturePulse(previous: Posture, current: Posture): Boolean =
    current != Posture.UNKNOWN && current != previous

/**
 * Returns true for core prayer posture transitions involving Qiyam, Ruku, and Sajda, which
 * receive a fuller tactile scale peak and aura glow pulse.
 */
internal fun isCorePosturePulse(posture: Posture): Boolean =
    posture == Posture.QIYAM || posture == Posture.RUKU || posture == Posture.SAJDA

/**
 * Quick-select custom rakat target selector widget for the session configuration view.
 * Combines one-tap preset chips (1, 2, 3, 4, 6, 8, 10, 12) with accessible 48dp +/- fine-tuning
 * and a primary Start trigger so users can set any custom rakat goal before starting.
 */
@Composable
fun QuickRakatTargetSelector(
    selectedRakats: Int,
    onSelectRakats: (Int) -> Unit,
    onStart: () -> Unit,
    isWatchSelected: Boolean,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val safeRakats = clampCustomRakatTarget(selectedRakats)

    NeoGlassSlab(
        modifier = modifier
            .fillMaxWidth()
            .testTag("quick_rakat_target_selector"),
        shape = RoundedCornerShape(24.dp),
        backgroundColor = AppTheme.NeoDockBackground,
        hasNeonGlow = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Top row: Live custom goal readout + accessible 48dp +/- steppers + Start CTA
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp),
                ) {
                    Text(
                        text = strings.customSession,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AppTheme.TextSecondary,
                        maxLines = 1,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AnimatedRakatCount(count = safeRakats) { animatedCount ->
                            Text(
                                text = "$animatedCount",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = AppTheme.ElectricBlueTop,
                            )
                        }
                        Text(
                            text = " ${strings.rakatsLabel}",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = AppTheme.ElectricBlueTop,
                            maxLines = 1,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val minusEnabled = safeRakats > MIN_CUSTOM_RAKAT_TARGET
                    val plusEnabled = safeRakats < MAX_CUSTOM_RAKAT_TARGET
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("custom_rakat_minus_button")
                            .semantics { contentDescription = "${strings.customSession} -1" }
                            .clip(CircleShape)
                            .background(AppTheme.PillBackground)
                            .border(
                                1.2.dp,
                                if (minusEnabled) AppTheme.PillBorder else AppTheme.PillBorder.copy(alpha = 0.35f),
                                CircleShape,
                            )
                            .clickable(enabled = minusEnabled) {
                                onSelectRakats(clampCustomRakatTarget(safeRakats - 1))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "−",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (minusEnabled) AppTheme.TextPrimary else AppTheme.TextMuted,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("custom_rakat_plus_button")
                            .semantics { contentDescription = "${strings.customSession} +1" }
                            .clip(CircleShape)
                            .background(AppTheme.PillBackground)
                            .border(
                                1.2.dp,
                                if (plusEnabled) AppTheme.PillBorder else AppTheme.PillBorder.copy(alpha = 0.35f),
                                CircleShape,
                            )
                            .clickable(enabled = plusEnabled) {
                                onSelectRakats(clampCustomRakatTarget(safeRakats + 1))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "+",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (plusEnabled) AppTheme.TextPrimary else AppTheme.TextMuted,
                        )
                    }

                    NeoTactileButton(
                        text = if (isWatchSelected) "⌚ ${strings.start}" else strings.start,
                        onClick = onStart,
                        isActive = true,
                        height = 48.dp,
                        horizontalPadding = 14.dp,
                        modifier = Modifier
                            .testTag("custom_rakat_start_button")
                            .wrapContentWidth()
                            .defaultMinSize(minWidth = 84.dp),
                    )
                }
            }

            // Bottom row: Quick-select rakat goal preset pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = strings.customGoalQuickSelectLabel,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.TextSecondary,
                    maxLines = 1,
                )

                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp),
                ) {
                    items(QUICK_RAKAT_TARGET_PRESETS, key = { it }) { preset ->
                        val isSelected = safeRakats == preset
                        val chipScale by animateFloatAsState(
                            targetValue = if (isSelected) 1.04f else 1.0f,
                            animationSpec = spring(
                                dampingRatio = 0.65f,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                        )
                        val chipBg by animateColorAsState(
                            targetValue = if (isSelected) {
                                AppTheme.ElectricBlueTop.copy(alpha = 0.24f)
                            } else {
                                AppTheme.PillBackground
                            },
                            animationSpec = tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut),
                        )
                        val chipBorder by animateColorAsState(
                            targetValue = if (isSelected) AppTheme.ElectricBlueTop else AppTheme.PillBorder,
                            animationSpec = tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut),
                        )
                        val chipText by animateColorAsState(
                            targetValue = if (isSelected) AppTheme.ElectricBlueTop else AppTheme.TextSecondary,
                            animationSpec = tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut),
                        )

                        Box(
                            modifier = Modifier
                                .graphicsLayer {
                                    scaleX = chipScale
                                    scaleY = chipScale
                                }
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("quick_rakat_preset_$preset")
                                .semantics {
                                    contentDescription = "$preset ${strings.rakatsLabel}"
                                }
                                .clip(RoundedCornerShape(14.dp))
                                .background(chipBg)
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = chipBorder,
                                    shape = RoundedCornerShape(14.dp),
                                )
                                .clickable { onSelectRakats(preset) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "$preset${strings.pickerRakatUnitShort}",
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Bold,
                                color = chipText,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Active posture display card rendered inside the live Session HUD.
 * Fires a coordinated spring scale + semantic color pulse whenever the worshipper transitions
 * between Qiyam, Ruku, Sajda, and Jalsa so every detected posture shift feels crisp and legible.
 */
@Composable
fun ActivePostureDisplayCard(
    posture: Posture,
    personVisible: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    confidence: CounterConfidence? = null,
) {
    val strings = LocalAppStrings.current
    val postureLabel = strings.getPostureName(posture)
    val targetAccent = postureSemanticAccent(posture = posture, personVisible = personVisible)

    val accentColor by animateColorAsState(
        targetValue = targetAccent,
        animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut),
    )

    var lastPosture by remember { mutableStateOf(posture) }
    val pulseScale = remember { Animatable(1f) }
    val pulseGlow = remember { Animatable(0f) }

    LaunchedEffect(posture) {
        if (shouldTriggerPosturePulse(lastPosture, posture)) {
            val peakScale = if (isCorePosturePulse(posture)) 1.12f else 1.07f
            val peakGlow = if (isCorePosturePulse(posture)) 1f else 0.72f
            launch {
                pulseScale.snapTo(1f)
                pulseScale.animateTo(
                    targetValue = peakScale,
                    animationSpec = tween(durationMillis = 150, easing = AppTheme.SubtleEaseInOut),
                )
                pulseScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.58f,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                )
            }
            launch {
                pulseGlow.snapTo(0f)
                pulseGlow.animateTo(
                    targetValue = peakGlow,
                    animationSpec = tween(durationMillis = 150, easing = AppTheme.SubtleEaseInOut),
                )
                pulseGlow.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 360, easing = AppTheme.SubtleEaseInOut),
                )
            }
        }
        lastPosture = posture
    }

    val glowStrength = pulseGlow.value
    val tintAlpha = if (posture == Posture.UNKNOWN) 0.10f else (0.14f + 0.24f * glowStrength)
    val borderWidth = (1.2f + 0.9f * glowStrength).dp

    Box(
        modifier = modifier
            .testTag("active_posture_display_card")
            .semantics { contentDescription = postureLabel }
            .graphicsLayer {
                val s = pulseScale.value
                scaleX = s
                scaleY = s
            }
            .coloredShadow(
                color = accentColor,
                alpha = (0.14f + 0.34f * glowStrength).coerceIn(0f, 0.55f),
                borderRadius = 14.dp,
                shadowRadius = (6f + 8f * glowStrength).dp,
                offsetY = 2.dp,
            )
            .clip(RoundedCornerShape(14.dp))
            .background(AppTheme.PillBackground)
            .background(accentColor.copy(alpha = tintAlpha))
            .border(borderWidth, accentColor, RoundedCornerShape(14.dp))
            .padding(
                horizontal = if (compact) 8.dp else 10.dp,
                vertical = if (compact) 4.dp else 5.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PostureMiniAvatar(
                posture = posture,
                modifier = Modifier
                    .size(if (compact) 15.dp else 18.dp)
                    .graphicsLayer {
                        val avatarScale = 1f + 0.14f * glowStrength
                        scaleX = avatarScale
                        scaleY = avatarScale
                    },
                color = accentColor,
            )
            Spacer(Modifier.width(if (compact) 4.dp else 6.dp))
            AnimatedContent(
                targetState = postureLabel,
                transitionSpec = {
                    (fadeIn(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
                        slideInVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) { it / 3 })
                        .togetherWith(
                            fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
                                slideOutVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) { -it / 3 }
                        )
                },
                label = "active_posture_card_label",
            ) { animatedName ->
                Text(
                    text = animatedName,
                    fontSize = if (compact) 10.5.sp else 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.TextPrimary,
                    maxLines = 1,
                )
            }
            if (confidence != null) {
                Spacer(Modifier.width(if (compact) 4.dp else 5.dp))
                FusionConfidenceDot(confidence = confidence)
            }
        }
    }
}
