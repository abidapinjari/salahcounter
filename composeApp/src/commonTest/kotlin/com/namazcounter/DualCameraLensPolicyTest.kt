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
        // Standard slab phones (portrait and landscape) are NOT iPhone Duo form factors
        assertFalse(isIPhoneDuoFormFactor(widthDp = 393f, heightDp = 852f))
        assertFalse(isIPhoneDuoFormFactor(widthDp = 430f, heightDp = 932f))
        assertFalse(isIPhoneDuoFormFactor(widthDp = 852f, heightDp = 393f))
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

        // After MIN_ULTRA_WIDE_HOLD_MS (6_000ms), sustained far frames smoothly return to WIDE
        var switchedBack = false
        for (idx in 0 until 12) {
            val decision = switcher.evaluate(farFrame, 8_000L + idx * 50L, CameraLensMode.AUTO, true, isDuoFormFactor = true)
            if (decision.switched) {
                assertEquals(ActivePhysicalLens.WIDE, decision.targetLens)
                assertFalse(decision.autoSwitchedCloseRange)
                switchedBack = true
                break
            }
        }
        assertTrue(switchedBack)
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
        }
    }
}
