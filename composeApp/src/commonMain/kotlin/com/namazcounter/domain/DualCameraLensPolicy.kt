package com.namazcounter.domain

/**
 * User-selectable camera lens policy for dual-camera devices (especially iPhone Duo
 * close-range prayer framing with 0.5x Ultra-Wide + 1x Wide optics).
 */
enum class CameraLensMode {
    /** Automatically switches between Wide (1x) and Ultra-Wide (0.5x) based on worshipper proximity. */
    AUTO,
    /** Locks to the primary Wide (1x) lens. */
    WIDE,
    /** Locks to the Ultra-Wide (0.5x) lens for tight spaces / close-range prayer mats. */
    ULTRA_WIDE,
    ;

    fun next(): CameraLensMode = when (this) {
        AUTO -> ULTRA_WIDE
        ULTRA_WIDE -> WIDE
        WIDE -> AUTO
    }
}

/**
 * Currently active physical camera lens delivering pose frames.
 */
enum class ActivePhysicalLens {
    WIDE,
    ULTRA_WIDE,
}

/**
 * Live dual-camera hardware capabilities and lens state surfaced to the Session HUD.
 */
data class DualCameraCapabilities(
    val supportsUltraWide: Boolean = false,
    val isDuoFormFactor: Boolean = false,
    val activeLens: ActivePhysicalLens = ActivePhysicalLens.WIDE,
    val lensMode: CameraLensMode = CameraLensMode.AUTO,
    val autoSwitchedCloseRange: Boolean = false,
)

/**
 * Result of a single close-range lens evaluation tick (allocation-friendly value container).
 */
data class LensSwitchDecision(
    val targetLens: ActivePhysicalLens,
    val switched: Boolean,
    val autoSwitchedCloseRange: Boolean,
)

/**
 * Identifies iPhone Duo / dual-screen square-ish unfolded bounds or narrow folded cover screens
 * where close-range ultra-wide auto-switching dramatically improves full-body prayer framing.
 */
fun isIPhoneDuoFormFactor(widthDp: Float, heightDp: Float): Boolean {
    val safeW = widthDp.coerceAtLeast(1f)
    val safeH = heightDp.coerceAtLeast(1f)
    val minDim = minOf(safeW, safeH)
    val maxDim = maxOf(safeW, safeH)
    val aspectRatio = maxDim / minDim
    // Unfolded dual-screen iPhone Duo (e.g. ~640..740 x ~720..880dp, near-square aspect <= 1.45,
    // excluding wide flat tablets like 1024x768 or 1180x820) or compact folded outer cover (< 360dp).
    val isUnfoldedDuo = minDim in 560f..740f && maxDim <= 900f && aspectRatio <= 1.45f
    val isNarrowCover = minDim < 360f
    return isUnfoldedDuo || isNarrowCover
}

/**
 * Deterministic, hot-path-safe close-range lens auto-switcher for iPhone Duo and dual-camera iOS devices.
 *
 * - In [CameraLensMode.AUTO]: switches `WIDE -> ULTRA_WIDE` when the locked worshipper is close
 *   enough to clip frame borders or exceed Duo close-range fill ratios for [CLOSE_RANGE_ENTER_FRAMES]
 *   consecutive frames, preventing head/ankle truncation during Qiyam, Ruku, and Sajda.
 * - Uses strict hysteresis (`[MIN_ULTRA_WIDE_HOLD_MS]` + `[FAR_RANGE_EXIT_FRAMES]` frames with
 *   generous margins and compact body span) before stepping back `ULTRA_WIDE -> WIDE`, eliminating
 *   mid-prayer lens hunting.
 * - In [CameraLensMode.WIDE] or [CameraLensMode.ULTRA_WIDE]: obeys manual selection immediately.
 */
class CloseRangeLensAutoSwitcher {
    companion object {
        const val CLOSE_RANGE_ENTER_FRAMES = 3
        const val FAR_RANGE_EXIT_FRAMES = 10
        const val SWITCH_COOLDOWN_MS = 2_500L
        const val MIN_ULTRA_WIDE_HOLD_MS = 6_000L

        // Proactive close-range body-fill thresholds on iPhone Duo form factors
        const val DUO_CLOSE_SPAN_Y = 0.74f
        const val DUO_CLOSE_SPAN_X = 0.68f

        // Conservative return-to-wide thresholds when worshipper is comfortably far (~2.5m+)
        const val FAR_RETURN_MAX_SPAN_Y = 0.44f
        const val FAR_RETURN_MAX_SPAN_X = 0.36f

        private val STAY_WIDE = LensSwitchDecision(ActivePhysicalLens.WIDE, switched = false, autoSwitchedCloseRange = false)
        private val SWITCH_WIDE = LensSwitchDecision(ActivePhysicalLens.WIDE, switched = true, autoSwitchedCloseRange = false)
        private val STAY_ULTRA_MANUAL = LensSwitchDecision(ActivePhysicalLens.ULTRA_WIDE, switched = false, autoSwitchedCloseRange = false)
        private val STAY_ULTRA_AUTO = LensSwitchDecision(ActivePhysicalLens.ULTRA_WIDE, switched = false, autoSwitchedCloseRange = true)
        private val SWITCH_ULTRA_MANUAL = LensSwitchDecision(ActivePhysicalLens.ULTRA_WIDE, switched = true, autoSwitchedCloseRange = false)
        private val SWITCH_ULTRA_AUTO = LensSwitchDecision(ActivePhysicalLens.ULTRA_WIDE, switched = true, autoSwitchedCloseRange = true)
    }

    var currentLens: ActivePhysicalLens = ActivePhysicalLens.WIDE
        private set
    var autoSwitchedCloseRange: Boolean = false
        private set

    private var closeRangeStreak = 0
    private var farRangeStreak = 0
    private var lastSwitchMs = Long.MIN_VALUE / 4

    fun reset(initialLens: ActivePhysicalLens = ActivePhysicalLens.WIDE) {
        currentLens = initialLens
        autoSwitchedCloseRange = false
        closeRangeStreak = 0
        farRangeStreak = 0
        lastSwitchMs = Long.MIN_VALUE / 4
    }

    private fun stayDecision(): LensSwitchDecision = when {
        currentLens == ActivePhysicalLens.WIDE -> STAY_WIDE
        autoSwitchedCloseRange -> STAY_ULTRA_AUTO
        else -> STAY_ULTRA_MANUAL
    }

    fun evaluate(
        frame: PoseFrame?,
        nowMs: Long,
        lensMode: CameraLensMode,
        supportsUltraWide: Boolean,
        isDuoFormFactor: Boolean,
    ): LensSwitchDecision {
        if (!supportsUltraWide) {
            val switched = currentLens != ActivePhysicalLens.WIDE
            currentLens = ActivePhysicalLens.WIDE
            autoSwitchedCloseRange = false
            closeRangeStreak = 0
            farRangeStreak = 0
            return if (switched) SWITCH_WIDE else STAY_WIDE
        }

        when (lensMode) {
            CameraLensMode.WIDE -> {
                val switched = currentLens != ActivePhysicalLens.WIDE
                currentLens = ActivePhysicalLens.WIDE
                autoSwitchedCloseRange = false
                closeRangeStreak = 0
                farRangeStreak = 0
                if (switched) lastSwitchMs = nowMs
                return if (switched) SWITCH_WIDE else STAY_WIDE
            }
            CameraLensMode.ULTRA_WIDE -> {
                val switched = currentLens != ActivePhysicalLens.ULTRA_WIDE
                currentLens = ActivePhysicalLens.ULTRA_WIDE
                autoSwitchedCloseRange = false
                closeRangeStreak = 0
                farRangeStreak = 0
                if (switched) lastSwitchMs = nowMs
                return if (switched) SWITCH_ULTRA_MANUAL else STAY_ULTRA_MANUAL
            }
            CameraLensMode.AUTO -> Unit
        }

        // AUTO mode: keep current lens stable when frame is empty (avoid hunting during brief occlusions)
        if (frame == null) {
            closeRangeStreak = 0
            farRangeStreak = 0
            return stayDecision()
        }

        // Single-pass allocation-free landmark bounding box scan
        val landmarks = frame.landmarks
        var visibleCount = 0
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until landmarks.size) {
            val lm = landmarks[i]
            if (lm.visibility >= PersonFittingDetector.MIN_VISIBILITY) {
                visibleCount++
                if (lm.x < minX) minX = lm.x
                if (lm.x > maxX) maxX = lm.x
                if (lm.y < minY) minY = lm.y
                if (lm.y > maxY) maxY = lm.y
            }
        }
        if (visibleCount < 4) {
            closeRangeStreak = 0
            farRangeStreak = 0
            return stayDecision()
        }

        val spanX = (maxX - minX).coerceAtLeast(0f)
        val spanY = (maxY - minY).coerceAtLeast(0f)
        val elapsedSinceSwitch = (nowMs - lastSwitchMs).coerceAtLeast(0L)

        if (currentLens == ActivePhysicalLens.WIDE) {
            val needsWideAngle = PersonFittingDetector.shouldZoomOut(frame) ||
                (isDuoFormFactor && (spanY >= DUO_CLOSE_SPAN_Y || spanX >= DUO_CLOSE_SPAN_X))
            if (needsWideAngle) {
                closeRangeStreak++
                farRangeStreak = 0
                if (closeRangeStreak >= CLOSE_RANGE_ENTER_FRAMES && elapsedSinceSwitch >= SWITCH_COOLDOWN_MS) {
                    currentLens = ActivePhysicalLens.ULTRA_WIDE
                    autoSwitchedCloseRange = true
                    closeRangeStreak = 0
                    lastSwitchMs = nowMs
                    return SWITCH_ULTRA_AUTO
                }
            } else {
                closeRangeStreak = 0
            }
        } else {
            // Currently on ULTRA_WIDE: only step back to WIDE if genuinely far for sustained frames
            val clearlyFar = PersonFittingDetector.hasExcessiveGap(frame) &&
                spanY <= FAR_RETURN_MAX_SPAN_Y &&
                spanX <= FAR_RETURN_MAX_SPAN_X
            if (clearlyFar) {
                farRangeStreak++
                closeRangeStreak = 0
                if (farRangeStreak >= FAR_RANGE_EXIT_FRAMES && elapsedSinceSwitch >= MIN_ULTRA_WIDE_HOLD_MS) {
                    currentLens = ActivePhysicalLens.WIDE
                    autoSwitchedCloseRange = false
                    farRangeStreak = 0
                    lastSwitchMs = nowMs
                    return SWITCH_WIDE
                }
            } else {
                farRangeStreak = 0
            }
        }

        return stayDecision()
    }
}
