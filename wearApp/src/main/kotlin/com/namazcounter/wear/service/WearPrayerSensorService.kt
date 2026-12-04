package com.namazcounter.wear.service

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
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.namazcounter.domain.CaptureSource
import com.namazcounter.domain.CrownOrientation
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.PrayerHandStyle
import com.namazcounter.domain.PrayerHistoryRepository
import com.namazcounter.domain.Prayers
import com.namazcounter.domain.SessionConfig
import com.namazcounter.domain.WatchPostureAnchors
import com.namazcounter.domain.WatchPrayerRecognitionEngine
import com.namazcounter.domain.WristSide
import com.namazcounter.platform.AppPreferences
import com.namazcounter.wear.R
import com.namazcounter.wear.WearMainActivity
import com.namazcounter.wear.recording.DebugCsvRecorder
import com.namazcounter.wear.recording.SensorTimingStats
import com.namazcounter.wear.session.WearSessionCoordinator
import java.util.UUID

/**
 * Foreground service (`foregroundServiceType="specialUse"`) that keeps Wear OS wrist IMU sensing
 * continuous while the watch screen is dimmed during prayer.
 *
 * Key engineering invariants:
 * - Initializes [AppPreferences.init] in [onCreate] so background cold starts never lose prefs.
 * - Acquires a bounded 120-minute `PARTIAL_WAKE_LOCK`, released immediately on stop or destroy.
 * - Samples `TYPE_GRAVITY` (with `TYPE_ACCELEROMETER` low-pass fallback), `TYPE_LINEAR_ACCELERATION`,
 *   and `TYPE_GYROSCOPE` on a dedicated [HandlerThread] at 50 Hz (recording) or 25 Hz (normal)
 *   with `maxReportLatencyUs = 0` and monotonic [SystemClock.elapsedRealtimeNanos].
 * - Zero barometer/altimeter dependency, zero `HIGH_SAMPLING_RATE_SENSORS`, zero network/location.
 */
class WearPrayerSensorService : Service(), SensorEventListener {

    private var sensorManager: SensorManager? = null
    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var engine: WatchPrayerRecognitionEngine? = null
    private var csvRecorder: DebugCsvRecorder? = null
    private val timingStats = SensorTimingStats(gapThresholdMs = 1_000L)

    private var ongoingActivity: OngoingActivity? = null
    private var activePrayer: Prayer = Prayers.all.first()
    private var activeSessionId: String = ""
    private var lastOngoingCompleted: Int = -1
    private var lastUiPushMs: Long = 0L

    // Latest sensor components updated exclusively on sensorThread (zero allocations)
    private var gx: Float = 0f
    private var gy: Float = 9.81f
    private var gz: Float = 0f
    private var ax: Float = 0f
    private var ay: Float = 0f
    private var az: Float = 0f
    private var wx: Float = 0f
    private var wy: Float = 0f
    private var wz: Float = 0f
    private var usingAccelFallbackForGravity: Boolean = false
    private var gravityFallbackInitialized: Boolean = false

    override fun onCreate() {
        super.onCreate()
        // Mandatory initialization in BOTH Service and Activity
        AppPreferences.init(applicationContext)
        WearSessionCoordinator.loadPreferences(filesDir)

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        csvRecorder = DebugCsvRecorder(filesDir)
        ensureNotificationChannel()

        val thread = HandlerThread("WearPrayerSensorThread", Process.THREAD_PRIORITY_MORE_FAVORABLE)
        thread.start()
        sensorThread = thread
        sensorHandler = Handler(thread.looper)

        WearSessionCoordinator.registerAdjustHandler { delta ->
            sensorHandler?.post { applyManualAdjustmentOnSensorThread(delta) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTrackingAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val prayerId = intent.getStringExtra(EXTRA_PRAYER_ID)
                val prayerName = intent.getStringExtra(EXTRA_PRAYER_NAME)
                val targetRakats = intent.getIntExtra(EXTRA_TARGET_RAKATS, 2).coerceIn(1, 12)
                val prayer = Prayers.all.firstOrNull { it.id == prayerId }
                    ?: Prayer(
                        id = prayerId ?: "custom_$targetRakats",
                        name = prayerName ?: "Prayer",
                        rakats = targetRakats,
                    )
                val recordCsv = intent.getBooleanExtra(EXTRA_RECORD_CSV, false) &&
                    DebugCsvRecorder.isFeatureAvailable
                startTracking(prayer = prayer, recordCsv = recordCsv)
                return START_NOT_STICKY
            }
            else -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        WearSessionCoordinator.registerAdjustHandler(null)
        cleanupResourcesSync()
        super.onDestroy()
    }

    private fun startTracking(prayer: Prayer, recordCsv: Boolean) {
        // Tear down any previous run cleanly before starting a new session
        stopActiveSensorsAndRecorderSync()

        activePrayer = prayer
        activeSessionId = UUID.randomUUID().toString()
        lastOngoingCompleted = 0
        lastUiPushMs = 0L

        val uiState = WearSessionCoordinator.state.value
        val wrist = uiState.wristSide
        val crown = uiState.crownOrientation
        val handStyle = uiState.handStyle
        val anchors = WatchPostureAnchors.defaultFor(handStyle)

        val config = SessionConfig(
            prayer = prayer,
            captureSource = CaptureSource.WATCH_WRIST,
            wristSide = wrist,
            crownOrientation = crown,
            handStyle = handStyle,
        )

        val newEngine = WatchPrayerRecognitionEngine(
            config = config,
            anchors = anchors,
        )

        // Start foreground service + OngoingActivity BEFORE acquiring sensor wake lock
        val notification = buildForegroundNotificationAndOngoingActivity(
            prayerName = prayer.name,
            completed = 0,
            target = prayer.rakats,
        )
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)

        acquireBoundedWakeLock()

        val nominalHz = if (recordCsv) RECORDING_RATE_HZ else NORMAL_RATE_HZ
        val samplingPeriodUs = if (recordCsv) RECORDING_PERIOD_US else NORMAL_PERIOD_US

        val handler = sensorHandler
        if (handler == null) {
            stopTrackingAndSelf()
            return
        }

        handler.post {
            engine = newEngine
            timingStats.reset()
            gravityFallbackInitialized = false
            ax = 0f; ay = 0f; az = 0f
            wx = 0f; wy = 0f; wz = 0f

            val recordingUuid = if (recordCsv) {
                csvRecorder?.start(
                    prayer = prayer,
                    wristSide = wrist,
                    crownOrientation = crown,
                    handStyle = handStyle,
                    anchors = anchors,
                    nominalHz = nominalHz,
                    sessionUuid = activeSessionId,
                )
            } else {
                null
            }

            WearSessionCoordinator.onSessionStarted(
                prayer = prayer,
                isRecordingCsv = recordingUuid != null,
                recordingUuid = recordingUuid,
            )

            registerImuSensors(samplingPeriodUs, handler)
        }
    }

    private fun registerImuSensors(samplingPeriodUs: Int, handler: Handler) {
        val sm = sensorManager ?: return
        sm.unregisterListener(this)

        val gravitySensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
        if (gravitySensor != null) {
            usingAccelFallbackForGravity = false
            sm.registerListener(this, gravitySensor, samplingPeriodUs, MAX_REPORT_LATENCY_US, handler)
        } else {
            // Safe fallback only if a watch/emulator lacks virtual TYPE_GRAVITY
            val accelSensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (accelSensor != null) {
                usingAccelFallbackForGravity = true
                sm.registerListener(this, accelSensor, samplingPeriodUs, MAX_REPORT_LATENCY_US, handler)
            }
        }

        val linearAccelSensor = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        if (linearAccelSensor != null) {
            sm.registerListener(this, linearAccelSensor, samplingPeriodUs, MAX_REPORT_LATENCY_US, handler)
        }

        val gyroSensor = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        if (gyroSensor != null) {
            sm.registerListener(this, gyroSensor, samplingPeriodUs, MAX_REPORT_LATENCY_US, handler)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_LINEAR_ACCELERATION -> {
                ax = event.values[0]
                ay = event.values[1]
                az = event.values[2]
                return
            }
            Sensor.TYPE_GYROSCOPE -> {
                wx = event.values[0]
                wy = event.values[1]
                wz = event.values[2]
                return
            }
            Sensor.TYPE_GRAVITY -> {
                gx = event.values[0]
                gy = event.values[1]
                gz = event.values[2]
            }
            Sensor.TYPE_ACCELEROMETER -> {
                if (!usingAccelFallbackForGravity) return
                val rawX = event.values[0]
                val rawY = event.values[1]
                val rawZ = event.values[2]
                if (!gravityFallbackInitialized) {
                    gx = rawX; gy = rawY; gz = rawZ
                    gravityFallbackInitialized = true
                } else {
                    val alpha = 0.80f
                    gx = alpha * gx + (1f - alpha) * rawX
                    gy = alpha * gy + (1f - alpha) * rawY
                    gz = alpha * gz + (1f - alpha) * rawZ
                }
            }
            else -> return
        }

        // Monotonic elapsedRealtimeNanos timestamp immune to wall-clock adjustments
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        val nowMs = nowNanos / 1_000_000L
        timingStats.onSampleNanos(nowNanos)

        // Append raw 9-axis sample to Stage 1 debug CSV if actively recording
        val rec = csvRecorder
        if (rec != null && rec.isRecording) {
            rec.appendSample(
                elapsedRealtimeNanos = nowNanos,
                gx = gx, gy = gy, gz = gz,
                ax = ax, ay = ay, az = az,
                wx = wx, wy = wy, wz = wz,
            )
        }

        val eng = engine ?: return
        val step = eng.processSample(
            gx = gx, gy = gy, gz = gz,
            ax = ax, ay = ay, az = az,
            wx = wx, wy = wy, wz = wz,
            nowMs = nowMs,
        )

        val snap = step.snapshot
        val c = snap.counter

        if (step.rakatCompleted) {
            triggerHapticFeedback(reachedTarget = step.reachedTarget)
        }

        if (c.completed != lastOngoingCompleted) {
            lastOngoingCompleted = c.completed
            updateOngoingActivityStatus(activePrayer.name, c.completed, c.target)
        }

        // Push UI state immediately on posture/rakat/warning changes or at ~4 Hz for telemetry
        if (step.postureChanged || step.rakatCompleted || snap.gapDetected || (nowMs - lastUiPushMs) >= UI_THROTTLE_MS) {
            lastUiPushMs = nowMs
            WearSessionCoordinator.onEngineUpdate(
                completedRakats = c.completed,
                targetRakats = c.target,
                sajdasInCurrent = c.sajdasInCurrent,
                posture = snap.stableLabel,
                confidence = c.confidence,
                missedSujoodWarnings = c.missedSujoodWarnings,
                sampleCount = timingStats.sampleCount,
                maxGapMs = timingStats.maxGapMs,
                gapsOver1Sec = timingStats.gapsOverThreshold,
                elapsedMs = timingStats.elapsedMs,
            )
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No-op
    }

    private fun applyManualAdjustmentOnSensorThread(delta: Int) {
        val eng = engine ?: return
        val snap = eng.adjust(delta)
        val c = snap.counter
        lastOngoingCompleted = c.completed
        updateOngoingActivityStatus(activePrayer.name, c.completed, c.target)
        WearSessionCoordinator.onEngineUpdate(
            completedRakats = c.completed,
            targetRakats = c.target,
            sajdasInCurrent = c.sajdasInCurrent,
            posture = snap.stableLabel,
            confidence = c.confidence,
            missedSujoodWarnings = c.missedSujoodWarnings,
            sampleCount = timingStats.sampleCount,
            maxGapMs = timingStats.maxGapMs,
            gapsOver1Sec = timingStats.gapsOverThreshold,
            elapsedMs = timingStats.elapsedMs,
        )
    }

    private fun stopTrackingAndSelf() {
        stopActiveSensorsAndRecorderSync()
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        ongoingActivity = null
        stopSelf()
    }

    private fun stopActiveSensorsAndRecorderSync() {
        sensorManager?.unregisterListener(this)
        val handler = sensorHandler
        if (handler != null && sensorThread?.isAlive == true && Thread.currentThread() !== sensorThread) {
            val latch = java.util.concurrent.CountDownLatch(1)
            handler.post {
                try {
                    finalizeEngineAndRecorderOnSensorThread()
                } finally {
                    latch.countDown()
                }
            }
            try {
                latch.await(1_500L, java.util.concurrent.TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        } else {
            finalizeEngineAndRecorderOnSensorThread()
        }
    }

    private fun finalizeEngineAndRecorderOnSensorThread() {
        val nowMs = SystemClock.elapsedRealtimeNanos() / 1_000_000L
        val eng = engine
        val result = eng?.stopSession(endedAtMs = nowMs)
        engine = null

        if (result != null && result.completedRakats > 0) {
            PrayerHistoryRepository.upsertSession(
                sessionId = activeSessionId.ifBlank { UUID.randomUUID().toString() },
                prayerName = result.prayer.name,
                completedRakats = result.completedRakats,
                targetRakats = result.targetRakats,
                missedRukuCount = result.missedRukuCount,
                timestampMillis = System.currentTimeMillis(),
            )
        }

        val rec = csvRecorder
        val summary = if (rec != null && rec.isRecording) {
            rec.stop(expectedRakats = result?.targetRakats ?: activePrayer.rakats)
        } else {
            null
        }
        val savedCount = rec?.savedRecordingCount() ?: 0

        WearSessionCoordinator.onSessionStopped(
            lastRecordingUuid = summary?.sessionUuid,
            savedRecordingsCount = savedCount,
        )
    }

    private fun cleanupResourcesSync() {
        stopActiveSensorsAndRecorderSync()
        releaseWakeLock()
        ongoingActivity = null
        sensorThread?.quitSafely()
        sensorThread = null
        sensorHandler = null
    }

    private fun acquireBoundedWakeLock() {
        releaseWakeLock()
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
            // Bounded 120-minute maximum timeout; also explicitly released on stop/destroy
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
        wakeLock = lock
    }

    private fun releaseWakeLock() {
        val lock = wakeLock
        wakeLock = null
        if (lock != null && lock.isHeld) {
            try {
                lock.release()
            } catch (_: Throwable) {
                // Already released
            }
        }
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.wear_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.wear_channel_description)
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildForegroundNotificationAndOngoingActivity(
        prayerName: String,
        completed: Int,
        target: Int,
    ): Notification {
        val openIntent = Intent(this, WearMainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val contentText = "$prayerName • $completed/$target"
        val notificationBuilder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_ongoing_prayer)
            .setContentTitle(getString(R.string.wear_app_name))
            .setContentText(contentText)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSilent(true)

        val status = buildOngoingStatus(prayerName, completed, target)
        val ongoing = OngoingActivity.Builder(applicationContext, NOTIFICATION_ID, notificationBuilder)
            .setStaticIcon(R.drawable.ic_ongoing_prayer)
            .setTouchIntent(pendingIntent)
            .setStatus(status)
            .build()
        ongoing.apply(applicationContext)
        ongoingActivity = ongoing

        return notificationBuilder.build()
    }

    private fun updateOngoingActivityStatus(prayerName: String, completed: Int, target: Int) {
        val ongoing = ongoingActivity ?: return
        try {
            ongoing.update(applicationContext, buildOngoingStatus(prayerName, completed, target))
        } catch (_: Throwable) {
            // Safe fallback if watch launcher is unavailable
        }
    }

    private fun buildOngoingStatus(prayerName: String, completed: Int, target: Int): Status =
        Status.Builder()
            .addTemplate(getString(R.string.wear_ongoing_status_template))
            .addPart("prayer", Status.TextPart(prayerName))
            .addPart("count", Status.TextPart("$completed/$target"))
            .build()

    private fun triggerHapticFeedback(reachedTarget: Boolean) {
        try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator == null || !vibrator.hasVibrator()) return
            val effect = if (reachedTarget) {
                VibrationEffect.createWaveform(longArrayOf(0L, 65L, 90L, 120L), -1)
            } else {
                VibrationEffect.createOneShot(55L, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            vibrator.vibrate(effect)
        } catch (_: Throwable) {
            // Ignore haptic failure on devices without vibrator
        }
    }

    companion object {
        const val ACTION_START = "com.namazcounter.wear.action.START_TRACKING"
        const val ACTION_STOP = "com.namazcounter.wear.action.STOP_TRACKING"

        const val EXTRA_PRAYER_ID = "extra_prayer_id"
        const val EXTRA_PRAYER_NAME = "extra_prayer_name"
        const val EXTRA_TARGET_RAKATS = "extra_target_rakats"
        const val EXTRA_RECORD_CSV = "extra_record_csv"

        private const val CHANNEL_ID = "wear_prayer_session"
        private const val NOTIFICATION_ID = 4101
        private const val WAKE_LOCK_TAG = "NamazCounter:WearPrayerSensorLock"
        private const val WAKE_LOCK_TIMEOUT_MS = 120L * 60L * 1_000L // 120 minutes bounded timeout

        // 50 Hz (20_000 us) for Stage 1 recording; 25 Hz (40_000 us) for normal battery-lean mode
        private const val RECORDING_RATE_HZ = 50
        private const val NORMAL_RATE_HZ = 25
        private const val RECORDING_PERIOD_US = 20_000
        private const val NORMAL_PERIOD_US = 40_000
        private const val MAX_REPORT_LATENCY_US = 0
        private const val UI_THROTTLE_MS = 250L

        fun start(context: Context, prayer: Prayer, recordCsv: Boolean) {
            val intent = Intent(context, WearPrayerSensorService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PRAYER_ID, prayer.id)
                putExtra(EXTRA_PRAYER_NAME, prayer.name)
                putExtra(EXTRA_TARGET_RAKATS, prayer.rakats)
                putExtra(EXTRA_RECORD_CSV, recordCsv)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, WearPrayerSensorService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
