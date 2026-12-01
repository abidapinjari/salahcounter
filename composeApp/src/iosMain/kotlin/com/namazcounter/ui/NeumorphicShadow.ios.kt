package com.namazcounter.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

actual fun Modifier.neumorphic(
    shape: Shape,
    elevation: Dp,
    lightShadowColor: Color,
    darkShadowColor: Color,
    strokeWidth: Dp,
    strokeTopColor: Color,
    strokeBottomColor: Color,
    surfaceTopColor: Color,
    surfaceBottomColor: Color,
): Modifier = this.drawBehind {
    val outline = shape.createOutline(size, layoutDirection, this)
    val roundRect = when (outline) {
        is Outline.Rounded -> outline.roundRect
        is Outline.Rectangle -> RoundRect(0f, 0f, size.width, size.height, CornerRadius.Zero)
        else -> RoundRect(0f, 0f, size.width, size.height, CornerRadius(size.minDimension / 2f))
    }

    val elevPx = elevation.toPx()
    val lightOffset = -elevPx * 0.7f
    val darkOffset = elevPx * 0.8f

    // Light shadow
    if (lightShadowColor.alpha > 0.01f) {
        drawRoundRect(
            color = lightShadowColor,
            topLeft = Offset(roundRect.left + lightOffset, roundRect.top + lightOffset),
            size = Size(roundRect.width, roundRect.height),
            cornerRadius = roundRect.topLeftCornerRadius
        )
    }

    // Dark shadow
    if (darkShadowColor.alpha > 0.01f) {
        drawRoundRect(
            color = darkShadowColor,
            topLeft = Offset(roundRect.left + darkOffset, roundRect.top + darkOffset),
            size = Size(roundRect.width, roundRect.height),
            cornerRadius = roundRect.topLeftCornerRadius
        )
    }

    // Surface
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(surfaceTopColor, surfaceBottomColor),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        ),
        topLeft = Offset(roundRect.left, roundRect.top),
        size = Size(roundRect.width, roundRect.height),
        cornerRadius = roundRect.topLeftCornerRadius
    )

    // Rim
    if (strokeWidth > 0.dp) {
        val halfStroke = strokeWidth.toPx() / 2f
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(strokeTopColor, strokeBottomColor),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            ),
            topLeft = Offset(roundRect.left + halfStroke, roundRect.top + halfStroke),
            size = Size(roundRect.width - strokeWidth.toPx(), roundRect.height - strokeWidth.toPx()),
            cornerRadius = roundRect.topLeftCornerRadius,
            style = Stroke(width = strokeWidth.toPx())
        )
    }
}

actual fun Modifier.coloredShadow(
    color: Color,
    alpha: Float,
    borderRadius: Dp,
    shadowRadius: Dp,
    offsetY: Dp,
    offsetX: Dp,
): Modifier = this.drawBehind {
    drawRoundRect(
        color = color.copy(alpha = alpha),
        topLeft = Offset(offsetX.toPx(), offsetY.toPx()),
        size = size,
        cornerRadius = CornerRadius(borderRadius.toPx())
    )
}
