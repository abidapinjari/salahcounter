package com.namazcounter.wear.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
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
import com.namazcounter.wear.session.InterruptionModalState
import com.namazcounter.wear.session.WearSessionUiState

/**
 * W7: Interruption / Resume Modal on pure `#000000` OLED canvas.
 * Shown automatically on SensorGap > 1s, call/interruption, or `< 2h` checkpoint recovery on cold start.
 */
@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun WearInterruptionModalScreen(
    modal: InterruptionModalState,
    onResume: () -> Unit,
    onReview: () -> Unit,
    onDiscard: () -> Unit,
) {
    val strings = LocalWearStrings.current
    val listState = rememberScalingLazyListState()
    val focusRequester = rememberActiveFocusRequester()
    val cp = modal.checkpoint
    val prayerLabel = strings.prayerName(cp.prayerId, cp.prayerName)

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
                .padding(horizontal = 10.dp),
            state = listState,
            autoCentering = AutoCenteringParams(itemIndex = 0),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = strings.interruptionTitle,
                        style = MaterialTheme.typography.title3,
                        color = WearPalette.WarningAmber,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("w7_title"),
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = strings.interruptionReasonText(modal.reason),
                        style = MaterialTheme.typography.caption3,
                        color = WearPalette.TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("w7_reason"),
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "$prayerLabel • ${strings.ltrToken("${cp.completedRakats}/${cp.targetRakats}")}",
                        style = MaterialTheme.typography.body1,
                        color = WearPalette.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("w7_checkpoint_summary"),
                    )
                }
            }

            item {
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("w7_resume_button"),
                    onClick = onResume,
                    colors = ChipDefaults.primaryChipColors(
                        backgroundColor = WearPalette.CompletedEmerald,
                        contentColor = WearPalette.OledBlack,
                    ),
                    label = {
                        Text(
                            text = strings.resumeLabel,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                )
            }

            item {
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("w7_review_button"),
                    onClick = onReview,
                    colors = ChipDefaults.secondaryChipColors(
                        backgroundColor = WearPalette.SurfaceElevated,
                        contentColor = WearPalette.CyanPrimary,
                    ),
                    label = {
                        Text(
                            text = strings.reviewLabel,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                )
            }

            item {
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("w7_discard_button"),
                    onClick = onDiscard,
                    colors = ChipDefaults.secondaryChipColors(
                        backgroundColor = WearPalette.SurfaceDark,
                        contentColor = WearPalette.RecordingRed,
                    ),
                    label = {
                        Text(
                            text = strings.discardLabel,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                )
            }
        }
    }
}

/**
 * W8: Rotary-scrollable Watch Settings screen on pure `#000000` OLED canvas (`>= 48.dp` targets).
 * - Haptic mode: Silent After-Only / Single Pulse / Count Pulses / End-Only
 * - 1-Tap Quick Start toggle (skips W2 Pre-Check)
 * - Missed Sujood Warning toggle
 * - 4-language parity selector: EN / AR (RTL) / HI / UR (RTL)
 * - Wrist & Crown quick orientation controls
 */
@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun WearSettingsScreen(
    state: WearSessionUiState,
    onCycleHapticMode: () -> Unit,
    onToggleQuickStart: (Boolean) -> Unit,
    onToggleMissedSujoodWarning: (Boolean) -> Unit,
    onCycleLanguage: () -> Unit,
    onToggleWrist: () -> Unit,
    onToggleCrown: () -> Unit,
    onCycleHandStyle: () -> Unit,
    onToggleDebugRecorder: (Boolean) -> Unit,
    onDeleteAllWatchData: () -> Unit,
) {
    val strings = LocalWearStrings.current
    val listState = rememberScalingLazyListState()
    val focusRequester = rememberActiveFocusRequester()
    var showDeleteConfirm by remember { mutableStateOf(false) }

    if (showDeleteConfirm) {
        Scaffold(
            timeText = { TimeText() },
            modifier = Modifier
                .fillMaxSize()
                .background(WearPalette.OledBlack),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp, vertical = 20.dp)
                    .testTag("w8_delete_confirm_dialog"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Text(
                    text = strings.deleteConfirmTitle,
                    style = MaterialTheme.typography.title3,
                    color = WearPalette.WarningAmber,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("w8_delete_confirm_yes"),
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteAllWatchData()
                    },
                    colors = ChipDefaults.primaryChipColors(
                        backgroundColor = WearPalette.RecordingRed,
                        contentColor = WearPalette.TextPrimary,
                    ),
                    label = {
                        Text(
                            text = strings.deleteConfirmAction,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                )
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("w8_delete_confirm_cancel"),
                    onClick = { showDeleteConfirm = false },
                    colors = ChipDefaults.secondaryChipColors(
                        backgroundColor = WearPalette.SurfaceDark,
                        contentColor = WearPalette.TextPrimary,
                    ),
                    label = {
                        Text(
                            text = strings.cancelLabel,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                )
            }
        }
        return
    }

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
                        text = strings.settingsTitle,
                        style = MaterialTheme.typography.title3,
                        color = WearPalette.CyanPrimary,
                    )
                }
            }

            // Haptic mode (Silent After-Only / Single Pulse / Count Pulses / End-Only)
            item {
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("w8_haptic_mode_chip"),
                    onClick = onCycleHapticMode,
                    colors = ChipDefaults.primaryChipColors(
                        backgroundColor = WearPalette.SurfaceDark,
                        contentColor = WearPalette.TextPrimary,
                        secondaryContentColor = WearPalette.CyanPrimary,
                    ),
                    label = { Text(strings.hapticModeLabel, maxLines = 1, fontWeight = FontWeight.SemiBold) },
                    secondaryLabel = {
                        Text(
                            text = strings.hapticModeName(state.settings.hapticMode),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }

            // 1-Tap Quick Start (skip W2 Pre-Check)
            item {
                ToggleChip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("w8_quick_start_toggle"),
                    checked = state.settings.quickStartEnabled,
                    onCheckedChange = onToggleQuickStart,
                    label = {
                        Text(
                            text = strings.quickStartSetting,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = strings.quickStartSub,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    toggleControl = {
                        Switch(
                            checked = state.settings.quickStartEnabled,
                            enabled = true,
                            modifier = Modifier.semantics {
                                contentDescription = strings.quickStartSetting
                            },
                        )
                    },
                    colors = ToggleChipDefaults.toggleChipColors(
                        checkedStartBackgroundColor = WearPalette.SurfaceElevated,
                        checkedEndBackgroundColor = WearPalette.CyanDeep,
                    ),
                )
            }

            // Missed Sujood Warning toggle
            item {
                ToggleChip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("w8_missed_sujood_toggle"),
                    checked = state.settings.missedSujoodWarningEnabled,
                    onCheckedChange = onToggleMissedSujoodWarning,
                    label = {
                        Text(
                            text = strings.missedSujoodSetting,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    toggleControl = {
                        Switch(
                            checked = state.settings.missedSujoodWarningEnabled,
                            enabled = true,
                            modifier = Modifier.semantics {
                                contentDescription = strings.missedSujoodSetting
                            },
                        )
                    },
                    colors = ToggleChipDefaults.toggleChipColors(
                        checkedStartBackgroundColor = WearPalette.SurfaceElevated,
                        checkedEndBackgroundColor = WearPalette.CyanDeep,
                    ),
                )
            }

            // 4-Language parity selector (EN / AR-RTL / HI / UR-RTL)
            item {
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("w8_language_chip"),
                    onClick = onCycleLanguage,
                    colors = ChipDefaults.primaryChipColors(
                        backgroundColor = WearPalette.SurfaceDark,
                        contentColor = WearPalette.TextPrimary,
                        secondaryContentColor = WearPalette.CompletedEmerald,
                    ),
                    label = { Text(strings.languageLabel, maxLines = 1, fontWeight = FontWeight.SemiBold) },
                    secondaryLabel = {
                        Text(
                            text = state.settings.language.nativeLabel,
                            maxLines = 1,
                        )
                    },
                )
            }

            // Wrist orientation
            item {
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("w8_wrist_chip"),
                    onClick = onToggleWrist,
                    colors = ChipDefaults.secondaryChipColors(backgroundColor = WearPalette.SurfaceDark),
                    label = {
                        Text(
                            text = "${strings.wristLabel}: ${strings.wristName(state.wristSide)}",
                            maxLines = 1,
                        )
                    },
                )
            }

            // Crown orientation
            item {
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("w8_crown_chip"),
                    onClick = onToggleCrown,
                    colors = ChipDefaults.secondaryChipColors(backgroundColor = WearPalette.SurfaceDark),
                    label = {
                        Text(
                            text = "${strings.crownLabel}: ${strings.crownName(state.crownOrientation)}",
                            maxLines = 1,
                        )
                    },
                )
            }

            // Hand style (Folded Chest / Folded Navel / Arms at Sides)
            item {
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("w8_hand_style_chip"),
                    onClick = onCycleHandStyle,
                    colors = ChipDefaults.secondaryChipColors(backgroundColor = WearPalette.SurfaceDark),
                    label = { Text(strings.handStyleLabel, maxLines = 1) },
                    secondaryLabel = {
                        Text(
                            text = strings.handStyleName(state.handStyle),
                            color = WearPalette.CyanPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }

            // Stage 1 labeled CSV recorder toggle — gated behind BuildConfig.DEBUG / internal beta (moved from W1 into W8)
            if (state.debugRecorderAvailable) {
                item {
                    val subtitle = if (state.savedRecordingsCount > 0) {
                        "${strings.debugRecorderSub} • ${strings.savedRecordingsPrefix}: ${state.savedRecordingsCount}"
                    } else {
                        strings.debugRecorderSub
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
                                text = strings.debugRecorderTitle,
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
                                    contentDescription = strings.debugRecorderTitle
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

            // Delete all local Watch data (with confirmation)
            item {
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("w8_delete_data_chip"),
                    onClick = { showDeleteConfirm = true },
                    colors = ChipDefaults.secondaryChipColors(
                        backgroundColor = WearPalette.SurfaceDark,
                        contentColor = WearPalette.RecordingRed,
                        secondaryContentColor = WearPalette.TextSecondary,
                    ),
                    label = {
                        Text(
                            text = strings.deleteLocalDataLabel,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = strings.deleteLocalDataSub,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }

            // Concise localized Religious Aid Disclaimer footer
            item {
                Text(
                    text = strings.religiousAidDisclaimer,
                    style = MaterialTheme.typography.caption3,
                    color = WearPalette.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("w8_religious_aid_disclaimer"),
                )
            }
        }
    }
}
