package com.namazcounter.platform

/**
 * Cross-platform sensory feedback (haptics and audio tone) to confirm rakat tracking
 * when the worshipper is standing ~2m away and not looking at the screen.
 */
expect object PlatformFeedback {
    fun rakatCounted()
    fun prayerCompleted()
}
