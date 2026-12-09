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
import platform.CoreMotion.CMAltimeter
import platform.CoreMotion.CMAuthorizationStatusDenied
import platform.CoreMotion.CMAuthorizationStatusRestricted
import platform.CoreMotion.CMMotionManager
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSThread
import platform.UIKit.UIDevice
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.math.PI

private const val IOS_REFERENCE_SEA_LEVEL_HPA = 1013.25f
private const val IOS_HPA_PER_METER = 0.12f

private fun isIosAltimeterPermitted(): Boolean {
    if (!CMAltimeter.isRelativeAltitudeAvailable()) return false
    val status = CMAltimeter.authorizationStatus()
    return status != CMAuthorizationStatusDenied && status != CMAuthorizationStatusRestricted
}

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
        val hasRawAccel = motionManager.accelerometerAvailable
        var altimeterActive = isIosAltimeterPermitted()
        var curPressureHpa: Float? = null
        val altimeter: CMAltimeter? = if (altimeterActive) CMAltimeter() else null

        fun currentCapabilities(): SensorCapabilities = SensorCapabilities(
            hasGravity = hasMotion || hasRawAccel,
            hasLinearAcceleration = hasMotion || hasRawAccel,
            hasGyroscope = hasMotion,
            hasRotationVector = hasMotion,
            hasProximity = proximityActive,
            hasLight = false,
            hasBarometer = altimeterActive,
        )

        fun currentHealth(): SensorHealthReport = SensorHealthReport(
            gravity = when {
                hasMotion -> SensorAvailabilityState.WORKING
                hasRawAccel -> SensorAvailabilityState.FALLBACK
                else -> SensorAvailabilityState.MISSING
            },
            linearAcceleration = when {
                hasMotion -> SensorAvailabilityState.WORKING
                hasRawAccel -> SensorAvailabilityState.FALLBACK
                else -> SensorAvailabilityState.MISSING
            },
            gyroscope = if (hasMotion) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
            rotationVector = if (hasMotion) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
            proximity = if (proximityActive) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
            light = SensorAvailabilityState.MISSING,
            barometer = if (altimeterActive) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
        )

        var capabilities = currentCapabilities()
        var health = currentHealth()

        var disposed = false
        if (altimeter != null) {
            altimeter.startRelativeAltitudeUpdatesToQueue(NSOperationQueue.mainQueue) { data, error ->
                if (disposed) return@startRelativeAltitudeUpdatesToQueue
                if (error != null) {
                    altimeterActive = false
                    curPressureHpa = null
                    capabilities = currentCapabilities()
                    health = currentHealth()
                    altimeter.stopRelativeAltitudeUpdates()
                    return@startRelativeAltitudeUpdatesToQueue
                }
                val altitudeMeters = data?.relativeAltitude?.doubleValue?.toFloat() ?: return@startRelativeAltitudeUpdatesToQueue
                // Decreasing altitude (descending into Sajda) raises synthetic hPa relative to 1013.25
                // to match SensorFusion's positive downward drop convention ((pressure - baseline) / 0.12f).
                curPressureHpa = IOS_REFERENCE_SEA_LEVEL_HPA - (altitudeMeters * IOS_HPA_PER_METER)
            }
        }

        if (hasMotion) {
            motionManager.deviceMotionUpdateInterval = 0.045 // ~22 Hz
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
                        pressureHpa = curPressureHpa,
                        proximityNear = near,
                        lightLux = null,
                        capabilities = capabilities,
                        timestampMs = currentTimeMillis(),
                        health = health,
                    )
                )
            }
        } else if (hasRawAccel) {
            var synthGravity = Vec3()
            var synthInit = false
            motionManager.accelerometerUpdateInterval = 0.045 // ~22 Hz
            motionManager.startAccelerometerUpdatesToQueue(NSOperationQueue.mainQueue) { accelData, _ ->
                if (disposed || accelData == null) return@startAccelerometerUpdatesToQueue
                val total = accelData.acceleration.useContents {
                    Vec3((-x * 9.81).toFloat(), (-y * 9.81).toFloat(), (-z * 9.81).toFloat())
                }
                synthGravity = if (!synthInit) {
                    synthInit = true
                    total
                } else {
                    Vec3(
                        synthGravity.x * 0.80f + total.x * 0.20f,
                        synthGravity.y * 0.80f + total.y * 0.20f,
                        synthGravity.z * 0.80f + total.z * 0.20f,
                    )
                }
                val lin = Vec3(
                    total.x - synthGravity.x,
                    total.y - synthGravity.y,
                    total.z - synthGravity.z,
                )
                val near = if (proximityActive && device.proximityMonitoringEnabled) {
                    device.proximityState
                } else {
                    null
                }
                latestOnSample(
                    SensorSnapshot(
                        gravity = synthGravity,
                        linearAccel = lin,
                        gyroscope = Vec3(),
                        rotationPitchDeg = null,
                        rotationRollDeg = null,
                        pressureHpa = curPressureHpa,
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
                    pressureHpa = curPressureHpa,
                    capabilities = capabilities,
                    timestampMs = currentTimeMillis(),
                    health = health,
                )
            )
        }

        onDispose {
            disposed = true
            motionManager.stopDeviceMotionUpdates()
            motionManager.stopAccelerometerUpdates()
            altimeter?.stopRelativeAltitudeUpdates()
            if (keepAliveWhenLocked) {
                IosProximityMonitor.release()
            }
        }
    }
}

actual fun updateLockScreenSensorStatus(title: String, detail: String, immediate: Boolean) = Unit

actual fun probeDeviceSensorHealth(): SensorHealthReport {
    val motionManager = CMMotionManager()
    val hasMotion = motionManager.deviceMotionAvailable
    val hasRawAccel = motionManager.accelerometerAvailable
    val hasProximity = IosProximityMonitor.probeAvailability()
    val hasBarometer = isIosAltimeterPermitted()
    return SensorHealthReport(
        gravity = when {
            hasMotion -> SensorAvailabilityState.WORKING
            hasRawAccel -> SensorAvailabilityState.FALLBACK
            else -> SensorAvailabilityState.MISSING
        },
        linearAcceleration = when {
            hasMotion -> SensorAvailabilityState.WORKING
            hasRawAccel -> SensorAvailabilityState.FALLBACK
            else -> SensorAvailabilityState.MISSING
        },
        gyroscope = if (hasMotion) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
        rotationVector = if (hasMotion) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
        proximity = if (hasProximity) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
        light = SensorAvailabilityState.MISSING,
        barometer = if (hasBarometer) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
    )
}
