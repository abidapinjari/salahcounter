package com.namazcounter.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import com.namazcounter.domain.isIPhoneDuoFormFactor

/**
 * Width classes aligned with Material 3 adaptive breakpoints plus a dedicated
 * narrow cover-screen tier for folded outer displays (e.g. Galaxy Z Fold cover ~344dp).
 */
enum class WindowWidthTier {
    COMPACT_COVER,   // < 360dp (narrow foldable outer cover display)
    COMPACT,         // 360dp..599dp (standard phones & unfolded clamshells)
    MEDIUM_FOLDABLE, // 600dp..839dp (unfolded Z Fold / Pixel Fold / iPhone Duo / Split View)
    EXPANDED,        // >= 840dp (wide unfolded landscape foldables & tablets)
}

/**
 * Physical hinge / dual-screen posture classification for Android foldables and iPhone Duo.
 */
enum class FoldPosture {
    /** Flat single-plane posture (normal phones, flat unfolded foldables, tablets). */
    FLAT,
    /** Half-opened horizontal fold (clamshell Z Flip or landscape Z Fold / Pixel Fold on a prayer mat). */
    TABLETOP,
    /** Half-opened vertical fold (book-style foldable held open like a book). */
    BOOK,
}

/**
 * Live hardware fold telemetry emitted by platform posture listeners.
 * On Android API 30+ this is driven by [android.hardware.Sensor.TYPE_HINGE_ANGLE] without extra dependencies.
 */
data class DeviceFoldInfo(
    val isHalfOpened: Boolean = false,
    val hingeAngleDeg: Float? = null,
    val hasHardwareHinge: Boolean = false,
    val hingeOrientationIsHorizontal: Boolean? = null,
)

/**
 * Deterministic adaptive layout specification shared across Home, Session, Onboarding, and Settings.
 * Guarantees hinge-safe center gutters on unfolded foldables / iPhone Duo, exact 50/50 physical
 * hinge alignment in Book & Tabletop postures, and smooth split-pane dashboard scaling.
 */
data class AdaptiveLayoutSpec(
    val widthTier: WindowWidthTier,
    val foldPosture: FoldPosture,
    val isCompactHeight: Boolean,
    val isDualPane: Boolean,
    val isTabletopSplit: Boolean,
    val hingeGapDp: Float,
    val contentMaxWidthDp: Float,
    val horizontalPaddingDp: Float,
    val primaryPaneWeight: Float = 1f,
    val secondaryPaneWeight: Float = 1f,
    val isWideTabletopDashboard: Boolean = false,
    val dashboardScale: Float = 1f,
    val isDuoFormFactor: Boolean = false,
)

/**
 * Pure hysteresis classifier for hardware hinge angle readings (degrees, 0..180).
 * Prevents layout flicker when resting near the 45° or 145° half-open boundaries.
 */
fun isHingeAngleHalfOpened(
    angleDeg: Float,
    wasHalfOpened: Boolean,
): Boolean {
    if (!angleDeg.isFinite()) return wasHalfOpened
    return if (wasHalfOpened) {
        angleDeg in 35f..152f
    } else {
        angleDeg in 45f..145f
    }
}

/**
 * Computes the canonical adaptive layout specification from available container dimensions
 * and live hardware fold posture. Pure Kotlin so every device form factor is unit-testable.
 */
fun computeAdaptiveLayoutSpec(
    widthDp: Float,
    heightDp: Float,
    foldInfo: DeviceFoldInfo = DeviceFoldInfo(),
): AdaptiveLayoutSpec {
    val safeW = widthDp.coerceAtLeast(1f)
    val safeH = heightDp.coerceAtLeast(1f)
    val aspectRatio = safeW / safeH

    val widthTier = when {
        safeW < 360f -> WindowWidthTier.COMPACT_COVER
        safeW < 600f -> WindowWidthTier.COMPACT
        safeW < 840f -> WindowWidthTier.MEDIUM_FOLDABLE
        else -> WindowWidthTier.EXPANDED
    }

    val isCompactHeight = safeH < 520f

    val foldPosture = when {
        !foldInfo.isHalfOpened -> FoldPosture.FLAT
        foldInfo.hingeOrientationIsHorizontal != null -> {
            if (foldInfo.hingeOrientationIsHorizontal) {
                if (!isCompactHeight) FoldPosture.TABLETOP else FoldPosture.FLAT
            } else {
                if (!isCompactHeight && safeW >= 600f) FoldPosture.BOOK else FoldPosture.FLAT
            }
        }
        safeW < 600f -> {
            // Clamshell foldables (e.g. Z Flip / Razr): hinge runs horizontally across a tall screen.
            if (safeH >= 560f) FoldPosture.TABLETOP else FoldPosture.FLAT
        }
        safeW > safeH -> {
            // Book-style foldable rotated landscape & half-opened -> horizontal Tabletop Flex posture.
            if (!isCompactHeight) FoldPosture.TABLETOP else FoldPosture.FLAT
        }
        else -> {
            // Book-style foldable held upright & half-opened -> vertical Book posture.
            if (!isCompactHeight) FoldPosture.BOOK else FoldPosture.FLAT
        }
    }

    val isTabletopSplit = foldPosture == FoldPosture.TABLETOP && !isCompactHeight
    val isDualPane = !isTabletopSplit && !isCompactHeight &&
        (widthTier == WindowWidthTier.MEDIUM_FOLDABLE || widthTier == WindowWidthTier.EXPANDED)

    val hingeGapDp = when {
        isTabletopSplit || (foldPosture == FoldPosture.BOOK && isDualPane) -> 28f
        isDualPane -> 24f
        else -> 0f
    }

    val contentMaxWidthDp = when (widthTier) {
        WindowWidthTier.EXPANDED -> 1120f
        WindowWidthTier.MEDIUM_FOLDABLE -> 960f
        WindowWidthTier.COMPACT, WindowWidthTier.COMPACT_COVER -> 600f
    }

    val horizontalPaddingDp = when (widthTier) {
        WindowWidthTier.COMPACT_COVER -> 12f
        WindowWidthTier.COMPACT -> 18f
        WindowWidthTier.MEDIUM_FOLDABLE -> 20f
        WindowWidthTier.EXPANDED -> 24f
    }

    // Physical hinges (Tabletop, Book) and near-square unfolded foldables/Duo must split 50/50
    // so neither the camera viewfinder nor dashboard controls ever cross the center crease.
    // Wide flat tablets (aspect > 1.35 without a half-open hinge) give the camera viewport extra room.
    val isDuoFormFactor = isIPhoneDuoFormFactor(safeW, safeH)
    val useAsymmetricWideSplit = isDualPane &&
        foldPosture == FoldPosture.FLAT &&
        widthTier == WindowWidthTier.EXPANDED &&
        aspectRatio > 1.35f &&
        !foldInfo.hasHardwareHinge &&
        !isDuoFormFactor
    val primaryPaneWeight = if (useAsymmetricWideSplit) 1.25f else 1f
    val secondaryPaneWeight = if (useAsymmetricWideSplit) 0.75f else 1f

    // On wide landscape foldables in Tabletop Mode (e.g., Galaxy Z Fold / Pixel Fold 841x717dp),
    // the lower screen half is wide enough for a 2-column horizontal cockpit with zero scrolling.
    val isWideTabletopDashboard = isTabletopSplit && safeW >= 600f

    val dashboardPaneWidthDp = when {
        isTabletopSplit -> (safeW - horizontalPaddingDp * 2f).coerceAtLeast(240f)
        isDualPane -> {
            val usableW = (safeW.coerceAtMost(contentMaxWidthDp) - horizontalPaddingDp * 2f - hingeGapDp)
                .coerceAtLeast(240f)
            usableW * (secondaryPaneWeight / (primaryPaneWeight + secondaryPaneWeight))
        }
        else -> (safeW - horizontalPaddingDp * 2f).coerceAtLeast(240f)
    }
    val dashboardPaneHeightDp = when {
        isTabletopSplit -> ((safeH - hingeGapDp) * 0.5f).coerceAtLeast(220f)
        else -> safeH
    }
    val widthScale = when {
        dashboardPaneWidthDp < 330f -> 0.88f + ((dashboardPaneWidthDp - 260f).coerceAtLeast(0f) / 70f) * 0.08f
        dashboardPaneWidthDp > 420f -> 1.0f + ((dashboardPaneWidthDp - 420f).coerceAtMost(240f) / 240f) * 0.12f
        else -> 0.96f + ((dashboardPaneWidthDp - 330f) / 90f) * 0.04f
    }
    val heightScale = when {
        dashboardPaneHeightDp < 360f -> 0.88f + ((dashboardPaneHeightDp - 240f).coerceAtLeast(0f) / 120f) * 0.08f
        dashboardPaneHeightDp < 460f -> 0.96f + ((dashboardPaneHeightDp - 360f) / 100f) * 0.04f
        else -> 1.0f
    }
    val dashboardScale = minOf(widthScale, heightScale).coerceIn(0.86f, 1.12f)

    return AdaptiveLayoutSpec(
        widthTier = widthTier,
        foldPosture = foldPosture,
        isCompactHeight = isCompactHeight,
        isDualPane = isDualPane,
        isTabletopSplit = isTabletopSplit,
        hingeGapDp = hingeGapDp,
        contentMaxWidthDp = contentMaxWidthDp,
        horizontalPaddingDp = horizontalPaddingDp,
        primaryPaneWeight = primaryPaneWeight,
        secondaryPaneWeight = secondaryPaneWeight,
        isWideTabletopDashboard = isWideTabletopDashboard,
        dashboardScale = dashboardScale,
        isDuoFormFactor = isDuoFormFactor,
    )
}

fun computeAdaptiveLayoutSpec(
    maxWidth: Dp,
    maxHeight: Dp,
    foldInfo: DeviceFoldInfo = DeviceFoldInfo(),
): AdaptiveLayoutSpec = computeAdaptiveLayoutSpec(
    widthDp = maxWidth.value,
    heightDp = maxHeight.value,
    foldInfo = foldInfo,
)

/**
 * Observes platform-specific fold / hinge posture without introducing external dependencies.
 */
@Composable
expect fun rememberDeviceFoldInfo(): DeviceFoldInfo
