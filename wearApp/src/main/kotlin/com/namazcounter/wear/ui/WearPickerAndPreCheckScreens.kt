package com.namazcounter.wear.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Switch
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.ToggleChip
import androidx.wear.compose.material.ToggleChipDefaults
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.Prayers
import com.namazcounter.wear.R
import com.namazcounter.wear.session.PrayerSelection
import com.namazcounter.wear.session.WearSessionUiState

/**
 * W1: Rotary-scrollable Prayer Picker on pure `#000000` OLED canvas (`>= 48.dp` targets).
 * Includes Quick Start, Fajr, Dhuhr, Asr, Maghrib, Isha, Witr (1/3), Taraweeh (2/4 sets),
 * Custom (1–12), Masbuq offset (+0/+1/+2/+3), Calibrate & Settings chips, Janazah unsupported note,
 * and gated Stage 1 Debug CSV recorder toggle.
 */
@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun WearPrayerPickerScreen(
    state: WearSessionUiState,
    onSelectPrayer: (PrayerSelection) -> Unit,
    onCycleMasbuq: () -> Unit,
    onCycleWitr: () -> Unit,
    onCycleTaraweeh: () -> Unit,
    onAdjustCustomRakats: (Int) -> Unit,
    onOpenCalibration: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleDebugRecorder: (Boolean) -> Unit,
) {
    val strings = LocalWearStrings.current
    val listState = rememberScalingLazyListState()
    val focusRequester = rememberActiveFocusRequester()

    val fardPrayers = listOf(
        Prayers.all[0], // Fajr 2
        Prayers.all[1], // Dhuhr 4
        Prayers.all[2], // Asr 4
        Prayers.all[3], // Maghrib 3
        Prayers.all[4], // Isha 4
    )
    val lastPrayer = Prayers.all.firstOrNull { it.id == state.settings.lastPrayerId }
        ?: fardPrayers.first()

    Scaffold(
        timeText = { TimeText() },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) },
        modifier = Modifier
            .fillMaxSize()
            .background(WearPalette.OledBlack),
    ) {
        ScalingLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .rotaryScrollable(
                    behavior = RotaryScrollableDefaults.behavior(scrollableState = listState),
                    focusRequester = focusRequester,
                )
                .padding(horizontal = 8.dp),
            state = listState,
            autoCentering = AutoCenteringParams(itemIndex = 1),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                ListHeader {
                    Text(
                        text = strings.appTitle,
                        style = MaterialTheme.typography.title3,
                        color = WearPalette.CyanPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Quick Start hero chip (uses last chosen prayer)
            item {
                val quickTarget = when (lastPrayer.id) {
                    "witr" -> state.settings.witrRakats
                    "taraweeh" -> state.settings.taraweehSetSize
                    else -> if (lastPrayer.id.startsWith("custom_")) state.settings.customRakats else lastPrayer.rakats
                }
                val quickPrayer = lastPrayer.copy(rakats = quickTarget)
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("w1_quick_start_chip"),
                    onClick = {
                        onSelectPrayer(
                            PrayerSelection(
                                prayer = quickPrayer,
                                masbuqOffset = state.masbuqOffset,
                                isTaraweeh = quickPrayer.id == "taraweeh",
                                taraweehSetSize = state.settings.taraweehSetSize,
                            ),
                        )
                    },
                    colors = ChipDefaults.primaryChipColors(
                        backgroundColor = WearPalette.CyanPrimary,
                        contentColor = WearPalette.OledBlack,
                        secondaryContentColor = WearPalette.OledBlack.copy(alpha = 0.78f),
                    ),
                    label = {
                        Text(
                            text = strings.quickStart,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = "${strings.prayerName(quickPrayer.id, quickPrayer.name)} • ${quickPrayer.rakats} ${strings.rakatsShort}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }

            // Masbuq offset (+0 / +1 / +2 / +3)
            item {
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("w1_masbuq_chip"),
                    onClick = onCycleMasbuq,
                    colors = ChipDefaults.secondaryChipColors(
                        backgroundColor = if (state.masbuqOffset > 0) WearPalette.SurfaceElevated else WearPalette.SurfaceDark,
                        contentColor = WearPalette.TextPrimary,
                        secondaryContentColor = if (state.masbuqOffset > 0) WearPalette.WarningAmber else WearPalette.TextSecondary,
                    ),
                    label = {
                        Text(
                            text = "${strings.masbuqOffset}: +${state.masbuqOffset}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                )
            }

            // 5 Daily Fard Prayers
            items(fardPrayers, key = { it.id }) { prayer ->
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("w1_prayer_${prayer.id}"),
                    onClick = {
                        onSelectPrayer(
                            PrayerSelection(
                                prayer = prayer,
                                masbuqOffset = state.masbuqOffset,
                            ),
                        )
                    },
                    colors = ChipDefaults.primaryChipColors(
                        backgroundColor = WearPalette.SurfaceDark,
                        contentColor = WearPalette.TextPrimary,
                        secondaryContentColor = WearPalette.CyanPrimary,
                    ),
                    label = {
                        Text(
                            text = strings.prayerName(prayer.id, prayer.name),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = "${prayer.rakats} ${strings.rakatsShort}",
                            maxLines = 1,
                        )
                    },
                )
            }

            // Witr (1 or 3 rakats)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Chip(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("w1_prayer_witr"),
                        onClick = {
                            onSelectPrayer(
                                PrayerSelection(
                                    prayer = Prayer("witr", "Witr", state.settings.witrRakats),
                                    masbuqOffset = state.masbuqOffset,
                                ),
                            )
                        },
                        colors = ChipDefaults.primaryChipColors(
                            backgroundColor = WearPalette.SurfaceDark,
                            contentColor = WearPalette.TextPrimary,
                            secondaryContentColor = WearPalette.CyanPrimary,
                        ),
                        label = {
                            Text(
                                text = strings.witr,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = "${state.settings.witrRakats} ${strings.rakatsShort}",
                                maxLines = 1,
                            )
                        },
                    )
                    Button(
                        onClick = onCycleWitr,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("w1_witr_toggle_button"),
                        colors = ButtonDefaults.secondaryButtonColors(),
                    ) {
                        Text(
                            text = if (state.settings.witrRakats == 3) "1/3" else "3/1",
                            style = MaterialTheme.typography.caption2,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // Taraweeh (2 or 4 rakat sets)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Chip(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("w1_prayer_taraweeh"),
                        onClick = {
                            onSelectPrayer(
                                PrayerSelection(
                                    prayer = Prayer("taraweeh", "Taraweeh", state.settings.taraweehSetSize),
                                    masbuqOffset = state.masbuqOffset,
                                    isTaraweeh = true,
                                    taraweehSetSize = state.settings.taraweehSetSize,
                                    taraweehSetIndex = 1,
                                ),
                            )
                        },
                        colors = ChipDefaults.primaryChipColors(
                            backgroundColor = WearPalette.SurfaceDark,
                            contentColor = WearPalette.TextPrimary,
                            secondaryContentColor = WearPalette.CompletedEmerald,
                        ),
                        label = {
                            Text(
                                text = strings.taraweeh,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = "${strings.setOf} ×${state.settings.taraweehSetSize}",
                                maxLines = 1,
                            )
                        },
                    )
                    Button(
                        onClick = onCycleTaraweeh,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("w1_taraweeh_set_toggle"),
                        colors = ButtonDefaults.secondaryButtonColors(),
                    ) {
                        Text(
                            text = "${state.settings.taraweehSetSize}R",
                            style = MaterialTheme.typography.caption2,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // Custom 1–12 rakats with >= 48dp stepper buttons
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(WearPalette.SurfaceDark)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Button(
                            onClick = { onAdjustCustomRakats(-1) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("w1_custom_minus"),
                            colors = ButtonDefaults.secondaryButtonColors(),
                        ) {
                            Text(text = "−", style = MaterialTheme.typography.title3)
                        }
                        Chip(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp)
                                .heightIn(min = 48.dp)
                                .testTag("w1_prayer_custom"),
                            onClick = {
                                onSelectPrayer(
                                    PrayerSelection(
                                        prayer = Prayers.custom(state.settings.customRakats),
                                        masbuqOffset = state.masbuqOffset,
                                    ),
                                )
                            },
                            colors = ChipDefaults.primaryChipColors(
                                backgroundColor = WearPalette.SurfaceElevated,
                                contentColor = WearPalette.TextPrimary,
                                secondaryContentColor = WearPalette.CyanPrimary,
                            ),
                            label = {
                                Text(
                                    text = "${strings.custom} ${state.settings.customRakats}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            },
                        )
                        Button(
                            onClick = { onAdjustCustomRakats(+1) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("w1_custom_plus"),
                            colors = ButtonDefaults.secondaryButtonColors(),
                        ) {
                            Text(text = "+", style = MaterialTheme.typography.title3)
                        }
                    }
                }
            }

            // Calibrate chip (-> W6)
            item {
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("w1_calibrate_chip"),
                    onClick = onOpenCalibration,
                    colors = ChipDefaults.secondaryChipColors(
                        backgroundColor = WearPalette.SurfaceDark,
                        contentColor = WearPalette.TextPrimary,
                        secondaryContentColor = if (state.calibrationRecord != null) {
                            WearPalette.CompletedEmerald
                        } else {
                            WearPalette.WarningAmber
                        },
                    ),
                    label = {
                        Text(
                            text = strings.calibrate,
                            maxLines = 1,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                    secondaryLabel = {
                        val sub = if (state.calibrationRecord != null) {
                            "${strings.calibratedBadge} • ${state.calibrationRecord.minPairSeparationDeg.toInt()}°"
                        } else {
                            "${strings.wristName(state.wristSide)} • ${strings.crownName(state.crownOrientation)}"
                        }
                        Text(text = sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                )
            }

            // Settings chip (-> W8)
            item {
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("w1_settings_chip"),
                    onClick = onOpenSettings,
                    colors = ChipDefaults.secondaryChipColors(
                        backgroundColor = WearPalette.SurfaceDark,
                        contentColor = WearPalette.TextPrimary,
                        secondaryContentColor = WearPalette.TextSecondary,
                    ),
                    label = {
                        Text(
                            text = strings.settings,
                            maxLines = 1,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = "${strings.hapticModeName(state.settings.hapticMode)} • ${state.settings.language.nativeLabel}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }

            // Stage 1 labeled CSV recorder toggle — strictly gated behind BuildConfig.DEBUG / internal beta (OFF by default)
            if (state.debugRecorderAvailable) {
                item {
                    val subtitle = if (state.savedRecordingsCount > 0) {
                        "${stringResource(R.string.wear_debug_recorder_subtitle)} • ${
                            stringResource(R.string.wear_saved_recordings, state.savedRecordingsCount)
                        }"
                    } else {
                        stringResource(R.string.wear_debug_recorder_subtitle)
                    }
                    ToggleChip(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("wear_debug_csv_toggle"),
                        checked = state.debugRecorderEnabled,
                        onCheckedChange = onToggleDebugRecorder,
                        label = {
                            Text(
                                text = stringResource(R.string.wear_debug_recorder_title),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = subtitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        toggleControl = {
                            Switch(
                                checked = state.debugRecorderEnabled,
                                enabled = true,
                                modifier = Modifier.semantics {
                                    contentDescription = "Toggle debug CSV recorder"
                                },
                            )
                        },
                        colors = ToggleChipDefaults.toggleChipColors(
                            checkedStartBackgroundColor = WearPalette.SurfaceElevated,
                            checkedEndBackgroundColor = WearPalette.CyanDeep,
                        ),
                    )
                }
            }

            // Janazah unsupported informative note
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(WearPalette.OledBlack)
                        .border(1.dp, WearPalette.TextSecondary.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag("w1_janazah_note"),
                ) {
                    Text(
                        text = strings.janazahNote,
                        style = MaterialTheme.typography.caption3,
                        color = WearPalette.TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/**
 * W2: Pre-Check & Start screen (skippable when 1-Tap Quick Start is enabled in W8).
 * Tapping START strictly clears the back-stack to W3 Active Prayer.
 */
@Composable
fun WearPreCheckScreen(
    state: WearSessionUiState,
    selection: PrayerSelection,
    onConfirmStart: () -> Unit,
    onOpenCalibration: () -> Unit,
) {
    val strings = LocalWearStrings.current
    val prayerLabel = strings.prayerName(selection.prayer.id, selection.prayer.name)

    Scaffold(
        timeText = { TimeText() },
        modifier = Modifier
            .fillMaxSize()
            .background(WearPalette.OledBlack),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = strings.preCheckTitle,
                    style = MaterialTheme.typography.caption2,
                    color = WearPalette.TextSecondary,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "$prayerLabel • ${selection.prayer.rakats}",
                    style = MaterialTheme.typography.title2,
                    color = WearPalette.CyanPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("w2_prayer_summary"),
                )
                if (selection.masbuqOffset > 0) {
                    Text(
                        text = "${strings.masbuqOffset}: +${selection.masbuqOffset}",
                        style = MaterialTheme.typography.caption2,
                        color = WearPalette.WarningAmber,
                    )
                }
            }

            // Watch fit summary
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "${strings.wristLabel}: ${strings.wristName(state.wristSide)} • ${strings.crownLabel}: ${strings.crownName(state.crownOrientation)}",
                    style = MaterialTheme.typography.caption3,
                    color = WearPalette.TextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val calText = if (state.calibrationRecord != null) {
                    "${strings.calibratedBadge} (${state.calibrationRecord.minPairSeparationDeg.toInt()}°)"
                } else {
                    strings.handStyleName(state.handStyle)
                }
                Text(
                    text = calText,
                    style = MaterialTheme.typography.caption3,
                    color = if (state.calibrationRecord != null) WearPalette.CompletedEmerald else WearPalette.TextSecondary,
                    maxLines = 1,
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("w2_start_button"),
                    onClick = onConfirmStart,
                    colors = ChipDefaults.primaryChipColors(
                        backgroundColor = WearPalette.CompletedEmerald,
                        contentColor = WearPalette.OledBlack,
                    ),
                    label = {
                        Text(
                            text = strings.startPrayer,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                )
                if (state.calibrationRecord == null) {
                    Chip(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("w2_calibrate_shortcut"),
                        onClick = onOpenCalibration,
                        colors = ChipDefaults.secondaryChipColors(
                            backgroundColor = WearPalette.SurfaceDark,
                            contentColor = WearPalette.TextSecondary,
                        ),
                        label = {
                            Text(
                                text = strings.calibrate,
                                style = MaterialTheme.typography.caption1,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        },
                    )
                }
            }
        }
    }
}
