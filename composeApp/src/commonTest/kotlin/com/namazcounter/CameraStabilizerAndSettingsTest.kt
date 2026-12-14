package com.namazcounter

import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.PoseIndex
import com.namazcounter.domain.Posture
import com.namazcounter.domain.PrayerSession
import com.namazcounter.domain.Prayers
import com.namazcounter.ui.AppLanguage
import com.namazcounter.ui.ArabicStrings
import com.namazcounter.ui.EnglishStrings
import com.namazcounter.ui.HindiStrings
import com.namazcounter.ui.UrduStrings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CameraStabilizerAndSettingsTest {

    private fun lm(x: Float, y: Float, z: Float = 0f) = Landmark(x, y, z, 0.92f)

    private fun buildFrame(
        leftShoulder: Landmark? = null,
        rightShoulder: Landmark? = null,
        leftHip: Landmark? = null,
        rightHip: Landmark? = null,
        leftKnee: Landmark? = null,
        rightKnee: Landmark? = null,
        leftAnkle: Landmark? = null,
        rightAnkle: Landmark? = null,
        leftElbow: Landmark? = null,
        rightElbow: Landmark? = null,
        leftWrist: Landmark? = null,
        rightWrist: Landmark? = null,
        timestampMs: Long = 0L,
    ): PoseFrame {
        val list = MutableList(PoseIndex.COUNT) { Landmark(0f, 0f, 0f, 0f) }
        leftShoulder?.let { list[PoseIndex.LEFT_SHOULDER] = it }
        rightShoulder?.let { list[PoseIndex.RIGHT_SHOULDER] = it }
        leftHip?.let { list[PoseIndex.LEFT_HIP] = it }
        rightHip?.let { list[PoseIndex.RIGHT_HIP] = it }
        leftKnee?.let { list[PoseIndex.LEFT_KNEE] = it }
        rightKnee?.let { list[PoseIndex.RIGHT_KNEE] = it }
        leftAnkle?.let { list[PoseIndex.LEFT_ANKLE] = it }
        rightAnkle?.let { list[PoseIndex.RIGHT_ANKLE] = it }
        leftElbow?.let { list[PoseIndex.LEFT_ELBOW] = it }
        rightElbow?.let { list[PoseIndex.RIGHT_ELBOW] = it }
        leftWrist?.let { list[PoseIndex.LEFT_WRIST] = it }
        rightWrist?.let { list[PoseIndex.RIGHT_WRIST] = it }
        return PoseFrame(list, timestampMs)
    }

    private fun qiyamFrame() = buildFrame(
        leftShoulder = lm(0.41f, 0.24f),
        rightShoulder = lm(0.59f, 0.24f),
        leftHip = lm(0.44f, 0.52f),
        rightHip = lm(0.56f, 0.52f),
        leftKnee = lm(0.44f, 0.74f),
        rightKnee = lm(0.56f, 0.74f),
        leftAnkle = lm(0.44f, 0.92f),
        rightAnkle = lm(0.56f, 0.92f),
        leftElbow = lm(0.38f, 0.39f, -0.05f),
        rightElbow = lm(0.62f, 0.39f, -0.05f),
        leftWrist = lm(0.46f, 0.42f, -0.08f),
        rightWrist = lm(0.54f, 0.42f, -0.08f),
    )

    private fun frontRukuFrame() = buildFrame(
        leftShoulder = lm(0.39f, 0.50f, -0.24f),
        rightShoulder = lm(0.61f, 0.50f, -0.24f),
        leftHip = lm(0.43f, 0.53f, 0.06f),
        rightHip = lm(0.57f, 0.53f, 0.06f),
        leftKnee = lm(0.44f, 0.72f, -0.02f),
        rightKnee = lm(0.56f, 0.72f, -0.02f),
        leftAnkle = lm(0.44f, 0.91f, 0.02f),
        rightAnkle = lm(0.56f, 0.91f, 0.02f),
        leftElbow = lm(0.38f, 0.62f, -0.14f),
        rightElbow = lm(0.62f, 0.62f, -0.14f),
        leftWrist = lm(0.44f, 0.71f, -0.08f),
        rightWrist = lm(0.56f, 0.71f, -0.08f),
    )

    private fun frontSajdaFrame() = buildFrame(
        leftShoulder = lm(0.40f, 0.80f, -0.26f),
        rightShoulder = lm(0.60f, 0.80f, -0.26f),
        leftHip = lm(0.43f, 0.76f, 0.08f),
        rightHip = lm(0.57f, 0.76f, 0.08f),
        leftKnee = lm(0.44f, 0.86f, -0.05f),
        rightKnee = lm(0.56f, 0.86f, -0.05f),
        leftElbow = lm(0.36f, 0.84f, -0.20f),
        rightElbow = lm(0.64f, 0.84f, -0.20f),
        leftWrist = lm(0.38f, 0.87f, -0.24f),
        rightWrist = lm(0.62f, 0.87f, -0.24f),
    )

    private fun jalsaFrame() = buildFrame(
        leftShoulder = lm(0.42f, 0.45f, -0.02f),
        rightShoulder = lm(0.58f, 0.45f, -0.02f),
        leftHip = lm(0.44f, 0.74f, 0.04f),
        rightHip = lm(0.56f, 0.74f, 0.04f),
        leftKnee = lm(0.44f, 0.86f, -0.12f),
        rightKnee = lm(0.56f, 0.86f, -0.12f),
        leftAnkle = lm(0.45f, 0.88f, 0.06f),
        rightAnkle = lm(0.55f, 0.88f, 0.06f),
        leftElbow = lm(0.40f, 0.62f, -0.04f),
        rightElbow = lm(0.60f, 0.62f, -0.04f),
        leftWrist = lm(0.44f, 0.78f, -0.08f),
        rightWrist = lm(0.56f, 0.78f, -0.08f),
    )

    @Test
    fun cameraSessionCountsFull4RakatsWithFrontFacingForeshorteningAndBriefFrameDrops() {
        val dhuhr = Prayers.all.first { it.id == "dhuhr_fard" }
        val session = PrayerSession(dhuhr)
        var t = 1_000L

        fun streamWithDrop(frame: PoseFrame, durationMs: Long = 1_400L) {
            val end = t + durationMs
            var frameIndex = 0
            while (t < end) {
                // Inject a brief 2-frame pose drop right in the middle of every posture hold
                val emitted = if (frameIndex == 4 || frameIndex == 5) null else frame
                session.onFrame(emitted, t)
                t += 80L
                frameIndex += 1
            }
        }

        repeat(4) { rakatIdx ->
            streamWithDrop(qiyamFrame(), 1_600L)
            streamWithDrop(frontRukuFrame(), 1_400L)
            streamWithDrop(qiyamFrame(), 1_200L)
            streamWithDrop(frontSajdaFrame(), 1_400L)
            streamWithDrop(jalsaFrame(), 1_400L)
            streamWithDrop(frontSajdaFrame(), 1_400L)
            // Rise out of Sajda 2: Tashahhud after rakats 2 & 4, stand up to Qiyam after rakats 1 & 3
            if (rakatIdx == 1 || rakatIdx == 3) {
                streamWithDrop(jalsaFrame(), 2_000L)
            } else {
                streamWithDrop(qiyamFrame(), 1_200L)
            }
            assertEquals(rakatIdx + 1, session.state.value.counter.completed, "Rakat ${rakatIdx + 1} must count cleanly")
        }
        assertEquals(4, session.state.value.counter.completed)
        assertEquals(0, session.state.value.counter.rakatsWithoutRuku)
        assertTrue(session.state.value.posture != Posture.UNKNOWN)
    }

    @Test
    fun settingsLocalizationParityAcrossAllFourLanguagesAndRtlFlags() {
        val locales = listOf(
            AppLanguage.ENGLISH to EnglishStrings,
            AppLanguage.ARABIC to ArabicStrings,
            AppLanguage.HINDI to HindiStrings,
            AppLanguage.URDU to UrduStrings,
        )
        locales.forEach { (lang, s) ->
            assertTrue(s.settingsTitle.isNotBlank(), "${lang.code}: settingsTitle blank")
            assertTrue(s.settingsAppearanceSection.isNotBlank(), "${lang.code}: settingsAppearanceSection blank")
            assertTrue(s.settingsTrackingSection.isNotBlank(), "${lang.code}: settingsTrackingSection blank")
            assertTrue(s.settingsDataPrivacySection.isNotBlank(), "${lang.code}: settingsDataPrivacySection blank")
            assertTrue(s.settingsSensorReadinessTitle.isNotBlank(), "${lang.code}: settingsSensorReadinessTitle blank")
            assertTrue(s.settingsSensorReadinessSummary.contains("%1"), "${lang.code}: readiness placeholder missing")
            assertTrue(s.settingsOfflineBadge.isNotBlank(), "${lang.code}: settingsOfflineBadge blank")
            assertTrue(s.settingsCalibrationCoachSubtitle.isNotBlank(), "${lang.code}: settingsCalibrationCoachSubtitle blank")
            assertTrue(s.customGoalQuickSelectLabel.isNotBlank(), "${lang.code}: customGoalQuickSelectLabel blank")
            assertTrue(s.sensorNotifChannelName.isNotBlank(), "${lang.code}: sensorNotifChannelName blank")
            assertTrue(s.sensorNotifChannelDesc.isNotBlank(), "${lang.code}: sensorNotifChannelDesc blank")
            assertTrue(s.sensorNotifDefaultTitle.isNotBlank(), "${lang.code}: sensorNotifDefaultTitle blank")
            assertTrue(s.sensorNotifDefaultDetail.isNotBlank(), "${lang.code}: sensorNotifDefaultDetail blank")
            assertTrue(s.settingsNotificationsTitle.isNotBlank(), "${lang.code}: settingsNotificationsTitle blank")
            assertTrue(s.sessionNotificationDeclinedHint.isNotBlank(), "${lang.code}: sessionNotificationDeclinedHint blank")
            assertTrue(s.sensorSignalStrength.contains("%d"), "${lang.code}: sensorSignalStrength placeholder missing")
            assertTrue(s.sensorReadinessCalibratingPocket.contains("%d"), "${lang.code}: sensorReadinessCalibratingPocket placeholder missing")
            assertTrue(s.sensorReadinessCalibratingMat.isNotBlank(), "${lang.code}: sensorReadinessCalibratingMat blank")
            assertTrue(s.sensorReadinessSlipIntoPocket.isNotBlank(), "${lang.code}: sensorReadinessSlipIntoPocket blank")
            assertTrue(s.sensorReadinessInPocketArmed.isNotBlank(), "${lang.code}: sensorReadinessInPocketArmed blank")
            assertTrue(s.sensorReadinessMatArmed.isNotBlank(), "${lang.code}: sensorReadinessMatArmed blank")
            assertTrue(s.sensorReadinessWalkingPaused.isNotBlank(), "${lang.code}: sensorReadinessWalkingPaused blank")
            assertTrue(s.notifPostureDetected.contains("%1") && s.notifPostureDetected.contains("%2"), "${lang.code}: notifPostureDetected placeholders missing")
            assertTrue(s.notifTargetCompleted.isNotBlank(), "${lang.code}: notifTargetCompleted blank")
            assertTrue(s.notifTrackingActive.contains("%1"), "${lang.code}: notifTrackingActive placeholder missing")
            assertTrue(s.notifCalibratedListening.contains("%1"), "${lang.code}: notifCalibratedListening placeholder missing")
            assertTrue(s.notifReanchoredListening.contains("%1"), "${lang.code}: notifReanchoredListening placeholder missing")
            assertTrue(s.calibrationWristLeft.isNotBlank(), "${lang.code}: calibrationWristLeft blank")
            assertTrue(s.calibrationWristRight.isNotBlank(), "${lang.code}: calibrationWristRight blank")
            assertTrue(s.calibrationHandFolded.isNotBlank(), "${lang.code}: calibrationHandFolded blank")
            assertTrue(s.calibrationHandSides.isNotBlank(), "${lang.code}: calibrationHandSides blank")
            if (lang != AppLanguage.ENGLISH) {
                assertTrue(s.settingsNotificationsTitle != EnglishStrings.settingsNotificationsTitle, "${lang.code}: settingsNotificationsTitle not translated")
                assertTrue(s.sessionNotificationDeclinedHint != EnglishStrings.sessionNotificationDeclinedHint, "${lang.code}: sessionNotificationDeclinedHint not translated")
                assertTrue(s.sensorReadinessSlipIntoPocket != EnglishStrings.sensorReadinessSlipIntoPocket, "${lang.code}: sensorReadinessSlipIntoPocket not translated")
                assertTrue(s.sensorReadinessInPocketArmed != EnglishStrings.sensorReadinessInPocketArmed, "${lang.code}: sensorReadinessInPocketArmed not translated")
                assertTrue(s.sensorReadinessMatArmed != EnglishStrings.sensorReadinessMatArmed, "${lang.code}: sensorReadinessMatArmed not translated")
                assertTrue(s.notifPostureDetected != EnglishStrings.notifPostureDetected, "${lang.code}: notifPostureDetected not translated")
                assertTrue(s.notifTargetCompleted != EnglishStrings.notifTargetCompleted, "${lang.code}: notifTargetCompleted not translated")
                assertTrue(s.notifTrackingActive != EnglishStrings.notifTrackingActive, "${lang.code}: notifTrackingActive not translated")
                assertTrue(s.notifCalibratedListening != EnglishStrings.notifCalibratedListening, "${lang.code}: notifCalibratedListening not translated")
                assertTrue(s.notifReanchoredListening != EnglishStrings.notifReanchoredListening, "${lang.code}: notifReanchoredListening not translated")
                assertTrue(s.calibrationWristLeft != EnglishStrings.calibrationWristLeft, "${lang.code}: calibrationWristLeft not translated")
                assertTrue(s.calibrationWristRight != EnglishStrings.calibrationWristRight, "${lang.code}: calibrationWristRight not translated")
                assertTrue(s.calibrationHandFolded != EnglishStrings.calibrationHandFolded, "${lang.code}: calibrationHandFolded not translated")
                assertTrue(s.calibrationHandSides != EnglishStrings.calibrationHandSides, "${lang.code}: calibrationHandSides not translated")
            }
        }
        assertTrue(AppLanguage.ARABIC.isRtl)
        assertTrue(AppLanguage.URDU.isRtl)
        assertFalse(AppLanguage.ENGLISH.isRtl)
        assertFalse(AppLanguage.HINDI.isRtl)
    }

    @Test
    fun quickRakatTargetPresetsAndClampingCoverValidPrayerGoals() {
        val presets = com.namazcounter.ui.QUICK_RAKAT_TARGET_PRESETS
        assertTrue(presets.containsAll(listOf(2, 3, 4, 6, 8, 12)))
        assertEquals(presets.distinct(), presets, "Presets must be unique")
        assertEquals(presets.sorted(), presets, "Presets must be ascending")
        presets.forEach { preset ->
            assertEquals(preset, com.namazcounter.ui.clampCustomRakatTarget(preset))
            assertEquals(preset, Prayers.custom(preset).rakats)
        }
        assertEquals(1, com.namazcounter.ui.clampCustomRakatTarget(-5))
        assertEquals(1, com.namazcounter.ui.clampCustomRakatTarget(0))
        assertEquals(12, com.namazcounter.ui.clampCustomRakatTarget(25))
    }

    @Test
    fun posturePulseTriggersOnQiyamRukuSajdaTransitionsWithDistinctAccents() {
        assertTrue(com.namazcounter.ui.shouldTriggerPosturePulse(Posture.UNKNOWN, Posture.QIYAM))
        assertTrue(com.namazcounter.ui.shouldTriggerPosturePulse(Posture.QIYAM, Posture.RUKU))
        assertTrue(com.namazcounter.ui.shouldTriggerPosturePulse(Posture.RUKU, Posture.QIYAM))
        assertTrue(com.namazcounter.ui.shouldTriggerPosturePulse(Posture.QIYAM, Posture.SAJDA))
        assertTrue(com.namazcounter.ui.shouldTriggerPosturePulse(Posture.SAJDA, Posture.JALSA))
        assertTrue(com.namazcounter.ui.shouldTriggerPosturePulse(Posture.JALSA, Posture.SAJDA))

        // Same posture hold or loss to UNKNOWN must not fire spurious pulses
        assertFalse(com.namazcounter.ui.shouldTriggerPosturePulse(Posture.QIYAM, Posture.QIYAM))
        assertFalse(com.namazcounter.ui.shouldTriggerPosturePulse(Posture.RUKU, Posture.RUKU))
        assertFalse(com.namazcounter.ui.shouldTriggerPosturePulse(Posture.SAJDA, Posture.SAJDA))
        assertFalse(com.namazcounter.ui.shouldTriggerPosturePulse(Posture.QIYAM, Posture.UNKNOWN))

        // Core posture emphasis strictly covers Qiyam, Ruku, and Sajda
        assertTrue(com.namazcounter.ui.isCorePosturePulse(Posture.QIYAM))
        assertTrue(com.namazcounter.ui.isCorePosturePulse(Posture.RUKU))
        assertTrue(com.namazcounter.ui.isCorePosturePulse(Posture.SAJDA))
        assertFalse(com.namazcounter.ui.isCorePosturePulse(Posture.JALSA))
        assertFalse(com.namazcounter.ui.isCorePosturePulse(Posture.UNKNOWN))

        // Semantic posture accents are distinct across Qiyam, Ruku, and Sajda, and fall back to Amber when person is out of frame
        val qiyamAccent = com.namazcounter.ui.postureSemanticAccent(Posture.QIYAM, personVisible = true)
        val rukuAccent = com.namazcounter.ui.postureSemanticAccent(Posture.RUKU, personVisible = true)
        val sajdaAccent = com.namazcounter.ui.postureSemanticAccent(Posture.SAJDA, personVisible = true)
        val outOfFrameAccent = com.namazcounter.ui.postureSemanticAccent(Posture.QIYAM, personVisible = false)
        assertTrue(qiyamAccent != rukuAccent, "Qiyam and Ruku must have distinct accents")
        assertTrue(rukuAccent != sajdaAccent, "Ruku and Sajda must have distinct accents")
        assertTrue(qiyamAccent != sajdaAccent, "Qiyam and Sajda must have distinct accents")
        assertEquals(com.namazcounter.ui.AppTheme.AccentAmber, outOfFrameAccent)
    }

    @Test
    fun prayerSessionRecoversFromJalsaToRukuAndSajdaToRukuWithoutDeadlock() {
        val dhuhr = Prayers.all.first { it.id == "dhuhr_fard" }
        val session = PrayerSession(dhuhr)
        var t = 1_000L

        fun feedSensor(posture: Posture, durationMs: Long = 1_000L) {
            val end = t + durationMs
            while (t <= end) {
                session.onSensorPosture(posture, t, isSensorReady = true)
                t += 100L
            }
        }

        // Complete Rakat 1 -> sit in Jalsa / Tashahhud
        feedSensor(Posture.QIYAM, 1_000L)
        feedSensor(Posture.RUKU, 1_000L)
        feedSensor(Posture.QIYAM, 1_000L)
        feedSensor(Posture.SAJDA, 1_200L)
        feedSensor(Posture.JALSA, 1_000L)
        feedSensor(Posture.SAJDA, 1_200L)
        feedSensor(Posture.JALSA, 1_500L)
        assertEquals(1, session.state.value.counter.completed)
        assertEquals(Posture.JALSA, session.state.value.posture)

        // Stand from Jalsa straight into Ruku (bypassing 600ms upright Qiyam hold)
        feedSensor(Posture.RUKU, 1_200L)
        assertEquals(Posture.RUKU, session.state.value.posture, "PrayerSession must recover from JALSA -> RUKU")
        assertTrue(session.state.value.counter.rukuSeenInCurrent)
        feedSensor(Posture.SAJDA, 1_200L)
        feedSensor(Posture.JALSA, 1_000L)
        feedSensor(Posture.SAJDA, 1_200L)
        assertEquals(2, session.state.value.counter.sajdasInCurrent)

        // Go from Sajda 2 straight into Ruku without 600ms upright Qiyam hold -> ends Sajda 2 & enters Ruku
        feedSensor(Posture.RUKU, 1_500L)
        assertEquals(2, session.state.value.counter.completed)
        assertEquals(Posture.RUKU, session.state.value.posture, "PrayerSession must recover from SAJDA -> RUKU")
        feedSensor(Posture.SAJDA, 1_200L)
        feedSensor(Posture.JALSA, 1_000L)
        feedSensor(Posture.SAJDA, 1_200L)
        feedSensor(Posture.QIYAM, 1_000L)
        assertEquals(3, session.state.value.counter.completed)
        assertEquals(0, session.state.value.counter.rakatsWithoutRuku)
    }

    @Test
    fun prayerSessionSimulatePostureHonorsExplicitTimestampsAndZeroDefault() {
        val fajr = Prayers.all.first { it.id == "fajr_fard" }

        // 1. Default nowMs = 0L uses timeless RakatCounter.onPosture(p) overload cleanly
        val timeless = PrayerSession(fajr)
        timeless.simulatePosture(Posture.QIYAM)
        timeless.simulatePosture(Posture.RUKU)
        timeless.simulatePosture(Posture.QIYAM)
        timeless.simulatePosture(Posture.SAJDA)
        timeless.simulatePosture(Posture.JALSA)
        timeless.simulatePosture(Posture.SAJDA)
        timeless.simulatePosture(Posture.JALSA)
        assertEquals(1, timeless.state.value.counter.completed)
        assertFalse(timeless.state.value.counter.inTashahhudLock)

        // 2. Explicit positive nowMs uses timed RakatCounter.onPosture(p, nowMs) overload (triggers Tashahhud lock)
        val timed = PrayerSession(fajr)
        timed.simulatePosture(Posture.QIYAM, 1_000L)
        timed.simulatePosture(Posture.RUKU, 2_000L)
        timed.simulatePosture(Posture.QIYAM, 3_000L)
        timed.simulatePosture(Posture.SAJDA, 4_000L)
        timed.simulatePosture(Posture.JALSA, 5_000L)
        timed.simulatePosture(Posture.SAJDA, 6_000L)
        timed.simulatePosture(Posture.JALSA, 7_000L)
        timed.simulatePosture(Posture.JALSA, 11_500L) // > 3500ms post-Sajda 2 Jalsa hold -> Tashahhud lock
        assertEquals(1, timed.state.value.counter.completed)
        assertTrue(timed.state.value.counter.inTashahhudLock, "Explicit nowMs in simulatePosture must advance timed Tashahhud lock")
    }

    @Test
    fun deleteAllLocalDataRequiresTwoStepConfirmationAndResetsRecordsAndSessionPrefs() {
        val prefs = com.namazcounter.platform.AppPreferences
        val origOnboardingV2 = prefs.getBoolean(com.namazcounter.ui.PREF_ONBOARDING_V2_DONE, false)
        val origOnboardingLegacy = prefs.getBoolean("has_completed_onboarding", false)
        val origThemeDark = prefs.getBoolean("app_theme_is_dark", true)
        val origLanguage = prefs.getString("app_selected_language", "en")
        val origTrackingMode = prefs.getString(com.namazcounter.ui.PREF_TRACKING_MODE, com.namazcounter.domain.TrackingMode.CAMERA.storageKey)
        val origWatchSelected = prefs.getBoolean(com.namazcounter.ui.PREF_PRIMARY_WATCH_SELECTED, false)
        val origCustomRakats = prefs.getString(com.namazcounter.ui.PREF_PICKER_CUSTOM_RAKATS, "2")
        val origWitrRakats = prefs.getString(com.namazcounter.ui.PREF_PICKER_WITR_RAKATS, "3")
        val origTaraweehSetSize = prefs.getString(com.namazcounter.ui.PREF_PICKER_TARAWEEH_SET_SIZE, "2")
        val origCameraLensMode = prefs.getString(com.namazcounter.ui.PREF_CAMERA_LENS_MODE, com.namazcounter.domain.CameraLensMode.AUTO.name)

        try {
            // Seed history, audit metadata, synced calibration, diagnostics, review counters, and non-default session prefs
            com.namazcounter.domain.PrayerHistoryRepository.recordSession(
                prayerName = "Fajr",
                completedRakats = 2,
                targetRakats = 2,
                missedRukuCount = 0,
                timestampMillis = 1_700_000_000_000L,
            )
            com.namazcounter.domain.SessionAuditRepository.upsertAudit(
                com.namazcounter.domain.SessionAuditMetadata(
                    sessionId = "test_delete_audit_1",
                    rawCompletedRakats = 2,
                ),
            )
            com.namazcounter.domain.SessionAuditRepository.saveSyncedCalibrationProfile(
                com.namazcounter.domain.CalibrationProfile(
                    profileId = "watch_cal_test",
                    captureSourceKey = "watch_wrist",
                    wristSideKey = "left",
                    handStyleKey = "folded",
                ),
            )
            com.namazcounter.domain.SessionAuditRepository.setOptInDiagnosticsEnabled(true)
            com.namazcounter.domain.InAppReviewTracker.recordCompletedSession(reachedTarget = true, nowMs = 1_700_000_000_000L)

            prefs.setString(com.namazcounter.ui.PREF_TRACKING_MODE, com.namazcounter.domain.TrackingMode.POCKET_CHEST.storageKey)
            prefs.setBoolean(com.namazcounter.ui.PREF_PRIMARY_WATCH_SELECTED, true)
            prefs.setString(com.namazcounter.ui.PREF_PICKER_CUSTOM_RAKATS, "8")
            prefs.setString(com.namazcounter.ui.PREF_PICKER_WITR_RAKATS, "1")
            prefs.setString(com.namazcounter.ui.PREF_PICKER_TARAWEEH_SET_SIZE, "4")
            com.namazcounter.ui.persistCameraLensMode(com.namazcounter.domain.CameraLensMode.ULTRA_WIDE)
            assertEquals(com.namazcounter.domain.CameraLensMode.ULTRA_WIDE, com.namazcounter.ui.loadPersistedCameraLensMode())
            prefs.setString("watch_last_sync_ms", "1700000000000")

            // User-level onboarding, theme, and language must survive local data deletion
            prefs.setBoolean(com.namazcounter.ui.PREF_ONBOARDING_V2_DONE, true)
            prefs.setBoolean("has_completed_onboarding", true)
            prefs.setBoolean("app_theme_is_dark", false)
            prefs.setString("app_selected_language", "ar")

            // Step 1 (first tap): arms confirmation ONLY — must NOT delete anything yet
            var deleteExecutedCount = 0
            val armedAfterTap1 = com.namazcounter.ui.stepDeleteAllLocalDataConfirmation(
                currentlyArmed = false,
                onExecuteDelete = {
                    deleteExecutedCount++
                    com.namazcounter.ui.performDeleteAllLocalData()
                },
            )
            assertTrue(armedAfterTap1, "First tap must arm confirmation")
            assertEquals(0, deleteExecutedCount, "First tap must not execute deletion")
            assertTrue(com.namazcounter.domain.PrayerHistoryRepository.history.value.isNotEmpty())
            assertTrue(com.namazcounter.domain.SessionAuditRepository.metadata.value.isNotEmpty())
            assertTrue(com.namazcounter.domain.SessionAuditRepository.isOptInDiagnosticsEnabled())
            assertTrue(com.namazcounter.domain.InAppReviewTracker.completedSessionCount() > 0)
            assertEquals(
                com.namazcounter.domain.TrackingMode.POCKET_CHEST.storageKey,
                prefs.getString(com.namazcounter.ui.PREF_TRACKING_MODE, ""),
            )

            // Step 2 (confirm tap): executes full local data & session preference wipe and disarms
            val armedAfterTap2 = com.namazcounter.ui.stepDeleteAllLocalDataConfirmation(
                currentlyArmed = armedAfterTap1,
                onExecuteDelete = {
                    deleteExecutedCount++
                    com.namazcounter.ui.performDeleteAllLocalData()
                },
            )
            assertFalse(armedAfterTap2, "Second tap must disarm confirmation")
            assertEquals(1, deleteExecutedCount, "Second tap must execute deletion exactly once")

            assertTrue(com.namazcounter.domain.PrayerHistoryRepository.history.value.isEmpty(), "History records must be cleared")
            assertEquals(0, com.namazcounter.domain.PrayerHistoryRepository.totalRakatsPrayed(), "Total rakats must reset to 0")
            assertTrue(com.namazcounter.domain.SessionAuditRepository.metadata.value.isEmpty(), "Audit metadata must be cleared")
            assertEquals(null, com.namazcounter.domain.SessionAuditRepository.syncedCalibrationProfile.value, "Synced calibration must be cleared")
            assertFalse(com.namazcounter.domain.SessionAuditRepository.isOptInDiagnosticsEnabled(), "Diagnostics must reset to OFF")
            assertEquals(0, com.namazcounter.domain.InAppReviewTracker.completedSessionCount(), "Review completed session count must reset to 0")
            assertEquals(0L, com.namazcounter.domain.InAppReviewTracker.lastPromptTimestampMs(), "Review last prompt timestamp must reset to 0")
            assertEquals("", prefs.getString("watch_last_sync_ms", "stale"), "Watch last sync timestamp must be cleared")

            assertEquals(
                com.namazcounter.domain.TrackingMode.CAMERA.storageKey,
                prefs.getString(com.namazcounter.ui.PREF_TRACKING_MODE, ""),
                "Tracking mode must reset to CAMERA",
            )
            assertFalse(prefs.getBoolean(com.namazcounter.ui.PREF_PRIMARY_WATCH_SELECTED, true), "Watch picker selection must reset to false")
            assertEquals("2", prefs.getString(com.namazcounter.ui.PREF_PICKER_CUSTOM_RAKATS, ""), "Custom rakats must reset to 2")
            assertEquals("3", prefs.getString(com.namazcounter.ui.PREF_PICKER_WITR_RAKATS, ""), "Witr rakats must reset to 3")
            assertEquals("2", prefs.getString(com.namazcounter.ui.PREF_PICKER_TARAWEEH_SET_SIZE, ""), "Taraweeh set size must reset to 2")
            assertEquals(
                com.namazcounter.domain.CameraLensMode.AUTO,
                com.namazcounter.ui.loadPersistedCameraLensMode(),
                "Camera lens mode preference must reset to AUTO on local data wipe",
            )

            // Onboarding, theme, and language must remain intact
            assertTrue(prefs.getBoolean(com.namazcounter.ui.PREF_ONBOARDING_V2_DONE, false))
            assertTrue(prefs.getBoolean("has_completed_onboarding", false))
            assertFalse(prefs.getBoolean("app_theme_is_dark", true))
            assertEquals("ar", prefs.getString("app_selected_language", "en"))
        } finally {
            com.namazcounter.domain.SessionAuditRepository.clearAllLocalData()
            com.namazcounter.domain.InAppReviewTracker.reset()
            prefs.setBoolean(com.namazcounter.ui.PREF_ONBOARDING_V2_DONE, origOnboardingV2)
            prefs.setBoolean("has_completed_onboarding", origOnboardingLegacy)
            prefs.setBoolean("app_theme_is_dark", origThemeDark)
            prefs.setString("app_selected_language", origLanguage)
            prefs.setString(com.namazcounter.ui.PREF_TRACKING_MODE, origTrackingMode)
            prefs.setBoolean(com.namazcounter.ui.PREF_PRIMARY_WATCH_SELECTED, origWatchSelected)
            prefs.setString(com.namazcounter.ui.PREF_PICKER_CUSTOM_RAKATS, origCustomRakats)
            prefs.setString(com.namazcounter.ui.PREF_PICKER_WITR_RAKATS, origWitrRakats)
            prefs.setString(com.namazcounter.ui.PREF_PICKER_TARAWEEH_SET_SIZE, origTaraweehSetSize)
            prefs.setString(com.namazcounter.ui.PREF_CAMERA_LENS_MODE, origCameraLensMode)
        }
    }

    @Test
    fun keepScreenAwakePolicyProtectsIosPocketAndReleasesAndroidPocket() {
        // On Android JVM host tests, Android returns false because FGS + PARTIAL_WAKE_LOCK keeps sensors alive.
        assertFalse(
            com.namazcounter.ui.shouldKeepScreenAwakeInPocket(),
            "Android should not hold keepScreenOn in Pocket mode because FGS + PARTIAL_WAKE_LOCK handles it"
        )

        // iOS Pocket Mode (keepAwakeInPocket = true): MUST stay awake even while pocket shield is active
        assertTrue(
            com.namazcounter.ui.shouldKeepScreenAwakeForSession(
                isPaused = false,
                isPocketMode = true,
                isCameraOrMatMode = false,
                pocketShieldActive = false,
                keepAwakeInPocket = true,
            )
        )
        assertTrue(
            com.namazcounter.ui.shouldKeepScreenAwakeForSession(
                isPaused = false,
                isPocketMode = true,
                isCameraOrMatMode = false,
                pocketShieldActive = true,
                keepAwakeInPocket = true,
            )
        )
        // Paused iOS Pocket session releases awake lock
        assertFalse(
            com.namazcounter.ui.shouldKeepScreenAwakeForSession(
                isPaused = true,
                isPocketMode = true,
                isCameraOrMatMode = false,
                pocketShieldActive = true,
                keepAwakeInPocket = true,
            )
        )

        // Android Pocket Mode (keepAwakeInPocket = false): releases screen-on regardless of shield state
        assertFalse(
            com.namazcounter.ui.shouldKeepScreenAwakeForSession(
                isPaused = false,
                isPocketMode = true,
                isCameraOrMatMode = false,
                pocketShieldActive = false,
                keepAwakeInPocket = false,
            )
        )
        assertFalse(
            com.namazcounter.ui.shouldKeepScreenAwakeForSession(
                isPaused = false,
                isPocketMode = true,
                isCameraOrMatMode = false,
                pocketShieldActive = true,
                keepAwakeInPocket = false,
            )
        )

        // Camera & Prayer Mat stay awake when active & unshielded, release when paused or shielded
        assertTrue(
            com.namazcounter.ui.shouldKeepScreenAwakeForSession(
                isPaused = false,
                isPocketMode = false,
                isCameraOrMatMode = true,
                pocketShieldActive = false,
                keepAwakeInPocket = false,
            )
        )
        assertFalse(
            com.namazcounter.ui.shouldKeepScreenAwakeForSession(
                isPaused = true,
                isPocketMode = false,
                isCameraOrMatMode = true,
                pocketShieldActive = false,
                keepAwakeInPocket = true,
            )
        )

        // Active debug CSV recording keeps screen awake in Android Pocket mode unless paused
        assertTrue(
            com.namazcounter.ui.shouldKeepScreenAwakeForSession(
                isPaused = false,
                isPocketMode = true,
                isCameraOrMatMode = false,
                pocketShieldActive = false,
                keepAwakeInPocket = false,
                isDebugRecording = true,
            )
        )
        assertFalse(
            com.namazcounter.ui.shouldKeepScreenAwakeForSession(
                isPaused = true,
                isPocketMode = true,
                isCameraOrMatMode = false,
                pocketShieldActive = false,
                keepAwakeInPocket = false,
                isDebugRecording = true,
            )
        )
    }

    @Test
    fun sensorStatusEmissionGateSuppressesIdleTicksAndPassesDiscreteUpdates() {
        val base = com.namazcounter.domain.SensorEngineStatus(
            mode = com.namazcounter.domain.TrackingMode.POCKET_CHEST,
            isCalibrated = true,
            calibrationEpoch = 1,
            calibrationProgress = 1f,
            tiltFromBaselineDeg = 4.2f,
            isPhoneEnclosed = true,
            statusHint = "In Pocket • Tracking active",
        )
        // Sub-degree tilt jitter while unshielded -> suppressed
        assertFalse(
            com.namazcounter.ui.shouldEmitSensorStatus(
                current = base,
                updated = base.copy(tiltFromBaselineDeg = 4.9f, motionEnergy = 0.08f),
                showDebug = false,
                isShielded = false,
            )
        )
        // Tilt change behind pure-black pocket shield -> suppressed
        assertFalse(
            com.namazcounter.ui.shouldEmitSensorStatus(
                current = base,
                updated = base.copy(tiltFromBaselineDeg = 85f),
                showDebug = false,
                isShielded = true,
            )
        )
        // Calibration epoch bump behind shield -> emitted immediately
        assertTrue(
            com.namazcounter.ui.shouldEmitSensorStatus(
                current = base,
                updated = base.copy(calibrationEpoch = 2),
                showDebug = false,
                isShielded = true,
            )
        )
        // Significant unshielded tilt change (>= 2 deg) -> emitted
        assertTrue(
            com.namazcounter.ui.shouldEmitSensorStatus(
                current = base,
                updated = base.copy(tiltFromBaselineDeg = 7.1f),
                showDebug = false,
                isShielded = false,
            )
        )
        // Signal quality shift >= 5% while unshielded -> emitted
        assertTrue(
            com.namazcounter.ui.shouldEmitSensorStatus(
                current = base.copy(signalQuality = 0.80f),
                updated = base.copy(signalQuality = 0.90f),
                showDebug = false,
                isShielded = false,
            )
        )
        // Debug overlay open -> always emitted
        assertTrue(
            com.namazcounter.ui.shouldEmitSensorStatus(
                current = base,
                updated = base.copy(tiltFromBaselineDeg = 4.3f),
                showDebug = true,
                isShielded = true,
            )
        )
    }

    @Test
    fun preLockReadinessSummaryReflectsCalibrationEnclosureSignalAndNonBlockingNotificationHint() {
        // Session start must never interrupt prayer with a system notification popup
        assertFalse(com.namazcounter.ui.SESSION_START_AUTO_PROMPTS_NOTIFICATIONS)
        assertTrue(
            com.namazcounter.ui.shouldShowSessionNotificationHint(
                usesCamera = false,
                isRequiredOnPlatform = true,
                isGranted = false,
            )
        )
        assertFalse(
            com.namazcounter.ui.shouldShowSessionNotificationHint(
                usesCamera = true,
                isRequiredOnPlatform = true,
                isGranted = false,
            )
        )
        assertFalse(
            com.namazcounter.ui.shouldShowSessionNotificationHint(
                usesCamera = false,
                isRequiredOnPlatform = true,
                isGranted = true,
            )
        )
        assertFalse(
            com.namazcounter.ui.shouldShowSessionNotificationHint(
                usesCamera = false,
                isRequiredOnPlatform = false,
                isGranted = false,
            )
        )

        // 1. Pocket calibrating at 50%
        val calib = com.namazcounter.ui.computeSensorReadinessSummary(
            mode = com.namazcounter.domain.TrackingMode.POCKET_CHEST,
            status = com.namazcounter.domain.SensorEngineStatus(
                mode = com.namazcounter.domain.TrackingMode.POCKET_CHEST,
                isCalibrated = false,
                calibrationProgress = 0.5f,
                activeSensorCount = 5,
            ),
            strings = EnglishStrings,
        )
        assertEquals(com.namazcounter.ui.SensorReadinessStage.CALIBRATING, calib.stage)
        assertEquals(50, calib.signalStrengthPercent)
        assertEquals(5, calib.activeSensorCount)
        assertTrue(calib.cueText.contains("50%"))

        // 2. Pocket calibrated outside pocket -> clear pre-lock slip-into-pocket cue + live signal strength
        val preLock = com.namazcounter.ui.computeSensorReadinessSummary(
            mode = com.namazcounter.domain.TrackingMode.POCKET_TROUSER,
            status = com.namazcounter.domain.SensorEngineStatus(
                mode = com.namazcounter.domain.TrackingMode.POCKET_TROUSER,
                isCalibrated = true,
                calibrationProgress = 1f,
                isPhoneEnclosed = false,
                activeSensorCount = 6,
                signalQuality = 0.88f,
            ),
            strings = EnglishStrings,
        )
        assertEquals(com.namazcounter.ui.SensorReadinessStage.READY_PRE_LOCK, preLock.stage)
        assertEquals(88, preLock.signalStrengthPercent)
        assertEquals(EnglishStrings.sensorReadinessSlipIntoPocket, preLock.cueText)

        // 3. Pocket enclosed -> armed cue
        val enclosed = com.namazcounter.ui.computeSensorReadinessSummary(
            mode = com.namazcounter.domain.TrackingMode.POCKET_CHEST,
            status = com.namazcounter.domain.SensorEngineStatus(
                mode = com.namazcounter.domain.TrackingMode.POCKET_CHEST,
                isCalibrated = true,
                calibrationProgress = 1f,
                isPhoneEnclosed = true,
                activeSensorCount = 7,
                signalQuality = 0.96f,
            ),
            strings = EnglishStrings,
        )
        assertEquals(com.namazcounter.ui.SensorReadinessStage.ENCLOSED_READY, enclosed.stage)
        assertEquals(96, enclosed.signalStrengthPercent)
        assertEquals(EnglishStrings.sensorReadinessInPocketArmed, enclosed.cueText)

        // 4. Prayer Mat calibrated -> mat ready cue
        val matReady = com.namazcounter.ui.computeSensorReadinessSummary(
            mode = com.namazcounter.domain.TrackingMode.PRAYER_MAT,
            status = com.namazcounter.domain.SensorEngineStatus(
                mode = com.namazcounter.domain.TrackingMode.PRAYER_MAT,
                isCalibrated = true,
                calibrationProgress = 1f,
                isMatFlatAndStill = true,
                activeSensorCount = 6,
                signalQuality = 0.92f,
            ),
            strings = EnglishStrings,
        )
        assertEquals(com.namazcounter.ui.SensorReadinessStage.MAT_READY, matReady.stage)
        assertEquals(92, matReady.signalStrengthPercent)
        assertEquals(EnglishStrings.sensorReadinessMatArmed, matReady.cueText)

        // 5. Blocked sensor mode -> 0% signal
        val blocked = com.namazcounter.ui.computeSensorReadinessSummary(
            mode = com.namazcounter.domain.TrackingMode.POCKET_CHEST,
            status = com.namazcounter.domain.SensorEngineStatus(
                mode = com.namazcounter.domain.TrackingMode.POCKET_CHEST,
                isModeBlocked = true,
                healthWarning = "Accelerometer missing",
                signalQuality = 0.5f,
            ),
            strings = EnglishStrings,
        )
        assertEquals(com.namazcounter.ui.SensorReadinessStage.BLOCKED, blocked.stage)
        assertEquals(0, blocked.signalStrengthPercent)
        assertEquals("Accelerometer missing", blocked.cueText)
    }

    @Test
    fun noisyDepthZDuringUprightJalsaAndDimLooseClothingQiyamCountsFullMultiRakatSession() {
        fun dimLm(x: Float, y: Float, z: Float = 0f, vis: Float = 0.40f) = Landmark(x, y, z, vis)

        // Dim-light (vis = 0.40f) loose-clothing standing Qiyam:
        // dy = 0.52 - 0.24 = 0.28, ankleY - hipY = 0.82 - 0.52 = 0.30 -> ankleRatio = 1.071 (~1.07)
        val dimLooseQiyam = buildFrame(
            leftShoulder = dimLm(0.42f, 0.24f),
            rightShoulder = dimLm(0.58f, 0.24f),
            leftHip = dimLm(0.44f, 0.52f),
            rightHip = dimLm(0.56f, 0.52f),
            leftKnee = dimLm(0.44f, 0.68f),
            rightKnee = dimLm(0.56f, 0.68f),
            leftAnkle = dimLm(0.44f, 0.82f),
            rightAnkle = dimLm(0.56f, 0.82f),
            leftElbow = dimLm(0.39f, 0.39f),
            rightElbow = dimLm(0.61f, 0.39f),
            leftWrist = dimLm(0.46f, 0.42f),
            rightWrist = dimLm(0.54f, 0.42f),
        )

        // Upright seated Jalsa with noisy MediaPipe negative shoulder z = -0.22f (hip z = +0.04f -> dz = 0.26f)
        // which yields torsoAngle3d > 42 deg even though the chest remains clearly elevated in 2D.
        val noisyDepthJalsa = buildFrame(
            leftShoulder = dimLm(0.42f, 0.46f, z = -0.22f, vis = 0.85f),
            rightShoulder = dimLm(0.58f, 0.46f, z = -0.22f, vis = 0.85f),
            leftHip = dimLm(0.44f, 0.74f, z = 0.04f, vis = 0.85f),
            rightHip = dimLm(0.56f, 0.74f, z = 0.04f, vis = 0.85f),
            leftKnee = dimLm(0.44f, 0.85f, z = -0.10f, vis = 0.40f),
            rightKnee = dimLm(0.56f, 0.85f, z = -0.10f, vis = 0.40f),
            leftAnkle = dimLm(0.45f, 0.87f, z = 0.06f, vis = 0.40f),
            rightAnkle = dimLm(0.55f, 0.87f, z = 0.06f, vis = 0.40f),
            leftElbow = dimLm(0.40f, 0.61f, z = -0.12f, vis = 0.75f),
            rightElbow = dimLm(0.60f, 0.61f, z = -0.12f, vis = 0.75f),
            leftWrist = dimLm(0.44f, 0.76f, z = -0.14f, vis = 0.75f),
            rightWrist = dimLm(0.56f, 0.76f, z = -0.14f, vis = 0.75f),
        )

        // Direct PostureClassifier + WorshipperTracker checks
        val classifier = com.namazcounter.domain.PostureClassifier()
        assertEquals(
            Posture.QIYAM,
            classifier.classify(dimLooseQiyam),
            "Dim-light (vis=0.40) loose-clothing Qiyam (ankleRatio ~ 1.07) must classify as QIYAM",
        )
        assertEquals(
            Posture.JALSA,
            classifier.classify(noisyDepthJalsa),
            "Upright Jalsa with noisy MediaPipe z=-0.22 must classify as JALSA, not SAJDA",
        )

        val tracker = com.namazcounter.domain.WorshipperTracker()
        val tracked = tracker.update(listOf(dimLooseQiyam), 1_000L)
        assertEquals(1, tracked.people.size, "WorshipperTracker must retain dim-light (vis=0.40) worshipper")
        assertEquals(Posture.QIYAM, tracked.people.first().posture)

        // End-to-end 2-rakat Fajr session using dim loose Qiyam + noisy-Z Jalsa
        val fajr = Prayers.all.first { it.id == "fajr_fard" }
        val session = PrayerSession(fajr)
        var t = 1_000L

        fun feed(frame: PoseFrame, durationMs: Long = 1_400L) {
            val end = t + durationMs
            while (t < end) {
                session.onFrame(frame, t)
                t += 80L
            }
        }

        repeat(2) { rakatIdx ->
            feed(dimLooseQiyam, 1_500L)
            assertEquals(Posture.QIYAM, session.state.value.posture)
            feed(frontRukuFrame(), 1_400L)
            assertEquals(Posture.RUKU, session.state.value.posture)
            feed(dimLooseQiyam, 1_100L)
            feed(frontSajdaFrame(), 1_400L)
            assertEquals(Posture.SAJDA, session.state.value.posture)
            feed(noisyDepthJalsa, 1_400L)
            assertEquals(
                Posture.JALSA,
                session.state.value.posture,
                "Noisy-Z Jalsa between Sajda 1 and Sajda 2 must commit JALSA to unlock Sajda 2",
            )
            feed(frontSajdaFrame(), 1_400L)
            assertEquals(Posture.SAJDA, session.state.value.posture)
            if (rakatIdx == 0) {
                feed(dimLooseQiyam, 1_200L)
            } else {
                feed(noisyDepthJalsa, 1_600L)
            }
            assertEquals(rakatIdx + 1, session.state.value.counter.completed)
        }
        assertEquals(2, session.state.value.counter.completed)
        assertEquals(0, session.state.value.counter.rakatsWithoutRuku)
    }

    @Test
    fun compressedFloorSajdaToRapidQiyamStandUpNeverTriggersCheckingScreenWhileCloseUpDoes() {
        val guard = com.namazcounter.domain.CameraContextGuard()
        val steadyUprightSensor = com.namazcounter.domain.SensorSnapshot(
            gravity = com.namazcounter.domain.Vec3(0f, 9.6f, 1.9f),
            proximityNear = false,
            lightLux = 140f,
            timestampMs = 1_000L,
        )
        assertEquals(
            com.namazcounter.domain.CameraGuardReason.CLEAR,
            guard.onSensorSample(steadyUprightSensor).reason,
        )

        // 0. Seed a normal upright standing baseline (ankles visible, torso = 0.30) BEFORE floor Sajda
        //    so this test genuinely proves compressed floor Sajda does not drag lastBaselineTorso down.
        val standingBaseline30 = buildFrame(
            leftShoulder = lm(0.42f, 0.22f),
            rightShoulder = lm(0.58f, 0.22f),
            leftHip = lm(0.44f, 0.52f),
            rightHip = lm(0.56f, 0.52f),
            leftKnee = lm(0.44f, 0.72f),
            rightKnee = lm(0.56f, 0.72f),
            leftAnkle = lm(0.44f, 0.90f),
            rightAnkle = lm(0.56f, 0.90f),
        )
        var t = 1_000L
        repeat(8) {
            val st = guard.onPoseFrame(standingBaseline30, t)
            assertEquals(com.namazcounter.domain.CameraGuardReason.CLEAR, st.reason)
            t += 120L
        }

        // 1. Compressed floor Sajda without visible ankles (torso = 0.16):
        //    must NEVER drag lastBaselineTorso down toward 0.16.
        val compressedSajda = buildFrame(
            leftShoulder = lm(0.41f, 0.64f),
            rightShoulder = lm(0.59f, 0.64f),
            leftHip = lm(0.43f, 0.80f),
            rightHip = lm(0.57f, 0.80f),
            leftKnee = lm(0.44f, 0.86f),
            rightKnee = lm(0.56f, 0.86f),
        )
        repeat(10) {
            val st = guard.onPoseFrame(compressedSajda, t)
            assertEquals(com.namazcounter.domain.CameraGuardReason.CLEAR, st.reason)
            assertFalse(st.isBlockingCounting)
            t += 120L
        }

        // 2. Rapid stand-up straight into upright Qiyam (torso = 0.49, ankles visible, then briefly occluded):
        //    if lastBaselineTorso had been dragged down to ~0.16, 0.49 > 0.16 * 1.95 would falsely fire CHECKING_SCREEN!
        val standingQiyamTorso49 = buildFrame(
            leftShoulder = lm(0.41f, 0.10f),
            rightShoulder = lm(0.59f, 0.10f),
            leftHip = lm(0.44f, 0.59f),
            rightHip = lm(0.56f, 0.59f),
            leftKnee = lm(0.44f, 0.76f),
            rightKnee = lm(0.56f, 0.76f),
            leftAnkle = lm(0.44f, 0.90f),
            rightAnkle = lm(0.56f, 0.90f),
        )
        val afterStandWithAnkles = guard.onPoseFrame(standingQiyamTorso49, t)
        assertEquals(com.namazcounter.domain.CameraGuardReason.CLEAR, afterStandWithAnkles.reason)
        assertFalse(afterStandWithAnkles.isBlockingCounting)

        val standingQiyamTorso49NoAnkles = buildFrame(
            leftShoulder = lm(0.41f, 0.10f),
            rightShoulder = lm(0.59f, 0.10f),
            leftHip = lm(0.44f, 0.59f),
            rightHip = lm(0.56f, 0.59f),
            leftKnee = lm(0.44f, 0.76f),
            rightKnee = lm(0.56f, 0.76f),
        )
        val afterStandNoAnkles = guard.onPoseFrame(standingQiyamTorso49NoAnkles, t + 160L)
        assertEquals(com.namazcounter.domain.CameraGuardReason.CLEAR, afterStandNoAnkles.reason)
        assertFalse(afterStandNoAnkles.isBlockingCounting)

        // 3. Genuine close-up torso crowding (torso = 0.56 without ankles) MUST still trigger CHECKING_SCREEN.
        val closeUpCheckingScreen = buildFrame(
            leftShoulder = lm(0.36f, 0.12f),
            rightShoulder = lm(0.64f, 0.12f),
            leftHip = lm(0.40f, 0.68f),
            rightHip = lm(0.60f, 0.68f),
        )
        val blocked = guard.onPoseFrame(closeUpCheckingScreen, t + 320L)
        assertEquals(com.namazcounter.domain.CameraGuardReason.CHECKING_SCREEN, blocked.reason)
        assertTrue(blocked.isBlockingCounting)

        // 4. Real target-lost grace behavior (< CAMERA_TARGET_LOST_GRACE_MS preserves posture hold; >= holds for guard)
        val fajr = Prayers.all.first { it.id == "fajr_fard" }
        val session = PrayerSession(fajr)
        val tracker = com.namazcounter.domain.WorshipperTracker()
        var sessionMs = 1_000L
        var lostSinceMs = -1L

        fun pumpCamera(poses: List<PoseFrame>, nowMs: Long) {
            val updatedTrack = tracker.update(poses, nowMs)
            if (updatedTrack.isTargetTemporarilyLost) {
                if (lostSinceMs < 0L) lostSinceMs = nowMs
                if ((nowMs - lostSinceMs) < com.namazcounter.ui.CAMERA_TARGET_LOST_GRACE_MS) {
                    session.onFrame(null, nowMs)
                } else {
                    session.holdForContextGuard()
                }
            } else {
                lostSinceMs = -1L
                session.onFrame(updatedTrack.lockedFrame, nowMs)
            }
        }

        // Lock worshipper in Qiyam -> Ruku -> Qiyam -> Sajda
        listOf(qiyamFrame(), frontRukuFrame(), qiyamFrame(), frontSajdaFrame()).forEach { pose ->
            repeat(15) {
                pumpCamera(listOf(pose), sessionMs)
                sessionMs += 100L
            }
        }
        assertEquals(Posture.SAJDA, session.state.value.posture)
        assertEquals(1, session.state.value.counter.sajdasInCurrent)

        // Target disappears briefly (800ms < 2_500ms grace): posture hold stays alive (does not drop to UNKNOWN)
        val dropStartMs = sessionMs
        while (sessionMs < dropStartMs + 800L) {
            pumpCamera(emptyList(), sessionMs)
            sessionMs += 100L
        }
        assertEquals(Posture.SAJDA, session.state.value.posture, "Brief occlusion inside grace window must preserve SAJDA hold")

        // Target remains missing beyond CAMERA_TARGET_LOST_GRACE_MS (2_500ms): triggers holdForContextGuard()
        while (sessionMs <= dropStartMs + com.namazcounter.ui.CAMERA_TARGET_LOST_GRACE_MS + 200L) {
            pumpCamera(emptyList(), sessionMs)
            sessionMs += 100L
        }
        assertEquals(Posture.UNKNOWN, session.state.value.posture, "Sustained occlusion past grace window must pause via context guard")
        assertFalse(session.state.value.personVisible)

        // 5. HUD context-guard hold pill positive & negative checks (including PHONE_FLAT & SENSOR_COVERED)
        assertTrue(
            com.namazcounter.ui.shouldShowCameraGuardHoldPill(
                usesCamera = true,
                reason = com.namazcounter.domain.CameraGuardReason.CHECKING_SCREEN,
            )
        )
        assertTrue(
            com.namazcounter.ui.shouldShowCameraGuardHoldPill(
                usesCamera = true,
                reason = com.namazcounter.domain.CameraGuardReason.PHONE_MOVING,
            )
        )
        assertFalse(
            com.namazcounter.ui.shouldShowCameraGuardHoldPill(
                usesCamera = true,
                reason = com.namazcounter.domain.CameraGuardReason.PHONE_FLAT,
            )
        )
        assertFalse(
            com.namazcounter.ui.shouldShowCameraGuardHoldPill(
                usesCamera = true,
                reason = com.namazcounter.domain.CameraGuardReason.SENSOR_COVERED,
            )
        )
        assertFalse(
            com.namazcounter.ui.shouldShowCameraGuardHoldPill(
                usesCamera = true,
                reason = com.namazcounter.domain.CameraGuardReason.CLEAR,
            )
        )
        assertFalse(
            com.namazcounter.ui.shouldShowCameraGuardHoldPill(
                usesCamera = false,
                reason = com.namazcounter.domain.CameraGuardReason.CHECKING_SCREEN,
            )
        )
    }

    @Test
    fun postureClassifierBoundariesCroppedAnklesVisibilityElevatedJalsaAndUnknownFallback() {
        val classifier = com.namazcounter.domain.PostureClassifier()

        // 1. Cropped-ankle kneeRatio boundaries (no ankles visible; dy = 0.28 = normScale):
        //    kneeRatio <= 0.45 -> isLow (JALSA when upright)
        //    kneeRatio >= 0.54 -> isStanding (QIYAM when upright)
        //    0.45 < kneeRatio < 0.54 -> neither standing nor low -> UNKNOWN
        fun croppedAnkleFrame(kneeY: Float) = buildFrame(
            leftShoulder = lm(0.42f, 0.24f),
            rightShoulder = lm(0.58f, 0.24f),
            leftHip = lm(0.44f, 0.52f),
            rightHip = lm(0.56f, 0.52f),
            leftKnee = lm(0.44f, kneeY),
            rightKnee = lm(0.56f, kneeY),
        )
        // kneeRatio = (0.640 - 0.52) / 0.28 = 0.428 <= 0.45 -> JALSA
        assertEquals(Posture.JALSA, classifier.classify(croppedAnkleFrame(0.640f)))
        // kneeRatio = (0.660 - 0.52) / 0.28 = 0.500 in (0.45, 0.54) -> UNKNOWN
        assertEquals(Posture.UNKNOWN, classifier.classify(croppedAnkleFrame(0.660f)))
        // kneeRatio = (0.680 - 0.52) / 0.28 = 0.571 >= 0.54 -> QIYAM
        assertEquals(Posture.QIYAM, classifier.classify(croppedAnkleFrame(0.680f)))

        // 2. Unified 0.36f visibility boundary across PostureClassifier and PersonFittingDetector:
        //    0.35f landmarks are ignored; 0.36f landmarks are accepted.
        fun uniformVisQiyam(vis: Float): PoseFrame {
            fun vlm(x: Float, y: Float) = Landmark(x, y, 0f, vis)
            return buildFrame(
                leftShoulder = vlm(0.41f, 0.02f),
                rightShoulder = vlm(0.59f, 0.02f),
                leftHip = vlm(0.44f, 0.34f),
                rightHip = vlm(0.56f, 0.34f),
                leftKnee = vlm(0.44f, 0.62f),
                rightKnee = vlm(0.56f, 0.62f),
                leftAnkle = vlm(0.44f, 0.90f),
                rightAnkle = vlm(0.56f, 0.90f),
            )
        }
        val freshClassifier = com.namazcounter.domain.PostureClassifier()
        assertEquals(Posture.UNKNOWN, freshClassifier.classify(uniformVisQiyam(0.35f)))
        assertFalse(com.namazcounter.domain.PersonFittingDetector.shouldZoomOut(uniformVisQiyam(0.35f)))
        assertEquals(Posture.QIYAM, freshClassifier.classify(uniformVisQiyam(0.36f)))
        assertTrue(com.namazcounter.domain.PersonFittingDetector.shouldZoomOut(uniformVisQiyam(0.36f)))

        // 3. Elevated seated chest angle boundary (36.5 deg -> JALSA vs 40 deg -> SAJDA):
        //    In isLow without depth Z, torsoAngle2d = 36.5 deg (between uprightMaxDeg 35 and 38)
        //    with chestRemainsElevated = true MUST classify as JALSA, whereas 40 deg -> SAJDA.
        val lowClassifier = com.namazcounter.domain.PostureClassifier()
        // dy = 0.26, dx = 0.26 * tan(36.5°) ≈ 0.1924 -> torsoAngle2d ≈ 36.5 deg
        val elevatedJalsa36_5 = buildFrame(
            leftShoulder = lm(0.2476f, 0.48f),
            rightShoulder = lm(0.3676f, 0.48f),
            leftHip = lm(0.44f, 0.74f),
            rightHip = lm(0.56f, 0.74f),
            leftKnee = lm(0.44f, 0.85f),
            rightKnee = lm(0.56f, 0.85f),
            leftAnkle = lm(0.45f, 0.87f),
            rightAnkle = lm(0.55f, 0.87f),
        )
        assertEquals(
            Posture.JALSA,
            lowClassifier.classify(elevatedJalsa36_5),
            "Upright seated Jalsa at 36.5 deg with elevated chest must not fall into SAJDA",
        )
        // dy = 0.26, dx = 0.26 * tan(40°) ≈ 0.2182 -> torsoAngle2d ≈ 40.0 deg (> 38 deg -> SAJDA)
        val tiltedSajda40 = buildFrame(
            leftShoulder = lm(0.2218f, 0.48f),
            rightShoulder = lm(0.3418f, 0.48f),
            leftHip = lm(0.44f, 0.74f),
            rightHip = lm(0.56f, 0.74f),
            leftKnee = lm(0.44f, 0.85f),
            rightKnee = lm(0.56f, 0.85f),
            leftAnkle = lm(0.45f, 0.87f),
            rightAnkle = lm(0.55f, 0.87f),
        )
        assertEquals(
            Posture.SAJDA,
            lowClassifier.classify(tiltedSajda40),
            "Seated lean past 38 deg (40 deg) must classify as SAJDA",
        )

        // 4. Standing ambiguous bow (torsoAngle2d ≈ 39 deg: > uprightMaxDeg 35, < bentMinDeg 55, no extra Ruku cues) -> UNKNOWN
        val ambiguousStandingLean = buildFrame(
            leftShoulder = lm(0.21f, 0.24f),
            rightShoulder = lm(0.35f, 0.24f),
            leftHip = lm(0.44f, 0.52f),
            rightHip = lm(0.56f, 0.52f),
            leftKnee = lm(0.44f, 0.74f),
            rightKnee = lm(0.56f, 0.74f),
            leftAnkle = lm(0.44f, 0.92f),
            rightAnkle = lm(0.56f, 0.92f),
        )
        assertEquals(
            Posture.UNKNOWN,
            com.namazcounter.domain.PostureClassifier().classify(ambiguousStandingLean),
            "Ambiguous standing lean between uprightMaxDeg and bentMinDeg must return UNKNOWN",
        )
    }

    @Test
    fun fusionPreferencesPerModeTempoIsolationAndStandUpReasonLocalization() {
        val chestModel = com.namazcounter.domain.fusion.TempoModel().apply {
            repeat(4) { recordHighConfidenceRakat(rakatMs = 18_000L, sajda1Ms = 1_800L, sajda2Ms = 1_800L) }
        }
        val trouserModel = com.namazcounter.domain.fusion.TempoModel().apply {
            repeat(4) { recordHighConfidenceRakat(rakatMs = 46_000L, sajda1Ms = 3_900L, sajda2Ms = 3_900L) }
        }
        val prevChest = com.namazcounter.ui.FusionPreferences.loadTempoModelEncoded(com.namazcounter.domain.TrackingMode.POCKET_CHEST)
        val prevTrouser = com.namazcounter.ui.FusionPreferences.loadTempoModelEncoded(com.namazcounter.domain.TrackingMode.POCKET_TROUSER)
        try {
            com.namazcounter.ui.FusionPreferences.saveTempoModelEncoded(
                com.namazcounter.domain.TrackingMode.POCKET_CHEST,
                chestModel.encodeToString(),
            )
            com.namazcounter.ui.FusionPreferences.saveTempoModelEncoded(
                com.namazcounter.domain.TrackingMode.POCKET_TROUSER,
                trouserModel.encodeToString(),
            )

            val reloadedChest = com.namazcounter.domain.fusion.TempoModel().apply {
                loadFromString(com.namazcounter.ui.FusionPreferences.loadTempoModelEncoded(com.namazcounter.domain.TrackingMode.POCKET_CHEST))
            }
            val reloadedTrouser = com.namazcounter.domain.fusion.TempoModel().apply {
                loadFromString(com.namazcounter.ui.FusionPreferences.loadTempoModelEncoded(com.namazcounter.domain.TrackingMode.POCKET_TROUSER))
            }
            assertEquals(18_000L, reloadedChest.expected(com.namazcounter.domain.fusion.TempoSlot.RAKAT))
            assertEquals(46_000L, reloadedTrouser.expected(com.namazcounter.domain.fusion.TempoSlot.RAKAT))
            assertEquals(1_800L, reloadedChest.expected(com.namazcounter.domain.fusion.TempoSlot.SAJDA))
            assertEquals(3_900L, reloadedTrouser.expected(com.namazcounter.domain.fusion.TempoSlot.SAJDA))
        } finally {
            com.namazcounter.ui.FusionPreferences.saveTempoModelEncoded(com.namazcounter.domain.TrackingMode.POCKET_CHEST, prevChest)
            com.namazcounter.ui.FusionPreferences.saveTempoModelEncoded(com.namazcounter.domain.TrackingMode.POCKET_TROUSER, prevTrouser)
        }

        val locales = listOf(
            AppLanguage.ENGLISH to EnglishStrings,
            AppLanguage.ARABIC to ArabicStrings,
            AppLanguage.HINDI to HindiStrings,
            AppLanguage.URDU to UrduStrings,
        )
        locales.forEach { (lang, s) ->
            val reason = com.namazcounter.ui.localizedUncertainReason(
                com.namazcounter.domain.fusion.UncertainRakatReason.STAND_UP_NOT_OBSERVED,
                s,
            )
            assertEquals(s.fusionUncertainStandUpNotObserved, reason, "${lang.code}: STAND_UP_NOT_OBSERVED reason mismatch")
            assertTrue(s.fusionUncertainStandUpNotObserved.isNotBlank(), "${lang.code}: fusionUncertainStandUpNotObserved blank")
            assertTrue(s.reviewSahwAddAsRakat.isNotBlank(), "${lang.code}: reviewSahwAddAsRakat blank")
            if (lang != AppLanguage.ENGLISH) {
                assertTrue(
                    s.fusionUncertainStandUpNotObserved != EnglishStrings.fusionUncertainStandUpNotObserved,
                    "${lang.code}: fusionUncertainStandUpNotObserved not translated",
                )
                assertTrue(
                    s.reviewSahwAddAsRakat != EnglishStrings.reviewSahwAddAsRakat,
                    "${lang.code}: reviewSahwAddAsRakat not translated",
                )
            }
        }
    }
}
