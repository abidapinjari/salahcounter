package com.namazcounter.domain.fusion

/**
 * Camera-mode visibility and occlusion classification of the locked worshipper.
 *
 * Pure Kotlin stdlib enum used on the hot camera path with zero heap allocations.
 */
enum class OcclusionState {
    /** Upper body, hips, and at least knees or ankles are visible. */
    FULL,

    /** Shoulders and hips are visible, while knees and ankles are hidden (e.g. chair/table/mat roll in front). */
    LOWER_OCCLUDED,

    /** Only shoulders and nose/head are visible; hips and lower body are occluded. */
    UPPER_ONLY,

    /** Locked target is absent from the current frame while tracker occlusion memory says still present. */
    TARGET_OCCLUDED,

    /** No target pose available and no active tracker memory. */
    LOST;

    val hasUsablePose: Boolean
        get() = this == FULL || this == LOWER_OCCLUDED || this == UPPER_ONLY
}

/**
 * Classifies per-frame camera visibility into an [OcclusionState] without heap allocation.
 */
fun classifyCameraOcclusion(
    hasTargetFrame: Boolean,
    targetMemoryActive: Boolean,
    shVis: Float,
    hipVis: Float,
    kneeVis: Float,
    ankleVis: Float,
    noseVis: Float,
    minVis: Float = 0.25f,
): OcclusionState {
    if (!hasTargetFrame) {
        return if (targetMemoryActive) OcclusionState.TARGET_OCCLUDED else OcclusionState.LOST
    }
    val hasShoulders = shVis >= minVis
    val hasHips = hipVis >= minVis
    val hasLower = kneeVis >= minVis || ankleVis >= minVis
    val hasNose = noseVis >= minVis

    return when {
        hasShoulders && hasHips && hasLower -> OcclusionState.FULL
        hasShoulders && hasHips -> OcclusionState.LOWER_OCCLUDED
        hasShoulders && hasNose -> OcclusionState.UPPER_ONLY
        targetMemoryActive -> OcclusionState.TARGET_OCCLUDED
        else -> OcclusionState.LOST
    }
}
