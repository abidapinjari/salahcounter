package com.namazcounter.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Translucent Frosted Glass Card with a refined gradient rim and subtle ambient depth.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    backgroundColor: Color = AppTheme.GlassSurface,
    borderBrush: Brush = AppTheme.GlassStroke,
    borderWidth: Dp = 1.dp,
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

    Box(
        modifier = modifier
            .clip(shape)
            .background(backgroundColor)
            .border(borderWidth, borderBrush, shape)
            .then(clickMod),
        content = content
    )
}

/**
 * Primary Glowing Action Button with emerald-cyan gradient and floating drop glow.
 */
@Composable
fun GlowingButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 54.dp,
    showArrow: Boolean = false,
    gradient: Brush = AppTheme.PrimaryGradient,
    glowColor: Color = Color(0xFF10B981),
    enabled: Boolean = true
) {
    Box(
        modifier = modifier
            .height(height)
            .coloredShadow(
                color = glowColor,
                alpha = if (enabled) 0.45f else 0.15f,
                borderRadius = height / 2,
                shadowRadius = 18.dp,
                offsetY = 6.dp
            )
            .clip(RoundedCornerShape(height / 2))
            .background(gradient)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 24.dp)
        ) {
            Text(
                text = text,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.3.sp
            )

            if (showArrow) {
                Spacer(Modifier.width(8.dp))
                ArrowForwardIcon(Modifier.size(16.dp), tint = Color.White)
            }
        }
    }
}

/**
 * Translucent Frosted Glass Button (e.g. Back, Flip Camera, Secondary Actions).
 */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    textColor: Color = AppTheme.TextPrimary,
    backgroundColor: Color = AppTheme.GlassSurfacePill,
    shape: Shape = RoundedCornerShape(22.dp),
    leadingIcon: (@Composable () -> Unit)? = null
) {
    Box(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(backgroundColor)
            .border(1.dp, AppTheme.GlassStroke, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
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
                color = textColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/**
 * Animated expanding pill page indicator dots for multi-step onboarding.
 */
@Composable
fun AnimatedPageIndicator(
    pageCount: Int,
    currentPage: Int,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(pageCount) { index ->
            val isSelected = index == currentPage
            val targetWidth = if (isSelected) 28.dp else 8.dp
            val animatedWidth by animateDpAsState(
                targetValue = targetWidth,
                animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing)
            )

            Box(
                modifier = Modifier
                    .height(8.dp)
                    .width(animatedWidth)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) {
                            AppTheme.PrimaryGradient
                        } else {
                            Brush.linearGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.65f),
                                    Color.White.copy(alpha = 0.45f)
                                )
                            )
                        }
                    )
                    .border(
                        1.dp,
                        if (isSelected) Color.White.copy(alpha = 0.60f) else Color.White.copy(alpha = 0.85f),
                        CircleShape
                    )
            )
        }
    }
}

/**
 * Live pulsing vision indicator dot with gentle breathing scale animation.
 */
@Composable
fun LivePulsingIndicator(
    active: Boolean,
    modifier: Modifier = Modifier,
    activeColor: Color = AppTheme.AccentEmerald,
    inactiveColor: Color = AppTheme.AccentAmber
) {
    val infiniteTransition = rememberInfiniteTransition()
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.9f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        )
    )

    val color = if (active) activeColor else inactiveColor

    Box(modifier = modifier.size(14.dp), contentAlignment = Alignment.Center) {
        if (active) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .scale(pulseScale)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.25f))
            )
        }
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
}
