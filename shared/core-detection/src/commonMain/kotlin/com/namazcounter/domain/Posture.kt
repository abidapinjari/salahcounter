package com.namazcounter.domain

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Rule-based posture classifier with strict face-free anatomical rig confirmation and
 * foreshortening-immune multi-cue fusion.
 *
 * Pure Kotlin stdlib, allocation-free on the hot per-frame path, scale-free, and robust to:
 * - Front-facing, 3/4, back-facing, and side-on camera placements (zero reliance on landmarks 0..10)
 * - 2D torso foreshortening during front-on Ruku & Sajda (normalizes via calibrated standing
 *   reference torso, 3D `Landmark.z` depth lean, and plausible bilateral shoulder/hip width rather
 *   than collapsing on 2D `torso`)
 * - Cropped ankles (`ankleRatio` vs `kneeRatio`), chair sitting, disembodied faces, and clutter.
 */
class PostureClassifier(
    private val minVisibility: Float = 0.36f,
    /** hip-to-ankle vertical distance / normalized torso scale above which the person counts as standing. */
    private val standingRatio: Float = 1.06f,
    /** below this ankle ratio the person is low to the ground (sitting or prostrating). */
    private val lowRatio: Float = 0.98f,
    /** hip-to-knee vertical distance / normalized torso scale when ankles are cropped out of frame. */
    private val standingKneeRatio: Float = 0.54f,
    /** below this knee-only ratio the person is kneeling/sitting/prostrating. */
    private val lowKneeRatio: Float = 0.45f,
    private val uprightMaxDeg: Float = 35f,
    private val bentMinDeg: Float = 55f,
) {
    /**
     * Last evaluated anatomical rig quality in `0f..1f` (0 when rig confirmation fails).
     * Updated in-place on each [classify] call with zero heap allocation.
     */
    var lastRigQuality: Float = 0f
        private set

    /**
     * Online EMA of the worshipper's upright standing 2D torso height (`hipY - shoulderY`).
     * Prevents front-on Ruku / Sajda 2D foreshortening from collapsing scale ratios or tripping
     * width/limb-reach sanity checks.
     */
    private var referenceStandingTorso: Float = 0f

    fun reset() {
        lastRigQuality = 0f
        referenceStandingTorso = 0f
    }

    fun classify(frame: PoseFrame?): Posture {
        lastRigQuality = 0f
        if (frame == null || frame.landmarks.size < PoseIndex.COUNT) return Posture.UNKNOWN

        val ls = visibleOrNull(frame[PoseIndex.LEFT_SHOULDER])
        val rs = visibleOrNull(frame[PoseIndex.RIGHT_SHOULDER])
        val le = visibleOrNull(frame[PoseIndex.LEFT_ELBOW])
        val re = visibleOrNull(frame[PoseIndex.RIGHT_ELBOW])
        val lw = visibleOrNull(frame[PoseIndex.LEFT_WRIST])
        val rw = visibleOrNull(frame[PoseIndex.RIGHT_WRIST])
        val lh = visibleOrNull(frame[PoseIndex.LEFT_HIP])
        val rh = visibleOrNull(frame[PoseIndex.RIGHT_HIP])
        val lk = visibleOrNull(frame[PoseIndex.LEFT_KNEE])
        val rk = visibleOrNull(frame[PoseIndex.RIGHT_KNEE])
        val la = visibleOrNull(frame[PoseIndex.LEFT_ANKLE])
        val ra = visibleOrNull(frame[PoseIndex.RIGHT_ANKLE])

        // 1. Face-Free Anatomical Rig Confirmation (indices 0..10 are NEVER required or counted).
        // Must have structural core: >= 1 shoulder, >= 1 hip, >= 1 lower-body joint (knee or ankle),
        // and at least 4 confident structural body landmarks total.
        val shoulderCount = countPair(ls, rs)
        val hipCount = countPair(lh, rh)
        val kneeCount = countPair(lk, rk)
        val ankleCount = countPair(la, ra)
        val elbowCount = countPair(le, re)
        val wristCount = countPair(lw, rw)
        val structuralBodyCount = shoulderCount + hipCount + kneeCount + ankleCount + elbowCount + wristCount

        if (shoulderCount == 0 || hipCount == 0 || (kneeCount == 0 && ankleCount == 0) || structuralBodyCount < 4) {
            return Posture.UNKNOWN
        }

        val shoulderX = avgX(ls, rs)
        val shoulderY = avgY(ls, rs)
        val shoulderZ = avgZ(ls, rs)
        val hipX = avgX(lh, rh)
        val hipY = avgY(lh, rh)
        val hipZ = avgZ(lh, rh)

        val dx = hipX - shoulderX
        val dy = hipY - shoulderY
        val dz = hipZ - shoulderZ
        val torso2d = hypot(dx, dy)
        val hasDepthZ = abs(shoulderZ) > 0.001f || abs(hipZ) > 0.001f
        val zLeanMag = if (hasDepthZ) abs(dz) else 0f
        val torso3d = if (hasDepthZ) sqrt(dx * dx + dy * dy + dz * dz) else torso2d

        val hasBilateralShoulder = ls != null && rs != null
        val hasBilateralHip = lh != null && rh != null
        val shoulderWidth = if (ls != null && rs != null) hypot(ls.x - rs.x, ls.y - rs.y) else 0f
        val hipWidth = if (lh != null && rh != null) hypot(lh.x - rh.x, lh.y - rh.y) else 0f

        // Detect foreshortened front/back-facing Ruku or Sajda where 2D torso collapses toward 0
        // even though real human bilateral shoulders/hips or 3D Z-lean remain intact.
        val plausibleHumanWidth = (hasBilateralShoulder && shoulderWidth in 0.06f..0.48f) ||
            (hasBilateralHip && hipWidth in 0.05f..0.44f)
        val isCompressedFrontOrBack =
            (referenceStandingTorso > 0.08f && dy <= referenceStandingTorso * 0.58f) ||
                (hasDepthZ && zLeanMag >= maxOf(0.08f, abs(dy) * 0.85f)) ||
                (dy <= 0.09f && plausibleHumanWidth)

        // Foreshortening-immune scale normalizer: never divide width or limb reach by a collapsed 2D torso.
        // Clamped width-inferred torso is ONLY used when bilateral widths sit inside plausible human range,
        // so wide horizontal furniture clutter (e.g. width 0.70 with tiny torso) is still rejected.
        val widthInferredTorso = if (isCompressedFrontOrBack && plausibleHumanWidth) {
            val fromSh = if (hasBilateralShoulder && shoulderWidth <= 0.48f) shoulderWidth / 0.72f else 0f
            val fromHip = if (hasBilateralHip && hipWidth <= 0.44f) hipWidth / 0.55f else 0f
            maxOf(fromSh, fromHip).coerceIn(0.08f, 0.45f)
        } else {
            0f
        }
        val normScale = maxOf(torso3d, referenceStandingTorso, widthInferredTorso)

        // A real human praying in the ~1.2m-3.0m focus area has normalized torso scale in [6%, 72%] of frame.
        if (normScale < 0.06f || normScale > 0.72f) return Posture.UNKNOWN

        // Bilateral width sanity (against foreshortening-immune normScale): rejects wide clutter hallucinations.
        if (hasBilateralShoulder && shoulderWidth > normScale * 2.4f) return Posture.UNKNOWN
        if (hasBilateralHip && hipWidth > normScale * 2.2f) return Posture.UNKNOWN

        // Limb continuity sanity: lower-body joints must sit within human skeletal reach of hips.
        val hasAnkles = ankleCount > 0
        val hasKnees = kneeCount > 0
        val ankleX = if (hasAnkles) avgX(la, ra) else 0f
        val ankleY = if (hasAnkles) avgY(la, ra) else 0f
        val kneeX = if (hasKnees) avgX(lk, rk) else 0f
        val kneeY = if (hasKnees) avgY(lk, rk) else 0f

        if (hasAnkles) {
            if (hypot(ankleX - hipX, ankleY - hipY) > normScale * 3.2f) return Posture.UNKNOWN
            if ((ankleY - hipY) < -normScale * 0.45f) return Posture.UNKNOWN
        }
        if (hasKnees) {
            if (hypot(kneeX - hipX, kneeY - hipY) > normScale * 2.1f) return Posture.UNKNOWN
            if ((kneeY - hipY) < -normScale * 0.45f) return Posture.UNKNOWN
        }

        // 2. Separate ankle-ratio vs knee-only ratio using foreshortening-immune normScale.
        val legY = if (hasAnkles) ankleY else kneeY
        // Direct front/back-facing foreshortened Sajda: shoulders drop to/below hip height while
        // knees/ankles remain near floor/shoulder level.
        val isForeshortenedSajda = dy <= 0.08f * normScale &&
            legY >= hipY - 0.12f * normScale &&
            abs(legY - shoulderY) <= maxOf(normScale * 1.65f, 0.22f)

        val isStanding: Boolean
        val isLow: Boolean
        if (isForeshortenedSajda) {
            isStanding = false
            isLow = true
        } else if (hasAnkles) {
            val ankleRatio = (ankleY - hipY) / normScale
            isStanding = ankleRatio >= standingRatio
            isLow = ankleRatio <= lowRatio
        } else {
            val kneeRatio = (kneeY - hipY) / normScale
            isStanding = kneeRatio >= standingKneeRatio
            isLow = kneeRatio <= lowKneeRatio
        }

        // Standing posture cannot have hips far above shoulders (upside-down / inverted glitch).
        if (isStanding && dy < -normScale * 0.25f) return Posture.UNKNOWN

        // Compute normalized rig quality in 0..1 based on structural completeness & mean visibility.
        val visSum = vis(ls) + vis(rs) + vis(le) + vis(re) + vis(lw) + vis(rw) +
            vis(lh) + vis(rh) + vis(lk) + vis(rk) + vis(la) + vis(ra)
        val meanVis = (visSum / structuralBodyCount.toFloat()).coerceIn(0f, 1f)
        val completeness = (structuralBodyCount.toFloat() / 8f).coerceIn(0.45f, 1f)
        lastRigQuality = (meanVis * 0.6f + completeness * 0.4f).coerceIn(0f, 1f)

        if (isForeshortenedSajda) return Posture.SAJDA

        // 3. Torso inclination angles: 2D (side/3-4 view) and 3D (includes Z-lean when available).
        val torsoAngle2d = toDegrees(atan2(abs(dx), abs(dy)))
        val torsoAngle3d = if (hasDepthZ) {
            toDegrees(atan2(hypot(dx, zLeanMag), abs(dy)))
        } else {
            torsoAngle2d
        }

        // 4. Non-prayer chair sitting rejection when both knees & ankles are visible:
        // In a chair, torso is upright, thighs stay near horizontal (kneeRatio <= 0.48),
        // while shins hang vertically well below knees ((ankleY - kneeY) / normScale >= 0.55).
        // In prayer Jalsa on a mat, knees and ankles sit together at floor level.
        if (isLow && hasAnkles && hasKnees && torsoAngle2d <= uprightMaxDeg && dy > 0f) {
            val kneeRatio = (kneeY - hipY) / normScale
            val shinDropRatio = (ankleY - kneeY) / normScale
            val ankleRatio = (ankleY - hipY) / normScale
            if (kneeRatio <= 0.48f && shinDropRatio >= 0.55f && ankleRatio >= 0.55f) {
                lastRigQuality *= 0.35f
                return Posture.UNKNOWN
            }
        }

        val hasWrists = wristCount > 0
        val hasElbows = elbowCount > 0
        val wristY = if (hasWrists) avgY(lw, rw) else 0f
        val elbowY = if (hasElbows) avgY(le, re) else 0f

        return when {
            isStanding -> {
                // Multi-cue Ruku fusion (side-on, 3/4, front-on, and back-facing — zero face landmarks):
                if (torsoAngle2d >= bentMinDeg) return Posture.RUKU

                var rukuCueScore = 0f
                // Cue A: 3D depth-lean angle (MediaPipe Landmark.z)
                if (hasDepthZ && torsoAngle3d >= bentMinDeg) {
                    rukuCueScore += 1.5f
                } else if (hasDepthZ && zLeanMag >= maxOf(0.08f, normScale * 0.36f)) {
                    rukuCueScore += 1.25f
                }
                // Cue B: Vertical torso compression vs calibrated standing reference or shoulder width
                val compressedVsRef = referenceStandingTorso > 0.08f && dy <= referenceStandingTorso * 0.52f
                val compressedVsWidth = hasBilateralShoulder && shoulderWidth in 0.08f..0.48f &&
                    dy <= shoulderWidth * 0.58f && dy <= 0.16f
                if (compressedVsRef || compressedVsWidth) {
                    rukuCueScore += 1.25f
                }
                // Cue C: Shoulders dropped close to hip height while standing
                if (dy <= 0.28f * normScale) {
                    rukuCueScore += 1.0f
                }
                // Cue D: Wrists resting near knees (classic Ruku hand support)
                val wristsNearKnees = hasWrists && hasKnees &&
                    abs(wristY - kneeY) <= 0.42f * normScale &&
                    wristY >= hipY + 0.10f * normScale
                if (wristsNearKnees) {
                    rukuCueScore += 1.25f
                }
                // Cue E: Elbows dropped near/below hip level while torso is compressed
                if (hasElbows && elbowY >= hipY - 0.08f * normScale && dy <= 0.48f * normScale) {
                    rukuCueScore += 0.85f
                }
                // Cue F: 3/4-angle partial bow (42..55 deg)
                if (torsoAngle2d >= 42f) {
                    rukuCueScore += 0.90f
                }

                when {
                    // Require >= 2 independent cues (score >= 2.0) for foreshortened Ruku confirmation
                    rukuCueScore >= 2.0f -> Posture.RUKU
                    torsoAngle2d <= uprightMaxDeg &&
                        (!hasDepthZ || zLeanMag < 0.45f * normScale) &&
                        (referenceStandingTorso <= 0.08f || dy > referenceStandingTorso * 0.58f) -> {
                        // Gently update standing reference torso scale while clearly upright in Qiyam
                        if (dy in 0.08f..0.55f) {
                            referenceStandingTorso = if (referenceStandingTorso <= 0f) {
                                dy
                            } else {
                                referenceStandingTorso * 0.85f + dy * 0.15f
                            }
                        }
                        Posture.QIYAM
                    }
                    else -> Posture.UNKNOWN
                }
            }
            isLow -> {
                // Multi-cue Sajda vs Jalsa fusion:
                // MediaPipe's Landmark.z depth estimate is noisy and frequently spikes during
                // upright seated Jalsa/Tashahhud; guard 3D depth cues whenever the chest clearly
                // remains elevated above hips in 2D so JALSA is never swallowed by continuous SAJDA.
                val chestRemainsElevated = torsoAngle2d <= 38f &&
                    dy >= 0.16f * normScale &&
                    (referenceStandingTorso <= 0.08f || dy >= referenceStandingTorso * 0.45f)

                var sajdaCues = 0
                if (dy <= 0.08f * normScale) sajdaCues += 2
                if ((!chestRemainsElevated && torsoAngle2d > uprightMaxDeg) ||
                    torsoAngle2d > 38f ||
                    (!chestRemainsElevated && hasDepthZ && torsoAngle3d > 42f)
                ) {
                    sajdaCues += 2
                }
                if (referenceStandingTorso > 0.08f && dy <= referenceStandingTorso * 0.48f) sajdaCues += 1
                if (hasWrists && abs(wristY - shoulderY) <= 0.36f * normScale && dy <= 0.36f * normScale) sajdaCues += 1
                if (!chestRemainsElevated && hasDepthZ && zLeanMag >= maxOf(0.08f, normScale * 0.34f)) sajdaCues += 1

                when {
                    sajdaCues >= 2 -> Posture.SAJDA
                    chestRemainsElevated -> Posture.JALSA
                    torsoAngle2d <= uprightMaxDeg && dy > 0.25f * normScale -> Posture.JALSA
                    sajdaCues >= 1 -> Posture.SAJDA
                    else -> Posture.UNKNOWN
                }
            }
            else -> Posture.UNKNOWN
        }
    }

    private fun visibleOrNull(lm: Landmark?): Landmark? =
        if (lm != null && lm.visibility >= minVisibility) lm else null

    private fun countPair(a: Landmark?, b: Landmark?): Int =
        (if (a != null) 1 else 0) + (if (b != null) 1 else 0)

    private fun avgX(a: Landmark?, b: Landmark?): Float = when {
        a != null && b != null -> (a.x + b.x) * 0.5f
        a != null -> a.x
        b != null -> b.x
        else -> 0f
    }

    private fun avgY(a: Landmark?, b: Landmark?): Float = when {
        a != null && b != null -> (a.y + b.y) * 0.5f
        a != null -> a.y
        b != null -> b.y
        else -> 0f
    }

    private fun avgZ(a: Landmark?, b: Landmark?): Float = when {
        a != null && b != null -> (a.z + b.z) * 0.5f
        a != null -> a.z
        b != null -> b.z
        else -> 0f
    }

    private fun vis(lm: Landmark?): Float = lm?.visibility ?: 0f

    private fun toDegrees(rad: Float): Float = (rad * 180.0 / 3.141592653589793).toFloat()
}

/**
 * Debounces raw postures. A new posture must be seen continuously for [minHoldMs] before it
 * becomes the stable posture. UNKNOWN is tolerated for [graceMs] before the stable posture is dropped.
 */
class PostureStabilizer(
    private val minHoldMs: Long = 600,
    private val graceMs: Long = 1200,
) {
    private var stable = Posture.UNKNOWN
    private var candidate = Posture.UNKNOWN
    private var candidateSince = 0L
    private var lastKnownAt = 0L

    fun update(raw: Posture, nowMs: Long): Posture {
        if (raw == Posture.UNKNOWN) {
            if (stable != Posture.UNKNOWN && nowMs - lastKnownAt > graceMs) stable = Posture.UNKNOWN
            candidate = Posture.UNKNOWN
            return stable
        }
        lastKnownAt = nowMs
        if (raw == stable) {
            candidate = raw
            return stable
        }
        if (raw != candidate) {
            candidate = raw
            candidateSince = nowMs
        }
        // Sajda and Ruku require at least 700ms to prevent transient glitch triggers;
        // rising from a confirmed Sajda into Jalsa commits slightly faster (350ms) so brisk
        // inter-sajda sittings aren't swallowed by sensor/smoothing transition lag.
        val requiredHold = when {
            raw == Posture.SAJDA || raw == Posture.RUKU -> 700L
            stable == Posture.SAJDA && raw == Posture.JALSA -> 350L
            else -> minHoldMs
        }
        if (nowMs - candidateSince >= requiredHold) stable = raw
        return stable
    }

    fun reset() {
        stable = Posture.UNKNOWN
        candidate = Posture.UNKNOWN
        candidateSince = 0L
        lastKnownAt = 0L
    }
}
