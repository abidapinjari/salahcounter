package com.namazcounter.platform

import com.namazcounter.domain.Posture
import platform.AudioToolbox.AudioServicesPlaySystemSound
import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle
import platform.UIKit.UINotificationFeedbackGenerator
import platform.UIKit.UINotificationFeedbackType

actual object PlatformFeedback {
    actual fun postureTransition(posture: Posture) {
        try {
            val style = when (posture) {
                Posture.QIYAM -> UIImpactFeedbackStyle.UIImpactFeedbackStyleLight
                Posture.RUKU -> UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium
                Posture.SAJDA -> UIImpactFeedbackStyle.UIImpactFeedbackStyleHeavy
                Posture.JALSA -> UIImpactFeedbackStyle.UIImpactFeedbackStyleLight
                Posture.UNKNOWN -> return
            }
            val gen = UIImpactFeedbackGenerator(style)
            gen.prepare()
            gen.impactOccurred()
        } catch (_: Throwable) {}
    }

    actual fun calibrated() {
        try {
            val gen = UINotificationFeedbackGenerator()
            gen.prepare()
            gen.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeSuccess)
        } catch (_: Throwable) {}
    }

    actual fun rakatCounted() {
        try {
            val gen = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleHeavy)
            gen.prepare()
            gen.impactOccurred()
            AudioServicesPlaySystemSound(1057u)
        } catch (_: Throwable) {}
    }

    actual fun prayerCompleted() {
        try {
            val gen = UINotificationFeedbackGenerator()
            gen.prepare()
            gen.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeSuccess)
            AudioServicesPlaySystemSound(1025u)
        } catch (_: Throwable) {}
    }
}
