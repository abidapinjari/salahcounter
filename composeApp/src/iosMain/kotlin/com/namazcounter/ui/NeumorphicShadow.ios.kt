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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.MaskFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.RRect

private fun blurRadiusToSigma(radiusPx: Float): Float {
    val clamped = radiusPx.coerceAtLeast(1f)
    return clamped * 0.57735f + 0.5f
}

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
    val sigma = blurRadiusToSigma(elevPx * 1.35f)
    val lightOffset = -elevPx * 0.75f
    val darkOffset = elevPx * 0.90f

    drawIntoCanvas { canvas ->
        val nativeCanvas = canvas.nativeCanvas

        // 1. Soft Skia blurred light shadow (top-left)
        if (lightShadowColor.alpha > 0.01f) {
            val lightPaint = Paint()
            try {
                lightPaint.isAntiAlias = true
                lightPaint.color = lightShadowColor.toArgb()
                lightPaint.maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, sigma)
                nativeCanvas.drawRRect(
                    RRect.makeXYWH(
                        l = roundRect.left + lightOffset,
                        t = roundRect.top + lightOffset,
                        w = roundRect.width,
                        h = roundRect.height,
                        xRad = roundRect.topLeftCornerRadius.x,
                        yRad = roundRect.topLeftCornerRadius.y,
                    ),
                    lightPaint,
                )
            } finally {
                lightPaint.close()
            }
        }

        // 2. Soft Skia blurred dark shadow (bottom-right)
        if (darkShadowColor.alpha > 0.01f) {
            val darkPaint = Paint()
            try {
                darkPaint.isAntiAlias = true
                darkPaint.color = darkShadowColor.toArgb()
                darkPaint.maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, sigma)
                nativeCanvas.drawRRect(
                    RRect.makeXYWH(
                        l = roundRect.left + darkOffset,
                        t = roundRect.top + darkOffset,
                        w = roundRect.width,
                        h = roundRect.height,
                        xRad = roundRect.topLeftCornerRadius.x,
                        yRad = roundRect.topLeftCornerRadius.y,
                    ),
                    darkPaint,
                )
            } finally {
                darkPaint.close()
            }
        }
    }

    // 3. Surface fill
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(surfaceTopColor, surfaceBottomColor),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        ),
        topLeft = Offset(roundRect.left, roundRect.top),
        size = Size(roundRect.width, roundRect.height),
        cornerRadius = roundRect.topLeftCornerRadius,
    )

    // 4. Subtle rim / stroke
    if (strokeWidth > 0.dp) {
        val halfStroke = strokeWidth.toPx() / 2f
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(strokeTopColor, strokeBottomColor),
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            ),
            topLeft = Offset(roundRect.left + halfStroke, roundRect.top + halfStroke),
            size = Size(roundRect.width - strokeWidth.toPx(), roundRect.height - strokeWidth.toPx()),
            cornerRadius = CornerRadius(
                (roundRect.topLeftCornerRadius.x - halfStroke).coerceAtLeast(0f),
                (roundRect.topLeftCornerRadius.y - halfStroke).coerceAtLeast(0f),
            ),
            style = Stroke(width = strokeWidth.toPx()),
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
    val sigma = blurRadiusToSigma(shadowRadius.toPx())
    val offX = offsetX.toPx()
    val offY = offsetY.toPx()
    val cr = borderRadius.toPx()

    drawIntoCanvas { canvas ->
        val paint = Paint()
        try {
            paint.isAntiAlias = true
            paint.color = color.copy(alpha = alpha).toArgb()
            paint.maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, sigma)
            canvas.nativeCanvas.drawRRect(
                RRect.makeXYWH(
                    l = offX,
                    t = offY,
                    w = size.width,
                    h = size.height,
                    xRad = cr,
                    yRad = cr,
                ),
                paint,
            )
        } finally {
            paint.close()
        }
    }
}
