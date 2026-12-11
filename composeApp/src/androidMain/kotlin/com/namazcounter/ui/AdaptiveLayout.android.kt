package com.namazcounter.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * Observes Android's native hardware hinge angle sensor (API 30+ [Sensor.TYPE_HINGE_ANGLE])
 * to detect half-opened Tabletop and Book postures on Galaxy Z Fold/Flip, Pixel Fold,
 * and OnePlus Open without adding external windowing library dependencies.
 */
@Composable
actual fun rememberDeviceFoldInfo(): DeviceFoldInfo {
    val context = LocalContext.current
    var foldInfo by remember { mutableStateOf(DeviceFoldInfo()) }

    DisposableEffect(context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return@DisposableEffect onDispose { }
        }
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val hingeSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)
        if (sensorManager == null || hingeSensor == null) {
            return@DisposableEffect onDispose { }
        }

        foldInfo = foldInfo.copy(hasHardwareHinge = true)
        var lastHalfOpened = false
        var lastAngle = Float.NaN

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val angle = event.values.firstOrNull() ?: return
                if (!angle.isFinite()) return
                val halfOpened = isHingeAngleHalfOpened(angle, lastHalfOpened)
                val angleMovedEnough = lastAngle.isNaN() || kotlin.math.abs(angle - lastAngle) >= 4f
                if (halfOpened != lastHalfOpened || angleMovedEnough) {
                    lastHalfOpened = halfOpened
                    lastAngle = angle
                    foldInfo = DeviceFoldInfo(
                        isHalfOpened = halfOpened,
                        hingeAngleDeg = angle,
                        hasHardwareHinge = true,
                    )
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        val registered = try {
            sensorManager.registerListener(listener, hingeSensor, SensorManager.SENSOR_DELAY_UI)
        } catch (_: Throwable) {
            false
        }

        onDispose {
            if (registered) {
                try {
                    sensorManager.unregisterListener(listener)
                } catch (_: Throwable) { }
            }
        }
    }

    return foldInfo
}
