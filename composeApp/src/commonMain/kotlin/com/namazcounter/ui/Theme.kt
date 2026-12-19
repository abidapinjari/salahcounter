package com.namazcounter.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * Design system tokens supporting both:
 * 1. Dark Mode: Serene Nocturnal Mosque Sanctuary (velvet midnight-emerald & deep sapphire
 *    with subtle warm lantern gold and moonlight accents)
 * 2. Light Mode: Sunlit Courtyard Alabaster (warm ivory-limestone & soft celadon mist
 *    with refined sapphire-teal and antique gold accents)
 */
object AppTheme {
    private const val PREF_IS_DARK = "app_theme_is_dark"

    // Shared Motion Tokens — subtle ease-in-out cubic-bezier for fluid, natural transitions
    val SubtleEaseInOut = CubicBezierEasing(0.42f, 0.0f, 0.58f, 1.0f)
    const val MotionFastMs = 240
    const val MotionStandardMs = 340
    const val MotionSlowMs = 440

    // Current Theme State (defaults to Dark Sanctuary mode, persisted)
    var isDark by mutableStateOf(com.namazcounter.platform.AppPreferences.getBoolean(PREF_IS_DARK, true))

    fun toggleTheme() {
        isDark = !isDark
        com.namazcounter.platform.AppPreferences.setBoolean(PREF_IS_DARK, isDark)
    }

    // 1. Sanctuary Background Canvas Tokens
    val BackgroundDark: Color
        get() = if (isDark) Color(0xFF060E14) else Color(0xFFF7F5F0)

    val SlateDark: Color
        get() = if (isDark) Color(0xFF0B1922) else Color(0xFFEEF3F0)

    val ObsidianBlack: Color
        get() = if (isDark) Color(0xFF04090E) else Color(0xFFE2ECE8)

    val CelestialIndigo = Color(0xFF132D3E)
    val CelestialSapphire = Color(0xFF0D2332)
    val CelestialAura = Color(0xFF071620)

    // Warm Lantern Gold & Sanctuary Teal Accents
    val SanctuaryGold: Color
        get() = if (isDark) Color(0xFFE5C07B) else Color(0xFFB58938)

    val SanctuaryTeal: Color
        get() = if (isDark) Color(0xFF2DD4BF) else Color(0xFF0F766E)

    val SpotlightBeam: Color
        get() = if (isDark) Color(0xFFE5C07B) else Color(0xFFFFFBEB)

    val SpotlightMid: Color
        get() = if (isDark) Color(0xFF133342) else Color(0xFFE6EFEA)

    val AmbientBounce: Color
        get() = if (isDark) Color(0xFF09222C) else Color(0xFFCBD9D3)

    val BackgroundBrush: Brush
        get() = if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF07131B),
                    Color(0xFF0B1C26),
                    Color(0xFF07121A),
                    Color(0xFF04090E)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFFFAF8F4),
                    Color(0xFFF2F6F3),
                    Color(0xFFE6F0EC)
                )
            )
        }

    // 2. Frosted Architectural Glass Cards
    val NeoGlassBackground: Color
        get() = if (isDark) Color(0xFF0E1E2A).copy(alpha = 0.62f) else Color.White.copy(alpha = 0.78f)

    val NeoGlassBackgroundBrush: Brush
        get() = if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF132736).copy(alpha = 0.66f),
                    Color(0xFF0A1721).copy(alpha = 0.58f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.88f),
                    Color(0xFFF8FAF9).copy(alpha = 0.72f)
                )
            )
        }

    val NeoGlassCamera: Color
        get() = if (isDark) Color(0xFF08141D).copy(alpha = 0.70f) else Color.White.copy(alpha = 0.82f)

    val NeoDockBackground: Color
        get() = if (isDark) Color(0xFF0C1B26).copy(alpha = 0.74f) else Color.White.copy(alpha = 0.86f)

    // 3. Frosted Sub-Cards & Pills
    val PillBackground: Color
        get() = if (isDark) Color(0xFF152A38).copy(alpha = 0.60f) else Color.White.copy(alpha = 0.88f)

    val PillBorder: Color
        get() = if (isDark) Color(0xFFE5C07B).copy(alpha = 0.22f) else Color(0xFFCBD5E1).copy(alpha = 0.80f)

    // 4. Luminous Teal / Cyan Accents
    val NeonCyan = Color(0xFF2DD4BF)
    val NeonCyanCore = Color(0xFF38BDF8)
    val NeonCyanGlow = Color(0xFF2DD4BF).copy(alpha = 0.42f)
    val NeonCyanSoft = Color(0xFF2DD4BF).copy(alpha = 0.16f)

    // 5. Primary Action Gradient (Refined Sapphire-Teal Jewel Tone)
    val ElectricBlueTop = Color(0xFF2DD4BF)
    val ElectricBlueBottom = Color(0xFF0284C7)
    val ElectricBlueShadow = Color(0xFF0F766E)

    val ElectricBlueGradient = Brush.horizontalGradient(
        colors = listOf(
            Color(0xFF14B8A6),
            Color(0xFF0284C7)
        )
    )

    // 6. Status Accents
    val AccentEmerald = Color(0xFF10B981)
    val AccentAmber = Color(0xFFF59E0B)
    val AccentRose = Color(0xFFF43F5E)

    // 7. Dynamic Typography (Crisp legibility across Dark & Light modes)
    val TextPrimary: Color
        get() = if (isDark) Color(0xFFF8FAFC) else Color(0xFF0F1D26)

    val TextSecondary: Color
        get() = if (isDark) Color(0xFFA8BCC8) else Color(0xFF425866)

    val TextMuted: Color
        get() = if (isDark) Color(0xFF6B8494) else Color(0xFF64748B)

    val TextWhite = Color(0xFFFFFFFF)

    // Action Graph canvas tokens (dark sanctuary & sunlit alabaster parity)
    val GraphSurface: Color
        get() = if (isDark) Color(0xFF0A141D) else Color(0xFFFFFFFF)

    val GraphGrid: Color
        get() = if (isDark) Color(0xFF1E293B) else Color(0xFFCBD5E1)

    val GraphFrame: Color
        get() = if (isDark) Color(0xFF334155) else Color(0xFF94A3B8)

    val GraphCursor: Color
        get() = if (isDark) Color(0xFFFFFFFF) else Color(0xFF0F172A)

    // Dynamic aliases for backward compatibility with existing screen code
    val TextDark: Color
        get() = if (isDark) Color(0xFFF8FAFC) else Color(0xFF0F1D26)

    val TextSlate: Color
        get() = if (isDark) Color(0xFFA8BCC8) else Color(0xFF425866)

    val GlassSurface: Color
        get() = NeoGlassBackground

    val GlassSurfacePill: Color
        get() = PillBackground

    val PrimaryGradient: Brush
        get() = ElectricBlueGradient

    // 8. Frosted Glass Perimeter Rim Stroke (subtle warm champagne & teal sheen)
    val GlassStroke: Brush
        get() = if (isDark) {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFFE5C07B).copy(alpha = 0.34f),
                    Color(0xFF2DD4BF).copy(alpha = 0.18f),
                    Color.White.copy(alpha = 0.08f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.95f),
                    Color(0xFF0F766E).copy(alpha = 0.16f),
                    Color(0xFFB58938).copy(alpha = 0.18f)
                )
            )
        }

    val NeonRimGradient: Brush
        get() = if (isDark) {
            Brush.linearGradient(
                colors = listOf(
                    Color(0xFFE5C07B).copy(alpha = 0.42f),
                    Color.Transparent,
                    Color(0xFF2DD4BF).copy(alpha = 0.72f)
                )
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.95f),
                    Color(0xFFB58938).copy(alpha = 0.25f),
                    Color(0xFF0F766E).copy(alpha = 0.60f)
                )
            )
        }
}
