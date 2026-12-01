package com.namazcounter.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * Design system tokens supporting both:
 * 1. Dark Mode: Rich Nocturnal Sanctuary Background (Obsidian & Midnight Indigo with
 *    luminous 3D celestial orbs matching the user's reference design)
 * 2. Light Mode: Soft Porcelain Daylight Studio Canvas with 3D sky-aqua spheres
 * Combined with authentic frosted glassmorphic card styling (semi-transparent glass,
 * specular rim highlights, porcelain sub-pills, and radiant cyan buttons).
 */
object AppTheme {
    private const val PREF_IS_DARK = "app_theme_is_dark"

    // Current Theme State (defaults to Dark Studio mode, persisted)
    var isDark by mutableStateOf(com.namazcounter.platform.AppPreferences.getBoolean(PREF_IS_DARK, true))

    fun toggleTheme() {
        isDark = !isDark
        com.namazcounter.platform.AppPreferences.setBoolean(PREF_IS_DARK, isDark)
    }

    // 1. Rich Nocturnal Sanctuary Background Canvas
    val BackgroundDark: Color
        get() = if (isDark) Color(0xFF060913) else Color(0xFFF0F9FF)

    val SlateDark: Color
        get() = if (isDark) Color(0xFF0B1424) else Color(0xFFE0F2FE)

    val ObsidianBlack: Color
        get() = if (isDark) Color(0xFF03060C) else Color(0xFFBAE6FD)

    val CelestialIndigo = Color(0xFF1E3A5F)
    val CelestialSapphire = Color(0xFF0F253C)
    val CelestialAura = Color(0xFF071524)

    val SpotlightBeam: Color
        get() = if (isDark) Color(0xFF38BDF8) else Color(0xFFFFFFFF)

    val SpotlightMid: Color
        get() = if (isDark) Color(0xFF1E3A5F) else Color(0xFFE2E8F0)

    val AmbientBounce: Color
        get() = if (isDark) Color(0xFF0A1E33) else Color(0xFF94A3B8)

    val BackgroundBrush: Brush
        get() = if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF060913),
                    Color(0xFF0B1424),
                    Color(0xFF03060C)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFFF0F9FF),
                    Color(0xFFE0F2FE),
                    Color(0xFFBAE6FD)
                )
            )
        }

    // 2. Frosted Glass Cards (The true frosted glass styling from reference design)
    val NeoGlassBackground: Color
        get() = if (isDark) Color(0xFF122033).copy(alpha = 0.45f) else Color.White.copy(alpha = 0.65f)

    val NeoGlassBackgroundBrush: Brush
        get() = if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF18263C).copy(alpha = 0.50f),
                    Color(0xFF0C1625).copy(alpha = 0.40f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.78f),
                    Color.White.copy(alpha = 0.50f)
                )
            )
        }

    val NeoGlassCamera: Color
        get() = if (isDark) Color(0xFF0A1422).copy(alpha = 0.68f) else Color.White.copy(alpha = 0.78f)

    val NeoDockBackground: Color
        get() = if (isDark) Color(0xFF0E1A2B).copy(alpha = 0.65f) else Color.White.copy(alpha = 0.82f)

    // 3. Frosted Porcelain Sub-Cards & Pills (Matching inner input capsules from reference design)
    val PillBackground: Color
        get() = if (isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.82f)

    val PillBorder: Color
        get() = if (isDark) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.90f)

    // 4. Vibrant Aqua & Cyan Accents
    val NeonCyan = Color(0xFF00F0FF)
    val NeonCyanCore = Color(0xFF38BDF8)
    val NeonCyanGlow = Color(0xFF00F0FF).copy(alpha = 0.50f)
    val NeonCyanSoft = Color(0xFF00E5FF).copy(alpha = 0.18f)

    // 5. Electric Blue / Cyan Gradient & Button Tokens (From reference design)
    val ElectricBlueTop = Color(0xFF38BDF8)
    val ElectricBlueBottom = Color(0xFF0284C7)
    val ElectricBlueShadow = Color(0xFF0284C7)

    val ElectricBlueGradient = Brush.horizontalGradient(
        colors = listOf(
            Color(0xFF38BDF8),
            Color(0xFF0284C7)
        )
    )

    // 6. Status Accents
    val AccentEmerald = Color(0xFF10B981)
    val AccentAmber = Color(0xFFF59E0B)
    val AccentRose = Color(0xFFF43F5E)

    // 7. Dynamic Typography (Ensuring 100% crisp legibility across both Dark & Light modes)
    val TextPrimary: Color
        get() = if (isDark) Color(0xFFF8FAFC) else Color(0xFF0F172A)

    val TextSecondary: Color
        get() = if (isDark) Color(0xFF94A3B8) else Color(0xFF334155)

    val TextMuted: Color
        get() = if (isDark) Color(0xFF64748B) else Color(0xFF64748B)

    val TextWhite = Color(0xFFFFFFFF)

    // Dynamic aliases for backward compatibility with existing screen code
    val TextDark: Color
        get() = if (isDark) Color(0xFFF8FAFC) else Color(0xFF0F172A)

    val TextSlate: Color
        get() = if (isDark) Color(0xFF94A3B8) else Color(0xFF334155)

    val GlassSurface: Color
        get() = NeoGlassBackground

    val GlassSurfacePill: Color
        get() = PillBackground

    val PrimaryGradient: Brush
        get() = ElectricBlueGradient

    // 8. Frosted Glass Perimeter Rim Stroke
    val GlassStroke: Brush
        get() = if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.45f),
                    Color(0xFF38BDF8).copy(alpha = 0.22f),
                    Color.White.copy(alpha = 0.08f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.90f),
                    Color(0xFF38BDF8).copy(alpha = 0.35f),
                    Color.White.copy(alpha = 0.50f)
                )
            )
        }

    val NeonRimGradient: Brush
        get() = if (isDark) {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.45f),
                    Color.Transparent,
                    Color(0xFF00F0FF).copy(alpha = 0.90f)
                )
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.90f),
                    Color.White.copy(alpha = 0.45f),
                    Color(0xFF0284C7).copy(alpha = 0.85f)
                )
            )
        }
}
