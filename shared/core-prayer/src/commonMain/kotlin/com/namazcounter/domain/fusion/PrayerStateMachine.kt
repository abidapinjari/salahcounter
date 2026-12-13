package com.namazcounter.domain.fusion

import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.Posture
import com.namazcounter.domain.RakatCounter
import com.namazcounter.domain.TrackingMode
import kotlin.math.abs

/**
 * Granular Detection V3 salah state-machine phases.
 * Only anatomically valid edges are permitted; invalid transitions are logged and never bridged.
 */
enum class PrayerPhaseState {
    IDLE,
    QIYAM,
    RUKU,
    ITIDAL,
    SAJDA_1,
    JALSA,
    SAJDA_2,
    TASHAHHUD;

    /**
     * Maps state-machine phase onto the UI [Posture] enum strictly honoring [observedMask].
     * In modes that cannot observe Qiyam/Jalsa (e.g. `PRAYER_MAT`), non-Sajda states map to
     * [Posture.UNKNOWN] rather than inventing postures from counts.
     */
    fun toObservedUiPosture(observedMask: Int): Posture = when (this) {
        IDLE -> Posture.UNKNOWN
        QIYAM, ITIDAL -> if (PostureObservedMask.canObserveQiyam(observedMask)) Posture.QIYAM else Posture.UNKNOWN
        RUKU -> if (PostureObservedMask.canObserveRuku(observedMask)) Posture.RUKU else Posture.UNKNOWN
        SAJDA_1, SAJDA_2 -> if (PostureObservedMask.canObserveSajda(observedMask)) Posture.SAJDA else Posture.UNKNOWN
        JALSA, TASHAHHUD -> if (PostureObservedMask.canObserveJalsa(observedMask)) Posture.JALSA else Posture.UNKNOWN
    }
}

/** Discrete event emitted by [PrayerStateMachine.step] on the hot path. */
enum class FusionEventType {
    NONE,
    RAKAT_COUNTED,
    UNCERTAIN_RAKAT,
    MISSED_SUJOOD_WARNING,
    GAP_FROZEN,
}

/** Reason codes explaining why a candidate rakat was rejected or marked uncertain (zero-allocation bitmask). */
object UncertainRakatReason {
    const val NONE: Int = 0
    const val LOW_SCORE: Int = 1 shl 0
    const val CONTAMINATED: Int = 1 shl 1
    const val DWELL_EXCEEDED: Int = 1 shl 2
    const val TOO_FAST: Int = 1 shl 3
    const val RISE_NOT_OBSERVED: Int = 1 shl 4
    const val RUKU_NOT_OBSERVED: Int = 1 shl 5

    fun describe(bits: Int): String = when {
        (bits and RUKU_NOT_OBSERVED) != 0 -> "Ruku not observed before prostrations"
        (bits and CONTAMINATED) != 0 -> "Cycle paused by movement or handling"
        (bits and DWELL_EXCEEDED) != 0 -> "Posture held unusually long"
        (bits and TOO_FAST) != 0 -> "Cycle shorter than minimum rakat duration"
        (bits and RISE_NOT_OBSERVED) != 0 -> "Rise between prostrations not clearly observed"
        (bits and LOW_SCORE) != 0 -> "Low multi-sensor confidence"
        else -> "Uncertain rakat"
    }
}

/**
 * Reusable step output owned by [PrayerStateMachine] (zero hot-path allocations).
 *
 * Units: scores in `[0, 1]`, tempo in `ms`.
 * Frame: semantic salah state machine.
 */
class StateMachineStepOutput {
    var state: PrayerPhaseState = PrayerPhaseState.IDLE
    var inTransition: Boolean = false
    var uiPosture: Posture = Posture.UNKNOWN
    var eventType: FusionEventType = FusionEventType.NONE
    var rakatScore: Float = 0f
    var rakatConfidence: CounterConfidence = CounterConfidence.HIGH
    var rakatWithoutRuku: Boolean = false
    var uncertainReasonBits: Int = UncertainRakatReason.NONE
    var sajdasInCurrent: Int = 0
    var rukuSeenInCurrent: Boolean = false
    var qiyamSeenInCurrent: Boolean = false
    var jalsaSeenInCurrent: Boolean = false
    var inTashahhudLock: Boolean = false
    var completedRakats: Int = 0
    var learnedTempoMs: Long = 0L
    var rejectedTransitionsCount: Int = 0
    var confirmedQiyamHold: Boolean = false
    var clearCycleContamination: Boolean = false

    fun reset() {
        state = PrayerPhaseState.IDLE
        inTransition = false
        uiPosture = Posture.UNKNOWN
        eventType = FusionEventType.NONE
        rakatScore = 0f
        rakatConfidence = CounterConfidence.HIGH
        rakatWithoutRuku = false
        uncertainReasonBits = UncertainRakatReason.NONE
        sajdasInCurrent = 0
        rukuSeenInCurrent = false
        qiyamSeenInCurrent = false
        jalsaSeenInCurrent = false
        inTashahhudLock = false
        completedRakats = 0
        learnedTempoMs = 0L
        rejectedTransitionsCount = 0
        confirmedQiyamHold = false
        clearCycleContamination = false
    }
}

/**
 * Hysteresis-gated, strictly-edged salah state machine and weighted rakat confidence scorer.
 *
 * Enforces:
 * - Strictly allowed edges (`IDLE->QIYAM`, `QIYAM->RUKU|SAJDA_1`, `RUKU->ITIDAL|QIYAM`,
 *   `ITIDAL->SAJDA_1`, `SAJDA_1->JALSA`, `JALSA->SAJDA_2`, `SAJDA_2->QIYAM|TASHAHHUD`,
 *   `TASHAHHUD->QIYAM|IDLE(stop)`). Disallowed edges are ignored and counted, never bridged.
 * - Continuous entry hysteresis (`enterP = 0.70`, posture-specific hold ms) and exit hysteresis
 *   (`exitP = 0.40` for `exitHoldMs = 250 ms`) plus 180 s max dwell guard (exempting Qiyam/Tashahhud).
 * - Observed rise rule between Sajda 1 and Jalsa (`>= 40 deg` flexion change OR `>= +0.25 m` height
 *   lasting `>= 300 ms`; or mat release `0.5..20 s` with lux recovery `>= 0.55x` / proximity far).
 * - Weighted rakat confidence scoring (`>= 0.80 HIGH`, `0.60..0.80 MEDIUM`, `< 0.60` not counted ->
 *   `UNCERTAIN_RAKAT`).
 * - Gap freezing (`gapDetected -> GAP_FROZEN`, `UNCERTAIN`, zero invented steps).
 *
 * Units: time in `ms`, flexion in `deg`, height in `m`, probabilities/scores in `[0, 1]`.
 * Frame: semantic salah state machine driven by body/world evidence.
 *
 * Zero heap allocations on the hot `step(...)` path.
 */
class PrayerStateMachine(
    private val config: FusionConfig = FusionConfig.DEFAULT,
) {
    /** Reusable output populated in-place by [step]. */
    val output: StateMachineStepOutput = StateMachineStepOutput()

    var currentState: PrayerPhaseState = PrayerPhaseState.IDLE
        private set
    var inTransition: Boolean = false
        private set
    var completedRakats: Int = 0
        private set
    var sessionStopped: Boolean = false
        private set
    var learnedTempoMs: Long = 0L
        private set
    var lastConfidence: CounterConfidence = CounterConfidence.HIGH
        private set
    var rejectedTransitionsCount: Int = 0
        private set

    private var prevTimestampMs: Long = Long.MIN_VALUE
    private var stateEnteredMs: Long = 0L

    // Hysteresis timers (ms)
    private var exitHoldMs: Long = 0L
    private var qiyamCandMs: Long = 0L
    private var rukuCandMs: Long = 0L
    private var sajdaCandMs: Long = 0L
    private var trouserSajdaStillCandMs: Long = 0L
    private var jalsaCandMs: Long = 0L

    // Active rakat cycle tracking
    private var cycleStartMs: Long = Long.MIN_VALUE
    private var lastRakatCountedMs: Long = Long.MIN_VALUE
    private var qiyamObserved: Boolean = false
    private var qiyamPeakConf: Float = 0f
    private var rukuObserved: Boolean = false
    private var rukuPeakConf: Float = 0f
    private var sajda1Observed: Boolean = false
    private var sajda1PeakConf: Float = 0f
    private var sajda1ImpulseCorroborated: Boolean = false
    private var sajda1RefFlexDeg: Float = 0f
    private var sajda1MinHeightM: Float = 0f
    private var sajda1OnsetMs: Long = Long.MIN_VALUE
    private var sajda1EndMs: Long = Long.MIN_VALUE
    private var riseCueMs: Long = 0L
    private var riseObserved: Boolean = false
    private var riseConf: Float = 0f
    private var sajda2Observed: Boolean = false
    private var sajda2PeakConf: Float = 0f
    private var sajda2ImpulseCorroborated: Boolean = false
    private var sajda2RefFlexDeg: Float = 0f
    private var sajda2MinHeightM: Float = 0f
    private var sajda2RiseCueMs: Long = 0L
    private var cycleContaminated: Boolean = false
    private var cycleUncertain: Boolean = false
    private var matRiseReleaseMs: Long = 0L
    private var matCleanReleaseConfirmed: Boolean = false

    // Zero-allocation tracker for unexplained prostrations when QIYAM -> SAJDA is rejected
    // in Ruku-observable modes (POCKET_CHEST, CAMERA).
    // 0 = NONE, 1 = IN_SAJDA_1, 2 = WAIT_SAJDA_2, 3 = IN_SAJDA_2
    private var unexplainedStage: Int = 0
    private var unexplainedRefFlexDeg: Float = 0f
    private var unexplainedMinHeightM: Float = 0f
    private var unexplainedRiseCueMs: Long = 0L
    private var unexplainedSajda1EndMs: Long = Long.MIN_VALUE
    private var unexplainedSajda2RefFlexDeg: Float = 0f
    private var unexplainedSajda2MinHeightM: Float = 0f
    private var unexplainedSajda2RiseCueMs: Long = 0L

    /** True when the worshipper is in Sajda 1 / Jalsa / Sajda 2 / Tashahhud (or unexplained Sajda tracking). */
    val isInPostSajdaPhase: Boolean
        get() = currentState == PrayerPhaseState.SAJDA_1 ||
            currentState == PrayerPhaseState.JALSA ||
            currentState == PrayerPhaseState.SAJDA_2 ||
            currentState == PrayerPhaseState.TASHAHHUD ||
            unexplainedStage != 0

    /**
     * Advances the state machine by one frame.
     *
     * @param effectiveFlexDeg signed flexion (`deg`) in pocket modes or de-rotated torso inclination (`deg`) in camera mode.
     */
    fun step(
        mode: TrackingMode,
        nowMs: Long,
        gapDetected: Boolean,
        activity: ActivityGateStatus,
        belief: PostureBelief,
        effectiveFlexDeg: Float,
        kinematics: VerticalKinematicsState,
        hasLinearAccel: Boolean = true,
        cameraStandUpConfirmed: Boolean = true,
    ): StateMachineStepOutput {
        output.eventType = FusionEventType.NONE
        output.rakatScore = 0f
        output.rakatWithoutRuku = false
        output.uncertainReasonBits = UncertainRakatReason.NONE
        output.confirmedQiyamHold = false
        output.clearCycleContamination = false

        if (sessionStopped) {
            syncOutput(belief.observedMask)
            return output
        }

        val dtMs = if (prevTimestampMs != Long.MIN_VALUE && nowMs > prevTimestampMs) {
            (nowMs - prevTimestampMs).coerceIn(1L, 250L)
        } else {
            config.frameStepMs
        }
        prevTimestampMs = nowMs

        // 1. Sensor gap handling: freeze in-progress state, emit GAP_FROZEN, mark UNCERTAIN, never invent steps
        if (gapDetected) {
            if (currentState != PrayerPhaseState.IDLE && currentState != PrayerPhaseState.TASHAHHUD) {
                currentState = PrayerPhaseState.IDLE
            }
            inTransition = false
            resetCycleFlags()
            resetCandidateTimers()
            lastConfidence = CounterConfidence.UNCERTAIN
            output.eventType = FusionEventType.GAP_FROZEN
            output.rakatConfidence = CounterConfidence.UNCERTAIN
            syncOutput(belief.observedMask)
            return output
        }

        // 2. Activity gate hold: non-prayer activity pauses state advancement & can contaminate cycle
        if (activity.cycleContaminated) {
            cycleContaminated = true
            resetUnexplainedSajda()
        }
        if (!activity.state.allowsStateAdvance) {
            resetCandidateTimers()
            syncOutput(belief.observedMask)
            return output
        }

        // 3. Max dwell guard (> 180 s except IDLE, QIYAM, TASHAHHUD marks cycle uncertain)
        if (currentState != PrayerPhaseState.IDLE &&
            currentState != PrayerPhaseState.QIYAM &&
            currentState != PrayerPhaseState.TASHAHHUD &&
            (nowMs - stateEnteredMs) > config.maxDwellGuardMs
        ) {
            cycleUncertain = true
        }

        // 4. Update entry/exit hysteresis timers
        updateHysteresisTimers(belief, kinematics, dtMs)

        // 5. Advance mode-appropriate state graph
        val isMatMode = mode == TrackingMode.PRAYER_MAT ||
            (!PostureObservedMask.canObserveQiyam(belief.observedMask) &&
                !PostureObservedMask.canObserveJalsa(belief.observedMask))

        if (isMatMode) {
            stepPrayerMat(nowMs, dtMs, belief)
        } else {
            stepFullBodyMode(
                mode = mode,
                nowMs = nowMs,
                dtMs = dtMs,
                belief = belief,
                effectiveFlexDeg = effectiveFlexDeg,
                kinematics = kinematics,
                hasLinearAccel = hasLinearAccel,
                cameraStandUpConfirmed = cameraStandUpConfirmed,
            )
        }

        syncOutput(belief.observedMask)
        return output
    }

    /** Explicitly stops the session (TASHAHHUD -> IDLE without fabricating an extra rakat). */
    fun stopSession() {
        sessionStopped = true
        if (currentState == PrayerPhaseState.TASHAHHUD || currentState != PrayerPhaseState.IDLE) {
            currentState = PrayerPhaseState.IDLE
        }
        inTransition = false
        resetUnexplainedSajda()
        resetCandidateTimers()
    }

    /** Synchronizes completed rakats after manual UI +1/-1 or Masbuq startFrom adjustment. */
    fun setCompletedRakats(count: Int) {
        completedRakats = count.coerceAtLeast(0)
        resetCycleFlags()
        if (currentState != PrayerPhaseState.IDLE && currentState != PrayerPhaseState.QIYAM) {
            currentState = PrayerPhaseState.IDLE
        }
        resetCandidateTimers()
    }

    private fun stepPrayerMat(nowMs: Long, dtMs: Long, belief: PostureBelief) {
        if (cycleStartMs == Long.MIN_VALUE) {
            cycleStartMs = nowMs
        }
        when (currentState) {
            PrayerPhaseState.IDLE -> {
                val minBetweenPairs = if (lastRakatCountedMs == Long.MIN_VALUE) {
                    0L
                } else {
                    val tempoMin = if (learnedTempoMs > 0L) minOf((learnedTempoMs * 0.20f).toLong(), 10_000L) else 0L
                    maxOf(config.matMinBetweenPairsMs, tempoMin)
                }
                val gapFromPrevOk = lastRakatCountedMs == Long.MIN_VALUE ||
                    (nowMs - lastRakatCountedMs) >= minBetweenPairs

                if (sajdaCandMs >= config.matHoldSajdaMs && gapFromPrevOk) {
                    val onsetMs = (nowMs - sajdaCandMs).coerceAtLeast(0L)
                    enterState(PrayerPhaseState.SAJDA_1, nowMs)
                    sajda1Observed = true
                    sajda1PeakConf = belief.confidence
                    sajda1ImpulseCorroborated = belief.matFloorCorroborated
                    sajda1OnsetMs = onsetMs
                    riseObserved = false
                    riseConf = 0f
                    sajda2Observed = false
                    sajda2PeakConf = 0f
                    sajda2ImpulseCorroborated = false
                    matRiseReleaseMs = 0L
                    matCleanReleaseConfirmed = false
                    cycleContaminated = false
                    cycleUncertain = false
                    output.clearCycleContamination = true
                }
            }
            PrayerPhaseState.SAJDA_1 -> {
                if (belief.confidence > sajda1PeakConf) sajda1PeakConf = belief.confidence
                if (belief.matFloorCorroborated) sajda1ImpulseCorroborated = true
                val released = belief.matLuxRecovered || belief.matProximityFar
                if (exitHoldMs >= config.exitHoldMs && released) {
                    sajda1EndMs = nowMs
                    matRiseReleaseMs = exitHoldMs
                    matCleanReleaseConfirmed = true
                    enterState(PrayerPhaseState.JALSA, nowMs)
                }
            }
            PrayerPhaseState.JALSA -> {
                val released = belief.matLuxRecovered || belief.matProximityFar
                if (released && belief.pSajda < config.enterP) {
                    matRiseReleaseMs += dtMs
                }
                val gapMs = nowMs - sajda1EndMs
                if (gapMs > config.matPairGapMaxMs) {
                    // Single sajda timed out (Sujood al-Tilawah / single cover) -> 0 rakats, no warning
                    enterState(PrayerPhaseState.IDLE, nowMs)
                    resetCycleFlags()
                    cycleStartMs = nowMs
                    return
                }
                if (sajdaCandMs >= config.matHoldSajdaMs) {
                    val sajda2OnsetGap = (nowMs - sajdaCandMs) - sajda1EndMs + config.exitHoldMs
                    val releaseSatisfied = matRiseReleaseMs >= config.riseMinMs ||
                        (matCleanReleaseConfirmed && sajda2OnsetGap >= config.matPairGapMinMs)
                    if (sajda2OnsetGap in config.matPairGapMinMs..config.matPairGapMaxMs &&
                        releaseSatisfied
                    ) {
                        riseObserved = true
                        riseConf = if (belief.matLuxRecovered && belief.matProximityFar) 0.95f else 0.85f
                        enterState(PrayerPhaseState.SAJDA_2, nowMs)
                        sajda2Observed = true
                        sajda2PeakConf = belief.confidence
                        sajda2ImpulseCorroborated = belief.matFloorCorroborated
                    } else {
                        // Too quick flicker (< 500 ms) — reject once and reset candidate hold
                        rejectedTransitionsCount += 1
                        sajdaCandMs = 0L
                    }
                }
            }
            PrayerPhaseState.SAJDA_2 -> {
                if (belief.confidence > sajda2PeakConf) sajda2PeakConf = belief.confidence
                if (belief.matFloorCorroborated) sajda2ImpulseCorroborated = true
                val released = belief.matLuxRecovered || belief.matProximityFar
                if (exitHoldMs >= config.exitHoldMs && released) {
                    evaluateAndMaybeCountRakat(nowMs, PostureObservedMask.SAJDA)
                    enterState(PrayerPhaseState.IDLE, nowMs)
                    resetCycleFlags()
                    cycleStartMs = nowMs
                }
            }
            else -> {
                enterState(PrayerPhaseState.IDLE, nowMs)
            }
        }
    }

    private fun stepFullBodyMode(
        mode: TrackingMode,
        nowMs: Long,
        dtMs: Long,
        belief: PostureBelief,
        effectiveFlexDeg: Float,
        kinematics: VerticalKinematicsState,
        hasLinearAccel: Boolean,
        cameraStandUpConfirmed: Boolean,
    ) {
        val canObserveRuku = PostureObservedMask.canObserveRuku(belief.observedMask)
        val isTrouser = mode == TrackingMode.POCKET_TROUSER
        val sajdaEntryReady = if (isTrouser) {
            trouserSajdaStillCandMs >= config.trouserHoldSajdaStillMs
        } else {
            sajdaCandMs >= config.holdSajdaMs
        }
        val trouserDescentHeightOk = !isTrouser ||
            !hasLinearAccel ||
            kinematics.heightRelQiyamM <= -config.trouserSajdaMinDropM ||
            kinematics.lastTransitionDeltaM <= -config.trouserSajdaMinDropM

        when (currentState) {
            PrayerPhaseState.IDLE -> {
                if (qiyamCandMs >= config.holdQiyamMs && (mode != TrackingMode.CAMERA || cameraStandUpConfirmed)) {
                    enterState(PrayerPhaseState.QIYAM, nowMs)
                    startCleanCycle(nowMs, belief.confidence)
                } else if (sajdaCandMs >= config.holdSajdaMs || rukuCandMs >= config.holdRukuMs) {
                    // Disallowed IDLE -> RUKU/SAJDA direct jump: ignore & log once per hold
                    rejectedTransitionsCount += 1
                    sajdaCandMs = 0L
                    trouserSajdaStillCandMs = 0L
                    rukuCandMs = 0L
                }
            }

            PrayerPhaseState.QIYAM -> {
                if (belief.confidence > qiyamPeakConf) qiyamPeakConf = belief.confidence
                if (cycleContaminated &&
                    !rukuObserved &&
                    !sajda1Observed &&
                    !sajda2Observed &&
                    unexplainedStage == 0 &&
                    qiyamCandMs >= config.holdQiyamMs &&
                    (mode != TrackingMode.CAMERA || cameraStandUpConfirmed)
                ) {
                    startCleanCycle(nowMs, belief.confidence)
                }
                if (unexplainedStage == 0 &&
                    kinematics.isStill &&
                    kinematics.stillDurationMs >= config.holdQiyamMs &&
                    belief.pQiyam >= config.enterP
                ) {
                    output.confirmedQiyamHold = true
                }
                if (rukuCandMs >= config.holdRukuMs) {
                    resetUnexplainedSajda()
                    enterState(PrayerPhaseState.RUKU, nowMs)
                    rukuObserved = true
                    rukuPeakConf = belief.confidence
                } else if (!canObserveRuku) {
                    // Allowed ONLY when mode cannot reliably observe Ruku (e.g. POCKET_TROUSER)
                    if (sajdaEntryReady && trouserDescentHeightOk) {
                        enterSajda1(nowMs, belief.confidence, effectiveFlexDeg, kinematics.heightRelQiyamM)
                    }
                } else {
                    // Ruku-observable modes (POCKET_CHEST / CAMERA): strictly reject QIYAM -> SAJDA_1,
                    // but track unexplained double-sajda cycles to emit UNCERTAIN_RAKAT (RUKU_NOT_OBSERVED)
                    // rather than silently dropping the rakat.
                    stepUnexplainedSajdaInQiyam(
                        mode = mode,
                        nowMs = nowMs,
                        dtMs = dtMs,
                        belief = belief,
                        effectiveFlexDeg = effectiveFlexDeg,
                        kinematics = kinematics,
                        cameraStandUpConfirmed = cameraStandUpConfirmed,
                    )
                }
            }

            PrayerPhaseState.RUKU -> {
                if (belief.confidence > rukuPeakConf) rukuPeakConf = belief.confidence
                if (qiyamCandMs >= config.holdQiyamMs) {
                    enterState(PrayerPhaseState.ITIDAL, nowMs)
                    if (belief.confidence > qiyamPeakConf) qiyamPeakConf = belief.confidence
                } else if (sajdaCandMs >= config.holdSajdaMs) {
                    // Disallowed RUKU -> SAJDA_1 direct skip (must pass through ITIDAL)
                    rejectedTransitionsCount += 1
                    sajdaCandMs = 0L
                    trouserSajdaStillCandMs = 0L
                }
            }

            PrayerPhaseState.ITIDAL -> {
                if (belief.confidence > qiyamPeakConf) qiyamPeakConf = belief.confidence
                if (sajdaEntryReady && trouserDescentHeightOk) {
                    enterSajda1(nowMs, belief.confidence, effectiveFlexDeg, kinematics.heightRelQiyamM)
                } else if (rukuCandMs >= config.holdRukuMs) {
                    // Re-bowed into Ruku
                    enterState(PrayerPhaseState.RUKU, nowMs)
                    rukuObserved = true
                    if (belief.confidence > rukuPeakConf) rukuPeakConf = belief.confidence
                } else if ((nowMs - stateEnteredMs) >= RakatCounter.RUKU_QIYAM_EXPIRY_MS) {
                    // Ruku-return expired after 25 s standing -> return cleanly to QIYAM
                    enterState(PrayerPhaseState.QIYAM, nowMs)
                    rukuObserved = false
                    rukuPeakConf = 0f
                }
            }

            PrayerPhaseState.SAJDA_1 -> {
                if (belief.confidence > sajda1PeakConf) sajda1PeakConf = belief.confidence
                if (kinematics.isStill && belief.pSajda >= 0.80f) {
                    if (isTrouser) {
                        // Lock deepest prostrate thigh angle during still Sajda (never chase rising transition)
                        if (effectiveFlexDeg < sajda1RefFlexDeg) sajda1RefFlexDeg = effectiveFlexDeg
                    } else {
                        if (effectiveFlexDeg > sajda1RefFlexDeg) sajda1RefFlexDeg = effectiveFlexDeg
                    }
                    if (kinematics.heightRelQiyamM < sajda1MinHeightM) {
                        sajda1MinHeightM = kinematics.heightRelQiyamM
                    }
                }

                // Observed rise rule (SAJDA_1 -> JALSA):
                // In POCKET_TROUSER, require thigh to move UP into the Jalsa band (~96 deg > ~52 deg),
                // never counting a downward half-rise toward 30 deg as a Jalsa rise.
                val flexRiseDeg = if (isTrouser) {
                    effectiveFlexDeg - sajda1RefFlexDeg
                } else {
                    sajda1RefFlexDeg - effectiveFlexDeg
                }
                val heightRiseM = maxOf(
                    kinematics.heightRelQiyamM - sajda1MinHeightM,
                    kinematics.lastTransitionDeltaM,
                )
                val riseSatisfied = if (isTrouser) {
                    flexRiseDeg >= config.riseMinFlexDeg ||
                        (flexRiseDeg >= 30f && belief.pJalsa >= config.enterP) ||
                        (flexRiseDeg >= 25f && heightRiseM >= 0.12f && belief.pJalsa >= 0.75f) ||
                        (heightRiseM >= config.riseMinHeightM && belief.pJalsa >= config.enterP)
                } else {
                    flexRiseDeg >= config.riseMinFlexDeg || heightRiseM >= config.riseMinHeightM
                }
                if (riseSatisfied) {
                    riseCueMs += dtMs
                } else if (belief.pSajda >= config.enterP) {
                    riseCueMs = 0L
                }

                if (jalsaCandMs >= config.holdJalsaMs && riseCueMs >= config.riseMinMs) {
                    riseObserved = true
                    val bothCues = if (isTrouser) {
                        flexRiseDeg >= 30f && heightRiseM >= 0.12f
                    } else {
                        flexRiseDeg >= config.riseMinFlexDeg && heightRiseM >= config.riseMinHeightM
                    }
                    riseConf = if (bothCues) 0.96f else 0.86f
                    enterState(PrayerPhaseState.JALSA, nowMs)
                } else if (isStandUpConfirmed(mode, effectiveFlexDeg, kinematics, cameraStandUpConfirmed)) {
                    // Stood all the way back up after only 1 Sajda -> abort cycle (0 rakats)
                    handleSingleSajdaAbort(nowMs, belief.confidence)
                }
            }

            PrayerPhaseState.JALSA -> {
                if (sajdaEntryReady) {
                    enterState(PrayerPhaseState.SAJDA_2, nowMs)
                    sajda2Observed = true
                    sajda2PeakConf = belief.confidence
                    sajda2RefFlexDeg = effectiveFlexDeg
                    sajda2MinHeightM = kinematics.heightRelQiyamM
                    sajda2RiseCueMs = 0L
                } else if (isStandUpConfirmed(mode, effectiveFlexDeg, kinematics, cameraStandUpConfirmed)) {
                    // Stood up from Jalsa without performing Sajda 2 -> abort cycle (0 rakats)
                    handleSingleSajdaAbort(nowMs, belief.confidence)
                }
            }

            PrayerPhaseState.SAJDA_2 -> {
                if (belief.confidence > sajda2PeakConf) sajda2PeakConf = belief.confidence
                if (kinematics.isStill && belief.pSajda >= 0.80f) {
                    if (isTrouser) {
                        if (effectiveFlexDeg < sajda2RefFlexDeg) sajda2RefFlexDeg = effectiveFlexDeg
                    } else {
                        if (effectiveFlexDeg > sajda2RefFlexDeg) sajda2RefFlexDeg = effectiveFlexDeg
                    }
                    if (kinematics.heightRelQiyamM < sajda2MinHeightM) {
                        sajda2MinHeightM = kinematics.heightRelQiyamM
                    }
                }

                val flexRise2Deg = if (isTrouser) {
                    effectiveFlexDeg - sajda2RefFlexDeg
                } else {
                    sajda2RefFlexDeg - effectiveFlexDeg
                }
                val heightRise2M = maxOf(
                    kinematics.heightRelQiyamM - sajda2MinHeightM,
                    kinematics.lastTransitionDeltaM,
                )
                val rise2Satisfied = if (isTrouser) {
                    flexRise2Deg >= config.riseMinFlexDeg ||
                        (flexRise2Deg >= 30f && belief.pJalsa >= config.enterP) ||
                        (flexRise2Deg >= 25f && heightRise2M >= 0.12f && belief.pJalsa >= 0.75f) ||
                        (heightRise2M >= config.riseMinHeightM && belief.pJalsa >= config.enterP)
                } else {
                    flexRise2Deg >= config.riseMinFlexDeg || heightRise2M >= config.riseMinHeightM
                }
                if (rise2Satisfied) {
                    sajda2RiseCueMs += dtMs
                } else if (belief.pSajda >= config.enterP) {
                    sajda2RiseCueMs = 0L
                }

                // Exit SAJDA_2 -> QIYAM (direct stand-up for next rakat) OR TASHAHHUD (seated)
                if (isStandUpConfirmed(mode, effectiveFlexDeg, kinematics, cameraStandUpConfirmed)) {
                    evaluateAndMaybeCountRakat(nowMs, belief.observedMask)
                    enterState(PrayerPhaseState.QIYAM, nowMs)
                    startCleanCycle(nowMs, belief.confidence)
                } else if (jalsaCandMs >= config.holdJalsaMs && sajda2RiseCueMs >= config.riseMinMs) {
                    evaluateAndMaybeCountRakat(nowMs, belief.observedMask)
                    enterState(PrayerPhaseState.TASHAHHUD, nowMs)
                    resetCycleFlags()
                }
            }

            PrayerPhaseState.TASHAHHUD -> {
                // Held indefinitely until standing up for next rakat (middle Tashahhud / Jalsat al-Istiraha) or stopSession()
                if (isStandUpConfirmed(mode, effectiveFlexDeg, kinematics, cameraStandUpConfirmed)) {
                    enterState(PrayerPhaseState.QIYAM, nowMs)
                    startCleanCycle(nowMs, belief.confidence)
                }
            }
        }
    }

    private fun stepUnexplainedSajdaInQiyam(
        mode: TrackingMode,
        nowMs: Long,
        dtMs: Long,
        belief: PostureBelief,
        effectiveFlexDeg: Float,
        kinematics: VerticalKinematicsState,
        cameraStandUpConfirmed: Boolean,
    ) {
        when (unexplainedStage) {
            0 -> {
                if (sajdaCandMs >= config.holdSajdaMs) {
                    rejectedTransitionsCount += 1
                    sajdaCandMs = 0L
                    unexplainedStage = 1
                    unexplainedRefFlexDeg = effectiveFlexDeg
                    unexplainedMinHeightM = kinematics.heightRelQiyamM
                    unexplainedRiseCueMs = 0L
                    unexplainedSajda1EndMs = Long.MIN_VALUE
                }
            }
            1 -> {
                if (belief.pSajda >= 0.80f && (mode == TrackingMode.CAMERA || kinematics.isStill)) {
                    if (effectiveFlexDeg > unexplainedRefFlexDeg) unexplainedRefFlexDeg = effectiveFlexDeg
                    if (kinematics.heightRelQiyamM < unexplainedMinHeightM) {
                        unexplainedMinHeightM = kinematics.heightRelQiyamM
                    }
                }
                val flexRiseDeg = unexplainedRefFlexDeg - effectiveFlexDeg
                val heightRiseM = maxOf(
                    kinematics.heightRelQiyamM - unexplainedMinHeightM,
                    kinematics.lastTransitionDeltaM,
                )
                if (flexRiseDeg >= config.riseMinFlexDeg || heightRiseM >= config.riseMinHeightM) {
                    unexplainedRiseCueMs += dtMs
                } else if (belief.pSajda >= config.enterP) {
                    unexplainedRiseCueMs = 0L
                }

                if (jalsaCandMs >= config.holdJalsaMs && unexplainedRiseCueMs >= config.riseMinMs) {
                    unexplainedStage = 2
                    unexplainedSajda1EndMs = nowMs
                    sajdaCandMs = 0L
                } else if (isStandUpConfirmed(mode, effectiveFlexDeg, kinematics, cameraStandUpConfirmed)) {
                    // Single Sajda followed by standing (e.g. Sujood al-Tilawah / shoe-tie) -> silent reset
                    resetUnexplainedSajda()
                }
            }
            2 -> {
                val gapMs = if (unexplainedSajda1EndMs != Long.MIN_VALUE) nowMs - unexplainedSajda1EndMs else 0L
                if (gapMs > config.matPairGapMaxMs || isStandUpConfirmed(mode, effectiveFlexDeg, kinematics, cameraStandUpConfirmed)) {
                    resetUnexplainedSajda()
                } else if (sajdaCandMs >= config.holdSajdaMs) {
                    rejectedTransitionsCount += 1
                    sajdaCandMs = 0L
                    unexplainedStage = 3
                    unexplainedSajda2RefFlexDeg = effectiveFlexDeg
                    unexplainedSajda2MinHeightM = kinematics.heightRelQiyamM
                    unexplainedSajda2RiseCueMs = 0L
                }
            }
            3 -> {
                if (belief.pSajda >= 0.80f && (mode == TrackingMode.CAMERA || kinematics.isStill)) {
                    if (effectiveFlexDeg > unexplainedSajda2RefFlexDeg) unexplainedSajda2RefFlexDeg = effectiveFlexDeg
                    if (kinematics.heightRelQiyamM < unexplainedSajda2MinHeightM) {
                        unexplainedSajda2MinHeightM = kinematics.heightRelQiyamM
                    }
                }
                val flexRise2Deg = unexplainedSajda2RefFlexDeg - effectiveFlexDeg
                val heightRise2M = maxOf(
                    kinematics.heightRelQiyamM - unexplainedSajda2MinHeightM,
                    kinematics.lastTransitionDeltaM,
                )
                if (flexRise2Deg >= config.riseMinFlexDeg || heightRise2M >= config.riseMinHeightM) {
                    unexplainedSajda2RiseCueMs += dtMs
                } else if (belief.pSajda >= config.enterP) {
                    unexplainedSajda2RiseCueMs = 0L
                }

                val stoodUp = isStandUpConfirmed(mode, effectiveFlexDeg, kinematics, cameraStandUpConfirmed)
                val satUp = jalsaCandMs >= config.holdJalsaMs && unexplainedSajda2RiseCueMs >= config.riseMinMs
                if (stoodUp || satUp) {
                    lastConfidence = CounterConfidence.UNCERTAIN
                    output.eventType = FusionEventType.UNCERTAIN_RAKAT
                    output.rakatScore = 0f
                    output.rakatConfidence = CounterConfidence.UNCERTAIN
                    output.uncertainReasonBits = UncertainRakatReason.RUKU_NOT_OBSERVED
                    resetUnexplainedSajda()
                    if (stoodUp) {
                        startCleanCycle(nowMs, belief.confidence)
                    } else {
                        enterState(PrayerPhaseState.TASHAHHUD, nowMs)
                        resetCycleFlags()
                    }
                }
            }
        }
    }

    private fun isStandUpConfirmed(
        mode: TrackingMode,
        effectiveFlexDeg: Float,
        kinematics: VerticalKinematicsState,
        cameraStandUpConfirmed: Boolean,
    ): Boolean {
        if (qiyamCandMs < config.standUpHoldMs) return false
        return when (mode) {
            TrackingMode.POCKET_CHEST -> {
                val atStandingHeight = kinematics.heightRelQiyamM >= -0.22f
                val bigClimbToStanding = kinematics.lastTransitionDeltaM >= config.standUpMinHeightChestM &&
                    kinematics.heightRelQiyamM >= -0.26f
                atStandingHeight || bigClimbToStanding
            }
            TrackingMode.POCKET_TROUSER ->
                abs(effectiveFlexDeg) <= config.standUpMaxThighFlexDeg
            TrackingMode.CAMERA -> cameraStandUpConfirmed
            TrackingMode.PRAYER_MAT -> false
        }
    }

    private fun handleSingleSajdaAbort(nowMs: Long, qiyamConf: Float) {
        val hadRuku = rukuObserved
        enterState(PrayerPhaseState.QIYAM, nowMs)
        startCleanCycle(nowMs, qiyamConf)
        if (hadRuku) {
            lastConfidence = CounterConfidence.UNCERTAIN
            output.eventType = FusionEventType.MISSED_SUJOOD_WARNING
            output.rakatConfidence = CounterConfidence.UNCERTAIN
        }
    }

    private fun evaluateAndMaybeCountRakat(nowMs: Long, observedMask: Int) {
        val obsQiyam = PostureObservedMask.canObserveQiyam(observedMask)
        val obsJalsa = PostureObservedMask.canObserveJalsa(observedMask)
        val isMatMode = !obsQiyam && !obsJalsa

        val durationMs = if (cycleStartMs != Long.MIN_VALUE) (nowMs - cycleStartMs).coerceAtLeast(0L) else 0L
        val pairSpanMs = if (sajda1OnsetMs != Long.MIN_VALUE) (nowMs - sajda1OnsetMs).coerceAtLeast(0L) else 0L

        // Cap adaptive tempo floor at 15 s so long Qiyam recitation in Rakats 1-2 (e.g. 90-180 s)
        // never hard-rejects shorter Fatiha-only Rakats 3-4 (~18-25 s).
        val tempoFloorMs = if (learnedTempoMs > 0L) minOf((learnedTempoMs * config.tempoFactor).toLong(), 15_000L) else 0L
        val measuredSpanMs = if (isMatMode) pairSpanMs else durationMs
        val minAllowedMs = if (isMatMode) config.matMinPairSpanMs else maxOf(config.minRakatMs, tempoFloorMs)

        var reasonBits = UncertainRakatReason.NONE
        if (!sajda1Observed || !sajda2Observed) reasonBits = reasonBits or UncertainRakatReason.LOW_SCORE
        if (!riseObserved) reasonBits = reasonBits or UncertainRakatReason.RISE_NOT_OBSERVED
        if (cycleContaminated) reasonBits = reasonBits or UncertainRakatReason.CONTAMINATED
        if (cycleUncertain) reasonBits = reasonBits or UncertainRakatReason.DWELL_EXCEEDED
        if (measuredSpanMs < minAllowedMs) reasonBits = reasonBits or UncertainRakatReason.TOO_FAST

        // Hard rejection for too-fast cycles or missing required observations / contamination
        if (measuredSpanMs < minAllowedMs || !sajda1Observed || !sajda2Observed || !riseObserved) {
            if (cycleContaminated || cycleUncertain) {
                lastConfidence = CounterConfidence.UNCERTAIN
                output.eventType = FusionEventType.UNCERTAIN_RAKAT
                output.rakatConfidence = CounterConfidence.UNCERTAIN
            } else {
                output.eventType = FusionEventType.NONE
            }
            output.uncertainReasonBits = reasonBits
            return
        }
        if (cycleContaminated) {
            lastConfidence = CounterConfidence.UNCERTAIN
            output.eventType = FusionEventType.UNCERTAIN_RAKAT
            output.rakatScore = 0f
            output.rakatConfidence = CounterConfidence.UNCERTAIN
            output.uncertainReasonBits = reasonBits
            return
        }

        // Compute weighted rakat score per Part B9:
        // sajda1 0.25, sajda2 0.25, rise 0.15, qiyam 0.15 (moved to sajdas if unobservable),
        // ruku 0.10 (moved to sajdas if unobservable), timing 0.10.
        var wS1 = 0.25f
        var wS2 = 0.25f
        val wRise = 0.15f
        var wQiyam = 0.15f
        var wRuku = 0.10f
        val wTiming = 0.10f

        val obsRuku = PostureObservedMask.canObserveRuku(observedMask)
        if (!obsQiyam) {
            wS1 += wQiyam * 0.5f
            wS2 += wQiyam * 0.5f
            wQiyam = 0f
        }
        if (!obsRuku && !rukuObserved) {
            wS1 += wRuku * 0.5f
            wS2 += wRuku * 0.5f
            wRuku = 0f
        }

        val timingScore = if (isMatMode) {
            computeMatTimingPlausibility(pairSpanMs)
        } else {
            computeTimingPlausibility(durationMs)
        }
        // In Prayer Mat mode, cap riseConf at 0.70 when neither sajda was corroborated by a floor
        // impulse so every uncorroborated hand-cover combination scores strictly below rakatScoreCount.
        val effectiveRiseConf = if (isMatMode && !sajda1ImpulseCorroborated && !sajda2ImpulseCorroborated) {
            minOf(riseConf, 0.70f)
        } else {
            riseConf
        }
        var score = (wS1 * sajda1PeakConf) +
            (wS2 * sajda2PeakConf) +
            (wRise * effectiveRiseConf) +
            (wQiyam * (if (qiyamObserved) qiyamPeakConf else 0f)) +
            (wRuku * (if (rukuObserved) rukuPeakConf else 0f)) +
            (wTiming * timingScore)

        if (cycleUncertain) {
            score *= 0.55f
        }
        score = score.coerceIn(0f, 1f)
        output.rakatScore = score

        if (score >= config.rakatScoreCount) {
            val conf = if (score >= config.rakatScoreHigh) CounterConfidence.HIGH else CounterConfidence.MEDIUM
            completedRakats += 1
            lastRakatCountedMs = nowMs
            lastConfidence = conf
            // Update exponential moving average of learned rakat tempo
            learnedTempoMs = if (learnedTempoMs <= 0L) {
                durationMs.coerceIn(config.minRakatMs, 180_000L)
            } else {
                ((learnedTempoMs * 7L + durationMs.coerceIn(config.minRakatMs, 180_000L) * 3L) / 10L)
            }
            output.eventType = FusionEventType.RAKAT_COUNTED
            output.rakatConfidence = conf
            output.rakatWithoutRuku = !rukuObserved
        } else {
            lastConfidence = CounterConfidence.UNCERTAIN
            output.eventType = FusionEventType.UNCERTAIN_RAKAT
            output.rakatConfidence = CounterConfidence.UNCERTAIN
            output.uncertainReasonBits = reasonBits or UncertainRakatReason.LOW_SCORE
        }
    }

    private fun computeMatTimingPlausibility(pairSpanMs: Long): Float {
        if (pairSpanMs < config.matMinPairSpanMs) return 0f
        return when {
            pairSpanMs in 4_500L..35_000L -> 1.0f
            pairSpanMs in config.matMinPairSpanMs..60_000L -> 0.85f
            else -> 0.65f
        }
    }

    private fun computeTimingPlausibility(durationMs: Long): Float {
        if (durationMs < config.minRakatMs) return 0f
        if (learnedTempoMs <= 0L) {
            return when {
                durationMs in 12_000L..120_000L -> 1.0f
                durationMs in 8_000L..180_000L -> 0.85f
                else -> 0.65f
            }
        }
        val ratio = durationMs.toFloat() / learnedTempoMs.toFloat()
        return when {
            ratio in 0.55f..1.85f -> 1.0f
            ratio in 0.35f..2.60f -> 0.85f
            else -> 0.65f
        }
    }

    private fun enterSajda1(nowMs: Long, conf: Float, flexDeg: Float, heightM: Float) {
        enterState(PrayerPhaseState.SAJDA_1, nowMs)
        sajda1Observed = true
        sajda1PeakConf = conf
        sajda1RefFlexDeg = flexDeg
        sajda1MinHeightM = heightM
        riseCueMs = 0L
        riseObserved = false
        riseConf = 0f
        sajda2Observed = false
        sajda2PeakConf = 0f
    }

    private fun startCleanCycle(nowMs: Long, qiyamConf: Float) {
        cycleStartMs = nowMs
        qiyamObserved = true
        qiyamPeakConf = qiyamConf
        rukuObserved = false
        rukuPeakConf = 0f
        sajda1Observed = false
        sajda1PeakConf = 0f
        sajda1ImpulseCorroborated = false
        sajda1OnsetMs = Long.MIN_VALUE
        sajda1EndMs = Long.MIN_VALUE
        riseCueMs = 0L
        riseObserved = false
        riseConf = 0f
        sajda2Observed = false
        sajda2PeakConf = 0f
        sajda2ImpulseCorroborated = false
        sajda2RiseCueMs = 0L
        cycleContaminated = false
        cycleUncertain = false
        resetUnexplainedSajda()
        output.confirmedQiyamHold = true
        output.clearCycleContamination = true
    }

    private fun resetCycleFlags() {
        qiyamObserved = false
        qiyamPeakConf = 0f
        rukuObserved = false
        rukuPeakConf = 0f
        sajda1Observed = false
        sajda1PeakConf = 0f
        sajda1ImpulseCorroborated = false
        sajda1OnsetMs = Long.MIN_VALUE
        sajda1EndMs = Long.MIN_VALUE
        riseCueMs = 0L
        riseObserved = false
        riseConf = 0f
        sajda2Observed = false
        sajda2PeakConf = 0f
        sajda2ImpulseCorroborated = false
        sajda2RiseCueMs = 0L
        cycleContaminated = false
        cycleUncertain = false
        matRiseReleaseMs = 0L
        matCleanReleaseConfirmed = false
        resetUnexplainedSajda()
    }

    private fun resetUnexplainedSajda() {
        unexplainedStage = 0
        unexplainedRefFlexDeg = 0f
        unexplainedMinHeightM = 0f
        unexplainedRiseCueMs = 0L
        unexplainedSajda1EndMs = Long.MIN_VALUE
        unexplainedSajda2RefFlexDeg = 0f
        unexplainedSajda2MinHeightM = 0f
        unexplainedSajda2RiseCueMs = 0L
    }

    private fun enterState(next: PrayerPhaseState, nowMs: Long) {
        currentState = next
        stateEnteredMs = nowMs
        inTransition = false
        exitHoldMs = 0L
        resetCandidateTimers()
    }

    private fun updateHysteresisTimers(
        belief: PostureBelief,
        kinematics: VerticalKinematicsState,
        dtMs: Long,
    ) {
        val pCurrent = when (currentState) {
            PrayerPhaseState.IDLE -> 0f
            PrayerPhaseState.QIYAM, PrayerPhaseState.ITIDAL -> belief.pQiyam
            PrayerPhaseState.RUKU -> belief.pRuku
            PrayerPhaseState.SAJDA_1, PrayerPhaseState.SAJDA_2 -> belief.pSajda
            PrayerPhaseState.JALSA, PrayerPhaseState.TASHAHHUD -> belief.pJalsa
        }
        if (currentState != PrayerPhaseState.IDLE && pCurrent <= config.exitP) {
            exitHoldMs += dtMs
            if (exitHoldMs >= config.exitHoldMs) inTransition = true
        } else {
            exitHoldMs = 0L
            inTransition = false
        }

        qiyamCandMs = if (belief.pQiyam >= config.enterP) qiyamCandMs + dtMs else 0L
        rukuCandMs = if (belief.pRuku >= config.enterP) rukuCandMs + dtMs else 0L
        sajdaCandMs = if (belief.pSajda >= config.enterP) sajdaCandMs + dtMs else 0L
        trouserSajdaStillCandMs = if (belief.pSajda >= config.enterP && kinematics.isStill) {
            trouserSajdaStillCandMs + dtMs
        } else {
            0L
        }
        jalsaCandMs = if (belief.pJalsa >= config.enterP) jalsaCandMs + dtMs else 0L
    }

    private fun resetCandidateTimers() {
        qiyamCandMs = 0L
        rukuCandMs = 0L
        sajdaCandMs = 0L
        trouserSajdaStillCandMs = 0L
        jalsaCandMs = 0L
    }

    private fun syncOutput(observedMask: Int) {
        output.state = currentState
        output.inTransition = inTransition
        output.uiPosture = currentState.toObservedUiPosture(observedMask)
        output.sajdasInCurrent = when {
            sajda2Observed -> 2
            sajda1Observed -> 1
            else -> 0
        }
        output.rukuSeenInCurrent = rukuObserved
        output.qiyamSeenInCurrent = qiyamObserved
        output.jalsaSeenInCurrent = riseObserved
        output.inTashahhudLock = currentState == PrayerPhaseState.TASHAHHUD
        output.completedRakats = completedRakats
        output.learnedTempoMs = learnedTempoMs
        output.rejectedTransitionsCount = rejectedTransitionsCount
        if (output.eventType == FusionEventType.NONE) {
            output.rakatConfidence = lastConfidence
        }
    }

    fun reset() {
        currentState = PrayerPhaseState.IDLE
        inTransition = false
        completedRakats = 0
        sessionStopped = false
        learnedTempoMs = 0L
        lastConfidence = CounterConfidence.HIGH
        rejectedTransitionsCount = 0
        prevTimestampMs = Long.MIN_VALUE
        stateEnteredMs = 0L
        exitHoldMs = 0L
        cycleStartMs = Long.MIN_VALUE
        lastRakatCountedMs = Long.MIN_VALUE
        resetCandidateTimers()
        resetCycleFlags()
        output.reset()
    }
}
