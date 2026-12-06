package com.namazcounter.platform

import com.namazcounter.domain.Posture
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * User-configurable feedback profile for Phone sessions (Pocket, Prayer Mat, Camera).
 * Default is [VIBRATE_AND_CHIME]; worshippers praying in congregation can select
 * [VIBRATE_ONLY] or [SILENT] from Settings.
 */
enum class FeedbackMode(val storageKey: String) {
    VIBRATE_AND_CHIME("vibrate_and_chime"),
    VIBRATE_ONLY("vibrate_only"),
    SILENT("silent");

    val allowsHaptics: Boolean
        get() = this != SILENT

    val allowsAudio: Boolean
        get() = this == VIBRATE_AND_CHIME

    companion object {
        fun fromStorageKey(key: String?): FeedbackMode {
            val normalized = key?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.storageKey == normalized } ?: VIBRATE_AND_CHIME
        }
    }
}

/**
 * Persisted Phone feedback preference shared by Android and iOS [PlatformFeedback] actuals.
 */
object PhoneFeedbackPreferences {
    private const val PREF_FEEDBACK_MODE = "phone_feedback_mode"

    private val _mode = MutableStateFlow(loadInitial())
    val mode: StateFlow<FeedbackMode> = _mode.asStateFlow()

    private fun loadInitial(): FeedbackMode =
        FeedbackMode.fromStorageKey(AppPreferences.getString(PREF_FEEDBACK_MODE, FeedbackMode.VIBRATE_AND_CHIME.storageKey))

    fun current(): FeedbackMode = _mode.value

    fun setMode(newMode: FeedbackMode) {
        _mode.value = newMode
        AppPreferences.setString(PREF_FEEDBACK_MODE, newMode.storageKey)
    }

    fun reloadFromStorage() {
        _mode.value = loadInitial()
    }
}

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
