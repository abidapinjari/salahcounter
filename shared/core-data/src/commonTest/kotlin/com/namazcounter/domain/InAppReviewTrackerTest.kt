package com.namazcounter.domain

import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InAppReviewTrackerTest {
    private val baseTimeMs = 1_770_000_000_000L

    @BeforeTest
    fun setUp() {
        InAppReviewTracker.reset()
    }

    @Test
    fun promptsOnlyOnThirdCompletedTargetSessionAndRespectsCooldown() {
        assertFalse(InAppReviewTracker.shouldRequestReview(baseTimeMs))

        // Sessions 1 and 2 do not trigger automatic review prompt
        assertFalse(InAppReviewTracker.recordCompletedSession(reachedTarget = true, nowMs = baseTimeMs))
        assertFalse(InAppReviewTracker.recordCompletedSession(reachedTarget = true, nowMs = baseTimeMs + 10_000L))
        assertEquals(2, InAppReviewTracker.completedSessionCount())

        // Session 3 reaches target -> triggers review prompt once
        val promptTime = baseTimeMs + 20_000L
        assertTrue(InAppReviewTracker.recordCompletedSession(reachedTarget = true, nowMs = promptTime))
        assertEquals(3, InAppReviewTracker.completedSessionCount())
        assertEquals(promptTime, InAppReviewTracker.lastPromptTimestampMs())

        // Subsequent session inside 90-day cooldown does not re-prompt
        assertFalse(
            InAppReviewTracker.recordCompletedSession(
                reachedTarget = true,
                nowMs = promptTime + InAppReviewTracker.COOLDOWN_MS - 1_000L,
            ),
        )

        // Session after 90-day cooldown is eligible again
        val afterCooldown = promptTime + InAppReviewTracker.COOLDOWN_MS + 1_000L
        assertTrue(InAppReviewTracker.shouldRequestReview(afterCooldown))
        assertTrue(InAppReviewTracker.recordCompletedSession(reachedTarget = true, nowMs = afterCooldown))
    }

    @Test
    fun incompleteSessionDoesNotTriggerAutomaticPrompt() {
        InAppReviewTracker.recordCompletedSession(reachedTarget = true, nowMs = baseTimeMs)
        InAppReviewTracker.recordCompletedSession(reachedTarget = true, nowMs = baseTimeMs + 5_000L)

        // 3rd session did not reach target -> counts toward history but waits for a target completion
        assertFalse(InAppReviewTracker.recordCompletedSession(reachedTarget = false, nowMs = baseTimeMs + 10_000L))
        assertEquals(3, InAppReviewTracker.completedSessionCount())
        assertEquals(0L, InAppReviewTracker.lastPromptTimestampMs())

        // Next completed target session prompts cleanly
        assertTrue(InAppReviewTracker.recordCompletedSession(reachedTarget = true, nowMs = baseTimeMs + 20_000L))
    }

    @Test
    fun uncertainAndMissedSujoodSessionsDoNotTriggerAutomaticPrompt() {
        InAppReviewTracker.recordCompletedSession(reachedTarget = true, nowMs = baseTimeMs)
        InAppReviewTracker.recordCompletedSession(reachedTarget = true, nowMs = baseTimeMs + 5_000L)

        assertFalse(
            InAppReviewTracker.recordCompletedSession(
                reachedTarget = true,
                nowMs = baseTimeMs + 10_000L,
                isUncertain = true,
            ),
        )
        assertFalse(
            InAppReviewTracker.recordCompletedSession(
                reachedTarget = true,
                nowMs = baseTimeMs + 15_000L,
                missedSujoodWarnings = 1,
            ),
        )
        assertEquals(0L, InAppReviewTracker.lastPromptTimestampMs())
        assertTrue(
            InAppReviewTracker.recordCompletedSession(
                reachedTarget = true,
                nowMs = baseTimeMs + 20_000L,
                isUncertain = false,
                missedSujoodWarnings = 0,
            ),
        )
    }
}
