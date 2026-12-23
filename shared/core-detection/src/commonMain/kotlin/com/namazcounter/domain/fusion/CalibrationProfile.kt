package com.namazcounter.domain.fusion

import com.namazcounter.domain.CalibrationTemplates
import com.namazcounter.domain.CaptureSource
import com.namazcounter.domain.Posture
import com.namazcounter.domain.TrackingMode
import kotlin.math.abs
import kotlin.math.sqrt

/** Steps in the guided per-mode Detection V3 calibration wizard. */
enum class CalibrationStep {
    STAND,
    BOW_RUKU,
    PROSTRATE_SAJDA,
    SIT_JALSA,
    PLACE_FLAT,
    MAT_PROSTRATE,
    MAT_SIT_BACK,
    CAMERA_STAND,
    QUICK_REANCHOR,
}

/**
 * Persisted per-mode Detection V3 calibration profile storing quaternion anchors, body-segment
 * flexion means/spreads, relative vertical heights, room illuminance, and standing camera reference.
 *
 * Units:
 * - Flexion anchors & sigmas: `deg`
 * - Height anchors & sigma: `m` (world `+Z` up relative to Qiyam)
 * - Quaternions: unit device->world quaternions
 * - [roomLux]: `lux`
 * - [createdAtMs]: epoch or monotonic `ms`
 *
 * Frame: quaternions in device->world; flexion in calibrated body-segment frame; heights in world frame.
 * Pure Kotlin stdlib string serialization (`encodeToString` / `decodeFromString`) for `AppPreferences`.
 */
data class CalibrationProfile(
    val mode: TrackingMode,
    val qiyamQuat: Quat = Quat.IDENTITY,
    val rukuQuat: Quat? = null,
    val sajdaQuat: Quat? = null,
    val jalsaQuat: Quat? = null,
    val qiyamFlexDeg: Float = 0f,
    val rukuFlexDeg: Float = 82f,
    val sajdaFlexDeg: Float = 125f,
    val jalsaFlexDeg: Float = 12f,
    val qiyamHeightM: Float = 0f,
    val rukuHeightM: Float = -0.20f,
    val sajdaHeightM: Float = -0.95f,
    val jalsaHeightM: Float = -0.48f,
    val qiyamFlexSigmaDeg: Float = 18f,
    val rukuFlexSigmaDeg: Float = 18f,
    val sajdaFlexSigmaDeg: Float = 18f,
    val jalsaFlexSigmaDeg: Float = 18f,
    val heightSigmaM: Float = 0.22f,
    val roomLux: Float = 120f,
    val standingHipHeightNorm: Float = 0.50f,
    val createdAtMs: Long = 0L,
    val version: Int = CURRENT_VERSION,
    val isUserCalibrated: Boolean = false,
) {
    /** Validates that every posture anchor pair used by [mode] is separated by >= 25 deg OR >= 0.25 m. */
    fun validate(config: FusionConfig = FusionConfig.DEFAULT): CalibrationValidationResult {
        return when (mode) {
            TrackingMode.POCKET_CHEST -> {
                if (!pairSeparated(qiyamFlexDeg, qiyamHeightM, rukuFlexDeg, rukuHeightM, config)) {
                    CalibrationValidationResult(false, CalibrationStep.BOW_RUKU, "Ruku too close to Qiyam")
                } else if (!pairSeparated(qiyamFlexDeg, qiyamHeightM, sajdaFlexDeg, sajdaHeightM, config) ||
                    !pairSeparated(rukuFlexDeg, rukuHeightM, sajdaFlexDeg, sajdaHeightM, config)
                ) {
                    CalibrationValidationResult(false, CalibrationStep.PROSTRATE_SAJDA, "Sajda too close to Ruku/Qiyam")
                } else if (!pairSeparated(qiyamFlexDeg, qiyamHeightM, jalsaFlexDeg, jalsaHeightM, config) ||
                    !pairSeparated(sajdaFlexDeg, sajdaHeightM, jalsaFlexDeg, jalsaHeightM, config) ||
                    !pairSeparated(rukuFlexDeg, rukuHeightM, jalsaFlexDeg, jalsaHeightM, config)
                ) {
                    CalibrationValidationResult(false, CalibrationStep.SIT_JALSA, "Jalsa too close to other postures")
                } else {
                    CalibrationValidationResult(true)
                }
            }
            TrackingMode.POCKET_TROUSER -> {
                // Trouser Ruku is low observability and does not gate counting; validate Qiyam, Sajda, Jalsa
                if (!pairSeparated(qiyamFlexDeg, qiyamHeightM, sajdaFlexDeg, sajdaHeightM, config)) {
                    CalibrationValidationResult(false, CalibrationStep.PROSTRATE_SAJDA, "Sajda too close to Qiyam")
                } else if (!pairSeparated(qiyamFlexDeg, qiyamHeightM, jalsaFlexDeg, jalsaHeightM, config) ||
                    !pairSeparated(sajdaFlexDeg, sajdaHeightM, jalsaFlexDeg, jalsaHeightM, config)
                ) {
                    CalibrationValidationResult(false, CalibrationStep.SIT_JALSA, "Jalsa too close to Qiyam/Sajda")
                } else {
                    CalibrationValidationResult(true)
                }
            }
            TrackingMode.PRAYER_MAT -> CalibrationValidationResult(true)
            TrackingMode.CAMERA -> {
                if (standingHipHeightNorm <= 0.05f || standingHipHeightNorm >= 0.98f) {
                    CalibrationValidationResult(false, CalibrationStep.CAMERA_STAND, "Standing hip reference invalid")
                } else {
                    CalibrationValidationResult(true)
                }
            }
        }
    }

    /** Encodes profile into a compact deterministic string suitable for `AppPreferences`. */
    fun encodeToString(): String {
        val sb = StringBuilder(256)
        sb.append("v=").append(version)
        sb.append(";mode=").append(mode.storageKey)
        sb.append(";user=").append(if (isUserCalibrated) "1" else "0")
        sb.append(";ts=").append(createdAtMs)
        sb.append(";qq=").append(encodeQuat(qiyamQuat))
        sb.append(";rq=").append(rukuQuat?.let { encodeQuat(it) } ?: "")
        sb.append(";sq=").append(sajdaQuat?.let { encodeQuat(it) } ?: "")
        sb.append(";jq=").append(jalsaQuat?.let { encodeQuat(it) } ?: "")
        sb.append(";qf=").append(qiyamFlexDeg)
        sb.append(";rf=").append(rukuFlexDeg)
        sb.append(";sf=").append(sajdaFlexDeg)
        sb.append(";jf=").append(jalsaFlexDeg)
        sb.append(";qh=").append(qiyamHeightM)
        sb.append(";rh=").append(rukuHeightM)
        sb.append(";sh=").append(sajdaHeightM)
        sb.append(";jh=").append(jalsaHeightM)
        sb.append(";qfs=").append(qiyamFlexSigmaDeg)
        sb.append(";rfs=").append(rukuFlexSigmaDeg)
        sb.append(";sfs=").append(sajdaFlexSigmaDeg)
        sb.append(";jfs=").append(jalsaFlexSigmaDeg)
        sb.append(";hs=").append(heightSigmaM)
        sb.append(";lux=").append(roomLux)
        sb.append(";hip=").append(standingHipHeightNorm)
        return sb.toString()
    }

    companion object {
        const val CURRENT_VERSION: Int = 1

        fun prefKeyFor(mode: TrackingMode): String = "fusion_calibration_${mode.storageKey}_v$CURRENT_VERSION"

        /** Builds default profile strictly from [CalibrationTemplates.defaultFor] (single source of truth). */
        fun defaultFor(mode: TrackingMode): CalibrationProfile {
            val tpl = CalibrationTemplates.defaultFor(CaptureSource.fromTrackingMode(mode))
            return CalibrationProfile(
                mode = mode,
                qiyamQuat = Quat.IDENTITY,
                qiyamFlexDeg = tpl.qiyamFlexDeg,
                rukuFlexDeg = tpl.rukuFlexDeg,
                sajdaFlexDeg = tpl.sajdaFlexDeg,
                jalsaFlexDeg = tpl.jalsaFlexDeg,
                qiyamHeightM = tpl.qiyamHeightM,
                rukuHeightM = tpl.rukuHeightM,
                sajdaHeightM = tpl.sajdaHeightM,
                jalsaHeightM = tpl.jalsaHeightM,
                qiyamFlexSigmaDeg = tpl.flexSigmaDeg,
                rukuFlexSigmaDeg = tpl.flexSigmaDeg,
                sajdaFlexSigmaDeg = tpl.flexSigmaDeg,
                jalsaFlexSigmaDeg = tpl.flexSigmaDeg,
                heightSigmaM = tpl.heightSigmaM,
                roomLux = 120f,
                standingHipHeightNorm = 0.50f,
                createdAtMs = 0L,
                version = CURRENT_VERSION,
                isUserCalibrated = false,
            )
        }

        fun decodeFromString(encoded: String?): CalibrationProfile? {
            if (encoded.isNullOrBlank()) return null
            val parts = encoded.split(';')
            var version = CURRENT_VERSION
            var mode: TrackingMode? = null
            var isUser = false
            var createdAt = 0L
            var qQuat = Quat.IDENTITY
            var rQuat: Quat? = null
            var sQuat: Quat? = null
            var jQuat: Quat? = null
            var qf: Float? = null; var rf: Float? = null; var sf: Float? = null; var jf: Float? = null
            var qh: Float? = null; var rh: Float? = null; var sh: Float? = null; var jh: Float? = null
            var qfs: Float? = null; var rfs: Float? = null; var sfs: Float? = null; var jfs: Float? = null
            var hs: Float? = null; var lux: Float? = null; var hip: Float? = null

            for (part in parts) {
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val key = part.substring(0, eq)
                val value = part.substring(eq + 1)
                when (key) {
                    "v" -> version = value.toIntOrNull() ?: return null
                    "mode" -> mode = TrackingMode.fromStorageKey(value)
                    "user" -> isUser = value == "1"
                    "ts" -> createdAt = value.toLongOrNull() ?: 0L
                    "qq" -> qQuat = decodeQuat(value) ?: Quat.IDENTITY
                    "rq" -> rQuat = decodeQuat(value)
                    "sq" -> sQuat = decodeQuat(value)
                    "jq" -> jQuat = decodeQuat(value)
                    "qf" -> qf = value.toFloatOrNull()?.takeIf { it.isFinite() }
                    "rf" -> rf = value.toFloatOrNull()?.takeIf { it.isFinite() }
                    "sf" -> sf = value.toFloatOrNull()?.takeIf { it.isFinite() }
                    "jf" -> jf = value.toFloatOrNull()?.takeIf { it.isFinite() }
                    "qh" -> qh = value.toFloatOrNull()?.takeIf { it.isFinite() }
                    "rh" -> rh = value.toFloatOrNull()?.takeIf { it.isFinite() }
                    "sh" -> sh = value.toFloatOrNull()?.takeIf { it.isFinite() }
                    "jh" -> jh = value.toFloatOrNull()?.takeIf { it.isFinite() }
                    "qfs" -> qfs = value.toFloatOrNull()?.takeIf { it.isFinite() }
                    "rfs" -> rfs = value.toFloatOrNull()?.takeIf { it.isFinite() }
                    "sfs" -> sfs = value.toFloatOrNull()?.takeIf { it.isFinite() }
                    "jfs" -> jfs = value.toFloatOrNull()?.takeIf { it.isFinite() }
                    "hs" -> hs = value.toFloatOrNull()?.takeIf { it.isFinite() }
                    "lux" -> lux = value.toFloatOrNull()?.takeIf { it.isFinite() }
                    "hip" -> hip = value.toFloatOrNull()?.takeIf { it.isFinite() }
                }
            }
            val resolvedMode = mode ?: return null
            if (version > CURRENT_VERSION) return null
            val def = defaultFor(resolvedMode)
            return CalibrationProfile(
                mode = resolvedMode,
                qiyamQuat = qQuat,
                rukuQuat = rQuat,
                sajdaQuat = sQuat,
                jalsaQuat = jQuat,
                qiyamFlexDeg = qf ?: def.qiyamFlexDeg,
                rukuFlexDeg = rf ?: def.rukuFlexDeg,
                sajdaFlexDeg = sf ?: def.sajdaFlexDeg,
                jalsaFlexDeg = jf ?: def.jalsaFlexDeg,
                qiyamHeightM = qh ?: def.qiyamHeightM,
                rukuHeightM = rh ?: def.rukuHeightM,
                sajdaHeightM = sh ?: def.sajdaHeightM,
                jalsaHeightM = jh ?: def.jalsaHeightM,
                qiyamFlexSigmaDeg = (qfs ?: def.qiyamFlexSigmaDeg).coerceIn(8f, 35f),
                rukuFlexSigmaDeg = (rfs ?: def.rukuFlexSigmaDeg).coerceIn(8f, 35f),
                sajdaFlexSigmaDeg = (sfs ?: def.sajdaFlexSigmaDeg).coerceIn(8f, 35f),
                jalsaFlexSigmaDeg = (jfs ?: def.jalsaFlexSigmaDeg).coerceIn(8f, 35f),
                heightSigmaM = (hs ?: def.heightSigmaM).coerceIn(0.12f, 0.45f),
                roomLux = (lux ?: def.roomLux).coerceAtLeast(1f),
                standingHipHeightNorm = (hip ?: def.standingHipHeightNorm).coerceIn(0.1f, 0.9f),
                createdAtMs = createdAt,
                version = version,
                isUserCalibrated = isUser,
            )
        }

        private fun encodeQuat(q: Quat): String = "${q.x},${q.y},${q.z},${q.w}"

        private fun decodeQuat(s: String): Quat? {
            if (s.isBlank()) return null
            val p = s.split(',')
            if (p.size != 4) return null
            val x = p[0].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
            val y = p[1].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
            val z = p[2].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
            val w = p[3].toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
            return Quat(x, y, z, w).normalized()
        }

        private fun pairSeparated(
            f1: Float, h1: Float,
            f2: Float, h2: Float,
            config: FusionConfig,
        ): Boolean {
            return abs(f1 - f2) >= config.anchorMinSepDeg || abs(h1 - h2) >= config.anchorMinSepM
        }
    }
}

/** Result of checking inter-anchor separation in [CalibrationProfile.validate]. */
data class CalibrationValidationResult(
    val isValid: Boolean,
    val failedStep: CalibrationStep? = null,
    val reason: String = "",
)

/**
 * Bounded online anchor adapter used during prayer sessions to track gradual fabric/pocket shift
 * without drifting away from the calibrated baseline.
 *
 * Adapts only when hold confidence `>= config.adaptMinConfidence (0.85)` using
 * `anchor = anchor * (1 - adaptAlpha) + observed * adaptAlpha`, clamped to
 * `±adaptMaxDeg (10°)` and `±adaptMaxM (0.15 m)` from the calibrated baseline.
 *
 * Units: flexion in `deg`, height in `m`. Frame: calibrated body-segment + world Z.
 * Zero heap allocations on the hot path.
 */
class OnlineAnchorAdapter(
    private val config: FusionConfig = FusionConfig.DEFAULT,
) {
    private var baseQiyamFlex = 0f; private var baseRukuFlex = 82f
    private var baseSajdaFlex = 125f; private var baseJalsaFlex = 12f
    private var baseQiyamH = 0f; private var baseRukuH = -0.20f
    private var baseSajdaH = -0.95f; private var baseJalsaH = -0.48f

    var qiyamFlexDeg: Float = 0f; private set
    var rukuFlexDeg: Float = 82f; private set
    var sajdaFlexDeg: Float = 125f; private set
    var jalsaFlexDeg: Float = 12f; private set

    var qiyamHeightM: Float = 0f; private set
    var rukuHeightM: Float = -0.20f; private set
    var sajdaHeightM: Float = -0.95f; private set
    var jalsaHeightM: Float = -0.48f; private set

    var qiyamFlexSigmaDeg: Float = 18f; private set
    var rukuFlexSigmaDeg: Float = 18f; private set
    var sajdaFlexSigmaDeg: Float = 18f; private set
    var jalsaFlexSigmaDeg: Float = 18f; private set
    var heightSigmaM: Float = 0.22f; private set
    var roomLux: Float = 120f; private set

    fun loadProfile(profile: CalibrationProfile) {
        baseQiyamFlex = profile.qiyamFlexDeg
        baseRukuFlex = profile.rukuFlexDeg
        baseSajdaFlex = profile.sajdaFlexDeg
        baseJalsaFlex = profile.jalsaFlexDeg
        baseQiyamH = profile.qiyamHeightM
        baseRukuH = profile.rukuHeightM
        baseSajdaH = profile.sajdaHeightM
        baseJalsaH = profile.jalsaHeightM

        qiyamFlexDeg = baseQiyamFlex
        rukuFlexDeg = baseRukuFlex
        sajdaFlexDeg = baseSajdaFlex
        jalsaFlexDeg = baseJalsaFlex
        qiyamHeightM = baseQiyamH
        rukuHeightM = baseRukuH
        sajdaHeightM = baseSajdaH
        jalsaHeightM = baseJalsaH

        qiyamFlexSigmaDeg = profile.qiyamFlexSigmaDeg.coerceAtLeast(10f)
        rukuFlexSigmaDeg = profile.rukuFlexSigmaDeg.coerceAtLeast(12f)
        sajdaFlexSigmaDeg = profile.sajdaFlexSigmaDeg.coerceAtLeast(12f)
        jalsaFlexSigmaDeg = profile.jalsaFlexSigmaDeg.coerceAtLeast(12f)
        heightSigmaM = profile.heightSigmaM.coerceAtLeast(0.15f)
        roomLux = profile.roomLux.coerceAtLeast(1f)
    }

    /** Adapts the anchor for [posture] if [confidence] >= `config.adaptMinConfidence`. */
    fun adapt(posture: Posture, observedFlexDeg: Float, observedHeightM: Float, confidence: Float) {
        if (confidence < config.adaptMinConfidence) return
        val a = config.adaptAlpha
        val maxD = config.adaptMaxDeg
        val maxH = config.adaptMaxM
        when (posture) {
            Posture.QIYAM -> {
                qiyamFlexDeg = (qiyamFlexDeg * (1f - a) + observedFlexDeg * a)
                    .coerceIn(baseQiyamFlex - maxD, baseQiyamFlex + maxD)
                qiyamHeightM = (qiyamHeightM * (1f - a) + observedHeightM * a)
                    .coerceIn(baseQiyamH - maxH, baseQiyamH + maxH)
            }
            Posture.RUKU -> {
                rukuFlexDeg = (rukuFlexDeg * (1f - a) + observedFlexDeg * a)
                    .coerceIn(baseRukuFlex - maxD, baseRukuFlex + maxD)
                rukuHeightM = (rukuHeightM * (1f - a) + observedHeightM * a)
                    .coerceIn(baseRukuH - maxH, baseRukuH + maxH)
            }
            Posture.SAJDA -> {
                sajdaFlexDeg = (sajdaFlexDeg * (1f - a) + observedFlexDeg * a)
                    .coerceIn(baseSajdaFlex - maxD, baseSajdaFlex + maxD)
                sajdaHeightM = (sajdaHeightM * (1f - a) + observedHeightM * a)
                    .coerceIn(baseSajdaH - maxH, baseSajdaH + maxH)
            }
            Posture.JALSA -> {
                jalsaFlexDeg = (jalsaFlexDeg * (1f - a) + observedFlexDeg * a)
                    .coerceIn(baseJalsaFlex - maxD, baseJalsaFlex + maxD)
                jalsaHeightM = (jalsaHeightM * (1f - a) + observedHeightM * a)
                    .coerceIn(baseJalsaH - maxH, baseJalsaH + maxH)
            }
            Posture.UNKNOWN -> Unit
        }
    }
}

/** Progress snapshot emitted by [CalibrationWizardController] for the UI wizard. */
data class CalibrationWizardProgress(
    val step: CalibrationStep,
    val stepIndex: Int,
    val totalSteps: Int,
    val progress: Float,
    val isStill: Boolean,
    val stepJustCompleted: Boolean = false,
    val needsRedoStep: CalibrationStep? = null,
    val redoReason: String = "",
    val completedProfile: CalibrationProfile? = null,
    val fellBackToDefaults: Boolean = false,
)

/**
 * Guided per-mode calibration wizard controller enforcing stillness (`|gyro| < 0.15`, `|lin| < 0.35`
 * for `>= 1.0 s`) during each 3-second posture hold (or 2-second Qiyam quick re-anchor).
 *
 * Units: angles in `deg`, height in `m`, lux in `lux`, duration in `ms`.
 * Frame: device->world quaternions + body-segment angles + world Z height.
 */
class CalibrationWizardController(
    val mode: TrackingMode,
    private val existingProfile: CalibrationProfile? = null,
    val quickReanchorOnly: Boolean = false,
    private val config: FusionConfig = FusionConfig.DEFAULT,
) {
    val steps: List<CalibrationStep> = when {
        quickReanchorOnly -> listOf(CalibrationStep.QUICK_REANCHOR)
        mode.isPocket -> listOf(
            CalibrationStep.STAND,
            CalibrationStep.BOW_RUKU,
            CalibrationStep.PROSTRATE_SAJDA,
            CalibrationStep.SIT_JALSA,
        )
        mode == TrackingMode.PRAYER_MAT -> listOf(
            CalibrationStep.PLACE_FLAT,
            CalibrationStep.MAT_PROSTRATE,
            CalibrationStep.MAT_SIT_BACK,
        )
        else -> listOf(CalibrationStep.CAMERA_STAND)
    }

    private var stepIdx: Int = 0
    private var stillElapsedMs: Long = 0L
    private var prevTsMs: Long = Long.MIN_VALUE
    private var validationFailureCount: Int = 0

    // Running accumulators for current step
    private var sampleCount: Int = 0
    private var qxSum = 0.0; private var qySum = 0.0; private var qzSum = 0.0; private var qwSum = 0.0
    private var refQx = 0f; private var refQy = 0f; private var refQz = 0f; private var refQw = 1f
    private var flexSum = 0.0; private var flexSqSum = 0.0
    private var heightSum = 0.0
    private var luxSum = 0.0; private var luxCount = 0
    private var hipSum = 0.0; private var hipCount = 0

    // Captured step results
    private val baseProfile = existingProfile ?: CalibrationProfile.defaultFor(mode)
    private var capturedQiyamQuat: Quat = baseProfile.qiyamQuat
    private var capturedRukuQuat: Quat? = baseProfile.rukuQuat
    private var capturedSajdaQuat: Quat? = baseProfile.sajdaQuat
    private var capturedJalsaQuat: Quat? = baseProfile.jalsaQuat
    private var capturedQiyamFlex = baseProfile.qiyamFlexDeg
    private var capturedRukuFlex = baseProfile.rukuFlexDeg
    private var capturedSajdaFlex = baseProfile.sajdaFlexDeg
    private var capturedJalsaFlex = baseProfile.jalsaFlexDeg
    private var capturedQiyamH = baseProfile.qiyamHeightM
    private var capturedRukuH = baseProfile.rukuHeightM
    private var capturedSajdaH = baseProfile.sajdaHeightM
    private var capturedJalsaH = baseProfile.jalsaHeightM
    private var capturedQiyamSigma = baseProfile.qiyamFlexSigmaDeg
    private var capturedRukuSigma = baseProfile.rukuFlexSigmaDeg
    private var capturedSajdaSigma = baseProfile.sajdaFlexSigmaDeg
    private var capturedJalsaSigma = baseProfile.jalsaFlexSigmaDeg
    private var capturedRoomLux = baseProfile.roomLux
    private var capturedStandingHip = baseProfile.standingHipHeightNorm

    /** Feeds one aligned frame (plus optional camera standing hip Y in `[0,1]`) to advance the wizard. */
    fun step(
        frame: FusedFrame,
        orientation: OrientationEstimator,
        kinematics: VerticalKinematics,
        cameraStandingHipY: Float? = null,
        cameraPoseStandingAndStill: Boolean = true,
    ): CalibrationWizardProgress {
        val currentStep = steps[stepIdx.coerceIn(0, steps.lastIndex)]
        val dtMs = if (prevTsMs != Long.MIN_VALUE && frame.timestampMs > prevTsMs) {
            (frame.timestampMs - prevTsMs).coerceIn(1L, 250L)
        } else {
            config.frameStepMs
        }
        prevTsMs = frame.timestampMs

        val gyroMag = if (frame.hasGyro) {
            sqrt(frame.wx * frame.wx + frame.wy * frame.wy + frame.wz * frame.wz)
        } else 0f
        val linMag = if (frame.hasLinearAccel) {
            sqrt(frame.linDevX * frame.linDevX + frame.linDevY * frame.linDevY + frame.linDevZ * frame.linDevZ)
        } else 0f

        val flatOk = currentStep != CalibrationStep.PLACE_FLAT ||
            !frame.hasGravity || frame.gz >= config.matFlatMinGravityZ
        val pocketHasEnclosureSensors = frame.hasProximity || frame.hasLight
        val pocketEnclosedOk = currentStep != CalibrationStep.STAND ||
            !mode.isPocket ||
            !pocketHasEnclosureSensors ||
            (frame.hasProximity && frame.proximityNear) ||
            (frame.hasLight && frame.lightLux <= 25f)
        val cameraPoseOk = currentStep != CalibrationStep.CAMERA_STAND ||
            (cameraStandingHipY != null && cameraPoseStandingAndStill)
        val isStill = flatOk && pocketEnclosedOk && cameraPoseOk &&
            gyroMag < config.stillGyro && linMag < config.stillLin

        if (!isStill) {
            // Require continuous stillness for hold
            stillElapsedMs = (stillElapsedMs - dtMs * 2L).coerceAtLeast(0L)
            if (stillElapsedMs == 0L) resetAccumulators()
        } else {
            stillElapsedMs += dtMs
            // Start collecting samples once initial stillness gate (stillWindowMs = 1.0 s) is passed
            if (stillElapsedMs >= config.stillWindowMs) {
                accumulateSample(frame, orientation, kinematics, cameraStandingHipY)
            }
        }

        val targetMs = if (currentStep == CalibrationStep.QUICK_REANCHOR) {
            config.quickReanchorHoldMs
        } else {
            config.calibrationHoldMs
        }
        val progress = (stillElapsedMs.toFloat() / targetMs.toFloat()).coerceIn(0f, 1f)

        if (stillElapsedMs < targetMs) {
            return CalibrationWizardProgress(
                step = currentStep,
                stepIndex = stepIdx,
                totalSteps = steps.size,
                progress = progress,
                isStill = isStill,
            )
        }

        // Commit current step!
        commitStep(currentStep, orientation, kinematics)
        resetAccumulators()
        stillElapsedMs = 0L

        if (stepIdx + 1 < steps.size) {
            stepIdx += 1
            return CalibrationWizardProgress(
                step = steps[stepIdx],
                stepIndex = stepIdx,
                totalSteps = steps.size,
                progress = 0f,
                isStill = true,
                stepJustCompleted = true,
            )
        }

        // All steps complete — build and validate profile
        val candidate = CalibrationProfile(
            mode = mode,
            qiyamQuat = capturedQiyamQuat,
            rukuQuat = capturedRukuQuat,
            sajdaQuat = capturedSajdaQuat,
            jalsaQuat = capturedJalsaQuat,
            qiyamFlexDeg = capturedQiyamFlex,
            rukuFlexDeg = capturedRukuFlex,
            sajdaFlexDeg = capturedSajdaFlex,
            jalsaFlexDeg = capturedJalsaFlex,
            qiyamHeightM = capturedQiyamH,
            rukuHeightM = capturedRukuH,
            sajdaHeightM = capturedSajdaH,
            jalsaHeightM = capturedJalsaH,
            qiyamFlexSigmaDeg = capturedQiyamSigma,
            rukuFlexSigmaDeg = capturedRukuSigma,
            sajdaFlexSigmaDeg = capturedSajdaSigma,
            jalsaFlexSigmaDeg = capturedJalsaSigma,
            heightSigmaM = baseProfile.heightSigmaM,
            roomLux = capturedRoomLux,
            standingHipHeightNorm = capturedStandingHip,
            createdAtMs = frame.timestampMs,
            version = CalibrationProfile.CURRENT_VERSION,
            isUserCalibrated = true,
        )

        val validation = if (quickReanchorOnly) {
            CalibrationValidationResult(true)
        } else {
            candidate.validate(config)
        }

        if (!validation.isValid && validation.failedStep != null) {
            validationFailureCount += 1
            if (validationFailureCount >= MAX_VALIDATION_FAILURES) {
                val fallback = CalibrationProfile.defaultFor(mode)
                return CalibrationWizardProgress(
                    step = currentStep,
                    stepIndex = steps.lastIndex,
                    totalSteps = steps.size,
                    progress = 1f,
                    isStill = true,
                    redoReason = validation.reason,
                    completedProfile = fallback,
                    fellBackToDefaults = true,
                )
            }
            // Restart from the first step (STAND for pocket modes) so anchors stay internally consistent
            stepIdx = 0
            return CalibrationWizardProgress(
                step = steps[stepIdx],
                stepIndex = stepIdx,
                totalSteps = steps.size,
                progress = 0f,
                isStill = false,
                needsRedoStep = steps[0],
                redoReason = validation.reason,
            )
        }

        return CalibrationWizardProgress(
            step = currentStep,
            stepIndex = steps.lastIndex,
            totalSteps = steps.size,
            progress = 1f,
            isStill = true,
            stepJustCompleted = true,
            completedProfile = candidate,
        )
    }

    private fun accumulateSample(
        frame: FusedFrame,
        orientation: OrientationEstimator,
        kinematics: VerticalKinematics,
        cameraStandingHipY: Float?,
    ) {
        val q = orientation.currentQuaternion()
        if (sampleCount == 0) {
            refQx = q.x; refQy = q.y; refQz = q.z; refQw = q.w
        }
        val dot = q.x * refQx + q.y * refQy + q.z * refQz + q.w * refQw
        val sign = if (dot < 0f) -1f else 1f
        qxSum += q.x * sign
        qySum += q.y * sign
        qzSum += q.z * sign
        qwSum += q.w * sign

        val f = orientation.angles.flexionDeg.toDouble()
        flexSum += f
        flexSqSum += f * f
        heightSum += kinematics.state.heightRelQiyamM.toDouble()

        if (frame.hasLight) {
            luxSum += frame.lightLux.toDouble()
            luxCount += 1
        }
        if (cameraStandingHipY != null) {
            hipSum += cameraStandingHipY.toDouble()
            hipCount += 1
        }
        sampleCount += 1
    }

    private fun commitStep(
        step: CalibrationStep,
        orientation: OrientationEstimator,
        kinematics: VerticalKinematics,
    ) {
        val n = sampleCount.coerceAtLeast(1).toDouble()
        val avgQuat = Quat(
            (qxSum / n).toFloat(),
            (qySum / n).toFloat(),
            (qzSum / n).toFloat(),
            (qwSum / n).toFloat(),
        ).normalized()
        val avgFlex = (flexSum / n).toFloat()
        val flexVar = ((flexSqSum / n) - avgFlex * avgFlex).coerceAtLeast(0.0)
        val flexSigma = (sqrt(flexVar).toFloat() * 3f).coerceIn(12f, 28f)
        val avgHeight = (heightSum / n).toFloat()

        when (step) {
            CalibrationStep.STAND -> {
                capturedQiyamQuat = avgQuat
                capturedQiyamFlex = 0f
                capturedQiyamH = 0f
                capturedQiyamSigma = flexSigma
                orientation.setQiyamAnchor(avgQuat, resetHinge = true)
                kinematics.resetHeightToQiyam()
            }
            CalibrationStep.QUICK_REANCHOR -> {
                // Re-align Qiyam quaternion & reset hinge to learn new pocket orientation on first bow
                capturedQiyamQuat = avgQuat
                orientation.setQiyamAnchor(avgQuat, resetHinge = true)
                kinematics.resetHeightToQiyam()
            }
            CalibrationStep.BOW_RUKU -> {
                capturedRukuQuat = avgQuat
                // Establish hinge from Ruku bow in chest mode
                if (mode == TrackingMode.POCKET_CHEST) {
                    orientation.setHingeFromBowAnchor(avgQuat)
                }
                capturedRukuFlex = abs(avgFlex)
                capturedRukuH = avgHeight
                capturedRukuSigma = flexSigma
            }
            CalibrationStep.PROSTRATE_SAJDA -> {
                capturedSajdaQuat = avgQuat
                if (!orientation.hingeLearned) {
                    orientation.setHingeFromBowAnchor(avgQuat)
                }
                capturedSajdaFlex = abs(avgFlex)
                capturedSajdaH = avgHeight
                capturedSajdaSigma = flexSigma
            }
            CalibrationStep.SIT_JALSA -> {
                capturedJalsaQuat = avgQuat
                capturedJalsaFlex = avgFlex
                capturedJalsaH = avgHeight
                capturedJalsaSigma = flexSigma
            }
            CalibrationStep.PLACE_FLAT -> {
                capturedQiyamQuat = avgQuat
                if (luxCount > 0) {
                    capturedRoomLux = (luxSum / luxCount).toFloat().coerceAtLeast(5f)
                }
            }
            CalibrationStep.MAT_PROSTRATE -> {
                capturedSajdaQuat = avgQuat
            }
            CalibrationStep.MAT_SIT_BACK -> {
                if (luxCount > 0) {
                    // Refine room ambient lux from unobstructed sit-back reading
                    val sitLux = (luxSum / luxCount).toFloat().coerceAtLeast(5f)
                    capturedRoomLux = (capturedRoomLux * 0.5f + sitLux * 0.5f).coerceAtLeast(5f)
                }
            }
            CalibrationStep.CAMERA_STAND -> {
                if (hipCount > 0) {
                    capturedStandingHip = (hipSum / hipCount).toFloat().coerceIn(0.15f, 0.85f)
                }
            }
        }
    }

    private fun resetAccumulators() {
        sampleCount = 0
        qxSum = 0.0; qySum = 0.0; qzSum = 0.0; qwSum = 0.0
        flexSum = 0.0; flexSqSum = 0.0
        heightSum = 0.0
        luxSum = 0.0; luxCount = 0
        hipSum = 0.0; hipCount = 0
    }

    companion object {
        const val MAX_VALIDATION_FAILURES: Int = 2
    }
}
