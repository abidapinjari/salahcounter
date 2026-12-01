package com.namazcounter.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.text.font.FontWeight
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

private fun smoothstep(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

private fun lerpPose(a: KinematicPose, b: KinematicPose, rawT: Float): KinematicPose {
    val t = smoothstep(rawT)
    return KinematicPose(
        head = lerpOffset(a.head, b.head, t),
        neck = lerpOffset(a.neck, b.neck, t),
        shoulder = lerpOffset(a.shoulder, b.shoulder, t),
        chest = lerpOffset(a.chest, b.chest, t),
        elbow = lerpOffset(a.elbow, b.elbow, t),
        wrist = lerpOffset(a.wrist, b.wrist, t),
        hip = lerpOffset(a.hip, b.hip, t),
        knee = lerpOffset(a.knee, b.knee, t),
        ankle = lerpOffset(a.ankle, b.ankle, t),
        toe = lerpOffset(a.toe, b.toe, t),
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

    // 1. Dynamic ambient-occlusion contact shadow on the prayer mat
    val shadowCx = origin.x + pose.shadowCenterX * scale
    val shadowHw = pose.shadowHalfWidth * scale
    val shadowH = scale * 0.085f
    drawOval(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.Black.copy(alpha = if (isDark) 0.50f else 0.24f),
                Color.Transparent
            ),
            center = Offset(shadowCx, origin.y + 1.dp.toPx()),
            radius = shadowHw
        ),
        topLeft = Offset(shadowCx - shadowHw, origin.y - shadowH * 0.45f),
        size = Size(shadowHw * 2f, shadowH)
    )

    val garmentBrush = Brush.linearGradient(
        colors = listOf(primaryGarment, secondaryGarment),
        start = Offset(shoulder.x - scale * 0.10f, head.y),
        end = Offset(hip.x + scale * 0.14f, origin.y)
    )

    // 2. Back leg / lower garment drape (slightly darker for 3D depth)
    val legThickness = scale * 0.115f
    val shinThickness = scale * 0.085f
    drawLine(
        color = secondaryGarment,
        start = hip,
        end = knee,
        strokeWidth = legThickness,
        cap = StrokeCap.Round
    )
    drawLine(
        color = secondaryGarment,
        start = knee,
        end = ankle,
        strokeWidth = shinThickness,
        cap = StrokeCap.Round
    )
    // Foot
    drawLine(
        color = secondaryGarment.copy(alpha = 0.92f),
        start = ankle,
        end = toe,
        strokeWidth = scale * 0.058f,
        cap = StrokeCap.Round
    )

    // 3. Natural draped robe / thobe torso connecting shoulder -> chest -> hip -> knee
    val backNormal = run {
        val dx = shoulder.x - hip.x
        val dy = shoulder.y - hip.y
        val len = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
        // Normal pointing outward toward the back/top
        Offset(-dy / len, dx / len)
    }
    val backPad = scale * 0.088f
    val frontPad = scale * 0.072f

    val torsoPath = Path().apply {
        val shBack = Offset(shoulder.x + backNormal.x * backPad, shoulder.y + backNormal.y * backPad)
        val hipBack = Offset(hip.x + backNormal.x * (backPad * 1.15f), hip.y + backNormal.y * (backPad * 1.15f))
        val hipFront = Offset(hip.x - backNormal.x * frontPad, hip.y - backNormal.y * frontPad)
        val shFront = Offset(shoulder.x - backNormal.x * (frontPad * 0.95f), shoulder.y - backNormal.y * (frontPad * 0.95f))

        moveTo(shBack.x, shBack.y)
        quadraticTo(
            chest.x + backNormal.x * (backPad * 1.12f),
            chest.y + backNormal.y * (backPad * 1.12f),
            hipBack.x,
            hipBack.y
        )
        // Flowing robe hem toward knee/calf
        quadraticTo(
            lerpF(hipBack.x, knee.x, 0.55f) + scale * 0.05f,
            lerpF(hipBack.y, knee.y, 0.55f) + scale * 0.03f,
            knee.x + scale * 0.04f,
            knee.y + scale * 0.02f
        )
        lineTo(knee.x - scale * 0.045f, knee.y)
        quadraticTo(
            lerpF(knee.x, hipFront.x, 0.55f) - scale * 0.02f,
            lerpF(knee.y, hipFront.y, 0.55f),
            hipFront.x,
            hipFront.y
        )
        quadraticTo(
            chest.x - backNormal.x * (frontPad * 1.05f),
            chest.y - backNormal.y * (frontPad * 1.05f),
            shFront.x,
            shFront.y
        )
        close()
    }
    drawPath(path = torsoPath, brush = garmentBrush)

    // Subtle rim light tracing the spine/back contour for realistic volume
    val spineRim = Path().apply {
        val shBack = Offset(shoulder.x + backNormal.x * (backPad * 0.92f), shoulder.y + backNormal.y * (backPad * 0.92f))
        val hipBack = Offset(hip.x + backNormal.x * (backPad * 1.06f), hip.y + backNormal.y * (backPad * 1.06f))
        moveTo(shBack.x, shBack.y)
        quadraticTo(
            chest.x + backNormal.x * (backPad * 1.05f),
            chest.y + backNormal.y * (backPad * 1.05f),
            hipBack.x,
            hipBack.y
        )
    }
    drawPath(
        path = spineRim,
        color = rimHighlight.copy(alpha = 0.55f),
        style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
    )

    // 4. Neck & sculpted Head with subtle Kufi prayer cap highlight
    val headRadius = scale * 0.080f
    drawLine(
        color = primaryGarment,
        start = neck,
        end = shoulder,
        strokeWidth = scale * 0.068f,
        cap = StrokeCap.Round
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(rimHighlight.copy(alpha = 0.95f), primaryGarment, secondaryGarment),
            center = Offset(head.x - headRadius * 0.30f, head.y - headRadius * 0.35f),
            radius = headRadius * 1.35f
        ),
        radius = headRadius,
        center = head
    )
    // Subtle kufi cap arc atop head
    drawArc(
        color = Color(0xFFF5E6C4).copy(alpha = 0.72f),
        startAngle = -155f,
        sweepAngle = 110f,
        useCenter = false,
        topLeft = Offset(head.x - headRadius * 0.92f, head.y - headRadius * 0.92f),
        size = Size(headRadius * 1.84f, headRadius * 1.84f),
        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
    )

    // 5. Foreground arm & sleeve (layered cleanly over torso)
    drawLine(
        color = primaryGarment,
        start = shoulder,
        end = elbow,
        strokeWidth = scale * 0.082f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = primaryGarment,
        start = elbow,
        end = wrist,
        strokeWidth = scale * 0.068f,
        cap = StrokeCap.Round
    )
    // Sleeve cuff highlight + hand
    drawLine(
        color = rimHighlight.copy(alpha = 0.45f),
        start = shoulder,
        end = elbow,
        strokeWidth = 1.2.dp.toPx(),
        cap = StrokeCap.Round
    )
    drawCircle(
        color = Color(0xFFEBD3BA).copy(alpha = 0.90f),
        radius = scale * 0.032f,
        center = wrist
    )

    // 6. Optional clinical pose-tracking skeleton & hip-angle indicator (Slide 2)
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
fun AnimatedRakatExplainer(modifier: Modifier = Modifier) {
    val strings = LocalAppStrings.current
    val isDark = AppTheme.isDark
    val transition = rememberInfiniteTransition()
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 10500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

    val isDoubt = progress in 0.60f..0.78f
    val isVerified = progress >= 0.78f

    // Full realistic rakat cycle with smooth transitions & natural holds
    val rakatTimeline = listOf(
        0.00f to PrayerPoses.QIYAM,
        0.10f to PrayerPoses.QIYAM,
        0.18f to PrayerPoses.RUKU,
        0.26f to PrayerPoses.RUKU,
        0.33f to PrayerPoses.QIYAM,
        0.38f to PrayerPoses.QIYAM,
        0.44f to PrayerPoses.KNEEL_DESCEND,
        0.50f to PrayerPoses.SAJDA,
        0.58f to PrayerPoses.SAJDA,
        0.65f to PrayerPoses.JALSA,
        0.72f to PrayerPoses.JALSA,
        0.78f to PrayerPoses.SAJDA,
        0.86f to PrayerPoses.SAJDA,
        0.93f to PrayerPoses.JALSA,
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
                        Text(
                            text = if (i == 1 || (i == 2 && isVerified)) "✓" else "$i",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (sphereActive) Color.White else AppTheme.TextSecondary
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppTheme.PillBackground)
                    .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = if (isVerified) strings.slide1RakatConfirmed else if (isDoubt) strings.slide1Resolving else strings.slide1RakatProgress,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isVerified) AppTheme.AccentEmerald else if (isDoubt) AppTheme.AccentAmber else AppTheme.ElectricBlueTop
                )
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

                // Smoothly interpolated kinematic worshipper + subtle breathing motion
                val basePose = sampleTimeline(rakatTimeline, progress)
                val breath = sin(progress * 2f * PI.toFloat() * 4f) * 0.008f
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
                Text(
                    text = when {
                        isVerified -> strings.slide1VerifiedBadge
                        isDoubt -> strings.slide1DoubtBadge
                        else -> strings.slide1TrackingBadge
                    },
                    fontSize = 12.sp,
                    fontWeight = if (isVerified || isDoubt) FontWeight.Bold else FontWeight.SemiBold,
                    color = when {
                        isVerified -> AppTheme.AccentEmerald
                        isDoubt -> AppTheme.AccentAmber
                        else -> AppTheme.TextPrimary
                    }
                )
            }
        }
    }
}

// =========================================================================
// ONBOARDING SLIDE 2: REALISTIC BIOMECHANICAL POSTURE & OMISSION TRACKING
// =========================================================================

@Composable
fun AnimatedPostureExplainer(modifier: Modifier = Modifier) {
    val strings = LocalAppStrings.current
    val isDark = AppTheme.isDark
    val transition = rememberInfiniteTransition()
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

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
        0.16f to PrayerPoses.QIYAM,
        0.26f to PrayerPoses.RUKU,
        0.44f to PrayerPoses.RUKU,
        0.52f to PrayerPoses.KNEEL_DESCEND,
        0.58f to PrayerPoses.SAJDA,
        0.72f to PrayerPoses.SAJDA,
        // Simulate skipped Ruku: quick return to Qiyam then straight down to Sajda
        0.78f to PrayerPoses.QIYAM,
        0.84f to PrayerPoses.KNEEL_DESCEND,
        0.90f to PrayerPoses.SAJDA,
        0.96f to PrayerPoses.SAJDA,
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
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (isAlert) (if (isDark) Color(0xFF7F1D1D).copy(alpha = 0.55f) else Color(0xFFFEE2E2)) else AppTheme.PillBackground
                )
                .border(
                    1.dp,
                    if (isAlert) AppTheme.AccentRose else AppTheme.PillBorder,
                    RoundedCornerShape(14.dp)
                )
                .padding(horizontal = 14.dp, vertical = 7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = if (isAlert) {
                        strings.slide2AlertBadge
                    } else {
                        when (currentPosture) {
                            Posture.QIYAM -> strings.slide2QiyamAlign
                            Posture.RUKU -> strings.slide2RukuDetected
                            Posture.SAJDA -> strings.slide2SajdaDetected
                            else -> strings.slide2QiyamAlign
                        }
                    },
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isAlert) AppTheme.AccentRose else AppTheme.TextPrimary
                )
            }
        }
    }
}

// =========================================================================
// ONBOARDING SLIDE 3: REALISTIC ROOM SETUP, ARTICULATED WALKING & AUTO-FRAME
// =========================================================================

@Composable
fun AnimatedAutoZoomExplainer(modifier: Modifier = Modifier) {
    val strings = LocalAppStrings.current
    val isDark = AppTheme.isDark
    val transition = rememberInfiniteTransition()
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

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

                    // Head with kufi highlight
                    val headR = scale * 0.078f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFFFDE68A).copy(alpha = 0.7f), garmentMain, garmentDark),
                            center = Offset(head.x - headR * 0.3f, head.y - headR * 0.3f),
                            radius = headR * 1.3f
                        ),
                        radius = headR,
                        center = head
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

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(
                    when (phase) {
                        3 -> if (isDark) Color(0xFF064E3B).copy(alpha = 0.50f) else Color(0xFFDCFCE7)
                        2 -> if (isDark) Color(0xFF0C4A6E).copy(alpha = 0.50f) else Color(0xFFE0F2FE)
                        else -> if (isDark) Color(0xFF78350F).copy(alpha = 0.45f) else Color(0xFFFEF3C7)
                    }
                )
                .border(
                    1.dp,
                    when (phase) {
                        3 -> AppTheme.AccentEmerald
                        2 -> AppTheme.ElectricBlueTop
                        else -> AppTheme.AccentAmber
                    },
                    RoundedCornerShape(14.dp)
                )
                .padding(horizontal = 14.dp, vertical = 7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = when (phase) {
                        1 -> strings.slide3Step1
                        2 -> strings.slide3Step2
                        else -> strings.slide3Step3
                    },
                    color = when (phase) {
                        3 -> AppTheme.AccentEmerald
                        2 -> AppTheme.ElectricBlueTop
                        else -> AppTheme.AccentAmber
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// =========================================================================
// ONBOARDING SLIDE 4: REALISTIC ON-DEVICE PRIVACY PIPELINE
// =========================================================================

@Composable
fun AnimatedPrivacyExplainer(modifier: Modifier = Modifier) {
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

                // Soft breathing emerald glow behind chip
                val chipPulse = (sin(pulse * 2f * PI.toFloat()) + 1f) * 0.5f
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFF10B981).copy(alpha = 0.14f + chipPulse * 0.14f), Color.Transparent),
                        center = Offset(chipX, cy),
                        radius = chipSize * 0.92f
                    ),
                    radius = chipSize * 0.92f,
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

                // 3. Vertical Hardware Firewall Barrier separating Device from Cloud
                drawLine(
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            AppTheme.AccentRose.copy(alpha = 0.65f),
                            AppTheme.AccentRose.copy(alpha = 0.65f),
                            Color.Transparent
                        ),
                        startY = h * 0.14f,
                        endY = h * 0.86f
                    ),
                    start = Offset(shieldX, h * 0.14f),
                    end = Offset(shieldX, h * 0.86f),
                    strokeWidth = 1.6.dp.toPx(),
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
