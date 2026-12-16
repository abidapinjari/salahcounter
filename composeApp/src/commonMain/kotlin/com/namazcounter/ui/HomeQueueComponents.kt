package com.namazcounter.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.domain.CurrentSalahRecommendation
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.PrayerQueueState
import com.namazcounter.domain.Prayers
import com.namazcounter.domain.SensorHealthReport
import com.namazcounter.domain.TrackingMode
import com.namazcounter.platform.LocalClockSnapshot

/** Formats a compact rakat sequence pattern such as `"4→4→2"` (RTL-aware). */
internal fun formatQueueSequencePattern(prayers: List<Prayer>, isRtl: Boolean = false): String {
    val sep = if (isRtl) "←" else "→"
    return prayers.joinToString(separator = sep) { it.rakats.toString() }
}

/**
 * Compact header pill showing the active tracking mode (plus Masbuq offset / warning dot if active).
 * Tapping opens [TrackingSetupModal], keeping the main Home canvas clean and airy.
 */
@Composable
fun CompactModeTriggerPill(
    selectedMode: TrackingMode,
    isWatchSelected: Boolean,
    masbuqOffset: Int,
    sensorHealth: SensorHealthReport,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val isBlocked = !isWatchSelected && sensorHealth.isModeBlocked(selectedMode)
    val icon = if (isWatchSelected) {
        "⌚"
    } else {
        when (selectedMode) {
            TrackingMode.CAMERA -> "📷"
            TrackingMode.POCKET_CHEST -> "👔"
            TrackingMode.POCKET_TROUSER -> "👖"
            TrackingMode.PRAYER_MAT -> "🕌"
        }
    }
    val shortLabel = if (isWatchSelected) {
        strings.modeWatchShort
    } else {
        when (selectedMode) {
            TrackingMode.CAMERA -> strings.modeCameraShort
            TrackingMode.POCKET_CHEST -> strings.modeChestShort
            TrackingMode.POCKET_TROUSER -> strings.modeTrouserShort
            TrackingMode.PRAYER_MAT -> strings.modeMatShort
        }
    }
    val pillLabel = if (masbuqOffset > 0) "$icon $shortLabel · +$masbuqOffset ▾" else "$icon $shortLabel ▾"
    val borderColor = when {
        isBlocked -> AppTheme.AccentAmber
        masbuqOffset > 0 -> AppTheme.ElectricBlueTop
        else -> AppTheme.PillBorder
    }

    Row(
        modifier = modifier
            .height(48.dp)
            .testTag("picker_mode_trigger")
            .semantics { contentDescription = "${strings.pickerModeSetupTitle}: $shortLabel" }
            .clip(RoundedCornerShape(16.dp))
            .background(AppTheme.PillBackground)
            .border(1.2.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (isBlocked) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(AppTheme.AccentAmber)
            )
        }
        Text(
            text = pillLabel,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = AppTheme.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Timezone-aware Current Salah Hero Card.
 * Highlights the active prayer window for the user's current local clock & timezone, surfaces
 * one-tap rakat options (Sunnah / Fard / Witr), and offers a one-tap full-Salah queue action.
 */
@Composable
fun CurrentSalahHeroCard(
    clock: LocalClockSnapshot,
    recommendation: CurrentSalahRecommendation,
    selectedHeroPrayer: Prayer,
    onSelectHeroPrayer: (Prayer) -> Unit,
    onStartPrayer: (Prayer) -> Unit,
    onQueueFullSalah: (List<Prayer>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val timeCaption = if (clock.timeZoneAbbrev.isNotBlank()) {
        "${clock.formattedTime} ${clock.timeZoneAbbrev}"
    } else {
        clock.formattedTime
    }
    val heroName = strings.getPrayerName(selectedHeroPrayer.id, selectedHeroPrayer.name)
    val heroDetail = if (selectedHeroPrayer.id == "witr" || selectedHeroPrayer.id == "taraweeh") {
        selectedHeroPrayer.detail
    } else {
        strings.getPrayerDetail(selectedHeroPrayer.id, selectedHeroPrayer.detail)
    }
    val sequencePattern = formatQueueSequencePattern(recommendation.recommendedQueue, isRtl = isRtl)

    NeoGlassSlab(
        modifier = modifier
            .fillMaxWidth()
            .testTag("current_salah_hero_card"),
        shape = RoundedCornerShape(26.dp),
        backgroundColor = AppTheme.NeoGlassBackground,
        hasNeonGlow = true,
        onClick = { onStartPrayer(selectedHeroPrayer) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Top bar: Live timezone pill + 1-tap full Salah queue preset
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(AppTheme.AccentEmerald)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = "${strings.currentSalahNowBadge} • $timeCaption",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AppTheme.AccentEmerald,
                        letterSpacing = 0.8.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("current_salah_time_caption"),
                    )
                }

                if (recommendation.recommendedQueue.size > 1) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("current_salah_queue_full_button")
                            .clickable { onQueueFullSalah(recommendation.recommendedQueue) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppTheme.ElectricBlueTop.copy(alpha = 0.14f))
                                .border(1.dp, AppTheme.ElectricBlueTop.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = strings.currentSalahQueueFull.replace("%1", sequencePattern),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.ElectricBlueTop,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Middle focal row: Active Salah title + Begin CTA
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = heroName,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AppTheme.TextPrimary,
                        letterSpacing = (-0.5).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("current_salah_title"),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (heroDetail.isNotBlank()) {
                            "${selectedHeroPrayer.rakats} ${strings.rakatsLabel} • $heroDetail"
                        } else {
                            "${selectedHeroPrayer.rakats} ${strings.rakatsLabel}"
                        },
                        fontSize = 13.sp,
                        color = AppTheme.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.width(12.dp))

                NeoTactileButton(
                    text = strings.begin,
                    onClick = { onStartPrayer(selectedHeroPrayer) },
                    isActive = true,
                    height = 48.dp,
                    horizontalPadding = 16.dp,
                    modifier = Modifier
                        .testTag("current_salah_begin_button")
                        .wrapContentWidth()
                        .defaultMinSize(minWidth = 96.dp),
                )
            }

            // Bottom quick-rakat selector row for the active Salah time
            if (recommendation.quickOptions.size > 1) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 1.dp),
                ) {
                    items(recommendation.quickOptions, key = { it.id }) { option ->
                        val isSelected = option.id == selectedHeroPrayer.id
                        val bg by animateColorAsState(
                            targetValue = if (isSelected) {
                                AppTheme.ElectricBlueTop.copy(alpha = 0.22f)
                            } else {
                                AppTheme.PillBackground
                            },
                            animationSpec = tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut),
                        )
                        val border by animateColorAsState(
                            targetValue = if (isSelected) AppTheme.ElectricBlueTop else AppTheme.PillBorder,
                            animationSpec = tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut),
                        )
                        val fg by animateColorAsState(
                            targetValue = if (isSelected) AppTheme.ElectricBlueTop else AppTheme.TextSecondary,
                            animationSpec = tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut),
                        )
                        val optionLabel = strings.getPrayerName(option.id, option.name)
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("current_salah_option_${option.id}")
                                .clip(RoundedCornerShape(14.dp))
                                .background(bg)
                                .border(if (isSelected) 1.4.dp else 1.dp, border, RoundedCornerShape(14.dp))
                                .clickable { onSelectHeroPrayer(option) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "$optionLabel · ${option.rakats}${strings.pickerRakatUnitShort}",
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                color = fg,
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
 * Floating Continuous Queue bar shown ONLY when the user has added prayers to the queue.
 * Keeps the Home screen completely serene when empty, and provides instant launch & editing when populated.
 */
@Composable
fun ContinuousQueueDockBar(
    queueState: PrayerQueueState,
    onEditQueue: () -> Unit,
    onClearQueue: () -> Unit,
    onStartQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val arrow = if (LocalLayoutDirection.current == LayoutDirection.Rtl) "←" else "→"

    NeoGlassSlab(
        modifier = modifier
            .fillMaxWidth()
            .testTag("picker_queue_dock"),
        shape = RoundedCornerShape(22.dp),
        backgroundColor = AppTheme.NeoDockBackground,
        hasNeonGlow = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.queueTitle,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AppTheme.TextPrimary,
                        maxLines = 1,
                    )
                    Text(
                        text = strings.queueTotalSummary
                            .replace("%1", queueState.size.toString())
                            .replace("%2", queueState.totalRakats.toString()),
                        fontSize = 11.5.sp,
                        color = AppTheme.TextSecondary,
                        maxLines = 1,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("picker_queue_edit_button")
                            .clip(RoundedCornerShape(12.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(12.dp))
                            .clickable(onClick = onEditQueue)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = strings.queueEditAction,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppTheme.TextPrimary,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("picker_queue_clear_button")
                            .clip(RoundedCornerShape(12.dp))
                            .background(AppTheme.AccentRose.copy(alpha = 0.14f))
                            .border(1.dp, AppTheme.AccentRose.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .clickable(onClick = onClearQueue)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = strings.queueClearAction,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppTheme.AccentRose,
                        )
                    }
                }
            }

            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(queueState.items.indices.toList(), key = { idx -> queueState.items[idx].uid }) { idx ->
                    val item = queueState.items[idx]
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (idx > 0) {
                            Text(
                                text = arrow,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.TextMuted,
                                modifier = Modifier.padding(end = 6.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(AppTheme.ElectricBlueTop.copy(alpha = 0.14f))
                                .border(1.dp, AppTheme.ElectricBlueTop.copy(alpha = 0.40f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "${strings.getPrayerName(item.prayer.id, item.prayer.name)} ${item.prayer.rakats}${strings.pickerRakatUnitShort}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.ElectricBlueTop,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            NeoTactileButton(
                text = strings.queueStartAction.replace("%1", queueState.size.toString()),
                onClick = onStartQueue,
                isActive = true,
                height = 48.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("picker_queue_start_button"),
            )
        }
    }
}

/**
 * Clean modal housing Tracking Mode selection, Walking Guard, Sensor Inspection, and Masbuq offset.
 * Keeps the main Home screen serene while keeping every setup option one tap away.
 */
@Composable
fun TrackingSetupModal(
    selectedMode: TrackingMode,
    onSelectMode: (TrackingMode) -> Unit,
    sensorHealth: SensorHealthReport,
    onInspectSensors: () -> Unit,
    isWatchSelected: Boolean,
    onSelectWatch: (() -> Unit)?,
    walkingGuardEnabled: Boolean,
    onWalkingGuardChange: (Boolean) -> Unit,
    masbuqOffset: Int,
    onSelectMasbuqOffset: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    ModalOverlayContainer(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .testTag("tracking_setup_modal")
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.pickerModeSetupTitle,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AppTheme.TextPrimary,
                )
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("tracking_setup_close_button")
                        .semantics { contentDescription = strings.settingsDone }
                        .clip(CircleShape)
                        .background(AppTheme.PillBackground)
                        .border(1.dp, AppTheme.PillBorder, CircleShape)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "✕",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextSecondary,
                    )
                }
            }

            TrackingModeSelectorBar(
                selectedMode = selectedMode,
                onSelect = onSelectMode,
                sensorHealth = sensorHealth,
                onInspectSensors = {
                    onDismiss()
                    onInspectSensors()
                },
                isWatchSelected = isWatchSelected,
                onSelectWatch = onSelectWatch,
                walkingGuardEnabled = walkingGuardEnabled,
                onWalkingGuardChange = onWalkingGuardChange,
            )

            MasbuqOffsetSelectorRow(
                selectedOffset = masbuqOffset,
                onSelectOffset = onSelectMasbuqOffset,
            )

            NeoTactileButton(
                text = strings.settingsDone,
                onClick = onDismiss,
                isActive = true,
                height = 48.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tracking_setup_done_button"),
            )
        }
    }
}

/**
 * Interactive Queue Editor modal for reordering, removing, adding custom rakats, and starting a multi-Namaz queue.
 */
@Composable
fun PrayerQueueEditorModal(
    queueState: PrayerQueueState,
    customRakats: Int,
    onSelectCustomRakats: (Int) -> Unit,
    onAddCustomToQueue: (Prayer) -> Unit,
    onMoveUp: (Int) -> Unit,
    onMoveDown: (Int) -> Unit,
    onRemoveAt: (Int) -> Unit,
    onClear: () -> Unit,
    onStartQueue: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val safeCustom = clampCustomRakatTarget(customRakats)

    ModalOverlayContainer(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .testTag("prayer_queue_editor_modal")
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.queueTitle,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AppTheme.TextPrimary,
                    )
                    if (!queueState.isEmpty) {
                        Text(
                            text = strings.queueTotalSummary
                                .replace("%1", queueState.size.toString())
                                .replace("%2", queueState.totalRakats.toString()),
                            fontSize = 12.sp,
                            color = AppTheme.TextSecondary,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("queue_editor_close_button")
                        .semantics { contentDescription = strings.settingsDone }
                        .clip(CircleShape)
                        .background(AppTheme.PillBackground)
                        .border(1.dp, AppTheme.PillBorder, CircleShape)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("✕", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AppTheme.TextSecondary)
                }
            }

            if (queueState.isEmpty) {
                Text(
                    text = strings.queueEmptyHint,
                    fontSize = 13.sp,
                    color = AppTheme.TextSecondary,
                    lineHeight = 18.sp,
                )
            } else {
                queueState.items.forEachIndexed { idx, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("queue_editor_item_$idx")
                            .clip(RoundedCornerShape(16.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(AppTheme.ElectricBlueTop.copy(alpha = 0.20f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${idx + 1}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = AppTheme.ElectricBlueTop,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.getPrayerName(item.prayer.id, item.prayer.name),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${item.prayer.rakats} ${strings.rakatsLabel}",
                                fontSize = 11.5.sp,
                                color = AppTheme.TextSecondary,
                            )
                        }
                        val itemDisplayName = strings.getPrayerName(item.prayer.id, item.prayer.name)
                        if (idx > 0) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("queue_item_up_$idx")
                                    .semantics { contentDescription = "$itemDisplayName ↑" }
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(AppTheme.NeoGlassBackground)
                                    .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(12.dp))
                                    .clickable { onMoveUp(idx) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("↑", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppTheme.TextPrimary)
                            }
                        }
                        if (idx < queueState.items.lastIndex) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("queue_item_down_$idx")
                                    .semantics { contentDescription = "$itemDisplayName ↓" }
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(AppTheme.NeoGlassBackground)
                                    .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(12.dp))
                                    .clickable { onMoveDown(idx) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("↓", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AppTheme.TextPrimary)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("queue_item_remove_$idx")
                                .semantics { contentDescription = "${strings.queueClearAction} $itemDisplayName" }
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppTheme.AccentRose.copy(alpha = 0.14f))
                                .border(1.dp, AppTheme.AccentRose.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                .clickable { onRemoveAt(idx) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("✕", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AppTheme.AccentRose)
                        }
                    }
                }
            }

            // Quick inline custom-rakat addition to queue
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(AppTheme.PillBackground)
                    .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${strings.customSession}: $safeCustom${strings.pickerRakatUnitShort}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("queue_editor_custom_minus")
                            .semantics { contentDescription = "${strings.customSession} −1" }
                            .clip(CircleShape)
                            .background(AppTheme.NeoGlassBackground)
                            .border(1.dp, AppTheme.PillBorder, CircleShape)
                            .clickable(enabled = safeCustom > MIN_CUSTOM_RAKAT_TARGET) {
                                onSelectCustomRakats(clampCustomRakatTarget(safeCustom - 1))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("−", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = AppTheme.TextPrimary)
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("queue_editor_custom_plus")
                            .semantics { contentDescription = "${strings.customSession} +1" }
                            .clip(CircleShape)
                            .background(AppTheme.NeoGlassBackground)
                            .border(1.dp, AppTheme.PillBorder, CircleShape)
                            .clickable(enabled = safeCustom < MAX_CUSTOM_RAKAT_TARGET) {
                                onSelectCustomRakats(clampCustomRakatTarget(safeCustom + 1))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("+", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = AppTheme.TextPrimary)
                    }
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("queue_editor_add_custom_button")
                            .clip(RoundedCornerShape(12.dp))
                            .background(AppTheme.ElectricBlueTop.copy(alpha = 0.20f))
                            .border(1.2.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(12.dp))
                            .clickable { onAddCustomToQueue(Prayers.custom(safeCustom)) }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = strings.queueAddCustomAction,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = AppTheme.ElectricBlueTop,
                        )
                    }
                }
            }

            if (!queueState.isEmpty) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(0.9f)
                            .height(48.dp)
                            .testTag("queue_editor_clear_button")
                            .clip(RoundedCornerShape(16.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.dp, AppTheme.AccentRose.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                            .clickable(onClick = onClear),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = strings.queueClearAction,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppTheme.AccentRose,
                        )
                    }
                    NeoTactileButton(
                        text = strings.queueStartAction.replace("%1", queueState.size.toString()),
                        onClick = onStartQueue,
                        isActive = true,
                        height = 48.dp,
                        modifier = Modifier
                            .weight(1.6f)
                            .testTag("queue_editor_start_button"),
                    )
                }
            }
        }
    }
}

/**
 * Clean modal wrapper around [QuickRakatTargetSelector] so custom 1..12 rakat goals are one tap away
 * without permanently occupying 125dp at the bottom of the Home screen.
 */
@Composable
fun CustomRakatModal(
    selectedRakats: Int,
    onSelectRakats: (Int) -> Unit,
    onStart: () -> Unit,
    onAddToQueue: (Prayer) -> Unit,
    isWatchSelected: Boolean,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val safeRakats = clampCustomRakatTarget(selectedRakats)

    ModalOverlayContainer(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("custom_rakat_modal")
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.pickerCustomRakatAction,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AppTheme.TextPrimary,
                )
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("custom_rakat_modal_close")
                        .semantics { contentDescription = strings.settingsDone }
                        .clip(CircleShape)
                        .background(AppTheme.PillBackground)
                        .border(1.dp, AppTheme.PillBorder, CircleShape)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("✕", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AppTheme.TextSecondary)
                }
            }

            QuickRakatTargetSelector(
                selectedRakats = safeRakats,
                onSelectRakats = onSelectRakats,
                onStart = {
                    onDismiss()
                    onStart()
                },
                isWatchSelected = isWatchSelected,
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("custom_rakat_add_to_queue_button")
                    .clip(RoundedCornerShape(16.dp))
                    .background(AppTheme.ElectricBlueTop.copy(alpha = 0.14f))
                    .border(1.2.dp, AppTheme.ElectricBlueTop.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                    .clickable {
                        onAddToQueue(Prayers.custom(safeRakats))
                        onDismiss()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${strings.queueAddContentDesc} (${safeCustomLabel(safeRakats, strings)})",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.ElectricBlueTop,
                )
            }
        }
    }
}

private fun safeCustomLabel(rakats: Int, strings: AppStrings): String =
    "$rakats ${strings.rakatsLabel}"
