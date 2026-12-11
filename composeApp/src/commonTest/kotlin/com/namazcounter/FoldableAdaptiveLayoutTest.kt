package com.namazcounter

import com.namazcounter.ui.DeviceFoldInfo
import com.namazcounter.ui.FoldPosture
import com.namazcounter.ui.WindowWidthTier
import com.namazcounter.ui.computeAdaptiveLayoutSpec
import com.namazcounter.ui.isHingeAngleHalfOpened
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FoldableAdaptiveLayoutTest {

    @Test
    fun narrowFoldableCoverScreenUsesCompactCoverTierWithTightPadding() {
        // Galaxy Z Fold outer cover display (~344x820dp)
        val spec = computeAdaptiveLayoutSpec(widthDp = 344f, heightDp = 820f)
        assertEquals(WindowWidthTier.COMPACT_COVER, spec.widthTier)
        assertEquals(FoldPosture.FLAT, spec.foldPosture)
        assertFalse(spec.isDualPane)
        assertFalse(spec.isTabletopSplit)
        assertEquals(12f, spec.horizontalPaddingDp)
        assertEquals(0f, spec.hingeGapDp)
    }

    @Test
    fun standardPhonePortraitAndLandscapeStaySinglePane() {
        val portrait = computeAdaptiveLayoutSpec(widthDp = 393f, heightDp = 852f)
        assertEquals(WindowWidthTier.COMPACT, portrait.widthTier)
        assertFalse(portrait.isDualPane)
        assertFalse(portrait.isCompactHeight)
        assertFalse(portrait.isTabletopSplit)

        // Compact phone rotated landscape (e.g. 580x360dp and modern wide phone 852x393dp)
        val landscapeCompact = computeAdaptiveLayoutSpec(widthDp = 580f, heightDp = 360f)
        assertEquals(WindowWidthTier.COMPACT, landscapeCompact.widthTier)
        assertTrue(landscapeCompact.isCompactHeight)
        assertFalse(landscapeCompact.isDualPane)

        val widePhoneLandscape = computeAdaptiveLayoutSpec(widthDp = 852f, heightDp = 393f)
        assertEquals(WindowWidthTier.EXPANDED, widePhoneLandscape.widthTier)
        assertTrue(widePhoneLandscape.isCompactHeight)
        assertFalse(widePhoneLandscape.isDualPane)
        assertFalse(widePhoneLandscape.isTabletopSplit)
    }

    @Test
    fun unfoldedGalaxyZFoldPixelFoldAndIPhoneDuoEnableDualPaneWithHingeSafeGutter() {
        // Galaxy Z Fold / Pixel Fold unfolded inner portrait (~673x841dp)
        val zFoldFlat = computeAdaptiveLayoutSpec(widthDp = 673f, heightDp = 841f)
        assertEquals(WindowWidthTier.MEDIUM_FOLDABLE, zFoldFlat.widthTier)
        assertEquals(FoldPosture.FLAT, zFoldFlat.foldPosture)
        assertTrue(zFoldFlat.isDualPane)
        assertFalse(zFoldFlat.isTabletopSplit)
        assertTrue(zFoldFlat.hingeGapDp >= 24f)

        // iPhone Duo unfolded dual-screen (~720x820dp)
        val iphoneDuo = computeAdaptiveLayoutSpec(widthDp = 720f, heightDp = 820f)
        assertEquals(WindowWidthTier.MEDIUM_FOLDABLE, iphoneDuo.widthTier)
        assertTrue(iphoneDuo.isDualPane)
        assertFalse(iphoneDuo.isTabletopSplit)
        assertTrue(iphoneDuo.hingeGapDp >= 24f)
    }

    @Test
    fun bookHalfOpenedFoldableKeepsDualPaneAndWidensHingeGutter() {
        val foldInfo = DeviceFoldInfo(isHalfOpened = true, hingeAngleDeg = 115f, hasHardwareHinge = true)
        val spec = computeAdaptiveLayoutSpec(widthDp = 717f, heightDp = 841f, foldInfo = foldInfo)
        assertEquals(FoldPosture.BOOK, spec.foldPosture)
        assertTrue(spec.isDualPane)
        assertFalse(spec.isTabletopSplit)
        assertFalse(spec.isWideTabletopDashboard)
        assertEquals(28f, spec.hingeGapDp)
        // Book mode MUST split 50/50 over the vertical physical hinge so neither pane crosses the crease
        assertEquals(1f, spec.primaryPaneWeight)
        assertEquals(1f, spec.secondaryPaneWeight)
        assertTrue(spec.dashboardScale in 0.86f..1.12f)
    }

    @Test
    fun tabletopHalfOpenedOnBookFoldableAndClamshellEnablesTopBottomSplit() {
        val foldInfo = DeviceFoldInfo(isHalfOpened = true, hingeAngleDeg = 105f, hasHardwareHinge = true)

        // Galaxy Z Fold / Pixel Fold rotated landscape & half-opened on prayer mat (841x717dp)
        val bookTabletop = computeAdaptiveLayoutSpec(widthDp = 841f, heightDp = 717f, foldInfo = foldInfo)
        assertEquals(FoldPosture.TABLETOP, bookTabletop.foldPosture)
        assertTrue(bookTabletop.isTabletopSplit)
        assertTrue(bookTabletop.isWideTabletopDashboard)
        assertFalse(bookTabletop.isDualPane)
        assertEquals(28f, bookTabletop.hingeGapDp)
        assertEquals(1f, bookTabletop.primaryPaneWeight)
        assertEquals(1f, bookTabletop.secondaryPaneWeight)
        assertTrue(bookTabletop.dashboardScale in 0.86f..1.12f)

        // Galaxy Z Flip / Razr clamshell half-opened upright on prayer mat (412x892dp)
        val clamshellTabletop = computeAdaptiveLayoutSpec(widthDp = 412f, heightDp = 892f, foldInfo = foldInfo)
        assertEquals(FoldPosture.TABLETOP, clamshellTabletop.foldPosture)
        assertTrue(clamshellTabletop.isTabletopSplit)
        assertFalse(clamshellTabletop.isWideTabletopDashboard)
        assertFalse(clamshellTabletop.isDualPane)
        assertEquals(28f, clamshellTabletop.hingeGapDp)
        assertEquals(1f, clamshellTabletop.primaryPaneWeight)
        assertEquals(1f, clamshellTabletop.secondaryPaneWeight)
        assertTrue(clamshellTabletop.dashboardScale in 0.86f..1.12f)
    }

    @Test
    fun expandedTabletUsesAsymmetricCameraSplitWhileUnfoldedFoldableStaysSymmetric() {
        // Wide flat tablet without hinge (1180x820dp, aspect 1.44 > 1.35) gives camera extra viewport weight
        val tablet = computeAdaptiveLayoutSpec(widthDp = 1180f, heightDp = 820f)
        assertEquals(WindowWidthTier.EXPANDED, tablet.widthTier)
        assertTrue(tablet.isDualPane)
        assertFalse(tablet.isTabletopSplit)
        assertEquals(1120f, tablet.contentMaxWidthDp)
        assertEquals(24f, tablet.horizontalPaddingDp)
        assertEquals(1.25f, tablet.primaryPaneWeight)
        assertEquals(0.75f, tablet.secondaryPaneWeight)
        assertTrue(tablet.dashboardScale in 0.86f..1.12f)

        // Wide flat unfolded foldable with physical hardware hinge stays symmetric 50/50 over center crease
        val wideFoldableFlat = computeAdaptiveLayoutSpec(
            widthDp = 900f,
            heightDp = 700f,
            foldInfo = DeviceFoldInfo(isHalfOpened = false, hingeAngleDeg = 180f, hasHardwareHinge = true),
        )
        assertEquals(1f, wideFoldableFlat.primaryPaneWeight)
        assertEquals(1f, wideFoldableFlat.secondaryPaneWeight)

        // Unfolded iPhone Duo stays symmetric 50/50 and sets isDuoFormFactor = true
        val iphoneDuo = computeAdaptiveLayoutSpec(widthDp = 720f, heightDp = 820f)
        assertTrue(iphoneDuo.isDuoFormFactor)
        assertEquals(1f, iphoneDuo.primaryPaneWeight)
        assertEquals(1f, iphoneDuo.secondaryPaneWeight)
    }

    @Test
    fun hingeAngleHysteresisPreventsBoundaryFlicker() {
        // Closed / flat start: requires entering [45, 145]
        assertFalse(isHingeAngleHalfOpened(angleDeg = 178f, wasHalfOpened = false))
        assertFalse(isHingeAngleHalfOpened(angleDeg = 148f, wasHalfOpened = false))
        assertTrue(isHingeAngleHalfOpened(angleDeg = 110f, wasHalfOpened = false))

        // Already half-opened: holds steady through minor jitter up to 152° or down to 35°
        assertTrue(isHingeAngleHalfOpened(angleDeg = 150f, wasHalfOpened = true))
        assertTrue(isHingeAngleHalfOpened(angleDeg = 40f, wasHalfOpened = true))
        assertFalse(isHingeAngleHalfOpened(angleDeg = 160f, wasHalfOpened = true))
        assertFalse(isHingeAngleHalfOpened(angleDeg = 20f, wasHalfOpened = true))
        // Non-finite values preserve previous state safely
        assertTrue(isHingeAngleHalfOpened(angleDeg = Float.NaN, wasHalfOpened = true))
        assertFalse(isHingeAngleHalfOpened(angleDeg = Float.POSITIVE_INFINITY, wasHalfOpened = false))
    }
}
