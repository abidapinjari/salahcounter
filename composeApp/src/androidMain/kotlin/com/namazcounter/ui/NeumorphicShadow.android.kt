package com.namazcounter.ui

import android.graphics.BlurMaskFilter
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

fun Modifier.neumorphic(
    shape: Shape,
    elevation: Dp = 8.dp,
    lightShadowColor: Color = Color.White.copy(alpha = 0.85f),
    darkShadowColor: Color = Color(0xFFA3B8D8).copy(alpha = 0.55f),
    strokeWidth: Dp = 1.dp,
    strokeTopColor: Color = Color.White.copy(alpha = 0.9f),
    strokeBottomColor: Color = Color(0xFFBACAE4).copy(alpha = 0.35f),
    surfaceTopColor: Color = Color(0xFFF7FAFF),
    surfaceBottomColor: Color = Color(0xFFE5EEFA),
): Modifier = this.drawBehind {
    val outline = shape.createOutline(size, layoutDirection, this)
    val roundRect = when (outline) {
        is Outline.Rounded -> outline.roundRect
        is Outline.Rectangle -> RoundRect(0f, 0f, size.width, size.height, CornerRadius.Zero)
        else -> RoundRect(0f, 0f, size.width, size.height, CornerRadius(size.minDimension / 2f))
    }

    val elevPx = elevation.toPx()
    val blurRadius = (elevPx * 1.35f).coerceAtLeast(1f)
    val lightOffset = -elevPx * 0.75f
    val darkOffset = elevPx * 0.90f

    drawIntoCanvas { canvas ->
        val nativeCanvas = canvas.nativeCanvas

        // 1. Light shadow (top-left)
        if (lightShadowColor.alpha > 0.01f) {
            val lightPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                color = lightShadowColor.toArgb()
                maskFilter = BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL)
            }
            nativeCanvas.drawRoundRect(
                roundRect.left + lightOffset,
                roundRect.top + lightOffset,
                roundRect.right + lightOffset,
                roundRect.bottom + lightOffset,
                roundRect.topLeftCornerRadius.x,
                roundRect.topLeftCornerRadius.y,
                lightPaint
            )
        }

        // 2. Dark shadow (bottom-right)
        if (darkShadowColor.alpha > 0.01f) {
            val darkPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                color = darkShadowColor.toArgb()
                maskFilter = BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL)
            }
            nativeCanvas.drawRoundRect(
                roundRect.left + darkOffset,
                roundRect.top + darkOffset,
                roundRect.right + darkOffset,
                roundRect.bottom + darkOffset,
                roundRect.topLeftCornerRadius.x,
                roundRect.topLeftCornerRadius.y,
                darkPaint
            )
        }
    }

    // 3. Surface fill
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

    // 4. Subtle rim / stroke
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
            cornerRadius = CornerRadius(
                (roundRect.topLeftCornerRadius.x - halfStroke).coerceAtLeast(0f),
                (roundRect.topLeftCornerRadius.y - halfStroke).coerceAtLeast(0f)
            ),
            style = Stroke(width = strokeWidth.toPx())
        )
    }
}

fun Modifier.coloredShadow(
    color: Color,
    alpha: Float = 0.45f,
    borderRadius: Dp = 28.dp,
    shadowRadius: Dp = 16.dp,
    offsetY: Dp = 8.dp,
    offsetX: Dp = 0.dp,
): Modifier = this.drawBehind {
    val radiusPx = shadowRadius.toPx().coerceAtLeast(1f)
    val offX = offsetX.toPx()
    val offY = offsetY.toPx()
    val cr = borderRadius.toPx()

    drawIntoCanvas { canvas ->
        val paint = android.graphics.Paint().apply {
            isAntiAlias = true
            this.color = color.copy(alpha = alpha).toArgb()
            maskFilter = BlurMaskFilter(radiusPx, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.nativeCanvas.drawRoundRect(
            offX,
            offY,
            size.width + offX,
            size.height + offY,
            cr,
            cr,
            paint
        )
    }
}
