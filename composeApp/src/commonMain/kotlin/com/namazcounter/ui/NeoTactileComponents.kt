package com.namazcounter.ui

import kotlin.math.*

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.domain.CounterState
import com.namazcounter.domain.MatchStatus
import com.namazcounter.domain.Phase
import com.namazcounter.domain.Posture
import com.namazcounter.domain.SessionState
import com.namazcounter.domain.fusion.PrayerPhaseState

/**
 * Serene Architectural Sanctuary Background supporting both:
 * 1. Dark Mode: Nocturnal Mosque Sanctuary — velvety midnight-emerald & deep sapphire gradient,
 *    delicate Islamic 8-pointed star lattice fading into shadow, layered pointed Mihrab arch with
 *    champagne-gold rim, gently breathing sanctuary lantern glow, and soft twinkling starlight.
 * 2. Light Mode: Sunlit Courtyard Alabaster — warm ivory-limestone to celadon mist canvas,
 *    soft morning sunbeam wash, and whisper-light golden-teal geometric Mihrab filigree.
 */
@Composable
fun NeoTactileBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val isDark = AppTheme.isDark
    val ambientTransition = rememberInfiniteTransition()
    val lanternBreath by ambientTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5600, easing = AppTheme.SubtleEaseInOut),
            repeatMode = RepeatMode.Reverse
        )
    )
    val starPhase by ambientTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AppTheme.BackgroundDark)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Helper: draws a delicate 8-pointed Islamic geometric star (Rub el Hizb)
            fun drawEightPointedStar(cx: Float, cy: Float, r: Float, color: Color, strokeW: Float) {
                val square1 = Path().apply {
                    moveTo(cx - r, cy - r)
                    lineTo(cx + r, cy - r)
                    lineTo(cx + r, cy + r)
                    lineTo(cx - r, cy + r)
                    close()
                }
                val diag = r * 1.4142f
                val square2 = Path().apply {
                    moveTo(cx, cy - diag)
                    lineTo(cx + diag, cy)
                    lineTo(cx, cy + diag)
                    lineTo(cx - diag, cy)
                    close()
                }
                val stroke = Stroke(width = strokeW)
                drawPath(square1, color = color, style = stroke)
                drawPath(square2, color = color, style = stroke)
            }

            if (isDark) {
                // 1. Velvety Midnight-Emerald & Deep Sapphire Canvas
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF07131B),
                            Color(0xFF0A1B24),
                            Color(0xFF07121A),
                            Color(0xFF04090E)
                        )
                    )
                )

                // 2. Soft Atmospheric Lantern Warmth Descending from Upper Mihrab Apex
                val warmthAlpha = 0.11f + lanternBreath * 0.05f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFE5C07B).copy(alpha = warmthAlpha),
                            Color(0xFFB58938).copy(alpha = warmthAlpha * 0.45f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.50f, h * 0.14f),
                        radius = w * 0.78f
                    ),
                    radius = w * 0.78f,
                    center = Offset(w * 0.50f, h * 0.14f)
                )

                // Subtle Cool Moonlight Teal Wash along Lower-Left Sanctuary Floor
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF14B8A6).copy(alpha = 0.10f),
                            Color(0xFF0E7490).copy(alpha = 0.04f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.12f, h * 0.62f),
                        radius = w * 0.68f
                    ),
                    radius = w * 0.68f,
                    center = Offset(w * 0.12f, h * 0.62f)
                )

                // Subtle Deep Sapphire Wash along Lower-Right
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF0284C7).copy(alpha = 0.09f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.88f, h * 0.84f),
                        radius = w * 0.60f
                    ),
                    radius = w * 0.60f,
                    center = Offset(w * 0.88f, h * 0.84f)
                )

                // 3. Delicate Tiled Islamic Geometric Star Lattice (fading gently from top dome)
                val tileStep = 64.dp.toPx()
                val cols = (w / tileStep).toInt() + 2
                val rows = ((h * 0.48f) / tileStep).toInt() + 1
                for (row in 0..rows) {
                    val cy = row * tileStep + tileStep * 0.35f
                    val fade = (1f - (cy / (h * 0.50f))).coerceIn(0f, 1f)
                    if (fade <= 0.02f) continue
                    val xShift = if (row % 2 == 1) tileStep * 0.5f else 0f
                    for (col in -1..cols) {
                        val cx = col * tileStep + xShift
                        drawEightPointedStar(
                            cx = cx,
                            cy = cy,
                            r = 12.dp.toPx(),
                            color = Color(0xFFE5C07B).copy(alpha = 0.055f * fade),
                            strokeW = 0.75.dp.toPx()
                        )
                    }
                }

                // 4. Layered Pointed Andalusian Mihrab Archway
                val archWidth = w * 0.88f
                val left = (w - archWidth) / 2f
                val right = left + archWidth
                val apexY = h * 0.055f
                val springY = h * 0.25f
                val baseY = h * 0.72f

                val outerArch = Path().apply {
                    moveTo(left, baseY)
                    lineTo(left, springY)
                    cubicTo(left, springY - h * 0.11f, w * 0.38f, apexY + h * 0.025f, w * 0.50f, apexY)
                    cubicTo(w * 0.62f, apexY + h * 0.025f, right, springY - h * 0.11f, right, springY)
                    lineTo(right, baseY)
                }
                drawPath(
                    path = outerArch,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFFE5C07B).copy(alpha = 0.22f),
                            Color(0xFF2DD4BF).copy(alpha = 0.07f),
                            Color.Transparent
                        ),
                        startY = apexY,
                        endY = baseY
                    ),
                    style = Stroke(width = 1.3.dp.toPx(), cap = StrokeCap.Round)
                )

                val innerPad = 14.dp.toPx()
                val innerArch = Path().apply {
                    moveTo(left + innerPad, baseY)
                    lineTo(left + innerPad, springY)
                    cubicTo(
                        left + innerPad, springY - h * 0.10f,
                        w * 0.40f, apexY + innerPad + h * 0.02f,
                        w * 0.50f, apexY + innerPad
                    )
                    cubicTo(
                        w * 0.60f, apexY + innerPad + h * 0.02f,
                        right - innerPad, springY - h * 0.10f,
                        right - innerPad, springY
                    )
                    lineTo(right - innerPad, baseY)
                }
                drawPath(
                    path = innerArch,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFFE5C07B).copy(alpha = 0.11f),
                            Color.Transparent
                        ),
                        startY = apexY + innerPad,
                        endY = baseY
                    ),
                    style = Stroke(width = 0.8.dp.toPx())
                )

                // 5. Subtle Hanging Sanctuary Lantern (Fanoos) at Mihrab Apex
                val swayX = sin(starPhase) * 2.dp.toPx()
                val lanternX = w * 0.50f + swayX
                val lanternTopY = apexY + innerPad
                val lanternBodyY = lanternTopY + 26.dp.toPx()
                drawLine(
                    color = Color(0xFFE5C07B).copy(alpha = 0.28f),
                    start = Offset(w * 0.50f, apexY),
                    end = Offset(lanternX, lanternBodyY - 9.dp.toPx()),
                    strokeWidth = 0.9.dp.toPx()
                )
                val fanoosPath = Path().apply {
                    moveTo(lanternX, lanternBodyY - 10.dp.toPx())
                    lineTo(lanternX + 5.dp.toPx(), lanternBodyY - 3.dp.toPx())
                    lineTo(lanternX + 3.5.dp.toPx(), lanternBodyY + 7.dp.toPx())
                    lineTo(lanternX, lanternBodyY + 11.dp.toPx())
                    lineTo(lanternX - 3.5.dp.toPx(), lanternBodyY + 7.dp.toPx())
                    lineTo(lanternX - 5.dp.toPx(), lanternBodyY - 3.dp.toPx())
                    close()
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFFDE68A).copy(alpha = 0.24f + lanternBreath * 0.12f),
                            Color.Transparent
                        ),
                        center = Offset(lanternX, lanternBodyY),
                        radius = 28.dp.toPx()
                    ),
                    radius = 28.dp.toPx(),
                    center = Offset(lanternX, lanternBodyY)
                )
                drawPath(
                    path = fanoosPath,
                    color = Color(0xFFE5C07B).copy(alpha = 0.42f),
                    style = Stroke(width = 1.dp.toPx())
                )
                drawCircle(
                    color = Color(0xFFFFFBEB).copy(alpha = 0.55f + lanternBreath * 0.25f),
                    radius = 2.dp.toPx(),
                    center = Offset(lanternX, lanternBodyY + 1.dp.toPx())
                )

                // 6. Quiet Twinkling Night Stars above the Courtyard
                val starCoords = listOf(
                    Triple(0.11f, 0.06f, 1.3f),
                    Triple(0.24f, 0.04f, 1.6f),
                    Triple(0.37f, 0.09f, 1.0f),
                    Triple(0.65f, 0.05f, 1.5f),
                    Triple(0.79f, 0.08f, 1.2f),
                    Triple(0.90f, 0.05f, 1.7f),
                    Triple(0.16f, 0.16f, 1.1f),
                    Triple(0.84f, 0.17f, 1.2f),
                    Triple(0.08f, 0.26f, 1.0f),
                    Triple(0.92f, 0.27f, 1.1f),
                    Triple(0.27f, 0.21f, 1.0f),
                    Triple(0.73f, 0.22f, 1.3f)
                )
                starCoords.forEachIndexed { idx, (sx, sy, sz) ->
                    val twinkle = 0.30f + 0.55f * ((sin(starPhase + idx * 1.1f) + 1f) * 0.5f)
                    val sc = Offset(w * sx, h * sy)
                    val r = sz.dp.toPx()
                    drawCircle(
                        color = Color(0xFFE5C07B).copy(alpha = 0.10f * twinkle),
                        radius = r * 2.5f,
                        center = sc
                    )
                    drawCircle(
                        color = Color(0xFFFFFBEB).copy(alpha = 0.65f * twinkle),
                        radius = r * 0.75f,
                        center = sc
                    )
                }

                // 7. Gentle Perimeter Vignette for Effortless Card Focus
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0xFF03070B).copy(alpha = 0.42f)
                        ),
                        center = Offset(w * 0.50f, h * 0.48f),
                        radius = maxOf(w, h) * 0.78f
                    )
                )
            } else {
                // LIGHT MODE: Sunlit Courtyard Alabaster & Celadon Mist
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFFFAF8F4),
                            Color(0xFFF1F6F3),
                            Color(0xFFE5EFEA)
                        )
                    )
                )

                // Warm Morning Sunlight Streaming from Upper-Left
                val sunAlpha = 0.34f + lanternBreath * 0.08f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFFEF3C7).copy(alpha = sunAlpha),
                            Color(0xFFFDE68A).copy(alpha = sunAlpha * 0.35f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.22f, h * 0.10f),
                        radius = w * 0.82f
                    ),
                    radius = w * 0.82f,
                    center = Offset(w * 0.22f, h * 0.10f)
                )

                // Soft Celadon Courtyard Shadow Wash (Lower-Right)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF99F6E4).copy(alpha = 0.22f),
                            Color(0xFFCCFBF1).copy(alpha = 0.10f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.88f, h * 0.84f),
                        radius = w * 0.70f
                    ),
                    radius = w * 0.70f,
                    center = Offset(w * 0.88f, h * 0.84f)
                )

                // Whisper-Light Carved Limestone 8-Pointed Star Lattice
                val tileStep = 64.dp.toPx()
                val cols = (w / tileStep).toInt() + 2
                val rows = ((h * 0.46f) / tileStep).toInt() + 1
                for (row in 0..rows) {
                    val cy = row * tileStep + tileStep * 0.35f
                    val fade = (1f - (cy / (h * 0.48f))).coerceIn(0f, 1f)
                    if (fade <= 0.02f) continue
                    val xShift = if (row % 2 == 1) tileStep * 0.5f else 0f
                    for (col in -1..cols) {
                        val cx = col * tileStep + xShift
                        drawEightPointedStar(
                            cx = cx,
                            cy = cy,
                            r = 12.dp.toPx(),
                            color = Color(0xFFB58938).copy(alpha = 0.075f * fade),
                            strokeW = 0.75.dp.toPx()
                        )
                    }
                }

                // Refined Sunlit Pointed Mihrab Arch
                val archWidth = w * 0.88f
                val left = (w - archWidth) / 2f
                val right = left + archWidth
                val apexY = h * 0.055f
                val springY = h * 0.25f
                val baseY = h * 0.70f

                val outerArch = Path().apply {
                    moveTo(left, baseY)
                    lineTo(left, springY)
                    cubicTo(left, springY - h * 0.11f, w * 0.38f, apexY + h * 0.025f, w * 0.50f, apexY)
                    cubicTo(w * 0.62f, apexY + h * 0.025f, right, springY - h * 0.11f, right, springY)
                    lineTo(right, baseY)
                }
                drawPath(
                    path = outerArch,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFFB58938).copy(alpha = 0.20f),
                            Color(0xFF0F766E).copy(alpha = 0.08f),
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

    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(
            durationMillis = AppTheme.MotionStandardMs,
            easing = AppTheme.SubtleEaseInOut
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
                sweepAngle = 260f * animatedProgress,
                useCenter = false,
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            )

            drawArc(
                color = Color(0xFF0284C7),
                startAngle = 45f,
                sweepAngle = 180f * animatedProgress,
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
            animation = tween(1100, easing = AppTheme.SubtleEaseInOut),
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
        animationSpec = tween(durationMillis = AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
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

private data class MiniPose(
    val headX: Float, val headY: Float,
    val shX: Float, val shY: Float,
    val hipX: Float, val hipY: Float,
    val kneeX: Float, val kneeY: Float,
    val footX: Float, val footY: Float,
    val handX: Float, val handY: Float
)

/**
 * Smoothly animated anatomical mini-avatar reflecting the worshipper's live prayer posture.
 */
@Composable
fun PostureMiniAvatar(
    posture: Posture,
    modifier: Modifier = Modifier.size(36.dp),
    color: Color = AppTheme.NeonCyan
) {
    val animSpec = tween<Float>(
        durationMillis = AppTheme.MotionStandardMs,
        easing = AppTheme.SubtleEaseInOut
    )
    // Normalized joint coordinates (0..1 space, facing left toward Qibla, ground at y = 0.88)
    val target = when (posture) {
        Posture.QIYAM -> MiniPose(0.48f, 0.17f, 0.50f, 0.31f, 0.52f, 0.56f, 0.50f, 0.73f, 0.48f, 0.88f, 0.38f, 0.45f)
        Posture.RUKU -> MiniPose(0.20f, 0.45f, 0.34f, 0.46f, 0.66f, 0.49f, 0.64f, 0.70f, 0.64f, 0.88f, 0.56f, 0.69f)
        Posture.SAJDA -> MiniPose(0.20f, 0.81f, 0.35f, 0.72f, 0.66f, 0.58f, 0.54f, 0.85f, 0.80f, 0.87f, 0.27f, 0.87f)
        Posture.JALSA, Posture.UNKNOWN -> MiniPose(0.54f, 0.34f, 0.56f, 0.47f, 0.60f, 0.72f, 0.36f, 0.85f, 0.74f, 0.87f, 0.40f, 0.72f)
    }

    val headX by animateFloatAsState(target.headX, animationSpec = animSpec)
    val headY by animateFloatAsState(target.headY, animationSpec = animSpec)
    val shX by animateFloatAsState(target.shX, animationSpec = animSpec)
    val shY by animateFloatAsState(target.shY, animationSpec = animSpec)
    val hipX by animateFloatAsState(target.hipX, animationSpec = animSpec)
    val hipY by animateFloatAsState(target.hipY, animationSpec = animSpec)
    val kneeX by animateFloatAsState(target.kneeX, animationSpec = animSpec)
    val kneeY by animateFloatAsState(target.kneeY, animationSpec = animSpec)
    val footX by animateFloatAsState(target.footX, animationSpec = animSpec)
    val footY by animateFloatAsState(target.footY, animationSpec = animSpec)
    val handX by animateFloatAsState(target.handX, animationSpec = animSpec)
    val handY by animateFloatAsState(target.handY, animationSpec = animSpec)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val torsoStroke = (w * 0.145f).coerceIn(1.8.dp.toPx(), 4.dp.toPx())
        val limbStroke = (w * 0.105f).coerceIn(1.5.dp.toPx(), 3.dp.toPx())

        val head = Offset(w * headX, h * headY)
        val shoulder = Offset(w * shX, h * shY)
        val hip = Offset(w * hipX, h * hipY)
        val knee = Offset(w * kneeX, h * kneeY)
        val foot = Offset(w * footX, h * footY)
        val hand = Offset(w * handX, h * handY)

        // Subtle prayer mat ground reference
        drawLine(
            color = color.copy(alpha = 0.25f),
            start = Offset(w * 0.12f, h * 0.90f),
            end = Offset(w * 0.88f, h * 0.90f),
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round
        )

        // Legs (hip -> knee -> foot)
        drawLine(color = color.copy(alpha = 0.82f), start = hip, end = knee, strokeWidth = limbStroke, cap = StrokeCap.Round)
        drawLine(color = color.copy(alpha = 0.82f), start = knee, end = foot, strokeWidth = limbStroke * 0.88f, cap = StrokeCap.Round)

        // Torso (shoulder -> hip)
        drawLine(color = color, start = shoulder, end = hip, strokeWidth = torsoStroke, cap = StrokeCap.Round)

        // Arm (shoulder -> hand)
        drawLine(color = color.copy(alpha = 0.92f), start = shoulder, end = hand, strokeWidth = limbStroke * 0.85f, cap = StrokeCap.Round)

        // Head
        drawCircle(color = color, radius = w * 0.105f, center = head)
    }
}

// Onboarding explainer animations live in PrayerAnimations.kt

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
    val activeAccent = postureSemanticAccent(action.posture, personVisible = true)

    val activationScale = remember { Animatable(1f) }
    val activationGlow = remember { Animatable(0f) }
    LaunchedEffect(isActive) {
        if (isActive) {
            val peakScale = if (isCorePosturePulse(action.posture)) 1.11f else 1.07f
            launch {
                activationScale.snapTo(1f)
                activationScale.animateTo(
                    targetValue = peakScale,
                    animationSpec = tween(durationMillis = 150, easing = AppTheme.SubtleEaseInOut)
                )
                activationScale.animateTo(
                    targetValue = 1.04f,
                    animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow)
                )
            }
            launch {
                activationGlow.snapTo(0f)
                activationGlow.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 150, easing = AppTheme.SubtleEaseInOut)
                )
                activationGlow.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 360, easing = AppTheme.SubtleEaseInOut)
                )
            }
        } else {
            launch {
                activationScale.animateTo(
                    targetValue = 1.0f,
                    animationSpec = tween(durationMillis = AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
                )
            }
            launch {
                activationGlow.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
                )
            }
        }
    }

    val pulseGlow = activationGlow.value
    val targetCardBackground = when {
        isCompleted -> AppTheme.AccentEmerald.copy(alpha = if (AppTheme.isDark) 0.24f else 0.16f)
        isActive -> activeAccent.copy(alpha = (if (AppTheme.isDark) 0.22f else 0.18f) + 0.20f * pulseGlow)
        else -> AppTheme.PillBackground
    }
    val cardBackground by animateColorAsState(
        targetValue = targetCardBackground,
        animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)
    )

    val targetBorderColor = when {
        isActive -> activeAccent
        isCompleted -> AppTheme.AccentEmerald
        else -> AppTheme.PillBorder
    }
    val borderColor by animateColorAsState(
        targetValue = targetBorderColor,
        animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)
    )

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
            .graphicsLayer {
                val s = activationScale.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(16.dp))
            .background(cardBackground)
            .border(
                width = if (isActive) (1.5f + 0.7f * pulseGlow).dp else 1.dp,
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
            val targetAvatarColor = when {
                isCompleted -> AppTheme.AccentEmerald
                isActive -> activeAccent
                else -> AppTheme.TextSlate.copy(alpha = 0.45f)
            }
            val avatarColor by animateColorAsState(
                targetValue = targetAvatarColor,
                animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)
            )
            val titleColor by animateColorAsState(
                targetValue = if (isCompleted || isActive) AppTheme.TextDark else AppTheme.TextSlate.copy(alpha = 0.70f),
                animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)
            )
            PostureMiniAvatar(
                posture = action.posture,
                modifier = Modifier
                    .size(24.dp)
                    .graphicsLayer {
                        val pop = 1f + 0.10f * pulseGlow
                        scaleX = pop
                        scaleY = pop
                    },
                color = avatarColor
            )

            Spacer(Modifier.height(5.dp))

            Text(
                text = actionTitle,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = titleColor,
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

    val rawStepCount = when {
        counter.sajdasInCurrent >= 2 -> 5
        counter.jalsaSeenInCurrent -> 4
        counter.sajdasInCurrent >= 1 -> 3
        counter.rukuSeenInCurrent && currentPosture != Posture.RUKU -> 2
        counter.rukuSeenInCurrent || counter.qiyamSeenInCurrent -> 1
        else -> 0
    }
    val cycleResetKey = counter.completed
    var maxStepReached by remember(cycleResetKey) { mutableStateOf(0) }
    val cycleIsEmpty = !counter.qiyamSeenInCurrent &&
        !counter.rukuSeenInCurrent &&
        counter.sajdasInCurrent == 0 &&
        !counter.jalsaSeenInCurrent
    val cycleRestarted = rawStepCount <= 1 && maxStepReached >= 3
    val effectiveStepCount = if (cycleIsEmpty) {
        maxStepReached = 0
        0
    } else if (cycleRestarted) {
        maxStepReached = rawStepCount
        rawStepCount
    } else {
        if (rawStepCount > maxStepReached) maxStepReached = rawStepCount
        maxStepReached
    }

    val isQiyamDone = effectiveStepCount >= 1
    val isRukuDone = effectiveStepCount >= 2
    val isSajda1Done = effectiveStepCount >= 3
    val isJalsaDone = effectiveStepCount >= 4
    val isSajda2Done = effectiveStepCount >= 5

    val activeIndex = effectiveStepCount.coerceIn(0, 4)

    LaunchedEffect(activeIndex) {
        listState.animateScrollToItem(activeIndex.coerceIn(0, 4))
    }

    val completedCount = effectiveStepCount.coerceIn(0, 5)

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

            val progressCountColor by animateColorAsState(
                targetValue = if (completedCount == 5) AppTheme.AccentEmerald else AppTheme.TextSlate,
                animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedRakatCount(count = completedCount) { animatedStep ->
                    Text(
                        text = "$animatedStep",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = progressCountColor
                    )
                }
                Text(
                    text = " / 5",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = progressCountColor
                )
            }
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
    modifier: Modifier = Modifier,
    postureOverride: Posture = state.posture,
    phaseState: PrayerPhaseState? = null,
) {
    val strings = LocalAppStrings.current
    val c = state.counter
    val p = postureOverride
    val inTashahhud = phaseState == PrayerPhaseState.TASHAHHUD || c.inTashahhudLock

    val (targetIconColor, mainText, subText) = when {
        state.paused -> Triple(
            AppTheme.AccentAmber,
            strings.sessionPausedHint,
            ""
        )
        !state.personVisible -> Triple(
            AppTheme.AccentAmber,
            strings.standingStepBack,
            ""
        )
        c.match == MatchStatus.MATCHED && (inTashahhud || p == Posture.JALSA) -> Triple(
            AppTheme.AccentEmerald,
            strings.standingCompleted,
            ""
        )
        inTashahhud -> Triple(
            AppTheme.NeonCyan,
            strings.standingSitUpright,
            ""
        )
        p == Posture.RUKU -> Triple(
            Color(0xFF0284C7),
            strings.standingBowingDetected,
            ""
        )
        p == Posture.SAJDA && c.sajdasInCurrent >= 2 -> Triple(
            AppTheme.AccentEmerald,
            strings.standingSajda2Done,
            ""
        )
        p == Posture.SAJDA -> Triple(
            Color(0xFF0284C7),
            strings.standingSajda1Detected,
            ""
        )
        p == Posture.JALSA && c.sajdasInCurrent == 1 && c.jalsaSeenInCurrent -> Triple(
            AppTheme.NeonCyan,
            strings.standingDropSajda2,
            ""
        )
        p == Posture.JALSA -> Triple(
            AppTheme.NeonCyan,
            strings.standingSitUpright,
            ""
        )
        p == Posture.UNKNOWN -> Triple(
            AppTheme.NeonCyan,
            strings.standingStandUpright,
            ""
        )
        c.rukuSeenInCurrent && c.sajdasInCurrent == 0 && p == Posture.QIYAM -> Triple(
            AppTheme.NeonCyan,
            strings.standingStraighten,
            ""
        )
        p == Posture.QIYAM -> Triple(
            AppTheme.NeonCyan,
            strings.standingStandingUpright,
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

    val iconColor by animateColorAsState(
        targetValue = targetIconColor,
        animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)
    )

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
                    PostureMiniAvatar(posture = p, modifier = Modifier.size(16.dp), color = iconColor)
                }
            }

            Spacer(Modifier.width(10.dp))

            Column(Modifier.weight(1f)) {
                AnimatedContent(
                    targetState = mainText,
                    transitionSpec = {
                        (fadeIn(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)) +
                            slideInVertically(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)) { it / 4 })
                            .togetherWith(
                                fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) +
                                    slideOutVertically(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)) { -it / 4 }
                            )
                    },
                    label = "standing_instruction_text"
                ) { animatedText ->
                    Text(
                        text = animatedText,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextDark,
                        maxLines = 1
                    )
                }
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
            animation = tween(2600, easing = AppTheme.SubtleEaseInOut),
            repeatMode = RepeatMode.Reverse
        )
    )

    val silhouettePulse by infiniteTransition.animateFloat(
        initialValue = 0.30f,
        targetValue = 0.60f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = AppTheme.SubtleEaseInOut),
            repeatMode = RepeatMode.Reverse
        )
    )

    val sonarProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = AppTheme.SubtleEaseInOut),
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

                // Soft Feathered Scanning Curtain
                val scanY = frameTop + scanProgress * (frameBottom - frameTop)
                val curtainHalf = 22.dp.toPx()
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0xFF2DD4BF).copy(alpha = 0.22f),
                            Color.Transparent
                        ),
                        startY = scanY - curtainHalf,
                        endY = scanY + curtainHalf
                    ),
                    topLeft = Offset(frameLeft + 4.dp.toPx(), scanY - curtainHalf),
                    size = Size((frameRight - frameLeft) - 8.dp.toPx(), curtainHalf * 2f)
                )
                drawLine(
                    color = Color(0xFF2DD4BF).copy(alpha = 0.72f),
                    start = Offset(frameLeft + 8.dp.toPx(), scanY),
                    end = Offset(frameRight - 8.dp.toPx(), scanY),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round
                )

                // Graceful Anatomical Standing Qiyam Silhouette Guide
                val silColor = Color.White.copy(alpha = silhouettePulse)
                val groundY = frameBottom - 14.dp.toPx()
                val bodyH = (frameBottom - frameTop) * 0.74f
                val headR = bodyH * 0.082f
                val headY = groundY - bodyH * 0.90f
                val neckY = headY + headR * 1.18f
                val shoulderY = groundY - bodyH * 0.74f
                val waistY = groundY - bodyH * 0.46f
                val shoulderW = bodyH * 0.16f
                val hemW = bodyH * 0.15f

                // Head
                drawCircle(
                    color = silColor,
                    radius = headR,
                    center = Offset(cx, headY),
                    style = Stroke(width = 1.8.dp.toPx())
                )
                // Draped robe / Qiyam figure outline
                val qiyamOutline = Path().apply {
                    moveTo(cx - headR * 0.42f, neckY)
                    quadraticTo(cx - shoulderW * 0.95f, shoulderY, cx - shoulderW, shoulderY + bodyH * 0.08f)
                    cubicTo(cx - shoulderW * 1.05f, waistY, cx - hemW * 1.15f, groundY - bodyH * 0.16f, cx - hemW, groundY)
                    lineTo(cx + hemW, groundY)
                    cubicTo(cx + hemW * 1.15f, groundY - bodyH * 0.16f, cx + shoulderW * 1.05f, waistY, cx + shoulderW, shoulderY + bodyH * 0.08f)
                    quadraticTo(cx + shoulderW * 0.95f, shoulderY, cx + headR * 0.42f, neckY)
                }
                drawPath(
                    path = qiyamOutline,
                    color = silColor.copy(alpha = silhouettePulse * 0.22f)
                )
                drawPath(
                    path = qiyamOutline,
                    color = silColor,
                    style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                )
                // Gently folded hands across chest
                drawRoundRect(
                    color = silColor.copy(alpha = silhouettePulse * 0.85f),
                    topLeft = Offset(cx - shoulderW * 0.58f, shoulderY + bodyH * 0.14f),
                    size = Size(shoulderW * 1.16f, bodyH * 0.055f),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                    style = Stroke(width = 1.4.dp.toPx())
                )
            }
        }

        AnimatedVisibility(
            visible = !personVisible,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(top = 130.dp),
            enter = fadeIn(tween(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)),
            exit = fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut))
        ) {
            val strings = LocalAppStrings.current
            Box(
                modifier = Modifier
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
