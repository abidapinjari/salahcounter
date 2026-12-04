package com.namazcounter.wear.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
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
import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.CrownOrientation
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.Prayers
import com.namazcounter.domain.WristSide
import com.namazcounter.wear.R
import com.namazcounter.wear.session.WearSessionUiState

@Composable
fun WearAppRoot(
    state: WearSessionUiState,
    onStartPrayer: (Prayer) -> Unit,
    onStopPrayer: () -> Unit,
    onAdjustRakats: (Int) -> Unit,
    onToggleWrist: () -> Unit,
    onToggleCrown: () -> Unit,
    onToggleDebugRecorder: (Boolean) -> Unit,
) {
    NamazWearTheme {
        if (state.isTracking) {
            ActiveWearPrayerScreen(
                state = state,
                onAdjustRakats = onAdjustRakats,
                onStopPrayer = onStopPrayer,
            )
        } else {
            WearLaunchScreen(
                state = state,
                onStartPrayer = onStartPrayer,
                onToggleWrist = onToggleWrist,
                onToggleCrown = onToggleCrown,
                onToggleDebugRecorder = onToggleDebugRecorder,
            )
        }
    }
}

@Composable
private fun WearLaunchScreen(
    state: WearSessionUiState,
    onStartPrayer: (Prayer) -> Unit,
    onToggleWrist: () -> Unit,
    onToggleCrown: () -> Unit,
    onToggleDebugRecorder: (Boolean) -> Unit,
) {
    val listState = rememberScalingLazyListState()
    val launchPrayers = Prayers.all.take(6) // 5 Fard + Witr

    Scaffold(
        timeText = { TimeText() },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) },
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colors.background),
    ) {
        ScalingLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            state = listState,
            autoCentering = AutoCenteringParams(itemIndex = 1),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                ListHeader {
                    Text(
                        text = stringResource(R.string.wear_select_prayer),
                        style = MaterialTheme.typography.title3,
                        color = MaterialTheme.colors.primary,
                    )
                }
            }

            items(launchPrayers, key = { it.id }) { prayer ->
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wear_prayer_${prayer.id}"),
                    onClick = { onStartPrayer(prayer) },
                    colors = ChipDefaults.primaryChipColors(
                        backgroundColor = MaterialTheme.colors.surface,
                        contentColor = MaterialTheme.colors.onSurface,
                        secondaryContentColor = MaterialTheme.colors.primary,
                    ),
                    label = {
                        Text(
                            text = prayer.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = "${prayer.rakats} rakats",
                            maxLines = 1,
                        )
                    },
                )
            }

            // Watch orientation quick toggles (persisted via AppPreferences)
            item {
                val wristText = if (state.wristSide == WristSide.LEFT) {
                    stringResource(R.string.wear_wrist_left)
                } else {
                    stringResource(R.string.wear_wrist_right)
                }
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wear_wrist_toggle"),
                    onClick = onToggleWrist,
                    colors = ChipDefaults.secondaryChipColors(),
                    label = {
                        Text(
                            text = "${stringResource(R.string.wear_wrist_label)}: $wristText",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }

            item {
                val crownText = if (state.crownOrientation == CrownOrientation.CROWN_RIGHT) {
                    stringResource(R.string.wear_crown_right)
                } else {
                    stringResource(R.string.wear_crown_left)
                }
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wear_crown_toggle"),
                    onClick = onToggleCrown,
                    colors = ChipDefaults.secondaryChipColors(),
                    label = {
                        Text(
                            text = "${stringResource(R.string.wear_crown_label)}: $crownText",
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
        }
    }
}

@Composable
private fun ActiveWearPrayerScreen(
    state: WearSessionUiState,
    onAdjustRakats: (Int) -> Unit,
    onStopPrayer: () -> Unit,
) {
    val countColor = when {
        state.confidence == CounterConfidence.UNCERTAIN -> WearPalette.WarningAmber
        state.completedRakats >= state.targetRakats -> WearPalette.CompletedEmerald
        else -> MaterialTheme.colors.onBackground
    }

    Scaffold(
        timeText = { TimeText() },
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colors.background),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                // Prayer header + optional REC / Uncertain status pill
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = state.activePrayer.name,
                        style = MaterialTheme.typography.title3,
                        color = MaterialTheme.colors.primary,
                        maxLines = 1,
                    )
                    if (state.isActivelyRecordingCsv) {
                        StatusPill(
                            text = stringResource(R.string.wear_recording_badge),
                            background = WearPalette.RecordingRed.copy(alpha = 0.22f),
                            contentColor = WearPalette.RecordingRed,
                        )
                    } else if (state.confidence == CounterConfidence.UNCERTAIN) {
                        StatusPill(
                            text = stringResource(R.string.wear_uncertain_badge),
                            background = WearPalette.WarningAmber.copy(alpha = 0.22f),
                            contentColor = WearPalette.WarningAmber,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Big high-contrast rakat readout
                Text(
                    text = stringResource(
                        R.string.wear_rakat_count_format,
                        state.completedRakats,
                        state.targetRakats,
                    ),
                    style = MaterialTheme.typography.display1,
                    fontWeight = FontWeight.Bold,
                    color = countColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("wear_rakat_counter_text"),
                )

                // Current posture + Sajda progress readout
                val postureSummary = if (state.sajdasInCurrent > 0) {
                    "${state.currentPosture.displayName} • S${state.sajdasInCurrent}"
                } else {
                    state.currentPosture.displayName
                }
                Text(
                    text = postureSummary,
                    style = MaterialTheme.typography.caption2,
                    color = MaterialTheme.colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Controls: -1, Stop, +1 (>= 48dp accessible touch targets)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = { onAdjustRakats(-1) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("wear_minus_button"),
                        colors = ButtonDefaults.secondaryButtonColors(),
                    ) {
                        Text(
                            text = stringResource(R.string.wear_adjust_minus),
                            style = MaterialTheme.typography.button,
                        )
                    }

                    Button(
                        onClick = onStopPrayer,
                        modifier = Modifier
                            .size(52.dp)
                            .testTag("wear_stop_button"),
                        colors = ButtonDefaults.buttonColors(
                            backgroundColor = WearPalette.RecordingRed,
                            contentColor = WearPalette.TextPrimary,
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.wear_stop_session),
                            style = MaterialTheme.typography.caption1,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Button(
                        onClick = { onAdjustRakats(+1) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("wear_plus_button"),
                        colors = ButtonDefaults.primaryButtonColors(),
                    ) {
                        Text(
                            text = stringResource(R.string.wear_adjust_plus),
                            style = MaterialTheme.typography.button,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(
    text: String,
    background: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.caption3,
            color = contentColor,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
