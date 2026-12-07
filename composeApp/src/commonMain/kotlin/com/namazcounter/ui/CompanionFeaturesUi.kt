package com.namazcounter.ui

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.domain.CaptureSource
import com.namazcounter.domain.CorrectionEvent
import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.LiveMirrorPayload
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.PrayerHistoryRecord
import com.namazcounter.domain.Prayers
import com.namazcounter.domain.SessionAuditMetadata
import com.namazcounter.domain.SessionAuditRepository
import com.namazcounter.domain.TrackingMode
import com.namazcounter.platform.FeedbackMode
import com.namazcounter.platform.PhoneFeedbackPreferences
import com.namazcounter.platform.PhoneWatchSyncBridge
import com.namazcounter.platform.PlatformStoreActions
import com.namazcounter.platform.WatchConnectionState
import com.namazcounter.platform.currentTimeMillis
import com.namazcounter.platform.formatHistoryDateTime
import kotlinx.coroutines.delay

internal fun TrackingMode.toCaptureSource(): CaptureSource = when (this) {
    TrackingMode.CAMERA -> CaptureSource.CAMERA
    TrackingMode.POCKET_CHEST -> CaptureSource.POCKET_CHEST
    TrackingMode.POCKET_TROUSER -> CaptureSource.POCKET_TROUSER
    TrackingMode.PRAYER_MAT -> CaptureSource.PRAYER_MAT
}

internal fun captureSourceBadgeLabel(
    audit: SessionAuditMetadata?,
    strings: AppStrings = EnglishStrings,
): String {
    if (audit == null) return strings.sourceCamera
    if (audit.isManualEntry) return strings.sourceManual
    return when (audit.captureSource()) {
        CaptureSource.WATCH_WRIST -> strings.sourceWatch
        CaptureSource.CAMERA -> strings.sourceCamera
        CaptureSource.POCKET_CHEST -> strings.sourceChest
        CaptureSource.POCKET_TROUSER -> strings.sourceTrouser
        CaptureSource.PRAYER_MAT -> strings.sourceMat
    }
}

/**
 * Watch companion card displayed beneath [TrackingModeSelectorBar] when the user selects Watch mode.
 * Shows Watch connection state, Launch on Watch action, Calibration Coach launcher, and a strictly
 * read-only Live Mirror card when the Watch is actively tracking a prayer.
 */
@Composable
fun WatchCompanionCard(
    watchState: WatchConnectionState,
    launchPrayer: Prayer,
    masbuqOffset: Int,
    onRefresh: () -> Unit,
    onLaunchOnWatch: () -> Unit,
    onOpenCalibrationCoach: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val syncedProfile by SessionAuditRepository.syncedCalibrationProfile.collectAsState()
    val auditMap by SessionAuditRepository.metadata.collectAsState()
    val syncedWatchCount = remember(auditMap) {
        auditMap.values.count { it.captureSource() == CaptureSource.WATCH_WRIST }
    }
    val controlsEnabled = watchState.isSupported
    val statusColor = when {
        !watchState.isSupported -> AppTheme.TextSecondary
        watchState.isConnected -> AppTheme.AccentEmerald
        else -> AppTheme.AccentAmber
    }
    val statusLabel = when {
        !watchState.isSupported -> strings.watchIosPhase8
        watchState.isConnected -> strings.watchConnectedPrefix.replace(
            "%1",
            watchState.connectedNodeName ?: strings.modeWatchShort,
        )
        else -> strings.watchOfflineReady
    }
    val displayedStatusMessage = when {
        !watchState.isSupported -> strings.watchSyncIosPlanned
        else -> watchState.lastStatusMessage
    }

    NeoGlassSlab(
        modifier = modifier
            .fillMaxWidth()
            .testTag("watch_companion_card"),
        shape = RoundedCornerShape(22.dp),
        backgroundColor = AppTheme.NeoGlassBackground,
        hasNeonGlow = watchState.isConnected || watchState.liveMirror != null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(statusColor),
                    )
                    Column {
                        Text(
                            text = if (watchState.isSupported) strings.watchTitle else strings.watchCompanionTitle,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = AppTheme.TextPrimary,
                        )
                        Text(
                            text = statusLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("watch_refresh_button")
                        .alpha(if (controlsEnabled) 1f else 0.40f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppTheme.PillBackground)
                        .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(12.dp))
                        .clickable(enabled = controlsEnabled, onClick = onRefresh)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "↻",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (controlsEnabled) AppTheme.ElectricBlueTop else AppTheme.TextSecondary,
                    )
                }
            }

            if (watchState.isSupported) {
                val calibSummary = if (syncedProfile != null) {
                    val wrist = syncedProfile!!.wristSideKey ?: "left"
                    val hand = syncedProfile!!.handStyleKey ?: "folded"
                    strings.settingsSyncedWatchCalibration
                        .replace("%1", wrist)
                        .replace("%2", hand)
                } else {
                    strings.watchNotCalibrated
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = calibSummary,
                        fontSize = 11.sp,
                        color = if (syncedProfile != null) AppTheme.AccentEmerald else AppTheme.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    if (syncedWatchCount > 0) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = strings.watchSyncedSessionsCount.replace("%d", syncedWatchCount.toString()),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppTheme.ElectricBlueTop,
                        )
                    }
                }
                val lastSyncedMs = watchState.lastSyncedAtMs
                if (lastSyncedMs != null && lastSyncedMs > 0L) {
                    val (syncDate, syncTime) = formatHistoryDateTime(lastSyncedMs)
                    Text(
                        text = strings.watchLastSyncedPrefix.replace("%1", "$syncDate • $syncTime"),
                        fontSize = 10.5.sp,
                        color = AppTheme.TextSecondary,
                        modifier = Modifier.testTag("watch_last_synced_text"),
                    )
                }
            }

            if (!displayedStatusMessage.isNullOrBlank()) {
                Text(
                    text = displayedStatusMessage,
                    fontSize = 11.5.sp,
                    color = AppTheme.TextSecondary,
                    lineHeight = 16.sp,
                )
            }

            // Live Read-Only Mirror card (populated via best-effort /rakaat/live_mirror MessageClient)
            val mirror = watchState.liveMirror
            if (mirror != null && mirror.isActive) {
                LiveWatchMirrorBanner(mirror = mirror, watchState = watchState)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("launch_on_watch_button")
                        .alpha(if (controlsEnabled) 1f else 0.42f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.ElectricBlueGradient)
                        .clickable(enabled = controlsEnabled, onClick = onLaunchOnWatch)
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val masbuqTag = if (masbuqOffset > 0) " (+$masbuqOffset)" else ""
                    val localizedPrayerName = strings.getPrayerName(launchPrayer.id, launchPrayer.name)
                    Text(
                        text = strings.watchLaunchPrefix.replace("%1", "$localizedPrayerName$masbuqTag"),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        maxLines = 1,
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("open_calibration_coach_button")
                        .alpha(if (controlsEnabled) 1f else 0.42f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.PillBackground)
                        .border(1.2.dp, AppTheme.ElectricBlueTop.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                        .clickable(enabled = controlsEnabled, onClick = onOpenCalibrationCoach)
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = strings.watchCalibrationCoachButton,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.ElectricBlueTop,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveWatchMirrorBanner(
    mirror: LiveMirrorPayload,
    watchState: WatchConnectionState,
) {
    val strings = LocalAppStrings.current
    val isUncertain = mirror.confidenceKey == CounterConfidence.UNCERTAIN.name
    var nowMs by remember { mutableStateOf(currentTimeMillis()) }
    LaunchedEffect(mirror.isActive) {
        while (mirror.isActive) {
            delay(5_000L)
            nowMs = currentTimeMillis()
        }
    }
    val lastRx = watchState.lastMirrorReceivedAtMs
    val isStale = !watchState.isConnected || (lastRx != null && (nowMs - lastRx) > 15_000L)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("watch_live_mirror_card")
            .clip(RoundedCornerShape(16.dp))
            .background(if (AppTheme.isDark) Color(0xFF071B26) else Color(0xFFE0F2FE))
            .border(
                1.2.dp,
                if (isStale) AppTheme.AccentAmber.copy(alpha = 0.72f) else AppTheme.ElectricBlueTop.copy(alpha = 0.65f),
                RoundedCornerShape(16.dp),
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = strings.watchLiveMirrorHeader,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AppTheme.ElectricBlueTop,
                letterSpacing = 0.9.sp,
            )
            Text(
                text = if (isUncertain) strings.reviewUncertainBadge else strings.reviewConfirmedBadge,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (isUncertain) AppTheme.AccentAmber else AppTheme.AccentEmerald,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.getPrayerName(mirror.prayerName, mirror.prayerName),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.TextPrimary,
                )
                Text(
                    text = strings.watchPosturePrefix.replace("%1", mirror.postureLabel),
                    fontSize = 11.5.sp,
                    color = AppTheme.TextSecondary,
                )
                if (mirror.taraweehSetNumber > 0) {
                    Text(
                        text = strings.taraweehSetBadge
                            .replace("%1", mirror.taraweehSetNumber.toString())
                            .replace("%2", (mirror.taraweehCumulativeRakats + mirror.completedRakats).toString()),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AppTheme.SanctuaryGold,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "${mirror.completedRakats}/${mirror.targetRakats}",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AppTheme.TextPrimary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (dot in 1..2) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(
                                    if (mirror.sajdasInCurrent >= dot) AppTheme.AccentEmerald
                                    else AppTheme.PillBorder,
                                ),
                        )
                    }
                }
            }
        }
        if (isStale) {
            Text(
                text = strings.watchMirrorCountingIndependently,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = AppTheme.AccentAmber,
                lineHeight = 15.sp,
                modifier = Modifier.testTag("watch_mirror_independent_banner"),
            )
        }
    }
}

/**
 * Masbuq (late-joiner) starting offset selector (`+0 / +1 / +2 / +3`) wired directly to
 * [com.namazcounter.domain.PrayerSession.startFrom].
 */
@Composable
fun MasbuqOffsetSelectorRow(
    selectedOffset: Int,
    onSelectOffset: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(AppTheme.NeoGlassBackground)
            .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = strings.masbuqOffsetLabel,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = AppTheme.TextPrimary,
            )
            Text(
                text = if (selectedOffset == 0) {
                    strings.masbuqStartFromFirst
                } else {
                    strings.masbuqJoinedLate.replace("%d", (selectedOffset + 1).toString())
                },
                fontSize = 10.5.sp,
                color = AppTheme.TextSecondary,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (offset in 0..3) {
                val active = selectedOffset == offset
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 42.dp, minHeight = 36.dp)
                        .testTag("picker_masbuq_$offset")
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (active) AppTheme.ElectricBlueTop.copy(alpha = 0.22f)
                            else AppTheme.PillBackground,
                        )
                        .border(
                            width = if (active) 1.4.dp else 1.dp,
                            color = if (active) AppTheme.ElectricBlueTop else AppTheme.PillBorder,
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable { onSelectOffset(offset) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "+$offset",
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                        color = if (active) AppTheme.ElectricBlueTop else AppTheme.TextSecondary,
                    )
                }
            }
        }
    }
}

/**
 * Informational Fiqh note explaining why Funeral Prayer (Janazah) is unsupported.
 */
@Composable
fun JanazahUnsupportedBanner(modifier: Modifier = Modifier) {
    val strings = LocalAppStrings.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("janazah_unsupported_note")
            .clip(RoundedCornerShape(16.dp))
            .background(AppTheme.PillBackground)
            .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(text = "ℹ️", fontSize = 14.sp)
        Text(
            text = strings.janazahUnsupportedNote,
            fontSize = 11.5.sp,
            color = AppTheme.TextSecondary,
            lineHeight = 16.sp,
        )
    }
}

/**
 * Phone Post-Session Review modal with large `>= 48.dp` `[ - ]` / `[ + ]` buttons creating
 * non-destructive [CorrectionEvent]s while preserving the raw detected count.
 */
@Composable
fun PhonePostSessionReviewModal(
    sessionId: String,
    prayerName: String,
    rawCompletedRakats: Int,
    targetRakats: Int,
    confidence: CounterConfidence,
    captureSource: CaptureSource,
    initialAdjustedRakats: Int = rawCompletedRakats,
    initialCorrections: List<CorrectionEvent> = emptyList(),
    taraweehSetNumber: Int = 0,
    taraweehPriorCumulativeRakats: Int = 0,
    onResume: (editedRakats: Int, editedCorrections: List<CorrectionEvent>) -> Unit = { _, _ -> },
    onSave: (finalRakats: Int, corrections: List<CorrectionEvent>) -> Unit,
    onDiscard: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var adjustedRakats by remember(sessionId, initialAdjustedRakats) {
        mutableStateOf(initialAdjustedRakats.coerceIn(0, 20))
    }
    var corrections by remember(sessionId, initialCorrections) {
        mutableStateOf(initialCorrections)
    }

    fun applyDelta(delta: Int) {
        val next = (adjustedRakats + delta).coerceIn(0, 20)
        if (next == adjustedRakats) return
        val ev = CorrectionEvent(
            eventId = "${sessionId}_corr_${corrections.size + 1}_${currentTimeMillis()}",
            sessionId = sessionId,
            timestampMs = currentTimeMillis(),
            deltaRakats = next - adjustedRakats,
            previousCompleted = adjustedRakats,
            newCompleted = next,
            reason = "phone_post_session_review",
        )
        adjustedRakats = next
        corrections = corrections + ev
    }

    ModalOverlayContainer(onDismiss = { onResume(adjustedRakats, corrections) }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .testTag("phone_post_session_review_modal")
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = strings.reviewModalTitle,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AppTheme.TextPrimary,
            )
            Text(
                text = "$prayerName • ${captureSourceBadgeLabel(SessionAuditMetadata(sessionId = sessionId, captureSourceKey = captureSource.storageKey), strings)}",
                fontSize = 12.5.sp,
                color = AppTheme.TextSecondary,
            )

            // Confidence badge
            val isUncertain = confidence == CounterConfidence.UNCERTAIN
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        (if (isUncertain) AppTheme.AccentAmber else AppTheme.AccentEmerald).copy(alpha = 0.16f),
                    )
                    .border(
                        1.dp,
                        if (isUncertain) AppTheme.AccentAmber else AppTheme.AccentEmerald,
                        RoundedCornerShape(12.dp),
                    )
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(
                    text = if (isUncertain) strings.reviewUncertainBadge else strings.reviewConfirmedBadge,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isUncertain) AppTheme.AccentAmber else AppTheme.AccentEmerald,
                )
            }

            if (taraweehSetNumber > 0) {
                val cumulativeTotal = (taraweehPriorCumulativeRakats + adjustedRakats).coerceAtLeast(0)
                Box(
                    modifier = Modifier
                        .testTag("review_taraweeh_cumulative_badge")
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppTheme.SanctuaryGold.copy(alpha = 0.16f))
                        .border(1.dp, AppTheme.SanctuaryGold.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = strings.taraweehSetBadge
                            .replace("%1", taraweehSetNumber.toString())
                            .replace("%2", cumulativeTotal.toString()),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.SanctuaryGold,
                    )
                }
            }

            // Large >= 48dp [ - ]  COUNT / TARGET  [ + ] stepper
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .testTag("review_minus_button")
                        .clip(CircleShape)
                        .background(AppTheme.PillBackground)
                        .border(1.4.dp, AppTheme.PillBorder, CircleShape)
                        .clickable { applyDelta(-1) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "−",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AppTheme.TextPrimary,
                    )
                }

                Column(
                    modifier = Modifier.padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "$adjustedRakats / $targetRakats",
                        fontSize = 36.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AppTheme.TextPrimary,
                    )
                    if (adjustedRakats != rawCompletedRakats || corrections.isNotEmpty()) {
                        Text(
                            text = strings.reviewDetectedEdits
                                .replace("%1", rawCompletedRakats.toString())
                                .replace("%2", corrections.size.toString()),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AppTheme.SanctuaryGold,
                        )
                    } else {
                        Text(
                            text = strings.reviewRawUnchanged,
                            fontSize = 11.sp,
                            color = AppTheme.TextSecondary,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .testTag("review_plus_button")
                        .clip(CircleShape)
                        .background(AppTheme.ElectricBlueTop.copy(alpha = 0.22f))
                        .border(1.4.dp, AppTheme.ElectricBlueTop, CircleShape)
                        .clickable { applyDelta(+1) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "+",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AppTheme.ElectricBlueTop,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("review_discard_button")
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.AccentRose.copy(alpha = 0.14f))
                        .border(1.2.dp, AppTheme.AccentRose.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                        .clickable(onClick = onDiscard),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = strings.reviewDiscard,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.AccentRose,
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1.4f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("review_save_button")
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.ElectricBlueGradient)
                        .clickable { onSave(adjustedRakats, corrections) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = strings.reviewSaveSession,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("review_resume_button")
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppTheme.PillBackground)
                    .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                    .clickable { onResume(adjustedRakats, corrections) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = strings.reviewResumePrayer,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.TextPrimary,
                )
            }
        }
    }
}

/**
 * Lightweight pure Compose Canvas bar chart displaying Daily (last 7 days) or Weekly (last 4 weeks)
 * rakat totals — zero third-party charting dependencies.
 */
@Composable
fun HistoryDailyWeeklyChart(
    records: List<PrayerHistoryRecord>,
    nowMs: Long? = null,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    val layoutDirection = LocalLayoutDirection.current
    var weeklyMode by remember { mutableStateOf(false) }
    val effectiveNowMs = nowMs ?: remember(records) { currentTimeMillis() }

    val buckets = remember(records, weeklyMode, effectiveNowMs, strings) {
        val dayMs = 86_400_000L
        if (!weeklyMode) {
            // Last 7 days (oldest -> today)
            List(7) { offset ->
                val ts = effectiveNowMs - (6 - offset) * dayMs
                val dateLabel = formatHistoryDateTime(ts).first
                val shortLabel = if (offset == 6) {
                    strings.dateToday
                } else {
                    shortChartDayLabel(dateLabel, fallback = "D${offset + 1}")
                }
                val total = records.filter { it.dateLabel == dateLabel }.sumOf { it.completedRakats }
                shortLabel to total
            }
        } else {
            // Last 4 weeks (W-3 -> This Wk)
            val weekMs = 7 * dayMs
            List(4) { idx ->
                val endTs = effectiveNowMs - (3 - idx) * weekMs
                val startTs = endTs - weekMs
                val label = if (idx == 3) {
                    strings.historyThisWeek
                } else {
                    strings.historyWeekAgoShort.replace("%d", (3 - idx).toString())
                }
                val total = records
                    .filter { it.timestampMillis in (startTs + 1)..endTs }
                    .sumOf { it.completedRakats }
                label to total
            }
        }
    }

    val maxVal = (buckets.maxOfOrNull { it.second } ?: 0).coerceAtLeast(4)
    val barColor = AppTheme.ElectricBlueTop
    val trackColor = AppTheme.PillBorder.copy(alpha = 0.35f)

    NeoGlassSlab(
        modifier = modifier
            .fillMaxWidth()
            .testTag("history_chart_card"),
        shape = RoundedCornerShape(20.dp),
        backgroundColor = AppTheme.NeoGlassBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (weeklyMode) strings.historyWeeklyChartTitle else strings.historyDailyChartTitle,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AppTheme.TextPrimary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChartToggleChip(
                        label = strings.historyDailyChip,
                        active = !weeklyMode,
                        testTag = "chart_toggle_daily",
                        onClick = { weeklyMode = false },
                    )
                    ChartToggleChip(
                        label = strings.historyWeeklyChip,
                        active = weeklyMode,
                        testTag = "chart_toggle_weekly",
                        onClick = { weeklyMode = true },
                    )
                }
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp),
            ) {
                val count = buckets.size.coerceAtLeast(1)
                val slotWidth = size.width / count
                val barWidth = (slotWidth * 0.48f).coerceAtMost(28.dp.toPx())
                val radius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                val isRtl = layoutDirection == LayoutDirection.Rtl

                buckets.forEachIndexed { idx, (_, value) ->
                    // Mirror bar horizontal slot in RTL so Canvas aligns with RTL Row labels underneath
                    val visualIdx = if (isRtl) (count - 1 - idx) else idx
                    val left = visualIdx * slotWidth + (slotWidth - barWidth) / 2f
                    drawRoundRect(
                        color = trackColor,
                        topLeft = Offset(left, 0f),
                        size = Size(barWidth, size.height),
                        cornerRadius = radius,
                    )
                    if (value > 0) {
                        val frac = (value.toFloat() / maxVal.toFloat()).coerceIn(0.08f, 1f)
                        val barH = size.height * frac
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(left, size.height - barH),
                            size = Size(barWidth, barH),
                            cornerRadius = radius,
                        )
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                buckets.forEach { (label, value) ->
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = if (value > 0) "$value" else "·",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (value > 0) AppTheme.ElectricBlueTop else AppTheme.TextMuted,
                        )
                        Text(
                            text = label,
                            fontSize = 9.5.sp,
                            color = AppTheme.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Extracts a concise month/day label (e.g. `"Dec 4"` from `"Dec 4, 2026"`) for the 7-day bar chart.
 */
internal fun shortChartDayLabel(dateLabel: String, fallback: String): String {
    val beforeComma = dateLabel.substringBefore(",").trim()
    if (beforeComma.isNotEmpty() && beforeComma.length <= 7) {
        return beforeComma
    }
    val tokens = beforeComma.split(" ").filter { it.isNotBlank() }
    val dayDigits = tokens.firstOrNull { token -> token.all { it.isDigit() } }?.trimStart('0')
    return dayDigits?.takeIf { it.isNotEmpty() } ?: fallback
}

@Composable
private fun ChartToggleChip(
    label: String,
    active: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .testTag(testTag)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) AppTheme.ElectricBlueTop.copy(alpha = 0.2f) else AppTheme.PillBackground)
            .border(1.dp, if (active) AppTheme.ElectricBlueTop else AppTheme.PillBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (active) AppTheme.ElectricBlueTop else AppTheme.TextSecondary,
        )
    }
}

/**
 * Audit trail detail modal opened when tapping any saved History record.
 */
@Composable
fun HistoryDetailAuditModal(
    record: PrayerHistoryRecord,
    audit: SessionAuditMetadata?,
    onEditCount: ((newRakats: Int) -> Unit)? = null,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    var editedRakats by remember(record.id, record.completedRakats) {
        mutableStateOf(record.completedRakats.coerceIn(1, 20))
    }

    ModalOverlayContainer(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .testTag("history_detail_audit_modal")
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = strings.getPrayerName(record.prayerName, record.prayerName),
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AppTheme.TextPrimary,
            )
            Text(
                text = "${strings.getDateLabel(record.dateLabel)} • ${record.timeLabel}",
                fontSize = 12.sp,
                color = AppTheme.TextSecondary,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AuditMetricBox(
                    title = strings.historyDetailFinalCount,
                    value = "${record.completedRakats}/${record.targetRakats}",
                    accent = if (record.reachedTarget) AppTheme.AccentEmerald else AppTheme.ElectricBlueTop,
                    modifier = Modifier.weight(1f),
                )
                AuditMetricBox(
                    title = strings.historyDetailRawDetected,
                    value = "${audit?.rawCompletedRakats ?: record.completedRakats}",
                    accent = AppTheme.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AuditMetricBox(
                    title = strings.historyDetailSource,
                    value = captureSourceBadgeLabel(audit, strings),
                    accent = AppTheme.ElectricBlueTop,
                    modifier = Modifier.weight(1f),
                )
                val conf = audit?.confidence() ?: CounterConfidence.HIGH
                AuditMetricBox(
                    title = strings.historyDetailConfidence,
                    value = if (conf == CounterConfidence.UNCERTAIN) strings.reviewUncertainBadge else strings.reviewConfirmedBadge,
                    accent = if (conf == CounterConfidence.UNCERTAIN) AppTheme.AccentAmber else AppTheme.AccentEmerald,
                    modifier = Modifier.weight(1f),
                )
            }

            if ((audit?.masbuqOffset ?: 0) > 0) {
                Text(
                    text = strings.historyDetailMasbuqOffset.replace("%d", (audit?.masbuqOffset ?: 0).toString()),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AppTheme.SanctuaryGold,
                )
            }

            if ((audit?.taraweehSetNumber ?: 0) > 0) {
                Text(
                    text = strings.taraweehSetBadge
                        .replace("%1", (audit?.taraweehSetNumber ?: 1).toString())
                        .replace("%2", (audit?.taraweehCumulativeRakats ?: record.completedRakats).toString()),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AppTheme.ElectricBlueTop,
                )
            }

            if (onEditCount != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.PillBackground)
                        .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = strings.historyDetailEditCount,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextPrimary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("history_detail_edit_minus")
                                    .clip(CircleShape)
                                    .background(AppTheme.NeoGlassBackground)
                                    .border(1.dp, AppTheme.PillBorder, CircleShape)
                                    .clickable { if (editedRakats > 1) editedRakats-- },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(text = "−", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = AppTheme.TextPrimary)
                            }
                            Text(
                                text = "$editedRakats",
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = AppTheme.ElectricBlueTop,
                            )
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("history_detail_edit_plus")
                                    .clip(CircleShape)
                                    .background(AppTheme.ElectricBlueTop.copy(alpha = 0.2f))
                                    .border(1.dp, AppTheme.ElectricBlueTop, CircleShape)
                                    .clickable { if (editedRakats < 20) editedRakats++ },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(text = "+", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = AppTheme.ElectricBlueTop)
                            }
                        }

                        val hasChanges = editedRakats != record.completedRakats
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("history_detail_save_edit_button")
                                .alpha(if (hasChanges) 1f else 0.45f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppTheme.ElectricBlueGradient)
                                .clickable(enabled = hasChanges) { onEditCount(editedRakats) }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = strings.historyDetailSaveEdit,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                            )
                        }
                    }
                }
            }

            val events = audit?.correctionEvents.orEmpty()
            Text(
                text = strings.historyDetailAuditTitle.replace("%d", events.size.toString()),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = AppTheme.TextPrimary,
            )
            if (events.isEmpty()) {
                Text(
                    text = strings.historyDetailNoEdits,
                    fontSize = 11.5.sp,
                    color = AppTheme.TextSecondary,
                )
            } else {
                events.forEach { ev ->
                    val sign = if (ev.deltaRakats >= 0) "+${ev.deltaRakats}" else "${ev.deltaRakats}"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "$sign (${ev.previousCompleted} → ${ev.newCompleted})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppTheme.SanctuaryGold,
                        )
                        Text(
                            text = ev.reason,
                            fontSize = 11.sp,
                            color = AppTheme.TextSecondary,
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("history_detail_delete_button")
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.AccentRose.copy(alpha = 0.14f))
                        .border(1.dp, AppTheme.AccentRose.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                        .clickable(onClick = onDelete),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = strings.historyDetailDelete,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.AccentRose,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1.4f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("history_detail_close_button")
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.ElectricBlueGradient)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = strings.historyDetailClose,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun AuditMetricBox(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(AppTheme.PillBackground)
            .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(text = title, fontSize = 10.5.sp, color = AppTheme.TextSecondary)
        Text(text = value, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = accent)
    }
}

/**
 * Manual offline prayer entry modal launched from the History tab `[+]` button.
 */
@Composable
fun ManualPrayerEntryModal(
    onSave: (prayer: Prayer, completedRakats: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val choices = remember { Prayers.all }
    var selectedPrayer by remember { mutableStateOf(choices.first()) }
    var completedRakats by remember { mutableStateOf(selectedPrayer.rakats) }

    ModalOverlayContainer(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("manual_prayer_entry_modal")
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = strings.manualEntryTitle,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AppTheme.TextPrimary,
            )

            // Full prayer selector (Fard, Witr, Sunnah, Nafl, Taraweeh)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                choices.chunked(3).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        rowItems.forEach { p ->
                            val active = p.id == selectedPrayer.id
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 44.dp)
                                    .testTag("manual_entry_prayer_${p.id}")
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (active) AppTheme.ElectricBlueTop.copy(alpha = 0.22f)
                                        else AppTheme.PillBackground,
                                    )
                                    .border(
                                        1.dp,
                                        if (active) AppTheme.ElectricBlueTop else AppTheme.PillBorder,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable {
                                        selectedPrayer = p
                                        completedRakats = p.rakats.coerceIn(1, 20)
                                    }
                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = strings.getPrayerName(p.id, p.name),
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    color = if (active) AppTheme.ElectricBlueTop else AppTheme.TextPrimary,
                                    maxLines = 1,
                                )
                            }
                        }
                        repeat(3 - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("manual_entry_minus")
                        .clip(CircleShape)
                        .background(AppTheme.PillBackground)
                        .border(1.2.dp, AppTheme.PillBorder, CircleShape)
                        .clickable { if (completedRakats > 1) completedRakats-- },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "−", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = AppTheme.TextPrimary)
                }
                Text(
                    text = "$completedRakats ${strings.rakatsLabel}",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AppTheme.TextPrimary,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("manual_entry_plus")
                        .clip(CircleShape)
                        .background(AppTheme.ElectricBlueTop.copy(alpha = 0.22f))
                        .border(1.2.dp, AppTheme.ElectricBlueTop, CircleShape)
                        .clickable { if (completedRakats < 20) completedRakats++ },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "+", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = AppTheme.ElectricBlueTop)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.PillBackground)
                        .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = strings.manualEntryCancel, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AppTheme.TextSecondary)
                }
                Box(
                    modifier = Modifier
                        .weight(1.4f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("manual_entry_save")
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.ElectricBlueGradient)
                        .clickable { onSave(selectedPrayer, completedRakats) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = strings.manualEntrySave, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                }
            }
        }
    }
}

private data class CoachStep(
    val title: String,
    val prompt: String,
    val holdSeconds: String,
)

/**
 * Watch & Calibration Audio Coach modal: displays and speaks posture prompts aloud using offline
 * on-device TTS in the active app locale (EN / AR / HI / UR) while Watch screen W6 captures wrist anchors.
 */
@Composable
fun CalibrationCoachModal(
    onOpenOnWatch: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val steps = remember(strings) {
        listOf(
            CoachStep(strings.coachStep1Title, strings.coachStep1Prompt, strings.coachHoldSeconds),
            CoachStep(strings.coachStep2Title, strings.coachStep2Prompt, strings.coachHoldSeconds),
            CoachStep(strings.coachStep3Title, strings.coachStep3Prompt, strings.coachHoldSeconds),
            CoachStep(strings.coachStep4Title, strings.coachStep4Prompt, strings.coachHoldSeconds),
            CoachStep(strings.coachStep5Title, strings.coachStep5Prompt, strings.coachTwoRakats),
        )
    }
    var stepIndex by remember { mutableStateOf(0) }
    var autoSpeak by remember { mutableStateOf(true) }
    val step = steps[stepIndex.coerceIn(0, steps.lastIndex)]

    val currentLangCode = AppLocale.currentLanguage.code

    LaunchedEffect(stepIndex, autoSpeak, currentLangCode) {
        if (autoSpeak) {
            PhoneWatchSyncBridge.speakCoachPrompt(
                text = "${step.title}. ${step.prompt}",
                languageCode = currentLangCode,
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose { PhoneWatchSyncBridge.stopCoachSpeech() }
    }

    ModalOverlayContainer(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .testTag("calibration_coach_modal")
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.coachModalTitle,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AppTheme.TextPrimary,
                )
                Text(
                    text = "${stepIndex + 1}/${steps.size}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.ElectricBlueTop,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(AppTheme.PillBackground)
                    .border(1.2.dp, AppTheme.ElectricBlueTop.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = step.title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AppTheme.ElectricBlueTop,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = step.holdSeconds,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.SanctuaryGold,
                    )
                }
                Text(
                    text = step.prompt,
                    fontSize = 13.sp,
                    color = AppTheme.TextPrimary,
                    lineHeight = 19.sp,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("coach_speak_button")
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppTheme.PillBackground)
                        .border(1.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(12.dp))
                        .clickable {
                            PhoneWatchSyncBridge.speakCoachPrompt(
                                text = "${step.title}. ${step.prompt}",
                                languageCode = currentLangCode,
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = strings.coachSpeakPrompt, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AppTheme.ElectricBlueTop)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("coach_open_watch_w6_button")
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppTheme.PillBackground)
                        .border(1.dp, AppTheme.AccentEmerald, RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenOnWatch),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = strings.coachOpenOnWatch, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AppTheme.AccentEmerald)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = strings.coachAutoSpeak, fontSize = 12.5.sp, color = AppTheme.TextSecondary)
                Switch(checked = autoSpeak, onCheckedChange = { autoSpeak = it })
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.PillBackground)
                        .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                        .clickable {
                            if (stepIndex > 0) stepIndex-- else onDismiss()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (stepIndex > 0) strings.backButton else strings.coachClose,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextPrimary,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1.4f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("coach_next_step_button")
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.ElectricBlueGradient)
                        .clickable {
                            if (stepIndex < steps.lastIndex) stepIndex++ else onDismiss()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (stepIndex < steps.lastIndex) strings.coachNextPosture else strings.settingsDone,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

/**
 * Privacy & Settings modal: Export History (JSON / CSV), 2-step Delete All Local Data,
 * Opt-In Diagnostics toggle (STRICTLY OFF by default), and Religious Aid disclaimer.
 */
@Composable
fun PrivacyAndSettingsModal(
    onOpenLanguageSelector: () -> Unit = {},
    onOpenGuide: () -> Unit = {},
    onDataDeleted: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val chevron = if (LocalAppLanguage.current.isRtl) "‹" else "›"
    var diagnosticsEnabled by remember { mutableStateOf(SessionAuditRepository.isOptInDiagnosticsEnabled()) }
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var confirmDeleteAll by remember { mutableStateOf(false) }
    val syncedProfile by SessionAuditRepository.syncedCalibrationProfile.collectAsState()
    val feedbackMode by PhoneFeedbackPreferences.mode.collectAsState()
    val isUpdateDownloaded by PlatformStoreActions.isUpdateDownloaded.collectAsState()

    ModalOverlayContainer(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .verticalScroll(rememberScrollState())
                .testTag("privacy_settings_modal")
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = strings.settingsTitle,
                fontSize = 19.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AppTheme.TextPrimary,
            )

            // Appearance, Language & Setup Guide section (moved from Home header for a clean Home screen)
            Text(
                text = strings.settingsAppearanceSection,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = AppTheme.TextSecondary,
            )

            // Dark / Light Sanctuary Theme Toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .testTag("settings_theme_toggle_row")
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppTheme.PillBackground)
                    .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                    .clickable { AppTheme.toggleTheme() }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = strings.settingsAppearanceTitle,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextPrimary,
                    )
                    Text(
                        text = if (AppTheme.isDark) strings.settingsThemeDark else strings.settingsThemeLight,
                        fontSize = 11.5.sp,
                        color = AppTheme.TextSecondary,
                    )
                }
                Switch(
                    checked = AppTheme.isDark,
                    onCheckedChange = { AppTheme.toggleTheme() },
                    modifier = Modifier.testTag("settings_theme_switch"),
                )
            }

            // Phone Feedback Mode Selector (Vibrate + Chime / Vibrate Only / Silent)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_feedback_mode_row")
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppTheme.PillBackground)
                    .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = strings.settingsFeedbackModeTitle,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.TextPrimary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val modes = listOf(
                        Triple(FeedbackMode.VIBRATE_AND_CHIME, strings.settingsFeedbackVibrateChime, "settings_feedback_vibrate_chime"),
                        Triple(FeedbackMode.VIBRATE_ONLY, strings.settingsFeedbackVibrateOnly, "settings_feedback_vibrate_only"),
                        Triple(FeedbackMode.SILENT, strings.settingsFeedbackSilent, "settings_feedback_silent"),
                    )
                    modes.forEach { (mode, label, tag) ->
                        val active = feedbackMode == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 40.dp)
                                .testTag(tag)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (active) AppTheme.ElectricBlueTop.copy(alpha = 0.22f)
                                    else AppTheme.NeoGlassBackground,
                                )
                                .border(
                                    width = if (active) 1.3.dp else 1.dp,
                                    color = if (active) AppTheme.ElectricBlueTop else AppTheme.PillBorder,
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .clickable { PhoneFeedbackPreferences.setMode(mode) }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                fontSize = 10.5.sp,
                                fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                                color = if (active) AppTheme.ElectricBlueTop else AppTheme.TextSecondary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Language Selector Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .testTag("settings_language_button")
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppTheme.PillBackground)
                    .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                    .clickable(onClick = onOpenLanguageSelector)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = strings.settingsLanguageTitle,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextPrimary,
                    )
                    Text(
                        text = "English • العربية • हिन्दी • اردو",
                        fontSize = 11.sp,
                        color = AppTheme.TextSecondary,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = AppLocale.currentLanguage.nativeName,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.ElectricBlueTop,
                    )
                    Text(
                        text = chevron,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextSecondary,
                    )
                }
            }

            // Setup Guide / Onboarding Walkthrough Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .testTag("settings_setup_guide_button")
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppTheme.PillBackground)
                    .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                    .clickable(onClick = onOpenGuide)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = strings.settingsSetupGuideTitle,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextPrimary,
                    )
                    Text(
                        text = strings.settingsSetupGuideSubtitle,
                        fontSize = 11.5.sp,
                        color = AppTheme.TextSecondary,
                    )
                }
                Text(
                    text = chevron,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.TextSecondary,
                )
            }

            // Rate App Row (StoreKit 2 AppStore.requestReview on iOS 16+; Play In-App Review on Android)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .testTag("settings_rate_app_button")
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppTheme.PillBackground)
                    .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                    .clickable {
                        PlatformStoreActions.requestInAppReview(userInitiated = true)
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = strings.settingsRateApp,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextPrimary,
                    )
                    Text(
                        text = strings.settingsRateAppSubtitle,
                        fontSize = 11.5.sp,
                        color = AppTheme.TextSecondary,
                    )
                }
                Text(
                    text = chevron,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.TextSecondary,
                )
            }

            // Quiet Flexible Update Ready Pill (Android Play In-App Updates)
            if (isUpdateDownloaded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .testTag("settings_complete_update_button")
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.AccentEmerald.copy(alpha = 0.16f))
                        .border(1.2.dp, AppTheme.AccentEmerald, RoundedCornerShape(14.dp))
                        .clickable { PlatformStoreActions.completeFlexibleUpdate() }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = strings.updateDownloadedPill,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.AccentEmerald,
                    )
                    Text(
                        text = strings.updateRestartAction,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AppTheme.TextPrimary,
                    )
                }
            }

            // iOS Zero-Network Update Check Row (explicit App Store link, zero background HTTP)
            if (PlatformStoreActions.isIosPlatform) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .testTag("settings_check_updates_button")
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.PillBackground)
                        .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                        .clickable {
                            PlatformStoreActions.openStoreForUpdates()
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = strings.settingsCheckAppStoreUpdates,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppTheme.TextPrimary,
                        )
                        Text(
                            text = strings.settingsCheckAppStoreSubtitle,
                            fontSize = 11.5.sp,
                            color = AppTheme.TextSecondary,
                        )
                    }
                    Text(
                        text = chevron,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextSecondary,
                    )
                }
            }

            // Privacy & Offline Guarantee
            Text(
                text = strings.settingsOfflineGuarantee,
                fontSize = 12.sp,
                color = AppTheme.AccentEmerald,
                fontWeight = FontWeight.SemiBold,
            )

            if (syncedProfile != null) {
                val wrist = syncedProfile!!.wristSideKey ?: "left"
                val hand = syncedProfile!!.handStyleKey ?: "folded"
                Text(
                    text = strings.settingsSyncedWatchCalibration
                        .replace("%1", wrist)
                        .replace("%2", hand),
                    fontSize = 11.5.sp,
                    color = AppTheme.TextSecondary,
                )
            }

            // Export History (JSON / CSV) with async background file write & native share sheet
            Text(
                text = strings.settingsExportHistoryTitle,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = AppTheme.TextPrimary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("export_history_json_button")
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppTheme.PillBackground)
                        .border(1.2.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(12.dp))
                        .clickable {
                            val now = currentTimeMillis()
                            val jsonText = SessionAuditRepository.exportHistoryAsJson(now)
                            PhoneWatchSyncBridge.exportTextToLocalFileAsync(
                                filename = "namaz_history_$now.json",
                                content = jsonText,
                                mimeType = "application/json",
                                shareViaSheet = true,
                            ) { savedPath ->
                                exportStatus = if (savedPath != null) {
                                    strings.settingsExportReady
                                        .replace("%1", "JSON")
                                        .replace("%2", jsonText.length.toString())
                                        .replace("%3", savedPath)
                                } else {
                                    strings.settingsExportGenerated
                                        .replace("%1", "JSON")
                                        .replace("%2", jsonText.length.toString())
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = strings.settingsExportJson, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = AppTheme.ElectricBlueTop)
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("export_history_csv_button")
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppTheme.PillBackground)
                        .border(1.2.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(12.dp))
                        .clickable {
                            val now = currentTimeMillis()
                            val csvText = SessionAuditRepository.exportHistoryAsCsv()
                            PhoneWatchSyncBridge.exportTextToLocalFileAsync(
                                filename = "namaz_history_$now.csv",
                                content = csvText,
                                mimeType = "text/csv",
                                shareViaSheet = true,
                            ) { savedPath ->
                                exportStatus = if (savedPath != null) {
                                    strings.settingsExportReady
                                        .replace("%1", "CSV")
                                        .replace("%2", csvText.length.toString())
                                        .replace("%3", savedPath)
                                } else {
                                    strings.settingsExportGenerated
                                        .replace("%1", "CSV")
                                        .replace("%2", csvText.length.toString())
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = strings.settingsExportCsv, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = AppTheme.ElectricBlueTop)
                }
            }
            if (!exportStatus.isNullOrBlank()) {
                Text(
                    text = exportStatus!!,
                    fontSize = 11.sp,
                    color = AppTheme.SanctuaryGold,
                )
            }

            // Opt-In Diagnostics toggle (OFF by default)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppTheme.PillBackground)
                    .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = strings.settingsOptInDiagnosticsTitle,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextPrimary,
                    )
                    Text(
                        text = strings.settingsOptInDiagnosticsDesc,
                        fontSize = 11.sp,
                        color = AppTheme.TextSecondary,
                        lineHeight = 15.sp,
                    )
                }
                Switch(
                    checked = diagnosticsEnabled,
                    onCheckedChange = { enabled ->
                        diagnosticsEnabled = enabled
                        SessionAuditRepository.setOptInDiagnosticsEnabled(enabled)
                    },
                    modifier = Modifier.testTag("opt_in_diagnostics_switch"),
                )
            }

            // Delete All Local Data (2-step)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("delete_all_local_data_button")
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (confirmDeleteAll) AppTheme.AccentRose.copy(alpha = 0.25f)
                        else AppTheme.AccentRose.copy(alpha = 0.12f),
                    )
                    .border(1.2.dp, AppTheme.AccentRose, RoundedCornerShape(14.dp))
                    .clickable {
                        if (confirmDeleteAll) {
                            SessionAuditRepository.clearAllLocalData()
                            PhoneWatchSyncBridge.clearSyncedStateAndFiles()
                            diagnosticsEnabled = false
                            confirmDeleteAll = false
                            exportStatus = strings.settingsDeleteAllDone
                            onDataDeleted()
                        } else {
                            confirmDeleteAll = true
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (confirmDeleteAll) strings.settingsDeleteAllConfirm else strings.settingsDeleteAllData,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AppTheme.AccentRose,
                )
            }

            // Religious Aid Disclaimer
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("religious_aid_disclaimer")
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppTheme.PillBackground)
                    .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = strings.religiousAidTitle,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.SanctuaryGold,
                )
                Text(
                    text = strings.religiousAidDisclaimer,
                    fontSize = 11.sp,
                    color = AppTheme.TextSecondary,
                    lineHeight = 16.sp,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("privacy_settings_close_button")
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppTheme.ElectricBlueGradient)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = strings.settingsDone, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            }
        }
    }
}

@Composable
private fun ModalOverlayContainer(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    BackHandler { onDismiss() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.68f))
            .clickable(onClick = onDismiss)
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        NeoGlassSlab(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(26.dp),
            backgroundColor = if (AppTheme.isDark) Color(0xFF0A1822) else Color(0xFFFAF9F6),
            hasNeonGlow = true,
        ) {
            content()
        }
    }
}
