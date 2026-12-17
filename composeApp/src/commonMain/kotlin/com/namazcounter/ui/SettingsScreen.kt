package com.namazcounter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.domain.CalibrationProfile
import com.namazcounter.domain.CameraLensMode
import com.namazcounter.domain.InAppReviewTracker
import com.namazcounter.domain.SensorAvailabilityState
import com.namazcounter.domain.SensorHealthReport
import com.namazcounter.domain.SessionAuditRepository
import com.namazcounter.domain.TrackingMode
import com.namazcounter.platform.AppPreferences
import com.namazcounter.platform.FeedbackMode
import com.namazcounter.platform.PhoneFeedbackPreferences
import com.namazcounter.platform.PhoneStepFeedbackPreferences
import com.namazcounter.platform.PhoneWatchSyncBridge
import com.namazcounter.platform.PlatformStoreActions
import com.namazcounter.platform.StepFeedbackMode
import com.namazcounter.platform.currentTimeMillis
import com.namazcounter.platform.probeDeviceSensorHealth

internal const val PREF_TRACKING_MODE: String = "tracking_mode"
internal const val PREF_CAMERA_LENS_MODE: String = "camera_lens_mode"
internal const val PREF_PICKER_CUSTOM_RAKATS: String = "picker_custom_rakats"
internal const val PREF_PICKER_WITR_RAKATS: String = "picker_witr_rakats"
internal const val PREF_PICKER_TARAWEEH_SET_SIZE: String = "picker_taraweeh_set_size"

internal fun loadPersistedCameraLensMode(): CameraLensMode {
    val raw = AppPreferences.getString(PREF_CAMERA_LENS_MODE, CameraLensMode.AUTO.name)
    return CameraLensMode.entries.firstOrNull { it.name == raw } ?: CameraLensMode.AUTO
}

internal fun persistCameraLensMode(mode: CameraLensMode) {
    AppPreferences.setString(PREF_CAMERA_LENS_MODE, mode.name)
}

/**
 * Pure 2-step confirmation gate for destructive "Delete All Local Data":
 * - Tap 1 (`currentlyArmed == false`): arms confirmation without deleting anything.
 * - Tap 2 (`currentlyArmed == true`): executes [onExecuteDelete] and disarms.
 */
internal fun stepDeleteAllLocalDataConfirmation(
    currentlyArmed: Boolean,
    onExecuteDelete: () -> Unit,
): Boolean {
    if (!currentlyArmed) return true
    onExecuteDelete()
    return false
}

/**
 * Wipes all locally stored prayer history, audit metadata, synced watch traces/calibration,
 * review-prompt counters, and persisted session/picker defaults while preserving onboarding
 * completion, theme, and language preferences.
 */
internal fun performDeleteAllLocalData() {
    SessionAuditRepository.clearAllLocalData()
    PhoneWatchSyncBridge.clearSyncedStateAndFiles()
    com.namazcounter.platform.ActionGraphStorage.clearAllTraces()
    InAppReviewTracker.reset()
    AppPreferences.setString(PREF_TRACKING_MODE, TrackingMode.CAMERA.storageKey)
    AppPreferences.setString(PREF_CAMERA_LENS_MODE, CameraLensMode.AUTO.name)
    AppPreferences.setBoolean(PREF_PRIMARY_WATCH_SELECTED, false)
    AppPreferences.setString(PREF_PICKER_CUSTOM_RAKATS, "2")
    AppPreferences.setString(PREF_PICKER_WITR_RAKATS, "3")
    AppPreferences.setString(PREF_PICKER_TARAWEEH_SET_SIZE, "2")
    for (mode in TrackingMode.entries) {
        FusionPreferences.saveTempoModelEncoded(mode, "")
        AppPreferences.setString("fusion_calib_v1_${mode.storageKey}", "")
    }
}

/**
 * Dedicated full-screen Settings & Privacy page replacing the former cramped dialog.
 * Adapts cleanly between single-column handheld portrait and two-column landscape/tablet layouts
 * with full RTL mirroring, safe-area insets, and 48dp+ accessible touch targets.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenGuide: () -> Unit,
    onDataDeleted: () -> Unit = {},
) {
    val strings = LocalAppStrings.current
    val isRtl = LocalAppLanguage.current.isRtl
    val chevron = if (isRtl) "‹" else "›"
    val backGlyph = if (isRtl) "→" else "←"

    var showLanguageDialog by remember { mutableStateOf(false) }
    var showCalibrationCoach by remember { mutableStateOf(false) }
    var diagnosticsEnabled by remember { mutableStateOf(SessionAuditRepository.isOptInDiagnosticsEnabled()) }
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var confirmDeleteAll by remember { mutableStateOf(false) }

    val syncedProfile by SessionAuditRepository.syncedCalibrationProfile.collectAsState()
    val feedbackMode by PhoneFeedbackPreferences.mode.collectAsState()
    val stepFeedbackOverride by PhoneStepFeedbackPreferences.overrideMode.collectAsState()
    val stepFeedbackDisplayMode = stepFeedbackOverride ?: StepFeedbackMode.VIBRATE
    val isUpdateDownloaded by PlatformStoreActions.isUpdateDownloaded.collectAsState()
    val sensorHealth = remember { probeDeviceSensorHealth() }

    val handleDiagnosticsToggle: (Boolean) -> Unit = { enabled ->
        diagnosticsEnabled = enabled
        SessionAuditRepository.setOptInDiagnosticsEnabled(enabled)
    }
    val handleDeleteClick: () -> Unit = {
        confirmDeleteAll = stepDeleteAllLocalDataConfirmation(
            currentlyArmed = confirmDeleteAll,
            onExecuteDelete = {
                performDeleteAllLocalData()
                diagnosticsEnabled = false
                exportStatus = strings.settingsDeleteAllDone
                onDataDeleted()
            },
        )
    }

    // Modals (LanguageSelectorDialog & CalibrationCoachModal via ModalOverlayContainer) own Back while open.
    BackHandler(enabled = !showLanguageDialog && !showCalibrationCoach) {
        onBack()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("settings_screen"),
    ) {
        val foldInfo = rememberDeviceFoldInfo()
        NeoTactileBackground {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
                contentAlignment = Alignment.TopCenter,
            ) {
                val layoutSpec = computeAdaptiveLayoutSpec(maxWidth, maxHeight, foldInfo)
                val isWideLayout = layoutSpec.isDualPane
                val headerMaxWidth = if (layoutSpec.isDualPane || layoutSpec.isTabletopSplit) {
                    layoutSpec.contentMaxWidthDp.dp
                } else {
                    680.dp
                }

                @Composable
                fun SettingsHeaderBar() {
                    Row(
                        modifier = Modifier
                            .widthIn(max = headerMaxWidth)
                            .fillMaxWidth()
                            .padding(horizontal = layoutSpec.horizontalPaddingDp.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("settings_back_button")
                                    .semantics { contentDescription = strings.backButton }
                                    .clip(CircleShape)
                                    .background(AppTheme.PillBackground)
                                    .border(1.2.dp, AppTheme.PillBorder, CircleShape)
                                    .clickable(onClick = onBack),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = backGlyph,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = AppTheme.TextPrimary,
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = strings.settingsTitle,
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = AppTheme.TextPrimary,
                                    letterSpacing = (-0.4).sp,
                                    maxLines = 1,
                                )
                                Text(
                                    text = strings.appName,
                                    fontSize = 12.sp,
                                    color = AppTheme.TextSecondary,
                                    maxLines = 1,
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(AppTheme.AccentEmerald.copy(alpha = 0.14f))
                                .border(1.dp, AppTheme.AccentEmerald.copy(alpha = 0.45f), RoundedCornerShape(50))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = strings.settingsOfflineBadge,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.AccentEmerald,
                                maxLines = 1,
                            )
                        }
                    }
                }

                if (layoutSpec.isTabletopSplit) {
                    val topScrollState = rememberScrollState()
                    val bottomScrollState = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("settings_tabletop_layout"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            SettingsHeaderBar()
                            Column(
                                modifier = Modifier
                                    .widthIn(max = headerMaxWidth)
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .verticalScroll(topScrollState)
                                    .padding(horizontal = layoutSpec.horizontalPaddingDp.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                AppearanceAndLanguageCard(
                                    strings = strings,
                                    chevron = chevron,
                                    onOpenLanguageSelector = { showLanguageDialog = true },
                                )
                                Spacer(Modifier.height(4.dp))
                            }
                        }

                        Spacer(Modifier.height(layoutSpec.hingeGapDp.dp))

                        Column(
                            modifier = Modifier
                                .widthIn(max = headerMaxWidth)
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(bottomScrollState)
                                .padding(horizontal = layoutSpec.horizontalPaddingDp.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            TrackingAndSensorsCard(
                                strings = strings,
                                chevron = chevron,
                                feedbackMode = feedbackMode,
                                stepFeedbackMode = stepFeedbackDisplayMode,
                                syncedProfile = syncedProfile,
                                sensorHealth = sensorHealth,
                                onOpenCalibrationCoach = { showCalibrationCoach = true },
                                onOpenGuide = onOpenGuide,
                            )
                            DataAndPrivacyCard(
                                strings = strings,
                                diagnosticsEnabled = diagnosticsEnabled,
                                exportStatus = exportStatus,
                                confirmDeleteAll = confirmDeleteAll,
                                onDiagnosticsToggle = handleDiagnosticsToggle,
                                onExportStatus = { exportStatus = it },
                                onDeleteClick = handleDeleteClick,
                            )
                            AppInfoAndDisclaimerCard(
                                strings = strings,
                                chevron = chevron,
                                isUpdateDownloaded = isUpdateDownloaded,
                            )
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                } else {
                    val scrollState = rememberScrollState()
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        SettingsHeaderBar()

                        if (isWideLayout) {
                            Row(
                                modifier = Modifier
                                    .widthIn(max = layoutSpec.contentMaxWidthDp.dp)
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .verticalScroll(scrollState)
                                    .padding(horizontal = layoutSpec.horizontalPaddingDp.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(layoutSpec.hingeGapDp.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    AppearanceAndLanguageCard(
                                        strings = strings,
                                        chevron = chevron,
                                        onOpenLanguageSelector = { showLanguageDialog = true },
                                    )
                                    TrackingAndSensorsCard(
                                        strings = strings,
                                        chevron = chevron,
                                        feedbackMode = feedbackMode,
                                        stepFeedbackMode = stepFeedbackDisplayMode,
                                        syncedProfile = syncedProfile,
                                        sensorHealth = sensorHealth,
                                        onOpenCalibrationCoach = { showCalibrationCoach = true },
                                        onOpenGuide = onOpenGuide,
                                    )
                                    Spacer(Modifier.height(16.dp))
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    DataAndPrivacyCard(
                                        strings = strings,
                                        diagnosticsEnabled = diagnosticsEnabled,
                                        exportStatus = exportStatus,
                                        confirmDeleteAll = confirmDeleteAll,
                                        onDiagnosticsToggle = handleDiagnosticsToggle,
                                        onExportStatus = { exportStatus = it },
                                        onDeleteClick = handleDeleteClick,
                                    )
                                    AppInfoAndDisclaimerCard(
                                        strings = strings,
                                        chevron = chevron,
                                        isUpdateDownloaded = isUpdateDownloaded,
                                    )
                                    Spacer(Modifier.height(16.dp))
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .widthIn(max = 680.dp)
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .verticalScroll(scrollState)
                                    .padding(horizontal = layoutSpec.horizontalPaddingDp.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                AppearanceAndLanguageCard(
                                    strings = strings,
                                    chevron = chevron,
                                    onOpenLanguageSelector = { showLanguageDialog = true },
                                )
                                TrackingAndSensorsCard(
                                    strings = strings,
                                    chevron = chevron,
                                    feedbackMode = feedbackMode,
                                    stepFeedbackMode = stepFeedbackDisplayMode,
                                    syncedProfile = syncedProfile,
                                    sensorHealth = sensorHealth,
                                    onOpenCalibrationCoach = { showCalibrationCoach = true },
                                    onOpenGuide = onOpenGuide,
                                )
                                DataAndPrivacyCard(
                                    strings = strings,
                                    diagnosticsEnabled = diagnosticsEnabled,
                                    exportStatus = exportStatus,
                                    confirmDeleteAll = confirmDeleteAll,
                                    onDiagnosticsToggle = handleDiagnosticsToggle,
                                    onExportStatus = { exportStatus = it },
                                    onDeleteClick = handleDeleteClick,
                                )
                                AppInfoAndDisclaimerCard(
                                    strings = strings,
                                    chevron = chevron,
                                    isUpdateDownloaded = isUpdateDownloaded,
                                )
                                Spacer(Modifier.height(20.dp))
                            }
                        }
                    }
                }
            }
        }

        if (showLanguageDialog) {
            BackHandler { showLanguageDialog = false }
            LanguageSelectorDialog(onDismiss = { showLanguageDialog = false })
        }

        if (showCalibrationCoach) {
            CalibrationCoachModal(
                onOpenOnWatch = { PhoneWatchSyncBridge.openWatchCalibrationCoach() },
                onDismiss = { showCalibrationCoach = false },
            )
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    accent: Color = AppTheme.ElectricBlueTop,
    content: @Composable ColumnScope.() -> Unit,
) {
    NeoGlassSlab(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        backgroundColor = AppTheme.NeoGlassBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
                Text(
                    text = title.uppercase(),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp,
                    color = AppTheme.TextSecondary,
                )
            }
            content()
        }
    }
}

@Composable
private fun SettingsRowTile(
    title: String,
    subtitle: String? = null,
    testTag: String,
    trailing: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 54.dp)
            .testTag(testTag)
            .clip(RoundedCornerShape(16.dp))
            .background(AppTheme.PillBackground)
            .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = AppTheme.TextPrimary,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    color = AppTheme.TextSecondary,
                    lineHeight = 15.sp,
                )
            }
        }
        trailing()
    }
}

@Composable
private fun AppearanceAndLanguageCard(
    strings: AppStrings,
    chevron: String,
    onOpenLanguageSelector: () -> Unit,
) {
    SettingsSectionCard(
        title = strings.settingsAppearanceSection,
        accent = AppTheme.ElectricBlueTop,
    ) {
        SettingsRowTile(
            title = strings.settingsAppearanceTitle,
            subtitle = if (AppTheme.isDark) strings.settingsThemeDark else strings.settingsThemeLight,
            testTag = "settings_theme_toggle_row",
            onClick = { AppTheme.toggleTheme() },
            trailing = {
                Switch(
                    checked = AppTheme.isDark,
                    onCheckedChange = { AppTheme.toggleTheme() },
                    modifier = Modifier.testTag("settings_theme_switch"),
                )
            },
        )

        SettingsRowTile(
            title = strings.settingsLanguageTitle,
            subtitle = "English • العربية • हिन्दी • اردو",
            testTag = "settings_language_button",
            onClick = onOpenLanguageSelector,
            trailing = {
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
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackingAndSensorsCard(
    strings: AppStrings,
    chevron: String,
    feedbackMode: FeedbackMode,
    stepFeedbackMode: StepFeedbackMode,
    syncedProfile: CalibrationProfile?,
    sensorHealth: SensorHealthReport,
    onOpenCalibrationCoach: () -> Unit,
    onOpenGuide: () -> Unit,
) {
    SettingsSectionCard(
        title = strings.settingsTrackingSection,
        accent = AppTheme.SanctuaryGold,
    ) {
        // Feedback Mode 3-way segmented pill (all 48dp+ touch targets)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_feedback_mode_row")
                .clip(RoundedCornerShape(16.dp))
                .background(AppTheme.PillBackground)
                .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = strings.settingsFeedbackModeTitle,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = AppTheme.TextPrimary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag(tag)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (active) AppTheme.ElectricBlueTop.copy(alpha = 0.22f)
                                else AppTheme.NeoGlassBackground,
                            )
                            .border(
                                width = if (active) 1.4.dp else 1.dp,
                                color = if (active) AppTheme.ElectricBlueTop else AppTheme.PillBorder,
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable { PhoneFeedbackPreferences.setMode(mode) }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                            color = if (active) AppTheme.ElectricBlueTop else AppTheme.TextSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                        )
                    }
                }
            }
        }

        // Per-step tactile/audio feedback 3-way segmented pill (Off / Vibrate / Sound + Vibrate)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_step_feedback_row")
                .clip(RoundedCornerShape(16.dp))
                .background(AppTheme.PillBackground)
                .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = strings.settingsStepFeedbackTitle,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = AppTheme.TextPrimary,
            )
            Text(
                text = strings.settingsStepFeedbackSubtitle,
                fontSize = 11.5.sp,
                color = AppTheme.TextSecondary,
                lineHeight = 16.sp,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val stepModes = listOf(
                    Triple(StepFeedbackMode.OFF, strings.settingsStepFeedbackOff, "settings_step_feedback_off"),
                    Triple(StepFeedbackMode.VIBRATE, strings.settingsStepFeedbackVibrate, "settings_step_feedback_vibrate"),
                    Triple(StepFeedbackMode.SOUND_AND_VIBRATE, strings.settingsStepFeedbackSoundVibrate, "settings_step_feedback_sound_vibrate"),
                )
                stepModes.forEach { (mode, label, tag) ->
                    val active = stepFeedbackMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag(tag)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (active) AppTheme.SanctuaryGold.copy(alpha = 0.22f)
                                else AppTheme.NeoGlassBackground,
                            )
                            .border(
                                width = if (active) 1.4.dp else 1.dp,
                                color = if (active) AppTheme.SanctuaryGold else AppTheme.PillBorder,
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable { PhoneStepFeedbackPreferences.setMode(mode) }
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                            color = if (active) AppTheme.SanctuaryGold else AppTheme.TextSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                        )
                    }
                }
            }
        }

        // Android 13+ Lock-Screen Notifications (pre-prayer opt-in, never interrupts prayer start)
        val notificationPermission = rememberNotificationPermissionState()
        if (notificationPermission.isRequiredOnPlatform && !notificationPermission.isGranted) {
            val openSystemSettings = shouldOpenNotificationSettingsInsteadOfPrompt(
                hasRequestedOnce = notificationPermission.hasRequestedOnce,
                shouldShowRationale = notificationPermission.shouldShowRationale,
            )
            SettingsRowTile(
                title = strings.settingsNotificationsTitle,
                subtitle = strings.notificationPermissionHint,
                testTag = "settings_notification_permission_row",
                onClick = {
                    if (openSystemSettings) {
                        notificationPermission.openAppSettings()
                    } else {
                        notificationPermission.launchPermissionRequest()
                    }
                },
                trailing = {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("settings_allow_notifications_button")
                            .clip(RoundedCornerShape(12.dp))
                            .background(AppTheme.ElectricBlueTop.copy(alpha = 0.16f))
                            .border(1.dp, AppTheme.ElectricBlueTop.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (openSystemSettings) strings.openSettings else strings.notificationPermissionAllow,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppTheme.ElectricBlueTop,
                            maxLines = 1,
                        )
                    }
                },
            )
        }

        // Calibration Coach
        SettingsRowTile(
            title = strings.watchCalibrationCoachButton,
            subtitle = strings.settingsCalibrationCoachSubtitle,
            testTag = "settings_calibration_coach_button",
            onClick = onOpenCalibrationCoach,
            trailing = {
                Text(
                    text = chevron,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.TextSecondary,
                )
            },
        )

        // Setup Guide / Onboarding Walkthrough
        SettingsRowTile(
            title = strings.settingsSetupGuideTitle,
            subtitle = strings.settingsSetupGuideSubtitle,
            testTag = "settings_setup_guide_button",
            onClick = onOpenGuide,
            trailing = {
                Text(
                    text = chevron,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.TextSecondary,
                )
            },
        )

        if (syncedProfile != null) {
            val wrist = when (syncedProfile.wristSideKey?.lowercase()) {
                "right" -> strings.calibrationWristRight
                else -> strings.calibrationWristLeft
            }
            val hand = when (syncedProfile.handStyleKey?.lowercase()) {
                "sides", "sadl", "open" -> strings.calibrationHandSides
                else -> strings.calibrationHandFolded
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppTheme.ElectricBlueTop.copy(alpha = 0.10f))
                    .border(1.dp, AppTheme.ElectricBlueTop.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    text = strings.settingsSyncedWatchCalibration
                        .replace("%1", wrist)
                        .replace("%2", hand),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AppTheme.TextPrimary,
                )
            }
        }

        // Live Multi-Sensor Readiness & Fallback Overview
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_sensor_readiness_card")
                .clip(RoundedCornerShape(16.dp))
                .background(AppTheme.PillBackground)
                .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = strings.settingsSensorReadinessTitle,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = AppTheme.TextPrimary,
            )
            Text(
                text = strings.settingsSensorReadinessSummary.replace("%1", sensorHealth.usableCount.toString()),
                fontSize = 11.5.sp,
                color = AppTheme.TextSecondary,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val items = listOf(
                    strings.debugLabelGravity.substringBefore(" ") to sensorHealth.gravity,
                    strings.debugLabelLinearAccel.substringBefore(" ") to sensorHealth.linearAcceleration,
                    strings.debugLabelGyroscope.substringBefore(" ") to sensorHealth.gyroscope,
                    strings.debugChipRotation to sensorHealth.rotationVector,
                    strings.debugChipProximity to sensorHealth.proximity,
                    strings.debugChipLight to sensorHealth.light,
                    strings.debugChipBarometer to sensorHealth.barometer,
                )
                items.forEach { (label, state) ->
                    val chipColor = when (state) {
                        SensorAvailabilityState.WORKING -> AppTheme.AccentEmerald
                        SensorAvailabilityState.FALLBACK -> AppTheme.SanctuaryGold
                        SensorAvailabilityState.MISSING,
                        SensorAvailabilityState.NOT_REPORTING -> AppTheme.TextMuted
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(chipColor.copy(alpha = 0.14f))
                            .border(1.dp, chipColor.copy(alpha = 0.45f), RoundedCornerShape(50))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(chipColor),
                        )
                        Text(
                            text = "$label · ${state.shortLabel}",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = chipColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DataAndPrivacyCard(
    strings: AppStrings,
    diagnosticsEnabled: Boolean,
    exportStatus: String?,
    confirmDeleteAll: Boolean,
    onDiagnosticsToggle: (Boolean) -> Unit,
    onExportStatus: (String) -> Unit,
    onDeleteClick: () -> Unit,
) {
    SettingsSectionCard(
        title = strings.settingsDataPrivacySection,
        accent = AppTheme.AccentEmerald,
    ) {
        // Offline privacy guarantee banner
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(AppTheme.AccentEmerald.copy(alpha = 0.12f))
                .border(1.dp, AppTheme.AccentEmerald.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(
                text = strings.settingsOfflineGuarantee,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = AppTheme.AccentEmerald,
                lineHeight = 17.sp,
            )
        }

        // Export History (JSON / CSV)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = strings.settingsExportHistoryTitle,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = AppTheme.TextPrimary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("export_history_json_button")
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.PillBackground)
                        .border(1.2.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(14.dp))
                        .clickable {
                            val now = currentTimeMillis()
                            val jsonText = SessionAuditRepository.exportHistoryAsJson(now)
                            PhoneWatchSyncBridge.exportTextToLocalFileAsync(
                                filename = "namaz_history_$now.json",
                                content = jsonText,
                                mimeType = "application/json",
                                shareViaSheet = true,
                            ) { savedPath ->
                                onExportStatus(
                                    if (savedPath != null) {
                                        strings.settingsExportReady
                                            .replace("%1", "JSON")
                                            .replace("%2", jsonText.length.toString())
                                            .replace("%3", savedPath)
                                    } else {
                                        strings.settingsExportGenerated
                                            .replace("%1", "JSON")
                                            .replace("%2", jsonText.length.toString())
                                    }
                                )
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = strings.settingsExportJson,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.ElectricBlueTop,
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("export_history_csv_button")
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.PillBackground)
                        .border(1.2.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(14.dp))
                        .clickable {
                            val now = currentTimeMillis()
                            val csvText = SessionAuditRepository.exportHistoryAsCsv()
                            PhoneWatchSyncBridge.exportTextToLocalFileAsync(
                                filename = "namaz_history_$now.csv",
                                content = csvText,
                                mimeType = "text/csv",
                                shareViaSheet = true,
                            ) { savedPath ->
                                onExportStatus(
                                    if (savedPath != null) {
                                        strings.settingsExportReady
                                            .replace("%1", "CSV")
                                            .replace("%2", csvText.length.toString())
                                            .replace("%3", savedPath)
                                    } else {
                                        strings.settingsExportGenerated
                                            .replace("%1", "CSV")
                                            .replace("%2", csvText.length.toString())
                                    }
                                )
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = strings.settingsExportCsv,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.ElectricBlueTop,
                    )
                }
            }
            if (!exportStatus.isNullOrBlank()) {
                Text(
                    text = exportStatus,
                    fontSize = 11.5.sp,
                    color = AppTheme.SanctuaryGold,
                    lineHeight = 16.sp,
                )
            }
        }

        // Opt-In Diagnostics toggle (strictly OFF by default)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(AppTheme.PillBackground)
                .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(16.dp))
                .clickable { onDiagnosticsToggle(!diagnosticsEnabled) }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = strings.settingsOptInDiagnosticsTitle,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.TextPrimary,
                )
                Text(
                    text = strings.settingsOptInDiagnosticsDesc,
                    fontSize = 11.5.sp,
                    color = AppTheme.TextSecondary,
                    lineHeight = 15.sp,
                )
            }
            Switch(
                checked = diagnosticsEnabled,
                onCheckedChange = onDiagnosticsToggle,
                modifier = Modifier.testTag("opt_in_diagnostics_switch"),
            )
        }

        // 2-step Delete All Local Data
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 50.dp)
                .testTag("delete_all_local_data_button")
                .clip(RoundedCornerShape(16.dp))
                .background(
                    if (confirmDeleteAll) AppTheme.AccentRose.copy(alpha = 0.25f)
                    else AppTheme.AccentRose.copy(alpha = 0.12f),
                )
                .border(1.3.dp, AppTheme.AccentRose, RoundedCornerShape(16.dp))
                .clickable(onClick = onDeleteClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (confirmDeleteAll) strings.settingsDeleteAllConfirm else strings.settingsDeleteAllData,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AppTheme.AccentRose,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun AppInfoAndDisclaimerCard(
    strings: AppStrings,
    chevron: String,
    isUpdateDownloaded: Boolean,
) {
    SettingsSectionCard(
        title = strings.religiousAidTitle,
        accent = AppTheme.SanctuaryGold,
    ) {
        SettingsRowTile(
            title = strings.settingsRateApp,
            subtitle = strings.settingsRateAppSubtitle,
            testTag = "settings_rate_app_button",
            onClick = { PlatformStoreActions.requestInAppReview(userInitiated = true) },
            trailing = {
                Text(
                    text = chevron,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.TextSecondary,
                )
            },
        )

        if (isUpdateDownloaded) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .testTag("settings_complete_update_button")
                    .clip(RoundedCornerShape(16.dp))
                    .background(AppTheme.AccentEmerald.copy(alpha = 0.16f))
                    .border(1.2.dp, AppTheme.AccentEmerald, RoundedCornerShape(16.dp))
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

        if (PlatformStoreActions.isIosPlatform) {
            SettingsRowTile(
                title = strings.settingsCheckAppStoreUpdates,
                subtitle = strings.settingsCheckAppStoreSubtitle,
                testTag = "settings_check_updates_button",
                onClick = { PlatformStoreActions.openStoreForUpdates() },
                trailing = {
                    Text(
                        text = chevron,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextSecondary,
                    )
                },
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("religious_aid_disclaimer")
                .clip(RoundedCornerShape(16.dp))
                .background(AppTheme.PillBackground)
                .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(16.dp))
                .padding(14.dp),
        ) {
            Text(
                text = strings.religiousAidDisclaimer,
                fontSize = 11.5.sp,
                color = AppTheme.TextSecondary,
                lineHeight = 16.5.sp,
            )
        }
    }
}
