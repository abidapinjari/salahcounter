package com.namazcounter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
 * Type-safe string dictionary for complete multi-language localization.
 */
data class AppStrings(
    // App Branding
    val appName: String,
    val appSubtitle: String,

    // Navigation & Tabs
    val fardTab: String,
    val sunnahTab: String,
    val historyTab: String,
    val skip: String,
    val continueButton: String,
    val startPraying: String,
    val allowCamera: String,
    val cameraAccessReady: String,

    // Quick Start & Custom Session
    val quickStart: String,
    val begin: String,
    val customSession: String,
    val rakatsLabel: String,
    val start: String,
    val rakatsPrayedSuffix: String,
    val savedPrayerHistory: String,
    val historySubtitle: String,
    val sujudSahwNoted: String,

    // Prayers
    val fajrName: String,
    val fajrDetail: String,
    val dhuhrName: String,
    val dhuhrDetail: String,
    val asrName: String,
    val asrDetail: String,
    val maghribName: String,
    val maghribDetail: String,
    val ishaName: String,
    val ishaDetail: String,
    val jumuahName: String,
    val jumuahDetail: String,
    val tahajjudName: String,
    val tahajjudDetail: String,
    val duhaName: String,
    val duhaDetail: String,
    val witrName: String,
    val witrDetail: String,
    val sunnah2Name: String,
    val sunnah2Detail: String,
    val sunnah4Name: String,
    val sunnah4Detail: String,
    val taraweehName: String,
    val taraweehDetail: String,
    val customPrayerName: String,

    // Postures
    val qiyam: String,
    val ruku: String,
    val sajda: String,
    val sajda1: String,
    val jalsa: String,
    val sajda2: String,
    val sujudSahw: String,

    // Onboarding Slide 1 (Doubt Resolution)
    val slide1Title: String,
    val slide1Desc: String,
    val slide1Tag1: String,
    val slide1Tag2: String,
    val slide1RakatProgress: String,
    val slide1RakatConfirmed: String,
    val slide1Resolving: String,
    val slide1VerifiedBadge: String,
    val slide1DoubtBadge: String,
    val slide1TrackingBadge: String,

    // Onboarding Slide 2 (Omission Tracking)
    val slide2Title: String,
    val slide2Desc: String,
    val slide2Tag1: String,
    val slide2Tag2: String,
    val slide2QiyamAlign: String,
    val slide2RukuDetected: String,
    val slide2SajdaDetected: String,
    val slide2AlertBadge: String,

    // Onboarding Slide 3 (Setup & Framing)
    val slide3Title: String,
    val slide3Desc: String,
    val slide3Tag1: String,
    val slide3Tag2: String,
    val slide3Distance: String,
    val slide3AutoZoomActive: String,
    val slide3TooClose: String,
    val slide3Step1: String,
    val slide3Step2: String,
    val slide3Step3: String,

    // Onboarding Slide 4 (Privacy)
    val slide4Title: String,
    val slide4Desc: String,
    val slide4Tag1: String,
    val slide4Tag2: String,
    val slide4PrivacyBadge: String,

    // Camera HUD & Guidance
    val inFrame: String,
    val stepBack: String,
    val rakatsCompleted: String,
    val rakatSequence: String,
    val completedOf: String,
    val standingStepBack: String,
    val standingStandUpright: String,
    val standingStandingUpright: String,
    val standingBowingDetected: String,
    val standingStraighten: String,
    val standingSajda1Detected: String,
    val standingSitUpright: String,
    val standingDropSajda2: String,
    val standingSajda2Done: String,
    val standingCompleted: String,
    val scanningForWorshipper: String,
    val resetButton: String,
    val missedRukuWarning: String,
    val matchWaiting: String,
    val matchFewer: String,
    val matchComplete: String,
    val matchExtra: String,
    val cameraFlip: String,
    val cameraRear: String,
    val dateToday: String,
    val dateYesterday: String,
    val dateJustNow: String,
    val sessionPaused: String,
    val sessionPausedHint: String,
    val countingDisclaimer: String,
    val janazahUnsupportedNote: String,
    val masbuqOffsetLabel: String,
    val masbuqStartFromFirst: String,
    val masbuqJoinedLate: String,
    val reviewConfirmedBadge: String,
    val reviewUncertainBadge: String,
    val religiousAidTitle: String,
    val religiousAidDisclaimer: String,
    val backButton: String,
    val onboardingEyebrowTrack: String,
    val onboardingEyebrowPosture: String,
    val onboardingEyebrowModes: String,
    val onboardingEyebrowPrivacy: String,
    val onboardingModeCamera: String,
    val onboardingModePocket: String,
    val onboardingModeMat: String,
    val onboardingPocketTitle: String,
    val onboardingPocketDesc: String,
    val onboardingMatTitle: String,
    val onboardingMatDesc: String,

    // Settings & Privacy Modal
    val settingsTitle: String,
    val settingsAppearanceSection: String,
    val settingsAppearanceTitle: String,
    val settingsThemeDark: String,
    val settingsThemeLight: String,
    val settingsLanguageTitle: String,
    val settingsSetupGuideTitle: String,
    val settingsSetupGuideSubtitle: String,
    val settingsOfflineGuarantee: String,
    val settingsSyncedWatchCalibration: String,
    val settingsExportHistoryTitle: String,
    val settingsExportJson: String,
    val settingsExportCsv: String,
    val settingsExportReady: String,
    val settingsExportGenerated: String,
    val settingsOptInDiagnosticsTitle: String,
    val settingsOptInDiagnosticsDesc: String,
    val settingsDeleteAllData: String,
    val settingsDeleteAllConfirm: String,
    val settingsDeleteAllDone: String,
    val settingsDone: String,
    val openSettings: String,
    val cameraDeniedHint: String,
    val watchSyncIosPlanned: String,
    val settingsRateApp: String,
    val settingsRateAppSubtitle: String,
    val settingsCheckAppStoreUpdates: String,
    val settingsCheckAppStoreSubtitle: String
)

val EnglishStrings = AppStrings(
    appName = "Namaz Counter",
    appSubtitle = "AI Vision Engine",
    fardTab = "Fard",
    sunnahTab = "Sunnah",
    historyTab = "History",
    skip = "Skip",
    continueButton = "Continue",
    startPraying = "Start Praying",
    allowCamera = "Allow Camera",
    cameraAccessReady = "Camera Access Ready ✓",
    quickStart = "QUICK START",
    begin = "Begin →",
    customSession = "Custom Session",
    rakatsLabel = "Rakats",
    start = "Start",
    rakatsPrayedSuffix = "Rakats Prayed",
    savedPrayerHistory = "SAVED PRAYER HISTORY",
    historySubtitle = "Keep track of every prayer and rakat completed",
    sujudSahwNoted = "⚠️ Ruku check noted",

    fajrName = "Fajr",
    fajrDetail = "2 Rakats Fard (Dawn)",
    dhuhrName = "Dhuhr",
    dhuhrDetail = "4 Rakats Fard (Noon)",
    asrName = "Asr",
    asrDetail = "4 Rakats Fard (Afternoon)",
    maghribName = "Maghrib",
    maghribDetail = "3 Rakats Fard (Sunset)",
    ishaName = "Isha",
    ishaDetail = "4 Rakats Fard (Night)",
    jumuahName = "Jumu'ah",
    jumuahDetail = "2 Rakats Fard (Friday Congregational)",
    tahajjudName = "Tahajjud",
    tahajjudDetail = "2 Rakats Nafl (Night Vigil)",
    duhaName = "Duha",
    duhaDetail = "2 Rakats Nafl (Forenoon / Chasht)",
    witrName = "Witr",
    witrDetail = "3 Rakats Wajib (Night)",
    sunnah2Name = "Sunnah / Nafl (2)",
    sunnah2Detail = "2 Rakats Sunnah or Nafl",
    sunnah4Name = "Sunnah (4)",
    sunnah4Detail = "4 Rakats Sunnah Mu'akkadah",
    taraweehName = "Taraweeh",
    taraweehDetail = "2 Rakats Ramadan night prayer",
    customPrayerName = "Custom Prayer",

    qiyam = "Qiyam",
    ruku = "Ruku",
    sajda = "Sajda",
    sajda1 = "Sajda 1",
    jalsa = "Jalsa",
    sajda2 = "Sajda 2",
    sujudSahw = "Sujud Sahw",

    slide1Title = "Did You Miss Your Rakat?",
    slide1Desc = "Was that rakat 2 or 3? Did you perform one sajda or two? Glance at the screen anytime or check your count at the end, and adjust with +1 / −1 if needed.",
    slide1Tag1 = "Helps Track Rakats",
    slide1Tag2 = "Check at the End",
    slide1RakatProgress = "Rakat 2 in Progress",
    slide1RakatConfirmed = "Rakat 2 Counted ✓",
    slide1Resolving = "Checking Count...",
    slide1VerifiedBadge = "✓ 2 Rakats Counted • Use +1 / −1 if needed",
    slide1DoubtBadge = "🤔 Prayer Doubt: Was that Rakat 2 or 3? Glance to check",
    slide1TrackingBadge = "Tracking Rakat 2 • 0 Skipped Postures",

    slide2Title = "Did You Miss Anything?",
    slide2Desc = "On-device pose detection watches each posture (Qiyam ➔ Ruku ➔ Sajda). If a ruku appears to be skipped, the app shows a reminder to consider Sujud Sahw.",
    slide2Tag1 = "Ruku & Sajda Checks",
    slide2Tag2 = "Omission Reminders",
    slide2QiyamAlign = "Standing (Qiyam) • Upright Posture Detected ✓",
    slide2RukuDetected = "Bowing (Ruku) • Bowing Posture Detected ✓",
    slide2SajdaDetected = "Prostration (Sajda) • Prostration Detected ✓",
    slide2AlertBadge = "⚠️ Possible Skipped Ruku ➔ Reminder: Consider Sujud Sahw at End",

    slide3Title = "Place in Corner & Pray",
    slide3Desc = "Prop your phone in the corner, start the app, and walk back onto your mussalla (prayer mat). The camera focuses ~1.5m around you to help track your postures with fewer background distractions.",
    slide3Tag1 = "Corner Placement",
    slide3Tag2 = "1.5m Mussalla Focus",
    slide3Distance = "◄---- 1.5m – 2m to Mussalla ----►",
    slide3AutoZoomActive = "✓ Focused on Mussalla (~1.5m Focus • Fewer Distractions)",
    slide3TooClose = "Step onto your mussalla to begin",
    slide3Step1 = "1. Place phone in corner & start app",
    slide3Step2 = "2. Walk back onto your mussalla",
    slide3Step3 = "3. 1.5m focus on you • Ready to pray ✓",

    slide4Title = "Camera Permission",
    slide4Desc = "Camera access is needed solely for live posture detection. All frames are processed in volatile memory on your phone and discarded immediately.",
    slide4Tag1 = "100% Offline",
    slide4Tag2 = "No Video Saved",
    slide4PrivacyBadge = "🔒 100% On-Device Inference • 0 Frames Saved • Zero Internet Needed",

    inFrame = "In Frame",
    stepBack = "Step Back",
    rakatsCompleted = "RAKATS COMPLETED",
    rakatSequence = "RAKAT SEQUENCE",
    completedOf = "%d / 5 Completed",
    standingStepBack = "Step back 2–3 m into frame",
    standingStandUpright = "Stand upright to begin (Qiyam)",
    standingStandingUpright = "Standing upright (Qiyam)",
    standingBowingDetected = "Bowing (Ruku) detected",
    standingStraighten = "Straighten up, then go to Sajda",
    standingSajda1Detected = "1st Sajda detected",
    standingSitUpright = "Sit upright (Jalsa)",
    standingDropSajda2 = "Drop into 2nd Sajda",
    standingSajda2Done = "2nd Sajda complete ✓",
    standingCompleted = "Prayer Completed • Alhamdulillah!",
    scanningForWorshipper = "Scanning for worshipper",
    resetButton = "Reset",
    missedRukuWarning = "⚠️ Ruku not detected in %d rakat(s) — verify & consult a scholar if unsure",
    matchWaiting = "Waiting for prayer to begin",
    matchFewer = "%d more rakat(s) to go",
    matchComplete = "Matched — %d rakats complete! Alhamdulillah",
    matchExtra = "Extra rakat detected (%d over)",
    cameraFlip = "Flip ↺",
    cameraRear = "Rear ↺",
    dateToday = "Today",
    dateYesterday = "Yesterday",
    dateJustNow = "Just now",
    sessionPaused = "Paused",
    sessionPausedHint = "Paused — resume when ready",
    countingDisclaimer = "This is a counting aid and may miscount. You can correct it with +1 / −1.",
    janazahUnsupportedNote = "Funeral Prayer (Janazah) is not supported because it is performed standing without Ruku or Sajda.",
    masbuqOffsetLabel = "Masbuq Offset",
    masbuqStartFromFirst = "Start from 1st Rakat",
    masbuqJoinedLate = "Joined late • Start from Rakat %d",
    reviewConfirmedBadge = "✓ Confirmed",
    reviewUncertainBadge = "⚠️ Uncertain — Please verify count",
    religiousAidTitle = "Religious Aid Disclaimer",
    religiousAidDisclaimer = "Namaz Counter is a personal assistive counting tool designed to support focus during prayer. Sensor and camera readings can occasionally be affected by lighting, placement, or motion; always rely on your own certainty and consult qualified Islamic scholars for Fiqh rulings on doubt or Sujud al-Sahw.",
    backButton = "Back",
    onboardingEyebrowTrack = "RAKAT TRACKING",
    onboardingEyebrowPosture = "POSTURE ENGINE",
    onboardingEyebrowModes = "FLEXIBLE MODES",
    onboardingEyebrowPrivacy = "100% ON-DEVICE",
    onboardingModeCamera = "Camera",
    onboardingModePocket = "Pocket",
    onboardingModeMat = "Prayer Mat",
    onboardingPocketTitle = "Pocket Mode (Screen Locked)",
    onboardingPocketDesc = "Lock your screen and keep your phone in your front trouser or shirt pocket. Multi-sensor fusion tracks every Ruku and Sajda with zero camera needed.",
    onboardingMatTitle = "Prayer Mat Mode",
    onboardingMatDesc = "Place your phone flat face-up near the top of your prayer mat. Proximity and stillness sensing detect both Sajdas cleanly — even in a dark room.",

    settingsTitle = "Settings & Privacy",
    settingsAppearanceSection = "Appearance & Preferences",
    settingsAppearanceTitle = "Appearance",
    settingsThemeDark = "Dark Sanctuary",
    settingsThemeLight = "Light Sanctuary",
    settingsLanguageTitle = "Language",
    settingsSetupGuideTitle = "Setup Guide",
    settingsSetupGuideSubtitle = "Review placement & tracking tips",
    settingsOfflineGuarantee = "100% On-Device & Offline — zero internet permission, zero cloud uploads, zero analytics.",
    settingsSyncedWatchCalibration = "Synced Watch Calibration: %1 • %2",
    settingsExportHistoryTitle = "Export & Share Local History",
    settingsExportJson = "Export JSON",
    settingsExportCsv = "Export CSV",
    settingsExportReady = "%1 saved & ready to share (%2 bytes) → %3",
    settingsExportGenerated = "%1 generated (%2 bytes)",
    settingsOptInDiagnosticsTitle = "Opt-In Watch Diagnostics",
    settingsOptInDiagnosticsDesc = "OFF by default. When enabled, accepts local Watch CSV traces over Bluetooth and auto-deletes them from Watch after transfer.",
    settingsDeleteAllData = "Delete All Local Data",
    settingsDeleteAllConfirm = "Tap Again to Permanently Delete All Data",
    settingsDeleteAllDone = "All local prayer history and audit data deleted.",
    settingsDone = "Done",
    openSettings = "Open Settings",
    cameraDeniedHint = "Camera access is turned off for Namaz Counter. Enable it in Settings to use Camera Mode.",
    watchSyncIosPlanned = "Apple Watch companion sync is planned in Phase 8. Camera, Pocket, and Prayer Mat modes work fully offline on iPhone.",
    settingsRateApp = "Rate Namaz Counter",
    settingsRateAppSubtitle = "Share a rating to help fellow worshippers find the app",
    settingsCheckAppStoreUpdates = "Check App Store for Updates",
    settingsCheckAppStoreSubtitle = "Opens App Store directly (zero background network calls)"
)

val UrduStrings = AppStrings(
    appName = "نماز کاؤنٹر",
    appSubtitle = "اے آئی وژن انجن",
    fardTab = "فرض",
    sunnahTab = "سنت",
    historyTab = "تاریخ",
    skip = "چھوڑیں",
    continueButton = "جاری رکھیں",
    startPraying = "نماز شروع کریں",
    allowCamera = "کیمرہ کی اجازت دیں",
    cameraAccessReady = "کیمرہ تیار ہے ✓",
    quickStart = "فوری شروع",
    begin = "شروع کریں ←",
    customSession = "حسب ضرورت نماز",
    rakatsLabel = "رکعات",
    start = "شروع",
    rakatsPrayedSuffix = "رکعات ادا کیں",
    savedPrayerHistory = "محفوظ نماز کی تاریخ",
    historySubtitle = "ہر نماز اور مکمل رکعت کا حساب رکھیں",
    sujudSahwNoted = "⚠️ رکوع کی تصدیق درج",

    fajrName = "فجر",
    fajrDetail = "2 رکعت فرض (صبح صادق)",
    dhuhrName = "ظہر",
    dhuhrDetail = "4 رکعت فرض (دوپہر)",
    asrName = "عصر",
    asrDetail = "4 رکعت فرض (سہ پہر)",
    maghribName = "مغرب",
    maghribDetail = "3 رکعت فرض (غروب آفتاب)",
    ishaName = "عشاء",
    ishaDetail = "4 رکعت فرض (رات)",
    jumuahName = "جمعہ",
    jumuahDetail = "2 رکعت فرض (نماز جمعہ)",
    tahajjudName = "تہجد",
    tahajjudDetail = "2 رکعت نفل (رات کا آخری پہر)",
    duhaName = "ضحیٰ",
    duhaDetail = "2 رکعت نفل (چاشت)",
    witrName = "وتر",
    witrDetail = "3 رکعت واجب (رات)",
    sunnah2Name = "سنت / نفل (2)",
    sunnah2Detail = "2 رکعت سنت یا نفل",
    sunnah4Name = "سنت موکدہ (4)",
    sunnah4Detail = "4 رکعت سنت موکدہ",
    taraweehName = "تراویح",
    taraweehDetail = "2 رکعت قیام رمضان",
    customPrayerName = "حسب ضرورت نماز",

    qiyam = "قیام",
    ruku = "رکوع",
    sajda = "سجدہ",
    sajda1 = "پہلا سجدہ",
    jalsa = "جلسہ",
    sajda2 = "دوسرا سجدہ",
    sujudSahw = "سجدہ سہو",

    slide1Title = "کیا آپ رکعت بھول گئے؟",
    slide1Desc = "کیا وہ دوسری رکعت تھی یا تیسری؟ کیا ایک سجدہ کیا یا دو؟ دورانِ نماز اسکرین دیکھیں یا آخر میں گنتی چیک کریں، اور ضرورت ہو تو +1 / −1 سے درست کریں۔",
    slide1Tag1 = "رکعت گنتی میں مدد",
    slide1Tag2 = "آخر میں چیک کریں",
    slide1RakatProgress = "دوسری رکعت جاری ہے",
    slide1RakatConfirmed = "دوسری رکعت گن لی گئی ✓",
    slide1Resolving = "گنتی چیک ہو رہی ہے...",
    slide1VerifiedBadge = "✓ 2 رکعتیں گنی گئیں • ضرورت ہو تو +1 / −1 استعمال کریں",
    slide1DoubtBadge = "🤔 نماز میں شک: کیا رکعت 2 تھی یا 3؟ اسکرین دیکھیں",
    slide1TrackingBadge = "دوسری رکعت جاری • کوئی رکن نہیں چھوٹا",

    slide2Title = "کیا آپ سے کوئی رکن چھوٹ گیا؟",
    slide2Desc = "آن ڈیوائس پوز ڈیٹیکشن ہر رکن (قیام ➔ رکوع ➔ سجدہ) کو دیکھتا ہے۔ اگر رکوع چھوٹتا نظر آئے تو ایپ سجدہ سہو کی یاد دہانی دکھاتی ہے۔",
    slide2Tag1 = "رکوع اور سجدے کی نگرانی",
    slide2Tag2 = "چھوٹنے پر یاد دہانی",
    slide2QiyamAlign = "حالت قیام • سیدھا کھڑا ہونا ✓",
    slide2RukuDetected = "حالت رکوع • جھکاؤ کی شناخت ✓",
    slide2SajdaDetected = "حالت سجدہ • سجدے کی شناخت ✓",
    slide2AlertBadge = "⚠️ ممکنہ طور پر رکوع چھوٹ گیا ➔ یاد دہانی: آخر میں سجدہ سہو پر غور کریں",

    slide3Title = "کونے میں فون رکھیں اور نماز پڑھیں",
    slide3Desc = "اپنا فون کمرے کے کونے میں رکھیں، ایپ آن کریں، اور مصلے پر تشریف لے جائیں۔ کیمرہ مصلے کے ارد گرد تقریباً 1.5 میٹر پر فوکس رکھتا ہے تاکہ پس منظر کی مداخلت کم رہے۔",
    slide3Tag1 = "کونے میں فون",
    slide3Tag2 = "مصلے پر 1.5m فوکس",
    slide3Distance = "◄---- 1.5 تا 2 میٹر فاصلہ مصلے تک ----►",
    slide3AutoZoomActive = "✓ مصلے پر فوکس (تقریباً 1.5 میٹر دائرہ • کم مداخلت)",
    slide3TooClose = "نماز شروع کرنے کے لیے مصلے پر تشریف لائیں",
    slide3Step1 = "1. فون کونے میں رکھیں اور ایپ شروع کریں",
    slide3Step2 = "2. پیچھے مصلے پر تشریف لے جائیں",
    slide3Step3 = "3. مصلے پر 1.5m فوکس • نماز کے لیے تیار ✓",

    slide4Title = "کیمرہ کی اجازت",
    slide4Desc = "کیمرے کی اجازت صرف حالت نماز کی شناخت کے لیے درکار ہے۔ تمام فریمز فون کی ریم میں پروسیس ہوتے ہیں اور فوراً ختم کر دیے جاتے ہیں۔",
    slide4Tag1 = "100% آف لائن",
    slide4Tag2 = "کوئی ویڈیو محفوظ نہیں",
    slide4PrivacyBadge = "🔒 100% آن ڈیوائس پروسیسنگ • کوئی فریم محفوظ نہیں • انٹرنیٹ کی ضرورت نہیں",

    inFrame = "فریم میں موجود",
    stepBack = "پیچھے ہٹیں",
    rakatsCompleted = "مکمل رکعات",
    rakatSequence = "رکعت کے ارکان",
    completedOf = "%d / 5 مکمل",
    standingStepBack = "فریم میں آنے کے لیے 2 سے 3 میٹر پیچھے ہٹیں",
    standingStandUpright = "شروع کرنے کے لیے سیدھے کھڑے ہوں (قیام)",
    standingStandingUpright = "حالت قیام (قیام)",
    standingBowingDetected = "رکوع کی شناخت ہو گئی",
    standingStraighten = "سیدھے کھڑے ہوں، پھر سجدے میں جائیں",
    standingSajda1Detected = "پہلا سجدہ مکمل",
    standingSitUpright = "سیدھے بیٹھیں (جلسہ)",
    standingDropSajda2 = "دوسرے سجدے میں جائیں",
    standingSajda2Done = "دوسرا سجدہ مکمل ✓",
    standingCompleted = "نماز مکمل ہو گئی • الحمد للہ!",
    scanningForWorshipper = "نمازی کی تلاش جاری ہے",
    resetButton = "دوبارہ",
    missedRukuWarning = "⚠️ %d رکعت میں رکوع ریکارڈ نہیں ہوا — خود تصدیق کریں اور شک ہو تو عالمِ دین سے رجوع کریں",
    matchWaiting = "نماز شروع ہونے کا انتظار ہے",
    matchFewer = "%d مزید رکعتیں باقی ہیں",
    matchComplete = "مبارک ہو — %d رکعات مکمل ہو گئیں! الحمد للہ",
    matchExtra = "اضافی رکعت کی نشاندہی (%d زیادہ)",
    cameraFlip = "کیمرہ بدلیں ↺",
    cameraRear = "پچھلا کیمرہ ↺",
    dateToday = "آج",
    dateYesterday = "گزشتہ روز",
    dateJustNow = "ابھی ابھی",
    sessionPaused = "وقفہ",
    sessionPausedHint = "وقفہ — تیار ہونے پر جاری رکھیں",
    countingDisclaimer = "یہ گنتی میں مددگار ہے اور غلط گن سکتا ہے۔ آپ +1 / −1 سے اسے درست کر سکتے ہیں۔",
    janazahUnsupportedNote = "نمازِ جنازہ تعاون یافتہ نہیں کیونکہ یہ کھڑے ہو کر بغیر رکوع و سجدہ ادا کی جاتی ہے۔",
    masbuqOffsetLabel = "مسبوق آغاز",
    masbuqStartFromFirst = "پہلی رکعت سے شروع کریں",
    masbuqJoinedLate = "تاخیر سے شمولیت • رکعت %d سے آغاز",
    reviewConfirmedBadge = "✓ تصدیق شدہ",
    reviewUncertainBadge = "⚠️ غیر یقینی — براہِ کرم گنتی کی تصدیق کریں",
    religiousAidTitle = "مذہبی معاونت کی وضاحت",
    religiousAidDisclaimer = "نماز کاؤنٹر نماز میں توجہ برقرار رکھنے کے لیے ایک ذاتی معاون آلہ ہے۔ سینسر یا کیمرہ روشنی، زاویے یا حرکت سے متاثر ہو سکتے ہیں؛ ہمیشہ اپنے یقین پر اعتماد کریں اور شک یا سجدہ سہو کے شرعی احکام کے لیے مستند علمائے کرام سے رجوع کریں۔",
    backButton = "واپس",
    onboardingEyebrowTrack = "رکعت گنتی",
    onboardingEyebrowPosture = "ارکانِ نماز",
    onboardingEyebrowModes = "مختلف طریقے",
    onboardingEyebrowPrivacy = "مکمل آف لائن",
    onboardingModeCamera = "کیمرہ",
    onboardingModePocket = "جیب",
    onboardingModeMat = "مصلّٰی",
    onboardingPocketTitle = "جیب موڈ (اسکرین لاک)",
    onboardingPocketDesc = "اسکرین لاک کریں اور فون جیب میں رکھیں۔ ملٹی سینسر فیوژن بغیر کیمرے کے ہر رکوع اور سجدے کی نگرانی کرتا ہے۔",
    onboardingMatTitle = "مصلّٰی موڈ",
    onboardingMatDesc = "فون کو مصلّے کے اوپری حصے پر سیدھا رکھ دیں۔ پراکسیمیٹی اور استحکام سینسرز کم روشنی میں بھی دونوں سجدوں کی شناخت کرتے ہیں۔",

    settingsTitle = "ترتیبات اور رازداری",
    settingsAppearanceSection = "ظاہری شکل اور ترجیحات",
    settingsAppearanceTitle = "ظاہری شکل",
    settingsThemeDark = "تاریک سکون",
    settingsThemeLight = "روشن سکون",
    settingsLanguageTitle = "زبان",
    settingsSetupGuideTitle = "سیٹ اپ گائیڈ",
    settingsSetupGuideSubtitle = "فون رکھنے اور ٹریکنگ کی رہنمائی دیکھیں",
    settingsOfflineGuarantee = "100% آن ڈیوائس اور آف لائن — کوئی انٹرنیٹ اجازت نہیں، کوئی کلاؤڈ اپ لوڈ نہیں، کوئی اینالیٹکس نہیں۔",
    settingsSyncedWatchCalibration = "ہم آہنگ گھڑی کیلیبریشن: %1 • %2",
    settingsExportHistoryTitle = "مقامی تاریخ برآمد اور شیئر کریں",
    settingsExportJson = "JSON برآمد کریں",
    settingsExportCsv = "CSV برآمد کریں",
    settingsExportReady = "%1 محفوظ اور شیئر کے لیے تیار (%2 بائٹس) ← %3",
    settingsExportGenerated = "%1 تیار ہو گیا (%2 بائٹس)",
    settingsOptInDiagnosticsTitle = "اختیاری گھڑی تشخیصی ڈیٹا",
    settingsOptInDiagnosticsDesc = "بطورِ ڈیفالٹ بند۔ فعال کرنے پر بلوٹوتھ کے ذریعے گھڑی کی مقامی CSV فائلیں وصول کرتا ہے اور منتقلی کے بعد گھڑی سے خودکار حذف کر دیتا ہے۔",
    settingsDeleteAllData = "تمام مقامی ڈیٹا حذف کریں",
    settingsDeleteAllConfirm = "تمام ڈیٹا مستقل طور پر حذف کرنے کے لیے دوبارہ ٹیپ کریں",
    settingsDeleteAllDone = "تمام مقامی نماز کی تاریخ اور آڈٹ ڈیٹا حذف کر دیا گیا۔",
    settingsDone = "مکمل",
    openSettings = "ترتیبات کھولیں",
    cameraDeniedHint = "نماز کاؤنٹر کے لیے کیمرہ کی اجازت بند ہے۔ کیمرہ موڈ استعمال کرنے کے لیے ترتیبات میں اسے فعال کریں۔",
    watchSyncIosPlanned = "ایپل واچ کی ہم آہنگی مرحلہ 8 میں شامل کی جائے گی۔ کیمرہ، جیب اور مصلّٰی موڈز آئی فون پر مکمل آف لائن کام کرتے ہیں۔",
    settingsRateApp = "نماز کاؤنٹر کو درجہ دیں",
    settingsRateAppSubtitle = "دوسرے نمازیوں کی مدد کے لیے اپنی رائے درج کریں",
    settingsCheckAppStoreUpdates = "ایپ اسٹور پر اپ ڈیٹس چیک کریں",
    settingsCheckAppStoreSubtitle = "براہِ راست ایپ اسٹور کھولتا ہے (پس منظر میں کوئی نیٹ ورک نہیں)"
)

val HindiStrings = AppStrings(
    appName = "नमाज़ काउंटर",
    appSubtitle = "एआई विज़न इंजन",
    fardTab = "फ़र्ज़",
    sunnahTab = "सुन्नत",
    historyTab = "इतिहास",
    skip = "छोड़ें",
    continueButton = "आगे बढ़ें",
    startPraying = "नमाज़ शुरू करें",
    allowCamera = "कैमरा अनुमति दें",
    cameraAccessReady = "कैमरा तैयार है ✓",
    quickStart = "त्वरित प्रारंभ",
    begin = "शुरू करें →",
    customSession = "कस्टम सत्र",
    rakatsLabel = "रकात",
    start = "शुरू",
    rakatsPrayedSuffix = "रकात पढ़ी गई",
    savedPrayerHistory = "सहेजा गया नमाज़ इतिहास",
    historySubtitle = "हर नमाज़ और पूरी रकात का हिसाब रखें",
    sujudSahwNoted = "⚠️ रुकू जाँच दर्ज",

    fajrName = "फ़ज्र",
    fajrDetail = "2 रकात फ़र्ज़ (भोर)",
    dhuhrName = "ज़ुहर",
    dhuhrDetail = "4 रकात फ़र्ज़ (दोपहर)",
    asrName = "असर",
    asrDetail = "4 रकात फ़र्ज़ (तीसरा पहर)",
    maghribName = "मग़रिब",
    maghribDetail = "3 रकात फ़र्ज़ (सूर्यास्त)",
    ishaName = "इशा",
    ishaDetail = "4 रकात फ़र्ज़ (रात)",
    jumuahName = "जुमा",
    jumuahDetail = "2 रकात फ़र्ज़ (शुक्रवार की सामूहिक नमाज़)",
    tahajjudName = "तहज्जुद",
    tahajjudDetail = "2 रकात नफ़्ल (रात की नमाज़)",
    duhaName = "दुहा",
    duhaDetail = "2 रकात नफ़्ल (चाश्त)",
    witrName = "वित्र",
    witrDetail = "3 रकात वाजिब (रात)",
    sunnah2Name = "सुन्नत / नफ़्ल (2)",
    sunnah2Detail = "2 रकात सुन्नत या नफ़्ल",
    sunnah4Name = "सुन्नत (4)",
    sunnah4Detail = "4 रकात सुन्नत मोअक्कदा",
    taraweehName = "तरावीह",
    taraweehDetail = "2 रकात रमज़ान की नमाज़",
    customPrayerName = "कस्टम नमाज़",

    qiyam = "क़ियाम",
    ruku = "रुकू",
    sajda = "सजदा",
    sajda1 = "सजदा 1",
    jalsa = "जलसा",
    sajda2 = "सजदा 2",
    sujudSahw = "सजदा सहव",

    slide1Title = "क्या आप रकात भूल गए?",
    slide1Desc = "क्या वह रकात 2 थी या 3? क्या आपने एक सजदा किया या दो? कभी भी स्क्रीन देखें या अंत में गिनती जांचें, और ज़रूरत हो तो +1 / −1 से सुधारें।",
    slide1Tag1 = "रकात गिनती में मदद",
    slide1Tag2 = "अंत में जांचें",
    slide1RakatProgress = "रकात 2 प्रगति पर है",
    slide1RakatConfirmed = "रकात 2 गिनी गई ✓",
    slide1Resolving = "गिनती जांची जा रही है...",
    slide1VerifiedBadge = "✓ 2 रकात गिनी गईं • ज़रूरत हो तो +1 / −1 उपयोग करें",
    slide1DoubtBadge = "🤔 नमाज़ में संशय: क्या रकात 2 थी या 3? स्क्रीन देखें",
    slide1TrackingBadge = "रकात 2 ट्रैक की जा रही है • कोई मुद्रा नहीं छूटी",

    slide2Title = "क्या आपसे कुछ छूट गया?",
    slide2Desc = "ऑन-डिवाइस पोज़ डिटेक्शन हर मुद्रा (क़ियाम ➔ रुकू ➔ सजदा) को देखता है। यदि रुकू छूटता प्रतीत हो, तो ऐप सजदा सहव की याद दिलाता है।",
    slide2Tag1 = "रुकू और सजदा जांच",
    slide2Tag2 = "छूटने पर याद दिलाना",
    slide2QiyamAlign = "खड़े होना (क़ियाम) • सीधी मुद्रा पहचानी गई ✓",
    slide2RukuDetected = "झुकना (रुकू) • झुकने की मुद्रा पहचानी गई ✓",
    slide2SajdaDetected = "सजदा • सजदा मुद्रा पहचानी गई ✓",
    slide2AlertBadge = "⚠️ संभवतः रुकू छूट गया ➔ ध्यान दें: अंत में सजदा सहव पर विचार करें",

    slide3Title = "कोने में फोन रखें और नमाज़ पढ़ें",
    slide3Desc = "अपना फोन कोने में रखें, ऐप चालू करें, और मुसल्ले (जा-नमाज़) पर जाएं। कैमरा आपके चारों ओर लगभग 1.5 मीटर के दायरे पर फोकस रखता है ताकि पृष्ठभूमि का भटकाव कम रहे।",
    slide3Tag1 = "कोने में फोन सेटअप",
    slide3Tag2 = "मुसल्ले पर 1.5m फोकस",
    slide3Distance = "◄---- मुसल्ले तक 1.5 से 2 मीटर दूरी ----►",
    slide3AutoZoomActive = "✓ मुसल्ले पर फोकस (लगभग 1.5 मीटर क्षेत्र • कम भटकाव)",
    slide3TooClose = "शुरू करने के लिए मुसल्ले पर आएं",
    slide3Step1 = "1. कोने में फोन रखें और ऐप चालू करें",
    slide3Step2 = "2. पीछे मुसल्ले (जा-नमाज़) पर जाएं",
    slide3Step3 = "3. 1.5 मीटर फोकस • नमाज़ के लिए तैयार ✓",

    slide4Title = "कैमरा अनुमति",
    slide4Desc = "कैमरा एक्सेस की आवश्यकता केवल नमाज़ की मुद्राओं का पता लगाने के लिए है। सभी फ्रेम फोन की रैम में प्रोसेस होते हैं और तुरंत हटा दिए जाते हैं।",
    slide4Tag1 = "100% ऑफ़लाइन",
    slide4Tag2 = "कोई वीडियो सहेजा नहीं जाता",
    slide4PrivacyBadge = "🔒 100% ऑन-डिवाइस इन्फ़रेंस • कोई फ्रेम सहेजा नहीं जाता • इंटरनेट की आवश्यकता नहीं",

    inFrame = "फ़्रेम में",
    stepBack = "पीछे हटें",
    rakatsCompleted = "रकात पूर्ण",
    rakatSequence = "रकात क्रम",
    completedOf = "%d / 5 पूर्ण",
    standingStepBack = "फ़्रेम में आने के लिए 2–3 मीटर पीछे हटें",
    standingStandUpright = "शुरू करने के लिए सीधे खड़े हों (क़ियाम)",
    standingStandingUpright = "सीधे खड़े हैं (क़ियाम)",
    standingBowingDetected = "रुकू का पता चला",
    standingStraighten = "सीधे हों, फिर सजदे में जाएं",
    standingSajda1Detected = "पहला सजदा पहचाना गया",
    standingSitUpright = "सीधे बैठें (जलसा)",
    standingDropSajda2 = "दूसरे सजदे में जाएं",
    standingSajda2Done = "दूसरा सजदा पूर्ण ✓",
    standingCompleted = "नमाज़ पूर्ण हुई • अल्हम्दुलिल्लाह!",
    scanningForWorshipper = "नमाज़ी को खोजा जा रहा है",
    resetButton = "रीसेट",
    missedRukuWarning = "⚠️ %d रकात में रुकू दर्ज नहीं हुआ — कृपया स्वयं जाँचें और संशय होने पर आलिम से पूछें",
    matchWaiting = "नमाज़ शुरू होने की प्रतीक्षा है",
    matchFewer = "%d और रकात शेष हैं",
    matchComplete = "बधाई — %d रकात पूर्ण! अल्हम्दुलिल्लाह",
    matchExtra = "अतिरिक्त रकात पहचानी गई (%d अधिक)",
    cameraFlip = "कैमरा बदलें ↺",
    cameraRear = "पिछला कैमरा ↺",
    dateToday = "आज",
    dateYesterday = "कल",
    dateJustNow = "अभी-अभी",
    sessionPaused = "रुका हुआ",
    sessionPausedHint = "रुका हुआ — तैयार होने पर जारी रखें",
    countingDisclaimer = "यह गिनती में सहायक है और गिनती गलत हो सकती है। आप +1 / −1 से इसे सुधार सकते हैं।",
    janazahUnsupportedNote = "नमाज़-ए-जनाज़ा समर्थित नहीं है क्योंकि यह खड़े होकर बिना रुकू और सजदे के अदा की जाती है।",
    masbuqOffsetLabel = "मसबूक़ शुरुआत",
    masbuqStartFromFirst = "पहली रकात से शुरू करें",
    masbuqJoinedLate = "देर से शामिल • रकात %d से शुरू",
    reviewConfirmedBadge = "✓ पुष्ट",
    reviewUncertainBadge = "⚠️ अनिश्चित — कृपया गिनती जाँचें",
    religiousAidTitle = "धार्मिक सहायता अस्वीकरण",
    religiousAidDisclaimer = "नमाज़ काउंटर नमाज़ के दौरान एकाग्रता में मदद के लिए एक व्यक्तिगत सहायक उपकरण है। सेंसर और कैमरा रीडिंग रोशनी, स्थान या हरकत से प्रभावित हो सकती हैं; हमेशा अपने यक़ीन पर भरोसा करें और संशय या सजदा सहव के फ़िक़ही हुक्म के लिए योग्य इस्लामी विद्वानों से परामर्श करें।",
    backButton = "पीछे",
    onboardingEyebrowTrack = "रकात ट्रैकिंग",
    onboardingEyebrowPosture = "मुद्रा पहचान",
    onboardingEyebrowModes = "लचीले मोड",
    onboardingEyebrowPrivacy = "100% ऑफ़लाइन",
    onboardingModeCamera = "कैमरा",
    onboardingModePocket = "जेब",
    onboardingModeMat = "मुसल्ला",
    onboardingPocketTitle = "पॉकेट मोड (स्क्रीन लॉक)",
    onboardingPocketDesc = "स्क्रीन लॉक करके फोन को पैंट या शर्ट की जेब में रखें। मल्टी-सेंसर फ़्यूज़न बिना कैमरे के हर रुकू और सजदे को ट्रैक करता है।",
    onboardingMatTitle = "मुसल्ला (जा-नमाज़) मोड",
    onboardingMatDesc = "फोन को मुसल्ले के ऊपरी किनारे पर सीधा रखें। प्रॉक्सिमिटी और स्थिरता सेंसर कम रोशनी में भी दोनों सजदे पहचान लेते हैं।",

    settingsTitle = "सेटिंग्स और गोपनीयता",
    settingsAppearanceSection = "रूप-रंग और प्राथमिकताएँ",
    settingsAppearanceTitle = "रूप-रंग",
    settingsThemeDark = "डार्क सैंक्चुअरी",
    settingsThemeLight = "लाइट सैंक्चुअरी",
    settingsLanguageTitle = "भाषा",
    settingsSetupGuideTitle = "सेटअप गाइड",
    settingsSetupGuideSubtitle = "फ़ोन रखने और ट्रैकिंग के सुझाव देखें",
    settingsOfflineGuarantee = "100% ऑन-डिवाइस और ऑफ़लाइन — कोई इंटरनेट अनुमति नहीं, कोई क्लाउड अपलोड नहीं, कोई एनालिटिक्स नहीं।",
    settingsSyncedWatchCalibration = "सिंक वॉच कैलिब्रेशन: %1 • %2",
    settingsExportHistoryTitle = "स्थानीय इतिहास निर्यात और साझा करें",
    settingsExportJson = "JSON निर्यात करें",
    settingsExportCsv = "CSV निर्यात करें",
    settingsExportReady = "%1 सहेजा गया और साझा करने के लिए तैयार (%2 बाइट्स) → %3",
    settingsExportGenerated = "%1 तैयार किया गया (%2 बाइट्स)",
    settingsOptInDiagnosticsTitle = "वैकल्पिक वॉच डायग्नोस्टिक्स",
    settingsOptInDiagnosticsDesc = "डिफ़ॉल्ट रूप से बंद। सक्षम होने पर ब्लूटूथ के ज़रिए वॉच की स्थानीय CSV ट्रेस स्वीकार करता है और ट्रांसफ़र के बाद वॉच से स्वतः हटा देता है।",
    settingsDeleteAllData = "सारा स्थानीय डेटा हटाएँ",
    settingsDeleteAllConfirm = "सारा डेटा स्थायी रूप से हटाने के लिए फिर से टैप करें",
    settingsDeleteAllDone = "सारा स्थानीय नमाज़ इतिहास और ऑडिट डेटा हटा दिया गया।",
    settingsDone = "पूर्ण",
    openSettings = "सेटिंग्स खोलें",
    cameraDeniedHint = "नमाज़ काउंटर के लिए कैमरा अनुमति बंद है। कैमरा मोड उपयोग करने के लिए सेटिंग्स में इसे चालू करें।",
    watchSyncIosPlanned = "एप्पल वॉच सिंक चरण 8 में योजनाबद्ध है। कैमरा, पॉकेट और मुसल्ला मोड iPhone पर पूरी तरह ऑफ़लाइन काम करते हैं।",
    settingsRateApp = "नमाज़ काउंटर को रेट करें",
    settingsRateAppSubtitle = "अन्य नमाज़ियों की मदद के लिए अपनी रेटिंग साझा करें",
    settingsCheckAppStoreUpdates = "App Store पर अपडेट जांचें",
    settingsCheckAppStoreSubtitle = "सीधे App Store खोलता है (बैकग्राउंड में कोई नेटवर्क कॉल नहीं)"
)

val ArabicStrings = AppStrings(
    appName = "عداد الصلاة",
    appSubtitle = "محرك الرؤية الذكي",
    fardTab = "فرض",
    sunnahTab = "سنة",
    historyTab = "السجل",
    skip = "تخطي",
    continueButton = "متابعة",
    startPraying = "ابدأ الصلاة",
    allowCamera = "السماح للكاميرا",
    cameraAccessReady = "الكاميرا جاهزة ✓",
    quickStart = "البدء السريع",
    begin = "ابدأ ←",
    customSession = "جلسة مخصصة",
    rakatsLabel = "ركعات",
    start = "ابدأ",
    rakatsPrayedSuffix = "ركعات مؤداة",
    savedPrayerHistory = "سجل الصلوات المحفوظ",
    historySubtitle = "تتبع كل صلاة وركعة مكتملة",
    sujudSahwNoted = "⚠️ تنبيه: تحقق من الركوع",

    fajrName = "الفجر",
    fajrDetail = "ركعتان فرض (الفجر)",
    dhuhrName = "الظهر",
    dhuhrDetail = "4 ركعات فرض (الظهيرة)",
    asrName = "العصر",
    asrDetail = "4 ركعات فرض (العصر)",
    maghribName = "المغرب",
    maghribDetail = "3 ركعات فرض (الغروب)",
    ishaName = "العشاء",
    ishaDetail = "4 ركعات فرض (الليل)",
    jumuahName = "الجمعة",
    jumuahDetail = "ركعتان فرض (صلاة الجمعة)",
    tahajjudName = "التهجد",
    tahajjudDetail = "ركعتان نفل (قيام الليل)",
    duhaName = "الضحى",
    duhaDetail = "ركعتان نفل (صلاة الضحى)",
    witrName = "الوتر",
    witrDetail = "3 ركعات واجب (الوتر)",
    sunnah2Name = "سنة / نفل (2)",
    sunnah2Detail = "ركعتان سنة أو نفل",
    sunnah4Name = "سنة راتبة (4)",
    sunnah4Detail = "4 ركعات سنة مؤكدة",
    taraweehName = "التراويح",
    taraweehDetail = "ركعتان قيام رمضان",
    customPrayerName = "صلاة مخصصة",

    qiyam = "قيام",
    ruku = "ركوع",
    sajda = "سجود",
    sajda1 = "السجدة 1",
    jalsa = "جلسة",
    sajda2 = "السجدة 2",
    sujudSahw = "سجود السهو",

    slide1Title = "هل نسيت ركعتك؟",
    slide1Desc = "هل كانت تلك الركعة الثانية أم الثالثة؟ هل سجدت سجدة واحدة أم اثنتين؟ انظر إلى الشاشة في أي وقت أو راجع العدد في النهاية، وعدّله باستخدام +1 / −1 عند الحاجة.",
    slide1Tag1 = "يساعد في عدّ الركعات",
    slide1Tag2 = "راجع في النهاية",
    slide1RakatProgress = "الركعة 2 قيد الأداء",
    slide1RakatConfirmed = "تم احتساب الركعة 2 ✓",
    slide1Resolving = "جاري مراجعة العدد...",
    slide1VerifiedBadge = "✓ تم احتساب ركعتين • استخدم +1 / −1 عند الحاجة",
    slide1DoubtBadge = "🤔 شك في الصلاة: هل هي الركعة 2 أم 3؟ انظر للمراجعة",
    slide1TrackingBadge = "متابعة الركعة 2 • لم يفُت أي ركن",

    slide2Title = "هل نسيت شيئاً من الأركان؟",
    slide2Desc = "يتابع الكشف على الجهاز كل وضعية (قيام ➔ ركوع ➔ سجود). وإذا بدا أن الركوع قد فات، يعرض التطبيق تذكيراً للنظر في سجود السهو.",
    slide2Tag1 = "متابعة الركوع والسجود",
    slide2Tag2 = "تذكيرات السهو",
    slide2QiyamAlign = "القيام • تم رصد وضعية القيام ✓",
    slide2RukuDetected = "الركوع • تم رصد وضعية الركوع ✓",
    slide2SajdaDetected = "السجود • تم رصد وضعية السجود ✓",
    slide2AlertBadge = "⚠️ احتمال فوات ركوع ➔ تذكير: انظر في سجود السهو في نهاية الصلاة",

    slide3Title = "ضع الهاتف في الزاوية وابدأ الصلاة",
    slide3Desc = "ضع هاتفك في زاوية الغرفة، وشغّل التطبيق، ثم ارجع إلى سجادة الصلاة (المصلى). تركز الكاميرا على مساحة نحو 1.5 متر حولك لتقليل التشتيت في الخلفية.",
    slide3Tag1 = "وضع الهاتف في الزاوية",
    slide3Tag2 = "تركيز 1.5م على المصلى",
    slide3Distance = "◄---- مسافة 1.5 - 2 متر إلى المصلى ----►",
    slide3AutoZoomActive = "✓ التركيز على المصلى (نطاق نحو 1.5 متر • تشتيت أقل)",
    slide3TooClose = "ارجع إلى سجادة الصلاة للبدء",
    slide3Step1 = "1. ضع الهاتف في الزاوية وشغّل التطبيق",
    slide3Step2 = "2. ارجع واقفاً على سجادة الصلاة (المصلى)",
    slide3Step3 = "3. التركيز على نطاق 1.5م • جاهز للصلاة ✓",

    slide4Title = "إذن الكاميرا",
    slide4Desc = "إذن الكاميرا مطلوب فقط لاكتشاف وضعية الصلاة مباشرة. تتم معالجة جميع الإطارات في الذاكرة المؤقتة لهاتفك ويتم حذفها فوراً.",
    slide4Tag1 = "100% بدون إنترنت",
    slide4Tag2 = "لا يتم حفظ أي فيديو",
    slide4PrivacyBadge = "🔒 معالجة 100% داخل الجهاز • لا يتم حفظ أي إطار • لا حاجة للإنترنت",

    inFrame = "داخل الإطار",
    stepBack = "تراجع للخلف",
    rakatsCompleted = "الركعات المكتملة",
    rakatSequence = "ترتيب الركعة",
    completedOf = "%d / 5 مكتملة",
    standingStepBack = "تراجع 2-3 أمتار داخل الإطار",
    standingStandUpright = "قف معتدلاً للبدء (قيام)",
    standingStandingUpright = "القيام المعتدل (قيام)",
    standingBowingDetected = "تم اكتشاف الركوع",
    standingStraighten = "اعتدل قائماً، ثم اهبط للسجود",
    standingSajda1Detected = "تم اكتشاف السجدة الأولى",
    standingSitUpright = "اجلس معتدلاً (جلسة)",
    standingDropSajda2 = "اهبط للسجدة الثانية",
    standingSajda2Done = "اكتملت السجدة الثانية ✓",
    standingCompleted = "اكتملت الصلاة • الحمد لله!",
    scanningForWorshipper = "جاري البحث عن المصلي",
    resetButton = "إعادة ضبط",
    missedRukuWarning = "⚠️ لم يُرصد الركوع في %d ركعة — يُرجى التحقق واستشارة أهل العلم عند الشك",
    matchWaiting = "في انتظار بدء الصلاة",
    matchFewer = "تبقى %d ركعة",
    matchComplete = "مبارك — اكتملت %d ركعات! الحمد لله",
    matchExtra = "تم اكتشاف ركعة إضافية (%d زيادة)",
    cameraFlip = "تبديل ↺",
    cameraRear = "خلفية ↺",
    dateToday = "اليوم",
    dateYesterday = "أمس",
    dateJustNow = "الآن",
    sessionPaused = "متوقف مؤقتاً",
    sessionPausedHint = "متوقف مؤقتاً — استأنف عند الاستعداد",
    countingDisclaimer = "هذه أداة مساعدة للعدّ وقد تخطئ. يمكنك التصحيح باستخدام +1 / −1.",
    janazahUnsupportedNote = "صلاة الجنازة غير مدعومة لأنها تُؤدى قياماً بلا ركوع أو سجود.",
    masbuqOffsetLabel = "بداية المسبوق",
    masbuqStartFromFirst = "البدء من الركعة الأولى",
    masbuqJoinedLate = "التحاق متأخر • البدء من الركعة %d",
    reviewConfirmedBadge = "✓ مؤكد",
    reviewUncertainBadge = "⚠️ غير مؤكد — يُرجى التحقق من العدد",
    religiousAidTitle = "تنبيه حول المساعدة الدينية",
    religiousAidDisclaimer = "عداد الصلاة أداة شخصية مساعدة لدعم الخشوع والتركيز أثناء الصلاة. قد تتأثر قراءات الحساسات أو الكاميرا بالإضاءة أو الوضعية أو الحركة؛ اعتمد دائماً على يقينك واستشر أهل العلم الموثوقين في أحكام الشك وسجود السهو.",
    backButton = "رجوع",
    onboardingEyebrowTrack = "تتبع الركعات",
    onboardingEyebrowPosture = "محرك الوضعيات",
    onboardingEyebrowModes = "أوضاع مرنة",
    onboardingEyebrowPrivacy = "محلي بالكامل",
    onboardingModeCamera = "الكاميرا",
    onboardingModePocket = "الجيب",
    onboardingModeMat = "المصلى",
    onboardingPocketTitle = "وضع الجيب (الشاشة مغلقة)",
    onboardingPocketDesc = "أغلق الشاشة وضع الهاتف في جيبك. يتابع دمج الحساسات كل ركوع وسجود بهدوء دون الحاجة إلى الكاميرا.",
    onboardingMatTitle = "وضع المصلى",
    onboardingMatDesc = "ضع الهاتف مستوياً أعلى سجادة الصلاة. ترصد حساسات القرب والثبات السجدتين بدقة حتى في الإضاءة الخافتة.",

    settingsTitle = "الإعدادات والخصوصية",
    settingsAppearanceSection = "المظهر والتفضيلات",
    settingsAppearanceTitle = "المظهر",
    settingsThemeDark = "المظهر الداكن",
    settingsThemeLight = "المظهر الفاتح",
    settingsLanguageTitle = "اللغة",
    settingsSetupGuideTitle = "دليل الإعداد",
    settingsSetupGuideSubtitle = "مراجعة نصائح الوضع والتتبع",
    settingsOfflineGuarantee = "100% على الجهاز وبدون إنترنت — دون إذن للإنترنت أو رفع سحابي أو تحليلات.",
    settingsSyncedWatchCalibration = "معايرة الساعة المتزامنة: %1 • %2",
    settingsExportHistoryTitle = "تصدير ومشاركة السجل المحلي",
    settingsExportJson = "تصدير JSON",
    settingsExportCsv = "تصدير CSV",
    settingsExportReady = "تم حفظ %1 وجاهز للمشاركة (%2 بايت) ← %3",
    settingsExportGenerated = "تم إنشاء %1 (%2 بايت)",
    settingsOptInDiagnosticsTitle = "تشخيصات الساعة الاختيارية",
    settingsOptInDiagnosticsDesc = "مُعطّل افتراضياً. عند التفعيل، يستقبل سجلات CSV المحلية من الساعة عبر البلوتوث ويحذفها تلقائياً من الساعة بعد النقل.",
    settingsDeleteAllData = "حذف جميع البيانات المحلية",
    settingsDeleteAllConfirm = "انقر مجدداً لحذف جميع البيانات نهائياً",
    settingsDeleteAllDone = "تم حذف جميع سجلات الصلاة المحلية وبيانات المراجعة.",
    settingsDone = "تم",
    openSettings = "فتح الإعدادات",
    cameraDeniedHint = "إذن الكاميرا متوقف لعداد الصلاة. قم بتفعيله من الإعدادات لاستخدام وضع الكاميرا.",
    watchSyncIosPlanned = "مزامنة ساعة آبل مخططة في المرحلة 8. أوضاع الكاميرا والجيب والمصلى تعمل بالكامل دون إنترنت على iPhone.",
    settingsRateApp = "قيّم عداد الصلاة",
    settingsRateAppSubtitle = "شارك تقييمك لمساعدة المصلين الآخرين في العثور على التطبيق",
    settingsCheckAppStoreUpdates = "التحقق من التحديثات في App Store",
    settingsCheckAppStoreSubtitle = "يفتح App Store مباشرةً (دون أي اتصال شبكة في الخلفية)"
)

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

val LocalAppStrings = compositionLocalOf { EnglishStrings }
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
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(28.dp),
            backgroundColor = if (AppTheme.isDark) Color(0xFF131D2A).copy(alpha = 0.95f) else Color.White.copy(alpha = 0.95f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Select Language / زبان منتخب کریں / भाषा चुनें",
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
                                    if (isSelected) Color(0xFF0284C7) else Color.White.copy(alpha = 0.20f),
                                    RoundedCornerShape(16.dp)
                                )
                                .clickable {
                                    AppLocale.setLanguage(lang)
                                    onDismiss()
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp)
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
        lower.startsWith("taraweeh") -> taraweehName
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

