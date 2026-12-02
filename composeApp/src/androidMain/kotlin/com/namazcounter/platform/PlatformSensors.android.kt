package com.namazcounter.platform

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.namazcounter.domain.SensorCapabilities
import com.namazcounter.domain.SensorSnapshot
import com.namazcounter.domain.Vec3
import kotlin.math.PI

@Composable
actual fun SensorStreamEffect(
    enabled: Boolean,
    onSample: (SensorSnapshot) -> Unit,
) {
    val context = LocalContext.current
    val latestOnSample by rememberUpdatedState(onSample)

    DisposableEffect(enabled, context) {
        if (!enabled) return@DisposableEffect onDispose { }

        val sensorManager = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return@DisposableEffect onDispose { }
        val mainHandler = Handler(Looper.getMainLooper())

        val gravitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        val accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val linAccelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        val gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val rotSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val pressureSensor = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)
        val proximitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        val lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)

        val capabilities = SensorCapabilities(
            hasGravity = gravitySensor != null || accelSensor != null,
            hasLinearAcceleration = linAccelSensor != null || accelSensor != null,
            hasGyroscope = gyroSensor != null,
            hasRotationVector = rotSensor != null,
            hasProximity = proximitySensor != null,
            hasLight = lightSensor != null,
            hasBarometer = pressureSensor != null,
        )

        val proxThresholdCm = proximitySensor?.maximumRange?.coerceAtMost(5.0f) ?: 5.0f

        var curGravity = Vec3()
        var synthGravityInitialized = false
        var curLinAccel = Vec3()
        var curGyro = Vec3()
        var curPitchDeg: Float? = null
        var curRollDeg: Float? = null
        var curPressure: Float? = null
        var curProximityNear: Boolean? = null
        var curLightLux: Float? = null

        val rotMatrix = FloatArray(9)
        val orientationAngles = FloatArray(3)
        var lastEmitMs = 0L
        var disposed = false

        fun emitSnapshot(nowMs: Long, force: Boolean = false) {
            if (disposed) return
            if (!force && nowMs - lastEmitMs < 60L) return
            lastEmitMs = nowMs
            val snapshot = SensorSnapshot(
                gravity = curGravity,
                linearAccel = curLinAccel,
                gyroscope = curGyro,
                rotationPitchDeg = curPitchDeg,
                rotationRollDeg = curRollDeg,
                pressureHpa = curPressure,
                proximityNear = curProximityNear,
                lightLux = curLightLux,
                capabilities = capabilities,
                timestampMs = nowMs,
            )
            mainHandler.post {
                if (!disposed) latestOnSample(snapshot)
            }
        }

        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

            override fun onSensorChanged(event: SensorEvent) {
                if (disposed) return
                val nowMs = System.currentTimeMillis()
                var immediate = false
                when (event.sensor.type) {
                    Sensor.TYPE_GRAVITY -> {
                        curGravity = Vec3(event.values[0], event.values[1], event.values[2])
                    }
                    Sensor.TYPE_ACCELEROMETER -> {
                        val ax = event.values[0]
                        val ay = event.values[1]
                        val az = event.values[2]
                        if (gravitySensor == null) {
                            curGravity = if (!synthGravityInitialized) {
                                synthGravityInitialized = true
                                Vec3(ax, ay, az)
                            } else {
                                Vec3(
                                    curGravity.x * 0.80f + ax * 0.20f,
                                    curGravity.y * 0.80f + ay * 0.20f,
                                    curGravity.z * 0.80f + az * 0.20f,
                                )
                            }
                        }
                        if (linAccelSensor == null) {
                            curLinAccel = Vec3(ax - curGravity.x, ay - curGravity.y, az - curGravity.z)
                        }
                    }
                    Sensor.TYPE_LINEAR_ACCELERATION -> {
                        curLinAccel = Vec3(event.values[0], event.values[1], event.values[2])
                    }
                    Sensor.TYPE_GYROSCOPE -> {
                        curGyro = Vec3(event.values[0], event.values[1], event.values[2])
                    }
                    Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR -> {
                        try {
                            SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                            SensorManager.getOrientation(rotMatrix, orientationAngles)
                            curPitchDeg = (orientationAngles[1] * 180.0 / PI).toFloat()
                            curRollDeg = (orientationAngles[2] * 180.0 / PI).toFloat()
                        } catch (_: Throwable) {}
                    }
                    Sensor.TYPE_PRESSURE -> {
                        curPressure = event.values[0]
                    }
                    Sensor.TYPE_PROXIMITY -> {
                        val near = event.values[0] < proxThresholdCm
                        if (curProximityNear != near) immediate = true
                        curProximityNear = near
                    }
                    Sensor.TYPE_LIGHT -> {
                        curLightLux = event.values[0]
                    }
                }
                emitSnapshot(nowMs, force = immediate)
            }
        }

        // SENSOR_DELAY_GAME (~50Hz) stays safely below Android 12+'s 200Hz rate cap (no extra permissions)
        val motionDelay = SensorManager.SENSOR_DELAY_GAME
        val envDelay = SensorManager.SENSOR_DELAY_NORMAL

        gravitySensor?.let { sensorManager.registerListener(listener, it, motionDelay) }
        if (gravitySensor == null || linAccelSensor == null) {
            accelSensor?.let { sensorManager.registerListener(listener, it, motionDelay) }
        }
        linAccelSensor?.let { sensorManager.registerListener(listener, it, motionDelay) }
        gyroSensor?.let { sensorManager.registerListener(listener, it, motionDelay) }
        rotSensor?.let { sensorManager.registerListener(listener, it, motionDelay) }
        pressureSensor?.let { sensorManager.registerListener(listener, it, envDelay) }
        proximitySensor?.let { sensorManager.registerListener(listener, it, envDelay) }
        lightSensor?.let { sensorManager.registerListener(listener, it, envDelay) }

        // Publish initial capabilities immediately so UI knows available sensors right away
        emitSnapshot(System.currentTimeMillis(), force = true)

        onDispose {
            disposed = true
            try {
                sensorManager.unregisterListener(listener)
            } catch (_: Throwable) {}
            mainHandler.removeCallbacksAndMessages(null)
        }
    }
}
