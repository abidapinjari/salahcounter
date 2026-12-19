package com.namazcounter

import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.trace.ActionGraphLayout
import com.namazcounter.domain.fusion.trace.FusionTraceSnapshot
import com.namazcounter.platform.ActionGraphStorage
import com.namazcounter.platform.MAX_SAVED_ACTION_TRACES
import com.namazcounter.platform.sanitizeTraceId
import com.namazcounter.platform.selectTraceIdsToPrune
import com.namazcounter.ui.ArabicStrings
import com.namazcounter.ui.EnglishStrings
import com.namazcounter.ui.HindiStrings
import com.namazcounter.ui.UrduStrings
import com.namazcounter.ui.canShowActionGraphInReview
import com.namazcounter.ui.formatActionGraphCursorSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ActionGraphUiTest {

    @Test
    fun reviewActionGraphAvailableInAllFourTrackingModes() {
        for (mode in TrackingMode.entries) {
            assertTrue(
                canShowActionGraphInReview(mode),
                "Expected Action Graph review entry point enabled for mode $mode",
            )
        }
    }

    @Test
    fun emptySnapshotLayoutAndCursorSummaryAreSafe() {
        val empty = FusionTraceSnapshot.empty(TrackingMode.POCKET_TROUSER)
        val model = ActionGraphLayout.build(empty)
        assertEquals(6, model.lanes.size)
        assertEquals(0, model.summary.sampleCount)
        assertEquals("", formatActionGraphCursorSummary(empty, -1))
        assertEquals("", formatActionGraphCursorSummary(empty, 0))
    }

    @Test
    fun traceStorageRetainsAtMostFiveNewestSessions() {
        val prune = selectTraceIdsToPrune(listOf("s7", "s6", "s5", "s4", "s3", "s2", "s1"), MAX_SAVED_ACTION_TRACES)
        assertEquals(listOf("s2", "s1"), prune)

        ActionGraphStorage.clearAllTraces()
        try {
            for (i in 1..7) {
                val snap = FusionTraceSnapshot.empty(TrackingMode.POCKET_TROUSER)
                assertTrue(ActionGraphStorage.saveTrace("session_$i", snap))
            }
            assertFalse(ActionGraphStorage.hasTrace("session_1"), "Oldest session_1 should be pruned")
            assertFalse(ActionGraphStorage.hasTrace("session_2"), "Oldest session_2 should be pruned")
            for (i in 3..7) {
                assertTrue(ActionGraphStorage.hasTrace("session_$i"), "Expected session_$i retained")
                assertNotNull(ActionGraphStorage.loadTrace("session_$i"))
            }
            ActionGraphStorage.deleteTrace("session_7")
            assertFalse(ActionGraphStorage.hasTrace("session_7"))
        } finally {
            ActionGraphStorage.clearAllTraces()
        }
    }

    @Test
    fun actionGraphStringsPresentInAllFourLocales() {
        val locales = listOf(
            "EN" to EnglishStrings,
            "UR" to UrduStrings,
            "HI" to HindiStrings,
            "AR" to ArabicStrings,
        )
        for ((code, s) in locales) {
            assertTrue(s.actionGraphTitle.isNotBlank(), "$code missing actionGraphTitle")
            assertTrue(s.actionGraphSeeDetected.isNotBlank(), "$code missing actionGraphSeeDetected")
            assertTrue(s.actionGraphLiveButton.isNotBlank(), "$code missing actionGraphLiveButton")
            assertTrue(s.actionGraphFitAll.isNotBlank(), "$code missing actionGraphFitAll")
            assertTrue(s.actionGraphShareButton.isNotBlank(), "$code missing actionGraphShareButton")
            assertTrue(s.actionGraphShareFailed.isNotBlank(), "$code missing actionGraphShareFailed")
            assertTrue(s.actionGraphEmptyTitle.isNotBlank(), "$code missing actionGraphEmptyTitle")
            assertTrue(s.actionGraphEmptyHint.isNotBlank(), "$code missing actionGraphEmptyHint")
            assertTrue(s.actionGraphTapToInspect.isNotBlank(), "$code missing actionGraphTapToInspect")
            assertTrue(s.actionGraphLiveWindowBadge.isNotBlank(), "$code missing actionGraphLiveWindowBadge")
            assertTrue(s.actionGraphTruncatedNotice.isNotBlank(), "$code missing actionGraphTruncatedNotice")
        }
    }

    @Test
    fun sanitizeTraceIdCollapsesTraversalDots() {
        assertEquals("a_b", sanitizeTraceId("..a..b.."))
        assertEquals("session", sanitizeTraceId("..."))
        assertEquals("123_fajr_1", sanitizeTraceId("123/fajr:1"))
    }
}
