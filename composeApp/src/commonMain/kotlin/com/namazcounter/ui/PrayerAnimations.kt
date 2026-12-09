package com.namazcounter.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.domain.Posture
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

// =========================================================================
// ARTICULATED 2D KINEMATIC PRAYER RIG & REALISTIC RENDERING ENGINE
// =========================================================================

/**
 * Normalized 2D joint coordinates for an articulated side-profile worshipper facing LEFT (toward Qibla).
 * Origin (0, 0) is the ankle/floor contact center; +X is right (behind), -X is left (Qibla),
 * and -Y is upward (in units of body scale `s`, where total standing height ≈ 1.0 * s).
 */
private data class KinematicPose(
    val head: Offset,
    val neck: Offset,
    val shoulder: Offset,
    val chest: Offset,
    val elbow: Offset,
    val wrist: Offset,
    val hip: Offset,
    val knee: Offset,
    val ankle: Offset,
    val toe: Offset,
    val shadowCenterX: Float,
    val shadowHalfWidth: Float,
)

private fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun lerpOffset(a: Offset, b: Offset, t: Float): Offset =
    Offset(lerpF(a.x, b.x, t), lerpF(a.y, b.y, t))

private fun smoothstep(t: Float): Float =
    AppTheme.SubtleEaseInOut.transform(t.coerceIn(0f, 1f))

/**
 * Interpolates a child joint around its parent joint using shortest-arc polar rotation + length
 * interpolation so limbs swing along realistic anatomical arcs instead of shrinking linearly.
 */
private fun lerpJointArc(
    parentA: Offset,
    childA: Offset,
    parentB: Offset,
    childB: Offset,
    parentOut: Offset,
    t: Float,
): Offset {
    val dxA = childA.x - parentA.x
    val dyA = childA.y - parentA.y
    val dxB = childB.x - parentB.x
    val dyB = childB.y - parentB.y
    val lenA = kotlin.math.hypot(dxA, dyA)
    val lenB = kotlin.math.hypot(dxB, dyB)
    val angA = atan2(dyA.toDouble(), dxA.toDouble())
    val angB = atan2(dyB.toDouble(), dxB.toDouble())
    var delta = angB - angA
    while (delta > PI) delta -= 2.0 * PI
    while (delta < -PI) delta += 2.0 * PI
    val ang = angA + delta * t.toDouble()
    val len = lerpF(lenA, lenB, t)
    return Offset(
        parentOut.x + (cos(ang) * len).toFloat(),
        parentOut.y + (sin(ang) * len).toFloat()
    )
}

private fun lerpPose(a: KinematicPose, b: KinematicPose, rawT: Float): KinematicPose {
    val t = smoothstep(rawT)
    val ankle = lerpOffset(a.ankle, b.ankle, t)
    val toe = lerpOffset(a.toe, b.toe, t)
    val knee = lerpOffset(a.knee, b.knee, t)
    val hip = lerpOffset(a.hip, b.hip, t)

    // Rotate torso, neck, head, and arms along natural anatomical arcs around their parent joints
    val shoulder = lerpJointArc(a.hip, a.shoulder, b.hip, b.shoulder, hip, t)
    val chest = lerpJointArc(a.hip, a.chest, b.hip, b.chest, hip, t)
    val neck = lerpJointArc(a.shoulder, a.neck, b.shoulder, b.neck, shoulder, t)
    val head = lerpJointArc(a.neck, a.head, b.neck, b.head, neck, t)
    val elbow = lerpJointArc(a.shoulder, a.elbow, b.shoulder, b.elbow, shoulder, t)
    val wrist = lerpJointArc(a.elbow, a.wrist, b.elbow, b.wrist, elbow, t)

    return KinematicPose(
        head = head,
        neck = neck,
        shoulder = shoulder,
        chest = chest,
        elbow = elbow,
        wrist = wrist,
        hip = hip,
        knee = knee,
        ankle = ankle,
        toe = toe,
        shadowCenterX = lerpF(a.shadowCenterX, b.shadowCenterX, t),
        shadowHalfWidth = lerpF(a.shadowHalfWidth, b.shadowHalfWidth, t),
    )
}

private object PrayerPoses {
    // 1. Qiyam: serene upright stance, hands gently folded at lower chest
    val QIYAM = KinematicPose(
        head = Offset(0.00f, -0.92f),
        neck = Offset(0.01f, -0.82f),
        shoulder = Offset(0.02f, -0.77f),
        chest = Offset(0.01f, -0.63f),
        elbow = Offset(0.03f, -0.58f),
        wrist = Offset(-0.10f, -0.57f),
        hip = Offset(0.02f, -0.49f),
        knee = Offset(0.00f, -0.25f),
        ankle = Offset(0.01f, -0.02f),
        toe = Offset(-0.10f, -0.01f),
        shadowCenterX = -0.02f,
        shadowHalfWidth = 0.16f,
    )

    // 2. Ruku: true 90-degree flat-back bow, knees straight, palms resting cleanly on knees
    val RUKU = KinematicPose(
        head = Offset(-0.46f, -0.50f),
        neck = Offset(-0.35f, -0.50f),
        shoulder = Offset(-0.29f, -0.50f),
        chest = Offset(-0.14f, -0.49f),
        elbow = Offset(-0.18f, -0.37f),
        wrist = Offset(-0.04f, -0.26f),
        hip = Offset(0.06f, -0.49f),
        knee = Offset(0.01f, -0.25f),
        ankle = Offset(0.02f, -0.02f),
        toe = Offset(-0.09f, -0.01f),
        shadowCenterX = -0.14f,
        shadowHalfWidth = 0.28f,
    )

    // 3. Descent transition (kneeling down gracefully before forehead meets prayer mat)
    val KNEEL_DESCEND = KinematicPose(
        head = Offset(-0.20f, -0.48f),
        neck = Offset(-0.12f, -0.41f),
        shoulder = Offset(-0.07f, -0.37f),
        chest = Offset(0.02f, -0.29f),
        elbow = Offset(-0.13f, -0.22f),
        wrist = Offset(-0.22f, -0.05f),
        hip = Offset(0.14f, -0.24f),
        knee = Offset(-0.02f, -0.04f),
        ankle = Offset(0.22f, -0.04f),
        toe = Offset(0.27f, -0.01f),
        shadowCenterX = 0.00f,
        shadowHalfWidth = 0.30f,
    )

    // 4. Sajda: authentic 7-point ground prostration (forehead, palms, knees, toes)
    val SAJDA = KinematicPose(
        head = Offset(-0.37f, -0.075f),
        neck = Offset(-0.27f, -0.11f),
        shoulder = Offset(-0.21f, -0.14f),
        chest = Offset(-0.06f, -0.20f),
        elbow = Offset(-0.25f, -0.08f),
        wrist = Offset(-0.34f, -0.02f),
        hip = Offset(0.13f, -0.27f),
        knee = Offset(0.00f, -0.04f),
        ankle = Offset(0.26f, -0.04f),
        toe = Offset(0.31f, -0.01f),
        shadowCenterX = -0.04f,
        shadowHalfWidth = 0.39f,
    )

    // 5. Jalsa: upright calm sitting between prostrations, hands resting on thighs
    val JALSA = KinematicPose(
        head = Offset(0.07f, -0.58f),
        neck = Offset(0.09f, -0.49f),
        shoulder = Offset(0.10f, -0.44f),
        chest = Offset(0.11f, -0.32f),
        elbow = Offset(0.08f, -0.28f),
        wrist = Offset(-0.03f, -0.17f),
        hip = Offset(0.15f, -0.19f),
        knee = Offset(-0.05f, -0.05f),
        ankle = Offset(0.21f, -0.04f),
        toe = Offset(0.27f, -0.01f),
        shadowCenterX = 0.09f,
        shadowHalfWidth = 0.25f,
    )

    // 6. Natural rise transition (pushing gently off knees/thighs from Jalsa back toward Qiyam)
    val KNEEL_RISE = KinematicPose(
        head = Offset(-0.10f, -0.68f),
        neck = Offset(-0.05f, -0.59f),
        shoulder = Offset(-0.02f, -0.54f),
        chest = Offset(0.03f, -0.42f),
        elbow = Offset(-0.05f, -0.37f),
        wrist = Offset(-0.08f, -0.24f),
        hip = Offset(0.10f, -0.34f),
        knee = Offset(-0.03f, -0.16f),
        ankle = Offset(0.08f, -0.02f),
        toe = Offset(-0.04f, -0.01f),
        shadowCenterX = 0.02f,
        shadowHalfWidth = 0.22f,
    )
}

/**
 * Evaluates a piecewise smooth timeline of keyframe poses: list of (timeFraction, pose).
 */
private fun sampleTimeline(
    keyframes: List<Pair<Float, KinematicPose>>,
    progress: Float,
): KinematicPose {
    val p = progress.coerceIn(0f, 1f)
    for (i in 0 until keyframes.lastIndex) {
        val (t0, p0) = keyframes[i]
        val (t1, p1) = keyframes[i + 1]
        if (p <= t1) {
            val span = (t1 - t0).coerceAtLeast(0.0001f)
            return lerpPose(p0, p1, (p - t0) / span)
        }
    }
    return keyframes.last().second
}

/**
 * Draws a richly detailed perspective woven prayer mat (Janamaz / Mussalla) with Mihrab motif & tassels.
 */
private fun DrawScope.drawPrayerRug(
    centerX: Float,
    floorY: Float,
    rugHalfWidth: Float,
    rugDepth: Float,
    isDark: Boolean,
    accentGlow: Color = Color(0xFF2DD4BF),
) {
    val topY = floorY - rugDepth * 0.62f
    val bottomY = floorY + rugDepth * 0.38f
    val topInset = rugHalfWidth * 0.22f

    // Soft ground contact shadow under the prayer mat
    drawOval(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.Black.copy(alpha = if (isDark) 0.42f else 0.16f),
                Color.Transparent
            ),
            center = Offset(centerX, floorY + rugDepth * 0.18f),
            radius = rugHalfWidth * 1.12f
        ),
        topLeft = Offset(centerX - rugHalfWidth * 1.08f, floorY - rugDepth * 0.18f),
        size = Size(rugHalfWidth * 2.16f, rugDepth * 0.72f)
    )

    val outerPath = Path().apply {
        moveTo(centerX - rugHalfWidth + topInset, topY)
        lineTo(centerX + rugHalfWidth - topInset, topY)
        lineTo(centerX + rugHalfWidth, bottomY)
        lineTo(centerX - rugHalfWidth, bottomY)
        close()
    }

    val rugTopColor = if (isDark) Color(0xFF10373A) else Color(0xFF0F5E63)
    val rugMidColor = if (isDark) Color(0xFF0B2531) else Color(0xFF114B5F)
    val rugBottomColor = if (isDark) Color(0xFF081B26) else Color(0xFF0C3849)

    drawPath(
        path = outerPath,
        brush = Brush.verticalGradient(
            colors = listOf(rugTopColor, rugMidColor, rugBottomColor),
            startY = topY,
            endY = bottomY
        )
    )

    // Subtle woven sheen
    drawPath(
        path = outerPath,
        brush = Brush.horizontalGradient(
            colors = listOf(
                Color.Transparent,
                accentGlow.copy(alpha = if (isDark) 0.14f else 0.10f),
                Color.Transparent
            ),
            startX = centerX - rugHalfWidth,
            endX = centerX + rugHalfWidth
        )
    )

    // Woven gold perimeter trim
    val goldTrim = Color(0xFFE5C07B)
    drawPath(
        path = outerPath,
        color = goldTrim.copy(alpha = if (isDark) 0.55f else 0.70f),
        style = Stroke(width = 1.4.dp.toPx(), join = StrokeJoin.Round)
    )

    // Inner ornamental border inset
    val insetX = rugHalfWidth * 0.11f
    val insetY = rugDepth * 0.14f
    val innerPath = Path().apply {
        moveTo(centerX - rugHalfWidth + topInset + insetX, topY + insetY)
        lineTo(centerX + rugHalfWidth - topInset - insetX, topY + insetY)
        lineTo(centerX + rugHalfWidth - insetX, bottomY - insetY)
        lineTo(centerX - rugHalfWidth + insetX, bottomY - insetY)
        close()
    }
    drawPath(
        path = innerPath,
        color = goldTrim.copy(alpha = 0.28f),
        style = Stroke(width = 0.9.dp.toPx())
    )

    // Subtle Qibla Mihrab pointed arch woven toward the left (facing direction)
    val archMidY = (topY + bottomY) * 0.50f
    val archTipX = centerX - rugHalfWidth * 0.56f
    val archBaseX = centerX - rugHalfWidth * 0.20f
    val mihrabMotif = Path().apply {
        moveTo(archBaseX, topY + insetY * 1.4f)
        cubicTo(
            archTipX + rugHalfWidth * 0.12f, topY + insetY * 1.3f,
            archTipX + rugHalfWidth * 0.04f, archMidY - rugDepth * 0.12f,
            archTipX, archMidY
        )
        cubicTo(
            archTipX + rugHalfWidth * 0.04f, archMidY + rugDepth * 0.12f,
            archTipX + rugHalfWidth * 0.12f, bottomY - insetY * 1.3f,
            archBaseX, bottomY - insetY * 1.4f
        )
    }
    drawPath(
        path = mihrabMotif,
        color = goldTrim.copy(alpha = 0.34f),
        style = Stroke(width = 1.1.dp.toPx(), cap = StrokeCap.Round)
    )

    // Delicate individual fringe tassels along left and right edges
    val tasselCount = 5
    for (i in 0 until tasselCount) {
        val frac = (i + 0.5f) / tasselCount
        val y = lerpF(topY + 2.dp.toPx(), bottomY - 2.dp.toPx(), frac)
        val leftEdge = lerpF(centerX - rugHalfWidth + topInset, centerX - rugHalfWidth, frac)
        val rightEdge = lerpF(centerX + rugHalfWidth - topInset, centerX + rugHalfWidth, frac)
        val tasselLen = 4.5.dp.toPx()
        drawLine(
            color = goldTrim.copy(alpha = 0.65f),
            start = Offset(leftEdge, y),
            end = Offset(leftEdge - tasselLen, y + 0.6.dp.toPx()),
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = goldTrim.copy(alpha = 0.65f),
            start = Offset(rightEdge, y),
            end = Offset(rightEdge + tasselLen, y + 0.6.dp.toPx()),
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

/**
 * Renders the articulated side-profile worshipper with natural anatomical volume, draped thobe/garment,
 * head/kufi contour, ambient floor shadow, and optional clinical pose-tracking skeleton overlay.
 */
private fun DrawScope.drawRealisticWorshipper(
    pose: KinematicPose,
    origin: Offset,
    scale: Float,
    primaryGarment: Color,
    secondaryGarment: Color,
    rimHighlight: Color,
    isDark: Boolean,
    showSkeletonOverlay: Boolean = false,
    skeletonColor: Color = Color(0xFF2DD4BF),
    showHipAngleArc: Boolean = false,
    clothLagX: Float = 0f,
) {
    fun pt(p: Offset) = Offset(origin.x + p.x * scale, origin.y + p.y * scale)

    val head = pt(pose.head)
    val neck = pt(pose.neck)
    val shoulder = pt(pose.shoulder)
    val chest = pt(pose.chest)
    val elbow = pt(pose.elbow)
    val wrist = pt(pose.wrist)
    val hip = pt(pose.hip)
    val knee = pt(pose.knee)
    val ankle = pt(pose.ankle)
    val toe = pt(pose.toe)

    // Helper: draws a smooth tapered organic limb segment (wider near origin, narrower near end)
    fun drawTaperedSegment(
        start: Offset,
        end: Offset,
        startRadius: Float,
        endRadius: Float,
        brush: Brush,
    ) {
        val dx = end.x - start.x
        val dy = end.y - start.y
        val len = kotlin.math.hypot(dx, dy).coerceAtLeast(0.5f)
        val nx = -dy / len
        val ny = dx / len
        val path = Path().apply {
            moveTo(start.x + nx * startRadius, start.y + ny * startRadius)
            lineTo(end.x + nx * endRadius, end.y + ny * endRadius)
            lineTo(end.x - nx * endRadius, end.y - ny * endRadius)
            lineTo(start.x - nx * startRadius, start.y - ny * startRadius)
            close()
        }
        drawPath(path = path, brush = brush)
        drawCircle(brush = brush, radius = startRadius, center = start)
        drawCircle(brush = brush, radius = endRadius, center = end)
    }

    // 1. Layered Ground-Contact Ambient Occlusion Shadows (broad cast + localized weight-bearing contact points)
    val shadowCx = origin.x + pose.shadowCenterX * scale
    val shadowHw = pose.shadowHalfWidth * scale
    val shadowH = scale * 0.088f
    val shadowDarkness = if (isDark) 0.52f else 0.25f
    drawOval(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.Black.copy(alpha = shadowDarkness * 0.72f),
                Color.Transparent
            ),
            center = Offset(shadowCx, origin.y + 1.5.dp.toPx()),
            radius = shadowHw
        ),
        topLeft = Offset(shadowCx - shadowHw, origin.y - shadowH * 0.42f),
        size = Size(shadowHw * 2f, shadowH)
    )
    // Sharp contact occlusion right under grounded points (feet, knees, hands, forehead in Sajda)
    val contactPoints = listOf(ankle to 0.08f, toe to 0.06f, knee to 0.09f, wrist to 0.06f, head to 0.09f)
    for ((cp, radFrac) in contactPoints) {
        val distAboveFloor = ((origin.y - cp.y) / scale).coerceAtLeast(0f)
        if (distAboveFloor < 0.14f) {
            val contactStrength = (1f - distAboveFloor / 0.14f).coerceIn(0f, 1f)
            val cw = scale * radFrac
            drawOval(
                color = Color.Black.copy(alpha = shadowDarkness * 0.85f * contactStrength),
                topLeft = Offset(cp.x - cw, origin.y - cw * 0.24f),
                size = Size(cw * 2f, cw * 0.48f)
            )
        }
    }

    val skinLight = Color(0xFFF0D2B4)
    val skinMid = Color(0xFFD9B28E)
    val skinShadow = Color(0xFFA67B5B)
    val deepCloth = Color(
        red = (secondaryGarment.red * 0.72f).coerceIn(0f, 1f),
        green = (secondaryGarment.green * 0.72f).coerceIn(0f, 1f),
        blue = (secondaryGarment.blue * 0.72f).coerceIn(0f, 1f),
        alpha = 1f
    )
    val farShift = Offset(-scale * 0.022f, -scale * 0.012f)

    // 2. Far-Side Limbs (recessed darker layer for genuine 3D side-profile depth)
    val farBrush = Brush.linearGradient(
        colors = listOf(secondaryGarment, deepCloth),
        start = hip + farShift,
        end = ankle + farShift
    )
    drawTaperedSegment(
        start = hip + farShift,
        end = knee + farShift,
        startRadius = scale * 0.056f,
        endRadius = scale * 0.044f,
        brush = farBrush
    )
    drawTaperedSegment(
        start = knee + farShift,
        end = ankle + farShift,
        startRadius = scale * 0.042f,
        endRadius = scale * 0.028f,
        brush = farBrush
    )
    drawLine(
        color = skinShadow.copy(alpha = 0.85f),
        start = ankle + farShift,
        end = toe + farShift,
        strokeWidth = scale * 0.044f,
        cap = StrokeCap.Round
    )
    // Far-side arm subtly visible behind torso
    val farArmShift = Offset(-scale * 0.026f, -scale * 0.010f)
    drawTaperedSegment(
        start = shoulder + farArmShift,
        end = elbow + farArmShift,
        startRadius = scale * 0.036f,
        endRadius = scale * 0.029f,
        brush = farBrush
    )
    drawTaperedSegment(
        start = elbow + farArmShift,
        end = wrist + farArmShift,
        startRadius = scale * 0.028f,
        endRadius = scale * 0.022f,
        brush = farBrush
    )

    // 3. Near-Side Leg, Lower Robe Trouser & Anatomically Contoured Foot
    val legBrush = Brush.linearGradient(
        colors = listOf(primaryGarment, secondaryGarment),
        start = Offset(hip.x - scale * 0.05f, hip.y),
        end = Offset(ankle.x + scale * 0.06f, ankle.y)
    )
    drawTaperedSegment(
        start = hip,
        end = knee,
        startRadius = scale * 0.064f,
        endRadius = scale * 0.048f,
        brush = legBrush
    )
    drawTaperedSegment(
        start = knee,
        end = ankle,
        startRadius = scale * 0.046f,
        endRadius = scale * 0.030f,
        brush = legBrush
    )
    // Contoured foot (heel, instep arch, toe) oriented cleanly for both standing and kneeling poses
    val footDir = if (toe.x >= ankle.x) 1f else -1f
    val footPath = Path().apply {
        val heel = Offset(ankle.x - footDir * scale * 0.025f, ankle.y + scale * 0.016f)
        val arch = Offset(lerpF(ankle.x, toe.x, 0.48f), lerpF(ankle.y, toe.y, 0.48f) - scale * 0.016f)
        moveTo(heel.x, heel.y)
        quadraticTo(arch.x, arch.y, toe.x, toe.y - scale * 0.010f)
        quadraticTo(
            toe.x + footDir * scale * 0.014f,
            toe.y + scale * 0.012f,
            toe.x - footDir * scale * 0.010f,
            toe.y + scale * 0.015f
        )
        lineTo(heel.x, heel.y + scale * 0.012f)
        close()
    }
    drawPath(
        path = footPath,
        brush = Brush.linearGradient(colors = listOf(skinMid, skinShadow), start = ankle, end = toe)
    )

    // 4. Sculpted Draped Thobe / Robe Torso with Directional Lantern Lighting & Dynamic Hem Sway
    val backNormal = run {
        val dx = shoulder.x - hip.x
        val dy = shoulder.y - hip.y
        val len = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
        Offset(-dy / len, dx / len)
    }
    val backPad = scale * 0.092f
    val frontPad = scale * 0.076f
    val swayPx = clothLagX * scale

    val garmentBrush = Brush.linearGradient(
        colors = listOf(
            Color(
                red = (primaryGarment.red * 1.12f).coerceAtMost(1f),
                green = (primaryGarment.green * 1.12f).coerceAtMost(1f),
                blue = (primaryGarment.blue * 1.12f).coerceAtMost(1f),
                alpha = 1f
            ),
            primaryGarment,
            secondaryGarment
        ),
        start = Offset(shoulder.x - scale * 0.14f, head.y),
        end = Offset(hip.x + scale * 0.16f, origin.y)
    )

    val torsoPath = Path().apply {
        val shBack = Offset(shoulder.x + backNormal.x * backPad, shoulder.y + backNormal.y * backPad)
        val hipBack = Offset(hip.x + backNormal.x * (backPad * 1.18f), hip.y + backNormal.y * (backPad * 1.18f))
        val hipFront = Offset(hip.x - backNormal.x * frontPad, hip.y - backNormal.y * frontPad)
        val shFront = Offset(shoulder.x - backNormal.x * (frontPad * 0.92f), shoulder.y - backNormal.y * (frontPad * 0.92f))
        val hemBack = Offset(
            lerpF(knee.x, ankle.x, 0.30f) + scale * 0.055f + swayPx,
            lerpF(knee.y, ankle.y, 0.25f) + scale * 0.015f
        )
        val hemFront = Offset(
            lerpF(knee.x, ankle.x, 0.22f) - scale * 0.052f + swayPx * 0.65f,
            lerpF(knee.y, ankle.y, 0.22f) + scale * 0.010f
        )

        moveTo(shBack.x, shBack.y)
        quadraticTo(
            chest.x + backNormal.x * (backPad * 1.14f),
            chest.y + backNormal.y * (backPad * 1.14f),
            hipBack.x,
            hipBack.y
        )
        quadraticTo(
            lerpF(hipBack.x, hemBack.x, 0.52f) + scale * 0.042f + swayPx * 0.5f,
            lerpF(hipBack.y, hemBack.y, 0.52f) + scale * 0.025f,
            hemBack.x,
            hemBack.y
        )
        quadraticTo(
            (hemBack.x + hemFront.x) * 0.5f,
            maxOf(hemBack.y, hemFront.y) + scale * 0.014f,
            hemFront.x,
            hemFront.y
        )
        quadraticTo(
            lerpF(hemFront.x, hipFront.x, 0.55f) - scale * 0.022f,
            lerpF(hemFront.y, hipFront.y, 0.55f),
            hipFront.x,
            hipFront.y
        )
        quadraticTo(
            chest.x - backNormal.x * (frontPad * 1.06f),
            chest.y - backNormal.y * (frontPad * 1.06f),
            shFront.x,
            shFront.y
        )
        close()
    }
    drawPath(path = torsoPath, brush = garmentBrush)

    // Natural vertical drapery fold lines inside the thobe for realistic fabric texture
    val foldPath = Path().apply {
        moveTo(chest.x + backNormal.x * (backPad * 0.22f), chest.y + backNormal.y * (backPad * 0.22f))
        quadraticTo(
            hip.x + backNormal.x * (backPad * 0.35f),
            hip.y + backNormal.y * (backPad * 0.35f),
            lerpF(hip.x, knee.x, 0.72f) + scale * 0.02f + swayPx * 0.6f,
            lerpF(hip.y, knee.y, 0.72f)
        )
    }
    drawPath(
        path = foldPath,
        color = deepCloth.copy(alpha = 0.42f),
        style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
    )

    // Crisp rim light along upper back/shoulder from sanctuary lantern
    val spineRim = Path().apply {
        val shBack = Offset(shoulder.x + backNormal.x * (backPad * 0.90f), shoulder.y + backNormal.y * (backPad * 0.90f))
        val hipBack = Offset(hip.x + backNormal.x * (backPad * 1.08f), hip.y + backNormal.y * (backPad * 1.08f))
        moveTo(shBack.x, shBack.y)
        quadraticTo(
            chest.x + backNormal.x * (backPad * 1.06f),
            chest.y + backNormal.y * (backPad * 1.06f),
            hipBack.x,
            hipBack.y
        )
    }
    drawPath(
        path = spineRim,
        color = rimHighlight.copy(alpha = 0.58f),
        style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
    )

    // Collar trim at neck-shoulder junction
    drawLine(
        color = Color(0xFFF5E6C4).copy(alpha = 0.52f),
        start = Offset(neck.x - scale * 0.032f, neck.y + scale * 0.015f),
        end = Offset(neck.x + scale * 0.036f, neck.y + scale * 0.024f),
        strokeWidth = 2.dp.toPx(),
        cap = StrokeCap.Round
    )

    // 5. Realistic Neck, Sculpted Side-Profile Head (facing Qibla / left) & Woven Kufi Cap
    val headRadius = scale * 0.078f
    val headAngle = atan2((head.y - neck.y).toDouble(), (head.x - neck.x).toDouble())
    // Forward-facing direction perpendicular to neck->head vector (pointing left when upright)
    val faceFwd = Offset(sin(headAngle).toFloat(), -cos(headAngle).toFloat())
    val headUp = Offset(cos(headAngle).toFloat(), sin(headAngle).toFloat())

    drawLine(
        color = skinShadow,
        start = neck,
        end = shoulder,
        strokeWidth = scale * 0.056f,
        cap = StrokeCap.Round
    )

    // Cranium + natural side-profile brow/nose/chin contour
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(skinLight, skinMid, skinShadow),
            center = Offset(head.x + faceFwd.x * headRadius * 0.28f + headUp.x * headRadius * 0.25f, head.y + faceFwd.y * headRadius * 0.28f + headUp.y * headRadius * 0.25f),
            radius = headRadius * 1.35f
        ),
        radius = headRadius,
        center = head
    )
    // Subtle nose bridge & chin contour facing forward (Qibla)
    val profilePath = Path().apply {
        val brow = Offset(head.x + faceFwd.x * headRadius * 0.92f + headUp.x * headRadius * 0.16f, head.y + faceFwd.y * headRadius * 0.92f + headUp.y * headRadius * 0.16f)
        val noseTip = Offset(head.x + faceFwd.x * headRadius * 1.15f - headUp.x * headRadius * 0.08f, head.y + faceFwd.y * headRadius * 1.15f - headUp.y * headRadius * 0.08f)
        val chin = Offset(head.x + faceFwd.x * headRadius * 0.85f - headUp.x * headRadius * 0.72f, head.y + faceFwd.y * headRadius * 0.85f - headUp.y * headRadius * 0.72f)
        val jaw = Offset(head.x + faceFwd.x * headRadius * 0.15f - headUp.x * headRadius * 0.82f, head.y + faceFwd.y * headRadius * 0.15f - headUp.y * headRadius * 0.82f)
        moveTo(brow.x, brow.y)
        lineTo(noseTip.x, noseTip.y)
        quadraticTo(head.x + faceFwd.x * headRadius * 0.96f - headUp.x * headRadius * 0.36f, head.y + faceFwd.y * headRadius * 0.96f - headUp.y * headRadius * 0.36f, chin.x, chin.y)
        quadraticTo(jaw.x, jaw.y, head.x - headUp.x * headRadius * 0.65f, head.y - headUp.y * headRadius * 0.65f)
        close()
    }
    drawPath(path = profilePath, color = skinMid)

    // Subtle beard / jawline shadow contour for natural side-profile definition
    val jawShadow = Path().apply {
        val chin = Offset(head.x + faceFwd.x * headRadius * 0.84f - headUp.x * headRadius * 0.68f, head.y + faceFwd.y * headRadius * 0.84f - headUp.y * headRadius * 0.68f)
        val earBase = Offset(head.x - faceFwd.x * headRadius * 0.12f - headUp.x * headRadius * 0.28f, head.y - faceFwd.y * headRadius * 0.12f - headUp.y * headRadius * 0.28f)
        moveTo(chin.x, chin.y)
        quadraticTo(
            head.x + faceFwd.x * headRadius * 0.35f - headUp.x * headRadius * 0.86f,
            head.y + faceFwd.y * headRadius * 0.35f - headUp.y * headRadius * 0.86f,
            earBase.x,
            earBase.y
        )
    }
    drawPath(
        path = jawShadow,
        color = Color(0xFF2C231D).copy(alpha = 0.62f),
        style = Stroke(width = scale * 0.022f, cap = StrokeCap.Round)
    )

    // Fitted woven Kufi prayer cap seated cleanly on the crown with crisp Light & Dark mode contrast
    val kufiPath = Path().apply {
        val frontEdge = Offset(head.x + faceFwd.x * headRadius * 0.88f + headUp.x * headRadius * 0.34f, head.y + faceFwd.y * headRadius * 0.88f + headUp.y * headRadius * 0.34f)
        val frontTop = Offset(head.x + faceFwd.x * headRadius * 0.72f + headUp.x * headRadius * 0.92f, head.y + faceFwd.y * headRadius * 0.72f + headUp.y * headRadius * 0.92f)
        val crown = Offset(head.x + headUp.x * headRadius * 1.06f, head.y + headUp.y * headRadius * 1.06f)
        val backTop = Offset(head.x - faceFwd.x * headRadius * 0.78f + headUp.x * headRadius * 0.88f, head.y - faceFwd.y * headRadius * 0.78f + headUp.y * headRadius * 0.88f)
        val backEdge = Offset(head.x - faceFwd.x * headRadius * 0.96f + headUp.x * headRadius * 0.24f, head.y - faceFwd.y * headRadius * 0.96f + headUp.y * headRadius * 0.24f)
        moveTo(frontEdge.x, frontEdge.y)
        lineTo(frontTop.x, frontTop.y)
        quadraticTo(crown.x, crown.y, backTop.x, backTop.y)
        lineTo(backEdge.x, backEdge.y)
        quadraticTo(
            head.x + headUp.x * headRadius * 0.36f,
            head.y + headUp.y * headRadius * 0.36f,
            frontEdge.x,
            frontEdge.y
        )
        close()
    }
    val kufiFillColors = if (isDark) {
        listOf(Color(0xFFFAF6EE), Color(0xFFE7DFCF))
    } else {
        // Warm woven parchment-sand gradient so the cap stays clearly distinct against light/white backgrounds
        listOf(Color(0xFFF3E9D6), Color(0xFFD6C3A1))
    }
    drawPath(
        path = kufiPath,
        brush = Brush.linearGradient(
            colors = kufiFillColors,
            start = Offset(head.x + headUp.x * headRadius, head.y + headUp.y * headRadius),
            end = head
        )
    )
    // Crisp dark slate/bronze contour outline so the cap silhouette pops cleanly in Light Mode
    drawPath(
        path = kufiPath,
        color = if (isDark) Color(0xFFCBD5E1).copy(alpha = 0.32f) else Color(0xFF334155).copy(alpha = 0.72f),
        style = Stroke(width = if (isDark) 0.9.dp.toPx() else 1.35.dp.toPx(), join = StrokeJoin.Round)
    )
    // Delicate embroidered gold band around Kufi brim
    drawLine(
        color = if (isDark) Color(0xFFD4AF37).copy(alpha = 0.85f) else Color(0xFFB48628).copy(alpha = 0.95f),
        start = Offset(head.x + faceFwd.x * headRadius * 0.84f + headUp.x * headRadius * 0.38f, head.y + faceFwd.y * headRadius * 0.84f + headUp.y * headRadius * 0.38f),
        end = Offset(head.x - faceFwd.x * headRadius * 0.90f + headUp.x * headRadius * 0.28f, head.y - faceFwd.y * headRadius * 0.90f + headUp.y * headRadius * 0.28f),
        strokeWidth = if (isDark) 1.4.dp.toPx() else 1.7.dp.toPx(),
        cap = StrokeCap.Round
    )

    // 6. Near-Side Draped Sleeve & Anatomically Oriented Palm/Hand
    val sleeveBrush = Brush.linearGradient(
        colors = listOf(
            Color(
                red = (primaryGarment.red * 1.15f).coerceAtMost(1f),
                green = (primaryGarment.green * 1.15f).coerceAtMost(1f),
                blue = (primaryGarment.blue * 1.15f).coerceAtMost(1f),
                alpha = 1f
            ),
            primaryGarment,
            secondaryGarment
        ),
        start = shoulder,
        end = wrist
    )
    drawTaperedSegment(
        start = shoulder,
        end = elbow,
        startRadius = scale * 0.048f,
        endRadius = scale * 0.039f,
        brush = sleeveBrush
    )
    drawTaperedSegment(
        start = elbow,
        end = wrist,
        startRadius = scale * 0.039f,
        endRadius = scale * 0.032f,
        brush = sleeveBrush
    )
    // Subtle sleeve rim highlight
    drawLine(
        color = rimHighlight.copy(alpha = 0.45f),
        start = shoulder,
        end = elbow,
        strokeWidth = 1.3.dp.toPx(),
        cap = StrokeCap.Round
    )
    // Oriented palm & fingers extending gently along forearm vector
    val armDx = wrist.x - elbow.x
    val armDy = wrist.y - elbow.y
    val armLen = kotlin.math.hypot(armDx, armDy).coerceAtLeast(1f)
    val palmDir = Offset(armDx / armLen, armDy / armLen)
    val fingerTip = Offset(wrist.x + palmDir.x * scale * 0.052f, wrist.y + palmDir.y * scale * 0.052f)
    drawLine(
        color = skinLight,
        start = wrist,
        end = fingerTip,
        strokeWidth = scale * 0.036f,
        cap = StrokeCap.Round
    )
    drawCircle(
        color = skinMid,
        radius = scale * 0.024f,
        center = wrist
    )

    // 7. Optional clinical pose-tracking skeleton & hip-angle indicator (Slide 2)
    if (showSkeletonOverlay) {
        val boneStroke = 1.8.dp.toPx()
        val bones = listOf(
            head to shoulder,
            shoulder to hip,
            shoulder to elbow,
            elbow to wrist,
            hip to knee,
            knee to ankle
        )
        for ((a, b) in bones) {
            drawLine(
                color = skeletonColor.copy(alpha = 0.85f),
                start = a,
                end = b,
                strokeWidth = boneStroke,
                cap = StrokeCap.Round
            )
        }

        // Animated biomechanical hip-angle arc (smoothly closes from 180° in Qiyam to 90° in Ruku)
        if (showHipAngleArc) {
            val angleToShoulder = (atan2((shoulder.y - hip.y).toDouble(), (shoulder.x - hip.x).toDouble()) * 180.0 / PI).toFloat()
            val angleToKnee = (atan2((knee.y - hip.y).toDouble(), (knee.x - hip.x).toDouble()) * 180.0 / PI).toFloat()
            var sweep = angleToShoulder - angleToKnee
            while (sweep > 180f) sweep -= 360f
            while (sweep < -180f) sweep += 360f
            val arcR = scale * 0.16f
            drawArc(
                color = skeletonColor.copy(alpha = 0.22f),
                startAngle = angleToKnee,
                sweepAngle = sweep,
                useCenter = true,
                topLeft = Offset(hip.x - arcR, hip.y - arcR),
                size = Size(arcR * 2f, arcR * 2f)
            )
            drawArc(
                color = skeletonColor.copy(alpha = 0.90f),
                startAngle = angleToKnee,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(hip.x - arcR, hip.y - arcR),
                size = Size(arcR * 2f, arcR * 2f),
                style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        // Crisp MediaPipe-style landmark nodes
        val joints = listOf(head, shoulder, elbow, wrist, hip, knee, ankle)
        for (j in joints) {
            drawCircle(
                color = skeletonColor.copy(alpha = 0.28f),
                radius = 5.dp.toPx(),
                center = j
            )
            drawCircle(
                color = skeletonColor,
                radius = 3.dp.toPx(),
                center = j
            )
            drawCircle(
                color = Color.White,
                radius = 1.4.dp.toPx(),
                center = j
            )
        }
    }
}

// =========================================================================
// ONBOARDING SLIDE 1: FLUID RAKAT CYCLE & DOUBT RESOLUTION
// =========================================================================

@Composable
fun AnimatedRakatExplainer(
    modifier: Modifier = Modifier,
    focusedStage: Int? = null,
) {
    val strings = LocalAppStrings.current
    val isDark = AppTheme.isDark
    val transition = rememberInfiniteTransition()
    val rawProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 10500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )
    // Interactive chip preview: stage 0 focuses on active Qiyam->Ruku->Sajda tracking,
    // stage 1 jumps straight to Doubt Resolution -> Rakat 2 Confirmed.
    val progress = when (focusedStage) {
        0 -> 0.14f + ((rawProgress * 2.2f) % 1f) * 0.42f
        1 -> 0.64f + ((rawProgress * 2.0f) % 1f) * 0.28f
        else -> rawProgress
    }

    val isDoubt = progress in 0.60f..0.78f
    val isVerified = progress >= 0.78f

    // Full realistic rakat cycle with smooth transitions, natural holds, and realistic knee push-off rise
    val rakatTimeline = listOf(
        0.00f to PrayerPoses.QIYAM,
        0.09f to PrayerPoses.QIYAM,
        0.17f to PrayerPoses.RUKU,
        0.25f to PrayerPoses.RUKU,
        0.32f to PrayerPoses.QIYAM,
        0.37f to PrayerPoses.QIYAM,
        0.43f to PrayerPoses.KNEEL_DESCEND,
        0.49f to PrayerPoses.SAJDA,
        0.57f to PrayerPoses.SAJDA,
        0.64f to PrayerPoses.JALSA,
        0.71f to PrayerPoses.JALSA,
        0.77f to PrayerPoses.SAJDA,
        0.84f to PrayerPoses.SAJDA,
        0.90f to PrayerPoses.JALSA,
        0.95f to PrayerPoses.KNEEL_RISE,
        1.00f to PrayerPoses.QIYAM,
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (isDark) Color(0xFF091620).copy(alpha = 0.65f) else Color.White.copy(alpha = 0.55f))
            .border(1.dp, if (isDark) Color(0xFFE5C07B).copy(alpha = 0.18f) else Color(0xFFCBD5E1).copy(alpha = 0.70f), RoundedCornerShape(22.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Rakat Counter Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (i in 1..4) {
                    val sphereActive = i <= 2
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    i == 1 -> AppTheme.ElectricBlueGradient
                                    i == 2 && isVerified -> Brush.horizontalGradient(listOf(Color(0xFF10B981), Color(0xFF059669)))
                                    i == 2 && isDoubt -> Brush.horizontalGradient(listOf(Color(0xFFF59E0B), Color(0xFFD97706)))
                                    i == 2 -> AppTheme.ElectricBlueGradient
                                    else -> Brush.verticalGradient(
                                        listOf(
                                            if (isDark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.90f),
                                            if (isDark) Color.White.copy(alpha = 0.05f) else Color(0xFFE2E8F0).copy(alpha = 0.70f)
                                        )
                                    )
                                }
                            )
                            .border(
                                1.dp,
                                if (sphereActive) Color.White.copy(alpha = 0.55f) else AppTheme.PillBorder,
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(
                            targetState = if (i == 1 || (i == 2 && isVerified)) "✓" else "$i",
                            transitionSpec = {
                                fadeIn(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut))
                                    .togetherWith(fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)))
                            },
                            label = "explainer_rakat_node_$i"
                        ) { symbol ->
                            Text(
                                text = symbol,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (sphereActive) Color.White else AppTheme.TextSecondary
                            )
                        }
                    }
                }
            }

            val pillColor by animateColorAsState(
                targetValue = if (isVerified) AppTheme.AccentEmerald else if (isDoubt) AppTheme.AccentAmber else AppTheme.ElectricBlueTop,
                animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppTheme.PillBackground)
                    .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                AnimatedContent(
                    targetState = if (isVerified) strings.slide1RakatConfirmed else if (isDoubt) strings.slide1Resolving else strings.slide1RakatProgress,
                    transitionSpec = {
                        (fadeIn(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)) +
                            slideInVertically(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)) { it / 4 })
                            .togetherWith(
                                fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
                                    slideOutVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) { -it / 4 }
                            )
                    },
                    label = "explainer_rakat_pill"
                ) { pillText ->
                    Text(
                        text = pillText,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = pillColor
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(146.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val floorY = h * 0.80f
                val centerX = w * 0.52f

                // Soft atmospheric sanctuary halo behind the worshipper
                val haloColor = when {
                    isVerified -> Color(0xFF10B981)
                    isDoubt -> Color(0xFFF59E0B)
                    else -> Color(0xFFE5C07B)
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            haloColor.copy(alpha = if (isDark) 0.16f else 0.12f),
                            Color.Transparent
                        ),
                        center = Offset(centerX, h * 0.42f),
                        radius = h * 0.65f
                    ),
                    radius = h * 0.65f,
                    center = Offset(centerX, h * 0.42f)
                )

                // Subtle architectural Mihrab frame in background
                val archHalfW = w * 0.28f
                val archPath = Path().apply {
                    moveTo(centerX - archHalfW, floorY - 6.dp.toPx())
                    lineTo(centerX - archHalfW, h * 0.34f)
                    cubicTo(centerX - archHalfW, h * 0.14f, centerX - archHalfW * 0.3f, h * 0.08f, centerX, h * 0.05f)
                    cubicTo(centerX + archHalfW * 0.3f, h * 0.08f, centerX + archHalfW, h * 0.14f, centerX + archHalfW, h * 0.34f)
                    lineTo(centerX + archHalfW, floorY - 6.dp.toPx())
                }
                drawPath(
                    path = archPath,
                    color = Color(0xFFE5C07B).copy(alpha = if (isDark) 0.18f else 0.24f),
                    style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
                )

                // Realistic perspective woven prayer mat
                drawPrayerRug(
                    centerX = centerX - 4.dp.toPx(),
                    floorY = floorY,
                    rugHalfWidth = w * 0.34f,
                    rugDepth = 26.dp.toPx(),
                    isDark = isDark,
                    accentGlow = haloColor
                )

                // Smoothly interpolated kinematic worshipper + subtle breathing & dynamic cloth sway
                val basePose = sampleTimeline(rakatTimeline, progress)
                val prevPose = sampleTimeline(rakatTimeline, (progress - 0.015f).coerceAtLeast(0f))
                val clothLag = ((prevPose.shoulder.x - basePose.shoulder.x) * 1.4f).coerceIn(-0.045f, 0.045f)
                val breath = sin(progress * 2f * PI.toFloat() * 4f) * 0.007f
                val breathingPose = basePose.copy(
                    head = basePose.head.copy(y = basePose.head.y - breath),
                    shoulder = basePose.shoulder.copy(y = basePose.shoulder.y - breath),
                    chest = basePose.chest.copy(y = basePose.chest.y - breath * 0.7f),
                )

                val primaryGarment = when {
                    isVerified -> Color(0xFF0D9488)
                    isDoubt -> Color(0xFFD97706)
                    else -> if (isDark) Color(0xFF2B6CB0) else Color(0xFF0E7490)
                }
                val secondaryGarment = when {
                    isVerified -> Color(0xFF065F46)
                    isDoubt -> Color(0xFF92400E)
                    else -> if (isDark) Color(0xFF1A365D) else Color(0xFF155E75)
                }
                val rimLight = when {
                    isVerified -> Color(0xFF6EE7B7)
                    isDoubt -> Color(0xFFFDE68A)
                    else -> Color(0xFFE5C07B)
                }

                drawRealisticWorshipper(
                    pose = breathingPose,
                    origin = Offset(centerX + 12.dp.toPx(), floorY),
                    scale = h * 0.70f,
                    primaryGarment = primaryGarment,
                    secondaryGarment = secondaryGarment,
                    rimHighlight = rimLight,
                    isDark = isDark,
                    clothLagX = clothLag,
                )

                // Gentle verification ripple when Rakat 2 completes
                if (isVerified) {
                    val vFrac = ((progress - 0.78f) / 0.22f).coerceIn(0f, 1f)
                    val ringRadius = (16.dp.toPx() + smoothstep(vFrac) * 44.dp.toPx())
                    drawCircle(
                        color = Color(0xFF10B981).copy(alpha = (1f - vFrac) * 0.55f),
                        radius = ringRadius,
                        center = Offset(centerX, floorY - 30.dp.toPx()),
                        style = Stroke(width = 1.8.dp.toPx())
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        val badgeColor by animateColorAsState(
            targetValue = when {
                isVerified -> AppTheme.AccentEmerald
                isDoubt -> AppTheme.AccentAmber
                else -> AppTheme.TextPrimary
            },
            animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)
        )
        val badgeText = when {
            isVerified -> strings.slide1VerifiedBadge
            isDoubt -> strings.slide1DoubtBadge
            else -> strings.slide1TrackingBadge
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(AppTheme.PillBackground)
                .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                AnimatedContent(
                    targetState = badgeText,
                    transitionSpec = {
                        (fadeIn(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)) +
                            slideInVertically(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)) { it / 4 })
                            .togetherWith(
                                fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
                                    slideOutVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) { -it / 4 }
                            )
                    },
                    label = "explainer_bottom_badge"
                ) { text ->
                    Text(
                        text = text,
                        fontSize = 12.sp,
                        fontWeight = if (isVerified || isDoubt) FontWeight.Bold else FontWeight.SemiBold,
                        color = badgeColor
                    )
                }
            }
        }
    }
}

// =========================================================================
// ONBOARDING SLIDE 2: REALISTIC BIOMECHANICAL POSTURE & OMISSION TRACKING
// =========================================================================

@Composable
fun AnimatedPostureExplainer(
    modifier: Modifier = Modifier,
    focusedStage: Int? = null,
) {
    val strings = LocalAppStrings.current
    val isDark = AppTheme.isDark
    val transition = rememberInfiniteTransition()
    val rawProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )
    // Interactive chip preview: stage 0 previews Qiyam->Ruku->Sajda biomechanical checks,
    // stage 1 jumps straight to the Skipped Ruku / Sujud Sahw alert state.
    val progress = when (focusedStage) {
        0 -> 0.16f + ((rawProgress * 2.0f) % 1f) * 0.52f
        1 -> 0.76f + ((rawProgress * 2.2f) % 1f) * 0.19f
        else -> rawProgress
    }

    // Smooth sequence: Qiyam -> Ruku (with hip-angle measurement) -> Qiyam -> Sajda -> Skipped Ruku alert
    val isAlert = progress >= 0.74f
    val currentPosture = when {
        progress < 0.22f -> Posture.QIYAM
        progress < 0.48f -> Posture.RUKU
        progress < 0.74f -> Posture.SAJDA
        else -> Posture.SAJDA
    }

    val postureTimeline = listOf(
        0.00f to PrayerPoses.QIYAM,
        0.15f to PrayerPoses.QIYAM,
        0.25f to PrayerPoses.RUKU,
        0.43f to PrayerPoses.RUKU,
        0.51f to PrayerPoses.KNEEL_DESCEND,
        0.57f to PrayerPoses.SAJDA,
        0.70f to PrayerPoses.SAJDA,
        // Simulate skipped Ruku: rise via knee push-off to Qiyam then straight down to Sajda
        0.74f to PrayerPoses.KNEEL_RISE,
        0.78f to PrayerPoses.QIYAM,
        0.84f to PrayerPoses.KNEEL_DESCEND,
        0.90f to PrayerPoses.SAJDA,
        0.94f to PrayerPoses.SAJDA,
        0.97f to PrayerPoses.KNEEL_RISE,
        1.00f to PrayerPoses.QIYAM,
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (isDark) Color(0xFF091620).copy(alpha = 0.65f) else Color.White.copy(alpha = 0.55f))
            .border(1.dp, if (isDark) Color(0xFFE5C07B).copy(alpha = 0.18f) else Color(0xFFCBD5E1).copy(alpha = 0.70f), RoundedCornerShape(22.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Posture Progress Rail
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val postures = listOf(
                strings.qiyam to (!isAlert && currentPosture == Posture.QIYAM),
                strings.ruku to (!isAlert && currentPosture == Posture.RUKU),
                strings.sajda1 to (!isAlert && currentPosture == Posture.SAJDA),
                strings.sujudSahw to isAlert
            )

            postures.forEach { (label, active) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val dotColor = when {
                        active && isAlert -> AppTheme.AccentRose
                        active -> AppTheme.ElectricBlueTop
                        else -> if (isDark) Color.White.copy(alpha = 0.24f) else Color(0xFF94A3B8).copy(alpha = 0.45f)
                    }
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                            .border(1.2.dp, Color.White.copy(alpha = if (active) 0.90f else 0.35f), CircleShape)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = when {
                            active && isAlert -> AppTheme.AccentRose
                            active -> AppTheme.TextPrimary
                            else -> AppTheme.TextSecondary
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(136.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val floorY = h * 0.84f
                val centerX = w * 0.54f

                // Subtle calibration grid floor line
                drawLine(
                    color = if (isDark) Color.White.copy(alpha = 0.16f) else Color(0xFF334155).copy(alpha = 0.18f),
                    start = Offset(w * 0.10f, floorY),
                    end = Offset(w * 0.90f, floorY),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round
                )

                val trackingColor = if (isAlert) AppTheme.AccentRose else Color(0xFF2DD4BF)

                // Soft feathered tracking sweep curtain (instead of a harsh flat line)
                val sweepFrac = (sin(progress * 2f * PI.toFloat() * 2f) + 1f) * 0.5f
                val sweepY = lerpF(h * 0.14f, floorY - 4.dp.toPx(), sweepFrac)
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            trackingColor.copy(alpha = 0.14f),
                            Color.Transparent
                        ),
                        startY = sweepY - 14.dp.toPx(),
                        endY = sweepY + 14.dp.toPx()
                    ),
                    topLeft = Offset(w * 0.16f, sweepY - 14.dp.toPx()),
                    size = Size(w * 0.68f, 28.dp.toPx())
                )

                val pose = sampleTimeline(postureTimeline, progress)
                val prevPose = sampleTimeline(postureTimeline, (progress - 0.015f).coerceAtLeast(0f))
                val clothLag = ((prevPose.shoulder.x - pose.shoulder.x) * 1.4f).coerceIn(-0.045f, 0.045f)
                val primaryGarment = if (isAlert) Color(0xFFBE123C) else if (isDark) Color(0xFF1E4E68) else Color(0xFF0E7490)
                val secondaryGarment = if (isAlert) Color(0xFF881337) else if (isDark) Color(0xFF102A3B) else Color(0xFF164E63)

                drawRealisticWorshipper(
                    pose = pose,
                    origin = Offset(centerX, floorY),
                    scale = h * 0.74f,
                    primaryGarment = primaryGarment,
                    secondaryGarment = secondaryGarment,
                    rimHighlight = if (isAlert) Color(0xFFFDA4AF) else Color(0xFF99F6E4),
                    isDark = isDark,
                    showSkeletonOverlay = true,
                    skeletonColor = trackingColor,
                    showHipAngleArc = !isAlert && progress in 0.18f..0.52f,
                    clothLagX = clothLag,
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        val slide2Bg by animateColorAsState(
            targetValue = if (isAlert) (if (isDark) Color(0xFF7F1D1D).copy(alpha = 0.55f) else Color(0xFFFEE2E2)) else AppTheme.PillBackground,
            animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)
        )
        val slide2Border by animateColorAsState(
            targetValue = if (isAlert) AppTheme.AccentRose else AppTheme.PillBorder,
            animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)
        )
        val slide2TextColor by animateColorAsState(
            targetValue = if (isAlert) AppTheme.AccentRose else AppTheme.TextPrimary,
            animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)
        )
        val slide2BadgeText = if (isAlert) {
            strings.slide2AlertBadge
        } else {
            when (currentPosture) {
                Posture.QIYAM -> strings.slide2QiyamAlign
                Posture.RUKU -> strings.slide2RukuDetected
                Posture.SAJDA -> strings.slide2SajdaDetected
                else -> strings.slide2QiyamAlign
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(slide2Bg)
                .border(1.dp, slide2Border, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                AnimatedContent(
                    targetState = slide2BadgeText,
                    transitionSpec = {
                        (fadeIn(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)) +
                            slideInVertically(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)) { it / 4 })
                            .togetherWith(
                                fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
                                    slideOutVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) { -it / 4 }
                            )
                    },
                    label = "slide2_posture_badge"
                ) { badge ->
                    Text(
                        text = badge,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = slide2TextColor
                    )
                }
            }
        }
    }
}

// =========================================================================
// ONBOARDING SLIDE 3: REALISTIC ROOM SETUP, ARTICULATED WALKING & AUTO-FRAME
// =========================================================================

@Composable
fun AnimatedAutoZoomExplainer(
    modifier: Modifier = Modifier,
    focusedStage: Int? = null,
) {
    val strings = LocalAppStrings.current
    val isDark = AppTheme.isDark
    val transition = rememberInfiniteTransition()
    val rawProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )
    // Interactive chip preview: stage 0 previews corner setup & walking back onto mussalla,
    // stage 1 jumps straight to the locked ~1.5m emerald framing zone.
    val progress = when (focusedStage) {
        0 -> 0.04f + ((rawProgress * 1.8f) % 1f) * 0.58f
        1 -> 0.68f + ((rawProgress * 2.0f) % 1f) * 0.30f
        else -> rawProgress
    }

    // Phase 1 (0.00..0.28): Leaning toward phone in corner & tapping Start
    // Phase 2 (0.28..0.64): Natural articulated walking gait onto the prayer mat
    // Phase 3 (0.64..1.00): Turning to face Qibla in Qiyam as camera locks ~1.5m framing
    val phase = when {
        progress < 0.28f -> 1
        progress < 0.64f -> 2
        else -> 3
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (isDark) Color(0xFF091620).copy(alpha = 0.65f) else Color.White.copy(alpha = 0.55f))
            .border(1.dp, if (isDark) Color(0xFFE5C07B).copy(alpha = 0.18f) else Color(0xFFCBD5E1).copy(alpha = 0.70f), RoundedCornerShape(22.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(144.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val floorY = h * 0.80f

                // Perspective room corner wall + baseboard
                val cornerX = w * 0.11f
                drawLine(
                    color = if (isDark) Color.White.copy(alpha = 0.14f) else Color(0xFF334155).copy(alpha = 0.18f),
                    start = Offset(cornerX, h * 0.10f),
                    end = Offset(cornerX, floorY),
                    strokeWidth = 1.3.dp.toPx()
                )
                drawLine(
                    color = if (isDark) Color.White.copy(alpha = 0.20f) else Color(0xFF334155).copy(alpha = 0.22f),
                    start = Offset(w * 0.04f, floorY),
                    end = Offset(w * 0.96f, floorY),
                    strokeWidth = 1.4.dp.toPx()
                )

                // 1. Smartphone resting upright on a small corner stand
                val phoneX = w * 0.15f
                val phoneBottomY = floorY - 4.dp.toPx()
                val phoneH = 30.dp.toPx()
                val phoneW = 14.dp.toPx()
                val phoneTopY = phoneBottomY - phoneH

                // Angled kickstand
                drawLine(
                    color = if (isDark) Color(0xFF94A3B8) else Color(0xFF475569),
                    start = Offset(phoneX - 3.dp.toPx(), phoneBottomY - 12.dp.toPx()),
                    end = Offset(phoneX - 10.dp.toPx(), floorY),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
                // Phone chassis
                drawRoundRect(
                    color = if (isDark) Color(0xFF1E293B) else Color(0xFF0F172A),
                    topLeft = Offset(phoneX - phoneW * 0.5f, phoneTopY),
                    size = Size(phoneW, phoneH),
                    cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx())
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.55f),
                    topLeft = Offset(phoneX - phoneW * 0.5f, phoneTopY),
                    size = Size(phoneW, phoneH),
                    cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx()),
                    style = Stroke(width = 1.2.dp.toPx())
                )
                // Active screen glow
                val screenGlow = if (phase == 3) Color(0xFF10B981) else Color(0xFF2DD4BF)
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(screenGlow.copy(alpha = 0.85f), Color(0xFF0284C7).copy(alpha = 0.70f))
                    ),
                    topLeft = Offset(phoneX - phoneW * 0.36f, phoneTopY + 3.dp.toPx()),
                    size = Size(phoneW * 0.72f, phoneH - 6.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )

                val lensPos = Offset(phoneX + phoneW * 0.5f, phoneTopY + 7.dp.toPx())
                drawCircle(color = screenGlow, radius = 2.2.dp.toPx(), center = lensPos)

                // Phase 1 gentle tap ripple on screen
                if (phase == 1) {
                    val tapT = (progress / 0.28f).coerceIn(0f, 1f)
                    val tapWave = (tapT * 2f) % 1f
                    drawCircle(
                        color = Color(0xFFE5C07B).copy(alpha = (1f - tapWave) * 0.75f),
                        radius = 4.dp.toPx() + tapWave * 14.dp.toPx(),
                        center = Offset(phoneX + 2.dp.toPx(), phoneTopY + phoneH * 0.45f),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }

                // 2. Detailed Mussalla (Prayer Mat) on the right
                val mussallaX = w * 0.76f
                drawPrayerRug(
                    centerX = mussallaX,
                    floorY = floorY,
                    rugHalfWidth = 34.dp.toPx(),
                    rugDepth = 16.dp.toPx(),
                    isDark = isDark
                )

                // Distance indicator line (dashed) between phone & mussalla
                drawLine(
                    color = Color(0xFFE5C07B).copy(alpha = 0.38f),
                    start = Offset(phoneX + 12.dp.toPx(), floorY + 12.dp.toPx()),
                    end = Offset(mussallaX - 36.dp.toPx(), floorY + 12.dp.toPx()),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))
                )

                // 3. Articulated Walking / Standing Person
                val startX = phoneX + 26.dp.toPx()
                val scale = h * 0.64f

                val personX: Float
                val walkPhase: Float
                val leanFactor: Float
                val facingRight: Boolean
                when (phase) {
                    1 -> {
                        personX = startX
                        walkPhase = 0f
                        leanFactor = smoothstep((progress / 0.14f).coerceIn(0f, 1f)) *
                            (1f - smoothstep(((progress - 0.18f) / 0.10f).coerceIn(0f, 1f)))
                        facingRight = false
                    }
                    2 -> {
                        val walkT = smoothstep(((progress - 0.28f) / 0.36f).coerceIn(0f, 1f))
                        personX = lerpF(startX, mussallaX, walkT)
                        walkPhase = ((progress - 0.28f) / 0.36f) * 3.0f * 2f * PI.toFloat()
                        leanFactor = 0f
                        facingRight = true
                    }
                    else -> {
                        personX = mussallaX
                        walkPhase = 0f
                        leanFactor = 0f
                        facingRight = false
                    }
                }

                // Draw realistic articulated walker/worshipper
                if (phase == 3) {
                    // Calm standing Qiyam on the mussalla facing Qibla (left)
                    val settleT = smoothstep(((progress - 0.64f) / 0.12f).coerceIn(0f, 1f))
                    val breath = sin(progress * 2f * PI.toFloat() * 3f) * 0.008f
                    val qiyamPose = PrayerPoses.QIYAM.copy(
                        head = PrayerPoses.QIYAM.head.copy(y = PrayerPoses.QIYAM.head.y - breath),
                        shoulder = PrayerPoses.QIYAM.shoulder.copy(y = PrayerPoses.QIYAM.shoulder.y - breath)
                    )
                    drawRealisticWorshipper(
                        pose = qiyamPose,
                        origin = Offset(personX, floorY),
                        scale = scale,
                        primaryGarment = if (isDark) Color(0xFF14B8A6) else Color(0xFF0F766E),
                        secondaryGarment = if (isDark) Color(0xFF0F5E63) else Color(0xFF115E59),
                        rimHighlight = Color(0xFF99F6E4),
                        isDark = isDark
                    )

                    // Smoothly opening volumetric camera field-of-view beam locking ~1.5m zone
                    val beamAlpha = 0.26f * settleT
                    val boxW = 38.dp.toPx()
                    val boxH = scale * 1.08f
                    val boxTop = floorY - boxH + 4.dp.toPx()
                    val boxLeft = personX - boxW * 0.5f

                    val fovPath = Path().apply {
                        moveTo(lensPos.x, lensPos.y)
                        lineTo(boxLeft + boxW, boxTop)
                        lineTo(boxLeft + boxW, floorY + 4.dp.toPx())
                        lineTo(boxLeft, floorY + 4.dp.toPx())
                        lineTo(boxLeft, boxTop)
                        close()
                    }
                    drawPath(
                        path = fovPath,
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xFF2DD4BF).copy(alpha = beamAlpha),
                                Color(0xFF2DD4BF).copy(alpha = beamAlpha * 0.25f),
                                Color.Transparent
                            ),
                            startX = lensPos.x,
                            endX = boxLeft + boxW
                        )
                    )

                    // Crisp emerald framing corners locking the 1.5m area
                    val cLen = 8.dp.toPx()
                    val cStroke = 2.dp.toPx()
                    val cColor = Color(0xFF10B981).copy(alpha = settleT)
                    val boxRight = boxLeft + boxW
                    val boxBottom = floorY + 3.dp.toPx()
                    // Top-left
                    drawLine(cColor, Offset(boxLeft, boxTop + cLen), Offset(boxLeft, boxTop), cStroke, StrokeCap.Round)
                    drawLine(cColor, Offset(boxLeft, boxTop), Offset(boxLeft + cLen, boxTop), cStroke, StrokeCap.Round)
                    // Top-right
                    drawLine(cColor, Offset(boxRight - cLen, boxTop), Offset(boxRight, boxTop), cStroke, StrokeCap.Round)
                    drawLine(cColor, Offset(boxRight, boxTop), Offset(boxRight, boxTop + cLen), cStroke, StrokeCap.Round)
                    // Bottom-left
                    drawLine(cColor, Offset(boxLeft, boxBottom - cLen), Offset(boxLeft, boxBottom), cStroke, StrokeCap.Round)
                    drawLine(cColor, Offset(boxLeft, boxBottom), Offset(boxLeft + cLen, boxBottom), cStroke, StrokeCap.Round)
                    // Bottom-right
                    drawLine(cColor, Offset(boxRight - cLen, boxBottom), Offset(boxRight, boxBottom), cStroke, StrokeCap.Round)
                    drawLine(cColor, Offset(boxRight, boxBottom), Offset(boxRight, boxBottom - cLen), cStroke, StrokeCap.Round)
                } else {
                    // Articulated 2-legged stride / phone-tapping pose
                    val dir = if (facingRight) 1f else -1f
                    val bob = if (phase == 2) abs(sin(walkPhase)) * 0.032f else 0f
                    val stride = if (phase == 2) sin(walkPhase) else 0f
                    val hip = Offset(personX, floorY - (0.48f + bob) * scale)
                    val shoulder = Offset(personX + dir * (0.04f + leanFactor * 0.14f) * scale, floorY - (0.76f + bob - leanFactor * 0.06f) * scale)
                    val head = Offset(shoulder.x + dir * (0.01f + leanFactor * 0.06f) * scale, shoulder.y - 0.14f * scale)

                    // Soft floor shadow
                    drawOval(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.Black.copy(alpha = if (isDark) 0.44f else 0.20f), Color.Transparent),
                            center = Offset(personX, floorY + 1.dp.toPx()),
                            radius = scale * 0.22f
                        ),
                        topLeft = Offset(personX - scale * 0.22f, floorY - 3.dp.toPx()),
                        size = Size(scale * 0.44f, 7.dp.toPx())
                    )

                    val garmentMain = if (phase == 1) Color(0xFFD97706) else Color(0xFF0284C7)
                    val garmentDark = if (phase == 1) Color(0xFF92400E) else Color(0xFF0C4A6E)

                    // Back leg (opposite stride phase)
                    val backFootX = personX - stride * 0.17f * scale
                    val backKnee = Offset(lerpF(hip.x, backFootX, 0.48f) + dir * 0.04f * scale, floorY - 0.24f * scale)
                    val backFoot = Offset(backFootX, floorY - maxOf(0f, -cos(walkPhase)) * 0.04f * scale)
                    drawLine(garmentDark, hip, backKnee, scale * 0.095f, StrokeCap.Round)
                    drawLine(garmentDark, backKnee, backFoot, scale * 0.075f, StrokeCap.Round)

                    // Front leg
                    val frontFootX = personX + stride * 0.17f * scale
                    val frontKnee = Offset(lerpF(hip.x, frontFootX, 0.48f) + dir * 0.05f * scale, floorY - 0.24f * scale)
                    val frontFoot = Offset(frontFootX, floorY - maxOf(0f, cos(walkPhase)) * 0.04f * scale)
                    drawLine(garmentMain, hip, frontKnee, scale * 0.095f, StrokeCap.Round)
                    drawLine(garmentMain, frontKnee, frontFoot, scale * 0.075f, StrokeCap.Round)

                    // Draped torso
                    drawLine(garmentMain, shoulder, hip, scale * 0.155f, StrokeCap.Round)

                    // Head with realistic skin shading & matching cream Kufi cap
                    val headR = scale * 0.078f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFFF0D2B4), Color(0xFFD9B28E), Color(0xFFA67B5B)),
                            center = Offset(head.x + dir * headR * 0.25f, head.y - headR * 0.25f),
                            radius = headR * 1.35f
                        ),
                        radius = headR,
                        center = head
                    )
                    val walkerKufi = Path().apply {
                        moveTo(head.x + dir * headR * 0.88f, head.y - headR * 0.30f)
                        lineTo(head.x + dir * headR * 0.72f, head.y - headR * 0.90f)
                        quadraticTo(head.x, head.y - headR * 1.05f, head.x - dir * headR * 0.78f, head.y - headR * 0.86f)
                        lineTo(head.x - dir * headR * 0.94f, head.y - headR * 0.22f)
                        quadraticTo(head.x, head.y - headR * 0.34f, head.x + dir * headR * 0.88f, head.y - headR * 0.30f)
                        close()
                    }
                    drawPath(
                        path = walkerKufi,
                        brush = Brush.linearGradient(
                            colors = if (isDark) listOf(Color(0xFFFAF6EE), Color(0xFFE7DFCF)) else listOf(Color(0xFFF3E9D6), Color(0xFFD6C3A1)),
                            start = Offset(head.x, head.y - headR),
                            end = head
                        )
                    )
                    drawPath(
                        path = walkerKufi,
                        color = if (isDark) Color(0xFFCBD5E1).copy(alpha = 0.32f) else Color(0xFF334155).copy(alpha = 0.72f),
                        style = Stroke(width = if (isDark) 0.9.dp.toPx() else 1.3.dp.toPx(), join = StrokeJoin.Round)
                    )
                    drawLine(
                        color = if (isDark) Color(0xFFD4AF37).copy(alpha = 0.85f) else Color(0xFFB48628).copy(alpha = 0.95f),
                        start = Offset(head.x + dir * headR * 0.82f, head.y - headR * 0.34f),
                        end = Offset(head.x - dir * headR * 0.88f, head.y - headR * 0.26f),
                        strokeWidth = if (isDark) 1.2.dp.toPx() else 1.55.dp.toPx(),
                        cap = StrokeCap.Round
                    )

                    // Foreground arm: reaching to phone in Phase 1, natural counter-swing in Phase 2
                    val handTarget = if (phase == 1) {
                        lerpOffset(
                            Offset(shoulder.x - 0.06f * scale, hip.y),
                            Offset(phoneX + 3.dp.toPx(), phoneTopY + phoneH * 0.46f),
                            leanFactor
                        )
                    } else {
                        Offset(shoulder.x - stride * 0.16f * scale, hip.y + 0.04f * scale)
                    }
                    val elbow = lerpOffset(shoulder, handTarget, 0.52f) + Offset(0f, 0.04f * scale)
                    drawLine(garmentMain, shoulder, elbow, scale * 0.072f, StrokeCap.Round)
                    drawLine(garmentMain, elbow, handTarget, scale * 0.060f, StrokeCap.Round)
                    drawCircle(Color(0xFFEBD3BA), scale * 0.030f, handTarget)
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        val slide3Bg by animateColorAsState(
            targetValue = when (phase) {
                3 -> if (isDark) Color(0xFF064E3B).copy(alpha = 0.50f) else Color(0xFFDCFCE7)
                2 -> if (isDark) Color(0xFF0C4A6E).copy(alpha = 0.50f) else Color(0xFFE0F2FE)
                else -> if (isDark) Color(0xFF78350F).copy(alpha = 0.45f) else Color(0xFFFEF3C7)
            },
            animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)
        )
        val slide3Accent by animateColorAsState(
            targetValue = when (phase) {
                3 -> AppTheme.AccentEmerald
                2 -> AppTheme.ElectricBlueTop
                else -> AppTheme.AccentAmber
            },
            animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)
        )
        val slide3Label = when (phase) {
            1 -> strings.slide3Step1
            2 -> strings.slide3Step2
            else -> strings.slide3Step3
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(slide3Bg)
                .border(1.dp, slide3Accent, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                AnimatedContent(
                    targetState = slide3Label,
                    transitionSpec = {
                        (fadeIn(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)) +
                            slideInVertically(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)) { it / 4 })
                            .togetherWith(
                                fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
                                    slideOutVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) { -it / 4 }
                            )
                    },
                    label = "slide3_step_badge"
                ) { stepText ->
                    Text(
                        text = stepText,
                        color = slide3Accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

// =========================================================================
// ONBOARDING SLIDE 4: REALISTIC ON-DEVICE PRIVACY PIPELINE
// =========================================================================

@Composable
fun AnimatedPrivacyExplainer(
    modifier: Modifier = Modifier,
    focusedStage: Int? = null,
) {
    val strings = LocalAppStrings.current
    val isDark = AppTheme.isDark
    val transition = rememberInfiniteTransition()
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )
    val highlightOfflineFirewall = focusedStage == 0
    val highlightVaultNoVideo = focusedStage == 1

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (isDark) Color(0xFF091620).copy(alpha = 0.65f) else Color.White.copy(alpha = 0.55f))
            .border(1.dp, if (isDark) Color(0xFFE5C07B).copy(alpha = 0.18f) else Color(0xFFCBD5E1).copy(alpha = 0.70f), RoundedCornerShape(22.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(132.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val cy = h * 0.50f

                val lensX = w * 0.17f
                val chipX = w * 0.50f
                val shieldX = w * 0.68f
                val cloudX = w * 0.85f

                // Connecting data conduit (Lens -> On-Device NPU)
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(Color(0xFF2DD4BF).copy(alpha = 0.35f), Color(0xFF10B981).copy(alpha = 0.65f)),
                        startX = lensX + 22.dp.toPx(),
                        endX = chipX - 28.dp.toPx()
                    ),
                    start = Offset(lensX + 22.dp.toPx(), cy),
                    end = Offset(chipX - 28.dp.toPx(), cy),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )

                // Three staggered lightweight coordinate pulses traveling Lens -> NPU
                for (i in 0..2) {
                    val t = (pulse + i / 3f) % 1f
                    val px = lerpF(lensX + 22.dp.toPx(), chipX - 28.dp.toPx(), smoothstep(t))
                    val alpha = sin(t * PI.toFloat()).coerceIn(0f, 1f)
                    drawCircle(
                        color = Color(0xFF2DD4BF).copy(alpha = alpha * 0.30f),
                        radius = 7.dp.toPx(),
                        center = Offset(px, cy)
                    )
                    drawCircle(
                        color = Color(0xFF2DD4BF).copy(alpha = alpha),
                        radius = 3.2.dp.toPx(),
                        center = Offset(px, cy)
                    )
                }

                // 1. Realistic Multi-Element Camera Lens (Left)
                val lensR = 23.dp.toPx()
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFF1E293B), Color(0xFF0F172A), Color(0xFF020617)),
                        center = Offset(lensX - 4.dp.toPx(), cy - 4.dp.toPx()),
                        radius = lensR
                    ),
                    radius = lensR,
                    center = Offset(lensX, cy)
                )
                drawCircle(
                    color = Color(0xFFE5C07B).copy(alpha = 0.55f),
                    radius = lensR,
                    center = Offset(lensX, cy),
                    style = Stroke(width = 1.6.dp.toPx())
                )
                // Inner optical glass coating
                val irisBreath = 10.dp.toPx() + sin(pulse * 2f * PI.toFloat()) * 1.5.dp.toPx()
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFF38BDF8).copy(alpha = 0.85f), Color(0xFF0E7490), Color(0xFF082F49)),
                        center = Offset(lensX - 2.dp.toPx(), cy - 2.dp.toPx()),
                        radius = irisBreath
                    ),
                    radius = irisBreath,
                    center = Offset(lensX, cy)
                )
                // Specular glass glint
                drawCircle(
                    color = Color.White.copy(alpha = 0.85f),
                    radius = 2.4.dp.toPx(),
                    center = Offset(lensX - 4.5.dp.toPx(), cy - 4.5.dp.toPx())
                )

                // 2. On-Device Neural Processor & Hardware Vault (Center)
                val chipSize = 54.dp.toPx()
                val chipLeft = chipX - chipSize * 0.5f
                val chipTop = cy - chipSize * 0.5f

                // Subtle silicon pins around chip perimeter
                val pinColor = Color(0xFFE5C07B).copy(alpha = 0.55f)
                val pinLen = 5.dp.toPx()
                for (p in -1..1) {
                    val offset = p * 12.dp.toPx()
                    drawLine(pinColor, Offset(chipX + offset, chipTop - pinLen), Offset(chipX + offset, chipTop), 1.6.dp.toPx(), StrokeCap.Round)
                    drawLine(pinColor, Offset(chipX + offset, chipTop + chipSize), Offset(chipX + offset, chipTop + chipSize + pinLen), 1.6.dp.toPx(), StrokeCap.Round)
                }

                // Soft breathing emerald glow behind chip (amplified when "No Video Saved" preview chip is active)
                val chipPulse = (sin(pulse * 2f * PI.toFloat()) + 1f) * 0.5f
                val vaultBoost = if (highlightVaultNoVideo) 0.22f else 0f
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFF10B981).copy(alpha = (0.14f + chipPulse * 0.14f + vaultBoost).coerceAtMost(0.55f)), Color.Transparent),
                        center = Offset(chipX, cy),
                        radius = chipSize * (if (highlightVaultNoVideo) 1.15f else 0.92f)
                    ),
                    radius = chipSize * (if (highlightVaultNoVideo) 1.15f else 0.92f),
                    center = Offset(chipX, cy)
                )

                // Chip body
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        if (isDark) listOf(Color(0xFF132D3E), Color(0xFF091924))
                        else listOf(Color.White, Color(0xFFF1F5F9))
                    ),
                    topLeft = Offset(chipLeft, chipTop),
                    size = Size(chipSize, chipSize),
                    cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx())
                )
                drawRoundRect(
                    brush = Brush.linearGradient(listOf(Color(0xFF10B981), Color(0xFF2DD4BF))),
                    topLeft = Offset(chipLeft, chipTop),
                    size = Size(chipSize, chipSize),
                    cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                    style = Stroke(width = 1.8.dp.toPx())
                )

                // Clean padlock glyph inside chip
                val lockColor = Color(0xFF10B981)
                drawArc(
                    color = lockColor,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(chipX - 7.dp.toPx(), cy - 12.dp.toPx()),
                    size = Size(14.dp.toPx(), 14.dp.toPx()),
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                )
                drawRoundRect(
                    color = lockColor,
                    topLeft = Offset(chipX - 10.dp.toPx(), cy - 4.dp.toPx()),
                    size = Size(20.dp.toPx(), 15.dp.toPx()),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )
                drawCircle(
                    color = if (isDark) Color(0xFF091924) else Color.White,
                    radius = 2.2.dp.toPx(),
                    center = Offset(chipX, cy + 3.dp.toPx())
                )

                // 3. Vertical Hardware Firewall Barrier separating Device from Cloud (amplified when "100% Offline" preview chip is active)
                val firewallAlpha = if (highlightOfflineFirewall) 0.95f else 0.65f
                drawLine(
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            AppTheme.AccentRose.copy(alpha = firewallAlpha),
                            AppTheme.AccentRose.copy(alpha = firewallAlpha),
                            Color.Transparent
                        ),
                        startY = h * 0.14f,
                        endY = h * 0.86f
                    ),
                    start = Offset(shieldX, h * 0.14f),
                    end = Offset(shieldX, h * 0.86f),
                    strokeWidth = (if (highlightOfflineFirewall) 2.6.dp else 1.6.dp).toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 5f))
                )

                // 4. Disconnected / Offline Cloud (Right)
                val cloudColor = if (isDark) Color.White.copy(alpha = 0.25f) else Color(0xFF94A3B8).copy(alpha = 0.55f)
                drawCircle(cloudColor, 11.dp.toPx(), Offset(cloudX, cy - 3.dp.toPx()))
                drawCircle(cloudColor, 8.dp.toPx(), Offset(cloudX - 10.dp.toPx(), cy + 1.dp.toPx()))
                drawCircle(cloudColor, 8.dp.toPx(), Offset(cloudX + 10.dp.toPx(), cy + 1.dp.toPx()))
                drawRoundRect(
                    color = cloudColor,
                    topLeft = Offset(cloudX - 10.dp.toPx(), cy),
                    size = Size(20.dp.toPx(), 9.dp.toPx()),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
                // Clean diagonal slash signifying zero internet/cloud transfer
                drawCircle(
                    color = AppTheme.AccentRose.copy(alpha = 0.82f),
                    radius = 20.dp.toPx(),
                    center = Offset(cloudX, cy),
                    style = Stroke(width = 2.dp.toPx())
                )
                drawLine(
                    color = AppTheme.AccentRose.copy(alpha = 0.82f),
                    start = Offset(cloudX - 13.dp.toPx(), cy - 13.dp.toPx()),
                    end = Offset(cloudX + 13.dp.toPx(), cy + 13.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (isDark) Color(0xFF064E3B).copy(alpha = 0.50f) else Color(0xFFDCFCE7))
                .border(1.dp, AppTheme.AccentEmerald, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = strings.slide4PrivacyBadge,
                    color = AppTheme.AccentEmerald,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// =========================================================================
// ONBOARDING SLIDE 4 (NEW): TROUSER POCKET LOCKED-SCREEN MULTI-SENSOR MODE
// =========================================================================

@Composable
fun AnimatedPocketExplainer(
    modifier: Modifier = Modifier,
    focusedStage: Int? = null,
) {
    val isDark = AppTheme.isDark
    val transition = rememberInfiniteTransition()
    val rawProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )
    // Stage 0 focuses on standing -> Ruku -> Sajda trouser-thigh tilt geometry;
    // Stage 1 focuses on locked-screen Sajda -> Jalsa -> Qiyam multi-signal pocket fusion.
    val progress = when (focusedStage) {
        0 -> 0.08f + ((rawProgress * 1.8f) % 1f) * 0.44f
        1 -> 0.44f + ((rawProgress * 1.8f) % 1f) * 0.48f
        else -> rawProgress
    }

    val pocketTimeline = listOf(
        0.00f to PrayerPoses.QIYAM,
        0.12f to PrayerPoses.QIYAM,
        0.22f to PrayerPoses.RUKU,
        0.34f to PrayerPoses.RUKU,
        0.42f to PrayerPoses.KNEEL_DESCEND,
        0.52f to PrayerPoses.SAJDA,
        0.64f to PrayerPoses.SAJDA,
        0.74f to PrayerPoses.JALSA,
        0.84f to PrayerPoses.JALSA,
        0.93f to PrayerPoses.KNEEL_RISE,
        1.00f to PrayerPoses.QIYAM,
    )

    val phaseName = when {
        progress < 0.17f || progress >= 0.94f -> "Qiyam • Thigh Upright"
        progress < 0.39f -> "Ruku • Pocket Tilt ~22°"
        progress < 0.69f -> "Sajda • Thigh Horizontal ~82°"
        else -> "Jalsa • Sitting Fold ~78°"
    }
    val highlightFusion = focusedStage == 1
    val highlightTilt = focusedStage == 0

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (isDark) Color(0xFF091620).copy(alpha = 0.65f) else Color.White.copy(alpha = 0.55f))
            .border(1.dp, if (isDark) Color(0xFFE5C07B).copy(alpha = 0.18f) else Color(0xFFCBD5E1).copy(alpha = 0.70f), RoundedCornerShape(22.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top live status chips: Screen Locked + Multi-Signal Pocket Fusion
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isDark) Color(0xFF064E3B).copy(alpha = 0.52f) else Color(0xFFDCFCE7))
                    .border(1.dp, AppTheme.AccentEmerald, RoundedCornerShape(10.dp))
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "🔒 Screen Locked • Active",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.AccentEmerald
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isDark) Color(0xFF0C4A6E).copy(alpha = 0.52f) else Color(0xFFE0F2FE))
                    .border(1.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(10.dp))
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text(
                    text = if (highlightFusion) "Dark + Prox + Gravity" else "👖 Front Pocket",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.ElectricBlueTop
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(142.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val floorY = h * 0.82f
                val centerX = w * 0.52f
                val scale = h * 0.84f

                // Sanctuary halo
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF38BDF8).copy(alpha = if (isDark) 0.16f else 0.12f), Color.Transparent),
                        center = Offset(centerX, h * 0.44f),
                        radius = h * 0.62f
                    ),
                    radius = h * 0.62f,
                    center = Offset(centerX, h * 0.44f)
                )

                // Woven prayer rug
                drawPrayerRug(
                    centerX = centerX - 4.dp.toPx(),
                    floorY = floorY,
                    rugHalfWidth = w * 0.34f,
                    rugDepth = 24.dp.toPx(),
                    isDark = isDark,
                    accentGlow = Color(0xFF38BDF8)
                )

                val basePose = sampleTimeline(pocketTimeline, progress)
                val prevPose = sampleTimeline(pocketTimeline, (progress - 0.015f).coerceAtLeast(0f))
                val clothLag = ((prevPose.shoulder.x - basePose.shoulder.x) * 1.4f).coerceIn(-0.045f, 0.045f)
                val origin = Offset(centerX, floorY)

                drawRealisticWorshipper(
                    pose = basePose,
                    origin = origin,
                    scale = scale,
                    primaryGarment = if (isDark) Color(0xFF2B6CB0) else Color(0xFF0E7490),
                    secondaryGarment = if (isDark) Color(0xFF1A365D) else Color(0xFF155E75),
                    rimHighlight = Color(0xFF7DD3FC),
                    isDark = isDark,
                    showSkeletonOverlay = false,
                    clothLagX = clothLag
                )

                // Compute live front-thigh pocket position & exact thigh orientation vector
                val hipPt = Offset(origin.x + basePose.hip.x * scale, origin.y + basePose.hip.y * scale)
                val kneePt = Offset(origin.x + basePose.knee.x * scale, origin.y + basePose.knee.y * scale)
                val pocketCenter = Offset(
                    lerpF(hipPt.x, kneePt.x, 0.36f),
                    lerpF(hipPt.y, kneePt.y, 0.36f)
                )
                val thighAngleRad = atan2((kneePt.y - hipPt.y).toDouble(), (kneePt.x - hipPt.x).toDouble())
                val thighAngleDeg = (thighAngleRad * 180.0 / PI).toFloat()

                // Pulsing multi-sensor pocket wave rings (proximity + darkness + gravity fusion)
                val wavePhase = (rawProgress * 3.0f) % 1f
                val waveAlpha = (1f - wavePhase) * (if (highlightFusion) 0.85f else 0.55f)
                val waveRadius = (10.dp.toPx() + wavePhase * (if (highlightFusion) 26.dp.toPx() else 18.dp.toPx()))
                drawCircle(
                    color = Color(0xFF38BDF8).copy(alpha = waveAlpha),
                    radius = waveRadius,
                    center = pocketCenter,
                    style = Stroke(width = 1.6.dp.toPx())
                )
                drawCircle(
                    color = Color(0xFF10B981).copy(alpha = (waveAlpha * 0.7f)),
                    radius = waveRadius * 0.65f,
                    center = pocketCenter,
                    style = Stroke(width = 1.3.dp.toPx())
                )

                // Optional vertical gravity reference + thigh tilt arc
                val refLen = scale * 0.22f
                drawLine(
                    color = Color(0xFFF59E0B).copy(alpha = if (highlightTilt) 0.90f else 0.45f),
                    start = pocketCenter,
                    end = Offset(pocketCenter.x, pocketCenter.y + refLen),
                    strokeWidth = (if (highlightTilt) 1.8.dp else 1.2.dp).toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f))
                )
                val sweepDeg = (thighAngleDeg - 90f).let { raw ->
                    var s = raw
                    while (s > 180f) s -= 360f
                    while (s < -180f) s += 360f
                    s
                }
                val arcR = scale * 0.15f
                drawArc(
                    color = Color(0xFFF59E0B).copy(alpha = if (highlightTilt) 0.32f else 0.16f),
                    startAngle = 90f,
                    sweepAngle = sweepDeg,
                    useCenter = true,
                    topLeft = Offset(pocketCenter.x - arcR, pocketCenter.y - arcR),
                    size = Size(arcR * 2f, arcR * 2f)
                )
                drawArc(
                    color = Color(0xFFF59E0B).copy(alpha = if (highlightTilt) 0.95f else 0.65f),
                    startAngle = 90f,
                    sweepAngle = sweepDeg,
                    useCenter = false,
                    topLeft = Offset(pocketCenter.x - arcR, pocketCenter.y - arcR),
                    size = Size(arcR * 2f, arcR * 2f),
                    style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                )

                // Smartphone tucked inside the front trouser pocket, rotating naturally with the thigh
                val phoneLen = 18.dp.toPx()
                val phoneThick = 9.5.dp.toPx()
                rotate(degrees = thighAngleDeg, pivot = pocketCenter) {
                    // Phone chassis
                    drawRoundRect(
                        color = Color(0xFF0F172A),
                        topLeft = Offset(pocketCenter.x - phoneLen / 2f, pocketCenter.y - phoneThick / 2f),
                        size = Size(phoneLen, phoneThick),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                    // Glowing cyan sensor rim
                    drawRoundRect(
                        color = Color(0xFF38BDF8),
                        topLeft = Offset(pocketCenter.x - phoneLen / 2f, pocketCenter.y - phoneThick / 2f),
                        size = Size(phoneLen, phoneThick),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                    // Dim locked-screen emerald indicator dot
                    drawCircle(
                        color = Color(0xFF10B981),
                        radius = 2.dp.toPx(),
                        center = pocketCenter
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (isDark) Color(0xFF0C4A6E).copy(alpha = 0.45f) else Color(0xFFE0F2FE))
                .border(1.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = phaseName,
                color = AppTheme.ElectricBlueTop,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

// =========================================================================
// ONBOARDING SLIDE 5 (NEW): PRAYER MAT MODE (PHONE FLAT ON MUSSALLA)
// =========================================================================

@Composable
fun AnimatedPrayerMatExplainer(
    modifier: Modifier = Modifier,
    focusedStage: Int? = null,
) {
    val isDark = AppTheme.isDark
    val transition = rememberInfiniteTransition()
    val rawProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )
    // Stage 0 focuses on Flat Mat Placement & Standing/Ruku stability;
    // Stage 1 focuses directly on Sajda 1 -> Jalsa -> Sajda 2 upward proximity & shadow pulse!
    val progress = when (focusedStage) {
        0 -> 0.00f + ((rawProgress * 1.9f) % 1f) * 0.34f
        1 -> 0.36f + ((rawProgress * 1.6f) % 1f) * 0.56f
        else -> rawProgress
    }

    val matTimeline = listOf(
        0.00f to PrayerPoses.QIYAM,
        0.12f to PrayerPoses.QIYAM,
        0.22f to PrayerPoses.RUKU,
        0.31f to PrayerPoses.KNEEL_DESCEND,
        0.41f to PrayerPoses.SAJDA,
        0.54f to PrayerPoses.SAJDA,
        0.64f to PrayerPoses.JALSA,
        0.74f to PrayerPoses.JALSA,
        0.82f to PrayerPoses.SAJDA,
        0.93f to PrayerPoses.SAJDA,
        1.00f to PrayerPoses.JALSA,
    )

    val inSajda1 = progress in 0.39f..0.57f
    val inSajda2 = progress in 0.80f..0.95f
    val isSajdaNow = inSajda1 || inSajda2
    val sajdaCount = when {
        progress >= 0.82f -> 2
        progress >= 0.41f -> 1
        else -> 0
    }
    val highlightFlat = focusedStage == 0
    val highlightPulse = focusedStage == 1

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (isDark) Color(0xFF091620).copy(alpha = 0.65f) else Color.White.copy(alpha = 0.55f))
            .border(1.dp, if (isDark) Color(0xFFE5C07B).copy(alpha = 0.18f) else Color(0xFFCBD5E1).copy(alpha = 0.70f), RoundedCornerShape(22.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Mat Status Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isSajdaNow) {
                            if (isDark) Color(0xFF064E3B).copy(alpha = 0.55f) else Color(0xFFDCFCE7)
                        } else {
                            if (isDark) Color(0xFF0C4A6E).copy(alpha = 0.50f) else Color(0xFFE0F2FE)
                        }
                    )
                    .border(1.dp, if (isSajdaNow) AppTheme.AccentEmerald else AppTheme.ElectricBlueTop, RoundedCornerShape(10.dp))
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text(
                    text = if (isSajdaNow) "✓ Sajda Detected" else "🕌 Flat on Mat • 0°",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isSajdaNow) AppTheme.AccentEmerald else AppTheme.ElectricBlueTop
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isDark) Color(0xFF78350F).copy(alpha = 0.45f) else Color(0xFFFEF3C7))
                    .border(1.dp, AppTheme.SanctuaryGold, RoundedCornerShape(10.dp))
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "Sajda $sajdaCount / 2",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isDark) AppTheme.SanctuaryGold else Color(0xFFB45309)
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(142.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val floorY = h * 0.82f
                val centerX = w * 0.54f
                val scale = h * 0.84f

                val glowColor = if (isSajdaNow) Color(0xFF10B981) else Color(0xFFE5C07B)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glowColor.copy(alpha = if (isDark) 0.16f else 0.12f), Color.Transparent),
                        center = Offset(centerX, h * 0.44f),
                        radius = h * 0.62f
                    ),
                    radius = h * 0.62f,
                    center = Offset(centerX, h * 0.44f)
                )

                // Woven prayer mat extending clearly toward the front/Qibla edge (left)
                val rugCenterX = centerX - 10.dp.toPx()
                val rugHalfW = w * 0.37f
                drawPrayerRug(
                    centerX = rugCenterX,
                    floorY = floorY,
                    rugHalfWidth = rugHalfW,
                    rugDepth = 26.dp.toPx(),
                    isDark = isDark,
                    accentGlow = glowColor
                )

                // Phone lying FLAT face-up near the front (forehead) zone of the prayer mat
                val phoneCenterX = centerX - scale * 0.36f
                val phoneY = floorY - 2.dp.toPx()
                val phoneW = 28.dp.toPx()
                val phoneH = 5.5.dp.toPx()

                // Highlight 0° horizontal level guide when Flat stage is focused
                if (highlightFlat) {
                    drawLine(
                        color = Color(0xFF38BDF8).copy(alpha = 0.85f),
                        start = Offset(phoneCenterX - phoneW * 1.15f, phoneY),
                        end = Offset(phoneCenterX + phoneW * 1.15f, phoneY),
                        strokeWidth = 1.4.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f))
                    )
                }

                // Soft contact shadow under flat phone
                drawOval(
                    color = Color.Black.copy(alpha = if (isDark) 0.48f else 0.24f),
                    topLeft = Offset(phoneCenterX - phoneW * 0.58f, phoneY + 0.5.dp.toPx()),
                    size = Size(phoneW * 1.16f, 5.dp.toPx())
                )
                // Flat smartphone body resting on prayer mat
                drawRoundRect(
                    color = Color(0xFF0F172A),
                    topLeft = Offset(phoneCenterX - phoneW / 2f, phoneY - phoneH / 2f),
                    size = Size(phoneW, phoneH),
                    cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
                )
                // Face-up screen glow strip
                val screenStripColor = if (isSajdaNow) Color(0xFF10B981) else Color(0xFF38BDF8)
                drawLine(
                    color = screenStripColor,
                    start = Offset(phoneCenterX - phoneW * 0.38f, phoneY - phoneH * 0.45f),
                    end = Offset(phoneCenterX + phoneW * 0.38f, phoneY - phoneH * 0.45f),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )

                // Upward proximity + ambient shadow detection arcs rising from the flat phone
                val sensorOrigin = Offset(phoneCenterX, phoneY - phoneH * 0.5f)
                val arcCount = if (isSajdaNow || highlightPulse) 3 else 2
                val pulseOffset = (rawProgress * 3.5f) % 1f
                for (i in 0 until arcCount) {
                    val frac = ((i.toFloat() / arcCount) + pulseOffset) % 1f
                    val r = 7.dp.toPx() + frac * (if (isSajdaNow) 24.dp.toPx() else 18.dp.toPx())
                    val alpha = (1f - frac) * (if (isSajdaNow) 0.92f else 0.45f)
                    drawArc(
                        color = screenStripColor.copy(alpha = alpha),
                        startAngle = 210f,
                        sweepAngle = 120f,
                        useCenter = false,
                        topLeft = Offset(sensorOrigin.x - r, sensorOrigin.y - r),
                        size = Size(r * 2f, r * 2f),
                        style = Stroke(width = (if (isSajdaNow) 2.2.dp else 1.4.dp).toPx(), cap = StrokeCap.Round)
                    )
                }

                // Smooth realistic worshipper praying right over the mat phone
                val basePose = sampleTimeline(matTimeline, progress)
                val prevPose = sampleTimeline(matTimeline, (progress - 0.015f).coerceAtLeast(0f))
                val clothLag = ((prevPose.shoulder.x - basePose.shoulder.x) * 1.4f).coerceIn(-0.045f, 0.045f)
                val origin = Offset(centerX, floorY)

                drawRealisticWorshipper(
                    pose = basePose,
                    origin = origin,
                    scale = scale,
                    primaryGarment = if (isSajdaNow) Color(0xFF0D9488) else if (isDark) Color(0xFF2B6CB0) else Color(0xFF0E7490),
                    secondaryGarment = if (isSajdaNow) Color(0xFF065F46) else if (isDark) Color(0xFF1A365D) else Color(0xFF155E75),
                    rimHighlight = if (isSajdaNow) Color(0xFF6EE7B7) else Color(0xFF7DD3FC),
                    isDark = isDark,
                    showSkeletonOverlay = false,
                    clothLagX = clothLag
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (isSajdaNow) {
                        if (isDark) Color(0xFF064E3B).copy(alpha = 0.50f) else Color(0xFFDCFCE7)
                    } else {
                        if (isDark) Color(0xFF0C4A6E).copy(alpha = 0.45f) else Color(0xFFE0F2FE)
                    }
                )
                .border(1.dp, if (isSajdaNow) AppTheme.AccentEmerald else AppTheme.ElectricBlueTop, RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = when {
                    inSajda2 -> "Sajda 2/2 Confirmed • Rakat Counted ✓"
                    inSajda1 -> "Sajda 1/2 Detected via Proximity & Shadow"
                    else -> "Place Phone Flat Near Forehead Zone • Zero Camera"
                },
                color = if (isSajdaNow) AppTheme.AccentEmerald else AppTheme.ElectricBlueTop,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

// =========================================================================
// ONBOARDING SLIDE 6 (NEW): WEAR OS WATCH MODE (WRIST IMU + OFFLINE SYNC)
// =========================================================================

@Composable
fun AnimatedWatchExplainer(
    modifier: Modifier = Modifier,
    focusedStage: Int? = null,
) {
    val strings = LocalAppStrings.current
    val isDark = AppTheme.isDark
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val transition = rememberInfiniteTransition(label = "watch_explainer_loop")
    val rawProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "watch_explainer_progress"
    )

    // Stage 0 focuses on calibrated wrist-angle transitions (Qiyam -> Ruku -> Sajda);
    // Stage 1 focuses on rakat completion haptic rings + calm offline phone sync.
    val progress = when (focusedStage) {
        0 -> 0.04f + ((rawProgress * 1.65f) % 1f) * 0.56f
        1 -> 0.58f + ((rawProgress * 1.45f) % 1f) * 0.40f
        else -> rawProgress
    }

    // Smooth wrist inclination angle (degrees) across Qiyam -> Ruku -> Sajda -> Jalsa -> Rakat 1/4
    val wristAngleDeg = when {
        progress < 0.14f -> 10f
        progress < 0.24f -> lerpF(10f, 62f, smoothstep((progress - 0.14f) / 0.10f))
        progress < 0.36f -> 62f
        progress < 0.46f -> lerpF(62f, 94f, smoothstep((progress - 0.36f) / 0.10f))
        progress < 0.58f -> 94f
        progress < 0.68f -> lerpF(94f, 34f, smoothstep((progress - 0.58f) / 0.10f))
        progress < 0.78f -> 34f
        progress < 0.88f -> lerpF(34f, 14f, smoothstep((progress - 0.78f) / 0.10f))
        else -> 14f
    }

    val isRuku = progress in 0.18f..0.39f
    val isSajda = progress in 0.40f..0.61f
    val isJalsa = progress in 0.62f..0.77f
    val isIncrement = progress >= 0.78f
    val highlightAngle = focusedStage == 0
    val highlightSync = focusedStage == 1 || isIncrement

    val watchPostureLabel = when {
        isRuku -> strings.ruku
        isSajda -> strings.sajda
        isJalsa -> strings.jalsa
        else -> strings.qiyam
    }
    val watchCountText = if (isIncrement) "1/4" else "0/4"
    val watchSweepFraction = when {
        isIncrement -> 1f
        isJalsa -> 0.78f
        isSajda -> 0.56f
        isRuku -> 0.30f
        else -> 0.12f
    }
    val footerText = when {
        isIncrement -> strings.onboardingWatchFooterIncrement
        isJalsa -> strings.onboardingWatchFooterJalsa
        isSajda -> strings.onboardingWatchFooterSajda
        isRuku -> strings.onboardingWatchFooterRuku
        else -> strings.onboardingWatchFooterQiyam
    }

    val accentColor by animateColorAsState(
        targetValue = when {
            isIncrement -> AppTheme.AccentEmerald
            isSajda -> AppTheme.SanctuaryTeal
            isRuku -> AppTheme.SanctuaryGold
            else -> AppTheme.ElectricBlueTop
        },
        animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut),
        label = "watch_explainer_accent"
    )

    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 5f)) }
    val notchAngles = remember { intArrayOf(25, 58, 90) }
    val bezelOuterColor = if (isDark) Color(0xFF334155) else Color(0xFF475569)
    val bezelInnerColor = if (isDark) Color(0xFF0B1320) else Color(0xFF0F172A)
    val strapColor = if (isDark) Color(0xFF1E293B) else Color(0xFF334155)
    val phoneShellColor = if (isDark) Color(0xFF132232) else Color(0xFF1E293B)
    val phoneScreenColor = if (isDark) Color(0xFF091521) else Color(0xFFF8FAFC)
    val goldColor = AppTheme.SanctuaryGold
    val emeraldColor = AppTheme.AccentEmerald
    val tealColor = AppTheme.SanctuaryTeal

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (isDark) Color(0xFF091620).copy(alpha = 0.65f) else Color.White.copy(alpha = 0.55f))
            .border(
                1.dp,
                if (isDark) Color(0xFFE5C07B).copy(alpha = 0.18f) else Color(0xFFCBD5E1).copy(alpha = 0.70f),
                RoundedCornerShape(22.dp)
            )
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Watch Calibration & Offline Sync Status Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isIncrement) {
                            if (isDark) Color(0xFF064E3B).copy(alpha = 0.55f) else Color(0xFFDCFCE7)
                        } else {
                            if (isDark) Color(0xFF0C4A6E).copy(alpha = 0.50f) else Color(0xFFE0F2FE)
                        }
                    )
                    .border(
                        1.dp,
                        if (isIncrement) emeraldColor else AppTheme.ElectricBlueTop,
                        RoundedCornerShape(10.dp)
                    )
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text(
                    text = if (isIncrement) strings.onboardingWatchBadgeSynced else strings.onboardingWatchBadgeCalibrated,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isIncrement) emeraldColor else AppTheme.ElectricBlueTop,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isDark) Color(0xFF78350F).copy(alpha = 0.45f) else Color(0xFFFEF3C7))
                    .border(1.dp, goldColor, RoundedCornerShape(10.dp))
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "${wristAngleDeg.toInt()}° • $watchCountText",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isDark) goldColor else Color(0xFFB45309),
                    maxLines = 1
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Animated Smartwatch on Wrist + Calibrated Angle Arc + Haptic Rings + Calm Offline Sync
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(146.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val watchCx = w * 0.50f
                val watchCy = h * 0.52f
                val bezelR = (minOf(w, h) * 0.29f).coerceIn(34.dp.toPx(), 44.dp.toPx())
                val dir = if (isRtl) -1f else 1f

                // 1. Soft Sanctuary radial halo centered behind the watch
                drawCircle(
                    color = accentColor.copy(alpha = if (isDark) 0.14f else 0.11f),
                    radius = bezelR * 1.85f,
                    center = Offset(watchCx, watchCy)
                )

                // 2. Calibrated wrist angle gauge on the leading side of the watch
                val gaugeRadius = bezelR * 1.46f
                val refAngleStart = if (isRtl) 0f else 180f
                val gaugeLineEndX = watchCx - dir * (gaugeRadius + 10.dp.toPx())
                drawLine(
                    color = goldColor.copy(alpha = if (highlightAngle) 0.90f else 0.45f),
                    start = Offset(watchCx - dir * (bezelR + 4.dp.toPx()), watchCy),
                    end = Offset(gaugeLineEndX, watchCy),
                    strokeWidth = (if (highlightAngle) 1.7.dp else 1.2.dp).toPx(),
                    pathEffect = dashEffect
                )
                val arcSweep = (wristAngleDeg.coerceIn(8f, 100f)) * (if (isRtl) -1f else 1f)
                drawArc(
                    color = goldColor.copy(alpha = if (highlightAngle) 0.24f else 0.12f),
                    startAngle = refAngleStart,
                    sweepAngle = arcSweep,
                    useCenter = true,
                    topLeft = Offset(watchCx - gaugeRadius, watchCy - gaugeRadius),
                    size = Size(gaugeRadius * 2f, gaugeRadius * 2f)
                )
                drawArc(
                    color = accentColor.copy(alpha = if (highlightAngle) 0.96f else 0.72f),
                    startAngle = refAngleStart,
                    sweepAngle = arcSweep,
                    useCenter = false,
                    topLeft = Offset(watchCx - gaugeRadius, watchCy - gaugeRadius),
                    size = Size(gaugeRadius * 2f, gaugeRadius * 2f),
                    style = Stroke(width = (if (highlightAngle) 2.4.dp else 1.8.dp).toPx(), cap = StrokeCap.Round)
                )
                // Calibrated threshold notch marks (25° & 32° defaults cue)
                for (notchDeg in notchAngles) {
                    val rad = (refAngleStart + notchDeg * (if (isRtl) -1f else 1f)) * (PI.toFloat() / 180f)
                    val innerR = gaugeRadius - 3.dp.toPx()
                    val outerR = gaugeRadius + 3.dp.toPx()
                    drawLine(
                        color = goldColor.copy(alpha = if (highlightAngle) 0.85f else 0.45f),
                        start = Offset(watchCx + cos(rad) * innerR, watchCy + sin(rad) * innerR),
                        end = Offset(watchCx + cos(rad) * outerR, watchCy + sin(rad) * outerR),
                        strokeWidth = 1.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // 3. Gentle concentric haptic pulse rings on rakat increment
                val hapticPhase = (rawProgress * 3.6f) % 1f
                if (isIncrement || highlightSync) {
                    val ring1R = bezelR * (1.08f + hapticPhase * 0.56f)
                    val ring1Alpha = (1f - hapticPhase) * (if (isIncrement) 0.85f else 0.50f)
                    drawCircle(
                        color = emeraldColor.copy(alpha = ring1Alpha),
                        radius = ring1R,
                        center = Offset(watchCx, watchCy),
                        style = Stroke(width = 2.dp.toPx())
                    )
                    val phase2 = (hapticPhase + 0.45f) % 1f
                    val ring2R = bezelR * (1.08f + phase2 * 0.56f)
                    val ring2Alpha = (1f - phase2) * (if (isIncrement) 0.60f else 0.35f)
                    drawCircle(
                        color = tealColor.copy(alpha = ring2Alpha),
                        radius = ring2R,
                        center = Offset(watchCx, watchCy),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }

                // 4. Wrist strap tilting subtly with current wrist inclination
                val strapTiltDeg = ((wristAngleDeg - 36f) * 0.20f) * dir
                val strapW = bezelR * 0.96f
                val strapH = bezelR * 2.75f
                rotate(degrees = strapTiltDeg, pivot = Offset(watchCx, watchCy)) {
                    drawRoundRect(
                        color = strapColor,
                        topLeft = Offset(watchCx - strapW / 2f, watchCy - strapH / 2f),
                        size = Size(strapW, strapH),
                        cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                    )
                    // Subtle lug ribs
                    val lugOffset = bezelR * 1.10f
                    drawLine(
                        color = bezelOuterColor.copy(alpha = 0.65f),
                        start = Offset(watchCx - strapW * 0.35f, watchCy - lugOffset),
                        end = Offset(watchCx + strapW * 0.35f, watchCy - lugOffset),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = bezelOuterColor.copy(alpha = 0.65f),
                        start = Offset(watchCx - strapW * 0.35f, watchCy + lugOffset),
                        end = Offset(watchCx + strapW * 0.35f, watchCy + lugOffset),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // 5. Wear OS Watch Crown + Circular Titanium Bezel + OLED Dial
                val crownW = 5.dp.toPx()
                val crownH = 12.dp.toPx()
                drawRoundRect(
                    color = bezelOuterColor,
                    topLeft = Offset(
                        watchCx + dir * (bezelR - 1.dp.toPx()) - (if (isRtl) crownW else 0f),
                        watchCy - crownH / 2f
                    ),
                    size = Size(crownW, crownH),
                    cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
                )
                drawCircle(
                    color = bezelOuterColor,
                    radius = bezelR + 3.dp.toPx(),
                    center = Offset(watchCx, watchCy)
                )
                drawCircle(
                    color = bezelInnerColor,
                    radius = bezelR,
                    center = Offset(watchCx, watchCy)
                )
                // Inner progress track + animated posture progress arc
                val ringR = bezelR - 5.dp.toPx()
                drawCircle(
                    color = Color.White.copy(alpha = 0.12f),
                    radius = ringR,
                    center = Offset(watchCx, watchCy),
                    style = Stroke(width = 3.2.dp.toPx())
                )
                drawArc(
                    color = accentColor,
                    startAngle = -90f,
                    sweepAngle = 360f * watchSweepFraction,
                    useCenter = false,
                    topLeft = Offset(watchCx - ringR, watchCy - ringR),
                    size = Size(ringR * 2f, ringR * 2f),
                    style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                )

                // 6. Calm offline phone-sync pulse lane on trailing side
                val phoneCx = watchCx + dir * (w * 0.33f).coerceAtLeast(bezelR + 48.dp.toPx())
                val phoneCy = watchCy
                val phoneW = 24.dp.toPx()
                val phoneH = 42.dp.toPx()
                if (phoneCx in (phoneW * 0.6f)..(w - phoneW * 0.6f)) {
                    val laneStart = watchCx + dir * (bezelR + 10.dp.toPx())
                    val laneEnd = phoneCx - dir * (phoneW * 0.65f)
                    drawLine(
                        color = (if (highlightSync) emeraldColor else tealColor).copy(alpha = 0.28f),
                        start = Offset(laneStart, watchCy),
                        end = Offset(laneEnd, phoneCy),
                        strokeWidth = 1.4.dp.toPx(),
                        pathEffect = dashEffect
                    )
                    // 3 gentle traveling offline sync pulses
                    for (i in 0..2) {
                        val t = ((rawProgress * 2.4f) + i * 0.33f) % 1f
                        val dotX = lerpF(laneStart, laneEnd, t)
                        val dotAlpha = sin(t * PI.toFloat()) * (if (highlightSync) 0.95f else 0.55f)
                        drawCircle(
                            color = (if (isIncrement) emeraldColor else tealColor).copy(alpha = dotAlpha),
                            radius = (if (highlightSync) 3.dp else 2.2.dp).toPx(),
                            center = Offset(dotX, watchCy)
                        )
                    }
                    // Miniature phone silhouette receiving offline count
                    drawRoundRect(
                        color = phoneShellColor,
                        topLeft = Offset(phoneCx - phoneW / 2f, phoneCy - phoneH / 2f),
                        size = Size(phoneW, phoneH),
                        cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                    )
                    drawRoundRect(
                        color = if (highlightSync) emeraldColor.copy(alpha = 0.75f) else bezelOuterColor.copy(alpha = 0.75f),
                        topLeft = Offset(phoneCx - phoneW / 2f, phoneCy - phoneH / 2f),
                        size = Size(phoneW, phoneH),
                        cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                    drawRoundRect(
                        color = phoneScreenColor,
                        topLeft = Offset(phoneCx - phoneW * 0.38f, phoneCy - phoneH * 0.38f),
                        size = Size(phoneW * 0.76f, phoneH * 0.76f),
                        cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
                    )
                    // Synced emerald indicator dot on miniature phone screen
                    drawCircle(
                        color = if (isIncrement) emeraldColor else tealColor,
                        radius = 3.2.dp.toPx(),
                        center = Offset(phoneCx, phoneCy)
                    )
                }
            }

            // Crisp centered OLED Watch-Face Count + Live Posture Readout
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                AnimatedContent(
                    targetState = watchCountText,
                    transitionSpec = {
                        fadeIn(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut))
                            .togetherWith(fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)))
                    },
                    label = "watch_dial_count"
                ) { countLabel ->
                    Text(
                        text = countLabel,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isIncrement) emeraldColor else Color.White,
                        maxLines = 1
                    )
                }
                Text(
                    text = watchPostureLabel,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (isIncrement) {
                        if (isDark) Color(0xFF064E3B).copy(alpha = 0.50f) else Color(0xFFDCFCE7)
                    } else {
                        if (isDark) Color(0xFF0C4A6E).copy(alpha = 0.45f) else Color(0xFFE0F2FE)
                    }
                )
                .border(
                    1.dp,
                    if (isIncrement) emeraldColor else AppTheme.ElectricBlueTop,
                    RoundedCornerShape(14.dp)
                )
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = footerText,
                color = if (isIncrement) emeraldColor else AppTheme.ElectricBlueTop,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}


