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
}
