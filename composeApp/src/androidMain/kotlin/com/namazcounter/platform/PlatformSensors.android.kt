package com.namazcounter.platform

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.namazcounter.domain.SensorHealthReport
import com.namazcounter.domain.SensorSnapshot
import java.util.concurrent.atomic.AtomicBoolean

@Composable
actual fun SensorStreamEffect(
    enabled: Boolean,
    keepAliveWhenLocked: Boolean,
    sessionLabel: String,
    onSample: (SensorSnapshot) -> Unit,
) {
    val context = LocalContext.current
    val latestOnSample by rememberUpdatedState(onSample)
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    LaunchedEffect(enabled, keepAliveWhenLocked, sessionLabel) {
        if (enabled && keepAliveWhenLocked) {
            val title = if (sessionLabel.isNotBlank()) {
                "Namaz Counter • $sessionLabel"
            } else {
                "Namaz Counter • Sensor Tracking"
            }
            AndroidSensorServiceBus.updateNotification(
                title = title,
                detail = "Sensors active while screen is locked",
            )
        }
    }

    DisposableEffect(enabled, keepAliveWhenLocked, context) {
        if (!enabled) return@DisposableEffect onDispose { }

        AndroidSensorServiceBus.init(context)
        val active = AtomicBoolean(true)

        // Dispatch onto Main Looper (which stays awake under PARTIAL_WAKE_LOCK even when screen is off)
        // so all shared classifier, session, debug log, and Compose state mutations remain race-free.
        val mainThreadCallback: (SensorSnapshot) -> Unit = { snapshot ->
            if (active.get()) {
                mainHandler.post {
                    if (active.get()) {
                        latestOnSample(snapshot)
                    }
                }
            }
        }

        if (keepAliveWhenLocked) {
            AndroidSensorServiceBus.addListener(mainThreadCallback)
            val title = if (sessionLabel.isNotBlank()) {
                "Namaz Counter • $sessionLabel"
            } else {
                "Namaz Counter • Sensor Tracking"
            }
            val started = AndroidSensorServiceBus.startService(
                context = context,
                title = title,
                detail = "Sensors active while screen is locked",
            )
            val fallbackEngine = if (!started) {
                AndroidMultiSensorEngine(context.applicationContext, mainThreadCallback).apply { start() }
            } else {
                null
            }
            onDispose {
                active.set(false)
                AndroidSensorServiceBus.removeListener(mainThreadCallback)
                fallbackEngine?.stop()
                AndroidSensorServiceBus.stopService(context)
            }
        } else {
            val engine = AndroidMultiSensorEngine(context.applicationContext, mainThreadCallback)
            engine.start()
            onDispose {
                active.set(false)
                engine.stop()
            }
        }
    }
}

actual fun updateLockScreenSensorStatus(title: String, detail: String) {
    AndroidSensorServiceBus.updateNotification(title, detail)
}

actual fun probeDeviceSensorHealth(): SensorHealthReport =
    AndroidSensorServiceBus.probeHealth()
