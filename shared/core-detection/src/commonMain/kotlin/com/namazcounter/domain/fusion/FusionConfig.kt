package com.namazcounter.domain.fusion

/**
 * Selects between the legacy single-angle heuristic sensor/pose pipeline and the
 * Detection V3 multi-sensor fusion engine.
 *
 * Persisted via `AppPreferences` under [PREF_KEY]. Defaults to [V3] for both new
 * and upgraded installs while preserving [LEGACY] for regression verification and
 * debug comparison.
 */
enum class DetectionEngineVersion(val storageKey: String) {
    LEGACY("legacy"),
    V3("v3");

    companion object {
        const val PREF_KEY: String = "detection_engine_version"

        fun fromStorageKey(key: String?): DetectionEngineVersion {
            val normalized = key?.trim() ?: return V3
            return entries.firstOrNull {
                it.storageKey.equals(normalized, ignoreCase = true) ||
                    it.name.equals(normalized, ignoreCase = true)
            } ?: V3
        }
    }
}

/**
 * Centralized configuration for all Detection V3 multi-sensor fusion thresholds,
 * timing windows, hysteresis bands, and calibration bounds.
 *
 * Units:
 * - Frequencies: Hz (`motionRateHz`, `lowRateHz`, `cadenceBandMinHz`, `cadenceBandMaxHz`, One-Euro cutoffs)
 * - Durations: milliseconds (`*Ms`) or seconds (`baroLpfTauSec`)
 * - Angles: degrees (`*Deg`)
 * - Angular rates: rad/s (`stillGyro`, `handlingGyro`)
 * - Linear acceleration: m/s² (`stillLin`, `matFloorImpulse*`, `matFlatMinGravityZ`, `gravityEarthMps2`)
 * - Height / displacement: meters (`*M`, `baroMetersPerHpa`)
 * - Pressure: hPa (`baroNoiseMaxHpa`)
 * - Probabilities & weights: dimensionless `[0, 1]`
 *
 * Coordinate frames:
 * - Motion sensor inputs are in the hardware device frame (`+X` right, `+Y` up, `+Z` out of screen).
 * - Vertical kinematics and gravity-aligned camera features operate in the world frame (`+Z` up).
 * - Calibrated flexion/lateral/twist angles operate in the body-segment frame anchored at Qiyam.
 */
data class FusionConfig(
    // B2/B3: Sampling & gap detection
    val motionRateHz: Int = 50,
    val frameGapFreezeMs: Long = 1_000L,
    val lowRateHz: Float = 10f,
    val lowRateDurationMs: Long = 2_000L,

    // B4: Orientation complementary filter & online hinge learning
    val complementaryGyroAlpha: Float = 0.98f,
    val onlineHingeMinFlexDeg: Float = 40f,

    // B5: Stillness & vertical transition segmentation
    val stillGyro: Float = 0.15f,
    val stillLin: Float = 0.35f,
    val stillWindowMs: Long = 1_000L,
    val transitionMaxMs: Long = 4_000L,
    val transitionCloseStillMs: Long = 150L,

    // Event-driven posture settle & physiological minimum floors (replaces fixed prayer-speed holds)
    val settleMs: Long = 150L,
    val physioFloorQiyamMs: Long = 250L,
    val physioFloorRukuMs: Long = 300L,
    val physioFloorSajdaMs: Long = 350L,
    val physioFloorJalsaMs: Long = 200L,
    val cameraSettleSpeedNormPerSec: Float = 0.28f,

    // B9: State machine hysteresis & dwell guards (legacy hold fields retained for backwards config compatibility)
    val enterP: Float = 0.70f,
    val exitP: Float = 0.40f,
    val exitHoldMs: Long = 250L,
    val holdQiyamMs: Long = 500L,
    val holdRukuMs: Long = 600L,
    val holdSajdaMs: Long = 700L,
    val holdJalsaMs: Long = 400L,
    val maxDwellGuardMs: Long = 180_000L,

    // B9: Observed rise (SAJDA_1 -> JALSA) & stand-up rules
    val riseMinFlexDeg: Float = 40f,
    val riseMinHeightM: Float = 0.25f,
    val riseMinMs: Long = 200L,
    val standUpMinHeightChestM: Float = 0.30f,
    val standUpMaxThighFlexDeg: Float = 30f,
    val standUpHoldMs: Long = 250L,

    // B6: Activity gate (walking, handling, transient pocket bump, not-in-place)
    val walkSteps: Int = 3,
    val walkStepWindowMs: Long = 4_000L,
    val cadenceBandMinHz: Float = 1.4f,
    val cadenceBandMaxHz: Float = 2.4f,
    val cadenceAcfMin: Float = 0.50f,
    val walkReleaseMs: Long = 3_000L,
    val handlingLeanDeg: Float = 35f,
    val handlingGyro: Float = 1.5f,
    val handlingLuxRatio: Float = 3.0f,
    val handlingSigMotionWindowMs: Long = 3_000L,
    val pocketBumpMaxMs: Long = 400L,
    val pocketBumpMaxOrientDeg: Float = 15f,
    val contaminateMs: Long = 1_500L,
    val notInPlaceTimeoutMs: Long = 5_000L,
    val matFlatMinGravityZ: Float = 8.2f,

    // B8: Calibration separation & bounded online adaptation
    val anchorMinSepDeg: Float = 25f,
    val anchorMinSepM: Float = 0.25f,
    val adaptAlpha: Float = 0.02f,
    val adaptMaxDeg: Float = 10f,
    val adaptMaxM: Float = 0.15f,
    val adaptMinConfidence: Float = 0.85f,
    val calibrationHoldMs: Long = 3_000L,
    val quickReanchorHoldMs: Long = 2_000L,

    // B9: Rakat timing plausibility & confidence scoring
    val minRakatMs: Long = 4_000L,
    val tempoFactor: Float = 0.35f,
    val rakatScoreCount: Float = 0.60f,
    val rakatScoreHigh: Float = 0.80f,

    // B7/B9: Prayer mat sajda pair timing, optical shadow hysteresis, floor impulse, object cover guard
    val matHoldSajdaMs: Long = 1_500L,
    val matMinPairSpanMs: Long = 1_800L,
    val matPairGapMinMs: Long = 500L,
    val matPairGapMaxMs: Long = 20_000L,
    val matMinBetweenPairsMs: Long = 2_500L,
    val matShadowEnter: Float = 0.38f,
    val matShadowExit: Float = 0.62f,
    val matLuxRecoveryRatio: Float = 0.55f,
    val matFloorImpulseMin: Float = 0.08f,
    val matFloorImpulseMax: Float = 0.60f,
    // Thick-carpet trade-off: two sajdas with no floor impulse at either onset emit UNCERTAIN_RAKAT rather than counting.
    val matFloorImpulseWindowMs: Long = 1_500L,
    val matCoverMinMs: Long = 60_000L,
    val matCoverLuxRatio: Float = 0.05f,

    // B7/B9: Trouser Ruku low-observability hold & Sajda stillness/height-drop guards
    val trouserRukuMinHoldMs: Long = 600L,
    val trouserHoldSajdaStillMs: Long = 1_200L,
    val trouserSajdaMinDropM: Float = 0.30f,

    // B5: Optional barometer blending
    val baroBlendMax: Float = 0.10f,
    val baroNoiseMaxHpa: Float = 0.04f,
    val baroLpfTauSec: Float = 2.0f,
    val baroMetersPerHpa: Float = 8.3f,
    val baroWindowMs: Long = 2_000L,

    // B7: Camera pose filtering, occlusion bridging, & MediaPipe confidence
    val cameraMinConfidence: Float = 0.55f,
    val oneEuroMinCutoff: Float = 1.0f,
    val oneEuroBeta: Float = 0.007f,
    val oneEuroDCutoff: Float = 1.0f,
    val occlusionBridgeMaxRatio: Float = 1.5f,

    // Physical constants
    val gravityEarthMps2: Float = 9.80665f,
) {
    /** Uniform sample period in milliseconds derived from [motionRateHz]. */
    val frameStepMs: Long
        get() = (1_000L / motionRateHz.coerceAtLeast(1)).coerceAtLeast(1L)

    /** Uniform sample period in seconds derived from [motionRateHz]. */
    val frameStepSec: Float
        get() = 1f / motionRateHz.coerceAtLeast(1).toFloat()

    companion object {
        val DEFAULT: FusionConfig = FusionConfig()
    }
}
