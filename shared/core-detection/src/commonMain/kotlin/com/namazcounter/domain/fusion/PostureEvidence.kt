package com.namazcounter.domain.fusion

import com.namazcounter.domain.TrackingMode
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Bitmask describing which salah postures a [TrackingMode] can genuinely observe (never invent).
 */
object PostureObservedMask {
    const val NONE: Int = 0
    const val QIYAM: Int = 1 shl 0
    const val RUKU: Int = 1 shl 1
    const val SAJDA: Int = 1 shl 2
    const val JALSA: Int = 1 shl 3
    const val ALL: Int = QIYAM or RUKU or SAJDA or JALSA

    fun canObserveQiyam(mask: Int): Boolean = (mask and QIYAM) != 0
    fun canObserveRuku(mask: Int): Boolean = (mask and RUKU) != 0
    fun canObserveSajda(mask: Int): Boolean = (mask and SAJDA) != 0
    fun canObserveJalsa(mask: Int): Boolean = (mask and JALSA) != 0
}

/** Bitmask diagnostic flags populated on [PostureBelief.reasonBits]. */
object EvidenceReason {
    const val NONE: Int = 0
    const val MISSING_GYRO: Int = 1 shl 0
    const val MISSING_ROTVEC: Int = 1 shl 1
    const val LOW_ORIENTATION_QUALITY: Int = 1 shl 2
    const val MAT_PROXIMITY_NEAR: Int = 1 shl 3
    const val MAT_OPTICAL_SHADOW: Int = 1 shl 4
    const val MAT_FLOOR_IMPULSE: Int = 1 shl 5
    const val MAT_LIGHT_SWITCH_REJECTED: Int = 1 shl 6
    const val CHEST_HEIGHT_DISAMBIGUATED: Int = 1 shl 7
    const val TROUSER_RUKU_LOW_OBS: Int = 1 shl 8
    const val CAMERA_WORLD_LANDMARKS: Int = 1 shl 9
    const val CAMERA_LOWER_OCCLUDED: Int = 1 shl 10
    const val CAMERA_UPPER_ONLY: Int = 1 shl 11
    const val MAT_PHONE_COVERED: Int = 1 shl 12
}

/**
 * Normalized posture probability distribution produced per frame by [PostureEvidenceEvaluator]
 * (or camera evidence model).
 *
 * Units: probabilities and [confidence] are dimensionless in `[0, 1]` summing to `~1.0`.
 * Frame: body/world fused semantic posture belief.
 *
 * Reusable mutable struct to stay allocation-free on the hot path.
 */
class PostureBelief {
    var pQiyam: Float = 0f
    var pRuku: Float = 0f
    var pSajda: Float = 0f
    var pJalsa: Float = 0f
    var pTransition: Float = 0f
    var pUnknown: Float = 1f
    var observedMask: Int = PostureObservedMask.NONE
    var confidence: Float = 0f
    var reasonBits: Int = EvidenceReason.NONE

    // Prayer-mat auxiliary recovery flags observed directly from hardware (never inferred from counts)
    var matSajdaNearActive: Boolean = false
    var matLuxRecovered: Boolean = false
    var matProximityFar: Boolean = false
    var matFloorCorroborated: Boolean = false
    var matPhoneCovered: Boolean = false

    fun copyFrom(other: PostureBelief) {
        pQiyam = other.pQiyam
        pRuku = other.pRuku
        pSajda = other.pSajda
        pJalsa = other.pJalsa
        pTransition = other.pTransition
        pUnknown = other.pUnknown
        observedMask = other.observedMask
        confidence = other.confidence
        reasonBits = other.reasonBits
        matSajdaNearActive = other.matSajdaNearActive
        matLuxRecovered = other.matLuxRecovered
        matProximityFar = other.matProximityFar
        matFloorCorroborated = other.matFloorCorroborated
        matPhoneCovered = other.matPhoneCovered
    }

    fun reset() {
        pQiyam = 0f; pRuku = 0f; pSajda = 0f; pJalsa = 0f
        pTransition = 0f; pUnknown = 1f
        observedMask = PostureObservedMask.NONE
        confidence = 0f
        reasonBits = EvidenceReason.NONE
        matSajdaNearActive = false
        matLuxRecovered = false
        matProximityFar = false
        matFloorCorroborated = false
        matPhoneCovered = false
    }
}

/**
 * Computes per-mode Gaussian posture likelihoods (`POCKET_CHEST`, `POCKET_TROUSER`, `PRAYER_MAT`)
 * from calibrated anchors, body-segment angles, vertical kinematics, and environmental cues.
 *
 * Strictly honors physical observability:
 * - `POCKET_CHEST` observes all 4 postures (`QIYAM`, `RUKU`, `SAJDA`, `JALSA`) using flexion + height + path context.
 * - `POCKET_TROUSER` observes `QIYAM`, `SAJDA`, `JALSA` directly; `RUKU` is low-observability (requires 10-30 deg still >= 600 ms at h ~ 0 and never gates counting).
 * - `PRAYER_MAT` observes ONLY `SAJDA` (proximity near OR calibrated shadow hysteresis + flat & still + optional floor impulse boost) and NEVER invents `QIYAM`/`JALSA` from counts.
 *
 * Units: angles in `deg`, heights in `m`, lux in `lux`, acceleration in `m/s²`, time in `ms`.
 * Frame: body-segment angles + world Z height + device optical/proximity sensors.
 *
 * Zero heap allocations on the hot `evaluate(...)` path.
 */
class PostureEvidenceEvaluator(
    private val config: FusionConfig = FusionConfig.DEFAULT,
) {
    /** Reusable output belief updated in-place by [evaluate]. */
    val belief: PostureBelief = PostureBelief()

    // Trouser low-observability Ruku hold accumulator
    private var trouserRukuHoldMs: Long = 0L

    // Prayer mat optical shadow hysteresis & floor impulse tracking
    private var matShadowActive: Boolean = false
    private var matShadowConfirmedByImpulse: Boolean = false
    private var matProxActive: Boolean = false
    private var matProxOnsetMs: Long = Long.MIN_VALUE
    private var matProxConfirmedByImpulse: Boolean = false
    private var lastFloorImpulseMs: Long = Long.MIN_VALUE
    private var prevMatLux: Float = -1f
    private var matStepDropSuspected: Boolean = false
    private var matProxHoldMs: Long = 0L
    private var matDeepDarkHoldMs: Long = 0L
    private var matPhoneCoveredLatched: Boolean = false
    private var prevTimestampMs: Long = Long.MIN_VALUE
    private var matNoiseFloorMps2: Float = 0.03f
    private var matLiveRoomLux: Float = 0f
    private var matLiveRoomLuxSamples: Int = 0

    /**
     * Evaluates posture evidence for one uniform-rate [FusedFrame].
     *
     * @param comingFromSajda true when the state machine is currently in `SAJDA_1`, `JALSA`, `SAJDA_2`,
     *   or `TASHAHHUD` — used ONLY as a tie-breaking prior between upright `JALSA` and `QIYAM` in chest
     *   mode when vertical kinematics indicates the worshipper has not stood back up to standing height.
     */
    fun evaluate(
        mode: TrackingMode,
        frame: FusedFrame,
        angles: BodyAngles,
        kinematics: VerticalKinematicsState,
        anchors: OnlineAnchorAdapter,
        comingFromSajda: Boolean = false,
        matCoverTimeoutMs: Long = config.matCoverMinMs,
    ): PostureBelief {
        val dtMs = if (prevTimestampMs != Long.MIN_VALUE && frame.timestampMs > prevTimestampMs) {
            (frame.timestampMs - prevTimestampMs).coerceIn(1L, 250L)
        } else {
            config.frameStepMs
        }
        prevTimestampMs = frame.timestampMs

        when (mode) {
            TrackingMode.POCKET_CHEST -> evaluateChest(frame, angles, kinematics, anchors, comingFromSajda)
            TrackingMode.POCKET_TROUSER -> evaluateTrouser(frame, angles, kinematics, anchors, dtMs)
            TrackingMode.PRAYER_MAT -> evaluatePrayerMat(frame, kinematics, anchors, dtMs, matCoverTimeoutMs)
            TrackingMode.CAMERA -> {
                belief.reset()
                belief.observedMask = PostureObservedMask.ALL
            }
        }
        return belief
    }

    private fun evaluateChest(
        frame: FusedFrame,
        angles: BodyAngles,
        kinematics: VerticalKinematicsState,
        anchors: OnlineAnchorAdapter,
        comingFromSajda: Boolean,
    ) {
        var reasons = collectSensorReasons(frame, angles)
        val healthW = computeMotionHealthWeight(frame, angles)
        val flex = angles.flexionDeg
        val h = kinematics.heightRelQiyamM
        val hSigma = anchors.heightSigmaM.coerceAtLeast(0.18f)

        // Missing linear accel => skip height feature (do not zero!)
        val useHeight = frame.hasLinearAccel

        // Bounded additive log-likelihood per posture (prevents any single wrong sensor from vetoing all others)
        var llQiyam = boundedLogGaussian(flex, anchors.qiyamFlexDeg, anchors.qiyamFlexSigmaDeg)
        var llRuku = boundedLogGaussian(flex, anchors.rukuFlexDeg, anchors.rukuFlexSigmaDeg)
        var llSajda = boundedLogGaussian(flex, anchors.sajdaFlexDeg, anchors.sajdaFlexSigmaDeg)
        var llJalsa = boundedLogGaussian(flex, anchors.jalsaFlexDeg, anchors.jalsaFlexSigmaDeg)

        if (useHeight) {
            llQiyam += boundedLogGaussian(h, anchors.qiyamHeightM, hSigma)
            llRuku += boundedLogGaussian(h, anchors.rukuHeightM, hSigma * 1.25f)
            llSajda += boundedLogGaussian(h, anchors.sajdaHeightM, hSigma * 1.35f)
            llJalsa += boundedLogGaussian(h, anchors.jalsaHeightM, hSigma)
            reasons = reasons or EvidenceReason.CHEST_HEIGHT_DISAMBIGUATED
        }
        var lQiyam = kotlin.math.exp(llQiyam)
        var lRuku = kotlin.math.exp(llRuku)
        var lSajda = kotlin.math.exp(llSajda)
        var lJalsa = kotlin.math.exp(llJalsa)

        // Disambiguate Jalsa vs Qiyam by height + path context:
        // Upright torso (flex < 35 deg) after Sajda stays Jalsa until standing height is actually recovered.
        if (comingFromSajda) {
            if (useHeight) {
                val stoodUpHeightOk = h >= -0.22f
                if (!stoodUpHeightOk) {
                    lQiyam *= 0.10f
                    lJalsa *= 1.35f
                } else if (h >= -0.18f) {
                    lJalsa *= 0.18f
                    lQiyam *= 1.25f
                }
            }
        } else {
            // Standing/before Sajda: upright at near-zero height is Qiyam, not Jalsa
            if (!useHeight || h >= -0.25f) {
                lJalsa *= 0.15f
            }
        }

        // Fast active angular motion => transition mass
        val movingFast = !kinematics.isStill && abs(angles.flexionRateDps) > 30f
        val lTransition = if (movingFast) 0.45f else 0.03f
        // Unknown mass absorbs out-of-distribution postures (e.g. sofa backward lean flex < -30 deg)
        val lUnknown = if (flex < -25f || flex > 170f) 0.85f else 0.04f

        normalizeIntoBelief(
            lQiyam = lQiyam,
            lRuku = lRuku,
            lSajda = lSajda,
            lJalsa = lJalsa,
            lTransition = lTransition,
            lUnknown = lUnknown,
            observedMask = PostureObservedMask.ALL,
            healthWeight = healthW,
            reasons = reasons,
        )
    }

    private fun evaluateTrouser(
        frame: FusedFrame,
        angles: BodyAngles,
        kinematics: VerticalKinematicsState,
        anchors: OnlineAnchorAdapter,
        dtMs: Long,
    ) {
        var reasons = collectSensorReasons(frame, angles)
        val healthW = computeMotionHealthWeight(frame, angles)
        val flex = angles.flexionDeg
        val h = kinematics.heightRelQiyamM
        val hSigma = (anchors.heightSigmaM * 1.15f).coerceAtLeast(0.20f)
        val useHeight = frame.hasLinearAccel

        // Bounded additive log-likelihood per posture (prevents single-signal veto)
        var llQiyam = boundedLogGaussian(flex, anchors.qiyamFlexDeg, anchors.qiyamFlexSigmaDeg)
        var llSajda = boundedLogGaussian(flex, anchors.sajdaFlexDeg, anchors.sajdaFlexSigmaDeg)
        var llJalsa = boundedLogGaussian(flex, anchors.jalsaFlexDeg, anchors.jalsaFlexSigmaDeg)

        if (useHeight) {
            llQiyam += boundedLogGaussian(h, anchors.qiyamHeightM, hSigma)
            llSajda += boundedLogGaussian(h, anchors.sajdaHeightM, hSigma * 1.3f)
            llJalsa += boundedLogGaussian(h, anchors.jalsaHeightM, hSigma * 1.3f)
        }
        val lQiyam = kotlin.math.exp(llQiyam)
        val lSajda = kotlin.math.exp(llSajda)
        val lJalsa = kotlin.math.exp(llJalsa)

        // Trouser Ruku is low-observability: only emit pRuku when flex is 10..30 deg, h ~ 0, and still >= 600 ms
        val inTrouserRukuBand = flex in 10f..30f && (!useHeight || abs(h) <= 0.22f) && kinematics.isStill
        if (inTrouserRukuBand) {
            trouserRukuHoldMs += dtMs
        } else {
            trouserRukuHoldMs = 0L
        }
        val rukuObserved = trouserRukuHoldMs >= config.trouserRukuMinHoldMs
        val lRuku = if (rukuObserved) {
            reasons = reasons or EvidenceReason.TROUSER_RUKU_LOW_OBS
            gaussian(flex, anchors.rukuFlexDeg, 10f) * (if (useHeight) gaussian(h, anchors.rukuHeightM, hSigma) else 1f) * 1.4f
        } else {
            0f
        }

        val movingFast = !kinematics.isStill && abs(angles.flexionRateDps) > 35f
        val lTransition = if (movingFast) 0.45f else 0.03f
        val lUnknown = if (flex < -20f || flex > 145f) 0.85f else 0.04f

        // Trouser mode observes Qiyam, Sajda, Jalsa; Ruku is optional low-observability (never gates counting)
        val obsMask = PostureObservedMask.QIYAM or PostureObservedMask.SAJDA or PostureObservedMask.JALSA
        normalizeIntoBelief(
            lQiyam = lQiyam,
            lRuku = lRuku,
            lSajda = lSajda,
            lJalsa = lJalsa,
            lTransition = lTransition,
            lUnknown = lUnknown,
            observedMask = obsMask,
            healthWeight = healthW,
            reasons = reasons,
        )
    }

    private fun evaluatePrayerMat(
        frame: FusedFrame,
        kinematics: VerticalKinematicsState,
        anchors: OnlineAnchorAdapter,
        dtMs: Long,
        matCoverTimeoutMs: Long,
    ) {
        val nowMs = frame.timestampMs
        var reasons = EvidenceReason.NONE

        // Track vertical floor impulse from knees/hands landing on the mat (above noise floor)
        val vibMag = if (frame.hasLinearAccel) {
            abs(frame.linDevZ)
        } else if (frame.hasAccel) {
            abs(sqrt(frame.ax * frame.ax + frame.ay * frame.ay + frame.az * frame.az) - config.gravityEarthMps2)
        } else {
            0f
        }
        val flatOk = !frame.hasGravity || frame.gz >= config.matFlatMinGravityZ
        val proxNear = frame.hasProximity && frame.proximityNear
        val proxFar = !frame.hasProximity || !frame.proximityNear

        // Learn ambient mat vibration noise floor live while calm & uncovered (never assumes one surface)
        if (flatOk && proxFar && vibMag < 0.14f) {
            matNoiseFloorMps2 = (matNoiseFloorMps2 * 0.985f + vibMag * 0.015f).coerceIn(0.01f, 0.12f)
        }
        val impulseFloor = maxOf(config.matFloorImpulseMin, matNoiseFloorMps2 * config.mfMatBumpNoiseMult)
        if (vibMag in impulseFloor..config.matFloorImpulseMax) {
            lastFloorImpulseMs = nowMs
        }
        val recentFloorImpulse = lastFloorImpulseMs != Long.MIN_VALUE &&
            (nowMs - lastFloorImpulseMs) in 0L..config.matFloorImpulseWindowMs
        if (recentFloorImpulse) {
            reasons = reasons or EvidenceReason.MAT_FLOOR_IMPULSE
        }

        // Learn uncovered roomLux live when flat, still, and proximity reads far (works in dim rooms too!).
        // While seeding the initial baseline (< 3 samples), accept uncovered flat+still readings >= 2 lux
        // even if they fall below the default anchors.roomLux (e.g. a 15 lux Fajr/Isha room < 40 * 0.38 = 15.2).
        val learningInitialRoomLux = matLiveRoomLuxSamples < 3
        if (frame.hasLight && flatOk && proxFar && kinematics.isStill && frame.lightLux >= 2f &&
            (learningInitialRoomLux || !matShadowActive)
        ) {
            if (matLiveRoomLuxSamples < 10) {
                matLiveRoomLux = if (matLiveRoomLuxSamples == 0) frame.lightLux else (matLiveRoomLux * 0.7f + frame.lightLux * 0.3f)
                matLiveRoomLuxSamples += 1
                if (matLiveRoomLuxSamples == 3) {
                    // Clear any premature shadow latched against the uncalibrated default roomLux
                    matShadowActive = false
                    matShadowConfirmedByImpulse = false
                    matStepDropSuspected = false
                }
            } else {
                matLiveRoomLux = (matLiveRoomLux * 0.992f + frame.lightLux * 0.008f).coerceAtLeast(3f)
            }
        }
        val roomLux = when {
            matLiveRoomLuxSamples >= 3 -> matLiveRoomLux.coerceAtLeast(4f)
            anchors.roomLux > 1f -> anchors.roomLux.coerceAtLeast(4f)
            else -> 4f
        }

        // Optical shadow hysteresis with room-light-switch rejection:
        // A wall light switch drops lux precipitously in a single step with prox far.
        if (frame.hasLight) {
            val lux = frame.lightLux
            val enterThresh = roomLux * config.matShadowEnter
            val exitThresh = roomLux * config.matShadowExit
            val singleStepDrop = prevMatLux > exitThresh && lux < (roomLux * 0.12f)
            if (singleStepDrop && !proxNear && !recentFloorImpulse) {
                matStepDropSuspected = true
            }
            if (lux >= exitThresh) {
                matShadowActive = false
                matShadowConfirmedByImpulse = false
                matStepDropSuspected = false
            } else {
                if (recentFloorImpulse && lux < enterThresh) {
                    // A genuine floor impulse right alongside a rapid lux drop disproves a wall light switch
                    // (head shadow often precedes the knee/forehead mat impact by 20-400 ms).
                    matStepDropSuspected = false
                    matShadowActive = true
                    matShadowConfirmedByImpulse = true
                } else if (!matShadowActive && lux < enterThresh) {
                    if (!matStepDropSuspected || proxNear) {
                        matShadowActive = true
                        if (recentFloorImpulse) {
                            matShadowConfirmedByImpulse = true
                        }
                    }
                }
            }
            prevMatLux = lux
        } else {
            matShadowActive = false
            matShadowConfirmedByImpulse = false
            matStepDropSuspected = false
        }

        val stillOk = kinematics.isStill || vibMag <= config.matFloorImpulseMax

        if (proxNear) reasons = reasons or EvidenceReason.MAT_PROXIMITY_NEAR
        if (matShadowActive) reasons = reasons or EvidenceReason.MAT_OPTICAL_SHADOW
        if (matStepDropSuspected && !proxNear) reasons = reasons or EvidenceReason.MAT_LIGHT_SWITCH_REJECTED

        val luxRecovered = !frame.hasLight || frame.lightLux >= roomLux * config.matLuxRecoveryRatio

        // Sustained object-cover guard: cloth/object covering the mat phone while flat & still
        // (> max(60 s, 5 * medianSajda) proximity near OR > 60 s deep dark < 5% room lux).
        val deepDark = frame.hasLight && frame.lightLux < roomLux * config.matCoverLuxRatio
        if (flatOk && stillOk && proxNear) {
            matProxHoldMs += dtMs
        } else {
            matProxHoldMs = 0L
        }
        if (flatOk && stillOk && deepDark) {
            matDeepDarkHoldMs += dtMs
        } else {
            matDeepDarkHoldMs = 0L
        }
        if (matProxHoldMs > matCoverTimeoutMs || matDeepDarkHoldMs > config.matCoverMinMs) {
            matPhoneCoveredLatched = true
        } else if (matPhoneCoveredLatched && proxFar && luxRecovered) {
            matPhoneCoveredLatched = false
        }
        if (matPhoneCoveredLatched) {
            reasons = reasons or EvidenceReason.MAT_PHONE_COVERED
            belief.pQiyam = 0f
            belief.pRuku = 0f
            belief.pJalsa = 0f
            belief.pSajda = 0f
            belief.pTransition = 0f
            belief.pUnknown = 1f
            belief.observedMask = PostureObservedMask.SAJDA
            belief.confidence = 0f
            belief.reasonBits = reasons
            belief.matSajdaNearActive = false
            belief.matLuxRecovered = luxRecovered
            belief.matProximityFar = proxFar
            belief.matFloorCorroborated = false
            belief.matPhoneCovered = true
            return
        }

        if (proxNear) {
            if (!matProxActive) {
                matProxActive = true
                matProxOnsetMs = nowMs
                matProxConfirmedByImpulse = false
            }
            if (recentFloorImpulse &&
                matProxOnsetMs != Long.MIN_VALUE &&
                abs(lastFloorImpulseMs - matProxOnsetMs) <= config.matFloorImpulseWindowMs
            ) {
                matProxConfirmedByImpulse = true
            }
        } else {
            matProxActive = false
            matProxOnsetMs = Long.MIN_VALUE
            matProxConfirmedByImpulse = false
        }
        val proxFloorCorroborated = matProxConfirmedByImpulse

        // Compute Sajda probability strictly from direct observation (NEVER invent QIYAM or JALSA)
        val pSajda: Float
        val conf: Float
        var matFloorCorroborated = false
        if (!flatOk || !stillOk) {
            pSajda = 0f
            conf = 0f
        } else if (proxNear && matShadowActive && proxFloorCorroborated) {
            pSajda = 0.96f
            conf = 0.98f
            matFloorCorroborated = true
        } else if (proxNear && matShadowActive) {
            // Proximity + optical shadow without floor impulse cannot separate a hand cover from a head:
            // keep low confidence (0.45f) so a pair of uncorroborated covers stays below rakatScoreCount.
            pSajda = 0.90f
            conf = 0.45f
        } else if (proxNear) {
            // Proximity-only without shadow or floor impulse may still enter Sajda, but with low
            // confidence (<= 0.55; 0.45 yields mat pair score < 0.60 rakatScoreCount) so
            // hand covers emit UNCERTAIN_RAKAT rather than falsely counting a rakat.
            pSajda = if (proxFloorCorroborated) 0.92f else 0.85f
            conf = if (proxFloorCorroborated) 0.94f else 0.45f
            matFloorCorroborated = proxFloorCorroborated
        } else if (matShadowActive && !matStepDropSuspected) {
            // Optical shadow without proximity: require floor impulse corroboration on entry
            // (latched while the shadow stays active so 3-5 s Sajda holds never drop out at 1.2 s)
            // when proximity exists and reads far, so turning off a room light cannot fabricate Sajda!
            val floorCorroborated = recentFloorImpulse || matShadowConfirmedByImpulse
            if (frame.hasProximity && !floorCorroborated) {
                pSajda = 0.40f
                conf = 0.35f
                reasons = reasons or EvidenceReason.MAT_LIGHT_SWITCH_REJECTED
            } else {
                pSajda = if (floorCorroborated) 0.88f else 0.80f
                conf = if (floorCorroborated) 0.88f else 0.76f
                matFloorCorroborated = floorCorroborated
            }
        } else {
            pSajda = 0f
            conf = 0f
        }

        // Sensor accuracy scaling
        val envAcc = when {
            frame.hasProximity && frame.hasLight ->
                0.5f * (frame.proximityAccuracy.weight + frame.lightAccuracy.weight)
            frame.hasProximity -> frame.proximityAccuracy.weight
            frame.hasLight -> frame.lightAccuracy.weight
            else -> 0f
        }

        belief.pQiyam = 0f
        belief.pRuku = 0f
        belief.pJalsa = 0f
        belief.pSajda = pSajda
        belief.pTransition = if (pSajda > 0f) (1f - pSajda) * 0.4f else 0.15f
        belief.pUnknown = (1f - belief.pSajda - belief.pTransition).coerceAtLeast(0f)
        belief.observedMask = PostureObservedMask.SAJDA
        belief.confidence = (conf * envAcc).coerceIn(0f, 1f)
        belief.reasonBits = reasons
        belief.matSajdaNearActive = pSajda >= config.enterP
        belief.matLuxRecovered = luxRecovered
        belief.matProximityFar = proxFar
        belief.matFloorCorroborated = matFloorCorroborated
        belief.matPhoneCovered = false
    }

    private fun normalizeIntoBelief(
        lQiyam: Float,
        lRuku: Float,
        lSajda: Float,
        lJalsa: Float,
        lTransition: Float,
        lUnknown: Float,
        observedMask: Int,
        healthWeight: Float,
        reasons: Int,
    ) {
        val sum = lQiyam + lRuku + lSajda + lJalsa + lTransition + lUnknown
        if (!sum.isFinite() || sum <= 1e-6f) {
            belief.reset()
            belief.observedMask = observedMask
            belief.reasonBits = reasons
            return
        }
        val inv = 1f / sum
        belief.pQiyam = lQiyam * inv
        belief.pRuku = lRuku * inv
        belief.pSajda = lSajda * inv
        belief.pJalsa = lJalsa * inv
        belief.pTransition = lTransition * inv
        belief.pUnknown = lUnknown * inv
        belief.observedMask = observedMask
        val topP = maxOf(belief.pQiyam, belief.pRuku, belief.pSajda, belief.pJalsa)
        belief.confidence = (topP * healthWeight).coerceIn(0f, 1f)
        belief.reasonBits = reasons
        belief.matSajdaNearActive = false
        belief.matLuxRecovered = false
        belief.matProximityFar = false
        belief.matFloorCorroborated = false
        belief.matPhoneCovered = false
    }

    private fun collectSensorReasons(frame: FusedFrame, angles: BodyAngles): Int {
        var r = EvidenceReason.NONE
        if (!frame.hasGyro) r = r or EvidenceReason.MISSING_GYRO
        if (!frame.hasRotationVector) r = r or EvidenceReason.MISSING_ROTVEC
        if (angles.quality == OrientationQuality.LOW) r = r or EvidenceReason.LOW_ORIENTATION_QUALITY
        return r
    }

    private fun computeMotionHealthWeight(frame: FusedFrame, angles: BodyAngles): Float {
        var accSum = 0f
        var accCount = 0
        if (frame.hasAccel) { accSum += frame.accelAccuracy.weight; accCount += 1 }
        if (frame.hasGravity) { accSum += frame.gravityAccuracy.weight; accCount += 1 }
        if (frame.hasLinearAccel) { accSum += frame.linearAccelAccuracy.weight; accCount += 1 }
        if (frame.hasGyro) { accSum += frame.gyroAccuracy.weight; accCount += 1 }
        if (frame.hasRotationVector) { accSum += frame.rotVecAccuracy.weight; accCount += 1 }
        val channelAcc = if (accCount > 0) accSum / accCount.toFloat() else 0.5f
        // Combine channel accuracy and orientation quality (gravity-only still yields >= 0.78 -> MEDIUM+)
        val orientFactor = when (angles.quality) {
            OrientationQuality.HIGH -> 1.0f
            OrientationQuality.MEDIUM -> 0.94f
            OrientationQuality.LOW -> 0.82f
        }
        return (channelAcc * orientFactor).coerceIn(0.25f, 1.0f)
    }

    private fun boundedLogGaussian(x: Float, mu: Float, sigma: Float): Float {
        val s = sigma.coerceAtLeast(1e-3f)
        val z = (x - mu) / s
        // Clamp per-feature log-likelihood penalty so no single noisy/wrong sensor imposes an unlimited veto
        val cap = config.mfGroupLogOddsCap.coerceAtLeast(1.0f)
        return (-0.5f * z * z).coerceIn(-cap, 0f)
    }

    private fun gaussian(x: Float, mu: Float, sigma: Float): Float {
        val s = sigma.coerceAtLeast(1e-3f)
        val z = (x - mu) / s
        return exp(-0.5f * z * z)
    }

    fun reset() {
        trouserRukuHoldMs = 0L
        matShadowActive = false
        matShadowConfirmedByImpulse = false
        matProxActive = false
        matProxOnsetMs = Long.MIN_VALUE
        matProxConfirmedByImpulse = false
        lastFloorImpulseMs = Long.MIN_VALUE
        prevMatLux = -1f
        matStepDropSuspected = false
        matProxHoldMs = 0L
        matDeepDarkHoldMs = 0L
        matPhoneCoveredLatched = false
        prevTimestampMs = Long.MIN_VALUE
        matNoiseFloorMps2 = 0.03f
        matLiveRoomLux = 0f
        matLiveRoomLuxSamples = 0
        belief.reset()
    }
}
