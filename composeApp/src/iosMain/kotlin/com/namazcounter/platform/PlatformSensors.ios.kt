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
import com.namazcounter.domain.fusion.ActivityState
import com.namazcounter.domain.fusion.CalibrationWizardProgress
import com.namazcounter.domain.fusion.FusionEngine
import com.namazcounter.domain.fusion.FusionEventType
import com.namazcounter.domain.fusion.FusionStatus
import com.namazcounter.domain.fusion.PrayerPhaseState
import com.namazcounter.domain.fusion.RawSensorEvent
import com.namazcounter.domain.fusion.RawSensorType
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreMotion.CMAltimeter
import platform.CoreMotion.CMAttitudeReferenceFrameXArbitraryZVertical
import platform.CoreMotion.CMAuthorizationStatusAuthorized
import platform.CoreMotion.CMAuthorizationStatusDenied
import platform.CoreMotion.CMAuthorizationStatusRestricted
import platform.CoreMotion.CMMotionManager
import platform.CoreMotion.CMPedometer
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSThread
import platform.UIKit.UIDevice
import platform.UIKit.UIDeviceProximityStateDidChangeNotification
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.concurrent.Volatile
import kotlin.math.PI

private fun iosSystemUptimeNanos(): Long =
    (NSProcessInfo.processInfo.systemUptime * 1_000_000_000.0).toLong()

private class IosStreamSharedState(
    initialProximityNear: Boolean?,
    initialAltimeterActive: Boolean,
) {
    @Volatile var disposed: Boolean = false
    @Volatile var curProximityNear: Boolean? = initialProximityNear
    @Volatile var curPressureHpa: Float? = null
    @Volatile var altimeterActive: Boolean = initialAltimeterActive
}

private const val IOS_REFERENCE_SEA_LEVEL_HPA = 1013.25f
private const val IOS_METERS_PER_HPA = 8.3f
private const val IOS_GRAVITY_MPS2 = 9.80665
private const val IOS_UI_THROTTLE_MS = 100L
private const val IOS_LEGACY_SNAPSHOT_INTERVAL_MS = 45L

private fun isIosAltimeterPermitted(): Boolean {
    if (!CMAltimeter.isRelativeAltitudeAvailable()) return false
    val status = CMAltimeter.authorizationStatus()
    return status != CMAuthorizationStatusDenied && status != CMAuthorizationStatusRestricted
}

private fun isIosPedometerPermitted(userOptedIn: Boolean): Boolean {
    if (!CMPedometer.isPedometerEventTrackingAvailable()) return false
    val status = CMPedometer.authorizationStatus()
    return status == CMAuthorizationStatusAuthorized ||
        (userOptedIn && status != CMAuthorizationStatusDenied && status != CMAuthorizationStatusRestricted)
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
    walkingGuardEnabled: Boolean,
    fusionHost: FusionPipelineHost?,
    onFusionStatus: ((FusionStatus) -> Unit)?,
    onWizardProgress: ((CalibrationWizardProgress) -> Unit)?,
    onWorkerDegraded: (() -> Unit)?,
    onSample: (SensorSnapshot) -> Unit,
) {
    val latestOnSample by rememberUpdatedState(onSample)
    val latestOnFusionStatus by rememberUpdatedState(onFusionStatus)
    val latestOnWizardProgress by rememberUpdatedState(onWizardProgress)
    val latestOnWorkerDegraded by rememberUpdatedState(onWorkerDegraded)

    DisposableEffect(enabled, keepAliveWhenLocked, walkingGuardEnabled, fusionHost) {
        if (!enabled) return@DisposableEffect onDispose { }

        val motionManager = CMMotionManager()
        val device = UIDevice.currentDevice
        val proximityActive = if (keepAliveWhenLocked) {
            IosProximityMonitor.acquire()
        } else {
            false
        }

        // Serial background queue for 50 Hz CoreMotion + Detection V3 fusion
        val sensorQueue = NSOperationQueue().apply {
            maxConcurrentOperationCount = 1
        }

        val hasMotion = motionManager.deviceMotionAvailable
        val hasRawAccel = motionManager.accelerometerAvailable
        val initialAltimeterActive = isIosAltimeterPermitted()
        val initialProximityNear = if (proximityActive && NSThread.isMainThread) {
            device.proximityState
        } else {
            null
        }
        val shared = IosStreamSharedState(
            initialProximityNear = initialProximityNear,
            initialAltimeterActive = initialAltimeterActive,
        )
        val altimeter: CMAltimeter? = if (initialAltimeterActive) CMAltimeter() else null
        val pedometer: CMPedometer? = if (isIosPedometerPermitted(walkingGuardEnabled)) CMPedometer() else null

        fun currentCapabilities(): SensorCapabilities = SensorCapabilities(
            hasGravity = hasMotion || hasRawAccel,
            hasLinearAcceleration = hasMotion || hasRawAccel,
            hasGyroscope = hasMotion,
            hasRotationVector = hasMotion,
            hasProximity = proximityActive,
            hasLight = false,
            hasBarometer = shared.altimeterActive,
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
            barometer = if (shared.altimeterActive) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
        )

        var capabilities = currentCapabilities()
        var health = currentHealth()

        // Reusable RawSensorEvent on serial sensorQueue (zero per-sample allocations)
        val rawEv = RawSensorEvent()
        var lastMotionNs = 0L
        var lastUiPostMs = Long.MIN_VALUE / 4
        var lastWizardPostMs = Long.MIN_VALUE / 4
        var lastLegacyPostMs = Long.MIN_VALUE / 4
        var lastPostedState = PrayerPhaseState.IDLE
        var lastPostedActivity = ActivityState.STILL
        var lastPostedGap = false
        var lastPostedWizardRef: CalibrationWizardProgress? = null

        var activeEngineForStep: FusionEngine? = null
        val reusableStepListener = FusionEngine.StepListener { output ->
            val engine = activeEngineForStep ?: return@StepListener
            val wizProg = engine.lastWizardProgress
            if (engine.activeWizard != null || wizProg !== lastPostedWizardRef) {
                if (wizProg != null) {
                    val nowMs = engine.lastFrameTimestampMs
                    val immediateWiz = wizProg.stepJustCompleted ||
                        wizProg.needsRedoStep != null ||
                        wizProg.completedProfile != null
                    if (immediateWiz || nowMs - lastWizardPostMs >= 80L) {
                        lastWizardPostMs = nowMs
                        lastPostedWizardRef = wizProg
                        dispatch_async(dispatch_get_main_queue()) {
                            if (!shared.disposed) latestOnWizardProgress?.invoke(wizProg)
                        }
                    }
                }
            }

            if (engine.activeWizard == null) {
                val nowMs = engine.lastFrameTimestampMs
                val actState = engine.activityGate.status.state
                val gapNow = output.eventType == FusionEventType.GAP_FROZEN
                val isDiscrete = output.eventType != FusionEventType.NONE ||
                    output.state != lastPostedState ||
                    actState != lastPostedActivity ||
                    gapNow != lastPostedGap
                if (isDiscrete || nowMs - lastUiPostMs >= IOS_UI_THROTTLE_MS) {
                    lastUiPostMs = nowMs
                    lastPostedState = output.state
                    lastPostedActivity = actState
                    lastPostedGap = gapNow
                    val snap = engine.snapshotStatus()
                    val hostRef = fusionHost
                    dispatch_async(dispatch_get_main_queue()) {
                        if (!shared.disposed && (hostRef == null || snap.sessionGeneration == hostRef.currentSessionGeneration())) {
                            latestOnFusionStatus?.invoke(snap)
                        }
                    }
                }
            }
        }

        var rateWindowStartNs = 0L
        var rateEventCount = 0

        fun dispatchFusionEvent(
            type: RawSensorType,
            v0: Float,
            v1: Float,
            v2: Float,
            v3: Float,
            tsNs: Long,
        ) {
            rawEv.set(type, v0, v1, v2, v3, tsNs, 3)
            if (PhoneDebugRecorder.isRecording) {
                PhoneDebugRecorder.recordRawEvent(rawEv)
            }
            val host = fusionHost ?: return
            if (rateWindowStartNs == 0L) {
                rateWindowStartNs = tsNs
            }
            rateEventCount += 1
            val elapsedNs = tsNs - rateWindowStartNs
            if (elapsedNs >= 1_000_000_000L) {
                val rate = ((rateEventCount * 1_000_000_000L) / elapsedNs.coerceAtLeast(1L)).toInt()
                host.updateSensorEventsPerSec(rate)
                rateWindowStartNs = tsNs
                rateEventCount = 0
            }
            try {
                host.withEngine { engine ->
                    activeEngineForStep = engine
                    try {
                        engine.onRawEvent(rawEv, reusableStepListener)
                    } finally {
                        activeEngineForStep = null
                    }
                }
            } catch (t: Throwable) {
                val logFirst = host.markWorkerDegradedAndRecover()
                if (logFirst && PhoneDebugRecorder.isDebugBuild) {
                    println("NamazFusionWorker(iOS) recovered from error: ${t.message}")
                }
                dispatch_async(dispatch_get_main_queue()) {
                    if (!shared.disposed) latestOnWorkerDegraded?.invoke()
                }
            }
        }

        // Observe proximity changes on Main thread so sensorQueue never touches UIKit off-main
        val proxObserver = if (proximityActive) {
            NSNotificationCenter.defaultCenter.addObserverForName(
                name = UIDeviceProximityStateDidChangeNotification,
                `object` = device,
                queue = NSOperationQueue.mainQueue,
            ) { _ ->
                if (shared.disposed) return@addObserverForName
                val near = device.proximityState
                shared.curProximityNear = near
                sensorQueue.addOperationWithBlock {
                    if (shared.disposed) return@addOperationWithBlock
                    val tsNs = if (lastMotionNs > 0L) lastMotionNs else iosSystemUptimeNanos()
                    dispatchFusionEvent(
                        RawSensorType.PROXIMITY,
                        if (near) 0f else RawSensorEvent.DEFAULT_FAR_CM,
                        if (near) RawSensorEvent.NEAR_FLAG else RawSensorEvent.FAR_FLAG,
                        0f,
                        0f,
                        tsNs,
                    )
                }
            }
        } else {
            null
        }

        if (altimeter != null) {
            altimeter.startRelativeAltitudeUpdatesToQueue(sensorQueue) { data, error ->
                if (shared.disposed) return@startRelativeAltitudeUpdatesToQueue
                if (error != null) {
                    shared.altimeterActive = false
                    shared.curPressureHpa = null
                    capabilities = currentCapabilities()
                    health = currentHealth()
                    altimeter.stopRelativeAltitudeUpdates()
                    return@startRelativeAltitudeUpdatesToQueue
                }
                val altitudeMeters = data?.relativeAltitude?.doubleValue?.toFloat() ?: return@startRelativeAltitudeUpdatesToQueue
                val hpa = IOS_REFERENCE_SEA_LEVEL_HPA - (altitudeMeters / IOS_METERS_PER_HPA)
                shared.curPressureHpa = hpa
                val tsNs = ((data.timestamp) * 1_000_000_000.0).toLong().takeIf { it > 0L }
                    ?: lastMotionNs.takeIf { it > 0L }
                    ?: iosSystemUptimeNanos()
                dispatchFusionEvent(RawSensorType.PRESSURE, hpa, 0f, 0f, 0f, tsNs)
            }
        }

        // Optional CMPedometer step events (only if already authorized or user opted in)
        if (pedometer != null) {
            pedometer.startPedometerEventUpdatesWithHandler { pedEvent, error ->
                if (shared.disposed || error != null || pedEvent == null) return@startPedometerEventUpdatesWithHandler
                // CMPedometerEventPause = 0, CMPedometerEventResume = 1 in CoreMotion CMPedometerEventType
                if (pedEvent.type.value == 1L) {
                    sensorQueue.addOperationWithBlock {
                        if (shared.disposed) return@addOperationWithBlock
                        val tsNs = lastMotionNs.takeIf { it > 0L } ?: iosSystemUptimeNanos()
                        dispatchFusionEvent(RawSensorType.STEP, 1f, 0f, 0f, 0f, tsNs)
                    }
                }
            }
        }

        if (hasMotion) {
            motionManager.deviceMotionUpdateInterval = 0.02 // 50 Hz
            motionManager.startDeviceMotionUpdatesUsingReferenceFrame(
                referenceFrame = CMAttitudeReferenceFrameXArbitraryZVertical,
                toQueue = sensorQueue,
            ) { motion, _ ->
                if (shared.disposed || motion == null) return@startDeviceMotionUpdatesUsingReferenceFrame
                val tsNs = (motion.timestamp * 1_000_000_000.0).toLong()
                lastMotionNs = tsNs
                val tsMs = tsNs / 1_000_000L

                val gx: Float
                val gy: Float
                val gz: Float
                motion.gravity.useContents {
                    gx = (-x * IOS_GRAVITY_MPS2).toFloat()
                    gy = (-y * IOS_GRAVITY_MPS2).toFloat()
                    gz = (-z * IOS_GRAVITY_MPS2).toFloat()
                }
                val lx: Float
                val ly: Float
                val lz: Float
                motion.userAcceleration.useContents {
                    lx = (-x * IOS_GRAVITY_MPS2).toFloat()
                    ly = (-y * IOS_GRAVITY_MPS2).toFloat()
                    lz = (-z * IOS_GRAVITY_MPS2).toFloat()
                }
                val wx: Float
                val wy: Float
                val wz: Float
                motion.rotationRate.useContents {
                    wx = x.toFloat()
                    wy = y.toFloat()
                    wz = z.toFloat()
                }
                val qx: Float
                val qy: Float
                val qz: Float
                val qw: Float
                motion.attitude.quaternion.useContents {
                    qx = x.toFloat()
                    qy = y.toFloat()
                    qz = z.toFloat()
                    qw = w.toFloat()
                }

                // Feed Detection V3 pipeline at full 50 Hz: push non-clock motion channels BEFORE
                // GAME_ROTATION_VECTOR so the aligned frame uses fresh current-timestamp samples.
                dispatchFusionEvent(RawSensorType.GRAVITY, gx, gy, gz, 0f, tsNs)
                dispatchFusionEvent(RawSensorType.LINEAR_ACCEL, lx, ly, lz, 0f, tsNs)
                dispatchFusionEvent(RawSensorType.ACCEL, gx + lx, gy + ly, gz + lz, 0f, tsNs)
                dispatchFusionEvent(RawSensorType.GYRO, wx, wy, wz, 0f, tsNs)
                dispatchFusionEvent(RawSensorType.GAME_ROTATION_VECTOR, qx, qy, qz, qw, tsNs)

                // Derive legacy SensorSnapshot at ~22 Hz for LEGACY / CameraContextGuard / debug UI
                if (tsMs - lastLegacyPostMs >= IOS_LEGACY_SNAPSHOT_INTERVAL_MS) {
                    lastLegacyPostMs = tsMs
                    val pitchDeg = (motion.attitude.pitch * 180.0 / PI).toFloat()
                    val rollDeg = (motion.attitude.roll * 180.0 / PI).toFloat()
                    val snap = SensorSnapshot(
                        gravity = Vec3(gx, gy, gz),
                        linearAccel = Vec3(lx, ly, lz),
                        gyroscope = Vec3(wx, wy, wz),
                        rotationPitchDeg = pitchDeg,
                        rotationRollDeg = rollDeg,
                        pressureHpa = shared.curPressureHpa,
                        proximityNear = shared.curProximityNear,
                        lightLux = null,
                        capabilities = capabilities,
                        timestampMs = tsMs,
                        health = health,
                    )
                    dispatch_async(dispatch_get_main_queue()) {
                        if (!shared.disposed) latestOnSample(snap)
                    }
                }
            }
        } else if (hasRawAccel) {
            var synthGravity = Vec3()
            var synthInit = false
            motionManager.accelerometerUpdateInterval = 0.02 // 50 Hz
            motionManager.startAccelerometerUpdatesToQueue(sensorQueue) { accelData, _ ->
                if (shared.disposed || accelData == null) return@startAccelerometerUpdatesToQueue
                val tsNs = (accelData.timestamp * 1_000_000_000.0).toLong()
                lastMotionNs = tsNs
                val tsMs = tsNs / 1_000_000L

                val total = accelData.acceleration.useContents {
                    Vec3((-x * IOS_GRAVITY_MPS2).toFloat(), (-y * IOS_GRAVITY_MPS2).toFloat(), (-z * IOS_GRAVITY_MPS2).toFloat())
                }
                synthGravity = if (!synthInit) {
                    synthInit = true
                    total
                } else {
                    Vec3(
                        synthGravity.x * 0.975f + total.x * 0.025f,
                        synthGravity.y * 0.975f + total.y * 0.025f,
                        synthGravity.z * 0.975f + total.z * 0.025f,
                    )
                }
                val lin = Vec3(
                    total.x - synthGravity.x,
                    total.y - synthGravity.y,
                    total.z - synthGravity.z,
                )
                dispatchFusionEvent(RawSensorType.ACCEL, total.x, total.y, total.z, 0f, tsNs)

                if (tsMs - lastLegacyPostMs >= IOS_LEGACY_SNAPSHOT_INTERVAL_MS) {
                    lastLegacyPostMs = tsMs
                    val snap = SensorSnapshot(
                        gravity = synthGravity,
                        linearAccel = lin,
                        gyroscope = Vec3(),
                        rotationPitchDeg = null,
                        rotationRollDeg = null,
                        pressureHpa = shared.curPressureHpa,
                        proximityNear = shared.curProximityNear,
                        lightLux = null,
                        capabilities = capabilities,
                        timestampMs = tsMs,
                        health = health,
                    )
                    dispatch_async(dispatch_get_main_queue()) {
                        if (!shared.disposed) latestOnSample(snap)
                    }
                }
            }
        } else {
            val snap = SensorSnapshot(
                gravity = Vec3(),
                pressureHpa = shared.curPressureHpa,
                capabilities = capabilities,
                timestampMs = iosSystemUptimeNanos() / 1_000_000L,
                health = health,
            )
            latestOnSample(snap)
        }

        onDispose {
            shared.disposed = true
            motionManager.stopDeviceMotionUpdates()
            motionManager.stopAccelerometerUpdates()
            altimeter?.stopRelativeAltitudeUpdates()
            pedometer?.stopPedometerEventUpdates()
            sensorQueue.cancelAllOperations()
            if (proxObserver != null) {
                NSNotificationCenter.defaultCenter.removeObserver(proxObserver)
            }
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
