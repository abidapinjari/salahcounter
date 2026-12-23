package com.namazcounter.domain.fusion

import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.PoseIndex
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Detection V3 camera pose evidence model using:
 * 1. Per-landmark One-Euro filtering (`minCutoff = 1.0 Hz`, `beta = 0.007`, `dCutoff = 1.0 Hz`)
 *    backed by flat primitive arrays (zero hot-path allocations).
 * 2. Gravity-vector camera roll/pitch de-rotation so vertical always means true world vertical
 *    even when the phone is propped at an angle (e.g. 15 deg roll).
 * 3. Metric `worldLandmarks` (when present) combined with image-space hip height relative to
 *    standing calibration to compute 5 biomechanical features: torso inclination vs true vertical,
 *    hip flexion (shoulder-hip-knee), knee angle (hip-knee-ankle), relative hip drop, and
 *    head-below-hip flag.
 *
 * Units: angles in `deg`, normalized image coords in `[0, 1]`, metric world coords in `m`,
 * gravity in `m/s²`, timestamps in `ms`.
 * Frame: de-rotated world-vertical camera frame (`+Y` down aligned with true gravity).
 */
class CameraPoseEvidenceEvaluator(
    private val config: FusionConfig = FusionConfig.DEFAULT,
) {
    private val radToDeg: Float = (180.0 / PI).toFloat()
    private val twoPi: Float = (2.0 * PI).toFloat()

    // Flat One-Euro filter buffers for 33 landmarks x 3 axes (normalized + world)
    private val normInit = BooleanArray(LANDMARK_COUNT)
    private val normX = FloatArray(LANDMARK_COUNT * 3)
    private val normDx = FloatArray(LANDMARK_COUNT * 3)

    private val worldInit = BooleanArray(LANDMARK_COUNT)
    private val worldX = FloatArray(LANDMARK_COUNT * 3)
    private val worldDx = FloatArray(LANDMARK_COUNT * 3)

    private var prevTimestampMs: Long = Long.MIN_VALUE

    // Standing calibration references (image-space, gravity-aligned)
    var standingHipY: Float = 0.50f
        private set
    var standingShoulderY: Float = 0.28f
        private set
    var standingTorsoLen: Float = 0.22f
        private set
    var hasStandingCalibration: Boolean = false
        private set

    // Latest diagnostic features (allocation-free telemetry)
    var lastTorsoInclinationDeg: Float = 0f; private set
    var lastHipFlexionDeg: Float = 0f; private set
    var lastKneeAngleDeg: Float = 175f; private set
    var lastHipDropNorm: Float = 0f; private set
    var lastHeadBelowHip: Boolean = false; private set
    var lastHipDown: Float? = null; private set
    var lastTorsoLen2D: Float = 0f; private set
    var isCameraStandUpConfirmed: Boolean = false; private set
    var lastOcclusionState: OcclusionState = OcclusionState.LOST; private set
    var lastBodySpeedNormPerSec: Float = 0f; private set
    var cameraStillDurationMs: Long = 0L; private set
    val isCameraSettled: Boolean
        get() = cameraStillDurationMs >= config.settleMs

    // Fast EMA raw body-center velocity tracker (torso-scale normalized, zero allocations)
    private var prevRawBodyInit: Boolean = false
    private var prevRawShX: Float = 0f
    private var prevRawShY: Float = 0f
    private var prevRawHipX: Float = 0f
    private var prevRawHipY: Float = 0f
    private var prevRawHasHip: Boolean = false
    private var emaBodySpeedTorsoPerSec: Float = 0f

    // First-5-second static lower-body obstruction setup tip (one-time per session)
    private var firstSessionFrameMs: Long = Long.MIN_VALUE
    private var setupLowerOccludedStillMs: Long = 0L
    var setupLowerOcclusionTipTriggered: Boolean = false; private set

    // Silent 2-second still Qiyam standing-reference auto-capture accumulators
    private var autoCalibHoldMs: Long = 0L
    private var autoCalibHipSum: Float = 0f
    private var autoCalibShoulderSum: Float = 0f
    private var autoCalibTorsoSum: Float = 0f
    private var autoCalibCount: Int = 0
    private var prevAutoCalibHipDown: Float = Float.NaN
    private var prevAutoCalibTorso: Float = Float.NaN

    /** Reusable output belief updated in-place by [evaluate]. */
    val belief: PostureBelief = PostureBelief()

    fun setStandingHipReference(
        hipY: Float,
        torsoLen: Float = standingTorsoLen,
        shoulderY: Float = (hipY - torsoLen).coerceIn(0.05f, 0.75f),
    ) {
        standingHipY = hipY.coerceIn(0.15f, 0.85f)
        standingTorsoLen = torsoLen.coerceIn(0.08f, 0.75f)
        standingShoulderY = shoulderY.coerceIn(0.05f, 0.75f)
        hasStandingCalibration = true
        resetAutoCalibAccumulators()
    }

    /** Marks the current frame as missing the locked target (`TARGET_OCCLUDED` or `LOST`). */
    fun markTargetMissing(targetMemoryActive: Boolean) {
        lastOcclusionState = if (targetMemoryActive) OcclusionState.TARGET_OCCLUDED else OcclusionState.LOST
        lastHipDown = null
        lastTorsoLen2D = 0f
        isCameraStandUpConfirmed = false
        cameraStillDurationMs = 0L
        prevRawBodyInit = false
        prevRawHasHip = false
        emaBodySpeedTorsoPerSec = 0f
        belief.reset()
        belief.observedMask = PostureObservedMask.ALL
    }

    /** Returns true if any One-Euro filter state or calibration reference is non-finite. */
    fun hasNonFiniteState(): Boolean {
        if (!standingHipY.isFinite() || !standingShoulderY.isFinite() || !standingTorsoLen.isFinite()) return true
        for (i in 0 until normX.size) {
            if (!normX[i].isFinite() || !normDx[i].isFinite()) return true
        }
        for (i in 0 until worldX.size) {
            if (!worldX[i].isFinite() || !worldDx[i].isFinite()) return true
        }
        return !belief.pQiyam.isFinite() || !belief.pRuku.isFinite() ||
            !belief.pSajda.isFinite() || !belief.pJalsa.isFinite() || !belief.confidence.isFinite()
    }

    /**
     * Evaluates one camera [PoseFrame] de-rotated by the latest device gravity vector `(gx, gy, gz)`.
     * Returns the reused [PostureBelief] with `observedMask = PostureObservedMask.ALL`.
     */
    fun evaluate(
        frame: PoseFrame,
        gravityX: Float = 0f,
        gravityY: Float = config.gravityEarthMps2,
        gravityZ: Float = 0f,
        targetMemoryActive: Boolean = false,
    ): PostureBelief {
        if (frame.landmarks.size < LANDMARK_COUNT) {
            markTargetMissing(targetMemoryActive)
            return belief
        }

        if (firstSessionFrameMs == Long.MIN_VALUE) {
            firstSessionFrameMs = frame.timestampMs
        }

        val dtSec = if (prevTimestampMs != Long.MIN_VALUE && frame.timestampMs > prevTimestampMs) {
            ((frame.timestampMs - prevTimestampMs) / 1000f).coerceIn(0.005f, 0.5f)
        } else {
            1f / 30f
        }
        val dtMs = (dtSec * 1000f).toLong().coerceAtLeast(1L)
        prevTimestampMs = frame.timestampMs

        val minVis = 0.25f

        // 1. One-Euro filter normalized image landmarks (skipping occluded keypoints so noise never poisons filter state)
        filterLandmarkSet(frame.landmarks, normInit, normX, normDx, dtSec, minVis)

        // Optional metric world landmarks (hip-centered meters)
        val worldList = frame.worldLandmarks
        val hasWorld = worldList != null && worldList.size >= LANDMARK_COUNT
        if (hasWorld) {
            filterLandmarkSet(worldList, worldInit, worldX, worldDx, dtSec, minVis)
        }

        // 2. Compute true gravity-down unit vector in image 2D and camera 3D frames
        val gXY = sqrt(gravityX * gravityX + gravityY * gravityY)
        // Image +X = device +X, image +Y = -device +Y (down). When upright (gx=0, gy=+9.81), d_img = (0, +1).
        val down2X: Float
        val down2Y: Float
        if (gXY > 2.0f) {
            down2X = -gravityX / gXY
            down2Y = gravityY / gXY
        } else {
            down2X = 0f
            down2Y = 1f
        }
        // Right unit vector orthogonal to down2 in image coordinates: (+down2Y, -down2X)
        val right2X = down2Y
        val right2Y = -down2X

        val gMag = sqrt(gravityX * gravityX + gravityY * gravityY + gravityZ * gravityZ)
        val down3X: Float; val down3Y: Float; val down3Z: Float
        if (gMag > 2.0f) {
            down3X = -gravityX / gMag
            down3Y = gravityY / gMag
            down3Z = gravityZ / gMag
        } else {
            down3X = 0f; down3Y = 1f; down3Z = 0f
        }

        // 3. Extract visibility-checked keypoint midpoints (shoulders, hips, knees, ankles, nose)
        val ls = frame.landmarks[PoseIndex.LEFT_SHOULDER]
        val rs = frame.landmarks[PoseIndex.RIGHT_SHOULDER]
        val lh = frame.landmarks[PoseIndex.LEFT_HIP]
        val rh = frame.landmarks[PoseIndex.RIGHT_HIP]
        val lk = frame.landmarks[PoseIndex.LEFT_KNEE]
        val rk = frame.landmarks[PoseIndex.RIGHT_KNEE]
        val la = frame.landmarks[PoseIndex.LEFT_ANKLE]
        val ra = frame.landmarks[PoseIndex.RIGHT_ANKLE]
        val nose = frame.landmarks[PoseIndex.NOSE]

        val shVis = maxOf(ls.visibility, rs.visibility)
        val hipVis = maxOf(lh.visibility, rh.visibility)
        val kneeVis = maxOf(lk.visibility, rk.visibility)
        val ankleVis = maxOf(la.visibility, ra.visibility)

        val occlusion = classifyCameraOcclusion(
            hasTargetFrame = true,
            targetMemoryActive = targetMemoryActive,
            shVis = shVis,
            hipVis = hipVis,
            kneeVis = kneeVis,
            ankleVis = ankleVis,
            noseVis = nose.visibility,
            minVis = minVis,
        )
        lastOcclusionState = occlusion

        // Update torso-scale-normalized body velocity settle tracker (fast EMA on raw landmarks)
        val speed = updateBodyVelocityTorsoPerSec(
            ls = ls,
            rs = rs,
            lh = lh,
            rh = rh,
            nose = nose,
            minVis = minVis,
            dtSec = dtSec,
        )
        lastBodySpeedNormPerSec = speed
        if (occlusion.hasUsablePose && speed < config.cameraSettleSpeedNormPerSec) {
            cameraStillDurationMs += dtMs
        } else {
            cameraStillDurationMs = 0L
        }

        // First-5-second static lower-body obstruction setup tip
        if (!setupLowerOcclusionTipTriggered &&
            firstSessionFrameMs != Long.MIN_VALUE &&
            (frame.timestampMs - firstSessionFrameMs) <= SETUP_OCCLUSION_TIP_WINDOW_MS
        ) {
            if (occlusion == OcclusionState.LOWER_OCCLUDED && speed < config.cameraSettleSpeedNormPerSec) {
                setupLowerOccludedStillMs += dtMs
                if (setupLowerOccludedStillMs >= SETUP_OCCLUSION_TIP_HOLD_MS) {
                    setupLowerOcclusionTipTriggered = true
                }
            } else {
                setupLowerOccludedStillMs = 0L
            }
        }

        if (occlusion == OcclusionState.TARGET_OCCLUDED || occlusion == OcclusionState.LOST) {
            lastHipDown = null
            lastTorsoLen2D = 0f
            isCameraStandUpConfirmed = false
            prevRawBodyInit = false
            prevRawHasHip = false
            emaBodySpeedTorsoPerSec = 0f
            resetAutoCalibAccumulators()
            belief.reset()
            belief.observedMask = PostureObservedMask.ALL
            return belief
        }

        if (occlusion == OcclusionState.UPPER_ONLY) {
            evaluateUpperOnly(
                shVis = shVis,
                lsVis = ls.visibility,
                rsVis = rs.visibility,
                noseVis = nose.visibility,
                minVis = minVis,
                down2X = down2X,
                down2Y = down2Y,
                right2X = right2X,
                right2Y = right2Y,
            )
            return belief
        }

        // Choose best visible side or average both sides
        val shNX = avgVisibleCoord(normX, PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, 0, ls.visibility, rs.visibility, minVis)
        val shNY = avgVisibleCoord(normX, PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, 1, ls.visibility, rs.visibility, minVis)
        val hipNX = avgVisibleCoord(normX, PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP, 0, lh.visibility, rh.visibility, minVis)
        val hipNY = avgVisibleCoord(normX, PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP, 1, lh.visibility, rh.visibility, minVis)
        val noseNX = normX[PoseIndex.NOSE * 3]
        val noseNY = normX[PoseIndex.NOSE * 3 + 1]

        // De-rotated vertical coordinates centered around image center (0.5, 0.5) so roll does not shift baseline height
        val shDown = 0.5f + (shNX - 0.5f) * down2X + (shNY - 0.5f) * down2Y
        val hipDown = 0.5f + (hipNX - 0.5f) * down2X + (hipNY - 0.5f) * down2Y
        val noseDown = 0.5f + (noseNX - 0.5f) * down2X + (noseNY - 0.5f) * down2Y
        lastHipDown = hipDown

        // 2D de-rotated torso vector (shoulder -> hip)
        val t2Dx = hipNX - shNX
        val t2Dy = hipNY - shNY
        val torsoLen2D = sqrt(t2Dx * t2Dx + t2Dy * t2Dy).coerceAtLeast(1e-4f)
        lastTorsoLen2D = torsoLen2D
        val t2Right = t2Dx * right2X + t2Dy * right2Y
        val t2Down = t2Dx * down2X + t2Dy * down2Y
        val torsoIncl2D = acos((t2Down / torsoLen2D).coerceIn(-1f, 1f)) * radToDeg

        // 3D world torso inclination, hip flexion, knee angle when worldLandmarks are available
        var torsoInclDeg = torsoIncl2D
        var hipFlexDeg = torsoIncl2D
        var kneeAngleDeg = 170f
        var hasKnee = false
        var hasAnkle = false
        var headBelowHip = nose.visibility >= minVis && (noseDown >= hipDown - 0.02f)
        var reasons = if (occlusion == OcclusionState.LOWER_OCCLUDED) {
            EvidenceReason.CAMERA_LOWER_OCCLUDED
        } else {
            EvidenceReason.NONE
        }

        if (hasWorld) {
            reasons = reasons or EvidenceReason.CAMERA_WORLD_LANDMARKS
            val wShX = avgVisibleCoord(worldX, PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, 0, ls.visibility, rs.visibility, minVis)
            val wShY = avgVisibleCoord(worldX, PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, 1, ls.visibility, rs.visibility, minVis)
            val wShZ = avgVisibleCoord(worldX, PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, 2, ls.visibility, rs.visibility, minVis)
            val wHipX = avgVisibleCoord(worldX, PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP, 0, lh.visibility, rh.visibility, minVis)
            val wHipY = avgVisibleCoord(worldX, PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP, 1, lh.visibility, rh.visibility, minVis)
            val wHipZ = avgVisibleCoord(worldX, PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP, 2, lh.visibility, rh.visibility, minVis)

            val wtX = wHipX - wShX; val wtY = wHipY - wShY; val wtZ = wHipZ - wShZ
            val wtLen = sqrt(wtX * wtX + wtY * wtY + wtZ * wtZ)
            if (wtLen > 0.10f) {
                val dotDown = ((wtX * down3X + wtY * down3Y + wtZ * down3Z) / wtLen).coerceIn(-1f, 1f)
                torsoInclDeg = acos(dotDown) * radToDeg
            }

            if (nose.visibility >= minVis) {
                val wNoseX = worldX[PoseIndex.NOSE * 3]
                val wNoseY = worldX[PoseIndex.NOSE * 3 + 1]
                val wNoseZ = worldX[PoseIndex.NOSE * 3 + 2]
                val noseRelDown = (wNoseX - wHipX) * down3X + (wNoseY - wHipY) * down3Y + (wNoseZ - wHipZ) * down3Z
                headBelowHip = headBelowHip || noseRelDown >= -0.05f
            }

            if (kneeVis >= minVis) {
                hasKnee = true
                val wKnX = avgVisibleCoord(worldX, PoseIndex.LEFT_KNEE, PoseIndex.RIGHT_KNEE, 0, lk.visibility, rk.visibility, minVis)
                val wKnY = avgVisibleCoord(worldX, PoseIndex.LEFT_KNEE, PoseIndex.RIGHT_KNEE, 1, lk.visibility, rk.visibility, minVis)
                val wKnZ = avgVisibleCoord(worldX, PoseIndex.LEFT_KNEE, PoseIndex.RIGHT_KNEE, 2, lk.visibility, rk.visibility, minVis)
                // Interior angle at hip: vector(hip->shoulder) vs vector(hip->knee)
                val interiorHip = angleBetween3D(
                    wShX - wHipX, wShY - wHipY, wShZ - wHipZ,
                    wKnX - wHipX, wKnY - wHipY, wKnZ - wHipZ,
                )
                hipFlexDeg = (180f - interiorHip).coerceIn(0f, 180f)

                if (ankleVis >= minVis) {
                    hasAnkle = true
                    val wAnX = avgVisibleCoord(worldX, PoseIndex.LEFT_ANKLE, PoseIndex.RIGHT_ANKLE, 0, la.visibility, ra.visibility, minVis)
                    val wAnY = avgVisibleCoord(worldX, PoseIndex.LEFT_ANKLE, PoseIndex.RIGHT_ANKLE, 1, la.visibility, ra.visibility, minVis)
                    val wAnZ = avgVisibleCoord(worldX, PoseIndex.LEFT_ANKLE, PoseIndex.RIGHT_ANKLE, 2, la.visibility, ra.visibility, minVis)
                    kneeAngleDeg = angleBetween3D(
                        wHipX - wKnX, wHipY - wKnY, wHipZ - wKnZ,
                        wAnX - wKnX, wAnY - wKnY, wAnZ - wKnZ,
                    )
                }
            }
        } else if (kneeVis >= minVis) {
            hasKnee = true
            val knNX = avgVisibleCoord(normX, PoseIndex.LEFT_KNEE, PoseIndex.RIGHT_KNEE, 0, lk.visibility, rk.visibility, minVis)
            val knNY = avgVisibleCoord(normX, PoseIndex.LEFT_KNEE, PoseIndex.RIGHT_KNEE, 1, lk.visibility, rk.visibility, minVis)
            val interiorHip = angleBetween2D(
                shNX - hipNX, shNY - hipNY,
                knNX - hipNX, knNY - hipNY,
            )
            hipFlexDeg = (180f - interiorHip).coerceIn(0f, 180f)
            if (ankleVis >= minVis) {
                hasAnkle = true
                val anNX = avgVisibleCoord(normX, PoseIndex.LEFT_ANKLE, PoseIndex.RIGHT_ANKLE, 0, la.visibility, ra.visibility, minVis)
                val anNY = avgVisibleCoord(normX, PoseIndex.LEFT_ANKLE, PoseIndex.RIGHT_ANKLE, 1, la.visibility, ra.visibility, minVis)
                kneeAngleDeg = angleBetween2D(
                    hipNX - knNX, hipNY - knNY,
                    anNX - knNX, anNY - knNY,
                )
            }
        }

        // Image-space de-rotated knee height (always evaluated when knees are visible, even with worldLandmarks)
        var kneeBelowHip = false
        if (kneeVis >= minVis) {
            val knNXImg = avgVisibleCoord(normX, PoseIndex.LEFT_KNEE, PoseIndex.RIGHT_KNEE, 0, lk.visibility, rk.visibility, minVis)
            val knNYImg = avgVisibleCoord(normX, PoseIndex.LEFT_KNEE, PoseIndex.RIGHT_KNEE, 1, lk.visibility, rk.visibility, minVis)
            val kneeDown = 0.5f + (knNXImg - 0.5f) * down2X + (knNYImg - 0.5f) * down2Y
            kneeBelowHip = (kneeDown - hipDown) > maxOf(0.08f, torsoLen2D * 0.25f)
        }

        // Relative hip & shoulder drop normalized by standing torso length (~0 standing, ~0.1 Ruku, ~0.8+ Jalsa/Sajda)
        val refScale = standingTorsoLen.coerceAtLeast(0.10f)
        val hipDropNorm = ((hipDown - standingHipY) / refScale).coerceIn(-0.4f, 2.5f)
        val shoulderDropNorm = ((shDown - standingShoulderY) / refScale).coerceIn(-0.4f, 2.5f)

        // Standing vs seated leg & hip-height rules:
        // - In LOWER_OCCLUDED (knees & ankles hidden by a chair/table/rolled mat), never use knee/ankle cues;
        //   classify strictly from torso inclination, hip height, shoulder height, and head-below-hip.
        val isLowerOccluded = occlusion == OcclusionState.LOWER_OCCLUDED
        val straightKneesBelowHip = !isLowerOccluded && hasKnee && kneeBelowHip && hasAnkle && kneeAngleDeg > 150f
        val hipNearStandingRef = hasStandingCalibration && abs(hipDropNorm) <= (if (isLowerOccluded) 0.22f else 0.15f)
        val shoulderNearStandingRef = !hasStandingCalibration || abs(shoulderDropNorm) <= 0.30f
        val bentSeatedKnees = !isLowerOccluded && hasKnee && ((hasAnkle && kneeAngleDeg < 110f && hipFlexDeg > 55f) ||
            (!kneeBelowHip && hipFlexDeg > 55f))
        val floorSeatedHips = !straightKneesBelowHip && !hipNearStandingRef &&
            !headBelowHip && torsoInclDeg <= 35f &&
            (hipDown >= 0.65f || (hasStandingCalibration && (hipDropNorm >= 0.30f || (isLowerOccluded && shoulderDropNorm >= 0.38f))))
        val seatedLegEvidence = bentSeatedKnees || floorSeatedHips

        // Auto-calibration candidate: still upright standing with ankles/knees OR uncalibrated LOWER_OCCLUDED upright above floor
        val autoCalibLegsStanding = straightKneesBelowHip ||
            (!isLowerOccluded && hasKnee && !hasAnkle && kneeBelowHip && hipFlexDeg < 25f && hipDown < 0.62f) ||
            (isLowerOccluded && hipDown < 0.60f && shDown < 0.42f && torsoLen2D >= 0.12f)
        val autoCalibStandingCandidate = !hasStandingCalibration &&
            torsoInclDeg < 24f && !headBelowHip && !seatedLegEvidence && autoCalibLegsStanding

        val standingRuleSatisfied = torsoInclDeg < 28f &&
            !headBelowHip &&
            !seatedLegEvidence &&
            ((hipNearStandingRef && shoulderNearStandingRef) || straightKneesBelowHip ||
                (isLowerOccluded && autoCalibStandingCandidate))
        isCameraStandUpConfirmed = standingRuleSatisfied

        lastTorsoInclinationDeg = torsoInclDeg
        lastHipFlexionDeg = hipFlexDeg
        lastKneeAngleDeg = kneeAngleDeg
        lastHipDropNorm = hipDropNorm
        lastHeadBelowHip = headBelowHip

        // 4. Gaussian feature likelihoods across the 4 observable postures
        // QIYAM: upright torso (~0..20 deg), straight hips, straight knees, hipDrop ~ 0
        val qiyamHipDropForEval = if (autoCalibStandingCandidate) 0.0f else hipDropNorm
        var lQiyam = gaussian(torsoInclDeg, 8f, 18f) *
            gaussian(qiyamHipDropForEval, 0.0f, 0.32f)
        // RUKU: horizontal torso (~75..95 deg), flexed hips (~85 deg), straight knees (~165 deg), hipDrop ~ 0.10
        var lRuku = gaussian(torsoInclDeg, 84f, 20f) *
            gaussian(hipDropNorm, 0.12f, 0.35f)
        // SAJDA: deep torso inclination (~100..150 deg) OR head below hip, folded knees (~55 deg), low hips (~0.95)
        var lSajda = gaussian(torsoInclDeg, 120f, 26f) *
            gaussian(hipDropNorm, 0.95f, 0.45f)
        if (headBelowHip && (hipDropNorm >= 0.35f || hipDown >= 0.62f)) {
            lSajda = maxOf(lSajda, 0.72f * gaussian(if (hasStandingCalibration) hipDropNorm else 0.90f, 0.90f, 0.50f))
        }
        // JALSA: upright torso (~0..28 deg), flexed hips (~95 deg), folded knees (~55 deg), low hips (~0.90)
        var lJalsa = gaussian(torsoInclDeg, 14f, 20f) *
            gaussian(hipDropNorm, 0.90f, 0.40f)

        if (!isLowerOccluded && hasKnee) {
            // Fixed joint angles only add soft confidence so varied body proportions never get blocked.
            lQiyam *= (0.65f + 0.35f * gaussian(hipFlexDeg, 10f, 34f))
            lRuku *= (0.65f + 0.35f * gaussian(hipFlexDeg, 85f, 34f))
            lSajda *= (0.65f + 0.35f * gaussian(hipFlexDeg, 125f, 40f))
            lJalsa *= (0.65f + 0.35f * gaussian(hipFlexDeg, 95f, 38f))
        }
        if (!isLowerOccluded && hasAnkle) {
            lQiyam *= (0.70f + 0.30f * gaussian(kneeAngleDeg, 172f, 32f))
            lRuku *= (0.70f + 0.30f * gaussian(kneeAngleDeg, 165f, 35f))
            lSajda *= (0.70f + 0.30f * gaussian(kneeAngleDeg, 55f, 45f))
            lJalsa *= (0.70f + 0.30f * gaussian(kneeAngleDeg, 55f, 45f))
        }
        if (isLowerOccluded && hasStandingCalibration) {
            // Reinforce with shoulder height relative to calibrated standing shoulder when lower body is occluded
            lQiyam *= gaussian(shoulderDropNorm, 0.0f, 0.35f)
            lRuku *= gaussian(shoulderDropNorm, 0.70f, 0.45f)
            lJalsa *= gaussian(shoulderDropNorm, 0.85f, 0.45f)
            lSajda *= gaussian(shoulderDropNorm, 1.35f, 0.55f)
        }

        // Prevent head-below-hip from accidentally scoring as Jalsa or Ruku
        if (headBelowHip) {
            lJalsa *= 0.15f
            lQiyam *= 0.05f
            if (hipDropNorm >= 0.35f || hipDown >= 0.62f) {
                lRuku *= 0.20f
            }
        }
        // Prevent upright seated Jalsa (chest clearly above hip) from being swallowed by Sajda
        if (!headBelowHip && torsoInclDeg <= 32f && (hipDropNorm >= 0.45f || seatedLegEvidence)) {
            lSajda *= 0.15f
        }
        // Enforce standing vs seated disambiguation:
        // Never allow torso uprightness alone to score QIYAM when standing rule is not satisfied,
        // and map seated hips / bent knees cleanly to JALSA even before standing calibration.
        if (autoCalibStandingCandidate) {
            lJalsa *= 0.10f
        } else if (!standingRuleSatisfied) {
            lQiyam *= 0.05f
            if (seatedLegEvidence && !headBelowHip && torsoInclDeg <= 35f) {
                lJalsa = maxOf(lJalsa, gaussian(torsoInclDeg, 14f, 22f) * 0.90f)
            }
        }

        val lTransition = 0.02f
        val lUnknown = 0.03f
        val sum = lQiyam + lRuku + lSajda + lJalsa + lTransition + lUnknown
        if (!sum.isFinite() || sum <= 1e-6f) {
            belief.reset()
            belief.observedMask = PostureObservedMask.ALL
            return belief
        }

        val inv = 1f / sum
        val meanVis = ((shVis + hipVis + (if (hasKnee) kneeVis else shVis)) / 3f).coerceIn(0.4f, 1.0f)
        belief.pQiyam = lQiyam * inv
        belief.pRuku = lRuku * inv
        belief.pSajda = lSajda * inv
        belief.pJalsa = lJalsa * inv
        belief.pTransition = lTransition * inv
        belief.pUnknown = lUnknown * inv
        belief.observedMask = PostureObservedMask.ALL
        val topP = maxOf(belief.pQiyam, belief.pRuku, belief.pSajda, belief.pJalsa)
        belief.confidence = (topP * meanVis).coerceIn(0f, 1f)
        belief.reasonBits = reasons
        belief.matSajdaNearActive = false
        belief.matLuxRecovered = false
        belief.matProximityFar = false
        belief.matFloorCorroborated = false
        belief.matPhoneCovered = false

        // 5. Silent standing-reference auto-capture during still QIYAM (works for FULL and LOWER_OCCLUDED)
        if (!hasStandingCalibration) {
            val isStill = (!prevAutoCalibHipDown.isFinite() || abs(hipDown - prevAutoCalibHipDown) <= 0.025f) &&
                (!prevAutoCalibTorso.isFinite() || abs(torsoLen2D - prevAutoCalibTorso) <= 0.03f)
            val holdTargetMs = if (isLowerOccluded) LOWER_OCCLUDED_AUTO_CALIB_HOLD_MS else AUTO_CALIB_HOLD_MS
            val minSamples = if (isLowerOccluded) 5 else 10
            if (autoCalibStandingCandidate && (hasAnkle || hasKnee || isLowerOccluded) && belief.pQiyam >= 0.82f && isStill) {
                autoCalibHoldMs += dtMs
                autoCalibHipSum += hipDown
                autoCalibShoulderSum += shDown
                autoCalibTorsoSum += torsoLen2D
                autoCalibCount += 1
                prevAutoCalibHipDown = hipDown
                prevAutoCalibTorso = torsoLen2D
                if (autoCalibHoldMs >= holdTargetMs && autoCalibCount >= minSamples) {
                    standingHipY = (autoCalibHipSum / autoCalibCount).coerceIn(0.15f, 0.85f)
                    standingShoulderY = (autoCalibShoulderSum / autoCalibCount).coerceIn(0.05f, 0.75f)
                    standingTorsoLen = (autoCalibTorsoSum / autoCalibCount).coerceIn(0.10f, 0.75f)
                    hasStandingCalibration = true
                    resetAutoCalibAccumulators()
                }
            } else {
                resetAutoCalibAccumulators()
            }
        } else if (standingRuleSatisfied && torsoInclDeg < 18f && abs(hipDropNorm) <= 0.15f &&
            (isLowerOccluded || !hasAnkle || kneeAngleDeg > 155f)
        ) {
            // Very gentle standing baseline refinement during confirmed upright QIYAM
            standingHipY = (standingHipY * 0.99f + hipDown * 0.01f).coerceIn(0.15f, 0.85f)
            standingShoulderY = (standingShoulderY * 0.99f + shDown * 0.01f).coerceIn(0.05f, 0.75f)
            standingTorsoLen = (standingTorsoLen * 0.99f + torsoLen2D * 0.01f).coerceIn(0.10f, 0.75f)
        }

        return belief
    }

    /**
     * Evaluates posture evidence when only shoulders and nose are visible (`UPPER_ONLY`).
     * Allows Qiyam/Ruku (upper torso/head orientation) and "low" (shoulders below calibrated
     * standing hip line), separating Jalsa vs Sajda from head height relative to shoulders.
     */
    private fun evaluateUpperOnly(
        shVis: Float,
        lsVis: Float,
        rsVis: Float,
        noseVis: Float,
        minVis: Float,
        down2X: Float,
        down2Y: Float,
        right2X: Float,
        right2Y: Float,
    ) {
        val shNX = avgVisibleCoord(normX, PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, 0, lsVis, rsVis, minVis)
        val shNY = avgVisibleCoord(normX, PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, 1, lsVis, rsVis, minVis)
        val noseNX = normX[PoseIndex.NOSE * 3]
        val noseNY = normX[PoseIndex.NOSE * 3 + 1]

        val shDown = 0.5f + (shNX - 0.5f) * down2X + (shNY - 0.5f) * down2Y
        val noseDown = 0.5f + (noseNX - 0.5f) * down2X + (noseNY - 0.5f) * down2Y

        // Head-to-shoulder vector in gravity-aligned frame (negative dy = head above shoulders)
        val hDx = noseNX - shNX
        val hDy = noseNY - shNY
        val headAboveShoulder = shDown - noseDown
        val headHoriz = abs(hDx * right2X + hDy * right2Y)
        val headLen = sqrt(headAboveShoulder * headAboveShoulder + headHoriz * headHoriz).coerceAtLeast(1e-4f)
        val upperInclDeg = acos((headAboveShoulder / headLen).coerceIn(-1f, 1f)) * radToDeg

        val shouldersLow = shDown >= (standingHipY - 0.03f)
        var lQiyam = 0.02f
        var lRuku = 0.02f
        var lSajda = 0.02f
        var lJalsa = 0.02f

        if (!shouldersLow) {
            lQiyam = gaussian(upperInclDeg, 12f, 22f) * gaussian(shDown - standingShoulderY, 0f, 0.14f)
            lRuku = gaussian(upperInclDeg, 82f, 24f) * gaussian(shDown - standingShoulderY, standingTorsoLen * 0.65f, 0.16f)
        } else {
            // Shoulders below standing hip line: Sajda when head is at/below shoulders, Jalsa when head is above shoulders
            val headLowRelativeToShoulders = noseDown >= (shDown - 0.025f)
            if (headLowRelativeToShoulders) {
                lSajda = 0.85f
                lJalsa = 0.08f
            } else {
                lJalsa = 0.82f * gaussian(upperInclDeg, 18f, 28f)
                lSajda = 0.10f
            }
        }

        val lTransition = 0.05f
        val lUnknown = 0.06f
        val sum = lQiyam + lRuku + lSajda + lJalsa + lTransition + lUnknown
        if (!sum.isFinite() || sum <= 1e-6f) {
            belief.reset()
            belief.observedMask = PostureObservedMask.ALL
            return
        }
        val inv = 1f / sum
        val meanVis = ((shVis + noseVis) * 0.5f).coerceIn(0.4f, 0.90f)
        belief.pQiyam = lQiyam * inv
        belief.pRuku = lRuku * inv
        belief.pSajda = lSajda * inv
        belief.pJalsa = lJalsa * inv
        belief.pTransition = lTransition * inv
        belief.pUnknown = lUnknown * inv
        belief.observedMask = PostureObservedMask.ALL
        val topP = maxOf(belief.pQiyam, belief.pRuku, belief.pSajda, belief.pJalsa)
        belief.confidence = (topP * meanVis * 0.88f).coerceIn(0f, 0.85f)
        belief.reasonBits = EvidenceReason.CAMERA_UPPER_ONLY
        belief.matSajdaNearActive = false
        belief.matLuxRecovered = false
        belief.matProximityFar = false
        belief.matFloorCorroborated = false
        belief.matPhoneCovered = false

        lastTorsoInclinationDeg = upperInclDeg
        lastHipDropNorm = if (shouldersLow) 0.90f else 0f
        lastHeadBelowHip = shouldersLow && noseDown >= (shDown - 0.025f)
        lastHipDown = null
        lastTorsoLen2D = 0f
        isCameraStandUpConfirmed = !shouldersLow && belief.pQiyam >= config.enterP && upperInclDeg < 28f
    }

    /**
     * Computes a fast EMA of torso-scale-normalized body speed (torso-lengths/sec) from raw visible
     * shoulder & hip midpoints so settling responds within ~150-300 ms regardless of camera distance
     * (close-range vs far-range) without the ~1.5 s double-pole lag of One-Euro `normDx`. Zero allocs.
     */
    private fun updateBodyVelocityTorsoPerSec(
        ls: Landmark,
        rs: Landmark,
        lh: Landmark,
        rh: Landmark,
        nose: Landmark,
        minVis: Float,
        dtSec: Float,
    ): Float {
        val lsOk = ls.visibility >= minVis && ls.x.isFinite() && ls.y.isFinite()
        val rsOk = rs.visibility >= minVis && rs.x.isFinite() && rs.y.isFinite()
        val lhOk = lh.visibility >= minVis && lh.x.isFinite() && lh.y.isFinite()
        val rhOk = rh.visibility >= minVis && rh.x.isFinite() && rh.y.isFinite()
        val hasSh = lsOk || rsOk
        val hasHip = lhOk || rhOk

        val shX = when {
            lsOk && rsOk -> 0.5f * (ls.x + rs.x)
            lsOk -> ls.x
            rsOk -> rs.x
            nose.visibility >= minVis && nose.x.isFinite() -> nose.x
            else -> return 0f
        }
        val shY = when {
            lsOk && rsOk -> 0.5f * (ls.y + rs.y)
            lsOk -> ls.y
            rsOk -> rs.y
            nose.visibility >= minVis && nose.y.isFinite() -> nose.y
            else -> return 0f
        }
        val hipX = when {
            lhOk && rhOk -> 0.5f * (lh.x + rh.x)
            lhOk -> lh.x
            rhOk -> rh.x
            else -> shX
        }
        val hipY = when {
            lhOk && rhOk -> 0.5f * (lh.y + rh.y)
            lhOk -> lh.y
            rhOk -> rh.y
            else -> shY
        }

        if (!hasSh && !hasHip) {
            prevRawBodyInit = false
            emaBodySpeedTorsoPerSec = 0f
            return 0f
        }
        if (!prevRawBodyInit) {
            prevRawBodyInit = true
            prevRawShX = shX; prevRawShY = shY
            prevRawHipX = hipX; prevRawHipY = hipY
            prevRawHasHip = hasHip
            emaBodySpeedTorsoPerSec = 0f
            return 0f
        }

        val scale = maxOf(standingTorsoLen, lastTorsoLen2D, 0.15f)
        val invDtScale = 1f / (dtSec.coerceAtLeast(0.01f) * scale)
        val shDist = sqrt((shX - prevRawShX) * (shX - prevRawShX) + (shY - prevRawShY) * (shY - prevRawShY))
        var speedSum = shDist * invDtScale
        var count = 1
        if (hasHip && prevRawHasHip) {
            val hipDist = sqrt((hipX - prevRawHipX) * (hipX - prevRawHipX) + (hipY - prevRawHipY) * (hipY - prevRawHipY))
            speedSum += hipDist * invDtScale
            count += 1
        }
        prevRawShX = shX; prevRawShY = shY
        prevRawHipX = hipX; prevRawHipY = hipY
        prevRawHasHip = hasHip

        val instSpeed = (speedSum / count.toFloat()).coerceIn(0f, 10f)
        val ema = if (instSpeed.isFinite()) {
            0.55f * instSpeed + 0.45f * emaBodySpeedTorsoPerSec
        } else {
            emaBodySpeedTorsoPerSec * 0.5f
        }
        emaBodySpeedTorsoPerSec = if (ema.isFinite()) ema else 0f
        return emaBodySpeedTorsoPerSec
    }

    private fun filterLandmarkSet(
        landmarks: List<Landmark>,
        initArr: BooleanArray,
        xArr: FloatArray,
        dxArr: FloatArray,
        dtSec: Float,
        minVis: Float,
    ) {
        val alphaD = oneEuroAlpha(config.oneEuroDCutoff, dtSec)
        for (i in 0 until LANDMARK_COUNT) {
            val lm = landmarks[i]
            val base = i * 3
            if (lm.visibility < minVis || !lm.x.isFinite() || !lm.y.isFinite() || !lm.z.isFinite()) {
                // Hold last filtered coordinate and damp derivative when landmark is occluded
                if (initArr[i]) {
                    dxArr[base] *= 0.5f
                    dxArr[base + 1] *= 0.5f
                    dxArr[base + 2] *= 0.5f
                }
                continue
            }
            if (!initArr[i]) {
                initArr[i] = true
                xArr[base] = lm.x; xArr[base + 1] = lm.y; xArr[base + 2] = lm.z
                dxArr[base] = 0f; dxArr[base + 1] = 0f; dxArr[base + 2] = 0f
            } else {
                xArr[base] = oneEuroStep(lm.x, xArr[base], dxArr, base, dtSec, alphaD)
                xArr[base + 1] = oneEuroStep(lm.y, xArr[base + 1], dxArr, base + 1, dtSec, alphaD)
                xArr[base + 2] = oneEuroStep(lm.z, xArr[base + 2], dxArr, base + 2, dtSec, alphaD)
            }
        }
    }

    private fun oneEuroStep(
        raw: Float,
        prev: Float,
        dxArr: FloatArray,
        idx: Int,
        dtSec: Float,
        alphaD: Float,
    ): Float {
        val dx = (raw - prev) / dtSec
        val dxHat = alphaD * dx + (1f - alphaD) * dxArr[idx]
        dxArr[idx] = dxHat
        val cutoff = config.oneEuroMinCutoff + config.oneEuroBeta * abs(dxHat)
        val alpha = oneEuroAlpha(cutoff, dtSec)
        return alpha * raw + (1f - alpha) * prev
    }

    private fun oneEuroAlpha(cutoffHz: Float, dtSec: Float): Float {
        val tau = 1f / (twoPi * cutoffHz.coerceAtLeast(0.01f))
        return 1f / (1f + tau / dtSec)
    }

    private fun avgVisibleCoord(
        arr: FloatArray,
        leftIdx: Int,
        rightIdx: Int,
        axis: Int,
        leftVis: Float,
        rightVis: Float,
        minVis: Float,
    ): Float {
        val lOk = leftVis >= minVis
        val rOk = rightVis >= minVis
        return when {
            lOk && rOk -> 0.5f * (arr[leftIdx * 3 + axis] + arr[rightIdx * 3 + axis])
            lOk -> arr[leftIdx * 3 + axis]
            else -> arr[rightIdx * 3 + axis]
        }
    }

    private fun angleBetween2D(ax: Float, ay: Float, bx: Float, by: Float): Float {
        val ma = sqrt(ax * ax + ay * ay)
        val mb = sqrt(bx * bx + by * by)
        if (ma < 1e-4f || mb < 1e-4f) return 180f
        val cosA = ((ax * bx + ay * by) / (ma * mb)).coerceIn(-1f, 1f)
        return acos(cosA) * radToDeg
    }

    private fun angleBetween3D(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
    ): Float {
        val ma = sqrt(ax * ax + ay * ay + az * az)
        val mb = sqrt(bx * bx + by * by + bz * bz)
        if (ma < 1e-4f || mb < 1e-4f) return 180f
        val cosA = ((ax * bx + ay * by + az * bz) / (ma * mb)).coerceIn(-1f, 1f)
        return acos(cosA) * radToDeg
    }

    private fun gaussian(x: Float, mu: Float, sigma: Float): Float {
        val z = (x - mu) / sigma.coerceAtLeast(1e-3f)
        return exp(-0.5f * z * z)
    }

    private fun resetAutoCalibAccumulators() {
        autoCalibHoldMs = 0L
        autoCalibHipSum = 0f
        autoCalibShoulderSum = 0f
        autoCalibTorsoSum = 0f
        autoCalibCount = 0
        prevAutoCalibHipDown = Float.NaN
        prevAutoCalibTorso = Float.NaN
    }

    fun reset(keepCalibration: Boolean = false) {
        for (i in 0 until LANDMARK_COUNT) {
            normInit[i] = false
            worldInit[i] = false
        }
        prevTimestampMs = Long.MIN_VALUE
        firstSessionFrameMs = Long.MIN_VALUE
        setupLowerOccludedStillMs = 0L
        setupLowerOcclusionTipTriggered = false
        if (!keepCalibration) {
            hasStandingCalibration = false
            standingHipY = 0.50f
            standingShoulderY = 0.28f
            standingTorsoLen = 0.22f
        }
        resetAutoCalibAccumulators()
        lastTorsoInclinationDeg = 0f
        lastHipFlexionDeg = 0f
        lastKneeAngleDeg = 175f
        lastHipDropNorm = 0f
        lastHeadBelowHip = false
        lastHipDown = null
        lastTorsoLen2D = 0f
        isCameraStandUpConfirmed = false
        lastOcclusionState = OcclusionState.LOST
        lastBodySpeedNormPerSec = 0f
        cameraStillDurationMs = 0L
        prevRawBodyInit = false
        prevRawHasHip = false
        emaBodySpeedTorsoPerSec = 0f
        belief.reset()
    }

    companion object {
        private const val LANDMARK_COUNT: Int = 33
        private const val AUTO_CALIB_HOLD_MS: Long = 2_000L
        private const val LOWER_OCCLUDED_AUTO_CALIB_HOLD_MS: Long = 800L
        private const val SETUP_OCCLUSION_TIP_WINDOW_MS: Long = 5_000L
        private const val SETUP_OCCLUSION_TIP_HOLD_MS: Long = 1_000L

        /**
         * Maps device-frame gravity (`+X` right, `+Y` up, `+Z` out of screen toward user; upright portrait = `(0, +g, 0)`)
         * into the displayed upright camera frame expected by [evaluate].
         *
         * - Rotates `(rawGx, rawGy)` by [displayRotationDeg] (`0`, `90`, `180`, `270` matching `Surface.ROTATION_*`).
         * - Does NOT negate `X` for front camera because `CameraPoseView` already mirrors X horizontally
         *   so both rear and mirrored-front previews match screen `(right, up)` axes.
         * - Negates `Z` for front camera because the front lens faces `+Z` (opposite the rear lens `-Z`),
         *   keeping 3D world-landmark `down3` aligned when the phone leans back.
         *
         * Zero heap allocations: writes `(gx, gy, gz)` into [out] (length >= 3).
         */
        fun mapGravityForCamera(
            rawGx: Float,
            rawGy: Float,
            rawGz: Float,
            displayRotationDeg: Int,
            isFrontCamera: Boolean,
            out: FloatArray,
        ) {
            val rot = ((displayRotationDeg % 360) + 360) % 360
            val dx: Float
            val dy: Float
            when (rot) {
                90 -> {
                    dx = -rawGy
                    dy = rawGx
                }
                180 -> {
                    dx = -rawGx
                    dy = -rawGy
                }
                270 -> {
                    dx = rawGy
                    dy = -rawGx
                }
                else -> {
                    dx = rawGx
                    dy = rawGy
                }
            }
            out[0] = dx
            out[1] = dy
            out[2] = if (isFrontCamera) -rawGz else rawGz
        }
    }
}
