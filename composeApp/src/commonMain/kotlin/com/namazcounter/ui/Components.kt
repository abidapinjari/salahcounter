package com.namazcounter.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Color Palette directly sampled from the reference screenshot
object NeumorphicColors {
    val BackgroundTop = Color(0xFFEFF4FC)
    val BackgroundMid = Color(0xFFE8F0FA)
    val BackgroundBottom = Color(0xFFDEE9F8)

    val SurfaceTop = Color(0xFFFFFFFF)
    val SurfaceBottom = Color(0xFFE8F1FC)
    val SurfaceFlat = Color(0xFFF3F7FD)

    val PrimaryBlueTop = Color(0xFF2D8CFE)
    val PrimaryBlueBottom = Color(0xFF1455E1)
    val PrimaryBlueShadow = Color(0xFF1E62E8)

    val TextDark = Color(0xFF0D152D)
    val TextSecondary = Color(0xFF708099)
    val TextMuted = Color(0xFF8CA0BA)
    val TextBlue = Color(0xFF195FEB)

    val ShadowLight = Color.White.copy(alpha = 0.95f)
    val ShadowDark = Color(0xFF829FC6).copy(alpha = 0.55f)
    val StrokeTop = Color.White.copy(alpha = 0.95f)
    val StrokeBottom = Color(0xFFB4C8E2).copy(alpha = 0.40f)

    val SuccessGreen = Color(0xFF10B981)
    val ErrorRed = Color(0xFFEF4444)
    val WarningAmber = Color(0xFFF59E0B)
}

/**
 * Raised Neumorphic Container with dual Gaussian shadows, subtle rim stroke,
 * and smooth gradient fill matching the reference card.
 */
@Composable
fun NeumorphicCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    elevation: Dp = 8.dp,
    surfaceTopColor: Color = NeumorphicColors.SurfaceTop,
    surfaceBottomColor: Color = NeumorphicColors.SurfaceBottom,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val clickModifier = if (onClick != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick
        )
    } else Modifier

    Box(
        modifier = modifier
            .neumorphic(
                shape = shape,
                elevation = elevation,
                lightShadowColor = NeumorphicColors.ShadowLight,
                darkShadowColor = NeumorphicColors.ShadowDark,
                strokeWidth = 1.2.dp,
                strokeTopColor = NeumorphicColors.StrokeTop,
                strokeBottomColor = NeumorphicColors.StrokeBottom,
                surfaceTopColor = surfaceTopColor,
                surfaceBottomColor = surfaceBottomColor
            )
            .then(clickModifier),
        content = content
    )
}

/**
 * Primary Action Button matching the "Login" button from the reference:
 * - Pill shape (rounded corners)
 * - Vibrant electric-to-royal blue gradient
 * - Intense glowing blue drop shadow
 * - Bold white centered typography
 * - Optional right-side circular arrow badge
 */
@Composable
fun NeumorphicPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showArrow: Boolean = false,
    height: Dp = 54.dp,
    enabled: Boolean = true
) {
    Box(
        modifier = modifier
            .height(height)
            .coloredShadow(
                color = NeumorphicColors.PrimaryBlueShadow,
                alpha = if (enabled) 0.55f else 0.2f,
                borderRadius = height / 2,
                shadowRadius = 18.dp,
                offsetY = 8.dp
            )
            .clip(RoundedCornerShape(height / 2))
            .background(
                if (enabled) {
                    Brush.verticalGradient(
                        colors = listOf(
                            NeumorphicColors.PrimaryBlueTop,
                            NeumorphicColors.PrimaryBlueBottom
                        )
                    )
                } else {
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF93B3E6),
                            Color(0xFF7A9BD0)
                        )
                    )
                }
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 16.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 24.dp)
        )

        if (showArrow) {
            Box(
                modifier = Modifier
                    .padding(end = 10.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.20f))
                    .align(Alignment.CenterEnd),
                contentAlignment = Alignment.Center
            ) {
                ArrowForwardIcon(Modifier.size(18.dp), tint = Color.White)
            }
        }
    }
}

/**
 * Secondary Neumorphic Button with raised surface (like social / moon buttons).
 */
@Composable
fun NeumorphicSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    textColor: Color = NeumorphicColors.TextDark,
    height: Dp = 48.dp,
    shape: Shape = RoundedCornerShape(24.dp)
) {
    Box(
        modifier = modifier
            .height(height)
            .neumorphic(
                shape = shape,
                elevation = 6.dp,
                lightShadowColor = NeumorphicColors.ShadowLight,
                darkShadowColor = NeumorphicColors.ShadowDark,
                surfaceTopColor = NeumorphicColors.SurfaceTop,
                surfaceBottomColor = NeumorphicColors.SurfaceBottom
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * Circular / Squircle Neumorphic Button (e.g. for + / - / icons).
 */
@Composable
fun NeumorphicIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier.size(46.dp),
    shape: Shape = CircleShape,
    elevation: Dp = 6.dp,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .neumorphic(
                shape = shape,
                elevation = elevation,
                lightShadowColor = NeumorphicColors.ShadowLight,
                darkShadowColor = NeumorphicColors.ShadowDark,
                surfaceTopColor = NeumorphicColors.SurfaceTop,
                surfaceBottomColor = NeumorphicColors.SurfaceBottom
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/**
 * Pill-shaped List Card / Row Item matching the input field style from the reference:
 * - Rounded pill container
 * - Raised subtle neumorphic elevation
 * - Clean surface fill with top highlight
 */
@Composable
fun NeumorphicPillCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val clickMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Box(
        modifier = modifier
            .neumorphic(
                shape = RoundedCornerShape(26.dp),
                elevation = 5.dp,
                lightShadowColor = NeumorphicColors.ShadowLight,
                darkShadowColor = NeumorphicColors.ShadowDark.copy(alpha = 0.45f),
                strokeWidth = 1.dp,
                strokeTopColor = Color.White.copy(alpha = 0.95f),
                strokeBottomColor = Color(0xFFCAD8EC).copy(alpha = 0.40f),
                surfaceTopColor = Color(0xFFFFFFFF),
                surfaceBottomColor = Color(0xFFEFF5FD)
            )
            .then(clickMod)
            .padding(padding),
        content = content
    )
}

/**
 * Neumorphic Chip for posture and status badges.
 */
@Composable
fun NeumorphicChip(
    text: String,
    modifier: Modifier = Modifier,
    indicatorColor: Color = NeumorphicColors.TextBlue
) {
    Box(
        modifier = modifier
            .neumorphic(
                shape = RoundedCornerShape(16.dp),
                elevation = 4.dp,
                lightShadowColor = NeumorphicColors.ShadowLight,
                darkShadowColor = NeumorphicColors.ShadowDark.copy(alpha = 0.35f),
                strokeWidth = 1.dp,
                strokeTopColor = Color.White.copy(alpha = 0.95f),
                strokeBottomColor = Color(0xFFCAD8EC).copy(alpha = 0.35f),
                surfaceTopColor = Color(0xFFFFFFFF),
                surfaceBottomColor = Color(0xFFF1F6FD)
            )
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(indicatorColor)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = text,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = NeumorphicColors.TextDark
            )
        }
    }
}

/**
 * Ambient 3D Decorative Background Elements from the reference screenshot:
 * - Top-left electric blue glowing donut ring
 * - Middle-right floating 3D orb
 * - Bottom-left electric blue concentric ring
 */
@Composable
fun AmbientBackground(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        NeumorphicColors.BackgroundTop,
                        NeumorphicColors.BackgroundMid,
                        NeumorphicColors.BackgroundBottom
                    )
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // 1. Top-left 3D Torus / Donut ring with electric blue rim
            val tlCenter = Offset(w * 0.066f, h * 0.053f)
            val tlRadius = w * 0.202f
            val tlStroke = 18.dp.toPx()

            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        Color(0xFF3B82F6).copy(alpha = 0.65f),
                        Color(0xFF60A5FA).copy(alpha = 0.85f),
                        Color(0xFF93C5FD).copy(alpha = 0.5f),
                        Color(0xFF2563EB).copy(alpha = 0.65f)
                    ),
                    center = tlCenter
                ),
                radius = tlRadius,
                center = tlCenter,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = tlStroke)
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.85f),
                radius = tlRadius + tlStroke / 2f,
                center = tlCenter,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.8.dp.toPx())
            )

            // 2. Middle-right floating 3D orb
            val mrCenter = Offset(w * 0.877f, h * 0.267f)
            val mrRadius = w * 0.102f

            drawCircle(
                color = Color(0xFF8CA5C8).copy(alpha = 0.40f),
                radius = mrRadius,
                center = Offset(mrCenter.x + 6.dp.toPx(), mrCenter.y + 10.dp.toPx())
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.95f),
                        Color(0xFFBDD2F2),
                        Color(0xFF8BA9D6)
                    ),
                    center = Offset(mrCenter.x - mrRadius * 0.35f, mrCenter.y - mrRadius * 0.35f),
                    radius = mrRadius * 1.25f
                ),
                radius = mrRadius,
                center = mrCenter
            )

            // 3. Bottom-left concentric ring arc
            val blCenter = Offset(w * 0.169f, h * 0.896f)
            val blRadius = w * 0.156f
            val blStroke = 16.dp.toPx()

            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        Color(0xFF3B82F6).copy(alpha = 0.6f),
                        Color(0xFF60A5FA).copy(alpha = 0.8f),
                        Color(0xFF93C5FD).copy(alpha = 0.45f),
                        Color(0xFF2563EB).copy(alpha = 0.6f)
                    ),
                    center = blCenter
                ),
                radius = blRadius,
                center = blCenter,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = blStroke)
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.85f),
                radius = blRadius + blStroke / 2f,
                center = blCenter,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.8.dp.toPx())
            )
        }

        content()
    }
}
