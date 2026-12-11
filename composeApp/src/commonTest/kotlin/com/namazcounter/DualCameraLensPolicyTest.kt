package com.namazcounter

import com.namazcounter.domain.ActivePhysicalLens
import com.namazcounter.domain.CameraLensMode
import com.namazcounter.domain.CloseRangeLensAutoSwitcher
import com.namazcounter.domain.Landmark
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.PoseIndex
import com.namazcounter.domain.isIPhoneDuoFormFactor
import com.namazcounter.ui.ArabicStrings
import com.namazcounter.ui.EnglishStrings
import com.namazcounter.ui.HindiStrings
import com.namazcounter.ui.UrduStrings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DualCameraLensPolicyTest {

    private fun poseWithSpan(
        minX: Float,
        maxX: Float,
        minY: Float,
        maxY: Float,
        nowMs: Long,
    ): PoseFrame {
        val midX = (minX + maxX) * 0.5f
        val shoulderY = minY + (maxY - minY) * 0.14f
        val hipY = minY + (maxY - minY) * 0.48f
        val kneeY = minY + (maxY - minY) * 0.74f
        val landmarks = MutableList(PoseIndex.COUNT) { Landmark(0f, 0f, 0f, visibility = 0f) }
        landmarks[PoseIndex.NOSE] = Landmark(midX, minY, visibility = 0.9f)
        landmarks[PoseIndex.LEFT_SHOULDER] = Landmark(minX, shoulderY, visibility = 0.9f)
        landmarks[PoseIndex.RIGHT_SHOULDER] = Landmark(maxX, shoulderY, visibility = 0.9f)
        landmarks[PoseIndex.LEFT_HIP] = Landmark(minX + 0.03f, hipY, visibility = 0.9f)
        landmarks[PoseIndex.RIGHT_HIP] = Landmark(maxX - 0.03f, hipY, visibility = 0.9f)
        landmarks[PoseIndex.LEFT_KNEE] = Landmark(minX + 0.03f, kneeY, visibility = 0.9f)
        landmarks[PoseIndex.RIGHT_KNEE] = Landmark(maxX - 0.03f, kneeY, visibility = 0.9f)
        landmarks[PoseIndex.LEFT_ANKLE] = Landmark(minX + 0.03f, maxY, visibility = 0.9f)
        landmarks[PoseIndex.RIGHT_ANKLE] = Landmark(maxX - 0.03f, maxY, visibility = 0.9f)
        return PoseFrame(landmarks, nowMs)
    }

    @Test
    fun lensModeCyclesAutoUltraWideWide() {
        assertEquals(CameraLensMode.ULTRA_WIDE, CameraLensMode.AUTO.next())
        assertEquals(CameraLensMode.WIDE, CameraLensMode.ULTRA_WIDE.next())
        assertEquals(CameraLensMode.AUTO, CameraLensMode.WIDE.next())
    }

    @Test
    fun iPhoneDuoFormFactorDetectsUnfoldedDuoAndNarrowCoverOnly() {
        assertTrue(isIPhoneDuoFormFactor(widthDp = 720f, heightDp = 820f))
        assertTrue(isIPhoneDuoFormFactor(widthDp = 673f, heightDp = 841f))
        assertTrue(isIPhoneDuoFormFactor(widthDp = 344f, heightDp = 820f))
        // Rotated narrow outer cover still identifies as compact cover Duo form factor
        assertTrue(isIPhoneDuoFormFactor(widthDp = 820f, heightDp = 344f))
        // Standard slab phones (portrait and landscape) are NOT iPhone Duo form factors
        assertFalse(isIPhoneDuoFormFactor(widthDp = 393f, heightDp = 852f))
        assertFalse(isIPhoneDuoFormFactor(widthDp = 430f, heightDp = 932f))
        assertFalse(isIPhoneDuoFormFactor(widthDp = 852f, heightDp = 393f))
        // Wide tablets MUST NOT be misclassified as iPhone Duo
        assertFalse(isIPhoneDuoFormFactor(widthDp = 1180f, heightDp = 820f))
        assertFalse(isIPhoneDuoFormFactor(widthDp = 1024f, heightDp = 768f))
    }

    @Test
    fun duoCloseRangeProactivelySwitchesToUltraWideAfterThreeConsecutiveFrames() {
        val switcher = CloseRangeLensAutoSwitcher()
        // SpanY = 0.78 (>= 0.74 Duo threshold) yet comfortably inside 0.05 edge margins (0.11..0.89)
        val closeDuoFrame = poseWithSpan(minX = 0.34f, maxX = 0.66f, minY = 0.11f, maxY = 0.89f, nowMs = 1_000L)

        // Standard non-Duo phone should remain on WIDE when no border clipping occurs
        val standardSwitcher = CloseRangeLensAutoSwitcher()
        repeat(5) { idx ->
            val res = standardSwitcher.evaluate(
                frame = closeDuoFrame,
                nowMs = 1_000L + idx * 50L,
                lensMode = CameraLensMode.AUTO,
                supportsUltraWide = true,
                isDuoFormFactor = false,
            )
            assertEquals(ActivePhysicalLens.WIDE, res.targetLens)
            assertFalse(res.switched)
        }

        // iPhone Duo switches proactively to ULTRA_WIDE on frame 3
        val d1 = switcher.evaluate(closeDuoFrame, 1_000L, CameraLensMode.AUTO, true, isDuoFormFactor = true)
        val d2 = switcher.evaluate(closeDuoFrame, 1_050L, CameraLensMode.AUTO, true, isDuoFormFactor = true)
        val d3 = switcher.evaluate(closeDuoFrame, 1_100L, CameraLensMode.AUTO, true, isDuoFormFactor = true)
        assertFalse(d1.switched)
        assertFalse(d2.switched)
        assertTrue(d3.switched)
        assertEquals(ActivePhysicalLens.ULTRA_WIDE, d3.targetLens)
        assertTrue(d3.autoSwitchedCloseRange)
    }

    @Test
    fun ultraWideHoldsAcrossHysteresisBeforeReturningToWide() {
        val switcher = CloseRangeLensAutoSwitcher()
        val closeFrame = poseWithSpan(minX = 0.30f, maxX = 0.70f, minY = 0.03f, maxY = 0.95f, nowMs = 1_000L)
        repeat(3) { idx ->
            switcher.evaluate(closeFrame, 1_000L + idx * 50L, CameraLensMode.AUTO, true, isDuoFormFactor = true)
        }
        assertEquals(ActivePhysicalLens.ULTRA_WIDE, switcher.currentLens)

        // Far frame (spanY = 0.36, spanX = 0.24, margins > 0.15) BEFORE 6_000ms hold elapsed stays ULTRA_WIDE
        val farFrame = poseWithSpan(minX = 0.38f, maxX = 0.62f, minY = 0.30f, maxY = 0.66f, nowMs = 3_000L)
        repeat(12) { idx ->
            val decision = switcher.evaluate(farFrame, 3_000L + idx * 50L, CameraLensMode.AUTO, true, isDuoFormFactor = true)
            assertEquals(ActivePhysicalLens.ULTRA_WIDE, decision.targetLens)
            assertFalse(decision.switched)
        }

        // Reset farRangeStreak with a mid-range frame so post-hold test verifies exact 10-frame hysteresis
        val midRangeFrame = poseWithSpan(minX = 0.30f, maxX = 0.70f, minY = 0.20f, maxY = 0.76f, nowMs = 7_900L)
        val midDecision = switcher.evaluate(midRangeFrame, 7_900L, CameraLensMode.AUTO, true, isDuoFormFactor = true)
        assertEquals(ActivePhysicalLens.ULTRA_WIDE, midDecision.targetLens)
        assertFalse(midDecision.switched)

        // Feed 9 consecutive far frames after MIN_ULTRA_WIDE_HOLD_MS -> MUST stay ULTRA_WIDE
        for (idx in 0 until 9) {
            val decision = switcher.evaluate(farFrame, 8_000L + idx * 50L, CameraLensMode.AUTO, true, isDuoFormFactor = true)
            assertEquals(ActivePhysicalLens.ULTRA_WIDE, decision.targetLens, "Frame ${idx + 1}/10 must hold ULTRA_WIDE")
            assertFalse(decision.switched)
        }
        // Single non-far frame interrupts and resets farRangeStreak back to 0
        val interruptDecision = switcher.evaluate(midRangeFrame, 8_500L, CameraLensMode.AUTO, true, isDuoFormFactor = true)
        assertEquals(ActivePhysicalLens.ULTRA_WIDE, interruptDecision.targetLens)
        assertFalse(interruptDecision.switched)

        // Now feed 9 far frames (all hold ULTRA_WIDE) and assert exact frame 10 switches back to WIDE
        for (idx in 0 until 9) {
            val decision = switcher.evaluate(farFrame, 8_600L + idx * 50L, CameraLensMode.AUTO, true, isDuoFormFactor = true)
            assertEquals(ActivePhysicalLens.ULTRA_WIDE, decision.targetLens, "Post-reset frame ${idx + 1}/10 must hold ULTRA_WIDE")
            assertFalse(decision.switched)
        }
        val tenthDecision = switcher.evaluate(farFrame, 9_100L, CameraLensMode.AUTO, true, isDuoFormFactor = true)
        assertTrue(tenthDecision.switched, "Exact 10th consecutive far frame after hold must switch back to WIDE")
        assertEquals(ActivePhysicalLens.WIDE, tenthDecision.targetLens)
        assertFalse(tenthDecision.autoSwitchedCloseRange)
    }

    @Test
    fun duoHorizontalSpanNonDuoClippingCooldownSparseLandmarksAndUnsupportedFallback() {
        // 1. Non-Duo phone switches to ULTRA_WIDE on frame 3 when worshipper clips border (shouldZoomOut)
        val nonDuo = CloseRangeLensAutoSwitcher()
        val clippedFrame = poseWithSpan(minX = 0.34f, maxX = 0.66f, minY = 0.02f, maxY = 0.72f, nowMs = 1_000L)
        assertFalse(nonDuo.evaluate(clippedFrame, 1_000L, CameraLensMode.AUTO, true, isDuoFormFactor = false).switched)
        assertFalse(nonDuo.evaluate(clippedFrame, 1_050L, CameraLensMode.AUTO, true, isDuoFormFactor = false).switched)
        val nonDuoThird = nonDuo.evaluate(clippedFrame, 1_100L, CameraLensMode.AUTO, true, isDuoFormFactor = false)
        assertTrue(nonDuoThird.switched)
        assertEquals(ActivePhysicalLens.ULTRA_WIDE, nonDuoThird.targetLens)
        assertTrue(nonDuoThird.autoSwitchedCloseRange)

        // 2. Duo horizontal spanX >= 0.68 (without vertical clipping) switches to ULTRA_WIDE on frame 3
        val duoHoriz = CloseRangeLensAutoSwitcher()
        val wideHorizontalFrame = poseWithSpan(minX = 0.14f, maxX = 0.84f, minY = 0.25f, maxY = 0.75f, nowMs = 1_000L)
        assertFalse(duoHoriz.evaluate(wideHorizontalFrame, 1_000L, CameraLensMode.AUTO, true, isDuoFormFactor = true).switched)
        assertFalse(duoHoriz.evaluate(wideHorizontalFrame, 1_050L, CameraLensMode.AUTO, true, isDuoFormFactor = true).switched)
        val duoHorizThird = duoHoriz.evaluate(wideHorizontalFrame, 1_100L, CameraLensMode.AUTO, true, isDuoFormFactor = true)
        assertTrue(duoHorizThird.switched)
        assertEquals(ActivePhysicalLens.ULTRA_WIDE, duoHorizThird.targetLens)

        // 3. SWITCH_COOLDOWN_MS (2_500ms) prevents immediate re-switching after a lens change
        val cooldownSwitcher = CloseRangeLensAutoSwitcher()
        assertTrue(cooldownSwitcher.evaluate(null, 1_000L, CameraLensMode.ULTRA_WIDE, true, true).switched)
        assertTrue(cooldownSwitcher.evaluate(null, 2_000L, CameraLensMode.WIDE, true, true).switched)
        // 3 close frames within 2_500ms cooldown (t = 2_100..2_200, elapsed = 200ms) must NOT switch yet
        repeat(3) { idx ->
            val res = cooldownSwitcher.evaluate(clippedFrame, 2_100L + idx * 50L, CameraLensMode.AUTO, true, true)
            assertFalse(res.switched, "Cooldown must block rapid bounce-back to ULTRA_WIDE")
            assertEquals(ActivePhysicalLens.WIDE, res.targetLens)
        }
        // Once >= 2_500ms elapsed since t = 2_000L (t = 4_500L), next close frame completes switch
        val postCooldown = cooldownSwitcher.evaluate(clippedFrame, 4_500L, CameraLensMode.AUTO, true, true)
        assertTrue(postCooldown.switched)
        assertEquals(ActivePhysicalLens.ULTRA_WIDE, postCooldown.targetLens)

        // 4. Forced fallback when supportsUltraWide transitions from true -> false while on ULTRA_WIDE
        val fallbackDecision = cooldownSwitcher.evaluate(null, 5_000L, CameraLensMode.AUTO, supportsUltraWide = false, isDuoFormFactor = true)
        assertTrue(fallbackDecision.switched, "Dropping ultra-wide capability while on ULTRA_WIDE must emit switch back to WIDE")
        assertEquals(ActivePhysicalLens.WIDE, fallbackDecision.targetLens)
        assertFalse(fallbackDecision.autoSwitchedCloseRange)

        // 5. Fewer than 4 visible landmarks keeps current lens stable and resets streak
        val sparseLandmarks = MutableList(PoseIndex.COUNT) { Landmark(0f, 0f, 0f, visibility = 0f) }
        sparseLandmarks[PoseIndex.NOSE] = Landmark(0.5f, 0.01f, visibility = 0.9f)
        sparseLandmarks[PoseIndex.LEFT_SHOULDER] = Landmark(0.1f, 0.1f, visibility = 0.9f)
        sparseLandmarks[PoseIndex.RIGHT_SHOULDER] = Landmark(0.9f, 0.1f, visibility = 0.9f)
        val sparseFrame = PoseFrame(sparseLandmarks, 6_000L)
        val sparseSwitcher = CloseRangeLensAutoSwitcher()
        repeat(5) { idx ->
            val res = sparseSwitcher.evaluate(sparseFrame, 6_000L + idx * 50L, CameraLensMode.AUTO, true, true)
            assertFalse(res.switched)
            assertEquals(ActivePhysicalLens.WIDE, res.targetLens)
        }
    }

    @Test
    fun manualModesOverrideImmediatelyAndUnsupportedHardwareStaysWide() {
        val switcher = CloseRangeLensAutoSwitcher()
        val dUltra = switcher.evaluate(null, 1_000L, CameraLensMode.ULTRA_WIDE, supportsUltraWide = true, isDuoFormFactor = true)
        assertTrue(dUltra.switched)
        assertEquals(ActivePhysicalLens.ULTRA_WIDE, dUltra.targetLens)
        assertFalse(dUltra.autoSwitchedCloseRange)

        // Empty frame in AUTO keeps active lens stable without flapping
        val dEmpty = switcher.evaluate(null, 1_100L, CameraLensMode.AUTO, supportsUltraWide = true, isDuoFormFactor = true)
        assertFalse(dEmpty.switched)
        assertEquals(ActivePhysicalLens.ULTRA_WIDE, dEmpty.targetLens)

        val dWide = switcher.evaluate(null, 1_200L, CameraLensMode.WIDE, supportsUltraWide = true, isDuoFormFactor = true)
        assertTrue(dWide.switched)
        assertEquals(ActivePhysicalLens.WIDE, dWide.targetLens)

        // Single-lens hardware always resolves WIDE even if ULTRA_WIDE is requested
        val singleLens = CloseRangeLensAutoSwitcher()
        val dNoUltra = singleLens.evaluate(null, 1_000L, CameraLensMode.ULTRA_WIDE, supportsUltraWide = false, isDuoFormFactor = true)
        assertFalse(dNoUltra.switched)
        assertEquals(ActivePhysicalLens.WIDE, dNoUltra.targetLens)
    }

    @Test
    fun allFourLocalesDefineDualCameraAndFoldableStrings() {
        val allLocales = listOf(
            "en" to EnglishStrings,
            "ar" to ArabicStrings,
            "hi" to HindiStrings,
            "ur" to UrduStrings,
        )
        for ((code, s) in allLocales) {
            assertTrue(s.cameraLensAuto.isNotBlank(), "cameraLensAuto blank for $code")
            assertTrue(s.cameraLensWide.isNotBlank(), "cameraLensWide blank for $code")
            assertTrue(s.cameraLensUltraWide.isNotBlank(), "cameraLensUltraWide blank for $code")
            assertTrue(s.cameraLensCloseRangeAuto.isNotBlank(), "cameraLensCloseRangeAuto blank for $code")
            assertTrue(s.foldPostureTabletop.isNotBlank(), "foldPostureTabletop blank for $code")
            assertTrue(s.foldPostureBook.isNotBlank(), "foldPostureBook blank for $code")
            if (code != "en") {
                assertTrue(s.cameraLensAuto != EnglishStrings.cameraLensAuto, "cameraLensAuto not translated for $code")
                assertTrue(s.cameraLensWide != EnglishStrings.cameraLensWide, "cameraLensWide not translated for $code")
                assertTrue(s.cameraLensUltraWide != EnglishStrings.cameraLensUltraWide, "cameraLensUltraWide not translated for $code")
                assertTrue(s.cameraLensCloseRangeAuto != EnglishStrings.cameraLensCloseRangeAuto, "cameraLensCloseRangeAuto not translated for $code")
                assertTrue(s.foldPostureTabletop != EnglishStrings.foldPostureTabletop, "foldPostureTabletop not translated for $code")
                assertTrue(s.foldPostureBook != EnglishStrings.foldPostureBook, "foldPostureBook not translated for $code")
            }
        }
    }
}
