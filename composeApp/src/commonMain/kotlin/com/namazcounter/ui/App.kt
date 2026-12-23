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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.domain.ActivePhysicalLens
import com.namazcounter.domain.CameraContextGuard
import com.namazcounter.domain.CameraGuardReason
import com.namazcounter.domain.CameraGuardState
import com.namazcounter.domain.CameraLensMode
import com.namazcounter.domain.CaptureSource
import com.namazcounter.domain.CorrectionEvent
import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.DualCameraCapabilities
import com.namazcounter.domain.InAppReviewTracker
import com.namazcounter.platform.PlatformStoreActions
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import com.namazcounter.domain.CurrentSalahResolver
import com.namazcounter.domain.MatchStatus
import com.namazcounter.domain.MultiPersonTrackState
import com.namazcounter.domain.Phase
import com.namazcounter.domain.PocketDetectionResult
import com.namazcounter.domain.PocketEnclosureDetector
import com.namazcounter.domain.Posture
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.PrayerHistoryRecord
import com.namazcounter.domain.PrayerHistoryRepository
import com.namazcounter.domain.PrayerQueueState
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
import com.namazcounter.domain.fusion.ActivityState
import com.namazcounter.domain.fusion.CalibrationWizardProgress
import com.namazcounter.domain.fusion.CameraPoseEvidenceEvaluator
import com.namazcounter.domain.fusion.DetectionEngineVersion
import com.namazcounter.domain.fusion.FusionEngine
import com.namazcounter.domain.fusion.FusionStatus
import com.namazcounter.domain.fusion.PrayerPhaseState
import com.namazcounter.domain.fusion.UncertainRakatReason
import com.namazcounter.domain.fusion.trace.FusionTraceSnapshot
import com.namazcounter.platform.ActionGraphStorage
import com.namazcounter.platform.AppPreferences
import com.namazcounter.platform.CameraPoseView
import com.namazcounter.platform.FusionPipelineHost
import com.namazcounter.platform.PhoneDebugRecorder
import com.namazcounter.platform.PhoneWatchSyncBridge
import com.namazcounter.platform.PlatformFeedback
import com.namazcounter.platform.SensorStreamEffect
import com.namazcounter.platform.actionGraphIoDispatcher
import com.namazcounter.platform.currentAppVersionName
import com.namazcounter.platform.launchActionGraphIo
import com.namazcounter.platform.currentLocalClock
import com.namazcounter.platform.currentTimeMillis
import com.namazcounter.platform.probeDeviceSensorHealth
import com.namazcounter.platform.updateLockScreenSensorStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private sealed interface AppRoute {
    data object Onboarding : AppRoute
    data object Picker : AppRoute
    data object Settings : AppRoute
    data class Session(
        val prayer: Prayer,
        val masbuqOffset: Int = 0,
        val prayerQueue: List<Prayer> = emptyList(),
    ) : AppRoute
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
            var selectedQueue by remember { mutableStateOf<List<Prayer>>(emptyList()) }
            var selectedMasbuqOffset by remember { mutableStateOf(0) }
            var showSettings by remember { mutableStateOf(false) }

            val updateTrackingMode: (TrackingMode) -> Unit = { mode ->
                selectedTrackingMode = mode
                AppPreferences.setString("tracking_mode", mode.storageKey)
            }

            // Active prayer sessions always take priority so Settings is never opened over a running session.
            val activePrayer = selected
            val route = when {
                !onboarded -> AppRoute.Onboarding
                activePrayer != null -> AppRoute.Session(activePrayer, selectedMasbuqOffset, selectedQueue)
                showSettings -> AppRoute.Settings
                else -> AppRoute.Picker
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
                            showSettings = false
                            selectedMasbuqOffset = masbuq
                            selectedQueue = emptyList()
                            selected = prayer
                        },
                        onStartQueue = { prayers, masbuq ->
                            if (prayers.isNotEmpty()) {
                                showSettings = false
                                selectedMasbuqOffset = masbuq
                                selectedQueue = prayers
                                selected = prayers.first()
                            }
                        },
                        onOpenSettings = { showSettings = true },
                    )
                    AppRoute.Settings -> SettingsScreen(
                        onBack = { showSettings = false },
                        onOpenGuide = {
                            showSettings = false
                            onboarded = false
                        },
                        onDataDeleted = {
                            selectedTrackingMode = TrackingMode.CAMERA
                            selectedMasbuqOffset = 0
                            selectedQueue = emptyList()
                        },
                    )
                    is AppRoute.Session -> SessionScreen(
                        prayer = currentRoute.prayer,
                        masbuqOffset = currentRoute.masbuqOffset,
                        prayerQueue = currentRoute.prayerQueue,
                        trackingMode = selectedTrackingMode,
                        onTrackingModeChange = updateTrackingMode,
                        onBack = {
                            selected = null
                            selectedQueue = emptyList()
                        }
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
    onStartQueue: (List<Prayer>, Int) -> Unit = { list, m -> list.firstOrNull()?.let { onPick(it, m) } },
    onOpenSettings: () -> Unit = {},
) {
    val strings = LocalAppStrings.current
    val pickerScope = rememberCoroutineScope()
    val watchState by PhoneWatchSyncBridge.state.collectAsState()
    val auditMap by SessionAuditRepository.metadata.collectAsState()
    val isUpdateDownloaded by PlatformStoreActions.isUpdateDownloaded.collectAsState()

    LaunchedEffect(Unit) {
        if (!flexibleUpdateCheckedThisProcess) {
            flexibleUpdateCheckedThisProcess = true
            PlatformStoreActions.checkForFlexibleUpdate()
        }
    }

    var localClock by remember { mutableStateOf(currentLocalClock()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            localClock = currentLocalClock()
        }
    }

    var selectedTab by remember { mutableStateOf(0) } // 0 = Fard, 1 = Sunnah & Nafl, 2 = History
    var customRakats by remember {
        mutableStateOf(
            clampCustomRakatTarget(
                AppPreferences.getString("picker_custom_rakats", "2").toIntOrNull() ?: 2
            )
        )
    }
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
    var prayerQueue by remember { mutableStateOf(PrayerQueueState()) }
    var showTrackingSetupModal by remember { mutableStateOf(false) }
    var showQueueEditorModal by remember { mutableStateOf(false) }
    var showCustomRakatModal by remember { mutableStateOf(false) }
    var showCalibrationCoach by remember { mutableStateOf(false) }
    var showManualEntry by remember { mutableStateOf(false) }
    var selectedHistoryRecord by remember { mutableStateOf<PrayerHistoryRecord?>(null) }
    var historyActionGraphPair by remember { mutableStateOf<Pair<String, FusionTraceSnapshot>?>(null) }
    var walkingGuardEnabled by remember { mutableStateOf(FusionPreferences.loadWalkingGuardEnabled()) }
    var pickerEngineVersion by remember {
        mutableStateOf(
            if (PhoneDebugRecorder.isDebugBuild) FusionPreferences.loadEngineVersion()
            else DetectionEngineVersion.V3
        )
    }

    val currentSalahRec = remember(localClock.hour24, localClock.minute, localClock.dayOfWeekIso, witrRakats) {
        CurrentSalahResolver.resolve(
            hour24 = localClock.hour24,
            minute = localClock.minute,
            dayOfWeekIso = localClock.dayOfWeekIso,
            witrRakats = witrRakats,
        )
    }
    var selectedHeroPrayerId by remember(currentSalahRec.window) {
        mutableStateOf(currentSalahRec.primaryPrayer.id)
    }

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

    val launchQueue: () -> Unit = {
        val prayers = prayerQueue.toPrayerList()
        if (prayers.isNotEmpty()) {
            val first = prayers.first()
            val safeMasbuq = masbuqOffset.coerceIn(0, (first.rakats - 1).coerceIn(0, 3))
            onStartQueue(prayers, safeMasbuq)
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
            if (!showPickerSensorDebug) return@SensorStreamEffect
            pickerSnapshot = snap
            val pocket = pickerPocketDetector.evaluate(snap)
            if (pocket != pickerPocketResult) {
                pickerPocketResult = pocket
            }
            if (pocket.isInPocket != pickerLastPocket) {
                pickerLastPocket = pocket.isInPocket
                pickerLogs = pickerLogBuffer.add("POCKET", pocket.summary, snap.timestampMs)
            }
        }
    )

    val anyModalOpen = showPickerSensorDebug || showCalibrationCoach ||
        showManualEntry || selectedHistoryRecord != null || historyActionGraphPair != null ||
        showTrackingSetupModal || showQueueEditorModal || showCustomRakatModal
    if (!anyModalOpen && selectedTab != 0) {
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

    val foldInfo = rememberDeviceFoldInfo()

    Box(modifier = Modifier.fillMaxSize()) {
    NeoTactileBackground {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
        val layoutSpec = computeAdaptiveLayoutSpec(maxWidth, maxHeight, foldInfo)
        val isDualPanePicker = layoutSpec.isDualPane
        fun resolveEffectivePrayer(p: Prayer): Prayer = when (p.id) {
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
        val resolvedSalahRec = remember(currentSalahRec, witrRakats, taraweehSetSize, strings) {
            currentSalahRec.copy(
                primaryPrayer = resolveEffectivePrayer(currentSalahRec.primaryPrayer),
                quickOptions = currentSalahRec.quickOptions.map(::resolveEffectivePrayer),
                recommendedQueue = currentSalahRec.recommendedQueue.map(::resolveEffectivePrayer),
            )
        }
        val resolvedHeroPrayer = resolvedSalahRec.quickOptions.firstOrNull { it.id == selectedHeroPrayerId }
            ?: resolvedSalahRec.primaryPrayer
        val activeSensorHealth = pickerSnapshot?.health ?: initialSensorHealth
        val clockSubtitle = if (localClock.timeZoneAbbrev.isNotBlank()) {
            "${localClock.formattedTime} · ${localClock.timeZoneAbbrev}"
        } else {
            localClock.formattedTime
        }
        Column(
            modifier = Modifier
                .widthIn(max = layoutSpec.contentMaxWidthDp.dp)
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = layoutSpec.horizontalPaddingDp.dp, vertical = 10.dp)
        ) {
            // Clean Executive Brand Header with compact Mode pill + Settings trigger
            SmoothEntrance(
                delayMillis = 0,
                durationMillis = AppTheme.MotionStandardMs,
                initialOffsetY = 10.dp
            ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left Brand Emblem, Title & Live Local Time
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    NeoConcentricRing(
                        modifier = Modifier.size(40.dp),
                        progress = 0.85f
                    ) {
                        Text(
                            text = "ن",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppTheme.ElectricBlueTop
                        )
                    }

                    Spacer(Modifier.width(10.dp))

                    Column {
                        Text(
                            text = strings.appName,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = AppTheme.TextPrimary,
                            letterSpacing = (-0.4).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = clockSubtitle,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = AppTheme.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompactModeTriggerPill(
                        selectedMode = selectedTrackingMode,
                        isWatchSelected = isWatchSelected,
                        masbuqOffset = masbuqOffset,
                        sensorHealth = activeSensorHealth,
                        onClick = { showTrackingSetupModal = true },
                    )

                    // Single Refined Settings Trigger (>= 48dp touch target)
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("picker_privacy_settings_button")
                            .semantics { contentDescription = strings.settingsTitle }
                            .clip(RoundedCornerShape(16.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.2.dp, AppTheme.PillBorder, RoundedCornerShape(16.dp))
                            .clickable { onOpenSettings() },
                        contentAlignment = Alignment.Center
                    ) {
                        SettingsGearIcon(
                            color = AppTheme.TextPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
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

            @Composable
            fun PickerTabsRow() {
                SmoothEntrance(
                    delayMillis = 45,
                    durationMillis = AppTheme.MotionStandardMs,
                    initialOffsetY = 10.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(
                            if (layoutSpec.widthTier == WindowWidthTier.COMPACT_COVER) 6.dp else 8.dp
                        )
                    ) {
                        NeoTactileButton(
                            text = strings.fardTab,
                            onClick = { selectedTab = 0 },
                            isActive = selectedTab == 0,
                            height = 48.dp,
                            modifier = Modifier.weight(1f)
                        )
                        NeoTactileButton(
                            text = strings.sunnahTab,
                            onClick = { selectedTab = 1 },
                            isActive = selectedTab == 1,
                            height = 48.dp,
                            modifier = Modifier.weight(1f)
                        )
                        NeoTactileButton(
                            text = strings.historyTab,
                            onClick = { selectedTab = 2 },
                            isActive = selectedTab == 2,
                            height = 48.dp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            @Composable
            fun PickerHeroOrWatchCard() {
                if (isWatchSelected) {
                    WatchCompanionCard(
                        watchState = watchState,
                        launchPrayer = resolvedHeroPrayer,
                        masbuqOffset = masbuqOffset,
                        onRefresh = { PhoneWatchSyncBridge.refreshConnection() },
                        onLaunchOnWatch = { launchPrayer(resolvedHeroPrayer) },
                        onOpenCalibrationCoach = {
                            showCalibrationCoach = true
                            PhoneWatchSyncBridge.openWatchCalibrationCoach()
                        }
                    )
                } else {
                    SmoothEntrance(
                        delayMillis = 35,
                        durationMillis = AppTheme.MotionStandardMs,
                        initialOffsetY = 10.dp
                    ) {
                        CurrentSalahHeroCard(
                            clock = localClock,
                            recommendation = resolvedSalahRec,
                            selectedHeroPrayer = resolvedHeroPrayer,
                            onSelectHeroPrayer = { chosen -> selectedHeroPrayerId = chosen.id },
                            onStartPrayer = launchPrayer,
                            onQueueFullSalah = { queueList ->
                                prayerQueue = prayerQueue.replaceWith(queueList)
                            },
                        )
                    }
                }
            }

            if (!isDualPanePicker) {
                PickerTabsRow()
                Spacer(Modifier.height(12.dp))
            }

            val rtlSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1

            @Composable
            fun PickerTabbedContent(modifier: Modifier = Modifier) {
            AnimatedContent(
                targetState = selectedTab,
                modifier = modifier,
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
                // Clean, breathable LazyColumn for Fard / Sunnah tabs
                val tabList = if (tab == 0) fardPrayers else otherPrayers

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 10.dp)
                ) {
                    if (!isDualPanePicker && tab == 0) {
                        item(key = "picker_hero_or_watch") {
                            PickerHeroOrWatchCard()
                        }
                    }

                    itemsIndexed(tabList, key = { _, p -> p.id }) { index, p ->
                        val effectivePrayer = resolveEffectivePrayer(p)
                        val isCurrentSalahRow = p.id == resolvedSalahRec.primaryPrayer.id
                        val prayerDisplayName = strings.getPrayerName(p.id, p.name)
                        SmoothEntrance(
                            delayMillis = 45 + (index.coerceAtMost(5)) * 30,
                            durationMillis = AppTheme.MotionStandardMs,
                            initialOffsetY = 10.dp
                        ) {
                        NeoGlassSlab(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("picker_prayer_card_${p.id}")
                                .then(
                                    if (isCurrentSalahRow) {
                                        Modifier.border(
                                            1.4.dp,
                                            AppTheme.AccentEmerald.copy(alpha = 0.65f),
                                            RoundedCornerShape(20.dp),
                                        )
                                    } else {
                                        Modifier
                                    }
                                ),
                            shape = RoundedCornerShape(20.dp),
                            backgroundColor = AppTheme.NeoGlassBackground,
                            hasNeonGlow = isCurrentSalahRow,
                            onClick = { launchPrayer(effectivePrayer) }
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    PrayerMonogramBadge(
                                        displayName = prayerDisplayName,
                                        language = AppLocale.currentLanguage,
                                    )

                                    Spacer(Modifier.width(12.dp))

                                    Column(Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = prayerDisplayName,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 16.sp,
                                                color = AppTheme.TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (isCurrentSalahRow) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(AppTheme.AccentEmerald.copy(alpha = 0.16f))
                                                        .border(
                                                            1.dp,
                                                            AppTheme.AccentEmerald.copy(alpha = 0.55f),
                                                            RoundedCornerShape(8.dp),
                                                        )
                                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                                ) {
                                                    Text(
                                                        text = strings.currentSalahNowBadge,
                                                        fontSize = 9.5.sp,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        color = AppTheme.AccentEmerald,
                                                        letterSpacing = 0.5.sp,
                                                    )
                                                }
                                            }
                                        }
                                        val detailStr = if (p.id == "witr" || p.id == "taraweeh") {
                                            effectivePrayer.detail
                                        } else {
                                            strings.getPrayerDetail(p.id, p.detail)
                                        }
                                        if (detailStr.isNotEmpty()) {
                                            Text(
                                                text = detailStr,
                                                fontSize = 12.sp,
                                                color = AppTheme.TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }

                                    Spacer(Modifier.width(8.dp))

                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(AppTheme.PillBackground)
                                            .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(10.dp))
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                    ) {
                                        Text(
                                            text = "${effectivePrayer.rakats}${strings.pickerRakatUnitShort}",
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 12.sp,
                                            color = AppTheme.ElectricBlueTop,
                                        )
                                    }

                                    Spacer(Modifier.width(6.dp))

                                    // Accessible 48dp quick-add to continuous queue button
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("picker_queue_add_${p.id}")
                                            .semantics {
                                                contentDescription = "${strings.queueAddContentDesc}: $prayerDisplayName"
                                            }
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(AppTheme.ElectricBlueTop.copy(alpha = 0.12f))
                                            .border(
                                                1.dp,
                                                AppTheme.ElectricBlueTop.copy(alpha = 0.45f),
                                                RoundedCornerShape(14.dp),
                                            )
                                            .clickable {
                                                prayerQueue = prayerQueue.enqueue(effectivePrayer)
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "+",
                                            fontSize = 20.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = AppTheme.ElectricBlueTop,
                                        )
                                    }
                                }

                                if (p.id == "witr" || p.id == "taraweeh") {
                                    val options = if (p.id == "witr") listOf(1, 3) else listOf(2, 4)
                                    val currentVal = if (p.id == "witr") witrRakats else taraweehSetSize
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        options.forEach { opt ->
                                            val active = opt == currentVal
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                                    .testTag("picker_${p.id}_$opt")
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(
                                                        if (active) AppTheme.ElectricBlueTop.copy(alpha = 0.20f)
                                                        else AppTheme.PillBackground
                                                    )
                                                    .border(
                                                        1.2.dp,
                                                        if (active) AppTheme.ElectricBlueTop else AppTheme.PillBorder,
                                                        RoundedCornerShape(12.dp)
                                                    )
                                                    .clickable {
                                                        if (p.id == "witr") {
                                                            witrRakats = opt
                                                            AppPreferences.setString("picker_witr_rakats", opt.toString())
                                                        } else {
                                                            taraweehSetSize = opt
                                                            AppPreferences.setString("picker_taraweeh_set_size", opt.toString())
                                                        }
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = if (p.id == "taraweeh") {
                                                        strings.pickerTaraweehSetPill.replace("%d", opt.toString())
                                                    } else {
                                                        "$opt ${strings.rakatsLabel}"
                                                    },
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp,
                                                    color = if (active) AppTheme.ElectricBlueTop else AppTheme.TextSecondary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        }
                    }

                    if (!isDualPanePicker) {
                        item(key = "picker_custom_rakat_row") {
                            val chevron = if (LocalLayoutDirection.current == LayoutDirection.Rtl) "‹" else "›"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 52.dp)
                                    .testTag("picker_open_custom_rakat_button")
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(AppTheme.PillBackground)
                                    .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(18.dp))
                                    .clickable { showCustomRakatModal = true }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = strings.pickerCustomRakatAction,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AppTheme.TextPrimary,
                                    )
                                    Text(
                                        text = strings.customSession,
                                        fontSize = 11.5.sp,
                                        color = AppTheme.TextSecondary,
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "$customRakats ${strings.rakatsLabel}",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = AppTheme.ElectricBlueTop,
                                    )
                                    Text(
                                        text = chevron,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AppTheme.TextSecondary,
                                    )
                                }
                            }
                        }
                    }

                    if (tab == 1) {
                        item(key = "janazah_note") {
                            JanazahUnsupportedBanner()
                        }
                    }
                }

                if (!isDualPanePicker) {
                    AnimatedVisibility(
                        visible = !prayerQueue.isEmpty,
                        enter = fadeIn(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)) +
                            slideInVertically(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)) { it / 2 },
                        exit = fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
                            slideOutVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) { it / 2 },
                    ) {
                        ContinuousQueueDockBar(
                            queueState = prayerQueue,
                            onEditQueue = { showQueueEditorModal = true },
                            onClearQueue = { prayerQueue = prayerQueue.clear() },
                            onStartQueue = launchQueue,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
            }
            }
            }

            if (isDualPanePicker) {
                // Hinge-safe Two-Pane Book / Unfolded / Tablet Layout
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("picker_dual_pane_layout"),
                    horizontalArrangement = Arrangement.spacedBy(layoutSpec.hingeGapDp.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(layoutSpec.primaryPaneWeight)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PickerHeroOrWatchCard()
                        AnimatedVisibility(visible = !prayerQueue.isEmpty) {
                            ContinuousQueueDockBar(
                                queueState = prayerQueue,
                                onEditQueue = { showQueueEditorModal = true },
                                onClearQueue = { prayerQueue = prayerQueue.clear() },
                                onStartQueue = launchQueue,
                            )
                        }
                        QuickRakatTargetSelector(
                            selectedRakats = customRakats,
                            onSelectRakats = { chosen ->
                                val clamped = clampCustomRakatTarget(chosen)
                                customRakats = clamped
                                AppPreferences.setString("picker_custom_rakats", clamped.toString())
                            },
                            onStart = { launchPrayer(Prayers.custom(customRakats)) },
                            isWatchSelected = isWatchSelected,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                        Spacer(Modifier.height(6.dp))
                    }

                    Column(
                        modifier = Modifier
                            .weight(layoutSpec.secondaryPaneWeight)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PickerTabsRow()
                        PickerTabbedContent(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        )
                    }
                }
            } else {
                PickerTabbedContent(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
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
            onClose = { showPickerSensorDebug = false },
            engineVersion = pickerEngineVersion,
            onEngineVersionChange = if (PhoneDebugRecorder.isDebugBuild) {
                { next ->
                    pickerEngineVersion = next
                    FusionPreferences.saveEngineVersion(next)
                }
            } else {
                null
            },
        )
    }

    if (showCalibrationCoach) {
        CalibrationCoachModal(
            onOpenOnWatch = { PhoneWatchSyncBridge.openWatchCalibrationCoach() },
            onDismiss = { showCalibrationCoach = false }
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
        val hasSavedActionGraph by produceState(initialValue = false, key1 = currentRecord.id) {
            value = withContext(actionGraphIoDispatcher()) {
                ActionGraphStorage.hasTrace(currentRecord.id)
            }
        }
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
            hasActionGraph = hasSavedActionGraph,
            onOpenActionGraph = {
                val targetId = currentRecord.id
                pickerScope.launch {
                    val loaded = withContext(actionGraphIoDispatcher()) {
                        ActionGraphStorage.loadTrace(targetId)
                    }
                    if (loaded != null) {
                        historyActionGraphPair = targetId to loaded
                    }
                }
            },
            onDelete = {
                val targetId = currentRecord.id
                SessionAuditRepository.deleteSessionWithTombstone(targetId)
                launchActionGraphIo {
                    ActionGraphStorage.deleteTrace(targetId)
                }
                selectedHistoryRecord = null
            },
            onDismiss = { selectedHistoryRecord = null }
        )
    }

    val historyGraph = historyActionGraphPair
    if (historyGraph != null) {
        ActionGraphScreen(
            snapshot = historyGraph.second,
            liveUpdates = false,
            onShare = { snap ->
                withContext(actionGraphIoDispatcher()) {
                    ActionGraphStorage.shareActionGraph(snap, historyGraph.first)
                }
            },
            onClose = { historyActionGraphPair = null },
        )
    }

    if (showTrackingSetupModal) {
        TrackingSetupModal(
            selectedMode = selectedTrackingMode,
            onSelectMode = { mode ->
                isWatchSelected = false
                AppPreferences.setBoolean("picker_watch_selected", false)
                onSelectTrackingMode(mode)
            },
            sensorHealth = pickerSnapshot?.health ?: initialSensorHealth,
            onInspectSensors = { showPickerSensorDebug = true },
            isWatchSelected = isWatchSelected,
            onSelectWatch = if (watchState.isSupported) {
                {
                    isWatchSelected = true
                    AppPreferences.setBoolean("picker_watch_selected", true)
                    PhoneWatchSyncBridge.refreshConnection()
                }
            } else {
                null
            },
            walkingGuardEnabled = walkingGuardEnabled,
            onWalkingGuardChange = { enabled ->
                walkingGuardEnabled = enabled
                FusionPreferences.saveWalkingGuardEnabled(enabled)
            },
            masbuqOffset = masbuqOffset,
            onSelectMasbuqOffset = { masbuqOffset = it },
            onDismiss = { showTrackingSetupModal = false },
        )
    }

    if (showQueueEditorModal) {
        PrayerQueueEditorModal(
            queueState = prayerQueue,
            customRakats = customRakats,
            onSelectCustomRakats = { chosen ->
                val clamped = clampCustomRakatTarget(chosen)
                customRakats = clamped
                AppPreferences.setString("picker_custom_rakats", clamped.toString())
            },
            onAddCustomToQueue = { customPrayer ->
                prayerQueue = prayerQueue.enqueue(customPrayer)
            },
            onMoveUp = { idx -> prayerQueue = prayerQueue.moveUp(idx) },
            onMoveDown = { idx -> prayerQueue = prayerQueue.moveDown(idx) },
            onRemoveAt = { idx -> prayerQueue = prayerQueue.removeAt(idx) },
            onClear = { prayerQueue = prayerQueue.clear() },
            onStartQueue = {
                showQueueEditorModal = false
                launchQueue()
            },
            onDismiss = { showQueueEditorModal = false },
        )
    }

    if (showCustomRakatModal) {
        CustomRakatModal(
            selectedRakats = customRakats,
            onSelectRakats = { chosen ->
                val clamped = clampCustomRakatTarget(chosen)
                customRakats = clamped
                AppPreferences.setString("picker_custom_rakats", clamped.toString())
            },
            onStart = { launchPrayer(Prayers.custom(customRakats)) },
            onAddToQueue = { customPrayer ->
                prayerQueue = prayerQueue.enqueue(customPrayer)
            },
            isWatchSelected = isWatchSelected,
            onDismiss = { showCustomRakatModal = false },
        )
    }
    }
}

/**
 * Grace window during brief keypoint occlusions (e.g. deep Sajda) before resetting
 * [PrayerSession] via [PrayerSession.holdForContextGuard], letting [PostureStabilizer] hold state.
 */
internal const val CAMERA_TARGET_LOST_GRACE_MS = 2_500L

/**
 * Returns true when Camera Mode should render the subtle HUD hold pill explaining why
 * counting is momentarily paused by [CameraContextGuard].
 */
internal fun shouldShowCameraGuardHoldPill(
    usesCamera: Boolean,
    reason: CameraGuardReason,
): Boolean = usesCamera && (
    reason == CameraGuardReason.CHECKING_SCREEN ||
        reason == CameraGuardReason.PHONE_MOVING
    )

@Composable
private fun SessionScreen(
    prayer: Prayer,
    masbuqOffset: Int = 0,
    prayerQueue: List<Prayer> = emptyList(),
    trackingMode: TrackingMode,
    onTrackingModeChange: (TrackingMode) -> Unit,
    onBack: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val appVersion = remember { currentAppVersionName() }
    val activeQueue = remember(prayer, prayerQueue) {
        if (prayerQueue.isNotEmpty()) prayerQueue else listOf(prayer)
    }
    var queueIndex by remember(activeQueue) { mutableStateOf(0) }
    val isQueuedSession = activeQueue.size > 1
    fun activePrayerLive(): Prayer = activeQueue[queueIndex.coerceIn(0, activeQueue.lastIndex)]
    fun isTaraweehLive(): Boolean = activePrayerLive().id == "taraweeh"
    val activePrayer = activePrayerLive()
    val isTaraweeh = activePrayer.id == "taraweeh"
    val nextQueuedPrayer = activeQueue.getOrNull(queueIndex + 1)
    val firstPrayer = activeQueue.first()
    val initialMasbuq = masbuqOffset.coerceIn(0, (firstPrayer.rakats - 1).coerceAtLeast(0))
    val session = remember(activeQueue, initialMasbuq) {
        PrayerSession(firstPrayer).apply {
            if (initialMasbuq > 0) {
                startFrom(initialMasbuq + 1)
            }
        }
    }
    val state by session.state.collectAsState()
    val c = state.counter
    var reachedTargetInCurrentQueueItem by remember(session, queueIndex) { mutableStateOf(false) }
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
    var engineVersion by remember {
        mutableStateOf(
            if (PhoneDebugRecorder.isDebugBuild) FusionPreferences.loadEngineVersion()
            else DetectionEngineVersion.V3
        )
    }
    val isV3 = engineVersion == DetectionEngineVersion.V3
    val walkingGuardEnabled = remember { FusionPreferences.loadWalkingGuardEnabled() }
    var motionFirstEnabled by remember { mutableStateOf(FusionPreferences.loadMotionFirstEnabled()) }
    var savedProfile by remember(trackingMode) {
        mutableStateOf(FusionPreferences.loadCalibrationProfile(trackingMode))
    }
    val fusionHost = remember(session, trackingMode) {
        val loaded = FusionPreferences.loadCalibrationProfile(trackingMode)
        val loadedTempo = FusionPreferences.loadTempoModelEncoded(trackingMode)
        val loadedBodyModel = FusionPreferences.loadBodyModelEncoded(trackingMode)
        FusionPipelineHost(
            FusionEngine(initialMode = trackingMode).apply {
                this.motionFirstEnabled = motionFirstEnabled
                applyCalibrationProfile(loaded)
                setRequireManualStandingAnchor(
                    trackingMode.isPocket &&
                        !initialSensorHealth.proximity.isUsable &&
                        !initialSensorHealth.light.isUsable
                )
                if (loadedTempo.isNotBlank()) {
                    loadTempoModel(loadedTempo)
                }
                if (loadedBodyModel.isNotBlank()) {
                    loadBodyModel(loadedBodyModel)
                }
                setTargetRakats(session.state.value.counter.target)
                val currentCompleted = session.state.value.counter.completed
                if (currentCompleted > 0) {
                    resetCycleForNewStart(currentCompleted)
                }
            }
        )
    }
    LaunchedEffect(c.target, fusionHost) {
        fusionHost.withEngine { it.setTargetRakats(c.target) }
    }
    val v3PocketDetector = remember(session, trackingMode) { PocketEnclosureDetector() }
    var fusionStatus by remember(session, trackingMode) { mutableStateOf<FusionStatus?>(null) }
    var workerDegraded by remember(session, trackingMode) { mutableStateOf(false) }
    var lowerOcclusionTipDismissed by remember(session, trackingMode) { mutableStateOf(false) }
    var cameraFps by remember(session) { mutableStateOf(0) }
    val cameraFpsWindow = remember(session) { LongArray(2) }
    var reviewTimelineEntries by remember(session) { mutableStateOf<List<SessionReviewTimelineEntry>>(emptyList()) }
    var hasReviewAttentionEvents by remember(session) { mutableStateOf(false) }
    var wizardActive by remember(session, trackingMode, isV3) {
        // Issue 3: never auto-block the session on start; user opens calibration from the session HUD
        mutableStateOf(false)
    }
    var wizardQuickOnly by remember(session, trackingMode) { mutableStateOf(false) }
    var wizardProgress by remember(session, trackingMode) { mutableStateOf<CalibrationWizardProgress?>(null) }
    var lastSeenAnchorLockedCount by remember(session, trackingMode) { mutableStateOf(0) }
    var cameraRotationDeg by remember(session) { mutableStateOf(0) }
    val mappedGravityBuf = remember(session) { FloatArray(3) }
    var manualStandCountdownSec by remember(session, trackingMode) { mutableStateOf(0) }
    var showUncertainToast by remember(session) { mutableStateOf(false) }
    var uncertainToastNonce by remember(session) { mutableStateOf(0) }
    var uncertainToastReasonBits by remember(session) { mutableStateOf(UncertainRakatReason.NONE) }
    var isRecordingCsv by remember { mutableStateOf(PhoneDebugRecorder.isRecording) }
    var hasRecordedCsv by remember { mutableStateOf(PhoneDebugRecorder.lastRecordingPath != null) }

    LaunchedEffect(manualStandCountdownSec) {
        if (manualStandCountdownSec > 0) {
            delay(1000L)
            val next = manualStandCountdownSec - 1
            manualStandCountdownSec = next
            if (next == 0) {
                fusionHost.withEngine { it.confirmManualStandingAnchor() }
            }
        }
    }

    LaunchedEffect(uncertainToastNonce) {
        if (uncertainToastNonce > 0) {
            showUncertainToast = true
            delay(6000L)
            showUncertainToast = false
        }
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
    val latestSnapshotRef = remember(session) { arrayOfNulls<SensorSnapshot>(1) }
    var latestSensorHealth by remember(session) { mutableStateOf(initialSensorHealth) }
    var latestSnapshot by remember(session) { mutableStateOf<SensorSnapshot?>(null) }
    val debugLogBuffer = remember(session) { SensorDebugLogBuffer(maxEntries = 60) }
    var debugLogs by remember(session) { mutableStateOf<List<SensorDebugLogEntry>>(emptyList()) }
    var showSensorDebug by remember(session) { mutableStateOf(false) }
    var showLiveActionGraph by remember(session) { mutableStateOf(false) }
    var reviewActionGraphSnapshot by remember(session) { mutableStateOf<FusionTraceSnapshot?>(null) }
    LaunchedEffect(showSensorDebug) {
        if (showSensorDebug) {
            latestSnapshot = latestSnapshotRef[0]
            if (!trackingMode.usesCamera && !isV3) {
                sensorStatus = sensorClassifier.status
            }
        }
    }
    var lastLoggedGuardReason by remember(session) { mutableStateOf(CameraGuardReason.CLEAR) }
    var lastLoggedPocketIn by remember(session, trackingMode) { mutableStateOf(false) }
    var lastLoggedHealthWarn by remember(session, trackingMode) { mutableStateOf<String?>(null) }

    var pocketShieldActive by remember(session, trackingMode) { mutableStateOf(false) }
    var manuallyUnlockedAt by remember(session, trackingMode) { mutableStateOf(0L) }
    var lastCalibrationEpoch by remember(session, trackingMode) { mutableStateOf(0) }
    var cameraLensMode by remember(session) { mutableStateOf(loadPersistedCameraLensMode()) }
    var dualCameraCapabilities by remember(session) { mutableStateOf(DualCameraCapabilities()) }

    fun hasUnsavedMeaningfulWork(): Boolean {
        val currentCompleted = session.state.value.counter.completed
        return currentCompleted > activeMasbuqOffset ||
            hasPerformedProgress ||
            hasReviewAttentionEvents ||
            (isTaraweehLive() && taraweehCumulativeRakats > 0)
    }

    // Block hardware back while touch-locked inside a pocket; otherwise open Post-Session Review if real progress happened
    BackHandler(enabled = !showSensorDebug && !showLiveActionGraph && reviewActionGraphSnapshot == null && !showReviewModal && !wizardActive) {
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
        mutableStateOf("${activeSessionTimestamp}_${firstPrayer.id}_0")
    }
    // Track true sensor/AI-detected rakats separately from live HUD +1/-1 manual adjustments
    var autoDetectedRakats by remember(session) {
        mutableStateOf(initialMasbuq)
    }
    var liveCorrectionEvents by remember(session) {
        mutableStateOf<List<CorrectionEvent>>(emptyList())
    }

    val notificationPermission = rememberNotificationPermissionState()
    val latestStrings by rememberUpdatedState(strings)
    fun currentHistoryPrayerName(): String {
        val current = activePrayerLive()
        return if (current.id == "taraweeh") "${current.name} #$taraweehSetNumber" else current.name
    }

    fun localizedTrackingModeShort(mode: TrackingMode, appStrings: AppStrings): String = when (mode) {
        TrackingMode.CAMERA -> appStrings.modeCameraShort
        TrackingMode.POCKET_CHEST -> appStrings.modeChestShort
        TrackingMode.POCKET_TROUSER -> appStrings.modeTrouserShort
        TrackingMode.PRAYER_MAT -> appStrings.modeMatShort
    }

    fun currentLocalizedPrayerTitle(appStrings: AppStrings): String {
        val current = activePrayerLive()
        val localizedBase = appStrings.getPrayerName(current.id, current.name)
        return if (current.id == "taraweeh") "$localizedBase #$taraweehSetNumber" else localizedBase
    }

    // Issue 3: update lock-screen status & auto-dismiss calibration after 60 s inactivity
    LaunchedEffect(wizardActive, wizardQuickOnly, trackingMode, isV3) {
        if (isV3 && wizardActive) {
            wizardProgress = null
            fusionHost.withEngine { it.startCalibrationWizard(quickReanchorOnly = wizardQuickOnly) }
            val s = latestStrings
            val cnt = session.state.value.counter
            updateLockScreenSensorStatus(
                title = "${currentLocalizedPrayerTitle(s)} • ${cnt.completed}/${cnt.target} ${s.rakatsLabel}",
                detail = s.notifCalibratingNotCounting,
                immediate = true,
            )
            delay(60_000L)
            if (wizardActive) {
                wizardActive = false
                wizardQuickOnly = false
                debugLogs = debugLogBuffer.add("CALIB", "Wizard timed out after 60 s — resumed counting", currentTimeMillis())
            }
        } else {
            fusionHost.withEngine { it.cancelCalibrationWizard() }
            wizardProgress = null
        }
    }

    fun persistCurrentSessionSnapshot(
        completedRakats: Int,
        targetRakats: Int,
        missedRukuCount: Int,
        confidenceName: String,
        corrections: List<CorrectionEvent> = liveCorrectionEvents,
    ) {
        val taraweehNow = isTaraweehLive()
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
                taraweehSetNumber = if (taraweehNow) taraweehSetNumber else 0,
                taraweehCumulativeRakats = if (taraweehNow) taraweehCumulativeRakats + completedRakats else 0,
            ),
        )
        val traceSnap = fusionHost.withEngine { it.snapshotTrace(appVersion, targetRakats) }
        val traceSessionId = activeSessionId
        if (traceSnap.sampleCount > 0 || traceSnap.events.isNotEmpty()) {
            launchActionGraphIo {
                ActionGraphStorage.saveTrace(traceSessionId, traceSnap)
            }
        }
    }

    /** Saves Action Graph diagnostics for any session >= 30 s, even with 0 counted rakats, without adding to history. */
    fun saveActionGraphIfLongSession(targetRakats: Int) {
        if ((currentTimeMillis() - activeSessionTimestamp) < 30_000L) return
        val traceSnap = fusionHost.withEngine { it.snapshotTrace(appVersion, targetRakats) }
        val traceSessionId = activeSessionId
        if (traceSnap.sampleCount > 0 || traceSnap.events.isNotEmpty()) {
            launchActionGraphIo {
                ActionGraphStorage.saveTrace(traceSessionId, traceSnap)
            }
        }
    }

    fun advanceToNextQueuedPrayer(preserveStandingQiyam: Boolean) {
        val nextIdx = queueIndex + 1
        val nextPrayer = activeQueue.getOrNull(nextIdx) ?: return
        val latest = session.state.value.counter
        if (latest.completed > activeMasbuqOffset || (hasPerformedProgress && latest.completed > 0)) {
            persistCurrentSessionSnapshot(
                completedRakats = latest.completed,
                targetRakats = latest.target,
                missedRukuCount = latest.rakatsWithoutRuku,
                confidenceName = latest.confidence.name,
            )
        }
        val now = currentTimeMillis()
        queueIndex = nextIdx
        activeMasbuqOffset = 0
        taraweehSetNumber = 1
        taraweehCumulativeRakats = 0
        resetSequence += 1
        activeSessionTimestamp = now
        activeSessionId = "${now}_${nextPrayer.id}_$resetSequence"
        autoDetectedRakats = 0
        liveCorrectionEvents = emptyList()
        reviewTimelineEntries = emptyList()
        hasReviewAttentionEvents = false
        hasPerformedProgress = false
        reachedTargetInCurrentQueueItem = false
        session.setPrayer(nextPrayer)
        fusionHost.withEngine { eng ->
            eng.setTargetRakats(nextPrayer.rakats)
            if (preserveStandingQiyam) {
                eng.setCompletedRakats(0)
                eng.resetTraceForNewSession()
            } else {
                eng.resetCycleForNewStart(0)
            }
        }
        PlatformFeedback.calibrated()
        debugLogs = debugLogBuffer.add(
            category = "QUEUE",
            message = "Advanced to ${nextPrayer.name} (${nextIdx + 1}/${activeQueue.size})",
            timestampMs = now,
        )
        if (!trackingMode.usesCamera) {
            val s = latestStrings
            updateLockScreenSensorStatus(
                title = "${s.getPrayerName(nextPrayer.id, nextPrayer.name)} • 0/${nextPrayer.rakats} ${s.rakatsLabel}",
                detail = s.sessionQueueStepBadge
                    .replace("%1", (nextIdx + 1).toString())
                    .replace("%2", activeQueue.size.toString()),
                immediate = true,
            )
        }
    }

    // Fiqh-safe hands-free continuous queue progression in full-body V3 modes:
    // Never auto-advances on a blind timer (worshippers sit for Tashahhud/Dua or Sajda Sahw).
    // Arms only once the target is reached in TASHAHHUD, then advances when the worshipper stands
    // back up into QIYAM for 600 ms so the new Qiyam begins Rakat 1 of the next queued Namaz seamlessly.
    val currentPhaseState = fusionStatus?.currentState
    LaunchedEffect(
        isQueuedSession,
        isV3,
        trackingMode,
        queueIndex,
        c.completed,
        c.target,
        currentPhaseState,
        showReviewModal,
        state.paused,
    ) {
        if (!isQueuedSession || nextQueuedPrayer == null || !isV3 || trackingMode == TrackingMode.PRAYER_MAT) {
            return@LaunchedEffect
        }
        if (c.completed < c.target) {
            reachedTargetInCurrentQueueItem = false
            return@LaunchedEffect
        }
        if (showReviewModal || state.paused) return@LaunchedEffect
        if (currentPhaseState == PrayerPhaseState.TASHAHHUD) {
            reachedTargetInCurrentQueueItem = true
        } else if (reachedTargetInCurrentQueueItem && currentPhaseState == PrayerPhaseState.QIYAM) {
            delay(600L)
            if (
                !showReviewModal &&
                !session.state.value.paused &&
                fusionStatus?.currentState == PrayerPhaseState.QIYAM &&
                session.state.value.counter.completed >= session.state.value.counter.target
            ) {
                advanceToNextQueuedPrayer(preserveStandingQiyam = true)
            }
        }
    }

    // Immediate non-visual haptic confirmation, lock-screen notification updates, and history saving.
    // Wired directly to PrayerSession.onEvent so everything fires synchronously even while screen is locked!
    DisposableEffect(session, trackingMode, activeSessionId, activeSessionTimestamp, taraweehSetNumber, isV3, queueIndex) {
        session.onEvent = { event ->
            val s = latestStrings
            when (event) {
                is SessionEvent.PostureChanged -> {
                    when (event.current) {
                        Posture.RUKU -> PlatformFeedback.stepRuku(trackingMode)
                        Posture.SAJDA -> PlatformFeedback.stepSajda(trackingMode)
                        else -> PlatformFeedback.postureTransition(event.current)
                    }
                    val ts = event.nowMs.takeIf { it > 0L } ?: currentTimeMillis()
                    debugLogs = debugLogBuffer.add(
                        category = "POSTURE",
                        message = "${event.previous.name} -> ${event.current.name}",
                        timestampMs = ts
                    )
                    if (!trackingMode.usesCamera) {
                        val snap = session.state.value.counter
                        updateLockScreenSensorStatus(
                            title = "${currentLocalizedPrayerTitle(s)} • ${snap.completed}/${snap.target} ${s.rakatsLabel}",
                            detail = s.notifPostureDetected
                                .replace("%1", localizedTrackingModeShort(trackingMode, s))
                                .replace("%2", s.getPostureName(event.current))
                        )
                    }
                }
                is SessionEvent.RakatCompleted -> {
                    hasPerformedProgress = true
                    autoDetectedRakats += 1
                    if (event.reachedTarget) {
                        PlatformFeedback.prayerCompleted()
                    } else {
                        PlatformFeedback.stepRakatCounted(trackingMode)
                    }
                    val latest = session.state.value.counter
                    persistCurrentSessionSnapshot(
                        completedRakats = latest.completed,
                        targetRakats = latest.target,
                        missedRukuCount = latest.rakatsWithoutRuku,
                        confidenceName = latest.confidence.name,
                    )
                    val ts = event.nowMs.takeIf { it > 0L } ?: currentTimeMillis()
                    val entryKind = when {
                        event.isBridgedOcclusion -> SessionReviewTimelineKind.RAKAT_BRIDGED
                        event.confidence == CounterConfidence.HIGH -> SessionReviewTimelineKind.RAKAT_HIGH
                        else -> SessionReviewTimelineKind.RAKAT_MEDIUM
                    }
                    if (event.isBridgedOcclusion) {
                        hasReviewAttentionEvents = true
                    }
                    val titleSuffix = if (event.isExtraBeyondTarget) " • ${s.sessionExtraRakatBeyondTarget}" else ""
                    val entryDetail = when {
                        event.isBridgedOcclusion -> s.fusionBridgedOcclusionLabel
                        else -> localizedCountedConfidenceLabel(event.confidence, s)
                    }
                    reviewTimelineEntries = reviewTimelineEntries + SessionReviewTimelineEntry(
                        title = "#${event.completed} ${s.rakatsLabel}$titleSuffix",
                        detail = entryDetail,
                        kind = entryKind,
                        timestampMs = ts,
                    )
                    debugLogs = debugLogBuffer.add(
                        category = "RAKAT",
                        message = "Rakat ${event.completed}/${event.target} completed" +
                            if (event.reachedTarget) " • Target reached!" else "",
                        timestampMs = ts
                    )
                    if (!trackingMode.usesCamera) {
                        val baseDetail = if (event.reachedTarget) {
                            s.notifTargetCompleted
                        } else {
                            s.notifTrackingActive.replace("%1", localizedTrackingModeShort(trackingMode, s))
                        }
                        val confLabel = if (isV3) localizedCountedConfidenceLabel(latest.confidence, s) else null
                        val notifDetail = if (confLabel != null) "$baseDetail • $confLabel" else baseDetail
                        updateLockScreenSensorStatus(
                            title = "${currentLocalizedPrayerTitle(s)} • ${event.completed}/${event.target} ${s.rakatsLabel}",
                            detail = notifDetail,
                            immediate = true,
                        )
                    }
                }
                is SessionEvent.UncertainRakat -> {
                    uncertainToastReasonBits = event.reasonBits
                    uncertainToastNonce += 1
                    hasReviewAttentionEvents = true
                    val ts = event.nowMs.takeIf { it > 0L } ?: currentTimeMillis()
                    reviewTimelineEntries = reviewTimelineEntries + SessionReviewTimelineEntry(
                        title = s.fusionConfidenceUncertain,
                        detail = localizedUncertainReason(event.reasonBits, s),
                        kind = SessionReviewTimelineKind.UNCERTAIN,
                        timestampMs = ts,
                    )
                    debugLogs = debugLogBuffer.add(
                        category = "RAKAT",
                        message = "Uncertain rakat (score=${(event.score * 100f).roundToInt()}%, ${event.reason})",
                        timestampMs = ts,
                    )
                }
                is SessionEvent.MissedSujood -> {
                    hasReviewAttentionEvents = true
                    val ts = event.nowMs.takeIf { it > 0L } ?: currentTimeMillis()
                    reviewTimelineEntries = reviewTimelineEntries + SessionReviewTimelineEntry(
                        title = s.fusionConfidenceUncertain,
                        detail = s.reviewMissedSujoodLabel,
                        kind = SessionReviewTimelineKind.MISSED_SUJOOD,
                        timestampMs = ts,
                    )
                    debugLogs = debugLogBuffer.add(
                        category = "RAKAT",
                        message = "Missed second Sajda warning",
                        timestampMs = ts,
                    )
                }
                is SessionEvent.SajdaSahwDetected -> {
                    if (trackingMode == TrackingMode.PRAYER_MAT) {
                        hasReviewAttentionEvents = true
                    }
                    val ts = event.nowMs.takeIf { it > 0L } ?: currentTimeMillis()
                    reviewTimelineEntries = reviewTimelineEntries + SessionReviewTimelineEntry(
                        title = s.sajdaSahwLabel,
                        detail = null,
                        kind = SessionReviewTimelineKind.SAJDA_SAHW,
                        timestampMs = ts,
                    )
                    debugLogs = debugLogBuffer.add(
                        category = "RAKAT",
                        message = "Sajda Sahw detected (0 extra rakats)",
                        timestampMs = ts,
                    )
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
        queueIndex,
    ) {
        if (sessionDiscarded || sessionReviewedAndFinalized) return@LaunchedEffect
        val latest = session.state.value.counter
        if (latest.completed <= 0) {
            PrayerHistoryRepository.deleteSession(activeSessionId)
            SessionAuditRepository.deleteAudit(activeSessionId, recordTombstone = false)
            saveActionGraphIfLongSession(latest.target)
            return@LaunchedEffect
        }
        if (latest.completed <= activeMasbuqOffset && !hasPerformedProgress) {
            PrayerHistoryRepository.deleteSession(activeSessionId)
            SessionAuditRepository.deleteAudit(activeSessionId, recordTombstone = false)
            saveActionGraphIfLongSession(latest.target)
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
            fusionHost.withEngine { it.stopSession() }
            session.stopSession()
            if (PhoneDebugRecorder.isRecording) {
                PhoneDebugRecorder.stopRecording()
            }
            if (sessionDiscarded || sessionReviewedAndFinalized) return@onDispose
            val latest = session.state.value.counter
            if (latest.completed > activeMasbuqOffset || (hasPerformedProgress && latest.completed > 0)) {
                persistCurrentSessionSnapshot(
                    completedRakats = latest.completed,
                    targetRakats = latest.target,
                    missedRukuCount = latest.rakatsWithoutRuku,
                    confidenceName = latest.confidence.name,
                )
            } else {
                saveActionGraphIfLongSession(latest.target)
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
            dualCameraCapabilities = DualCameraCapabilities()
            worshipperTracker.reset()
            trackState = MultiPersonTrackState()
            syncPauseState()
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

    // Keep screen awake during active unshielded Camera & Prayer Mat sessions, and on iOS during
    // active Pocket sessions (behind the pure-black OLED shield) so auto-lock never freezes CoreMotion.
    KeepScreenAwakeEffect(
        enabled = shouldKeepScreenAwakeForSession(
            isPaused = state.paused,
            isPocketMode = trackingMode.isPocket,
            isCameraOrMatMode = trackingMode == TrackingMode.CAMERA || trackingMode == TrackingMode.PRAYER_MAT,
            pocketShieldActive = pocketShieldActive,
            isDebugRecording = PhoneDebugRecorder.isDebugBuild && isRecordingCsv,
        )
    )

    fun projectFusionToSensorStatus(fs: FusionStatus): SensorEngineStatus {
        val snap = latestSnapshotRef[0]
        val health = snap?.health ?: latestSensorHealth
        val pocketDet = snap?.let { v3PocketDetector.evaluate(it) } ?: sensorStatus.pocketDetection
        val isWalking = fs.activityState == ActivityState.WALKING
        val isNotInPlace = fs.activityState == ActivityState.NOT_IN_PLACE
        val enclosed = if (trackingMode.isPocket) {
            !isNotInPlace && pocketDet.isInPocket
        } else {
            false
        }
        val matFlat = if (trackingMode == TrackingMode.PRAYER_MAT) !isNotInPlace else false
        return SensorEngineStatus(
            mode = trackingMode,
            isCalibrated = !wizardActive && (fs.isUserCalibrated || fs.sensorQuality > 0.25f),
            calibrationProgress = if (wizardActive) (wizardProgress?.progress ?: 0f) else 1f,
            calibrationEpoch = if (fs.isUserCalibrated) 1 else 0,
            tiltFromBaselineDeg = fs.flexionDeg,
            isWalkingRejected = isWalking,
            isPhoneEnclosed = enclosed,
            isMatFlatAndStill = matFlat,
            activeSensorCount = health.usableCount,
            signalQuality = fs.sensorQuality.coerceIn(0f, 1f),
            pocketDetection = pocketDet,
            sensorHealth = health,
            healthWarning = health.warningForMode(trackingMode),
            isModeBlocked = health.isModeBlocked(trackingMode),
        )
    }

    // Real-time hardware multi-sensor stream (Foreground Service + WakeLock in Pocket / Prayer Mat modes)
    SensorStreamEffect(
        enabled = !state.paused,
        keepAliveWhenLocked = !trackingMode.usesCamera,
        sessionLabel = "${currentLocalizedPrayerTitle(strings)} • ${localizedTrackingModeShort(trackingMode, strings)}",
        walkingGuardEnabled = walkingGuardEnabled,
        fusionHost = if (isV3 && !trackingMode.usesCamera) fusionHost else null,
        onFusionStatus = { fs ->
            fusionStatus = fs
            if (fs.tempoUpdated) {
                val encodedTempo = fusionHost.withEngine { it.encodeTempoModel() }
                FusionPreferences.saveTempoModelEncoded(fs.mode, encodedTempo)
                if (fs.mode.isPocket) {
                    val encodedBody = fusionHost.withEngine { it.encodeBodyModel() }
                    FusionPreferences.saveBodyModelEncoded(fs.mode, encodedBody)
                }
            }
            val projected = projectFusionToSensorStatus(fs)
            if (shouldEmitSensorStatus(sensorStatus, projected, showSensorDebug, pocketShieldActive)) {
                sensorStatus = projected
            }
            if (projected.isPhoneEnclosed != lastLoggedPocketIn) {
                lastLoggedPocketIn = projected.isPhoneEnclosed
                debugLogs = debugLogBuffer.add("POCKET", projected.pocketDetection.summary, currentTimeMillis())
            }
            if (fs.sessionGeneration != fusionHost.currentSessionGeneration()) {
                return@SensorStreamEffect
            }
            if (fs.pocketAnchorLockedCount > lastSeenAnchorLockedCount) {
                lastSeenAnchorLockedCount = fs.pocketAnchorLockedCount
                PlatformFeedback.calibrated()
                val s = latestStrings
                val cnt = session.state.value.counter
                debugLogs = debugLogBuffer.add("ANCHOR", s.pocketAnchorReady, currentTimeMillis())
                updateLockScreenSensorStatus(
                    title = "${currentLocalizedPrayerTitle(s)} • ${cnt.completed}/${cnt.target} ${s.rakatsLabel}",
                    detail = s.pocketAnchorReady,
                    immediate = true,
                )
            }
            if (!wizardActive) {
                session.onFusionResult(fs)
            }
            if (
                trackingMode.isPocket &&
                !wizardActive &&
                !pocketShieldActive &&
                !showSensorDebug &&
                projected.isCalibrated &&
                projected.isPhoneEnclosed &&
                (currentTimeMillis() - manuallyUnlockedAt > 8000L)
            ) {
                pocketShieldActive = true
            }
        },
        onWorkerDegraded = {
            workerDegraded = true
        },
        onWizardProgress = { prog ->
            wizardProgress = prog
            if (prog.needsRedoStep != null) {
                PlatformFeedback.calibrationRedo()
            } else if (prog.stepJustCompleted) {
                PlatformFeedback.calibrated()
            }
            val done = prog.completedProfile
            if (done != null) {
                if (!prog.fellBackToDefaults) {
                    FusionPreferences.saveCalibrationProfile(done)
                }
                savedProfile = done
                wizardActive = false
                wizardQuickOnly = false
                PlatformFeedback.calibrated()
                val nowTs = currentTimeMillis()
                debugLogs = debugLogBuffer.add(
                    category = "CALIB",
                    message = if (prog.fellBackToDefaults) {
                        latestStrings.calibFallbackToDefaults
                    } else {
                        "${trackingMode.shortLabel} V3 profile calibrated"
                    },
                    timestampMs = nowTs,
                )
                val s = latestStrings
                val modeShort = localizedTrackingModeShort(trackingMode, s)
                val cnt = session.state.value.counter
                updateLockScreenSensorStatus(
                    title = "${currentLocalizedPrayerTitle(s)} • ${cnt.completed}/${cnt.target} ${s.rakatsLabel}",
                    detail = s.notifCalibratedListening.replace("%1", modeShort),
                    immediate = true,
                )
            }
        },
        onSample = { snapshot ->
            latestSnapshotRef[0] = snapshot
            if (snapshot.health != latestSensorHealth) {
                latestSensorHealth = snapshot.health
            }
            if (showSensorDebug) {
                latestSnapshot = snapshot
            }
            if (trackingMode.usesCamera) {
                val updatedGuard = cameraGuard.onSensorSample(snapshot)
                if (showSensorDebug || updatedGuard != guardState) {
                    guardState = updatedGuard
                }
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
            } else if (!isV3) {
                val rawPosture = sensorClassifier.process(snapshot, buildDebugHint = showSensorDebug)
                val updatedStatus = sensorClassifier.status
                if (shouldEmitSensorStatus(sensorStatus, updatedStatus, showSensorDebug, pocketShieldActive)) {
                    sensorStatus = updatedStatus
                }

                // Synchronous calibration & inside-pocket re-anchor haptic + lock-screen notification
                if (updatedStatus.isCalibrated && updatedStatus.calibrationEpoch > lastCalibrationEpoch) {
                    val isReanchor = lastCalibrationEpoch > 0
                    lastCalibrationEpoch = updatedStatus.calibrationEpoch
                    PlatformFeedback.calibrated()
                    debugLogs = debugLogBuffer.add(
                        category = "CALIB",
                        message = if (isReanchor) {
                            "Pocket baseline re-anchored"
                        } else {
                            "${trackingMode.shortLabel} baseline locked (${updatedStatus.activeSensorCount} sensors)"
                        },
                        timestampMs = snapshot.timestampMs
                    )
                    val s = latestStrings
                    val modeShort = localizedTrackingModeShort(trackingMode, s)
                    val cnt = session.state.value.counter
                    updateLockScreenSensorStatus(
                        title = "${currentLocalizedPrayerTitle(s)} • ${cnt.completed}/${cnt.target} ${s.rakatsLabel}",
                        detail = if (isReanchor) {
                            s.notifReanchoredListening.replace("%1", modeShort)
                        } else {
                            s.notifCalibratedListening.replace("%1", modeShort)
                        },
                        immediate = true,
                    )
                } else if (!updatedStatus.isCalibrated && updatedStatus.calibrationEpoch == 0 && lastCalibrationEpoch != 0) {
                    lastCalibrationEpoch = 0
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
                    // SensorFusion already returns Posture.UNKNOWN during walking rejection, letting
                    // PostureStabilizer grace window bridge brief sit-up/drop motion spikes instead of
                    // wiping active posture holds via stabilizer.reset().
                    isSensorReady = updatedStatus.isCalibrated && !updatedStatus.isModeBlocked,
                    signalQuality = updatedStatus.signalQuality,
                )
                // Auto-engage pure-black OLED touch-lock once phone is safely calibrated inside the pocket
                if (
                    trackingMode.isPocket &&
                    !pocketShieldActive &&
                    !showSensorDebug &&
                    updatedStatus.isCalibrated &&
                    updatedStatus.isPhoneEnclosed &&
                    (snapshot.timestampMs - manuallyUnlockedAt > 8000L)
                ) {
                    pocketShieldActive = true
                }
            }
        }
    )

    val foldInfo = rememberDeviceFoldInfo()

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        val layoutSpec = computeAdaptiveLayoutSpec(maxWidth, maxHeight, foldInfo)
        val isCompactHeight = layoutSpec.isCompactHeight
        val isTabletopSplit = layoutSpec.isTabletopSplit
        val isFoldableDualPane = layoutSpec.isDualPane && !isTabletopSplit
        val isCompactHud = isCompactHeight || isTabletopSplit
        val isSensorSideBySide = !trackingMode.usesCamera && !isTabletopSplit && !isFoldableDualPane && isCompactHeight
        val isCameraLandscape = trackingMode.usesCamera && !isTabletopSplit && !isFoldableDualPane && isCompactHeight
        val cameraLandscapeRailReserve = if (isCameraLandscape) {
            (maxWidth * 0.32f).coerceIn(216.dp, 256.dp) + 20.dp
        } else {
            0.dp
        }
        var cameraFrameAspectRatio by remember(session) { mutableStateOf<Float?>(null) }
        val activeFusionStatus = if (isV3) fusionStatus else null
        val displayPosture = activeFusionStatus?.uiPosture ?: state.posture
        val displayPhaseState = activeFusionStatus?.currentState

        val onRecalibrateSensors: () -> Unit = {
            if (isV3) {
                wizardQuickOnly = savedProfile.isUserCalibrated && trackingMode.isPocket
                wizardActive = true
                session.holdForContextGuard()
                debugLogs = debugLogBuffer.add("CALIB", "V3 guided recalibration started", currentTimeMillis())
            } else {
                sensorClassifier.reset()
                lastCalibrationEpoch = 0
                val currentHealth = latestSensorHealth
                sensorStatus = SensorEngineStatus(
                    mode = trackingMode,
                    activeSensorCount = currentHealth.usableCount,
                    sensorHealth = currentHealth,
                    healthWarning = currentHealth.warningForMode(trackingMode),
                    isModeBlocked = currentHealth.isModeBlocked(trackingMode),
                )
                session.holdForContextGuard()
                debugLogs = debugLogBuffer.add("CALIB", "Manual recalibration started", currentTimeMillis())
            }
        }

        // Preserve CameraPoseView & MediaPipe PoseLandmarker across fold/unfold/tabletop transitions
        // via movableContentOf so folding mid-prayer never tears down the camera or drops a frame.
        var targetLostSinceMs by remember(session) { mutableStateOf(-1L) }
        val handleCameraPoses: (List<com.namazcounter.domain.PoseFrame>) -> Unit = { poses ->
            if (!session.state.value.paused) {
                val now = currentTimeMillis()
                if (cameraFpsWindow[0] == 0L) {
                    cameraFpsWindow[0] = now
                }
                cameraFpsWindow[1] += 1L
                val fpsElapsed = now - cameraFpsWindow[0]
                if (fpsElapsed >= 1000L) {
                    cameraFps = ((cameraFpsWindow[1] * 1000L) / fpsElapsed.coerceAtLeast(1L)).toInt()
                    cameraFpsWindow[0] = now
                    cameraFpsWindow[1] = 0L
                }
                val updatedTrack = worshipperTracker.update(poses, now)
                trackState = updatedTrack
                val targetFrame = updatedTrack.lockedFrame
                if (isV3) {
                    val g = latestSnapshotRef[0]?.gravity
                    // Issue 5a: rotate gravity into displayed upright frame and flip Z (not X) for mirrored front camera
                    CameraPoseEvidenceEvaluator.mapGravityForCamera(
                        rawGx = g?.x ?: 0f,
                        rawGy = g?.y ?: 9.81f,
                        rawGz = g?.z ?: 0f,
                        displayRotationDeg = cameraRotationDeg,
                        isFrontCamera = front,
                        out = mappedGravityBuf,
                    )
                    val gx = mappedGravityBuf[0]
                    val gy = mappedGravityBuf[1]
                    val gz = mappedGravityBuf[2]
                    if (PhoneDebugRecorder.isRecording) {
                        if (targetFrame != null) {
                            PhoneDebugRecorder.recordPoseFrame(targetFrame, gx, gy, gz)
                        } else {
                            PhoneDebugRecorder.recordPoseOccluded(now, targetMemoryActive = updatedTrack.isTargetTemporarilyLost)
                        }
                    }
                    try {
                        if (wizardActive) {
                            val prog = fusionHost.withEngine {
                                it.stepCameraCalibration(targetFrame, gx, gy, gz, timestampMs = now)
                            }
                            if (prog != null) {
                                wizardProgress = prog
                                if (prog.needsRedoStep != null) {
                                    PlatformFeedback.calibrationRedo()
                                }
                                val done = prog.completedProfile
                                if (done != null) {
                                    if (!prog.fellBackToDefaults) {
                                        FusionPreferences.saveCalibrationProfile(done)
                                    }
                                    savedProfile = done
                                    wizardActive = false
                                    PlatformFeedback.calibrated()
                                }
                            }
                        } else if (updatedTrack.needsSelection) {
                            targetLostSinceMs = -1L
                            val fs = fusionHost.withEngine {
                                it.stepCameraTargetOccluded(
                                    timestampMs = now,
                                    targetMemoryActive = updatedTrack.lockedTrackId != null,
                                    cameraGuardBlocked = false,
                                )
                                it.snapshotStatus()
                            }
                            fusionStatus = fs
                            session.holdForContextGuard()
                        } else if (updatedTrack.isTargetTemporarilyLost || targetFrame == null) {
                            if (targetLostSinceMs < 0L) targetLostSinceMs = now
                            val fs = fusionHost.withEngine {
                                it.stepCameraTargetOccluded(
                                    timestampMs = now,
                                    targetMemoryActive = updatedTrack.isTargetTemporarilyLost,
                                )
                                it.snapshotStatus()
                            }
                            fusionStatus = fs
                            session.onFusionResult(fs)
                        } else {
                            targetLostSinceMs = -1L
                            val isTargetLocked = updatedTrack.lockedTrackId != null
                            val updatedGuard = cameraGuard.onPoseFrame(targetFrame, now, isLockedTarget = isTargetLocked)
                            guardState = updatedGuard
                            if (updatedGuard.isBlockingCounting) {
                                val fs = fusionHost.withEngine {
                                    it.stepCameraPose(targetFrame, gx, gy, gz, cameraGuardBlocked = true)
                                    it.snapshotStatus()
                                }
                                fusionStatus = fs
                                session.holdForContextGuard()
                            } else {
                                val fs = fusionHost.withEngine {
                                    it.stepCameraPose(targetFrame, gx, gy, gz, cameraGuardBlocked = false)
                                    it.snapshotStatus()
                                }
                                fusionStatus = fs
                                if (fs.tempoUpdated) {
                                    val encodedTempo = fusionHost.withEngine { it.encodeTempoModel() }
                                    FusionPreferences.saveTempoModelEncoded(fs.mode, encodedTempo)
                                }
                                session.onFusionResult(fs)
                            }
                        }
                    } catch (t: Throwable) {
                        val logFirst = fusionHost.markWorkerDegradedAndRecover()
                        if (logFirst && PhoneDebugRecorder.isDebugBuild) {
                            debugLogs = debugLogBuffer.add("ERR", "Camera worker recovered: ${t.message}", now)
                        }
                        workerDegraded = true
                    }
                } else {
                    if (updatedTrack.needsSelection) {
                        targetLostSinceMs = -1L
                        session.holdForContextGuard()
                    } else if (updatedTrack.isTargetTemporarilyLost) {
                        if (targetLostSinceMs < 0L) targetLostSinceMs = now
                        val lostDurationMs = (now - targetLostSinceMs).coerceAtLeast(0L)
                        if (lostDurationMs < CAMERA_TARGET_LOST_GRACE_MS) {
                            // Feed null frame so PostureStabilizer grace window keeps posture hold alive
                            session.onFrame(null, now)
                        } else {
                            session.holdForContextGuard()
                        }
                    } else {
                        targetLostSinceMs = -1L
                        val isTargetLocked = updatedTrack.lockedTrackId != null && targetFrame != null
                        val updatedGuard = cameraGuard.onPoseFrame(targetFrame, now, isLockedTarget = isTargetLocked)
                        guardState = updatedGuard
                        if (updatedGuard.isBlockingCounting) {
                            session.holdForContextGuard()
                        } else {
                            session.onFrame(targetFrame, now)
                        }
                    }
                }
            }
        }

        val latestHandleCameraPoses by rememberUpdatedState(handleCameraPoses)
        val latestSyncPauseState by rememberUpdatedState<() -> Unit>({ syncPauseState() })
        val latestCameraLandscapeRailReserve by rememberUpdatedState(cameraLandscapeRailReserve)
        val latestIsDuoFormFactor by rememberUpdatedState(layoutSpec.isDuoFormFactor)

        val movableCameraViewport = remember(session) {
            movableContentOf<Modifier, Boolean> { paneModifier, compactLand ->
                Box(modifier = paneModifier) {
                    CompositionLocalProvider(
                        LocalOnCameraInterrupted provides { interrupted ->
                            pausedByCamera = interrupted
                            latestSyncPauseState()
                        }
                    ) {
                        CameraPoseView(
                            modifier = Modifier.fillMaxSize(),
                            useFrontCamera = front,
                            lockedTargetFrame = trackState.lockedFrame,
                            lensMode = cameraLensMode,
                            isDuoFormFactor = latestIsDuoFormFactor,
                            onDualCameraCapabilitiesChanged = { caps ->
                                dualCameraCapabilities = caps
                            },
                            onPoses = { poses -> latestHandleCameraPoses(poses) },
                            onPose = { frame ->
                                latestHandleCameraPoses(if (frame != null) listOf(frame) else emptyList())
                            },
                            onFrameAspectRatio = { ratio ->
                                cameraFrameAspectRatio = ratio
                            },
                            onFrameRotation = { rotDeg ->
                                cameraRotationDeg = rotDeg
                            },
                        )
                    }

                    // Viewfinder reticle overlay (hidden while awaiting multi-person selection or target lost)
                    val liveState = state
                    WaitingViewfinderOverlay(
                        personVisible = liveState.personVisible && !guardState.isBlockingCounting && !trackState.needsSelection && !trackState.isTargetTemporarilyLost,
                        isWaiting = !liveState.paused && liveState.counter.phase == Phase.WAITING && !guardState.isBlockingCounting && !trackState.needsSelection && !trackState.isTargetTemporarilyLost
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
                        isCompactLandscape = compactLand,
                        trailingHudReserve = if (compactLand) latestCameraLandscapeRailReserve else 0.dp,
                        sourceAspectRatio = cameraFrameAspectRatio,
                    )
                }
            }
        }

        @Composable
        fun SessionSensorBackdropPane(
            compactSideBySide: Boolean,
            includeBackground: Boolean,
            modifier: Modifier = Modifier,
        ) {
            SensorSessionBackdrop(
                mode = trackingMode,
                status = sensorStatus,
                posture = displayPosture,
                onRecalibrate = onRecalibrateSensors,
                onEnablePocketShield = { pocketShieldActive = true },
                onOpenDebug = { showSensorDebug = true },
                compactSideBySide = compactSideBySide,
                includeBackground = includeBackground,
                showNotificationHint = shouldShowSessionNotificationHint(
                    usesCamera = trackingMode.usesCamera,
                    isRequiredOnPlatform = notificationPermission.isRequiredOnPlatform,
                    isGranted = notificationPermission.isGranted,
                ),
                modifier = modifier,
            )
        }

        if (trackingMode.usesCamera && !isTabletopSplit && !isFoldableDualPane) {
            movableCameraViewport(Modifier.fillMaxSize(), isCameraLandscape)
        } else if (!trackingMode.usesCamera && (isSensorSideBySide || isTabletopSplit || isFoldableDualPane)) {
            // Full-bleed calm backdrop behind unobstructed foldable/tabletop/landscape sensor & HUD panes
            NeoTactileBackground(modifier = Modifier.fillMaxSize()) {}
        } else if (!trackingMode.usesCamera) {
            // Serene All-Sensor Fusion Backdrop (Portrait / Tall Pocket Mode & Prayer Mat Mode)
            SessionSensorBackdropPane(
                compactSideBySide = false,
                includeBackground = true,
                modifier = Modifier.fillMaxSize(),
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
                            text = "$backChevron ${strings.getPrayerName(activePrayer.id, activePrayer.name)}",
                            color = AppTheme.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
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
                        trackingMode.usesCamera && trackState.needsSelection -> "${trackState.people.size} • ${strings.cameraSelectPersonPrompt}"
                        trackingMode.usesCamera && trackState.isTargetTemporarilyLost -> strings.stepBack
                        trackingMode.usesCamera && trackState.lockedTrackId != null && state.personVisible -> strings.cameraPersonLockedBadge
                        trackingMode.usesCamera && state.personVisible -> strings.inFrame
                        trackingMode.usesCamera -> strings.stepBack
                        isV3 && trackingMode.isPocket && fusionStatus?.pocketAnchorConfirmed == false ->
                            if (manualStandCountdownSec > 0) "${strings.pocketManualStandStart} ($manualStandCountdownSec)" else strings.sessionStatusCalibrating
                        sensorStatus.isWalkingRejected -> strings.sessionStatusMoving
                        sensorStatus.isCalibrated -> strings.sessionStatusSensorsLive
                        else -> strings.sessionStatusCalibrating
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(horizontal = 4.dp)
                            .then(
                                if (state.paused) {
                                    Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clickable {
                                            pausedByBackground = false
                                            pausedByCamera = false
                                            syncPauseState()
                                        }
                                } else {
                                    Modifier
                                }
                            )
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
                        Spacer(Modifier.width(6.dp))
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
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    val isCoverCompact = layoutSpec.widthTier == WindowWidthTier.COMPACT_COVER
                    if (trackingMode.usesCamera) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(if (isCoverCompact) 4.dp else 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (dualCameraCapabilities.supportsUltraWide) {
                                val isUltraActive = dualCameraCapabilities.activeLens == ActivePhysicalLens.ULTRA_WIDE
                                val lensLabel = when (cameraLensMode) {
                                    CameraLensMode.AUTO -> {
                                        val factor = if (isUltraActive) "0.5×" else "1×"
                                        "$factor ${strings.cameraLensAuto}"
                                    }
                                    CameraLensMode.ULTRA_WIDE -> strings.cameraLensUltraWide
                                    CameraLensMode.WIDE -> strings.cameraLensWide
                                }
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                        .testTag("camera_lens_toggle_button")
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (isUltraActive) AppTheme.AccentEmerald.copy(alpha = 0.22f)
                                            else AppTheme.PillBackground
                                        )
                                        .border(
                                            1.dp,
                                            if (isUltraActive) AppTheme.AccentEmerald else AppTheme.ElectricBlueTop,
                                            RoundedCornerShape(14.dp),
                                        )
                                        .clickable {
                                            val now = currentTimeMillis()
                                            guardState = cameraGuard.onUserInteracted(now)
                                            session.holdForContextGuard()
                                            val nextLensMode = cameraLensMode.next()
                                            cameraLensMode = nextLensMode
                                            persistCameraLensMode(nextLensMode)
                                            debugLogs = debugLogBuffer.add(
                                                "LENS",
                                                "Camera lens mode -> ${nextLensMode.name}",
                                                now,
                                            )
                                        }
                                        .padding(horizontal = if (isCoverCompact) 8.dp else 10.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = lensLabel,
                                        color = if (isUltraActive) AppTheme.AccentEmerald else AppTheme.TextPrimary,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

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
                                        dualCameraCapabilities = DualCameraCapabilities()
                                        worshipperTracker.reset()
                                        trackState = MultiPersonTrackState()
                                        front = !front
                                    }
                                    .padding(horizontal = if (isCoverCompact) 8.dp else 12.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (front) strings.cameraRear else strings.cameraFlip,
                                    color = AppTheme.TextPrimary,
                                    fontSize = if (isCoverCompact) 12.sp else 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    } else {
                        val nextMode = when (trackingMode) {
                            TrackingMode.POCKET_CHEST -> TrackingMode.POCKET_TROUSER
                            TrackingMode.POCKET_TROUSER -> TrackingMode.PRAYER_MAT
                            TrackingMode.PRAYER_MAT -> TrackingMode.CAMERA
                            TrackingMode.CAMERA -> TrackingMode.POCKET_CHEST
                        }
                        val currentModeShort = localizedTrackingModeShort(trackingMode, strings)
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
                                .padding(horizontal = if (isCoverCompact) 8.dp else 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "$currentModeShort ⇄",
                                color = AppTheme.TextPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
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
                        val camHealth = latestSensorHealth
                        val camHealthWarning = camHealth.warningForMode(TrackingMode.CAMERA)
                        if (camHealthWarning != null) {
                            SensorHealthBanner(
                                warning = camHealthWarning,
                                isBlocked = false,
                                onInspectSensors = { showSensorDebug = true }
                            )
                        }
                        if (!isCompactHeight && !isTabletopSplit && !isFoldableDualPane) {
                            StandingInstructionBanner(
                                state = state,
                                postureOverride = displayPosture,
                                phaseState = displayPhaseState,
                            )
                        }
                    }
                } else if (isV3) {
                    ActivityGateHoldBanner(
                        holdText = localizedActivityHoldReason(fusionStatus, strings),
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }

                // Tappable worker recovery banner ("Count held — tap to resume")
                SessionNoticeBanner(
                    visible = workerDegraded,
                    text = strings.fusionWorkerDegradedResume,
                    accent = AppTheme.AccentRose,
                    testTag = "fusion_worker_degraded_banner",
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    onClick = {
                        fusionHost.clearWorkerDegraded()
                        workerDegraded = false
                        session.resume()
                    },
                )

                // Target overshoot notice (keep counting beyond target with explicit banner)
                SessionNoticeBanner(
                    visible = c.completed > c.target,
                    text = strings.sessionExtraRakatBeyondTarget,
                    accent = AppTheme.AccentAmber,
                    testTag = "session_extra_rakat_banner",
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )

                // Prayer Mat phone-covered guard banner
                SessionNoticeBanner(
                    visible = isV3 && trackingMode == TrackingMode.PRAYER_MAT && fusionStatus?.isMatPhoneCovered == true,
                    text = strings.matPhoneCoveredBanner,
                    accent = AppTheme.AccentAmber,
                    testTag = "mat_phone_covered_banner",
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )

                // One-time camera lower-body obstruction setup tip
                SessionNoticeBanner(
                    visible = isV3 &&
                        trackingMode.usesCamera &&
                        fusionStatus?.showLowerOcclusionSetupTip == true &&
                        !lowerOcclusionTipDismissed,
                    text = strings.cameraLowerOcclusionTip,
                    accent = AppTheme.ElectricBlueTop,
                    testTag = "camera_lower_occlusion_tip_banner",
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    onClick = { lowerOcclusionTipDismissed = true },
                )

                UncertainRakatToast(
                    visible = showUncertainToast,
                    onAddOne = {
                        val now = currentTimeMillis()
                        val prev = session.state.value.counter.completed
                        session.adjust(+1)
                        val updated = session.state.value.counter
                        if (updated.completed != prev) {
                            fusionHost.withEngine {
                                it.setCompletedRakats(updated.completed)
                                it.recordManualAdjust(updated.completed - prev, updated.completed, "uncertain_rakat_toast_confirm")
                            }
                            hasPerformedProgress = true
                            liveCorrectionEvents = liveCorrectionEvents + CorrectionEvent(
                                eventId = "${activeSessionId}_uncertain_${liveCorrectionEvents.size + 1}_$now",
                                sessionId = activeSessionId,
                                timestampMs = now,
                                deltaRakats = updated.completed - prev,
                                previousCompleted = prev,
                                newCompleted = updated.completed,
                                reason = "uncertain_rakat_toast_confirm",
                            )
                            if (updated.completed == updated.target) {
                                PlatformFeedback.prayerCompleted()
                            } else {
                                PlatformFeedback.stepRakatCounted(trackingMode)
                            }
                        }
                    },
                    onDismiss = { showUncertainToast = false },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    reasonHint = localizedUncertainReason(uncertainToastReasonBits, strings),
                )
            }
            }
        }

        @Composable
        fun SessionBottomHudSection(modifier: Modifier = Modifier) {
            val hudScale = layoutSpec.dashboardScale
            val isWideTabletop = layoutSpec.isWideTabletopDashboard
            val cardHorizontalPad = (16f * hudScale).dp
            val cardVerticalPad = ((if (isCompactHud) 8f else 12f) * hudScale).dp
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
            val counterBaseSp = when {
                isCompactHeight && !isTabletopSplit -> 28f
                isTabletopSplit -> 38f
                else -> 46f
            }
            val counterFontSize = (counterBaseSp * hudScale).sp
            val counterLineHeight = ((counterBaseSp + 2f) * hudScale).sp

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

            @Composable
            fun SessionQuickToolsRow(includePostureCard: Boolean) {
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

                    // Camera standing-reference Recalibrate button in V3 Camera mode (>= 48dp touch target)
                    if (trackingMode.usesCamera && isV3) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("camera_recalibrate_button")
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppTheme.PillBackground)
                                .border(1.dp, AppTheme.ElectricBlueTop.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                                .clickable {
                                    guardState = cameraGuard.onUserInteracted(currentTimeMillis())
                                    onRecalibrateSensors()
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = strings.sensorRecalibrate,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.TextPrimary,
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

                    if (includePostureCard) {
                        ActivePostureDisplayCard(
                            posture = displayPosture,
                            personVisible = state.personVisible,
                            compact = false,
                            confidence = if (isV3) (activeFusionStatus?.lastRakatConfidence ?: c.confidence) else null,
                        )
                    }
                }
            }

            @Composable
            fun FoldableAndLensStatusRow() {
                val showFoldBadge = layoutSpec.isTabletopSplit ||
                    (layoutSpec.foldPosture == FoldPosture.BOOK && layoutSpec.isDualPane)
                val showAutoUltraBadge = trackingMode.usesCamera && dualCameraCapabilities.autoSwitchedCloseRange
                if (!showFoldBadge && !showAutoUltraBadge) return
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showFoldBadge) {
                        val postureText = when (layoutSpec.foldPosture) {
                            FoldPosture.TABLETOP -> strings.foldPostureTabletop
                            FoldPosture.BOOK -> strings.foldPostureBook
                            FoldPosture.FLAT -> ""
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .testTag("session_fold_posture_badge")
                                .clip(RoundedCornerShape(10.dp))
                                .background(AppTheme.ElectricBlueTop.copy(alpha = 0.14f))
                                .border(1.dp, AppTheme.ElectricBlueTop.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = postureText,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.ElectricBlueTop,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (showAutoUltraBadge) {
                        Box(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .testTag("camera_ultrawide_auto_badge")
                                .clip(RoundedCornerShape(10.dp))
                                .background(AppTheme.AccentEmerald.copy(alpha = 0.16f))
                                .border(1.dp, AppTheme.AccentEmerald.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = strings.cameraLensCloseRangeAuto,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.AccentEmerald,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            @Composable
            fun CounterAndStatusCore() {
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

                if (!isCompactHud || isWideTabletop) {
                    Text(
                        text = strings.rakatsCompleted,
                        fontSize = (11f * hudScale).sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextSecondary,
                        letterSpacing = 1.2.sp
                    )
                }

                AnimatedVisibility(
                    visible = shouldShowCameraGuardHoldPill(trackingMode.usesCamera, guardState.reason),
                    enter = fadeIn(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
                        expandVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)),
                    exit = fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
                        shrinkVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)),
                ) {
                    val holdReasonLabel = when (guardState.reason) {
                        CameraGuardReason.CHECKING_SCREEN -> strings.sessionStatusScreenCheck
                        CameraGuardReason.PHONE_MOVING -> strings.sessionStatusPhoneMoving
                        else -> ""
                    }
                    Row(
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .testTag("camera_guard_hold_pill")
                            .clip(RoundedCornerShape(10.dp))
                            .background(AppTheme.AccentAmber.copy(alpha = 0.14f))
                            .border(1.dp, AppTheme.AccentAmber.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(AppTheme.AccentAmber)
                        )
                        Text(
                            text = "$holdReasonLabel • ${strings.sessionPaused}",
                            color = AppTheme.AccentAmber,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }

            @Composable
            fun MatchAndAlertsCore() {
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
                        fontSize = (12.5f * hudScale).sp,
                        textAlign = TextAlign.Center
                    )
                }

                if (trackingMode.usesCamera && (isTabletopSplit || isFoldableDualPane) && !guardState.isBlockingCounting) {
                    Spacer(Modifier.height(6.dp))
                    StandingInstructionBanner(
                        state = state,
                        postureOverride = displayPosture,
                        phaseState = displayPhaseState,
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
                                activeSessionId = "${now}_${activePrayer.id}_$resetSequence"
                                autoDetectedRakats = 0
                                liveCorrectionEvents = emptyList()
                                reviewTimelineEntries = emptyList()
                                hasReviewAttentionEvents = false
                                hasPerformedProgress = false
                                session.reset()
                                fusionHost.withEngine {
                                    it.reset(keepCalibration = true)
                                    it.setTargetRakats(session.state.value.counter.target)
                                    it.resetCycleForNewStart(0)
                                }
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

                if (isQueuedSession && c.completed >= c.target) {
                    Spacer(Modifier.height(6.dp))
                    if (nextQueuedPrayer != null) {
                        val nextLabel = strings.sessionQueueNextButton
                            .replace("%1", strings.getPrayerName(nextQueuedPrayer.id, nextQueuedPrayer.name))
                            .replace("%2", nextQueuedPrayer.rakats.toString())
                        NeoTactileButton(
                            text = nextLabel,
                            onClick = { advanceToNextQueuedPrayer(preserveStandingQiyam = false) },
                            isActive = true,
                            height = 48.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("session_queue_next_button"),
                        )
                        if (isV3 && trackingMode != TrackingMode.PRAYER_MAT) {
                            Text(
                                text = strings.sessionQueueStandUpHint,
                                fontSize = 11.sp,
                                color = AppTheme.TextSecondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("session_queue_completed_badge")
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppTheme.AccentEmerald.copy(alpha = 0.16f))
                                .border(1.dp, AppTheme.AccentEmerald.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "✓ ${strings.sessionQueueCompletedAll.replace("%1", activeQueue.size.toString())}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = AppTheme.AccentEmerald,
                                textAlign = TextAlign.Center,
                            )
                        }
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

                // Issue 1: clear manual standing confirmation when device lacks proximity & light sensors
                AnimatedVisibility(
                    visible = isV3 &&
                        trackingMode.isPocket &&
                        !initialSensorHealth.proximity.isUsable &&
                        !initialSensorHealth.light.isUsable &&
                        fusionStatus?.pocketAnchorConfirmed != true &&
                        !wizardActive,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .heightIn(min = 48.dp)
                            .testTag("manual_standing_start_button")
                            .clip(RoundedCornerShape(24.dp))
                            .background(AppTheme.ElectricBlueTop.copy(alpha = 0.20f))
                            .border(1.2.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(24.dp))
                            .clickable {
                                if (manualStandCountdownSec == 0) {
                                    manualStandCountdownSec = 3
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (manualStandCountdownSec > 0) {
                                "${strings.pocketManualStandStart} ($manualStandCountdownSec)"
                            } else {
                                strings.pocketManualStandStart
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                    }
                }
            }

            @Composable
            fun SessionAdjustmentRow() {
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
                                    fusionHost.withEngine {
                                        it.setCompletedRakats(next)
                                        it.recordManualAdjust(next - prev, next, "phone_live_hud_adjustment")
                                    }
                                    hasPerformedProgress = next > activeMasbuqOffset
                                    debugLogs = debugLogBuffer.add("COUNT_WRITE", "manual_minus: $prev->$next", now)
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
                                    fusionHost.withEngine {
                                        it.setCompletedRakats(updated.completed)
                                        it.recordManualAdjust(updated.completed - prev, updated.completed, "phone_live_hud_adjustment")
                                    }
                                    hasPerformedProgress = true
                                    debugLogs = debugLogBuffer.add("COUNT_WRITE", "manual_plus: $prev->${updated.completed}", now)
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
                                    activeSessionId = "${now}_${activePrayer.id}_$resetSequence"
                                } else {
                                    PrayerHistoryRepository.deleteSession(activeSessionId)
                                    SessionAuditRepository.deleteAudit(activeSessionId, recordTombstone = false)
                                }
                                autoDetectedRakats = activeMasbuqOffset
                                hasPerformedProgress = false
                                liveCorrectionEvents = emptyList()
                                reviewTimelineEntries = emptyList()
                                hasReviewAttentionEvents = false
                                cameraGuard.reset()
                                guardState = CameraGuardState()
                                worshipperTracker.reset()
                                trackState = MultiPersonTrackState()
                                sensorClassifier.reset()
                                lastCalibrationEpoch = 0
                                val currentHealth = latestSensorHealth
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
                                fusionHost.withEngine {
                                    it.reset(keepCalibration = true)
                                    it.setTargetRakats(session.state.value.counter.target)
                                    it.resetCycleForNewStart(activeMasbuqOffset)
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
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            @Composable
            fun SessionActionCarousel() {
                PrayerActionCarousel(
                    counter = c,
                    currentPosture = state.posture,
                    modifier = Modifier.fillMaxWidth(),
                    onActionClick = {
                        // Issue 6a: in live V3 mode, carousel taps are display-only so they never fight the engine
                        if (!isV3) {
                            if (trackingMode.usesCamera) {
                                guardState = cameraGuard.onUserInteracted(currentTimeMillis())
                            }
                            val before = session.state.value.counter.completed
                            session.simulatePosture(it.posture)
                            val after = session.state.value.counter.completed
                            if (after != before) {
                                debugLogs = debugLogBuffer.add("COUNT_WRITE", "carousel_sim: $before->$after", currentTimeMillis())
                                fusionHost.withEngine { eng -> eng.setCompletedRakats(after) }
                                hasPerformedProgress = true
                            }
                        }
                    },
                )
            }

            // BOTTOM SECTION: Floating Semi-Transparent HUD with Sequential Action Carousel + Controls
            Box(
                modifier = modifier,
                contentAlignment = if (isSensorSideBySide || isCameraLandscape || isFoldableDualPane || isTabletopSplit) {
                    Alignment.Center
                } else {
                    Alignment.BottomCenter
                },
            ) {
                SmoothEntrance(
                    delayMillis = 90,
                    durationMillis = AppTheme.MotionStandardMs,
                    initialOffsetY = 18.dp
                ) {
                    if (isWideTabletop) {
                        // Wide Landscape Foldable Tabletop Dashboard (e.g. Z Fold / Pixel Fold 841x717dp):
                        // 2-column horizontal cockpit utilizing full lower-screen width with zero scrolling.
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("session_wide_tabletop_dashboard"),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            NeoGlassSlab(
                                modifier = Modifier
                                    .weight(0.95f)
                                    .verticalScroll(rememberScrollState()),
                                shape = RoundedCornerShape(24.dp),
                                backgroundColor = AppTheme.NeoGlassCamera,
                                hasNeonGlow = true,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = cardHorizontalPad, vertical = cardVerticalPad),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    FoldableAndLensStatusRow()
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${strings.getPrayerName(activePrayer.id, activePrayer.name)} • ${activePrayer.rakats} ${strings.rakatsLabel}",
                                                fontSize = (12.5f * hudScale).sp,
                                                fontWeight = FontWeight.Bold,
                                                color = AppTheme.TextSecondary,
                                                maxLines = 1,
                                            )
                                            if (isQueuedSession) {
                                                Text(
                                                    text = strings.sessionQueueStepBadge
                                                        .replace("%1", (queueIndex + 1).toString())
                                                        .replace("%2", activeQueue.size.toString()),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = AppTheme.ElectricBlueTop,
                                                    modifier = Modifier.testTag("session_queue_step_badge"),
                                                )
                                            }
                                            if (isTaraweeh) {
                                                Text(
                                                    text = strings.taraweehSetBadge
                                                        .replace("%1", taraweehSetNumber.toString())
                                                        .replace("%2", (taraweehCumulativeRakats + c.completed).toString()),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = AppTheme.SanctuaryGold,
                                                    modifier = Modifier.testTag("session_taraweeh_set_badge"),
                                                )
                                            }
                                        }
                                        ActivePostureDisplayCard(
                                            posture = displayPosture,
                                            personVisible = state.personVisible,
                                            compact = false,
                                            confidence = if (isV3) (activeFusionStatus?.lastRakatConfidence ?: c.confidence) else null,
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    CounterAndStatusCore()
                                    Spacer(Modifier.height(4.dp))
                                    MatchAndAlertsCore()
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1.05f)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                NeoGlassSlab(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(24.dp),
                                    backgroundColor = AppTheme.NeoGlassCamera,
                                    hasNeonGlow = true,
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = cardHorizontalPad, vertical = cardVerticalPad),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = strings.rakatSequence,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = AppTheme.TextSecondary,
                                                maxLines = 1,
                                            )
                                            SessionQuickToolsRow(includePostureCard = false)
                                        }
                                        SessionActionCarousel()
                                    }
                                }
                                SessionAdjustmentRow()
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(if (isCompactHud) 4.dp else 8.dp)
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
                                        .padding(horizontal = cardHorizontalPad, vertical = cardVerticalPad),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    FoldableAndLensStatusRow()
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${strings.getPrayerName(activePrayer.id, activePrayer.name)} • ${activePrayer.rakats} ${strings.rakatsLabel}",
                                                fontSize = if (isCameraLandscape) 11.5.sp else (12.5f * hudScale).sp,
                                                fontWeight = FontWeight.Bold,
                                                color = AppTheme.TextSecondary,
                                                maxLines = 1,
                                            )
                                            if (isQueuedSession) {
                                                Text(
                                                    text = strings.sessionQueueStepBadge
                                                        .replace("%1", (queueIndex + 1).toString())
                                                        .replace("%2", activeQueue.size.toString()),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = AppTheme.ElectricBlueTop,
                                                    modifier = Modifier.testTag("session_queue_step_badge"),
                                                )
                                            }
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
                                        SessionQuickToolsRow(includePostureCard = !isCameraLandscape)
                                    }

                                    if (isCameraLandscape) {
                                        Spacer(Modifier.height(4.dp))
                                        ActivePostureDisplayCard(
                                            posture = displayPosture,
                                            personVisible = state.personVisible,
                                            compact = true,
                                            confidence = if (isV3) (activeFusionStatus?.lastRakatConfidence ?: c.confidence) else null,
                                        )
                                    }

                                    Spacer(Modifier.height(4.dp))
                                    CounterAndStatusCore()
                                    Spacer(Modifier.height(if (isCompactHeight) 4.dp else 8.dp))

                                    SessionActionCarousel()

                                    Spacer(Modifier.height(if (isCompactHeight) 4.dp else 8.dp))
                                    MatchAndAlertsCore()
                                }
                            }

                            SessionAdjustmentRow()
                        }
                    }
                }
            }
        }

        if (isTabletopSplit) {
            // Tabletop / Flex Mode (Half-Opened Horizontal Hinge on Prayer Mat):
            // Top pane = unobstructed Camera viewfinder or Sensor visual; exact physical hinge gutter;
            // Bottom pane = adaptive Rakat Counter + Action Carousel + controls (2-column on wide Z Fold).
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(horizontal = layoutSpec.horizontalPaddingDp.dp, vertical = 6.dp)
                    .testTag("session_tabletop_layout"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(layoutSpec.primaryPaneWeight),
                ) {
                    if (trackingMode.usesCamera) {
                        movableCameraViewport(
                            Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(22.dp)),
                            false,
                        )
                    } else {
                        SessionSensorBackdropPane(
                            compactSideBySide = true,
                            includeBackground = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(8.dp),
                    ) {
                        SessionTopSection()
                    }
                }

                Spacer(Modifier.height(layoutSpec.hingeGapDp.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(layoutSpec.secondaryPaneWeight),
                    contentAlignment = Alignment.Center,
                ) {
                    SessionBottomHudSection(
                        modifier = Modifier
                            .widthIn(
                                max = if (layoutSpec.isWideTabletopDashboard) {
                                    layoutSpec.contentMaxWidthDp.dp
                                } else {
                                    560.dp
                                }
                            )
                            .fillMaxSize(),
                    )
                }
            }
        } else if (isFoldableDualPane) {
            // Unfolded Galaxy Z Fold / Pixel Fold / Book Mode / iPhone Duo Dual-Pane Layout:
            // Left pane = unobstructed Camera viewfinder or Sensor visual;
            // Exact hinge-aligned 50/50 split on Book & foldable creases, 1.25:0.75 on wide flat tablets.
            Row(
                modifier = Modifier
                    .widthIn(max = layoutSpec.contentMaxWidthDp.dp)
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(horizontal = layoutSpec.horizontalPaddingDp.dp, vertical = 10.dp)
                    .testTag("session_dual_pane_layout"),
                horizontalArrangement = Arrangement.spacedBy(layoutSpec.hingeGapDp.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(layoutSpec.primaryPaneWeight)
                        .fillMaxHeight(),
                ) {
                    if (trackingMode.usesCamera) {
                        movableCameraViewport(
                            Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(26.dp)),
                            false,
                        )
                    } else {
                        SessionSensorBackdropPane(
                            compactSideBySide = false,
                            includeBackground = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(10.dp),
                    ) {
                        SessionTopSection()
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(layoutSpec.secondaryPaneWeight)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center,
                ) {
                    SessionBottomHudSection(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 460.dp)
                            .fillMaxHeight(),
                    )
                }
            }
        } else if (isCameraLandscape) {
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
                        SessionSensorBackdropPane(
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
                    .padding(horizontal = layoutSpec.horizontalPaddingDp.dp, vertical = 6.dp),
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
                prayerName = strings.getPrayerName(activePrayer.id, activePrayer.name),
                completed = c.completed,
                target = c.target,
                postureLabel = strings.getPostureName(state.posture),
                onUnlock = {
                    manuallyUnlockedAt = currentTimeMillis()
                    pocketShieldActive = false
                }
            )
        }

        // Guided Per-Mode Calibration Wizard (first pocket/mat use or manual Recalibrate in V3)
        AnimatedVisibility(
            visible = isV3 && wizardActive && !showSensorDebug && !showReviewModal,
            enter = fadeIn(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)),
            exit = fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)),
        ) {
            CalibrationWizardOverlay(
                mode = trackingMode,
                progress = wizardProgress,
                quickReanchorOnly = wizardQuickOnly,
                onSwitchToFullCalibration = { wizardQuickOnly = false },
                onSkip = {
                    wizardActive = false
                    wizardQuickOnly = false
                },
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
                health = latestSensorHealth,
                status = if (trackingMode.usesCamera) null else sensorStatus,
                guardState = if (trackingMode.usesCamera) guardState else null,
                pocketDetection = if (trackingMode.usesCamera) cameraGuard.pocketDetection else sensorStatus.pocketDetection,
                posture = displayPosture,
                logs = debugLogs,
                onClearLogs = { debugLogs = debugLogBuffer.clear() },
                onClose = { showSensorDebug = false },
                engineVersion = engineVersion,
                onEngineVersionChange = if (PhoneDebugRecorder.isDebugBuild) {
                    { next ->
                        engineVersion = next
                        FusionPreferences.saveEngineVersion(next)
                        fusionHost.withEngine {
                            it.reset(keepCalibration = true)
                            it.setTargetRakats(session.state.value.counter.target)
                            it.resetCycleForNewStart(session.state.value.counter.completed)
                        }
                        sensorClassifier.reset()
                        debugLogs = debugLogBuffer.add("ENGINE", "Switched to ${next.name}", currentTimeMillis())
                    }
                } else {
                    null
                },
                motionFirstEnabled = motionFirstEnabled,
                onMotionFirstEnabledChange = if (PhoneDebugRecorder.isDebugBuild && trackingMode.isPocket) {
                    { enabled ->
                        motionFirstEnabled = enabled
                        FusionPreferences.saveMotionFirstEnabled(enabled)
                        fusionHost.withEngine {
                            it.motionFirstEnabled = enabled
                            it.reset(keepCalibration = true)
                            it.setTargetRakats(session.state.value.counter.target)
                            it.resetCycleForNewStart(session.state.value.counter.completed)
                        }
                        debugLogs = debugLogBuffer.add(
                            "ENGINE",
                            if (enabled) "Pocket: Motion-first" else "Pocket: Legacy angles",
                            currentTimeMillis(),
                        )
                    }
                } else {
                    null
                },
                fusionStatus = if (isV3) fusionStatus else null,
                isRecordingCsv = isRecordingCsv,
                hasRecordedCsv = hasRecordedCsv,
                onToggleRecordCsv = {
                    if (PhoneDebugRecorder.isRecording) {
                        val savedPath = PhoneDebugRecorder.stopRecording()
                        isRecordingCsv = false
                        hasRecordedCsv = savedPath != null
                        debugLogs = debugLogBuffer.add("REC", "Saved CSV: ${savedPath ?: "none"}", currentTimeMillis())
                    } else {
                        val started = PhoneDebugRecorder.startRecording(
                            mode = trackingMode,
                            prayerName = activePrayer.name,
                            expectedRakats = c.target,
                            calibrationProfileEncoded = savedProfile.encodeToString(),
                        )
                        isRecordingCsv = started
                        debugLogs = debugLogBuffer.add("REC", if (started) "Recording started" else "Record unavailable", currentTimeMillis())
                    }
                },
                onMarkGroundTruth = { code ->
                    PhoneDebugRecorder.markGroundTruth(code)
                    PlatformFeedback.calibrated()
                    debugLogs = debugLogBuffer.add("GT", "Marked $code", currentTimeMillis())
                },
                onShareRecordedCsv = {
                    PhoneDebugRecorder.shareLastRecording()
                },
                onOpenLiveGraph = {
                    showLiveActionGraph = true
                },
                sensorEventsPerSec = fusionHost.sensorEventsPerSec,
                cameraFps = cameraFps,
            )
        }

        if (showLiveActionGraph) {
            val initialLiveSnap = remember(fusionHost, showLiveActionGraph) {
                fusionHost.withEngine { it.snapshotTrace(appVersion, c.target, lastWindowMs = 60_000L) }
            }
            ActionGraphScreen(
                snapshot = initialLiveSnap,
                liveUpdates = true,
                onRefreshLive = {
                    fusionHost.withEngine { it.snapshotTrace(appVersion, c.target, lastWindowMs = 60_000L) }
                },
                onShare = {
                    val fullSnap = fusionHost.withEngine { it.snapshotTrace(appVersion, c.target) }
                    val targetId = activeSessionId
                    withContext(actionGraphIoDispatcher()) {
                        ActionGraphStorage.shareActionGraph(fullSnap, targetId)
                    }
                },
                onClose = { showLiveActionGraph = false },
            )
        }

        // Phone Post-Session Review Modal with large >= 48dp [-]/[+] creating non-destructive CorrectionEvents
        if (showReviewModal) {
            PhonePostSessionReviewModal(
                sessionId = activeSessionId,
                prayerName = strings.getPrayerName(activePrayer.id, currentHistoryPrayerName()),
                rawCompletedRakats = autoDetectedRakats,
                targetRakats = c.target,
                confidence = c.confidence,
                captureSource = trackingMode.toCaptureSource(),
                initialAdjustedRakats = c.completed,
                initialCorrections = liveCorrectionEvents,
                taraweehSetNumber = if (isTaraweeh) taraweehSetNumber else 0,
                taraweehPriorCumulativeRakats = if (isTaraweeh) taraweehCumulativeRakats else 0,
                timelineEntries = reviewTimelineEntries,
                autoScrollToTimeline = hasReviewAttentionEvents,
                onResume = { editedRakats, editedCorrections ->
                    val delta = editedRakats - session.state.value.counter.completed
                    if (delta != 0) {
                        session.adjust(delta)
                        fusionHost.withEngine {
                            it.setCompletedRakats(session.state.value.counter.completed)
                            it.recordManualAdjust(delta, session.state.value.counter.completed, "phone_post_session_review")
                        }
                        hasPerformedProgress = editedRakats > activeMasbuqOffset
                    }
                    liveCorrectionEvents = editedCorrections
                    showReviewModal = false
                    syncPauseState()
                },
                onOpenActionGraph = if (canShowActionGraphInReview(trackingMode)) {
                    {
                        reviewActionGraphSnapshot = fusionHost.withEngine { it.snapshotTrace(appVersion, c.target) }
                    }
                } else {
                    null
                },
                onSave = { finalRakats, corrections ->
                    val reviewDelta = finalRakats - session.state.value.counter.completed
                    fusionHost.withEngine {
                        if (reviewDelta != 0) {
                            it.setCompletedRakats(finalRakats)
                            it.recordManualAdjust(reviewDelta, finalRakats, "phone_post_session_review")
                        }
                        it.stopSession()
                    }
                    session.stopSession()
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
                        val targetId = activeSessionId
                        PrayerHistoryRepository.deleteSession(targetId)
                        SessionAuditRepository.deleteAudit(targetId, recordTombstone = false)
                        launchActionGraphIo { ActionGraphStorage.deleteTrace(targetId) }
                    }
                    showReviewModal = false
                    onBack()
                },
                onDiscard = {
                    fusionHost.withEngine { it.stopSession() }
                    session.stopSession()
                    sessionDiscarded = true
                    sessionReviewedAndFinalized = true
                    val targetId = activeSessionId
                    PrayerHistoryRepository.deleteSession(targetId)
                    SessionAuditRepository.deleteAudit(targetId, recordTombstone = false)
                    launchActionGraphIo { ActionGraphStorage.deleteTrace(targetId) }
                    showReviewModal = false
                    onBack()
                }
            )
        }

        val reviewGraph = reviewActionGraphSnapshot
        if (reviewGraph != null) {
            ActionGraphScreen(
                snapshot = reviewGraph,
                liveUpdates = false,
                onShare = { snap ->
                    val targetId = activeSessionId
                    withContext(actionGraphIoDispatcher()) {
                        ActionGraphStorage.shareActionGraph(snap, targetId)
                    }
                },
                onClose = { reviewActionGraphSnapshot = null },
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

/**
 * Gates 22 Hz [SensorEngineStatus] emissions to Compose State so steady postures and the pure-black
 * pocket shield avoid redundant recompositions while discrete state transitions and live debug views
 * stay instantaneous.
 */
internal fun shouldEmitSensorStatus(
    current: SensorEngineStatus,
    updated: SensorEngineStatus,
    showDebug: Boolean,
    isShielded: Boolean,
): Boolean {
    if (showDebug) return true
    if (
        current.mode != updated.mode ||
        current.isCalibrated != updated.isCalibrated ||
        current.calibrationEpoch != updated.calibrationEpoch ||
        current.isWalkingRejected != updated.isWalkingRejected ||
        current.isPhoneEnclosed != updated.isPhoneEnclosed ||
        current.isMatFlatAndStill != updated.isMatFlatAndStill ||
        current.isModeBlocked != updated.isModeBlocked ||
        current.activeSensorCount != updated.activeSensorCount ||
        current.healthWarning != updated.healthWarning ||
        current.statusHint != updated.statusHint ||
        current.sensorHealth != updated.sensorHealth
    ) {
        return true
    }
    if (isShielded) return false
    if (!updated.isCalibrated) {
        return (updated.calibrationProgress * 50f).toInt() != (current.calibrationProgress * 50f).toInt()
    }
    val tiltDeltaDeg = abs(updated.tiltFromBaselineDeg.toInt() - current.tiltFromBaselineDeg.toInt())
    if (tiltDeltaDeg >= 2) return true
    if ((updated.signalQuality * 20f).toInt() != (current.signalQuality * 20f).toInt()) return true
    return (updated.pocketDetection.confidence * 20f).toInt() != (current.pocketDetection.confidence * 20f).toInt()
}


