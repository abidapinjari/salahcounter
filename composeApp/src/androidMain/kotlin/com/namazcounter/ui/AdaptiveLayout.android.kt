package com.namazcounter.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

private tailrec fun Context.findDisplayRotation(): Int? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        try {
            return display.rotation
        } catch (_: Throwable) { }
    }
    return when (this) {
        is ContextWrapper -> baseContext.findDisplayRotation()
        else -> null
    }
}

private fun resolveDisplayRotation(context: Context): Int {
    context.findDisplayRotation()?.let { return it }
    val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    return dm?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
}

private fun resolvePhysicalSmallestWidthDp(
    context: Context,
    configuration: Configuration,
): Float {
    val density = context.resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val bounds = try {
            wm?.maximumWindowMetrics?.bounds
        } catch (_: Throwable) {
            null
        }
        if (bounds != null) {
            val minPx = minOf(bounds.width(), bounds.height())
            if (minPx > 0) {
                return minPx / density
            }
        }
    }
    if (configuration.smallestScreenWidthDp > 0) {
        return configuration.smallestScreenWidthDp.toFloat()
    }
    val dm = context.resources.displayMetrics
    val minPx = minOf(dm.widthPixels, dm.heightPixels)
    return if (minPx > 0) minPx / density else 0f
}

/**
 * Determines whether the physical hinge currently runs horizontally across the display.
 * - Book-style foldables (including passport-aspect Pixel Fold where natural ROTATION_0 is
 *   841x701dp with a vertical hinge): vertical at ROTATION_0/180 (BOOK), horizontal at ROTATION_90/270 (TABLETOP).
 * - Clamshell foldables (physical display smallest width < 600dp, e.g. Galaxy Z Flip / Razr):
 *   horizontal at ROTATION_0/180 (TABLETOP), vertical at ROTATION_90/270.
 * Uses [WindowManager.getMaximumWindowMetrics] on API 30+ so narrow multi-window split-screen
 * on a book-style foldable never misclassifies the hardware display as a clamshell.
 */
private fun resolveAndroidHingeOrientationIsHorizontal(
    context: Context,
    configuration: Configuration,
): Boolean {
    val rotation = resolveDisplayRotation(context)
    val isRotatedQuarterTurn = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
    val physicalSmallestWidthDp = resolvePhysicalSmallestWidthDp(context, configuration)
    val isClamshell = physicalSmallestWidthDp > 0f && physicalSmallestWidthDp < 600f
    return if (isClamshell) {
        !isRotatedQuarterTurn
    } else {
        isRotatedQuarterTurn
    }
}

/**
 * Observes Android's native hardware hinge angle sensor (API 30+ [Sensor.TYPE_HINGE_ANGLE])
 * to detect half-opened Tabletop and Book postures on Galaxy Z Fold/Flip, Pixel Fold,
 * and OnePlus Open without adding external windowing library dependencies.
 */
@Composable
actual fun rememberDeviceFoldInfo(): DeviceFoldInfo {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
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

    return if (foldInfo.hasHardwareHinge) {
        foldInfo.copy(
            hingeOrientationIsHorizontal = resolveAndroidHingeOrientationIsHorizontal(context, configuration)
        )
    } else {
        foldInfo
    }
}
