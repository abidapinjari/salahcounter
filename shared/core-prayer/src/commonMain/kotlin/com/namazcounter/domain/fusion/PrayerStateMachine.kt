package com.namazcounter.domain.fusion

import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.Posture
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.trace.FusionTraceRecorder
import com.namazcounter.domain.fusion.trace.RejectDetailUnit
import com.namazcounter.domain.fusion.trace.RejectReason
import kotlin.math.abs

/**
 * Granular Detection V3 salah state-machine phases.
 * Only anatomically valid edges are permitted; invalid transitions are logged and never bridged,
 * except for strictly bounded single-step camera occlusion bridging (never bridging a Sajda).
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
    SAJDA_SAHW_DETECTED,
}

/** Reason codes explaining why a candidate rakat was rejected, bridged, or marked uncertain (zero-allocation bitmask). */
object UncertainRakatReason {
    const val NONE: Int = 0
    const val LOW_SCORE: Int = 1 shl 0
    const val CONTAMINATED: Int = 1 shl 1
    const val DWELL_EXCEEDED: Int = 1 shl 2
    const val TOO_FAST: Int = 1 shl 3
    const val RISE_NOT_OBSERVED: Int = 1 shl 4
    const val RUKU_NOT_OBSERVED: Int = 1 shl 5
    const val BRIDGED_OCCLUSION: Int = 1 shl 6
    const val OCCLUDED: Int = 1 shl 7
    const val STAND_UP_NOT_OBSERVED: Int = 1 shl 8
    const val JALSA_NOT_CLEAR: Int = 1 shl 9

    fun describe(bits: Int): String = when {
        (bits and JALSA_NOT_CLEAR) != 0 -> "Sitting between prostrations not clear — check count"
        (bits and STAND_UP_NOT_OBSERVED) != 0 -> "Standing up not seen — check count"
        (bits and OCCLUDED) != 0 -> "View blocked — check count"
        (bits and BRIDGED_OCCLUSION) != 0 -> "Bridged brief camera occlusion"
        (bits and RUKU_NOT_OBSERVED) != 0 -> "Ruku not observed before prostrations"
        (bits and CONTAMINATED) != 0 -> "Cycle paused by movement or handling"
        (bits and DWELL_EXCEEDED) != 0 -> "Posture held unusually long"
        (bits and TOO_FAST) != 0 -> "Cycle shorter than typical prayer tempo"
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
    var isBridgedOcclusion: Boolean = false
    var sajdasInCurrent: Int = 0
    var rukuSeenInCurrent: Boolean = false
    var qiyamSeenInCurrent: Boolean = false
    var jalsaSeenInCurrent: Boolean = false
    var inTashahhudLock: Boolean = false
    var completedRakats: Int = 0
    var sajdaSahwCount: Int = 0
    var learnedTempoMs: Long = 0L
    var rejectedTransitionsCount: Int = 0
    var confirmedQiyamHold: Boolean = false
    var clearCycleContamination: Boolean = false
    var isMatPhoneCovered: Boolean = false
    var occlusionState: OcclusionState = OcclusionState.FULL
    var tempoUpdated: Boolean = false

    fun reset() {
        state = PrayerPhaseState.IDLE
        inTransition = false
        uiPosture = Posture.UNKNOWN
        eventType = FusionEventType.NONE
        rakatScore = 0f
        rakatConfidence = CounterConfidence.HIGH
        rakatWithoutRuku = false
        uncertainReasonBits = UncertainRakatReason.NONE
        isBridgedOcclusion = false
        sajdasInCurrent = 0
        rukuSeenInCurrent = false
        qiyamSeenInCurrent = false
        jalsaSeenInCurrent = false
        inTashahhudLock = false
        completedRakats = 0
        sajdaSahwCount = 0
        learnedTempoMs = 0L
        rejectedTransitionsCount = 0
        confirmedQiyamHold = false
        clearCycleContamination = false
        isMatPhoneCovered = false
        occlusionState = OcclusionState.FULL
        tempoUpdated = false
    }
}

/**
 * Event-driven, tempo-adaptive, hysteresis-gated salah state machine and weighted rakat confidence scorer.
 *
 * Key properties:
 * - **Event-driven posture entry**: uses body settle (`settleMs = 150 ms`) plus minimal physiological
 *   floors (`200-350 ms`) rather than fixed multi-second speed assumptions.
 * - **Personal tempo model**: learns median posture and rakat durations online per mode (updated ONLY
 *   from `HIGH`-confidence rakats) and makes every remaining guard relative to [tempoModel].
 * - **Timing never hard-rejects on its own**: duration contributes only to the weighted rakat score
 *   (`weight = 0.10`), and first-rakat fresh installs are never duration-penalized.
 * - **Taraweeh / long Qiyam safe**: zero upper dwell guard on `QIYAM` or `TASHAHHUD`.
 * - **Occlusion freeze & bounded single-step bridging**: freezes during `TARGET_OCCLUDED`; bridges at
 *   most ONE non-Sajda canonical step (`<= 1.5 * expected(step)`) capped at `MEDIUM` with
 *   `BRIDGED_OCCLUSION`; longer or multi-step occlusions emit `UNCERTAIN_RAKAT` (`OCCLUDED`).
 * - **Sajda Sahw**: detects `TASHAHHUD -> SAJDA -> JALSA -> SAJDA -> TASHAHHUD` without counting an
 *   extra rakat and emits `SAJDA_SAHW_DETECTED`.
 *
 * Zero heap allocations on the hot `step(...)` path.
 */
class PrayerStateMachine(
    private val config: FusionConfig = FusionConfig.DEFAULT,
    val tempoModel: TempoModel = TempoModel(config),
) {
    /** Reusable output populated in-place by [step]. */
    val output: StateMachineStepOutput = StateMachineStepOutput()

    /** Optional side-channel trace recorder (zero hot-path allocations; never influences decisions). */
    var traceRecorder: FusionTraceRecorder? = null

    var currentState: PrayerPhaseState = PrayerPhaseState.IDLE
        private set
    var inTransition: Boolean = false
        private set
    var completedRakats: Int = 0
        private set
    var targetRakats: Int = 0
        private set
    var sajdaSahwCount: Int = 0
        private set
    var sessionStopped: Boolean = false
        private set
    var learnedTempoMs: Long = 0L
        private set
    var lastConfidence: CounterConfidence = CounterConfidence.HIGH
        private set
    var rejectedTransitionsCount: Int = 0
        private set

    private var matSahwConsumed: Boolean = false
    private var manualRakatCreditPending: Int = 0

    private var prevTimestampMs: Long = Long.MIN_VALUE
    private var stateEnteredMs: Long = 0L

    // Hysteresis & stillness timers (ms)
    private var exitHoldMs: Long = 0L
    private var qiyamCandMs: Long = 0L
    private var rukuCandMs: Long = 0L
    private var sajdaCandMs: Long = 0L
    private var jalsaCandMs: Long = 0L
    private var smStillRunMs: Long = 0L
    var lastBodySettled: Boolean = false
        private set

    // Trace side-channel state (never alters detection behavior)
    private var gateHoldActive: Boolean = false
    private var gateHoldState: ActivityState = ActivityState.STILL
    private var gateHoldStartMs: Long = Long.MIN_VALUE
    private var lastTrackedOcclusion: OcclusionState = OcclusionState.FULL
    private var lastTrackedOcclusionInit: Boolean = false

    val qiyamCandidateMs: Long get() = qiyamCandMs
    val rukuCandidateMs: Long get() = rukuCandMs
    val sajdaCandidateMs: Long get() = sajdaCandMs
    val jalsaCandidateMs: Long get() = jalsaCandMs
    val stillRunMs: Long get() = smStillRunMs

    // Active rakat cycle tracking & per-posture dwell observations for TempoModel
    private var cycleStartMs: Long = Long.MIN_VALUE
    private var lastRakatCountedMs: Long = Long.MIN_VALUE
    private var cycleQiyamMs: Long = 0L
    private var cycleRukuMs: Long = 0L
    private var cycleItidalMs: Long = 0L
    private var cycleSajda1Ms: Long = 0L
    private var cycleJalsaMs: Long = 0L
    private var cycleSajda2Ms: Long = 0L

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
    private var cycleBridgedOcclusion: Boolean = false
    private var matRiseReleaseMs: Long = 0L
    private var matCleanReleaseConfirmed: Boolean = false
    private var lastMatPhoneCovered: Boolean = false
    private var hasLinearAccelForStandUp: Boolean = true

    // Camera occlusion freeze & single-step bridging tracker
    private var occlusionStartMs: Long = Long.MIN_VALUE
    private var occlusionPreState: PrayerPhaseState = PrayerPhaseState.IDLE
    private var pendingOcclusionDurationMs: Long = 0L
    private var pendingOcclusionPreState: PrayerPhaseState = PrayerPhaseState.IDLE
    private var pendingOcclusionReturnMs: Long = Long.MIN_VALUE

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

    // Zero-allocation tracker for Sajda Sahw inside TASHAHHUD:
    // TASHAHHUD -> SAJDA (1) -> JALSA (2) -> SAJDA (3) -> TASHAHHUD (emit SAJDA_SAHW_DETECTED)
    private var sahwStage: Int = 0
    private var sahwRefFlexDeg: Float = 0f
    private var sahwMinHeightM: Float = 0f
    private var sahwRiseCueMs: Long = 0L
    private var sahwSajda1EndMs: Long = Long.MIN_VALUE

    /** True when the worshipper is in Sajda 1 / Jalsa / Sajda 2 / Tashahhud (or unexplained Sajda tracking). */
    val isInPostSajdaPhase: Boolean
        get() = currentState == PrayerPhaseState.SAJDA_1 ||
            currentState == PrayerPhaseState.JALSA ||
            currentState == PrayerPhaseState.SAJDA_2 ||
            currentState == PrayerPhaseState.TASHAHHUD ||
            unexplainedStage != 0

    /** Returns true if any internal floating-point confidence/reference field is non-finite. */
    fun hasNonFiniteState(): Boolean =
        !qiyamPeakConf.isFinite() || !rukuPeakConf.isFinite() ||
            !sajda1PeakConf.isFinite() || !sajda2PeakConf.isFinite() ||
            !riseConf.isFinite() || !sajda1RefFlexDeg.isFinite() ||
            !sajda1MinHeightM.isFinite() || !sajda2RefFlexDeg.isFinite() ||
            !sajda2MinHeightM.isFinite() || !sahwRefFlexDeg.isFinite() ||
            !sahwMinHeightM.isFinite() || !unexplainedRefFlexDeg.isFinite() ||
            !unexplainedMinHeightM.isFinite() || !unexplainedSajda2RefFlexDeg.isFinite() ||
            !unexplainedSajda2MinHeightM.isFinite()

    /**
     * Advances the state machine by one frame.
     *
     * @param effectiveFlexDeg signed flexion (`deg`) in pocket modes or de-rotated torso inclination (`deg`) in camera mode.
     * @param cameraSettled true when camera One-Euro hip & shoulder speed has been below settle threshold for `>= settleMs`.
     * @param occlusionState camera visibility/occlusion state (`FULL` for non-camera modes).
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
        cameraSettled: Boolean = true,
        occlusionState: OcclusionState = OcclusionState.FULL,
        gapDurationMs: Long = 0L,
    ): StateMachineStepOutput {
        output.eventType = FusionEventType.NONE
        output.rakatScore = 0f
        output.rakatConfidence = lastConfidence
        output.rakatWithoutRuku = false
        output.uncertainReasonBits = UncertainRakatReason.NONE
        output.isBridgedOcclusion = false
        output.confirmedQiyamHold = false
        output.clearCycleContamination = false
        output.isMatPhoneCovered = false
        output.occlusionState = occlusionState
        output.tempoUpdated = false
        hasLinearAccelForStandUp = hasLinearAccel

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
            val prevBeforeGap = currentState
            if (currentState != PrayerPhaseState.IDLE && currentState != PrayerPhaseState.TASHAHHUD) {
                currentState = PrayerPhaseState.IDLE
                traceRecorder?.recordPhaseChange(nowMs, prevBeforeGap, PrayerPhaseState.IDLE)
            }
            inTransition = false
            resetCycleFlags()
            resetCandidateTimers()
            if (gateHoldActive) {
                val holdDur = if (gateHoldStartMs != Long.MIN_VALUE) (nowMs - gateHoldStartMs).coerceAtLeast(0L) else 0L
                traceRecorder?.recordGateHoldEnd(nowMs, gateHoldState, holdDur)
                gateHoldActive = false
                gateHoldStartMs = Long.MIN_VALUE
            }
            clearOcclusionTracking()
            lastConfidence = CounterConfidence.UNCERTAIN
            output.eventType = FusionEventType.GAP_FROZEN
            output.rakatConfidence = CounterConfidence.UNCERTAIN
            traceRecorder?.recordGapFrozen(nowMs, gapDurationMs)
            syncOutput(belief.observedMask)
            return output
        }

        // Track camera occlusion state transitions for trace side-channel
        if (mode == TrackingMode.CAMERA) {
            if (!lastTrackedOcclusionInit) {
                lastTrackedOcclusion = occlusionState
                lastTrackedOcclusionInit = true
            } else if (occlusionState != lastTrackedOcclusion) {
                traceRecorder?.recordOcclusionChange(nowMs, lastTrackedOcclusion, occlusionState)
                lastTrackedOcclusion = occlusionState
            }
        }

        // 2. Camera TARGET_OCCLUDED handling: freeze state machine, emit no posture, resume on return
        if (mode == TrackingMode.CAMERA && occlusionState == OcclusionState.TARGET_OCCLUDED) {
            if (occlusionStartMs == Long.MIN_VALUE) {
                occlusionStartMs = nowMs
                occlusionPreState = currentState
            }
            resetCandidateTimers()
            syncOutput(belief.observedMask)
            return output
        } else if (mode == TrackingMode.CAMERA && occlusionStartMs != Long.MIN_VALUE && occlusionState.hasUsablePose) {
            // Target just returned from TARGET_OCCLUDED — capture duration for bounded single-step bridging or UNCERTAIN
            pendingOcclusionDurationMs = (nowMs - occlusionStartMs).coerceAtLeast(0L)
            pendingOcclusionPreState = occlusionPreState
            pendingOcclusionReturnMs = nowMs
            occlusionStartMs = Long.MIN_VALUE
            resetCandidateTimers()
        } else if (mode == TrackingMode.CAMERA && occlusionState == OcclusionState.LOST) {
            resetCandidateTimers()
            syncOutput(belief.observedMask)
            return output
        }

        // Expire pending occlusion bridging context if target stayed smoothly in same posture > 3 s
        if (pendingOcclusionReturnMs != Long.MIN_VALUE &&
            (nowMs - pendingOcclusionReturnMs) > OCCLUSION_RECOVERY_WINDOW_MS
        ) {
            clearPendingOcclusion()
        }

        // 3. Activity gate hold: non-prayer activity pauses state advancement & can contaminate cycle
        //    (transient pocket BUMP has allowsStateAdvance = true and never contaminates)
        if (activity.cycleContaminated) {
            cycleContaminated = true
            resetUnexplainedSajda()
        }
        if (!activity.state.allowsStateAdvance) {
            val tr = traceRecorder
            if (tr != null && tr.enabled) {
                if (!gateHoldActive) {
                    gateHoldActive = true
                    gateHoldState = activity.state
                    gateHoldStartMs = nowMs
                    tr.recordGateHoldStart(nowMs, activity.state, activity.reasonBits)
                } else if (gateHoldState != activity.state) {
                    val prevDur = if (gateHoldStartMs != Long.MIN_VALUE) (nowMs - gateHoldStartMs).coerceAtLeast(0L) else 0L
                    tr.recordGateHoldEnd(nowMs, gateHoldState, prevDur)
                    gateHoldState = activity.state
                    gateHoldStartMs = nowMs
                    tr.recordGateHoldStart(nowMs, activity.state, activity.reasonBits)
                }
                tr.recordTransitionRejected(
                    tMs = nowMs,
                    from = currentState,
                    wanted = inferWantedPhaseForTrace(belief, currentState),
                    reason = RejectReason.GATE_HELD,
                    detailValue = activity.blockingDurationMs.toFloat(),
                    detailBits = activity.reasonBits,
                )
            }
            resetCandidateTimers()
            smStillRunMs = 0L
            syncOutput(belief.observedMask)
            return output
        } else if (gateHoldActive) {
            val holdDur = if (gateHoldStartMs != Long.MIN_VALUE) (nowMs - gateHoldStartMs).coerceAtLeast(0L) else 0L
            traceRecorder?.recordGateHoldEnd(nowMs, gateHoldState, holdDur)
            gateHoldActive = false
            gateHoldStartMs = Long.MIN_VALUE
        }

        // 4. Relative max dwell guard (ZERO upper bound on IDLE, QIYAM, or TASHAHHUD for Taraweeh safety)
        val dwellSlot = currentState.toTempoSlotOrNull()
        if (dwellSlot != null &&
            currentState != PrayerPhaseState.QIYAM &&
            (nowMs - stateEnteredMs) > tempoModel.slowBound(dwellSlot)
        ) {
            cycleUncertain = true
        }

        // 5. Update stillness & entry/exit hysteresis timers
        if (kinematics.isStill && !kinematics.inTransitionWindow) {
            smStillRunMs += dtMs
        } else {
            smStillRunMs = 0L
        }
        updateHysteresisTimers(belief, dtMs, nowMs)

        // 6. Advance mode-appropriate state graph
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
                cameraSettled = cameraSettled,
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
        resetSahwTracker()
        clearOcclusionTracking()
        resetCandidateTimers()
    }

    /** Configures the active prayer's target rakat count (0 = unspecified) used to gate Sajda Sahw. */
    fun setTargetRakats(target: Int) {
        val clamped = target.coerceAtLeast(0)
        targetRakats = clamped
        if (clamped <= 0 || completedRakats < clamped) {
            matSahwConsumed = false
        }
    }

    /**
     * Synchronizes [completedRakats] after a mid-session manual `+1`/`-1` or review edit WITHOUT
     * disturbing the in-progress rakat phase, cycle flags, or candidate hysteresis timers.
     * For session start, Masbuq `startFrom`, Taraweeh next set, or Reset, use [resetCycleForNewStart].
     */
    fun setCompletedRakats(count: Int) {
        val clamped = count.coerceAtLeast(0)
        val delta = clamped - completedRakats
        if (delta > 0 && (sajda1Observed || sajda2Observed)) {
            manualRakatCreditPending += delta
        } else if (delta < 0 && manualRakatCreditPending > 0) {
            manualRakatCreditPending = (manualRakatCreditPending + delta).coerceAtLeast(0)
        }
        completedRakats = clamped
        if (targetRakats <= 0 || clamped < targetRakats) {
            matSahwConsumed = false
        }
        output.completedRakats = clamped
    }

    /**
     * Resets all in-progress cycle state and sets [completedRakats] to [completedCount].
     * Intended for session start, Masbuq `startFrom`, Taraweeh next set, and explicit Reset.
     */
    fun resetCycleForNewStart(completedCount: Int = 0) {
        val clamped = completedCount.coerceAtLeast(0)
        completedRakats = clamped
        currentState = PrayerPhaseState.IDLE
        inTransition = false
        sessionStopped = false
        matSahwConsumed = false
        manualRakatCreditPending = 0
        gateHoldActive = false
        gateHoldStartMs = Long.MIN_VALUE
        lastTrackedOcclusion = OcclusionState.FULL
        lastTrackedOcclusionInit = false
        lastBodySettled = false
        resetCycleFlags()
        resetSahwTracker()
        clearOcclusionTracking()
        resetCandidateTimers()
        output.eventType = FusionEventType.NONE
        output.rakatScore = 0f
        output.rakatConfidence = lastConfidence
        output.rakatWithoutRuku = false
        output.uncertainReasonBits = UncertainRakatReason.NONE
        output.isBridgedOcclusion = false
        output.confirmedQiyamHold = false
        output.clearCycleContamination = false
        output.isMatPhoneCovered = false
        output.tempoUpdated = false
        syncOutput(PostureObservedMask.NONE)
    }

    private fun stepPrayerMat(nowMs: Long, dtMs: Long, belief: PostureBelief) {
        // Object covering the phone (cloth/bag > max(60 s, 5 * medianSajda) or <5% lux > 60 s):
        // pause counting cleanly and auto-resume once cleared.
        if (belief.matPhoneCovered) {
            output.isMatPhoneCovered = true
            if (!lastMatPhoneCovered) {
                lastMatPhoneCovered = true
                if (currentState != PrayerPhaseState.IDLE) {
                    enterState(PrayerPhaseState.IDLE, nowMs)
                }
                resetCycleFlags()
                resetCandidateTimers()
            }
            return
        }
        if (lastMatPhoneCovered) {
            lastMatPhoneCovered = false
            cycleStartMs = nowMs
            resetCandidateTimers()
        }

        if (cycleStartMs == Long.MIN_VALUE) {
            cycleStartMs = nowMs
        }
        val matSajdaFloorMs = config.physioFloorSajdaMs
        val pairGapMaxMs = tempoModel.matPairGapMaxMs()
        val pairGapMinMs = tempoModel.matPairGapMinMs()

        when (currentState) {
            PrayerPhaseState.IDLE -> {
                val minBetweenPairs = if (lastRakatCountedMs == Long.MIN_VALUE) {
                    0L
                } else {
                    tempoModel.matMinBetweenPairsMs()
                }
                val gapFromPrevOk = lastRakatCountedMs == Long.MIN_VALUE ||
                    (nowMs - lastRakatCountedMs) >= minBetweenPairs

                if (sajdaCandMs >= matSajdaFloorMs && gapFromPrevOk) {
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
                    cycleBridgedOcclusion = false
                    output.clearCycleContamination = true
                } else if (sajdaCandMs >= matSajdaFloorMs && !gapFromPrevOk) {
                    traceRecorder?.recordTransitionRejected(
                        tMs = nowMs,
                        from = PrayerPhaseState.IDLE,
                        wanted = PrayerPhaseState.SAJDA_1,
                        reason = RejectReason.MAT_GAP_BETWEEN_PAIRS,
                        detailValue = (nowMs - lastRakatCountedMs).toFloat(),
                    )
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
                if (gapMs > pairGapMaxMs) {
                    // Single sajda timed out (Sujood al-Tilawah / single cover) -> 0 rakats, no warning
                    enterState(PrayerPhaseState.IDLE, nowMs)
                    resetCycleFlags()
                    cycleStartMs = nowMs
                    return
                }
                if (sajdaCandMs >= matSajdaFloorMs) {
                    val sajda2OnsetGap = (nowMs - sajdaCandMs) - sajda1EndMs + config.exitHoldMs
                    val releaseSatisfied = matRiseReleaseMs >= config.physioFloorJalsaMs ||
                        (matCleanReleaseConfirmed && sajda2OnsetGap >= pairGapMinMs)
                    if (sajda2OnsetGap in pairGapMinMs..pairGapMaxMs && releaseSatisfied) {
                        riseObserved = true
                        riseConf = if (belief.matLuxRecovered && belief.matProximityFar) 0.95f else 0.85f
                        enterState(PrayerPhaseState.SAJDA_2, nowMs)
                        sajda2Observed = true
                        sajda2PeakConf = belief.confidence
                        sajda2ImpulseCorroborated = belief.matFloorCorroborated
                    } else {
                        // Too quick flicker (< pairGapMinMs) or incomplete release — reject once and reset candidate hold
                        rejectedTransitionsCount += 1
                        if (sajda2OnsetGap < pairGapMinMs) {
                            traceRecorder?.recordTransitionRejected(
                                tMs = nowMs,
                                from = PrayerPhaseState.JALSA,
                                wanted = PrayerPhaseState.SAJDA_2,
                                reason = RejectReason.MAT_PAIR_TOO_FAST,
                                detailValue = sajda2OnsetGap.toFloat(),
                            )
                        } else if (!releaseSatisfied) {
                            traceRecorder?.recordTransitionRejected(
                                tMs = nowMs,
                                from = PrayerPhaseState.JALSA,
                                wanted = PrayerPhaseState.SAJDA_2,
                                reason = RejectReason.FLOOR_NOT_MET,
                                detailValue = matRiseReleaseMs.toFloat(),
                            )
                        }
                        sajdaCandMs = 0L
                    }
                }
            }
            PrayerPhaseState.SAJDA_2 -> {
                if (belief.confidence > sajda2PeakConf) sajda2PeakConf = belief.confidence
                if (belief.matFloorCorroborated) sajda2ImpulseCorroborated = true
                val released = belief.matLuxRecovered || belief.matProximityFar
                if (exitHoldMs >= config.exitHoldMs && released) {
                    recordExitedStateDwell(PrayerPhaseState.SAJDA_2, nowMs)
                    evaluateAndMaybeCountRakat(nowMs, PostureObservedMask.SAJDA)
                    enterState(PrayerPhaseState.IDLE, nowMs, recordPrevDwell = false)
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
        cameraSettled: Boolean,
    ) {
        val canObserveRuku = PostureObservedMask.canObserveRuku(belief.observedMask)
        val isTrouser = mode == TrackingMode.POCKET_TROUSER
        val isCamera = mode == TrackingMode.CAMERA

        // Event-driven settlement gate:
        // - Pocket modes: transition window closed AND still >= settleMs (150 ms)
        // - Camera mode: One-Euro filtered hip & shoulder speed below threshold for >= settleMs (150 ms)
        val bodySettled = if (isCamera) {
            cameraSettled
        } else {
            !kinematics.inTransitionWindow && maxOf(kinematics.stillDurationMs, smStillRunMs) >= config.settleMs
        }
        lastBodySettled = bodySettled

        val qiyamReady = qiyamCandMs >= config.physioFloorQiyamMs && bodySettled
        val rukuReady = rukuCandMs >= config.physioFloorRukuMs && bodySettled
        val sajdaReady = sajdaCandMs >= config.physioFloorSajdaMs && bodySettled
        val jalsaReady = jalsaCandMs >= config.physioFloorJalsaMs && bodySettled

        val trouserDescentHeightOk = !isTrouser ||
            !hasLinearAccel ||
            kinematics.heightRelQiyamM <= -config.trouserSajdaMinDropM ||
            kinematics.lastTransitionDeltaM <= -config.trouserSajdaMinDropM

        // Handle post-TARGET_OCCLUDED camera recovery (bounded single-step bridging or explicit UNCERTAIN_RAKAT)
        if (isCamera && pendingOcclusionReturnMs != Long.MIN_VALUE) {
            if (handlePostOcclusionRecovery(
                    nowMs = nowMs,
                    belief = belief,
                    effectiveFlexDeg = effectiveFlexDeg,
                    kinematics = kinematics,
                    cameraStandUpConfirmed = cameraStandUpConfirmed,
                    qiyamReady = qiyamReady,
                    sajdaReady = sajdaReady,
                    jalsaReady = jalsaReady,
                )
            ) {
                return
            }
        }

        when (currentState) {
            PrayerPhaseState.IDLE -> {
                if (qiyamReady && (!isCamera || cameraStandUpConfirmed)) {
                    enterState(PrayerPhaseState.QIYAM, nowMs)
                    startCleanCycle(nowMs, belief.confidence)
                } else if (sajdaReady || rukuReady) {
                    // Disallowed IDLE -> RUKU/SAJDA direct jump: ignore & log once per settled candidate
                    rejectedTransitionsCount += 1
                    traceRecorder?.recordTransitionRejected(
                        tMs = nowMs,
                        from = PrayerPhaseState.IDLE,
                        wanted = if (sajdaReady) PrayerPhaseState.SAJDA_1 else PrayerPhaseState.RUKU,
                        reason = RejectReason.IDLE_DIRECT_TO_RUKU_OR_SAJDA,
                        detailValue = effectiveFlexDeg,
                    )
                    sajdaCandMs = 0L
                    rukuCandMs = 0L
                } else if (qiyamReady && isCamera && !cameraStandUpConfirmed) {
                    traceRecorder?.recordTransitionRejected(
                        tMs = nowMs,
                        from = PrayerPhaseState.IDLE,
                        wanted = PrayerPhaseState.QIYAM,
                        reason = RejectReason.STAND_UP_NOT_CONFIRMED,
                        detailValue = effectiveFlexDeg,
                        detailBits = RejectDetailUnit.DEGREES,
                    )
                } else if (qiyamCandMs >= config.physioFloorQiyamMs && !bodySettled) {
                    traceRecorder?.recordTransitionRejected(
                        tMs = nowMs,
                        from = PrayerPhaseState.IDLE,
                        wanted = PrayerPhaseState.QIYAM,
                        reason = RejectReason.NOT_SETTLED,
                        detailValue = maxOf(kinematics.stillDurationMs, smStillRunMs).toFloat(),
                    )
                }
            }

            PrayerPhaseState.QIYAM -> {
                if (belief.confidence > qiyamPeakConf) qiyamPeakConf = belief.confidence
                if (cycleContaminated &&
                    !rukuObserved &&
                    !sajda1Observed &&
                    !sajda2Observed &&
                    unexplainedStage == 0 &&
                    qiyamReady &&
                    (!isCamera || cameraStandUpConfirmed)
                ) {
                    startCleanCycle(nowMs, belief.confidence)
                }
                if (unexplainedStage == 0 &&
                    bodySettled &&
                    qiyamCandMs >= config.physioFloorQiyamMs &&
                    belief.pQiyam >= config.enterP
                ) {
                    output.confirmedQiyamHold = true
                }
                if (rukuReady) {
                    resetUnexplainedSajda()
                    enterState(PrayerPhaseState.RUKU, nowMs)
                    rukuObserved = true
                    rukuPeakConf = belief.confidence
                } else if (!canObserveRuku) {
                    // Allowed ONLY when mode cannot reliably observe Ruku (e.g. POCKET_TROUSER)
                    if (sajdaReady && trouserDescentHeightOk) {
                        enterSajda1(nowMs, belief.confidence, effectiveFlexDeg, kinematics.heightRelQiyamM)
                    } else if (sajdaReady && !trouserDescentHeightOk) {
                        traceRecorder?.recordTransitionRejected(
                            tMs = nowMs,
                            from = PrayerPhaseState.QIYAM,
                            wanted = PrayerPhaseState.SAJDA_1,
                            reason = RejectReason.TROUSER_DROP_TOO_SMALL,
                            detailValue = minOf(kinematics.heightRelQiyamM, kinematics.lastTransitionDeltaM),
                        )
                    } else if (sajdaCandMs >= config.physioFloorSajdaMs && !bodySettled) {
                        traceRecorder?.recordTransitionRejected(
                            tMs = nowMs,
                            from = PrayerPhaseState.QIYAM,
                            wanted = PrayerPhaseState.SAJDA_1,
                            reason = RejectReason.NOT_SETTLED,
                            detailValue = maxOf(kinematics.stillDurationMs, smStillRunMs).toFloat(),
                        )
                    }
                } else {
                    if (rukuCandMs >= config.physioFloorRukuMs && !bodySettled) {
                        traceRecorder?.recordTransitionRejected(
                            tMs = nowMs,
                            from = PrayerPhaseState.QIYAM,
                            wanted = PrayerPhaseState.RUKU,
                            reason = RejectReason.NOT_SETTLED,
                            detailValue = maxOf(kinematics.stillDurationMs, smStillRunMs).toFloat(),
                        )
                    }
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
                        bodySettled = bodySettled,
                        sajdaReady = sajdaReady,
                        jalsaReady = jalsaReady,
                    )
                }
            }

            PrayerPhaseState.RUKU -> {
                if (belief.confidence > rukuPeakConf) rukuPeakConf = belief.confidence
                if (qiyamReady) {
                    enterState(PrayerPhaseState.ITIDAL, nowMs)
                    if (belief.confidence > qiyamPeakConf) qiyamPeakConf = belief.confidence
                } else if (sajdaReady) {
                    // Disallowed RUKU -> SAJDA_1 direct skip (must pass through ITIDAL unless bridged from occlusion)
                    rejectedTransitionsCount += 1
                    traceRecorder?.recordTransitionRejected(
                        tMs = nowMs,
                        from = PrayerPhaseState.RUKU,
                        wanted = PrayerPhaseState.SAJDA_1,
                        reason = RejectReason.RUKU_DIRECT_TO_SAJDA,
                        detailValue = effectiveFlexDeg,
                    )
                    sajdaCandMs = 0L
                } else if (qiyamCandMs >= config.physioFloorQiyamMs && !bodySettled) {
                    traceRecorder?.recordTransitionRejected(
                        tMs = nowMs,
                        from = PrayerPhaseState.RUKU,
                        wanted = PrayerPhaseState.ITIDAL,
                        reason = RejectReason.NOT_SETTLED,
                        detailValue = maxOf(kinematics.stillDurationMs, smStillRunMs).toFloat(),
                    )
                }
            }

            PrayerPhaseState.ITIDAL -> {
                if (belief.confidence > qiyamPeakConf) qiyamPeakConf = belief.confidence
                if (sajdaReady && trouserDescentHeightOk) {
                    enterSajda1(nowMs, belief.confidence, effectiveFlexDeg, kinematics.heightRelQiyamM)
                } else if (rukuReady) {
                    // Re-bowed into Ruku
                    enterState(PrayerPhaseState.RUKU, nowMs)
                    rukuObserved = true
                    if (belief.confidence > rukuPeakConf) rukuPeakConf = belief.confidence
                } else if ((nowMs - stateEnteredMs) >= tempoModel.rukuQiyamExpiryMs()) {
                    // Ruku-return expired after relative Qiyam window -> return cleanly to QIYAM
                    enterState(PrayerPhaseState.QIYAM, nowMs)
                    rukuObserved = false
                    rukuPeakConf = 0f
                } else if (sajdaReady && !trouserDescentHeightOk) {
                    traceRecorder?.recordTransitionRejected(
                        tMs = nowMs,
                        from = PrayerPhaseState.ITIDAL,
                        wanted = PrayerPhaseState.SAJDA_1,
                        reason = RejectReason.TROUSER_DROP_TOO_SMALL,
                        detailValue = minOf(kinematics.heightRelQiyamM, kinematics.lastTransitionDeltaM),
                    )
                } else if (sajdaCandMs >= config.physioFloorSajdaMs && !bodySettled) {
                    traceRecorder?.recordTransitionRejected(
                        tMs = nowMs,
                        from = PrayerPhaseState.ITIDAL,
                        wanted = PrayerPhaseState.SAJDA_1,
                        reason = RejectReason.NOT_SETTLED,
                        detailValue = maxOf(kinematics.stillDurationMs, smStillRunMs).toFloat(),
                    )
                }
            }

            PrayerPhaseState.SAJDA_1 -> {
                if (belief.confidence > sajda1PeakConf) sajda1PeakConf = belief.confidence
                if ((isCamera || kinematics.isStill) && belief.pSajda >= 0.80f) {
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

                // Observed rise rule (SAJDA_1 -> JALSA)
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

                if (jalsaReady && riseCueMs >= config.riseMinMs) {
                    riseObserved = true
                    val bothCues = if (isTrouser) {
                        flexRiseDeg >= 30f && heightRiseM >= 0.12f
                    } else {
                        flexRiseDeg >= config.riseMinFlexDeg && heightRiseM >= config.riseMinHeightM
                    }
                    riseConf = if (bothCues) 0.96f else 0.86f
                    enterState(PrayerPhaseState.JALSA, nowMs)
                } else if (isStandUpConfirmed(mode, effectiveFlexDeg, kinematics, cameraStandUpConfirmed, bodySettled)) {
                    // Stood all the way back up after only 1 Sajda -> abort cycle (0 rakats)
                    handleSingleSajdaAbort(nowMs, belief.confidence)
                } else if (jalsaReady && riseCueMs < config.riseMinMs) {
                    traceRecorder?.recordTransitionRejected(
                        tMs = nowMs,
                        from = PrayerPhaseState.SAJDA_1,
                        wanted = PrayerPhaseState.JALSA,
                        reason = RejectReason.RISE_NOT_OBSERVED,
                        detailValue = flexRiseDeg,
                    )
                } else if (jalsaCandMs >= config.physioFloorJalsaMs && !bodySettled) {
                    traceRecorder?.recordTransitionRejected(
                        tMs = nowMs,
                        from = PrayerPhaseState.SAJDA_1,
                        wanted = PrayerPhaseState.JALSA,
                        reason = RejectReason.NOT_SETTLED,
                        detailValue = maxOf(kinematics.stillDurationMs, smStillRunMs).toFloat(),
                    )
                }
            }

            PrayerPhaseState.JALSA -> {
                if (sajdaReady) {
                    enterState(PrayerPhaseState.SAJDA_2, nowMs)
                    sajda2Observed = true
                    sajda2PeakConf = belief.confidence
                    sajda2RefFlexDeg = effectiveFlexDeg
                    sajda2MinHeightM = kinematics.heightRelQiyamM
                    sajda2RiseCueMs = 0L
                } else if (isStandUpConfirmed(mode, effectiveFlexDeg, kinematics, cameraStandUpConfirmed, bodySettled)) {
                    // Stood up from Jalsa without performing Sajda 2 -> abort cycle (0 rakats)
                    handleSingleSajdaAbort(nowMs, belief.confidence)
                } else if (sajdaCandMs >= config.physioFloorSajdaMs && !bodySettled) {
                    traceRecorder?.recordTransitionRejected(
                        tMs = nowMs,
                        from = PrayerPhaseState.JALSA,
                        wanted = PrayerPhaseState.SAJDA_2,
                        reason = RejectReason.NOT_SETTLED,
                        detailValue = maxOf(kinematics.stillDurationMs, smStillRunMs).toFloat(),
                    )
                } else if (qiyamReady) {
                    traceRecorder?.recordTransitionRejected(
                        tMs = nowMs,
                        from = PrayerPhaseState.JALSA,
                        wanted = PrayerPhaseState.QIYAM,
                        reason = RejectReason.STAND_UP_NOT_CONFIRMED,
                        detailValue = if (isTrouser) effectiveFlexDeg else kinematics.heightRelQiyamM,
                        detailBits = if (isTrouser) RejectDetailUnit.DEGREES else RejectDetailUnit.METERS,
                    )
                }
            }

            PrayerPhaseState.SAJDA_2 -> {
                if (belief.confidence > sajda2PeakConf) sajda2PeakConf = belief.confidence
                if ((isCamera || kinematics.isStill) && belief.pSajda >= 0.80f) {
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
                if (isStandUpConfirmed(mode, effectiveFlexDeg, kinematics, cameraStandUpConfirmed, bodySettled)) {
                    recordExitedStateDwell(PrayerPhaseState.SAJDA_2, nowMs)
                    evaluateAndMaybeCountRakat(nowMs, belief.observedMask)
                    enterState(PrayerPhaseState.QIYAM, nowMs, recordPrevDwell = false)
                    startCleanCycle(nowMs, belief.confidence)
                } else if (jalsaReady && sajda2RiseCueMs >= config.riseMinMs) {
                    recordExitedStateDwell(PrayerPhaseState.SAJDA_2, nowMs)
                    evaluateAndMaybeCountRakat(nowMs, belief.observedMask)
                    enterState(PrayerPhaseState.TASHAHHUD, nowMs, recordPrevDwell = false)
                    resetCycleFlags()
                    resetSahwTracker()
                } else if (jalsaReady && sajda2RiseCueMs < config.riseMinMs) {
                    traceRecorder?.recordTransitionRejected(
                        tMs = nowMs,
                        from = PrayerPhaseState.SAJDA_2,
                        wanted = PrayerPhaseState.TASHAHHUD,
                        reason = RejectReason.RISE_NOT_OBSERVED,
                        detailValue = flexRise2Deg,
                    )
                } else if (qiyamReady) {
                    traceRecorder?.recordTransitionRejected(
                        tMs = nowMs,
                        from = PrayerPhaseState.SAJDA_2,
                        wanted = PrayerPhaseState.QIYAM,
                        reason = RejectReason.STAND_UP_NOT_CONFIRMED,
                        detailValue = if (isTrouser) effectiveFlexDeg else kinematics.heightRelQiyamM,
                        detailBits = if (isTrouser) RejectDetailUnit.DEGREES else RejectDetailUnit.METERS,
                    )
                }
            }

            PrayerPhaseState.TASHAHHUD -> {
                // Held indefinitely until standing up for next rakat (middle Tashahhud / Jalsat al-Istiraha),
                // Sajda Sahw (TASHAHHUD -> SAJDA -> JALSA -> SAJDA -> TASHAHHUD with no Qiyam), or stopSession().
                if (isStandUpConfirmed(mode, effectiveFlexDeg, kinematics, cameraStandUpConfirmed, bodySettled)) {
                    resetSahwTracker()
                    enterState(PrayerPhaseState.QIYAM, nowMs)
                    startCleanCycle(nowMs, belief.confidence)
                } else {
                    if (qiyamReady) {
                        traceRecorder?.recordTransitionRejected(
                            tMs = nowMs,
                            from = PrayerPhaseState.TASHAHHUD,
                            wanted = PrayerPhaseState.QIYAM,
                            reason = RejectReason.STAND_UP_NOT_CONFIRMED,
                            detailValue = if (isTrouser) effectiveFlexDeg else kinematics.heightRelQiyamM,
                            detailBits = if (isTrouser) RejectDetailUnit.DEGREES else RejectDetailUnit.METERS,
                        )
                    }
                    stepSajdaSahwInTashahhud(
                        mode = mode,
                        nowMs = nowMs,
                        dtMs = dtMs,
                        belief = belief,
                        effectiveFlexDeg = effectiveFlexDeg,
                        kinematics = kinematics,
                        sajdaReady = sajdaReady,
                        jalsaReady = jalsaReady,
                    )
                }
            }
        }
    }

    /**
     * Handles post-`TARGET_OCCLUDED` recovery in Camera mode with strictly bounded single-step bridging:
     * - Bridges at most ONE canonical non-Sajda step (`SAJDA_1 -> [JALSA] -> SAJDA_2` or
     *   `RUKU -> [ITIDAL] -> SAJDA_1`) when occlusion duration `<= 1.5 * expected(missedStep)`.
     * - NEVER bridges 2 steps and NEVER bridges a Sajda itself (both Sajdas must be observed).
     * - Longer or multi-step occlusions during an active cycle emit `UNCERTAIN_RAKAT` (`OCCLUDED`).
     *
     * @return true if this frame was completely handled by occlusion recovery.
     */
    private fun handlePostOcclusionRecovery(
        nowMs: Long,
        belief: PostureBelief,
        effectiveFlexDeg: Float,
        kinematics: VerticalKinematicsState,
        cameraStandUpConfirmed: Boolean,
        qiyamReady: Boolean,
        sajdaReady: Boolean,
        jalsaReady: Boolean,
    ): Boolean {
        val pre = pendingOcclusionPreState
        val dur = pendingOcclusionDurationMs
        val maxBridgeJalsa = tempoModel.occlusionBridgeMaxMs(TempoSlot.JALSA)
        val maxBridgeItidal = tempoModel.occlusionBridgeMaxMs(TempoSlot.ITIDAL)

        // 1. Bounded single-step bridge: SAJDA_1 -> [occluded JALSA] -> SAJDA_2
        if (pre == PrayerPhaseState.SAJDA_1 && currentState == PrayerPhaseState.SAJDA_1) {
            if (sajdaReady && dur in config.physioFloorJalsaMs..maxBridgeJalsa) {
                riseObserved = true
                riseConf = 0.72f
                cycleBridgedOcclusion = true
                enterState(PrayerPhaseState.SAJDA_2, nowMs)
                sajda2Observed = true
                sajda2PeakConf = belief.confidence
                sajda2RefFlexDeg = effectiveFlexDeg
                sajda2MinHeightM = kinematics.heightRelQiyamM
                sajda2RiseCueMs = 0L
                clearPendingOcclusion()
                return true
            }
            if ((sajdaReady && dur > maxBridgeJalsa) ||
                (qiyamReady && cameraStandUpConfirmed && dur > maxBridgeJalsa) ||
                (jalsaReady && dur > maxBridgeJalsa)
            ) {
                emitOccludedUncertain(nowMs, belief.confidence, qiyamReady && cameraStandUpConfirmed, jalsaReady)
                return true
            }
        }

        // 2. Bounded single-step bridge: RUKU -> [occluded ITIDAL] -> SAJDA_1
        if (pre == PrayerPhaseState.RUKU && currentState == PrayerPhaseState.RUKU) {
            if (sajdaReady && dur in config.physioFloorQiyamMs..maxBridgeItidal) {
                cycleBridgedOcclusion = true
                enterSajda1(nowMs, belief.confidence, effectiveFlexDeg, kinematics.heightRelQiyamM)
                clearPendingOcclusion()
                return true
            }
            if ((sajdaReady && dur > maxBridgeItidal) ||
                (jalsaReady && dur > maxBridgeItidal) ||
                (qiyamReady && cameraStandUpConfirmed && dur > maxOf(maxBridgeItidal, tempoModel.expected(TempoSlot.SAJDA) * 2L))
            ) {
                emitOccludedUncertain(nowMs, belief.confidence, qiyamReady && cameraStandUpConfirmed, jalsaReady)
                return true
            }
        }

        // 3. Occlusion during ITIDAL / JALSA / SAJDA_2 (cannot bridge a Sajda itself):
        //    If target was occluded long enough to miss a Sajda and returns in QIYAM or seated JALSA/TASHAHHUD,
        //    emit explicit UNCERTAIN_RAKAT (OCCLUDED) instead of silently dropping the rakat!
        val midCyclePre = pre == PrayerPhaseState.ITIDAL ||
            pre == PrayerPhaseState.JALSA ||
            pre == PrayerPhaseState.SAJDA_2
        val longOcclusionThreshold = maxOf(maxBridgeJalsa, maxBridgeItidal)
        if (midCyclePre && dur > longOcclusionThreshold) {
            val returnedStanding = qiyamReady && cameraStandUpConfirmed
            val returnedSeated = jalsaReady
            val returnedSajda = sajdaReady && pre == PrayerPhaseState.SAJDA_2
            if (returnedStanding || returnedSeated || returnedSajda) {
                emitOccludedUncertain(nowMs, belief.confidence, returnedStanding, returnedSeated)
                return true
            }
        }

        return false
    }

    private fun emitOccludedUncertain(
        nowMs: Long,
        conf: Float,
        returnedStanding: Boolean,
        returnedSeated: Boolean,
    ) {
        val pre = pendingOcclusionPreState
        val dur = pendingOcclusionDurationMs
        lastConfidence = CounterConfidence.UNCERTAIN
        output.eventType = FusionEventType.UNCERTAIN_RAKAT
        output.rakatScore = 0f
        output.rakatConfidence = CounterConfidence.UNCERTAIN
        output.uncertainReasonBits = UncertainRakatReason.OCCLUDED
        traceRecorder?.recordTransitionRejected(
            tMs = nowMs,
            from = pre,
            wanted = currentState,
            reason = RejectReason.OCCLUDED_TOO_LONG,
            detailValue = dur.toFloat(),
        )
        traceRecorder?.recordRakatUncertain(nowMs, 0f, UncertainRakatReason.OCCLUDED)
        clearPendingOcclusion()
        resetCycleFlags()
        when {
            returnedStanding -> {
                enterState(PrayerPhaseState.QIYAM, nowMs, recordPrevDwell = false)
                startCleanCycle(nowMs, conf)
            }
            returnedSeated -> {
                enterState(PrayerPhaseState.TASHAHHUD, nowMs, recordPrevDwell = false)
                resetSahwTracker()
            }
            else -> {
                enterState(PrayerPhaseState.IDLE, nowMs, recordPrevDwell = false)
            }
        }
    }

    /**
     * Detects Sajda Sahw (`TASHAHHUD -> SAJDA -> JALSA -> SAJDA -> TASHAHHUD`) with no Qiyam between them.
     * Emits [FusionEventType.SAJDA_SAHW_DETECTED] without incrementing [completedRakats].
     */
    private fun stepSajdaSahwInTashahhud(
        mode: TrackingMode,
        nowMs: Long,
        dtMs: Long,
        belief: PostureBelief,
        effectiveFlexDeg: Float,
        kinematics: VerticalKinematicsState,
        sajdaReady: Boolean,
        jalsaReady: Boolean,
    ) {
        val isTrouser = mode == TrackingMode.POCKET_TROUSER
        val isCamera = mode == TrackingMode.CAMERA

        when (sahwStage) {
            0 -> {
                if (sajdaReady) {
                    sahwStage = 1
                    sahwRefFlexDeg = effectiveFlexDeg
                    sahwMinHeightM = kinematics.heightRelQiyamM
                    sahwRiseCueMs = 0L
                    sahwSajda1EndMs = Long.MIN_VALUE
                    sajdaCandMs = 0L
                }
            }
            1 -> {
                if ((isCamera || kinematics.isStill) && belief.pSajda >= 0.80f) {
                    if (isTrouser) {
                        if (effectiveFlexDeg < sahwRefFlexDeg) sahwRefFlexDeg = effectiveFlexDeg
                    } else {
                        if (effectiveFlexDeg > sahwRefFlexDeg) sahwRefFlexDeg = effectiveFlexDeg
                    }
                    if (kinematics.heightRelQiyamM < sahwMinHeightM) sahwMinHeightM = kinematics.heightRelQiyamM
                }
                val flexRise = if (isTrouser) effectiveFlexDeg - sahwRefFlexDeg else sahwRefFlexDeg - effectiveFlexDeg
                val heightRise = maxOf(kinematics.heightRelQiyamM - sahwMinHeightM, kinematics.lastTransitionDeltaM)
                val riseOk = if (isTrouser) {
                    flexRise >= 25f || (heightRise >= 0.12f && belief.pJalsa >= config.enterP)
                } else {
                    flexRise >= config.riseMinFlexDeg || heightRise >= config.riseMinHeightM
                }
                if (riseOk) {
                    sahwRiseCueMs += dtMs
                } else if (belief.pSajda >= config.enterP) {
                    sahwRiseCueMs = 0L
                }
                if (jalsaReady && sahwRiseCueMs >= config.riseMinMs) {
                    sahwStage = 2
                    sahwSajda1EndMs = nowMs
                    sajdaCandMs = 0L
                    jalsaCandMs = 0L
                }
            }
            2 -> {
                val gapMs = if (sahwSajda1EndMs != Long.MIN_VALUE) nowMs - sahwSajda1EndMs else 0L
                if (gapMs > tempoModel.matPairGapMaxMs()) {
                    resetSahwTracker()
                } else if (sajdaReady) {
                    sahwStage = 3
                    sahwRefFlexDeg = effectiveFlexDeg
                    sahwMinHeightM = kinematics.heightRelQiyamM
                    sahwRiseCueMs = 0L
                    sajdaCandMs = 0L
                }
            }
            3 -> {
                if ((isCamera || kinematics.isStill) && belief.pSajda >= 0.80f) {
                    if (isTrouser) {
                        if (effectiveFlexDeg < sahwRefFlexDeg) sahwRefFlexDeg = effectiveFlexDeg
                    } else {
                        if (effectiveFlexDeg > sahwRefFlexDeg) sahwRefFlexDeg = effectiveFlexDeg
                    }
                    if (kinematics.heightRelQiyamM < sahwMinHeightM) sahwMinHeightM = kinematics.heightRelQiyamM
                }
                val flexRise = if (isTrouser) effectiveFlexDeg - sahwRefFlexDeg else sahwRefFlexDeg - effectiveFlexDeg
                val heightRise = maxOf(kinematics.heightRelQiyamM - sahwMinHeightM, kinematics.lastTransitionDeltaM)
                val riseOk = if (isTrouser) {
                    flexRise >= 25f || (heightRise >= 0.12f && belief.pJalsa >= config.enterP)
                } else {
                    flexRise >= config.riseMinFlexDeg || heightRise >= config.riseMinHeightM
                }
                if (riseOk) {
                    sahwRiseCueMs += dtMs
                } else if (belief.pSajda >= config.enterP) {
                    sahwRiseCueMs = 0L
                }
                if (jalsaReady && sahwRiseCueMs >= config.riseMinMs) {
                    if (targetRakats > 0 && completedRakats < targetRakats) {
                        // Before reaching targetRakats, two sajdas from TASHAHHUD with no observed
                        // stand-up are likely a missed Qiyam transition after Jalsat al-Istiraha or
                        // middle Tashahhud — surface UNCERTAIN_RAKAT rather than silently swallowing it as Sahw.
                        lastConfidence = CounterConfidence.UNCERTAIN
                        output.eventType = FusionEventType.UNCERTAIN_RAKAT
                        output.rakatScore = 0f
                        output.rakatConfidence = CounterConfidence.UNCERTAIN
                        output.uncertainReasonBits = UncertainRakatReason.STAND_UP_NOT_OBSERVED
                        traceRecorder?.recordTransitionRejected(
                            tMs = nowMs,
                            from = PrayerPhaseState.TASHAHHUD,
                            wanted = PrayerPhaseState.QIYAM,
                            reason = RejectReason.STAND_UP_NOT_CONFIRMED,
                            detailValue = effectiveFlexDeg,
                            detailBits = RejectDetailUnit.DEGREES,
                        )
                        traceRecorder?.recordRakatUncertain(nowMs, 0f, UncertainRakatReason.STAND_UP_NOT_OBSERVED)
                    } else {
                        sajdaSahwCount += 1
                        output.eventType = FusionEventType.SAJDA_SAHW_DETECTED
                        output.rakatConfidence = lastConfidence
                        traceRecorder?.recordSajdaSahw(nowMs, sajdaSahwCount)
                    }
                    resetSahwTracker()
                    jalsaCandMs = 0L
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
        bodySettled: Boolean,
        sajdaReady: Boolean,
        jalsaReady: Boolean,
    ) {
        when (unexplainedStage) {
            0 -> {
                if (sajdaReady) {
                    rejectedTransitionsCount += 1
                    traceRecorder?.recordTransitionRejected(
                        tMs = nowMs,
                        from = PrayerPhaseState.QIYAM,
                        wanted = PrayerPhaseState.SAJDA_1,
                        reason = RejectReason.QIYAM_DIRECT_TO_SAJDA,
                        detailValue = effectiveFlexDeg,
                    )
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

                if (jalsaReady && unexplainedRiseCueMs >= config.riseMinMs) {
                    unexplainedStage = 2
                    unexplainedSajda1EndMs = nowMs
                    sajdaCandMs = 0L
                } else if (isStandUpConfirmed(mode, effectiveFlexDeg, kinematics, cameraStandUpConfirmed, bodySettled)) {
                    // Single Sajda followed by standing (e.g. Sujood al-Tilawah / shoe-tie) -> silent reset
                    resetUnexplainedSajda()
                }
            }
            2 -> {
                val gapMs = if (unexplainedSajda1EndMs != Long.MIN_VALUE) nowMs - unexplainedSajda1EndMs else 0L
                if (gapMs > tempoModel.matPairGapMaxMs() ||
                    isStandUpConfirmed(mode, effectiveFlexDeg, kinematics, cameraStandUpConfirmed, bodySettled)
                ) {
                    resetUnexplainedSajda()
                } else if (sajdaReady) {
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

                val stoodUp = isStandUpConfirmed(mode, effectiveFlexDeg, kinematics, cameraStandUpConfirmed, bodySettled)
                val satUp = jalsaReady && unexplainedSajda2RiseCueMs >= config.riseMinMs
                if (stoodUp || satUp) {
                    lastConfidence = CounterConfidence.UNCERTAIN
                    output.eventType = FusionEventType.UNCERTAIN_RAKAT
                    output.rakatScore = 0f
                    output.rakatConfidence = CounterConfidence.UNCERTAIN
                    output.uncertainReasonBits = UncertainRakatReason.RUKU_NOT_OBSERVED
                    traceRecorder?.recordRakatUncertain(nowMs, 0f, UncertainRakatReason.RUKU_NOT_OBSERVED)
                    resetUnexplainedSajda()
                    if (stoodUp) {
                        startCleanCycle(nowMs, belief.confidence)
                    } else {
                        enterState(PrayerPhaseState.TASHAHHUD, nowMs)
                        resetCycleFlags()
                        resetSahwTracker()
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
        bodySettled: Boolean,
    ): Boolean {
        if (qiyamCandMs < config.physioFloorQiyamMs || !bodySettled) return false
        return when (mode) {
            TrackingMode.POCKET_CHEST -> {
                val atStandingHeight = kinematics.heightRelQiyamM >= -0.22f
                val bigClimbToStanding = kinematics.lastTransitionDeltaM >= config.standUpMinHeightChestM &&
                    kinematics.heightRelQiyamM >= -0.26f
                atStandingHeight || bigClimbToStanding
            }
            TrackingMode.POCKET_TROUSER -> {
                // Step 10: height is primary for standing return (angle alone caused sitting upright to split rakats).
                // Tilt helps confirm when height is near standing; angle-only fallback only if linear accel is absent.
                val atStandingHeight = kinematics.heightRelQiyamM >= -0.22f
                val bigClimb = kinematics.lastTransitionDeltaM >= config.standUpMinHeightChestM &&
                    kinematics.heightRelQiyamM >= -0.26f
                val nearStandingTilt = abs(effectiveFlexDeg) <= config.standUpMaxThighFlexDeg
                if (hasLinearAccelForStandUp) {
                    atStandingHeight || bigClimb
                } else {
                    nearStandingTilt
                }
            }
            TrackingMode.CAMERA -> cameraStandUpConfirmed
            TrackingMode.PRAYER_MAT -> false
        }
    }

    private fun handleSingleSajdaAbort(nowMs: Long, qiyamConf: Float) {
        val hadRuku = rukuObserved
        manualRakatCreditPending = 0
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

        val measuredSpanMs = if (isMatMode) pairSpanMs else durationMs
        val minAllowedMs = if (isMatMode) tempoModel.matMinPairSpanMs() else tempoModel.minRakatMs()

        var reasonBits = UncertainRakatReason.NONE
        if (!sajda1Observed || !sajda2Observed) reasonBits = reasonBits or UncertainRakatReason.LOW_SCORE
        if (!riseObserved) reasonBits = reasonBits or UncertainRakatReason.RISE_NOT_OBSERVED
        if (cycleContaminated) reasonBits = reasonBits or UncertainRakatReason.CONTAMINATED
        if (cycleUncertain) reasonBits = reasonBits or UncertainRakatReason.DWELL_EXCEEDED
        if (cycleBridgedOcclusion) reasonBits = reasonBits or UncertainRakatReason.BRIDGED_OCCLUSION

        // Hard rejections ONLY for missing required steps, cycle contamination, or physically impossible sub-floor flinches
        val physioFloorSpanMs = if (isMatMode) TempoModel.MIN_MAT_PAIR_SPAN_FLOOR_MS else TempoModel.MIN_RAKAT_FLOOR_MS
        if (measuredSpanMs < physioFloorSpanMs) {
            lastConfidence = CounterConfidence.UNCERTAIN
            output.eventType = FusionEventType.UNCERTAIN_RAKAT
            output.rakatScore = 0f
            output.rakatConfidence = CounterConfidence.UNCERTAIN
            output.uncertainReasonBits = reasonBits or UncertainRakatReason.TOO_FAST
            traceRecorder?.recordTransitionRejected(
                tMs = nowMs,
                from = PrayerPhaseState.SAJDA_2,
                wanted = PrayerPhaseState.IDLE,
                reason = if (isMatMode) RejectReason.MAT_PAIR_TOO_FAST else RejectReason.SCORE_BELOW_THRESHOLD,
                detailValue = measuredSpanMs.toFloat(),
            )
            traceRecorder?.recordRakatUncertain(nowMs, 0f, output.uncertainReasonBits)
            return
        }
        if (!sajda1Observed || !sajda2Observed || !riseObserved) {
            lastConfidence = CounterConfidence.UNCERTAIN
            output.eventType = FusionEventType.UNCERTAIN_RAKAT
            output.rakatConfidence = CounterConfidence.UNCERTAIN
            output.uncertainReasonBits = reasonBits
            traceRecorder?.recordTransitionRejected(
                tMs = nowMs,
                from = PrayerPhaseState.SAJDA_2,
                wanted = PrayerPhaseState.IDLE,
                reason = if (!riseObserved) RejectReason.RISE_NOT_OBSERVED else RejectReason.SCORE_BELOW_THRESHOLD,
                detailValue = 0f,
            )
            traceRecorder?.recordRakatUncertain(nowMs, 0f, reasonBits)
            return
        }
        if (cycleContaminated) {
            lastConfidence = CounterConfidence.UNCERTAIN
            output.eventType = FusionEventType.UNCERTAIN_RAKAT
            output.rakatScore = 0f
            output.rakatConfidence = CounterConfidence.UNCERTAIN
            output.uncertainReasonBits = reasonBits
            traceRecorder?.recordTransitionRejected(
                tMs = nowMs,
                from = PrayerPhaseState.SAJDA_2,
                wanted = PrayerPhaseState.IDLE,
                reason = RejectReason.CYCLE_CONTAMINATED,
                detailValue = 0f,
            )
            traceRecorder?.recordRakatUncertain(nowMs, 0f, reasonBits)
            return
        }

        // Compute weighted rakat score:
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

        // Timing contributes ONLY to score (weight 0.10). First rakat of a fresh install (no history)
        // is never duration-penalized.
        val timingScore = if (!tempoModel.hasHistory) {
            1.0f
        } else if (isMatMode) {
            computeMatTimingPlausibility(pairSpanMs, minAllowedMs)
        } else {
            computeTimingPlausibility(durationMs, minAllowedMs)
        }

        // In Prayer Mat mode, cap riseConf at 0.70 when neither sajda was corroborated by a floor
        // impulse so uncorroborated hand-cover combinations score strictly below rakatScoreCount.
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
            // In Prayer Mat mode, once completedRakats >= targetRakats, classify the first valid
            // extra sajda pair as Sajda Sahw (0 extra rakats, no TempoModel update); subsequent
            // pairs count normally so a following Sunnah prayer still counts.
            if (isMatMode && targetRakats > 0 && completedRakats >= targetRakats && !matSahwConsumed) {
                matSahwConsumed = true
                sajdaSahwCount += 1
                lastRakatCountedMs = nowMs
                output.eventType = FusionEventType.SAJDA_SAHW_DETECTED
                output.rakatConfidence = CounterConfidence.HIGH
                output.rakatWithoutRuku = false
                output.isBridgedOcclusion = false
                traceRecorder?.recordSajdaSahw(nowMs, sajdaSahwCount)
                return
            }

            // Bridged occlusion rakats are strictly capped at CounterConfidence.MEDIUM
            val conf = when {
                cycleBridgedOcclusion -> CounterConfidence.MEDIUM
                score >= config.rakatScoreHigh -> CounterConfidence.HIGH
                else -> CounterConfidence.MEDIUM
            }
            // Issue 6b: if user already manually tapped +1 during this rakat's Sajda 1/2,
            // consume that pending credit instead of double-counting when standing up.
            if (manualRakatCreditPending > 0) {
                manualRakatCreditPending -= 1
                lastRakatCountedMs = nowMs
                lastConfidence = conf
                output.eventType = FusionEventType.NONE
                output.rakatConfidence = conf
                output.rakatWithoutRuku = !rukuObserved
                output.isBridgedOcclusion = cycleBridgedOcclusion
                return
            }

            completedRakats += 1
            lastRakatCountedMs = nowMs
            lastConfidence = conf
            if (conf == CounterConfidence.HIGH && !cycleBridgedOcclusion) {
                tempoModel.recordHighConfidenceRakat(
                    qiyamMs = cycleQiyamMs,
                    rukuMs = cycleRukuMs,
                    itidalMs = cycleItidalMs,
                    sajda1Ms = cycleSajda1Ms,
                    jalsaMs = cycleJalsaMs,
                    sajda2Ms = cycleSajda2Ms,
                    rakatMs = if (!isMatMode) durationMs else 0L,
                    sajdaPairSpanMs = if (isMatMode) pairSpanMs else 0L,
                )
                learnedTempoMs = tempoModel.expected(TempoSlot.RAKAT)
                output.tempoUpdated = true
            }
            output.eventType = FusionEventType.RAKAT_COUNTED
            output.rakatConfidence = conf
            output.rakatWithoutRuku = !rukuObserved
            output.isBridgedOcclusion = cycleBridgedOcclusion
            if (cycleBridgedOcclusion) {
                output.uncertainReasonBits = UncertainRakatReason.BRIDGED_OCCLUSION
            }
            traceRecorder?.recordRakatCounted(
                tMs = nowMs,
                rakatNumber = completedRakats,
                score = score,
                confidence = conf,
                bridged = cycleBridgedOcclusion,
                withoutRuku = !rukuObserved,
            )
        } else {
            if (tempoModel.hasHistory && measuredSpanMs < minAllowedMs) {
                reasonBits = reasonBits or UncertainRakatReason.TOO_FAST
            }
            lastConfidence = CounterConfidence.UNCERTAIN
            output.eventType = FusionEventType.UNCERTAIN_RAKAT
            output.rakatConfidence = CounterConfidence.UNCERTAIN
            output.uncertainReasonBits = reasonBits or UncertainRakatReason.LOW_SCORE
            val rejectReason = if (isMatMode && !sajda1ImpulseCorroborated && !sajda2ImpulseCorroborated) {
                RejectReason.MAT_NO_FLOOR_IMPULSE
            } else {
                RejectReason.SCORE_BELOW_THRESHOLD
            }
            traceRecorder?.recordTransitionRejected(
                tMs = nowMs,
                from = PrayerPhaseState.SAJDA_2,
                wanted = PrayerPhaseState.IDLE,
                reason = rejectReason,
                detailValue = score,
            )
            traceRecorder?.recordRakatUncertain(nowMs, score, output.uncertainReasonBits)
        }
    }

    private fun computeMatTimingPlausibility(pairSpanMs: Long, minAllowedMs: Long): Float {
        if (pairSpanMs < minAllowedMs) return 0.20f
        val median = tempoModel.expected(TempoSlot.SAJDA_PAIR_SPAN).coerceAtLeast(1_800L)
        val ratio = pairSpanMs.toFloat() / median.toFloat()
        return when {
            ratio in 0.45f..2.50f -> 1.0f
            ratio in 0.35f..4.00f -> 0.85f
            else -> 0.70f
        }
    }

    private fun computeTimingPlausibility(durationMs: Long, minAllowedMs: Long): Float {
        if (durationMs < minAllowedMs) return 0.20f
        val median = tempoModel.expected(TempoSlot.RAKAT).coerceAtLeast(4_000L)
        val ratio = durationMs.toFloat() / median.toFloat()
        return when {
            ratio in 0.45f..2.50f -> 1.0f
            ratio in 0.30f..5.00f -> 0.85f
            else -> 0.70f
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

    private fun startCleanCycle(nowMs: Long, qiyamConf: Float, clearManualCredit: Boolean = true) {
        if (clearManualCredit) {
            manualRakatCreditPending = 0
        }
        cycleStartMs = nowMs
        cycleQiyamMs = 0L
        cycleRukuMs = 0L
        cycleItidalMs = 0L
        cycleSajda1Ms = 0L
        cycleJalsaMs = 0L
        cycleSajda2Ms = 0L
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
        cycleBridgedOcclusion = false
        resetUnexplainedSajda()
        output.confirmedQiyamHold = true
        output.clearCycleContamination = true
    }

    private fun resetCycleFlags() {
        cycleQiyamMs = 0L
        cycleRukuMs = 0L
        cycleItidalMs = 0L
        cycleSajda1Ms = 0L
        cycleJalsaMs = 0L
        cycleSajda2Ms = 0L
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
        cycleBridgedOcclusion = false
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

    private fun resetSahwTracker() {
        sahwStage = 0
        sahwRefFlexDeg = 0f
        sahwMinHeightM = 0f
        sahwRiseCueMs = 0L
        sahwSajda1EndMs = Long.MIN_VALUE
    }

    private fun clearPendingOcclusion() {
        pendingOcclusionDurationMs = 0L
        pendingOcclusionPreState = PrayerPhaseState.IDLE
        pendingOcclusionReturnMs = Long.MIN_VALUE
    }

    private fun clearOcclusionTracking() {
        occlusionStartMs = Long.MIN_VALUE
        occlusionPreState = PrayerPhaseState.IDLE
        clearPendingOcclusion()
    }

    private fun recordExitedStateDwell(exited: PrayerPhaseState, nowMs: Long) {
        if (stateEnteredMs <= 0L && exited == PrayerPhaseState.IDLE) return
        val dwell = (nowMs - stateEnteredMs).coerceAtLeast(0L)
        if (dwell <= 0L) return
        when (exited) {
            PrayerPhaseState.QIYAM -> cycleQiyamMs += dwell
            PrayerPhaseState.RUKU -> cycleRukuMs += dwell
            PrayerPhaseState.ITIDAL -> cycleItidalMs += dwell
            PrayerPhaseState.SAJDA_1 -> cycleSajda1Ms += dwell
            PrayerPhaseState.JALSA -> cycleJalsaMs += dwell
            PrayerPhaseState.SAJDA_2 -> cycleSajda2Ms += dwell
            else -> Unit
        }
    }

    private fun enterState(next: PrayerPhaseState, nowMs: Long, recordPrevDwell: Boolean = true) {
        val prev = currentState
        if (recordPrevDwell && prev != PrayerPhaseState.IDLE && prev != next) {
            recordExitedStateDwell(prev, nowMs)
        }
        currentState = next
        stateEnteredMs = nowMs
        inTransition = false
        exitHoldMs = 0L
        resetCandidateTimers()
        if (prev != next) {
            traceRecorder?.recordPhaseChange(nowMs, prev, next)
        }
    }

    private fun updateHysteresisTimers(
        belief: PostureBelief,
        dtMs: Long,
        nowMs: Long,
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

        val tr = traceRecorder
        if (tr != null && tr.enabled) {
            if (belief.pQiyam < config.enterP &&
                qiyamCandMs in 60L until config.physioFloorQiyamMs &&
                (currentState == PrayerPhaseState.IDLE || currentState == PrayerPhaseState.RUKU || currentState == PrayerPhaseState.TASHAHHUD)
            ) {
                val wanted = if (currentState == PrayerPhaseState.RUKU) PrayerPhaseState.ITIDAL else PrayerPhaseState.QIYAM
                tr.recordTransitionRejected(nowMs, currentState, wanted, RejectReason.FLOOR_NOT_MET, qiyamCandMs.toFloat())
            }
            if (belief.pRuku < config.enterP &&
                rukuCandMs in 60L until config.physioFloorRukuMs &&
                currentState == PrayerPhaseState.QIYAM
            ) {
                tr.recordTransitionRejected(nowMs, currentState, PrayerPhaseState.RUKU, RejectReason.FLOOR_NOT_MET, rukuCandMs.toFloat())
            }
            if (belief.pSajda < config.enterP &&
                sajdaCandMs in 60L until config.physioFloorSajdaMs &&
                (currentState == PrayerPhaseState.IDLE || currentState == PrayerPhaseState.QIYAM || currentState == PrayerPhaseState.ITIDAL || currentState == PrayerPhaseState.JALSA)
            ) {
                val wanted = if (currentState == PrayerPhaseState.JALSA) PrayerPhaseState.SAJDA_2 else PrayerPhaseState.SAJDA_1
                tr.recordTransitionRejected(nowMs, currentState, wanted, RejectReason.FLOOR_NOT_MET, sajdaCandMs.toFloat())
            }
            if (belief.pJalsa < config.enterP &&
                jalsaCandMs in 60L until config.physioFloorJalsaMs &&
                (currentState == PrayerPhaseState.SAJDA_1 || currentState == PrayerPhaseState.SAJDA_2)
            ) {
                val wanted = if (currentState == PrayerPhaseState.SAJDA_1) PrayerPhaseState.JALSA else PrayerPhaseState.TASHAHHUD
                tr.recordTransitionRejected(nowMs, currentState, wanted, RejectReason.FLOOR_NOT_MET, jalsaCandMs.toFloat())
            }
        }

        qiyamCandMs = if (belief.pQiyam >= config.enterP) qiyamCandMs + dtMs else 0L
        rukuCandMs = if (belief.pRuku >= config.enterP) rukuCandMs + dtMs else 0L
        sajdaCandMs = if (belief.pSajda >= config.enterP) sajdaCandMs + dtMs else 0L
        jalsaCandMs = if (belief.pJalsa >= config.enterP) jalsaCandMs + dtMs else 0L
    }

    private fun inferWantedPhaseForTrace(
        belief: PostureBelief,
        from: PrayerPhaseState,
    ): PrayerPhaseState {
        val topP = maxOf(belief.pQiyam, belief.pRuku, belief.pSajda, belief.pJalsa)
        if (topP < config.enterP) return from
        return when (topP) {
            belief.pSajda -> if (from == PrayerPhaseState.JALSA) PrayerPhaseState.SAJDA_2 else PrayerPhaseState.SAJDA_1
            belief.pRuku -> PrayerPhaseState.RUKU
            belief.pJalsa -> if (from == PrayerPhaseState.SAJDA_2) PrayerPhaseState.TASHAHHUD else PrayerPhaseState.JALSA
            else -> if (from == PrayerPhaseState.RUKU) PrayerPhaseState.ITIDAL else PrayerPhaseState.QIYAM
        }
    }

    private fun resetCandidateTimers() {
        qiyamCandMs = 0L
        rukuCandMs = 0L
        sajdaCandMs = 0L
        jalsaCandMs = 0L
    }

    /**
     * Applies a discrete decision from [MotionPatternRecognizer] while keeping [PrayerStateMachine]
     * as the single owner of phases, counts, Sajda Sahw, TempoModel, and Action Graph trace events.
     */
    fun applyMotionPatternDecision(
        mode: TrackingMode,
        nowMs: Long,
        dec: MotionPatternDecision,
        observedMask: Int,
        gateActive: Boolean = false,
        activityState: ActivityState = ActivityState.STILL,
        activityReasonBits: Int = ActivityGateReason.NONE,
        gapDetected: Boolean = false,
        gapDurationMs: Long = 0L,
    ): StateMachineStepOutput {
        output.eventType = FusionEventType.NONE
        output.confirmedQiyamHold = false
        output.clearCycleContamination = false
        output.rakatWithoutRuku = false
        output.isBridgedOcclusion = false
        output.uncertainReasonBits = UncertainRakatReason.NONE
        output.tempoUpdated = false
        output.isMatPhoneCovered = false
        output.occlusionState = OcclusionState.FULL

        if (sessionStopped) {
            syncOutput(observedMask)
            return output
        }

        if (gapDetected) {
            val prevBeforeGap = currentState
            if (currentState != PrayerPhaseState.IDLE && currentState != PrayerPhaseState.TASHAHHUD) {
                currentState = PrayerPhaseState.IDLE
                traceRecorder?.recordPhaseChange(nowMs, prevBeforeGap, PrayerPhaseState.IDLE)
            }
            inTransition = false
            resetCycleFlags()
            resetCandidateTimers()
            if (gateHoldActive) {
                val holdDur = if (gateHoldStartMs != Long.MIN_VALUE) (nowMs - gateHoldStartMs).coerceAtLeast(0L) else 0L
                traceRecorder?.recordGateHoldEnd(nowMs, activityState, holdDur)
                gateHoldActive = false
                gateHoldStartMs = Long.MIN_VALUE
            }
            clearOcclusionTracking()
            lastConfidence = CounterConfidence.UNCERTAIN
            output.eventType = FusionEventType.GAP_FROZEN
            output.rakatConfidence = CounterConfidence.UNCERTAIN
            traceRecorder?.recordGapFrozen(nowMs, gapDurationMs)
            syncOutput(observedMask)
            return output
        }

        if (gateActive) {
            if (!gateHoldActive) {
                gateHoldActive = true
                gateHoldStartMs = nowMs
                traceRecorder?.recordGateHoldStart(nowMs, activityState, activityReasonBits)
            }
        } else if (gateHoldActive) {
            val dur = if (gateHoldStartMs != Long.MIN_VALUE) (nowMs - gateHoldStartMs).coerceAtLeast(0L) else 0L
            traceRecorder?.recordGateHoldEnd(nowMs, activityState, dur)
            gateHoldActive = false
            gateHoldStartMs = Long.MIN_VALUE
        }

        prevTimestampMs = nowMs
        when (dec.event) {
            MotionPatternEvent.NONE,
            MotionPatternEvent.SLIP_RECOVERED,
            -> Unit

            MotionPatternEvent.STANDING_CONFIRMED,
            MotionPatternEvent.STANDING_TURN_UPDATED,
            -> {
                if (currentState != PrayerPhaseState.QIYAM) {
                    enterState(PrayerPhaseState.QIYAM, nowMs, recordPrevDwell = false)
                }
                qiyamObserved = true
                if (cycleStartMs == Long.MIN_VALUE) {
                    cycleStartMs = nowMs
                }
                if (dec.event == MotionPatternEvent.STANDING_CONFIRMED) {
                    manualRakatCreditPending = 0
                }
                output.confirmedQiyamHold = true
                output.clearCycleContamination = true
            }

            MotionPatternEvent.RUKU_SEEN -> {
                if (currentState != PrayerPhaseState.RUKU) {
                    enterState(PrayerPhaseState.RUKU, nowMs, recordPrevDwell = false)
                }
                rukuObserved = true
                rukuPeakConf = maxOf(rukuPeakConf, dec.rukuConf.coerceIn(0f, 1f))
                if (cycleStartMs == Long.MIN_VALUE) {
                    cycleStartMs = nowMs
                }
            }

            MotionPatternEvent.LOW_PHASE_ENTERED -> {
                qiyamObserved = true
                cycleStartMs = if (dec.lowPhaseStartMs != Long.MIN_VALUE) dec.lowPhaseStartMs else nowMs
                if (dec.hadRuku) {
                    rukuObserved = true
                    rukuPeakConf = maxOf(rukuPeakConf, dec.rukuConf.coerceIn(0f, 1f))
                }
                if (currentState != PrayerPhaseState.SAJDA_1) {
                    enterState(PrayerPhaseState.SAJDA_1, nowMs, recordPrevDwell = false)
                }
                sajda1Observed = true
                sajda1PeakConf = maxOf(sajda1PeakConf, dec.confidence.coerceIn(0f, 1f))
            }

            MotionPatternEvent.SAJDA_1_ENTERED -> {
                if (currentState != PrayerPhaseState.SAJDA_1) {
                    enterState(PrayerPhaseState.SAJDA_1, nowMs, recordPrevDwell = false)
                }
                sajda1Observed = true
                sajda1PeakConf = maxOf(sajda1PeakConf, dec.confidence.coerceIn(0f, 1f))
                if (dec.hadRuku) {
                    rukuObserved = true
                    rukuPeakConf = maxOf(rukuPeakConf, dec.rukuConf.coerceIn(0f, 1f))
                }
            }

            MotionPatternEvent.JALSA_ENTERED -> {
                if (currentState != PrayerPhaseState.JALSA) {
                    enterState(PrayerPhaseState.JALSA, nowMs, recordPrevDwell = false)
                }
                sajda1Observed = true
                riseObserved = true
                riseConf = maxOf(riseConf, dec.confidence.coerceIn(0f, 1f))
            }

            MotionPatternEvent.SAJDA_2_ENTERED -> {
                if (currentState != PrayerPhaseState.SAJDA_2) {
                    enterState(PrayerPhaseState.SAJDA_2, nowMs, recordPrevDwell = false)
                }
                sajda1Observed = true
                riseObserved = true
                sajda2Observed = true
                sajda2PeakConf = maxOf(sajda2PeakConf, dec.confidence.coerceIn(0f, 1f))
                if (dec.hadRuku) {
                    rukuObserved = true
                    rukuPeakConf = maxOf(rukuPeakConf, dec.rukuConf.coerceIn(0f, 1f))
                }
            }

            MotionPatternEvent.PATTERN_COMPLETE_COUNT -> {
                val spanMs = if (dec.lowPhaseStartMs != Long.MIN_VALUE) {
                    (nowMs - dec.lowPhaseStartMs).coerceAtLeast(0L)
                } else {
                    0L
                }
                val roseToStanding = dec.returnedToStanding
                if (spanMs in 1L until TempoModel.MIN_RAKAT_FLOOR_MS) {
                    lastConfidence = CounterConfidence.UNCERTAIN
                    output.eventType = FusionEventType.UNCERTAIN_RAKAT
                    output.rakatScore = dec.confidence.coerceIn(0f, 1f)
                    output.rakatConfidence = CounterConfidence.UNCERTAIN
                    output.uncertainReasonBits = UncertainRakatReason.TOO_FAST
                    traceRecorder?.recordRakatUncertain(nowMs, output.rakatScore, UncertainRakatReason.TOO_FAST)
                    manualRakatCreditPending = 0
                } else if (manualRakatCreditPending > 0) {
                    manualRakatCreditPending -= 1
                    lastRakatCountedMs = nowMs
                    val conf = if (dec.slipInCycle || dec.confidence < config.rakatScoreHigh) {
                        CounterConfidence.MEDIUM
                    } else {
                        CounterConfidence.HIGH
                    }
                    lastConfidence = conf
                    output.eventType = FusionEventType.NONE
                    output.rakatScore = dec.confidence.coerceIn(0f, 1f)
                    output.rakatConfidence = conf
                    output.rakatWithoutRuku = !dec.hadRuku
                } else {
                    val conf = if (dec.slipInCycle || dec.confidence < config.rakatScoreHigh) {
                        CounterConfidence.MEDIUM
                    } else {
                        CounterConfidence.HIGH
                    }
                    completedRakats += 1
                    lastRakatCountedMs = nowMs
                    lastConfidence = conf
                    val score = dec.confidence.coerceIn(0f, 1f)
                    if (conf == CounterConfidence.HIGH && !dec.slipInCycle) {
                        tempoModel.recordHighConfidenceRakat(
                            qiyamMs = 0L,
                            rukuMs = 0L,
                            itidalMs = 0L,
                            sajda1Ms = dec.sajda1DurMs,
                            jalsaMs = dec.jalsaDurMs,
                            sajda2Ms = dec.sajda2DurMs,
                            rakatMs = if (spanMs >= TempoModel.MIN_RAKAT_FLOOR_MS) spanMs else 0L,
                            sajdaPairSpanMs = 0L,
                        )
                        learnedTempoMs = tempoModel.expected(TempoSlot.RAKAT)
                        output.tempoUpdated = true
                    }
                    output.eventType = FusionEventType.RAKAT_COUNTED
                    output.rakatScore = score
                    output.rakatConfidence = conf
                    output.rakatWithoutRuku = !dec.hadRuku
                    traceRecorder?.recordRakatCounted(
                        tMs = nowMs,
                        rakatNumber = completedRakats,
                        score = score,
                        confidence = conf,
                        bridged = false,
                        withoutRuku = !dec.hadRuku,
                    )
                }
                resetCycleFlags()
                resetSahwTracker()
                if (roseToStanding) {
                    enterState(PrayerPhaseState.QIYAM, nowMs, recordPrevDwell = false)
                    startCleanCycle(nowMs, dec.confidence, clearManualCredit = true)
                } else {
                    enterState(PrayerPhaseState.TASHAHHUD, nowMs, recordPrevDwell = false)
                    manualRakatCreditPending = 0
                }
            }

            MotionPatternEvent.PATTERN_COMPLETE_UNCERTAIN -> {
                val roseToStanding = dec.returnedToStanding
                val score = dec.confidence.coerceIn(0f, 1f)
                val bits = if (dec.uncertainReasonBits != UncertainRakatReason.NONE) {
                    dec.uncertainReasonBits
                } else {
                    UncertainRakatReason.LOW_SCORE
                }
                lastConfidence = CounterConfidence.UNCERTAIN
                output.eventType = FusionEventType.UNCERTAIN_RAKAT
                output.rakatScore = score
                output.rakatConfidence = CounterConfidence.UNCERTAIN
                output.uncertainReasonBits = bits
                traceRecorder?.recordRakatUncertain(nowMs, score, bits)
                resetCycleFlags()
                resetSahwTracker()
                manualRakatCreditPending = 0
                if (roseToStanding) {
                    enterState(PrayerPhaseState.QIYAM, nowMs, recordPrevDwell = false)
                    startCleanCycle(nowMs, score, clearManualCredit = true)
                } else {
                    enterState(PrayerPhaseState.TASHAHHUD, nowMs, recordPrevDwell = false)
                }
            }

            MotionPatternEvent.LOW_PHASE_ENDED_UNCERTAIN -> {
                val bits = if (dec.uncertainReasonBits != UncertainRakatReason.NONE) {
                    dec.uncertainReasonBits
                } else {
                    UncertainRakatReason.LOW_SCORE
                }
                lastConfidence = CounterConfidence.UNCERTAIN
                output.eventType = FusionEventType.UNCERTAIN_RAKAT
                output.rakatScore = dec.confidence.coerceIn(0f, 1f)
                output.rakatConfidence = CounterConfidence.UNCERTAIN
                output.uncertainReasonBits = bits
                traceRecorder?.recordRakatUncertain(nowMs, output.rakatScore, bits)
                resetCycleFlags()
                resetSahwTracker()
                enterState(PrayerPhaseState.QIYAM, nowMs, recordPrevDwell = false)
                startCleanCycle(nowMs, dec.confidence, clearManualCredit = true)
            }

            MotionPatternEvent.SINGLE_SAJDA_ABORT -> {
                manualRakatCreditPending = 0
                enterState(PrayerPhaseState.QIYAM, nowMs, recordPrevDwell = false)
                startCleanCycle(nowMs, dec.confidence, clearManualCredit = true)
                if (dec.hadRuku) {
                    lastConfidence = CounterConfidence.UNCERTAIN
                    output.eventType = FusionEventType.MISSED_SUJOOD_WARNING
                    output.rakatConfidence = CounterConfidence.UNCERTAIN
                }
            }

            MotionPatternEvent.SAJDA_SAHW_IN_LOW_PHASE -> {
                if (targetRakats > 0 && completedRakats < targetRakats) {
                    lastConfidence = CounterConfidence.UNCERTAIN
                    output.eventType = FusionEventType.UNCERTAIN_RAKAT
                    output.rakatScore = 0f
                    output.rakatConfidence = CounterConfidence.UNCERTAIN
                    output.uncertainReasonBits = UncertainRakatReason.STAND_UP_NOT_OBSERVED
                    traceRecorder?.recordTransitionRejected(
                        tMs = nowMs,
                        from = PrayerPhaseState.TASHAHHUD,
                        wanted = PrayerPhaseState.QIYAM,
                        reason = RejectReason.STAND_UP_NOT_CONFIRMED,
                        detailValue = dec.moveGravAngleDeg,
                        detailBits = RejectDetailUnit.DEGREES,
                    )
                    traceRecorder?.recordRakatUncertain(nowMs, 0f, UncertainRakatReason.STAND_UP_NOT_OBSERVED)
                } else {
                    sajdaSahwCount += 1
                    lastRakatCountedMs = nowMs
                    output.eventType = FusionEventType.SAJDA_SAHW_DETECTED
                    output.rakatConfidence = lastConfidence
                    traceRecorder?.recordSajdaSahw(nowMs, sajdaSahwCount)
                }
            }
        }

        syncOutput(observedMask)
        return output
    }

    private fun syncOutput(observedMask: Int) {
        output.state = currentState
        output.inTransition = inTransition
        output.uiPosture = if (currentState == PrayerPhaseState.TASHAHHUD && (sahwStage == 1 || sahwStage == 3)) {
            if (PostureObservedMask.canObserveSajda(observedMask)) Posture.SAJDA else Posture.UNKNOWN
        } else {
            currentState.toObservedUiPosture(observedMask)
        }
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
        output.sajdaSahwCount = sajdaSahwCount
        output.learnedTempoMs = if (tempoModel.hasHistory) tempoModel.expected(TempoSlot.RAKAT) else learnedTempoMs
        output.rejectedTransitionsCount = rejectedTransitionsCount
        if (output.eventType == FusionEventType.NONE) {
            output.rakatConfidence = lastConfidence
        }
    }

    fun reset(keepTempoModel: Boolean = true) {
        currentState = PrayerPhaseState.IDLE
        inTransition = false
        completedRakats = 0
        sajdaSahwCount = 0
        matSahwConsumed = false
        manualRakatCreditPending = 0
        sessionStopped = false
        if (!keepTempoModel) {
            tempoModel.reset()
        }
        learnedTempoMs = if (tempoModel.hasHistory) tempoModel.expected(TempoSlot.RAKAT) else 0L
        lastConfidence = CounterConfidence.HIGH
        rejectedTransitionsCount = 0
        prevTimestampMs = Long.MIN_VALUE
        stateEnteredMs = 0L
        exitHoldMs = 0L
        smStillRunMs = 0L
        cycleStartMs = Long.MIN_VALUE
        lastRakatCountedMs = Long.MIN_VALUE
        lastMatPhoneCovered = false
        gateHoldActive = false
        gateHoldStartMs = Long.MIN_VALUE
        lastTrackedOcclusion = OcclusionState.FULL
        lastTrackedOcclusionInit = false
        lastBodySettled = false
        resetCandidateTimers()
        resetCycleFlags()
        resetSahwTracker()
        clearOcclusionTracking()
        output.reset()
    }

    private fun PrayerPhaseState.toTempoSlotOrNull(): TempoSlot? = when (this) {
        PrayerPhaseState.QIYAM -> TempoSlot.QIYAM
        PrayerPhaseState.RUKU -> TempoSlot.RUKU
        PrayerPhaseState.ITIDAL -> TempoSlot.ITIDAL
        PrayerPhaseState.SAJDA_1, PrayerPhaseState.SAJDA_2 -> TempoSlot.SAJDA
        PrayerPhaseState.JALSA -> TempoSlot.JALSA
        PrayerPhaseState.IDLE, PrayerPhaseState.TASHAHHUD -> null
    }

    companion object {
        private const val OCCLUSION_RECOVERY_WINDOW_MS: Long = 3_000L
    }
}
