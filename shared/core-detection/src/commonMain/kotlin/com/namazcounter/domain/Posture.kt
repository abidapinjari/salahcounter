package com.namazcounter.domain

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Rule-based posture classifier with strict face-free anatomical rig confirmation.
 *
 * Pure Kotlin stdlib, allocation-free on the hot per-frame path, scale-free, and robust to
 * back-facing / hijab / niqab / side / 3/4 / front views, cropped ankles, chair sitting,
 * disembodied faces, empty rooms, shadows, and furniture clutter.
 */
class PostureClassifier(
    private val minVisibility: Float = 0.5f,
    /** hip-to-ankle vertical distance / torso length above which the person counts as standing. */
    private val standingRatio: Float = 1.15f,
    /** below this ankle ratio the person is low to the ground (sitting or prostrating). */
    private val lowRatio: Float = 1.0f,
    /** hip-to-knee vertical distance / torso length when ankles are cropped out of frame. */
    private val standingKneeRatio: Float = 0.58f,
    /** below this knee-only ratio the person is kneeling/sitting/prostrating. */
    private val lowKneeRatio: Float = 0.42f,
    private val uprightMaxDeg: Float = 35f,
    private val bentMinDeg: Float = 55f,
) {
    /**
     * Last evaluated anatomical rig quality in `0f..1f` (0 when rig confirmation fails).
     * Updated in-place on each [classify] call with zero heap allocation.
     */
    var lastRigQuality: Float = 0f
        private set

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
        val hipX = avgX(lh, rh)
        val hipY = avgY(lh, rh)

        val dx = hipX - shoulderX
        val dy = hipY - shoulderY
        val torso = hypot(dx, dy)
        // A real human praying in the 1.5m-3.0m focus area has torso in [6%, 72%] of frame.
        if (torso < 0.06f || torso > 0.72f) return Posture.UNKNOWN

        // Bilateral width sanity: reject horizontal clutter/furniture hallucinations.
        if (ls != null && rs != null) {
            val shoulderWidth = hypot(ls.x - rs.x, ls.y - rs.y)
            if (shoulderWidth > torso * 2.4f) return Posture.UNKNOWN
        }
        if (lh != null && rh != null) {
            val hipWidth = hypot(lh.x - rh.x, lh.y - rh.y)
            if (hipWidth > torso * 2.2f) return Posture.UNKNOWN
        }

        // Limb continuity sanity: lower-body joints must sit within human skeletal reach of hips.
        val hasAnkles = ankleCount > 0
        val hasKnees = kneeCount > 0
        val ankleX = if (hasAnkles) avgX(la, ra) else 0f
        val ankleY = if (hasAnkles) avgY(la, ra) else 0f
        val kneeX = if (hasKnees) avgX(lk, rk) else 0f
        val kneeY = if (hasKnees) avgY(lk, rk) else 0f

        if (hasAnkles) {
            if (hypot(ankleX - hipX, ankleY - hipY) > torso * 3.2f) return Posture.UNKNOWN
            if ((ankleY - hipY) < -torso * 0.45f) return Posture.UNKNOWN
        }
        if (hasKnees) {
            if (hypot(kneeX - hipX, kneeY - hipY) > torso * 2.1f) return Posture.UNKNOWN
            if ((kneeY - hipY) < -torso * 0.45f) return Posture.UNKNOWN
        }

        // 2. Separate ankle-ratio vs knee-only ratio (prevents cropped ankles turning QIYAM into JALSA).
        val legY = if (hasAnkles) ankleY else kneeY
        // Direct front/back-facing foreshortened Sajda: shoulders drop to/below hip level while
        // knees/ankles remain down near shoulder/mat height (prevents foreshortened torso from
        // inflating kneeRatio/ankleRatio into standing or rejecting as inverted).
        val isForeshortenedSajda = dy <= 0.04f * torso &&
            legY >= hipY - 0.05f * torso &&
            abs(legY - shoulderY) <= maxOf(torso * 1.6f, 0.20f)

        val isStanding: Boolean
        val isLow: Boolean
        if (isForeshortenedSajda) {
            isStanding = false
            isLow = true
        } else if (hasAnkles) {
            val ankleRatio = (ankleY - hipY) / torso
            isStanding = ankleRatio >= standingRatio
            isLow = ankleRatio <= lowRatio
        } else {
            val kneeRatio = (kneeY - hipY) / torso
            isStanding = kneeRatio >= standingKneeRatio
            isLow = kneeRatio <= lowKneeRatio
        }

        // Standing posture cannot have hips far above shoulders (upside-down / inverted glitch).
        if (isStanding && dy < -torso * 0.25f) return Posture.UNKNOWN

        // Compute normalized rig quality in 0..1 based on structural completeness & mean visibility.
        val visSum = vis(ls) + vis(rs) + vis(le) + vis(re) + vis(lw) + vis(rw) +
            vis(lh) + vis(rh) + vis(lk) + vis(rk) + vis(la) + vis(ra)
        val meanVis = (visSum / structuralBodyCount.toFloat()).coerceIn(0f, 1f)
        val completeness = (structuralBodyCount.toFloat() / 8f).coerceIn(0.45f, 1f)
        lastRigQuality = (meanVis * 0.6f + completeness * 0.4f).coerceIn(0f, 1f)

        if (isForeshortenedSajda) return Posture.SAJDA

        // 3. Torso inclination angle: 0 = upright, 90 = horizontal (facing-direction invariant).
        val torsoAngle = Math_toDegrees(atan2(abs(dx), abs(dy)))

        // 4. Non-prayer chair sitting rejection when both knees & ankles are visible:
        // In a chair, torso is upright, thighs stay near horizontal (kneeRatio <= 0.48),
        // while shins hang vertically well below knees ((ankleY - kneeY) / torso >= 0.55).
        // In prayer Jalsa on a mat, knees and ankles sit together at floor level.
        if (isLow && hasAnkles && hasKnees && torsoAngle <= uprightMaxDeg && dy > 0f) {
            val kneeRatio = (kneeY - hipY) / torso
            val shinDropRatio = (ankleY - kneeY) / torso
            val ankleRatio = (ankleY - hipY) / torso
            if (kneeRatio <= 0.48f && shinDropRatio >= 0.55f && ankleRatio >= 0.55f) {
                lastRigQuality *= 0.35f
                return Posture.UNKNOWN
            }
        }

        val hasWrists = wristCount > 0
        val wristY = if (hasWrists) avgY(lw, rw) else 0f

        return when {
            isStanding -> when {
                torsoAngle <= uprightMaxDeg -> Posture.QIYAM
                torsoAngle >= bentMinDeg -> Posture.RUKU
                // 3/4 or front/back view foreshortened Ruku: moderate torso bow + hands resting near knees.
                torsoAngle >= 42f && hasWrists && hasKnees &&
                    abs(wristY - kneeY) <= 0.38f * torso &&
                    wristY >= hipY + 0.15f * torso -> Posture.RUKU
                else -> Posture.UNKNOWN
            }
            isLow -> when {
                // Shoulders physically dropped to/below hip height while low -> unmistakable Sajda
                // (also handles direct front/back-facing foreshortened Sajda where dx ~ 0).
                dy <= 0.04f * torso -> Posture.SAJDA
                torsoAngle <= uprightMaxDeg -> Posture.JALSA
                else -> Posture.SAJDA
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

    private fun vis(lm: Landmark?): Float = lm?.visibility ?: 0f

    private fun Math_toDegrees(rad: Float): Float = (rad * 180.0 / 3.141592653589793).toFloat()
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
        // Sajda and Ruku require at least 700ms to prevent transient glitch triggers
        val requiredHold = if (raw == Posture.SAJDA || raw == Posture.RUKU) 700L else minHoldMs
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
