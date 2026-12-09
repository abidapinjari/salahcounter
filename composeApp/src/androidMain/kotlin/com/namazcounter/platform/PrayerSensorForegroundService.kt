package com.namazcounter.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import com.namazcounter.domain.SensorAvailabilityState
import com.namazcounter.domain.SensorCapabilities
import com.namazcounter.domain.SensorHealthReport
import com.namazcounter.domain.SensorSnapshot
import com.namazcounter.domain.Vec3
import com.namazcounter.shared.R
import com.namazcounter.ui.AppLocale
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.PI

/**
 * Shared Android sensor monitor managing all motion, orientation, proximity, light, and barometer
 * sensors on a dedicated worker thread, computing real-time per-sensor health diagnostics.
 */
internal class AndroidMultiSensorEngine(
    private val context: Context,
    private val onSnapshot: (SensorSnapshot) -> Unit,
) {
    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var listener: SensorEventListener? = null
    @Volatile private var running = false

    fun start() {
        if (running) return
        val sm = sensorManager ?: run {
            onSnapshot(
                SensorSnapshot(
                    gravity = Vec3(),
                    capabilities = SensorCapabilities(),
                    timestampMs = System.currentTimeMillis(),
                    health = SensorHealthReport(),
                )
            )
            return
        }
        running = true

        val thread = HandlerThread("NamazSensorWorker").apply { start() }
        val handler = Handler(thread.looper)
        workerThread = thread
        workerHandler = handler

        val gravitySensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
        val accelSensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val linAccelSensor = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        val gyroSensor = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val rotSensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val pressureSensor = sm.getDefaultSensor(Sensor.TYPE_PRESSURE)
        val proximitySensor = sm.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        val lightSensor = sm.getDefaultSensor(Sensor.TYPE_LIGHT)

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
        val startedAtMs = System.currentTimeMillis()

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
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

            override fun onSensorChanged(event: SensorEvent) {
                if (!running) return
                val nowMs = System.currentTimeMillis()
                var immediate = false
                when (event.sensor.type) {
                    Sensor.TYPE_GRAVITY -> {
                        seenGravity = true
                        curGravity = Vec3(event.values[0], event.values[1], event.values[2])
                    }
                    Sensor.TYPE_ACCELEROMETER -> {
                        seenAccel = true
                        val ax = event.values[0]
                        val ay = event.values[1]
                        val az = event.values[2]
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
                        curLinAccel = Vec3(event.values[0], event.values[1], event.values[2])
                    }
                    Sensor.TYPE_GYROSCOPE -> {
                        seenGyro = true
                        curGyro = Vec3(event.values[0], event.values[1], event.values[2])
                    }
                    Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR -> {
                        seenRot = true
                        try {
                            SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                            SensorManager.getOrientation(rotMatrix, orientationAngles)
                            curPitchDeg = (orientationAngles[1] * 180.0 / PI).toFloat()
                            curRollDeg = (orientationAngles[2] * 180.0 / PI).toFloat()
                        } catch (_: Throwable) {}
                    }
                    Sensor.TYPE_PRESSURE -> {
                        seenPressure = true
                        curPressure = event.values[0]
                    }
                    Sensor.TYPE_PROXIMITY -> {
                        seenProx = true
                        val near = event.values[0] < proxThresholdCm
                        if (curProximityNear != near) immediate = true
                        curProximityNear = near
                    }
                    Sensor.TYPE_LIGHT -> {
                        seenLight = true
                        val newLux = event.values[0]
                        val prevLux = curLightLux
                        if (prevLux != null) {
                            val delta = kotlin.math.abs(newLux - prevLux)
                            if (delta >= 8f && delta >= prevLux.coerceAtLeast(10f) * 0.20f) {
                                immediate = true
                            }
                        }
                        curLightLux = newLux
                    }
                }
                emitSnapshot(nowMs, force = immediate)
            }
        }
        listener = sensorListener

        // SENSOR_DELAY_GAME (~50Hz) stays safely below Android 12+'s 200Hz cap (zero restricted permissions)
        val motionDelay = SensorManager.SENSOR_DELAY_GAME
        val envDelay = SensorManager.SENSOR_DELAY_NORMAL
        val matEnvDelay = SensorManager.SENSOR_DELAY_UI

        gravitySensor?.let { sm.registerListener(sensorListener, it, motionDelay, handler) }
        if (gravitySensor == null || linAccelSensor == null) {
            accelSensor?.let {
                sm.registerListener(sensorListener, it, motionDelay, handler)
                accelRegistered = true
            }
        }
        linAccelSensor?.let { sm.registerListener(sensorListener, it, motionDelay, handler) }
        gyroSensor?.let { sm.registerListener(sensorListener, it, motionDelay, handler) }
        rotSensor?.let { sm.registerListener(sensorListener, it, motionDelay, handler) }
        pressureSensor?.let { sm.registerListener(sensorListener, it, envDelay, handler) }
        proximitySensor?.let { sm.registerListener(sensorListener, it, matEnvDelay, handler) }
        lightSensor?.let { sm.registerListener(sensorListener, it, matEnvDelay, handler) }

        // Publish initial health capabilities immediately, then run a 1.5s stall-fallback check
        // (for budget OEMs whose virtual TYPE_GRAVITY/TYPE_LINEAR_ACCELERATION never fires) and a 3s health check.
        emitSnapshot(startedAtMs, force = true)
        handler.postDelayed(
            {
                if (running && !accelRegistered && (!seenGravity || !seenLinAccel)) {
                    accelSensor?.let {
                        sm.registerListener(sensorListener, it, motionDelay, handler)
                        accelRegistered = true
                    }
                }
            },
            1500L
        )
        handler.postDelayed(
            {
                if (running) {
                    emitSnapshot(System.currentTimeMillis(), force = true)
                }
            },
            3000L
        )
    }

    fun stop() {
        running = false
        try {
            listener?.let { sensorManager?.unregisterListener(it) }
        } catch (_: Throwable) {}
        listener = null
        workerHandler?.removeCallbacksAndMessages(null)
        workerHandler = null
        workerThread?.quitSafely()
        workerThread = null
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
            val engine = AndroidMultiSensorEngine(applicationContext) { snapshot ->
                AndroidSensorServiceBus.dispatch(snapshot)
            }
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
