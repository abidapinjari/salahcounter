package com.namazcounter.wear.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import com.namazcounter.domain.CounterConfidence
import com.namazcounter.wear.haptics.WearHapticEngine
import com.namazcounter.wear.session.WearSessionUiState
import kotlinx.coroutines.delay

/**
 * W3: Active Prayer screen on pure `#000000` OLED canvas.
 *
 * Enforces all Wear OS prayer safety invariants:
 * - [state.ambient]: switches to low-bit dimmed numeral + hollow/dimmed Sujood dots in Always-On ambient mode.
 * - Back button & swipe-to-dismiss are disabled at [WearAppRoot] level while on W3.
 * - Single-tap floor/sleeve touch-lock: prevents accidental mat/sleeve contact from triggering Stop or Next Set.
 *   Requires an explicit 0.6s press-and-hold on the Unlock pill to unlock controls, and single-tap re-locks instantly.
 * - 1.0s press-and-hold Stop pill with continuous visual fill progress before stopping and routing to W4 Review.
 * - Taraweeh "Next Set" checkpoint action when praying Taraweeh.
 */
@Composable
fun WearActivePrayerScreen(
    state: WearSessionUiState,
    onStopPrayer: () -> Unit,
    onTaraweehNextSet: () -> Unit,
) {
    val strings = LocalWearStrings.current
    val context = LocalContext.current

    // Hoisted ABOVE ambient return so entering/exiting Ambient Mode NEVER resets floor/sleeve touch-lock.
    var isTouchLocked by remember(state.activeSessionId) { mutableStateOf(false) }
    var lockWindowElapsed by remember(state.activeSessionId) { mutableStateOf(false) }
    var showLockHint by remember { mutableStateOf(false) }

    LaunchedEffect(state.activeSessionId) {
        delay(3_000L)
        lockWindowElapsed = true
        isTouchLocked = true
    }

    LaunchedEffect(state.ambient.isAmbient) {
        if (!state.ambient.isAmbient && lockWindowElapsed) {
            isTouchLocked = true
        }
    }

    LaunchedEffect(showLockHint) {
        if (showLockHint) {
            delay(1_400L)
            showLockHint = false
        }
    }

    // Pure low-bit OLED Ambient Mode face when watch dims into always-on ambient
    if (state.ambient.isAmbient) {
        WearAmbientPrayerFace(state = state)
        return
    }

    val countColor = when {
        state.confidence == CounterConfidence.UNCERTAIN -> WearPalette.WarningAmber
        state.completedRakats >= state.targetRakats -> WearPalette.CompletedEmerald
        else -> WearPalette.TextPrimary
    }

    val prayerTitle = if (state.isTaraweehSession) {
        "${strings.prayerName(state.activePrayer.id, state.activePrayer.name)} #${state.taraweehSetIndex}"
    } else {
        strings.prayerName(state.activePrayer.id, state.activePrayer.name)
    }

    Scaffold(
        timeText = { TimeText() },
        modifier = Modifier
            .fillMaxSize()
            .background(WearPalette.OledBlack),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WearPalette.OledBlack)
                .pointerInput(isTouchLocked) {
                    detectTapGestures(
                        onTap = {
                            if (isTouchLocked) {
                                // Absorb accidental floor/sleeve single tap cleanly
                                showLockHint = true
                            } else {
                                // Single tap anywhere outside controls re-engages floor/sleeve touch-lock
                                isTouchLocked = true
                            }
                        },
                    )
                }
                .padding(horizontal = 14.dp, vertical = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // Header: Prayer name + optional badges
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = prayerTitle,
                        style = MaterialTheme.typography.title3,
                        color = WearPalette.CyanPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (state.isTaraweehSession) {
                        Text(
                            text = "${strings.taraweehTotalPrefix}: ${state.taraweehCumulativeRakats}",
                            style = MaterialTheme.typography.caption3,
                            color = WearPalette.CompletedEmerald,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.testTag("w3_taraweeh_cumulative_total"),
                        )
                    }
                    if (state.missedSujoodWarnings > 0 && state.settings.missedSujoodWarningEnabled) {
                        StatusBadge(
                            text = strings.missedSujoodBadge,
                            background = WearPalette.WarningAmber.copy(alpha = 0.24f),
                            contentColor = WearPalette.WarningAmber,
                        )
                    } else if (state.confidence == CounterConfidence.UNCERTAIN) {
                        StatusBadge(
                            text = strings.uncertainBadge,
                            background = WearPalette.WarningAmber.copy(alpha = 0.24f),
                            contentColor = WearPalette.WarningAmber,
                        )
                    } else if (state.isActivelyRecordingCsv) {
                        StatusBadge(
                            text = "REC 50Hz",
                            background = WearPalette.RecordingRed.copy(alpha = 0.24f),
                            contentColor = WearPalette.RecordingRed,
                        )
                    }
                }

                // Center: Large high-contrast rakat numeral + 2 Sujood progress dots + posture label
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${state.completedRakats}/${state.targetRakats}",
                        fontSize = 42.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = countColor,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("w3_rakat_counter"),
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Two Sujood dots
                    SujoodDotsRow(
                        sajdasInCurrent = state.sajdasInCurrent,
                        isAmbient = false,
                        description = "${strings.sujoodDotLabel} ${state.sajdasInCurrent}/2",
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = strings.postureLabel(state.currentPosture),
                        style = MaterialTheme.typography.caption2,
                        color = WearPalette.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Bottom controls: Touch-Lock overlay vs Active 1.0s Hold Stop + Taraweeh Next Set
                if (isTouchLocked) {
                    HoldProgressPill(
                        label = if (showLockHint) strings.holdToUnlock else strings.touchLockedHint,
                        holdDurationMs = 600L,
                        fillColor = WearPalette.CyanDeep,
                        trackColor = WearPalette.SurfaceDark,
                        borderColor = WearPalette.CyanPrimary.copy(alpha = 0.55f),
                        textColor = WearPalette.TextPrimary,
                        testTagName = "w3_unlock_pill",
                        onHoldComplete = {
                            isTouchLocked = false
                            WearHapticEngine.vibratePattern(context, WearHapticEngine.calibrationAcceptWaveform())
                        },
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (state.isTaraweehSession) {
                            Chip(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("w3_taraweeh_next_set"),
                                onClick = onTaraweehNextSet,
                                colors = ChipDefaults.primaryChipColors(
                                    backgroundColor = WearPalette.SurfaceElevated,
                                    contentColor = WearPalette.CompletedEmerald,
                                ),
                                label = {
                                    Text(
                                        text = "${strings.nextSet} (#${state.taraweehSetIndex + 1})",
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth(),
                                        maxLines = 1,
                                    )
                                },
                            )
                        }

                        // 1.0s press-and-hold Stop pill (>= 48dp touch target)
                        HoldProgressPill(
                            label = strings.holdToStop,
                            holdDurationMs = 1_000L,
                            fillColor = WearPalette.RecordingRed,
                            trackColor = WearPalette.RecordingRed.copy(alpha = 0.22f),
                            borderColor = WearPalette.RecordingRed,
                            textColor = WearPalette.TextPrimary,
                            testTagName = "w3_hold_stop_pill",
                            onHoldComplete = {
                                WearHapticEngine.vibratePattern(context, WearHapticEngine.stopConfirmWaveform())
                                onStopPrayer()
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Low-bit OLED Always-On Ambient Mode face for W3:
 * pure `#000000` background, dimmed white numeral, hollow/dimmed Sujood dots, zero animations.
 */
@Composable
private fun WearAmbientPrayerFace(state: WearSessionUiState) {
    val ambientDimWhite = Color(0xFFB8C2CC)
    val burnInOffset = if (state.ambient.doBurnInProtection) 2.dp else 0.dp

    Scaffold(
        timeText = { TimeText() },
        modifier = Modifier
            .fillMaxSize()
            .background(WearPalette.OledBlack),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WearPalette.OledBlack)
                .padding(top = burnInOffset)
                .testTag("w3_ambient_face"),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "${state.completedRakats}/${state.targetRakats}",
                    fontSize = 46.sp,
                    fontWeight = FontWeight.Normal,
                    color = ambientDimWhite,
                    textAlign = TextAlign.Center,
                )
                if (state.isTaraweehSession && state.taraweehCumulativeRakats > state.completedRakats) {
                    Text(
                        text = "${LocalWearStrings.current.taraweehTotalPrefix}: ${state.taraweehCumulativeRakats}",
                        style = MaterialTheme.typography.caption3,
                        color = Color(0xFF8C96A0),
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                SujoodDotsRow(
                    sajdasInCurrent = state.sajdasInCurrent,
                    isAmbient = true,
                    description = "Ambient sujood ${state.sajdasInCurrent}/2",
                )
            }
        }
    }
}

@Composable
private fun SujoodDotsRow(
    sajdasInCurrent: Int,
    isAmbient: Boolean,
    description: String,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.semantics { contentDescription = description },
    ) {
        for (dot in 1..2) {
            val filled = sajdasInCurrent >= dot
            val fill = when {
                isAmbient && filled -> Color(0xFFB8C2CC)
                isAmbient -> WearPalette.OledBlack
                filled -> WearPalette.CompletedEmerald
                else -> WearPalette.OledBlack
            }
            val stroke = when {
                isAmbient -> Color(0xFF707B86)
                filled -> WearPalette.CompletedEmerald
                else -> WearPalette.TextSecondary
            }
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(fill)
                    .border(width = 1.5.dp, color = stroke, shape = CircleShape),
            )
        }
    }
}

/**
 * Accessible `>= 48.dp` press-and-hold pill that fills linearly over [holdDurationMs] and fires
 * [onHoldComplete] ONLY if the finger remains down for the entire hold interval.
 */
@Composable
private fun HoldProgressPill(
    label: String,
    holdDurationMs: Long,
    fillColor: Color,
    trackColor: Color,
    borderColor: Color,
    textColor: Color,
    testTagName: String,
    onHoldComplete: () -> Unit,
) {
    var isHolding by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isHolding) {
        if (!isHolding) {
            progress = 0f
            return@LaunchedEffect
        }
        val stepMs = 40L
        var elapsed = 0L
        while (isHolding && elapsed < holdDurationMs) {
            delay(stepMs)
            elapsed += stepMs
            progress = (elapsed.toFloat() / holdDurationMs.toFloat()).coerceIn(0f, 1f)
        }
        if (isHolding && elapsed >= holdDurationMs) {
            isHolding = false
            progress = 0f
            onHoldComplete()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(trackColor)
            .border(1.dp, borderColor, RoundedCornerShape(24.dp))
            .pointerInput(holdDurationMs) {
                detectTapGestures(
                    onPress = {
                        isHolding = true
                        tryAwaitRelease()
                        isHolding = false
                    },
                )
            }
            .testTag(testTagName)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (progress > 0f) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(fillColor),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.button,
            fontWeight = FontWeight.Bold,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun StatusBadge(
    text: String,
    background: Color,
    contentColor: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .padding(horizontal = 8.dp, vertical = 2.dp),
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
