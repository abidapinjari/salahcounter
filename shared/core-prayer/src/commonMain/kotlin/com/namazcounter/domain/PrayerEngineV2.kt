package com.namazcounter.domain

/**
 * Pure Kotlin stdlib session configuration for v2 prayer recognition across phone and watch sources.
 */
data class SessionConfig(
    val prayer: Prayer,
    val captureSource: CaptureSource = CaptureSource.CAMERA,
    val wristSide: WristSide = WristSide.LEFT,
    val crownOrientation: CrownOrientation = CrownOrientation.CROWN_RIGHT,
    val handStyle: PrayerHandStyle = PrayerHandStyle.FOLDED_CHEST,
    val minHoldMs: Long = 600L,
    val graceMs: Long = 1200L,
    val maxSensorGapMs: Long = 1500L,
) {
    fun calibrationTemplate(): CalibrationTemplates =
        CalibrationTemplates.defaultFor(captureSource, handStyle)
}

/**
 * Immutable snapshot emitted by [PrayerRecognitionEngine] after each processed observation.
 */
data class RecognitionSnapshot(
    val timestampMs: Long,
    val rawLabel: PostureLabel,
    val stableLabel: PostureLabel,
    val uiPosture: Posture,
    val counter: CounterState,
    val confidence: Float = 1f,
    val gapDetected: Boolean = false,
    val guardBlocking: Boolean = false,
)

/**
 * Outcome of a single deterministic step in [PrayerRecognitionEngine], reporting state and
 * whether a posture transition or rakat completion occurred on this step.
 */
data class EngineStepResult(
    val snapshot: RecognitionSnapshot,
    val postureChanged: Boolean,
    val rakatCompleted: Boolean,
    val reachedTarget: Boolean,
)

/**
 * Final summary produced when a [PrayerRecognitionEngine] session finishes.
 */
data class PrayerSessionResult(
    val prayer: Prayer,
    val captureSource: CaptureSource,
    val completedRakats: Int,
    val targetRakats: Int,
    val missedRukuCount: Int,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val reachedTarget: Boolean,
    val confidence: CounterConfidence = CounterConfidence.HIGH,
    val missedSujoodWarnings: Int = 0,
) {
    val durationMs: Long
        get() = (endedAtMs - startedAtMs).coerceAtLeast(0L)
}

/**
 * Pure Kotlin stdlib synchronous contract for prayer recognition engines across phone and wearable
 * targets. Implementations coordinate gap detection, stabilization, and [RakatCounter] without
 * coroutines, serialization, or platform dependencies.
 */
interface PrayerRecognitionEngine {
    val config: SessionConfig
    val currentSnapshot: RecognitionSnapshot

    fun stepPosture(
        rawLabel: PostureLabel,
        nowMs: Long,
        confidence: Float = 1f,
        guardBlocking: Boolean = false,
    ): EngineStepResult

    fun adjust(delta: Int): RecognitionSnapshot
    fun startFrom(rakatNumber: Int): RecognitionSnapshot
    fun stopSession(endedAtMs: Long = currentSnapshot.timestampMs): PrayerSessionResult
    fun reset()
    fun finish(endedAtMs: Long): PrayerSessionResult

    companion object {
        /** Factory preserving direct `PrayerRecognitionEngine(config)` construction semantics. */
        operator fun invoke(config: SessionConfig): PrayerRecognitionEngine =
            DefaultPrayerRecognitionEngine(config)
    }
}

/**
 * Default synchronous [PrayerRecognitionEngine] driven by pre-classified [PostureLabel] inputs
 * (e.g., camera pose frames or phone pocket posture streams).
 */
class DefaultPrayerRecognitionEngine(
    override val config: SessionConfig,
) : PrayerRecognitionEngine {
    private val stabilizer = PostureStabilizer(
        minHoldMs = config.minHoldMs,
        graceMs = config.graceMs,
    )
    private val counter = RakatCounter(
        target = config.prayer.rakats,
        allowRiseRearm = false,
    )
    private val gapDetector = SensorGapDetector(
        maxGapMs = config.maxSensorGapMs,
        enforceMinRate = false,
    )
    private val movementGraph = PostureMovementGraph()

    /** Adaptive prayer tempo snapshot learned from confirmed posture transitions. */
    val adaptiveTempo: AdaptivePrayerTempo
        get() = movementGraph.tempoSnapshot()

    private var startedAtMs: Long = -1L
    private var lastSnapshot: RecognitionSnapshot = RecognitionSnapshot(
        timestampMs = 0L,
        rawLabel = PostureLabel.UNKNOWN,
        stableLabel = PostureLabel.UNKNOWN,
        uiPosture = Posture.UNKNOWN,
        counter = counter.state,
        confidence = 0f,
    )

    override val currentSnapshot: RecognitionSnapshot
        get() = lastSnapshot

    override fun stepPosture(
        rawLabel: PostureLabel,
        nowMs: Long,
        confidence: Float,
        guardBlocking: Boolean,
    ): EngineStepResult {
        if (counter.state.sessionStopped) {
            return EngineStepResult(
                snapshot = lastSnapshot,
                postureChanged = false,
                rakatCompleted = false,
                reachedTarget = lastSnapshot.counter.completed >= lastSnapshot.counter.target,
            )
        }
        if (startedAtMs < 0L) {
            startedAtMs = nowMs
        }

        val gapStatus = gapDetector.onSample(nowMs)
        if (gapStatus.isOutOfOrder) {
            return EngineStepResult(
                snapshot = lastSnapshot,
                postureChanged = false,
                rakatCompleted = false,
                reachedTarget = lastSnapshot.counter.completed >= lastSnapshot.counter.target,
            )
        }

        if (guardBlocking) {
            stabilizer.reset()
            movementGraph.clearActiveTransition()
            val nextCounter = if (gapStatus.hasGap) {
                counter.freezeOnGap()
            } else {
                counter.clearLastPosture()
                counter.state
            }
            val blocked = RecognitionSnapshot(
                timestampMs = nowMs,
                rawLabel = rawLabel,
                stableLabel = PostureLabel.UNKNOWN,
                uiPosture = Posture.UNKNOWN,
                counter = nextCounter,
                confidence = if (gapStatus.hasGap) 0f else confidence.coerceIn(0f, 1f),
                gapDetected = gapStatus.hasGap,
                guardBlocking = true,
            )
            lastSnapshot = blocked
            return EngineStepResult(
                snapshot = blocked,
                postureChanged = false,
                rakatCompleted = false,
                reachedTarget = nextCounter.completed >= nextCounter.target,
            )
        }

        if (gapStatus.hasGap) {
            stabilizer.reset()
            movementGraph.clearActiveTransition()
            counter.freezeOnGap()
        }

        val prevUiPosture = lastSnapshot.uiPosture
        val prevCompleted = counter.state.completed
        val clampedConfidence = confidence.coerceIn(0f, 1f)
        val rawUiPosture = rawLabel.toUiPosture()
        val filteredRaw = movementGraph.filterRawPosture(
            raw = rawUiPosture,
            nowMs = nowMs,
            quality = clampedConfidence,
            isUpwardRise = false,
        )
        val stableUiPosture = stabilizer.update(filteredRaw, nowMs)
        val validatedConfidence = movementGraph.validateTransitionConfidence(
            from = prevUiPosture,
            to = stableUiPosture,
            signalQuality = clampedConfidence,
        )
        val nextCounter = advanceCounterWithMovementGraph(
            counter = counter,
            movementGraph = movementGraph,
            prevUiPosture = prevUiPosture,
            stableUiPosture = stableUiPosture,
            prevCompleted = prevCompleted,
            validatedConfidence = validatedConfidence,
            nowMs = nowMs,
        )

        val stableLabel = when {
            stableUiPosture == Posture.UNKNOWN -> PostureLabel.UNKNOWN
            stableUiPosture == rawUiPosture -> rawLabel
            stableUiPosture == prevUiPosture -> lastSnapshot.stableLabel
            else -> PostureLabel.fromUiPosture(stableUiPosture)
        }

        val snapshot = RecognitionSnapshot(
            timestampMs = nowMs,
            rawLabel = rawLabel,
            stableLabel = stableLabel,
            uiPosture = stableUiPosture,
            counter = nextCounter,
            confidence = validatedConfidence,
            gapDetected = gapStatus.hasGap,
            guardBlocking = false,
        )
        lastSnapshot = snapshot

        val rakatCompleted = nextCounter.completed > prevCompleted
        val postureChanged = stableUiPosture != Posture.UNKNOWN && stableUiPosture != prevUiPosture
        return EngineStepResult(
            snapshot = snapshot,
            postureChanged = postureChanged,
            rakatCompleted = rakatCompleted,
            reachedTarget = nextCounter.completed >= nextCounter.target,
        )
    }

    override fun adjust(delta: Int): RecognitionSnapshot {
        val nextCounter = counter.adjust(delta)
        lastSnapshot = lastSnapshot.copy(counter = nextCounter)
        return lastSnapshot
    }

    override fun startFrom(rakatNumber: Int): RecognitionSnapshot {
        val nextCounter = counter.startFrom(rakatNumber)
        lastSnapshot = lastSnapshot.copy(counter = nextCounter)
        return lastSnapshot
    }

    override fun stopSession(endedAtMs: Long): PrayerSessionResult {
        val stopped = counter.stopSession()
        stabilizer.reset()
        movementGraph.clearActiveTransition()
        lastSnapshot = lastSnapshot.copy(
            timestampMs = endedAtMs,
            stableLabel = PostureLabel.UNKNOWN,
            uiPosture = Posture.UNKNOWN,
            counter = stopped,
        )
        return finish(endedAtMs)
    }

    override fun reset() {
        stabilizer.reset()
        movementGraph.reset()
        counter.reset()
        gapDetector.reset()
        startedAtMs = -1L
        lastSnapshot = RecognitionSnapshot(
            timestampMs = 0L,
            rawLabel = PostureLabel.UNKNOWN,
            stableLabel = PostureLabel.UNKNOWN,
            uiPosture = Posture.UNKNOWN,
            counter = counter.state,
            confidence = 0f,
        )
    }

    override fun finish(endedAtMs: Long): PrayerSessionResult {
        val start = if (startedAtMs >= 0L) startedAtMs else endedAtMs
        val c = counter.state
        return PrayerSessionResult(
            prayer = config.prayer,
            captureSource = config.captureSource,
            completedRakats = c.completed,
            targetRakats = c.target,
            missedRukuCount = c.rakatsWithoutRuku,
            startedAtMs = start,
            endedAtMs = endedAtMs.coerceAtLeast(start),
            reachedTarget = c.completed >= c.target && c.target > 0,
            confidence = c.confidence,
            missedSujoodWarnings = c.missedSujoodWarnings,
        )
    }
}

/**
 * Advances [counter] and [movementGraph] for a stabilized [stableUiPosture] step, transparently
 * inserting any anatomically required intermediate bridge posture (e.g. `QIYAM` on `JALSA -> RUKU`
 * or `SAJDA -> RUKU`) so fast rises never deadlock while keeping rakat-completion telemetry in
 * [movementGraph] accurate with zero heap allocations.
 */
internal fun advanceCounterWithMovementGraph(
    counter: RakatCounter,
    movementGraph: PostureMovementGraph,
    prevUiPosture: Posture,
    stableUiPosture: Posture,
    prevCompleted: Int,
    validatedConfidence: Float,
    nowMs: Long,
): CounterState {
    val bridgePosture = movementGraph.inferredBridgePosture(prevUiPosture, stableUiPosture)
    var completedAfterBridge = prevCompleted
    if (bridgePosture != Posture.UNKNOWN) {
        val afterBridge = counter.onPosture(bridgePosture, nowMs)
        val bridgeCompletedRakat = afterBridge.completed > prevCompleted
        movementGraph.recordStablePosture(
            stable = bridgePosture,
            nowMs = nowMs,
            quality = validatedConfidence,
            rakatCompletedNow = bridgeCompletedRakat,
        )
        completedAfterBridge = afterBridge.completed
    }
    val nextCounter = counter.onPosture(stableUiPosture, nowMs)
    movementGraph.recordStablePosture(
        stable = stableUiPosture,
        nowMs = nowMs,
        quality = validatedConfidence,
        rakatCompletedNow = nextCounter.completed > completedAfterBridge,
    )
    return nextCounter
}

