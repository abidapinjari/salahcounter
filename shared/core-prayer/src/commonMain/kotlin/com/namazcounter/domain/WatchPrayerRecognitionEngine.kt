package com.namazcounter.domain

/**
 * Synchronous Watch IMU prayer recognition engine implementing [PrayerRecognitionEngine].
 *
 * Pipeline (pure Kotlin stdlib, ZERO coroutines, ZERO barometer/altimeter dependency):
 * 1. [SensorGapDetector] (`delta > config.maxSensorGapMs`, default `1_500 ms`, or `< 10 Hz` sustained for `> 2_000 ms`) -> `freezeOnGap()`
 * 2. [WindowedMotionFeatures] fixed ring buffer with canonical wrist/crown normalization (zero per-sample allocations)
 * 3. [CalibratedAngularClassifier] (25° entry / 32° exit hysteresis, zero per-sample allocations)
 * 4. Verified upward-rise `TRANSITION` tracking (`>= 400 ms` within `<= 60_000 ms` of Sajda 1 exit -> opt-in rise re-arm)
 * 5. [PostureStabilizer] + timestamp-aware [RakatCounter] (`allowRiseRearm = true`)
 */
class WatchPrayerRecognitionEngine(
    override val config: SessionConfig,
    anchors: WatchPostureAnchors = WatchPostureAnchors.defaultFor(config.handStyle),
    entryThresholdDeg: Float = 25f,
    exitThresholdDeg: Float = 32f,
    gapMaxMs: Long = config.maxSensorGapMs,
    minSampleRateHz: Float = 10f,
    lowRateDurationMs: Long = 2_000L,
    initialConfidence: CounterConfidence = CounterConfidence.HIGH,
) : PrayerRecognitionEngine {

    private val features = WindowedMotionFeatures(capacity = 64, windowDurationMs = 500L)
    private val classifier = CalibratedAngularClassifier(
        anchors = anchors,
        entryThresholdDeg = entryThresholdDeg,
        exitThresholdDeg = exitThresholdDeg,
    )
    private val gapDetector = SensorGapDetector(
        maxGapMs = gapMaxMs,
        minRateHz = minSampleRateHz,
        lowRateDurationMs = lowRateDurationMs,
        enforceMinRate = true,
    )
    private val stabilizer = PostureStabilizer(
        minHoldMs = config.minHoldMs,
        graceMs = config.graceMs,
    )
    private val counter = RakatCounter(
        target = config.prayer.rakats,
        allowRiseRearm = true,
        initialConfidence = initialConfidence,
    )
    private val movementGraph = PostureMovementGraph()

    /** Adaptive prayer tempo snapshot learned from confirmed posture transitions. */
    val adaptiveTempo: AdaptivePrayerTempo
        get() = movementGraph.tempoSnapshot()

    private var startedAtMs: Long = -1L
    private var upwardTransitionStartMs: Long = -1L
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

    /** Current reusable motion features view (zero-allocation inspection for diagnostics). */
    val latestFeatures: MotionFeatureView
        get() = features.current

    /**
     * Synchronously processes a raw watch 9-axis IMU sample `(gravity, linearAccel, gyro)` at [nowMs].
     * Strictly ignores any barometer/altimeter channels.
     */
    fun processSample(
        gx: Float,
        gy: Float,
        gz: Float,
        ax: Float,
        ay: Float,
        az: Float,
        wx: Float,
        wy: Float,
        wz: Float,
        nowMs: Long,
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

        if (gapStatus.hasGap) {
            features.reset()
            classifier.reset()
            stabilizer.reset()
            movementGraph.clearActiveTransition()
            upwardTransitionStartMs = -1L
            val frozen = counter.freezeOnGap()
            // Still push the fresh sample into the reset ring buffer so recovery begins immediately
            features.push(
                gx = gx, gy = gy, gz = gz,
                ax = ax, ay = ay, az = az,
                wx = wx, wy = wy, wz = wz,
                timestampMs = nowMs,
                wrist = config.wristSide,
                crown = config.crownOrientation,
            )
            val snap = RecognitionSnapshot(
                timestampMs = nowMs,
                rawLabel = PostureLabel.UNKNOWN,
                stableLabel = PostureLabel.UNKNOWN,
                uiPosture = Posture.UNKNOWN,
                counter = frozen,
                confidence = 0f,
                gapDetected = true,
                guardBlocking = false,
            )
            lastSnapshot = snap
            return EngineStepResult(
                snapshot = snap,
                postureChanged = false,
                rakatCompleted = false,
                reachedTarget = frozen.completed >= frozen.target,
            )
        }

        val view = features.push(
            gx = gx, gy = gy, gz = gz,
            ax = ax, ay = ay, az = az,
            wx = wx, wy = wy, wz = wz,
            timestampMs = nowMs,
            wrist = config.wristSide,
            crown = config.crownOrientation,
        )
        val rawLabel = classifier.classify(view)
        val isUpwardRise = classifier.lastIsUpwardRise
        val conf = classifier.lastConfidence

        return advancePipeline(
            rawLabel = rawLabel,
            nowMs = nowMs,
            confidence = conf,
            isUpwardRise = isUpwardRise,
            gapDetected = false,
        )
    }

    /** Convenience adapter processing a [CanonicalMotionSample] (ignores `pressureHpa` / barometer). */
    fun processMotionSample(sample: CanonicalMotionSample): EngineStepResult =
        processSample(
            gx = sample.gravity.x,
            gy = sample.gravity.y,
            gz = sample.gravity.z,
            ax = sample.linearAccel.x,
            ay = sample.linearAccel.y,
            az = sample.linearAccel.z,
            wx = sample.gyroscope.x,
            wy = sample.gyroscope.y,
            wz = sample.gyroscope.z,
            nowMs = sample.timestampMs,
        )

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
            upwardTransitionStartMs = -1L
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
            upwardTransitionStartMs = -1L
            val frozen = counter.freezeOnGap()
            val snap = RecognitionSnapshot(
                timestampMs = nowMs,
                rawLabel = rawLabel,
                stableLabel = PostureLabel.UNKNOWN,
                uiPosture = Posture.UNKNOWN,
                counter = frozen,
                confidence = 0f,
                gapDetected = true,
                guardBlocking = false,
            )
            lastSnapshot = snap
            return EngineStepResult(
                snapshot = snap,
                postureChanged = false,
                rakatCompleted = false,
                reachedTarget = frozen.completed >= frozen.target,
            )
        }

        return advancePipeline(
            rawLabel = rawLabel,
            nowMs = nowMs,
            confidence = confidence.coerceIn(0f, 1f),
            isUpwardRise = rawLabel == PostureLabel.TRANSITION,
            gapDetected = false,
        )
    }

    private fun advancePipeline(
        rawLabel: PostureLabel,
        nowMs: Long,
        confidence: Float,
        isUpwardRise: Boolean,
        gapDetected: Boolean,
    ): EngineStepResult {
        val prevUiPosture = lastSnapshot.uiPosture
        val prevCompleted = counter.state.completed

        // Track verified upward-rise TRANSITION >= 400ms after Sajda 1 for opt-in rise re-arming.
        // Preserve timing across brief (<600ms) unstabilized JALSA dips so short transitions + brief
        // sitting between Sajda 1 and Sajda 2 never lose riseRearm.
        val inSajda1WaitingForRise = counter.state.sajdasInCurrent == 1 && !counter.state.jalsaSeenInCurrent
        val isRisingOrBriefJalsa = (rawLabel == PostureLabel.TRANSITION && isUpwardRise) ||
            rawLabel == PostureLabel.JALSA || rawLabel == PostureLabel.TASHAHHUD
        if (inSajda1WaitingForRise && isRisingOrBriefJalsa) {
            if (upwardTransitionStartMs < 0L) {
                upwardTransitionStartMs = nowMs
            }
            val riseDur = (nowMs - upwardTransitionStartMs).coerceAtLeast(0L)
            val wasArmed = counter.state.riseRearmArmed
            val updated = counter.onTransition(
                durationMs = riseDur,
                isUpwardRise = true,
                nowMs = nowMs,
            )
            if (!wasArmed && updated.riseRearmArmed) {
                // Reset stabilizer so Sajda 2 requires a genuine fresh hold after rise re-arming
                stabilizer.reset()
                movementGraph.clearActiveTransition()
            }
        } else if (!inSajda1WaitingForRise ||
            rawLabel == PostureLabel.SAJDA ||
            rawLabel == PostureLabel.QIYAM ||
            rawLabel == PostureLabel.ITIDAL ||
            rawLabel == PostureLabel.RUKU ||
            rawLabel == PostureLabel.UNKNOWN
        ) {
            upwardTransitionStartMs = -1L
        }

        val clampedConfidence = confidence.coerceIn(0f, 1f)
        val rawUiPosture = rawLabel.toUiPosture()
        val filteredRaw = movementGraph.filterRawPosture(
            raw = rawUiPosture,
            nowMs = nowMs,
            quality = clampedConfidence,
            isUpwardRise = isUpwardRise || rawLabel == PostureLabel.TRANSITION,
        )
        val stableUiPosture = stabilizer.update(filteredRaw, nowMs)
        val validatedConfidence = movementGraph.validateTransitionConfidence(
            from = prevUiPosture,
            to = stableUiPosture,
            signalQuality = clampedConfidence,
        )
        var completedBeforeTarget = prevCompleted
        if (!movementGraph.shouldAcceptStabilizedTransition(prevUiPosture, stableUiPosture)) {
            val bridge = movementGraph.inferredBridgePosture(prevUiPosture, stableUiPosture)
            if (bridge != Posture.UNKNOWN) {
                val bridgeCounter = counter.onPosture(bridge, nowMs)
                movementGraph.recordStablePosture(
                    stable = bridge,
                    nowMs = nowMs,
                    quality = validatedConfidence,
                    rakatCompletedNow = bridgeCounter.completed > prevCompleted,
                )
                completedBeforeTarget = bridgeCounter.completed
            }
        }
        val nextCounter = counter.onPosture(stableUiPosture, nowMs)
        movementGraph.recordStablePosture(
            stable = stableUiPosture,
            nowMs = nowMs,
            quality = validatedConfidence,
            rakatCompletedNow = nextCounter.completed > completedBeforeTarget,
        )

        val stableLabel = when {
            stableUiPosture == Posture.UNKNOWN -> PostureLabel.UNKNOWN
            nextCounter.inTashahhudLock && stableUiPosture == Posture.JALSA -> PostureLabel.TASHAHHUD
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
            gapDetected = gapDetected,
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
        upwardTransitionStartMs = -1L
        lastSnapshot = lastSnapshot.copy(
            timestampMs = endedAtMs,
            stableLabel = PostureLabel.UNKNOWN,
            uiPosture = Posture.UNKNOWN,
            counter = stopped,
        )
        return finish(endedAtMs)
    }

    override fun reset() {
        features.reset()
        classifier.reset()
        gapDetector.reset()
        stabilizer.reset()
        movementGraph.reset()
        counter.reset()
        startedAtMs = -1L
        upwardTransitionStartMs = -1L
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
