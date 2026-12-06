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
import platform.Foundation.NSThread
import platform.UIKit.UIDevice
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.math.PI

/**
 * Balanced ref-counted controller for `UIDevice.currentDevice.proximityMonitoringEnabled`.
 * Enabled ONLY during Pocket / Prayer Mat sessions (`keepAliveWhenLocked == true`) — never
 * during Camera mode where proximity darkening would blank the live viewfinder.
 */
private object IosProximityMonitor {
    private val lock = PlatformLock()
    private var refCount = 0
    private var hardwareSupported: Boolean? = null

    fun acquire(): Boolean = lock.withLock {
        refCount += 1
        val device = UIDevice.currentDevice
        if (NSThread.isMainThread) {
            device.proximityMonitoringEnabled = true
            val supported = device.proximityMonitoringEnabled
            hardwareSupported = supported
            supported
        } else {
            dispatch_async(dispatch_get_main_queue()) {
                lock.withLock {
                    if (refCount > 0) {
                        UIDevice.currentDevice.proximityMonitoringEnabled = true
                        hardwareSupported = UIDevice.currentDevice.proximityMonitoringEnabled
                    }
                }
            }
            hardwareSupported ?: true
        }
    }

    fun release() = lock.withLock {
        if (refCount > 0) {
            refCount -= 1
        }
        val shouldDisable = refCount == 0
        if (shouldDisable) {
            if (NSThread.isMainThread) {
                UIDevice.currentDevice.proximityMonitoringEnabled = false
            } else {
                dispatch_async(dispatch_get_main_queue()) {
                    lock.withLock {
                        if (refCount == 0) {
                            UIDevice.currentDevice.proximityMonitoringEnabled = false
                        }
                    }
                }
            }
        }
    }

    fun probeAvailability(): Boolean = lock.withLock {
        hardwareSupported?.let { return@withLock it }
        val device = UIDevice.currentDevice
        if (refCount > 0) {
            val active = device.proximityMonitoringEnabled
            hardwareSupported = active
            return@withLock active
        }
        if (!NSThread.isMainThread) {
            // Avoid mutating UIKit UIDevice off the main thread; return conservative fallback
            return@withLock false
        }
        val previous = device.proximityMonitoringEnabled
        device.proximityMonitoringEnabled = true
        val supported = device.proximityMonitoringEnabled
        device.proximityMonitoringEnabled = previous
        hardwareSupported = supported
        supported
    }
}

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
        val proximityActive = if (keepAliveWhenLocked) {
            IosProximityMonitor.acquire()
        } else {
            false
        }

        val hasMotion = motionManager.deviceMotionAvailable
        val capabilities = SensorCapabilities(
            hasGravity = hasMotion,
            hasLinearAcceleration = hasMotion,
            hasGyroscope = hasMotion,
            hasRotationVector = hasMotion,
            hasProximity = proximityActive,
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
                    // Convert Apple G units to m/s^2 aligned with Android TYPE_GRAVITY sign convention
                    Vec3((-x * 9.81).toFloat(), (-y * 9.81).toFloat(), (-z * 9.81).toFloat())
                }
                val lin = motion.userAcceleration.useContents {
                    // Negate Apple userAcceleration to match Android TYPE_LINEAR_ACCELERATION
                    // and watchosSpike/NamazSpikeWatchApp.swift
                    Vec3((-x * 9.81).toFloat(), (-y * 9.81).toFloat(), (-z * 9.81).toFloat())
                }
                val gyro = motion.rotationRate.useContents {
                    Vec3(x.toFloat(), y.toFloat(), z.toFloat())
                }
                val pitchDeg = (motion.attitude.pitch * 180.0 / PI).toFloat()
                val rollDeg = (motion.attitude.roll * 180.0 / PI).toFloat()
                val near = if (proximityActive && device.proximityMonitoringEnabled) {
                    device.proximityState
                } else {
                    null
                }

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
            if (keepAliveWhenLocked) {
                IosProximityMonitor.release()
            }
        }
    }
}

actual fun updateLockScreenSensorStatus(title: String, detail: String) = Unit

actual fun probeDeviceSensorHealth(): SensorHealthReport {
    val motionManager = CMMotionManager()
    val hasMotion = motionManager.deviceMotionAvailable
    val hasProximity = IosProximityMonitor.probeAvailability()
    return SensorHealthReport(
        gravity = if (hasMotion) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
        linearAcceleration = if (hasMotion) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
        gyroscope = if (hasMotion) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
        rotationVector = if (hasMotion) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
        proximity = if (hasProximity) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
        light = SensorAvailabilityState.MISSING,
        barometer = SensorAvailabilityState.MISSING,
    )
}
