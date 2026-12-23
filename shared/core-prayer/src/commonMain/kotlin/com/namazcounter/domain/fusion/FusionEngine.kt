package com.namazcounter.domain.fusion

import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.Posture
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.trace.FusionTraceRecorder
import com.namazcounter.domain.fusion.trace.FusionTraceSnapshot
import com.namazcounter.domain.fusion.trace.TraceSampleFlags
import kotlin.math.sqrt

/**
 * Immutable UI/session telemetry snapshot emitted at throttled intervals (e.g. ~10 Hz) or
 * immediately on discrete prayer events (`RAKAT_COUNTED`, `UNCERTAIN_RAKAT`, `MISSED_SUJOOD_WARNING`,
 * `GAP_FROZEN`).
 *
 * Units: angles in `deg`, heights in `m`, probabilities/qualities in `[0, 1]`, timestamps in `ms`.
 * Frame: body-segment angles + world Z height + semantic salah state.
 */
/** Alias matching the session wiring contract (`PrayerSession.onFusionResult(result: FusionStepResult)`). */
typealias FusionStepResult = FusionStatus

data class FusionStatus(
    val timestampMs: Long = 0L,
    val mode: TrackingMode = TrackingMode.POCKET_CHEST,
    val currentState: PrayerPhaseState = PrayerPhaseState.IDLE,
    val inTransition: Boolean = false,
    val uiPosture: Posture = Posture.UNKNOWN,
    val pQiyam: Float = 0f,
    val pRuku: Float = 0f,
    val pSajda: Float = 0f,
    val pJalsa: Float = 0f,
    val pTransition: Float = 0f,
    val pUnknown: Float = 1f,
    val observedMask: Int = PostureObservedMask.NONE,
    val beliefConfidence: Float = 0f,
    val activityState: ActivityState = ActivityState.STILL,
    val activityReasonBits: Int = ActivityGateReason.NONE,
    val calibrationQuality: Float = 0f,
    val sensorQuality: Float = 0f,
    val lastRakatConfidence: CounterConfidence = CounterConfidence.HIGH,
    val lastRakatScore: Float = 0f,
    val flexionDeg: Float = 0f,
    val lateralDeg: Float = 0f,
    val twistDeg: Float = 0f,
    val heightRelQiyamM: Float = 0f,
    val lastTransitionDeltaM: Float = 0f,
    val reasonBits: Int = EvidenceReason.NONE,
    val eventType: FusionEventType = FusionEventType.NONE,
    val uncertainReasonBits: Int = UncertainRakatReason.NONE,
    val sajdasInCurrent: Int = 0,
    val rukuSeenInCurrent: Boolean = false,
    val qiyamSeenInCurrent: Boolean = false,
    val jalsaSeenInCurrent: Boolean = false,
    val inTashahhudLock: Boolean = false,
    val completedRakats: Int = 0,
    val sajdaSahwCount: Int = 0,
    val rakatWithoutRuku: Boolean = false,
    val isBridgedOcclusion: Boolean = false,
    val gapDetected: Boolean = false,
    val isUserCalibrated: Boolean = false,
    val occlusionState: OcclusionState = OcclusionState.FULL,
    val isMatPhoneCovered: Boolean = false,
    val showLowerOcclusionSetupTip: Boolean = false,
    val tempoUpdated: Boolean = false,
    val pocketAnchorConfirmed: Boolean = true,
    val pocketAnchorLockedCount: Int = 0,
    val hasEnclosureSensors: Boolean = true,
    val sessionGeneration: Long = 0L,
    // Step 10 multi-sensor debug summary
    val activeSensorCount: Int = 0,
    val activeGroupCount: Int = 0,
    val qAccel: Float = 0f,
    val qLinAccel: Float = 0f,
    val qGyro: Float = 0f,
    val qGravity: Float = 0f,
    val qRotVec: Float = 0f,
    val qBaro: Float = 0f,
    val qProx: Float = 0f,
    val qLight: Float = 0f,
    val lastMoveKind: String = "",
    val lastVertScore: Float = 0f,
    val lastRotScore: Float = 0f,
    val lastEnvScore: Float = 0f,
    val lastBaroDeltaM: Float = 0f,
    val lastStandMatchHeight: Boolean = false,
    val lastStandMatchTilt: Boolean = false,
)

/**
 * End-to-end Detection V3 multi-sensor fusion engine orchestrating:
 * `FrameAligner` -> `OrientationEstimator` -> `VerticalKinematics` -> `ActivityGate` ->
 * `PostureEvidenceEvaluator` / `CameraPoseEvidenceEvaluator` -> `PrayerStateMachine` ->
 * bounded `OnlineAnchorAdapter`.
 *
 * Units: timestamps in `ns` (raw input) / `ms` (aligned frames), angles in `deg`, heights in `m`,
 * accelerations in `m/s²`, angular rates in `rad/s`.
 * Frame: device inputs -> world kinematics -> calibrated body-segment angles -> semantic salah state.
 *
 * Hot-path performance contract:
 * [step] (for pre-aligned [FusedFrame]s) and [onRawEvent] (for raw events) perform **zero** per-frame
 * list, string, or data-class allocations. Call [snapshotStatus] only on discrete events or at a
 * throttled UI cadence (~10 Hz).
 */
class FusionEngine(
    initialMode: TrackingMode = TrackingMode.POCKET_CHEST,
    val config: FusionConfig = FusionConfig.DEFAULT,
    enforceMinRate: Boolean = true,
    traceEnabled: Boolean = true,
) {
    var mode: TrackingMode = initialMode
        private set

    val frameAligner: FrameAligner = FrameAligner(config, enforceMinRate = enforceMinRate)
    val orientation: OrientationEstimator = OrientationEstimator(config)
    val kinematics: VerticalKinematics = VerticalKinematics(config)
    val activityGate: ActivityGate = ActivityGate(config)
    val pocketMatEvidence: PostureEvidenceEvaluator = PostureEvidenceEvaluator(config)
    val cameraEvidence: CameraPoseEvidenceEvaluator = CameraPoseEvidenceEvaluator(config)
    val anchors: OnlineAnchorAdapter = OnlineAnchorAdapter(config)
    val tempoModel: TempoModel = TempoModel(config)
    val segmenter: HoldMoveSegmenter = HoldMoveSegmenter(config)
    val bodyModel: PersonalBodyModel = PersonalBodyModel()
    val groupEvidence: SensorGroupEvidence = SensorGroupEvidence(config)
    val patternRecognizer: MotionPatternRecognizer = MotionPatternRecognizer(config, bodyModel)
    val stateMachine: PrayerStateMachine = PrayerStateMachine(config, tempoModel)
    val trace: FusionTraceRecorder = FusionTraceRecorder(enabled = traceEnabled)

    /** Enables motion-first HOLD/MOVE detection in pocket modes (default true). Legacy fixed-angle path is debug-only. */
    var motionFirstEnabled: Boolean = true

    private var activeProfile: CalibrationProfile = CalibrationProfile.defaultFor(initialMode)
    var lastFrameTimestampMs: Long = 0L
        private set
    private var prevCameraPoseMs: Long = Long.MIN_VALUE
    private var prevStepTsMs: Long = Long.MIN_VALUE
    private var lastGapDetected: Boolean = false
    private var lastSensorQuality: Float = 0f
    private var hasProcessedLiveFrame: Boolean = false
    private var lastHasEnclosureSensors: Boolean = true
    private var lastPhoneGyroMagRad: Float = 0f
    private var lastPhoneLinMagMps2: Float = 0f
    private var cameraPhoneMovePauseUntilMs: Long = Long.MIN_VALUE
    private var lastEnclosedForSegment: Boolean = true
    private var lastAccelOnlyLinAccel: Boolean = false

    // Issue 1: pocket standing reference state (auto-locks on enclosed+still ~2 s, re-anchors after removal)
    var pocketAnchorConfirmed: Boolean = !initialMode.isPocket
        private set
    var pocketAnchorLockedCount: Int = 0
        private set
    private var pocketAutoAnchorStillMs: Long = 0L
    private var pocketUnenclosedSinceMs: Long = Long.MIN_VALUE
    private var pocketRemovedPendingReanchor: Boolean = false
    private var requireManualStandingAnchor: Boolean = false
    private var pendingManualStandingAnchor: Boolean = false

    // Issue 6c: monotonic generation bumped on session start/reset/configure so stale async statuses drop cleanly
    var sessionGeneration: Long = 0L
        private set

    /** Optional active guided calibration wizard; when non-null, frames advance calibration instead of counting. */
    var activeWizard: CalibrationWizardController? = null
    var lastWizardProgress: CalibrationWizardProgress? = null
        private set

    // Reusable dummy frame for camera-only calibration holds (zero per-frame allocation)
    private val cameraCalibFrame: FusedFrame = FusedFrame()

    // Reusable listener so onRawEvent never allocates a lambda object per call
    private var externalStepCallback: StepListener? = null
    private val internalFrameListener = FrameAligner.FusedFrameListener { frame ->
        val out = step(frame)
        externalStepCallback?.onStep(out)
    }

    // Reusable zero-allocation listener + frame scratch for motion-first pocket mode
    private var mfFrameMs: Long = 0L
    private var mfObservedMask: Int = PostureObservedMask.ALL
    private var mfGateActive: Boolean = false
    private var mfActState: ActivityState = ActivityState.STILL
    private var mfActBits: Int = ActivityGateReason.NONE
    private var mfAnyDecision: Boolean = false
    private val segmentListener = object : HoldMoveSegmenter.SegmentListener {
        override fun onHoldClosed(holdIdx: Int) {
            patternRecognizer.onHoldClosed(mode, segmenter, holdIdx, mfFrameMs)
        }

        override fun onMoveClosed(moveIdx: Int) {
            val dec = patternRecognizer.onMoveClosed(
                mode = mode,
                seg = segmenter,
                moveIdx = moveIdx,
                nowMs = mfFrameMs,
                groupEvidence = groupEvidence,
                enclosed = lastEnclosedForSegment,
                baroDeltaM = kinematics.state.baroHoldDeltaM,
                baroHoldValid = kinematics.state.baroHoldValid,
                accelOnlyHeightDegraded = lastAccelOnlyLinAccel,
            )
            groupEvidence.lastDecision.standMatchHeight = dec.standMatchHeight
            groupEvidence.lastDecision.standMatchTilt = dec.standMatchTilt
            val trans = if (dec.event == MotionPatternEvent.NONE) "" else dec.event.name
            val rej = if (dec.rejectReasonCode != 0) "R${dec.rejectReasonCode}" else ""
            if (trace.enabled) {
                trace.recordMoveSegment(
                    tMs = mfFrameMs,
                    deltaHM = dec.moveDeltaHM,
                    gravAngleDeg = dec.moveGravAngleDeg,
                    durMs = dec.moveDurMs,
                    slip = dec.moveIsSlip,
                    transition = trans,
                    s1 = dec.s1Vert,
                    s2 = dec.s2Grav,
                    s3 = dec.s3MotionStill,
                    s4 = dec.s4HoldPattern,
                    s5 = dec.s5AnglePrior,
                    rejectReason = rej,
                )
            }
            if (dec.event != MotionPatternEvent.NONE) {
                mfAnyDecision = true
                val out = stateMachine.applyMotionPatternDecision(
                    mode = mode,
                    nowMs = mfFrameMs,
                    dec = dec,
                    observedMask = mfObservedMask,
                    gateActive = mfGateActive,
                    activityState = mfActState,
                    activityReasonBits = mfActBits,
                )
                if (dec.event == MotionPatternEvent.STANDING_CONFIRMED ||
                    dec.event == MotionPatternEvent.STANDING_TURN_UPDATED
                ) {
                    segmenter.resetHeightToStanding()
                    kinematics.resetHeightToQiyam()
                    activityGate.clearCycleContamination()
                }
                if (dec.event == MotionPatternEvent.PATTERN_COMPLETE_COUNT &&
                    !dec.slipInCycle &&
                    out.eventType == FusionEventType.RAKAT_COUNTED &&
                    out.rakatConfidence == CounterConfidence.HIGH
                ) {
                    bodyModel.recordConfidentRakat(
                        descentMagM = dec.descentMagM,
                        sajdaJalsaGravChangeDeg = dec.sjGravChangeDeg,
                        sajdaJalsaSignedDeltaHM = dec.sjSignedDeltaHM,
                        sajda12GravDiffDeg = dec.s12GravDiffDeg,
                        holdSajdaMs = minOf(dec.sajda1DurMs, dec.sajda2DurMs).coerceAtLeast(200L),
                        holdJalsaMs = dec.jalsaDurMs.coerceAtLeast(150L),
                        typicalMoveMs = dec.moveDurMs.coerceAtLeast(150L),
                        gyroNoiseRad = segmenter.gyroNoiseFloorRad,
                        linNoiseMps2 = segmenter.linNoiseFloorMps2,
                    )
                }
            }
        }
    }

    /** Allocation-free callback invoked for each aligned 50 Hz frame processed by [onRawEvent]. */
    fun interface StepListener {
        fun onStep(output: StateMachineStepOutput)
    }

    init {
        stateMachine.traceRecorder = if (traceEnabled) trace else null
        applyCalibrationProfile(activeProfile)
    }

    /** Switches tracking mode, loads [profile] (or mode defaults) and optional [tempoEncoded], and resets runtime state cleanly. */
    fun configure(
        newMode: TrackingMode,
        profile: CalibrationProfile? = null,
        tempoEncoded: String? = null,
    ) {
        val sameMode = mode == newMode
        mode = newMode
        activeWizard = null
        lastWizardProgress = null
        reset(keepCalibration = false, keepTempoModel = sameMode && tempoEncoded == null)
        if (tempoEncoded != null) {
            tempoModel.loadFromString(tempoEncoded)
        }
        applyCalibrationProfile(profile ?: CalibrationProfile.defaultFor(newMode))
    }

    /** Loads a persisted per-mode [TempoModel] string into this engine. */
    fun loadTempoModel(encoded: String?) {
        tempoModel.loadFromString(encoded)
    }

    /** Encodes the current personal [TempoModel] for per-mode persistence. */
    fun encodeTempoModel(): String = tempoModel.encodeToString()

    /** Loads a persisted per-mode relative [PersonalBodyModel] (no absolute orientation/heading). */
    fun loadBodyModel(encoded: String?) {
        bodyModel.loadFromString(encoded)
        if (bodyModel.hasHistory) {
            segmenter.seedNoiseFloors(bodyModel.gyroNoiseFloorRad, bodyModel.linNoiseFloorMps2)
        }
    }

    /** Encodes the current personal relative [PersonalBodyModel] for per-mode persistence. */
    fun encodeBodyModel(): String = bodyModel.encodeToString()

    /** Starts a guided calibration wizard or 2-second quick Qiyam re-anchor. */
    fun startCalibrationWizard(quickReanchorOnly: Boolean = false) {
        activeWizard = CalibrationWizardController(
            mode = mode,
            existingProfile = activeProfile,
            quickReanchorOnly = quickReanchorOnly,
            config = config,
        )
        lastWizardProgress = null
    }

    /** Cancels any in-progress calibration wizard without modifying the active profile. */
    fun cancelCalibrationWizard() {
        activeWizard = null
        lastWizardProgress = null
    }

    /**
     * Applies a saved or freshly calibrated [CalibrationProfile] to anchors and ambient baseline.
     *
     * For saved profiles loaded at session start (`applyOrientationAnchor = false`), world heading
     * quaternions and saved camera hip heights are intentionally NOT reused so praying at a new
     * heading or camera position never locks the detector (Issues 2 & 5b).
     * Live wizard completions pass `applyOrientationAnchor = true`.
     */
    fun applyCalibrationProfile(
        profile: CalibrationProfile,
        applyOrientationAnchor: Boolean = false,
    ) {
        activeProfile = profile
        anchors.loadProfile(profile)
        if (applyOrientationAnchor && profile.isUserCalibrated && profile.mode.isPocket) {
            orientation.setQiyamAnchor(profile.qiyamQuat, resetHinge = true)
            if (profile.mode == TrackingMode.POCKET_TROUSER) {
                // Trouser thigh bends most cleanly in Sajda; prefer Sajda over Ruku
                val learnedFromSajda = profile.sajdaQuat?.let { orientation.setHingeFromBowAnchor(it) } == true
                if (!learnedFromSajda) {
                    profile.rukuQuat?.let { orientation.setHingeFromBowAnchor(it) }
                }
            } else {
                val learnedFromRuku = profile.rukuQuat?.let { orientation.setHingeFromBowAnchor(it) } == true
                if (!learnedFromRuku) {
                    profile.sajdaQuat?.let { orientation.setHingeFromBowAnchor(it) }
                }
            }
            pocketAnchorConfirmed = true
            pocketAnchorLockedCount += 1
        }
        if (applyOrientationAnchor && profile.mode == TrackingMode.CAMERA && profile.isUserCalibrated) {
            val torsoRef = if (cameraEvidence.lastTorsoLen2D > 0.10f) {
                cameraEvidence.lastTorsoLen2D
            } else {
                cameraEvidence.standingTorsoLen
            }
            cameraEvidence.setStandingHipReference(profile.standingHipHeightNorm, torsoRef)
        }
        if (profile.mode.isPocket && profile.roomLux > 1f) {
            activityGate.setPocketBaselineLux((profile.roomLux * 0.08f).coerceIn(3f, 20f))
        }
        // Optional angle priors feed Signal 5 (bonus ONLY — never blocks a transition!)
        patternRecognizer.setOptionalAnglePriors(
            rukuDeg = profile.rukuFlexDeg,
            sajdaDeg = profile.sajdaFlexDeg,
            jalsaDeg = profile.jalsaFlexDeg,
            enabled = profile.mode.isPocket && profile.isUserCalibrated,
        )
        trace.recordCalibrationApplied(
            tMs = lastFrameTimestampMs,
            isUserCalibrated = profile.isUserCalibrated,
            summary = buildCalibrationSummary(profile),
        )
    }

    private fun buildCalibrationSummary(profile: CalibrationProfile): String {
        val kind = if (profile.isUserCalibrated) "User" else "Default"
        return when (profile.mode) {
            TrackingMode.POCKET_CHEST ->
                "$kind Q=${profile.qiyamFlexDeg.toInt()}° R=${profile.rukuFlexDeg.toInt()}° S=${profile.sajdaFlexDeg.toInt()}° J=${profile.jalsaFlexDeg.toInt()}°"
            TrackingMode.POCKET_TROUSER ->
                "$kind Q=${profile.qiyamFlexDeg.toInt()}° S=${profile.sajdaFlexDeg.toInt()}°±${profile.sajdaFlexSigmaDeg.toInt()}° J=${profile.jalsaFlexDeg.toInt()}°±${profile.jalsaFlexSigmaDeg.toInt()}°"
            TrackingMode.PRAYER_MAT ->
                "$kind roomLux=${profile.roomLux.toInt()}"
            TrackingMode.CAMERA ->
                "$kind hipY=${((profile.standingHipHeightNorm * 100f).toInt())}%"
        }
    }

    /**
     * Quick 2-second Qiyam re-anchor: realigns the Qiyam quaternion to the phone's current orientation
     * inside the pocket and resets the hinge axis for online re-learning on the first > 40 deg forward bend,
     * while preserving calibrated scalar flexion/height anchors.
     *
     * Guards against calling before any live frame has arrived (which would lock `Quat.IDENTITY`).
     */
    fun quickReanchorQiyam(currentQuat: Quat = orientation.currentQuaternion()) {
        if (!hasProcessedLiveFrame && currentQuat == Quat.IDENTITY) {
            pendingManualStandingAnchor = true
            return
        }
        orientation.setQiyamAnchor(currentQuat, resetHinge = true)
        kinematics.resetHeightToQiyam()
        segmenter.resetHeightToStanding()
        if (hasProcessedLiveFrame) {
            patternRecognizer.setStandingReference(
                segmenter.currentUnitGravX(),
                segmenter.currentUnitGravY(),
                segmenter.currentUnitGravZ(),
                0f,
            )
        }
        pocketAnchorConfirmed = true
        pocketAutoAnchorStillMs = 0L
        pocketUnenclosedSinceMs = Long.MIN_VALUE
        pocketRemovedPendingReanchor = false
    }

    /** Requires manual standing confirmation on pocket devices that lack proximity and light sensors. */
    fun setRequireManualStandingAnchor(required: Boolean) {
        requireManualStandingAnchor = required
        if (required && mode.isPocket && !lastHasEnclosureSensors) {
            pocketAnchorConfirmed = false
        }
    }

    /** Confirms standing reference from the manual "I am standing, start" trigger (safe even before frame 1). */
    fun confirmManualStandingAnchor() {
        if (hasProcessedLiveFrame && orientation.hasQuaternion) {
            quickReanchorQiyam(orientation.currentQuaternion())
            pocketAnchorLockedCount += 1
            pendingManualStandingAnchor = false
        } else {
            pendingManualStandingAnchor = true
        }
    }

    /** Increments [sessionGeneration] so stale main-thread snapshots emitted before a reset are ignored. */
    fun bumpSessionGeneration(): Long {
        sessionGeneration += 1L
        return sessionGeneration
    }

    /**
     * Ingests one [RawSensorEvent] into [FrameAligner] and steps the full V3 pipeline for each
     * emitted 50 Hz [FusedFrame]. Zero heap allocations on the hot path.
     */
    fun onRawEvent(event: RawSensorEvent, listener: StepListener? = null) {
        externalStepCallback = listener
        frameAligner.onEvent(event, internalFrameListener)
        externalStepCallback = null
    }

    /**
     * Runs one uniform-rate [FusedFrame] through B4 -> B5 -> B6 -> B7 -> B9 -> bounded online anchor adaptation.
     * Zero heap allocations on the hot path (no list, string, or data-class creation when [activeWizard] is null).
     */
    fun step(
        frame: FusedFrame,
        cameraGuardBlocked: Boolean = false,
    ): StateMachineStepOutput {
        val dtMs = if (prevStepTsMs != Long.MIN_VALUE && frame.timestampMs > prevStepTsMs) {
            (frame.timestampMs - prevStepTsMs).coerceIn(1L, 250L)
        } else {
            config.frameStepMs
        }
        prevStepTsMs = frame.timestampMs
        lastFrameTimestampMs = frame.timestampMs
        lastGapDetected = frame.gapDetected
        hasProcessedLiveFrame = true

        val angles = orientation.step(frame)
        val kin = kinematics.step(frame, orientation)
        lastAccelOnlyLinAccel = frame.isAccelOnlyLinAccel
        groupEvidence.updateSnapshot(frame, kin.baroNoiseStdHpa, kin.baroDriftHpaPerMin)
        lastPhoneGyroMagRad = if (frame.hasGyro && frame.wx.isFinite() && frame.wy.isFinite() && frame.wz.isFinite()) {
            sqrt(frame.wx * frame.wx + frame.wy * frame.wy + frame.wz * frame.wz)
        } else 0f
        lastPhoneLinMagMps2 = if (frame.hasLinearAccel && frame.linDevX.isFinite() && frame.linDevY.isFinite() && frame.linDevZ.isFinite()) {
            sqrt(frame.linDevX * frame.linDevX + frame.linDevY * frame.linDevY + frame.linDevZ * frame.linDevZ)
        } else 0f

        val wizard = activeWizard
        if (wizard != null) {
            val prog = wizard.step(frame, orientation, kinematics)
            lastWizardProgress = prog
            val doneProfile = prog.completedProfile
            if (doneProfile != null) {
                activeWizard = null
                if (wizard.quickReanchorOnly) {
                    quickReanchorQiyam(doneProfile.qiyamQuat)
                    pocketAnchorLockedCount += 1
                    activeProfile = doneProfile
                } else {
                    applyCalibrationProfile(doneProfile, applyOrientationAnchor = !prog.fellBackToDefaults)
                }
            }
            stateMachine.output.eventType = FusionEventType.NONE
            return stateMachine.output
        }

        if (trace.enabled) {
            trace.beginFrame(frame.stepEventsSinceLastFrame)
        }

        val inMfLowPhase = mode.isPocket && motionFirstEnabled && patternRecognizer.inLowPhase
        val act = activityGate.step(mode, frame, angles, cameraGuardBlocked, inLowPhase = inMfLowPhase)
        lastEnclosedForSegment = act.isPocketEnclosed

        // Issue 1: pocket modes treat the initial pose as provisional and lock Qiyam only once
        // enclosed + still for ~2 s (or manual confirm when no enclosure sensors exist).
        if (mode.isPocket) {
            val hasEnclosure = frame.hasProximity || frame.hasLight
            lastHasEnclosureSensors = hasEnclosure

            // Keep segmenter gravity & noise floor warm before anchor lock when motion-first is active
            if (motionFirstEnabled && !pocketAnchorConfirmed && !frame.gapDetected) {
                segmenter.step(frame, null)
            }

            if (pendingManualStandingAnchor && orientation.hasQuaternion) {
                quickReanchorQiyam(orientation.currentQuaternion())
                pocketAnchorLockedCount += 1
                pendingManualStandingAnchor = false
            }

            if (hasEnclosure) {
                if (pocketAnchorConfirmed) {
                    if (!act.isPocketEnclosed) {
                        if (pocketUnenclosedSinceMs == Long.MIN_VALUE) {
                            pocketUnenclosedSinceMs = frame.timestampMs
                        } else if ((frame.timestampMs - pocketUnenclosedSinceMs) > config.notInPlaceTimeoutMs) {
                            // Phone left the pocket — wait to re-anchor once re-pocketed, keeping completedRakats
                            pocketRemovedPendingReanchor = true
                            pocketAnchorConfirmed = false
                            pocketAutoAnchorStillMs = 0L
                        }
                    } else {
                        pocketUnenclosedSinceMs = Long.MIN_VALUE
                    }
                }
                if (!pocketAnchorConfirmed) {
                    if (act.isPocketEnclosed && kin.isStill && !frame.gapDetected && orientation.hasQuaternion) {
                        pocketAutoAnchorStillMs += dtMs
                        if (pocketAutoAnchorStillMs >= POCKET_AUTO_ANCHOR_STILL_MS) {
                            val wasRemoved = pocketRemovedPendingReanchor
                            val savedCompleted = stateMachine.completedRakats
                            quickReanchorQiyam(orientation.currentQuaternion())
                            pocketAnchorLockedCount += 1
                            if (wasRemoved) {
                                patternRecognizer.reset()
                                patternRecognizer.setStandingReference(
                                    segmenter.currentUnitGravX(),
                                    segmenter.currentUnitGravY(),
                                    segmenter.currentUnitGravZ(),
                                    0f,
                                )
                                stateMachine.resetCycleForNewStart(savedCompleted)
                            }
                        }
                    } else {
                        pocketAutoAnchorStillMs = (pocketAutoAnchorStillMs - dtMs * 2L).coerceAtLeast(0L)
                    }
                    if (pocketRemovedPendingReanchor && !act.state.allowsStateAdvance) {
                        return stateMachine.step(
                            mode = mode,
                            nowMs = frame.timestampMs,
                            gapDetected = frame.gapDetected,
                            activity = act,
                            belief = pocketMatEvidence.belief,
                            effectiveFlexDeg = angles.flexionDeg,
                            kinematics = kin,
                            hasLinearAccel = frame.hasLinearAccel,
                            gapDurationMs = frame.gapDurationMs,
                        )
                    }
                    stateMachine.output.eventType = FusionEventType.NONE
                    return stateMachine.output
                }
            } else if (requireManualStandingAnchor && !pocketAnchorConfirmed) {
                stateMachine.output.eventType = FusionEventType.NONE
                return stateMachine.output
            } else if (!pocketAnchorConfirmed) {
                pocketAnchorConfirmed = true
            }
        }

        val useMotionFirst = mode.isPocket && motionFirstEnabled
        val out: StateMachineStepOutput
        val belief: PostureBelief
        if (useMotionFirst) {
            mfFrameMs = frame.timestampMs
            mfObservedMask = if (mode == TrackingMode.POCKET_TROUSER) {
                PostureObservedMask.QIYAM or PostureObservedMask.SAJDA or PostureObservedMask.JALSA
            } else {
                PostureObservedMask.ALL
            }
            mfGateActive = !act.state.allowsStateAdvance
            mfActState = act.state
            mfActBits = act.reasonBits
            mfAnyDecision = false

            stateMachine.output.eventType = FusionEventType.NONE
            if (frame.gapDetected) {
                segmenter.step(frame, null)
                patternRecognizer.onSensorGap()
            } else {
                val allowSegmenter = act.state != ActivityState.NOT_IN_PLACE &&
                    (act.state != ActivityState.WALKING || patternRecognizer.inLowPhase)
                if (allowSegmenter) {
                    if (!patternRecognizer.hasStandingRef && orientation.hasQuaternion) {
                        segmenter.step(frame, null)
                        patternRecognizer.setStandingReference(
                            segmenter.currentUnitGravX(),
                            segmenter.currentUnitGravY(),
                            segmenter.currentUnitGravZ(),
                            0f,
                        )
                    } else {
                        segmenter.step(frame, segmentListener)
                    }
                }
            }
            if (!mfAnyDecision) {
                patternRecognizer.decision.clear()
                stateMachine.applyMotionPatternDecision(
                    mode = mode,
                    nowMs = frame.timestampMs,
                    dec = patternRecognizer.decision,
                    observedMask = mfObservedMask,
                    gateActive = mfGateActive && !patternRecognizer.inLowPhase,
                    activityState = mfActState,
                    activityReasonBits = mfActBits,
                    gapDetected = frame.gapDetected,
                    gapDurationMs = frame.gapDurationMs,
                )
            }
            belief = pocketMatEvidence.belief
            belief.observedMask = mfObservedMask
            belief.confidence = if (segmenter.inHold) 0.9f else 0.4f
            out = stateMachine.output
            lastSensorQuality = computeSensorQuality(frame, angles)
        } else {
            belief = pocketMatEvidence.evaluate(
                mode = mode,
                frame = frame,
                angles = angles,
                kinematics = kin,
                anchors = anchors,
                comingFromSajda = stateMachine.isInPostSajdaPhase,
                matCoverTimeoutMs = tempoModel.matCoverTimeoutMs(),
            )

            lastSensorQuality = computeSensorQuality(frame, angles)

            out = stateMachine.step(
                mode = mode,
                nowMs = frame.timestampMs,
                gapDetected = frame.gapDetected,
                activity = act,
                belief = belief,
                effectiveFlexDeg = angles.flexionDeg,
                kinematics = kin,
                hasLinearAccel = frame.hasLinearAccel,
                gapDurationMs = frame.gapDurationMs,
            )

            if (out.confirmedQiyamHold) {
                kinematics.resetHeightToQiyam()
            }
            if (out.clearCycleContamination) {
                activityGate.clearCycleContamination()
            }

            // Bounded online anchor adaptation during high-confidence still holds
            if (mode.isPocket && kin.isStill && act.state == ActivityState.STILL && !frame.gapDetected) {
                val holdPosture = out.state.toObservedUiPosture(belief.observedMask)
                if (holdPosture != Posture.UNKNOWN && belief.confidence >= config.adaptMinConfidence) {
                    anchors.adapt(holdPosture, angles.flexionDeg, kin.heightRelQiyamM, belief.confidence)
                }
            }
        }

        if (trace.enabled && trace.advanceSensorSampleGate()) {
            val gyroMag = if (frame.hasGyro && frame.wx.isFinite() && frame.wy.isFinite() && frame.wz.isFinite()) {
                sqrt(frame.wx * frame.wx + frame.wy * frame.wy + frame.wz * frame.wz)
            } else {
                0f
            }
            val linMag = if (frame.hasLinearAccel && frame.linDevX.isFinite() && frame.linDevY.isFinite() && frame.linDevZ.isFinite()) {
                sqrt(frame.linDevX * frame.linDevX + frame.linDevY * frame.linDevY + frame.linDevZ * frame.linDevZ)
            } else {
                0f
            }
            var sampleFlags = 0
            if (kin.isStill) sampleFlags = sampleFlags or TraceSampleFlags.IS_STILL
            if (kin.inTransitionWindow) sampleFlags = sampleFlags or TraceSampleFlags.IN_TRANSITION_WINDOW
            if (frame.hasProximity) {
                sampleFlags = sampleFlags or TraceSampleFlags.HAS_PROXIMITY
                if (frame.proximityNear) sampleFlags = sampleFlags or TraceSampleFlags.PROXIMITY_NEAR
            }
            if (frame.hasLight) sampleFlags = sampleFlags or TraceSampleFlags.HAS_LIGHT
            if (belief.matFloorCorroborated) sampleFlags = sampleFlags or TraceSampleFlags.MAT_FLOOR_CORROBORATED
            if (out.isMatPhoneCovered || belief.matPhoneCovered) sampleFlags = sampleFlags or TraceSampleFlags.MAT_PHONE_COVERED
            if (stateMachine.stillRunMs >= config.settleMs) sampleFlags = sampleFlags or TraceSampleFlags.BODY_SETTLED

            trace.maybeRecordSample(
                isCameraFrame = false,
                tMs = frame.timestampMs,
                phase = out.state,
                activityState = act.state,
                activityReasonBits = act.reasonBits,
                occlusionState = OcclusionState.FULL,
                evidenceReasonBits = belief.reasonBits,
                flags = sampleFlags,
                stillDurationMs = kin.stillDurationMs,
                qiyamCandMs = stateMachine.qiyamCandidateMs,
                rukuCandMs = stateMachine.rukuCandidateMs,
                sajdaCandMs = stateMachine.sajdaCandidateMs,
                jalsaCandMs = stateMachine.jalsaCandidateMs,
                pQiyam = belief.pQiyam,
                pRuku = belief.pRuku,
                pSajda = belief.pSajda,
                pJalsa = belief.pJalsa,
                beliefConf = belief.confidence,
                flexionDeg = angles.flexionDeg,
                lateralDeg = angles.lateralDeg,
                twistDeg = angles.twistDeg,
                heightRelQiyamM = kin.heightRelQiyamM,
                lastTransitionDeltaM = kin.lastTransitionDeltaM,
                gyroMag = gyroMag,
                linMag = linMag,
                lightLux = if (frame.hasLight) frame.lightLux else Float.NaN,
                force = true,
            )
        }

        return out
    }

    /**
     * Advances a Camera-mode standing calibration hold using the worshipper's gravity-aligned hip height.
     * Accepts a `null` [poseFrame] when no person is visible so the wizard cleanly resets stillness.
     * Returns the updated [CalibrationWizardProgress], or `null` if no calibration wizard is active.
     */
    fun stepCameraCalibration(
        poseFrame: PoseFrame?,
        gravityX: Float = 0f,
        gravityY: Float = config.gravityEarthMps2,
        gravityZ: Float = 0f,
        timestampMs: Long = poseFrame?.timestampMs ?: (lastFrameTimestampMs + 33L),
    ): CalibrationWizardProgress? {
        val wizard = activeWizard ?: return null
        val hipY: Float?
        val poseStandingAndStill: Boolean
        if (poseFrame != null) {
            cameraEvidence.evaluate(poseFrame, gravityX, gravityY, gravityZ)
            hipY = cameraEvidence.lastHipDown
            val uprightStanding = cameraEvidence.lastTorsoInclinationDeg < 24f &&
                !cameraEvidence.lastHeadBelowHip &&
                cameraEvidence.isCameraStandUpConfirmed
            val bodyStill = cameraEvidence.lastBodySpeedNormPerSec < config.cameraSettleSpeedNormPerSec
            poseStandingAndStill = uprightStanding && bodyStill
        } else {
            hipY = null
            poseStandingAndStill = false
        }
        cameraCalibFrame.timestampMs = timestampMs
        cameraCalibFrame.hasGyro = false
        cameraCalibFrame.hasLinearAccel = false
        val prog = wizard.step(
            frame = cameraCalibFrame,
            orientation = orientation,
            kinematics = kinematics,
            cameraStandingHipY = hipY,
            cameraPoseStandingAndStill = poseStandingAndStill,
        )
        lastWizardProgress = prog
        val doneProfile = prog.completedProfile
        if (doneProfile != null) {
            activeWizard = null
            applyCalibrationProfile(doneProfile, applyOrientationAnchor = !prog.fellBackToDefaults)
        }
        return prog
    }

    /**
     * Runs one camera [PoseFrame] (with optional gravity vector from latest phone sensors and
     * external `CameraContextGuard` block flag) through B7 Camera -> B9 State Machine.
     */
    fun stepCameraPose(
        poseFrame: PoseFrame,
        gravityX: Float = 0f,
        gravityY: Float = config.gravityEarthMps2,
        gravityZ: Float = 0f,
        cameraGuardBlocked: Boolean = false,
        targetMemoryActive: Boolean = false,
        phoneGyroMagRad: Float = lastPhoneGyroMagRad,
        phoneLinMagMps2: Float = lastPhoneLinMagMps2,
    ): StateMachineStepOutput {
        val camDtMs = if (prevCameraPoseMs != Long.MIN_VALUE && poseFrame.timestampMs > prevCameraPoseMs) {
            (poseFrame.timestampMs - prevCameraPoseMs).coerceIn(1L, 500L)
        } else {
            33L
        }
        prevCameraPoseMs = poseFrame.timestampMs
        lastFrameTimestampMs = poseFrame.timestampMs
        lastGapDetected = false

        // Step 10 Camera motion guard: if the phone itself is moved/bumped, pause counting and re-reference.
        val phoneMoved = phoneGyroMagRad > config.cameraPhoneMoveGyroRad ||
            phoneLinMagMps2 > config.cameraPhoneMoveLinMps2
        if (phoneMoved) {
            cameraPhoneMovePauseUntilMs = poseFrame.timestampMs + config.cameraPhoneRerefMs
            cameraEvidence.reset(keepCalibration = false)
        }
        val phoneGuardActive = cameraGuardBlocked || poseFrame.timestampMs < cameraPhoneMovePauseUntilMs

        val camBelief = cameraEvidence.evaluate(
            frame = poseFrame,
            gravityX = gravityX,
            gravityY = gravityY,
            gravityZ = gravityZ,
            targetMemoryActive = targetMemoryActive,
        )
        pocketMatEvidence.belief.copyFrom(camBelief)
        lastSensorQuality = camBelief.confidence

        // Update ActivityGate for camera guard blocking using actual inter-frame dt.
        // Do NOT mark cycleContaminated purely from guard duration (Issue 5c): pause cleanly while
        // held, and let the state machine emit UNCERTAIN_RAKAT only if a required posture was missed.
        activityGate.status.state = if (phoneGuardActive) ActivityState.NOT_IN_PLACE else ActivityState.STILL
        activityGate.status.reasonBits = if (phoneGuardActive) ActivityGateReason.NOT_IN_PLACE_CAMERA_GUARD else ActivityGateReason.NONE
        if (phoneGuardActive) {
            activityGate.status.blockingDurationMs += camDtMs
        } else {
            activityGate.status.blockingDurationMs = 0L
        }

        trace.beginFrame(0)

        val out = stateMachine.step(
            mode = TrackingMode.CAMERA,
            nowMs = poseFrame.timestampMs,
            gapDetected = false,
            activity = activityGate.status,
            belief = camBelief,
            effectiveFlexDeg = cameraEvidence.lastTorsoInclinationDeg,
            kinematics = kinematics.state,
            hasLinearAccel = false,
            cameraStandUpConfirmed = cameraEvidence.isCameraStandUpConfirmed,
            cameraSettled = cameraEvidence.isCameraSettled,
            occlusionState = cameraEvidence.lastOcclusionState,
        )
        if (out.clearCycleContamination) {
            activityGate.clearCycleContamination()
        }
        if (trace.enabled) {
            var camFlags = 0
            if (cameraEvidence.cameraStillDurationMs > 0L) camFlags = camFlags or TraceSampleFlags.IS_STILL
            if (cameraEvidence.isCameraSettled) camFlags = camFlags or TraceSampleFlags.BODY_SETTLED
            trace.maybeRecordSample(
                isCameraFrame = true,
                tMs = poseFrame.timestampMs,
                phase = out.state,
                activityState = activityGate.status.state,
                activityReasonBits = activityGate.status.reasonBits,
                occlusionState = cameraEvidence.lastOcclusionState,
                evidenceReasonBits = camBelief.reasonBits,
                flags = camFlags,
                stillDurationMs = cameraEvidence.cameraStillDurationMs,
                qiyamCandMs = stateMachine.qiyamCandidateMs,
                rukuCandMs = stateMachine.rukuCandidateMs,
                sajdaCandMs = stateMachine.sajdaCandidateMs,
                jalsaCandMs = stateMachine.jalsaCandidateMs,
                pQiyam = camBelief.pQiyam,
                pRuku = camBelief.pRuku,
                pSajda = camBelief.pSajda,
                pJalsa = camBelief.pJalsa,
                beliefConf = camBelief.confidence,
                flexionDeg = cameraEvidence.lastTorsoInclinationDeg,
                lateralDeg = cameraEvidence.lastHipFlexionDeg,
                twistDeg = cameraEvidence.lastKneeAngleDeg,
                heightRelQiyamM = -cameraEvidence.lastHipDropNorm,
                lastTransitionDeltaM = 0f,
                gyroMag = 0f,
                linMag = cameraEvidence.lastBodySpeedNormPerSec,
                lightLux = Float.NaN,
            )
        }
        return out
    }

    /**
     * Feeds a missing-target camera frame (`TARGET_OCCLUDED` when [targetMemoryActive] is true,
     * else `LOST`) so the state machine freezes cleanly and can bridge bounded single-step occlusions
     * or emit `UNCERTAIN_RAKAT (OCCLUDED)` when the target returns.
     */
    fun stepCameraTargetOccluded(
        timestampMs: Long,
        targetMemoryActive: Boolean = true,
        cameraGuardBlocked: Boolean = false,
    ): StateMachineStepOutput {
        prevCameraPoseMs = timestampMs
        lastFrameTimestampMs = timestampMs
        lastGapDetected = false
        cameraEvidence.markTargetMissing(targetMemoryActive)
        pocketMatEvidence.belief.copyFrom(cameraEvidence.belief)
        lastSensorQuality = 0f

        activityGate.status.state = if (cameraGuardBlocked) ActivityState.NOT_IN_PLACE else ActivityState.STILL
        activityGate.status.reasonBits = if (cameraGuardBlocked) ActivityGateReason.NOT_IN_PLACE_CAMERA_GUARD else ActivityGateReason.NONE

        trace.beginFrame(0)

        val out = stateMachine.step(
            mode = TrackingMode.CAMERA,
            nowMs = timestampMs,
            gapDetected = false,
            activity = activityGate.status,
            belief = cameraEvidence.belief,
            effectiveFlexDeg = cameraEvidence.lastTorsoInclinationDeg,
            kinematics = kinematics.state,
            hasLinearAccel = false,
            cameraStandUpConfirmed = false,
            cameraSettled = false,
            occlusionState = cameraEvidence.lastOcclusionState,
        )
        if (trace.enabled) {
            trace.maybeRecordSample(
                isCameraFrame = true,
                tMs = timestampMs,
                phase = out.state,
                activityState = activityGate.status.state,
                activityReasonBits = activityGate.status.reasonBits,
                occlusionState = cameraEvidence.lastOcclusionState,
                evidenceReasonBits = cameraEvidence.belief.reasonBits,
                flags = 0,
                stillDurationMs = 0L,
                qiyamCandMs = stateMachine.qiyamCandidateMs,
                rukuCandMs = stateMachine.rukuCandidateMs,
                sajdaCandMs = stateMachine.sajdaCandidateMs,
                jalsaCandMs = stateMachine.jalsaCandidateMs,
                pQiyam = cameraEvidence.belief.pQiyam,
                pRuku = cameraEvidence.belief.pRuku,
                pSajda = cameraEvidence.belief.pSajda,
                pJalsa = cameraEvidence.belief.pJalsa,
                beliefConf = cameraEvidence.belief.confidence,
                flexionDeg = cameraEvidence.lastTorsoInclinationDeg,
                lateralDeg = cameraEvidence.lastHipFlexionDeg,
                twistDeg = cameraEvidence.lastKneeAngleDeg,
                heightRelQiyamM = -cameraEvidence.lastHipDropNorm,
                lastTransitionDeltaM = 0f,
                gyroMag = 0f,
                linMag = 0f,
                lightLux = Float.NaN,
            )
        }
        return out
    }

    /**
     * Verifies internal floating-point fusion state across all subsystems and resets corrupted
     * filters cleanly (preserving calibration, completed rakats, and learned [tempoModel]) if any
     * `NaN` or `Infinity` is detected.
     *
     * @return `true` if corruption was found and recovered; `false` if healthy.
     */
    fun selfCheckAndRecover(): Boolean {
        val a = orientation.angles
        val k = kinematics.state
        val b = if (mode == TrackingMode.CAMERA) cameraEvidence.belief else pocketMatEvidence.belief
        val corrupted = !a.flexionDeg.isFinite() || !a.lateralDeg.isFinite() || !a.twistDeg.isFinite() ||
            !a.flexionRateDps.isFinite() ||
            !k.heightRelQiyamM.isFinite() || !k.lastTransitionDeltaM.isFinite() || !k.worldAzMps2.isFinite() ||
            !b.pQiyam.isFinite() || !b.pRuku.isFinite() || !b.pSajda.isFinite() || !b.pJalsa.isFinite() ||
            !b.confidence.isFinite() ||
            cameraEvidence.hasNonFiniteState() ||
            stateMachine.hasNonFiniteState()
        if (!corrupted) return false

        val savedRakats = stateMachine.completedRakats
        frameAligner.reset()
        orientation.reset(keepQiyamAnchor = true)
        kinematics.reset()
        activityGate.reset()
        pocketMatEvidence.reset()
        cameraEvidence.reset(keepCalibration = true)
        stateMachine.reset(keepTempoModel = true)
        stateMachine.setCompletedRakats(savedRakats)
        lastGapDetected = false
        lastSensorQuality = 0f
        return true
    }

    fun stopSession() {
        stateMachine.stopSession()
    }

    fun setTargetRakats(target: Int) {
        stateMachine.setTargetRakats(target)
    }

    fun setCompletedRakats(count: Int) {
        stateMachine.setCompletedRakats(count)
    }

    fun resetCycleForNewStart(completedCount: Int = 0) {
        bumpSessionGeneration()
        segmenter.reset()
        patternRecognizer.reset()
        stateMachine.resetCycleForNewStart(completedCount)
        if (completedCount == 0) {
            resetTraceForNewSession()
        }
    }

    /** Clears the Action Graph trace ring and seeds it with the active calibration anchor summary. */
    fun resetTraceForNewSession() {
        trace.reset()
        trace.recordCalibrationApplied(
            tMs = lastFrameTimestampMs,
            isUserCalibrated = activeProfile.isUserCalibrated,
            summary = buildCalibrationSummary(activeProfile),
        )
    }

    /** Records a user manual +/- count adjustment into the session Action Graph trace. */
    fun recordManualAdjust(delta: Int, newCompleted: Int, reason: String = "manual_adjust") {
        trace.recordManualAdjust(lastFrameTimestampMs, delta, newCompleted, reason)
    }

    /** Captures an immutable [FusionTraceSnapshot] for live visualization, review, or HTML/CSV export. */
    fun snapshotTrace(
        appVersion: String = "1.0.0",
        expectedRakats: Int = stateMachine.targetRakats,
        lastWindowMs: Long = 0L,
    ): FusionTraceSnapshot = trace.snapshot(
        mode = mode,
        appVersion = appVersion,
        calibrationSummary = buildCalibrationSummary(activeProfile),
        isUserCalibrated = activeProfile.isUserCalibrated,
        expectedRakats = expectedRakats,
        countedRakats = stateMachine.completedRakats,
        sajdaSahwCount = stateMachine.sajdaSahwCount,
        qiyamFlexDeg = anchors.qiyamFlexDeg,
        rukuFlexDeg = anchors.rukuFlexDeg,
        sajdaFlexDeg = anchors.sajdaFlexDeg,
        jalsaFlexDeg = anchors.jalsaFlexDeg,
        qiyamFlexSigmaDeg = anchors.qiyamFlexSigmaDeg,
        rukuFlexSigmaDeg = anchors.rukuFlexSigmaDeg,
        sajdaFlexSigmaDeg = anchors.sajdaFlexSigmaDeg,
        jalsaFlexSigmaDeg = anchors.jalsaFlexSigmaDeg,
        qiyamHeightM = anchors.qiyamHeightM,
        rukuHeightM = anchors.rukuHeightM,
        sajdaHeightM = anchors.sajdaHeightM,
        jalsaHeightM = anchors.jalsaHeightM,
        roomLux = anchors.roomLux,
        enterP = config.enterP,
        trouserSajdaMinDropM = config.trouserSajdaMinDropM,
        matShadowEnter = config.matShadowEnter,
        matShadowExit = config.matShadowExit,
        handlingLeanDeg = config.handlingLeanDeg,
        lastWindowMs = lastWindowMs,
    )

    /** Captures an immutable [FusionStatus] snapshot (call at UI throttle rate ~10 Hz or on discrete events). */
    fun snapshotStatus(): FusionStatus {
        val b = if (mode == TrackingMode.CAMERA) cameraEvidence.belief else pocketMatEvidence.belief
        val out = stateMachine.output
        val calQuality = if (activeProfile.isUserCalibrated) 1.0f else 0.70f
        return FusionStatus(
            timestampMs = lastFrameTimestampMs,
            mode = mode,
            currentState = out.state,
            inTransition = out.inTransition,
            uiPosture = out.uiPosture,
            pQiyam = b.pQiyam,
            pRuku = b.pRuku,
            pSajda = b.pSajda,
            pJalsa = b.pJalsa,
            pTransition = b.pTransition,
            pUnknown = b.pUnknown,
            observedMask = b.observedMask,
            beliefConfidence = b.confidence,
            activityState = activityGate.status.state,
            activityReasonBits = activityGate.status.reasonBits,
            calibrationQuality = calQuality,
            sensorQuality = lastSensorQuality,
            lastRakatConfidence = out.rakatConfidence,
            lastRakatScore = out.rakatScore,
            flexionDeg = if (mode == TrackingMode.CAMERA) cameraEvidence.lastTorsoInclinationDeg else orientation.angles.flexionDeg,
            lateralDeg = orientation.angles.lateralDeg,
            twistDeg = orientation.angles.twistDeg,
            heightRelQiyamM = kinematics.state.heightRelQiyamM,
            lastTransitionDeltaM = kinematics.state.lastTransitionDeltaM,
            reasonBits = b.reasonBits,
            eventType = out.eventType,
            uncertainReasonBits = out.uncertainReasonBits,
            sajdasInCurrent = out.sajdasInCurrent,
            rukuSeenInCurrent = out.rukuSeenInCurrent,
            qiyamSeenInCurrent = out.qiyamSeenInCurrent,
            jalsaSeenInCurrent = out.jalsaSeenInCurrent,
            inTashahhudLock = out.inTashahhudLock,
            completedRakats = out.completedRakats,
            sajdaSahwCount = out.sajdaSahwCount,
            rakatWithoutRuku = out.rakatWithoutRuku,
            isBridgedOcclusion = out.isBridgedOcclusion,
            gapDetected = lastGapDetected,
            isUserCalibrated = activeProfile.isUserCalibrated,
            occlusionState = if (mode == TrackingMode.CAMERA) cameraEvidence.lastOcclusionState else OcclusionState.FULL,
            isMatPhoneCovered = out.isMatPhoneCovered || b.matPhoneCovered,
            showLowerOcclusionSetupTip = mode == TrackingMode.CAMERA && cameraEvidence.setupLowerOcclusionTipTriggered,
            tempoUpdated = out.tempoUpdated,
            pocketAnchorConfirmed = if (mode.isPocket) pocketAnchorConfirmed else true,
            pocketAnchorLockedCount = pocketAnchorLockedCount,
            hasEnclosureSensors = if (mode.isPocket) lastHasEnclosureSensors else true,
            sessionGeneration = sessionGeneration,
            activeSensorCount = groupEvidence.snapshot.activeSensorCount,
            activeGroupCount = groupEvidence.snapshot.activeGroupCount,
            qAccel = groupEvidence.snapshot.qAccel,
            qLinAccel = groupEvidence.snapshot.qLinAccel,
            qGyro = groupEvidence.snapshot.qGyro,
            qGravity = groupEvidence.snapshot.qGravity,
            qRotVec = groupEvidence.snapshot.qRotVec,
            qBaro = groupEvidence.snapshot.qBaro,
            qProx = groupEvidence.snapshot.qProx,
            qLight = groupEvidence.snapshot.qLight,
            lastMoveKind = groupEvidence.lastDecision.moveKind.name,
            lastVertScore = groupEvidence.lastDecision.vertScore,
            lastRotScore = groupEvidence.lastDecision.rotScore,
            lastEnvScore = groupEvidence.lastDecision.envScore,
            lastBaroDeltaM = groupEvidence.lastDecision.baroDeltaM,
            lastStandMatchHeight = groupEvidence.lastDecision.standMatchHeight,
            lastStandMatchTilt = groupEvidence.lastDecision.standMatchTilt,
        )
    }

    private fun computeSensorQuality(frame: FusedFrame, angles: BodyAngles): Float {
        if (mode == TrackingMode.PRAYER_MAT) {
            return when {
                frame.hasProximity && frame.hasLight -> 1.0f
                frame.hasProximity -> 0.85f
                frame.hasLight -> 0.70f
                else -> 0.0f
            }
        }
        return angles.quality.weight
    }

    fun reset(keepCalibration: Boolean = true, keepTempoModel: Boolean = true) {
        frameAligner.reset()
        orientation.reset(keepQiyamAnchor = keepCalibration)
        kinematics.reset()
        activityGate.reset()
        pocketMatEvidence.reset()
        cameraEvidence.reset(keepCalibration = keepCalibration)
        segmenter.reset()
        groupEvidence.reset()
        patternRecognizer.reset()
        if (!keepTempoModel) {
            bodyModel.reset()
        } else if (bodyModel.hasHistory) {
            segmenter.seedNoiseFloors(bodyModel.gyroNoiseFloorRad, bodyModel.linNoiseFloorMps2)
        }
        stateMachine.reset(keepTempoModel = keepTempoModel)
        trace.reset()
        lastFrameTimestampMs = 0L
        prevCameraPoseMs = Long.MIN_VALUE
        prevStepTsMs = Long.MIN_VALUE
        lastGapDetected = false
        lastSensorQuality = 0f
        hasProcessedLiveFrame = false
        lastPhoneGyroMagRad = 0f
        lastPhoneLinMagMps2 = 0f
        cameraPhoneMovePauseUntilMs = Long.MIN_VALUE
        lastEnclosedForSegment = true
        pocketAutoAnchorStillMs = 0L
        pocketUnenclosedSinceMs = Long.MIN_VALUE
        pocketRemovedPendingReanchor = false
        pendingManualStandingAnchor = false
        pocketAnchorConfirmed = !mode.isPocket
        bumpSessionGeneration()
        if (!keepCalibration) {
            activeProfile = CalibrationProfile.defaultFor(mode)
            anchors.loadProfile(activeProfile)
        }
        trace.recordCalibrationApplied(
            tMs = 0L,
            isUserCalibrated = activeProfile.isUserCalibrated,
            summary = buildCalibrationSummary(activeProfile),
        )
    }

    companion object {
        const val POCKET_AUTO_ANCHOR_STILL_MS: Long = 2_000L
    }
}
