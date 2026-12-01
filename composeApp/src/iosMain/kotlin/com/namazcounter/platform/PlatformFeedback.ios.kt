package com.namazcounter.platform

import platform.AudioToolbox.AudioServicesPlaySystemSound
import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle
import platform.UIKit.UINotificationFeedbackGenerator
import platform.UIKit.UINotificationFeedbackType

actual object PlatformFeedback {
    actual fun rakatCounted() {
        try {
            val gen = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium)
            gen.impactOccurred()
            AudioServicesPlaySystemSound(1057u)
        } catch (_: Throwable) {}
    }

    actual fun prayerCompleted() {
        try {
            val gen = UINotificationFeedbackGenerator()
            gen.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeSuccess)
            AudioServicesPlaySystemSound(1025u)
        } catch (_: Throwable) {}
    }
}
