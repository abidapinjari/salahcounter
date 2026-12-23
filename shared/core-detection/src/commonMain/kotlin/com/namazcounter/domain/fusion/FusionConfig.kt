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

    // B9: State machine hysteresis & dwell guards
    val enterP: Float = 0.70f,
    val exitP: Float = 0.40f,
    val exitHoldMs: Long = 250L,
    @Deprecated("Unused in motion-first and event-driven V3; kept for binary/config compatibility.")
    val holdQiyamMs: Long = 500L,
    @Deprecated("Unused in motion-first and event-driven V3; kept for binary/config compatibility.")
    val holdRukuMs: Long = 600L,
    @Deprecated("Unused in motion-first and event-driven V3; kept for binary/config compatibility.")
    val holdSajdaMs: Long = 700L,
    @Deprecated("Unused in motion-first and event-driven V3; kept for binary/config compatibility.")
    val holdJalsaMs: Long = 400L,
    val maxDwellGuardMs: Long = 180_000L,

    // B9: Observed rise (SAJDA_1 -> JALSA) & stand-up rules (legacy fixed-angle path only)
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
    @Deprecated("Unused in event-driven V3; kept for binary/config compatibility.")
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
    @Deprecated("Unused in motion-first and event-driven V3; kept for binary/config compatibility.")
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

    // Motion-first HOLD/MOVE segmenter limits (noise floors, hysteresis, & safety limits ONLY — NO posture angles!)
    /** Minimum gyro noise floor (rad/s) derived from typical stationary MEMS gyro RMS (~0.015 rad/s × ~2.5). */
    val mfGyroNoiseMinRad: Float = 0.04f,
    /** Upper safety clamp on learned gyro noise floor (rad/s) so real moves never look still. */
    val mfGyroNoiseMaxRad: Float = 0.35f,
    /** Minimum smoothed linear-accel noise floor (m/s²) derived from stationary MEMS lin-accel residual (~0.03 m/s² × ~2.5). */
    val mfLinNoiseMinMps2: Float = 0.08f,
    /** Upper safety clamp on learned smoothed linear-accel noise floor (m/s²). */
    val mfLinNoiseMaxMps2: Float = 0.45f,
    /** Hysteresis multiplier to ENTER a HOLD (below noiseFloor * mult). */
    val mfHoldEnterMult: Float = 2.8f,
    /** Hysteresis multiplier to EXIT a HOLD (above noiseFloor * mult). */
    val mfHoldExitMult: Float = 4.2f,
    /** Minimum duration (ms) for a stable stillness HOLD (~200 ms prevents intra-move zero crossings from splitting). */
    val mfMinHoldMs: Long = 200L,
    /** Maximum brief blip (ms) bridged inside an active HOLD so small body fidgets do not split a Sajda. */
    val mfJitterBridgeMs: Long = 160L,
    /** Maximum duration (ms) for a single integrated MOVE buffer before safety split (8 s covers slow transitions). */
    val mfMaxMoveMs: Long = 8_000L,
    /** Minimum physical vertical descent (m) to start a LOW_PHASE before personal descent is learned (safety floor only). */
    val mfMinDescentFloorM: Float = 0.14f,
    /** Minimum physical gravity-direction change (deg) between two holds to count as a real body-pose change before learning (sensor noise floor only). */
    val mfMinGravChangeFloorDeg: Float = 12f,
    /** Minimum vertical displacement (m) for a move to provide vertical-signal support (integrator noise floor). */
    val mfMinVertMoveFloorM: Float = 0.06f,
    /** Turning-point detection minimum duration (ms) so fast reversals inside a continuous move synthesize a short hold. */
    val mfTurningPointMinMs: Long = 140L,
    /** Maximum duration (ms) of a move with abrupt rotation spike or tiny height change to flag as a phone slip. */
    val mfSlipMaxVertM: Float = 0.09f,
    /** Peak gyro rate (rad/s) above which an abrupt intra-move twist is flagged as a likely loose-pocket slip (~487 deg/s; brisk 113 deg chest bow in 0.5 s peaks near 7.4 rad/s). */
    val mfSlipPeakGyroRad: Float = 8.5f,
    /** Minimum ambient vibration noise-floor multiplier on Prayer Mat (7.0 * E[|noise|] ~= 5.6 sigma) to reject single-sample noise spikes while passing real floor bumps. */
    val mfMatBumpNoiseMult: Float = 7.0f,
    /** Minimum floor-bump safety threshold (m/s²) on Prayer Mat even on ultra-quiet sensors. */
    val mfMatBumpAbsMinMps2: Float = 0.06f,

    // Step 10: Multi-sensor fusion, adaptive accel-only gravity, hold-to-hold barometer, & camera phone-move guard
    /** Time constant (s) for accel-only synthetic gravity LPF while moving (0.85 s avoids absorbing 0.6-1.2 s body accelerations). */
    val accelOnlyGravLpfTauSec: Float = 0.85f,
    /** Faster time constant (s) for accel-only synthetic gravity LPF while near 1g/still so new hold tilts settle quickly. */
    val accelOnlyGravStillTauSec: Float = 0.25f,
    /** Maximum sensor sample age (ms) considered fresh across all hardware channels (aligned with existing 1.5 s baro guard). */
    val sensorMaxAgeMs: Long = 1_500L,
    /** Maximum age (ms) of a standing hold barometer baseline used for hold-to-hold confirmation (2 min limits room HVAC drift). */
    val baroHoldMaxAgeMs: Long = 120_000L,
    /** Minimum raw barometer samples inside a still hold before computing a hold mean pressure. */
    val baroHoldMinSamples: Int = 2,
    /** Minimum standing-to-floor barometer height delta (m) needed to offer confirmation (~0.034 hPa; below typical HVAC noise). */
    val baroConfirmDeltaM: Float = 0.28f,
    /** Bounded confidence adjustment (dimensionless) from confirming/contradicting hold-to-hold barometer (never blocks/counts). */
    val baroConfidenceBonus: Float = 0.08f,
    /** Maximum plausible room pressure drift rate (hPa/min) used to flag rapid weather/HVAC shifts as low quality. */
    val baroMaxDriftHpaPerMin: Float = 0.25f,
    /** Initial learned standing tilt tolerance (deg) before personal variance is observed (physical sway + loose pocket allowance). */
    val mfStandTiltDefaultTolDeg: Float = 25f,
    /** Lower safety clamp (deg) on learned standing tilt tolerance so tiny posture shifts never break standing matching. */
    val mfStandTiltMinTolDeg: Float = 15f,
    /** Upper safety clamp (deg) on learned standing tilt tolerance so deep bows never look upright. */
    val mfStandTiltMaxTolDeg: Float = 65f,
    /** Multiplier on vertical floor allowing strong vertical-only BODY_MOVE when gravity/gyro are missing or contradicted. */
    val mfStrongVertSoloMult: Float = 2.0f,
    /** Bounded log-odds magnitude cap per sensor group (prevents any single sensor/group from imposing an unlimited veto). */
    val mfGroupLogOddsCap: Float = 3.0f,
    /** Phone gyro magnitude (rad/s, ~20 deg/s) indicating a camera-mode device itself was bumped or repositioned. */
    val cameraPhoneMoveGyroRad: Float = 0.35f,
    /** Phone linear accel magnitude (m/s²) indicating a camera-mode device itself was bumped or moved. */
    val cameraPhoneMoveLinMps2: Float = 0.80f,
    /** Pause/re-reference duration (ms) after detecting camera device movement/bump. */
    val cameraPhoneRerefMs: Long = 1_200L,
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
