package com.namazcounter.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NotificationCoalescerTest {

    @Test
    fun coalescesRapidUpdatesAndPostsImmediateMilestonesWithoutDelay() {
        val coalescer = NotificationUpdateCoalescer(minIntervalMs = 250L)

        // First notification posts immediately
        val d1 = coalescer.submit("Fajr • 0/2", "Calibrating", nowMs = 1_000L, immediate = false)
        assertEquals(NotificationUpdateCoalescer.Action.POST_NOW, d1.action)
        assertEquals(0L, d1.delayMs)

        // Update 80ms later is deferred for remaining 170ms
        val d2 = coalescer.submit("Fajr • 0/2", "Stale update", nowMs = 1_080L, immediate = false)
        assertEquals(NotificationUpdateCoalescer.Action.SCHEDULE_DELAYED, d2.action)
        assertEquals(170L, d2.delayMs)

        // Another update 40ms later replaces the pending payload
        val d3 = coalescer.submit("Fajr • 0/2", "Latest update", nowMs = 1_120L, immediate = false)
        assertEquals(NotificationUpdateCoalescer.Action.SCHEDULE_DELAYED, d3.action)
        assertEquals(130L, d3.delayMs)

        // Draining after debounce window returns only the latest coalesced payload
        val drained = coalescer.drainPending(nowMs = 1_260L)
        assertEquals("Fajr • 0/2" to "Latest update", drained)
        assertNull(coalescer.drainPending(nowMs = 1_300L))

        // Critical milestone (RakatCompleted / calibration) bypasses debounce immediately and clears pending
        val d4 = coalescer.submit("Fajr • 0/2", "Queued", nowMs = 1_300L, immediate = false)
        assertEquals(NotificationUpdateCoalescer.Action.SCHEDULE_DELAYED, d4.action)

        val d5 = coalescer.submit("Fajr • 1/2", "Rakat 1 completed", nowMs = 1_320L, immediate = true)
        assertEquals(NotificationUpdateCoalescer.Action.POST_NOW, d5.action)
        assertNull(coalescer.drainPending(nowMs = 1_600L))
    }
}
