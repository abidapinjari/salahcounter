package com.namazcounter

import com.namazcounter.domain.CurrentSalahResolver
import com.namazcounter.domain.Prayers
import com.namazcounter.ui.ArabicStrings
import com.namazcounter.ui.EnglishStrings
import com.namazcounter.ui.HindiStrings
import com.namazcounter.ui.UrduStrings
import com.namazcounter.ui.formatQueueSequencePattern
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeQueueUiHelpersTest {

    @Test
    fun formatQueueSequencePatternRespectsLtrAndRtlDirection() {
        val dhuhrRec = CurrentSalahResolver.resolve(hour24 = 13, minute = 0, dayOfWeekIso = 3)
        assertEquals("4→4→2", formatQueueSequencePattern(dhuhrRec.recommendedQueue, isRtl = false))
        assertEquals("4←4←2", formatQueueSequencePattern(dhuhrRec.recommendedQueue, isRtl = true))

        val single = listOf(Prayers.all.first { it.id == "fajr_fard" })
        assertEquals("2", formatQueueSequencePattern(single, isRtl = false))
        assertEquals("2", formatQueueSequencePattern(single, isRtl = true))
    }

    @Test
    fun allFourLocalesProvideNonBlankQueueAndCurrentSalahStringsWithPlaceholders() {
        val locales = listOf(
            "EN" to EnglishStrings,
            "UR" to UrduStrings,
            "HI" to HindiStrings,
            "AR" to ArabicStrings,
        )
        for ((code, s) in locales) {
            assertTrue(s.currentSalahNowBadge.isNotBlank(), "$code currentSalahNowBadge")
            assertTrue(s.currentSalahQueueFull.contains("%1"), "$code currentSalahQueueFull placeholder")
            assertTrue(s.pickerModeSetupTitle.isNotBlank(), "$code pickerModeSetupTitle")
            assertTrue(s.pickerCustomRakatAction.isNotBlank(), "$code pickerCustomRakatAction")
            assertTrue(s.queueTitle.isNotBlank(), "$code queueTitle")
            assertTrue(s.queueStartAction.contains("%1"), "$code queueStartAction placeholder")
            assertTrue(s.queueEditAction.isNotBlank(), "$code queueEditAction")
            assertTrue(s.queueClearAction.isNotBlank(), "$code queueClearAction")
            assertTrue(s.queueEmptyHint.isNotBlank(), "$code queueEmptyHint")
            assertTrue(s.queueAddCustomAction.isNotBlank(), "$code queueAddCustomAction")
            assertTrue(s.queueAddContentDesc.isNotBlank(), "$code queueAddContentDesc")
            assertTrue(s.queueTotalSummary.contains("%1") && s.queueTotalSummary.contains("%2"), "$code queueTotalSummary")
            assertTrue(s.sessionQueueStepBadge.contains("%1") && s.sessionQueueStepBadge.contains("%2"), "$code sessionQueueStepBadge")
            assertTrue(s.sessionQueueNextButton.contains("%1") && s.sessionQueueNextButton.contains("%2"), "$code sessionQueueNextButton")
            assertTrue(s.sessionQueueStandUpHint.isNotBlank(), "$code sessionQueueStandUpHint")
            assertTrue(s.sessionQueueCompletedAll.contains("%1"), "$code sessionQueueCompletedAll placeholder")
        }
    }
}
