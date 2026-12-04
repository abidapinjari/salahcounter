package com.namazcounter.domain

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Rule-based posture classifier with strict anatomical and human body plausibility checks.
 * Scale-free, robust to empty rooms, shadows, and background artifacts.
 */
class PostureClassifier(
    private val minVisibility: Float = 0.5f,
    /** hip-to-ankle vertical distance / torso length above which the person counts as standing. */
    private val standingRatio: Float = 1.15f,
    /** below this ratio the person is low to the ground (sitting or prostrating). */
    private val lowRatio: Float = 1.0f,
    private val uprightMaxDeg: Float = 35f,
    private val bentMinDeg: Float = 55f,
) {
    fun classify(frame: PoseFrame?): Posture {
        if (frame == null || frame.landmarks.size < PoseIndex.COUNT) return Posture.UNKNOWN

        // 1. Strict Person Plausibility Check: Filter out empty rooms, noise, and inanimate objects
        val confident = frame.landmarks.filter { it.visibility >= minVisibility }
        if (confident.size < 6) return Posture.UNKNOWN

        val shoulder = mid(frame[PoseIndex.LEFT_SHOULDER], frame[PoseIndex.RIGHT_SHOULDER]) ?: return Posture.UNKNOWN
        val hip = mid(frame[PoseIndex.LEFT_HIP], frame[PoseIndex.RIGHT_HIP]) ?: return Posture.UNKNOWN
        val ankle = mid(frame[PoseIndex.LEFT_ANKLE], frame[PoseIndex.RIGHT_ANKLE])
            ?: mid(frame[PoseIndex.LEFT_KNEE], frame[PoseIndex.RIGHT_KNEE])
            ?: return Posture.UNKNOWN

        val dx = hip.first - shoulder.first
        val dy = hip.second - shoulder.second
        val torso = hypot(dx, dy)
        // A real human praying in the 1.5m-2.5m focus area must have a substantial torso (> 6% of frame)
        if (torso < 0.06f) return Posture.UNKNOWN

        // 0 = perfectly upright, 90 = horizontal. Uses absolute values so it works for either facing direction.
        val torsoAngle = Math_toDegrees(atan2(abs(dx), abs(dy)))
        // vertical distance from hip down to ankle, in torso lengths
        val legRatio = (ankle.second - hip.second) / torso

        return when {
            legRatio >= standingRatio -> when {
                torsoAngle <= uprightMaxDeg -> Posture.QIYAM
                torsoAngle >= bentMinDeg -> Posture.RUKU
                else -> Posture.UNKNOWN
            }
            legRatio <= lowRatio -> if (torsoAngle <= uprightMaxDeg) Posture.JALSA else Posture.SAJDA
            else -> Posture.UNKNOWN
        }
    }

    private fun mid(a: Landmark?, b: Landmark?): Pair<Float, Float>? {
        val ok = listOfNotNull(a, b).filter { it.visibility >= minVisibility }
        if (ok.isEmpty()) return null
        return ok.map { it.x }.average().toFloat() to ok.map { it.y }.average().toFloat()
    }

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
