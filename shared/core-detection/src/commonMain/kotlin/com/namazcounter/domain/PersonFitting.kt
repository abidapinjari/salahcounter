package com.namazcounter.domain

/**
 * Detects whether the person praying fits comfortably within the camera frame.
 *
 * Ensures the camera focuses on a ~1.5 meter buffer around the worshipper across all
 * prayer postures (Qiyam, Ruku, Sajda, Jalsa) without over-zooming out into wide room space,
 * which could capture bystanders or introduce false detections.
 */
object PersonFittingDetector {
    /** Minimum confidence score for a landmark to be considered valid (aligned with PostureClassifier). */
    const val MIN_VISIBILITY = 0.36f

    /** Safety border margin (5% from edge). Confident landmarks beyond this need zoom adjustment. */
    const val EDGE_MARGIN = 0.05f

    /** Focused zone margin (~15% from edge, representing a ~1.5m buffer envelope around the worshipper). */
    const val FOCUSED_MARGIN_X = 0.15f
    const val FOCUSED_MARGIN_Y = 0.12f

    /** Maximum allowed body span across the frame (85%). */
    const val MAX_SPAN = 0.85f

    /** Floor limit for zoom ratio to prevent opening up ultra-wide background gaps. */
    const val SAFE_MIN_ZOOM_RATIO = 0.70f

    /**
     * Checks if the frame already has ample buffer (~1.5m) around the person.
     * When true, zooming out further is prohibited to avoid framing bystanders.
     */
    fun hasExcessiveGap(frame: PoseFrame?): Boolean {
        if (frame == null) return false
        val landmarks = frame.landmarks
        var visibleCount = 0
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until landmarks.size) {
            val lm = landmarks[i]
            if (lm.visibility >= MIN_VISIBILITY) {
                visibleCount++
                if (lm.x < minX) minX = lm.x
                if (lm.x > maxX) maxX = lm.x
                if (lm.y < minY) minY = lm.y
                if (lm.y > maxY) maxY = lm.y
            }
        }
        if (visibleCount < 4) return false

        // If the person is clipping, they do not have ample gap
        if (shouldZoomOut(frame)) return false

        // Must have comfortable margins on ALL four borders (focusing on ~1.5m envelope)
        return minX >= FOCUSED_MARGIN_X && maxX <= (1f - FOCUSED_MARGIN_X) &&
            minY >= FOCUSED_MARGIN_Y && maxY <= (1f - FOCUSED_MARGIN_Y)
    }

    /**
     * Returns true if the person is clipping borders or truncated, indicating the camera
     * needs to adjust zoom to fit the full prayer envelope.
     *
     * Completely face-free: never uses nose/eye visibility (which fails for back-facing,
     * bowed, or hijab/niqab worshippers) and instead estimates head clearance from shoulders + torso.
     */
    fun shouldZoomOut(frame: PoseFrame?): Boolean {
        if (frame == null) return false
        val landmarks = frame.landmarks
        var visibleCount = 0
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until landmarks.size) {
            val lm = landmarks[i]
            if (lm.visibility >= MIN_VISIBILITY) {
                visibleCount++
                if (lm.x < minX) minX = lm.x
                if (lm.x > maxX) maxX = lm.x
                if (lm.y < minY) minY = lm.y
                if (lm.y > maxY) maxY = lm.y
            }
        }
        if (visibleCount < 4) return false

        // 1. Confident landmarks genuinely clipping the edge margin
        if (minX < EDGE_MARGIN || maxX > (1f - EDGE_MARGIN) ||
            minY < EDGE_MARGIN || maxY > (1f - EDGE_MARGIN)) {
            return true
        }

        // 2. Person occupies more than MAX_SPAN of frame width or height
        if ((maxX - minX) > MAX_SPAN || (maxY - minY) > MAX_SPAN) {
            return true
        }

        // 3. Lower body truncated: hips visible, ankles missing, and lowest point near bottom edge
        val lh = frame[PoseIndex.LEFT_HIP]
        val rh = frame[PoseIndex.RIGHT_HIP]
        val hipsVisible = isVisible(lh) || isVisible(rh)
        val anklesVisible = isVisible(frame[PoseIndex.LEFT_ANKLE]) || isVisible(frame[PoseIndex.RIGHT_ANKLE])
        if (hipsVisible && !anklesVisible && maxY > 0.82f) {
            return true
        }

        // 4. Face-free upper body truncation: estimate head crown above shoulders via torso proportion.
        // Never checks NOSE visibility, so back-facing / hijab / bowed worshippers don't falsely zoom out.
        val ls = frame[PoseIndex.LEFT_SHOULDER]?.takeIf { isVisible(it) }
        val rs = frame[PoseIndex.RIGHT_SHOULDER]?.takeIf { isVisible(it) }
        if (ls != null || rs != null) {
            val topShoulderY = when {
                ls != null && rs != null -> minOf(ls.y, rs.y)
                ls != null -> ls.y
                else -> rs?.y ?: 1f
            }
            if (topShoulderY < 0.22f) {
                val visibleLh = lh?.takeIf { isVisible(it) }
                val visibleRh = rh?.takeIf { isVisible(it) }
                val hipY = when {
                    visibleLh != null && visibleRh != null -> (visibleLh.y + visibleRh.y) * 0.5f
                    visibleLh != null -> visibleLh.y
                    visibleRh != null -> visibleRh.y
                    else -> Float.NaN
                }
                val estimatedTorso = if (!hipY.isNaN()) {
                    kotlin.math.abs(hipY - topShoulderY).coerceAtLeast(0.08f)
                } else {
                    ((maxY - minY) * 0.35f).coerceAtLeast(0.08f)
                }
                val estimatedHeadTopY = topShoulderY - estimatedTorso * 0.35f
                if (estimatedHeadTopY < EDGE_MARGIN) {
                    return true
                }
            }
        }

        return false
    }

    /**
     * Backwards compatible check for clipping.
     */
    fun isPersonNotFitting(frame: PoseFrame?): Boolean = shouldZoomOut(frame)

    /**
     * Computes a safe target zoom ratio that accommodates the person without creating
     * large empty gaps that could pull in other people.
     */
    fun calculateSafeZoomRatio(currentZoom: Float, minHardwareZoom: Float, frame: PoseFrame?): Float {
        val effectiveMinZoom = maxOf(minHardwareZoom, SAFE_MIN_ZOOM_RATIO)
        if (currentZoom <= effectiveMinZoom + 0.01f) return currentZoom

        // Gentle, bounded 10% zoom step instead of aggressive 20% drops
        return (currentZoom * 0.90f).coerceAtLeast(effectiveMinZoom)
    }

    private fun isVisible(landmark: Landmark?): Boolean =
        landmark != null && landmark.visibility >= MIN_VISIBILITY
}
