package com.namazcounter.domain

/**
 * Detects whether the person praying fits comfortably within the camera frame.
 *
 * Ensures the camera focuses on a ~1.5 meter buffer around the worshipper across all
 * prayer postures (Qiyam, Ruku, Sajda, Jalsa) without over-zooming out into wide room space,
 * which could capture bystanders or introduce false detections.
 */
object PersonFittingDetector {
    /** Minimum confidence score for a landmark to be considered valid. */
    const val MIN_VISIBILITY = 0.45f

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
        val visible = frame.landmarks.filter { it.visibility >= MIN_VISIBILITY }
        if (visible.size < 4) return false

        // If the person is clipping, they do not have ample gap
        if (shouldZoomOut(frame)) return false

        val minX = visible.minOf { it.x }
        val maxX = visible.maxOf { it.x }
        val minY = visible.minOf { it.y }
        val maxY = visible.maxOf { it.y }

        // Must have comfortable margins on ALL four borders (focusing on ~1.5m envelope)
        val safeMarginsOnAllSides = minX >= FOCUSED_MARGIN_X && maxX <= (1f - FOCUSED_MARGIN_X) &&
            minY >= FOCUSED_MARGIN_Y && maxY <= (1f - FOCUSED_MARGIN_Y)

        return safeMarginsOnAllSides
    }

    /**
     * Returns true if the person is clipping borders or truncated, indicating the camera
     * needs to adjust zoom to fit the full prayer envelope.
     */
    fun shouldZoomOut(frame: PoseFrame?): Boolean {
        if (frame == null) return false
        val visible = frame.landmarks.filter { it.visibility >= MIN_VISIBILITY }
        if (visible.size < 4) return false

        val minX = visible.minOf { it.x }
        val maxX = visible.maxOf { it.x }
        val minY = visible.minOf { it.y }
        val maxY = visible.maxOf { it.y }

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
        val hipsVisible = isVisible(frame[PoseIndex.LEFT_HIP]) || isVisible(frame[PoseIndex.RIGHT_HIP])
        val anklesVisible = isVisible(frame[PoseIndex.LEFT_ANKLE]) || isVisible(frame[PoseIndex.RIGHT_ANKLE])
        if (hipsVisible && !anklesVisible && maxY > 0.82f) {
            return true
        }

        // 4. Upper body truncated: shoulders visible, nose missing, and highest point near top edge
        val shouldersVisible = isVisible(frame[PoseIndex.LEFT_SHOULDER]) || isVisible(frame[PoseIndex.RIGHT_SHOULDER])
        val noseVisible = isVisible(frame[PoseIndex.NOSE])
        if (shouldersVisible && !noseVisible && minY < 0.18f) {
            return true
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
        val target = (currentZoom * 0.90f).coerceAtLeast(effectiveMinZoom)
        return target
    }

    private fun isVisible(landmark: Landmark?): Boolean =
        landmark != null && landmark.visibility >= MIN_VISIBILITY
}
