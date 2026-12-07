package com.namazcounter.wear.haptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * User-selectable haptic feedback modes for Wear OS prayer tracking (W8 Settings).
 */
enum class WearHapticMode(val storageKey: String) {
    /** Silent throughout active prayer; subtle confirmation only after session stops/saves. */
    SILENT_AFTER_ONLY("silent_after_only"),

    /** One gentle pulse on each rakat completion, double pulse on reaching target. */
    SINGLE_PULSE("single_pulse"),

    /** N short pulses matching the completed rakat number (1..N), longer final pulse at target. */
    COUNT_PULSES("count_pulses"),

    /** Silent on intermediate rakats; double confirmation pulse only on reaching target rakat. */
    END_ONLY("end_only");

    fun next(): WearHapticMode {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }

    companion object {
        fun fromStorageKey(key: String?): WearHapticMode =
            entries.firstOrNull { it.storageKey == key } ?: SINGLE_PULSE
    }
}

/**
 * Deterministic haptic waveform engine for Wear OS.
 *
 * Timing arrays follow Android [VibrationEffect.createWaveform] format:
 * `[delayMs, onMs, offMs, onMs, ...]`. Empty array means silent (no vibration).
 */
object WearHapticEngine {

    private const val PULSE_SHORT_MS = 50L
    private const val PULSE_SINGLE_MS = 100L
    private const val PULSE_TARGET_TAIL_MS = 220L
    private const val GAP_FLUTTER_MS = 90L
    private const val GAP_COUNT_MS = 350L
    private const val MAX_COUNT_PULSES = 12

    /**
     * Computes the exact haptic waveform for a rakat completion event.
     * Returns an empty [LongArray] when the selected mode is silent for this event.
     */
    fun waveformForRakat(
        mode: WearHapticMode,
        completedRakats: Int,
        reachedTarget: Boolean,
    ): LongArray {
        val clampedCount = completedRakats.coerceIn(1, MAX_COUNT_PULSES)
        return when (mode) {
            WearHapticMode.SILENT_AFTER_ONLY -> LongArray(0)
            WearHapticMode.SINGLE_PULSE -> {
                if (reachedTarget) {
                    longArrayOf(0L, PULSE_SHORT_MS, GAP_FLUTTER_MS, PULSE_TARGET_TAIL_MS)
                } else {
                    longArrayOf(0L, PULSE_SINGLE_MS)
                }
            }
            WearHapticMode.COUNT_PULSES -> {
                // [0, on1, gap350, on2, gap350, ..., onN] -> length = 2 * N
                val timings = LongArray(clampedCount * 2)
                timings[0] = 0L
                for (i in 0 until clampedCount) {
                    val isLast = i == clampedCount - 1
                    timings[i * 2 + 1] = if (isLast && reachedTarget) {
                        PULSE_TARGET_TAIL_MS
                    } else {
                        PULSE_SHORT_MS
                    }
                    if (!isLast) {
                        timings[i * 2 + 2] = GAP_COUNT_MS
                    }
                }
                timings
            }
            WearHapticMode.END_ONLY -> {
                if (reachedTarget) {
                    longArrayOf(0L, PULSE_SHORT_MS, GAP_FLUTTER_MS, PULSE_TARGET_TAIL_MS)
                } else {
                    LongArray(0)
                }
            }
        }
    }

    /** Double-flutter warning when user stands up after 1 Sajda following Ruku. */
    fun missedSujoodWarningWaveform(): LongArray = longArrayOf(0L, 50L, 90L, 50L)

    /** 220 ms long buzz when a sensor gap freezes the counter. */
    fun gapAlertWaveform(): LongArray = longArrayOf(0L, 220L)

    /** 220 ms long buzz when advancing / completing a Taraweeh set. */
    fun taraweehSetWaveform(): LongArray = longArrayOf(0L, 220L)

    /** Crisp confirmation pulse on completing a calibration hold step. */
    fun calibrationAcceptWaveform(): LongArray = longArrayOf(0L, 45L)

    /** Double buzz when a calibration hold is rejected due to motion or < 20 deg separation. */
    fun calibrationRejectWaveform(): LongArray = longArrayOf(0L, 35L, 55L, 35L)

    /** Tactile confirmation when the 1.0s Stop hold completes. */
    fun stopConfirmWaveform(): LongArray = longArrayOf(0L, 75L)

    /** Subtle after-prayer save confirmation (used across all modes including SILENT_AFTER_ONLY). */
    fun savedConfirmWaveform(): LongArray = longArrayOf(0L, 40L, 60L, 85L)

    fun vibrateRakat(
        context: Context,
        mode: WearHapticMode,
        completedRakats: Int,
        reachedTarget: Boolean,
    ) {
        val pattern = waveformForRakat(mode, completedRakats, reachedTarget)
        if (pattern.isNotEmpty()) {
            vibratePattern(context, pattern)
        }
    }

    fun vibrateMissedSujoodWarning(
        context: Context,
        mode: WearHapticMode,
        warningEnabled: Boolean,
    ) {
        if (!warningEnabled || mode == WearHapticMode.SILENT_AFTER_ONLY) return
        vibratePattern(context, missedSujoodWarningWaveform())
    }

    fun vibrateGapAlert(context: Context, mode: WearHapticMode) {
        if (mode == WearHapticMode.SILENT_AFTER_ONLY) return
        vibratePattern(context, gapAlertWaveform())
    }

    fun vibrateTaraweehSet(context: Context, mode: WearHapticMode) {
        if (mode == WearHapticMode.SILENT_AFTER_ONLY) return
        vibratePattern(context, taraweehSetWaveform())
    }

    fun vibratePattern(context: Context, timings: LongArray) {
        if (timings.size < 2) return
        try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator == null || !vibrator.hasVibrator()) return
            val effect = if (timings.size == 2 && timings[0] == 0L) {
                VibrationEffect.createOneShot(timings[1], VibrationEffect.DEFAULT_AMPLITUDE)
            } else {
                VibrationEffect.createWaveform(timings, -1)
            }
            vibrator.vibrate(effect)
        } catch (_: Throwable) {
            // Gracefully ignore on devices/emulators without vibrator hardware
        }
    }
}
