package com.namazcounter.domain.fusion

import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.Landmark
import com.namazcounter.domain.MatchStatus
import com.namazcounter.domain.Phase
import com.namazcounter.domain.PoseFrame
import com.namazcounter.domain.PoseIndex
import com.namazcounter.domain.RakatCounter
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.WorshipperTracker
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Production accuracy test suite for Detection V3 (Parts 1–5):
 * - Event-driven entry & personal [TempoModel] across 3 speeds (fast ~18s, normal ~35s, slow ~2.5 min + 6-min Taraweeh)
 * - Mixed-speed prayer (slow 2-min Qiyam rakats 1–2, fast ~15s rakats 3–4)
 * - Camera `TARGET_OCCLUDED` brief bridge (2s Jalsa -> MEDIUM + BRIDGED_OCCLUSION) vs long occlusion (8s -> UNCERTAIN + OCCLUDED)
 * - Camera full-prayer `LOWER_OCCLUDED` (chair blocking legs) + one-time setup tip
 * - Camera `UPPER_ONLY` classification and congregation side-by-side bystander lock gate (`|dx| > 0.15`)
 * - Prayer Mat cloth covering phone for 90s (pause + auto-resume, 0 false rakats)
 * - Pocket 300ms keys-jingling bumps every 5s (`ActivityState.BUMP`, no contamination)
 * - Sajda Sahw in `TASHAHHUD` (0 extra rakats, `SAJDA_SAHW_DETECTED` emitted)
 * - Target + 2 overshoot counting (`Phase.OVERSHOOT`, `MatchStatus.EXTRA`)
 * - `TempoModel` persistence round-trip & `HIGH`-only update rule, plus `FusionEngine.selfCheckAndRecover()`
 */
class ProductionAccuracyV3Test {

    // -------------------------------------------------------------------------
    // 1. 3-speed 4-rakat prayers across all 4 modes (fast 18s, normal 35s, slow 150s + 6-min Taraweeh)
    // -------------------------------------------------------------------------
    @Test
    fun threeSpeedFourRakatPrayersAcrossAllModes() {
        val speeds = listOf(18, 35, 150)
        val sensorModes = listOf(TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER, TrackingMode.PRAYER_MAT)

        for (mode in sensorModes) {
            for (rakatSec in speeds) {
                val gen = SyntheticPrayerGenerator(seed = 9001L + mode.ordinal * 100L + rakatSec)
                val engine = FusionEngine(mode)
                val waypoints = buildCustomSpeedWaypoints(gen, mode, rakats = 4, rakatSec = rakatSec)
                gen.streamWaypoints(mode, waypoints, engine)
                assertEquals(
                    4,
                    engine.stateMachine.completedRakats,
                    "Mode=$mode rakatSec=$rakatSec expected 4/4 (endState=${engine.stateMachine.currentState})",
                )
            }
        }

        // Camera mode across 18s, 35s, and 150s (4 rakats each)
        for (rakatSec in speeds) {
            val gen = SyntheticPrayerGenerator(seed = 9500L + rakatSec)
            val engine = FusionEngine(TrackingMode.CAMERA)
            streamSyntheticCameraPrayer(gen, engine, rakats = 4, rakatSec = rakatSec)
            assertEquals(4, engine.stateMachine.completedRakats, "CAMERA rakatSec=$rakatSec expected 4/4")
        }

        // 6-minute Taraweeh Qiyam in chest pocket + camera -> zero dwell guard trip, exact 2/2
        run {
            val gen = SyntheticPrayerGenerator(seed = 9701L)
            val engine = FusionEngine(TrackingMode.POCKET_CHEST)
            val wps = mutableListOf(gen.waypointFor(TrackingMode.POCKET_CHEST, "QIYAM", holdMs = 1_500L, transitionMs = 200L))
            repeat(2) { r ->
                wps += gen.waypointFor(TrackingMode.POCKET_CHEST, "QIYAM", holdMs = 360_000L, transitionMs = 800L) // 6-min Qiyam
                wps += gen.waypointFor(TrackingMode.POCKET_CHEST, "RUKU", holdMs = 4_000L, transitionMs = 900L)
                wps += gen.waypointFor(TrackingMode.POCKET_CHEST, "ITIDAL", holdMs = 2_000L, transitionMs = 800L)
                wps += gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", holdMs = 4_000L, transitionMs = 900L)
                wps += gen.waypointFor(TrackingMode.POCKET_CHEST, "JALSA", holdMs = 2_000L, transitionMs = 800L)
                wps += gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", holdMs = 4_000L, transitionMs = 900L)
                wps += gen.waypointFor(TrackingMode.POCKET_CHEST, if (r == 1) "JALSA" else "QIYAM", holdMs = 4_000L, transitionMs = 800L)
            }
            gen.streamWaypoints(TrackingMode.POCKET_CHEST, wps, engine)
            assertEquals(2, engine.stateMachine.completedRakats, "6-min Taraweeh Qiyam must count 2/2")
        }
    }

    // -------------------------------------------------------------------------
    // 2. Mixed-speed prayer: rakats 1-2 slow (2 min Qiyam), rakats 3-4 fast (15s)
    // -------------------------------------------------------------------------
    @Test
    fun mixedSpeedPrayerSlowThenFastCountsExactFour() {
        for (mode in listOf(TrackingMode.POCKET_CHEST, TrackingMode.POCKET_TROUSER, TrackingMode.PRAYER_MAT)) {
            val gen = SyntheticPrayerGenerator(seed = 9801L + mode.ordinal)
            val engine = FusionEngine(mode)
            val wps = mutableListOf(gen.waypointFor(mode, "QIYAM", holdMs = 1_500L, transitionMs = 200L))
            // Rakats 1 & 2: slow (120s Qiyam, 4s Ruku, 2s Itidal, 4s Sajda, 2s Jalsa)
            for (r in 1..2) {
                wps += gen.waypointFor(mode, "QIYAM", holdMs = 120_000L, transitionMs = 900L)
                wps += gen.waypointFor(mode, "RUKU", holdMs = 4_000L, transitionMs = 900L)
                wps += gen.waypointFor(mode, "ITIDAL", holdMs = 2_000L, transitionMs = 900L)
                wps += gen.waypointFor(mode, "SAJDA", holdMs = 4_000L, transitionMs = 900L)
                wps += gen.waypointFor(mode, "JALSA", holdMs = 2_000L, transitionMs = 900L)
                wps += gen.waypointFor(mode, "SAJDA", holdMs = 4_000L, transitionMs = 900L)
                wps += gen.waypointFor(mode, if (r == 2) "JALSA" else "QIYAM", holdMs = 5_000L, transitionMs = 900L)
            }
            // Rakats 3 & 4: fast (~15s total each)
            for (r in 3..4) {
                wps += gen.waypointFor(mode, "QIYAM", holdMs = 3_500L, transitionMs = 600L)
                wps += gen.waypointFor(mode, "RUKU", holdMs = 1_400L, transitionMs = 600L)
                wps += gen.waypointFor(mode, "ITIDAL", holdMs = 900L, transitionMs = 500L)
                wps += gen.waypointFor(mode, "SAJDA", holdMs = 1_800L, transitionMs = 600L)
                wps += gen.waypointFor(mode, "JALSA", holdMs = 900L, transitionMs = 500L)
                wps += gen.waypointFor(mode, "SAJDA", holdMs = 1_800L, transitionMs = 600L)
                wps += gen.waypointFor(mode, if (r == 4) "JALSA" else "QIYAM", holdMs = 3_000L, transitionMs = 600L)
            }
            gen.streamWaypoints(mode, wps, engine)
            assertEquals(4, engine.stateMachine.completedRakats, "Mixed-speed $mode must count 4/4")
        }
    }

    // -------------------------------------------------------------------------
    // 3. Camera 2s TARGET_OCCLUDED across Jalsa -> MEDIUM + BRIDGED_OCCLUSION
    // -------------------------------------------------------------------------
    @Test
    fun cameraBriefOcclusionAcrossJalsaBridgesAsMedium() {
        val gen = SyntheticPrayerGenerator(seed = 9901L)
        val engine = FusionEngine(TrackingMode.CAMERA)
        var tMs = 1_000L
        val dtMs = 66L
        var bridgedSeen = false
        var countedConf: CounterConfidence? = null

        fun feed(posture: String, durMs: Long) {
            val steps = (durMs / dtMs).toInt().coerceAtLeast(1)
            repeat(steps) {
                val out = engine.stepCameraPose(gen.buildCameraPoseFrame(posture, tMs), 0f, 9.81f, 0f)
                if (out.eventType == FusionEventType.RAKAT_COUNTED) {
                    countedConf = out.rakatConfidence
                    if ((out.uncertainReasonBits and UncertainRakatReason.BRIDGED_OCCLUSION) != 0) {
                        bridgedSeen = true
                    }
                }
                tMs += dtMs
            }
        }

        feed("QIYAM", 4_000L)
        feed("RUKU", 2_500L)
        feed("ITIDAL", 1_500L)
        feed("SAJDA", 2_500L)

        // Person walks in front of camera for 2.0 s covering Jalsa
        val occSteps = (2_000L / dtMs).toInt()
        repeat(occSteps) {
            engine.stepCameraTargetOccluded(tMs, targetMemoryActive = true)
            tMs += dtMs
        }

        // Worshipper reappears in Sajda 2, then sits in Tashahhud
        feed("SAJDA", 2_500L)
        feed("JALSA", 3_000L)

        assertEquals(1, engine.stateMachine.completedRakats, "2s Jalsa occlusion should bridge and count 1 rakat")
        assertEquals(CounterConfidence.MEDIUM, countedConf, "Bridged rakat must be capped at MEDIUM confidence")
        assertTrue(bridgedSeen, "Bridged rakat must carry BRIDGED_OCCLUSION reason bit")
    }

    // -------------------------------------------------------------------------
    // 4. Camera 8s TARGET_OCCLUDED across both Sajdas -> UNCERTAIN + OCCLUDED, 0 fabricated
    // -------------------------------------------------------------------------
    @Test
    fun cameraLongOcclusionAcrossSajdasEmitsUncertainAndZeroFabricated() {
        val gen = SyntheticPrayerGenerator(seed = 9902L)
        val engine = FusionEngine(TrackingMode.CAMERA)
        var tMs = 1_000L
        val dtMs = 66L
        var occludedUncertainCount = 0

        fun feed(posture: String, durMs: Long) {
            val steps = (durMs / dtMs).toInt().coerceAtLeast(1)
            repeat(steps) {
                val out = engine.stepCameraPose(gen.buildCameraPoseFrame(posture, tMs), 0f, 9.81f, 0f)
                if (out.eventType == FusionEventType.UNCERTAIN_RAKAT &&
                    (out.uncertainReasonBits and UncertainRakatReason.OCCLUDED) != 0
                ) {
                    occludedUncertainCount++
                }
                tMs += dtMs
            }
        }

        feed("QIYAM", 4_000L)
        feed("RUKU", 2_500L)
        feed("ITIDAL", 1_200L)

        // 8-second full occlusion across both Sajdas
        val occSteps = (8_000L / dtMs).toInt()
        repeat(occSteps) {
            val out = engine.stepCameraTargetOccluded(tMs, targetMemoryActive = true)
            if (out.eventType == FusionEventType.UNCERTAIN_RAKAT &&
                (out.uncertainReasonBits and UncertainRakatReason.OCCLUDED) != 0
            ) {
                occludedUncertainCount++
            }
            tMs += dtMs
        }

        // Reappear standing in next Qiyam
        feed("QIYAM", 3_000L)

        assertEquals(0, engine.stateMachine.completedRakats, "8s occlusion must NOT fabricate a rakat")
        assertTrue(occludedUncertainCount >= 1, "8s occlusion must emit UNCERTAIN_RAKAT with OCCLUDED reason bit")
    }

    // -------------------------------------------------------------------------
    // 5. Camera full-prayer LOWER_OCCLUDED (chair blocking legs) -> 4/4 + setup tip once
    // -------------------------------------------------------------------------
    @Test
    fun cameraLowerOccludedFullPrayerCountsExactFourAndEmitsTipOnce() {
        val gen = SyntheticPrayerGenerator(seed = 9903L)
        val engine = FusionEngine(TrackingMode.CAMERA)
        var tMs = 1_000L
        val dtMs = 66L
        var sawLowerOcclusionState = false
        var sawSetupTip = false

        fun feedLowerOccluded(posture: String, durMs: Long) {
            val steps = (durMs / dtMs).toInt().coerceAtLeast(1)
            repeat(steps) {
                val base = gen.buildCameraPoseFrame(posture, tMs)
                val masked = base.landmarks.mapIndexed { idx, lm ->
                    if (idx == PoseIndex.LEFT_KNEE || idx == PoseIndex.RIGHT_KNEE ||
                        idx == PoseIndex.LEFT_ANKLE || idx == PoseIndex.RIGHT_ANKLE
                    ) {
                        lm.copy(visibility = 0.05f)
                    } else {
                        lm
                    }
                }
                engine.stepCameraPose(PoseFrame(masked, tMs), 0f, 9.81f, 0f)
                val status = engine.snapshotStatus()
                if (status.occlusionState == OcclusionState.LOWER_OCCLUDED) {
                    sawLowerOcclusionState = true
                }
                if (status.showLowerOcclusionSetupTip) {
                    sawSetupTip = true
                }
                tMs += dtMs
            }
        }

        for (r in 1..4) {
            feedLowerOccluded("QIYAM", 4_000L)
            feedLowerOccluded("RUKU", 2_500L)
            feedLowerOccluded("ITIDAL", 1_500L)
            feedLowerOccluded("SAJDA", 2_800L)
            feedLowerOccluded("JALSA", 1_800L)
            feedLowerOccluded("SAJDA", 2_800L)
            feedLowerOccluded(if (r == 4 || r == 2) "JALSA" else "QIYAM", 3_000L)
        }

        assertTrue(sawLowerOcclusionState, "Should classify chair-blocked legs as LOWER_OCCLUDED")
        assertTrue(sawSetupTip, "Static lower-body occlusion in first 5s should trigger setup tip")
        assertEquals(4, engine.stateMachine.completedRakats, "LOWER_OCCLUDED 4-rakat prayer must count 4/4")
    }

    // -------------------------------------------------------------------------
    // 6. Camera UPPER_ONLY classification & congregation side-by-side bystander gate
    // -------------------------------------------------------------------------
    @Test
    fun cameraUpperOnlyClassificationAndCongregationBystanderGate() {
        val gen = SyntheticPrayerGenerator(seed = 9904L)
        val frame = gen.buildCameraPoseFrame("QIYAM", 2_000L)
        val upperOnlyLms = frame.landmarks.mapIndexed { idx, lm ->
            if (idx == PoseIndex.LEFT_HIP || idx == PoseIndex.RIGHT_HIP ||
                idx == PoseIndex.LEFT_KNEE || idx == PoseIndex.RIGHT_KNEE ||
                idx == PoseIndex.LEFT_ANKLE || idx == PoseIndex.RIGHT_ANKLE
            ) {
                lm.copy(visibility = 0.05f)
            } else {
                lm
            }
        }
        assertEquals(
            OcclusionState.UPPER_ONLY,
            classifyCameraOcclusion(
                hasTargetFrame = true,
                targetMemoryActive = false,
                shVis = 0.95f,
                hipVis = 0.05f,
                kneeVis = 0.05f,
                ankleVis = 0.05f,
                noseVis = 0.95f,
            ),
        )
        // Verify CameraPoseV3 classifies upper-only PoseFrame accurately as well
        val camEngine = FusionEngine(TrackingMode.CAMERA)
        camEngine.stepCameraPose(PoseFrame(upperOnlyLms, 2_000L), 0f, 9.81f, 0f)
        assertEquals(OcclusionState.UPPER_ONLY, camEngine.snapshotStatus().occlusionState)

        // Congregation side-by-side bystander at dx = 0.25 (> 0.15 hard mat-anchor gate)
        val tracker = WorshipperTracker()
        var lockTs = 1_000L
        var st1 = tracker.update(listOf(shiftPoseX(gen.buildCameraPoseFrame("QIYAM", lockTs), dx = -0.15f)), nowMs = lockTs)
        repeat(26) {
            lockTs += 66L
            st1 = tracker.update(listOf(shiftPoseX(gen.buildCameraPoseFrame("QIYAM", lockTs), dx = -0.15f)), nowMs = lockTs)
        }
        assertTrue(st1.lockedTrackId != null, "Single worshipper should lock after SOLO_AUTO_LOCK_MS")
        val lockedId = st1.lockedTrackId

        // Worshipper disappears briefly while neighbour at +0.25 X stands beside them
        val neighbour = shiftPoseX(gen.buildCameraPoseFrame("QIYAM", lockTs + 150L), dx = +0.20f) // |dx| = 0.35 > 0.15
        val st2 = tracker.update(listOf(neighbour), nowMs = lockTs + 150L)
        assertEquals(null, st2.lockedFrame, "Neighbour > 0.15 away must NEVER be merged into locked worshipper track")
        assertEquals(lockedId, st2.lockedTrackId, "Locked track ID should remain held in memory, not switched to bystander")
        assertTrue(st2.isTargetTemporarilyLost, "Target should be flagged temporarily lost while occluded")
    }

    // -------------------------------------------------------------------------
    // 7. Prayer Mat cloth covering phone for 90s -> paused, 0 false rakats, auto-resumes
    // -------------------------------------------------------------------------
    @Test
    fun prayerMatClothCover90sPausesZeroFalseRakatsAndAutoResumes() {
        val gen = SyntheticPrayerGenerator(seed = 9905L)
        val engine = FusionEngine(TrackingMode.PRAYER_MAT)
        var sawCovered = false

        // 1. Flat uncovered baseline (3s)
        gen.streamWaypoints(
            TrackingMode.PRAYER_MAT,
            listOf(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 3_000L, transitionMs = 200L, proxNear = false, lightLux = 120f)),
            engine,
        )
        // 2. Cloth placed over phone for 90s (proxNear + very dark lux < 5% room lux, flat & still)
        gen.streamWaypoints(
            TrackingMode.PRAYER_MAT,
            listOf(SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 90_000L, transitionMs = 200L, proxNear = true, lightLux = 2f)),
            engine,
        ) {
            if (engine.snapshotStatus().isMatPhoneCovered) sawCovered = true
        }
        assertTrue(sawCovered, "90s cloth cover must latch isMatPhoneCovered = true")
        assertEquals(0, engine.stateMachine.completedRakats, "Cloth covering phone must count 0 false rakats")

        // 3. Cloth removed -> auto-resumes and counts a real rakat cleanly
        val afterUncover = listOf(
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 3_000L, transitionMs = 200L, proxNear = false, lightLux = 120f),
            gen.waypointFor(TrackingMode.PRAYER_MAT, "SAJDA", holdMs = 2_500L),
            gen.waypointFor(TrackingMode.PRAYER_MAT, "JALSA", holdMs = 1_500L),
            gen.waypointFor(TrackingMode.PRAYER_MAT, "SAJDA", holdMs = 2_500L),
            gen.waypointFor(TrackingMode.PRAYER_MAT, "JALSA", holdMs = 3_000L),
        )
        gen.streamWaypoints(TrackingMode.PRAYER_MAT, afterUncover, engine)
        assertFalse(engine.snapshotStatus().isMatPhoneCovered, "Removing cloth must clear isMatPhoneCovered")
        assertEquals(1, engine.stateMachine.completedRakats, "After uncovering cloth, real rakat must count cleanly")
    }

    // -------------------------------------------------------------------------
    // 8. Pocket 300ms keys-jingling bumps every 5s -> ActivityState.BUMP, no contamination
    // -------------------------------------------------------------------------
    @Test
    fun pocketKeysJingling300msBumpsDoNotContaminatePrayer() {
        val gen = SyntheticPrayerGenerator(seed = 9906L)
        val engine = FusionEngine(TrackingMode.POCKET_TROUSER)
        var sawBump = false
        val wps = mutableListOf(gen.waypointFor(TrackingMode.POCKET_TROUSER, "QIYAM", holdMs = 2_000L, transitionMs = 200L))
        for (r in 1..4) {
            // Qiyam with brief 300ms linear-accel bump (keys jingling, small angle)
            wps += SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 2_500L, transitionMs = 500L)
            wps += SyntheticPrayerGenerator.MotionWaypoint(5f, 0f, holdMs = 300L, transitionMs = 60L, holdLinNoiseMps2 = 3.5f)
            wps += SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 2_500L, transitionMs = 100L)
            wps += gen.waypointFor(TrackingMode.POCKET_TROUSER, "RUKU", holdMs = 2_200L, transitionMs = 800L)
            wps += gen.waypointFor(TrackingMode.POCKET_TROUSER, "ITIDAL", holdMs = 1_400L, transitionMs = 800L)
            wps += gen.waypointFor(TrackingMode.POCKET_TROUSER, "SAJDA", holdMs = 2_800L, transitionMs = 800L)
            wps += gen.waypointFor(TrackingMode.POCKET_TROUSER, "JALSA", holdMs = 1_600L, transitionMs = 800L)
            wps += gen.waypointFor(TrackingMode.POCKET_TROUSER, "SAJDA", holdMs = 2_800L, transitionMs = 800L)
            wps += gen.waypointFor(TrackingMode.POCKET_TROUSER, if (r == 4) "JALSA" else "QIYAM", holdMs = 3_000L, transitionMs = 800L)
        }
        gen.streamWaypoints(TrackingMode.POCKET_TROUSER, wps, engine) {
            if (engine.activityGate.status.state == ActivityState.BUMP) sawBump = true
        }
        assertTrue(sawBump, "Brief 300ms pocket bump should classify as ActivityState.BUMP")
        assertEquals(4, engine.stateMachine.completedRakats, "Keys jingling bumps must not contaminate 4-rakat count")
    }

    // -------------------------------------------------------------------------
    // 9. Sajda Sahw in TASHAHHUD -> 0 extra rakats, SAJDA_SAHW_DETECTED emitted
    // -------------------------------------------------------------------------
    @Test
    fun sajdaSahwInTashahhudAddsZeroRakatsAndEmitsEvent() {
        val gen = SyntheticPrayerGenerator(seed = 9907L)
        val engine = FusionEngine(TrackingMode.POCKET_CHEST)
        var sahwEvents = 0
        val wps = gen.buildPrayerWaypoints(
            mode = TrackingMode.POCKET_CHEST,
            rakats = 2,
            rakatDurationSec = 30,
            finalTashahhudSec = 4,
        ).toMutableList()
        // Perform 2 prostrations of Sajda Sahw from Tashahhud without standing up
        wps += gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", holdMs = 2_500L, transitionMs = 800L)
        wps += gen.waypointFor(TrackingMode.POCKET_CHEST, "JALSA", holdMs = 1_800L, transitionMs = 800L)
        wps += gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", holdMs = 2_500L, transitionMs = 800L)
        wps += gen.waypointFor(TrackingMode.POCKET_CHEST, "JALSA", holdMs = 4_000L, transitionMs = 800L)

        gen.streamWaypoints(TrackingMode.POCKET_CHEST, wps, engine) { out ->
            if (out.eventType == FusionEventType.SAJDA_SAHW_DETECTED) {
                sahwEvents++
            }
        }
        assertEquals(2, engine.stateMachine.completedRakats, "Sajda Sahw must add 0 extra rakats")
        assertEquals(1, sahwEvents, "Sajda Sahw must emit SAJDA_SAHW_DETECTED exactly once")
        assertEquals(1, engine.stateMachine.sajdaSahwCount)
    }

    // -------------------------------------------------------------------------
    // 10. Target + 2 overshoot -> counts target + 2 with OVERSHOOT / EXTRA status
    // -------------------------------------------------------------------------
    @Test
    fun targetPlusTwoOvershootKeepsCountingAndReportsExtra() {
        val gen = SyntheticPrayerGenerator(seed = 9908L)
        val engine = FusionEngine(TrackingMode.POCKET_CHEST)
        val counter = RakatCounter(target = 2)
        val wps = gen.buildPrayerWaypoints(TrackingMode.POCKET_CHEST, rakats = 4, rakatDurationSec = 25)
        gen.streamWaypoints(TrackingMode.POCKET_CHEST, wps, engine) { out ->
            if (out.eventType == FusionEventType.RAKAT_COUNTED) {
                counter.applyFusionUpdate(
                    sajdasInCurrent = 0,
                    rukuSeenInCurrent = false,
                    qiyamSeenInCurrent = false,
                    jalsaSeenInCurrent = false,
                    inTashahhudLock = out.state == PrayerPhaseState.TASHAHHUD,
                    rakatCompletedDelta = 1,
                    confidence = out.rakatConfidence,
                )
            }
        }
        assertEquals(4, engine.stateMachine.completedRakats)
        assertEquals(4, counter.state.completed)
        assertEquals(Phase.OVERSHOOT, counter.state.phase)
        assertEquals(MatchStatus.EXTRA, counter.state.match)
    }

    // -------------------------------------------------------------------------
    // 11. TempoModel persistence, HIGH-only updates, and FusionEngine.selfCheckAndRecover
    // -------------------------------------------------------------------------
    @Test
    fun tempoModelPersistenceHighOnlyAndSelfCheckRecover() {
        val tm = TempoModel()
        assertEquals(30_000L, tm.expected(TempoSlot.RAKAT))
        assertEquals(0, tm.completedHighRakats)

        // Update with fast durations (simulating 3 HIGH rakats)
        repeat(3) {
            tm.recordHighConfidenceRakat(
                qiyamMs = 4_000L,
                rukuMs = 1_500L,
                itidalMs = 900L,
                sajda1Ms = 1_600L,
                jalsaMs = 900L,
                sajda2Ms = 1_600L,
                rakatMs = 14_000L,
                sajdaPairSpanMs = 4_200L,
            )
        }
        assertEquals(3, tm.completedHighRakats)
        assertEquals(14_000L, tm.expected(TempoSlot.RAKAT))
        assertEquals(1_600L, tm.expected(TempoSlot.SAJDA))

        // Round-trip encode/decode
        val encoded = tm.encodeToString()
        val restored = TempoModel()
        restored.loadFromString(encoded)
        assertEquals(3, restored.completedHighRakats)
        assertEquals(14_000L, restored.expected(TempoSlot.RAKAT))
        assertEquals(1_600L, restored.expected(TempoSlot.SAJDA))

        // Self-check recovery on FusionEngine must preserve completedRakats and stay finite
        val engine = FusionEngine(TrackingMode.POCKET_CHEST)
        engine.setCompletedRakats(2)
        val recovered = engine.selfCheckAndRecover()
        assertFalse(recovered, "Healthy engine should report no recovery needed")
        assertEquals(2, engine.stateMachine.completedRakats)
    }

    // -------------------------------------------------------------------------
    // 12. Review Fix 1: Sajda Sahw gated by targetRakats (camera + chest missed stand-up vs real Sahw)
    // -------------------------------------------------------------------------
    @Test
    fun sajdaSahwGatedByTargetRakatsPreventsSilentRakatLoss() {
        // 12a. Camera 4-rakat prayer: Rakats 1-2 normal -> middle TASHAHHUD; Rakats 3-4 have seated hip height
        //      (stand-up missed) -> 2 counted + 2 UNCERTAIN_RAKAT(STAND_UP_NOT_OBSERVED) + 0 Sahw.
        run {
            val gen = SyntheticPrayerGenerator(seed = 9912L)
            val engine = FusionEngine(TrackingMode.CAMERA)
            engine.setTargetRakats(4)
            var tMs = 1_000L
            val dtMs = 66L
            var standUpUncertainCount = 0
            var sahwCount = 0

            fun feedCam(posture: String, durMs: Long) {
                val steps = (durMs / dtMs).toInt().coerceAtLeast(1)
                repeat(steps) {
                    val out = engine.stepCameraPose(gen.buildCameraPoseFrame(posture, tMs), 0f, 9.81f, 0f)
                    if (out.eventType == FusionEventType.UNCERTAIN_RAKAT &&
                        (out.uncertainReasonBits and UncertainRakatReason.STAND_UP_NOT_OBSERVED) != 0
                    ) {
                        standUpUncertainCount++
                    }
                    if (out.eventType == FusionEventType.SAJDA_SAHW_DETECTED) {
                        sahwCount++
                    }
                    tMs += dtMs
                }
            }

            // Rakats 1-2 normal, ending in middle Tashahhud
            for (r in 1..2) {
                feedCam("QIYAM", 4_000L)
                feedCam("RUKU", 2_200L)
                feedCam("ITIDAL", 1_400L)
                feedCam("SAJDA", 2_500L)
                feedCam("JALSA", 1_600L)
                feedCam("SAJDA", 2_500L)
                feedCam(if (r == 2) "JALSA" else "QIYAM", 3_000L)
            }
            assertEquals(2, engine.stateMachine.completedRakats)
            assertEquals(PrayerPhaseState.TASHAHHUD, engine.stateMachine.currentState)

            // Rakats 3-4: hip remains at seated height (never stands up to QIYAM)
            repeat(2) {
                feedCam("JALSA", 3_000L)
                feedCam("SAJDA", 2_500L)
                feedCam("JALSA", 1_800L)
                feedCam("SAJDA", 2_500L)
                feedCam("JALSA", 3_000L)
            }

            assertEquals(2, engine.stateMachine.completedRakats, "Camera missed stand-up must not fabricate rakats")
            assertEquals(2, standUpUncertainCount, "Camera missed stand-up on Rakats 3-4 must emit 2 STAND_UP_NOT_OBSERVED uncertain events")
            assertEquals(0, sahwCount, "Camera missed stand-up before targetRakats must emit 0 Sahw events")
        }

        // 12b. Chest pocket 4-rakat prayer: height stuck at -0.45 m after middle Tashahhud -> 2 counted + 2 UNCERTAIN + 0 Sahw
        run {
            val gen = SyntheticPrayerGenerator(seed = 9913L)
            val engine = FusionEngine(TrackingMode.POCKET_CHEST)
            engine.setTargetRakats(4)
            var standUpUncertainCount = 0
            var sahwCount = 0

            val wps = gen.buildPrayerWaypoints(
                mode = TrackingMode.POCKET_CHEST,
                rakats = 2,
                rakatDurationSec = 28,
                finalTashahhudSec = 4,
            ).toMutableList()
            // Rakats 3-4 with drifted height stuck at -0.45 m (never recovers above standUpMinHeightM = -0.35 m)
            repeat(2) {
                wps += SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 6f, heightM = -0.45f, holdMs = 3_000L, transitionMs = 600L)
                wps += SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 122f, heightM = -0.95f, holdMs = 2_600L, transitionMs = 800L)
                wps += SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 8f, heightM = -0.45f, holdMs = 1_800L, transitionMs = 800L)
                wps += SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 122f, heightM = -0.95f, holdMs = 2_600L, transitionMs = 800L)
                wps += SyntheticPrayerGenerator.MotionWaypoint(flexDeg = 8f, heightM = -0.45f, holdMs = 3_000L, transitionMs = 800L)
            }

            gen.streamWaypoints(TrackingMode.POCKET_CHEST, wps, engine) { out ->
                if (out.eventType == FusionEventType.UNCERTAIN_RAKAT &&
                    (out.uncertainReasonBits and UncertainRakatReason.STAND_UP_NOT_OBSERVED) != 0
                ) {
                    standUpUncertainCount++
                }
                if (out.eventType == FusionEventType.SAJDA_SAHW_DETECTED) {
                    sahwCount++
                }
            }
            assertEquals(2, engine.stateMachine.completedRakats, "Chest missed stand-up must keep count at 2")
            assertEquals(2, standUpUncertainCount, "Chest height-drift missed stand-up on Rakats 3-4 must emit 2 STAND_UP_NOT_OBSERVED events")
            assertEquals(0, sahwCount, "Chest missed stand-up before targetRakats must emit 0 Sahw events")
        }

        // 12c. Real Sajda Sahw after Rakat 4 of 4 -> 4 counted + 1 SAJDA_SAHW_DETECTED + 0 uncertain
        run {
            val gen = SyntheticPrayerGenerator(seed = 9914L)
            val engine = FusionEngine(TrackingMode.POCKET_CHEST)
            engine.setTargetRakats(4)
            var standUpUncertainCount = 0
            var sahwCount = 0

            val wps = gen.buildPrayerWaypoints(
                mode = TrackingMode.POCKET_CHEST,
                rakats = 4,
                rakatDurationSec = 26,
                finalTashahhudSec = 4,
            ).toMutableList()
            wps += gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", holdMs = 2_500L, transitionMs = 800L)
            wps += gen.waypointFor(TrackingMode.POCKET_CHEST, "JALSA", holdMs = 1_800L, transitionMs = 800L)
            wps += gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", holdMs = 2_500L, transitionMs = 800L)
            wps += gen.waypointFor(TrackingMode.POCKET_CHEST, "JALSA", holdMs = 3_500L, transitionMs = 800L)

            gen.streamWaypoints(TrackingMode.POCKET_CHEST, wps, engine) { out ->
                if (out.eventType == FusionEventType.UNCERTAIN_RAKAT &&
                    (out.uncertainReasonBits and UncertainRakatReason.STAND_UP_NOT_OBSERVED) != 0
                ) {
                    standUpUncertainCount++
                }
                if (out.eventType == FusionEventType.SAJDA_SAHW_DETECTED) {
                    sahwCount++
                }
            }
            assertEquals(4, engine.stateMachine.completedRakats, "Real Sahw after Rakat 4 of 4 must keep count at 4")
            assertEquals(1, sahwCount, "Real Sahw after Rakat 4 of 4 must emit SAJDA_SAHW_DETECTED once")
            assertEquals(0, standUpUncertainCount, "Real Sahw at target must emit 0 STAND_UP_NOT_OBSERVED events")
        }
    }

    // -------------------------------------------------------------------------
    // 13. Review Fix 2: Prayer Mat Sajda Sahw at target -> 0 extra rakats, 1 Sahw; next 2 pairs -> overshoot
    // -------------------------------------------------------------------------
    @Test
    fun prayerMatSajdaSahwAtTargetDoesNotCountExtraAndSubsequentSunnahCounts() {
        val gen = SyntheticPrayerGenerator(seed = 9915L)
        val engine = FusionEngine(TrackingMode.PRAYER_MAT)
        engine.setTargetRakats(2)
        val counter = RakatCounter(target = 2)
        var sahwCount = 0

        fun addMatPair(wps: MutableList<SyntheticPrayerGenerator.MotionWaypoint>) {
            wps += SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 5_000L, transitionMs = 200L, proxNear = false, lightLux = 150f)
            wps += SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 2_600L, transitionMs = 300L, proxNear = true, lightLux = 6f, floorImpulseMps2 = 0.42f)
            wps += SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 2_000L, transitionMs = 300L, proxNear = false, lightLux = 150f)
            wps += SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 2_600L, transitionMs = 300L, proxNear = true, lightLux = 6f, floorImpulseMps2 = 0.42f)
            wps += SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 3_500L, transitionMs = 300L, proxNear = false, lightLux = 150f)
        }

        // First 2 rakats + 1 Sahw pair
        val wpsPhase1 = mutableListOf(
            SyntheticPrayerGenerator.MotionWaypoint(0f, 0f, holdMs = 2_000L, transitionMs = 200L, proxNear = false, lightLux = 150f),
        )
        repeat(3) { addMatPair(wpsPhase1) }
        gen.streamWaypoints(TrackingMode.PRAYER_MAT, wpsPhase1, engine) { out ->
            when (out.eventType) {
                FusionEventType.RAKAT_COUNTED -> counter.applyFusionUpdate(
                    sajdasInCurrent = 0,
                    rukuSeenInCurrent = false,
                    qiyamSeenInCurrent = false,
                    jalsaSeenInCurrent = false,
                    inTashahhudLock = false,
                    rakatCompletedDelta = 1,
                    confidence = out.rakatConfidence,
                )
                FusionEventType.SAJDA_SAHW_DETECTED -> sahwCount++
                else -> Unit
            }
        }
        assertEquals(2, engine.stateMachine.completedRakats, "Mat 2-rakat + Sahw pair must count 2 rakats")
        assertEquals(1, sahwCount, "First extra mat pair at target must emit SAJDA_SAHW_DETECTED")
        assertEquals(2, engine.tempoModel.completedHighRakats, "Mat Sahw must NOT update TempoModel")

        // Next 2 full pairs (e.g., following Sunnah without reset) must count normally -> 4 with overshoot
        val wpsPhase2 = mutableListOf<SyntheticPrayerGenerator.MotionWaypoint>()
        repeat(2) { addMatPair(wpsPhase2) }
        gen.streamWaypoints(TrackingMode.PRAYER_MAT, wpsPhase2, engine) { out ->
            when (out.eventType) {
                FusionEventType.RAKAT_COUNTED -> counter.applyFusionUpdate(
                    sajdasInCurrent = 0,
                    rukuSeenInCurrent = false,
                    qiyamSeenInCurrent = false,
                    jalsaSeenInCurrent = false,
                    inTashahhudLock = false,
                    rakatCompletedDelta = 1,
                    confidence = out.rakatConfidence,
                )
                FusionEventType.SAJDA_SAHW_DETECTED -> sahwCount++
                else -> Unit
            }
        }
        assertEquals(4, engine.stateMachine.completedRakats, "Subsequent mat pairs after Sahw must count normally to 4")
        assertEquals(1, sahwCount, "Only the first extra mat pair should be classified as Sahw")
        assertEquals(4, counter.state.completed)
        assertEquals(Phase.OVERSHOOT, counter.state.phase)
        assertEquals(MatchStatus.EXTRA, counter.state.match)
    }

    // -------------------------------------------------------------------------
    // 14. Review Fix 3: TempoModel outlier clamping (6 normal HIGH + 1 extreme 3.5s outlier)
    // -------------------------------------------------------------------------
    @Test
    fun tempoModelOutlierClampingLimitsSingleExtremeHighRakat() {
        val tm = TempoModel()
        val normalDurations = listOf(28_000L, 29_000L, 30_000L, 30_000L, 31_000L, 32_000L)
        for (d in normalDurations) {
            tm.recordHighConfidenceRakat(
                qiyamMs = 12_000L,
                rukuMs = 2_600L,
                itidalMs = 1_500L,
                sajda1Ms = 2_600L,
                jalsaMs = 1_600L,
                sajda2Ms = 2_600L,
                rakatMs = d,
            )
        }
        val beforeMinRakat = tm.minRakatMs()

        // Inject one extreme fast 3.5s outlier
        tm.recordHighConfidenceRakat(rakatMs = 3_500L)
        val afterFastOutlier = tm.minRakatMs()
        val fastDriftRatio = abs(afterFastOutlier - beforeMinRakat).toDouble() / beforeMinRakat.toDouble()
        assertTrue(
            fastDriftRatio < 0.15,
            "Single 3.5s HIGH outlier must shift minRakatMs by < 15% (before=$beforeMinRakat, after=$afterFastOutlier, ratio=$fastDriftRatio)",
        )

        // Inject one extreme slow 180s outlier
        tm.recordHighConfidenceRakat(rakatMs = 180_000L)
        val afterSlowOutlier = tm.minRakatMs()
        val slowDriftRatio = abs(afterSlowOutlier - beforeMinRakat).toDouble() / beforeMinRakat.toDouble()
        assertTrue(
            slowDriftRatio < 0.15,
            "Single 180s HIGH outlier must shift minRakatMs by < 15% (before=$beforeMinRakat, after=$afterSlowOutlier, ratio=$slowDriftRatio)",
        )
    }

    // -------------------------------------------------------------------------
    // 15. Review Fix 4: Manual +1 during Rakat 2 Ruku preserves in-progress rakat -> completes to 3
    // -------------------------------------------------------------------------
    @Test
    fun manualPlusOneMidRukuPreservesInProgressRakatAndCompletes() {
        val gen = SyntheticPrayerGenerator(seed = 9916L)
        val engine = FusionEngine(TrackingMode.POCKET_CHEST)
        engine.setTargetRakats(4)

        // Rakat 1 -> completes (count = 1), enters QIYAM of Rakat 2, then RUKU of Rakat 2
        val part1 = mutableListOf(
            gen.waypointFor(TrackingMode.POCKET_CHEST, "QIYAM", holdMs = 2_000L, transitionMs = 200L),
            // Rakat 1
            gen.waypointFor(TrackingMode.POCKET_CHEST, "QIYAM", holdMs = 6_000L, transitionMs = 800L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "RUKU", holdMs = 2_400L, transitionMs = 800L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "ITIDAL", holdMs = 1_500L, transitionMs = 800L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", holdMs = 2_600L, transitionMs = 800L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "JALSA", holdMs = 1_600L, transitionMs = 800L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", holdMs = 2_600L, transitionMs = 800L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "QIYAM", holdMs = 5_000L, transitionMs = 800L),
            // Rakat 2 enters RUKU
            gen.waypointFor(TrackingMode.POCKET_CHEST, "RUKU", holdMs = 2_400L, transitionMs = 800L),
        )
        gen.streamWaypoints(TrackingMode.POCKET_CHEST, part1, engine)
        assertEquals(1, engine.stateMachine.completedRakats, "Rakat 1 must complete before mid-Ruku adjustment")
        assertEquals(PrayerPhaseState.RUKU, engine.stateMachine.currentState, "Engine must be in Rakat 2 RUKU")

        // User taps +1 mid-Ruku: count 1 -> 2 WITHOUT wiping in-progress RUKU phase!
        engine.setCompletedRakats(2)
        assertEquals(2, engine.stateMachine.completedRakats)
        assertEquals(PrayerPhaseState.RUKU, engine.stateMachine.currentState, "Manual +1 must NOT reset RUKU to IDLE")

        // Finish Rakat 2: I'tidal -> Sajda 1 -> Jalsa -> Sajda 2 -> Tashahhud
        val part2 = listOf(
            gen.waypointFor(TrackingMode.POCKET_CHEST, "ITIDAL", holdMs = 1_500L, transitionMs = 800L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", holdMs = 2_600L, transitionMs = 800L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "JALSA", holdMs = 1_600L, transitionMs = 800L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", holdMs = 2_600L, transitionMs = 800L),
            gen.waypointFor(TrackingMode.POCKET_CHEST, "JALSA", holdMs = 3_500L, transitionMs = 800L),
        )
        gen.streamWaypoints(TrackingMode.POCKET_CHEST, part2, engine)
        assertEquals(3, engine.stateMachine.completedRakats, "In-progress Rakat 2 must still complete after mid-Ruku +1 (2 -> 3)")

        // Confirm resetCycleForNewStart DOES clear cycle state for session boundary resets (Masbuq / Reset / Taraweeh)
        engine.resetCycleForNewStart(1)
        assertEquals(1, engine.stateMachine.completedRakats)
        assertEquals(PrayerPhaseState.IDLE, engine.stateMachine.currentState)
    }

    // -------------------------------------------------------------------------
    // 16. Review Fix 5a: Per-mode TempoModel configure & reload isolation (CHEST vs TROUSER)
    // -------------------------------------------------------------------------
    @Test
    fun tempoModelPerModeConfigureAndReloadAreIsolated() {
        val chestEngine = FusionEngine(TrackingMode.POCKET_CHEST)
        repeat(4) {
            chestEngine.tempoModel.recordHighConfidenceRakat(
                qiyamMs = 5_000L,
                rukuMs = 1_500L,
                sajda1Ms = 1_700L,
                jalsaMs = 1_000L,
                sajda2Ms = 1_700L,
                rakatMs = 16_000L,
            )
        }
        val chestEncoded = chestEngine.encodeTempoModel()

        val trouserEngine = FusionEngine(TrackingMode.POCKET_TROUSER)
        repeat(4) {
            trouserEngine.tempoModel.recordHighConfidenceRakat(
                qiyamMs = 22_000L,
                rukuMs = 4_000L,
                sajda1Ms = 4_200L,
                jalsaMs = 2_600L,
                sajda2Ms = 4_200L,
                rakatMs = 52_000L,
            )
        }
        val trouserEncoded = trouserEngine.encodeTempoModel()

        // Reload each mode into a shared engine via configure(...) and verify strict isolation
        val shared = FusionEngine(TrackingMode.POCKET_CHEST)
        shared.configure(TrackingMode.POCKET_CHEST, tempoEncoded = chestEncoded)
        assertEquals(16_000L, shared.tempoModel.expected(TempoSlot.RAKAT))
        assertEquals(1_700L, shared.tempoModel.expected(TempoSlot.SAJDA))

        shared.configure(TrackingMode.POCKET_TROUSER, tempoEncoded = trouserEncoded)
        assertEquals(52_000L, shared.tempoModel.expected(TempoSlot.RAKAT))
        assertEquals(4_200L, shared.tempoModel.expected(TempoSlot.SAJDA))

        // Switching mode without tempoEncoded must reset to defaults rather than leaking prior mode's tempo
        shared.configure(TrackingMode.POCKET_CHEST, tempoEncoded = null)
        assertEquals(TempoSlot.RAKAT.defaultMedianMs, shared.tempoModel.expected(TempoSlot.RAKAT))

        // Reloading chestEncoded again restores exact chest values
        shared.configure(TrackingMode.POCKET_CHEST, tempoEncoded = chestEncoded)
        assertEquals(16_000L, shared.tempoModel.expected(TempoSlot.RAKAT))
    }

    // -------------------------------------------------------------------------
    // 17. Lead Review: resetCycleForNewStart syncs snapshotStatus immediately & Sahw never leaks stale confidence
    // -------------------------------------------------------------------------
    @Test
    fun resetCycleForNewStartSyncsSnapshotAndSahwReportsLastConfidence() {
        val gen = SyntheticPrayerGenerator(seed = 9921L)
        val engine = FusionEngine(TrackingMode.POCKET_CHEST)
        engine.setTargetRakats(2)

        // Complete 2 HIGH rakats ending in TASHAHHUD, then perform Sajda Sahw
        val prayer = mutableListOf(
            gen.waypointFor(TrackingMode.POCKET_CHEST, "QIYAM", holdMs = 2_000L, transitionMs = 200L),
        )
        for (r in 1..2) {
            prayer += gen.waypointFor(TrackingMode.POCKET_CHEST, "QIYAM", holdMs = 5_000L, transitionMs = 700L)
            prayer += gen.waypointFor(TrackingMode.POCKET_CHEST, "RUKU", holdMs = 2_000L, transitionMs = 700L)
            prayer += gen.waypointFor(TrackingMode.POCKET_CHEST, "ITIDAL", holdMs = 1_300L, transitionMs = 700L)
            prayer += gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", holdMs = 2_300L, transitionMs = 700L)
            prayer += gen.waypointFor(TrackingMode.POCKET_CHEST, "JALSA", holdMs = 1_400L, transitionMs = 700L)
            prayer += gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", holdMs = 2_300L, transitionMs = 700L)
            prayer += gen.waypointFor(TrackingMode.POCKET_CHEST, if (r == 2) "JALSA" else "QIYAM", holdMs = 4_000L, transitionMs = 700L)
        }
        // Sajda Sahw inside final TASHAHHUD
        prayer += gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", holdMs = 2_200L, transitionMs = 700L)
        prayer += gen.waypointFor(TrackingMode.POCKET_CHEST, "JALSA", holdMs = 1_300L, transitionMs = 700L)
        prayer += gen.waypointFor(TrackingMode.POCKET_CHEST, "SAJDA", holdMs = 2_200L, transitionMs = 700L)
        prayer += gen.waypointFor(TrackingMode.POCKET_CHEST, "JALSA", holdMs = 3_000L, transitionMs = 700L)

        var sahwConfidence: CounterConfidence? = null
        gen.streamWaypoints(TrackingMode.POCKET_CHEST, prayer, engine) { out ->
            if (out.eventType == FusionEventType.SAJDA_SAHW_DETECTED) {
                sahwConfidence = out.rakatConfidence
            }
        }
        assertEquals(2, engine.stateMachine.completedRakats)
        assertEquals(CounterConfidence.HIGH, sahwConfidence, "Sahw after HIGH rakats must report HIGH confidence")
        assertTrue(engine.snapshotStatus().inTashahhudLock, "Must be in TASHAHHUD before resetCycleForNewStart")

        // resetCycleForNewStart must immediately sync snapshotStatus() without waiting for next step()
        engine.resetCycleForNewStart(completedCount = 1)
        val snap = engine.snapshotStatus()
        assertEquals(1, snap.completedRakats)
        assertEquals(PrayerPhaseState.IDLE, snap.currentState)
        assertFalse(snap.inTashahhudLock, "resetCycleForNewStart must clear stale inTashahhudLock in snapshot")
        assertEquals(FusionEventType.NONE, snap.eventType)
        assertEquals(0, snap.sajdasInCurrent)
        assertFalse(engine.stateMachine.hasNonFiniteState())
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------
    private fun buildCustomSpeedWaypoints(
        gen: SyntheticPrayerGenerator,
        mode: TrackingMode,
        rakats: Int,
        rakatSec: Int,
    ): List<SyntheticPrayerGenerator.MotionWaypoint> {
        val out = mutableListOf(gen.waypointFor(mode, "QIYAM", holdMs = 1_500L, transitionMs = 200L))
        val qiyamMs = when {
            rakatSec <= 20 -> 4_000L
            rakatSec >= 120 -> 115_000L
            else -> 10_000L
        }
        val rukuMs = if (rakatSec <= 20) 1_400L else if (rakatSec >= 120) 6_000L else 3_000L
        val itidalMs = if (rakatSec <= 20) 900L else if (rakatSec >= 120) 3_500L else 2_000L
        val sajdaMs = if (rakatSec <= 20) 1_700L else if (rakatSec >= 120) 6_000L else 3_200L
        val jalsaMs = if (rakatSec <= 20) 900L else if (rakatSec >= 120) 3_500L else 2_000L
        val transMs = if (rakatSec <= 20) 600L else 1_000L

        for (r in 1..rakats) {
            out += gen.waypointFor(mode, "QIYAM", holdMs = qiyamMs, transitionMs = transMs)
            out += gen.waypointFor(mode, "RUKU", holdMs = rukuMs, transitionMs = transMs)
            out += gen.waypointFor(mode, "ITIDAL", holdMs = itidalMs, transitionMs = transMs)
            out += gen.waypointFor(mode, "SAJDA", holdMs = sajdaMs, transitionMs = transMs)
            out += gen.waypointFor(mode, "JALSA", holdMs = jalsaMs, transitionMs = transMs)
            out += gen.waypointFor(mode, "SAJDA", holdMs = sajdaMs, transitionMs = transMs)
            val endPosture = if (r == rakats || r == 2) "JALSA" else "QIYAM"
            out += gen.waypointFor(mode, endPosture, holdMs = 3_500L, transitionMs = transMs)
        }
        return out
    }

    private fun streamSyntheticCameraPrayer(
        gen: SyntheticPrayerGenerator,
        engine: FusionEngine,
        rakats: Int,
        rakatSec: Int,
    ) {
        var tMs = 1_000L
        val dtMs = 66L
        val qiyamMs = when {
            rakatSec <= 20 -> 3_500L
            rakatSec >= 120 -> 115_000L
            else -> 9_000L
        }
        val rukuMs = if (rakatSec <= 20) 1_400L else if (rakatSec >= 120) 5_500L else 2_800L
        val itidalMs = if (rakatSec <= 20) 900L else if (rakatSec >= 120) 3_000L else 1_800L
        val sajdaMs = if (rakatSec <= 20) 1_700L else if (rakatSec >= 120) 5_500L else 3_000L
        val jalsaMs = if (rakatSec <= 20) 900L else if (rakatSec >= 120) 3_000L else 1_800L

        fun feed(posture: String, durMs: Long) {
            val steps = (durMs / dtMs).toInt().coerceAtLeast(1)
            repeat(steps) {
                engine.stepCameraPose(gen.buildCameraPoseFrame(posture, tMs), 0f, 9.81f, 0f)
                tMs += dtMs
            }
        }

        for (r in 1..rakats) {
            feed("QIYAM", qiyamMs)
            feed("RUKU", rukuMs)
            feed("ITIDAL", itidalMs)
            feed("SAJDA", sajdaMs)
            feed("JALSA", jalsaMs)
            feed("SAJDA", sajdaMs)
            feed(if (r == rakats || r == 2) "JALSA" else "QIYAM", 3_000L)
        }
    }

    private fun shiftPoseX(frame: PoseFrame, dx: Float): PoseFrame =
        PoseFrame(
            landmarks = frame.landmarks.map { lm -> Landmark((lm.x + dx).coerceIn(0f, 1f), lm.y, lm.z, lm.visibility) },
            timestampMs = frame.timestampMs,
        )
}
