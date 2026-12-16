package com.namazcounter.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PrayerQueueAndCurrentSalahTest {

    @Test
    fun resolverMapsAllEightSalahWindowsAndExactBoundaries() {
        // 02:29 -> Isha, 02:30 -> Tahajjud
        assertEquals(SalahWindow.ISHA, CurrentSalahResolver.resolve(2, 29, dayOfWeekIso = 3).window)
        assertEquals(SalahWindow.TAHAJJUD, CurrentSalahResolver.resolve(2, 30, dayOfWeekIso = 3).window)

        // 03:29 -> Tahajjud, 03:30 -> Fajr
        assertEquals(SalahWindow.TAHAJJUD, CurrentSalahResolver.resolve(3, 29, dayOfWeekIso = 3).window)
        assertEquals(SalahWindow.FAJR, CurrentSalahResolver.resolve(3, 30, dayOfWeekIso = 3).window)

        // 06:59 -> Fajr, 07:00 -> Duha
        assertEquals(SalahWindow.FAJR, CurrentSalahResolver.resolve(6, 59, dayOfWeekIso = 3).window)
        assertEquals(SalahWindow.DUHA, CurrentSalahResolver.resolve(7, 0, dayOfWeekIso = 3).window)

        // 11:59 -> Duha, 12:00 -> Dhuhr (non-Friday)
        assertEquals(SalahWindow.DUHA, CurrentSalahResolver.resolve(11, 59, dayOfWeekIso = 4).window)
        assertEquals(SalahWindow.DHUHR, CurrentSalahResolver.resolve(12, 0, dayOfWeekIso = 4).window)

        // 15:29 -> Dhuhr, 15:30 -> Asr
        assertEquals(SalahWindow.DHUHR, CurrentSalahResolver.resolve(15, 29, dayOfWeekIso = 4).window)
        assertEquals(SalahWindow.ASR, CurrentSalahResolver.resolve(15, 30, dayOfWeekIso = 4).window)

        // 17:59 -> Asr, 18:00 -> Maghrib
        assertEquals(SalahWindow.ASR, CurrentSalahResolver.resolve(17, 59, dayOfWeekIso = 4).window)
        assertEquals(SalahWindow.MAGHRIB, CurrentSalahResolver.resolve(18, 0, dayOfWeekIso = 4).window)

        // 19:59 -> Maghrib, 20:00 -> Isha, 00:00 -> Isha
        assertEquals(SalahWindow.MAGHRIB, CurrentSalahResolver.resolve(19, 59, dayOfWeekIso = 4).window)
        assertEquals(SalahWindow.ISHA, CurrentSalahResolver.resolve(20, 0, dayOfWeekIso = 4).window)
        assertEquals(SalahWindow.ISHA, CurrentSalahResolver.resolve(0, 0, dayOfWeekIso = 4).window)
    }

    @Test
    fun resolverSelectsJumuahOnFridayMiddayAndDhuhrOtherwise() {
        val friday = CurrentSalahResolver.resolve(13, 15, dayOfWeekIso = 5)
        assertEquals(SalahWindow.JUMUAH, friday.window)
        assertEquals("jumuah", friday.primaryPrayer.id)
        assertEquals(2, friday.primaryPrayer.rakats)
        assertEquals(listOf("sunnah_4", "jumuah", "sunnah_2"), friday.recommendedQueue.map { it.id })

        val thursday = CurrentSalahResolver.resolve(13, 15, dayOfWeekIso = 4)
        assertEquals(SalahWindow.DHUHR, thursday.window)
        assertEquals("dhuhr_fard", thursday.primaryPrayer.id)
        assertEquals(4, thursday.primaryPrayer.rakats)
        assertEquals(listOf("sunnah_4", "dhuhr_fard", "sunnah_2"), thursday.recommendedQueue.map { it.id })
    }

    @Test
    fun resolverAppliesCustomWitrRakatsToIshaAndTahajjud() {
        val ishaOne = CurrentSalahResolver.resolve(21, 30, dayOfWeekIso = 2, witrRakats = 1)
        assertEquals(listOf(4, 2, 1), ishaOne.recommendedQueue.map { it.rakats })
        assertEquals(1, ishaOne.quickOptions.first { it.id == "witr" }.rakats)

        val tahajjudThree = CurrentSalahResolver.resolve(3, 0, dayOfWeekIso = 2, witrRakats = 3)
        assertEquals(listOf(2, 3), tahajjudThree.recommendedQueue.map { it.rakats })

        // Invalid witr values safely fall back to 3
        val fallback = CurrentSalahResolver.resolve(22, 0, dayOfWeekIso = 1, witrRakats = 99)
        assertEquals(3, fallback.recommendedQueue.last().rakats)
    }

    @Test
    fun resolverClampsOutOfRangeClockInputsSafely() {
        val low = CurrentSalahResolver.resolve(-5, -10, dayOfWeekIso = 1)
        assertEquals(SalahWindow.ISHA, low.window)

        val high = CurrentSalahResolver.resolve(42, 99, dayOfWeekIso = 1)
        assertEquals(SalahWindow.ISHA, high.window)
    }

    @Test
    fun queueStateSupportsEnqueueDuplicateUidsCapReorderRemoveAdvanceAndClear() {
        val sunnah4 = Prayers.all.first { it.id == "sunnah_4" }
        val dhuhr = Prayers.all.first { it.id == "dhuhr_fard" }
        val sunnah2 = Prayers.all.first { it.id == "sunnah_2" }

        var q = PrayerQueueState()
        assertTrue(q.isEmpty)
        assertNull(q.currentOrNull)
        assertFalse(q.hasNext)

        q = q.enqueue(sunnah4).enqueue(dhuhr).enqueue(sunnah2).enqueue(sunnah2)
        assertEquals(4, q.size)
        assertEquals(12, q.totalRakats)
        assertNotEquals(q.items[2].uid, q.items[3].uid)

        // Move up & down (including boundary no-ops)
        assertEquals(q, q.moveUp(0))
        assertEquals(q, q.moveDown(q.items.lastIndex))
        val swappedUp = q.moveUp(1)
        assertEquals(listOf("dhuhr_fard", "sunnah_4", "sunnah_2", "sunnah_2"), swappedUp.toPrayerList().map { it.id })
        val swappedBack = swappedUp.moveDown(0)
        assertEquals(listOf("sunnah_4", "dhuhr_fard", "sunnah_2", "sunnah_2"), swappedBack.toPrayerList().map { it.id })

        // Advance through queue
        var progressing = swappedBack
        assertEquals("sunnah_4", progressing.currentOrNull?.prayer?.id)
        assertEquals("dhuhr_fard", progressing.nextOrNull?.prayer?.id)
        assertEquals(4, progressing.remainingCount)

        progressing = progressing.advance()
        assertEquals(1, progressing.currentIndex)
        assertEquals("dhuhr_fard", progressing.currentOrNull?.prayer?.id)
        assertEquals(3, progressing.remainingCount)

        // Removing an item before currentIndex shifts currentIndex safely
        val afterRemoveBefore = progressing.removeAt(0)
        assertEquals(0, afterRemoveBefore.currentIndex)
        assertEquals("dhuhr_fard", afterRemoveBefore.currentOrNull?.prayer?.id)

        // Cap at MAX_QUEUE_SIZE (12)
        val capped = PrayerQueueState().enqueueAll(List(20) { sunnah2 })
        assertEquals(PrayerQueueState.MAX_QUEUE_SIZE, capped.size)

        // Replace preserves monotonically increasing UIDs
        val replaced = capped.replaceWith(listOf(dhuhr, sunnah2))
        assertEquals(2, replaced.size)
        assertTrue(replaced.items.first().uid > capped.items.last().uid)

        // Clear resets items & index
        val cleared = replaced.clear()
        assertTrue(cleared.isEmpty)
        assertEquals(0, cleared.totalRakats)
        assertEquals(0, cleared.currentIndex)
    }
}
