package com.namazcounter.ui

import kotlin.math.*

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.domain.CounterState
import com.namazcounter.domain.MatchStatus
import com.namazcounter.domain.Phase
import com.namazcounter.domain.Posture
import com.namazcounter.domain.SessionState

/**
 * Studio Spotlight Volumetric Background supporting both:
 * 1. Dark Mode: Atmospheric top-left daylight beam (#B9CADC) across deep obsidian & slate canvas,
 *    with bottom-right ambient bounce fill.
 * 2. Light Mode: Clean daylight studio canvas with soft volumetric lighting.
 */
@Composable
fun NeoTactileBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = AppTheme.isDark
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AppTheme.BackgroundDark)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            if (isDark) {
                // 1. Base Rich Velvet Nocturnal Canvas Gradient
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF060913), // Deepest celestial midnight
                            Color(0xFF0B1424), // Velvet midnight indigo
                            Color(0xFF03060C)  // Abyssal base
                        )
                    )
                )

                // 2. Floating 3D Celestial Spheres (Matching the user's reference mockup style in rich dark mode)
                // Orb 1: Large top-right celestial sapphire sphere
                val orb1Center = Offset(w * 0.78f, h * 0.12f)
                val orb1Radius = w * 0.44f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF38BDF8).copy(alpha = 0.75f),
                            Color(0xFF0284C7).copy(alpha = 0.58f),
                            Color(0xFF1E3A8A).copy(alpha = 0.42f),
                            Color(0xFF0A1633).copy(alpha = 0.20f),
                            Color.Transparent
                        ),
                        center = Offset(orb1Center.x - orb1Radius * 0.26f, orb1Center.y - orb1Radius * 0.26f),
                        radius = orb1Radius
                    ),
                    radius = orb1Radius,
                    center = orb1Center
                )

                // Orb 2: Mid-left celestial teal/ocean sphere (positioned directly behind the cards!)
                val orb2Center = Offset(w * 0.05f, h * 0.48f)
                val orb2Radius = w * 0.38f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF22D3EE).copy(alpha = 0.65f),
                            Color(0xFF0D9488).copy(alpha = 0.48f),
                            Color(0xFF0F2B48).copy(alpha = 0.35f),
                            Color(0xFF07182A).copy(alpha = 0.18f),
                            Color.Transparent
                        ),
                        center = Offset(orb2Center.x - orb2Radius * 0.24f, orb2Center.y - orb2Radius * 0.24f),
                        radius = orb2Radius
                    ),
                    radius = orb2Radius,
                    center = orb2Center
                )

                // Orb 3: Bottom-right royal indigo sphere (positioned behind bottom dock)
                val orb3Center = Offset(w * 0.88f, h * 0.86f)
                val orb3Radius = w * 0.40f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF818CF8).copy(alpha = 0.58f),
                            Color(0xFF4F46E5).copy(alpha = 0.42f),
                            Color(0xFF1E1B4B).copy(alpha = 0.28f),
                            Color(0xFF0A0F26).copy(alpha = 0.12f),
                            Color.Transparent
                        ),
                        center = Offset(orb3Center.x - orb3Radius * 0.24f, orb3Center.y - orb3Radius * 0.24f),
                        radius = orb3Radius
                    ),
                    radius = orb3Radius,
                    center = orb3Center
                )

                // 3. Ambient Floating Bokeh Micro-Bubbles (Translucent 3D depth)
                val bubbles = listOf(
                    Triple(0.18f, 0.22f, 16.dp),
                    Triple(0.86f, 0.38f, 22.dp),
                    Triple(0.32f, 0.74f, 18.dp),
                    Triple(0.70f, 0.60f, 14.dp)
                )
                for ((bx, by, br) in bubbles) {
                    val bCenter = Offset(w * bx, h * by)
                    val r = br.toPx()
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.30f),
                                Color(0xFF38BDF8).copy(alpha = 0.18f),
                                Color.Transparent
                            ),
                            center = Offset(bCenter.x - r * 0.3f, bCenter.y - r * 0.3f),
                            radius = r
                        ),
                        radius = r,
                        center = bCenter
                    )
                }

                // 4. Subtle Islamic Mihrab Pointed Arch Silhouette (Whisper-Light Sacred Geometry)
                val archWidth = w * 0.86f
                val left = (w - archWidth) / 2f
                val right = left + archWidth
                val apexY = h * 0.06f
                val springY = h * 0.26f
                val baseY = h * 0.65f

                val outerArch = Path().apply {
                    moveTo(left, baseY)
                    lineTo(left, springY)
                    // Traditional Islamic pointed ogee arch curves
                    cubicTo(
                        left, springY - h * 0.10f,
                        w * 0.38f, apexY + h * 0.02f,
                        w * 0.50f, apexY
                    )
                    cubicTo(
                        w * 0.62f, apexY + h * 0.02f,
                        right, springY - h * 0.10f,
                        right, springY
                    )
                    lineTo(right, baseY)
                }

                drawPath(
                    path = outerArch,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF38BDF8).copy(alpha = 0.10f),
                            Color(0xFF38BDF8).copy(alpha = 0.02f),
                            Color.Transparent
                        ),
                        startY = apexY,
                        endY = baseY
                    ),
                    style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
                )

                // Concentric inner echo arch (sublime architectural depth)
                val innerOffset = 18.dp.toPx()
                val innerArch = Path().apply {
                    moveTo(left + innerOffset, baseY)
                    lineTo(left + innerOffset, springY)
                    cubicTo(
                        left + innerOffset, springY - h * 0.09f,
                        w * 0.40f, apexY + innerOffset + h * 0.015f,
                        w * 0.50f, apexY + innerOffset
                    )
                    cubicTo(
                        w * 0.60f, apexY + innerOffset + h * 0.015f,
                        right - innerOffset, springY - h * 0.09f,
                        right - innerOffset, springY
                    )
                    lineTo(right - innerOffset, baseY)
                }

                drawPath(
                    path = innerArch,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF38BDF8).copy(alpha = 0.05f),
                            Color.Transparent
                        ),
                        startY = apexY + innerOffset,
                        endY = baseY
                    ),
                    style = Stroke(width = 0.8.dp.toPx())
                )

                // 5. Celestial Constellation Star Points ("Laylat al-Qadr")
                val starCoords = listOf(
                    Triple(0.10f, 0.05f, 1.2f),
                    Triple(0.24f, 0.04f, 1.8f),
                    Triple(0.38f, 0.08f, 1.0f),
                    Triple(0.64f, 0.05f, 1.6f),
                    Triple(0.76f, 0.07f, 1.2f),
                    Triple(0.90f, 0.04f, 2.0f),
                    Triple(0.16f, 0.13f, 1.4f),
                    Triple(0.84f, 0.14f, 1.1f),
                    Triple(0.06f, 0.19f, 1.5f),
                    Triple(0.94f, 0.20f, 1.3f),
                    Triple(0.22f, 0.24f, 1.0f),
                    Triple(0.78f, 0.25f, 1.7f),
                    Triple(0.14f, 0.34f, 1.2f),
                    Triple(0.86f, 0.35f, 1.4f),
                    Triple(0.08f, 0.44f, 1.0f),
                    Triple(0.92f, 0.46f, 1.5f),
                    Triple(0.30f, 0.38f, 1.2f),
                    Triple(0.70f, 0.40f, 1.1f),
                    Triple(0.50f, 0.025f, 2.2f),
                    Triple(0.35f, 0.16f, 1.4f),
                    Triple(0.65f, 0.17f, 1.3f),
                    Triple(0.48f, 0.28f, 1.0f),
                    Triple(0.53f, 0.33f, 1.1f)
                )

                for ((sx, sy, sz) in starCoords) {
                    val sc = Offset(w * sx, h * sy)
                    val r = sz.dp.toPx()
                    drawCircle(
                        color = Color(0xFF38BDF8).copy(alpha = 0.12f),
                        radius = r * 2.8f,
                        center = sc
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.45f),
                        radius = r,
                        center = sc
                    )
                }

                // 6. Perimeter Soft Radial Vignette
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0xFF03060C).copy(alpha = 0.40f)
                        ),
                        center = Offset(w * 0.50f, h * 0.50f),
                        radius = maxOf(w, h) * 0.75f
                    )
                )
            } else {
                // LIGHT MODE: Soft Ivory Daylight Sanctuary Canvas with 3D Spheres
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFFF0F9FF),
                            Color(0xFFE0F2FE),
                            Color(0xFFBAE6FD)
                        )
                    )
                )

                // Orb 1: Large top-right sphere
                val orb1Center = Offset(w * 0.74f, h * 0.12f)
                val orb1Radius = w * 0.44f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFBAE6FD),
                            Color(0xFF7DD3FC),
                            Color(0xFF38BDF8),
                            Color(0xFF0284C7)
                        ),
                        center = Offset(orb1Center.x - orb1Radius * 0.28f, orb1Center.y - orb1Radius * 0.28f),
                        radius = orb1Radius
                    ),
                    radius = orb1Radius,
                    center = orb1Center
                )

                // Orb 2: Mid-left sphere
                val orb2Center = Offset(w * 0.04f, h * 0.46f)
                val orb2Radius = w * 0.34f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFE0F2FE),
                            Color(0xFF7DD3FC),
                            Color(0xFF0284C7),
                            Color(0xFF0369A1)
                        ),
                        center = Offset(orb2Center.x - orb2Radius * 0.25f, orb2Center.y - orb2Radius * 0.25f),
                        radius = orb2Radius
                    ),
                    radius = orb2Radius,
                    center = orb2Center
                )

                // Orb 3: Bottom-right sphere
                val orb3Center = Offset(w * 0.90f, h * 0.84f)
                val orb3Radius = w * 0.38f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF99F6E4),
                            Color(0xFF2DD4BF),
                            Color(0xFF00ACC1),
                            Color(0xFF00838F)
                        ),
                        center = Offset(orb3Center.x - orb3Radius * 0.28f, orb3Center.y - orb3Radius * 0.28f),
                        radius = orb3Radius
                    ),
                    radius = orb3Radius,
                    center = orb3Center
                )

                // Soft Arch
                val archWidth = w * 0.86f
                val left = (w - archWidth) / 2f
                val right = left + archWidth
                val apexY = h * 0.06f
                val springY = h * 0.26f
                val baseY = h * 0.65f

                val outerArch = Path().apply {
                    moveTo(left, baseY)
                    lineTo(left, springY)
                    cubicTo(
                        left, springY - h * 0.10f,
                        w * 0.38f, apexY + h * 0.02f,
                        w * 0.50f, apexY
                    )
                    cubicTo(
                        w * 0.62f, apexY + h * 0.02f,
                        right, springY - h * 0.10f,
                        right, springY
                    )
                    lineTo(right, baseY)
                }

                drawPath(
                    path = outerArch,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF0284C7).copy(alpha = 0.08f),
                            Color.Transparent
                        ),
                        startY = apexY,
                        endY = baseY
                    ),
                    style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        content()
    }
}

/**
 * Frosted Ice Glass Slab Container.
 * Translucent frosted glass matching the reference design,
 * with crisp perimeter stroke, top specular sheen, and soft ambient drop shadow.
 */
@Composable
fun NeoGlassSlab(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(26.dp),
    backgroundColor: Color? = null,
    backgroundBrush: Brush? = null,
    hasNeonGlow: Boolean = true,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val clickMod = if (onClick != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick
        )
    } else Modifier

    val shadowColor = if (AppTheme.isDark) Color(0xFF000000) else Color(0xFF64748B)
    val shadowAlpha = if (AppTheme.isDark) 0.32f else 0.14f

    val effectiveBrush = backgroundBrush ?: if (backgroundColor == null) AppTheme.NeoGlassBackgroundBrush else null
    val bgModifier = if (effectiveBrush != null) {
        Modifier.background(effectiveBrush)
    } else {
        Modifier.background(backgroundColor ?: AppTheme.NeoGlassBackground)
    }

    Box(
        modifier = modifier
            .coloredShadow(
                color = shadowColor,
                alpha = shadowAlpha,
                borderRadius = 26.dp,
                shadowRadius = 18.dp,
                offsetY = 6.dp
            )
            .clip(shape)
            .then(bgModifier)
            .border(
                width = 1.2.dp,
                brush = AppTheme.GlassStroke,
                shape = shape
            )
            .then(clickMod)
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val topSheenPath = Path().apply {
                moveTo(24.dp.toPx(), 0f)
                lineTo(w - 24.dp.toPx(), 0f)
            }
            val sheenAlpha = if (AppTheme.isDark) 0.50f else 0.85f
            drawPath(
                path = topSheenPath,
                color = Color.White.copy(alpha = sheenAlpha),
                style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        content()
    }
}

/**
 * Radiant Cyan-to-Sky Gradient Pill Button or Frosted Inactive Pill.
 * Style faithfully matching the reference design.
 */
@Composable
fun NeoTactileButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isActive: Boolean = true,
    height: Dp = 50.dp,
    showArrow: Boolean = false,
    horizontalPadding: Dp = 16.dp,
    leadingIcon: (@Composable () -> Unit)? = null
) {
    if (isActive) {
        // Radiant Cyan-to-Sky Gradient Pill (Matching action buttons from reference design)
        Box(
            modifier = modifier
                .height(height)
                .coloredShadow(
                    color = AppTheme.ElectricBlueShadow,
                    alpha = if (AppTheme.isDark) 0.38f else 0.22f,
                    borderRadius = height / 2,
                    shadowRadius = 14.dp,
                    offsetY = 3.dp
                )
                .clip(RoundedCornerShape(height / 2))
                .background(AppTheme.ElectricBlueGradient)
                .border(
                    width = 1.2.dp,
                    color = Color.White.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(height / 2)
                )
                .clickable(onClick = onClick)
                .padding(horizontal = horizontalPadding),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (leadingIcon != null) {
                    leadingIcon()
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = text,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                    maxLines = 1,
                    softWrap = false
                )
                if (showArrow) {
                    Spacer(Modifier.width(8.dp))
                    ArrowForwardIcon(Modifier.size(16.dp), tint = Color.White)
                }
            }
        }
    } else {
        // Frosted Porcelain Inactive Pill
        Box(
            modifier = modifier
                .height(height)
                .clip(RoundedCornerShape(height / 2))
                .background(AppTheme.PillBackground)
                .border(1.2.dp, AppTheme.PillBorder, RoundedCornerShape(height / 2))
                .clickable(onClick = onClick)
                .padding(horizontal = horizontalPadding),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (leadingIcon != null) {
                    leadingIcon()
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = text,
                    color = AppTheme.TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.3.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * Concentric Glowing Cyan Ring / Arc with rotating & breathing animation.
 */
@Composable
fun NeoConcentricRing(
    modifier: Modifier = Modifier.size(54.dp),
    progress: Float = 0.75f,
    content: @Composable BoxScope.() -> Unit = {}
) {
    val infiniteTransition = rememberInfiniteTransition()
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(4000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize().rotate(rotation)) {
            val w = size.width
            val h = size.height
            val center = Offset(w / 2f, h / 2f)
            val outerRadius = w * 0.44f

            drawCircle(
                color = Color.White.copy(alpha = 0.35f),
                radius = outerRadius,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )

            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        Color(0xFF38BDF8).copy(alpha = 0.2f),
                        Color(0xFF0284C7),
                        Color.White
                    ),
                    center = center
                ),
                startAngle = -90f,
                sweepAngle = 260f * progress,
                useCenter = false,
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            )

            drawArc(
                color = Color(0xFF0284C7),
                startAngle = 45f,
                sweepAngle = 180f * progress,
                useCenter = false,
                style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        Box(content = content)
    }
}

/**
 * Segmented Tick Dial with pulsating state illumination.
 */
@Composable
fun NeoSegmentedDial(
    modifier: Modifier = Modifier.size(54.dp),
    activeTickCount: Int = 4,
    centerText: String = "4"
) {
    val infiniteTransition = rememberInfiniteTransition()
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.6f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        )
    )

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val center = Offset(w / 2f, h / 2f)
            val radius = w * 0.42f
            val tickLength = 5.dp.toPx()

            for (i in 0 until 12) {
                val angleRad = ((i * 30.0) - 90.0) * (kotlin.math.PI / 180.0)
                val isTickActive = i < activeTickCount
                val startX = center.x + (radius - tickLength) * cos(angleRad).toFloat()
                val startY = center.y + (radius - tickLength) * sin(angleRad).toFloat()
                val endX = center.x + radius * cos(angleRad).toFloat()
                val endY = center.y + radius * sin(angleRad).toFloat()

                drawLine(
                    color = if (isTickActive) AppTheme.NeonCyan.copy(alpha = pulseAlpha) else Color.White.copy(alpha = 0.40f),
                    start = Offset(startX, startY),
                    end = Offset(endX, endY),
                    strokeWidth = if (isTickActive) 2.5.dp.toPx() else 1.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        Text(
            text = centerText,
            color = AppTheme.NeonCyan,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * 3D Tactile Toggle Switch.
 */
@Composable
fun NeoTactileSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val knobOffset by animateDpAsState(
        targetValue = if (checked) 24.dp else 4.dp,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)
    )

    Box(
        modifier = modifier
            .size(width = 54.dp, height = 32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (checked) {
                    AppTheme.ElectricBlueGradient
                } else {
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.60f),
                            Color.White.copy(alpha = 0.40f)
                        )
                    )
                }
            )
            .border(1.dp, Color.White.copy(alpha = 0.80f), RoundedCornerShape(16.dp))
            .clickable { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .padding(start = knobOffset)
                .size(24.dp)
                .clip(CircleShape)
                .background(Color.White)
                .border(1.dp, Color.White.copy(alpha = 0.90f), CircleShape)
        )
    }
}

/**
 * Translucent Control Dock.
 */
@Composable
fun NeoDock(
    modifier: Modifier = Modifier,
    backgroundColor: Color = AppTheme.NeoDockBackground,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = modifier
            .coloredShadow(
                color = if (AppTheme.isDark) Color(0xFF000000) else Color(0xFF64748B),
                alpha = if (AppTheme.isDark) 0.35f else 0.14f,
                borderRadius = 26.dp,
                shadowRadius = 18.dp,
                offsetY = 6.dp
            )
            .clip(RoundedCornerShape(26.dp))
            .background(backgroundColor)
            .border(1.2.dp, AppTheme.GlassStroke, RoundedCornerShape(26.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        content = content
    )
}

/**
 * Raised Tactile Circular Button.
 */
@Composable
fun NeoTactileIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier.size(46.dp),
    isElectric: Boolean = false,
    content: @Composable () -> Unit
) {
    if (isElectric) {
        Box(
            modifier = modifier
                .coloredShadow(
                    color = AppTheme.ElectricBlueShadow,
                    alpha = 0.35f,
                    borderRadius = 23.dp,
                    shadowRadius = 8.dp,
                    offsetY = 2.dp
                )
                .clip(CircleShape)
                .background(AppTheme.ElectricBlueGradient)
                .border(1.2.dp, Color.White.copy(alpha = 0.65f), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    } else {
        Box(
            modifier = modifier
                .clip(CircleShape)
                .background(AppTheme.PillBackground)
                .border(1.2.dp, AppTheme.PillBorder, CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

/**
 * Minimalist dynamic vector skeleton avatar reflecting the worshipper's prayer posture.
 */
@Composable
fun PostureMiniAvatar(
    posture: Posture,
    modifier: Modifier = Modifier.size(36.dp),
    color: Color = AppTheme.NeonCyan
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val groundY = h * 0.88f
        val strokeW = 2.2.dp.toPx()

        when (posture) {
            Posture.QIYAM -> {
                drawCircle(color = color, radius = w * 0.12f, center = Offset(cx, h * 0.20f))
                drawLine(color = color, start = Offset(cx, h * 0.32f), end = Offset(cx, h * 0.60f), strokeWidth = strokeW, cap = StrokeCap.Round)
                drawLine(color = color.copy(alpha = 0.8f), start = Offset(cx - w * 0.16f, h * 0.44f), end = Offset(cx + w * 0.16f, h * 0.44f), strokeWidth = strokeW, cap = StrokeCap.Round)
                drawLine(color = color, start = Offset(cx, h * 0.60f), end = Offset(cx - w * 0.10f, groundY), strokeWidth = strokeW, cap = StrokeCap.Round)
                drawLine(color = color, start = Offset(cx, h * 0.60f), end = Offset(cx + w * 0.10f, groundY), strokeWidth = strokeW, cap = StrokeCap.Round)
            }
            Posture.RUKU -> {
                val hipX = cx + w * 0.15f
                val hipY = h * 0.55f
                val shoulderX = cx - w * 0.20f
                val shoulderY = h * 0.52f

                drawCircle(color = color, radius = w * 0.11f, center = Offset(shoulderX - w * 0.14f, shoulderY))
                drawLine(color = color, start = Offset(hipX, hipY), end = Offset(shoulderX, shoulderY), strokeWidth = strokeW, cap = StrokeCap.Round)
                drawLine(color = color.copy(alpha = 0.8f), start = Offset(shoulderX, shoulderY), end = Offset(hipX - w * 0.10f, groundY * 0.85f), strokeWidth = strokeW, cap = StrokeCap.Round)
                drawLine(color = color, start = Offset(hipX, hipY), end = Offset(hipX, groundY), strokeWidth = strokeW, cap = StrokeCap.Round)
            }
            Posture.SAJDA -> {
                val headX = cx - w * 0.28f
                drawCircle(color = color, radius = w * 0.10f, center = Offset(headX, groundY - w * 0.10f))
                val hipX = cx + w * 0.18f
                val hipY = groundY - h * 0.35f
                drawLine(color = color, start = Offset(hipX, hipY), end = Offset(headX + w * 0.12f, groundY - w * 0.08f), strokeWidth = strokeW, cap = StrokeCap.Round)
                drawLine(color = color.copy(alpha = 0.8f), start = Offset(cx - w * 0.06f, groundY - h * 0.20f), end = Offset(cx - w * 0.14f, groundY), strokeWidth = strokeW, cap = StrokeCap.Round)
                drawLine(color = color, start = Offset(hipX, hipY), end = Offset(hipX + w * 0.12f, groundY), strokeWidth = strokeW, cap = StrokeCap.Round)
            }
            Posture.JALSA, Posture.UNKNOWN -> {
                val hipX = cx
                val hipY = groundY - h * 0.30f
                drawCircle(color = color, radius = w * 0.11f, center = Offset(cx, hipY - h * 0.30f))
                drawLine(color = color, start = Offset(cx, hipY - h * 0.18f), end = Offset(hipX, hipY), strokeWidth = strokeW, cap = StrokeCap.Round)
                drawLine(color = color.copy(alpha = 0.8f), start = Offset(cx, hipY - h * 0.10f), end = Offset(cx - w * 0.18f, groundY), strokeWidth = strokeW, cap = StrokeCap.Round)
                drawLine(color = color, start = Offset(hipX, hipY), end = Offset(cx - w * 0.20f, groundY), strokeWidth = strokeW, cap = StrokeCap.Round)
            }
        }
    }
}

// =========================================================================
// 10X BETTER CONCEPTUAL ANIMATIONS (Cinematic, Realistic, Visually Stunning)
// =========================================================================

/**
 * Animated Explainer 1: "Did You Miss Your Rakat? / Doubt Resolution".
 * 10X Redesign:
 * - Architectural Mihrab prayer sanctuary with illuminated perspective carpet.
 * - Realistic anatomical worshipper cycling smoothly through postures with natural robe drape.
 * - Floating 3D crystal rakat spheres HUD (Spheres 1, 2, 3, 4).
 * - Animated doubt pulse ("Was that Rakat 2 or 3?") transitioning into instant AI certainty ("Verified: Exactly 2 Rakats ✓").
 */
@Composable
fun AnimatedRakatExplainer(modifier: Modifier = Modifier) {
    val strings = LocalAppStrings.current
    val transition = rememberInfiniteTransition()
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

    val isDoubt = progress in 0.58f..0.78f
    val isVerified = progress >= 0.78f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (AppTheme.isDark) Color.White.copy(alpha = 0.04f) else Color.White.copy(alpha = 0.25f))
            .border(1.dp, if (AppTheme.isDark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.60f), RoundedCornerShape(22.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp),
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
                                    i == 2 -> AppTheme.ElectricBlueGradient
                                    else -> Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.50f)))
                                }
                            )
                            .border(1.dp, Color.White.copy(alpha = 0.90f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (i == 1 || (i == 2 && isVerified)) "✓" else "$i",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (sphereActive) Color.White else AppTheme.TextSlate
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
                    color = if (isVerified) AppTheme.AccentEmerald else if (isDoubt) AppTheme.AccentAmber else Color(0xFF0284C7)
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height

                val matLeft = w * 0.16f
                val matRight = w * 0.84f
                val matTop = h * 0.50f
                val matBottom = h * 0.96f

                val matPath = Path().apply {
                    moveTo(matLeft + 24.dp.toPx(), matTop)
                    lineTo(matRight - 24.dp.toPx(), matTop)
                    lineTo(matRight, matBottom)
                    lineTo(matLeft, matBottom)
                    close()
                }
                drawPath(
                    path = matPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF38BDF8).copy(alpha = 0.40f),
                            Color(0xFF0284C7).copy(alpha = 0.60f)
                        ),
                        startY = matTop,
                        endY = matBottom
                    )
                )
                drawPath(
                    path = matPath,
                    color = Color.White.copy(alpha = 0.90f),
                    style = Stroke(width = 1.8.dp.toPx())
                )

                // Mihrab Arch
                val archCenterX = w * 0.5f
                val archTop = matTop + 4.dp.toPx()
                val archPath = Path().apply {
                    moveTo(archCenterX - 22.dp.toPx(), matTop + 24.dp.toPx())
                    lineTo(archCenterX - 22.dp.toPx(), archTop + 10.dp.toPx())
                    cubicTo(
                        archCenterX - 22.dp.toPx(), archTop,
                        archCenterX + 22.dp.toPx(), archTop,
                        archCenterX + 22.dp.toPx(), archTop + 10.dp.toPx()
                    )
                    lineTo(archCenterX + 22.dp.toPx(), matTop + 24.dp.toPx())
                }
                drawPath(
                    path = archPath,
                    color = Color.White.copy(alpha = 0.80f),
                    style = Stroke(width = 1.5.dp.toPx())
                )

                val postureCycle = (progress * 3.5f) % 1f
                val figX = w * 0.5f
                val figY = matBottom - 10.dp.toPx()

                val silColor = when {
                    isVerified -> Color(0xFF059669)
                    isDoubt -> Color(0xFFD97706)
                    else -> Color(0xFF0284C7)
                }

                when {
                    postureCycle < 0.38f -> {
                        // Qiyam
                        val headY = figY - 52.dp.toPx()
                        drawCircle(color = silColor, radius = 7.dp.toPx(), center = Offset(figX, headY))
                        val robePath = Path().apply {
                            moveTo(figX - 7.dp.toPx(), headY + 8.dp.toPx())
                            lineTo(figX + 7.dp.toPx(), headY + 8.dp.toPx())
                            lineTo(figX + 11.dp.toPx(), figY)
                            lineTo(figX - 11.dp.toPx(), figY)
                            close()
                        }
                        drawPath(path = robePath, color = silColor)
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(figX - 8.dp.toPx(), headY + 18.dp.toPx()),
                            size = Size(16.dp.toPx(), 4.5.dp.toPx()),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        )
                    }
                    postureCycle in 0.38f..0.68f -> {
                        // Ruku
                        val hipY = figY - 26.dp.toPx()
                        val torsoEndX = figX - 28.dp.toPx()
                        drawCircle(color = silColor, radius = 6.5.dp.toPx(), center = Offset(torsoEndX - 6.dp.toPx(), hipY))
                        drawLine(color = silColor, start = Offset(figX, hipY), end = Offset(torsoEndX, hipY), strokeWidth = 6.dp.toPx(), cap = StrokeCap.Round)
                        drawLine(color = silColor, start = Offset(figX, hipY), end = Offset(figX, figY), strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
                        drawLine(color = Color.White, start = Offset(torsoEndX + 4.dp.toPx(), hipY), end = Offset(figX - 4.dp.toPx(), figY - 6.dp.toPx()), strokeWidth = 2.8.dp.toPx(), cap = StrokeCap.Round)
                    }
                    else -> {
                        // Sajda
                        val headX = figX - 24.dp.toPx()
                        val headY = figY - 6.dp.toPx()
                        drawCircle(color = silColor, radius = 6.dp.toPx(), center = Offset(headX, headY))
                        val bodyPath = Path().apply {
                            moveTo(figX + 18.dp.toPx(), figY)
                            lineTo(figX + 11.dp.toPx(), figY - 20.dp.toPx())
                            lineTo(headX + 10.dp.toPx(), figY - 6.dp.toPx())
                            lineTo(headX, headY)
                            lineTo(headX + 4.dp.toPx(), figY)
                            close()
                        }
                        drawPath(path = bodyPath, color = silColor)
                    }
                }

                if (isDoubt) {
                    val doubtPulse = (sin(progress * 30f) + 1f) / 2f
                    drawCircle(
                        color = Color(0xFFF59E0B).copy(alpha = 0.40f * doubtPulse),
                        radius = 28.dp.toPx(),
                        center = Offset(figX, figY - 36.dp.toPx()),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }

                if (isVerified) {
                    drawCircle(
                        color = Color(0xFF10B981).copy(alpha = 0.50f),
                        radius = 38.dp.toPx(),
                        center = Offset(figX, figY - 26.dp.toPx()),
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }

                for (i in 0..5) {
                    val sparkProgress = ((progress * 2.5f + i * 0.18f) % 1f)
                    val px = w * (0.22f + (i * 0.11f))
                    val py = (matBottom - 10.dp.toPx()) - sparkProgress * (h * 0.65f)
                    drawCircle(
                        color = Color.White.copy(alpha = (1f - sparkProgress) * 0.75f),
                        radius = 2.2.dp.toPx(),
                        center = Offset(px, py)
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
                if (isVerified) {
                    Text(
                        text = strings.slide1VerifiedBadge,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.AccentEmerald
                    )
                } else if (isDoubt) {
                    Text(
                        text = strings.slide1DoubtBadge,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.AccentAmber
                    )
                } else {
                    Text(
                        text = strings.slide1TrackingBadge,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AppTheme.TextDark
                    )
                }
            }
        }
    }
}

/**
 * Animated Explainer 2: "Did You Miss Anything? (Realistic Posture & Omission Tracking)".
 * 10X Redesign directly answering: "2nd page is nice but animation is very bad, improve it and make more realistic".
 * - Authentic, lifelike Islamic prayer postures (natural human anatomical contours, connected neck/head, realistic robe flow).
 * - Biomechanical angular callouts (180° vertical spine, 90° flat back, 7 ground contact points).
 * - Real-time MediaPipe AI keypoints and laser scanner.
 * - Skipped Ruku omission event triggering Sujud Sahw alert.
 */
@Composable
fun AnimatedPostureExplainer(modifier: Modifier = Modifier) {
    val strings = LocalAppStrings.current
    val transition = rememberInfiniteTransition()
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

    val isAlert = progress >= 0.72f
    val currentPosture = when {
        progress < 0.24f -> Posture.QIYAM
        progress in 0.24f..0.48f -> Posture.RUKU
        progress in 0.48f..0.72f -> Posture.SAJDA
        else -> Posture.SAJDA
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (AppTheme.isDark) Color.White.copy(alpha = 0.04f) else Color.White.copy(alpha = 0.25f))
            .border(1.dp, if (AppTheme.isDark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.60f), RoundedCornerShape(22.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // High-Tech Posture Rail Stations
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
                        active -> Color(0xFF0284C7)
                        else -> Color.White.copy(alpha = 0.60f)
                    }
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                            .border(1.5.dp, Color.White, CircleShape)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = label,
                        fontSize = 11.5.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = when {
                            active && isAlert -> AppTheme.AccentRose
                            active -> AppTheme.TextDark
                            else -> AppTheme.TextSlate
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // High-Fidelity Anatomical Canvas with MediaPipe Skeletal Tracking Keypoints
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(130.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val groundY = h * 0.90f
                val centerX = w * 0.50f

                // Prayer floor
                drawLine(
                    color = Color.White.copy(alpha = 0.85f),
                    start = Offset(centerX - 95.dp.toPx(), groundY),
                    end = Offset(centerX + 95.dp.toPx(), groundY),
                    strokeWidth = 2.2.dp.toPx()
                )

                // Laser scan line sweeping vertically
                val scanLineY = groundY - (sin(progress * 12f) + 1f) / 2f * (h * 0.80f)
                val scanColor = if (isAlert) AppTheme.AccentRose else Color(0xFF0284C7)
                drawLine(
                    color = scanColor.copy(alpha = 0.55f),
                    start = Offset(centerX - 85.dp.toPx(), scanLineY),
                    end = Offset(centerX + 85.dp.toPx(), scanLineY),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )

                val boneColor = if (isAlert) AppTheme.AccentRose else Color(0xFF0284C7)
                val jointColor = Color.White

                when {
                    progress < 0.24f || (progress >= 0.72f && progress < 0.80f) -> {
                        // 1. QIYAM: Realistic standing worshipper with natural anatomical silhouette
                        val ankleY = groundY - 4.dp.toPx()
                        val kneeY = groundY - 32.dp.toPx()
                        val hipY = groundY - 60.dp.toPx()
                        val shoulderY = groundY - 90.dp.toPx()
                        val headY = groundY - 104.dp.toPx()

                        // Natural curved robe silhouette
                        val silPath = Path().apply {
                            moveTo(centerX - 9.dp.toPx(), shoulderY)
                            cubicTo(centerX - 12.dp.toPx(), hipY, centerX - 14.dp.toPx(), kneeY, centerX - 11.dp.toPx(), groundY)
                            lineTo(centerX + 11.dp.toPx(), groundY)
                            cubicTo(centerX + 14.dp.toPx(), kneeY, centerX + 12.dp.toPx(), hipY, centerX + 9.dp.toPx(), shoulderY)
                            close()
                        }
                        drawPath(silPath, brush = Brush.verticalGradient(listOf(boneColor.copy(alpha = 0.35f), boneColor.copy(alpha = 0.55f)), startY = shoulderY, endY = groundY))

                        // Head with neck
                        drawCircle(color = boneColor, radius = 7.dp.toPx(), center = Offset(centerX, headY))
                        drawLine(color = boneColor, start = Offset(centerX, headY + 7.dp.toPx()), end = Offset(centerX, shoulderY), strokeWidth = 3.dp.toPx())

                        // Skeletal bones & folded arms
                        drawLine(color = boneColor, start = Offset(centerX, shoulderY), end = Offset(centerX, hipY), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                        // Hands folded at chest
                        drawLine(color = Color.White, start = Offset(centerX - 12.dp.toPx(), shoulderY + 16.dp.toPx()), end = Offset(centerX + 8.dp.toPx(), shoulderY + 16.dp.toPx()), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)

                        // Legs
                        drawLine(color = boneColor, start = Offset(centerX - 5.dp.toPx(), hipY), end = Offset(centerX - 5.dp.toPx(), ankleY), strokeWidth = 2.8.dp.toPx(), cap = StrokeCap.Round)
                        drawLine(color = boneColor, start = Offset(centerX + 5.dp.toPx(), hipY), end = Offset(centerX + 5.dp.toPx(), ankleY), strokeWidth = 2.8.dp.toPx(), cap = StrokeCap.Round)

                        // Keypoints
                        listOf(
                            Offset(centerX, shoulderY),
                            Offset(centerX, hipY),
                            Offset(centerX - 5.dp.toPx(), kneeY),
                            Offset(centerX + 5.dp.toPx(), kneeY),
                            Offset(centerX - 5.dp.toPx(), ankleY),
                            Offset(centerX + 5.dp.toPx(), ankleY)
                        ).forEach { pt ->
                            drawCircle(color = boneColor, radius = 4.dp.toPx(), center = pt)
                            drawCircle(color = jointColor, radius = 2.5.dp.toPx(), center = pt)
                        }
                    }
                    progress in 0.24f..0.48f -> {
                        // 2. RUKU: Realistic 90° bowing with flat back and hands on knees
                        val ankleY = groundY - 4.dp.toPx()
                        val kneeY = groundY - 30.dp.toPx()
                        val hipX = centerX + 18.dp.toPx()
                        val hipY = groundY - 58.dp.toPx()
                        val shoulderX = centerX - 26.dp.toPx()
                        val shoulderY = hipY
                        val headX = shoulderX - 16.dp.toPx()
                        val headY = shoulderY

                        // Realistic bowing body silhouette
                        val rukuBody = Path().apply {
                            moveTo(hipX + 8.dp.toPx(), hipY)
                            lineTo(shoulderX - 4.dp.toPx(), shoulderY - 8.dp.toPx())
                            lineTo(headX - 6.dp.toPx(), headY)
                            lineTo(shoulderX - 4.dp.toPx(), shoulderY + 8.dp.toPx())
                            lineTo(centerX + 4.dp.toPx(), kneeY)
                            lineTo(hipX + 8.dp.toPx(), groundY)
                            close()
                        }
                        drawPath(rukuBody, brush = Brush.horizontalGradient(listOf(boneColor.copy(alpha = 0.50f), boneColor.copy(alpha = 0.30f)), startX = headX, endX = hipX))

                        // Head connected to spine
                        drawCircle(color = boneColor, radius = 6.5.dp.toPx(), center = Offset(headX, headY))
                        drawLine(color = boneColor, start = Offset(headX + 6.5.dp.toPx(), headY), end = Offset(shoulderX, shoulderY), strokeWidth = 3.dp.toPx())

                        // 90° Spine & Legs
                        drawLine(color = boneColor, start = Offset(hipX, hipY), end = Offset(shoulderX, shoulderY), strokeWidth = 3.5.dp.toPx(), cap = StrokeCap.Round)
                        drawLine(color = boneColor, start = Offset(hipX, hipY), end = Offset(centerX + 5.dp.toPx(), kneeY), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                        drawLine(color = boneColor, start = Offset(centerX + 5.dp.toPx(), kneeY), end = Offset(centerX + 3.dp.toPx(), ankleY), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)

                        // Arms extending from shoulders directly to rest on knees
                        drawLine(color = Color.White, start = Offset(shoulderX, shoulderY), end = Offset(centerX + 4.dp.toPx(), kneeY), strokeWidth = 2.8.dp.toPx(), cap = StrokeCap.Round)

                        listOf(
                            Offset(hipX, hipY),
                            Offset(shoulderX, shoulderY),
                            Offset(centerX + 4.dp.toPx(), kneeY),
                            Offset(centerX + 3.dp.toPx(), ankleY)
                        ).forEach { pt ->
                            drawCircle(color = boneColor, radius = 4.dp.toPx(), center = pt)
                            drawCircle(color = jointColor, radius = 2.5.dp.toPx(), center = pt)
                        }
                    }
                    else -> {
                        // 3. SAJDA: Realistic ground prostration (forehead, palms, knees, toes)
                        val feetX = centerX + 36.dp.toPx()
                        val feetY = groundY - 4.dp.toPx()
                        val kneeX = centerX + 12.dp.toPx()
                        val kneeY = groundY - 4.dp.toPx()
                        val hipX = centerX + 20.dp.toPx()
                        val hipY = groundY - 28.dp.toPx()
                        val shoulderX = centerX - 20.dp.toPx()
                        val shoulderY = groundY - 16.dp.toPx()
                        val headX = centerX - 38.dp.toPx()
                        val headY = groundY - 8.dp.toPx()

                        // Realistic prostration silhouette
                        val sajdaSilhouette = Path().apply {
                            moveTo(feetX, feetY)
                            lineTo(hipX + 6.dp.toPx(), hipY - 6.dp.toPx())
                            cubicTo(hipX, hipY - 8.dp.toPx(), shoulderX + 4.dp.toPx(), shoulderY - 4.dp.toPx(), shoulderX, shoulderY)
                            lineTo(headX, headY)
                            lineTo(headX + 8.dp.toPx(), groundY)
                            lineTo(kneeX, kneeY)
                            close()
                        }
                        drawPath(sajdaSilhouette, brush = Brush.verticalGradient(listOf(boneColor.copy(alpha = 0.50f), boneColor.copy(alpha = 0.30f)), startY = hipY - 8.dp.toPx(), endY = groundY))

                        // Head touching ground
                        drawCircle(color = boneColor, radius = 6.dp.toPx(), center = Offset(headX, headY))
                        // Spine arching down
                        drawLine(color = boneColor, start = Offset(hipX, hipY), end = Offset(shoulderX, shoulderY), strokeWidth = 3.5.dp.toPx(), cap = StrokeCap.Round)
                        // Hands flat on ground
                        drawLine(color = Color.White, start = Offset(shoulderX, shoulderY), end = Offset(centerX - 26.dp.toPx(), groundY - 2.dp.toPx()), strokeWidth = 2.8.dp.toPx(), cap = StrokeCap.Round)
                        // Folded legs
                        drawLine(color = boneColor, start = Offset(hipX, hipY), end = Offset(kneeX, kneeY), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                        drawLine(color = boneColor, start = Offset(kneeX, kneeY), end = Offset(feetX, feetY), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)

                        listOf(
                            Offset(headX, headY),
                            Offset(shoulderX, shoulderY),
                            Offset(hipX, hipY),
                            Offset(kneeX, kneeY),
                            Offset(feetX, feetY)
                        ).forEach { pt ->
                            drawCircle(color = boneColor, radius = 4.dp.toPx(), center = pt)
                            drawCircle(color = jointColor, radius = 2.5.dp.toPx(), center = pt)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (isAlert) (if (AppTheme.isDark) Color(0xFF7F1D1D).copy(alpha = 0.50f) else Color(0xFFFEE2E2)) else AppTheme.PillBackground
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
                if (isAlert) {
                    Text(
                        text = strings.slide2AlertBadge,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.AccentRose
                    )
                } else {
                    Text(
                        text = when (currentPosture) {
                            Posture.QIYAM -> strings.slide2QiyamAlign
                            Posture.RUKU -> strings.slide2RukuDetected
                            Posture.SAJDA -> strings.slide2SajdaDetected
                            else -> strings.slide2QiyamAlign
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextDark
                    )
                }
            }
        }
    }
}

/**
 * Animated Explainer 3: "Place Phone in Corner & Step onto Mussalla".
 * Visualizes the complete hands-free setup:
 * 1. Keeping phone in the corner and starting Namaz Counter app.
 * 2. Walking back onto the mussalla (prayer mat).
 * 3. Smart camera focusing on ~1.5m area around the person for accurate, distraction-free tracking.
 */
@Composable
fun AnimatedAutoZoomExplainer(modifier: Modifier = Modifier) {
    val strings = LocalAppStrings.current
    val transition = rememberInfiniteTransition()
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

    // Three narrative phases:
    // Phase 1 (0.00..0.30): Person placing phone in corner & starting app
    // Phase 2 (0.30..0.65): Walking back onto mussalla
    // Phase 3 (0.65..1.00): In Qiyam on mussalla, camera locks ~1.5m focus
    val phase = when {
        progress < 0.30f -> 1
        progress < 0.65f -> 2
        else -> 3
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (AppTheme.isDark) Color.White.copy(alpha = 0.04f) else Color.White.copy(alpha = 0.25f))
            .border(1.dp, if (AppTheme.isDark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.60f), RoundedCornerShape(22.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val groundY = h * 0.84f

                // Isometric floor perspective lines
                drawLine(
                    color = Color.White.copy(alpha = 0.40f),
                    start = Offset(w * 0.04f, groundY),
                    end = Offset(w * 0.96f, groundY),
                    strokeWidth = 1.5.dp.toPx()
                )
                drawLine(
                    color = Color.White.copy(alpha = 0.15f),
                    start = Offset(w * 0.04f, groundY + 8.dp.toPx()),
                    end = Offset(w * 0.96f, groundY + 8.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )

                // ---------------------------------------------------------
                // 1. Corner Phone Stand (Left)
                // ---------------------------------------------------------
                val phoneX = w * 0.12f
                val phoneY = groundY - 26.dp.toPx()

                // Corner wall guide line
                drawLine(
                    color = Color.White.copy(alpha = 0.25f),
                    start = Offset(phoneX - 14.dp.toPx(), groundY - 50.dp.toPx()),
                    end = Offset(phoneX - 14.dp.toPx(), groundY + 8.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx()
                )

                // Phone Stand Leg
                drawLine(
                    color = Color.White.copy(alpha = 0.60f),
                    start = Offset(phoneX, phoneY + 16.dp.toPx()),
                    end = Offset(phoneX, groundY),
                    strokeWidth = 2.dp.toPx()
                )

                // Phone Body (Angled in corner)
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(phoneX - 8.dp.toPx(), phoneY - 18.dp.toPx()),
                    size = Size(16.dp.toPx(), 34.dp.toPx()),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    style = Stroke(width = 1.8.dp.toPx())
                )

                // Glowing Phone Screen: Namaz Counter App UI
                val screenColor = if (phase >= 1) Color(0xFF0284C7) else Color(0xFF334155)
                drawRoundRect(
                    color = screenColor.copy(alpha = if (phase >= 1) 0.85f else 0.40f),
                    topLeft = Offset(phoneX - 6.dp.toPx(), phoneY - 15.dp.toPx()),
                    size = Size(12.dp.toPx(), 28.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )
                // Mini "ن" or glowing rakat badge on screen
                drawCircle(
                    color = Color.White,
                    radius = 2.dp.toPx(),
                    center = Offset(phoneX, phoneY - 4.dp.toPx())
                )

                // Camera Lens Dot emitting light
                val lensX = phoneX + 8.dp.toPx()
                val lensY = phoneY - 8.dp.toPx()
                drawCircle(color = AppTheme.ElectricBlueTop, radius = 2.5.dp.toPx(), center = Offset(lensX, lensY))

                // Phase 1 Tap / Activation Pulse
                if (phase == 1) {
                    val tapProgress = (progress / 0.30f).coerceIn(0f, 1f)
                    val tapRadius = (4.dp.toPx() + tapProgress * 14.dp.toPx())
                    drawCircle(
                        color = AppTheme.ElectricBlueTop.copy(alpha = (1f - tapProgress) * 0.8f),
                        radius = tapRadius,
                        center = Offset(phoneX, phoneY),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }

                // ---------------------------------------------------------
                // 2. Mussalla (Prayer Rug) on the Right
                // ---------------------------------------------------------
                val mussallaX = w * 0.76f
                val rugWidth = 54.dp.toPx()
                val rugHeight = 16.dp.toPx()
                val rugLeft = mussallaX - rugWidth / 2
                val rugTop = groundY - 6.dp.toPx()

                // Rug Base
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color(0xFF0F766E).copy(alpha = 0.80f), Color(0xFF0369A1).copy(alpha = 0.80f))
                    ),
                    topLeft = Offset(rugLeft, rugTop),
                    size = Size(rugWidth, rugHeight),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
                // Rug Border & Fringe Tassels
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.60f),
                    topLeft = Offset(rugLeft, rugTop),
                    size = Size(rugWidth, rugHeight),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    style = Stroke(width = 1.2.dp.toPx())
                )
                // Mihrab Arch on Mussalla pointing toward Qibla
                val archPath = Path().apply {
                    moveTo(rugLeft + 8.dp.toPx(), rugTop + rugHeight / 2)
                    lineTo(rugLeft + 16.dp.toPx(), rugTop + 2.dp.toPx())
                    lineTo(rugLeft + 24.dp.toPx(), rugTop + rugHeight / 2)
                }
                drawPath(archPath, color = Color.White.copy(alpha = 0.70f), style = Stroke(width = 1.dp.toPx()))

                // Fringe tassels on rug ends
                drawLine(
                    color = AppTheme.AccentAmber.copy(alpha = 0.80f),
                    start = Offset(rugLeft - 3.dp.toPx(), rugTop + 2.dp.toPx()),
                    end = Offset(rugLeft - 3.dp.toPx(), rugTop + rugHeight - 2.dp.toPx()),
                    strokeWidth = 2.dp.toPx()
                )
                drawLine(
                    color = AppTheme.AccentAmber.copy(alpha = 0.80f),
                    start = Offset(rugLeft + rugWidth + 3.dp.toPx(), rugTop + 2.dp.toPx()),
                    end = Offset(rugLeft + rugWidth + 3.dp.toPx(), rugTop + rugHeight - 2.dp.toPx()),
                    strokeWidth = 2.dp.toPx()
                )

                // ---------------------------------------------------------
                // 3. Ground Distance Tape: "◄-- 1.5m – 2m to Mussalla --►"
                // ---------------------------------------------------------
                val tapeStartX = phoneX + 16.dp.toPx()
                val tapeEndX = rugLeft - 6.dp.toPx()
                drawLine(
                    color = Color.White.copy(alpha = 0.45f),
                    start = Offset(tapeStartX, groundY + 12.dp.toPx()),
                    end = Offset(tapeEndX, groundY + 12.dp.toPx()),
                    strokeWidth = 1.2.dp.toPx()
                )

                // ---------------------------------------------------------
                // 4. Person Figure & Animated Movement
                // ---------------------------------------------------------
                val personX: Float
                val headBob: Float
                when (phase) {
                    1 -> {
                        // At corner phone stand, leaning in slightly
                        personX = phoneX + 22.dp.toPx()
                        headBob = 0f
                    }
                    2 -> {
                        // Walking back from corner towards mussalla
                        val walkFrac = ((progress - 0.30f) / 0.35f).coerceIn(0f, 1f)
                        personX = (phoneX + 22.dp.toPx()) + walkFrac * (mussallaX - (phoneX + 22.dp.toPx()))
                        headBob = kotlin.math.abs(kotlin.math.sin(walkFrac * kotlin.math.PI * 6)).toFloat() * 3.dp.toPx()

                        // Illuminated footsteps along the path
                        val footstepX1 = phoneX + 40.dp.toPx()
                        val footstepX2 = phoneX + 80.dp.toPx()
                        val footstepX3 = phoneX + 120.dp.toPx()
                        if (personX > footstepX1) {
                            drawCircle(color = AppTheme.ElectricBlueTop.copy(alpha = 0.5f), radius = 2.dp.toPx(), center = Offset(footstepX1, groundY + 3.dp.toPx()))
                        }
                        if (personX > footstepX2) {
                            drawCircle(color = AppTheme.ElectricBlueTop.copy(alpha = 0.5f), radius = 2.dp.toPx(), center = Offset(footstepX2, groundY + 3.dp.toPx()))
                        }
                        if (personX > footstepX3) {
                            drawCircle(color = AppTheme.ElectricBlueTop.copy(alpha = 0.5f), radius = 2.dp.toPx(), center = Offset(footstepX3, groundY + 3.dp.toPx()))
                        }
                    }
                    else -> {
                        // Stationary on mussalla facing Qibla in peaceful Qiyam
                        personX = mussallaX
                        headBob = 0f
                    }
                }

                val figColor = if (phase == 3) Color(0xFF0284C7) else (if (phase == 2) Color(0xFF38BDF8) else AppTheme.AccentAmber)
                val headCenterY = groundY - 56.dp.toPx() + headBob

                // Head
                drawCircle(color = figColor, radius = 6.dp.toPx(), center = Offset(personX, headCenterY))

                // Robe / Body Silhouette
                val robePath = Path().apply {
                    moveTo(personX - 6.dp.toPx(), headCenterY + 7.dp.toPx())
                    lineTo(personX + 6.dp.toPx(), headCenterY + 7.dp.toPx())
                    lineTo(personX + 9.dp.toPx(), groundY - 2.dp.toPx())
                    lineTo(personX - 9.dp.toPx(), groundY - 2.dp.toPx())
                    close()
                }
                drawPath(robePath, color = figColor)

                // Hands gesture:
                // Phase 1: reaching to phone
                // Phase 2: walking side swing
                // Phase 3: folded in Qiyam (takbir / chest)
                if (phase == 1) {
                    drawLine(
                        color = figColor,
                        start = Offset(personX - 4.dp.toPx(), headCenterY + 16.dp.toPx()),
                        end = Offset(phoneX + 8.dp.toPx(), phoneY),
                        strokeWidth = 2.dp.toPx()
                    )
                } else if (phase == 3) {
                    // Hands folded peacefully across torso in Qiyam
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.85f),
                        topLeft = Offset(personX - 5.dp.toPx(), headCenterY + 16.dp.toPx()),
                        size = Size(10.dp.toPx(), 4.dp.toPx()),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                    )
                }

                // ---------------------------------------------------------
                // 5. Phase 3: Focused Camera Beam on ~1.5m Mussalla Area
                // ---------------------------------------------------------
                if (phase == 3) {
                    // Camera beam focuses strictly on 1.5m area around worshipper on mussalla
                    val beamTopY = headCenterY - 14.dp.toPx()
                    val beamBottomY = groundY + 4.dp.toPx()
                    val fovPath = Path().apply {
                        moveTo(lensX, lensY)
                        lineTo(mussallaX + 26.dp.toPx(), beamTopY)
                        lineTo(mussallaX + 26.dp.toPx(), beamBottomY)
                        lineTo(mussallaX - 26.dp.toPx(), beamBottomY)
                        lineTo(mussallaX - 26.dp.toPx(), beamTopY)
                        close()
                    }
                    drawPath(
                        path = fovPath,
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xFF0284C7).copy(alpha = 0.28f),
                                Color(0xFF0284C7).copy(alpha = 0.08f),
                                Color.Transparent
                            ),
                            startX = lensX,
                            endX = mussallaX + 30.dp.toPx()
                        )
                    )

                    // 1.5m Focus Reticle Bracket around the worshipper
                    drawRoundRect(
                        color = AppTheme.ElectricBlueTop,
                        topLeft = Offset(mussallaX - 20.dp.toPx(), headCenterY - 10.dp.toPx()),
                        size = Size(40.dp.toPx(), 70.dp.toPx()),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                        style = Stroke(width = 1.8.dp.toPx())
                    )

                    // Corner bracket accents
                    val bracketLen = 6.dp.toPx()
                    // Top-Left corner
                    drawLine(AppTheme.AccentEmerald, Offset(mussallaX - 20.dp.toPx(), headCenterY - 10.dp.toPx()), Offset(mussallaX - 20.dp.toPx() + bracketLen, headCenterY - 10.dp.toPx()), 2.5.dp.toPx())
                    drawLine(AppTheme.AccentEmerald, Offset(mussallaX - 20.dp.toPx(), headCenterY - 10.dp.toPx()), Offset(mussallaX - 20.dp.toPx(), headCenterY - 10.dp.toPx() + bracketLen), 2.5.dp.toPx())
                    // Top-Right corner
                    drawLine(AppTheme.AccentEmerald, Offset(mussallaX + 20.dp.toPx(), headCenterY - 10.dp.toPx()), Offset(mussallaX + 20.dp.toPx() - bracketLen, headCenterY - 10.dp.toPx()), 2.5.dp.toPx())
                    drawLine(AppTheme.AccentEmerald, Offset(mussallaX + 20.dp.toPx(), headCenterY - 10.dp.toPx()), Offset(mussallaX + 20.dp.toPx(), headCenterY - 10.dp.toPx() + bracketLen), 2.5.dp.toPx())
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Dynamic 3-Phase Status Pill
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(
                    when (phase) {
                        3 -> if (AppTheme.isDark) Color(0xFF064E3B).copy(alpha = 0.50f) else Color(0xFFDCFCE7)
                        2 -> if (AppTheme.isDark) Color(0xFF0C4A6E).copy(alpha = 0.50f) else Color(0xFFE0F2FE)
                        else -> if (AppTheme.isDark) Color(0xFF78350F).copy(alpha = 0.50f) else Color(0xFFFEF3C7)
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

/**
 * Animated Explainer 4: "Camera Permission & 100% On-Device Privacy".
 * 10X Redesign directly answering: "4th onboarding dont have animation add some".
 * - Visualizes on-device hardware privacy architecture:
 *   Camera Aperture ➔ Neural NPU / Volatile RAM Vault ➔ Blocked Cloud Firewall.
 */
@Composable
fun AnimatedPrivacyExplainer(modifier: Modifier = Modifier) {
    val strings = LocalAppStrings.current
    val transition = rememberInfiniteTransition()
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (AppTheme.isDark) Color.White.copy(alpha = 0.04f) else Color.White.copy(alpha = 0.25f))
            .border(1.dp, if (AppTheme.isDark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.60f), RoundedCornerShape(22.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(130.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val centerY = h * 0.50f

                // Station 1: Camera Lens with rotating aperture ring
                val lensX = w * 0.18f
                drawCircle(color = Color.White, radius = 24.dp.toPx(), center = Offset(lensX, centerY))
                drawCircle(color = Color(0xFF0284C7), radius = 24.dp.toPx(), center = Offset(lensX, centerY), style = Stroke(width = 2.dp.toPx()))
                drawCircle(color = Color(0xFF0F2537), radius = 13.dp.toPx(), center = Offset(lensX, centerY))
                drawCircle(color = Color(0xFF38BDF8), radius = 5.dp.toPx(), center = Offset(lensX, centerY))

                // Station 2: On-Device NPU / RAM Vault (Center)
                val vaultX = w * 0.50f
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(vaultX - 26.dp.toPx(), centerY - 26.dp.toPx()),
                    size = Size(52.dp.toPx(), 52.dp.toPx()),
                    cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
                )
                drawRoundRect(
                    color = Color(0xFF0284C7),
                    topLeft = Offset(vaultX - 26.dp.toPx(), centerY - 26.dp.toPx()),
                    size = Size(52.dp.toPx(), 52.dp.toPx()),
                    cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx())
                )
                // Lock Icon inside Vault
                drawCircle(color = Color(0xFF0284C7), radius = 8.dp.toPx(), center = Offset(vaultX, centerY - 2.dp.toPx()))
                drawCircle(color = Color.White, radius = 5.dp.toPx(), center = Offset(vaultX, centerY - 2.dp.toPx()))
                drawRoundRect(
                    color = Color(0xFF0284C7),
                    topLeft = Offset(vaultX - 8.dp.toPx(), centerY),
                    size = Size(16.dp.toPx(), 14.dp.toPx()),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )

                // Station 3: Blocked Cloud Barrier (Right)
                val cloudX = w * 0.82f
                drawCircle(color = Color.White, radius = 14.dp.toPx(), center = Offset(cloudX, centerY - 4.dp.toPx()))
                drawCircle(color = Color.White, radius = 10.dp.toPx(), center = Offset(cloudX - 12.dp.toPx(), centerY))
                drawCircle(color = Color.White, radius = 10.dp.toPx(), center = Offset(cloudX + 12.dp.toPx(), centerY))

                // Red Slashed Barrier over Cloud
                drawCircle(
                    color = AppTheme.AccentRose,
                    radius = 22.dp.toPx(),
                    center = Offset(cloudX, centerY),
                    style = Stroke(width = 2.5.dp.toPx())
                )
                drawLine(
                    color = AppTheme.AccentRose,
                    start = Offset(cloudX - 15.dp.toPx(), centerY - 15.dp.toPx()),
                    end = Offset(cloudX + 15.dp.toPx(), centerY + 15.dp.toPx()),
                    strokeWidth = 2.5.dp.toPx()
                )

                // High-Speed Data Stream from Lens to Vault
                val packetProgress = pulse
                val packetX = lensX + (vaultX - lensX) * packetProgress
                drawCircle(
                    color = Color(0xFF0284C7),
                    radius = 4.dp.toPx(),
                    center = Offset(packetX, centerY)
                )

                // Deflected Particle bouncing off Cloud Barrier
                val deflectAlpha = (sin(pulse * 2 * PI.toFloat()) + 1f) / 2f
                drawCircle(
                    color = AppTheme.AccentRose.copy(alpha = 0.40f * deflectAlpha),
                    radius = 28.dp.toPx(),
                    center = Offset(cloudX, centerY),
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (AppTheme.isDark) Color(0xFF064E3B).copy(alpha = 0.50f) else Color(0xFFDCFCE7))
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
// SEQUENTIAL CAROUSEL & HUD COMPONENTS
// =========================================================================

enum class PrayerAction(
    val stepIndex: Int,
    val title: String,
    val posture: Posture,
    val description: String,
    val instruction: String
) {
    QIYAM(
        stepIndex = 1,
        title = "Qiyam",
        posture = Posture.QIYAM,
        description = "Stand",
        instruction = "Stand upright with hands folded (Qiyam)"
    ),
    RUKU(
        stepIndex = 2,
        title = "Ruku",
        posture = Posture.RUKU,
        description = "Bow",
        instruction = "Bow forward with back flat (Ruku)"
    ),
    SAJDA_1(
        stepIndex = 3,
        title = "Sajda 1",
        posture = Posture.SAJDA,
        description = "1st Sujud",
        instruction = "Prostrate with forehead on floor (Sajda 1)"
    ),
    JALSA(
        stepIndex = 4,
        title = "Jalsa",
        posture = Posture.JALSA,
        description = "Sit",
        instruction = "Sit upright between prostrations (Jalsa)"
    ),
    SAJDA_2(
        stepIndex = 5,
        title = "Sajda 2",
        posture = Posture.SAJDA,
        description = "2nd Sujud",
        instruction = "Prostrate for second Sujud (Sajda 2)"
    );

    companion object {
        val all: List<PrayerAction> = entries.toList()
    }
}

/**
 * Single action card in the sequential prayer carousel.
 */
@Composable
fun PrayerActionCard(
    action: PrayerAction,
    isCompleted: Boolean,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val strings = LocalAppStrings.current
    val cardBackground = when {
        isCompleted -> if (AppTheme.isDark) Color(0xFF064E3B).copy(alpha = 0.55f) else Color(0xFFDCFCE7).copy(alpha = 0.88f)
        isActive -> if (AppTheme.isDark) Color(0xFF0369A1).copy(alpha = 0.50f) else Color(0xFFE0F2FE).copy(alpha = 0.92f)
        else -> if (AppTheme.isDark) Color(0xFF131D2A).copy(alpha = 0.65f) else Color.White.copy(alpha = 0.55f)
    }

    val borderColor = when {
        isActive -> Color(0xFF38BDF8)
        isCompleted -> Color(0xFF10B981)
        else -> if (AppTheme.isDark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.85f)
    }

    val actionTitle = when (action) {
        PrayerAction.QIYAM -> strings.qiyam
        PrayerAction.RUKU -> strings.ruku
        PrayerAction.SAJDA_1 -> strings.sajda1
        PrayerAction.JALSA -> strings.jalsa
        PrayerAction.SAJDA_2 -> strings.sajda2
    }

    val clickMod = if (onClick != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick
        )
    } else Modifier

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(cardBackground)
            .border(
                width = if (isActive) 1.5.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(16.dp)
            )
            .then(clickMod)
            .padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            val avatarColor = when {
                isCompleted -> Color(0xFF059669)
                isActive -> Color(0xFF0284C7)
                else -> AppTheme.TextSlate.copy(alpha = 0.45f)
            }
            PostureMiniAvatar(
                posture = action.posture,
                modifier = Modifier.size(24.dp),
                color = avatarColor
            )

            Spacer(Modifier.height(5.dp))

            Text(
                text = actionTitle,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (isCompleted || isActive) AppTheme.TextDark else AppTheme.TextSlate.copy(alpha = 0.70f),
                maxLines = 1
            )
        }
    }
}

/**
 * Sequential Prayer Action Carousel.
 */
@Composable
fun PrayerActionCarousel(
    counter: CounterState,
    currentPosture: Posture,
    modifier: Modifier = Modifier,
    onActionClick: ((PrayerAction) -> Unit)? = null
) {
    val strings = LocalAppStrings.current
    val listState = rememberLazyListState()

    val isQiyamDone = counter.rukuSeenInCurrent || counter.sajdasInCurrent > 0
    val isRukuDone = counter.rukuSeenInCurrent && (currentPosture != Posture.RUKU || counter.sajdasInCurrent > 0)
    val isSajda1Done = counter.sajdasInCurrent >= 1
    val isJalsaDone = counter.jalsaSeenInCurrent || counter.sajdasInCurrent >= 2
    val isSajda2Done = counter.sajdasInCurrent >= 2

    val activeIndex = when {
        !isQiyamDone -> 0
        !isRukuDone -> 1
        !isSajda1Done -> 2
        !isJalsaDone -> 3
        !isSajda2Done -> 4
        else -> 4
    }

    LaunchedEffect(activeIndex) {
        listState.animateScrollToItem(activeIndex.coerceIn(0, 4))
    }

    val completedCount = listOf(isQiyamDone, isRukuDone, isSajda1Done, isJalsaDone, isSajda2Done).count { it }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(AppTheme.NeonCyan)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = strings.rakatSequence,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.NeonCyan,
                    letterSpacing = 0.8.sp
                )
            }

            Text(
                text = "$completedCount / 5",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (completedCount == 5) AppTheme.AccentEmerald else AppTheme.TextSlate
            )
        }

        Spacer(Modifier.height(6.dp))

        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(horizontal = 2.dp)
        ) {
            itemsIndexed(PrayerAction.all) { idx, action ->
                val done = when (action) {
                    PrayerAction.QIYAM -> isQiyamDone
                    PrayerAction.RUKU -> isRukuDone
                    PrayerAction.SAJDA_1 -> isSajda1Done
                    PrayerAction.JALSA -> isJalsaDone
                    PrayerAction.SAJDA_2 -> isSajda2Done
                }
                val active = idx == activeIndex && !done

                PrayerActionCard(
                    action = action,
                    isCompleted = done,
                    isActive = active,
                    modifier = Modifier
                        .width(68.dp)
                        .height(62.dp),
                    onClick = if (onActionClick != null) { { onActionClick(action) } } else null
                )
            }
        }
    }
}

/**
 * Standing Instruction Banner positioned ergonomically in live camera viewfinder.
 */
@Composable
fun StandingInstructionBanner(
    state: SessionState,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val c = state.counter
    val p = state.posture

    val (iconColor, mainText, subText) = when {
        !state.personVisible -> Triple(
            AppTheme.AccentAmber,
            strings.standingStepBack,
            ""
        )
        c.phase == Phase.WAITING -> Triple(
            AppTheme.NeonCyan,
            strings.standingStandUpright,
            ""
        )
        !c.rukuSeenInCurrent && c.sajdasInCurrent == 0 -> Triple(
            AppTheme.NeonCyan,
            strings.standingStandingUpright,
            ""
        )
        c.rukuSeenInCurrent && c.sajdasInCurrent == 0 && p == Posture.RUKU -> Triple(
            Color(0xFF0284C7),
            strings.standingBowingDetected,
            ""
        )
        c.rukuSeenInCurrent && c.sajdasInCurrent == 0 -> Triple(
            AppTheme.NeonCyan,
            strings.standingStraighten,
            ""
        )
        c.sajdasInCurrent == 1 && !c.jalsaSeenInCurrent && p == Posture.SAJDA -> Triple(
            Color(0xFF0284C7),
            strings.standingSajda1Detected,
            ""
        )
        c.sajdasInCurrent == 1 && !c.jalsaSeenInCurrent -> Triple(
            AppTheme.NeonCyan,
            strings.standingSitUpright,
            ""
        )
        c.sajdasInCurrent == 1 && c.jalsaSeenInCurrent && p != Posture.SAJDA -> Triple(
            AppTheme.NeonCyan,
            strings.standingDropSajda2,
            ""
        )
        c.sajdasInCurrent >= 2 && p == Posture.SAJDA -> Triple(
            AppTheme.AccentEmerald,
            strings.standingSajda2Done,
            ""
        )
        c.match == MatchStatus.MATCHED -> Triple(
            AppTheme.AccentEmerald,
            strings.standingCompleted,
            ""
        )
        else -> Triple(
            AppTheme.NeonCyan,
            "${strings.rakatsLabel} ${c.completed + 1}",
            ""
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (AppTheme.isDark) Color(0xFF131D28).copy(alpha = 0.85f) else Color.White.copy(alpha = 0.85f))
            .border(
                width = 1.2.dp,
                color = if (AppTheme.isDark) Color.White.copy(alpha = 0.18f) else Color.White,
                shape = RoundedCornerShape(20.dp)
            )
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(iconColor.copy(alpha = 0.18f))
                    .border(1.dp, iconColor.copy(alpha = 0.6f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (!state.personVisible) {
                    Text("!", color = iconColor, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                } else {
                    PostureMiniAvatar(posture = state.posture, modifier = Modifier.size(16.dp), color = iconColor)
                }
            }

            Spacer(Modifier.width(10.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    text = mainText,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.TextDark,
                    maxLines = 1
                )
                if (subText.isNotBlank()) {
                    Text(
                        text = subText,
                        fontSize = 11.sp,
                        color = AppTheme.TextSlate,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Viewfinder overlay for live prayer session.
 */
@Composable
fun WaitingViewfinderOverlay(
    personVisible: Boolean,
    isWaiting: Boolean,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition()

    val scanProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        )
    )

    val silhouettePulse by infiniteTransition.animateFloat(
        initialValue = 0.30f,
        targetValue = 0.60f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        )
    )

    val sonarProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

    val dotStep by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            val frameLeft = w * 0.14f
            val frameRight = w * 0.86f
            val frameTop = h * 0.215f
            val frameBottom = h * 0.615f
            val cornerLen = 24.dp.toPx()
            val strokeW = 2.dp.toPx()

            val bracketColor = if (personVisible) {
                Color.White.copy(alpha = 0.70f)
            } else {
                Color(0xFF38BDF8).copy(alpha = silhouettePulse)
            }

            // Top-Left
            drawLine(bracketColor, Offset(frameLeft, frameTop + cornerLen), Offset(frameLeft, frameTop), strokeW, StrokeCap.Round)
            drawLine(bracketColor, Offset(frameLeft, frameTop), Offset(frameLeft + cornerLen, frameTop), strokeW, StrokeCap.Round)

            // Top-Right
            drawLine(bracketColor, Offset(frameRight - cornerLen, frameTop), Offset(frameRight, frameTop), strokeW, StrokeCap.Round)
            drawLine(bracketColor, Offset(frameRight, frameTop), Offset(frameRight, frameTop + cornerLen), strokeW, StrokeCap.Round)

            // Bottom-Left
            drawLine(bracketColor, Offset(frameLeft, frameBottom - cornerLen), Offset(frameLeft, frameBottom), strokeW, StrokeCap.Round)
            drawLine(bracketColor, Offset(frameLeft, frameBottom), Offset(frameLeft + cornerLen, frameBottom), strokeW, StrokeCap.Round)

            // Bottom-Right
            drawLine(bracketColor, Offset(frameRight - cornerLen, frameBottom), Offset(frameRight, frameBottom), strokeW, StrokeCap.Round)
            drawLine(bracketColor, Offset(frameRight, frameBottom), Offset(frameRight, frameBottom - cornerLen), strokeW, StrokeCap.Round)

            if (!personVisible || isWaiting) {
                val cx = (frameLeft + frameRight) / 2f
                val cy = (frameTop + frameBottom) / 2f

                // Expanding Sonar Radar Ripples
                val maxRadius = (frameRight - frameLeft) * 0.45f
                val currentRadius = sonarProgress * maxRadius
                val waveAlpha = (1f - sonarProgress) * 0.35f
                drawCircle(
                    color = Color.White.copy(alpha = waveAlpha),
                    radius = currentRadius,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.6.dp.toPx())
                )

                // Laser Scanning Horizontal Beam
                val scanY = frameTop + scanProgress * (frameBottom - frameTop)
                val beamColor = Color(0xFF38BDF8).copy(alpha = 0.75f)
                drawLine(
                    color = beamColor,
                    start = Offset(frameLeft + 4.dp.toPx(), scanY),
                    end = Offset(frameRight - 4.dp.toPx(), scanY),
                    strokeWidth = 2.2.dp.toPx(),
                    cap = StrokeCap.Round
                )

                // Holographic Silhouette
                val silColor = Color.White.copy(alpha = silhouettePulse)
                val groundY = frameBottom - 16.dp.toPx()
                val bodyHeight = (frameBottom - frameTop) * 0.70f
                val headRadius = bodyHeight * 0.08f
                val headCenterY = frameTop + bodyHeight * 0.20f
                val spineTopY = headCenterY + headRadius + 6.dp.toPx()
                val hipsY = frameTop + bodyHeight * 0.60f

                drawCircle(color = silColor, radius = headRadius, center = Offset(cx, headCenterY), style = Stroke(width = 1.8.dp.toPx()))
                drawLine(color = silColor, start = Offset(cx, spineTopY), end = Offset(cx, hipsY), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(color = silColor, start = Offset(cx - 24.dp.toPx(), spineTopY + 18.dp.toPx()), end = Offset(cx + 24.dp.toPx(), spineTopY + 18.dp.toPx()), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(color = silColor, start = Offset(cx, hipsY), end = Offset(cx - 16.dp.toPx(), groundY), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(color = silColor, start = Offset(cx, hipsY), end = Offset(cx + 16.dp.toPx(), groundY), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }
        }

        if (!personVisible) {
            val strings = LocalAppStrings.current
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(top = 130.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (AppTheme.isDark) Color(0xFF131D28).copy(alpha = 0.85f) else Color.White.copy(alpha = 0.85f))
                    .border(1.dp, if (AppTheme.isDark) Color.White.copy(alpha = 0.18f) else Color.White, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = strings.scanningForWorshipper,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextDark
                    )
                    Spacer(Modifier.width(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        for (i in 0..2) {
                            val dotAlpha = if ((dotStep.toInt() % 3) == i) 1.0f else 0.3f
                            Box(
                                modifier = Modifier
                                    .size(4.dp)
                                    .clip(CircleShape)
                                    .background(AppTheme.NeonCyan.copy(alpha = dotAlpha))
                            )
                        }
                    }
                }
            }
        }
    }
}
