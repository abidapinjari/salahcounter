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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.namazcounter.domain.CaptureSource
import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.CounterState
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.PrayerHistoryRepository
import com.namazcounter.domain.Prayers
import com.namazcounter.domain.SessionAuditMetadata
import com.namazcounter.domain.SessionAuditRepository
import com.namazcounter.domain.SessionCheckpoint
import com.namazcounter.domain.SessionConfig
import com.namazcounter.domain.WatchPrayerRecognitionEngine
import com.namazcounter.platform.AppPreferences
import com.namazcounter.wear.R
import com.namazcounter.wear.WearMainActivity
import com.namazcounter.wear.haptics.WearHapticEngine
import com.namazcounter.wear.recording.DebugCsvRecorder
import com.namazcounter.wear.recording.SensorTimingStats
import com.namazcounter.wear.session.ReviewDraft
import com.namazcounter.wear.session.WearCalibrationStore
import com.namazcounter.wear.session.WearCheckpointStore
import com.namazcounter.wear.session.WearSessionCoordinator
import com.namazcounter.wear.sync.WearSyncManager
import com.namazcounter.wear.ui.WearLocalization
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
 * - Persists live [SessionCheckpoint] records to [WearCheckpointStore] for `< 2h` crash recovery -> W7.
 * - Routes stopped sessions into W4 Review (non-destructive [com.namazcounter.domain.CorrectionEvent]).
 * - Supports Masbuq initial offset, Taraweeh "Next Set" checkpoints, calibrated anchors, and [WearHapticEngine].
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
    private var activeSessionStartedWallMs: Long = 0L
    private var activeMasbuqOffset: Int = 0
    private var activeIsTaraweeh: Boolean = false
    private var activeTaraweehSetIndex: Int = 1
    private var activeTaraweehPriorRakats: Int = 0
    private var checkpointSequence: Long = 0L
    private var lastOngoingCompleted: Int = -1
    private var lastCheckpointSajdasInCurrent: Int = 0
    private var lastMissedSujoodWarnings: Int = 0
    private var lastUiPushMs: Long = 0L
    private var lastLiveMirrorPushMs: Long = 0L
    private var lastCheckpointSaveMs: Long = 0L
    private var gapPauseTriggered: Boolean = false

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
                val routeToReview = intent.getBooleanExtra(EXTRA_ROUTE_TO_REVIEW, true)
                stopTrackingAndSelf(routeToReview = routeToReview)
                return START_NOT_STICKY
            }
            ACTION_TARAWEEH_NEXT_SET -> {
                sensorHandler?.post { advanceTaraweehSetOnSensorThread() }
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val prayerId = intent.getStringExtra(EXTRA_PRAYER_ID)
                val prayerName = intent.getStringExtra(EXTRA_PRAYER_NAME)
                val targetRakats = intent.getIntExtra(EXTRA_TARGET_RAKATS, 2).coerceIn(1, 20)
                val prayer = Prayers.all.firstOrNull { it.id == prayerId }?.copy(rakats = targetRakats)
                    ?: Prayer(
                        id = prayerId ?: "custom_$targetRakats",
                        name = prayerName ?: "Prayer",
                        rakats = targetRakats,
                    )
                val masbuqOffset = intent.getIntExtra(EXTRA_MASBUQ_OFFSET, 0).coerceIn(0, (targetRakats - 1).coerceAtLeast(0))
                val initialCompleted = intent.getIntExtra(EXTRA_INITIAL_COMPLETED, -1)
                val resumeSessionId = intent.getStringExtra(EXTRA_SESSION_ID)
                val isTaraweeh = intent.getBooleanExtra(EXTRA_IS_TARAWEEH, prayer.id == "taraweeh")
                val taraweehSetIndex = intent.getIntExtra(EXTRA_TARAWEEH_SET_INDEX, 1).coerceAtLeast(1)
                val taraweehPriorRakats = intent.getIntExtra(EXTRA_TARAWEEH_PRIOR_RAKATS, 0).coerceAtLeast(0)
                val wasInterruptedUncertain = intent.getBooleanExtra(EXTRA_INITIAL_CONFIDENCE_UNCERTAIN, false)
                val recordCsv = intent.getBooleanExtra(EXTRA_RECORD_CSV, false) &&
                    DebugCsvRecorder.isFeatureAvailable
                startTracking(
                    prayer = prayer,
                    masbuqOffset = masbuqOffset,
                    initialCompletedOverride = initialCompleted,
                    resumeSessionId = resumeSessionId,
                    isTaraweeh = isTaraweeh,
                    taraweehSetIndex = taraweehSetIndex,
                    taraweehPriorRakats = taraweehPriorRakats,
                    wasInterruptedUncertain = wasInterruptedUncertain,
                    recordCsv = recordCsv,
                )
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

    private fun startTracking(
        prayer: Prayer,
        masbuqOffset: Int,
        initialCompletedOverride: Int,
        resumeSessionId: String?,
        isTaraweeh: Boolean,
        taraweehSetIndex: Int,
        taraweehPriorRakats: Int,
        wasInterruptedUncertain: Boolean,
        recordCsv: Boolean,
    ) {
        // Tear down any previous run cleanly before starting a new session
        stopActiveSensorsAndRecorderSync(routeToReview = false, isReplacingSession = true)
        cancelGapAlertNotification()

        activePrayer = prayer
        activeSessionId = resumeSessionId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        activeSessionStartedWallMs = System.currentTimeMillis()
        activeMasbuqOffset = masbuqOffset.coerceIn(0, (prayer.rakats - 1).coerceAtLeast(0))
        activeIsTaraweeh = isTaraweeh
        activeTaraweehSetIndex = taraweehSetIndex
        activeTaraweehPriorRakats = if (isTaraweeh) taraweehPriorRakats.coerceAtLeast(0) else 0
        checkpointSequence = 0L
        lastCheckpointSajdasInCurrent = 0
        lastMissedSujoodWarnings = 0
        lastUiPushMs = 0L
        lastLiveMirrorPushMs = 0L
        lastCheckpointSaveMs = 0L
        gapPauseTriggered = false

        val uiState = WearSessionCoordinator.state.value
        val wrist = uiState.wristSide
        val crown = uiState.crownOrientation
        val handStyle = uiState.handStyle
        val anchors = WearCalibrationStore.loadAnchorsOrDefault(handStyle)

        val config = SessionConfig(
            prayer = prayer,
            captureSource = CaptureSource.WATCH_WRIST,
            wristSide = wrist,
            crownOrientation = crown,
            handStyle = handStyle,
        )

        val initialConfidence = if (wasInterruptedUncertain) {
            CounterConfidence.UNCERTAIN
        } else {
            CounterConfidence.HIGH
        }
        val newEngine = WatchPrayerRecognitionEngine(
            config = config,
            anchors = anchors,
            initialConfidence = initialConfidence,
        )

        val startingCompleted = when {
            initialCompletedOverride >= 0 -> initialCompletedOverride.coerceIn(0, 20)
            activeMasbuqOffset > 0 -> activeMasbuqOffset
            else -> 0
        }
        if (startingCompleted > 0) {
            newEngine.startFrom(startingCompleted + 1)
        }
        lastOngoingCompleted = startingCompleted

        // Start foreground service + OngoingActivity BEFORE acquiring sensor wake lock
        val notification = buildForegroundNotificationAndOngoingActivity(
            prayerName = localizedOngoingPrayerName(),
            completed = startingCompleted,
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
            stopTrackingAndSelf(routeToReview = false)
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

            persistCheckpoint(newEngine.currentSnapshot.counter, System.currentTimeMillis())

            WearSessionCoordinator.onSessionStarted(
                sessionId = activeSessionId,
                prayer = prayer,
                initialCompleted = startingCompleted,
                masbuqOffset = activeMasbuqOffset,
                isTaraweeh = isTaraweeh,
                taraweehSetIndex = taraweehSetIndex,
                isRecordingCsv = recordingUuid != null,
                recordingUuid = recordingUuid,
                initialConfidence = initialConfidence,
                taraweehPriorCompletedRakats = activeTaraweehPriorRakats,
            )

            WearSyncManager.sendLiveMirrorBestEffort(
                context = this,
                sessionId = activeSessionId,
                prayerId = prayer.id,
                prayerName = prayer.name,
                completedRakats = startingCompleted,
                targetRakats = prayer.rakats,
                sajdasInCurrent = 0,
                posture = newEngine.currentSnapshot.stableLabel,
                confidence = newEngine.currentSnapshot.counter.confidence,
                isActive = true,
                taraweehSetNumber = if (activeIsTaraweeh) activeTaraweehSetIndex else 0,
                taraweehCumulativeRakats = if (activeIsTaraweeh) activeTaraweehPriorRakats + startingCompleted else 0,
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
            val hapticMode = WearSessionCoordinator.state.value.settings.hapticMode
            WearHapticEngine.vibrateRakat(
                context = this,
                mode = hapticMode,
                completedRakats = c.completed,
                reachedTarget = step.reachedTarget,
            )
            persistCheckpoint(c, System.currentTimeMillis())
        }

        if (c.missedSujoodWarnings > lastMissedSujoodWarnings) {
            lastMissedSujoodWarnings = c.missedSujoodWarnings
            val settings = WearSessionCoordinator.state.value.settings
            WearHapticEngine.vibrateMissedSujoodWarning(
                context = this,
                mode = settings.hapticMode,
                warningEnabled = settings.missedSujoodWarningEnabled,
            )
        }

        if (snap.gapDetected && !gapPauseTriggered) {
            gapPauseTriggered = true
            val cp = persistCheckpoint(c, System.currentTimeMillis())
            val hapticMode = WearSessionCoordinator.state.value.settings.hapticMode
            WearHapticEngine.vibrateGapAlert(this, hapticMode)
            WearSessionCoordinator.onSensorGapDetected(
                checkpoint = cp,
                masbuqOffset = activeMasbuqOffset,
                taraweehSetIndex = activeTaraweehSetIndex,
                taraweehPriorCompletedRakats = if (activeIsTaraweeh) activeTaraweehPriorRakats else 0,
            )
            // Pause sensors & foreground service cleanly so W7 can Resume, Review, or Discard
            pauseForGapOnSensorThread()
            return
        }

        if (c.completed != lastOngoingCompleted) {
            lastOngoingCompleted = c.completed
            updateOngoingActivityStatus(localizedOngoingPrayerName(), c.completed, c.target)
        }

        val wallNow = System.currentTimeMillis()
        // Persist immediately on Sujood state changes (and rakat completion above); otherwise 30s heartbeat
        if (c.sajdasInCurrent != lastCheckpointSajdasInCurrent ||
            (wallNow - lastCheckpointSaveMs) >= CHECKPOINT_INTERVAL_MS
        ) {
            persistCheckpoint(c, wallNow)
        }

        // Push UI state immediately on posture/rakat/warning changes or at ~4 Hz for telemetry
        if (step.postureChanged || step.rakatCompleted || (nowMs - lastUiPushMs) >= UI_THROTTLE_MS) {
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

        // Best-effort live mirror to Phone (on posture/rakat change or every 1s; Bluetooth drop never affects Watch)
        if (step.postureChanged || step.rakatCompleted || (nowMs - lastLiveMirrorPushMs) >= LIVE_MIRROR_THROTTLE_MS) {
            lastLiveMirrorPushMs = nowMs
            WearSyncManager.sendLiveMirrorBestEffort(
                context = this,
                sessionId = activeSessionId,
                prayerId = activePrayer.id,
                prayerName = activePrayer.name,
                completedRakats = c.completed,
                targetRakats = c.target,
                sajdasInCurrent = c.sajdasInCurrent,
                posture = snap.stableLabel,
                confidence = c.confidence,
                isActive = true,
                taraweehSetNumber = if (activeIsTaraweeh) activeTaraweehSetIndex else 0,
                taraweehCumulativeRakats = if (activeIsTaraweeh) activeTaraweehPriorRakats + c.completed else 0,
            )
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No-op
    }

    private fun advanceTaraweehSetOnSensorThread() {
        val eng = engine ?: return
        val nowWall = System.currentTimeMillis()
        val c = eng.currentSnapshot.counter
        val priorBeforeSet = activeTaraweehPriorRakats
        if (c.completed > 0) {
            val setSessionId = activeSessionId.ifBlank { UUID.randomUUID().toString() }
            val cumulativeAfterSet = priorBeforeSet + c.completed
            PrayerHistoryRepository.upsertSession(
                sessionId = setSessionId,
                prayerName = "${activePrayer.name} #$activeTaraweehSetIndex",
                completedRakats = c.completed,
                targetRakats = c.target,
                missedRukuCount = c.rakatsWithoutRuku,
                timestampMillis = nowWall,
            )
            SessionAuditRepository.upsertAudit(
                SessionAuditMetadata(
                    sessionId = setSessionId,
                    captureSourceKey = CaptureSource.WATCH_WRIST.storageKey,
                    rawCompletedRakats = c.completed,
                    confidenceKey = c.confidence.name,
                    correctionEvents = emptyList(),
                    masbuqOffset = activeMasbuqOffset,
                    taraweehSetNumber = activeTaraweehSetIndex,
                    taraweehCumulativeRakats = cumulativeAfterSet,
                ),
            )
            WearSyncManager.pushCompletedSession(
                context = this,
                draft = ReviewDraft(
                    sessionId = setSessionId,
                    prayer = activePrayer,
                    rawCompletedRakats = c.completed,
                    adjustedCompletedRakats = c.completed,
                    targetRakats = c.target,
                    confidence = c.confidence,
                    missedRukuCount = c.rakatsWithoutRuku,
                    missedSujoodWarnings = c.missedSujoodWarnings,
                    isTaraweeh = true,
                    taraweehSetIndex = activeTaraweehSetIndex,
                    taraweehPriorCompletedRakats = priorBeforeSet,
                    masbuqOffset = activeMasbuqOffset,
                ),
                timestampMillis = nowWall,
            )
            activeTaraweehPriorRakats = cumulativeAfterSet
        }
        activeTaraweehSetIndex += 1
        activeMasbuqOffset = 0
        activeSessionId = UUID.randomUUID().toString()
        activeSessionStartedWallMs = nowWall
        lastOngoingCompleted = 0
        lastCheckpointSajdasInCurrent = 0
        lastMissedSujoodWarnings = 0
        eng.reset()
        persistCheckpoint(eng.currentSnapshot.counter, nowWall)
        updateOngoingActivityStatus(localizedOngoingPrayerName(), 0, activePrayer.rakats)
        WearHapticEngine.vibrateTaraweehSet(this, WearSessionCoordinator.state.value.settings.hapticMode)
        WearSessionCoordinator.onTaraweehSetAdvanced(
            newSessionId = activeSessionId,
            newSetIndex = activeTaraweehSetIndex,
            targetRakats = activePrayer.rakats,
            taraweehPriorCompletedRakats = activeTaraweehPriorRakats,
        )
        WearSyncManager.sendLiveMirrorBestEffort(
            context = this,
            sessionId = activeSessionId,
            prayerId = activePrayer.id,
            prayerName = activePrayer.name,
            completedRakats = 0,
            targetRakats = activePrayer.rakats,
            sajdasInCurrent = 0,
            posture = com.namazcounter.domain.PostureLabel.UNKNOWN,
            confidence = CounterConfidence.HIGH,
            isActive = true,
            taraweehSetNumber = activeTaraweehSetIndex,
            taraweehCumulativeRakats = activeTaraweehPriorRakats,
        )
    }

    private fun pauseForGapOnSensorThread() {
        sensorManager?.unregisterListener(this)
        val rec = csvRecorder
        if (rec != null && rec.isRecording) {
            rec.stop(expectedRakats = activePrayer.rakats)
        }
        val currentCounter = engine?.currentSnapshot?.counter
        if (currentCounter != null) {
            WearSyncManager.sendLiveMirrorBestEffort(
                context = this,
                sessionId = activeSessionId,
                prayerId = activePrayer.id,
                prayerName = activePrayer.name,
                completedRakats = currentCounter.completed,
                targetRakats = currentCounter.target,
                sajdasInCurrent = currentCounter.sajdasInCurrent,
                posture = com.namazcounter.domain.PostureLabel.UNKNOWN,
                confidence = currentCounter.confidence,
                isActive = false,
                taraweehSetNumber = if (activeIsTaraweeh) activeTaraweehSetIndex else 0,
                taraweehCumulativeRakats = if (activeIsTaraweeh) activeTaraweehPriorRakats + currentCounter.completed else 0,
            )
        }
        engine = null
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        ongoingActivity = null
        postGapPausedNotification()
        stopSelf()
    }

    private fun persistCheckpoint(counter: CounterState, wallNowMs: Long): SessionCheckpoint {
        lastCheckpointSaveMs = wallNowMs
        lastCheckpointSajdasInCurrent = counter.sajdasInCurrent
        checkpointSequence += 1L
        val cp = SessionCheckpoint(
            sessionId = activeSessionId.ifBlank { UUID.randomUUID().toString() },
            prayerId = activePrayer.id,
            prayerName = activePrayer.name,
            targetRakats = counter.target,
            completedRakats = counter.completed,
            sajdasInCurrent = counter.sajdasInCurrent,
            rukuSeenInCurrent = counter.rukuSeenInCurrent,
            qiyamSeenInCurrent = counter.qiyamSeenInCurrent,
            jalsaSeenInCurrent = counter.jalsaSeenInCurrent,
            rakatsWithoutRuku = counter.rakatsWithoutRuku,
            captureSourceKey = CaptureSource.WATCH_WRIST.storageKey,
            startedAtMs = activeSessionStartedWallMs.takeIf { it > 0L } ?: wallNowMs,
            updatedAtMs = wallNowMs,
            sequenceNumber = checkpointSequence,
        )
        WearCheckpointStore.save(
            checkpoint = cp,
            masbuqOffset = activeMasbuqOffset,
            taraweehSetIndex = if (activeIsTaraweeh) activeTaraweehSetIndex else 0,
            taraweehPriorCompletedRakats = if (activeIsTaraweeh) activeTaraweehPriorRakats else 0,
        )
        return cp
    }

    private fun applyManualAdjustmentOnSensorThread(delta: Int) {
        val eng = engine ?: return
        val snap = eng.adjust(delta)
        val c = snap.counter
        lastOngoingCompleted = c.completed
        persistCheckpoint(c, System.currentTimeMillis())
        updateOngoingActivityStatus(localizedOngoingPrayerName(), c.completed, c.target)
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

    private fun stopTrackingAndSelf(routeToReview: Boolean) {
        stopActiveSensorsAndRecorderSync(routeToReview = routeToReview, isReplacingSession = false)
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        ongoingActivity = null
        stopSelf()
    }

    private fun stopActiveSensorsAndRecorderSync(
        routeToReview: Boolean,
        isReplacingSession: Boolean = false,
    ) {
        sensorManager?.unregisterListener(this)
        val handler = sensorHandler
        if (handler != null && sensorThread?.isAlive == true && Thread.currentThread() !== sensorThread) {
            val latch = java.util.concurrent.CountDownLatch(1)
            handler.post {
                try {
                    finalizeEngineAndRecorderOnSensorThread(routeToReview, isReplacingSession)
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
            finalizeEngineAndRecorderOnSensorThread(routeToReview, isReplacingSession)
        }
    }

    private fun finalizeEngineAndRecorderOnSensorThread(
        routeToReview: Boolean,
        isReplacingSession: Boolean,
    ) {
        val nowMs = SystemClock.elapsedRealtimeNanos() / 1_000_000L
        val eng = engine
        val result = eng?.stopSession(endedAtMs = nowMs)
        engine = null

        val reviewDraft = if (result != null && routeToReview) {
            ReviewDraft(
                sessionId = activeSessionId.ifBlank { UUID.randomUUID().toString() },
                prayer = result.prayer,
                rawCompletedRakats = result.completedRakats,
                adjustedCompletedRakats = result.completedRakats,
                targetRakats = result.targetRakats,
                confidence = result.confidence,
                missedRukuCount = result.missedRukuCount,
                missedSujoodWarnings = result.missedSujoodWarnings,
                isTaraweeh = activeIsTaraweeh,
                taraweehSetIndex = if (activeIsTaraweeh) activeTaraweehSetIndex else 0,
                taraweehPriorCompletedRakats = if (activeIsTaraweeh) activeTaraweehPriorRakats else 0,
                masbuqOffset = activeMasbuqOffset,
            )
        } else {
            null
        }

        val rec = csvRecorder
        val summary = if (rec != null && rec.isRecording) {
            rec.stop(expectedRakats = result?.targetRakats ?: activePrayer.rakats)
        } else {
            null
        }
        val savedCount = rec?.savedRecordingCount() ?: 0

        if (result != null) {
            WearSyncManager.sendLiveMirrorBestEffort(
                context = this,
                sessionId = activeSessionId,
                prayerId = result.prayer.id,
                prayerName = result.prayer.name,
                completedRakats = result.completedRakats,
                targetRakats = result.targetRakats,
                sajdasInCurrent = 0,
                posture = com.namazcounter.domain.PostureLabel.UNKNOWN,
                confidence = result.confidence,
                isActive = false,
                taraweehSetNumber = if (activeIsTaraweeh) activeTaraweehSetIndex else 0,
                taraweehCumulativeRakats = if (activeIsTaraweeh) activeTaraweehPriorRakats + result.completedRakats else 0,
            )
        }

        if (summary != null) {
            WearSyncManager.transferDebugTraceBestEffort(
                context = this,
                filesDir = filesDir,
                sessionUuid = summary.sessionUuid,
            )
        }

        WearSessionCoordinator.onSessionStoppedForReview(
            reviewDraft = reviewDraft,
            lastRecordingUuid = summary?.sessionUuid,
            savedRecordingsCount = savedCount,
            routeToReview = routeToReview,
            isReplacingSession = isReplacingSession,
        )
    }

    private fun cleanupResourcesSync() {
        stopActiveSensorsAndRecorderSync(routeToReview = false, isReplacingSession = false)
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
        val ongoingChannel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.wear_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.wear_channel_description)
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        val gapAlertChannel = NotificationChannel(
            CHANNEL_GAP_ALERT_ID,
            getString(R.string.wear_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = getString(R.string.wear_channel_description)
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(ongoingChannel)
        nm.createNotificationChannel(gapAlertChannel)
    }

    private fun postGapPausedNotification() {
        try {
            ensureNotificationChannel()
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val strings = WearLocalization.forLanguage(WearSessionCoordinator.state.value.settings.language)
            val notification = NotificationCompat.Builder(this, CHANNEL_GAP_ALERT_ID)
                .setSmallIcon(R.drawable.ic_ongoing_prayer)
                .setContentTitle(strings.appTitle)
                .setContentText(strings.gapPausedNotification)
                .setContentIntent(createOpenActivityPendingIntent())
                .setAutoCancel(true)
                .setOngoing(false)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setSilent(true)
                .build()
            nm.notify(GAP_ALERT_NOTIFICATION_ID, notification)
        } catch (_: Throwable) {
            // Safe fallback if notification permission was denied
        }
    }

    private fun cancelGapAlertNotification() {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(GAP_ALERT_NOTIFICATION_ID)
        } catch (_: Throwable) {
            // Best-effort cleanup
        }
    }

    private fun localizedOngoingPrayerName(): String {
        val strings = WearLocalization.forLanguage(WearSessionCoordinator.state.value.settings.language)
        val base = strings.prayerName(activePrayer.id, activePrayer.name)
        return if (activeIsTaraweeh) "$base ${strings.ltrToken("#$activeTaraweehSetIndex")}" else base
    }

    private fun buildForegroundNotificationAndOngoingActivity(
        prayerName: String,
        completed: Int,
        target: Int,
    ): Notification {
        val notificationBuilder = buildNotificationBuilder(prayerName, completed, target)
        val pendingIntent = createOpenActivityPendingIntent()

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

    private fun createOpenActivityPendingIntent(): PendingIntent {
        val openIntent = Intent(this, WearMainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildNotificationBuilder(
        prayerName: String,
        completed: Int,
        target: Int,
    ): NotificationCompat.Builder {
        val strings = WearLocalization.forLanguage(WearSessionCoordinator.state.value.settings.language)
        val countToken = strings.ltrToken("$completed/$target")
        val contentText = "$prayerName • $countToken"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_ongoing_prayer)
            .setContentTitle(strings.appTitle)
            .setContentText(contentText)
            .setContentIntent(createOpenActivityPendingIntent())
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSilent(true)
    }

    private fun updateOngoingActivityStatus(prayerName: String, completed: Int, target: Int) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val builder = buildNotificationBuilder(prayerName, completed, target)
            val ongoing = ongoingActivity
            if (ongoing != null) {
                ongoing.update(applicationContext, buildOngoingStatus(prayerName, completed, target))
            }
            nm?.notify(NOTIFICATION_ID, builder.build())
        } catch (_: Throwable) {
            // Safe fallback if watch launcher is unavailable
        }
    }

    private fun buildOngoingStatus(prayerName: String, completed: Int, target: Int): Status {
        val strings = WearLocalization.forLanguage(WearSessionCoordinator.state.value.settings.language)
        return Status.Builder()
            .addTemplate(getString(R.string.wear_ongoing_status_template))
            .addPart("prayer", Status.TextPart(prayerName))
            .addPart("count", Status.TextPart(strings.ltrToken("$completed/$target")))
            .build()
    }

    companion object {
        const val ACTION_START = "com.namazcounter.wear.action.START_TRACKING"
        const val ACTION_STOP = "com.namazcounter.wear.action.STOP_TRACKING"
        const val ACTION_TARAWEEH_NEXT_SET = "com.namazcounter.wear.action.TARAWEEH_NEXT_SET"

        const val EXTRA_PRAYER_ID = "extra_prayer_id"
        const val EXTRA_PRAYER_NAME = "extra_prayer_name"
        const val EXTRA_TARGET_RAKATS = "extra_target_rakats"
        const val EXTRA_MASBUQ_OFFSET = "extra_masbuq_offset"
        const val EXTRA_INITIAL_COMPLETED = "extra_initial_completed"
        const val EXTRA_SESSION_ID = "extra_session_id"
        const val EXTRA_IS_TARAWEEH = "extra_is_taraweeh"
        const val EXTRA_TARAWEEH_SET_INDEX = "extra_taraweeh_set_index"
        const val EXTRA_TARAWEEH_PRIOR_RAKATS = "extra_taraweeh_prior_rakats"
        const val EXTRA_INITIAL_CONFIDENCE_UNCERTAIN = "extra_initial_confidence_uncertain"
        const val EXTRA_RECORD_CSV = "extra_record_csv"
        const val EXTRA_ROUTE_TO_REVIEW = "extra_route_to_review"

        private const val CHANNEL_ID = "wear_prayer_session"
        private const val CHANNEL_GAP_ALERT_ID = "wear_prayer_gap_alert"
        private const val NOTIFICATION_ID = 4101
        private const val GAP_ALERT_NOTIFICATION_ID = 4102
        private const val WAKE_LOCK_TAG = "NamazCounter:WearPrayerSensorLock"
        private const val WAKE_LOCK_TIMEOUT_MS = 120L * 60L * 1_000L // 120 minutes bounded timeout

        // 50 Hz (20_000 us) for Stage 1 recording; 25 Hz (40_000 us) for normal battery-lean mode
        private const val RECORDING_RATE_HZ = 50
        private const val NORMAL_RATE_HZ = 25
        private const val RECORDING_PERIOD_US = 20_000
        private const val NORMAL_PERIOD_US = 40_000
        private const val MAX_REPORT_LATENCY_US = 0
        private const val UI_THROTTLE_MS = 250L
        private const val LIVE_MIRROR_THROTTLE_MS = 1_000L
        private const val CHECKPOINT_INTERVAL_MS = 30_000L

        fun start(
            context: Context,
            prayer: Prayer,
            masbuqOffset: Int = 0,
            initialCompleted: Int = -1,
            resumeSessionId: String? = null,
            isTaraweeh: Boolean = prayer.id == "taraweeh",
            taraweehSetIndex: Int = 1,
            taraweehPriorCompletedRakats: Int = 0,
            wasInterruptedUncertain: Boolean = false,
            recordCsv: Boolean = false,
        ) {
            val intent = Intent(context, WearPrayerSensorService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PRAYER_ID, prayer.id)
                putExtra(EXTRA_PRAYER_NAME, prayer.name)
                putExtra(EXTRA_TARGET_RAKATS, prayer.rakats)
                putExtra(EXTRA_MASBUQ_OFFSET, masbuqOffset.coerceIn(0, 3))
                putExtra(EXTRA_INITIAL_COMPLETED, initialCompleted)
                if (!resumeSessionId.isNullOrBlank()) {
                    putExtra(EXTRA_SESSION_ID, resumeSessionId)
                }
                putExtra(EXTRA_IS_TARAWEEH, isTaraweeh)
                putExtra(EXTRA_TARAWEEH_SET_INDEX, taraweehSetIndex.coerceAtLeast(1))
                putExtra(EXTRA_TARAWEEH_PRIOR_RAKATS, taraweehPriorCompletedRakats.coerceAtLeast(0))
                putExtra(EXTRA_INITIAL_CONFIDENCE_UNCERTAIN, wasInterruptedUncertain)
                putExtra(EXTRA_RECORD_CSV, recordCsv)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun nextTaraweehSet(context: Context) {
            val intent = Intent(context, WearPrayerSensorService::class.java).apply {
                action = ACTION_TARAWEEH_NEXT_SET
            }
            context.startService(intent)
        }

        fun stop(context: Context, routeToReview: Boolean = true) {
            val intent = Intent(context, WearPrayerSensorService::class.java).apply {
                action = ACTION_STOP
                putExtra(EXTRA_ROUTE_TO_REVIEW, routeToReview)
            }
            context.startService(intent)
        }
    }
}
