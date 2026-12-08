package com.namazcounter.domain

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Four calibrated canonical unit-gravity anchors (left-wrist, crown-right frame) for watch-based
 * prayer posture recognition. Pure Kotlin stdlib, zero barometer/altimeter dependency.
 */
data class WatchPostureAnchors(
    val qiyam: Vec3,
    val ruku: Vec3,
    val sajda: Vec3,
    val jalsa: Vec3,
    val handStyle: PrayerHandStyle = PrayerHandStyle.FOLDED_CHEST,
) {
    /** Returns the minimum pairwise angular separation (in degrees) across all 4 posture anchors. */
    fun minPairwiseSeparationDeg(): Float {
        val pairs = arrayOf(
            qiyam.angleDegreesTo(ruku),
            qiyam.angleDegreesTo(sajda),
            qiyam.angleDegreesTo(jalsa),
            ruku.angleDegreesTo(sajda),
            ruku.angleDegreesTo(jalsa),
            sajda.angleDegreesTo(jalsa),
        )
        var minDeg = Float.MAX_VALUE
        for (deg in pairs) {
            if (deg < minDeg) minDeg = deg
        }
        return minDeg
    }

    companion object {
        /**
         * Sensible biomechanical default canonical gravity anchors per [PrayerHandStyle],
         * separated cleanly (> 45 deg between every pair) before personal calibration.
         */
        fun defaultFor(handStyle: PrayerHandStyle = PrayerHandStyle.FOLDED_CHEST): WatchPostureAnchors {
            val qiyamVec = when (handStyle) {
                PrayerHandStyle.FOLDED_CHEST -> Vec3(0.35f, 0.90f, 0.25f).normalized()
                PrayerHandStyle.FOLDED_NAVEL -> Vec3(0.25f, 0.95f, 0.18f).normalized()
                PrayerHandStyle.HANDS_AT_SIDES -> Vec3(0.05f, 0.99f, 0.10f).normalized()
            }
            return WatchPostureAnchors(
                qiyam = qiyamVec,
                ruku = Vec3(0.88f, 0.30f, -0.36f).normalized(),
                sajda = Vec3(-0.20f, -0.35f, -0.91f).normalized(),
                jalsa = Vec3(-0.32f, 0.48f, 0.82f).normalized(),
                handStyle = handStyle,
            )
        }
    }
}

/**
 * Reusable mutable feature container updated in-place by [WindowedMotionFeatures] to guarantee
 * zero heap allocations per IMU sample on wearables.
 */
class MotionFeatureView {
    var meanGravityX: Float = 0f
        internal set
    var meanGravityY: Float = 1f
        internal set
    var meanGravityZ: Float = 0f
        internal set
    var gravityVariance: Float = 0f
        internal set
    var accelRms: Float = 0f
        internal set
    var gyroRms: Float = 0f
        internal set
    var verticalAccelMean: Float = 0f
        internal set
    var sampleCount: Int = 0
        internal set
    var windowSpanMs: Long = 0L
        internal set
    var isStill: Boolean = false
        internal set
}

/**
 * Fixed-capacity primitive ring buffer computing windowed IMU features in canonical wrist space
 * with ZERO per-sample heap allocations and ZERO barometer/altimeter usage.
 */
class WindowedMotionFeatures(
    private val capacity: Int = 64,
    private val windowDurationMs: Long = 500L,
    private val stillAccelRmsMax: Float = 0.85f,
    private val stillGyroRmsMax: Float = 0.55f,
    private val stillGravityVarianceMax: Float = 0.08f,
) {
    init {
        require(capacity >= 4) { "capacity must be >= 4" }
        require(windowDurationMs > 0L) { "windowDurationMs must be > 0" }
    }

    private val tsBuf = LongArray(capacity)
    private val gxBuf = FloatArray(capacity)
    private val gyBuf = FloatArray(capacity)
    private val gzBuf = FloatArray(capacity)
    private val axBuf = FloatArray(capacity)
    private val ayBuf = FloatArray(capacity)
    private val azBuf = FloatArray(capacity)
    private val wxBuf = FloatArray(capacity)
    private val wyBuf = FloatArray(capacity)
    private val wzBuf = FloatArray(capacity)

    private var head = 0
    private var count = 0

    val current: MotionFeatureView = MotionFeatureView()

    /**
     * Pushes one raw watch IMU sample, normalizes gravity/accel/gyro into the canonical
     * left-wrist/crown-right frame in-place (zero allocations), and updates [current].
     */
    fun push(
        gx: Float,
        gy: Float,
        gz: Float,
        ax: Float,
        ay: Float,
        az: Float,
        wx: Float,
        wy: Float,
        wz: Float,
        timestampMs: Long,
        wrist: WristSide = WristSide.LEFT,
        crown: CrownOrientation = CrownOrientation.CROWN_RIGHT,
    ): MotionFeatureView {
        val mirrorX = if (wrist == WristSide.RIGHT) -1f else 1f
        val flipCrown = if (crown == CrownOrientation.CROWN_LEFT) -1f else 1f
        val isRightWrist = wrist == WristSide.RIGHT

        // Normalize gravity into canonical unit vector (no Vec3 allocation)
        val cgx = gx * mirrorX * flipCrown
        val cgy = gy * flipCrown
        val cgz = gz
        val gMag = sqrt(cgx * cgx + cgy * cgy + cgz * cgz)
        val ugx = if (gMag > 0.0001f) cgx / gMag else 0f
        val ugy = if (gMag > 0.0001f) cgy / gMag else 1f
        val ugz = if (gMag > 0.0001f) cgz / gMag else 0f

        // Canonical polar linear acceleration
        val cax = ax * mirrorX * flipCrown
        val cay = ay * flipCrown
        val caz = az

        // Canonical axial gyroscope pseudovector
        val cwx = wx * flipCrown
        val cwy = (if (isRightWrist) -wy else wy) * flipCrown
        val cwz = if (isRightWrist) -wz else wz

        val idx: Int
        if (count < capacity) {
            idx = (head + count) % capacity
            count++
        } else {
            idx = head
            head = (head + 1) % capacity
        }

        tsBuf[idx] = timestampMs
        gxBuf[idx] = ugx
        gyBuf[idx] = ugy
        gzBuf[idx] = ugz
        axBuf[idx] = cax
        ayBuf[idx] = cay
        azBuf[idx] = caz
        wxBuf[idx] = cwx
        wyBuf[idx] = cwy
        wzBuf[idx] = cwz

        val cutoff = timestampMs - windowDurationMs
        while (count > 1 && tsBuf[head] < cutoff) {
            head = (head + 1) % capacity
            count--
        }

        recomputeFeatures(timestampMs)
        return current
    }

    fun reset() {
        head = 0
        count = 0
        current.meanGravityX = 0f
        current.meanGravityY = 1f
        current.meanGravityZ = 0f
        current.gravityVariance = 0f
        current.accelRms = 0f
        current.gyroRms = 0f
        current.verticalAccelMean = 0f
        current.sampleCount = 0
        current.windowSpanMs = 0L
        current.isStill = false
    }

    private fun recomputeFeatures(nowMs: Long) {
        val n = count
        if (n == 0) return

        var sumGx = 0f
        var sumGy = 0f
        var sumGz = 0f
        var sumAccSq = 0f
        var sumGyroSq = 0f

        var i = 0
        while (i < n) {
            val pos = (head + i) % capacity
            sumGx += gxBuf[pos]
            sumGy += gyBuf[pos]
            sumGz += gzBuf[pos]
            val ax = axBuf[pos]
            val ay = ayBuf[pos]
            val az = azBuf[pos]
            sumAccSq += ax * ax + ay * ay + az * az
            val wx = wxBuf[pos]
            val wy = wyBuf[pos]
            val wz = wzBuf[pos]
            sumGyroSq += wx * wx + wy * wy + wz * wz
            i++
        }

        val invN = 1f / n.toFloat()
        val rawMeanX = sumGx * invN
        val rawMeanY = sumGy * invN
        val rawMeanZ = sumGz * invN
        val meanMag = sqrt(rawMeanX * rawMeanX + rawMeanY * rawMeanY + rawMeanZ * rawMeanZ)
        val unitX = if (meanMag > 0.0001f) rawMeanX / meanMag else 0f
        val unitY = if (meanMag > 0.0001f) rawMeanY / meanMag else 1f
        val unitZ = if (meanMag > 0.0001f) rawMeanZ / meanMag else 0f

        var varSum = 0f
        var vertAccSum = 0f
        i = 0
        while (i < n) {
            val pos = (head + i) % capacity
            val dx = gxBuf[pos] - rawMeanX
            val dy = gyBuf[pos] - rawMeanY
            val dz = gzBuf[pos] - rawMeanZ
            varSum += dx * dx + dy * dy + dz * dz
            // Android TYPE_GRAVITY points UP (+9.81 m/s²), so upward-rise TYPE_LINEAR_ACCELERATION
            // has a POSITIVE dot product with the canonical unit gravity vector.
            vertAccSum += (axBuf[pos] * unitX + ayBuf[pos] * unitY + azBuf[pos] * unitZ)
            i++
        }

        val gravVar = varSum * invN
        val accRms = sqrt(sumAccSq * invN)
        val gyrRms = sqrt(sumGyroSq * invN)

        current.meanGravityX = unitX
        current.meanGravityY = unitY
        current.meanGravityZ = unitZ
        current.gravityVariance = gravVar
        current.accelRms = accRms
        current.gyroRms = gyrRms
        current.verticalAccelMean = vertAccSum * invN
        current.sampleCount = n
        current.windowSpanMs = (nowMs - tsBuf[head]).coerceAtLeast(0L)
        current.isStill = accRms <= stillAccelRmsMax &&
            gyrRms <= stillGyroRmsMax &&
            gravVar <= stillGravityVarianceMax
    }
}

/**
 * Pure angular hysteresis classifier comparing windowed canonical gravity against 4 calibrated
 * posture anchors (`QIYAM`, `RUKU`, `SAJDA`, `JALSA`).
 *
 * - Enters a posture when angular distance <= [entryThresholdDeg] (default `25°`).
 * - Stays in the current posture until angular distance > [exitThresholdDeg] (default `32°`).
 * - Zero per-sample heap allocations; zero barometer/altimeter dependency.
 */
class CalibratedAngularClassifier(
    anchors: WatchPostureAnchors,
    private val entryThresholdDeg: Float = 25f,
    private val exitThresholdDeg: Float = 32f,
    private val maxEntryAccelRms: Float = 2.4f,
    private val maxEntryGyroRms: Float = 2.2f,
    private val maxEntryGravityVariance: Float = 0.065f,
) {
    init {
        require(entryThresholdDeg > 0f && exitThresholdDeg > entryThresholdDeg) {
            "exitThresholdDeg ($exitThresholdDeg) must be > entryThresholdDeg ($entryThresholdDeg) > 0"
        }
    }

    // Store anchor components as flat primitives to avoid pointer/object churn in hot loop
    private val qx: Float
    private val qy: Float
    private val qz: Float
    private val rx: Float
    private val ry: Float
    private val rz: Float
    private val sx: Float
    private val sy: Float
    private val sz: Float
    private val jx: Float
    private val jy: Float
    private val jz: Float

    init {
        val q = anchors.qiyam.normalized()
        val r = anchors.ruku.normalized()
        val s = anchors.sajda.normalized()
        val j = anchors.jalsa.normalized()
        qx = q.x; qy = q.y; qz = q.z
        rx = r.x; ry = r.y; rz = r.z
        sx = s.x; sy = s.y; sz = s.z
        jx = j.x; jy = j.y; jz = j.z
    }

    var currentLabel: PostureLabel = PostureLabel.UNKNOWN
        private set
    var lastAngleToCurrentDeg: Float = 180f
        private set
    var lastBestAngleDeg: Float = 180f
        private set
    var lastConfidence: Float = 0f
        private set
    var lastIsUpwardRise: Boolean = false
        private set

    fun classify(features: MotionFeatureView): PostureLabel {
        if (features.sampleCount <= 0) {
            currentLabel = PostureLabel.UNKNOWN
            lastAngleToCurrentDeg = 180f
            lastBestAngleDeg = 180f
            lastConfidence = 0f
            lastIsUpwardRise = false
            return PostureLabel.UNKNOWN
        }

        val gx = features.meanGravityX
        val gy = features.meanGravityY
        val gz = features.meanGravityZ

        val dQiyam = angleDeg(gx, gy, gz, qx, qy, qz)
        val dRuku = angleDeg(gx, gy, gz, rx, ry, rz)
        val dSajda = angleDeg(gx, gy, gz, sx, sy, sz)
        val dJalsa = angleDeg(gx, gy, gz, jx, jy, jz)

        // Find closest calibrated anchor without allocating any list or pair
        var bestLabel = PostureLabel.QIYAM
        var bestDeg = dQiyam
        if (dRuku < bestDeg) { bestDeg = dRuku; bestLabel = PostureLabel.RUKU }
        if (dSajda < bestDeg) { bestDeg = dSajda; bestLabel = PostureLabel.SAJDA }
        if (dJalsa < bestDeg) { bestDeg = dJalsa; bestLabel = PostureLabel.JALSA }
        lastBestAngleDeg = bestDeg

        // Guard against rapid wrist-check / glasses-adjust / Takbir arm-sweep / downward arm-drop false entries:
        // entering a posture requires bounded linear accel, gyro rate, low gravity orientation variance,
        // and absence of violent vertical drop spikes (preserving GRAVITY_ONLY ablation where accel/gyro == 0).
        val orientationStable = features.gravityVariance <= maxEntryGravityVariance
        val wristFlickSweep = features.gyroRms > 1.35f && features.gravityVariance > 0.035f
        val violentDropSpike = features.verticalAccelMean < -1.8f && features.gravityVariance > 0.03f
        val calmEnough = features.accelRms <= maxEntryAccelRms &&
            features.gyroRms <= maxEntryGyroRms &&
            orientationStable &&
            !wristFlickSweep &&
            !violentDropSpike

        // 1. Hysteresis hold check for current active posture (stay locked up to exitThresholdDeg = 32°)
        val currentDeg = when (currentLabel) {
            PostureLabel.QIYAM -> dQiyam
            PostureLabel.RUKU -> dRuku
            PostureLabel.SAJDA -> dSajda
            PostureLabel.JALSA -> dJalsa
            else -> 180f
        }
        if (currentLabel != PostureLabel.UNKNOWN &&
            currentLabel != PostureLabel.TRANSITION &&
            currentDeg <= exitThresholdDeg
        ) {
            // Prevent 20°..31° hysteresis lock trap when calibrated anchors are close:
            // allow calm transition if a distinct anchor is inside entry cone and much closer.
            val distinctCloserAnchor = bestLabel != currentLabel &&
                calmEnough &&
                bestDeg <= entryThresholdDeg &&
                bestDeg < currentDeg * 0.65f
            if (!distinctCloserAnchor) {
                lastAngleToCurrentDeg = currentDeg
                val angleConf = (1f - (currentDeg / exitThresholdDeg)).coerceIn(0.15f, 1f)
                val stabilityBonus = if (orientationStable && features.gyroRms < 0.35f) 0.10f else 0f
                lastConfidence = (angleConf + stabilityBonus).coerceIn(0.15f, 1f)
                lastIsUpwardRise = false
                return currentLabel
            }
        }

        // 2. Entry check into closest posture (requires <= entryThresholdDeg = 25° and stable wrist)
        if (bestDeg <= entryThresholdDeg && calmEnough) {
            currentLabel = bestLabel
            lastAngleToCurrentDeg = bestDeg
            val angleConf = (1f - (bestDeg / entryThresholdDeg)).coerceIn(0.25f, 1f)
            val stabilityBonus = if (features.gravityVariance <= 0.02f && features.gyroRms < 0.35f) 0.12f else 0f
            lastConfidence = (angleConf + stabilityBonus).coerceIn(0.25f, 1f)
            lastIsUpwardRise = false
            return bestLabel
        }

        // 3. Otherwise in TRANSITION between postures; detect upward-rise signature away from Sajda
        val movingAwayFromSajda = dSajda > exitThresholdDeg
        val upwardMotionSignature = features.verticalAccelMean >= 0.35f ||
            (movingAwayFromSajda && (dJalsa < dSajda || dQiyam < dSajda) &&
                (features.gyroRms >= 0.25f || features.accelRms >= 0.25f || dSajda >= 45f))

        currentLabel = PostureLabel.TRANSITION
        lastAngleToCurrentDeg = bestDeg
        lastConfidence = 0f
        lastIsUpwardRise = movingAwayFromSajda && upwardMotionSignature
        return PostureLabel.TRANSITION
    }

    fun reset() {
        currentLabel = PostureLabel.UNKNOWN
        lastAngleToCurrentDeg = 180f
        lastBestAngleDeg = 180f
        lastConfidence = 0f
        lastIsUpwardRise = false
    }

    private fun angleDeg(
        ax: Float,
        ay: Float,
        az: Float,
        bx: Float,
        by: Float,
        bz: Float,
    ): Float {
        val dot = (ax * bx + ay * by + az * bz).coerceIn(-1f, 1f)
        return (acos(dot.toDouble()) * 180.0 / PI).toFloat()
    }
}

/** Per-sample feedback emitted during an active posture hold in [CalibrationSession]. */
data class CalibrationStepStatus(
    val posture: Posture,
    val elapsedMs: Long,
    val targetDurationMs: Long,
    val inEntryTrim: Boolean,
    val acceptedSamples: Int,
    val rejectedNoisySamples: Int,
    val isReadyToFinish: Boolean,
)

/** Outcome of finishing a single posture capture inside [CalibrationSession]. */
sealed interface PostureCalibrationResult {
    data class Accepted(
        val posture: Posture,
        val anchor: Vec3,
        val acceptedSamples: Int,
        val gravityVariance: Float,
    ) : PostureCalibrationResult

    data class Rejected(
        val posture: Posture,
        val reason: String,
    ) : PostureCalibrationResult
}

/** Final outcome of validating all 4 postures and pairwise angular separation in [CalibrationSession]. */
sealed interface CalibrationSessionResult {
    data class Ready(
        val anchors: WatchPostureAnchors,
        val minPairSeparationDeg: Float,
    ) : CalibrationSessionResult

    data class Rejected(
        val reason: String,
        val minPairSeparationDeg: Float = 0f,
        val collidingPair: Pair<Posture, Posture>? = null,
    ) : CalibrationSessionResult
}

/**
 * Guided 4-posture calibration session (`QIYAM`, `RUKU`, `SAJDA`, `JALSA`) for Watch IMU recognition:
 * - Requires 6–8s per posture (`minCaptureDurationMs = 6_000L`, `recommendedCaptureDurationMs = 8_000L`).
 * - Trims the initial `2_000 ms` entry settling period so movement into the posture never pollutes the anchor.
 * - Rejects samples/captures exceeding stillness variance & motion thresholds.
 * - Enforces a strict `>= 20°` pairwise angular separation gate across all 4 calibrated posture anchors.
 */
class CalibrationSession(
    private val wrist: WristSide = WristSide.LEFT,
    private val crown: CrownOrientation = CrownOrientation.CROWN_RIGHT,
    private val handStyle: PrayerHandStyle = PrayerHandStyle.FOLDED_CHEST,
    private val minCaptureDurationMs: Long = 6_000L,
    private val recommendedCaptureDurationMs: Long = 8_000L,
    private val entryTrimMs: Long = 2_000L,
    private val maxSampleAccelRms: Float = 0.90f,
    private val maxSampleGyroRms: Float = 0.65f,
    private val maxStillnessVariance: Float = 0.04f,
    private val minAcceptedSamples: Int = 15,
    private val minAnchorSeparationDeg: Float = 20f,
    private val minValidSpanMs: Long = 2_000L,
) {
    private val capturedAnchors = mutableMapOf<Posture, Vec3>()

    private var activePosture: Posture? = null
    private var captureStartMs: Long = -1L
    private var lastSampleMs: Long = -1L
    private var firstAcceptedMs: Long = -1L
    private var lastAcceptedMs: Long = -1L
    private var acceptedSamples = 0
    private var rejectedNoisySamples = 0

    // Running sums for exact mean & variance over post-trim accepted samples
    private var sumGx = 0.0
    private var sumGy = 0.0
    private var sumGz = 0.0
    private var sumSqMag = 0.0

    fun startPosture(posture: Posture, nowMs: Long) {
        require(posture != Posture.UNKNOWN) { "Cannot calibrate Posture.UNKNOWN" }
        activePosture = posture
        captureStartMs = nowMs
        lastSampleMs = nowMs
        firstAcceptedMs = -1L
        lastAcceptedMs = -1L
        acceptedSamples = 0
        rejectedNoisySamples = 0
        sumGx = 0.0
        sumGy = 0.0
        sumGz = 0.0
        sumSqMag = 0.0
    }

    fun addSample(
        gx: Float,
        gy: Float,
        gz: Float,
        ax: Float = 0f,
        ay: Float = 0f,
        az: Float = 0f,
        wx: Float = 0f,
        wy: Float = 0f,
        wz: Float = 0f,
        nowMs: Long,
    ): CalibrationStepStatus {
        val posture = activePosture ?: error("Call startPosture() before addSample()")
        if (captureStartMs < 0L) captureStartMs = nowMs
        if (nowMs >= lastSampleMs) {
            lastSampleMs = nowMs
        }
        val elapsed = (nowMs - captureStartMs).coerceAtLeast(0L)
        val inTrim = elapsed < entryTrimMs

        if (!inTrim) {
            val allFinite = gx.isFinite() && gy.isFinite() && gz.isFinite() &&
                ax.isFinite() && ay.isFinite() && az.isFinite() &&
                wx.isFinite() && wy.isFinite() && wz.isFinite()
            val gMag = if (allFinite) sqrt(gx * gx + gy * gy + gz * gz) else 0f
            val accMag = if (allFinite) sqrt(ax * ax + ay * ay + az * az) else Float.MAX_VALUE
            val gyroMag = if (allFinite) sqrt(wx * wx + wy * wy + wz * wz) else Float.MAX_VALUE
            if (!allFinite ||
                !gMag.isFinite() ||
                gMag <= 0.1f ||
                !accMag.isFinite() ||
                accMag > maxSampleAccelRms ||
                !gyroMag.isFinite() ||
                gyroMag > maxSampleGyroRms
            ) {
                rejectedNoisySamples++
            } else {
                val norm = normalizeWristGravity(gx, gy, gz, wrist, crown)
                sumGx += norm.x
                sumGy += norm.y
                sumGz += norm.z
                sumSqMag += (norm.x * norm.x + norm.y * norm.y + norm.z * norm.z)
                acceptedSamples++
                if (firstAcceptedMs < 0L) {
                    firstAcceptedMs = nowMs
                }
                if (nowMs > lastAcceptedMs) {
                    lastAcceptedMs = nowMs
                }
            }
        }

        val validSpanMs = if (firstAcceptedMs >= 0L && lastAcceptedMs >= firstAcceptedMs) {
            lastAcceptedMs - firstAcceptedMs
        } else {
            0L
        }

        return CalibrationStepStatus(
            posture = posture,
            elapsedMs = elapsed,
            targetDurationMs = recommendedCaptureDurationMs,
            inEntryTrim = inTrim,
            acceptedSamples = acceptedSamples,
            rejectedNoisySamples = rejectedNoisySamples,
            isReadyToFinish = elapsed >= minCaptureDurationMs &&
                acceptedSamples >= minAcceptedSamples &&
                validSpanMs >= minValidSpanMs,
        )
    }

    fun finishPosture(nowMs: Long = lastSampleMs): PostureCalibrationResult {
        val posture = activePosture ?: return PostureCalibrationResult.Rejected(
            Posture.UNKNOWN,
            "No active posture capture in progress",
        )
        val elapsed = (nowMs - captureStartMs).coerceAtLeast(0L)
        val validSpanMs = if (firstAcceptedMs >= 0L && lastAcceptedMs >= firstAcceptedMs) {
            lastAcceptedMs - firstAcceptedMs
        } else {
            0L
        }
        activePosture = null

        if (elapsed < minCaptureDurationMs) {
            return PostureCalibrationResult.Rejected(
                posture,
                "Hold $posture for at least ${minCaptureDurationMs / 1000}s (captured ${elapsed}ms)",
            )
        }
        if (acceptedSamples < minAcceptedSamples) {
            return PostureCalibrationResult.Rejected(
                posture,
                "Too much movement during $posture capture ($acceptedSamples still samples, $rejectedNoisySamples noisy)",
            )
        }
        if (validSpanMs < minValidSpanMs) {
            return PostureCalibrationResult.Rejected(
                posture,
                "Post-trim capture span too short (${validSpanMs}ms < ${minValidSpanMs}ms) during $posture",
            )
        }
        val totalPostTrim = acceptedSamples + rejectedNoisySamples
        if (totalPostTrim > 0 && rejectedNoisySamples.toFloat() / totalPostTrim > 0.35f) {
            return PostureCalibrationResult.Rejected(
                posture,
                "Excessive wrist motion rejected during $posture capture",
            )
        }

        val invN = 1.0 / acceptedSamples.toDouble()
        val meanX = sumGx * invN
        val meanY = sumGy * invN
        val meanZ = sumGz * invN
        val meanSq = meanX * meanX + meanY * meanY + meanZ * meanZ
        val variance = (sumSqMag * invN - meanSq).coerceAtLeast(0.0).toFloat()

        if (variance > maxStillnessVariance) {
            return PostureCalibrationResult.Rejected(
                posture,
                "Gravity variance too high (${variance}) — keep wrist still during $posture",
            )
        }

        val anchor = Vec3(meanX.toFloat(), meanY.toFloat(), meanZ.toFloat()).normalized()
        capturedAnchors[posture] = anchor
        return PostureCalibrationResult.Accepted(
            posture = posture,
            anchor = anchor,
            acceptedSamples = acceptedSamples,
            gravityVariance = variance,
        )
    }

    fun capturedPostures(): Set<Posture> = capturedAnchors.keys.toSet()

    fun finalize(): CalibrationSessionResult {
        val required = listOf(Posture.QIYAM, Posture.RUKU, Posture.SAJDA, Posture.JALSA)
        val missing = required.filter { it !in capturedAnchors }
        if (missing.isNotEmpty()) {
            return CalibrationSessionResult.Rejected(
                reason = "Missing calibrated postures: ${missing.joinToString()}",
            )
        }

        val ordered = required.map { it to capturedAnchors.getValue(it) }
        var minDeg = Float.MAX_VALUE
        var minPair: Pair<Posture, Posture>? = null

        for (i in ordered.indices) {
            for (j in i + 1 until ordered.size) {
                val deg = ordered[i].second.angleDegreesTo(ordered[j].second)
                if (deg < minDeg) {
                    minDeg = deg
                    minPair = ordered[i].first to ordered[j].first
                }
            }
        }

        if (minDeg < minAnchorSeparationDeg) {
            return CalibrationSessionResult.Rejected(
                reason = "Postures ${minPair?.first} and ${minPair?.second} are too close (${minDeg.toInt()}° < ${minAnchorSeparationDeg.toInt()}°)",
                minPairSeparationDeg = minDeg,
                collidingPair = minPair,
            )
        }

        val anchors = WatchPostureAnchors(
            qiyam = capturedAnchors.getValue(Posture.QIYAM),
            ruku = capturedAnchors.getValue(Posture.RUKU),
            sajda = capturedAnchors.getValue(Posture.SAJDA),
            jalsa = capturedAnchors.getValue(Posture.JALSA),
            handStyle = handStyle,
        )
        return CalibrationSessionResult.Ready(
            anchors = anchors,
            minPairSeparationDeg = minDeg,
        )
    }

    fun reset() {
        capturedAnchors.clear()
        activePosture = null
        captureStartMs = -1L
        lastSampleMs = -1L
        firstAcceptedMs = -1L
        lastAcceptedMs = -1L
        acceptedSamples = 0
        rejectedNoisySamples = 0
        sumGx = 0.0
        sumGy = 0.0
        sumGz = 0.0
        sumSqMag = 0.0
    }
}
