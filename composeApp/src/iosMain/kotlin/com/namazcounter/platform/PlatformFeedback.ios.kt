package com.namazcounter.platform

import com.namazcounter.domain.Posture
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
