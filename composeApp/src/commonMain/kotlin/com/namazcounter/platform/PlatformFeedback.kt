package com.namazcounter.platform

import com.namazcounter.domain.Posture

/**
 * Cross-platform sensory feedback (haptics and gentle audio tone) to confirm
 * posture transitions, sensor calibration, and rakat completions — even when
 * the phone is locked inside a pocket or placed on the prayer mat.
 */
expect object PlatformFeedback {
    /** Distinct subtle haptic pulse when a confirmed prayer posture is entered (silent, no audio). */
    fun postureTransition(posture: Posture)

    /** Crisp 2-tap haptic confirmation when sensor fusion finishes baseline calibration. */
    fun calibrated()

    /** Unmistakable double-pulse haptic + gentle chime when a full Rakat is completed. */
    fun rakatCounted()

    /** Celebratory triple-pulse haptic + chime when the entire prayer target is reached. */
    fun prayerCompleted()
}
