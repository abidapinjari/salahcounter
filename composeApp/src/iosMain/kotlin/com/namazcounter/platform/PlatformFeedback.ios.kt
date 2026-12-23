package com.namazcounter.platform

import com.namazcounter.domain.Posture
import com.namazcounter.domain.TrackingMode
import platform.AudioToolbox.AudioServicesPlaySystemSound
import platform.Foundation.NSThread
import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle
import platform.UIKit.UINotificationFeedbackGenerator
import platform.UIKit.UINotificationFeedbackType
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

actual object PlatformFeedback {
    private inline fun runOnMain(crossinline block: () -> Unit) {
        if (NSThread.isMainThread()) {
            block()
        } else {
            dispatch_async(dispatch_get_main_queue()) {
                block()
            }
        }
    }

    actual fun postureTransition(posture: Posture) {
        if (!PhoneFeedbackPreferences.current().allowsHaptics) return
        val style = when (posture) {
            Posture.QIYAM -> UIImpactFeedbackStyle.UIImpactFeedbackStyleLight
            Posture.RUKU -> UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium
            Posture.SAJDA -> UIImpactFeedbackStyle.UIImpactFeedbackStyleHeavy
            Posture.JALSA -> UIImpactFeedbackStyle.UIImpactFeedbackStyleLight
            Posture.UNKNOWN -> return
        }
        runOnMain {
            try {
                val gen = UIImpactFeedbackGenerator(style)
                gen.prepare()
                gen.impactOccurred()
            } catch (_: Throwable) {}
        }
    }

    actual fun stepRuku(trackingMode: TrackingMode) {
        val stepMode = PhoneStepFeedbackPreferences.effectiveMode(trackingMode)
        if (stepMode == StepFeedbackMode.OFF) return
        val globalMode = PhoneFeedbackPreferences.current()
        runOnMain {
            try {
                if (stepMode.allowsHaptics && globalMode.allowsHaptics) {
                    val gen = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium)
                    gen.prepare()
                    gen.impactOccurred()
                }
                if (stepMode.allowsAudio && globalMode.allowsAudio) {
                    AudioServicesPlaySystemSound(1104u)
                }
            } catch (_: Throwable) {}
        }
    }

    actual fun stepSajda(trackingMode: TrackingMode) {
        val stepMode = PhoneStepFeedbackPreferences.effectiveMode(trackingMode)
        if (stepMode == StepFeedbackMode.OFF) return
        val globalMode = PhoneFeedbackPreferences.current()
        runOnMain {
            try {
                if (stepMode.allowsHaptics && globalMode.allowsHaptics) {
                    val gen = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleHeavy)
                    gen.prepare()
                    gen.impactOccurred()
                }
                if (stepMode.allowsAudio && globalMode.allowsAudio) {
                    AudioServicesPlaySystemSound(1105u)
                }
            } catch (_: Throwable) {}
        }
    }

    actual fun stepRakatCounted(trackingMode: TrackingMode) {
        val stepMode = PhoneStepFeedbackPreferences.effectiveMode(trackingMode)
        if (stepMode == StepFeedbackMode.OFF) return
        val globalMode = PhoneFeedbackPreferences.current()
        runOnMain {
            try {
                if (stepMode.allowsHaptics && globalMode.allowsHaptics) {
                    val gen = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleRigid)
                    gen.prepare()
                    gen.impactOccurred()
                }
                if (stepMode.allowsAudio && globalMode.allowsAudio) {
                    AudioServicesPlaySystemSound(1057u)
                }
            } catch (_: Throwable) {}
        }
    }

    actual fun calibrated() {
        if (!PhoneFeedbackPreferences.current().allowsHaptics) return
        runOnMain {
            try {
                val gen = UINotificationFeedbackGenerator()
                gen.prepare()
                gen.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeSuccess)
            } catch (_: Throwable) {}
        }
    }

    actual fun calibrationRedo() {
        if (!PhoneFeedbackPreferences.current().allowsHaptics) return
        runOnMain {
            try {
                val gen = UINotificationFeedbackGenerator()
                gen.prepare()
                gen.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeError)
            } catch (_: Throwable) {}
        }
    }

    actual fun rakatCounted() {
        val mode = PhoneFeedbackPreferences.current()
        if (!mode.allowsHaptics && !mode.allowsAudio) return
        runOnMain {
            try {
                if (mode.allowsHaptics) {
                    val gen = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleHeavy)
                    gen.prepare()
                    gen.impactOccurred()
                }
                if (mode.allowsAudio) {
                    AudioServicesPlaySystemSound(1057u)
                }
            } catch (_: Throwable) {}
        }
    }

    actual fun prayerCompleted() {
        val mode = PhoneFeedbackPreferences.current()
        if (!mode.allowsHaptics && !mode.allowsAudio) return
        runOnMain {
            try {
                if (mode.allowsHaptics) {
                    val gen = UINotificationFeedbackGenerator()
                    gen.prepare()
                    gen.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeSuccess)
                }
                if (mode.allowsAudio) {
                    AudioServicesPlaySystemSound(1025u)
                }
            } catch (_: Throwable) {}
        }
    }
}
