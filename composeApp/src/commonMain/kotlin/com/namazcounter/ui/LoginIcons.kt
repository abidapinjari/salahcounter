package com.namazcounter.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun PersonOutlineIcon(
    modifier: Modifier = Modifier.size(20.dp),
    tint: Color = Color(0xFF6E8098),
    strokeWidth: Dp = 1.8.dp,
) {
    Canvas(modifier = modifier) {
        val sw = strokeWidth.toPx()
        val w = size.width
        val h = size.height

        // Head circle
        val headRadius = w * 0.22f
        val headCenter = Offset(w * 0.5f, h * 0.32f)
        drawCircle(
            color = tint,
            radius = headRadius,
            center = headCenter,
            style = Stroke(width = sw)
        )

        // Shoulders arc
        val shoulderPath = Path().apply {
            moveTo(w * 0.18f, h * 0.88f)
            cubicTo(
                w * 0.18f, h * 0.65f,
                w * 0.32f, h * 0.60f,
                w * 0.50f, h * 0.60f
            )
            cubicTo(
                w * 0.68f, h * 0.60f,
                w * 0.82f, h * 0.65f,
                w * 0.82f, h * 0.88f
            )
        }
        drawPath(
            path = shoulderPath,
            color = tint,
            style = Stroke(width = sw, cap = StrokeCap.Round)
        )
    }
}

@Composable
fun LockOutlineIcon(
    modifier: Modifier = Modifier.size(20.dp),
    tint: Color = Color(0xFF6E8098),
    strokeWidth: Dp = 1.8.dp,
) {
    Canvas(modifier = modifier) {
        val sw = strokeWidth.toPx()
        val w = size.width
        val h = size.height

        // Shackle arc
        val shacklePath = Path().apply {
            moveTo(w * 0.30f, h * 0.44f)
            lineTo(w * 0.30f, h * 0.28f)
            cubicTo(
                w * 0.30f, h * 0.12f,
                w * 0.70f, h * 0.12f,
                w * 0.70f, h * 0.28f
            )
            lineTo(w * 0.70f, h * 0.44f)
        }
        drawPath(
            path = shacklePath,
            color = tint,
            style = Stroke(width = sw, cap = StrokeCap.Round)
        )

        // Body rounded rect
        val bodyWidth = w * 0.68f
        val bodyHeight = h * 0.46f
        val bodyLeft = (w - bodyWidth) / 2f
        val bodyTop = h * 0.44f
        drawRoundRect(
            color = tint,
            topLeft = Offset(bodyLeft, bodyTop),
            size = Size(bodyWidth, bodyHeight),
            cornerRadius = CornerRadius(w * 0.10f),
            style = Stroke(width = sw)
        )

        // Small keyhole dot
        drawCircle(
            color = tint,
            radius = w * 0.055f,
            center = Offset(w * 0.5f, bodyTop + bodyHeight * 0.45f),
            style = Fill
        )
    }
}

@Composable
fun EyeOffOutlineIcon(
    modifier: Modifier = Modifier.size(20.dp),
    tint: Color = Color(0xFF6E8098),
    strokeWidth: Dp = 1.8.dp,
) {
    Canvas(modifier = modifier) {
        val sw = strokeWidth.toPx()
        val w = size.width
        val h = size.height

        // Eye top arc
        val eyeTop = Path().apply {
            moveTo(w * 0.12f, h * 0.50f)
            cubicTo(
                w * 0.30f, h * 0.25f,
                w * 0.70f, h * 0.25f,
                w * 0.88f, h * 0.50f
            )
        }
        drawPath(path = eyeTop, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round))

        // Eye bottom arc
        val eyeBottom = Path().apply {
            moveTo(w * 0.12f, h * 0.50f)
            cubicTo(
                w * 0.30f, h * 0.75f,
                w * 0.70f, h * 0.75f,
                w * 0.88f, h * 0.50f
            )
        }
        drawPath(path = eyeBottom, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round))

        // Pupil circle
        drawCircle(
            color = tint,
            radius = w * 0.14f,
            center = Offset(w * 0.5f, h * 0.50f),
            style = Stroke(width = sw)
        )

        // Diagonal slash
        drawLine(
            color = tint,
            start = Offset(w * 0.15f, h * 0.85f),
            end = Offset(w * 0.85f, h * 0.15f),
            strokeWidth = sw,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun ArrowForwardIcon(
    modifier: Modifier = Modifier.size(18.dp),
    tint: Color = Color.White,
    strokeWidth: Dp = 2.2.dp,
) {
    Canvas(modifier = modifier) {
        val sw = strokeWidth.toPx()
        val w = size.width
        val h = size.height

        // Shaft
        drawLine(
            color = tint,
            start = Offset(w * 0.22f, h * 0.5f),
            end = Offset(w * 0.78f, h * 0.5f),
            strokeWidth = sw,
            cap = StrokeCap.Round
        )

        // Head
        val headPath = Path().apply {
            moveTo(w * 0.55f, h * 0.26f)
            lineTo(w * 0.78f, h * 0.5f)
            lineTo(w * 0.55f, h * 0.74f)
        }
        drawPath(
            path = headPath,
            color = tint,
            style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun CheckmarkIcon(
    modifier: Modifier = Modifier.size(12.dp),
    tint: Color = Color.White,
    strokeWidth: Dp = 2.2.dp,
) {
    Canvas(modifier = modifier) {
        val sw = strokeWidth.toPx()
        val w = size.width
        val h = size.height

        val path = Path().apply {
            moveTo(w * 0.16f, h * 0.50f)
            lineTo(w * 0.42f, h * 0.78f)
            lineTo(w * 0.86f, h * 0.22f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}
