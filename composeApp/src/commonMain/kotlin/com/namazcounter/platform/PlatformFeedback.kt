package com.namazcounter.platform

import com.namazcounter.domain.Posture
import com.namazcounter.domain.TrackingMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Per-step tactile/audio feedback mode during active prayer (Ruku, each Sajda, counted Rakat).
 * Defaults to [VIBRATE] for Pocket & Prayer Mat modes and [OFF] for Camera mode until overridden.
 */
enum class StepFeedbackMode(val storageKey: String) {
    OFF("off"),
    VIBRATE("vibrate"),
    SOUND_AND_VIBRATE("sound_and_vibrate");

    val allowsHaptics: Boolean
        get() = this != OFF

    val allowsAudio: Boolean
        get() = this == SOUND_AND_VIBRATE

    companion object {
        fun fromStorageKey(key: String?): StepFeedbackMode? {
            val normalized = key?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull { it.storageKey == normalized }
        }
    }
}

/**
 * Persisted Step Feedback preference with per-mode defaults:
 * - Pocket & Prayer Mat: [StepFeedbackMode.VIBRATE]
 * - Camera: [StepFeedbackMode.OFF]
 */
object PhoneStepFeedbackPreferences {
    private const val PREF_STEP_FEEDBACK_MODE = "phone_step_feedback_mode_v1"

    private val _overrideMode = MutableStateFlow(loadOverride())
    val overrideMode: StateFlow<StepFeedbackMode?> = _overrideMode.asStateFlow()

    private fun loadOverride(): StepFeedbackMode? =
        StepFeedbackMode.fromStorageKey(AppPreferences.getString(PREF_STEP_FEEDBACK_MODE, ""))

    fun effectiveMode(trackingMode: TrackingMode): StepFeedbackMode {
        val explicit = _overrideMode.value
        if (explicit != null) return explicit
        return if (trackingMode.usesCamera) StepFeedbackMode.OFF else StepFeedbackMode.VIBRATE
    }

    /** Mode shown as selected in Settings (defaults to [StepFeedbackMode.VIBRATE] before user override). */
    fun displayMode(): StepFeedbackMode = _overrideMode.value ?: StepFeedbackMode.VIBRATE

    fun setMode(mode: StepFeedbackMode) {
        _overrideMode.value = mode
        AppPreferences.setString(PREF_STEP_FEEDBACK_MODE, mode.storageKey)
    }

    fun reloadFromStorage() {
        _overrideMode.value = loadOverride()
    }
}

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

    /** Distinct short (< 120 ms) step cue when Ruku is entered, governed by [PhoneStepFeedbackPreferences]. */
    fun stepRuku(trackingMode: TrackingMode)

    /** Distinct short (< 120 ms) step cue when Sajda is entered, governed by [PhoneStepFeedbackPreferences]. */
    fun stepSajda(trackingMode: TrackingMode)

    /** Distinct short (< 120 ms) step cue when a Rakat is counted, governed by [PhoneStepFeedbackPreferences]. */
    fun stepRakatCounted(trackingMode: TrackingMode)

    /** Crisp 2-tap haptic confirmation when sensor fusion finishes baseline calibration. */
    fun calibrated()

    /** Distinct short warning buzz when calibration validation fails and must restart from Stand. */
    fun calibrationRedo()

    /** Unmistakable double-pulse haptic + gentle chime when a full Rakat is completed. */
    fun rakatCounted()

    /** Celebratory long haptic + chime when the entire prayer target is reached. */
    fun prayerCompleted()
}
