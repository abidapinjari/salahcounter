package com.namazcounter.wear

import com.namazcounter.domain.CaptureSource
import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.PrayerHistoryRepository
import com.namazcounter.domain.Prayers
import com.namazcounter.domain.SessionCheckpoint
import com.namazcounter.wear.session.InterruptionReason
import com.namazcounter.wear.session.PrayerSelection
import com.namazcounter.wear.session.ReviewDraft
import com.namazcounter.wear.session.WearCheckpointStore
import com.namazcounter.wear.session.WearCorrectionStore
import com.namazcounter.wear.session.WearNavigationController
import com.namazcounter.wear.session.WearRoute
import com.namazcounter.wear.sync.WearSyncManager
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Deterministic verification of the Wear OS interruption & reliability checklist:
 * - Incoming call mid-Sujood (interrupts to W7 checkpoint without promoting partial Sajda 1 to +1)
 * - Bluetooth disconnect / offline standalone save + SHA-256 deferred sync payload integrity
 * - W3 active session hardware Back / Swipe-to-Dismiss protection
 * - Full 20-Rakaat Taraweeh (10 sets x 2 rakats) sequential save without drift
 */
class WearInterruptionChecklistTest {

    @BeforeTest
    fun resetState() {
        WearCheckpointStore.clear()
        WearCorrectionStore.clearAll()
        PrayerHistoryRepository.clearAll()
    }

    @Test
    fun incomingCallMidSujoodRoutesToW7WithoutPromotingPartialRakat() {
        val now = 1_700_000_000_000L
        val nav = WearNavigationController(initialNowMs = now)
        val dhuhr = Prayers.all.first { it.id == "dhuhr_fard" }

        nav.selectPrayer(PrayerSelection(prayer = dhuhr), quickStartEnabled = true)
        assertEquals(WearRoute.W3_ACTIVE, nav.state.currentRoute)
        // Hardware Back / Swipe must be strictly locked while actively praying
        assertTrue(nav.state.isBackLocked)
        assertFalse(nav.onBackOrSwipeDismiss())

        // Simulate incoming call interrupting Watch mid-Rakat 2 right after Sajda 1
        val cp = SessionCheckpoint(
            sessionId = "call_mid_sujood_1",
            prayerId = dhuhr.id,
            prayerName = dhuhr.name,
            targetRakats = 4,
            completedRakats = 1,
            sajdasInCurrent = 1,
            rukuSeenInCurrent = true,
            qiyamSeenInCurrent = true,
            jalsaSeenInCurrent = false,
            captureSourceKey = CaptureSource.WATCH_WRIST.storageKey,
            startedAtMs = now,
            updatedAtMs = now + 95_000L,
        )
        nav.onSessionInterrupted(reason = InterruptionReason.INTERRUPTED, checkpoint = cp)
        assertEquals(WearRoute.W7_INTERRUPTION, nav.state.currentRoute)
        assertNotNull(WearCheckpointStore.loadRecoverable(now + 120_000L))

        // Choosing Review from W7 must preserve completed = 1 (NEVER promote sajdasInCurrent == 1 to 2) & mark UNCERTAIN
        nav.onReviewFromW7()
        assertEquals(WearRoute.W4_REVIEW, nav.state.currentRoute)
        val draft = nav.state.reviewDraft
        assertNotNull(draft)
        assertEquals(1, draft.rawCompletedRakats)
        assertEquals(1, draft.adjustedCompletedRakats)
        assertEquals(CounterConfidence.UNCERTAIN, draft.confidence)
    }

    @Test
    fun bluetoothOfflineStandaloneSaveAndDeferredSyncPayloadIntegrity() {
        val now = 1_700_000_100_000L
        val nav = WearNavigationController(initialNowMs = now)
        val fajr = Prayers.all.first { it.id == "fajr_fard" }

        nav.selectPrayer(PrayerSelection(prayer = fajr), quickStartEnabled = true)
        nav.onStopPrayerToReview(
            ReviewDraft(
                sessionId = "offline_bt_session",
                prayer = fajr,
                rawCompletedRakats = 2,
                adjustedCompletedRakats = 2,
                targetRakats = 2,
                confidence = CounterConfidence.HIGH,
            ),
        )
        val saved = nav.saveReview(nowMs = now + 180_000L)
        assertNotNull(saved)
        assertEquals(WearRoute.W5_SAVED, nav.state.currentRoute)
        assertEquals(1, PrayerHistoryRepository.getAll().size)
        assertEquals(2, PrayerHistoryRepository.getAll().first().completedRakats)

        // Deferred Wear DataClient payload carries deterministic SHA-256 checksum for later BT reconnect
        val payload = WearSyncManager.buildSyncedSessionPayload(
            sessionId = saved.sessionId,
            sequenceNumber = 1L,
            prayerId = saved.prayer.id,
            prayerName = saved.prayer.name,
            rawCompletedRakats = saved.rawCompletedRakats,
            completedRakats = saved.adjustedCompletedRakats,
            targetRakats = saved.targetRakats,
            missedRukuCount = saved.missedRukuCount,
            missedSujoodWarnings = saved.missedSujoodWarnings,
            confidence = saved.confidence,
            timestampMillis = now + 180_000L,
            correctionEvents = saved.correctionEvents,
            calibrationProfile = null,
        )
        assertTrue(payload.hasValidChecksum())
        assertEquals(2, payload.completedRakats)
    }

    @Test
    fun twentyRakaatTaraweehTenSetsOfTwoPersistsWithZeroDrift() {
        val baseMs = 1_700_000_200_000L
        val taraweeh = Prayers.all.first { it.id == "taraweeh" }.copy(rakats = 2)
        val nav = WearNavigationController(initialNowMs = baseMs)

        for (setIdx in 1..10) {
            nav.selectPrayer(
                PrayerSelection(
                    prayer = taraweeh,
                    isTaraweeh = true,
                    taraweehSetSize = 2,
                    taraweehSetIndex = setIdx,
                ),
                quickStartEnabled = true,
            )
            nav.onStopPrayerToReview(
                ReviewDraft(
                    sessionId = "taraweeh_20_set_$setIdx",
                    prayer = taraweeh,
                    rawCompletedRakats = 2,
                    adjustedCompletedRakats = 2,
                    targetRakats = 2,
                    isTaraweeh = true,
                    taraweehSetIndex = setIdx,
                ),
            )
            nav.saveReview(nowMs = baseMs + setIdx * 120_000L)
            nav.onSavedAutoReturn()
        }

        val allSaved = PrayerHistoryRepository.getAll()
        assertEquals(10, allSaved.size)
        assertEquals(20, allSaved.sumOf { it.completedRakats })
        assertTrue(allSaved.any { it.prayerName == "Taraweeh #10" })
    }
}
