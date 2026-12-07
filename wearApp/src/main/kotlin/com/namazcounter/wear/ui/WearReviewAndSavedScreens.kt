package com.namazcounter.wear.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import com.namazcounter.domain.CounterConfidence
import com.namazcounter.wear.haptics.WearHapticEngine
import com.namazcounter.wear.session.AccuracyFeedback
import com.namazcounter.wear.session.ReviewDraft
import kotlinx.coroutines.delay

/**
 * W4: Review screen on pure `#000000` OLED canvas.
 * - Large `[ - ]` and `[ + ]` buttons (`>= 48.dp`) emit non-destructive [com.namazcounter.domain.CorrectionEvent]s
 *   without overwriting [ReviewDraft.rawCompletedRakats].
 * - Displays Confirmed / Uncertain badge, `"Accurate? Yes / Adjusted"` chip, and Save / Discard (`>= 48.dp`).
 */
@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun WearReviewScreen(
    draft: ReviewDraft,
    onAdjustRakats: (Int) -> Unit,
    onSetAccuracy: (AccuracyFeedback) -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
) {
    val strings = LocalWearStrings.current
    val context = LocalContext.current
    val listState = rememberScalingLazyListState()
    val focusRequester = rememberActiveFocusRequester()
    var showDiscardConfirm by remember { mutableStateOf(false) }

    val isUncertain = draft.confidence == CounterConfidence.UNCERTAIN || draft.missedSujoodWarnings > 0
    val prayerLabel = strings.prayerName(draft.prayer.id, draft.prayer.name)

    if (showDiscardConfirm) {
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
                    .testTag("w4_discard_confirm_dialog"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Text(
                    text = strings.discardConfirmTitle,
                    style = MaterialTheme.typography.title3,
                    color = WearPalette.WarningAmber,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("w4_discard_confirm_yes"),
                    onClick = {
                        showDiscardConfirm = false
                        onDiscard()
                    },
                    colors = ChipDefaults.primaryChipColors(
                        backgroundColor = WearPalette.RecordingRed,
                        contentColor = WearPalette.TextPrimary,
                    ),
                    label = {
                        Text(
                            text = strings.discardConfirmAction,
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
                        .testTag("w4_discard_confirm_cancel"),
                    onClick = { showDiscardConfirm = false },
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
                .padding(horizontal = 10.dp),
            state = listState,
            autoCentering = AutoCenteringParams(itemIndex = 0),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Header + Confirmed / Uncertain badge
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "$prayerLabel • ${strings.reviewTitle}",
                        style = MaterialTheme.typography.title3,
                        color = WearPalette.CyanPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    StatusBadge(
                        text = if (isUncertain) strings.uncertainBadge else strings.confirmedBadge,
                        background = if (isUncertain) {
                            WearPalette.WarningAmber.copy(alpha = 0.24f)
                        } else {
                            WearPalette.CompletedEmerald.copy(alpha = 0.22f)
                        },
                        contentColor = if (isUncertain) WearPalette.WarningAmber else WearPalette.CompletedEmerald,
                    )
                }
            }

            // Large [ - ]  COUNT  [ + ] stepper (>= 48.dp touch targets)
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = { onAdjustRakats(-1) },
                            modifier = Modifier
                                .size(50.dp)
                                .testTag("w4_minus_button"),
                            colors = ButtonDefaults.secondaryButtonColors(),
                        ) {
                            Text(
                                text = "−",
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        Text(
                            text = strings.ltrToken("${draft.adjustedCompletedRakats}/${draft.targetRakats}"),
                            fontSize = 30.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = WearPalette.TextPrimary,
                            modifier = Modifier.testTag("w4_adjusted_count"),
                        )

                        Button(
                            onClick = { onAdjustRakats(+1) },
                            modifier = Modifier
                                .size(50.dp)
                                .testTag("w4_plus_button"),
                            colors = ButtonDefaults.primaryButtonColors(),
                        ) {
                            Text(
                                text = "+",
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    if (draft.correctionEvents.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        val deltaSign = if (draft.netDelta > 0) "+${draft.netDelta}" else "${draft.netDelta}"
                        Text(
                            text = "${strings.detectedRawPrefix}: ${strings.ltrToken("${draft.rawCompletedRakats}")} ${strings.ltrToken("($deltaSign)")}",
                            style = MaterialTheme.typography.caption3,
                            color = WearPalette.WarningAmber,
                            modifier = Modifier.testTag("w4_raw_delta_text"),
                        )
                    }
                }
            }

            // "Accurate? Yes / Adjusted" chip
            item {
                val isAdjusted = draft.accuracyFeedback == AccuracyFeedback.ADJUSTED || draft.correctionEvents.isNotEmpty()
                val answerLabel = when {
                    isAdjusted -> strings.adjustedLabel
                    draft.accuracyFeedback == AccuracyFeedback.YES_ACCURATE -> strings.yesLabel
                    else -> "${strings.yesLabel} / ${strings.adjustedLabel}"
                }
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("w4_accurate_chip"),
                    onClick = {
                        val next = if (draft.accuracyFeedback == AccuracyFeedback.YES_ACCURATE) {
                            AccuracyFeedback.ADJUSTED
                        } else {
                            AccuracyFeedback.YES_ACCURATE
                        }
                        onSetAccuracy(next)
                    },
                    colors = ChipDefaults.secondaryChipColors(
                        backgroundColor = if (draft.accuracyFeedback == AccuracyFeedback.YES_ACCURATE) {
                            WearPalette.CompletedEmerald.copy(alpha = 0.22f)
                        } else {
                            WearPalette.SurfaceDark
                        },
                        contentColor = WearPalette.TextPrimary,
                        secondaryContentColor = if (isAdjusted) WearPalette.WarningAmber else WearPalette.CompletedEmerald,
                    ),
                    label = {
                        Text(
                            text = strings.accurateQuestion,
                            maxLines = 1,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                    secondaryLabel = {
                        Text(text = answerLabel, maxLines = 1)
                    },
                )
            }

            // Save & Discard actions (>= 48.dp)
            item {
                Chip(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("w4_save_button"),
                    onClick = {
                        WearHapticEngine.vibratePattern(context, WearHapticEngine.savedConfirmWaveform())
                        onSave()
                    },
                    colors = ChipDefaults.primaryChipColors(
                        backgroundColor = WearPalette.CompletedEmerald,
                        contentColor = WearPalette.OledBlack,
                    ),
                    label = {
                        Text(
                            text = strings.saveLabel,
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
                        .testTag("w4_discard_button"),
                    onClick = { showDiscardConfirm = true },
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
 * W5: Saved Confirmation screen (< 1.2s checkmark animation, auto-return to W1 after 1000ms).
 */
@Composable
fun WearSavedConfirmationScreen(
    summary: String,
    onAutoReturn: () -> Unit,
) {
    val strings = LocalWearStrings.current
    var revealCheck by remember { mutableStateOf(false) }
    val sweep by animateFloatAsState(
        targetValue = if (revealCheck) 1f else 0f,
        animationSpec = tween(durationMillis = 360),
        label = "saved_check_sweep",
    )

    val latestOnAutoReturn by rememberUpdatedState(onAutoReturn)
    LaunchedEffect(Unit) {
        revealCheck = true
        delay(1_000L) // Strictly < 1.2s auto-return to W1
        latestOnAutoReturn()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(WearPalette.OledBlack)
            .testTag("w5_saved_screen"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(16.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .size(64.dp)
                    .semantics { contentDescription = strings.savedTitle },
            ) {
                val stroke = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(
                    color = WearPalette.CompletedEmerald.copy(alpha = 0.25f),
                    radius = size.minDimension / 2f,
                )
                drawCircle(
                    color = WearPalette.CompletedEmerald,
                    radius = size.minDimension / 2f - 3.dp.toPx(),
                    style = Stroke(width = 3.dp.toPx()),
                )
                val p1 = Offset(size.width * 0.28f, size.height * 0.52f)
                val p2 = Offset(size.width * 0.44f, size.height * 0.68f)
                val p3 = Offset(size.width * 0.74f, size.height * 0.34f)
                if (sweep > 0f) {
                    val seg1 = (sweep * 2f).coerceIn(0f, 1f)
                    val end1 = Offset(
                        x = p1.x + (p2.x - p1.x) * seg1,
                        y = p1.y + (p2.y - p1.y) * seg1,
                    )
                    drawLine(
                        color = WearPalette.CompletedEmerald,
                        start = p1,
                        end = end1,
                        strokeWidth = stroke.width,
                        cap = StrokeCap.Round,
                    )
                }
                if (sweep > 0.5f) {
                    val seg2 = ((sweep - 0.5f) * 2f).coerceIn(0f, 1f)
                    val end2 = Offset(
                        x = p2.x + (p3.x - p2.x) * seg2,
                        y = p2.y + (p3.y - p2.y) * seg2,
                    )
                    drawLine(
                        color = WearPalette.CompletedEmerald,
                        start = p2,
                        end = end2,
                        strokeWidth = stroke.width,
                        cap = StrokeCap.Round,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = strings.savedTitle,
                style = MaterialTheme.typography.title2,
                color = WearPalette.CompletedEmerald,
                fontWeight = FontWeight.Bold,
            )
            if (summary.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = summary,
                    style = MaterialTheme.typography.caption2,
                    color = WearPalette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
