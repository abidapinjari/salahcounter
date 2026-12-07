package com.namazcounter.wear

import com.namazcounter.domain.CalibrationSession
import com.namazcounter.domain.CalibrationSessionResult
import com.namazcounter.domain.CaptureSource
import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.CrownOrientation
import com.namazcounter.domain.Posture
import com.namazcounter.domain.PostureCalibrationResult
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.PrayerHandStyle
import com.namazcounter.domain.Prayers
import com.namazcounter.domain.SessionAuditRepository
import com.namazcounter.domain.SessionCheckpoint
import com.namazcounter.domain.Vec3
import com.namazcounter.domain.WristSide
import com.namazcounter.wear.haptics.WearHapticEngine
import com.namazcounter.wear.haptics.WearHapticMode
import com.namazcounter.wear.session.AccuracyFeedback
import com.namazcounter.wear.session.InterruptionReason
import com.namazcounter.wear.session.PrayerSelection
import com.namazcounter.wear.session.ReviewDraft
import com.namazcounter.wear.session.WearCalibrationRecord
import com.namazcounter.wear.session.WearCalibrationStore
import com.namazcounter.wear.session.WearCheckpointStore
import com.namazcounter.wear.session.WearCorrectionStore
import com.namazcounter.wear.session.WearLanguage
import com.namazcounter.wear.session.WearNavigationController
import com.namazcounter.wear.session.WearRoute
import com.namazcounter.wear.session.WearSettingsStore
import com.namazcounter.wear.session.WearUserSettings
import com.namazcounter.wear.ui.WearLocalization
import kotlinx.coroutines.launch
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WearPhase3BTest {

    @Before
    fun cleanStores() {
        WearCheckpointStore.clear()
        WearCorrectionStore.clearAll()
        WearCalibrationStore.clear()
        WearSettingsStore.save(WearUserSettings())
    }

    @Test
    fun w3BackStackIsClearedOnStartAndStrictlyLockedAgainstBackAndSwipe() {
        val nav = WearNavigationController(initialNowMs = 1_000_000L)
        assertEquals(listOf(WearRoute.W1_PICKER), nav.state.backStack)

        val dhuhr = Prayers.all[1]
        val startedImmediately = nav.selectPrayer(
            selection = PrayerSelection(prayer = dhuhr, masbuqOffset = 1),
            quickStartEnabled = false,
        )
        assertFalse(startedImmediately)
        assertEquals(listOf(WearRoute.W1_PICKER, WearRoute.W2_PRECHECK), nav.state.backStack)

        // START on W2 must clear entire back-stack to [W3_ACTIVE]
        val confirmed = nav.confirmStartFromW2()
        assertNotNull(confirmed)
        assertEquals(listOf(WearRoute.W3_ACTIVE), nav.state.backStack)
        assertTrue(nav.state.isBackLocked)

        // Back button and swipe-to-dismiss are strictly blocked on W3
        assertFalse(nav.onBackOrSwipeDismiss())
        assertEquals(listOf(WearRoute.W3_ACTIVE), nav.state.backStack)
        assertTrue(nav.state.isBackLocked)

        // Quick Start skips W2 and clears back-stack directly to [W3_ACTIVE]
        val navQuick = WearNavigationController(initialNowMs = 1_000_000L)
        val quickStarted = navQuick.selectPrayer(
            selection = PrayerSelection(prayer = Prayers.all[0]),
            quickStartEnabled = true,
        )
        assertTrue(quickStarted)
        assertEquals(listOf(WearRoute.W3_ACTIVE), navQuick.state.backStack)
        assertFalse(navQuick.onBackOrSwipeDismiss())
    }

    @Test
    fun checkpointPersistsAcrossProcessKillAndAutoRedirectsToW7WithinTwoHours() {
        val tStart = 1_700_000_000_000L
        val checkpoint = SessionCheckpoint(
            sessionId = "wear-sess-crash-01",
            prayerId = "isha_fard",
            prayerName = "Isha",
            targetRakats = 4,
            completedRakats = 2,
            sajdasInCurrent = 1,
            rukuSeenInCurrent = true,
            captureSourceKey = CaptureSource.WATCH_WRIST.storageKey,
            startedAtMs = tStart,
            updatedAtMs = tStart + 120_000L,
            sequenceNumber = 7L,
        )
        WearCheckpointStore.save(
            checkpoint = checkpoint,
            masbuqOffset = 1,
            taraweehSetIndex = 0,
        )

        // Simulate cold process restart 30 minutes later (< 2h) -> must auto-redirect to W7
        val coldRestartNav = WearNavigationController(initialNowMs = tStart + 30L * 60L * 1_000L)
        assertEquals(WearRoute.W7_INTERRUPTION, coldRestartNav.state.currentRoute)
        val modal = coldRestartNav.state.interruption
        assertNotNull(modal)
        assertEquals(InterruptionReason.RECOVERED_CHECKPOINT, modal.reason)
        assertEquals("wear-sess-crash-01", modal.checkpoint.sessionId)
        assertEquals(2, modal.checkpoint.completedRakats)
        assertEquals(4, modal.checkpoint.targetRakats)
        assertEquals(1, modal.masbuqOffset)

        // Resume from W7 returns cleanly to locked W3
        val resumed = coldRestartNav.onResumeFromW7()
        assertNotNull(resumed)
        assertEquals(listOf(WearRoute.W3_ACTIVE), coldRestartNav.state.backStack)
        assertTrue(coldRestartNav.state.isBackLocked)

        // Simulate expired checkpoint (> 2h later) -> auto-clears and opens W1
        WearCheckpointStore.save(checkpoint = checkpoint)
        val expiredRestartNav = WearNavigationController(
            initialNowMs = checkpoint.updatedAtMs + WearCheckpointStore.MAX_RECOVERY_AGE_MS + 60_000L,
        )
        assertEquals(WearRoute.W1_PICKER, expiredRestartNav.state.currentRoute)
        assertNull(expiredRestartNav.state.interruption)
        assertNull(WearCheckpointStore.loadRecoverable(checkpoint.updatedAtMs + 1_000L))
    }

    @Test
    fun calibrationRejectsSub20DegreeSeparationAndPersistsValidAnchors() {
        // 1. Sub-20 deg colliding postures (QIYAM & RUKU only ~6 deg apart) must be rejected
        val badCal = CalibrationSession(
            wrist = WristSide.LEFT,
            crown = CrownOrientation.CROWN_RIGHT,
            handStyle = PrayerHandStyle.FOLDED_CHEST,
        )
        feedStillHold(badCal, Posture.QIYAM, Vec3(0.0f, 1.0f, 0.0f), startMs = 0L)
        feedStillHold(badCal, Posture.RUKU, Vec3(0.10f, 0.995f, 0.0f).normalized(), startMs = 10_000L)
        feedStillHold(badCal, Posture.SAJDA, Vec3(0.0f, 0.0f, -1.0f), startMs = 20_000L)
        feedStillHold(badCal, Posture.JALSA, Vec3(0.0f, 0.0f, 1.0f), startMs = 30_000L)

        val rejected = badCal.finalize()
        assertIs<CalibrationSessionResult.Rejected>(rejected)
        assertTrue(rejected.minPairSeparationDeg < 20f)
        assertEquals(Posture.QIYAM to Posture.RUKU, rejected.collidingPair)

        // 2. Well-separated 4 postures pass gate and persist across reload via WearCalibrationStore
        val goodCal = CalibrationSession(
            wrist = WristSide.RIGHT,
            crown = CrownOrientation.CROWN_LEFT,
            handStyle = PrayerHandStyle.HANDS_AT_SIDES,
        )
        feedStillHold(goodCal, Posture.QIYAM, Vec3(0.0f, 1.0f, 0.0f), startMs = 0L)
        feedStillHold(goodCal, Posture.RUKU, Vec3(1.0f, 0.0f, 0.0f), startMs = 10_000L)
        feedStillHold(goodCal, Posture.SAJDA, Vec3(0.0f, 0.0f, -1.0f), startMs = 20_000L)
        feedStillHold(goodCal, Posture.JALSA, Vec3(0.0f, 0.0f, 1.0f), startMs = 30_000L)

        val ready = goodCal.finalize()
        assertIs<CalibrationSessionResult.Ready>(ready)
        assertTrue(ready.minPairSeparationDeg >= 80f)

        val record = WearCalibrationRecord(
            anchors = ready.anchors,
            wristSide = WristSide.RIGHT,
            crownOrientation = CrownOrientation.CROWN_LEFT,
            minPairSeparationDeg = ready.minPairSeparationDeg,
            calibratedAtMs = 1_700_000_500_000L,
        )
        WearCalibrationStore.save(record)
        val reloaded = WearCalibrationStore.load()
        assertNotNull(reloaded)
        assertEquals(WristSide.RIGHT, reloaded.wristSide)
        assertEquals(CrownOrientation.CROWN_LEFT, reloaded.crownOrientation)
        assertEquals(PrayerHandStyle.HANDS_AT_SIDES, reloaded.anchors.handStyle)
        assertTrue(reloaded.minPairSeparationDeg >= 80f)
    }

    @Test
    fun w4ReviewAdjustmentsCreateNonDestructiveCorrectionEventsAndTransitionToW5() {
        val nav = WearNavigationController(initialNowMs = 10_000L)
        val maghrib = Prayers.all[3] // 3 rakats
        val draft = ReviewDraft(
            sessionId = "sess-review-42",
            prayer = maghrib,
            rawCompletedRakats = 2,
            adjustedCompletedRakats = 2,
            targetRakats = 3,
            confidence = CounterConfidence.UNCERTAIN,
            missedSujoodWarnings = 1,
        )
        nav.onStopPrayerToReview(draft)
        assertEquals(WearRoute.W4_REVIEW, nav.state.currentRoute)

        // Tap [+], then [+], then [-] on W4
        nav.adjustReviewRakats(+1, nowMs = 20_000L, eventId = "evt-1")
        nav.adjustReviewRakats(+1, nowMs = 21_000L, eventId = "evt-2")
        val updated = nav.adjustReviewRakats(-1, nowMs = 22_000L, eventId = "evt-3")
        assertNotNull(updated)

        // Raw detected count MUST remain untouched (non-destructive)
        assertEquals(2, updated.rawCompletedRakats)
        assertEquals(3, updated.adjustedCompletedRakats)
        assertEquals(+1, updated.netDelta)
        assertEquals(AccuracyFeedback.ADJUSTED, updated.accuracyFeedback)
        assertEquals(3, updated.correctionEvents.size)
        assertEquals(2, updated.correctionEvents[0].previousCompleted)
        assertEquals(3, updated.correctionEvents[0].newCompleted)
        assertEquals(+1, updated.correctionEvents[0].deltaRakats)
        assertEquals(4, updated.correctionEvents[2].previousCompleted)
        assertEquals(3, updated.correctionEvents[2].newCompleted)
        assertEquals(-1, updated.correctionEvents[2].deltaRakats)

        // Save persists CorrectionEvents and transitions to W5 Saved Confirmation
        val saved = nav.saveReview(nowMs = 25_000L)
        assertNotNull(saved)
        assertEquals(WearRoute.W5_SAVED, nav.state.currentRoute)
        val persistedEvents = WearCorrectionStore.loadForSession("sess-review-42")
        assertEquals(3, persistedEvents.size)
        assertEquals(listOf("evt-1", "evt-2", "evt-3"), persistedEvents.map { it.eventId })

        // W5 auto-return lands cleanly on W1
        nav.onSavedAutoReturn()
        assertEquals(listOf(WearRoute.W1_PICKER), nav.state.backStack)
    }

    @Test
    fun hapticEngineGeneratesExactWaveformsForAllFourModesAndAlerts() {
        // Silent After-Only: zero vibrations during active prayer
        assertTrue(
            WearHapticEngine.waveformForRakat(WearHapticMode.SILENT_AFTER_ONLY, 1, false).isEmpty(),
        )
        assertTrue(
            WearHapticEngine.waveformForRakat(WearHapticMode.SILENT_AFTER_ONLY, 4, true).isEmpty(),
        )

        // Single Pulse: 1 pulse (100ms) intermediate, double pulse (50/90/220ms) on target reached
        val singleMid = WearHapticEngine.waveformForRakat(WearHapticMode.SINGLE_PULSE, 2, false)
        val singleEnd = WearHapticEngine.waveformForRakat(WearHapticMode.SINGLE_PULSE, 4, true)
        assertEquals(2, singleMid.size)
        assertEquals(100L, singleMid[1])
        assertEquals(4, singleEnd.size)
        assertEquals(220L, singleEnd.last())

        // Count Pulses: exact N pulses (length = 2 * N) with 350ms inter-pulse gap
        val count3 = WearHapticEngine.waveformForRakat(WearHapticMode.COUNT_PULSES, 3, false)
        val count4Target = WearHapticEngine.waveformForRakat(WearHapticMode.COUNT_PULSES, 4, true)
        assertEquals(6, count3.size)
        assertEquals(350L, count3[2])
        assertEquals(8, count4Target.size)
        assertTrue(count4Target.last() > count3.last())
        assertEquals(220L, count4Target.last())

        // End-Only: silent mid-prayer, double pulse at end
        assertTrue(WearHapticEngine.waveformForRakat(WearHapticMode.END_ONLY, 2, false).isEmpty())
        assertEquals(4, WearHapticEngine.waveformForRakat(WearHapticMode.END_ONLY, 4, true).size)

        // Warning, Taraweeh set, & confirmation waveforms
        assertTrue(
            WearHapticEngine.missedSujoodWarningWaveform().contentEquals(longArrayOf(0L, 50L, 90L, 50L)),
            "Missed sujood warning must be double-flutter [0, 50, 90, 50]",
        )
        assertTrue(
            WearHapticEngine.gapAlertWaveform().contentEquals(longArrayOf(0L, 220L)),
            "Gap alert must be 220ms long buzz [0, 220]",
        )
        assertTrue(
            WearHapticEngine.taraweehSetWaveform().contentEquals(longArrayOf(0L, 220L)),
            "Taraweeh set advance must be 220ms long buzz [0, 220]",
        )
        assertEquals(2, WearHapticEngine.stopConfirmWaveform().size)
        assertEquals(4, WearHapticEngine.savedConfirmWaveform().size)
    }

    @Test
    fun fourLanguageParityProvidesLocalizedCopyAndCorrectRtlFlags() {
        val expectedRtl = mapOf(
            WearLanguage.EN to false,
            WearLanguage.AR to true,
            WearLanguage.HI to false,
            WearLanguage.UR to true,
        )
        for (lang in WearLanguage.entries) {
            assertEquals(expectedRtl[lang], lang.isRtl, "RTL mismatch for $lang")
            val s = WearLocalization.forLanguage(lang)
            assertTrue(s.appTitle.isNotBlank())
            assertTrue(s.quickStart.isNotBlank())
            assertTrue(s.fajr.isNotBlank() && s.dhuhr.isNotBlank() && s.asr.isNotBlank())
            assertTrue(s.maghrib.isNotBlank() && s.isha.isNotBlank() && s.witr.isNotBlank() && s.taraweeh.isNotBlank())
            assertTrue(s.janazahNote.isNotBlank())
            assertTrue(s.holdToStop.isNotBlank())
            assertTrue(s.saveLabel.isNotBlank() && s.discardLabel.isNotBlank())
            for (mode in WearHapticMode.entries) {
                assertTrue(s.hapticModeName(mode).isNotBlank())
            }
            assertTrue(s.changeFitHandStyle.isNotBlank())
            assertTrue(s.taraweehTotalPrefix.isNotBlank())
            assertTrue(s.recBadge.isNotBlank())
            assertTrue(s.ambientSujoodDesc.isNotBlank())
            assertTrue(s.secondsShort.isNotBlank())
            assertTrue(s.discardConfirmTitle.isNotBlank())
            assertTrue(s.discardConfirmAction.isNotBlank())
            assertTrue(s.cancelLabel.isNotBlank())
            assertTrue(s.deleteLocalDataLabel.isNotBlank())
            assertTrue(s.deleteLocalDataSub.isNotBlank())
            assertTrue(s.deleteConfirmTitle.isNotBlank())
            assertTrue(s.deleteConfirmAction.isNotBlank())
            assertTrue(s.sensorMissingError.isNotBlank())
            assertTrue(s.debugRecorderTitle.isNotBlank())
            assertTrue(s.debugRecorderSub.isNotBlank())
            assertTrue(s.savedRecordingsPrefix.isNotBlank())
            assertTrue(s.gapPausedNotification.isNotBlank())
            assertTrue(s.rakatUnitShort.isNotBlank())
        }
    }

    @Test
    fun w4AndW7LockBackAndPreserveCheckpointTargetRakats() {
        val now = 1_700_090_000_000L
        val nav = WearNavigationController(initialNowMs = now)
        val cp = SessionCheckpoint(
            sessionId = "witr_1_recovery",
            prayerId = "witr",
            prayerName = "Witr",
            targetRakats = 1,
            completedRakats = 1,
            sajdasInCurrent = 0,
            captureSourceKey = CaptureSource.WATCH_WRIST.storageKey,
            startedAtMs = now,
            updatedAtMs = now + 20_000L,
        )
        nav.onSessionInterrupted(reason = InterruptionReason.SENSOR_GAP, checkpoint = cp)
        assertEquals(WearRoute.W7_INTERRUPTION, nav.state.currentRoute)
        assertTrue(nav.state.isBackLocked)
        assertFalse(nav.onBackOrSwipeDismiss())

        nav.onReviewFromW7()
        assertEquals(WearRoute.W4_REVIEW, nav.state.currentRoute)
        assertTrue(nav.state.isBackLocked)
        assertFalse(nav.onBackOrSwipeDismiss())
        assertEquals(1, nav.state.reviewDraft?.prayer?.rakats)
        assertEquals(1, nav.state.reviewDraft?.targetRakats)
    }

    @Test
    fun taraweehCumulativeTotalTracksAcrossSetsCheckpointAndW5Summary() {
        val now = 1_700_050_000_000L
        val taraweeh = Prayers.all.first { it.id == "taraweeh" }.copy(rakats = 2)

        // Persist checkpoint during Set #3 after 4 prior rakats completed (Sets #1 and #2)
        val cp = SessionCheckpoint(
            sessionId = "taraweeh-set-3",
            prayerId = taraweeh.id,
            prayerName = taraweeh.name,
            targetRakats = 2,
            completedRakats = 1,
            sajdasInCurrent = 0,
            rukuSeenInCurrent = false,
            captureSourceKey = CaptureSource.WATCH_WRIST.storageKey,
            startedAtMs = now,
            updatedAtMs = now + 40_000L,
            sequenceNumber = 4L,
        )
        WearCheckpointStore.save(
            checkpoint = cp,
            masbuqOffset = 0,
            taraweehSetIndex = 3,
            taraweehPriorCompletedRakats = 4,
        )

        val recoveredNav = WearNavigationController(initialNowMs = now + 60_000L)
        assertEquals(WearRoute.W7_INTERRUPTION, recoveredNav.state.currentRoute)
        val modal = recoveredNav.state.interruption
        assertNotNull(modal)
        assertEquals(3, modal.taraweehSetIndex)
        assertEquals(4, modal.taraweehPriorCompletedRakats)

        // Review Set #3 completing 2/2 -> cumulative total MUST be 4 + 2 = 6
        recoveredNav.onStopPrayerToReview(
            ReviewDraft(
                sessionId = "taraweeh-set-3",
                prayer = taraweeh,
                rawCompletedRakats = 2,
                adjustedCompletedRakats = 2,
                targetRakats = 2,
                isTaraweeh = true,
                taraweehSetIndex = 3,
                taraweehPriorCompletedRakats = 4,
            ),
        )
        assertEquals(6, recoveredNav.state.reviewDraft?.taraweehCumulativeRakats)
        val saved = recoveredNav.saveReview(nowMs = now + 90_000L)
        assertNotNull(saved)
        assertEquals(WearRoute.W5_SAVED, recoveredNav.state.currentRoute)
        assertTrue(
            recoveredNav.state.lastSavedSummary.contains("Total: 6"),
            "Expected W5 summary to contain cumulative total, got: ${recoveredNav.state.lastSavedSummary}",
        )

        // Verify localized Arabic W5 summary uses Arabic prayer name + localized total prefix + masbuqOffset audit persistence
        val arNav = WearNavigationController(initialNowMs = now + 100_000L)
        arNav.onStopPrayerToReview(
            ReviewDraft(
                sessionId = "taraweeh-ar-set-2",
                prayer = taraweeh,
                rawCompletedRakats = 2,
                adjustedCompletedRakats = 2,
                targetRakats = 2,
                isTaraweeh = true,
                taraweehSetIndex = 2,
                taraweehPriorCompletedRakats = 2,
                masbuqOffset = 1,
            ),
        )
        arNav.saveReview(nowMs = now + 120_000L, language = WearLanguage.AR)
        val arSummary = arNav.state.lastSavedSummary
        assertTrue(arSummary.contains("التراويح"), "Expected Arabic prayer name in W5 summary: $arSummary")
        assertTrue(arSummary.contains("المجموع"), "Expected Arabic total prefix in W5 summary: $arSummary")
        assertTrue(arSummary.contains("\u20662/2\u2069"), "Expected LRI-wrapped count in Arabic W5 summary: $arSummary")
        assertEquals(1, SessionAuditRepository.getAudit("taraweeh-ar-set-2")?.masbuqOffset)
    }

    private fun feedStillHold(
        session: CalibrationSession,
        posture: Posture,
        gravity: Vec3,
        startMs: Long,
    ) {
        session.startPosture(posture, startMs)
        // 7 seconds at 25 Hz (every 40ms) -> 176 samples, cleanly past 2s trim and 6s min duration
        var t = startMs
        while (t <= startMs + 7_000L) {
            session.addSample(
                gx = gravity.x * 9.81f,
                gy = gravity.y * 9.81f,
                gz = gravity.z * 9.81f,
                ax = 0f, ay = 0f, az = 0f,
                wx = 0f, wy = 0f, wz = 0f,
                nowMs = t,
            )
            t += 40L
        }
        val res = session.finishPosture(startMs + 7_000L)
        assertIs<PostureCalibrationResult.Accepted>(res, "Expected $posture hold to be accepted")
    }

    @Test
    fun swipeToDismissPolicyPreventsWindowRaceAndLocksActiveCalibration() {
        // W1 allows native Android Activity swipe-to-dismiss exit; all other routes block native window swipe
        assertFalse(com.namazcounter.wear.ui.shouldBlockNativeWindowSwipe(WearRoute.W1_PICKER))
        listOf(
            WearRoute.W2_PRECHECK,
            WearRoute.W3_ACTIVE,
            WearRoute.W4_REVIEW,
            WearRoute.W5_SAVED,
            WearRoute.W6_CALIBRATION,
            WearRoute.W7_INTERRUPTION,
            WearRoute.W8_SETTINGS,
        ).forEach { route ->
            assertTrue(
                com.namazcounter.wear.ui.shouldBlockNativeWindowSwipe(route),
                "Expected native window swipe blocked on $route",
            )
        }

        // Compose SwipeToDismissBox handles W2, W5, W6 (setup/error), and W8 only
        assertFalse(com.namazcounter.wear.ui.canComposeSwipeBack(WearRoute.W1_PICKER, isBackLocked = false))
        assertTrue(com.namazcounter.wear.ui.canComposeSwipeBack(WearRoute.W2_PRECHECK, isBackLocked = false))
        assertFalse(com.namazcounter.wear.ui.canComposeSwipeBack(WearRoute.W3_ACTIVE, isBackLocked = true))
        assertFalse(com.namazcounter.wear.ui.canComposeSwipeBack(WearRoute.W4_REVIEW, isBackLocked = true))
        assertTrue(com.namazcounter.wear.ui.canComposeSwipeBack(WearRoute.W5_SAVED, isBackLocked = false))
        assertTrue(
            com.namazcounter.wear.ui.canComposeSwipeBack(
                WearRoute.W6_CALIBRATION,
                isBackLocked = false,
                isCalibrationHoldActive = false,
            ),
        )
        assertFalse(
            com.namazcounter.wear.ui.canComposeSwipeBack(
                WearRoute.W6_CALIBRATION,
                isBackLocked = false,
                isCalibrationHoldActive = true,
            ),
            "Active W6 IMU calibration hold must lock swipe-to-dismiss",
        )
        assertFalse(com.namazcounter.wear.ui.canComposeSwipeBack(WearRoute.W7_INTERRUPTION, isBackLocked = true))
        assertTrue(com.namazcounter.wear.ui.canComposeSwipeBack(WearRoute.W8_SETTINGS, isBackLocked = false))

        // Structural container policy depends strictly on route, never on transient hold flags
        assertTrue(com.namazcounter.wear.ui.usesComposeSwipeContainer(WearRoute.W6_CALIBRATION))
        assertFalse(com.namazcounter.wear.ui.usesComposeSwipeContainer(WearRoute.W1_PICKER))
        assertFalse(com.namazcounter.wear.ui.usesComposeSwipeContainer(WearRoute.W3_ACTIVE))
    }

    @Test
    fun w6CalibrationPreservesStateAcrossRecompositionWhenHoldTogglesSwipeLock() {
        val routeState = androidx.compose.runtime.mutableStateOf(WearRoute.W6_CALIBRATION)
        var capturedHolder: com.namazcounter.wear.ui.WearCalibrationUiStateHolder? = null
        var compositionDisposals = 0
        var lastUserSwipeEnabled = true

        val testClock = object : androidx.compose.runtime.MonotonicFrameClock {
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = onFrame(0L)
        }
        val recomposerContext = kotlinx.coroutines.Dispatchers.Unconfined + testClock
        val recomposer = androidx.compose.runtime.Recomposer(recomposerContext)
        val applier = object : androidx.compose.runtime.AbstractApplier<Unit>(Unit) {
            override fun insertTopDown(index: Int, instance: Unit) = Unit
            override fun insertBottomUp(index: Int, instance: Unit) = Unit
            override fun remove(index: Int, count: Int) = Unit
            override fun move(from: Int, to: Int, count: Int) = Unit
            override fun onClear() = Unit
        }
        val composition = androidx.compose.runtime.Composition(applier, recomposer)

        try {
            val recomposerJob = kotlinx.coroutines.CoroutineScope(recomposerContext).launch {
                recomposer.runRecomposeAndApplyChanges()
            }
            composition.setContent {
                val route = routeState.value
                val isCalibrationHoldActiveState = androidx.compose.runtime.remember(route) {
                    androidx.compose.runtime.mutableStateOf(false)
                }
                val canSwipeBack = com.namazcounter.wear.ui.canComposeSwipeBack(
                    route = route,
                    isBackLocked = false,
                    isCalibrationHoldActive = isCalibrationHoldActiveState.value,
                )
                lastUserSwipeEnabled = canSwipeBack

                if (com.namazcounter.wear.ui.usesComposeSwipeContainer(route)) {
                    androidx.compose.runtime.key(route) {
                        // Single persistent composition slot matching WearAppRoot's BasicSwipeToDismissBox
                        val holder = androidx.compose.runtime.remember {
                            com.namazcounter.wear.ui.WearCalibrationUiStateHolder(
                                initialWrist = WristSide.LEFT,
                                initialCrown = CrownOrientation.CROWN_RIGHT,
                                initialHandStyle = PrayerHandStyle.FOLDED_CHEST,
                            )
                        }
                        capturedHolder = holder
                        androidx.compose.runtime.DisposableEffect(Unit) {
                            onDispose { compositionDisposals += 1 }
                        }
                        androidx.compose.runtime.DisposableEffect(holder.needsLiveSensors) {
                            isCalibrationHoldActiveState.value = holder.needsLiveSensors
                            onDispose { isCalibrationHoldActiveState.value = false }
                        }
                    }
                }
            }

            val holder = assertNotNull(capturedHolder)
            assertEquals(com.namazcounter.wear.ui.CalibrationStage.SETUP, holder.stage)
            assertTrue(lastUserSwipeEnabled)
            assertEquals(0, compositionDisposals)

            // Enter CAPTURE_HOLD and start live hold: needsLiveSensors false -> true, userSwipeEnabled true -> false
            holder.beginHolds()
            holder.postureIndex = 2
            holder.startHold()
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()

            assertEquals(0, compositionDisposals, "W6 must NOT dispose when starting an active hold")
            assertEquals(com.namazcounter.wear.ui.CalibrationStage.CAPTURE_HOLD, holder.stage)
            assertEquals(2, holder.postureIndex)
            assertTrue(holder.isHolding)
            assertTrue(holder.needsLiveSensors)
            assertFalse(lastUserSwipeEnabled, "Swipe-to-dismiss must lock during active IMU hold")

            // Back during active hold cancels ONLY the active hold without losing postureIndex or exiting W6
            assertTrue(holder.cancelActiveHoldOrStepBack())
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            assertEquals(0, compositionDisposals)
            assertEquals(com.namazcounter.wear.ui.CalibrationStage.CAPTURE_HOLD, holder.stage)
            assertEquals(2, holder.postureIndex)
            assertFalse(holder.isHolding)
            assertTrue(lastUserSwipeEnabled, "Swipe-to-dismiss must re-enable once hold stops")

            // Transition into GUIDED_2_RAKAAH_CHECK with anchors -> preserves anchors and locks swipe
            val anchors = com.namazcounter.domain.WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)
            holder.readyAnchors = anchors
            holder.readyMinSepDeg = 42f
            holder.stage = com.namazcounter.wear.ui.CalibrationStage.GUIDED_2_RAKAAH_CHECK
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()

            assertEquals(0, compositionDisposals)
            assertEquals(com.namazcounter.wear.ui.CalibrationStage.GUIDED_2_RAKAAH_CHECK, holder.stage)
            assertEquals(anchors, holder.readyAnchors)
            assertFalse(lastUserSwipeEnabled)

            // Back during 2-Rakaah check stops sensors and returns cleanly to SETUP
            assertTrue(holder.cancelActiveHoldOrStepBack())
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            assertEquals(com.namazcounter.wear.ui.CalibrationStage.SETUP, holder.stage)
            assertFalse(holder.cancelActiveHoldOrStepBack(), "Back on SETUP must delegate to W6 exit")

            recomposerJob.cancel()
        } finally {
            composition.dispose()
            recomposer.close()
        }
    }
}
