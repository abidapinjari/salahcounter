package com.namazcounter.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DetectionBiomechanicsAndMovementGraphTest {

    private fun buildPoseFrame(
        points: Map<Int, Landmark>,
        timestampMs: Long = 1_000L,
    ): PoseFrame {
        val list = MutableList(PoseIndex.COUNT) { Landmark(0f, 0f, 0f, 0f) }
        for ((idx, lm) in points) {
            list[idx] = lm
        }
        return PoseFrame(list, timestampMs)
    }

    @Test
    fun faceFreeBackFacingHijabAndSideProfileClassifyAccurately() {
        val classifier = PostureClassifier()

        // Back-facing / hijab-niqab side-profile Qiyam: ZERO face landmarks (0..10 all 0 visibility),
        // only 1 shoulder + 1 hip + 1 knee + 1 ankle = 4 structural body landmarks.
        val sideQiyam = buildPoseFrame(
            mapOf(
                PoseIndex.LEFT_SHOULDER to Landmark(0.50f, 0.22f, 0f, 0.92f),
                PoseIndex.LEFT_HIP to Landmark(0.50f, 0.48f, 0f, 0.90f),
                PoseIndex.LEFT_KNEE to Landmark(0.50f, 0.68f, 0f, 0.88f),
                PoseIndex.LEFT_ANKLE to Landmark(0.50f, 0.86f, 0f, 0.86f),
            ),
        )
        assertEquals(Posture.QIYAM, classifier.classify(sideQiyam))
        assertTrue(classifier.lastRigQuality >= 0.6f)

        // Cropped-ankle standing Qiyam (ankles out of frame, only knees visible) must STILL be QIYAM,
        // NOT misclassified as JALSA!
        val croppedAnkleQiyam = buildPoseFrame(
            mapOf(
                PoseIndex.LEFT_SHOULDER to Landmark(0.45f, 0.20f, 0f, 0.95f),
                PoseIndex.RIGHT_SHOULDER to Landmark(0.55f, 0.20f, 0f, 0.95f),
                PoseIndex.LEFT_HIP to Landmark(0.46f, 0.50f, 0f, 0.92f),
                PoseIndex.RIGHT_HIP to Landmark(0.54f, 0.50f, 0f, 0.92f),
                PoseIndex.LEFT_KNEE to Landmark(0.46f, 0.75f, 0f, 0.90f),
                PoseIndex.RIGHT_KNEE to Landmark(0.54f, 0.75f, 0f, 0.90f),
            ),
        )
        assertEquals(Posture.QIYAM, classifier.classify(croppedAnkleQiyam))

        // 3/4-angle foreshortened Ruku (46 deg apparent torso tilt + wrists resting near knees)
        val threeQuarterRuku = buildPoseFrame(
            mapOf(
                PoseIndex.LEFT_SHOULDER to Landmark(0.68f, 0.35f, 0f, 0.90f),
                PoseIndex.LEFT_HIP to Landmark(0.48f, 0.54f, 0f, 0.90f),
                PoseIndex.LEFT_KNEE to Landmark(0.50f, 0.72f, 0f, 0.88f),
                PoseIndex.LEFT_ANKLE to Landmark(0.50f, 0.90f, 0f, 0.88f),
                PoseIndex.LEFT_WRIST to Landmark(0.54f, 0.70f, 0f, 0.85f),
            ),
        )
        assertEquals(Posture.RUKU, classifier.classify(threeQuarterRuku))

        // Direct front/back-facing foreshortened Sajda (dx ~ 0, shoulders collapsed down near hip/mat height)
        val frontFacingSajda = buildPoseFrame(
            mapOf(
                PoseIndex.LEFT_SHOULDER to Landmark(0.44f, 0.76f, 0f, 0.90f),
                PoseIndex.RIGHT_SHOULDER to Landmark(0.56f, 0.76f, 0f, 0.90f),
                PoseIndex.LEFT_HIP to Landmark(0.45f, 0.65f, 0f, 0.90f),
                PoseIndex.RIGHT_HIP to Landmark(0.55f, 0.65f, 0f, 0.90f),
                PoseIndex.LEFT_KNEE to Landmark(0.45f, 0.82f, 0f, 0.85f),
                PoseIndex.RIGHT_KNEE to Landmark(0.55f, 0.82f, 0f, 0.85f),
            ),
        )
        assertEquals(Posture.SAJDA, classifier.classify(frontFacingSajda))
    }

    @Test
    fun rigConfirmationRejectsFaceOnlyBustClutterAndChairSitting() {
        val classifier = PostureClassifier()

        // 1. Disembodied face / upper bust (11 face landmarks + shoulders, NO hips or legs) -> UNKNOWN
        val faceOnlyBust = buildPoseFrame(
            (0..12).associateWith { i -> Landmark(0.45f + (i % 4) * 0.03f, 0.25f + (i / 4) * 0.04f, 0f, 0.95f) },
        )
        assertEquals(Posture.UNKNOWN, classifier.classify(faceOnlyBust))
        assertEquals(0f, classifier.lastRigQuality)

        // 2. Horizontal furniture / clutter hallucination (shoulder width > 2.4 * torso) -> UNKNOWN
        val clutterSpread = buildPoseFrame(
            mapOf(
                PoseIndex.LEFT_SHOULDER to Landmark(0.10f, 0.40f, 0f, 0.85f),
                PoseIndex.RIGHT_SHOULDER to Landmark(0.90f, 0.40f, 0f, 0.85f),
                PoseIndex.LEFT_HIP to Landmark(0.45f, 0.55f, 0f, 0.85f),
                PoseIndex.RIGHT_HIP to Landmark(0.55f, 0.55f, 0f, 0.85f),
                PoseIndex.LEFT_ANKLE to Landmark(0.45f, 0.85f, 0f, 0.85f),
                PoseIndex.RIGHT_ANKLE to Landmark(0.55f, 0.85f, 0f, 0.85f),
            ),
        )
        assertEquals(Posture.UNKNOWN, classifier.classify(clutterSpread))

        // 3. Chair sitting: upright torso, thighs horizontal (kneeY ~ hipY + 0.05), shins hanging vertically down
        // to floor ((ankleY - kneeY) / torso >= 0.55) -> rejected as UNKNOWN instead of JALSA!
        val chairSitting = buildPoseFrame(
            mapOf(
                PoseIndex.LEFT_SHOULDER to Landmark(0.45f, 0.30f, 0f, 0.92f),
                PoseIndex.RIGHT_SHOULDER to Landmark(0.53f, 0.30f, 0f, 0.92f),
                PoseIndex.LEFT_HIP to Landmark(0.46f, 0.58f, 0f, 0.90f),
                PoseIndex.RIGHT_HIP to Landmark(0.54f, 0.58f, 0f, 0.90f),
                PoseIndex.LEFT_KNEE to Landmark(0.60f, 0.62f, 0f, 0.90f),
                PoseIndex.RIGHT_KNEE to Landmark(0.66f, 0.62f, 0f, 0.90f),
                PoseIndex.LEFT_ANKLE to Landmark(0.60f, 0.84f, 0f, 0.90f),
                PoseIndex.RIGHT_ANKLE to Landmark(0.66f, 0.84f, 0f, 0.90f),
            ),
        )
        assertEquals(Posture.UNKNOWN, classifier.classify(chairSitting))

        // 4. Genuine Prayer Jalsa on mat: knees & ankles sit together at floor level -> JALSA!
        val prayerJalsa = buildPoseFrame(
            mapOf(
                PoseIndex.LEFT_SHOULDER to Landmark(0.46f, 0.45f, 0f, 0.92f),
                PoseIndex.RIGHT_SHOULDER to Landmark(0.54f, 0.45f, 0f, 0.92f),
                PoseIndex.LEFT_HIP to Landmark(0.46f, 0.72f, 0f, 0.90f),
                PoseIndex.RIGHT_HIP to Landmark(0.54f, 0.72f, 0f, 0.90f),
                PoseIndex.LEFT_KNEE to Landmark(0.58f, 0.84f, 0f, 0.88f),
                PoseIndex.RIGHT_KNEE to Landmark(0.62f, 0.84f, 0f, 0.88f),
                PoseIndex.LEFT_ANKLE to Landmark(0.44f, 0.86f, 0f, 0.88f),
                PoseIndex.RIGHT_ANKLE to Landmark(0.48f, 0.86f, 0f, 0.88f),
            ),
        )
        assertEquals(Posture.JALSA, classifier.classify(prayerJalsa))
    }

    @Test
    fun personFittingDoesNotFalseZoomOutOnFaceFreeCenteredWorshipper() {
        // Back-facing / hijab worshipper with ZERO nose visibility, shoulders comfortably at y = 0.17f,
        // hips at y = 0.42f (torso = 0.25f -> estimated head top = 0.17 - 0.0875 = 0.0825 >= 0.05) -> NO zoom out!
        val centeredBackFacing = buildPoseFrame(
            mapOf(
                PoseIndex.LEFT_SHOULDER to Landmark(0.42f, 0.17f, 0f, 0.92f),
                PoseIndex.RIGHT_SHOULDER to Landmark(0.58f, 0.17f, 0f, 0.92f),
                PoseIndex.LEFT_HIP to Landmark(0.44f, 0.42f, 0f, 0.90f),
                PoseIndex.RIGHT_HIP to Landmark(0.56f, 0.42f, 0f, 0.90f),
                PoseIndex.LEFT_ANKLE to Landmark(0.45f, 0.82f, 0f, 0.88f),
                PoseIndex.RIGHT_ANKLE to Landmark(0.55f, 0.82f, 0f, 0.88f),
            ),
        )
        assertFalse(PersonFittingDetector.shouldZoomOut(centeredBackFacing))

        // WorshipperTracker also accepts face-free 4-landmark side rig and rejects face-only bust
        val tracker = WorshipperTracker()
        val faceOnlyBust = buildPoseFrame(
            (0..10).associateWith { i -> Landmark(0.45f + (i % 3) * 0.04f, 0.25f + (i / 3) * 0.04f, 0f, 0.95f) },
        )
        assertEquals(0, tracker.update(listOf(faceOnlyBust), 1_000L).people.size)
        val sideRig = buildPoseFrame(
            mapOf(
                PoseIndex.LEFT_SHOULDER to Landmark(0.50f, 0.22f, 0f, 0.92f),
                PoseIndex.LEFT_HIP to Landmark(0.50f, 0.48f, 0f, 0.90f),
                PoseIndex.LEFT_KNEE to Landmark(0.50f, 0.68f, 0f, 0.88f),
                PoseIndex.LEFT_ANKLE to Landmark(0.50f, 0.86f, 0f, 0.86f),
            ),
        )
        assertEquals(1, tracker.update(listOf(sideRig), 1_200L).people.size)
    }

    @Test
    fun postureMovementGraphHealsMidSajdaGlitchAndLearnsFastVsSlowTempo() {
        val graph = PostureMovementGraph()

        // Confirm Sajda for 600ms
        graph.recordStablePosture(Posture.SAJDA, nowMs = 1_000L, quality = 0.9f)
        graph.recordStablePosture(Posture.SAJDA, nowMs = 1_600L, quality = 0.9f)

        // Inject 350ms mid-Sajda occlusion (UNKNOWN) and impossible RUKU jump -> must heal to SAJDA!
        assertEquals(Posture.SAJDA, graph.filterRawPosture(Posture.UNKNOWN, nowMs = 1_700L, quality = 0f))
        assertEquals(Posture.SAJDA, graph.filterRawPosture(Posture.RUKU, nowMs = 1_850L, quality = 0.3f))
        assertEquals(Posture.SAJDA, graph.filterRawPosture(Posture.SAJDA, nowMs = 1_950L, quality = 0.9f))
        assertEquals(1, graph.glitchesHealed)

        // High-confidence JALSA exit passes with ZERO delay
        assertEquals(Posture.JALSA, graph.filterRawPosture(Posture.JALSA, nowMs = 2_100L, quality = 0.9f))

        // Canonical edge validation: SAJDA -> RUKU is non-canonical; SAJDA -> JALSA is canonical
        assertFalse(graph.isCanonicalTransition(Posture.SAJDA, Posture.RUKU))
        assertTrue(graph.isCanonicalTransition(Posture.SAJDA, Posture.JALSA))

        // Adaptive tempo learning: slow Taraweeh prayer increases emaQiyamMs & emaRakatMs
        val slowGraph = PostureMovementGraph()
        slowGraph.recordStablePosture(Posture.QIYAM, 0L)
        slowGraph.recordStablePosture(Posture.QIYAM, 35_000L)
        slowGraph.recordStablePosture(Posture.RUKU, 36_000L)
        slowGraph.recordStablePosture(Posture.RUKU, 42_000L)
        slowGraph.recordStablePosture(Posture.SAJDA, 44_000L)
        slowGraph.recordStablePosture(Posture.SAJDA, 52_000L)
        slowGraph.recordStablePosture(Posture.JALSA, 53_000L, rakatCompletedNow = true)
        val slowTempo = slowGraph.tempoSnapshot()
        assertTrue(slowTempo.emaQiyamMs > 12_000L, "Slow prayer should raise emaQiyamMs (${slowTempo.emaQiyamMs})")
        assertTrue(slowTempo.emaSajdaMs > 3_500L, "Slow prayer should raise emaSajdaMs (${slowTempo.emaSajdaMs})")
        assertEquals(1, slowTempo.observedRakats)
    }

    @Test
    fun watchAngularClassifierRejectsWristCheckAndTakbirSweeps() {
        val anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)
        val features = WindowedMotionFeatures(capacity = 64, windowDurationMs = 500L)
        val classifier = CalibratedAngularClassifier(anchors)

        // Start still in Qiyam
        var t = 1_000L
        repeat(15) {
            val view = features.push(
                gx = anchors.qiyam.x * 9.81f, gy = anchors.qiyam.y * 9.81f, gz = anchors.qiyam.z * 9.81f,
                ax = 0f, ay = 0f, az = 0f, wx = 0f, wy = 0f, wz = 0f, timestampMs = t,
            )
            classifier.classify(view)
            t += 40L
        }
        assertEquals(PostureLabel.QIYAM, classifier.currentLabel)

        // Rapid wrist flick sweep across Ruku/Sajda orientation (checking time / adjusting glasses)
        var enteredSajdaOrRuku = false
        for (i in 0 until 12) {
            val frac = i / 11f
            val vec = Vec3(
                anchors.qiyam.x * (1f - frac) + anchors.ruku.x * frac,
                anchors.qiyam.y * (1f - frac) + anchors.ruku.y * frac,
                anchors.qiyam.z * (1f - frac) + anchors.ruku.z * frac,
            ).normalized()
            val view = features.push(
                gx = vec.x * 9.81f, gy = vec.y * 9.81f, gz = vec.z * 9.81f,
                ax = 0.8f, ay = 0.5f, az = 0.4f,
                wx = 1.9f, wy = 0.7f, wz = 0.4f,
                timestampMs = t,
            )
            val label = classifier.classify(view)
            if (label == PostureLabel.RUKU || label == PostureLabel.SAJDA) {
                enteredSajdaOrRuku = true
            }
            t += 40L
        }
        assertFalse(enteredSajdaOrRuku, "Rapid wrist flick must not falsely enter RUKU or SAJDA")
    }

    @Test
    fun postureMovementGraphInfersQiyamBridgeForNonCanonicalStandingTransitions() {
        val graph = PostureMovementGraph()

        // Non-canonical transitions where worshipper stood quickly past Qiyam before 600ms stabilizer hold
        assertEquals(Posture.QIYAM, graph.inferredBridgePosture(Posture.JALSA, Posture.RUKU))
        assertEquals(Posture.QIYAM, graph.inferredBridgePosture(Posture.SAJDA, Posture.RUKU))
        assertEquals(Posture.QIYAM, graph.inferredBridgePosture(Posture.RUKU, Posture.JALSA))

        // Canonical transitions and self-transitions need no inferred bridge
        assertEquals(Posture.UNKNOWN, graph.inferredBridgePosture(Posture.QIYAM, Posture.RUKU))
        assertEquals(Posture.UNKNOWN, graph.inferredBridgePosture(Posture.RUKU, Posture.QIYAM))
        assertEquals(Posture.UNKNOWN, graph.inferredBridgePosture(Posture.SAJDA, Posture.JALSA))
        assertEquals(Posture.UNKNOWN, graph.inferredBridgePosture(Posture.JALSA, Posture.SAJDA))
        assertEquals(Posture.UNKNOWN, graph.inferredBridgePosture(Posture.JALSA, Posture.QIYAM))
        assertEquals(Posture.UNKNOWN, graph.inferredBridgePosture(Posture.SAJDA, Posture.QIYAM))
        assertEquals(Posture.UNKNOWN, graph.inferredBridgePosture(Posture.RUKU, Posture.RUKU))
        assertEquals(Posture.UNKNOWN, graph.inferredBridgePosture(Posture.UNKNOWN, Posture.RUKU))

        // Canonical edge predicates remain strict for diagnostics & confidence down-weighting
        assertFalse(graph.isCanonicalTransition(Posture.JALSA, Posture.RUKU))
        assertFalse(graph.isCanonicalTransition(Posture.SAJDA, Posture.RUKU))
        assertFalse(graph.shouldAcceptStabilizedTransition(Posture.SAJDA, Posture.RUKU))
    }
}
