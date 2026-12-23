package com.namazcounter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.namazcounter.domain.Posture

/**
 * Supported Languages: English, Urdu (اردو), Hindi (हिन्दी), Arabic (العربية).
 */
enum class AppLanguage(val code: String, val displayName: String, val nativeName: String, val isRtl: Boolean) {
    ENGLISH("en", "English", "English", false),
    URDU("ur", "Urdu", "اردو", true),
    HINDI("hi", "Hindi", "हिन्दी", false),
    ARABIC("ar", "Arabic", "العربية", true)
}

/**
 * Type-safe string dictionary interface for complete 4-language localization.
 * Implemented as singleton objects (`EnglishStrings`, `UrduStrings`, `HindiStrings`, `ArabicStrings`)
 * to avoid JVM's 255-parameter constructor descriptor limit and eliminate synthetic data-class bloat.
 */
interface AppStrings {
    // App Branding
    val appName: String
    val appSubtitle: String

    // Navigation & Tabs
    val fardTab: String
    val sunnahTab: String
    val historyTab: String
    val skip: String
    val continueButton: String
    val startPraying: String
    val allowCamera: String
    val cameraAccessReady: String

    // Quick Start & Custom Session
    val quickStart: String
    val begin: String
    val customSession: String
    val customGoalQuickSelectLabel: String
    val rakatsLabel: String
    val start: String
    val rakatsPrayedSuffix: String
    val savedPrayerHistory: String
    val historySubtitle: String
    val sujudSahwNoted: String

    // Prayers
    val fajrName: String
    val fajrDetail: String
    val dhuhrName: String
    val dhuhrDetail: String
    val asrName: String
    val asrDetail: String
    val maghribName: String
    val maghribDetail: String
    val ishaName: String
    val ishaDetail: String
    val jumuahName: String
    val jumuahDetail: String
    val tahajjudName: String
    val tahajjudDetail: String
    val duhaName: String
    val duhaDetail: String
    val witrName: String
    val witrDetail: String
    val sunnah2Name: String
    val sunnah2Detail: String
    val sunnah4Name: String
    val sunnah4Detail: String
    val taraweehName: String
    val taraweehDetail: String
    val customPrayerName: String

    // Postures
    val qiyam: String
    val ruku: String
    val sajda: String
    val sajda1: String
    val jalsa: String
    val sajda2: String
    val sujudSahw: String

    // Onboarding Slide 1 (Doubt Resolution)
    val slide1Title: String
    val slide1Desc: String
    val slide1Tag1: String
    val slide1Tag2: String
    val slide1RakatProgress: String
    val slide1RakatConfirmed: String
    val slide1Resolving: String
    val slide1VerifiedBadge: String
    val slide1DoubtBadge: String
    val slide1TrackingBadge: String

    // Onboarding Slide 2 (Omission Tracking)
    val slide2Title: String
    val slide2Desc: String
    val slide2Tag1: String
    val slide2Tag2: String
    val slide2QiyamAlign: String
    val slide2RukuDetected: String
    val slide2SajdaDetected: String
    val slide2AlertBadge: String

    // Onboarding Slide 3 (Setup & Framing)
    val slide3Title: String
    val slide3Desc: String
    val slide3Tag1: String
    val slide3Tag2: String
    val slide3Distance: String
    val slide3AutoZoomActive: String
    val slide3TooClose: String
    val slide3Step1: String
    val slide3Step2: String
    val slide3Step3: String

    // Onboarding Slide 4 (Privacy)
    val slide4Title: String
    val slide4Desc: String
    val slide4Tag1: String
    val slide4Tag2: String
    val slide4PrivacyBadge: String

    // Camera HUD & Guidance
    val inFrame: String
    val stepBack: String
    val rakatsCompleted: String
    val rakatSequence: String
    val completedOf: String
    val standingStepBack: String
    val standingStandUpright: String
    val standingStandingUpright: String
    val standingBowingDetected: String
    val standingStraighten: String
    val standingSajda1Detected: String
    val standingSitUpright: String
    val standingDropSajda2: String
    val standingSajda2Done: String
    val standingCompleted: String
    val scanningForWorshipper: String
    val resetButton: String
    val missedRukuWarning: String
    val matchWaiting: String
    val matchFewer: String
    val matchComplete: String
    val matchExtra: String
    val cameraFlip: String
    val cameraRear: String
    val cameraLensAuto: String
    val cameraLensWide: String
    val cameraLensUltraWide: String
    val cameraLensCloseRangeAuto: String
    val foldPostureTabletop: String
    val foldPostureBook: String
    val dateToday: String
    val dateYesterday: String
    val dateJustNow: String
    val sessionPaused: String
    val sessionPausedHint: String
    val countingDisclaimer: String
    val janazahUnsupportedNote: String
    val masbuqOffsetLabel: String
    val masbuqStartFromFirst: String
    val masbuqJoinedLate: String
    val reviewConfirmedBadge: String
    val reviewUncertainBadge: String
    val religiousAidTitle: String
    val religiousAidDisclaimer: String
    val backButton: String
    val onboardingEyebrowTrack: String
    val onboardingEyebrowPosture: String
    val onboardingEyebrowModes: String
    val onboardingEyebrowPrivacy: String
    val onboardingModeCamera: String
    val onboardingModePocket: String
    val onboardingModeMat: String
    val onboardingPocketTitle: String
    val onboardingPocketDesc: String
    val onboardingPocketTag1: String
    val onboardingPocketTag2: String
    val onboardingMatTitle: String
    val onboardingMatDesc: String
    val onboardingMatTag1: String
    val onboardingMatTag2: String
    val onboardingModeWatch: String
    val onboardingWatchTitle: String
    val onboardingWatchDesc: String
    val onboardingWatchTag1: String
    val onboardingWatchTag2: String
    val onboardingWatchBadgeCalibrated: String
    val onboardingWatchBadgeSynced: String
    val onboardingWatchFooterQiyam: String
    val onboardingWatchFooterRuku: String
    val onboardingWatchFooterSajda: String
    val onboardingWatchFooterJalsa: String
    val onboardingWatchFooterIncrement: String
    val onboardingPrivacyTitle: String
    val onboardingPrivacyDesc: String
    val onboardingEyebrowSetup: String
    val onboardingSetupTitle: String
    val onboardingSetupDesc: String
    val onboardingPrimaryWatchHint: String
    val onboardingPrimaryPhoneHint: String
    val onboardingWatchStatusStandby: String
    val onboardingCameraOptionalTitle: String
    val onboardingCameraOptionalDesc: String

    // Settings & Privacy Screen
    val settingsTitle: String
    val settingsAppearanceSection: String
    val settingsTrackingSection: String
    val settingsDataPrivacySection: String
    val settingsSensorReadinessTitle: String
    val settingsSensorReadinessSummary: String
    val settingsOfflineBadge: String
    val settingsCalibrationCoachSubtitle: String
    val settingsAppearanceTitle: String
    val settingsThemeDark: String
    val settingsThemeLight: String
    val settingsLanguageTitle: String
    val settingsSetupGuideTitle: String
    val settingsSetupGuideSubtitle: String
    val settingsOfflineGuarantee: String
    val settingsSyncedWatchCalibration: String
    val settingsExportHistoryTitle: String
    val settingsExportJson: String
    val settingsExportCsv: String
    val settingsExportReady: String
    val settingsExportGenerated: String
    val settingsOptInDiagnosticsTitle: String
    val settingsOptInDiagnosticsDesc: String
    val settingsDeleteAllData: String
    val settingsDeleteAllConfirm: String
    val settingsDeleteAllDone: String
    val settingsDone: String
    val openSettings: String
    val cameraDeniedHint: String
    val watchSyncIosPlanned: String
    val settingsRateApp: String
    val settingsRateAppSubtitle: String
    val settingsCheckAppStoreUpdates: String
    val settingsCheckAppStoreSubtitle: String

    // Dynamic Witr / Taraweeh & Multi-Set
    val witrDetailDynamic: String
    val taraweehDetailDynamic: String
    val taraweehSetBadge: String
    val taraweehNextSetButton: String

    // Feedback Mode & Play Flexible Update
    val settingsFeedbackModeTitle: String
    val settingsFeedbackVibrateChime: String
    val settingsFeedbackVibrateOnly: String
    val settingsFeedbackSilent: String
    val updateDownloadedPill: String
    val updateRestartAction: String

    // Onboarding Primary Mode Preference
    val onboardingPrimaryModeLabel: String
    val onboardingPrimaryWatch: String
    val onboardingPrimaryPhone: String

    // Watch Companion & Live Mirror
    val watchTitle: String
    val watchCompanionTitle: String
    val watchConnectedPrefix: String
    val watchOfflineReady: String
    val watchIosPhase8: String
    val watchLaunchPrefix: String
    val watchCalibrationCoachButton: String
    val watchLiveMirrorHeader: String
    val watchMirrorCountingIndependently: String
    val watchPosturePrefix: String
    val watchNotCalibrated: String
    val watchSyncedSessionsCount: String

    // Review Modal
    val reviewModalTitle: String
    val reviewDetectedEdits: String
    val reviewRawUnchanged: String
    val reviewDiscard: String
    val reviewSaveSession: String
    val reviewResumePrayer: String

    // History Tab, Chart, Detail & Manual Entry
    val historySessionsStat: String
    val historyTodayStat: String
    val historyCompletedStat: String
    val historyAvgPerSession: String
    val historyOfflineLog: String
    val historyLogButton: String
    val historyClearAll: String
    val historyConfirmClear: String
    val historyEmptyMessage: String
    val historyDailyChartTitle: String
    val historyWeeklyChartTitle: String
    val historyDailyChip: String
    val historyWeeklyChip: String
    val historyThisWeek: String
    val historyBadgeUncertain: String
    val historyBadgeAdjusted: String
    val historyDetailFinalCount: String
    val historyDetailRawDetected: String
    val historyDetailSource: String
    val historyDetailConfidence: String
    val historyDetailMasbuqOffset: String
    val historyDetailAuditTitle: String
    val historyDetailNoEdits: String
    val historyDetailDelete: String
    val historyDetailClose: String
    val historyDetailEditCount: String
    val historyDetailSaveEdit: String
    val manualEntryTitle: String
    val manualEntryCancel: String
    val manualEntrySave: String
    val sourceManual: String
    val sourceWatch: String
    val sourceCamera: String
    val sourceChest: String
    val sourceTrouser: String
    val sourceMat: String

    // Calibration Coach (Visual + Offline TTS)
    val coachModalTitle: String
    val coachSpeakPrompt: String
    val coachOpenOnWatch: String
    val coachAutoSpeak: String
    val coachClose: String
    val coachNextPosture: String
    val coachStep1Title: String
    val coachStep1Prompt: String
    val coachStep2Title: String
    val coachStep2Prompt: String
    val coachStep3Title: String
    val coachStep3Prompt: String
    val coachStep4Title: String
    val coachStep4Prompt: String
    val coachStep5Title: String
    val coachStep5Prompt: String
    val coachHoldSeconds: String
    val coachTwoRakats: String

    // Sensor Mode Components, Debug Overlay & Camera Error
    val modeCameraShort: String
    val modeChestShort: String
    val modeTrouserShort: String
    val modeMatShort: String
    val modeWatchShort: String
    val modeHintWatch: String
    val modeHintCamera: String
    val modeHintChest: String
    val modeHintTrouser: String
    val modeHintMat: String
    val guardSwitchPocket: String
    val sensorMatReady: String
    val sensorPlaceFlat: String
    val sensorCalibrating: String
    val sensorMatDefaultHint: String
    val sensorPocketDefaultHint: String
    val sensorActiveCount: String
    val sensorInPocketPct: String
    val sensorPocketPct: String
    val sensorLockReady: String
    val sensorFlatOk: String
    val sensorTiltFlat: String
    val sensorRecalibrate: String
    val sensorDebug: String
    val sensorShield: String
    val pocketShieldActive: String
    val pocketHoldToUnlock: String
    val pocketUnlocking: String
    val pocketToUnlock: String
    val sensorInspect: String
    val debugTitle: String
    val debugClearLog: String
    val debugClose: String
    val cameraErrorTitle: String
    val cameraErrorRetry: String
    val sessionStatusScreenCheck: String
    val sessionStatusPhoneMoving: String
    val sessionStatusPropUpright: String
    val sessionStatusCovered: String
    val sessionStatusMoving: String
    val sessionStatusSensorsLive: String
    val sessionStatusCalibrating: String
    val pickerRakatUnitShort: String
    val pickerTaraweehSetPill: String
    val watchLastSyncedPrefix: String
    val historyWeekAgoShort: String
    val cameraInitErrorLifecycle: String
    val cameraInitErrorModelMissing: String
    val cameraInitErrorModelFailed: String
    val cameraInitErrorCode: String
    val cameraInitErrorOpen: String
    val debugSectionPocket: String
    val debugInPocketConfirmed: String
    val debugNotInPocket: String
    val debugNoPocketSignals: String
    val debugSectionTelemetry: String
    val debugWaitingStream: String
    val debugLabelGravity: String
    val debugLabelLinearAccel: String
    val debugLabelGyroscope: String
    val debugChipRotation: String
    val debugChipProximity: String
    val debugChipLight: String
    val debugChipBarometer: String
    val debugChipTiltDelta: String
    val debugChipCalib: String
    val debugChipWalkFilter: String
    val debugChipCamGuard: String
    val debugSectionHealth: String
    val debugSectionEventLog: String
    val debugEmptyLogHint: String
    val notificationPermissionHint: String
    val notificationPermissionAllow: String

    // Camera Multi-Person Selection & Worshipper Lock
    val cameraSelectPersonPrompt: String
    val cameraPersonLockedBadge: String
    val cameraSwitchPersonAction: String
    val cameraTargetLostHint: String
    val cameraPersonLabel: String

    // Foreground Sensor Tracking Notification (Android)
    val sensorNotifChannelName: String
    val sensorNotifChannelDesc: String
    val sensorNotifDefaultTitle: String
    val sensorNotifDefaultDetail: String
    val settingsNotificationsTitle: String
    val sessionNotificationDeclinedHint: String

    // Pocket & Prayer Mat Pre-Lock Readiness Feedback
    val sensorSignalStrength: String
    val sensorReadinessCalibratingPocket: String
    val sensorReadinessCalibratingMat: String
    val sensorReadinessSlipIntoPocket: String
    val sensorReadinessInPocketArmed: String
    val sensorReadinessMatArmed: String
    val sensorReadinessWalkingPaused: String

    // Localized Lock-Screen Sensor Notification Status & Watch Calibration Labels
    val notifPostureDetected: String
    val notifTargetCompleted: String
    val notifTrackingActive: String
    val notifCalibratedListening: String
    val notifReanchoredListening: String
    val calibrationWristLeft: String
    val calibrationWristRight: String
    val calibrationHandFolded: String
    val calibrationHandSides: String

    // Detection V3 HUD, Activity Gate, Calibration Wizard & Debug Overlay
    val fusionConfidenceHigh: String
    val fusionConfidenceMedium: String
    val fusionConfidenceUncertain: String
    val fusionHoldWalking: String
    val fusionHoldPhoneMoved: String
    val fusionHoldNotInPlace: String
    val fusionUncertainRakatToast: String
    val fusionUncertainRukuNotObserved: String
    val walkingGuardTitle: String
    val walkingGuardSubtitle: String
    val motionFirstModeLabel: String
    val motionFirstModeOn: String
    val motionFirstModeOff: String
    val calibWizardTitle: String
    val calibWizardQuickTitle: String
    val calibStepStand: String
    val calibStepRuku: String
    val calibStepSajda: String
    val calibStepJalsa: String
    val calibStepMatFlat: String
    val calibStepMatProstrate: String
    val calibStepMatSitBack: String
    val calibStepCameraStand: String
    val calibStepQuickReanchor: String
    val calibHoldStill: String
    val calibMoveIntoPosition: String
    val calibRedoPrompt: String
    val calibFullRecalibrate: String
    val calibSkip: String
    val debugSectionV3Engine: String
    val debugEngineToggleV3: String
    val debugEngineToggleLegacy: String
    val debugRecorderSection: String
    val debugRecordStart: String
    val debugRecordStop: String
    val debugRecordShare: String
    val debugRecordGtHint: String
    val debugV3State: String
    val debugV3Activity: String
    val debugV3Angles: String
    val debugV3Height: String
    val debugV3Observed: String

    // Step Feedback, Occlusion / Obstruction Safety, Sajda Sahw, Target Overshoot & Review Timeline
    val settingsStepFeedbackTitle: String
    val settingsStepFeedbackSubtitle: String
    val settingsStepFeedbackOff: String
    val settingsStepFeedbackVibrate: String
    val settingsStepFeedbackSoundVibrate: String
    val cameraLowerOcclusionTip: String
    val matPhoneCoveredBanner: String
    val fusionUncertainOccluded: String
    val fusionBridgedOcclusionLabel: String
    val fusionWorkerDegradedResume: String
    val sessionExtraRakatBeyondTarget: String
    val sajdaSahwLabel: String
    val reviewTimelineTitle: String
    val reviewMissedSujoodLabel: String
    val fusionUncertainContaminated: String
    val fusionUncertainLowScore: String
    val fusionUncertainStandUpNotObserved: String
    val fusionUncertainJalsaNotClear: String
    val debugEvidenceSection: String
    val debugActiveSensorsLabel: String
    val debugLastDecisionLabel: String
    val reviewSahwAddAsRakat: String

    // Current Salah (Timezone), Uncluttered Home & Continuous Multi-Namaz Queue
    val currentSalahNowBadge: String
    val currentSalahQueueFull: String
    val pickerModeSetupTitle: String
    val pickerCustomRakatAction: String
    val queueTitle: String
    val queueStartAction: String
    val queueEditAction: String
    val queueClearAction: String
    val queueEmptyHint: String
    val queueAddCustomAction: String
    val queueAddContentDesc: String
    val queueTotalSummary: String
    val sessionQueueStepBadge: String
    val sessionQueueNextButton: String
    val sessionQueueStandUpHint: String
    val sessionQueueCompletedAll: String
    val actionGraphTitle: String
    val actionGraphSeeDetected: String
    val actionGraphLiveButton: String
    val actionGraphFitAll: String
    val actionGraphShareButton: String
    val actionGraphShareFailed: String
    val actionGraphEmptyTitle: String
    val actionGraphEmptyHint: String
    val actionGraphTapToInspect: String
    val actionGraphLiveWindowBadge: String
    val actionGraphTruncatedNotice: String
    val pocketAnchorReady: String
    val pocketManualStandStart: String
    val notifCalibratingNotCounting: String
    val calibFallbackToDefaults: String
}

/**
 * Global Language State (persisted across app restarts).
 * On first launch (before any saved choice), seeds automatically from the OS preferred language.
 */
object AppLocale {
    private const val PREF_LANG = "app_selected_language"

    private fun loadSavedLanguage(): AppLanguage {
        val saved = com.namazcounter.platform.AppPreferences.getString(PREF_LANG, "").trim()
        val effectiveCode = saved.ifEmpty {
            com.namazcounter.platform.detectSystemLanguageCode()
        }
        return AppLanguage.entries.firstOrNull { it.code == effectiveCode } ?: AppLanguage.ENGLISH
    }

    var currentLanguage by mutableStateOf(loadSavedLanguage())

    fun setLanguage(lang: AppLanguage) {
        currentLanguage = lang
        com.namazcounter.platform.AppPreferences.setString(PREF_LANG, lang.code)
    }

    val strings: AppStrings
        get() = when (currentLanguage) {
            AppLanguage.ENGLISH -> EnglishStrings
            AppLanguage.URDU -> UrduStrings
            AppLanguage.HINDI -> HindiStrings
            AppLanguage.ARABIC -> ArabicStrings
        }
}

val LocalAppStrings = compositionLocalOf<AppStrings> { EnglishStrings }
val LocalAppLanguage = compositionLocalOf { AppLanguage.ENGLISH }

/**
 * Language Selector Dialog for instant switching between English, Urdu, Hindi, and Arabic.
 */
@Composable
fun LanguageSelectorDialog(
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        NeoGlassSlab(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(28.dp),
            backgroundColor = if (AppTheme.isDark) Color(0xFF131D2A).copy(alpha = 0.95f) else Color.White.copy(alpha = 0.95f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Select Language / اختر اللغة / زبان منتخب کریں / भाषा चुनें",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.TextPrimary
                )

                Spacer(Modifier.height(16.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppLanguage.entries.forEach { lang ->
                        val isSelected = AppLocale.currentLanguage == lang
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("language_option_${lang.code}")
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (isSelected) {
                                        if (AppTheme.isDark) Color(0xFF0284C7).copy(alpha = 0.25f) else Color(0xFF0284C7).copy(alpha = 0.12f)
                                    } else {
                                        Color.Transparent
                                    }
                                )
                                .border(
                                    1.2.dp,
                                    if (isSelected) Color(0xFF0284C7) else AppTheme.PillBorder,
                                    RoundedCornerShape(16.dp)
                                )
                                .clickable {
                                    AppLocale.setLanguage(lang)
                                    onDismiss()
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(if (isSelected) Color(0xFF0284C7) else Color.Transparent)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = lang.nativeName,
                                        fontSize = 16.sp,
                                        fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                                        color = if (isSelected) Color(0xFF0284C7) else AppTheme.TextPrimary
                                    )
                                }
                                Text(
                                    text = lang.displayName,
                                    fontSize = 12.5.sp,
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

/**
 * Localization helper for Prayer Names.
 */
fun AppStrings.getPrayerName(id: String, defaultName: String = ""): String {
    val lower = id.lowercase().trim()
    return when {
        lower.startsWith("fajr") -> fajrName
        lower.startsWith("dhuhr") -> dhuhrName
        lower.startsWith("asr") -> asrName
        lower.startsWith("maghrib") -> maghribName
        lower.startsWith("isha") -> ishaName
        lower.startsWith("jumuah") || lower.startsWith("jumu'ah") -> jumuahName
        lower.startsWith("tahajjud") -> tahajjudName
        lower.startsWith("witr") -> witrName
        lower.startsWith("duha") -> duhaName
        lower.startsWith("sunnah_2") || lower.startsWith("sunnah / nafl") -> sunnah2Name
        lower.startsWith("sunnah_4") || lower.startsWith("sunnah (4)") -> sunnah4Name
        lower.startsWith("taraweeh") -> {
            val suffix = id.indexOf('#').takeIf { it >= 0 }?.let { id.substring(it).trim() }
                ?: defaultName.indexOf('#').takeIf { it >= 0 }?.let { defaultName.substring(it).trim() }
            if (suffix != null) "$taraweehName $suffix" else taraweehName
        }
        lower.startsWith("custom") -> customPrayerName
        defaultName.isNotBlank() -> defaultName
        else -> id
    }
}

/**
 * Localization helper for Prayer Details.
 */
fun AppStrings.getPrayerDetail(id: String, defaultDetail: String = ""): String {
    val lower = id.lowercase().trim()
    return when {
        lower.startsWith("fajr") -> fajrDetail
        lower.startsWith("dhuhr") -> dhuhrDetail
        lower.startsWith("asr") -> asrDetail
        lower.startsWith("maghrib") -> maghribDetail
        lower.startsWith("isha") -> ishaDetail
        lower.startsWith("jumuah") || lower.startsWith("jumu'ah") -> jumuahDetail
        lower.startsWith("tahajjud") -> tahajjudDetail
        lower.startsWith("witr") -> witrDetail
        lower.startsWith("duha") -> duhaDetail
        lower.startsWith("sunnah_2") || lower.startsWith("sunnah / nafl") -> sunnah2Detail
        lower.startsWith("sunnah_4") || lower.startsWith("sunnah (4)") -> sunnah4Detail
        lower.startsWith("taraweeh") -> taraweehDetail
        lower.startsWith("custom") -> "$customPrayerName ($defaultDetail)"
        defaultDetail.isNotBlank() -> defaultDetail
        else -> ""
    }
}

/**
 * Localization helper for Date labels in History.
 */
fun AppStrings.getDateLabel(raw: String): String = when (raw.lowercase().trim()) {
    "today" -> dateToday
    "yesterday" -> dateYesterday
    "just now" -> dateJustNow
    else -> raw
}

/**
 * Intelligent prayer monogram initial letter generator.
 * In Arabic, strips the definite article prefix "ال" (Al-) before taking initial,
 * ensuring authentic distinct letters (Fajr -> ف, Dhuhr -> ظ, etc.) instead of repetitive "ا" (Alif).
 */
fun getPrayerMonogram(name: String, language: AppLanguage): String {
    val clean = if (language == AppLanguage.ARABIC) {
        name.removePrefix("ال").trim()
    } else {
        name.trim()
    }
    return clean.take(1)
}

/**
 * Localization helper for Postures.
 */
fun AppStrings.getPostureName(posture: Posture): String = when (posture) {
    Posture.QIYAM -> qiyam
    Posture.RUKU -> ruku
    Posture.SAJDA -> sajda
    Posture.JALSA -> jalsa
    Posture.UNKNOWN -> scanningForWorshipper
}
