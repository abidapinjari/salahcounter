package com.namazcounter.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.namazcounter.domain.SensorAvailabilityState
import com.namazcounter.domain.SensorCapabilities
import com.namazcounter.domain.SensorHealthReport
import com.namazcounter.domain.SensorSnapshot
import com.namazcounter.domain.Vec3
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreMotion.CMMotionManager
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIDevice
import kotlin.math.PI

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun SensorStreamEffect(
    enabled: Boolean,
    keepAliveWhenLocked: Boolean,
    sessionLabel: String,
    onSample: (SensorSnapshot) -> Unit,
) {
    val latestOnSample by rememberUpdatedState(onSample)

    DisposableEffect(enabled, keepAliveWhenLocked) {
        if (!enabled) return@DisposableEffect onDispose { }

        val motionManager = CMMotionManager()
        val device = UIDevice.currentDevice
        device.proximityMonitoringEnabled = true

        val hasMotion = motionManager.deviceMotionAvailable
        val capabilities = SensorCapabilities(
            hasGravity = hasMotion,
            hasLinearAcceleration = hasMotion,
            hasGyroscope = hasMotion,
            hasRotationVector = hasMotion,
            hasProximity = device.proximityMonitoringEnabled,
            hasLight = false,
            hasBarometer = false,
        )
        val health = SensorHealthReport.fromCapabilities(capabilities)

        var disposed = false
        if (hasMotion) {
            motionManager.deviceMotionUpdateInterval = 0.06 // ~16 Hz
            motionManager.startDeviceMotionUpdatesToQueue(NSOperationQueue.mainQueue) { motion, _ ->
                if (disposed || motion == null) return@startDeviceMotionUpdatesToQueue
                val g = motion.gravity.useContents {
                    // Convert Apple G units to m/s^2 aligned with Android sign convention
                    Vec3((-x * 9.81).toFloat(), (-y * 9.81).toFloat(), (-z * 9.81).toFloat())
                }
                val lin = motion.userAcceleration.useContents {
                    Vec3((x * 9.81).toFloat(), (y * 9.81).toFloat(), (z * 9.81).toFloat())
                }
                val gyro = motion.rotationRate.useContents {
                    Vec3(x.toFloat(), y.toFloat(), z.toFloat())
                }
                val pitchDeg = (motion.attitude.pitch * 180.0 / PI).toFloat()
                val rollDeg = (motion.attitude.roll * 180.0 / PI).toFloat()
                val near = if (device.proximityMonitoringEnabled) device.proximityState else null

                latestOnSample(
                    SensorSnapshot(
                        gravity = g,
                        linearAccel = lin,
                        gyroscope = gyro,
                        rotationPitchDeg = pitchDeg,
                        rotationRollDeg = rollDeg,
                        pressureHpa = null,
                        proximityNear = near,
                        lightLux = null,
                        capabilities = capabilities,
                        timestampMs = currentTimeMillis(),
                        health = health,
                    )
                )
            }
        } else {
            latestOnSample(
                SensorSnapshot(
                    gravity = Vec3(),
                    capabilities = capabilities,
                    timestampMs = currentTimeMillis(),
                    health = health,
                )
            )
        }

        onDispose {
            disposed = true
            motionManager.stopDeviceMotionUpdates()
            device.proximityMonitoringEnabled = false
        }
    }
}

actual fun updateLockScreenSensorStatus(title: String, detail: String) = Unit

actual fun probeDeviceSensorHealth(): SensorHealthReport {
    val motionManager = CMMotionManager()
    val hasMotion = motionManager.deviceMotionAvailable
    return SensorHealthReport(
        gravity = if (hasMotion) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
        linearAcceleration = if (hasMotion) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
        gyroscope = if (hasMotion) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
        rotationVector = if (hasMotion) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
        proximity = SensorAvailabilityState.WORKING,
        light = SensorAvailabilityState.MISSING,
        barometer = SensorAvailabilityState.MISSING,
    )
}
