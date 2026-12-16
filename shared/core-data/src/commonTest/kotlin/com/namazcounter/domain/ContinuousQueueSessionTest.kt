package com.namazcounter.domain

import com.namazcounter.platform.currentLocalClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ContinuousQueueSessionTest {

    @Test
    fun setPrayerTransitionsContinuouslyToNextQueuedPrayerWithoutDroppingSessionLifecycle() {
        val sunnah4 = Prayers.all.first { it.id == "sunnah_4" }
        val dhuhr = Prayers.all.first { it.id == "dhuhr_fard" }
        val sunnah2 = Prayers.all.first { it.id == "sunnah_2" }

        val session = PrayerSession(sunnah4)
        session.adjust(+4)
        assertEquals(4, session.state.value.counter.completed)
        assertEquals(4, session.state.value.counter.target)
        assertTrue(session.state.value.counter.completed >= session.state.value.counter.target)

        // Advance continuously to Dhuhr 4
        session.setPrayer(dhuhr)
        assertEquals("dhuhr_fard", session.state.value.prayer.id)
        assertEquals(0, session.state.value.counter.completed)
        assertEquals(4, session.state.value.counter.target)
        assertFalse(session.state.value.paused)

        // Simulate progress and advance to Sunnah 2
        session.adjust(+4)
        session.setPrayer(sunnah2)
        assertEquals("sunnah_2", session.state.value.prayer.id)
        assertEquals(0, session.state.value.counter.completed)
        assertEquals(2, session.state.value.counter.target)
        assertFalse(session.state.value.counter.completed >= session.state.value.counter.target)
    }

    @Test
    fun currentLocalClockReturnsValidOfflineLocalTimeAndDayBounds() {
        val clock = currentLocalClock()
        assertTrue(clock.hour24 in 0..23, "hour24=${clock.hour24}")
        assertTrue(clock.minute in 0..59, "minute=${clock.minute}")
        assertTrue(clock.dayOfWeekIso in 1..7, "dayOfWeekIso=${clock.dayOfWeekIso}")
        assertTrue(clock.formattedTime.isNotBlank(), "formattedTime should not be blank")
    }
}
