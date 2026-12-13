package com.namazcounter.domain.fusion

import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.Posture
import com.namazcounter.domain.TrackingMode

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
    val rakatWithoutRuku: Boolean = false,
    val gapDetected: Boolean = false,
    val isUserCalibrated: Boolean = false,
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
    val stateMachine: PrayerStateMachine = PrayerStateMachine(config)

    private var activeProfile: CalibrationProfile = CalibrationProfile.defaultFor(initialMode)
    var lastFrameTimestampMs: Long = 0L
        private set
    private var prevCameraPoseMs: Long = Long.MIN_VALUE
    private var lastGapDetected: Boolean = false
    private var lastSensorQuality: Float = 0f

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

    /** Allocation-free callback invoked for each aligned 50 Hz frame processed by [onRawEvent]. */
    fun interface StepListener {
        fun onStep(output: StateMachineStepOutput)
    }

    init {
        applyCalibrationProfile(activeProfile)
    }

    /** Switches tracking mode, loads [profile] (or mode defaults), and resets runtime state cleanly. */
    fun configure(
        newMode: TrackingMode,
        profile: CalibrationProfile? = null,
    ) {
        mode = newMode
        activeWizard = null
        lastWizardProgress = null
        reset(keepCalibration = false)
        applyCalibrationProfile(profile ?: CalibrationProfile.defaultFor(newMode))
    }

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

    /** Applies a saved or freshly calibrated [CalibrationProfile] to orientation, anchors, and camera evaluator. */
    fun applyCalibrationProfile(profile: CalibrationProfile) {
        activeProfile = profile
        anchors.loadProfile(profile)
        if (profile.isUserCalibrated && profile.mode.isPocket) {
            orientation.setQiyamAnchor(profile.qiyamQuat, resetHinge = true)
            val learnedFromRuku = profile.rukuQuat?.let { orientation.setHingeFromBowAnchor(it) } == true
            if (!learnedFromRuku) {
                profile.sajdaQuat?.let { orientation.setHingeFromBowAnchor(it) }
            }
        }
        if (profile.mode == TrackingMode.CAMERA && profile.isUserCalibrated) {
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
    }

    /**
     * Quick 2-second Qiyam re-anchor: realigns the Qiyam quaternion to the phone's current orientation
     * inside the pocket and resets the hinge axis for online re-learning on the first > 40 deg forward bend,
     * while preserving calibrated scalar flexion/height anchors.
     */
    fun quickReanchorQiyam(currentQuat: Quat = orientation.currentQuaternion()) {
        orientation.setQiyamAnchor(currentQuat, resetHinge = true)
        kinematics.resetHeightToQiyam()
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
        lastFrameTimestampMs = frame.timestampMs
        lastGapDetected = frame.gapDetected

        val angles = orientation.step(frame)
        val kin = kinematics.step(frame, orientation)

        val wizard = activeWizard
        if (wizard != null) {
            val prog = wizard.step(frame, orientation, kinematics)
            lastWizardProgress = prog
            val doneProfile = prog.completedProfile
            if (doneProfile != null) {
                activeWizard = null
                if (wizard.quickReanchorOnly) {
                    quickReanchorQiyam(doneProfile.qiyamQuat)
                    activeProfile = doneProfile
                } else {
                    applyCalibrationProfile(doneProfile)
                }
            }
            stateMachine.output.eventType = FusionEventType.NONE
            return stateMachine.output
        }

        val act = activityGate.step(mode, frame, angles, cameraGuardBlocked)
        val belief = pocketMatEvidence.evaluate(
            mode = mode,
            frame = frame,
            angles = angles,
            kinematics = kin,
            anchors = anchors,
            comingFromSajda = stateMachine.isInPostSajdaPhase,
        )

        lastSensorQuality = computeSensorQuality(frame, angles)

        val out = stateMachine.step(
            mode = mode,
            nowMs = frame.timestampMs,
            gapDetected = frame.gapDetected,
            activity = act,
            belief = belief,
            effectiveFlexDeg = angles.flexionDeg,
            kinematics = kin,
            hasLinearAccel = frame.hasLinearAccel,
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
        val hipY = if (poseFrame != null) {
            cameraEvidence.evaluate(poseFrame, gravityX, gravityY, gravityZ)
            cameraEvidence.lastHipDown
        } else {
            null
        }
        cameraCalibFrame.timestampMs = timestampMs
        cameraCalibFrame.hasGyro = false
        cameraCalibFrame.hasLinearAccel = false
        val prog = wizard.step(
            frame = cameraCalibFrame,
            orientation = orientation,
            kinematics = kinematics,
            cameraStandingHipY = hipY,
        )
        lastWizardProgress = prog
        val doneProfile = prog.completedProfile
        if (doneProfile != null) {
            activeWizard = null
            applyCalibrationProfile(doneProfile)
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
    ): StateMachineStepOutput {
        val camDtMs = if (prevCameraPoseMs != Long.MIN_VALUE && poseFrame.timestampMs > prevCameraPoseMs) {
            (poseFrame.timestampMs - prevCameraPoseMs).coerceIn(1L, 500L)
        } else {
            33L
        }
        prevCameraPoseMs = poseFrame.timestampMs
        lastFrameTimestampMs = poseFrame.timestampMs
        lastGapDetected = false

        val camBelief = cameraEvidence.evaluate(poseFrame, gravityX, gravityY, gravityZ)
        pocketMatEvidence.belief.copyFrom(camBelief)
        lastSensorQuality = camBelief.confidence

        // Update ActivityGate for camera guard blocking using actual inter-frame dt
        activityGate.status.state = if (cameraGuardBlocked) ActivityState.NOT_IN_PLACE else ActivityState.STILL
        activityGate.status.reasonBits = if (cameraGuardBlocked) ActivityGateReason.NOT_IN_PLACE_CAMERA_GUARD else ActivityGateReason.NONE
        if (cameraGuardBlocked) {
            activityGate.status.blockingDurationMs += camDtMs
            if (activityGate.status.blockingDurationMs > config.contaminateMs) {
                activityGate.status.cycleContaminated = true
            }
        } else {
            activityGate.status.blockingDurationMs = 0L
        }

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
        )
        if (out.clearCycleContamination) {
            activityGate.clearCycleContamination()
        }
        return out
    }

    fun stopSession() {
        stateMachine.stopSession()
    }

    fun setCompletedRakats(count: Int) {
        stateMachine.setCompletedRakats(count)
    }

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
            rakatWithoutRuku = out.rakatWithoutRuku,
            gapDetected = lastGapDetected,
            isUserCalibrated = activeProfile.isUserCalibrated,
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

    fun reset(keepCalibration: Boolean = true) {
        frameAligner.reset()
        orientation.reset(keepQiyamAnchor = keepCalibration)
        kinematics.reset()
        activityGate.reset()
        pocketMatEvidence.reset()
        cameraEvidence.reset(keepCalibration = keepCalibration)
        stateMachine.reset()
        lastFrameTimestampMs = 0L
        prevCameraPoseMs = Long.MIN_VALUE
        lastGapDetected = false
        lastSensorQuality = 0f
        if (!keepCalibration) {
            activeProfile = CalibrationProfile.defaultFor(mode)
            anchors.loadProfile(activeProfile)
        }
    }
}
