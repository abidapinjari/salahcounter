package com.namazcounter.platform

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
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
import com.namazcounter.shared.R
import com.namazcounter.ui.AppLocale
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs

/**
 * Lock-free single-producer / single-consumer (SPSC) ring buffer of pre-allocated [RawSensorEvent]
 * slots bridging the Android sensor callback thread to the V3 fusion consumer worker thread with
 * zero per-event heap allocations.
 *
 * Units: delegates to [RawSensorEvent] (`ns`, SI sensor units).
 * Frame: device hardware sensor frame.
 */
internal class RawSensorEventRingBuffer(
    capacityPowerOfTwo: Int = 1024,
) {
    init {
        require(capacityPowerOfTwo > 0 && (capacityPowerOfTwo and (capacityPowerOfTwo - 1)) == 0) {
            "capacityPowerOfTwo must be a power of 2"
        }
    }

    private val mask: Long = (capacityPowerOfTwo - 1).toLong()
    private val capacity: Long = capacityPowerOfTwo.toLong()
    private val slots: Array<RawSensorEvent> = Array(capacityPowerOfTwo) { RawSensorEvent() }
    private val head = AtomicLong(0L)
    private val tail = AtomicLong(0L)

    /** Producer-only write (never blocks; drops newest on extreme saturation). */
    fun offer(
        type: RawSensorType,
        v0: Float,
        v1: Float,
        v2: Float,
        v3: Float,
        timestampNanos: Long,
        accuracy: Int,
    ): Boolean {
        val t = tail.get()
        val h = head.get()
        if (t - h >= capacity) return false
        val slot = slots[(t and mask).toInt()]
        slot.set(type, v0, v1, v2, v3, timestampNanos, accuracy)
        tail.set(t + 1L)
        return true
    }

    /** Consumer-only drain invoking [onEvent] for each queued slot without allocations. */
    inline fun drain(onEvent: (RawSensorEvent) -> Unit): Int {
        var h = head.get()
        val t = tail.get()
        var count = 0
        while (h < t) {
            onEvent(slots[(h and mask).toInt()])
            h += 1L
            count += 1
        }
        if (count > 0) {
            head.set(h)
        }
        return count
    }

    fun clear() {
        val t = tail.get()
        head.set(t)
    }
}

/**
 * Callback sink invoked from the V3 fusion consumer worker thread when a throttled UI status
 * snapshot (~10 Hz) or immediate discrete prayer / calibration event is ready.
 */
internal interface FusionResultSink {
    fun onFusionStatus(status: FusionStatus)
    fun onWizardProgress(progress: CalibrationWizardProgress)
    fun onWorkerDegraded() {}
}

/**
 * Shared Android multi-sensor engine managing all motion, orientation, proximity, light,
 * barometer, optional opt-in `STEP_DETECTOR`, and one-shot `SIGNIFICANT_MOTION` sensors.
 *
 * - Motion sensors run at `20_000 us` (50 Hz, safely below Android 12+'s 200 Hz cap so zero
 *   `HIGH_SAMPLING_RATE_SENSORS` permission is required) with `maxReportLatencyUs = 100_000`
 *   batching ONLY when the screen is off.
 * - Preserves monotonic `SensorEvent.timestamp` aligned against `SystemClock.elapsedRealtimeNanos()`
 *   (never using wall-clock time for detection timing).
 * - Delivers unthrottled raw events through a lock-free SPSC [RawSensorEventRingBuffer] to a
 *   dedicated consumer worker thread running [FusionEngine], posting only throttled (~10 Hz) UI
 *   snapshots and immediate discrete prayer events onto the caller's callback.
 * - Also continues deriving legacy [SensorSnapshot] + [SensorHealthReport] + 1.5 s accelerometer
 *   stall fallback so `LEGACY` mode and `CameraContextGuard` remain 100% functional.
 *
 * Units: timestamps in `ns`/`ms`, accel in `m/s²`, gyro in `rad/s`, pressure in `hPa`, light in `lux`.
 * Frame: Android device sensor frame -> V3 world/body fusion pipeline.
 */
internal class AndroidMultiSensorEngine(
    private val context: Context,
    private val onSnapshot: (SensorSnapshot) -> Unit,
    private val fusionHostProvider: () -> FusionPipelineHost? = { null },
    private val fusionSinkProvider: () -> FusionResultSink? = { null },
    private val walkingGuardProvider: () -> Boolean = { false },
) {
    private val appContext = context.applicationContext
    private val sensorManager =
        appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val ringBuffer = RawSensorEventRingBuffer(1024)
    private val drainScheduled = AtomicBoolean(false)

    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null
    private var consumerThread: HandlerThread? = null
    private var consumerHandler: Handler? = null
    private var listener: SensorEventListener? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var sigMotionSensorRef: Sensor? = null
    private var sigMotionTriggerListener: TriggerEventListener? = null
    private var stepSensorRef: Sensor? = null
    @Volatile private var stepSensorRegistered = false
    @Volatile private var screenOffBatching = false
    @Volatile private var running = false

    // Monotonic timestamp alignment offset for rogue OEMs whose SensorEvent.timestamp is not elapsedRealtimeNanos
    private var tsOffsetInitialized = false
    private var tsOffsetNs = 0L

    // Consumer-thread throttling state for ~10 Hz UI telemetry + immediate discrete events
    private var lastUiPostMs: Long = Long.MIN_VALUE / 4
    private var lastPostedState: PrayerPhaseState = PrayerPhaseState.IDLE
    private var lastPostedActivity: ActivityState = ActivityState.STILL
    private var lastPostedGap: Boolean = false
    private var lastWizardPostMs: Long = Long.MIN_VALUE / 4
    private var lastPostedWizardRef: CalibrationWizardProgress? = null

    private fun alignEventTimestampNanos(rawEventTsNs: Long): Long {
        if (!tsOffsetInitialized) {
            val nowElapsedNs = SystemClock.elapsedRealtimeNanos()
            tsOffsetNs = if (abs(rawEventTsNs - nowElapsedNs) > 10_000_000_000L) {
                nowElapsedNs - rawEventTsNs
            } else {
                0L
            }
            tsOffsetInitialized = true
        }
        return rawEventTsNs + tsOffsetNs
    }

    private fun hasActivityRecognitionGrant(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACTIVITY_RECOGNITION,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun isScreenOffNow(): Boolean {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return !pm.isInteractive
    }

    /** Dynamically updates optional STEP_DETECTOR registration when user toggles Walking guard. */
    fun refreshWalkingGuardRegistration() {
        val h = sensorHandler ?: return
        h.post {
            if (!running) return@post
            val sm = sensorManager ?: return@post
            val l = listener ?: return@post
            val stepSensor = stepSensorRef ?: return@post
            val shouldRegister = walkingGuardProvider() && hasActivityRecognitionGrant()
            if (shouldRegister && !stepSensorRegistered) {
                try {
                    sm.registerListener(l, stepSensor, SensorManager.SENSOR_DELAY_NORMAL, 0, h)
                    stepSensorRegistered = true
                } catch (_: Throwable) {
                }
            } else if (!shouldRegister && stepSensorRegistered) {
                try {
                    sm.unregisterListener(l, stepSensor)
                } catch (_: Throwable) {
                }
                stepSensorRegistered = false
            }
        }
    }

    fun start() {
        if (running) return
        val sm = sensorManager ?: run {
            onSnapshot(
                SensorSnapshot(
                    gravity = Vec3(),
                    capabilities = SensorCapabilities(),
                    timestampMs = SystemClock.elapsedRealtime(),
                    health = SensorHealthReport(),
                )
            )
            return
        }
        running = true
        tsOffsetInitialized = false
        tsOffsetNs = 0L
        ringBuffer.clear()
        drainScheduled.set(false)
        lastUiPostMs = Long.MIN_VALUE / 4
        lastPostedState = PrayerPhaseState.IDLE
        lastPostedActivity = ActivityState.STILL
        lastPostedGap = false
        lastWizardPostMs = Long.MIN_VALUE / 4
        lastPostedWizardRef = null

        val sThread = HandlerThread("NamazSensorProducer").apply { start() }
        val sHandler = Handler(sThread.looper)
        sensorThread = sThread
        sensorHandler = sHandler

        val cThread = HandlerThread("NamazFusionConsumer").apply { start() }
        val cHandler = Handler(cThread.looper)
        consumerThread = cThread
        consumerHandler = cHandler

        val gravitySensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
        val accelSensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val linAccelSensor = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        val gyroSensor = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val gameRotSensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        val rotSensor = gameRotSensor ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val pressureSensor = sm.getDefaultSensor(Sensor.TYPE_PRESSURE)
        val proximitySensor = sm.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        val lightSensor = sm.getDefaultSensor(Sensor.TYPE_LIGHT)
        val stepSensor = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        val sigMotionSensor = sm.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
        stepSensorRef = stepSensor
        sigMotionSensorRef = sigMotionSensor

        val capabilities = SensorCapabilities(
            hasGravity = gravitySensor != null || accelSensor != null,
            hasLinearAcceleration = linAccelSensor != null || accelSensor != null,
            hasGyroscope = gyroSensor != null,
            hasRotationVector = rotSensor != null,
            hasProximity = proximitySensor != null,
            hasLight = lightSensor != null,
            hasBarometer = pressureSensor != null,
        )

        val proxThresholdCm = proximitySensor?.maximumRange?.coerceAtMost(5.0f) ?: 5.0f
        val startedAtMs = SystemClock.elapsedRealtime()

        var curGravity = Vec3()
        var synthGravityInitialized = false
        var curLinAccel = Vec3()
        var curGyro = Vec3()
        var curPitchDeg: Float? = null
        var curRollDeg: Float? = null
        var curPressure: Float? = null
        var curProximityNear: Boolean? = null
        var curLightLux: Float? = null

        var seenGravity = false
        var seenAccel = false
        var seenLinAccel = false
        var seenGyro = false
        var seenRot = false
        var seenPressure = false
        var seenProx = false
        var seenLight = false
        var accelRegistered = false

        val rotMatrix = FloatArray(9)
        val orientationAngles = FloatArray(3)
        var lastEmitMs = 0L

        var activeEngineForStep: FusionEngine? = null
        var activeSinkForStep: FusionResultSink? = null
        val reusableStepListener = FusionEngine.StepListener { output ->
            val engine = activeEngineForStep ?: return@StepListener
            val sink = activeSinkForStep ?: return@StepListener
            val activeWizardProg = engine.lastWizardProgress
            if (engine.activeWizard != null || activeWizardProg !== lastPostedWizardRef) {
                if (activeWizardProg != null) {
                    val nowMs = engine.lastFrameTimestampMs
                    val immediateWizard = activeWizardProg.stepJustCompleted ||
                        activeWizardProg.needsRedoStep != null ||
                        activeWizardProg.completedProfile != null
                    if (immediateWizard || nowMs - lastWizardPostMs >= 80L) {
                        lastWizardPostMs = nowMs
                        lastPostedWizardRef = activeWizardProg
                        sink.onWizardProgress(activeWizardProg)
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
                if (isDiscrete || nowMs - lastUiPostMs >= UI_STATUS_THROTTLE_MS) {
                    lastUiPostMs = nowMs
                    lastPostedState = output.state
                    lastPostedActivity = actState
                    lastPostedGap = gapNow
                    sink.onFusionStatus(engine.snapshotStatus())
                }
            }
        }

        var rateWindowStartNs = 0L
        var rateEventCount = 0

        val drainRunnable = Runnable {
            drainScheduled.set(false)
            if (!running) return@Runnable
            val host = fusionHostProvider()
            val sink = fusionSinkProvider()
            val recording = PhoneDebugRecorder.isRecording

            if (host == null && !recording) {
                ringBuffer.drain { }
                return@Runnable
            }

            if (host != null) {
                try {
                    host.withEngine { engine ->
                        activeEngineForStep = engine
                        activeSinkForStep = sink
                        try {
                            val drained = ringBuffer.drain { ev ->
                                if (recording) {
                                    PhoneDebugRecorder.recordRawEvent(ev)
                                }
                                engine.onRawEvent(ev, reusableStepListener)
                            }
                            if (drained > 0) {
                                val nowNs = SystemClock.elapsedRealtimeNanos()
                                if (rateWindowStartNs == 0L) {
                                    rateWindowStartNs = nowNs
                                }
                                rateEventCount += drained
                                val elapsedNs = nowNs - rateWindowStartNs
                                if (elapsedNs >= 1_000_000_000L) {
                                    val rate = ((rateEventCount * 1_000_000_000L) / elapsedNs.coerceAtLeast(1L)).toInt()
                                    host.updateSensorEventsPerSec(rate)
                                    rateWindowStartNs = nowNs
                                    rateEventCount = 0
                                }
                            }
                        } finally {
                            activeEngineForStep = null
                            activeSinkForStep = null
                        }
                    }
                } catch (t: Throwable) {
                    val logFirst = host.markWorkerDegradedAndRecover()
                    if (logFirst && PhoneDebugRecorder.isDebugBuild) {
                        android.util.Log.e("NamazFusionWorker", "Recovered from sensor worker error", t)
                    }
                    sink?.onWorkerDegraded()
                }
            } else {
                ringBuffer.drain { ev ->
                    if (recording) {
                        PhoneDebugRecorder.recordRawEvent(ev)
                    }
                }
            }
        }

        fun scheduleConsumerDrain() {
            if (drainScheduled.compareAndSet(false, true)) {
                consumerHandler?.post(drainRunnable)
            }
        }

        fun buildHealth(nowMs: Long): SensorHealthReport {
            val motionElapsed = nowMs - startedAtMs
            val motionStale = motionElapsed >= 2500L
            val envStale = motionElapsed >= 4000L

            val gravityState = when {
                gravitySensor != null && seenGravity -> SensorAvailabilityState.WORKING
                accelSensor != null && seenAccel -> SensorAvailabilityState.FALLBACK
                gravitySensor == null && accelSensor == null -> SensorAvailabilityState.MISSING
                motionStale -> SensorAvailabilityState.NOT_REPORTING
                gravitySensor != null -> SensorAvailabilityState.WORKING
                else -> SensorAvailabilityState.FALLBACK
            }

            val linAccelState = when {
                linAccelSensor != null && seenLinAccel -> SensorAvailabilityState.WORKING
                accelSensor != null && seenAccel -> SensorAvailabilityState.FALLBACK
                linAccelSensor == null && accelSensor == null -> SensorAvailabilityState.MISSING
                motionStale -> SensorAvailabilityState.NOT_REPORTING
                linAccelSensor != null -> SensorAvailabilityState.WORKING
                else -> SensorAvailabilityState.FALLBACK
            }

            fun simpleState(sensor: Sensor?, seen: Boolean, stale: Boolean): SensorAvailabilityState = when {
                sensor == null -> SensorAvailabilityState.MISSING
                seen -> SensorAvailabilityState.WORKING
                stale -> SensorAvailabilityState.NOT_REPORTING
                else -> SensorAvailabilityState.WORKING
            }

            return SensorHealthReport(
                gravity = gravityState,
                linearAcceleration = linAccelState,
                gyroscope = simpleState(gyroSensor, seenGyro, motionStale),
                rotationVector = simpleState(rotSensor, seenRot, motionStale),
                proximity = simpleState(proximitySensor, seenProx, envStale),
                light = simpleState(lightSensor, seenLight, envStale),
                barometer = simpleState(pressureSensor, seenPressure, envStale),
            )
        }

        fun emitSnapshot(nowMs: Long, force: Boolean = false) {
            if (!running) return
            if (!force && nowMs - lastEmitMs < 45L) return
            lastEmitMs = nowMs
            val snapshot = SensorSnapshot(
                gravity = curGravity,
                linearAccel = curLinAccel,
                gyroscope = curGyro,
                rotationPitchDeg = curPitchDeg,
                rotationRollDeg = curRollDeg,
                pressureHpa = curPressure,
                proximityNear = curProximityNear,
                lightLux = curLightLux,
                capabilities = capabilities,
                timestampMs = nowMs,
                health = buildHealth(nowMs),
            )
            onSnapshot(snapshot)
        }

        val sensorListener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
                if (!running || sensor == null) return
                val rawType = mapAndroidTypeToRaw(sensor.type) ?: return
                consumerHandler?.post {
                    if (!running) return@post
                    fusionHostProvider()?.withEngine { engine ->
                        engine.frameAligner.onAccuracyChanged(rawType, accuracy)
                    }
                }
            }

            override fun onSensorChanged(event: SensorEvent) {
                if (!running) return
                val alignedNs = alignEventTimestampNanos(event.timestamp)
                val nowMs = alignedNs / 1_000_000L
                val acc = event.accuracy
                var immediateSnapshot = false

                when (event.sensor.type) {
                    Sensor.TYPE_GRAVITY -> {
                        seenGravity = true
                        val gx = event.values[0]
                        val gy = event.values[1]
                        val gz = event.values[2]
                        curGravity = Vec3(gx, gy, gz)
                        ringBuffer.offer(RawSensorType.GRAVITY, gx, gy, gz, 0f, alignedNs, acc)
                    }
                    Sensor.TYPE_ACCELEROMETER -> {
                        seenAccel = true
                        val ax = event.values[0]
                        val ay = event.values[1]
                        val az = event.values[2]
                        ringBuffer.offer(RawSensorType.ACCEL, ax, ay, az, 0f, alignedNs, acc)
                        if (gravitySensor == null || !seenGravity) {
                            curGravity = if (!synthGravityInitialized) {
                                synthGravityInitialized = true
                                Vec3(ax, ay, az)
                            } else {
                                Vec3(
                                    curGravity.x * 0.80f + ax * 0.20f,
                                    curGravity.y * 0.80f + ay * 0.20f,
                                    curGravity.z * 0.80f + az * 0.20f,
                                )
                            }
                        }
                        if (linAccelSensor == null || !seenLinAccel) {
                            curLinAccel = Vec3(ax - curGravity.x, ay - curGravity.y, az - curGravity.z)
                        }
                    }
                    Sensor.TYPE_LINEAR_ACCELERATION -> {
                        seenLinAccel = true
                        val lx = event.values[0]
                        val ly = event.values[1]
                        val lz = event.values[2]
                        curLinAccel = Vec3(lx, ly, lz)
                        ringBuffer.offer(RawSensorType.LINEAR_ACCEL, lx, ly, lz, 0f, alignedNs, acc)
                    }
                    Sensor.TYPE_GYROSCOPE -> {
                        seenGyro = true
                        val wx = event.values[0]
                        val wy = event.values[1]
                        val wz = event.values[2]
                        curGyro = Vec3(wx, wy, wz)
                        ringBuffer.offer(RawSensorType.GYRO, wx, wy, wz, 0f, alignedNs, acc)
                    }
                    Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR -> {
                        seenRot = true
                        val qx = event.values.getOrElse(0) { 0f }
                        val qy = event.values.getOrElse(1) { 0f }
                        val qz = event.values.getOrElse(2) { 0f }
                        val qw = if (event.values.size >= 4) {
                            event.values[3]
                        } else {
                            val sq = (1f - (qx * qx + qy * qy + qz * qz)).coerceAtLeast(0f)
                            kotlin.math.sqrt(sq)
                        }
                        val rawType = if (event.sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR) {
                            RawSensorType.GAME_ROTATION_VECTOR
                        } else {
                            RawSensorType.ROTATION_VECTOR
                        }
                        ringBuffer.offer(rawType, qx, qy, qz, qw, alignedNs, acc)
                        try {
                            SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                            SensorManager.getOrientation(rotMatrix, orientationAngles)
                            curPitchDeg = (orientationAngles[1] * 180.0 / PI).toFloat()
                            curRollDeg = (orientationAngles[2] * 180.0 / PI).toFloat()
                        } catch (_: Throwable) {}
                    }
                    Sensor.TYPE_PRESSURE -> {
                        seenPressure = true
                        val hpa = event.values[0]
                        curPressure = hpa
                        ringBuffer.offer(RawSensorType.PRESSURE, hpa, 0f, 0f, 0f, alignedNs, acc)
                    }
                    Sensor.TYPE_PROXIMITY -> {
                        seenProx = true
                        val near = event.values[0] < proxThresholdCm
                        if (curProximityNear != near) immediateSnapshot = true
                        curProximityNear = near
                        ringBuffer.offer(
                            RawSensorType.PROXIMITY,
                            event.values[0],
                            if (near) RawSensorEvent.NEAR_FLAG else RawSensorEvent.FAR_FLAG,
                            0f,
                            0f,
                            alignedNs,
                            acc,
                        )
                    }
                    Sensor.TYPE_LIGHT -> {
                        seenLight = true
                        val newLux = event.values[0]
                        val prevLux = curLightLux
                        if (prevLux != null) {
                            val delta = abs(newLux - prevLux)
                            if (delta >= 8f && delta >= prevLux.coerceAtLeast(10f) * 0.20f) {
                                immediateSnapshot = true
                            }
                        }
                        curLightLux = newLux
                        ringBuffer.offer(RawSensorType.LIGHT, newLux, 0f, 0f, 0f, alignedNs, acc)
                    }
                    Sensor.TYPE_STEP_DETECTOR -> {
                        ringBuffer.offer(RawSensorType.STEP, 1f, 0f, 0f, 0f, alignedNs, acc)
                    }
                }

                scheduleConsumerDrain()
                emitSnapshot(nowMs, force = immediateSnapshot)
            }
        }
        listener = sensorListener

        fun registerMotionSensors(batchWhenScreenOff: Boolean) {
            val latencyUs = if (batchWhenScreenOff) SCREEN_OFF_BATCH_LATENCY_US else 0
            gravitySensor?.let { sm.registerListener(sensorListener, it, MOTION_SAMPLING_PERIOD_US, latencyUs, sHandler) }
            // Always register ACCELEROMETER for fallback & impact/cadence detection
            accelSensor?.let {
                sm.registerListener(sensorListener, it, MOTION_SAMPLING_PERIOD_US, latencyUs, sHandler)
                accelRegistered = true
            }
            linAccelSensor?.let { sm.registerListener(sensorListener, it, MOTION_SAMPLING_PERIOD_US, latencyUs, sHandler) }
            gyroSensor?.let { sm.registerListener(sensorListener, it, MOTION_SAMPLING_PERIOD_US, latencyUs, sHandler) }
            rotSensor?.let { sm.registerListener(sensorListener, it, MOTION_SAMPLING_PERIOD_US, latencyUs, sHandler) }
            pressureSensor?.let { sm.registerListener(sensorListener, it, MOTION_SAMPLING_PERIOD_US, latencyUs, sHandler) }
        }

        fun reRegisterMotionBatching(newScreenOff: Boolean) {
            if (!running || newScreenOff == screenOffBatching) return
            screenOffBatching = newScreenOff
            val motionList = listOfNotNull(gravitySensor, accelSensor, linAccelSensor, gyroSensor, rotSensor, pressureSensor)
            for (s in motionList) {
                try {
                    sm.unregisterListener(sensorListener, s)
                } catch (_: Throwable) {
                }
            }
            registerMotionSensors(newScreenOff)
        }

        screenOffBatching = isScreenOffNow()
        registerMotionSensors(screenOffBatching)

        // Proximity & light always registered with maxReportLatencyUs = 0 (never batched)
        proximitySensor?.let { sm.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI, 0, sHandler) }
        lightSensor?.let { sm.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI, 0, sHandler) }

        // Optional STEP_DETECTOR (only when Walking guard enabled + ACTIVITY_RECOGNITION granted)
        if (stepSensor != null && walkingGuardProvider() && hasActivityRecognitionGrant()) {
            try {
                sm.registerListener(sensorListener, stepSensor, SensorManager.SENSOR_DELAY_NORMAL, 0, sHandler)
                stepSensorRegistered = true
            } catch (_: Throwable) {
                stepSensorRegistered = false
            }
        }

        // One-shot SIGNIFICANT_MOTION trigger (no permission required; re-armed after each trigger)
        if (sigMotionSensor != null) {
            val trigger = object : TriggerEventListener() {
                override fun onTrigger(event: TriggerEvent?) {
                    if (!running) return
                    val rawTs = event?.timestamp ?: SystemClock.elapsedRealtimeNanos()
                    sHandler.post {
                        if (!running) return@post
                        val alignedNs = alignEventTimestampNanos(rawTs)
                        ringBuffer.offer(RawSensorType.SIGNIFICANT_MOTION, 1f, 0f, 0f, 0f, alignedNs, 3)
                        scheduleConsumerDrain()
                        try {
                            sm.requestTriggerSensor(this, sigMotionSensor)
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
            sigMotionTriggerListener = trigger
            try {
                sm.requestTriggerSensor(trigger, sigMotionSensor)
            } catch (_: Throwable) {
            }
        }

        // Observe screen on/off so hardware FIFO batching (100 ms) engages ONLY while screen is off
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                val isOff = action == Intent.ACTION_SCREEN_OFF
                sHandler.post { reRegisterMotionBatching(isOff) }
            }
        }
        screenReceiver = receiver
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        } catch (_: Throwable) {
            screenReceiver = null
        }

        // Publish initial health capabilities immediately, plus 1.5 s accel stall-fallback & 3 s health check
        emitSnapshot(startedAtMs, force = true)
        sHandler.postDelayed(
            {
                if (running && !accelRegistered && (!seenGravity || !seenLinAccel)) {
                    accelSensor?.let {
                        val latencyUs = if (screenOffBatching) SCREEN_OFF_BATCH_LATENCY_US else 0
                        sm.registerListener(sensorListener, it, MOTION_SAMPLING_PERIOD_US, latencyUs, sHandler)
                        accelRegistered = true
                    }
                }
            },
            1500L
        )
        sHandler.postDelayed(
            {
                if (running) {
                    emitSnapshot(SystemClock.elapsedRealtime(), force = true)
                }
            },
            3000L
        )
    }

    fun stop() {
        running = false
        try {
            screenReceiver?.let { appContext.unregisterReceiver(it) }
        } catch (_: Throwable) {
        }
        screenReceiver = null
        try {
            val trigger = sigMotionTriggerListener
            val sigSensor = sigMotionSensorRef
            if (trigger != null && sigSensor != null) {
                sensorManager?.cancelTriggerSensor(trigger, sigSensor)
            }
        } catch (_: Throwable) {
        }
        sigMotionTriggerListener = null
        sigMotionSensorRef = null
        stepSensorRegistered = false
        stepSensorRef = null
        try {
            listener?.let { sensorManager?.unregisterListener(it) }
        } catch (_: Throwable) {
        }
        listener = null
        sensorHandler?.removeCallbacksAndMessages(null)
        sensorHandler = null
        sensorThread?.quitSafely()
        sensorThread = null
        consumerHandler?.removeCallbacksAndMessages(null)
        consumerHandler = null
        consumerThread?.quitSafely()
        consumerThread = null
        ringBuffer.clear()
        drainScheduled.set(false)
    }

    private fun mapAndroidTypeToRaw(androidType: Int): RawSensorType? = when (androidType) {
        Sensor.TYPE_ACCELEROMETER -> RawSensorType.ACCEL
        Sensor.TYPE_GRAVITY -> RawSensorType.GRAVITY
        Sensor.TYPE_LINEAR_ACCELERATION -> RawSensorType.LINEAR_ACCEL
        Sensor.TYPE_GYROSCOPE -> RawSensorType.GYRO
        Sensor.TYPE_GAME_ROTATION_VECTOR -> RawSensorType.GAME_ROTATION_VECTOR
        Sensor.TYPE_ROTATION_VECTOR -> RawSensorType.ROTATION_VECTOR
        Sensor.TYPE_PRESSURE -> RawSensorType.PRESSURE
        Sensor.TYPE_PROXIMITY -> RawSensorType.PROXIMITY
        Sensor.TYPE_LIGHT -> RawSensorType.LIGHT
        Sensor.TYPE_STEP_DETECTOR -> RawSensorType.STEP
        Sensor.TYPE_SIGNIFICANT_MOTION -> RawSensorType.SIGNIFICANT_MOTION
        else -> null
    }

    companion object {
        /** 50 Hz = 20_000 us; strictly < 200 Hz so zero HIGH_SAMPLING_RATE_SENSORS permission is needed. */
        private const val MOTION_SAMPLING_PERIOD_US = 20_000
        /** 100 ms hardware FIFO batching used ONLY while the screen is off. */
        private const val SCREEN_OFF_BATCH_LATENCY_US = 100_000
        /** Max ~10 Hz cadence for steady-state UI status updates (discrete events post immediately). */
        private const val UI_STATUS_THROTTLE_MS = 100L
    }
}

/**
 * Singleton event bus bridging [PrayerSensorForegroundService] to shared KMP session logic
 * so sensor streaming, rakat counting, haptics, and lock-screen notifications keep running even
 * while the screen is turned off or locked inside a pocket.
 */
object AndroidSensorServiceBus {
    private val listeners = CopyOnWriteArraySet<(SensorSnapshot) -> Unit>()
    @Volatile var isRunning: Boolean = false
        internal set
    @Volatile var latestSnapshot: SensorSnapshot? = null
        private set
    @Volatile private var appContext: Context? = null
    @Volatile internal var activeService: PrayerSensorForegroundService? = null
    @Volatile internal var activeFusionHost: FusionPipelineHost? = null
    @Volatile internal var activeFusionSink: FusionResultSink? = null
    @Volatile internal var walkingGuardEnabled: Boolean = false

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun addListener(listener: (SensorSnapshot) -> Unit) {
        listeners.add(listener)
        latestSnapshot?.let(listener)
    }

    fun removeListener(listener: (SensorSnapshot) -> Unit) {
        listeners.remove(listener)
    }

    internal fun attachFusion(host: FusionPipelineHost?, sink: FusionResultSink?, walkingGuard: Boolean) {
        activeFusionHost = host
        activeFusionSink = sink
        walkingGuardEnabled = walkingGuard
        activeService?.refreshWalkingGuard()
    }

    internal fun detachFusion(host: FusionPipelineHost?, sink: FusionResultSink?) {
        if (activeFusionHost === host) activeFusionHost = null
        if (activeFusionSink === sink) activeFusionSink = null
    }

    internal fun setWalkingGuard(enabled: Boolean) {
        walkingGuardEnabled = enabled
        activeService?.refreshWalkingGuard()
    }

    internal fun dispatch(snapshot: SensorSnapshot) {
        latestSnapshot = snapshot
        for (l in listeners) {
            try {
                l(snapshot)
            } catch (_: Throwable) {}
        }
    }

    fun startService(context: Context, title: String, detail: String): Boolean {
        val ctx = context.applicationContext
        appContext = ctx
        return try {
            val intent = Intent(ctx, PrayerSensorForegroundService::class.java).apply {
                action = PrayerSensorForegroundService.ACTION_START
                putExtra(PrayerSensorForegroundService.EXTRA_TITLE, title)
                putExtra(PrayerSensorForegroundService.EXTRA_DETAIL, detail)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent)
            } else {
                ctx.startService(intent)
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun updateNotification(title: String, detail: String, immediate: Boolean = false) {
        if (!isRunning) return
        val svc = activeService ?: return
        try {
            svc.updateLiveNotification(title, detail, immediate = immediate)
        } catch (_: Throwable) {}
    }

    fun stopService(context: Context) {
        val ctx = context.applicationContext
        try {
            ctx.stopService(Intent(ctx, PrayerSensorForegroundService::class.java))
        } catch (_: Throwable) {}
    }

    fun probeHealth(): SensorHealthReport {
        val ctx = appContext ?: return SensorHealthReport()
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return SensorHealthReport()
        val hasGrav = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) != null
        val hasAccel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
        val hasLin = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) != null
        val hasGyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
        val hasRot = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null ||
            sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null
        val hasProx = sm.getDefaultSensor(Sensor.TYPE_PROXIMITY) != null
        val hasLight = sm.getDefaultSensor(Sensor.TYPE_LIGHT) != null
        val hasBaro = sm.getDefaultSensor(Sensor.TYPE_PRESSURE) != null

        return SensorHealthReport(
            gravity = when {
                hasGrav -> SensorAvailabilityState.WORKING
                hasAccel -> SensorAvailabilityState.FALLBACK
                else -> SensorAvailabilityState.MISSING
            },
            linearAcceleration = when {
                hasLin -> SensorAvailabilityState.WORKING
                hasAccel -> SensorAvailabilityState.FALLBACK
                else -> SensorAvailabilityState.MISSING
            },
            gyroscope = if (hasGyro) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
            rotationVector = if (hasRot) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
            proximity = if (hasProx) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
            light = if (hasLight) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
            barometer = if (hasBaro) SensorAvailabilityState.WORKING else SensorAvailabilityState.MISSING,
        )
    }
}

/**
 * Pure debounce/coalescing scheduler state for foreground notification updates so bursts stay
 * safely below Android 14+ notification rate limits while milestone events post immediately.
 */
internal class NotificationUpdateCoalescer(
    private val minIntervalMs: Long = 250L,
) {
    enum class Action { POST_NOW, SCHEDULE_DELAYED }

    data class Decision(
        val action: Action,
        val delayMs: Long = 0L,
    )

    private var lastPostedMs: Long = Long.MIN_VALUE / 4
    private var pendingTitle: String? = null
    private var pendingDetail: String? = null

    fun submit(title: String, detail: String, nowMs: Long, immediate: Boolean = false): Decision {
        val elapsed = nowMs - lastPostedMs
        return if (immediate || elapsed >= minIntervalMs) {
            pendingTitle = null
            pendingDetail = null
            lastPostedMs = nowMs
            Decision(Action.POST_NOW, 0L)
        } else {
            pendingTitle = title
            pendingDetail = detail
            Decision(Action.SCHEDULE_DELAYED, (minIntervalMs - elapsed).coerceAtLeast(1L))
        }
    }

    fun drainPending(nowMs: Long): Pair<String, String>? {
        val title = pendingTitle ?: return null
        val detail = pendingDetail ?: return null
        pendingTitle = null
        pendingDetail = null
        lastPostedMs = nowMs
        return title to detail
    }

    fun clear() {
        pendingTitle = null
        pendingDetail = null
    }
}

/**
 * Android Foreground Service (`foregroundServiceType="specialUse"`) that keeps the multi-sensor
 * fusion stream alive with a [PowerManager.PARTIAL_WAKE_LOCK] while the phone screen is locked
 * inside a shirt/trouser pocket or resting on the prayer mat.
 */
class PrayerSensorForegroundService : Service() {
    private var sensorEngine: AndroidMultiSensorEngine? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val notifyLock = Any()
    private val notifyCoalescer = NotificationUpdateCoalescer(NOTIFICATION_DEBOUNCE_MS)
    private var notifyScheduled = false
    private val pendingNotifyRunnable = Runnable {
        val pending = synchronized(notifyLock) {
            notifyScheduled = false
            notifyCoalescer.drainPending(SystemClock.elapsedRealtime())
        }
        if (pending != null) {
            postNotificationNow(pending.first, pending.second)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START
        if (action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        ensureNotificationChannel()
        val strings = AppLocale.strings
        val title = intent?.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
            ?: strings.sensorNotifDefaultTitle
        val detail = intent?.getStringExtra(EXTRA_DETAIL)?.takeIf { it.isNotBlank() }
            ?: strings.sensorNotifDefaultDetail

        val notification = buildNotification(title, detail)

        if (!AndroidSensorServiceBus.isRunning) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            } catch (_: Throwable) {
                stopSelf()
                return START_NOT_STICKY
            }

            synchronized(notifyLock) {
                notifyCoalescer.submit(title, detail, SystemClock.elapsedRealtime(), immediate = true)
            }
            acquireWakeLock()
            val engine = AndroidMultiSensorEngine(
                context = applicationContext,
                onSnapshot = { snapshot -> AndroidSensorServiceBus.dispatch(snapshot) },
                fusionHostProvider = { AndroidSensorServiceBus.activeFusionHost },
                fusionSinkProvider = { AndroidSensorServiceBus.activeFusionSink },
                walkingGuardProvider = { AndroidSensorServiceBus.walkingGuardEnabled },
            )
            sensorEngine = engine
            AndroidSensorServiceBus.activeService = this
            AndroidSensorServiceBus.isRunning = true
            engine.start()
        } else {
            AndroidSensorServiceBus.activeService = this
            updateLiveNotification(title, detail, immediate = true)
        }

        return START_STICKY
    }

    internal fun refreshWalkingGuard() {
        sensorEngine?.refreshWalkingGuardRegistration()
    }

    internal fun updateLiveNotification(title: String, detail: String, immediate: Boolean = false) {
        val nowMs = SystemClock.elapsedRealtime()
        var postImmediately = false
        var scheduleDelayMs = -1L
        synchronized(notifyLock) {
            val decision = notifyCoalescer.submit(title, detail, nowMs, immediate = immediate)
            when (decision.action) {
                NotificationUpdateCoalescer.Action.POST_NOW -> {
                    notifyScheduled = false
                    postImmediately = true
                }
                NotificationUpdateCoalescer.Action.SCHEDULE_DELAYED -> {
                    if (!notifyScheduled) {
                        notifyScheduled = true
                        scheduleDelayMs = decision.delayMs
                    }
                }
            }
        }
        if (postImmediately) {
            mainHandler.removeCallbacks(pendingNotifyRunnable)
            postNotificationNow(title, detail)
        } else if (scheduleDelayMs >= 0L) {
            mainHandler.postDelayed(pendingNotifyRunnable, scheduleDelayMs)
        }
    }

    private fun postNotificationNow(title: String, detail: String) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(NOTIFICATION_ID, buildNotification(title, detail))
        } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(pendingNotifyRunnable)
        synchronized(notifyLock) {
            notifyScheduled = false
            notifyCoalescer.clear()
        }
        AndroidSensorServiceBus.isRunning = false
        if (AndroidSensorServiceBus.activeService === this) {
            AndroidSensorServiceBus.activeService = null
        }
        sensorEngine?.stop()
        sensorEngine = null
        releaseWakeLock()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (wakeLock?.isHeld == true) return
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NamazCounter:PocketSensorLock")
            wl.setReferenceCounted(false)
            // Safe 60-minute cap for long prayers (e.g. Taraweeh/Tahajjud); always released onDestroy()
            wl.acquire(60L * 60L * 1000L)
            wakeLock = wl
        } catch (_: Throwable) {}
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Throwable) {}
        wakeLock = null
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val strings = AppLocale.strings
            val channel = NotificationChannel(
                CHANNEL_ID,
                strings.sensorNotifChannelName,
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = strings.sensorNotifChannelDesc
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, detail: String): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = if (launchIntent != null) {
            PendingIntent.getActivity(
                this,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        } else {
            null
        }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        return builder
            .setContentTitle(title)
            .setContentText(detail)
            .setSmallIcon(R.drawable.ic_stat_namaz)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .apply {
                if (contentIntent != null) setContentIntent(contentIntent)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
            }
            .build()
    }

    companion object {
        const val CHANNEL_ID = "namaz_sensor_tracking"
        const val NOTIFICATION_ID = 4201
        const val NOTIFICATION_DEBOUNCE_MS = 250L
        const val ACTION_START = "com.namazcounter.action.START_SENSORS"
        const val ACTION_UPDATE = "com.namazcounter.action.UPDATE_SENSORS"
        const val ACTION_STOP = "com.namazcounter.action.STOP_SENSORS"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_DETAIL = "extra_detail"
    }
}
