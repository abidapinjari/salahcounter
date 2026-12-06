package com.namazcounter.domain

import com.namazcounter.platform.AppPreferences
import com.namazcounter.platform.PlatformLock

/**
 * Privacy-preserving, 100% offline in-app review eligibility tracker.
 *
 * Eligibility rules (compliant with both Apple App Store and Google Play review guidelines):
 * - Prompts only after the user has saved at least [MIN_COMPLETED_SESSIONS] completed prayer sessions
 *   AND the current saved session reached its target rakat count (natural calm completion moment).
 * - Enforces a minimum [COOLDOWN_MS] (90-day) cooldown between automatic prompts.
 * - Stores only two local preference values (completed session count + last prompt epoch ms).
 */
object InAppReviewTracker {
    private const val PREF_COMPLETED_SESSIONS = "review_completed_sessions_v1"
    private const val PREF_LAST_PROMPT_MS = "review_last_prompt_ms_v1"

    const val MIN_COMPLETED_SESSIONS: Int = 3
    const val COOLDOWN_MS: Long = 90L * 24L * 60L * 60L * 1000L

    private val lock = PlatformLock()

    /**
     * Records a completed saved prayer session and returns `true` if the host platform should
     * request an in-app review right now (automatically marking the prompt timestamp so we never
     * prompt twice within [COOLDOWN_MS]).
     */
    fun recordCompletedSession(
        reachedTarget: Boolean,
        nowMs: Long,
        isUncertain: Boolean = false,
        missedSujoodWarnings: Int = 0,
    ): Boolean = lock.withLock {
        val nextCount = readCompletedCountLocked() + 1
        AppPreferences.setString(PREF_COMPLETED_SESSIONS, nextCount.toString())

        if (!reachedTarget) return@withLock false
        if (isUncertain || missedSujoodWarnings > 0) return@withLock false
        if (!isEligibleLocked(nextCount, nowMs)) return@withLock false

        AppPreferences.setString(PREF_LAST_PROMPT_MS, nowMs.toString())
        true
    }

    /**
     * Pure read-only check of whether an automatic review prompt would currently be allowed.
     */
    fun shouldRequestReview(nowMs: Long): Boolean = lock.withLock {
        isEligibleLocked(readCompletedCountLocked(), nowMs)
    }

    fun completedSessionCount(): Int = lock.withLock { readCompletedCountLocked() }

    fun lastPromptTimestampMs(): Long = lock.withLock { readLastPromptMsLocked() }

    fun markPrompted(nowMs: Long) = lock.withLock {
        AppPreferences.setString(PREF_LAST_PROMPT_MS, nowMs.toString())
    }

    fun reset() = lock.withLock {
        AppPreferences.setString(PREF_COMPLETED_SESSIONS, "0")
        AppPreferences.setString(PREF_LAST_PROMPT_MS, "0")
    }

    private fun isEligibleLocked(completedCount: Int, nowMs: Long): Boolean {
        if (completedCount < MIN_COMPLETED_SESSIONS) return false
        val lastPrompt = readLastPromptMsLocked()
        if (lastPrompt <= 0L) return true
        return (nowMs - lastPrompt) >= COOLDOWN_MS
    }

    private fun readCompletedCountLocked(): Int =
        AppPreferences.getString(PREF_COMPLETED_SESSIONS, "0").toIntOrNull()?.coerceAtLeast(0) ?: 0

    private fun readLastPromptMsLocked(): Long =
        AppPreferences.getString(PREF_LAST_PROMPT_MS, "0").toLongOrNull()?.coerceAtLeast(0L) ?: 0L
}
