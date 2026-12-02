package com.namazcounter.platform

import androidx.compose.runtime.Composable
import com.namazcounter.domain.SensorSnapshot

/**
 * Streams real-time fused hardware sensor snapshots (gravity, linear acceleration, gyroscope,
 * rotation vector, optional barometer, proximity, and ambient light) while [enabled] is true.
 * Automatically unregisters all listeners on dispose. Zero extra permissions required.
 */
@Composable
expect fun SensorStreamEffect(
    enabled: Boolean,
    onSample: (SensorSnapshot) -> Unit,
)
