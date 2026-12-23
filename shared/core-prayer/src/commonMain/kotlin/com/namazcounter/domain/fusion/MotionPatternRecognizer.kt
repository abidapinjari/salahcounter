package com.namazcounter.domain.fusion

import com.namazcounter.domain.TrackingMode
import kotlin.math.abs

/**
 * Discrete semantic events emitted by [MotionPatternRecognizer] to [PrayerStateMachine].
 * [PrayerStateMachine] remains the single owner of phases and counts — this class never counts.
 */
enum class MotionPatternEvent {
    NONE,
    STANDING_CONFIRMED,
    RUKU_SEEN,
    LOW_PHASE_ENTERED,
    SAJDA_1_ENTERED,
    JALSA_ENTERED,
    SAJDA_2_ENTERED,
    /** Completed A -> B -> A2 pattern emitted upon leaving Sajda 2 (strong evidence). */
    PATTERN_COMPLETE_COUNT,
    /** Completed pattern with weak evidence (e.g. phone slipped/rolled) or ambiguous low phase. */
    PATTERN_COMPLETE_UNCERTAIN,
    /** Low phase ended with >= 2 real moves and no rakat count — never silent. */
    LOW_PHASE_ENDED_UNCERTAIN,
    /** Single Sajda followed by standing (Sajda of recitation) — 0 rakats. */
    SINGLE_SAJDA_ABORT,
    /** Extra Sajda pair inside the same low phase after a rakat was already emitted (Sajda Sahw). */
    SAJDA_SAHW_IN_LOW_PHASE,
    /** Upright turn (yaw) updated standing reference without affecting rakat. */
    STANDING_TURN_UPDATED,
    /** Loose-pocket slip detected and absorbed (phone reference refreshed, phase preserved). */
    SLIP_RECOVERED,
}

/**
 * Reusable zero-allocation output struct filled by [MotionPatternRecognizer.onMoveClosed].
 */
class MotionPatternDecision {
    var event: MotionPatternEvent = MotionPatternEvent.NONE
    var confidence: Float = 0f
    var uncertainReasonBits: Int = UncertainRakatReason.NONE
    var s1Vert: Float = 0f
    var s2Grav: Float = 0f
    var s3MotionStill: Float = 0f
    var s4HoldPattern: Float = 0f
    var s5AnglePrior: Float = 0f
    var descentMagM: Float = 0f
    var sjGravChangeDeg: Float = 0f
    var sjSignedDeltaHM: Float = 0f
    var s12GravDiffDeg: Float = 0f
    var sajda1DurMs: Long = 0L
    var jalsaDurMs: Long = 0L
    var sajda2DurMs: Long = 0L
    var moveDurMs: Long = 0L
    var slipInCycle: Boolean = false
    var hadRuku: Boolean = false
    var rukuConf: Float = 0f
    var lowPhaseStartMs: Long = Long.MIN_VALUE
    var moveDeltaHM: Float = 0f
    var moveGravAngleDeg: Float = 0f
    var moveIsSlip: Boolean = false
    var returnedToStanding: Boolean = false
    var rejectReasonCode: Int = 0
    // Step 10 multi-sensor breakdown & debug fields
    var vertScore: Float = 0f
    var rotScore: Float = 0f
    var envScore: Float = 0f
    var agreeingGroups: Int = 0
    var baroDeltaM: Float = 0f
    var baroBonus: Float = 0f
    var standMatchHeight: Boolean = false
    var standMatchTilt: Boolean = false

    fun clear() {
        event = MotionPatternEvent.NONE
        confidence = 0f
        uncertainReasonBits = UncertainRakatReason.NONE
        s1Vert = 0f
        s2Grav = 0f
        s3MotionStill = 0f
        s4HoldPattern = 0f
        s5AnglePrior = 0f
        descentMagM = 0f
        sjGravChangeDeg = 0f
        sjSignedDeltaHM = 0f
        s12GravDiffDeg = 0f
        sajda1DurMs = 0L
        jalsaDurMs = 0L
        sajda2DurMs = 0L
        moveDurMs = 0L
        slipInCycle = false
        hadRuku = false
        rukuConf = 0f
        moveDeltaHM = 0f
        moveGravAngleDeg = 0f
        moveIsSlip = false
        returnedToStanding = false
        rejectReasonCode = 0
        vertScore = 0f
        rotScore = 0f
        envScore = 0f
        agreeingGroups = 0
        baroDeltaM = 0f
        baroBonus = 0f
        standMatchHeight = false
        standMatchTilt = false
    }
}

/**
 * Pure Kotlin stdlib, zero-allocation **motion-first** rakat pattern recognizer for pocket modes.
 *
 * Compares **HOLDs with each other** — NEVER with fixed posture angles:
 * - `STANDING`: gravity + relative height reference taken in pocket, refreshed at every confirmed standing.
 * - `LOW_PHASE`: starts on a clear descent from standing (relative to learned descent or small physical floor)
 *   and ends on a clear rise back to standing.
 * - Inside `LOW_PHASE`, looks for **A -> B -> A2**:
 *   - `A` and `A2` (the two Sajdas) resemble each other in gravity direction AND relative height.
 *   - `B` (sitting) differs from both `A` and `A2` — **NO assumption** whether `B`'s angle is larger or smaller,
 *     or whether `B` is higher or lower than `A`! (In chest mode, requires upward rise `A->B` and fall `B->A2`.)
 *   - Real MOVEs separate them. Extra holds (kneeling pause, shifting, Tashahhud) never break the pattern.
 *   - At most ONE rakat per low phase (so Sajda Sahw after Tashahhud adds 0).
 *   - Emits on **leaving Sajda 2** once `A -> B -> A2` is complete.
 * - Independent 5-signal scoring:
 *   - S1: vertical displacement, S2: gravity change, S3: move followed by stillness,
 *     S4: hold similarity (`A ~ A2`) & difference (`B != A, A2`), S5: learned/calibrated angle prior (bonus ONLY).
 *   - Decisions require **S3 + at least 2 agreeing signals from {S1, S2, S4}**. S5 NEVER blocks or causes a transition.
 */
class MotionPatternRecognizer(
    private val config: FusionConfig = FusionConfig.DEFAULT,
    private val bodyModel: PersonalBodyModel,
) {
    val decision: MotionPatternDecision = MotionPatternDecision()

    // Current standing reference in device frame (refreshed at every confirmed standing hold)
    var hasStandingRef: Boolean = false
        private set
    private var standGx: Float = 0f
    private var standGy: Float = 1f
    private var standGz: Float = 0f
    private var standHeightM: Float = 0f

    // Low-phase tracking (pure primitive arrays, zero allocation)
    var inLowPhase: Boolean = false
        private set
    private var lowPhaseStartMs: Long = Long.MIN_VALUE
    private var lowPhaseRakatEmitted: Boolean = false
    private var lowPhaseSahwStartIdx: Int = 0
    private var lowPhaseHadSlip: Boolean = false
    private var lowPhaseRealMoves: Int = 0
    private var lowPhaseMoveDurSum: Long = 0L
    private var lowPhaseRukuSeen: Boolean = false
    private var lowPhaseRukuConf: Float = 0f
    private var pendingRukuCandidate: Boolean = false
    private var pendingRukuGravDeg: Float = 0f
    private var pendingRukuDropM: Float = 0f
    private var pendingRukuStartMs: Long = Long.MIN_VALUE

    // Holds recorded inside the active LOW_PHASE (up to 32 holds covers kneeling pauses, shifting, Tashahhud)
    private val lpGx = FloatArray(MAX_LP_HOLDS)
    private val lpGy = FloatArray(MAX_LP_HOLDS)
    private val lpGz = FloatArray(MAX_LP_HOLDS)
    private val lpH = FloatArray(MAX_LP_HOLDS)
    private val lpDurMs = LongArray(MAX_LP_HOLDS)
    private val lpStartMs = LongArray(MAX_LP_HOLDS)
    private val lpEndMs = LongArray(MAX_LP_HOLDS)
    private val lpIsTP = BooleanArray(MAX_LP_HOLDS)
    private val lpSlipBefore = BooleanArray(MAX_LP_HOLDS)
    private var lpCount: Int = 0

    // Track whether we already matched A -> B -> A2 and are currently sitting inside A2 waiting to leave
    private var matchedA2Active: Boolean = false
    private var matchedAIdx: Int = -1
    private var matchedBIdx: Int = -1
    private var matchedA2Idx: Int = -1

    // Track which sub-phase was most recently surfaced so PrayerStateMachine updates cleanly
    private var surfacedPhaseStage: Int = 0 // 0=idle/stand, 1=sajda1, 2=jalsa, 3=sajda2

    // Optional angle priors from saved CalibrationProfile (Signal 5 ONLY — never blocks!)
    private var priorRukuDeg: Float = 0f
    private var priorSajdaDeg: Float = 0f
    private var priorJalsaDeg: Float = 0f
    private var hasAnglePrior: Boolean = false
    private var currentAccelOnlyHeightDegraded: Boolean = false

    fun setOptionalAnglePriors(rukuDeg: Float, sajdaDeg: Float, jalsaDeg: Float, enabled: Boolean) {
        priorRukuDeg = rukuDeg
        priorSajdaDeg = sajdaDeg
        priorJalsaDeg = jalsaDeg
        hasAnglePrior = enabled
    }

    /** Locks or refreshes the device-frame standing gravity reference without losing phase/counts. */
    fun setStandingReference(gx: Float, gy: Float, gz: Float, heightM: Float = 0f) {
        standGx = gx; standGy = gy; standGz = gz
        standHeightM = heightM
        hasStandingRef = true
    }

    /**
     * Called when a HOLD closes (right before leaving it into a MOVE).
     * Checks if we were waiting inside a completed `A -> B -> A2` second Sajda (`A2`),
     * and if so finalizes the rakat decision right as the user **leaves Sajda 2**!
     */
    fun onHoldClosed(
        mode: TrackingMode,
        seg: HoldMoveSegmenter,
        holdIdx: Int,
        nowMs: Long,
    ): MotionPatternDecision {
        decision.clear()
        if (holdIdx !in 0 until HoldMoveSegmenter.HOLD_CAP) return decision
        // Update stored duration of the last hold inside low phase
        if (inLowPhase && lpCount > 0) {
            val last = lpCount - 1
            lpDurMs[last] = seg.holdDurMs[holdIdx]
            lpEndMs[last] = seg.holdEndMs[holdIdx]
            lpGx[last] = seg.holdGx[holdIdx]
            lpGy[last] = seg.holdGy[holdIdx]
            lpGz[last] = seg.holdGz[holdIdx]
        }
        return decision
    }

    /**
     * Called whenever [HoldMoveSegmenter] closes a `MOVE` arriving at a new `HOLD`.
     * Evaluates slips, turns, Ruku, low-phase entry/exit, and `A -> B -> A2` pattern completion.
     */
    fun onMoveClosed(
        mode: TrackingMode,
        seg: HoldMoveSegmenter,
        moveIdx: Int,
        nowMs: Long,
        groupEvidence: SensorGroupEvidence? = null,
        enclosed: Boolean = true,
        baroDeltaM: Float = 0f,
        baroHoldValid: Boolean = false,
        accelOnlyHeightDegraded: Boolean = false,
    ): MotionPatternDecision {
        currentAccelOnlyHeightDegraded = accelOnlyHeightDegraded
        decision.clear()
        if (moveIdx !in 0 until HoldMoveSegmenter.MOVE_CAP) return decision
        val toHoldIdx = seg.moveToHold[moveIdx]
        if (toHoldIdx !in 0 until HoldMoveSegmenter.HOLD_CAP) return decision

        val gx = seg.holdGx[toHoldIdx]
        val gy = seg.holdGy[toHoldIdx]
        val gz = seg.holdGz[toHoldIdx]
        val h = seg.holdHeightM[toHoldIdx]
        val hDurMs = seg.holdDurMs[toHoldIdx]
        val hStartMs = seg.holdStartMs[toHoldIdx]
        val hEndMs = seg.holdEndMs[toHoldIdx]
        val isTP = seg.holdIsTurningPoint[toHoldIdx]

        val deltaH = seg.moveDeltaHM[moveIdx]
        val gravDeg = seg.moveGravAngleDeg[moveIdx]
        val moveDurMs = seg.moveDurMs[moveIdx]
        val isSlip = seg.moveSlipSuspected[moveIdx]
        val hasLin = seg.moveHasLinAccel[moveIdx]

        decision.moveDeltaHM = deltaH
        decision.moveGravAngleDeg = gravDeg
        decision.moveDurMs = moveDurMs
        decision.moveIsSlip = isSlip

        if (groupEvidence != null) {
            val baroConfirms = baroHoldValid &&
                ((deltaH < 0f && baroDeltaM <= -config.baroConfirmDeltaM) ||
                    (deltaH > 0f && baroDeltaM >= config.baroConfirmDeltaM))
            val summary = groupEvidence.classifyMove(
                deltaHM = deltaH,
                hasLinAccel = hasLin,
                gravAngleDeg = gravDeg,
                rotEnergyRad = seg.moveRotEnergyRad[moveIdx],
                peakGyroRad = seg.movePeakGyroRad[moveIdx],
                slipSuspected = isSlip,
                enclosed = enclosed,
                baroDeltaM = baroDeltaM,
                baroConfirms = baroConfirms,
                baroValidForHold = baroHoldValid,
            )
            decision.vertScore = summary.vertScore
            decision.rotScore = summary.rotScore
            decision.envScore = summary.envScore
            decision.agreeingGroups = summary.agreeingGroups
            decision.baroDeltaM = summary.baroDeltaM
            decision.baroBonus = summary.baroBonus
        }

        if (!hasStandingRef) {
            setStandingReference(gx, gy, gz, h)
            decision.event = MotionPatternEvent.STANDING_CONFIRMED
            decision.standMatchHeight = true
            decision.standMatchTilt = true
            return decision
        }

        val relHFromStand = h - standHeightM
        val gravFromStandDeg = HoldMoveSegmenter.angleBetweenUnitDeg(standGx, standGy, standGz, gx, gy, gz)
        val descentFloorM = if (bodyModel.hasHistory) {
            maxOf(config.mfMinDescentFloorM, bodyModel.descentM * 0.38f)
        } else {
            config.mfMinDescentFloorM
        }
        val standReturnBandM = maxOf(0.14f, descentFloorM * 0.65f)
        val isChest = mode == TrackingMode.POCKET_CHEST

        // 1. Check if we are currently NOT in a low phase (standing / Ruku / I'tidal)
        if (!inLowPhase) {
            // 1a. Pure slip or yaw turn while upright (almost zero vertical move): refresh standing ref, NEVER cancel/count!
            val tinyVertical = !hasLin || abs(deltaH) < 0.04f
            if (tinyVertical && (gravDeg >= config.mfMinGravChangeFloorDeg || seg.moveRotEnergyRad[moveIdx] > 0.35f)) {
                setStandingReference(gx, gy, gz, h)
                decision.event = if (isSlip) MotionPatternEvent.SLIP_RECOVERED else MotionPatternEvent.STANDING_TURN_UPDATED
                return decision
            }

            // 1b. Chest Ruku detection: clear gravity change + small descent vs Sajda, no minimum fixed angle!
            if (isChest && !pendingRukuCandidate) {
                val smallDrop = hasLin && deltaH <= -0.04f && deltaH > -descentFloorM * 2.1f
                val clearGrav = gravDeg >= config.mfMinGravChangeFloorDeg * 1.4f
                if (clearGrav && (smallDrop || !hasLin)) {
                    pendingRukuCandidate = true
                    pendingRukuGravDeg = gravDeg
                    pendingRukuDropM = deltaH
                    pendingRukuStartMs = seg.moveStartMs[moveIdx]
                    lowPhaseRukuSeen = true
                    lowPhaseRukuConf = scoreRuku(gravDeg, deltaH, gravDeg, -deltaH)
                    decision.event = MotionPatternEvent.RUKU_SEEN
                    decision.confidence = lowPhaseRukuConf
                    decision.hadRuku = true
                    decision.rukuConf = lowPhaseRukuConf
                    return decision
                }
            } else if (pendingRukuCandidate) {
                // Return to standing after bow -> confirm Ruku and return UI/state phase to QIYAM (I'tidal)
                val roseBack = (hasLin && deltaH >= 0.04f) || gravFromStandDeg < pendingRukuGravDeg * 0.55f
                if (roseBack && relHFromStand >= -standReturnBandM * 1.4f) {
                    lowPhaseRukuSeen = true
                    lowPhaseRukuConf = scoreRuku(pendingRukuGravDeg, pendingRukuDropM, gravDeg, deltaH)
                    pendingRukuCandidate = false
                    setStandingReference(gx, gy, gz, h)
                    seg.resetHeightToStanding()
                    standHeightM = 0f
                    decision.event = MotionPatternEvent.STANDING_CONFIRMED
                    decision.confidence = lowPhaseRukuConf
                    decision.hadRuku = true
                    decision.rukuConf = lowPhaseRukuConf
                    return decision
                }
                // Or dropped directly from bow into Sajda (no I'tidal pause) — continue into low phase!
                pendingRukuCandidate = false
            }

            // 1c. Enter LOW_PHASE on clear descent from standing
            val clearDescent = (hasLin && (deltaH <= -descentFloorM || relHFromStand <= -descentFloorM)) ||
                (!hasLin && gravFromStandDeg >= config.mfMinGravChangeFloorDeg * 2.0f)
            if (clearDescent) {
                inLowPhase = true
                lowPhaseStartMs = seg.moveStartMs[moveIdx]
                lowPhaseRakatEmitted = false
                lowPhaseHadSlip = isSlip
                lowPhaseRealMoves = 1
                lowPhaseMoveDurSum = moveDurMs
                matchedA2Active = false
                lpCount = 0
                surfacedPhaseStage = 1
                appendLowPhaseHold(gx, gy, gz, h, hDurMs, hStartMs, hEndMs, isTP, isSlip)
                decision.event = MotionPatternEvent.LOW_PHASE_ENTERED
                decision.lowPhaseStartMs = lowPhaseStartMs
                return decision
            }

            // Otherwise remain standing (refresh reference gently if quiet & level)
            if (abs(relHFromStand) < standReturnBandM) {
                setStandingReference(gx, gy, gz, h)
            }
            return decision
        }

        // 2. Inside active LOW_PHASE
        lowPhaseRealMoves += 1
        lowPhaseMoveDurSum += moveDurMs
        if (isSlip) lowPhaseHadSlip = true

        // 2a. Check if this MOVE is a clear return UP to STANDING (ends the low phase!)
        // Height return + hold = standing. Tilt adds confidence (never required); tilt-only without
        // height is NOT standing (Jalsa is upright in chest & back-pocket modes while ~0.4-0.5 m low!).
        val strongRise = hasLin && deltaH >= descentFloorM * 0.72f
        val nearStandingHeight = !hasLin || relHFromStand >= -standReturnBandM
        val postRakatReturnRise = lowPhaseRakatEmitted && hasLin && deltaH >= config.mfMinVertMoveFloorM && nearStandingHeight
        val standTiltTol = bodyModel.standingTiltTolDeg.coerceIn(config.mfStandTiltMinTolDeg, config.mfStandTiltMaxTolDeg)
        val standMatchHeight = hasLin && nearStandingHeight && (strongRise || postRakatReturnRise)
        val standMatchTilt = gravFromStandDeg <= standTiltTol
        val returnedToStanding = standMatchHeight || (!hasLin && standMatchTilt && gravDeg >= config.mfMinGravChangeFloorDeg)
        decision.standMatchHeight = standMatchHeight
        decision.standMatchTilt = standMatchTilt

        if (returnedToStanding) {
            // Update learned standing tilt tolerance only when height actually confirmed standing
            if (standMatchHeight) {
                bodyModel.recordStandingTiltDiff(gravFromStandDeg, config.mfStandTiltMinTolDeg, config.mfStandTiltMaxTolDeg)
            }
            // If we were inside a matched A2 (Sajda 2) and stood straight up -> emit rakat RIGHT NOW!
            if (matchedA2Active && !lowPhaseRakatEmitted) {
                finalizeMatchedPattern(mode, nowMs)
                if (!standMatchTilt) {
                    decision.confidence = (decision.confidence * 0.90f).coerceIn(0f, 1f)
                }
                decision.returnedToStanding = true
                closeLowPhase(gx, gy, gz, h, seg)
                return decision
            }
            // Try matching one last time in case A2 just closed before rising
            if (!lowPhaseRakatEmitted && tryMatchABA2(mode, isLeavingA2 = true)) {
                finalizeMatchedPattern(mode, nowMs)
                decision.returnedToStanding = true
                closeLowPhase(gx, gy, gz, h, seg)
                return decision
            }
            // Did not match A -> B -> A2 before standing up!
            if (!lowPhaseRakatEmitted) {
                if (lpCount == 1) {
                    // Single Sajda followed by standing (e.g. Sajda of recitation) -> 0 rakats
                    decision.event = MotionPatternEvent.SINGLE_SAJDA_ABORT
                    decision.hadRuku = lowPhaseRukuSeen
                } else if (lowPhaseRealMoves >= 2 && lpCount >= 2) {
                    // Distinguish ambiguous/flat Jalsa from slip/low-score — never silent!
                    val jalsaNotClear = isJalsaIndistinct()
                    decision.event = MotionPatternEvent.LOW_PHASE_ENDED_UNCERTAIN
                    decision.uncertainReasonBits = when {
                        lowPhaseHadSlip -> UncertainRakatReason.CONTAMINATED
                        jalsaNotClear -> UncertainRakatReason.JALSA_NOT_CLEAR
                        else -> UncertainRakatReason.LOW_SCORE
                    }
                    decision.confidence = 0.42f
                }
            }
            closeLowPhase(gx, gy, gz, h, seg)
            return decision
        }

        // 2b. Not returning to standing: handle pure loose-pocket slip inside low phase
        if (isSlip && (!hasLin || abs(deltaH) < 0.04f)) {
            lowPhaseHadSlip = true
            // Refresh phone reference inside the current hold without clearing rakat or learned body model!
            if (lpCount > 0 && !matchedA2Active) {
                val last = lpCount - 1
                lpGx[last] = gx; lpGy[last] = gy; lpGz[last] = gz
                lpSlipBefore[last] = true
            }
            decision.event = MotionPatternEvent.SLIP_RECOVERED
            return decision
        }

        // 2c. If we were inside a matched A2 (Sajda 2) and just LEFT it into Tashahhud/sitting -> count RIGHT NOW!
        if (matchedA2Active && !lowPhaseRakatEmitted) {
            finalizeMatchedPattern(mode, nowMs)
            // Keep low phase open (Tashahhud / possible Sajda Sahw inside same low phase won't double-count!)
            matchedA2Active = false
            appendLowPhaseHold(gx, gy, gz, h, hDurMs, hStartMs, hEndMs, isTP, isSlip)
            return decision
        }

        // 2d. Append new hold inside the low phase and check for A -> B -> A2
        appendLowPhaseHold(gx, gy, gz, h, hDurMs, hStartMs, hEndMs, isTP, isSlip)

        if (lowPhaseRakatEmitted) {
            // Already emitted 1 rakat in this low phase -> emit once per distinct extra A->B->A2 pair
            // and advance lowPhaseSahwStartIdx so PrayerStateMachine can classify it as
            // STAND_UP_NOT_OBSERVED (when completedRakats < targetRakats) or SAJDA_SAHW_DETECTED.
            if ((lpCount - lowPhaseSahwStartIdx) >= 3 && tryMatchABA2(mode, isLeavingA2 = false, minStartIdx = lowPhaseSahwStartIdx)) {
                lowPhaseSahwStartIdx = lpCount
                decision.event = MotionPatternEvent.SAJDA_SAHW_IN_LOW_PHASE
            }
            return decision
        }

        // Update UI intermediate stages (non-binding hints; real decision happens when leaving A2)
        if (lpCount == 1 && surfacedPhaseStage < 1) {
            surfacedPhaseStage = 1
            decision.event = MotionPatternEvent.SAJDA_1_ENTERED
        } else if (lpCount >= 2 && !matchedA2Active) {
            if (tryMatchABA2(mode, isLeavingA2 = false)) {
                matchedA2Active = true
                surfacedPhaseStage = 3
                decision.event = MotionPatternEvent.SAJDA_2_ENTERED
            } else if (surfacedPhaseStage < 2) {
                // Check if latest hold differs meaningfully from the first hold -> B (Jalsa)
                val diffDeg = HoldMoveSegmenter.angleBetweenUnitDeg(lpGx[0], lpGy[0], lpGz[0], gx, gy, gz)
                val diffH = abs(h - lpH[0])
                if (diffDeg >= config.mfMinGravChangeFloorDeg || diffH >= config.mfMinVertMoveFloorM) {
                    surfacedPhaseStage = 2
                    decision.event = MotionPatternEvent.JALSA_ENTERED
                }
            }
        }
        return decision
    }

    /**
     * Searches inside the active low-phase holds for `A -> B -> A2` where:
     * - `A` and `A2` resemble each other in gravity direction AND relative height.
     * - `B` differs clearly from BOTH `A` and `A2` (NO fixed direction assumed for trouser mode!).
     * - In **chest mode**, `B` MUST be higher than both `A` and `A2` (chest rises from Sajda to Jalsa).
     * - Extra holds before/between/after (kneeling pause, shifting) are naturally skipped.
     */
    private fun tryMatchABA2(mode: TrackingMode, isLeavingA2: Boolean, minStartIdx: Int = 0): Boolean {
        if (lpCount - minStartIdx < 3) return false
        val isChest = mode == TrackingMode.POCKET_CHEST
        val a2Idx = lpCount - 1
        val minDiffDeg = if (bodyModel.hasHistory) {
            maxOf(config.mfMinGravChangeFloorDeg, bodyModel.sajdaJalsaGravDeg * 0.42f)
        } else {
            config.mfMinGravChangeFloorDeg
        }
        val minDiffH = config.mfMinVertMoveFloorM
        val maxA2DiffDeg = if (lowPhaseHadSlip) 55f else maxOf(28f, bodyModel.sajdaSimGravDeg * 2.5f + 16f)
        val maxA2DiffH = 0.28f

        var bestScore = -1f
        var bestA = -1
        var bestB = -1

        for (a in minStartIdx until a2Idx - 1) {
            for (b in a + 1 until a2Idx) {
                val aToAGrav = HoldMoveSegmenter.angleBetweenUnitDeg(
                    lpGx[a], lpGy[a], lpGz[a],
                    lpGx[a2Idx], lpGy[a2Idx], lpGz[a2Idx],
                )
                val aToAH = abs(lpH[a] - lpH[a2Idx])

                val abGrav = HoldMoveSegmenter.angleBetweenUnitDeg(
                    lpGx[a], lpGy[a], lpGz[a],
                    lpGx[b], lpGy[b], lpGz[b],
                )
                val ba2Grav = HoldMoveSegmenter.angleBetweenUnitDeg(
                    lpGx[b], lpGy[b], lpGz[b],
                    lpGx[a2Idx], lpGy[a2Idx], lpGz[a2Idx],
                )
                val abSignedH = lpH[b] - lpH[a]
                val ba2SignedH = lpH[a2Idx] - lpH[b]
                val abAbsH = abs(abSignedH)
                val ba2AbsH = abs(ba2SignedH)

                // In chest mode, the chest rises clearly from A -> B and falls from B -> A2
                // (Skip strict height-direction veto only when height is degraded raw-accel-only without gyro/gravity.)
                if (isChest && !currentAccelOnlyHeightDegraded && (abSignedH < minDiffH || ba2SignedH > -minDiffH)) {
                    continue
                }

                // Compute independent signals (1..4 decide, 5 only adds confidence!)
                val s1Vert = when {
                    abAbsH >= minDiffH * 1.4f && ba2AbsH >= minDiffH * 1.4f -> 1.0f
                    abAbsH >= minDiffH && ba2AbsH >= minDiffH -> 0.80f
                    maxOf(abAbsH, ba2AbsH) >= minDiffH -> 0.45f
                    else -> 0.0f
                }
                val s2Grav = when {
                    abGrav >= minDiffDeg * 1.3f && ba2Grav >= minDiffDeg * 1.3f -> 1.0f
                    abGrav >= minDiffDeg && ba2Grav >= minDiffDeg -> 0.82f
                    lowPhaseHadSlip && maxOf(abGrav, ba2Grav) >= minDiffDeg -> 0.45f
                    else -> 0.0f
                }
                val s3MotionStill = if (lpDurMs[a] >= config.mfMinHoldMs || lpIsTP[a]) 1.0f else 0.7f
                val s4HoldPattern = when {
                    aToAGrav <= maxA2DiffDeg * 0.65f && aToAH <= maxA2DiffH * 0.7f &&
                        abGrav >= minDiffDeg && ba2Grav >= minDiffDeg -> 1.0f
                    aToAGrav <= maxA2DiffDeg && aToAH <= maxA2DiffH &&
                        (abGrav >= minDiffDeg * 0.85f || ba2Grav >= minDiffDeg * 0.85f) -> 0.72f
                    lowPhaseHadSlip && aToAH <= maxA2DiffH &&
                        (abAbsH >= minDiffH || ba2AbsH >= minDiffH) -> 0.55f
                    else -> 0.0f
                }

                // Step 10 angle-free relative geometry check inside a LOW_PHASE:
                // When |h(B)-h(A)| is below the integrator noise floor, distinguish real Sajda<->Jalsa
                // (back-pocket B swinging toward standing, or front-pocket B swinging >= 0.65x A's angle from
                // standing) from tiny fidgets (16 deg) and chair leg-cross (85->55 deg, 0.35x of 85 deg).
                val hasVerticalSep = abAbsH >= minDiffH && ba2AbsH >= minDiffH
                val aGravFromStand = HoldMoveSegmenter.angleBetweenUnitDeg(
                    standGx, standGy, standGz,
                    lpGx[a], lpGy[a], lpGz[a],
                )
                val bGravFromStand = HoldMoveSegmenter.angleBetweenUnitDeg(
                    standGx, standGy, standGz,
                    lpGx[b], lpGy[b], lpGz[b],
                )
                val bCloserToStandThanA = bGravFromStand < abGrav && bGravFromStand < ba2Grav
                val largeRelativeSwing = minOf(abGrav, ba2Grav) >= aGravFromStand * 0.60f &&
                    minOf(abGrav, ba2Grav) >= minDiffDeg * 1.5f
                val geomOk = isChest || hasVerticalSep || bCloserToStandThanA || largeRelativeSwing || lowPhaseHadSlip
                if (!geomOk) continue

                val agreeingCount = (if (s1Vert >= 0.60f) 1 else 0) +
                    (if (s2Grav >= 0.60f) 1 else 0) +
                    (if (s4HoldPattern >= 0.60f) 1 else 0)
                if (agreeingCount < 2 && !lowPhaseHadSlip) continue
                if (lowPhaseHadSlip && agreeingCount < 1) continue

                val total = 0.25f * s1Vert + 0.30f * s2Grav + 0.15f * s3MotionStill + 0.30f * s4HoldPattern
                if (total > bestScore) {
                    bestScore = total
                    bestA = a
                    bestB = b
                }
            }
        }

        if (bestA >= 0 && bestB >= 0) {
            matchedAIdx = bestA
            matchedBIdx = bestB
            matchedA2Idx = a2Idx
            return true
        }
        return false
    }

    private fun finalizeMatchedPattern(mode: TrackingMode, nowMs: Long) {
        val a = matchedAIdx
        val b = matchedBIdx
        val a2 = matchedA2Idx
        if (a < 0 || b < 0 || a2 < 0) return

        val abGrav = HoldMoveSegmenter.angleBetweenUnitDeg(lpGx[a], lpGy[a], lpGz[a], lpGx[b], lpGy[b], lpGz[b])
        val ba2Grav = HoldMoveSegmenter.angleBetweenUnitDeg(lpGx[b], lpGy[b], lpGz[b], lpGx[a2], lpGy[a2], lpGz[a2])
        val aToAGrav = HoldMoveSegmenter.angleBetweenUnitDeg(lpGx[a], lpGy[a], lpGz[a], lpGx[a2], lpGy[a2], lpGz[a2])
        val abSignedH = lpH[b] - lpH[a]
        val abAbsH = abs(abSignedH)
        val ba2AbsH = abs(lpH[a2] - lpH[b])
        val aToAH = abs(lpH[a] - lpH[a2])

        val minDiffDeg = if (bodyModel.hasHistory) {
            maxOf(config.mfMinGravChangeFloorDeg, bodyModel.sajdaJalsaGravDeg * 0.42f)
        } else {
            config.mfMinGravChangeFloorDeg
        }
        val minDiffH = config.mfMinVertMoveFloorM

        val s1 = ((minOf(abAbsH, ba2AbsH) / (minDiffH * 1.4f)).coerceIn(0f, 1f))
        val s2 = ((minOf(abGrav, ba2Grav) / (minDiffDeg * 1.4f)).coerceIn(0f, 1f))
        val s3 = if (!lpIsTP[a] && !lpIsTP[a2]) 1.0f else 0.85f
        val s4 = ((1f - (aToAGrav / 45f)).coerceIn(0f, 1f) * 0.6f + (1f - (aToAH / 0.35f)).coerceIn(0f, 1f) * 0.4f)
            .coerceIn(0f, 1f)

        // Signal 5: optional learned/calibrated angle prior (BONUS ONLY — never blocks!)
        val s5 = computeOptionalAngleBonus(mode, abGrav)

        val coreScore = (0.24f * s1 + 0.30f * s2 + 0.16f * s3 + 0.30f * s4).coerceIn(0f, 1f)
        // Bounded barometer bonus (never blocks/counts alone) + optional angle prior bonus
        val baroAdj = decision.baroBonus.coerceIn(-config.baroConfidenceBonus, config.baroConfidenceBonus)
        val finalConf = (coreScore * 0.90f + s5 * 0.10f + baroAdj).coerceIn(0f, 1f)

        decision.s1Vert = s1
        decision.s2Grav = s2
        decision.s3MotionStill = s3
        decision.s4HoldPattern = s4
        decision.s5AnglePrior = s5
        decision.confidence = finalConf
        decision.descentMagM = abs(standHeightM - 0.5f * (lpH[a] + lpH[a2]))
        decision.sjGravChangeDeg = 0.5f * (abGrav + ba2Grav)
        decision.sjSignedDeltaHM = abSignedH
        decision.s12GravDiffDeg = aToAGrav
        decision.sajda1DurMs = lpDurMs[a]
        decision.jalsaDurMs = lpDurMs[b]
        decision.sajda2DurMs = lpDurMs[a2]
        decision.moveDurMs = if (lowPhaseRealMoves > 0) lowPhaseMoveDurSum / lowPhaseRealMoves else 0L
        decision.slipInCycle = lowPhaseHadSlip
        decision.hadRuku = lowPhaseRukuSeen
        decision.rukuConf = lowPhaseRukuConf
        decision.lowPhaseStartMs = lowPhaseStartMs

        val hasVerticalSep = abAbsH >= minDiffH && ba2AbsH >= minDiffH
        val aGravFromStand = HoldMoveSegmenter.angleBetweenUnitDeg(
            standGx, standGy, standGz,
            lpGx[a], lpGy[a], lpGz[a],
        )
        val bGravFromStand = HoldMoveSegmenter.angleBetweenUnitDeg(
            standGx, standGy, standGz,
            lpGx[b], lpGy[b], lpGz[b],
        )
        val bCloserToStandThanA = bGravFromStand < abGrav && bGravFromStand < ba2Grav
        val largeRelativeSwing = minOf(abGrav, ba2Grav) >= aGravFromStand * 0.60f &&
            minOf(abGrav, ba2Grav) >= minDiffDeg * 1.5f
        val geomOk = hasVerticalSep || bCloserToStandThanA || largeRelativeSwing

        val agreeing = (if (s1 >= 0.55f) 1 else 0) +
            (if (s2 >= 0.55f) 1 else 0) +
            (if (s4 >= 0.55f) 1 else 0)

        val strongMatch = !lowPhaseHadSlip &&
            agreeing >= 2 &&
            geomOk &&
            finalConf >= config.rakatScoreCount
        if (strongMatch) {
            decision.event = MotionPatternEvent.PATTERN_COMPLETE_COUNT
        } else {
            decision.event = MotionPatternEvent.PATTERN_COMPLETE_UNCERTAIN
            decision.uncertainReasonBits = if (lowPhaseHadSlip) {
                UncertainRakatReason.CONTAMINATED
            } else {
                UncertainRakatReason.LOW_SCORE
            }
        }
        lowPhaseRakatEmitted = true
        lowPhaseSahwStartIdx = lpCount
    }

    /** Returns true when no hold inside the low phase differed meaningfully from the first hold in gravity or height. */
    private fun isJalsaIndistinct(): Boolean {
        if (lpCount < 2) return false
        val minDiffDeg = if (bodyModel.hasHistory) {
            maxOf(config.mfMinGravChangeFloorDeg, bodyModel.sajdaJalsaGravDeg * 0.42f)
        } else {
            config.mfMinGravChangeFloorDeg
        }
        val minDiffH = config.mfMinVertMoveFloorM
        var maxG = 0f
        var maxH = 0f
        for (i in 1 until lpCount) {
            val g = HoldMoveSegmenter.angleBetweenUnitDeg(lpGx[0], lpGy[0], lpGz[0], lpGx[i], lpGy[i], lpGz[i])
            val h = abs(lpH[i] - lpH[0])
            if (g > maxG) maxG = g
            if (h > maxH) maxH = h
        }
        return maxG < minDiffDeg && maxH < minDiffH
    }

    private fun computeOptionalAngleBonus(mode: TrackingMode, observedSjGravDeg: Float): Float {
        if (bodyModel.hasHistory && bodyModel.sajdaJalsaGravDeg > 5f) {
            val diff = abs(observedSjGravDeg - bodyModel.sajdaJalsaGravDeg)
            return (1f - diff / 45f).coerceIn(0f, 1f)
        }
        if (hasAnglePrior) {
            val expectedDelta = abs(priorJalsaDeg - priorSajdaDeg)
            if (expectedDelta > 5f) {
                val diff = abs(observedSjGravDeg - expectedDelta)
                return (1f - diff / 45f).coerceIn(0f, 1f)
            }
        }
        return 0.5f // Neutral bonus when no prior exists (never penalizes!)
    }

    private fun scoreRuku(downGravDeg: Float, downDeltaH: Float, upGravDeg: Float, upDeltaH: Float): Float {
        val gScore = ((0.5f * (downGravDeg + upGravDeg)) / 45f).coerceIn(0.4f, 1.0f)
        val hScore = if (downDeltaH < -0.04f && upDeltaH > 0.04f) 1.0f else 0.7f
        return (0.6f * gScore + 0.4f * hScore).coerceIn(0.5f, 1.0f)
    }

    private fun appendLowPhaseHold(
        gx: Float, gy: Float, gz: Float, h: Float,
        durMs: Long, startMs: Long, endMs: Long,
        isTP: Boolean, slipBefore: Boolean,
    ) {
        val idx = if (lpCount < MAX_LP_HOLDS) {
            lpCount++
        } else {
            // Keep first hold (Sajda 1 candidate) and shift tail so extra shifts never overflow
            for (i in 1 until MAX_LP_HOLDS - 1) {
                lpGx[i] = lpGx[i + 1]; lpGy[i] = lpGy[i + 1]; lpGz[i] = lpGz[i + 1]
                lpH[i] = lpH[i + 1]; lpDurMs[i] = lpDurMs[i + 1]
                lpStartMs[i] = lpStartMs[i + 1]; lpEndMs[i] = lpEndMs[i + 1]
                lpIsTP[i] = lpIsTP[i + 1]; lpSlipBefore[i] = lpSlipBefore[i + 1]
            }
            MAX_LP_HOLDS - 1
        }
        lpGx[idx] = gx; lpGy[idx] = gy; lpGz[idx] = gz
        lpH[idx] = h; lpDurMs[idx] = durMs
        lpStartMs[idx] = startMs; lpEndMs[idx] = endMs
        lpIsTP[idx] = isTP; lpSlipBefore[idx] = slipBefore
    }

    private fun closeLowPhase(gx: Float, gy: Float, gz: Float, h: Float, seg: HoldMoveSegmenter) {
        inLowPhase = false
        lowPhaseStartMs = Long.MIN_VALUE
        lowPhaseRakatEmitted = false
        lowPhaseSahwStartIdx = 0
        lowPhaseHadSlip = false
        lowPhaseRealMoves = 0
        lowPhaseMoveDurSum = 0L
        lowPhaseRukuSeen = false
        lowPhaseRukuConf = 0f
        pendingRukuCandidate = false
        lpCount = 0
        matchedA2Active = false
        matchedAIdx = -1; matchedBIdx = -1; matchedA2Idx = -1
        surfacedPhaseStage = 0
        setStandingReference(gx, gy, gz, 0f)
        seg.resetHeightToStanding()
    }

    /** Discards any in-progress low-phase/Ruku state on a sensor gap without altering standing ref. */
    fun onSensorGap() {
        inLowPhase = false
        lowPhaseStartMs = Long.MIN_VALUE
        lowPhaseRakatEmitted = false
        lowPhaseSahwStartIdx = 0
        lowPhaseHadSlip = false
        lowPhaseRealMoves = 0
        lowPhaseMoveDurSum = 0L
        lowPhaseRukuSeen = false
        lowPhaseRukuConf = 0f
        pendingRukuCandidate = false
        lpCount = 0
        matchedA2Active = false
        matchedAIdx = -1; matchedBIdx = -1; matchedA2Idx = -1
        surfacedPhaseStage = 0
        decision.clear()
    }

    fun reset() {
        hasStandingRef = false
        standGx = 0f; standGy = 1f; standGz = 0f; standHeightM = 0f
        inLowPhase = false
        lowPhaseStartMs = Long.MIN_VALUE
        lowPhaseRakatEmitted = false
        lowPhaseSahwStartIdx = 0
        lowPhaseHadSlip = false
        lowPhaseRealMoves = 0
        lowPhaseMoveDurSum = 0L
        lowPhaseRukuSeen = false
        lowPhaseRukuConf = 0f
        pendingRukuCandidate = false
        lpCount = 0
        matchedA2Active = false
        matchedAIdx = -1; matchedBIdx = -1; matchedA2Idx = -1
        surfacedPhaseStage = 0
        decision.clear()
    }

    companion object {
        const val MAX_LP_HOLDS: Int = 32
    }
}
