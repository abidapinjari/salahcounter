package com.namazcounter.domain

import com.namazcounter.domain.fusion.FusionEventType
import com.namazcounter.domain.fusion.FusionStepResult
import com.namazcounter.domain.fusion.UncertainRakatReason
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Real-time transition events emitted immediately even when the screen is locked. */
sealed interface SessionEvent {
    data class PostureChanged(val previous: Posture, val current: Posture, val nowMs: Long) : SessionEvent
    data class RakatCompleted(
        val completed: Int,
        val target: Int,
        val reachedTarget: Boolean,
        val nowMs: Long,
        val confidence: CounterConfidence = CounterConfidence.HIGH,
        val isBridgedOcclusion: Boolean = false,
        val isExtraBeyondTarget: Boolean = false,
    ) : SessionEvent
    data class UncertainRakat(
        val score: Float,
        val reason: String,
        val nowMs: Long,
        val reasonBits: Int = UncertainRakatReason.NONE,
    ) : SessionEvent
    data class MissedSujood(val nowMs: Long) : SessionEvent
    data class SajdaSahwDetected(val nowMs: Long) : SessionEvent
}

data class SessionState(
    val prayer: Prayer,
    val counter: CounterState,
    val posture: Posture = Posture.UNKNOWN,
    val personVisible: Boolean = false,
    val running: Boolean = true,
    val paused: Boolean = false,
)

/** Wires classifier -> movement graph -> stabilizer -> timestamp-aware counter. */
class PrayerSession(
    prayer: Prayer,
    private val classifier: PostureClassifier = PostureClassifier(),
    private val stabilizer: PostureStabilizer = PostureStabilizer(),
    private val absentAfterMs: Long = 2000,
    private val movementGraph: PostureMovementGraph = PostureMovementGraph(),
) {
    private var counter = RakatCounter(prayer.rakats)
    private var lastSeenAt = 0L

    /** Optional listener notified immediately on confirmed posture transitions and completed rakats. */
    var onEvent: ((SessionEvent) -> Unit)? = null

    /** Snapshot of learned adaptive prayer tempo & glitch-healing statistics. */
    val adaptiveTempo: AdaptivePrayerTempo
        get() = movementGraph.tempoSnapshot()

    private val _state = MutableStateFlow(
        SessionState(prayer = prayer, counter = counter.state)
    )
    val state: StateFlow<SessionState> = _state.asStateFlow()

    fun onFrame(frame: PoseFrame?, nowMs: Long) {
        val cur = _state.value
        if (!cur.running || cur.paused) return
        val raw = classifier.classify(frame)
        val rigQuality = if (raw == Posture.UNKNOWN) 0f else classifier.lastRigQuality
        val filteredRaw = movementGraph.filterRawPosture(
            raw = raw,
            nowMs = nowMs,
            quality = rigQuality,
            isUpwardRise = false,
        )
        if (frame != null && filteredRaw != Posture.UNKNOWN) {
            lastSeenAt = nowMs
        }
        val visible = (frame != null && filteredRaw != Posture.UNKNOWN) ||
            (lastSeenAt > 0L && nowMs - lastSeenAt <= absentAfterMs)
        val prevPosture = cur.posture
        val prevCompleted = cur.counter.completed
        val stable = stabilizer.update(filteredRaw, nowMs)
        val validatedQuality = movementGraph.validateTransitionConfidence(
            from = prevPosture,
            to = stable,
            signalQuality = rigQuality,
        )
        val c = advanceWithGraphBridge(
            prevPosture = prevPosture,
            stable = stable,
            prevCompleted = prevCompleted,
            validatedQuality = validatedQuality,
            nowMs = nowMs,
        )
        val nextPosture = if (visible) stable else Posture.UNKNOWN
        _state.value = cur.copy(
            counter = c,
            posture = nextPosture,
            personVisible = visible,
        )
        emitTransitions(prevPosture, nextPosture, prevCompleted, c, nowMs)
    }

    fun pause() {
        val cur = _state.value
        if (cur.paused) return
        stabilizer.reset()
        movementGraph.clearActiveTransition()
        counter.clearLastPosture()
        lastSeenAt = 0L
        _state.value = cur.copy(
            running = false,
            paused = true,
            posture = Posture.UNKNOWN,
            personVisible = false,
        )
    }

    fun resume() {
        val cur = _state.value
        if (!cur.paused && cur.running) return
        stabilizer.reset()
        movementGraph.clearActiveTransition()
        counter.clearLastPosture()
        lastSeenAt = 0L
        _state.value = cur.copy(
            running = true,
            paused = false,
            posture = Posture.UNKNOWN,
            personVisible = false,
        )
    }

    /**
     * Feeds a raw posture inferred by [SensorFusionPostureClassifier] (Pocket Mode or Prayer Mat Mode)
     * through the exact same [PostureMovementGraph], [PostureStabilizer], and timestamp-aware
     * [RakatCounter] pipeline used by Camera Mode.
     */
    fun onSensorPosture(
        raw: Posture,
        nowMs: Long,
        isSensorReady: Boolean,
        signalQuality: Float = 1f,
    ) {
        val cur = _state.value
        if (!cur.running || cur.paused) return
        if (!isSensorReady) {
            stabilizer.reset()
            movementGraph.clearActiveTransition()
            _state.value = cur.copy(posture = Posture.UNKNOWN, personVisible = false)
            return
        }
        val filteredRaw = movementGraph.filterRawPosture(
            raw = raw,
            nowMs = nowMs,
            quality = signalQuality,
            isUpwardRise = false,
        )
        if (filteredRaw != Posture.UNKNOWN) {
            lastSeenAt = nowMs
        }
        val prevPosture = cur.posture
        val prevCompleted = cur.counter.completed
        val stable = stabilizer.update(filteredRaw, nowMs)
        val validatedQuality = movementGraph.validateTransitionConfidence(
            from = prevPosture,
            to = stable,
            signalQuality = signalQuality,
        )
        val c = advanceWithGraphBridge(
            prevPosture = prevPosture,
            stable = stable,
            prevCompleted = prevCompleted,
            validatedQuality = validatedQuality,
            nowMs = nowMs,
        )
        _state.value = cur.copy(
            counter = c,
            posture = stable,
            personVisible = true,
        )
        emitTransitions(prevPosture, stable, prevCompleted, c, nowMs)
    }

    /**
     * Feeds a validated Detection V3 [FusionStepResult] directly into [RakatCounter] without
     * running [PostureStabilizer] or legacy [PostureMovementGraph.inferredBridgePosture] bridging.
     */
    fun onFusionResult(result: FusionStepResult) {
        val cur = _state.value
        if (!cur.running || cur.paused) return

        val nowMs = result.timestampMs
        val prevPosture = cur.posture
        val prevCompleted = cur.counter.completed
        val nextPosture = result.uiPosture
        val visible = if (result.mode == TrackingMode.CAMERA) {
            nextPosture != Posture.UNKNOWN || result.beliefConfidence >= 0.45f
        } else {
            true
        }
        if (visible && nextPosture != Posture.UNKNOWN) {
            lastSeenAt = nowMs
        }

        val c = when (result.eventType) {
            FusionEventType.GAP_FROZEN -> counter.applyFusionUpdate(
                sajdasInCurrent = 0,
                rukuSeenInCurrent = false,
                qiyamSeenInCurrent = false,
                jalsaSeenInCurrent = false,
                inTashahhudLock = false,
                gapFrozen = true,
            )
            FusionEventType.MISSED_SUJOOD_WARNING -> counter.applyFusionUpdate(
                sajdasInCurrent = 0,
                rukuSeenInCurrent = false,
                qiyamSeenInCurrent = result.qiyamSeenInCurrent,
                jalsaSeenInCurrent = false,
                inTashahhudLock = false,
                missedSujoodWarningAtMs = nowMs,
            )
            FusionEventType.RAKAT_COUNTED -> counter.applyFusionUpdate(
                sajdasInCurrent = result.sajdasInCurrent,
                rukuSeenInCurrent = result.rukuSeenInCurrent,
                qiyamSeenInCurrent = result.qiyamSeenInCurrent,
                jalsaSeenInCurrent = result.jalsaSeenInCurrent,
                inTashahhudLock = result.inTashahhudLock,
                rakatCompletedDelta = 1,
                rakatWithoutRuku = result.rakatWithoutRuku,
                confidence = result.lastRakatConfidence,
            )
            FusionEventType.UNCERTAIN_RAKAT -> counter.applyFusionUpdate(
                sajdasInCurrent = result.sajdasInCurrent,
                rukuSeenInCurrent = result.rukuSeenInCurrent,
                qiyamSeenInCurrent = result.qiyamSeenInCurrent,
                jalsaSeenInCurrent = result.jalsaSeenInCurrent,
                inTashahhudLock = result.inTashahhudLock,
                confidence = CounterConfidence.UNCERTAIN,
            )
            FusionEventType.SAJDA_SAHW_DETECTED -> counter.applyFusionUpdate(
                sajdasInCurrent = 0,
                rukuSeenInCurrent = false,
                qiyamSeenInCurrent = false,
                jalsaSeenInCurrent = false,
                inTashahhudLock = result.inTashahhudLock,
                confidence = result.lastRakatConfidence,
            )
            FusionEventType.NONE -> counter.applyFusionUpdate(
                sajdasInCurrent = result.sajdasInCurrent,
                rukuSeenInCurrent = result.rukuSeenInCurrent,
                qiyamSeenInCurrent = result.qiyamSeenInCurrent,
                jalsaSeenInCurrent = result.jalsaSeenInCurrent,
                inTashahhudLock = result.inTashahhudLock,
                confidence = result.lastRakatConfidence,
            )
        }

        _state.value = cur.copy(
            counter = c,
            posture = nextPosture,
            personVisible = visible,
        )

        when (result.eventType) {
            FusionEventType.UNCERTAIN_RAKAT -> {
                onEvent?.invoke(
                    SessionEvent.UncertainRakat(
                        score = result.lastRakatScore,
                        reason = UncertainRakatReason.describe(result.uncertainReasonBits),
                        nowMs = nowMs,
                        reasonBits = result.uncertainReasonBits,
                    )
                )
            }
            FusionEventType.MISSED_SUJOOD_WARNING -> {
                onEvent?.invoke(SessionEvent.MissedSujood(nowMs = nowMs))
            }
            FusionEventType.SAJDA_SAHW_DETECTED -> {
                onEvent?.invoke(SessionEvent.SajdaSahwDetected(nowMs = nowMs))
            }
            FusionEventType.RAKAT_COUNTED -> {
                if (c.completed > prevCompleted) {
                    onEvent?.invoke(
                        SessionEvent.RakatCompleted(
                            completed = c.completed,
                            target = c.target,
                            reachedTarget = c.completed == c.target,
                            nowMs = nowMs,
                            confidence = result.lastRakatConfidence,
                            isBridgedOcclusion = result.isBridgedOcclusion ||
                                (result.uncertainReasonBits and UncertainRakatReason.BRIDGED_OCCLUSION) != 0,
                            isExtraBeyondTarget = c.completed > c.target,
                        )
                    )
                }
            }
            else -> {
                emitTransitions(prevPosture, nextPosture, prevCompleted, c, nowMs)
            }
        }
    }

    /** Finalizes the session explicitly via [RakatCounter.stopSession] without fabricating extra rakats. */
    fun stopSession() {
        publish(counter.stopSession())
    }

    private fun advanceWithGraphBridge(
        prevPosture: Posture,
        stable: Posture,
        prevCompleted: Int,
        validatedQuality: Float,
        nowMs: Long,
    ): CounterState {
        var completedBeforeTarget = prevCompleted
        if (!movementGraph.shouldAcceptStabilizedTransition(prevPosture, stable)) {
            val bridge = movementGraph.inferredBridgePosture(prevPosture, stable)
            if (bridge != Posture.UNKNOWN) {
                val bridgeCounter = counter.onPosture(bridge, nowMs)
                movementGraph.recordStablePosture(
                    stable = bridge,
                    nowMs = nowMs,
                    quality = validatedQuality,
                    rakatCompletedNow = bridgeCounter.completed > prevCompleted,
                )
                completedBeforeTarget = bridgeCounter.completed
            }
        }
        val c = counter.onPosture(stable, nowMs)
        movementGraph.recordStablePosture(
            stable = stable,
            nowMs = nowMs,
            quality = validatedQuality,
            rakatCompletedNow = c.completed > completedBeforeTarget,
        )
        return c
    }

    /**
     * Temporarily freezes posture transitions and resets stabilizer hold timers during a transient
     * [CameraContextGuard] hold (e.g. user walking up to check the screen or bumping the phone),
     * preserving the current rakat count without requiring manual resume.
     */
    fun holdForContextGuard() {
        val cur = _state.value
        if (cur.paused) return
        stabilizer.reset()
        movementGraph.clearActiveTransition()
        counter.clearLastPosture()
        _state.value = cur.copy(posture = Posture.UNKNOWN)
    }

    private fun emitTransitions(
        prevPosture: Posture,
        nextPosture: Posture,
        prevCompleted: Int,
        counterState: CounterState,
        nowMs: Long,
    ) {
        val listener = onEvent ?: return
        if (counterState.completed > prevCompleted) {
            listener(
                SessionEvent.RakatCompleted(
                    completed = counterState.completed,
                    target = counterState.target,
                    reachedTarget = counterState.completed >= counterState.target,
                    nowMs = nowMs,
                )
            )
        } else if (nextPosture != Posture.UNKNOWN && nextPosture != prevPosture) {
            listener(SessionEvent.PostureChanged(prevPosture, nextPosture, nowMs))
        }
    }

    fun setPrayer(prayer: Prayer) {
        counter = RakatCounter(prayer.rakats)
        classifier.reset()
        stabilizer.reset()
        movementGraph.reset()
        lastSeenAt = 0L
        _state.value = SessionState(
            prayer = prayer,
            counter = counter.state,
            running = _state.value.running,
            paused = _state.value.paused,
        )
    }

    fun adjust(delta: Int) = publish(counter.adjust(delta))
    fun startFrom(n: Int) = publish(counter.startFrom(n))

    fun simulatePosture(p: Posture, nowMs: Long = 0L) {
        val cur = _state.value
        if (cur.paused) return
        val prevPosture = cur.posture
        val prevCompleted = cur.counter.completed
        val c = if (nowMs > 0L) counter.onPosture(p, nowMs) else counter.onPosture(p)
        _state.value = cur.copy(counter = c, posture = p, personVisible = true)
        emitTransitions(prevPosture, p, prevCompleted, c, nowMs)
    }

    fun reset() {
        counter.reset()
        classifier.reset()
        stabilizer.reset()
        movementGraph.reset()
        lastSeenAt = 0L
        _state.value = _state.value.copy(counter = counter.state, posture = Posture.UNKNOWN)
    }

    fun setRunning(running: Boolean) {
        if (running) resume() else pause()
    }

    private fun publish(c: CounterState) {
        _state.value = _state.value.copy(counter = c)
    }
}
