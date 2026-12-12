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

    /** Reusable output belief updated in-place by [evaluate]. */
    val belief: PostureBelief = PostureBelief()

    fun setStandingHipReference(hipY: Float, torsoLen: Float = standingTorsoLen) {
        standingHipY = hipY.coerceIn(0.15f, 0.85f)
        standingTorsoLen = torsoLen.coerceIn(0.08f, 0.45f)
        hasStandingCalibration = true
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
    ): PostureBelief {
        if (frame.landmarks.size < LANDMARK_COUNT) {
            belief.reset()
            belief.observedMask = PostureObservedMask.ALL
            return belief
        }

        val dtSec = if (prevTimestampMs != Long.MIN_VALUE && frame.timestampMs > prevTimestampMs) {
            ((frame.timestampMs - prevTimestampMs) / 1000f).coerceIn(0.005f, 0.5f)
        } else {
            1f / 30f
        }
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
        if (shVis < minVis || hipVis < minVis) {
            lastHipDown = null
            belief.reset()
            belief.observedMask = PostureObservedMask.ALL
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
        var reasons = EvidenceReason.NONE

        val kneeVis = maxOf(lk.visibility, rk.visibility)
        val ankleVis = maxOf(la.visibility, ra.visibility)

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

        // Lazy standing calibration when person stands upright with straight knees
        if (!hasStandingCalibration && torsoInclDeg < 22f && (!hasAnkle || kneeAngleDeg > 145f)) {
            standingHipY = hipDown.coerceIn(0.20f, 0.80f)
            standingTorsoLen = torsoLen2D.coerceIn(0.10f, 0.40f)
            hasStandingCalibration = true
        } else if (hasStandingCalibration && torsoInclDeg < 18f && (!hasAnkle || kneeAngleDeg > 155f) &&
            hipDown < standingHipY + standingTorsoLen * 0.15f
        ) {
            // Very gentle standing baseline refinement
            standingHipY = standingHipY * 0.99f + hipDown * 0.01f
            standingTorsoLen = standingTorsoLen * 0.99f + torsoLen2D * 0.01f
        }

        // Relative hip drop normalized by standing torso length (~0 standing, ~0.1 Ruku, ~0.8+ Jalsa/Sajda)
        val refScale = standingTorsoLen.coerceAtLeast(0.10f)
        val hipDropNorm = ((hipDown - standingHipY) / refScale).coerceIn(-0.4f, 2.5f)

        lastTorsoInclinationDeg = torsoInclDeg
        lastHipFlexionDeg = hipFlexDeg
        lastKneeAngleDeg = kneeAngleDeg
        lastHipDropNorm = hipDropNorm
        lastHeadBelowHip = headBelowHip

        // 4. Gaussian feature likelihoods across the 4 observable postures
        // QIYAM: upright torso (~0..20°), straight hips (~0..20°), straight knees (~170°), hipDrop ~ 0
        var lQiyam = gaussian(torsoInclDeg, 8f, 18f) *
            gaussian(hipDropNorm, 0.0f, 0.32f)
        // RUKU: horizontal torso (~75..95°), flexed hips (~85°), straight knees (~165°), hipDrop ~ 0.10
        var lRuku = gaussian(torsoInclDeg, 84f, 20f) *
            gaussian(hipDropNorm, 0.12f, 0.35f)
        // SAJDA: deep torso inclination (~100..150°) OR head below hip, folded knees (~55°), low hips (~0.95)
        var lSajda = gaussian(torsoInclDeg, 120f, 26f) *
            gaussian(hipDropNorm, 0.95f, 0.45f)
        if (headBelowHip && hipDropNorm >= 0.35f) {
            lSajda = maxOf(lSajda, 0.72f * gaussian(hipDropNorm, 0.90f, 0.50f))
        }
        // JALSA: upright torso (~0..28°), flexed hips (~95°), folded knees (~55°), low hips (~0.90)
        var lJalsa = gaussian(torsoInclDeg, 14f, 20f) *
            gaussian(hipDropNorm, 0.90f, 0.40f)

        if (hasKnee) {
            lQiyam *= gaussian(hipFlexDeg, 10f, 24f)
            lRuku *= gaussian(hipFlexDeg, 85f, 24f)
            lSajda *= gaussian(hipFlexDeg, 125f, 30f)
            lJalsa *= gaussian(hipFlexDeg, 95f, 28f)
        }
        if (hasAnkle) {
            lQiyam *= gaussian(kneeAngleDeg, 172f, 22f)
            lRuku *= gaussian(kneeAngleDeg, 165f, 25f)
            lSajda *= gaussian(kneeAngleDeg, 55f, 35f)
            lJalsa *= gaussian(kneeAngleDeg, 55f, 35f)
        }

        // Prevent head-below-hip from accidentally scoring as Jalsa or Ruku
        if (headBelowHip) {
            lJalsa *= 0.15f
            lQiyam *= 0.05f
        }
        // Prevent upright seated Jalsa (chest clearly above hip) from being swallowed by Sajda
        if (!headBelowHip && torsoInclDeg <= 32f && hipDropNorm >= 0.45f) {
            lSajda *= 0.15f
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
        return belief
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

    fun reset(keepCalibration: Boolean = false) {
        for (i in 0 until LANDMARK_COUNT) {
            normInit[i] = false
            worldInit[i] = false
        }
        prevTimestampMs = Long.MIN_VALUE
        if (!keepCalibration) {
            hasStandingCalibration = false
            standingHipY = 0.50f
            standingTorsoLen = 0.22f
        }
        lastTorsoInclinationDeg = 0f
        lastHipFlexionDeg = 0f
        lastKneeAngleDeg = 175f
        lastHipDropNorm = 0f
        lastHeadBelowHip = false
        lastHipDown = null
        belief.reset()
    }

    companion object {
        private const val LANDMARK_COUNT: Int = 33
    }
}
