package com.namazcounter.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.domain.CameraContextGuard
import com.namazcounter.domain.CameraGuardReason
import com.namazcounter.domain.CameraGuardState
import com.namazcounter.domain.CaptureSource
import com.namazcounter.domain.CorrectionEvent
import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.InAppReviewTracker
import com.namazcounter.platform.PlatformStoreActions
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import com.namazcounter.domain.MatchStatus
import com.namazcounter.domain.MultiPersonTrackState
import com.namazcounter.domain.Phase
import com.namazcounter.domain.PocketDetectionResult
import com.namazcounter.domain.PocketEnclosureDetector
import com.namazcounter.domain.Posture
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.PrayerHistoryRecord
import com.namazcounter.domain.PrayerHistoryRepository
import com.namazcounter.domain.PrayerSession
import com.namazcounter.domain.Prayers
import com.namazcounter.domain.SensorDebugLogBuffer
import com.namazcounter.domain.SensorDebugLogEntry
import com.namazcounter.domain.SensorEngineStatus
import com.namazcounter.domain.SensorFusionPostureClassifier
import com.namazcounter.domain.SensorSnapshot
import com.namazcounter.domain.SessionAuditMetadata
import com.namazcounter.domain.SessionAuditRepository
import com.namazcounter.domain.SessionEvent
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.WorshipperTracker
import com.namazcounter.platform.AppPreferences
import com.namazcounter.platform.CameraPoseView
import com.namazcounter.platform.PhoneWatchSyncBridge
import com.namazcounter.platform.PlatformFeedback
import com.namazcounter.platform.SensorStreamEffect
import com.namazcounter.platform.currentTimeMillis
import com.namazcounter.platform.probeDeviceSensorHealth
import com.namazcounter.platform.updateLockScreenSensorStatus
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private sealed interface AppRoute {
    data object Onboarding : AppRoute
    data object Picker : AppRoute
    data class Session(val prayer: Prayer, val masbuqOffset: Int = 0) : AppRoute
}

@Composable
fun App() {
    CompositionLocalProvider(
        LocalAppLanguage provides AppLocale.currentLanguage,
        LocalAppStrings provides AppLocale.strings,
        LocalLayoutDirection provides (if (AppLocale.currentLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr)
    ) {
        MaterialTheme {
            var onboarded by remember {
                mutableStateOf(AppPreferences.getBoolean(PREF_ONBOARDING_V2_DONE, false))
            }
            var selectedTrackingMode by remember {
                mutableStateOf(
                    TrackingMode.fromStorageKey(
                        AppPreferences.getString("tracking_mode", TrackingMode.CAMERA.storageKey)
                    )
                )
            }
            var selected by remember { mutableStateOf<Prayer?>(null) }
            var selectedMasbuqOffset by remember { mutableStateOf(0) }

            val updateTrackingMode: (TrackingMode) -> Unit = { mode ->
                selectedTrackingMode = mode
                AppPreferences.setString("tracking_mode", mode.storageKey)
            }

            val route = when {
                !onboarded -> AppRoute.Onboarding
                selected == null -> AppRoute.Picker
                else -> AppRoute.Session(selected!!, selectedMasbuqOffset)
            }

            AnimatedContent(
                targetState = route,
                transitionSpec = {
                    val enterSpec = tween<Float>(
                        durationMillis = AppTheme.MotionStandardMs,
                        easing = AppTheme.SubtleEaseInOut
                    )
                    val exitSpec = tween<Float>(
                        durationMillis = AppTheme.MotionFastMs,
                        easing = AppTheme.SubtleEaseInOut
                    )
                    (fadeIn(animationSpec = enterSpec) + scaleIn(initialScale = 0.97f, animationSpec = enterSpec))
                        .togetherWith(fadeOut(animationSpec = exitSpec))
                },
                label = "root_screen_transition"
            ) { currentRoute ->
                when (currentRoute) {
                    AppRoute.Onboarding -> OnboardingScreen {
                        AppPreferences.setBoolean(PREF_ONBOARDING_V2_DONE, true)
                        AppPreferences.setBoolean("has_completed_onboarding", true)
                        onboarded = true
                    }
                    AppRoute.Picker -> PrayerPickerScreen(
                        selectedTrackingMode = selectedTrackingMode,
                        onSelectTrackingMode = updateTrackingMode,
                        onPick = { prayer, masbuq ->
                            selectedMasbuqOffset = masbuq
                            selected = prayer
                        },
                        onOpenTutorial = { onboarded = false }
                    )
                    is AppRoute.Session -> SessionScreen(
                        prayer = currentRoute.prayer,
                        masbuqOffset = currentRoute.masbuqOffset,
                        trackingMode = selectedTrackingMode,
                        onTrackingModeChange = updateTrackingMode,
                        onBack = { selected = null }
                    )
                }
            }
        }
    }
}

private var flexibleUpdateCheckedThisProcess = false

@Composable
private fun PrayerPickerScreen(
    selectedTrackingMode: TrackingMode,
    onSelectTrackingMode: (TrackingMode) -> Unit,
    onPick: (Prayer, Int) -> Unit,
    onOpenTutorial: () -> Unit = {}
) {
    val strings = LocalAppStrings.current
    val watchState by PhoneWatchSyncBridge.state.collectAsState()
    val auditMap by SessionAuditRepository.metadata.collectAsState()
    val isUpdateDownloaded by PlatformStoreActions.isUpdateDownloaded.collectAsState()

    LaunchedEffect(Unit) {
        if (!flexibleUpdateCheckedThisProcess) {
            flexibleUpdateCheckedThisProcess = true
            PlatformStoreActions.checkForFlexibleUpdate()
        }
    }

    var selectedTab by remember { mutableStateOf(0) } // 0 = Fard, 1 = Sunnah & Nafl, 2 = History
    var customRakats by remember { mutableStateOf(2) }
    var masbuqOffset by remember { mutableStateOf(0) }
    var witrRakats by remember {
        mutableStateOf(
            AppPreferences.getString("picker_witr_rakats", "3").toIntOrNull()?.takeIf { it == 1 || it == 3 } ?: 3
        )
    }
    var taraweehSetSize by remember {
        mutableStateOf(
            AppPreferences.getString("picker_taraweeh_set_size", "2").toIntOrNull()?.takeIf { it == 2 || it == 4 } ?: 2
        )
    }
    var isWatchSelected by remember {
        mutableStateOf(
            watchState.isSupported && AppPreferences.getBoolean("picker_watch_selected", false)
        )
    }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showCalibrationCoach by remember { mutableStateOf(false) }
    var showPrivacySettings by remember { mutableStateOf(false) }
    var showManualEntry by remember { mutableStateOf(false) }
    var selectedHistoryRecord by remember { mutableStateOf<PrayerHistoryRecord?>(null) }

    LaunchedEffect(watchState.isSupported) {
        if (!watchState.isSupported && isWatchSelected) {
            isWatchSelected = false
        }
    }

    val launchPrayer: (Prayer) -> Unit = { chosen ->
        val safeMasbuq = masbuqOffset.coerceIn(0, (chosen.rakats - 1).coerceIn(0, 3))
        if (isWatchSelected && watchState.isSupported) {
            PhoneWatchSyncBridge.launchPrayerOnWatch(
                prayerId = chosen.id,
                prayerName = chosen.name,
                targetRakats = chosen.rakats,
                masbuqOffset = safeMasbuq,
            )
        } else {
            onPick(chosen, safeMasbuq)
        }
    }

    // Hardware sensor health probe & optional live diagnostics preview right on the Picker screen
    val initialSensorHealth = remember { probeDeviceSensorHealth() }
    var showPickerSensorDebug by remember { mutableStateOf(false) }
    var pickerSnapshot by remember { mutableStateOf<SensorSnapshot?>(null) }
    val pickerPocketDetector = remember { PocketEnclosureDetector() }
    var pickerPocketResult by remember { mutableStateOf(PocketDetectionResult()) }
    val pickerLogBuffer = remember { SensorDebugLogBuffer(maxEntries = 40) }
    var pickerLogs by remember { mutableStateOf<List<SensorDebugLogEntry>>(emptyList()) }
    var pickerLastPocket by remember { mutableStateOf(false) }

    SensorStreamEffect(
        enabled = showPickerSensorDebug,
        keepAliveWhenLocked = false,
        onSample = { snap ->
            pickerSnapshot = snap
            val pocket = pickerPocketDetector.evaluate(snap)
            pickerPocketResult = pocket
            if (pocket.isInPocket != pickerLastPocket) {
                pickerLastPocket = pocket.isInPocket
                pickerLogs = pickerLogBuffer.add("POCKET", pocket.summary, snap.timestampMs)
            }
        }
    )

    val anyModalOpen = showLanguageDialog || showPickerSensorDebug || showCalibrationCoach ||
        showPrivacySettings || showManualEntry || selectedHistoryRecord != null
    if (showLanguageDialog) {
        BackHandler { showLanguageDialog = false }
        LanguageSelectorDialog(onDismiss = { showLanguageDialog = false })
    } else if (!anyModalOpen && selectedTab != 0) {
        BackHandler { selectedTab = 0 }
    }

    val fardPrayers = remember {
        Prayers.all.filter { it.detail.contains("Fard", ignoreCase = true) }
    }
    val otherPrayers = remember {
        Prayers.all.filterNot { it.detail.contains("Fard", ignoreCase = true) }
    }
    val historyRecords by PrayerHistoryRepository.history.collectAsState()
    val historySummary = remember(historyRecords) { PrayerHistoryRepository.summary(historyRecords) }
    var confirmClearHistory by remember(selectedTab) { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
    NeoTactileBackground {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            // Clean Executive Brand Header (Theme, Language & Setup Guide live inside Settings)
            SmoothEntrance(
                delayMillis = 0,
                durationMillis = AppTheme.MotionStandardMs,
                initialOffsetY = 10.dp
            ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left Brand Emblem & Title
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    NeoConcentricRing(
                        modifier = Modifier.size(44.dp),
                        progress = 0.85f
                    ) {
                        Text(
                            text = "ن",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppTheme.ElectricBlueTop
                        )
                    }

                    Spacer(Modifier.width(12.dp))

                    Column {
                        Text(
                            text = strings.appName,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = AppTheme.TextPrimary,
                            letterSpacing = (-0.5).sp
                        )
                        Text(
                            text = strings.appSubtitle,
                            fontSize = 12.sp,
                            color = AppTheme.TextSecondary
                        )
                    }
                }

                // Single Refined Settings Trigger (>= 48dp touch target)
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("picker_privacy_settings_button")
                        .semantics { contentDescription = "Settings" }
                        .clip(RoundedCornerShape(16.dp))
                        .background(AppTheme.PillBackground)
                        .border(1.2.dp, AppTheme.PillBorder, RoundedCornerShape(16.dp))
                        .clickable { showPrivacySettings = true },
                    contentAlignment = Alignment.Center
                ) {
                    SettingsGearIcon(
                        color = AppTheme.TextPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            }

            if (isUpdateDownloaded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("picker_update_ready_pill")
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.AccentEmerald.copy(alpha = 0.16f))
                        .border(1.2.dp, AppTheme.AccentEmerald, RoundedCornerShape(14.dp))
                        .clickable { PlatformStoreActions.completeFlexibleUpdate() }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = strings.updateDownloadedPill,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.AccentEmerald,
                    )
                    Text(
                        text = strings.updateRestartAction,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AppTheme.TextPrimary,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Tactile Segmented Tabs: Fard, Sunnah, History
            SmoothEntrance(
                delayMillis = 45,
                durationMillis = AppTheme.MotionStandardMs,
                initialOffsetY = 10.dp
            ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Tab 0: Fard
                NeoTactileButton(
                    text = strings.fardTab,
                    onClick = { selectedTab = 0 },
                    isActive = selectedTab == 0,
                    height = 42.dp,
                    modifier = Modifier.weight(1f)
                )

                // Tab 1: Sunnah & Nafl
                NeoTactileButton(
                    text = strings.sunnahTab,
                    onClick = { selectedTab = 1 },
                    isActive = selectedTab == 1,
                    height = 42.dp,
                    modifier = Modifier.weight(1f)
                )

                // Tab 2: History (Tracked Rakats)
                NeoTactileButton(
                    text = strings.historyTab,
                    onClick = { selectedTab = 2 },
                    isActive = selectedTab == 2,
                    height = 42.dp,
                    modifier = Modifier.weight(1f)
                )
            }
            }

            Spacer(Modifier.height(14.dp))

            val rtlSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
            AnimatedContent(
                targetState = selectedTab,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                transitionSpec = {
                    val forward = targetState > initialState
                    val slideDir = (if (forward) 1 else -1) * rtlSign
                    val fadeEnter = fadeIn(
                        animationSpec = tween(
                            durationMillis = AppTheme.MotionStandardMs,
                            easing = AppTheme.SubtleEaseInOut
                        )
                    )
                    val slideEnter = slideInHorizontally(
                        animationSpec = tween(
                            durationMillis = AppTheme.MotionStandardMs,
                            easing = AppTheme.SubtleEaseInOut
                        )
                    ) { fullWidth -> slideDir * (fullWidth / 14) }
                    val fadeExit = fadeOut(
                        animationSpec = tween(
                            durationMillis = AppTheme.MotionFastMs,
                            easing = AppTheme.SubtleEaseInOut
                        )
                    )
                    val slideExit = slideOutHorizontally(
                        animationSpec = tween(
                            durationMillis = AppTheme.MotionFastMs,
                            easing = AppTheme.SubtleEaseInOut
                        )
                    ) { fullWidth -> -slideDir * (fullWidth / 14) }
                    (fadeEnter + slideEnter).togetherWith(fadeExit + slideExit)
                },
                label = "picker_tab_transition"
            ) { tab ->
            Column(modifier = Modifier.fillMaxSize()) {
            if (tab == 2) {
                // PRAYER HISTORY & SESSION SUMMARY VIEW (unified LazyColumn so landscape/short viewports scroll smoothly)
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 6.dp)
                ) {
                    item(key = "history_summary_slab") {
                        SmoothEntrance(
                            delayMillis = 40,
                            durationMillis = AppTheme.MotionStandardMs,
                            initialOffsetY = 10.dp
                        ) {
                        NeoGlassSlab(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(26.dp),
                            backgroundColor = AppTheme.NeoGlassBackground,
                            hasNeonGlow = true
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(AppTheme.ElectricBlueTop)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = strings.savedPrayerHistory,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = AppTheme.ElectricBlueTop,
                                                letterSpacing = 1.sp
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(top = 2.dp)
                                        ) {
                                            AnimatedRakatCount(count = historySummary.totalRakats) { total ->
                                                Text(
                                                    text = "$total",
                                                    fontSize = 24.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = AppTheme.TextPrimary
                                                )
                                            }
                                            Text(
                                                text = " ${strings.rakatsPrayedSuffix}",
                                                fontSize = 20.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = AppTheme.TextPrimary
                                            )
                                        }
                                        Text(
                                            text = strings.historySubtitle,
                                            fontSize = 12.sp,
                                            color = AppTheme.TextSecondary
                                        )
                                    }

                                    NeoConcentricRing(
                                        modifier = Modifier.size(50.dp),
                                        progress = if (historySummary.totalSessions > 0) 1.0f else 0.35f
                                    ) {
                                        Text(
                                            text = if (historySummary.totalSessions > 0) "✓" else "0",
                                            color = AppTheme.ElectricBlueTop,
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                // 3-Column Session History Summary Breakdown
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    SummaryStatTile(
                                        label = strings.historySessionsStat,
                                        value = historySummary.totalSessions,
                                        accentColor = AppTheme.ElectricBlueTop,
                                        modifier = Modifier.weight(1f)
                                    )
                                    SummaryStatTile(
                                        label = strings.historyTodayStat,
                                        value = historySummary.todayRakats,
                                        accentColor = AppTheme.SanctuaryGold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    SummaryStatTile(
                                        label = strings.historyCompletedStat,
                                        value = historySummary.completedTargetSessions,
                                        accentColor = AppTheme.AccentEmerald,
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (historyRecords.isNotEmpty()) {
                                        val avgTenths = (historySummary.averageRakatsPerSession * 10f).roundToInt()
                                        val avgText = if (avgTenths % 10 == 0) {
                                            "${avgTenths / 10}"
                                        } else {
                                            "${avgTenths / 10}.${avgTenths % 10}"
                                        }
                                        Text(
                                            text = strings.historyAvgPerSession
                                                .replace("%1", avgText)
                                                .replace("%2", strings.rakatsLabel),
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = AppTheme.TextSecondary
                                        )
                                    } else {
                                        Text(
                                            text = strings.historyOfflineLog,
                                            fontSize = 11.5.sp,
                                            color = AppTheme.TextSecondary
                                        )
                                    }

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                                .testTag("history_manual_add_button")
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(AppTheme.ElectricBlueTop.copy(alpha = 0.18f))
                                                .border(1.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(12.dp))
                                                .clickable { showManualEntry = true }
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = strings.historyLogButton,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = AppTheme.ElectricBlueTop
                                            )
                                        }

                                        if (historyRecords.isNotEmpty()) {
                                            Box(
                                                modifier = Modifier
                                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                                    .testTag("history_clear_all_button")
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(
                                                        if (confirmClearHistory) AppTheme.AccentRose.copy(alpha = 0.22f) else AppTheme.PillBackground
                                                    )
                                                    .border(
                                                        1.dp,
                                                        if (confirmClearHistory) AppTheme.AccentRose else AppTheme.PillBorder,
                                                        RoundedCornerShape(12.dp)
                                                    )
                                                    .clickable {
                                                        if (confirmClearHistory) {
                                                            SessionAuditRepository.clearHistoryOnly()
                                                            confirmClearHistory = false
                                                        } else {
                                                            confirmClearHistory = true
                                                        }
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = if (confirmClearHistory) strings.historyConfirmClear else strings.historyClearAll,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (confirmClearHistory) AppTheme.AccentRose else AppTheme.TextSecondary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        }
                    }

                    // Lightweight Compose Canvas Daily (7d) / Weekly (4w) Chart
                    item(key = "history_daily_weekly_chart") {
                        HistoryDailyWeeklyChart(records = historyRecords)
                    }

                    if (historyRecords.isEmpty()) {
                        item(key = "history_empty_card") {
                            NeoGlassSlab(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(24.dp),
                                backgroundColor = AppTheme.NeoGlassBackground
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(text = "🤲", fontSize = 38.sp)
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = strings.historyTab,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 17.sp,
                                        color = AppTheme.TextPrimary
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = strings.historyEmptyMessage,
                                        fontSize = 13.sp,
                                        color = AppTheme.TextSecondary,
                                        textAlign = TextAlign.Center,
                                        lineHeight = 18.sp
                                    )
                                }
                            }
                        }
                    } else {
                        // Chronological Prayer History List
                        itemsIndexed(historyRecords, key = { _, rec -> rec.id }) { index, rec ->
                            SmoothEntrance(
                                delayMillis = (index.coerceAtMost(5)) * 35,
                                durationMillis = AppTheme.MotionStandardMs,
                                initialOffsetY = 10.dp
                            ) {
                            val audit = auditMap[rec.id]
                            NeoGlassSlab(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("history_record_${rec.id}"),
                                shape = RoundedCornerShape(20.dp),
                                backgroundColor = AppTheme.NeoGlassBackground,
                                onClick = { selectedHistoryRecord = rec }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        PrayerMonogramBadge(
                                            displayName = strings.getPrayerName(rec.prayerName, rec.prayerName),
                                            language = AppLocale.currentLanguage,
                                        )

                                        Spacer(Modifier.width(12.dp))

                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = strings.getPrayerName(rec.prayerName, rec.prayerName),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 15.5.sp,
                                                color = AppTheme.TextPrimary
                                            )
                                            Text(
                                                text = "${strings.getDateLabel(rec.dateLabel)} • ${rec.timeLabel}",
                                                fontSize = 11.5.sp,
                                                color = AppTheme.TextSecondary
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = captureSourceBadgeLabel(audit, strings),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = AppTheme.ElectricBlueTop
                                                )
                                                val conf = audit?.confidence() ?: CounterConfidence.HIGH
                                                if (conf == CounterConfidence.UNCERTAIN) {
                                                    Text(
                                                        text = strings.historyBadgeUncertain,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = AppTheme.AccentAmber
                                                    )
                                                } else if ((audit?.correctionEvents?.size ?: 0) > 0) {
                                                    Text(
                                                        text = strings.historyBadgeAdjusted,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = AppTheme.SanctuaryGold
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(horizontalAlignment = Alignment.End) {
                                            val badgeColor = if (rec.reachedTarget) AppTheme.AccentEmerald else Color(0xFF38BDF8)
                                            val suffix = if (rec.reachedTarget) " ✓" else ""
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(AppTheme.PillBackground)
                                                    .border(1.2.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                            ) {
                                                Text(
                                                    text = "${rec.completedRakats}/${rec.targetRakats} ${strings.rakatsLabel.uppercase()}$suffix",
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 11.sp,
                                                    color = badgeColor,
                                                    letterSpacing = 0.4.sp
                                                )
                                            }

                                            if (rec.missedRukuCount > 0) {
                                                Text(
                                                    text = strings.sujudSahwNoted,
                                                    fontSize = 10.sp,
                                                    color = AppTheme.AccentRose,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.padding(top = 2.dp)
                                                )
                                            }
                                        }

                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .clickable {
                                                    SessionAuditRepository.deleteSessionWithTombstone(rec.id)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .clip(CircleShape)
                                                    .background(AppTheme.PillBackground)
                                                    .border(1.dp, AppTheme.PillBorder, CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "✕",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = AppTheme.TextSecondary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                }
            } else {
                // Unified LazyColumn for Fard / Sunnah tabs so landscape & compact viewports never clip the prayer list
                val tabList = if (tab == 0) fardPrayers else otherPrayers
                val rawHero = tabList.firstOrNull() ?: Prayers.all.first()
                val heroPrayer = when (rawHero.id) {
                    "witr" -> rawHero.copy(
                        rakats = witrRakats,
                        detail = strings.witrDetailDynamic.replace("%d", witrRakats.toString()),
                    )
                    "taraweeh" -> rawHero.copy(
                        rakats = taraweehSetSize,
                        detail = strings.taraweehDetailDynamic.replace("%d", taraweehSetSize.toString()),
                    )
                    else -> rawHero
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 6.dp)
                ) {
                    item(key = "picker_tracking_mode") {
                        SmoothEntrance(
                            delayMillis = 25,
                            durationMillis = AppTheme.MotionStandardMs,
                            initialOffsetY = 8.dp
                        ) {
                            TrackingModeSelectorBar(
                                selectedMode = selectedTrackingMode,
                                onSelect = { mode ->
                                    isWatchSelected = false
                                    AppPreferences.setBoolean("picker_watch_selected", false)
                                    onSelectTrackingMode(mode)
                                },
                                sensorHealth = pickerSnapshot?.health ?: initialSensorHealth,
                                onInspectSensors = { showPickerSensorDebug = true },
                                isWatchSelected = isWatchSelected,
                                onSelectWatch = {
                                    isWatchSelected = true
                                    AppPreferences.setBoolean("picker_watch_selected", true)
                                    PhoneWatchSyncBridge.refreshConnection()
                                }
                            )
                        }
                    }

                    item(key = "picker_masbuq_offset") {
                        // Masbuq Starting Offset (+0/+1/+2/+3) wired to PrayerSession.startFrom(n) & Watch launch
                        MasbuqOffsetSelectorRow(
                            selectedOffset = masbuqOffset,
                            onSelectOffset = { masbuqOffset = it }
                        )
                    }

                    item(key = "picker_hero_or_watch") {
                        if (isWatchSelected) {
                            WatchCompanionCard(
                                watchState = watchState,
                                launchPrayer = heroPrayer,
                                masbuqOffset = masbuqOffset,
                                onRefresh = { PhoneWatchSyncBridge.refreshConnection() },
                                onLaunchOnWatch = { launchPrayer(heroPrayer) },
                                onOpenCalibrationCoach = {
                                    showCalibrationCoach = true
                                    PhoneWatchSyncBridge.openWatchCalibrationCoach()
                                }
                            )
                        } else {
                            // Hero "Quick Start Upcoming Prayer" Frosted Glass Slab
                            SmoothEntrance(
                                delayMillis = 45,
                                durationMillis = AppTheme.MotionStandardMs,
                                initialOffsetY = 10.dp
                            ) {
                                NeoGlassSlab(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(26.dp),
                                    backgroundColor = AppTheme.NeoGlassBackground,
                                    hasNeonGlow = true,
                                    onClick = { launchPrayer(heroPrayer) }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 18.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(AppTheme.ElectricBlueTop)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = strings.quickStart,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = AppTheme.ElectricBlueTop,
                                                    letterSpacing = 1.sp
                                                )
                                            }
                                            Text(
                                                text = strings.getPrayerName(heroPrayer.id, heroPrayer.name),
                                                fontSize = 24.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = AppTheme.TextPrimary,
                                                modifier = Modifier.padding(top = 2.dp)
                                            )
                                            val heroDetail = if (heroPrayer.id == "witr" || heroPrayer.id == "taraweeh") {
                                                heroPrayer.detail
                                            } else {
                                                strings.getPrayerDetail(heroPrayer.id, heroPrayer.detail)
                                            }
                                            Text(
                                                text = "${heroPrayer.rakats} ${strings.rakatsLabel} • $heroDetail",
                                                fontSize = 12.5.sp,
                                                color = AppTheme.TextSecondary
                                            )
                                        }

                                        NeoTactileButton(
                                            text = strings.begin,
                                            onClick = { launchPrayer(heroPrayer) },
                                            isActive = true,
                                            height = 42.dp,
                                            horizontalPadding = 12.dp,
                                            modifier = Modifier.wrapContentWidth().defaultMinSize(minWidth = 100.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (historySummary.totalSessions > 0) {
                        item(key = "picker_history_bar") {
                            val chevron = if (LocalLayoutDirection.current == LayoutDirection.Rtl) "‹" else "›"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(AppTheme.PillBackground)
                                    .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(16.dp))
                                    .clickable { selectedTab = 2 }
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(AppTheme.AccentEmerald)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "${historySummary.totalRakats} ${strings.rakatsPrayedSuffix} • ${historySummary.totalSessions} ${strings.historySessionsStat}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AppTheme.TextPrimary
                                    )
                                }
                                Text(
                                    text = "${strings.historyTab} $chevron",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AppTheme.ElectricBlueTop
                                )
                            }
                        }
                    }

                    itemsIndexed(tabList, key = { _, p -> p.id }) { index, p ->
                        val effectivePrayer = when (p.id) {
                            "witr" -> p.copy(
                                rakats = witrRakats,
                                detail = strings.witrDetailDynamic.replace("%d", witrRakats.toString()),
                            )
                            "taraweeh" -> p.copy(
                                rakats = taraweehSetSize,
                                detail = strings.taraweehDetailDynamic.replace("%d", taraweehSetSize.toString()),
                            )
                            else -> p
                        }
                        SmoothEntrance(
                            delayMillis = 60 + (index.coerceAtMost(5)) * 35,
                            durationMillis = AppTheme.MotionStandardMs,
                            initialOffsetY = 12.dp
                        ) {
                        NeoGlassSlab(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            backgroundColor = AppTheme.NeoGlassBackground,
                            hasNeonGlow = true,
                            onClick = { launchPrayer(effectivePrayer) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PrayerMonogramBadge(
                                    displayName = strings.getPrayerName(p.id, p.name),
                                    language = AppLocale.currentLanguage,
                                )

                                Spacer(Modifier.width(14.dp))

                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = strings.getPrayerName(p.id, p.name),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.5.sp,
                                        color = AppTheme.TextPrimary
                                    )
                                    val detailStr = if (p.id == "witr" || p.id == "taraweeh") {
                                        effectivePrayer.detail
                                    } else {
                                        strings.getPrayerDetail(p.id, p.detail)
                                    }
                                    if (detailStr.isNotEmpty()) {
                                        Text(
                                            text = detailStr,
                                            fontSize = 12.sp,
                                            color = AppTheme.TextSecondary
                                        )
                                    }
                                }

                                if (p.id == "witr" || p.id == "taraweeh") {
                                    val options = if (p.id == "witr") listOf(1, 3) else listOf(2, 4)
                                    val currentVal = if (p.id == "witr") witrRakats else taraweehSetSize
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        options.forEach { opt ->
                                            val active = opt == currentVal
                                            Box(
                                                modifier = Modifier
                                                    .testTag("picker_${p.id}_$opt")
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(
                                                        if (active) AppTheme.ElectricBlueTop.copy(alpha = 0.22f)
                                                        else AppTheme.PillBackground
                                                    )
                                                    .border(
                                                        1.2.dp,
                                                        if (active) AppTheme.ElectricBlueTop else AppTheme.PillBorder,
                                                        RoundedCornerShape(10.dp)
                                                    )
                                                    .clickable {
                                                        if (p.id == "witr") {
                                                            witrRakats = opt
                                                            AppPreferences.setString("picker_witr_rakats", opt.toString())
                                                        } else {
                                                            taraweehSetSize = opt
                                                            AppPreferences.setString("picker_taraweeh_set_size", opt.toString())
                                                        }
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                            ) {
                                                Text(
                                                    text = if (p.id == "taraweeh") {
                                                        strings.pickerTaraweehSetPill.replace("%d", opt.toString())
                                                    } else {
                                                        "$opt${strings.pickerRakatUnitShort}"
                                                    },
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 11.5.sp,
                                                    color = if (active) AppTheme.ElectricBlueTop else AppTheme.TextSecondary
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(AppTheme.PillBackground)
                                            .border(1.2.dp, AppTheme.PillBorder, RoundedCornerShape(12.dp))
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = "${effectivePrayer.rakats} ${strings.rakatsLabel.uppercase()}",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            color = Color(0xFF38BDF8),
                                            letterSpacing = 0.5.sp
                                        )
                                    }
                                }
                            }
                        }
                        }
                    }

                    item(key = "janazah_note") {
                        JanazahUnsupportedBanner()
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Custom Session Dock
                SmoothEntrance(
                    delayMillis = 110,
                    durationMillis = AppTheme.MotionStandardMs,
                    initialOffsetY = 12.dp
                ) {
                NeoDock(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    backgroundColor = AppTheme.NeoDockBackground
                ) {
                    Column(Modifier.weight(1f).padding(start = 6.dp)) {
                        Text(
                            text = strings.customSession,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AppTheme.TextSecondary
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AnimatedRakatCount(count = customRakats) { animatedCount ->
                                Text(
                                    text = "$animatedCount",
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = AppTheme.ElectricBlueTop
                                )
                            }
                            Text(
                                text = " ${strings.rakatsLabel}",
                                fontSize = 19.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = AppTheme.ElectricBlueTop
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        NeoTactileIconButton(
                            onClick = { if (customRakats > 1) customRakats-- },
                            modifier = Modifier.size(38.dp),
                            isElectric = false
                        ) {
                            Text(
                                text = "−",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.TextPrimary
                            )
                        }

                        NeoTactileIconButton(
                            onClick = { if (customRakats < 20) customRakats++ },
                            modifier = Modifier.size(38.dp),
                            isElectric = false
                        ) {
                            Text(
                                text = "+",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.TextPrimary
                            )
                        }

                        Spacer(Modifier.width(2.dp))

                        NeoTactileButton(
                            text = if (isWatchSelected) "⌚ ${strings.start}" else strings.start,
                            onClick = { launchPrayer(Prayers.custom(customRakats)) },
                            isActive = true,
                            height = 38.dp,
                            horizontalPadding = 12.dp,
                            modifier = Modifier.wrapContentWidth().defaultMinSize(minWidth = 84.dp)
                        )
                    }
                }
                }
            }
            }
            }
        }
        }
    }

    AnimatedVisibility(
        visible = showPickerSensorDebug,
        enter = fadeIn(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)),
        exit = fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut))
    ) {
        SensorDebugOverlay(
            mode = selectedTrackingMode,
            snapshot = pickerSnapshot,
            health = pickerSnapshot?.health ?: initialSensorHealth,
            status = null,
            guardState = null,
            pocketDetection = pickerPocketResult,
            posture = Posture.UNKNOWN,
            logs = pickerLogs,
            onClearLogs = { pickerLogs = pickerLogBuffer.clear() },
            onClose = { showPickerSensorDebug = false }
        )
    }

    if (showCalibrationCoach) {
        CalibrationCoachModal(
            onOpenOnWatch = { PhoneWatchSyncBridge.openWatchCalibrationCoach() },
            onDismiss = { showCalibrationCoach = false }
        )
    }

    if (showPrivacySettings) {
        PrivacyAndSettingsModal(
            onOpenLanguageSelector = {
                showPrivacySettings = false
                showLanguageDialog = true
            },
            onOpenGuide = {
                showPrivacySettings = false
                onOpenTutorial()
            },
            onDataDeleted = { selectedHistoryRecord = null },
            onDismiss = { showPrivacySettings = false }
        )
    }

    if (showManualEntry) {
        ManualPrayerEntryModal(
            onSave = { prayer, completed ->
                val now = currentTimeMillis()
                val manualId = "manual_${now}_${prayer.id}"
                PrayerHistoryRepository.upsertSession(
                    sessionId = manualId,
                    prayerName = prayer.name,
                    completedRakats = completed,
                    targetRakats = prayer.rakats,
                    missedRukuCount = 0,
                    timestampMillis = now
                )
                SessionAuditRepository.upsertAudit(
                    SessionAuditMetadata(
                        sessionId = manualId,
                        captureSourceKey = CaptureSource.CAMERA.storageKey,
                        confidenceKey = CounterConfidence.HIGH.name,
                        rawCompletedRakats = completed,
                        isManualEntry = true,
                    )
                )
                showManualEntry = false
            },
            onDismiss = { showManualEntry = false }
        )
    }

    val detailRecord = selectedHistoryRecord
    if (detailRecord != null) {
        val currentRecord = historyRecords.firstOrNull { it.id == detailRecord.id } ?: detailRecord
        val currentAudit = auditMap[currentRecord.id]
        HistoryDetailAuditModal(
            record = currentRecord,
            audit = currentAudit,
            onEditCount = { newRakats ->
                val clamped = newRakats.coerceIn(1, 20)
                if (clamped != currentRecord.completedRakats) {
                    val now = currentTimeMillis()
                    val existingEvents = currentAudit?.correctionEvents.orEmpty()
                    val newEvent = CorrectionEvent(
                        eventId = "${currentRecord.id}_hist_${existingEvents.size + 1}_$now",
                        sessionId = currentRecord.id,
                        timestampMs = now,
                        deltaRakats = clamped - currentRecord.completedRakats,
                        previousCompleted = currentRecord.completedRakats,
                        newCompleted = clamped,
                        reason = "history_detail_edit",
                    )
                    PrayerHistoryRepository.upsertSession(
                        sessionId = currentRecord.id,
                        prayerName = currentRecord.prayerName,
                        completedRakats = clamped,
                        targetRakats = currentRecord.targetRakats,
                        missedRukuCount = currentRecord.missedRukuCount,
                        timestampMillis = currentRecord.timestampMillis,
                    )
                    val updatedAudit = (currentAudit ?: SessionAuditMetadata(
                        sessionId = currentRecord.id,
                        captureSourceKey = CaptureSource.CAMERA.storageKey,
                        confidenceKey = CounterConfidence.HIGH.name,
                        rawCompletedRakats = currentRecord.completedRakats,
                    )).copy(
                        correctionEvents = existingEvents + newEvent,
                    )
                    SessionAuditRepository.upsertAudit(updatedAudit)
                    selectedHistoryRecord = PrayerHistoryRepository.history.value.firstOrNull { it.id == currentRecord.id }
                        ?: currentRecord.copy(completedRakats = clamped)
                }
            },
            onDelete = {
                SessionAuditRepository.deleteSessionWithTombstone(currentRecord.id)
                selectedHistoryRecord = null
            },
            onDismiss = { selectedHistoryRecord = null }
        )
    }
    }
}

@Composable
private fun SessionScreen(
    prayer: Prayer,
    masbuqOffset: Int = 0,
    trackingMode: TrackingMode,
    onTrackingModeChange: (TrackingMode) -> Unit,
    onBack: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val initialMasbuq = masbuqOffset.coerceIn(0, (prayer.rakats - 1).coerceAtLeast(0))
    val isTaraweeh = prayer.id == "taraweeh"
    val session = remember(prayer, initialMasbuq) {
        PrayerSession(prayer).apply {
            if (initialMasbuq > 0) {
                startFrom(initialMasbuq + 1)
            }
        }
    }
    val state by session.state.collectAsState()
    val c = state.counter
    var front by remember { mutableStateOf(false) }
    var showReviewModal by remember(session) { mutableStateOf(false) }
    var sessionDiscarded by remember(session) { mutableStateOf(false) }
    var sessionReviewedAndFinalized by remember(session) { mutableStateOf(false) }
    var activeMasbuqOffset by remember(session) { mutableStateOf(initialMasbuq) }
    var hasPerformedProgress by remember(session) { mutableStateOf(false) }
    var taraweehSetNumber by remember(session) { mutableStateOf(1) }
    var taraweehCumulativeRakats by remember(session) { mutableStateOf(0) }

    val initialSensorHealth = remember { probeDeviceSensorHealth() }
    val cameraGuard = remember(session) { CameraContextGuard() }
    var guardState by remember(session) { mutableStateOf(CameraGuardState()) }
    val worshipperTracker = remember(session) { WorshipperTracker() }
    var trackState by remember(session) { mutableStateOf(MultiPersonTrackState()) }

    val sensorClassifier = remember(session, trackingMode) {
        SensorFusionPostureClassifier(trackingMode)
    }
    var sensorStatus by remember(session, trackingMode) {
        mutableStateOf(
            SensorEngineStatus(
                mode = trackingMode,
                activeSensorCount = initialSensorHealth.usableCount,
                sensorHealth = initialSensorHealth,
                healthWarning = initialSensorHealth.warningForMode(trackingMode),
                isModeBlocked = initialSensorHealth.isModeBlocked(trackingMode),
            )
        )
    }
    var latestSnapshot by remember(session) { mutableStateOf<SensorSnapshot?>(null) }
    val debugLogBuffer = remember(session, trackingMode) { SensorDebugLogBuffer(maxEntries = 60) }
    var debugLogs by remember(session, trackingMode) { mutableStateOf<List<SensorDebugLogEntry>>(emptyList()) }
    var showSensorDebug by remember(session) { mutableStateOf(false) }
    var lastLoggedGuardReason by remember(session) { mutableStateOf(CameraGuardReason.CLEAR) }
    var lastLoggedPocketIn by remember(session, trackingMode) { mutableStateOf(false) }
    var lastLoggedHealthWarn by remember(session, trackingMode) { mutableStateOf<String?>(null) }

    var pocketShieldActive by remember(session, trackingMode) { mutableStateOf(false) }
    var manuallyUnlockedAt by remember(session, trackingMode) { mutableStateOf(0L) }
    var wasCalibrated by remember(session, trackingMode) { mutableStateOf(false) }

    fun hasUnsavedMeaningfulWork(): Boolean {
        val currentCompleted = session.state.value.counter.completed
        return currentCompleted > activeMasbuqOffset ||
            hasPerformedProgress ||
            (isTaraweeh && taraweehCumulativeRakats > 0)
    }

    // Block hardware back while touch-locked inside a pocket; otherwise open Post-Session Review if real progress happened
    BackHandler(enabled = !showSensorDebug && !showReviewModal) {
        if (pocketShieldActive && trackingMode.isPocket) {
            // Intentionally consumed; require deliberate 1.5s hold-to-unlock
        } else if (hasUnsavedMeaningfulWork()) {
            session.pause()
            showReviewModal = true
        } else {
            onBack()
        }
    }

    var resetSequence by remember(session) { mutableStateOf(0) }
    var activeSessionTimestamp by remember(session) {
        mutableStateOf(currentTimeMillis())
    }
    var activeSessionId by remember(session) {
        mutableStateOf("${activeSessionTimestamp}_${prayer.id}_0")
    }
    // Track true sensor/AI-detected rakats separately from live HUD +1/-1 manual adjustments
    var autoDetectedRakats by remember(session) {
        mutableStateOf(initialMasbuq)
    }
    var liveCorrectionEvents by remember(session) {
        mutableStateOf<List<CorrectionEvent>>(emptyList())
    }

    val notificationPermission = rememberNotificationPermissionState()
    fun currentHistoryPrayerName(): String =
        if (isTaraweeh) "${prayer.name} #$taraweehSetNumber" else prayer.name

    fun persistCurrentSessionSnapshot(
        completedRakats: Int,
        targetRakats: Int,
        missedRukuCount: Int,
        confidenceName: String,
        corrections: List<CorrectionEvent> = liveCorrectionEvents,
    ) {
        PrayerHistoryRepository.upsertSession(
            sessionId = activeSessionId,
            prayerName = currentHistoryPrayerName(),
            completedRakats = completedRakats,
            targetRakats = targetRakats,
            missedRukuCount = missedRukuCount,
            timestampMillis = activeSessionTimestamp,
        )
        SessionAuditRepository.upsertAudit(
            SessionAuditMetadata(
                sessionId = activeSessionId,
                captureSourceKey = trackingMode.toCaptureSource().storageKey,
                confidenceKey = confidenceName,
                rawCompletedRakats = autoDetectedRakats,
                masbuqOffset = activeMasbuqOffset,
                isManualEntry = false,
                correctionEvents = corrections,
                taraweehSetNumber = if (isTaraweeh) taraweehSetNumber else 0,
                taraweehCumulativeRakats = if (isTaraweeh) taraweehCumulativeRakats + completedRakats else 0,
            ),
        )
    }

    // Immediate non-visual haptic confirmation, lock-screen notification updates, and history saving.
    // Wired directly to PrayerSession.onEvent so everything fires synchronously even while screen is locked!
    DisposableEffect(session, trackingMode, activeSessionId, activeSessionTimestamp, taraweehSetNumber) {
        session.onEvent = { event ->
            when (event) {
                is SessionEvent.PostureChanged -> {
                    PlatformFeedback.postureTransition(event.current)
                    val ts = event.nowMs.takeIf { it > 0L } ?: currentTimeMillis()
                    debugLogs = debugLogBuffer.add(
                        category = "POSTURE",
                        message = "${event.previous.name} -> ${event.current.name}",
                        timestampMs = ts
                    )
                    if (!trackingMode.usesCamera) {
                        val snap = session.state.value.counter
                        updateLockScreenSensorStatus(
                            title = "${currentHistoryPrayerName()} • ${snap.completed}/${snap.target} Rakats",
                            detail = "${trackingMode.shortLabel} • ${event.current.name} detected"
                        )
                    }
                }
                is SessionEvent.RakatCompleted -> {
                    hasPerformedProgress = true
                    autoDetectedRakats += 1
                    if (event.reachedTarget) {
                        PlatformFeedback.prayerCompleted()
                    } else {
                        PlatformFeedback.rakatCounted()
                    }
                    val latest = session.state.value.counter
                    persistCurrentSessionSnapshot(
                        completedRakats = latest.completed,
                        targetRakats = latest.target,
                        missedRukuCount = latest.rakatsWithoutRuku,
                        confidenceName = latest.confidence.name,
                    )
                    val ts = event.nowMs.takeIf { it > 0L } ?: currentTimeMillis()
                    debugLogs = debugLogBuffer.add(
                        category = "RAKAT",
                        message = "Rakat ${event.completed}/${event.target} completed" +
                            if (event.reachedTarget) " • Target reached!" else "",
                        timestampMs = ts
                    )
                    if (!trackingMode.usesCamera) {
                        updateLockScreenSensorStatus(
                            title = "${currentHistoryPrayerName()} • ${event.completed}/${event.target} Rakats",
                            detail = if (event.reachedTarget) {
                                "Prayer target completed ✓"
                            } else {
                                "${trackingMode.shortLabel} • Tracking active"
                            }
                        )
                    }
                }
            }
        }
        onDispose {
            session.onEvent = null
        }
    }

    // Automatically persist performed rakats to local storage; clean up orphan drafts when count hits 0
    // and never auto-persist an unprayed Masbuq starting offset before real progress occurs.
    LaunchedEffect(
        activeSessionId,
        c.completed,
        c.rakatsWithoutRuku,
        autoDetectedRakats,
        liveCorrectionEvents,
        hasPerformedProgress,
        taraweehSetNumber,
        taraweehCumulativeRakats,
    ) {
        if (sessionDiscarded || sessionReviewedAndFinalized) return@LaunchedEffect
        val latest = session.state.value.counter
        if (latest.completed <= 0) {
            PrayerHistoryRepository.deleteSession(activeSessionId)
            SessionAuditRepository.deleteAudit(activeSessionId, recordTombstone = false)
            return@LaunchedEffect
        }
        if (latest.completed <= activeMasbuqOffset && !hasPerformedProgress) {
            PrayerHistoryRepository.deleteSession(activeSessionId)
            SessionAuditRepository.deleteAudit(activeSessionId, recordTombstone = false)
            return@LaunchedEffect
        }
        persistCurrentSessionSnapshot(
            completedRakats = latest.completed,
            targetRakats = latest.target,
            missedRukuCount = latest.rakatsWithoutRuku,
            confidenceName = latest.confidence.name,
        )
    }

    // Ensure the latest performed rakats and audit metadata are flushed even if the user navigates back instantaneously
    DisposableEffect(session) {
        onDispose {
            if (sessionDiscarded || sessionReviewedAndFinalized) return@onDispose
            val latest = session.state.value.counter
            if (latest.completed > activeMasbuqOffset || (hasPerformedProgress && latest.completed > 0)) {
                persistCurrentSessionSnapshot(
                    completedRakats = latest.completed,
                    targetRakats = latest.target,
                    missedRukuCount = latest.rakatsWithoutRuku,
                    confidenceName = latest.confidence.name,
                )
            }
        }
    }

    var lastCompletedCount by remember { mutableStateOf(c.completed) }
    val counterPulseScale = remember { Animatable(1f) }
    LaunchedEffect(c.completed) {
        if (c.completed != lastCompletedCount) {
            counterPulseScale.snapTo(1f)
            counterPulseScale.animateTo(
                targetValue = 1.08f,
                animationSpec = tween(durationMillis = 170, easing = AppTheme.SubtleEaseInOut)
            )
            counterPulseScale.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 240, easing = AppTheme.SubtleEaseInOut)
            )
        }
        lastCompletedCount = c.completed
    }

    var pausedByBackground by remember(session) { mutableStateOf(false) }
    var pausedByCamera by remember(session) { mutableStateOf(false) }

    fun syncPauseState() {
        // Never unpause the engine while the Post-Session Review modal is open!
        if (showReviewModal) {
            session.pause()
            return
        }
        // Only pause on ON_STOP (screen lock / background) when Camera Mode is active.
        // Pocket & Prayer Mat modes intentionally continue running via Foreground Service while locked!
        val blockedByBg = trackingMode.usesCamera && pausedByBackground
        val blockedByCam = trackingMode.usesCamera && pausedByCamera
        if (blockedByBg || blockedByCam) {
            session.pause()
        } else {
            session.resume()
        }
    }

    LaunchedEffect(trackingMode) {
        if (!trackingMode.usesCamera) {
            pausedByCamera = false
            guardState = CameraGuardState()
            worshipperTracker.reset()
            trackState = MultiPersonTrackState()
            syncPauseState()
            // Request Android 13+ POST_NOTIFICATIONS once for the ongoing lock-screen status card;
            // foreground sensor tracking degrades gracefully and keeps counting even if declined.
            if (
                notificationPermission.isRequiredOnPlatform &&
                !notificationPermission.isGranted &&
                !notificationPermission.hasRequestedOnce
            ) {
                notificationPermission.launchPermissionRequest()
            }
        } else {
            pocketShieldActive = false
            cameraGuard.reset()
            guardState = CameraGuardState()
            worshipperTracker.reset()
            trackState = MultiPersonTrackState()
            syncPauseState()
        }
    }

    SessionLifecycleObserver(
        onPause = {
            pausedByBackground = true
            syncPauseState()
        },
        onResume = {
            pausedByBackground = false
            syncPauseState()
        }
    )

    // Keep screen awake ONLY during active, unshielded Camera & Prayer Mat sessions while letting
    // Pocket mode and dim shield release keep-screen-on cleanly for battery conservation.
    KeepScreenAwakeEffect(
        enabled = !state.paused && !pocketShieldActive &&
            (trackingMode == TrackingMode.CAMERA || trackingMode == TrackingMode.PRAYER_MAT)
    )

    // Real-time hardware multi-sensor stream (Foreground Service + WakeLock in Pocket / Prayer Mat modes)
    SensorStreamEffect(
        enabled = !state.paused,
        keepAliveWhenLocked = !trackingMode.usesCamera,
        sessionLabel = "${prayer.name} • ${trackingMode.shortLabel}",
        onSample = { snapshot ->
            latestSnapshot = snapshot
            if (trackingMode.usesCamera) {
                val updatedGuard = cameraGuard.onSensorSample(snapshot)
                guardState = updatedGuard
                if (updatedGuard.reason != lastLoggedGuardReason) {
                    lastLoggedGuardReason = updatedGuard.reason
                    debugLogs = debugLogBuffer.add(
                        category = "GUARD",
                        message = if (updatedGuard.isBlockingCounting) {
                            "${updatedGuard.reason.name}: ${updatedGuard.detailHint}"
                        } else {
                            "Camera guard cleared"
                        },
                        timestampMs = snapshot.timestampMs
                    )
                }
                val pocket = cameraGuard.pocketDetection
                if (pocket.isInPocket != lastLoggedPocketIn) {
                    lastLoggedPocketIn = pocket.isInPocket
                    debugLogs = debugLogBuffer.add("POCKET", pocket.summary, snapshot.timestampMs)
                }
                if (updatedGuard.isBlockingCounting) {
                    session.holdForContextGuard()
                }
            } else {
                val rawPosture = sensorClassifier.process(snapshot)
                val updatedStatus = sensorClassifier.status
                sensorStatus = updatedStatus

                // Synchronous calibration haptic & lock-screen notification (fires even when screen is locked!)
                if (updatedStatus.isCalibrated && !wasCalibrated) {
                    wasCalibrated = true
                    PlatformFeedback.calibrated()
                    debugLogs = debugLogBuffer.add(
                        category = "CALIB",
                        message = "${trackingMode.shortLabel} baseline locked (${updatedStatus.activeSensorCount} sensors)",
                        timestampMs = snapshot.timestampMs
                    )
                    val cnt = session.state.value.counter
                    updateLockScreenSensorStatus(
                        title = "${prayer.name} • ${cnt.completed}/${cnt.target} Rakats",
                        detail = "${trackingMode.shortLabel} calibrated • Listening for postures"
                    )
                } else if (!updatedStatus.isCalibrated && wasCalibrated) {
                    wasCalibrated = false
                }

                if (updatedStatus.isPhoneEnclosed != lastLoggedPocketIn) {
                    lastLoggedPocketIn = updatedStatus.isPhoneEnclosed
                    debugLogs = debugLogBuffer.add(
                        category = "POCKET",
                        message = updatedStatus.pocketDetection.summary,
                        timestampMs = snapshot.timestampMs
                    )
                }
                val healthWarning = updatedStatus.healthWarning
                if (healthWarning != lastLoggedHealthWarn && healthWarning != null) {
                    lastLoggedHealthWarn = healthWarning
                    debugLogs = debugLogBuffer.add(
                        category = "HEALTH",
                        message = healthWarning,
                        timestampMs = snapshot.timestampMs
                    )
                }

                session.onSensorPosture(
                    raw = rawPosture,
                    nowMs = snapshot.timestampMs,
                    isSensorReady = updatedStatus.isCalibrated && !updatedStatus.isWalkingRejected && !updatedStatus.isModeBlocked,
                )
                // Auto-engage dim OLED touch-lock once phone is safely calibrated inside the pocket
                if (
                    trackingMode.isPocket &&
                    !pocketShieldActive &&
                    !showSensorDebug &&
                    updatedStatus.isCalibrated &&
                    updatedStatus.isPhoneEnclosed &&
                    (snapshot.timestampMs - manuallyUnlockedAt > 4000L)
                ) {
                    pocketShieldActive = true
                }
            }
        }
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        val isCompactHeight = maxHeight < 520.dp
        val isSensorSideBySide = !trackingMode.usesCamera && isCompactHeight
        val isCameraLandscape = trackingMode.usesCamera && isCompactHeight
        val cameraLandscapeRailReserve = if (isCameraLandscape) {
            (maxWidth * 0.32f).coerceIn(216.dp, 256.dp) + 20.dp
        } else {
            0.dp
        }
        var cameraFrameAspectRatio by remember(session) { mutableStateOf<Float?>(null) }

        val onRecalibrateSensors: () -> Unit = {
            sensorClassifier.reset()
            wasCalibrated = false
            sensorStatus = SensorEngineStatus(
                mode = trackingMode,
                activeSensorCount = (latestSnapshot?.health ?: initialSensorHealth).usableCount,
                sensorHealth = latestSnapshot?.health ?: initialSensorHealth,
                healthWarning = (latestSnapshot?.health ?: initialSensorHealth).warningForMode(trackingMode),
                isModeBlocked = (latestSnapshot?.health ?: initialSensorHealth).isModeBlocked(trackingMode),
            )
            session.holdForContextGuard()
            debugLogs = debugLogBuffer.add("CALIB", "Manual recalibration started", currentTimeMillis())
        }

        if (trackingMode.usesCamera) {
            // Live Camera Viewfinder with Multi-Person Worshipper Lock + Context Guard
            val handleCameraPoses: (List<com.namazcounter.domain.PoseFrame>) -> Unit = { poses ->
                if (!session.state.value.paused) {
                    val now = currentTimeMillis()
                    val updatedTrack = worshipperTracker.update(poses, now)
                    trackState = updatedTrack
                    val targetFrame = updatedTrack.lockedFrame
                    if (updatedTrack.needsSelection || updatedTrack.isTargetTemporarilyLost) {
                        session.holdForContextGuard()
                    } else {
                        val updatedGuard = cameraGuard.onPoseFrame(targetFrame, now)
                        guardState = updatedGuard
                        if (updatedGuard.isBlockingCounting) {
                            session.holdForContextGuard()
                        } else {
                            session.onFrame(targetFrame, now)
                        }
                    }
                }
            }

            CompositionLocalProvider(
                LocalOnCameraInterrupted provides { interrupted ->
                    pausedByCamera = interrupted
                    syncPauseState()
                }
            ) {
                CameraPoseView(
                    modifier = Modifier.fillMaxSize(),
                    useFrontCamera = front,
                    lockedTargetFrame = trackState.lockedFrame,
                    onPoses = handleCameraPoses,
                    onPose = { frame ->
                        handleCameraPoses(if (frame != null) listOf(frame) else emptyList())
                    },
                    onFrameAspectRatio = { ratio ->
                        cameraFrameAspectRatio = ratio
                    },
                )
            }

            // Viewfinder reticle overlay (hidden while awaiting multi-person selection or target lost)
            WaitingViewfinderOverlay(
                personVisible = state.personVisible && !guardState.isBlockingCounting && !trackState.needsSelection && !trackState.isTargetTemporarilyLost,
                isWaiting = !state.paused && c.phase == Phase.WAITING && !guardState.isBlockingCounting && !trackState.needsSelection && !trackState.isTargetTemporarilyLost
            )

            // Multi-person worshipper selector & sticky emerald tracking lock overlay
            CameraPersonSelectorOverlay(
                trackState = trackState,
                onSelectPersonId = { trackId ->
                    val now = currentTimeMillis()
                    guardState = cameraGuard.onUserInteracted(now)
                    session.holdForContextGuard()
                    trackState = worshipperTracker.selectPersonById(trackId)
                    debugLogs = debugLogBuffer.add("TARGET", "Locked worshipper #$trackId", now)
                },
                onSelectAtNormalized = { nx, ny ->
                    val now = currentTimeMillis()
                    val updated = worshipperTracker.selectPersonAt(nx, ny)
                    if (updated.lockedTrackId != null && updated.lockedTrackId != trackState.lockedTrackId) {
                        guardState = cameraGuard.onUserInteracted(now)
                        session.holdForContextGuard()
                        trackState = updated
                        debugLogs = debugLogBuffer.add("TARGET", "Locked worshipper #${updated.lockedTrackId}", now)
                    }
                },
                isCompactLandscape = isCameraLandscape,
                trailingHudReserve = cameraLandscapeRailReserve,
                sourceAspectRatio = cameraFrameAspectRatio,
            )
        } else if (isSensorSideBySide) {
            // Full-bleed calm backdrop behind unobstructed landscape side-by-side sensor & HUD panes
            NeoTactileBackground(modifier = Modifier.fillMaxSize()) {}
        } else {
            // Serene All-Sensor Fusion Backdrop (Portrait / Tall Pocket Mode & Prayer Mat Mode)
            SensorSessionBackdrop(
                mode = trackingMode,
                status = sensorStatus,
                posture = state.posture,
                onRecalibrate = onRecalibrateSensors,
                onEnablePocketShield = {
                    pocketShieldActive = true
                },
                onOpenDebug = {
                    showSensorDebug = true
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        @Composable
        fun SessionTopSection() {
            // TOP SECTION: Top Dock + Contextual Guard / Standing Instruction Banner
            SmoothEntrance(
                delayMillis = 40,
                durationMillis = AppTheme.MotionStandardMs,
                initialOffsetY = (-14).dp
            ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(if (isCompactHeight) 4.dp else 8.dp)
            ) {
                NeoDock(
                    modifier = Modifier.fillMaxWidth(),
                    backgroundColor = AppTheme.NeoDockBackground
                ) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("session_back_button")
                            .clip(RoundedCornerShape(14.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(14.dp))
                            .clickable {
                                if (hasUnsavedMeaningfulWork()) {
                                    session.pause()
                                    showReviewModal = true
                                } else {
                                    onBack()
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val backChevron = if (LocalLayoutDirection.current == LayoutDirection.Rtl) "›" else "‹"
                        Text(
                            text = "$backChevron ${strings.getPrayerName(prayer.id, prayer.name)}",
                            color = AppTheme.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    val targetStatusColor = when {
                        state.paused -> AppTheme.AccentAmber
                        trackingMode.usesCamera && guardState.isBlockingCounting -> AppTheme.AccentAmber
                        trackingMode.usesCamera && trackState.needsSelection -> AppTheme.ElectricBlueTop
                        trackingMode.usesCamera && trackState.isTargetTemporarilyLost -> AppTheme.AccentAmber
                        trackingMode.usesCamera && state.personVisible -> Color(0xFF059669)
                        !trackingMode.usesCamera && sensorStatus.isWalkingRejected -> AppTheme.AccentAmber
                        !trackingMode.usesCamera && sensorStatus.isCalibrated -> Color(0xFF059669)
                        else -> AppTheme.AccentAmber
                    }
                    val statusColor by animateColorAsState(
                        targetValue = targetStatusColor,
                        animationSpec = tween(
                            durationMillis = AppTheme.MotionStandardMs,
                            easing = AppTheme.SubtleEaseInOut
                        )
                    )
                    val statusLabel = when {
                        state.paused -> strings.sessionPaused
                        trackingMode.usesCamera && guardState.isBlockingCounting -> when (guardState.reason) {
                            CameraGuardReason.CHECKING_SCREEN -> strings.sessionStatusScreenCheck
                            CameraGuardReason.PHONE_MOVING -> strings.sessionStatusPhoneMoving
                            CameraGuardReason.PHONE_FLAT -> strings.sessionStatusPropUpright
                            CameraGuardReason.SENSOR_COVERED -> strings.sessionStatusCovered
                            CameraGuardReason.CLEAR -> strings.inFrame
                        }
                        trackingMode.usesCamera && trackState.needsSelection -> "${trackState.people.size} • ${strings.cameraSwitchPersonAction}"
                        trackingMode.usesCamera && trackState.isTargetTemporarilyLost -> strings.stepBack
                        trackingMode.usesCamera && trackState.lockedTrackId != null && state.personVisible -> strings.cameraPersonLockedBadge
                        trackingMode.usesCamera && state.personVisible -> strings.inFrame
                        trackingMode.usesCamera -> strings.stepBack
                        sensorStatus.isWalkingRejected -> strings.sessionStatusMoving
                        sensorStatus.isCalibrated -> strings.sessionStatusSensorsLive
                        else -> strings.sessionStatusCalibrating
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = if (state.paused) Modifier.clickable {
                            pausedByBackground = false
                            pausedByCamera = false
                            syncPauseState()
                        } else Modifier
                    ) {
                        NeoConcentricRing(
                            modifier = Modifier.size(32.dp),
                            progress = when {
                                state.paused -> 0.25f
                                trackingMode.usesCamera && guardState.isBlockingCounting -> 0.35f
                                trackingMode.usesCamera && (trackState.needsSelection || trackState.isTargetTemporarilyLost) -> 0.45f
                                trackingMode.usesCamera && state.personVisible -> 1.0f
                                !trackingMode.usesCamera && sensorStatus.isCalibrated -> 1.0f
                                !trackingMode.usesCamera -> sensorStatus.calibrationProgress.coerceIn(0.2f, 0.95f)
                                else -> 0.4f
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        AnimatedContent(
                            targetState = statusLabel,
                            transitionSpec = {
                                fadeIn(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut))
                                    .togetherWith(fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)))
                            },
                            label = "session_status_label"
                        ) { label ->
                            Text(
                                text = label,
                                color = statusColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (trackingMode.usesCamera) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("camera_flip_button")
                                .clip(RoundedCornerShape(14.dp))
                                .background(AppTheme.PillBackground)
                                .border(1.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(14.dp))
                                .clickable {
                                    guardState = cameraGuard.onUserInteracted(currentTimeMillis())
                                    session.holdForContextGuard()
                                    worshipperTracker.reset()
                                    trackState = MultiPersonTrackState()
                                    front = !front
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (front) strings.cameraRear else strings.cameraFlip,
                                color = AppTheme.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        val nextMode = when (trackingMode) {
                            TrackingMode.POCKET_CHEST -> TrackingMode.POCKET_TROUSER
                            TrackingMode.POCKET_TROUSER -> TrackingMode.PRAYER_MAT
                            TrackingMode.PRAYER_MAT -> TrackingMode.CAMERA
                            TrackingMode.CAMERA -> TrackingMode.POCKET_CHEST
                        }
                        val currentModeShort = when (trackingMode) {
                            TrackingMode.CAMERA -> strings.modeCameraShort
                            TrackingMode.POCKET_CHEST -> strings.modeChestShort
                            TrackingMode.POCKET_TROUSER -> strings.modeTrouserShort
                            TrackingMode.PRAYER_MAT -> strings.modeMatShort
                        }
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("session_mode_cycle_button")
                                .clip(RoundedCornerShape(14.dp))
                                .background(AppTheme.PillBackground)
                                .border(1.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(14.dp))
                                .clickable {
                                    onTrackingModeChange(nextMode)
                                    session.holdForContextGuard()
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "$currentModeShort ⇄",
                                color = AppTheme.TextPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (trackingMode.usesCamera) {
                    CameraGuardBanner(
                        guard = guardState,
                        onSwitchToPocket = {
                            onTrackingModeChange(TrackingMode.POCKET_CHEST)
                            session.holdForContextGuard()
                        }
                    )
                    if (!guardState.isBlockingCounting) {
                        val camHealth = latestSnapshot?.health ?: initialSensorHealth
                        val camHealthWarning = camHealth.warningForMode(TrackingMode.CAMERA)
                        if (camHealthWarning != null) {
                            SensorHealthBanner(
                                warning = camHealthWarning,
                                isBlocked = false,
                                onInspectSensors = { showSensorDebug = true }
                            )
                        }
                        if (!isCompactHeight) {
                            StandingInstructionBanner(state = state)
                        }
                    }
                }
            }
            }
        }

        @Composable
        fun SessionBottomHudSection(modifier: Modifier = Modifier) {
            // BOTTOM SECTION: Floating Semi-Transparent HUD with Sequential Action Carousel + Controls
            Box(
                modifier = modifier,
                contentAlignment = if (isSensorSideBySide || isCameraLandscape) Alignment.Center else Alignment.BottomCenter,
            ) {
            SmoothEntrance(
                delayMillis = 90,
                durationMillis = AppTheme.MotionStandardMs,
                initialOffsetY = 18.dp
            ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(if (isCompactHeight) 4.dp else 8.dp)
            ) {
                NeoGlassSlab(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(26.dp),
                    backgroundColor = AppTheme.NeoGlassCamera,
                    hasNeonGlow = true
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = if (isCompactHeight) 6.dp else 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${strings.getPrayerName(prayer.id, prayer.name)} • ${prayer.rakats} ${strings.rakatsLabel}",
                                    fontSize = if (isCameraLandscape) 11.5.sp else 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AppTheme.TextSecondary,
                                    maxLines = 1,
                                )
                                if (isTaraweeh) {
                                    Text(
                                        text = strings.taraweehSetBadge
                                            .replace("%1", taraweehSetNumber.toString())
                                            .replace("%2", (taraweehCumulativeRakats + c.completed).toString()),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = AppTheme.SanctuaryGold,
                                        modifier = Modifier.testTag("session_taraweeh_set_badge")
                                    )
                                }
                            }

                            val postureAvatarColor by animateColorAsState(
                                targetValue = if (state.personVisible) AppTheme.ElectricBlueTop else AppTheme.AccentAmber,
                                animationSpec = tween(
                                    durationMillis = AppTheme.MotionStandardMs,
                                    easing = AppTheme.SubtleEaseInOut
                                )
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                // Switch Worshipper button when a target is locked in Camera Mode (>= 48dp touch target)
                                if (trackingMode.usesCamera && trackState.lockedTrackId != null) {
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                            .testTag("camera_switch_person_button")
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(AppTheme.AccentEmerald.copy(alpha = 0.18f))
                                            .border(1.dp, AppTheme.AccentEmerald, RoundedCornerShape(12.dp))
                                            .clickable {
                                                val now = currentTimeMillis()
                                                guardState = cameraGuard.onUserInteracted(now)
                                                session.holdForContextGuard()
                                                trackState = worshipperTracker.unlockTarget()
                                                debugLogs = debugLogBuffer.add("TARGET", "Worshipper lock cleared for re-selection", now)
                                            }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "🔒 ${strings.cameraSwitchPersonAction}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = AppTheme.AccentEmerald,
                                            maxLines = 1,
                                        )
                                    }
                                }

                                // Real-time Sensor Debug Overlay toggle (accessible >= 48dp touch target)
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                        .testTag("open_sensor_debug_button")
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(AppTheme.PillBackground)
                                        .border(1.dp, AppTheme.ElectricBlueTop.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                                        .clickable { showSensorDebug = true }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "📡",
                                        fontSize = 14.sp
                                    )
                                }

                                if (!isCameraLandscape) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(AppTheme.PillBackground)
                                            .border(1.2.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(14.dp))
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            PostureMiniAvatar(
                                                posture = state.posture,
                                                modifier = Modifier.size(18.dp),
                                                color = postureAvatarColor
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            AnimatedContent(
                                                targetState = strings.getPostureName(state.posture),
                                                transitionSpec = {
                                                    (fadeIn(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
                                                        slideInVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) { it / 3 })
                                                        .togetherWith(
                                                            fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
                                                                slideOutVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) { -it / 3 }
                                                        )
                                                },
                                                label = "posture_pill_label"
                                            ) { postureName ->
                                                Text(
                                                    text = postureName,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = AppTheme.TextPrimary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(4.dp))

                        val counterNumberColor by animateColorAsState(
                            targetValue = when (c.match) {
                                MatchStatus.MATCHED -> AppTheme.AccentEmerald
                                MatchStatus.EXTRA -> AppTheme.AccentRose
                                else -> AppTheme.TextPrimary
                            },
                            animationSpec = tween(
                                durationMillis = AppTheme.MotionStandardMs,
                                easing = AppTheme.SubtleEaseInOut
                            )
                        )

                        val counterFontSize = if (isCompactHeight) 28.sp else 46.sp
                        val counterLineHeight = if (isCompactHeight) 30.sp else 48.sp
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.graphicsLayer {
                                val s = counterPulseScale.value
                                scaleX = s
                                scaleY = s
                            }
                        ) {
                            AnimatedRakatCount(count = c.completed) { animatedCompleted ->
                                Text(
                                    text = "$animatedCompleted",
                                    fontSize = counterFontSize,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = counterNumberColor,
                                    letterSpacing = (-1.5).sp,
                                    lineHeight = counterLineHeight
                                )
                            }
                            Text(
                                text = " / ${c.target}",
                                fontSize = counterFontSize,
                                fontWeight = FontWeight.ExtraBold,
                                color = AppTheme.TextPrimary,
                                letterSpacing = (-1.5).sp,
                                lineHeight = counterLineHeight
                            )
                        }

                        if (!isCompactHeight) {
                            Text(
                                text = strings.rakatsCompleted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.TextSecondary,
                                letterSpacing = 1.2.sp
                            )
                        }

                        Spacer(Modifier.height(if (isCompactHeight) 4.dp else 8.dp))

                        PrayerActionCarousel(
                            counter = c,
                            currentPosture = state.posture,
                            modifier = Modifier.fillMaxWidth(),
                            onActionClick = {
                                if (trackingMode.usesCamera) {
                                    guardState = cameraGuard.onUserInteracted(currentTimeMillis())
                                }
                                val before = session.state.value.counter.completed
                                session.simulatePosture(it.posture)
                                if (session.state.value.counter.completed != before) {
                                    hasPerformedProgress = true
                                }
                            }
                        )

                        Spacer(Modifier.height(if (isCompactHeight) 4.dp else 8.dp))

                        val (msg, targetMsgColor) = when (c.match) {
                            MatchStatus.NOT_STARTED -> strings.matchWaiting to AppTheme.TextSecondary
                            MatchStatus.FEWER -> (if (strings.matchFewer.contains("%d")) strings.matchFewer.replace("%d", (c.target - c.completed).toString()) else "${c.target - c.completed} ${strings.rakatsLabel}") to AppTheme.TextPrimary
                            MatchStatus.MATCHED -> (if (strings.matchComplete.contains("%d")) strings.matchComplete.replace("%d", c.target.toString()) else strings.matchComplete) to AppTheme.AccentEmerald
                            MatchStatus.EXTRA -> (if (strings.matchExtra.contains("%d")) strings.matchExtra.replace("%d", (c.completed - c.target).toString()) else strings.matchExtra) to AppTheme.AccentRose
                        }
                        val msgColor by animateColorAsState(
                            targetValue = targetMsgColor,
                            animationSpec = tween(
                                durationMillis = AppTheme.MotionStandardMs,
                                easing = AppTheme.SubtleEaseInOut
                            )
                        )

                        AnimatedContent(
                            targetState = msg,
                            transitionSpec = {
                                (fadeIn(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)) +
                                    slideInVertically(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)) { it / 4 })
                                    .togetherWith(
                                        fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
                                            slideOutVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) { -it / 4 }
                                    )
                            },
                            label = "match_status_message"
                        ) { animatedMsg ->
                            Text(
                                text = animatedMsg,
                                color = msgColor,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp,
                                textAlign = TextAlign.Center
                            )
                        }

                        if (isTaraweeh && c.completed >= c.target) {
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("session_taraweeh_next_set_button")
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(AppTheme.ElectricBlueGradient)
                                    .clickable {
                                        val latest = session.state.value.counter
                                        val now = currentTimeMillis()
                                        val nextTotal = taraweehCumulativeRakats + latest.completed
                                        persistCurrentSessionSnapshot(
                                            completedRakats = latest.completed,
                                            targetRakats = latest.target,
                                            missedRukuCount = latest.rakatsWithoutRuku,
                                            confidenceName = latest.confidence.name,
                                        )
                                        taraweehCumulativeRakats = nextTotal
                                        taraweehSetNumber += 1
                                        activeMasbuqOffset = 0
                                        resetSequence += 1
                                        activeSessionTimestamp = now
                                        activeSessionId = "${now}_${prayer.id}_$resetSequence"
                                        autoDetectedRakats = 0
                                        liveCorrectionEvents = emptyList()
                                        hasPerformedProgress = false
                                        session.reset()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = strings.taraweehNextSetButton,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = trackingMode.supportsRukuCheck && c.rakatsWithoutRuku > 0,
                            enter = fadeIn(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)) +
                                expandVertically(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)),
                            exit = fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
                                shrinkVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut))
                        ) {
                            val rukuWarn = if (strings.missedRukuWarning.contains("%d")) {
                                strings.missedRukuWarning.replace("%d", c.rakatsWithoutRuku.toString())
                            } else {
                                "⚠️ ${c.rakatsWithoutRuku} ${strings.missedRukuWarning}"
                            }
                            Text(
                                text = rukuWarn,
                                fontSize = 11.sp,
                                color = AppTheme.AccentRose,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }

                // Quick Adjustment Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (isCameraLandscape) 6.dp else 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Tactile −1 Button (>= 48dp accessible touch target)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("session_minus_button")
                            .clip(RoundedCornerShape(24.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.2.dp, AppTheme.PillBorder, RoundedCornerShape(24.dp))
                            .clickable {
                                val now = currentTimeMillis()
                                if (trackingMode.usesCamera) {
                                    guardState = cameraGuard.onUserInteracted(now)
                                    session.holdForContextGuard()
                                }
                                val prev = session.state.value.counter.completed
                                session.adjust(-1)
                                val next = session.state.value.counter.completed
                                if (next != prev) {
                                    hasPerformedProgress = next > activeMasbuqOffset
                                    liveCorrectionEvents = liveCorrectionEvents + CorrectionEvent(
                                        eventId = "${activeSessionId}_hud_${liveCorrectionEvents.size + 1}_$now",
                                        sessionId = activeSessionId,
                                        timestampMs = now,
                                        deltaRakats = next - prev,
                                        previousCompleted = prev,
                                        newCompleted = next,
                                        reason = "phone_live_hud_adjustment",
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "−1",
                            color = AppTheme.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Semi-transparent +1 Button with Radiant Aqua Gradient (>= 48dp accessible touch target)
                    Box(
                        modifier = Modifier
                            .weight(1.3f)
                            .height(48.dp)
                            .testTag("session_plus_button")
                            .coloredShadow(
                                color = AppTheme.ElectricBlueShadow,
                                alpha = 0.35f,
                                borderRadius = 24.dp,
                                shadowRadius = 10.dp,
                                offsetY = 3.dp
                            )
                            .clip(RoundedCornerShape(24.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        Color(0xFF22D3EE).copy(alpha = 0.65f),
                                        Color(0xFF0284C7).copy(alpha = 0.65f)
                                    )
                                )
                            )
                            .border(1.2.dp, Color.White.copy(alpha = 0.60f), RoundedCornerShape(24.dp))
                            .clickable {
                                val now = currentTimeMillis()
                                if (trackingMode.usesCamera) {
                                    guardState = cameraGuard.onUserInteracted(now)
                                    session.holdForContextGuard()
                                }
                                val prev = session.state.value.counter.completed
                                session.adjust(+1)
                                val updated = session.state.value.counter
                                if (updated.completed != prev) {
                                    hasPerformedProgress = true
                                    liveCorrectionEvents = liveCorrectionEvents + CorrectionEvent(
                                        eventId = "${activeSessionId}_hud_${liveCorrectionEvents.size + 1}_$now",
                                        sessionId = activeSessionId,
                                        timestampMs = now,
                                        deltaRakats = updated.completed - prev,
                                        previousCompleted = prev,
                                        newCompleted = updated.completed,
                                        reason = "phone_live_hud_adjustment",
                                    )
                                }
                                if (updated.completed >= updated.target) {
                                    PlatformFeedback.prayerCompleted()
                                } else {
                                    PlatformFeedback.rakatCounted()
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "+1",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    // Tactile Reset Button (>= 48dp accessible touch target)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("session_reset_button")
                            .clip(RoundedCornerShape(24.dp))
                            .background(if (AppTheme.isDark) Color(0xFF7F1D1D).copy(alpha = 0.35f) else Color.White.copy(alpha = 0.85f))
                            .border(1.2.dp, AppTheme.AccentRose.copy(alpha = 0.50f), RoundedCornerShape(24.dp))
                            .clickable {
                                // Only save to History if real rakats were performed beyond the initial Masbuq offset
                                val latest = session.state.value.counter
                                if (latest.completed > activeMasbuqOffset || (hasPerformedProgress && latest.completed > 0)) {
                                    persistCurrentSessionSnapshot(
                                        completedRakats = latest.completed,
                                        targetRakats = latest.target,
                                        missedRukuCount = latest.rakatsWithoutRuku,
                                        confidenceName = latest.confidence.name,
                                    )
                                    val now = currentTimeMillis()
                                    resetSequence += 1
                                    activeSessionTimestamp = now
                                    activeSessionId = "${now}_${prayer.id}_$resetSequence"
                                } else {
                                    PrayerHistoryRepository.deleteSession(activeSessionId)
                                    SessionAuditRepository.deleteAudit(activeSessionId, recordTombstone = false)
                                }
                                autoDetectedRakats = activeMasbuqOffset
                                hasPerformedProgress = false
                                liveCorrectionEvents = emptyList()
                                cameraGuard.reset()
                                guardState = CameraGuardState()
                                worshipperTracker.reset()
                                trackState = MultiPersonTrackState()
                                sensorClassifier.reset()
                                wasCalibrated = false
                                val currentHealth = latestSnapshot?.health ?: initialSensorHealth
                                sensorStatus = SensorEngineStatus(
                                    mode = trackingMode,
                                    activeSensorCount = currentHealth.usableCount,
                                    sensorHealth = currentHealth,
                                    healthWarning = currentHealth.warningForMode(trackingMode),
                                    isModeBlocked = currentHealth.isModeBlocked(trackingMode),
                                )
                                session.reset()
                                if (activeMasbuqOffset > 0) {
                                    session.startFrom(activeMasbuqOffset + 1)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = strings.resetButton,
                            color = AppTheme.AccentRose,
                            fontSize = if (isCameraLandscape) 11.5.sp else 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
            }
            }
        }

        if (isCameraLandscape) {
            // Compact Landscape Camera Mode: end-docked translucent HUD rail (~30% width) keeping
            // ~68–72% of the live CameraPoseView completely unobstructed from top to bottom.
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopStart,
                ) {
                    SessionTopSection()
                }
                SessionBottomHudSection(
                    modifier = Modifier
                        .widthIn(min = 216.dp, max = 256.dp)
                        .fillMaxWidth(0.32f)
                        .fillMaxHeight()
                        .testTag("camera_landscape_hud_rail"),
                )
            }
        } else if (isSensorSideBySide) {
            Column(
                modifier = Modifier
                    .widthIn(max = 860.dp)
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SessionTopSection()
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center,
                    ) {
                        SensorSessionBackdrop(
                            mode = trackingMode,
                            status = sensorStatus,
                            posture = state.posture,
                            onRecalibrate = onRecalibrateSensors,
                            onEnablePocketShield = {
                                pocketShieldActive = true
                            },
                            onOpenDebug = {
                                showSensorDebug = true
                            },
                            compactSideBySide = true,
                            includeBackground = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    SessionBottomHudSection(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                SessionTopSection()
                SessionBottomHudSection(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                )
            }
        }

        // Dim OLED Pocket Touch-Lock Shield (topmost overlay when inside pocket)
        AnimatedVisibility(
            visible = pocketShieldActive && trackingMode.isPocket && !showSensorDebug,
            enter = fadeIn(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)),
            exit = fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut))
        ) {
            PocketTouchLockShield(
                prayerName = strings.getPrayerName(prayer.id, prayer.name),
                completed = c.completed,
                target = c.target,
                postureLabel = strings.getPostureName(state.posture),
                onUnlock = {
                    manuallyUnlockedAt = currentTimeMillis()
                    pocketShieldActive = false
                }
            )
        }

        // Real-Time Multi-Sensor Debug Overlay & Live Event Log
        AnimatedVisibility(
            visible = showSensorDebug,
            enter = fadeIn(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)),
            exit = fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut))
        ) {
            SensorDebugOverlay(
                mode = trackingMode,
                snapshot = latestSnapshot,
                health = latestSnapshot?.health ?: initialSensorHealth,
                status = if (trackingMode.usesCamera) null else sensorStatus,
                guardState = if (trackingMode.usesCamera) guardState else null,
                pocketDetection = if (trackingMode.usesCamera) cameraGuard.pocketDetection else sensorStatus.pocketDetection,
                posture = state.posture,
                logs = debugLogs,
                onClearLogs = { debugLogs = debugLogBuffer.clear() },
                onClose = { showSensorDebug = false }
            )
        }

        // Phone Post-Session Review Modal with large >= 48dp [-]/[+] creating non-destructive CorrectionEvents
        if (showReviewModal) {
            PhonePostSessionReviewModal(
                sessionId = activeSessionId,
                prayerName = strings.getPrayerName(prayer.id, currentHistoryPrayerName()),
                rawCompletedRakats = autoDetectedRakats,
                targetRakats = c.target,
                confidence = c.confidence,
                captureSource = trackingMode.toCaptureSource(),
                initialAdjustedRakats = c.completed,
                initialCorrections = liveCorrectionEvents,
                taraweehSetNumber = if (isTaraweeh) taraweehSetNumber else 0,
                taraweehPriorCumulativeRakats = if (isTaraweeh) taraweehCumulativeRakats else 0,
                onResume = { editedRakats, editedCorrections ->
                    val delta = editedRakats - session.state.value.counter.completed
                    if (delta != 0) {
                        session.adjust(delta)
                        hasPerformedProgress = editedRakats > activeMasbuqOffset
                    }
                    liveCorrectionEvents = editedCorrections
                    showReviewModal = false
                    syncPauseState()
                },
                onSave = { finalRakats, corrections ->
                    sessionDiscarded = false
                    sessionReviewedAndFinalized = true
                    if (finalRakats > 0) {
                        persistCurrentSessionSnapshot(
                            completedRakats = finalRakats,
                            targetRakats = c.target,
                            missedRukuCount = c.rakatsWithoutRuku,
                            confidenceName = c.confidence.name,
                            corrections = corrections,
                        )
                        if (
                            InAppReviewTracker.recordCompletedSession(
                                reachedTarget = finalRakats >= c.target,
                                nowMs = currentTimeMillis(),
                                isUncertain = c.confidence == CounterConfidence.UNCERTAIN,
                                missedSujoodWarnings = maxOf(c.missedSujoodWarnings, c.rakatsWithoutRuku),
                            )
                        ) {
                            PlatformStoreActions.requestInAppReview(userInitiated = false)
                        }
                    } else {
                        sessionDiscarded = true
                        PrayerHistoryRepository.deleteSession(activeSessionId)
                        SessionAuditRepository.deleteAudit(activeSessionId, recordTombstone = false)
                    }
                    showReviewModal = false
                    onBack()
                },
                onDiscard = {
                    sessionDiscarded = true
                    sessionReviewedAndFinalized = true
                    PrayerHistoryRepository.deleteSession(activeSessionId)
                    SessionAuditRepository.deleteAudit(activeSessionId, recordTombstone = false)
                    showReviewModal = false
                    onBack()
                }
            )
        }
    }
}

@Composable
private fun SettingsGearIcon(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val outerR = size.minDimension * 0.44f
        val innerR = size.minDimension * 0.27f
        val strokeW = size.minDimension * 0.11f

        // 8 crisp gear teeth
        for (i in 0 until 8) {
            val angle = i * (PI / 4.0)
            val start = Offset(
                x = center.x + (innerR * 1.15f) * cos(angle).toFloat(),
                y = center.y + (innerR * 1.15f) * sin(angle).toFloat(),
            )
            val end = Offset(
                x = center.x + outerR * cos(angle).toFloat(),
                y = center.y + outerR * sin(angle).toFloat(),
            )
            drawLine(
                color = color,
                start = start,
                end = end,
                strokeWidth = strokeW,
                cap = StrokeCap.Round,
            )
        }
        // Main ring
        drawCircle(
            color = color,
            radius = innerR * 1.18f,
            center = center,
            style = Stroke(width = strokeW),
        )
        // Center pivot dot
        drawCircle(
            color = color,
            radius = strokeW * 0.55f,
            center = center,
        )
    }
}

@Composable
private fun SummaryStatTile(
    label: String,
    value: Int,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(AppTheme.PillBackground)
            .border(1.dp, accentColor.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AnimatedRakatCount(count = value) { animatedValue ->
            Text(
                text = "$animatedValue",
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = accentColor
            )
        }
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = AppTheme.TextSecondary,
            maxLines = 1
        )
    }
}

/**
 * Subtle ease-in-out entrance wrapper (alpha + gentle vertical glide via graphicsLayer).
 */
@Composable
internal fun SmoothEntrance(
    modifier: Modifier = Modifier,
    delayMillis: Int = 0,
    durationMillis: Int = AppTheme.MotionStandardMs,
    initialOffsetY: Dp = 14.dp,
    content: @Composable () -> Unit
) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (delayMillis > 0) delay(delayMillis.toLong())
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = durationMillis,
                easing = AppTheme.SubtleEaseInOut
            )
        )
    }
    Box(
        modifier = modifier.graphicsLayer {
            val p = progress.value
            alpha = p
            translationY = (1f - p) * initialOffsetY.toPx()
        }
    ) {
        content()
    }
}

/**
 * Fluid directional number transition for rakat counts using a subtle cubic-bezier ease-in-out curve.
 */
@Composable
internal fun AnimatedRakatCount(
    count: Int,
    modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit
) {
    AnimatedContent(
        targetState = count,
        modifier = modifier,
        transitionSpec = {
            val increasing = targetState >= initialState
            val enterOffset: (Int) -> Int = { fullHeight ->
                if (increasing) fullHeight / 3 else -fullHeight / 3
            }
            val exitOffset: (Int) -> Int = { fullHeight ->
                if (increasing) -fullHeight / 3 else fullHeight / 3
            }
            val enterSpec = tween<Float>(
                durationMillis = AppTheme.MotionStandardMs,
                easing = AppTheme.SubtleEaseInOut
            )
            val exitSpec = tween<Float>(
                durationMillis = AppTheme.MotionFastMs,
                easing = AppTheme.SubtleEaseInOut
            )
            (fadeIn(animationSpec = enterSpec) +
                slideInVertically(
                    animationSpec = tween(
                        durationMillis = AppTheme.MotionStandardMs,
                        easing = AppTheme.SubtleEaseInOut
                    ),
                    initialOffsetY = enterOffset
                ) +
                scaleIn(initialScale = 0.94f, animationSpec = enterSpec))
                .togetherWith(
                    fadeOut(animationSpec = exitSpec) +
                        slideOutVertically(
                            animationSpec = tween(
                                durationMillis = AppTheme.MotionFastMs,
                                easing = AppTheme.SubtleEaseInOut
                            ),
                            targetOffsetY = exitOffset
                        )
                ) using SizeTransform(clip = false)
        },
        label = "rakat_count_transition"
    ) { value ->
        content(value)
    }
}

@Composable
private fun PrayerMonogramBadge(
    displayName: String,
    language: AppLanguage,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF38BDF8).copy(alpha = 0.22f),
                        Color(0xFF0284C7).copy(alpha = 0.08f)
                    )
                )
            )
            .border(1.2.dp, Color(0xFF38BDF8).copy(alpha = 0.45f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = getPrayerMonogram(displayName, language),
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
            color = Color(0xFF38BDF8)
        )
    }
}

