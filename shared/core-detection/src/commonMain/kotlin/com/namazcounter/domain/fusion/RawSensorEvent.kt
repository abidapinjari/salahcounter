package com.namazcounter.domain.fusion

/**
 * Hardware sensor channels ingested by the Detection V3 fusion pipeline.
 *
 * Units and coordinate frames per channel:
 * - [ACCEL]: device-frame specific force `(ax, ay, az)` in `m/s²` (`v3 = 0`).
 * - [GRAVITY]: device-frame gravity vector `(gx, gy, gz)` in `m/s²` (`v3 = 0`).
 * - [LINEAR_ACCEL]: device-frame linear acceleration `(lx, ly, lz)` in `m/s²` (`v3 = 0`).
 * - [GYRO]: device-frame angular velocity `(wx, wy, wz)` in `rad/s` (`v3 = 0`).
 * - [GAME_ROTATION_VECTOR]: unit quaternion `(x, y, z, w)` rotating device frame into gravity-aligned world frame (no magnetometer).
 * - [ROTATION_VECTOR]: unit quaternion `(x, y, z, w)` rotating device frame into magnetic-world frame (fallback when game rotation vector is absent).
 * - [PRESSURE]: barometric pressure `v0` in `hPa` (`v1..v3 = 0`).
 * - [PROXIMITY]: `v0` in cm or normalized distance; `v1 > 0.5f` indicates near/covered (`v0 = 0f, v1 = 1f` when near).
 * - [LIGHT]: ambient illuminance `v0` in `lux` (`v1..v3 = 0`).
 * - [STEP]: discrete step trigger (`v0 = 1f`, `v1..v3 = 0`).
 * - [SIGNIFICANT_MOTION]: one-shot significant-motion trigger (`v0 = 1f`, `v1..v3 = 0`).
 */
enum class RawSensorType(val csvCode: String) {
    ACCEL("accel"),
    GRAVITY("gravity"),
    LINEAR_ACCEL("linear_accel"),
    GYRO("gyro"),
    GAME_ROTATION_VECTOR("game_rotvec"),
    ROTATION_VECTOR("rotvec"),
    PRESSURE("pressure"),
    PROXIMITY("proximity"),
    LIGHT("light"),
    STEP("step"),
    SIGNIFICANT_MOTION("sig_motion");

    val isMotionChannel: Boolean
        get() = when (this) {
            ACCEL, GRAVITY, LINEAR_ACCEL, GYRO, GAME_ROTATION_VECTOR, ROTATION_VECTOR -> true
            PRESSURE, PROXIMITY, LIGHT, STEP, SIGNIFICANT_MOTION -> false
        }

    companion object {
        fun fromCsvCode(code: String): RawSensorType? {
            val trimmed = code.trim()
            return entries.firstOrNull {
                it.csvCode.equals(trimmed, ignoreCase = true) ||
                    it.name.equals(trimmed, ignoreCase = true)
            }
        }
    }
}

/**
 * Platform-neutral sensor accuracy level reported via Android `onAccuracyChanged` or iOS calibration state.
 */
enum class SensorChannelAccuracy(val weight: Float) {
    UNRELIABLE(0.25f),
    LOW(0.60f),
    MEDIUM(0.85f),
    HIGH(1.0f);

    companion object {
        /** Maps Android `SensorManager.SENSOR_STATUS_*` constants to [SensorChannelAccuracy]. */
        fun fromPlatformCode(code: Int): SensorChannelAccuracy = when (code) {
            3 -> HIGH
            2 -> MEDIUM
            1 -> LOW
            else -> UNRELIABLE
        }
    }
}

/**
 * Reusable raw sensor sample emitted by platform sensor drivers (Android `SensorEvent` / iOS `CMDeviceMotion`)
 * or replay loaders.
 *
 * Units: see [RawSensorType]. [timestampNanos] is monotonic boot-relative nanoseconds (`elapsedRealtimeNanos`
 * on Android, `motion.timestamp * 1e9` on iOS) — never wall-clock epoch time.
 *
 * Ownership contract:
 * Producers and ring buffers may reuse [RawSensorEvent] instances across callbacks to stay allocation-free
 * on the hot path. Consumers MUST read all required fields synchronously during `onEvent(event)` and MUST NOT
 * retain a reference to the mutable instance beyond the callback.
 */
class RawSensorEvent(
    var type: RawSensorType = RawSensorType.ACCEL,
    var v0: Float = 0f,
    var v1: Float = 0f,
    var v2: Float = 0f,
    var v3: Float = 0f,
    var timestampNanos: Long = 0L,
    var accuracy: Int = 3,
) {
    fun set(
        type: RawSensorType,
        v0: Float,
        v1: Float = 0f,
        v2: Float = 0f,
        v3: Float = 0f,
        timestampNanos: Long,
        accuracy: Int = 3,
    ) {
        this.type = type
        this.v0 = v0
        this.v1 = v1
        this.v2 = v2
        this.v3 = v3
        this.timestampNanos = timestampNanos
        this.accuracy = accuracy
    }

    fun copyFrom(other: RawSensorEvent) {
        this.type = other.type
        this.v0 = other.v0
        this.v1 = other.v1
        this.v2 = other.v2
        this.v3 = other.v3
        this.timestampNanos = other.timestampNanos
        this.accuracy = other.accuracy
    }

    /** Encodes a [RawSensorType.PROXIMITY] event using the shared contract: `v0` = distance cm, `v1 > 0.5f` = near. */
    fun setProximity(
        near: Boolean,
        distanceCm: Float = if (near) 0f else DEFAULT_FAR_CM,
        timestampNanos: Long,
        accuracy: Int = 3,
    ) {
        set(
            type = RawSensorType.PROXIMITY,
            v0 = distanceCm,
            v1 = if (near) NEAR_FLAG else FAR_FLAG,
            v2 = 0f,
            v3 = 0f,
            timestampNanos = timestampNanos,
            accuracy = accuracy,
        )
    }

    companion object {
        const val NEAR_FLAG: Float = 1f
        const val FAR_FLAG: Float = 0f
        const val DEFAULT_FAR_CM: Float = 5f
    }
}

/**
 * Per-channel sensor accuracy snapshot across the hardware channels tracked by Detection V3.
 *
 * Units: dimensionless accuracy levels ([SensorChannelAccuracy]).
 * Frame: sensor-channel metadata (frame-independent).
 */
data class SensorAccuracyState(
    val accel: SensorChannelAccuracy = SensorChannelAccuracy.HIGH,
    val gravity: SensorChannelAccuracy = SensorChannelAccuracy.HIGH,
    val linearAccel: SensorChannelAccuracy = SensorChannelAccuracy.HIGH,
    val gyro: SensorChannelAccuracy = SensorChannelAccuracy.HIGH,
    val rotationVector: SensorChannelAccuracy = SensorChannelAccuracy.HIGH,
    val pressure: SensorChannelAccuracy = SensorChannelAccuracy.HIGH,
    val proximity: SensorChannelAccuracy = SensorChannelAccuracy.HIGH,
    val light: SensorChannelAccuracy = SensorChannelAccuracy.HIGH,
) {
    fun accuracyFor(type: RawSensorType): SensorChannelAccuracy = when (type) {
        RawSensorType.ACCEL -> accel
        RawSensorType.GRAVITY -> gravity
        RawSensorType.LINEAR_ACCEL -> linearAccel
        RawSensorType.GYRO -> gyro
        RawSensorType.GAME_ROTATION_VECTOR, RawSensorType.ROTATION_VECTOR -> rotationVector
        RawSensorType.PRESSURE -> pressure
        RawSensorType.PROXIMITY -> proximity
        RawSensorType.LIGHT -> light
        RawSensorType.STEP, RawSensorType.SIGNIFICANT_MOTION -> SensorChannelAccuracy.HIGH
    }
}
