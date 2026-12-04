package com.namazcounter.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme

object WearPalette {
    val OledBlack = Color(0xFF000000)
    val SurfaceDark = Color(0xFF121C2B)
    val SurfaceElevated = Color(0xFF1A283D)
    val CyanPrimary = Color(0xFF38BDF8)
    val CyanDeep = Color(0xFF0284C7)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val WarningAmber = Color(0xFFF59E0B)
    val RecordingRed = Color(0xFFEF4444)
    val CompletedEmerald = Color(0xFF34D399)
}

private val NamazWearColors = Colors(
    primary = WearPalette.CyanPrimary,
    primaryVariant = WearPalette.CyanDeep,
    secondary = WearPalette.CompletedEmerald,
    secondaryVariant = WearPalette.CyanDeep,
    background = WearPalette.OledBlack,
    surface = WearPalette.SurfaceDark,
    error = WearPalette.RecordingRed,
    onPrimary = WearPalette.OledBlack,
    onSecondary = WearPalette.OledBlack,
    onBackground = WearPalette.TextPrimary,
    onSurface = WearPalette.TextPrimary,
    onSurfaceVariant = WearPalette.TextSecondary,
    onError = WearPalette.TextPrimary,
)

@Composable
fun NamazWearTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colors = NamazWearColors,
        content = content,
    )
}
