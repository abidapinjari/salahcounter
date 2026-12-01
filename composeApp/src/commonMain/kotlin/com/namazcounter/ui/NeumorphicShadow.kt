package com.namazcounter.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

expect fun Modifier.neumorphic(
    shape: Shape,
    elevation: Dp = 8.dp,
    lightShadowColor: Color = Color.White.copy(alpha = 0.85f),
    darkShadowColor: Color = Color(0xFFA3B8D8).copy(alpha = 0.55f),
    strokeWidth: Dp = 1.dp,
    strokeTopColor: Color = Color.White.copy(alpha = 0.9f),
    strokeBottomColor: Color = Color(0xFFBACAE4).copy(alpha = 0.35f),
    surfaceTopColor: Color = Color(0xFFF7FAFF),
    surfaceBottomColor: Color = Color(0xFFE5EEFA),
): Modifier

expect fun Modifier.coloredShadow(
    color: Color,
    alpha: Float = 0.45f,
    borderRadius: Dp = 28.dp,
    shadowRadius: Dp = 16.dp,
    offsetY: Dp = 8.dp,
    offsetX: Dp = 0.dp,
): Modifier
