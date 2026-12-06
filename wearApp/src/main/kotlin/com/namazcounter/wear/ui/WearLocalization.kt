package com.namazcounter.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.namazcounter.domain.CrownOrientation
import com.namazcounter.domain.Posture
import com.namazcounter.domain.PostureLabel
import com.namazcounter.domain.PrayerHandStyle
import com.namazcounter.domain.WristSide
import com.namazcounter.wear.haptics.WearHapticMode
import com.namazcounter.wear.session.InterruptionReason
import com.namazcounter.wear.session.WearLanguage

/**
 * Full 4-language (EN, AR-RTL, HI, UR-RTL) string table for standalone offline Wear OS UI (W1–W8).
 */
data class WearStrings(
    val language: WearLanguage,
    val appTitle: String,
    val quickStart: String,
    val fajr: String,
    val dhuhr: String,
    val asr: String,
    val maghrib: String,
    val isha: String,
    val witr: String,
    val taraweeh: String,
    val custom: String,
    val rakatsShort: String,
    val setOf: String,
    val masbuqOffset: String,
    val calibrate: String,
    val calibratedBadge: String,
    val settings: String,
    val janazahNote: String,
    val preCheckTitle: String,
    val startPrayer: String,
    val wristLabel: String,
    val crownLabel: String,
    val left: String,
    val right: String,
    val handStyleLabel: String,
    val foldedChest: String,
    val foldedNavel: String,
    val handsAtSides: String,
    val touchLockedHint: String,
    val holdToUnlock: String,
    val lockScreen: String,
    val holdToStop: String,
    val nextSet: String,
    val sujoodDotLabel: String,
    val missedSujoodBadge: String,
    val reviewTitle: String,
    val confirmedBadge: String,
    val uncertainBadge: String,
    val accurateQuestion: String,
    val yesLabel: String,
    val adjustedLabel: String,
    val detectedRawPrefix: String,
    val saveLabel: String,
    val discardLabel: String,
    val savedTitle: String,
    val calibrationTitle: String,
    val stepSetup: String,
    val holdStillPrompt: String,
    val settlingEntryTrim: String,
    val capturingStill: String,
    val retryPosture: String,
    val changeFitHandStyle: String,
    val separationTooClose: String,
    val taraweehTotalPrefix: String,
    val guidedCheckTitle: String,
    val guidedCheckHint: String,
    val finishSaveCalibration: String,
    val nextLabel: String,
    val startHoldLabel: String,
    val skipCheckSave: String,
    val interruptionTitle: String,
    val reasonRecovered: String,
    val reasonGap: String,
    val reasonInterrupted: String,
    val resumeLabel: String,
    val reviewLabel: String,
    val settingsTitle: String,
    val hapticModeLabel: String,
    val hapticSilentAfter: String,
    val hapticSinglePulse: String,
    val hapticCountPulses: String,
    val hapticEndOnly: String,
    val quickStartSetting: String,
    val quickStartSub: String,
    val missedSujoodSetting: String,
    val languageLabel: String,
    val postureQiyam: String,
    val postureRuku: String,
    val postureItidal: String,
    val postureSajda: String,
    val postureJalsa: String,
    val postureTashahhud: String,
    val postureTransition: String,
    val postureReady: String,
    val religiousAidDisclaimer: String,
) {
    fun prayerName(prayerId: String, fallback: String): String = when (prayerId) {
        "fajr_fard" -> fajr
        "dhuhr_fard" -> dhuhr
        "asr_fard" -> asr
        "maghrib_fard" -> maghrib
        "isha_fard" -> isha
        "witr" -> witr
        "taraweeh" -> taraweeh
        else -> if (prayerId.startsWith("custom_")) custom else fallback
    }

    fun postureLabel(label: PostureLabel): String = when (label) {
        PostureLabel.QIYAM -> postureQiyam
        PostureLabel.RUKU -> postureRuku
        PostureLabel.ITIDAL -> postureItidal
        PostureLabel.SAJDA -> postureSajda
        PostureLabel.JALSA -> postureJalsa
        PostureLabel.TASHAHHUD -> postureTashahhud
        PostureLabel.TRANSITION -> postureTransition
        PostureLabel.UNKNOWN -> postureReady
    }

    fun postureName(posture: Posture): String = when (posture) {
        Posture.QIYAM -> postureQiyam
        Posture.RUKU -> postureRuku
        Posture.SAJDA -> postureSajda
        Posture.JALSA -> postureJalsa
        Posture.UNKNOWN -> postureReady
    }

    fun hapticModeName(mode: WearHapticMode): String = when (mode) {
        WearHapticMode.SILENT_AFTER_ONLY -> hapticSilentAfter
        WearHapticMode.SINGLE_PULSE -> hapticSinglePulse
        WearHapticMode.COUNT_PULSES -> hapticCountPulses
        WearHapticMode.END_ONLY -> hapticEndOnly
    }

    fun wristName(side: WristSide): String = if (side == WristSide.LEFT) left else right

    fun crownName(crown: CrownOrientation): String =
        if (crown == CrownOrientation.CROWN_LEFT) left else right

    fun handStyleName(style: PrayerHandStyle): String = when (style) {
        PrayerHandStyle.FOLDED_CHEST -> foldedChest
        PrayerHandStyle.FOLDED_NAVEL -> foldedNavel
        PrayerHandStyle.HANDS_AT_SIDES -> handsAtSides
    }

    fun interruptionReasonText(reason: InterruptionReason): String = when (reason) {
        InterruptionReason.RECOVERED_CHECKPOINT -> reasonRecovered
        InterruptionReason.SENSOR_GAP -> reasonGap
        InterruptionReason.INTERRUPTED -> reasonInterrupted
    }
}

object WearLocalization {
    fun forLanguage(language: WearLanguage): WearStrings = when (language) {
        WearLanguage.EN -> English
        WearLanguage.AR -> Arabic
        WearLanguage.HI -> Hindi
        WearLanguage.UR -> Urdu
    }

    private val English = WearStrings(
        language = WearLanguage.EN,
        appTitle = "Namaz Counter",
        quickStart = "Quick Start",
        fajr = "Fajr",
        dhuhr = "Dhuhr",
        asr = "Asr",
        maghrib = "Maghrib",
        isha = "Isha",
        witr = "Witr",
        taraweeh = "Taraweeh",
        custom = "Custom",
        rakatsShort = "Rakaat",
        setOf = "Set",
        masbuqOffset = "Masbuq",
        calibrate = "Calibrate",
        calibratedBadge = "Calibrated",
        settings = "Settings",
        janazahNote = "Janazah unsupported (no Ruku/Sajda)",
        preCheckTitle = "Pre-Check",
        startPrayer = "START",
        wristLabel = "Wrist",
        crownLabel = "Crown",
        left = "Left",
        right = "Right",
        handStyleLabel = "Hands",
        foldedChest = "Folded Chest",
        foldedNavel = "Folded Navel",
        handsAtSides = "Arms at Sides",
        touchLockedHint = "Touch locked",
        holdToUnlock = "Hold to unlock",
        lockScreen = "Lock",
        holdToStop = "Hold 1s Stop",
        nextSet = "Next Set",
        sujoodDotLabel = "Sujood",
        missedSujoodBadge = "Missed Sujood?",
        reviewTitle = "Review",
        confirmedBadge = "Confirmed",
        uncertainBadge = "Uncertain",
        accurateQuestion = "Accurate?",
        yesLabel = "Yes",
        adjustedLabel = "Adjusted",
        detectedRawPrefix = "Detected",
        saveLabel = "Save",
        discardLabel = "Discard",
        savedTitle = "Saved",
        calibrationTitle = "Calibration",
        stepSetup = "Watch Fit",
        holdStillPrompt = "Hold still 6-8s",
        settlingEntryTrim = "Settling (2s)...",
        capturingStill = "Hold steady...",
        retryPosture = "Retry Hold",
        changeFitHandStyle = "Change Fit / Hand Style",
        separationTooClose = "Postures too close (<20°)",
        taraweehTotalPrefix = "Total",
        guidedCheckTitle = "2-Rakaah Check",
        guidedCheckHint = "Perform 2 quick cycles to verify",
        finishSaveCalibration = "Save Calibration",
        nextLabel = "Next",
        startHoldLabel = "Hold Posture",
        skipCheckSave = "Save Now",
        interruptionTitle = "Resume Prayer?",
        reasonRecovered = "Saved session (<2h)",
        reasonGap = "Sensor gap >1s",
        reasonInterrupted = "Prayer interrupted",
        resumeLabel = "Resume",
        reviewLabel = "Review",
        settingsTitle = "Settings",
        hapticModeLabel = "Haptics",
        hapticSilentAfter = "Silent After-Only",
        hapticSinglePulse = "Single Pulse",
        hapticCountPulses = "Count Pulses",
        hapticEndOnly = "End-Only",
        quickStartSetting = "1-Tap Quick Start",
        quickStartSub = "Skip Pre-Check",
        missedSujoodSetting = "Missed Sujood Alert",
        languageLabel = "Language",
        postureQiyam = "Qiyam",
        postureRuku = "Ruku",
        postureItidal = "I'tidal",
        postureSajda = "Sajda",
        postureJalsa = "Jalsa",
        postureTashahhud = "Tashahhud",
        postureTransition = "Moving",
        postureReady = "Ready",
        religiousAidDisclaimer = "Assistive counter only. Verify your count & consult a scholar for Fiqh doubts.",
    )

    private val Arabic = WearStrings(
        language = WearLanguage.AR,
        appTitle = "عداد الصلاة",
        quickStart = "بدء سريع",
        fajr = "الفجر",
        dhuhr = "الظهر",
        asr = "العصر",
        maghrib = "المغرب",
        isha = "العشاء",
        witr = "الوتر",
        taraweeh = "التراويح",
        custom = "مخصص",
        rakatsShort = "ركعات",
        setOf = "مجموعة",
        masbuqOffset = "مسبوق",
        calibrate = "معايرة",
        calibratedBadge = "معاير",
        settings = "الإعدادات",
        janazahNote = "صلاة الجنازة غير مدعومة (بلا ركوع أو سجود)",
        preCheckTitle = "تحقق قبل البدء",
        startPrayer = "ابدأ",
        wristLabel = "المعصم",
        crownLabel = "التاج",
        left = "يسار",
        right = "يمين",
        handStyleLabel = "اليدان",
        foldedChest = "على الصدر",
        foldedNavel = "تحت السرة",
        handsAtSides = "إرسال اليدين",
        touchLockedHint = "اللمس مقفل",
        holdToUnlock = "اضغط مطولاً للفتح",
        lockScreen = "قفل",
        holdToStop = "اضغط 1ث للإيقاف",
        nextSet = "المجموعة التالية",
        sujoodDotLabel = "سجود",
        missedSujoodBadge = "سجدة ناقصة؟",
        reviewTitle = "مراجعة",
        confirmedBadge = "مؤكد",
        uncertainBadge = "غير مؤكد",
        accurateQuestion = "هل العدد دقيق؟",
        yesLabel = "نعم",
        adjustedLabel = "معدّل",
        detectedRawPrefix = "المسجّل",
        saveLabel = "حفظ",
        discardLabel = "تجاهل",
        savedTitle = "تم الحفظ",
        calibrationTitle = "المعايرة",
        stepSetup = "ضبط الساعة",
        holdStillPrompt = "اثبت 6-8 ثوانٍ",
        settlingEntryTrim = "تثبيت (2ث)...",
        capturingStill = "حافظ على الثبات...",
        retryPosture = "إعادة المحاولة",
        changeFitHandStyle = "تغيير الضبط / اليدين",
        separationTooClose = "الوضعيات متقاربة جداً (<20°)",
        taraweehTotalPrefix = "المجموع",
        guidedCheckTitle = "اختبار ركعتين",
        guidedCheckHint = "أدِّ دورتين للتحقق من الدقة",
        finishSaveCalibration = "حفظ المعايرة",
        nextLabel = "التالي",
        startHoldLabel = "ابدأ التثبيت",
        skipCheckSave = "حفظ الآن",
        interruptionTitle = "استئناف الصلاة؟",
        reasonRecovered = "جلسة محفوظة (<2س)",
        reasonGap = "انقطاع حساس >1ث",
        reasonInterrupted = "انقطعت الصلاة",
        resumeLabel = "استئناف",
        reviewLabel = "مراجعة",
        settingsTitle = "الإعدادات",
        hapticModeLabel = "الاهتزاز",
        hapticSilentAfter = "صامت (بعد الصلاة)",
        hapticSinglePulse = "نبضة واحدة",
        hapticCountPulses = "نبضات بعدد الركعات",
        hapticEndOnly = "عند النهاية فقط",
        quickStartSetting = "بدء بلمسة واحدة",
        quickStartSub = "تخطي شاشة التحقق",
        missedSujoodSetting = "تنبيه نقص السجود",
        languageLabel = "اللغة",
        postureQiyam = "قيام",
        postureRuku = "ركوع",
        postureItidal = "اعتدال",
        postureSajda = "سجود",
        postureJalsa = "جلسة",
        postureTashahhud = "تشهد",
        postureTransition = "انتقال",
        postureReady = "جاهز",
        religiousAidDisclaimer = "أداة مساعدة للعدّ فقط. تحقّق من عددك واستشر أهل العلم عند الشك.",
    )

    private val Hindi = WearStrings(
        language = WearLanguage.HI,
        appTitle = "नमाज़ काउंटर",
        quickStart = "त्वरित शुरू",
        fajr = "फ़ज्र",
        dhuhr = "ज़ुहर",
        asr = "अस्र",
        maghrib = "मग़रिब",
        isha = "इशा",
        witr = "वित्र",
        taraweeh = "तरावीह",
        custom = "कस्टम",
        rakatsShort = "रकअत",
        setOf = "सेट",
        masbuqOffset = "मसबूक़",
        calibrate = "कैलिब्रेट",
        calibratedBadge = "कैलिब्रेटेड",
        settings = "सेटिंग्स",
        janazahNote = "जनाज़ा समर्थित नहीं (रुकू/सजदा नहीं)",
        preCheckTitle = "पूर्व-जाँच",
        startPrayer = "शुरू करें",
        wristLabel = "कलाई",
        crownLabel = "क्राउन",
        left = "बायाँ",
        right = "दायाँ",
        handStyleLabel = "हाथ",
        foldedChest = "सीने पर",
        foldedNavel = "नाभि के पास",
        handsAtSides = "बगल में सीधे",
        touchLockedHint = "टच लॉक है",
        holdToUnlock = "अनलॉक हेतु दबाएँ",
        lockScreen = "लॉक",
        holdToStop = "रोकने हेतु 1s दबाएँ",
        nextSet = "अगला सेट",
        sujoodDotLabel = "सजदा",
        missedSujoodBadge = "सजदा छूटा?",
        reviewTitle = "समीक्षा",
        confirmedBadge = "पुष्ट",
        uncertainBadge = "अनिश्चित",
        accurateQuestion = "सही है?",
        yesLabel = "हाँ",
        adjustedLabel = "संशोधित",
        detectedRawPrefix = "पता चला",
        saveLabel = "सहेजें",
        discardLabel = "छोड़ें",
        savedTitle = "सहेजा गया",
        calibrationTitle = "कैलिब्रेशन",
        stepSetup = "घड़ी सेटअप",
        holdStillPrompt = "6-8s स्थिर रहें",
        settlingEntryTrim = "स्थिर हो रहा (2s)...",
        capturingStill = "स्थिर पकड़े रहें...",
        retryPosture = "पुनः प्रयास",
        changeFitHandStyle = "फिट / हाथ शैली बदलें",
        separationTooClose = "मुद्राएँ बहुत क़रीब (<20°)",
        taraweehTotalPrefix = "कुल",
        guidedCheckTitle = "2-रकअत जाँच",
        guidedCheckHint = "पुष्टि हेतु 2 चक्र करें",
        finishSaveCalibration = "कैलिब्रेशन सहेजें",
        nextLabel = "आगे",
        startHoldLabel = "मुद्रा शुरू करें",
        skipCheckSave = "अभी सहेजें",
        interruptionTitle = "नमाज़ जारी रखें?",
        reasonRecovered = "सहेजा सत्र (<2घं)",
        reasonGap = "सेंसर गैप >1s",
        reasonInterrupted = "नमाज़ बाधित हुई",
        resumeLabel = "जारी रखें",
        reviewLabel = "समीक्षा",
        settingsTitle = "सेटिंग्स",
        hapticModeLabel = "वाइब्रेशन",
        hapticSilentAfter = "मौन (केवल बाद में)",
        hapticSinglePulse = "एकल पल्स",
        hapticCountPulses = "रकअत गिनती पल्स",
        hapticEndOnly = "केवल अंत में",
        quickStartSetting = "1-टैप त्वरित शुरू",
        quickStartSub = "पूर्व-जाँच छोड़ें",
        missedSujoodSetting = "छूटा सजदा अलर्ट",
        languageLabel = "भाषा",
        postureQiyam = "क़ियाम",
        postureRuku = "रुकू",
        postureItidal = "एतिदाल",
        postureSajda = "सजदा",
        postureJalsa = "जलसा",
        postureTashahhud = "तशह्हुद",
        postureTransition = "बदल रहा",
        postureReady = "तैयार",
        religiousAidDisclaimer = "केवल सहायक काउंटर। स्वयं जाँचें व फ़िक़ही संशय हेतु आलिम से पूछें।",
    )

    private val Urdu = WearStrings(
        language = WearLanguage.UR,
        appTitle = "نماز کاؤنٹر",
        quickStart = "فوری آغاز",
        fajr = "فجر",
        dhuhr = "ظہر",
        asr = "عصر",
        maghrib = "مغرب",
        isha = "عشاء",
        witr = "وتر",
        taraweeh = "تراویح",
        custom = "حسبِ منشا",
        rakatsShort = "رکعات",
        setOf = "سیٹ",
        masbuqOffset = "مسبوق",
        calibrate = "کیلیبریٹ",
        calibratedBadge = "کیلیبریٹڈ",
        settings = "ترتیبات",
        janazahNote = "نمازِ جنازہ تعاون یافتہ نہیں (رکوع/سجدہ نہیں)",
        preCheckTitle = "آغاز سے پہلے",
        startPrayer = "شروع کریں",
        wristLabel = "کلائی",
        crownLabel = "کراؤن",
        left = "بایاں",
        right = "دایاں",
        handStyleLabel = "ہاتھ",
        foldedChest = "سینے پر",
        foldedNavel = "ناف کے نیچے",
        handsAtSides = "پہلو میں سیدھے",
        touchLockedHint = "ٹچ مقفل ہے",
        holdToUnlock = "کھولنے کیلئے دبا کر رکھیں",
        lockScreen = "لاک",
        holdToStop = "روکنے کیلئے 1s دبائیں",
        nextSet = "اگلا سیٹ",
        sujoodDotLabel = "سجدہ",
        missedSujoodBadge = "سجدہ رہ گیا؟",
        reviewTitle = "جائزہ",
        confirmedBadge = "تصدیق شدہ",
        uncertainBadge = "غیر یقینی",
        accurateQuestion = "کیا درست ہے؟",
        yesLabel = "ہاں",
        adjustedLabel = "ترمیم شدہ",
        detectedRawPrefix = "درج شدہ",
        saveLabel = "محفوظ کریں",
        discardLabel = "رد کریں",
        savedTitle = "محفوظ ہو گیا",
        calibrationTitle = "کیلیبریشن",
        stepSetup = "گھڑی کی ترتیب",
        holdStillPrompt = "6-8 سیکنڈ ساکن رہیں",
        settlingEntryTrim = "استحکام (2s)...",
        capturingStill = "ساکن رہیں...",
        retryPosture = "دوبارہ کوشش",
        changeFitHandStyle = "ترتیب / ہاتھ بدلیں",
        separationTooClose = "حالتیں بہت قریب ہیں (<20°)",
        taraweehTotalPrefix = "کل",
        guidedCheckTitle = "2 رکعت جانچ",
        guidedCheckHint = "تصدیق کیلئے 2 چکر مکمل کریں",
        finishSaveCalibration = "کیلیبریشن محفوظ کریں",
        nextLabel = "اگلا",
        startHoldLabel = "حالت شروع کریں",
        skipCheckSave = "ابھی محفوظ کریں",
        interruptionTitle = "نماز جاری رکھیں؟",
        reasonRecovered = "محفوظ سیشن (<2 گھنٹے)",
        reasonGap = "سینسر وقفہ >1s",
        reasonInterrupted = "نماز منقطع ہوئی",
        resumeLabel = "جاری رکھیں",
        reviewLabel = "جائزہ",
        settingsTitle = "ترتیبات",
        hapticModeLabel = "وائبریشن",
        hapticSilentAfter = "خاموش (صرف بعد میں)",
        hapticSinglePulse = "ایک دھڑکن",
        hapticCountPulses = "رکعات کے مطابق",
        hapticEndOnly = "صرف اختتام پر",
        quickStartSetting = "1-ٹیپ فوری آغاز",
        quickStartSub = "پہلی اسکرین چھوڑیں",
        missedSujoodSetting = "سجدہ تنبیہ",
        languageLabel = "زبان",
        postureQiyam = "قیام",
        postureRuku = "رکوع",
        postureItidal = "اعتدال",
        postureSajda = "سجدہ",
        postureJalsa = "جلسہ",
        postureTashahhud = "تشہد",
        postureTransition = "منتقلی",
        postureReady = "تیار",
        religiousAidDisclaimer = "صرف معاون آلہ ہے۔ خود تصدیق کریں اور شرعی شک میں عالمِ دین سے رجوع کریں۔",
    )
}

val LocalWearStrings = staticCompositionLocalOf { WearLocalization.forLanguage(WearLanguage.EN) }

@Composable
fun ProvideWearLocale(
    language: WearLanguage,
    content: @Composable () -> Unit,
) {
    val strings = WearLocalization.forLanguage(language)
    val layoutDirection = if (language.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(
        LocalWearStrings provides strings,
        LocalLayoutDirection provides layoutDirection,
        content = content,
    )
}
