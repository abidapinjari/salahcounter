package com.namazcounter.domain.fusion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Immutable unit quaternion representing a rotation from device frame into world frame (`+Z` up).
 *
 * Units: dimensionless unit quaternion `(x, y, z, w)` with `x² + y² + z² + w² = 1`.
 * Frame: device -> world (`v_world = q * v_device * q^-1`).
 */
data class Quat(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val w: Float = 1f,
) {
    fun normalized(): Quat {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite() || !w.isFinite()) return IDENTITY
        val m = sqrt(x * x + y * y + z * z + w * w)
        return if (m.isFinite() && m > 1e-6f) Quat(x / m, y / m, z / m, w / m) else IDENTITY
    }

    fun conjugate(): Quat = Quat(-x, -y, -z, w)

    companion object {
        val IDENTITY = Quat(0f, 0f, 0f, 1f)

        /** Creates a unit quaternion representing rotation by [angleRad] around unit axis `(ax, ay, az)`. */
        fun fromAxisAngle(ax: Float, ay: Float, az: Float, angleRad: Float): Quat {
            val len = sqrt(ax * ax + ay * ay + az * az)
            if (len < 1e-6f) return IDENTITY
            val half = angleRad * 0.5f
            val s = sin(half) / len
            return Quat(ax * s, ay * s, az * s, cos(half)).normalized()
        }

        /** Computes shortest-arc unit quaternion rotating unit vector `a` onto unit vector `b`. */
        fun shortestArc(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float): Quat {
            val dot = (ax * bx + ay * by + az * bz).coerceIn(-1f, 1f)
            if (dot > 0.99999f) return IDENTITY
            if (dot < -0.99999f) {
                // 180 deg rotation around any orthogonal axis
                var ox = 1f; var oy = 0f; var oz = 0f
                if (abs(ax) > 0.9f) { ox = 0f; oy = 1f; oz = 0f }
                val cx = ay * oz - az * oy
                val cy = az * ox - ax * oz
                val cz = ax * oy - ay * ox
                val cm = sqrt(cx * cx + cy * cy + cz * cz).coerceAtLeast(1e-6f)
                return Quat(cx / cm, cy / cm, cz / cm, 0f)
            }
            val cx = ay * bz - az * by
            val cy = az * bx - ax * bz
            val cz = ax * by - ay * bx
            val w = 1f + dot
            val m = sqrt(cx * cx + cy * cy + cz * cz + w * w).coerceAtLeast(1e-6f)
            return Quat(cx / m, cy / m, cz / m, w / m)
        }
    }
}

/** Quality tier of the active orientation source in [OrientationEstimator]. */
enum class OrientationQuality(val weight: Float) {
    /** Hardware `GAME_ROTATION_VECTOR` or `ROTATION_VECTOR` active and fresh. */
    HIGH(1.0f),
    /** Software complementary filter fusing gyroscope + gravity. */
    MEDIUM(0.85f),
    /** Gravity-only tilt fallback (no gyroscope and no rotation vector). */
    LOW(0.65f),
}

/**
 * Signed body-segment orientation angles relative to the calibrated Qiyam posture.
 *
 * Units:
 * - [flexionDeg], [lateralDeg], [twistDeg]: degrees (`deg`), range `[-180, 180]`.
 *   Forward prayer bend (Qiyam -> Ruku -> Sajda) is positive [flexionDeg].
 * - [flexionRateDps]: angular rate about the hinge axis in `deg/s`.
 * - [tiltFromQiyamDeg]: unsigned total tilt angle from the Qiyam vertical in `deg` (`[0, 180]`).
 *
 * Frame: calibrated body-segment frame anchored at Qiyam (`eVert` = vertical, `eHinge` = sagittal hinge,
 * `eLat` = lateral lean axis).
 *
 * Reusable mutable output owned by [OrientationEstimator] to avoid per-frame allocations.
 */
class BodyAngles {
    var flexionDeg: Float = 0f
    var lateralDeg: Float = 0f
    var twistDeg: Float = 0f
    var flexionRateDps: Float = 0f
    var tiltFromQiyamDeg: Float = 0f
    var quality: OrientationQuality = OrientationQuality.LOW
    var hingeLearned: Boolean = false

    fun reset() {
        flexionDeg = 0f
        lateralDeg = 0f
        twistDeg = 0f
        flexionRateDps = 0f
        tiltFromQiyamDeg = 0f
        quality = OrientationQuality.LOW
        hingeLearned = false
    }
}

/**
 * Estimates device orientation in world coordinates and decomposes body-segment angles
 * (`flexionDeg`, `lateralDeg`, `twistDeg`, `flexionRateDps`) relative to the Qiyam anchor.
 *
 * Primary source: `GAME_ROTATION_VECTOR` (or `ROTATION_VECTOR`) unit quaternion.
 * Fallback 1 (no rotvec): complementary filter integrating gyro and correcting with gravity (`alpha = 0.98` at 50 Hz).
 * Fallback 2 (no gyro): gravity-only tilt decomposition (`quality = OrientationQuality.LOW`).
 *
 * Units: angles in `deg`, rates in `deg/s`, gyro input in `rad/s`, gravity in `m/s²`.
 * Frame: maintains internal device->world quaternion (`+Z` up) and outputs body-segment [BodyAngles].
 *
 * Zero heap allocations on the hot `step(frame)` path.
 */
class OrientationEstimator(
    private val config: FusionConfig = FusionConfig.DEFAULT,
) {
    private val radToDeg: Float = (180.0 / PI).toFloat()

    // Current estimated device -> world unit quaternion
    var qx: Float = 0f
        private set
    var qy: Float = 0f
        private set
    var qz: Float = 0f
        private set
    var qw: Float = 1f
        private set

    var hasQuaternion: Boolean = false
        private set
    var quality: OrientationQuality = OrientationQuality.LOW
        private set

    // Complementary filter initialization flag
    private var compInitialized: Boolean = false

    // Qiyam reference anchor (device -> world quaternion + unit gravity in Qiyam device frame)
    private var hasQiyamAnchor: Boolean = false
    var isAnchorConfirmed: Boolean = false
        private set
    private var qiyamQx: Float = 0f
    private var qiyamQy: Float = 0f
    private var qiyamQz: Float = 0f
    private var qiyamQw: Float = 1f
    // eVert = unit up vector in Qiyam device frame (= unit gravity at Qiyam)
    private var vertX: Float = 0f
    private var vertY: Float = 1f
    private var vertZ: Float = 0f

    // Sagittal hinge axis (unit vector in Qiyam device frame, perpendicular to eVert)
    private var hingeX: Float = 1f
    private var hingeY: Float = 0f
    private var hingeZ: Float = 0f
    // Forward direction orthogonal to eVert and eHinge: eFwd = eHinge x eVert
    private var fwdX: Float = 0f
    private var fwdY: Float = 0f
    private var fwdZ: Float = 1f

    var hingeLearned: Boolean = false
        private set

    // Online principal gyro-axis accumulator for uncalibrated hinge learning
    private var gyroAxisAccX: Float = 0f
    private var gyroAxisAccY: Float = 0f
    private var gyroAxisAccZ: Float = 0f
    private var gyroAxisAccWeight: Float = 0f

    private var prevFlexionDeg: Float = 0f
    private var prevTimestampMs: Long = Long.MIN_VALUE

    /** Reusable output angles updated in-place by [step]. */
    val angles: BodyAngles = BodyAngles()

    /** Snapshot current estimated quaternion (cold-path helper for calibration). */
    fun currentQuaternion(): Quat = Quat(qx, qy, qz, qw).normalized()

    /**
     * Sets the Qiyam reference anchor from an explicit quaternion (and optional device gravity unit vector).
     * If [resetHinge] is true (e.g. quick pocket re-anchor when phone orientation inside pocket changed),
     * the hinge axis will be re-learned online on the first forward rotation exceeding `onlineHingeMinFlexDeg`.
     */
    fun setQiyamAnchor(
        qiyamQuat: Quat,
        qiyamGravityUnit: FloatArray? = null,
        resetHinge: Boolean = true,
    ) {
        val qn = qiyamQuat.normalized()
        qiyamQx = qn.x; qiyamQy = qn.y; qiyamQz = qn.z; qiyamQw = qn.w
        hasQiyamAnchor = true
        isAnchorConfirmed = true

        if (qiyamGravityUnit != null && qiyamGravityUnit.size >= 3) {
            val gm = sqrt(
                qiyamGravityUnit[0] * qiyamGravityUnit[0] +
                    qiyamGravityUnit[1] * qiyamGravityUnit[1] +
                    qiyamGravityUnit[2] * qiyamGravityUnit[2]
            )
            if (gm > 1e-4f) {
                vertX = qiyamGravityUnit[0] / gm
                vertY = qiyamGravityUnit[1] / gm
                vertZ = qiyamGravityUnit[2] / gm
            } else {
                computeVertFromQiyamQuat()
            }
        } else {
            computeVertFromQiyamQuat()
        }

        if (resetHinge) {
            hingeLearned = false
            gyroAxisAccX = 0f; gyroAxisAccY = 0f; gyroAxisAccZ = 0f; gyroAxisAccWeight = 0f
            initDefaultHinge()
        } else {
            reorthogonalizeBasis()
        }
    }

    /**
     * Computes the calibrated sagittal hinge axis from the Qiyam anchor and a bow/prostration anchor
     * (Ruku or Sajda). Positive flexion corresponds to rotating from Qiyam toward [bowQuat].
     */
    fun setHingeFromBowAnchor(bowQuat: Quat): Boolean {
        if (!hasQiyamAnchor) return false
        val bn = bowQuat.normalized()
        // qRel = conj(qQiyam) * qBow
        val rx = qiyamQw * bn.x - qiyamQx * bn.w - qiyamQy * bn.z + qiyamQz * bn.y
        val ry = qiyamQw * bn.y + qiyamQx * bn.z - qiyamQy * bn.w - qiyamQz * bn.x
        val rz = qiyamQw * bn.z - qiyamQx * bn.y + qiyamQy * bn.x - qiyamQz * bn.w
        val rw = qiyamQw * bn.w + qiyamQx * bn.x + qiyamQy * bn.y + qiyamQz * bn.z
        val sign = if (rw < 0f) -1f else 1f
        val ax = rx * sign
        val ay = ry * sign
        val az = rz * sign
        // Project rotation axis perpendicular to eVert
        val dotV = ax * vertX + ay * vertY + az * vertZ
        val hx = ax - dotV * vertX
        val hy = ay - dotV * vertY
        val hz = az - dotV * vertZ
        val hm = sqrt(hx * hx + hy * hy + hz * hz)
        if (!hm.isFinite() || hm < 0.08f) return false
        hingeX = hx / hm
        hingeY = hy / hm
        hingeZ = hz / hm
        reorthogonalizeBasis()
        hingeLearned = true
        return true
    }

    /**
     * Computes the calibrated hinge axis from gravity vectors only (when rotation vector is absent).
     */
    fun setHingeFromBowGravity(gx: Float, gy: Float, gz: Float): Boolean {
        if (!hasQiyamAnchor) return false
        val gm = sqrt(gx * gx + gy * gy + gz * gz)
        if (!gm.isFinite() || gm < 1e-4f) return false
        val ux = gx / gm; val uy = gy / gm; val uz = gz / gm
        // g_curr = qRel^-1 * eVert, so axis rotating eVert toward forward is g_curr x eVert
        val hx = uy * vertZ - uz * vertY
        val hy = uz * vertX - ux * vertZ
        val hz = ux * vertY - uy * vertX
        val hm = sqrt(hx * hx + hy * hy + hz * hz)
        if (!hm.isFinite() || hm < 0.15f) return false
        hingeX = hx / hm; hingeY = hy / hm; hingeZ = hz / hm
        reorthogonalizeBasis()
        hingeLearned = true
        return true
    }

    /**
     * Advances orientation estimation for one uniform-rate [FusedFrame] and updates [angles] in-place.
     * Allocation-free on the hot path.
     */
    fun step(frame: FusedFrame): BodyAngles {
        val dt = if (prevTimestampMs != Long.MIN_VALUE && frame.timestampMs > prevTimestampMs) {
            ((frame.timestampMs - prevTimestampMs) / 1000f).coerceIn(0.002f, 0.25f)
        } else {
            config.frameStepSec
        }
        prevTimestampMs = frame.timestampMs

        // 1. Update world orientation quaternion (rejecting non-finite sensor inputs)
        val rotFinite = frame.qx.isFinite() && frame.qy.isFinite() && frame.qz.isFinite() && frame.qw.isFinite()
        val gravFinite = frame.gx.isFinite() && frame.gy.isFinite() && frame.gz.isFinite()
        val gyroFinite = frame.wx.isFinite() && frame.wy.isFinite() && frame.wz.isFinite()
        val rotMagSq = if (rotFinite) {
            frame.qx * frame.qx + frame.qy * frame.qy + frame.qz * frame.qz + frame.qw * frame.qw
        } else {
            0f
        }
        val rotFresh = frame.hasRotationVector && frame.rotVecAgeMs <= 500L &&
            rotFinite && rotMagSq.isFinite() && rotMagSq >= 1e-6f
        if (rotFresh) {
            qx = frame.qx; qy = frame.qy; qz = frame.qz; qw = frame.qw
            normalizeCurrentQuat()
            hasQuaternion = true
            compInitialized = true
            quality = OrientationQuality.HIGH
        } else if (frame.hasGyro && gyroFinite && frame.gyroAgeMs <= 500L && frame.hasGravity && gravFinite) {
            stepComplementaryFilter(frame, dt)
            hasQuaternion = true
            quality = OrientationQuality.MEDIUM
        } else if (frame.hasGravity && gravFinite) {
            // Gravity-only fallback: construct tilt quaternion aligning device gravity with world +Z
            val gm = sqrt(frame.gx * frame.gx + frame.gy * frame.gy + frame.gz * frame.gz)
            if (gm.isFinite() && gm > 1e-3f) {
                setQuatFromGravity(frame.gx / gm, frame.gy / gm, frame.gz / gm)
                hasQuaternion = true
            }
            quality = OrientationQuality.LOW
        } else {
            quality = OrientationQuality.LOW
        }

        // Bootstrap Qiyam anchor lazily on first valid orientation if not yet calibrated
        if (!hasQiyamAnchor && (hasQuaternion || (frame.hasGravity && gravFinite))) {
            qiyamQx = qx; qiyamQy = qy; qiyamQz = qz; qiyamQw = qw
            if (frame.hasGravity && gravFinite) {
                val gm = sqrt(frame.gx * frame.gx + frame.gy * frame.gy + frame.gz * frame.gz)
                if (gm.isFinite() && gm > 1e-3f) {
                    vertX = frame.gx / gm; vertY = frame.gy / gm; vertZ = frame.gz / gm
                } else {
                    computeVertFromQiyamQuat()
                }
            } else {
                computeVertFromQiyamQuat()
            }
            hasQiyamAnchor = true
            isAnchorConfirmed = false
            hingeLearned = false
            initDefaultHinge()
        }

        if (!hasQiyamAnchor) {
            angles.reset()
            angles.quality = quality
            return angles
        }

        // 2. Decompose into signed (flexionDeg, lateralDeg, twistDeg)
        if (quality == OrientationQuality.LOW && frame.hasGravity) {
            decomposeGravityOnly(frame, dt)
        } else {
            decomposeQuaternion(frame, dt)
        }

        angles.quality = quality
        angles.hingeLearned = hingeLearned
        return angles
    }

    /** Rotates device-frame vector `(vx, vy, vz)` into world frame using current quaternion; returns world Z (up). */
    fun rotateDeviceVectorWorldZ(vx: Float, vy: Float, vz: Float): Float {
        if (!vx.isFinite() || !vy.isFinite() || !vz.isFinite()) return 0f
        if (!hasQuaternion) return vz
        val tx = 2f * (qy * vz - qz * vy)
        val ty = 2f * (qz * vx - qx * vz)
        val tz = 2f * (qx * vy - qy * vx)
        val out = vz + qw * tz + (qx * ty - qy * tx)
        return if (out.isFinite()) out else 0f
    }

    private fun decomposeQuaternion(frame: FusedFrame, dt: Float) {
        // qRel = conj(qQiyam) * q
        val rx = qiyamQw * qx - qiyamQx * qw - qiyamQy * qz + qiyamQz * qy
        val ry = qiyamQw * qy + qiyamQx * qz - qiyamQy * qw - qiyamQz * qx
        val rz = qiyamQw * qz - qiyamQx * qy + qiyamQy * qx - qiyamQz * qw
        val rw = qiyamQw * qw + qiyamQx * qx + qiyamQy * qy + qiyamQz * qz

        // uBody = rotate(qRel, eVert)
        val tx = 2f * (ry * vertZ - rz * vertY)
        val ty = 2f * (rz * vertX - rx * vertZ)
        val tz = 2f * (rx * vertY - ry * vertX)
        val ux = vertX + rw * tx + (ry * tz - rz * ty)
        val uy = vertY + rw * ty + (rz * tx - rx * tz)
        val uz = vertZ + rw * tz + (rx * ty - ry * tx)

        val dotVert = (ux * vertX + uy * vertY + uz * vertZ).coerceIn(-1f, 1f)
        val totalTiltDeg = acos(dotVert) * radToDeg

        // Online hinge learning when no bow anchor has been set yet
        if (!hingeLearned) {
            maybeLearnHingeOnline(rx, ry, rz, rw, totalTiltDeg, frame)
        }

        // Twist angle: remove shortest-arc tilt from eVert to uBody, leaving pure twist around eVert
        val twistDeg = computeTwistDeg(rx, ry, rz, rw, ux, uy, uz, dotVert)

        val flexDeg: Float
        val latDeg: Float
        if (hingeLearned) {
            val dotFwd = ux * fwdX + uy * fwdY + uz * fwdZ
            flexDeg = atan2(dotFwd, dotVert) * radToDeg
            val dotHinge = (ux * hingeX + uy * hingeY + uz * hingeZ).coerceIn(-1f, 1f)
            latDeg = asin(dotHinge) * radToDeg
        } else {
            // Before hinge is learned, use total forward tilt and withhold lateral rejection
            flexDeg = totalTiltDeg
            latDeg = 0f
        }

        // Flexion angular rate (deg/s) guarded against non-finite gyro or angle outputs
        val gyroFinite = frame.wx.isFinite() && frame.wy.isFinite() && frame.wz.isFinite()
        val rawRateDps = if (frame.hasGyro && gyroFinite && hingeLearned) {
            // Map device gyro into Qiyam frame: wQiyam = rotate(qRel, w)
            val wtx = 2f * (ry * frame.wz - rz * frame.wy)
            val wty = 2f * (rz * frame.wx - rx * frame.wz)
            val wtz = 2f * (rx * frame.wy - ry * frame.wx)
            val wqx = frame.wx + rw * wtx + (ry * wtz - rz * wty)
            val wqy = frame.wy + rw * wty + (rz * wtx - rx * wtz)
            val wqz = frame.wz + rw * wtz + (rx * wty - ry * wtx)
            (wqx * hingeX + wqy * hingeY + wqz * hingeZ) * radToDeg
        } else {
            (flexDeg - prevFlexionDeg) / dt
        }
        val rateDps = if (rawRateDps.isFinite()) rawRateDps else 0f

        if (flexDeg.isFinite() && latDeg.isFinite() && twistDeg.isFinite() && totalTiltDeg.isFinite()) {
            prevFlexionDeg = flexDeg
            angles.flexionDeg = flexDeg
            angles.lateralDeg = latDeg
            angles.twistDeg = twistDeg
            angles.flexionRateDps = rateDps
            angles.tiltFromQiyamDeg = totalTiltDeg
        }
    }

    private fun decomposeGravityOnly(frame: FusedFrame, dt: Float) {
        if (!frame.gx.isFinite() || !frame.gy.isFinite() || !frame.gz.isFinite()) return
        val gm = sqrt(frame.gx * frame.gx + frame.gy * frame.gy + frame.gz * frame.gz)
        if (!gm.isFinite() || gm < 1e-3f) return
        val ux = frame.gx / gm; val uy = frame.gy / gm; val uz = frame.gz / gm
        val dotVert = (ux * vertX + uy * vertY + uz * vertZ).coerceIn(-1f, 1f)
        val totalTiltDeg = acos(dotVert) * radToDeg

        if (!hingeLearned && totalTiltDeg >= config.onlineHingeMinFlexDeg) {
            setHingeFromBowGravity(ux, uy, uz)
        }

        val flexDeg: Float
        val latDeg: Float
        if (hingeLearned) {
            // g_curr = qRel^-1 * eVert, so forward projection is negated
            val dotFwd = -(ux * fwdX + uy * fwdY + uz * fwdZ)
            flexDeg = atan2(dotFwd, dotVert) * radToDeg
            val dotHinge = (-(ux * hingeX + uy * hingeY + uz * hingeZ)).coerceIn(-1f, 1f)
            latDeg = asin(dotHinge) * radToDeg
        } else {
            flexDeg = totalTiltDeg
            latDeg = 0f
        }

        val rawRateDps = (flexDeg - prevFlexionDeg) / dt
        val rateDps = if (rawRateDps.isFinite()) rawRateDps else 0f
        if (flexDeg.isFinite() && latDeg.isFinite() && totalTiltDeg.isFinite()) {
            prevFlexionDeg = flexDeg
            angles.flexionDeg = flexDeg
            angles.lateralDeg = latDeg
            angles.twistDeg = 0f
            angles.flexionRateDps = rateDps
            angles.tiltFromQiyamDeg = totalTiltDeg
        }
    }

    private fun maybeLearnHingeOnline(
        rx: Float, ry: Float, rz: Float, rw: Float,
        totalTiltDeg: Float,
        frame: FusedFrame,
    ) {
        // Accumulate principal horizontal gyro axis while actively rotating forward
        if (frame.hasGyro && frame.wx.isFinite() && frame.wy.isFinite() && frame.wz.isFinite()) {
            val wtx = 2f * (ry * frame.wz - rz * frame.wy)
            val wty = 2f * (rz * frame.wx - rx * frame.wz)
            val wtz = 2f * (rx * frame.wy - ry * frame.wx)
            val wqx = frame.wx + rw * wtx + (ry * wtz - rz * wty)
            val wqy = frame.wy + rw * wty + (rz * wtx - rx * wtz)
            val wqz = frame.wz + rw * wtz + (rx * wty - ry * wtx)
            val dotV = wqx * vertX + wqy * vertY + wqz * vertZ
            val hx = wqx - dotV * vertX
            val hy = wqy - dotV * vertY
            val hz = wqz - dotV * vertZ
            val hm = sqrt(hx * hx + hy * hy + hz * hz)
            if (hm.isFinite() && hm > 0.25f) {
                // Keep consistent sign with accumulated vector
                val align = if (gyroAxisAccWeight > 0f &&
                    (hx * gyroAxisAccX + hy * gyroAxisAccY + hz * gyroAxisAccZ) < 0f
                ) -1f else 1f
                gyroAxisAccX += hx * align
                gyroAxisAccY += hy * align
                gyroAxisAccZ += hz * align
                gyroAxisAccWeight += hm
            }
        }

        if (totalTiltDeg >= config.onlineHingeMinFlexDeg) {
            // Prefer relative rotation axis projected perpendicular to eVert (guarantees +flexion sign)
            val sign = if (rw < 0f) -1f else 1f
            val ax = rx * sign; val ay = ry * sign; val az = rz * sign
            val dotV = ax * vertX + ay * vertY + az * vertZ
            var hx = ax - dotV * vertX
            var hy = ay - dotV * vertY
            var hz = az - dotV * vertZ
            var hm = sqrt(hx * hx + hy * hy + hz * hz)
            if (hm < 0.08f && gyroAxisAccWeight > 0.5f) {
                hx = gyroAxisAccX; hy = gyroAxisAccY; hz = gyroAxisAccZ
                hm = sqrt(hx * hx + hy * hy + hz * hz)
            }
            if (hm >= 0.08f) {
                // Blend with accumulated gyro principal axis if available and aligned
                if (gyroAxisAccWeight > 0.5f) {
                    val gm = sqrt(gyroAxisAccX * gyroAxisAccX + gyroAxisAccY * gyroAxisAccY + gyroAxisAccZ * gyroAxisAccZ)
                    if (gm > 1e-4f) {
                        val gnx = gyroAxisAccX / gm; val gny = gyroAxisAccY / gm; val gnz = gyroAxisAccZ / gm
                        val align = if (hx * gnx + hy * gny + hz * gnz < 0f) -1f else 1f
                        hx = hx / hm * 0.6f + gnx * align * 0.4f
                        hy = hy / hm * 0.6f + gny * align * 0.4f
                        hz = hz / hm * 0.6f + gnz * align * 0.4f
                        val dot2 = hx * vertX + hy * vertY + hz * vertZ
                        hx -= dot2 * vertX; hy -= dot2 * vertY; hz -= dot2 * vertZ
                        hm = sqrt(hx * hx + hy * hy + hz * hz)
                    }
                }
                if (hm > 1e-4f) {
                    hingeX = hx / hm; hingeY = hy / hm; hingeZ = hz / hm
                    reorthogonalizeBasis()
                    hingeLearned = true
                }
            }
        }
    }

    private fun computeTwistDeg(
        rx: Float, ry: Float, rz: Float, rw: Float,
        ux: Float, uy: Float, uz: Float,
        dotVert: Float,
    ): Float {
        // qTilt = shortestArc(eVert, uBody)
        val tqx: Float; val tqy: Float; val tqz: Float; val tqw: Float
        if (dotVert > 0.99999f) {
            tqx = 0f; tqy = 0f; tqz = 0f; tqw = 1f
        } else if (dotVert < -0.99999f) {
            tqx = hingeX; tqy = hingeY; tqz = hingeZ; tqw = 0f
        } else {
            val cx = vertY * uz - vertZ * uy
            val cy = vertZ * ux - vertX * uz
            val cz = vertX * uy - vertY * ux
            val w = 1f + dotVert
            val m = sqrt(cx * cx + cy * cy + cz * cz + w * w).coerceAtLeast(1e-6f)
            tqx = cx / m; tqy = cy / m; tqz = cz / m; tqw = w / m
        }
        // qTwist = conj(qTilt) * qRel
        val twx = tqw * rx - tqx * rw - tqy * rz + tqz * ry
        val twy = tqw * ry + tqx * rz - tqy * rw - tqz * rx
        val twz = tqw * rz - tqx * ry + tqy * rx - tqz * rw
        val tww = tqw * rw + tqx * rx + tqy * ry + tqz * rz
        // Extract signed angle about eVert
        val sinHalf = twx * vertX + twy * vertY + twz * vertZ
        val cosHalf = tww
        return 2f * atan2(sinHalf, cosHalf) * radToDeg
    }

    private fun stepComplementaryFilter(frame: FusedFrame, dt: Float) {
        val gm = sqrt(frame.gx * frame.gx + frame.gy * frame.gy + frame.gz * frame.gz)
        if (!compInitialized) {
            if (gm > 1e-3f) {
                setQuatFromGravity(frame.gx / gm, frame.gy / gm, frame.gz / gm)
                compInitialized = true
            }
            return
        }

        // 1. Integrate gyroscope angular velocity: q_dot = 0.5 * q * (0, wx, wy, wz)
        val halfDt = 0.5f * dt
        val wx = frame.wx; val wy = frame.wy; val wz = frame.wz
        val dqx = (qw * wx + qy * wz - qz * wy) * halfDt
        val dqy = (qw * wy + qz * wx - qx * wz) * halfDt
        val dqz = (qw * wz + qx * wy - qy * wx) * halfDt
        val dqw = (-qx * wx - qy * wy - qz * wz) * halfDt
        qx += dqx; qy += dqy; qz += dqz; qw += dqw
        normalizeCurrentQuat()

        // 2. Gravity tilt correction with weight (1 - alpha)
        if (gm > 5.0f && gm < 15.0f) {
            val gxU = frame.gx / gm; val gyU = frame.gy / gm; val gzU = frame.gz / gm
            // Predicted device gravity = conj(q) * (0, 0, 1)
            val px = 2f * (qx * qz - qw * qy)
            val py = 2f * (qy * qz + qw * qx)
            val pz = 1f - 2f * (qx * qx + qy * qy)
            // Error axis in device frame: measured x predicted (rotates predicted gravity toward measured gravity)
            val ex = gyU * pz - gzU * py
            val ey = gzU * px - gxU * pz
            val ez = gxU * py - gyU * px
            val corrGain = 1f - config.complementaryGyroAlpha
            val cx = ex * corrGain
            val cy = ey * corrGain
            val cz = ez * corrGain
            // Apply small body-frame correction: q <- q * (1, 0.5 * c)
            val cqX = (qw * cx + qy * cz - qz * cy) * 0.5f
            val cqY = (qw * cy + qz * cx - qx * cz) * 0.5f
            val cqZ = (qw * cz + qx * cy - qy * cx) * 0.5f
            val cqW = (-qx * cx - qy * cy - qz * cz) * 0.5f
            qx += cqX; qy += cqY; qz += cqZ; qw += cqW
            normalizeCurrentQuat()
        }
    }

    private fun setQuatFromGravity(gxU: Float, gyU: Float, gzU: Float) {
        // Find quaternion q such that q * g_device = (0, 0, 1)
        val dot = gzU.coerceIn(-1f, 1f)
        if (dot > 0.99999f) {
            qx = 0f; qy = 0f; qz = 0f; qw = 1f
            return
        }
        if (dot < -0.99999f) {
            qx = 1f; qy = 0f; qz = 0f; qw = 0f
            return
        }
        // cross(gU, (0, 0, 1)) = (gyU, -gxU, 0)
        val cx = gyU
        val cy = -gxU
        val w = 1f + dot
        val m = sqrt(cx * cx + cy * cy + w * w).coerceAtLeast(1e-6f)
        qx = cx / m; qy = cy / m; qz = 0f; qw = w / m
    }

    private fun computeVertFromQiyamQuat() {
        // eVert = conj(qQiyam) * (0, 0, 1)
        vertX = 2f * (qiyamQx * qiyamQz - qiyamQw * qiyamQy)
        vertY = 2f * (qiyamQy * qiyamQz + qiyamQw * qiyamQx)
        vertZ = 1f - 2f * (qiyamQx * qiyamQx + qiyamQy * qiyamQy)
        val m = sqrt(vertX * vertX + vertY * vertY + vertZ * vertZ).coerceAtLeast(1e-6f)
        vertX /= m; vertY /= m; vertZ /= m
    }

    private fun initDefaultHinge() {
        // Pick device +X projected orthogonal to eVert (or +Y if eVert is nearly collinear with X)
        var rx = 1f; var ry = 0f; var rz = 0f
        if (abs(vertX) > 0.9f) { rx = 0f; ry = 1f; rz = 0f }
        val dot = rx * vertX + ry * vertY + rz * vertZ
        hingeX = rx - dot * vertX
        hingeY = ry - dot * vertY
        hingeZ = rz - dot * vertZ
        reorthogonalizeBasis()
    }

    private fun reorthogonalizeBasis() {
        // Ensure eHinge is unit and orthogonal to eVert
        val dot = hingeX * vertX + hingeY * vertY + hingeZ * vertZ
        hingeX -= dot * vertX
        hingeY -= dot * vertY
        hingeZ -= dot * vertZ
        val hm = sqrt(hingeX * hingeX + hingeY * hingeY + hingeZ * hingeZ).coerceAtLeast(1e-6f)
        hingeX /= hm; hingeY /= hm; hingeZ /= hm
        // eFwd = eHinge x eVert
        fwdX = hingeY * vertZ - hingeZ * vertY
        fwdY = hingeZ * vertX - hingeX * vertZ
        fwdZ = hingeX * vertY - hingeY * vertX
        val fm = sqrt(fwdX * fwdX + fwdY * fwdY + fwdZ * fwdZ).coerceAtLeast(1e-6f)
        fwdX /= fm; fwdY /= fm; fwdZ /= fm
    }

    private fun normalizeCurrentQuat() {
        val m = sqrt(qx * qx + qy * qy + qz * qz + qw * qw)
        if (m.isFinite() && m > 1e-6f) {
            qx /= m; qy /= m; qz /= m; qw /= m
        } else {
            qx = 0f; qy = 0f; qz = 0f; qw = 1f
        }
    }

    fun reset(keepQiyamAnchor: Boolean = false) {
        qx = 0f; qy = 0f; qz = 0f; qw = 1f
        hasQuaternion = false
        compInitialized = false
        quality = OrientationQuality.LOW
        prevFlexionDeg = 0f
        prevTimestampMs = Long.MIN_VALUE
        if (!keepQiyamAnchor) {
            hasQiyamAnchor = false
            isAnchorConfirmed = false
            hingeLearned = false
            gyroAxisAccX = 0f; gyroAxisAccY = 0f; gyroAxisAccZ = 0f; gyroAxisAccWeight = 0f
            initDefaultHinge()
        }
        angles.reset()
    }
}
