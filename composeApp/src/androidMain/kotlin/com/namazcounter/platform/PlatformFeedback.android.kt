package com.namazcounter.platform

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.namazcounter.domain.Posture
import com.namazcounter.domain.TrackingMode

/**
 * Android haptic & gentle audio feedback implementation.
 * Honors [PhoneFeedbackPreferences] (`VIBRATE_AND_CHIME`, `VIBRATE_ONLY`, `SILENT`) and
 * per-step [PhoneStepFeedbackPreferences] (`OFF`, `VIBRATE`, `SOUND_AND_VIBRATE`).
 */
actual object PlatformFeedback {
    private var vibrator: Vibrator? = null
    private var toneGenerator: ToneGenerator? = null

    fun init(context: Context) {
        val appContext = context.applicationContext
        PhoneFeedbackPreferences.reloadFromStorage()
        PhoneStepFeedbackPreferences.reloadFromStorage()
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        try {
            toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
        } catch (_: Throwable) {}
    }

    actual fun postureTransition(posture: Posture) {
        val mode = PhoneFeedbackPreferences.current()
        if (!mode.allowsHaptics) return
        when (posture) {
            Posture.QIYAM -> vibrateOneShot(durationMs = 30L, amplitude = 85)
            Posture.RUKU -> vibrateOneShot(durationMs = 45L, amplitude = 115)
            Posture.SAJDA -> vibrateOneShot(durationMs = 65L, amplitude = 150)
            Posture.JALSA -> vibrateOneShot(durationMs = 35L, amplitude = 100)
            Posture.UNKNOWN -> Unit
        }
    }

    actual fun stepRuku(trackingMode: TrackingMode) {
        val stepMode = PhoneStepFeedbackPreferences.effectiveMode(trackingMode)
        if (stepMode == StepFeedbackMode.OFF) return
        val globalMode = PhoneFeedbackPreferences.current()
        if (stepMode.allowsHaptics && globalMode.allowsHaptics) {
            // Distinct crisp 45 ms pulse (< 120 ms)
            vibrateOneShot(durationMs = 45L, amplitude = 135)
        }
        if (stepMode.allowsAudio && globalMode.allowsAudio) {
            try {
                toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 70)
            } catch (_: Throwable) {}
        }
    }

    actual fun stepSajda(trackingMode: TrackingMode) {
        val stepMode = PhoneStepFeedbackPreferences.effectiveMode(trackingMode)
        if (stepMode == StepFeedbackMode.OFF) return
        val globalMode = PhoneFeedbackPreferences.current()
        if (stepMode.allowsHaptics && globalMode.allowsHaptics) {
            // Distinct 75 ms deeper pulse (< 120 ms)
            vibrateOneShot(durationMs = 75L, amplitude = 175)
        }
        if (stepMode.allowsAudio && globalMode.allowsAudio) {
            try {
                toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 85)
            } catch (_: Throwable) {}
        }
    }

    actual fun stepRakatCounted(trackingMode: TrackingMode) {
        val stepMode = PhoneStepFeedbackPreferences.effectiveMode(trackingMode)
        if (stepMode == StepFeedbackMode.OFF) return
        val globalMode = PhoneFeedbackPreferences.current()
        if (stepMode.allowsHaptics && globalMode.allowsHaptics) {
            // Crisp double tap totaling 110 ms (< 120 ms)
            vibrateWaveform(
                timings = longArrayOf(0L, 40L, 30L, 40L),
                amplitudes = intArrayOf(0, 190, 0, 225),
            )
        }
        if (stepMode.allowsAudio && globalMode.allowsAudio) {
            try {
                toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 110)
            } catch (_: Throwable) {}
        }
    }

    actual fun calibrated() {
        val mode = PhoneFeedbackPreferences.current()
        if (!mode.allowsHaptics) return
        vibrateWaveform(
            timings = longArrayOf(0L, 45L, 65L, 45L),
            amplitudes = intArrayOf(0, 120, 0, 140),
        )
    }

    actual fun calibrationRedo() {
        val mode = PhoneFeedbackPreferences.current()
        if (!mode.allowsHaptics) return
        vibrateWaveform(
            timings = longArrayOf(0L, 140L, 60L, 140L, 60L, 140L),
            amplitudes = intArrayOf(0, 220, 0, 220, 0, 220),
        )
    }

    actual fun rakatCounted() {
        val mode = PhoneFeedbackPreferences.current()
        if (mode.allowsHaptics) {
            vibrateWaveform(
                timings = longArrayOf(0L, 95L, 75L, 130L),
                amplitudes = intArrayOf(0, 180, 0, 235),
            )
        }
        if (mode.allowsAudio) {
            try {
                toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 160)
            } catch (_: Throwable) {}
        }
    }

    actual fun prayerCompleted() {
        val mode = PhoneFeedbackPreferences.current()
        if (mode.allowsHaptics) {
            vibrateWaveform(
                timings = longArrayOf(0L, 120L, 80L, 120L, 80L, 260L),
                amplitudes = intArrayOf(0, 190, 0, 210, 0, 255),
            )
        }
        if (mode.allowsAudio) {
            try {
                toneGenerator?.startTone(ToneGenerator.TONE_PROP_ACK, 320)
            } catch (_: Throwable) {}
        }
    }

    private fun vibrateOneShot(durationMs: Long, amplitude: Int) {
        val v = vibrator ?: return
        try {
            if (!v.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val safeAmp = if (v.hasAmplitudeControl()) {
                    amplitude.coerceIn(1, 255)
                } else {
                    VibrationEffect.DEFAULT_AMPLITUDE
                }
                val effect = VibrationEffect.createOneShot(durationMs, safeAmp)
                vibrateWithAttributes(v, effect)
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(durationMs)
            }
        } catch (_: Throwable) {}
    }

    private fun vibrateWaveform(timings: LongArray, amplitudes: IntArray) {
        val v = vibrator ?: return
        try {
            if (!v.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = if (v.hasAmplitudeControl()) {
                    VibrationEffect.createWaveform(timings, amplitudes, -1)
                } else {
                    VibrationEffect.createWaveform(timings, -1)
                }
                vibrateWithAttributes(v, effect)
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(timings, -1)
            }
        } catch (_: Throwable) {}
    }

    private fun vibrateWithAttributes(v: Vibrator, effect: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attrs = VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_NOTIFICATION)
                .build()
            v.vibrate(effect, attrs)
        } else {
            v.vibrate(effect)
        }
    }
}
