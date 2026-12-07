package com.namazcounter.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorshipperTrackerTest {

    private fun standingPose(centerX: Float, timestampMs: Long): PoseFrame {
        val lms = MutableList(PoseIndex.COUNT) { Landmark(centerX, 0.50f, visibility = 0.9f) }
        lms[PoseIndex.NOSE] = Landmark(centerX, 0.18f, visibility = 0.95f)
        lms[PoseIndex.LEFT_SHOULDER] = Landmark(centerX - 0.06f, 0.28f, visibility = 0.95f)
        lms[PoseIndex.RIGHT_SHOULDER] = Landmark(centerX + 0.06f, 0.28f, visibility = 0.95f)
        lms[PoseIndex.LEFT_HIP] = Landmark(centerX - 0.05f, 0.52f, visibility = 0.95f)
        lms[PoseIndex.RIGHT_HIP] = Landmark(centerX + 0.05f, 0.52f, visibility = 0.95f)
        lms[PoseIndex.LEFT_KNEE] = Landmark(centerX - 0.05f, 0.72f, visibility = 0.95f)
        lms[PoseIndex.RIGHT_KNEE] = Landmark(centerX + 0.05f, 0.72f, visibility = 0.95f)
        lms[PoseIndex.LEFT_ANKLE] = Landmark(centerX - 0.05f, 0.90f, visibility = 0.95f)
        lms[PoseIndex.RIGHT_ANKLE] = Landmark(centerX + 0.05f, 0.90f, visibility = 0.95f)
        return PoseFrame(lms, timestampMs)
    }

    private fun sajdaPose(centerX: Float, timestampMs: Long): PoseFrame {
        val lms = MutableList(PoseIndex.COUNT) { Landmark(centerX, 0.80f, visibility = 0.9f) }
        lms[PoseIndex.NOSE] = Landmark(centerX - 0.07f, 0.86f, visibility = 0.95f)
        lms[PoseIndex.LEFT_SHOULDER] = Landmark(centerX - 0.05f, 0.82f, visibility = 0.95f)
        lms[PoseIndex.RIGHT_SHOULDER] = Landmark(centerX - 0.01f, 0.82f, visibility = 0.95f)
        lms[PoseIndex.LEFT_HIP] = Landmark(centerX + 0.02f, 0.72f, visibility = 0.95f)
        lms[PoseIndex.RIGHT_HIP] = Landmark(centerX + 0.05f, 0.72f, visibility = 0.95f)
        lms[PoseIndex.LEFT_KNEE] = Landmark(centerX + 0.05f, 0.85f, visibility = 0.95f)
        lms[PoseIndex.RIGHT_KNEE] = Landmark(centerX + 0.07f, 0.85f, visibility = 0.95f)
        lms[PoseIndex.LEFT_ANKLE] = Landmark(centerX + 0.08f, 0.86f, visibility = 0.95f)
        lms[PoseIndex.RIGHT_ANKLE] = Landmark(centerX + 0.10f, 0.86f, visibility = 0.95f)
        return PoseFrame(lms, timestampMs)
    }

    @Test
    fun twoPeopleWithoutLockRequiresSelectionAndHoldsCounting() {
        val tracker = WorshipperTracker()
        val p1 = standingPose(centerX = 0.25f, timestampMs = 1_000L)
        val p2 = standingPose(centerX = 0.78f, timestampMs = 1_000L)

        val state = tracker.update(listOf(p1, p2), nowMs = 1_000L)
        assertEquals(2, state.people.size)
        assertTrue(state.needsSelection, "Two people without lock must request user selection")
        assertNull(state.lockedFrame, "Counting frame must stay null until user selects the worshipper")
        assertNull(state.lockedTrackId)
    }

    @Test
    fun selectedWorshipperStaysLockedThroughQiyamToSajdaWhileBystanderStandsNearby() {
        val tracker = WorshipperTracker()
        val p1Stand = standingPose(centerX = 0.28f, timestampMs = 1_000L)
        val bystander = standingPose(centerX = 0.78f, timestampMs = 1_000L)

        val initial = tracker.update(listOf(p1Stand, bystander), nowMs = 1_000L)
        val selected = tracker.selectPersonAt(normalizedX = 0.28f, normalizedY = 0.45f)
        assertNotNull(selected.lockedTrackId)
        assertTrue(selected.isManuallyLocked)
        assertFalse(selected.needsSelection)
        assertEquals(p1Stand, selected.lockedFrame)

        // Person 1 drops into Sajda while MediaPipe returns detections in reversed order (bystander first!)
        val p1Sajda = sajdaPose(centerX = 0.30f, timestampMs = 2_000L)
        val bystanderMoved = standingPose(centerX = 0.75f, timestampMs = 2_000L)
        val next = tracker.update(listOf(bystanderMoved, p1Sajda), nowMs = 2_000L)

        assertEquals(selected.lockedTrackId, next.lockedTrackId)
        assertFalse(next.isTargetTemporarilyLost)
        assertEquals(p1Sajda, next.lockedFrame, "Must stay locked on praying person even when detection order flips and posture drops to Sajda")
    }

    @Test
    fun temporaryOcclusionNeverJumpsToBystanderAndReacquiresAtPrayerMatColumn() {
        val tracker = WorshipperTracker()
        val p1 = standingPose(centerX = 0.26f, timestampMs = 1_000L)
        val bystander = standingPose(centerX = 0.78f, timestampMs = 1_000L)
        tracker.update(listOf(p1, bystander), nowMs = 1_000L)
        val locked = tracker.selectPersonAt(0.26f, 0.50f)
        val lockId = assertNotNull(locked.lockedTrackId)

        // Locked worshipper briefly disappears for 3s while bystander stays visible
        val occluded = tracker.update(listOf(standingPose(centerX = 0.76f, timestampMs = 4_000L)), nowMs = 4_000L)
        assertEquals(lockId, occluded.lockedTrackId)
        assertTrue(occluded.isTargetTemporarilyLost)
        assertNull(occluded.lockedFrame, "Must NEVER jump to bystander during occlusion")

        // Locked worshipper reappears at their prayer mat column
        val p1Returned = sajdaPose(centerX = 0.29f, timestampMs = 5_000L)
        val bystanderStillThere = standingPose(centerX = 0.77f, timestampMs = 5_000L)
        val reacquired = tracker.update(listOf(bystanderStillThere, p1Returned), nowMs = 5_000L)
        assertEquals(lockId, reacquired.lockedTrackId)
        assertFalse(reacquired.isTargetTemporarilyLost)
        assertEquals(p1Returned, reacquired.lockedFrame)
    }

    @Test
    fun soloWorshipperAutoLocksAfterThresholdAndIgnoresLateArrivingBystander() {
        val tracker = WorshipperTracker(soloAutoLockMs = 1_500L)
        val t0 = 1_000L
        val s1 = tracker.update(listOf(standingPose(0.32f, t0)), nowMs = t0)
        assertNull(s1.lockedTrackId)
        assertNotNull(s1.lockedFrame)

        // Still alone after 2 seconds -> auto-anchors to solo worshipper
        val s2 = tracker.update(listOf(standingPose(0.33f, t0 + 2_000L)), nowMs = t0 + 2_000L)
        val autoLockId = assertNotNull(s2.lockedTrackId)
        assertFalse(s2.isManuallyLocked)

        // Now a 2nd person walks into frame -> stays locked on original praying person without interrupting!
        val orig = sajdaPose(0.34f, t0 + 3_000L)
        val newcomer = standingPose(0.76f, t0 + 3_000L)
        val s3 = tracker.update(listOf(newcomer, orig), nowMs = t0 + 3_000L)
        assertEquals(autoLockId, s3.lockedTrackId)
        assertFalse(s3.needsSelection)
        assertEquals(orig, s3.lockedFrame)

        // User can explicitly unlock and switch to person 2
        val unlocked = tracker.unlockTarget()
        assertNull(unlocked.lockedTrackId)
        assertTrue(unlocked.needsSelection)
        val switched = tracker.selectPersonAt(0.76f, 0.50f)
        assertEquals(newcomer, switched.lockedFrame)
        assertTrue(switched.isManuallyLocked)
    }

    @Test
    fun scalarCandidateExtractionMatchesExpectedBoundsAnchorAndRejectsInvalidFrames() {
        val tracker = WorshipperTracker()

        // 1. Frame with < 6 visible landmarks must be rejected
        val tooFew = MutableList(PoseIndex.COUNT) { Landmark(0.5f, 0.5f, visibility = 0.1f) }
        repeat(5) { idx -> tooFew[idx] = Landmark(0.2f + idx * 0.05f, 0.2f + idx * 0.1f, visibility = 0.9f) }
        assertTrue(tracker.update(listOf(PoseFrame(tooFew, 1_000L)), 1_000L).people.isEmpty())

        // 2. Tiny bounding box (< 0.04 width or < 0.06 height) must be rejected
        val tinyBox = MutableList(PoseIndex.COUNT) { Landmark(0.5f, 0.5f, visibility = 0.9f) }
        assertTrue(tracker.update(listOf(PoseFrame(tinyBox, 1_100L)), 1_100L).people.isEmpty())

        // 3. Valid pose with torso joints invisible falls back to bounds center for anchor
        val noTorso = MutableList(PoseIndex.COUNT) { Landmark(0.5f, 0.5f, visibility = 0.1f) }
        noTorso[PoseIndex.NOSE] = Landmark(0.40f, 0.20f, visibility = 0.95f)
        noTorso[7] = Landmark(0.35f, 0.22f, visibility = 0.95f) // left ear
        noTorso[8] = Landmark(0.45f, 0.22f, visibility = 0.95f) // right ear
        noTorso[PoseIndex.LEFT_KNEE] = Landmark(0.35f, 0.70f, visibility = 0.95f)
        noTorso[PoseIndex.RIGHT_KNEE] = Landmark(0.45f, 0.70f, visibility = 0.95f)
        noTorso[PoseIndex.LEFT_ANKLE] = Landmark(0.35f, 0.80f, visibility = 0.95f)
        noTorso[PoseIndex.RIGHT_ANKLE] = Landmark(0.45f, 0.80f, visibility = 0.95f)

        val fallbackState = tracker.update(listOf(PoseFrame(noTorso, 1_200L)), 1_200L)
        assertEquals(1, fallbackState.people.size)
        val detected = fallbackState.people.first()
        // Raw X span [0.35..0.45] -> width 0.10 -> padX = 0.02 -> [0.33..0.47], center = 0.40
        // Raw Y span [0.20..0.80] -> height 0.60 -> padY = 0.048 -> [0.152..0.848], center = 0.50
        assertEquals(0.33f, detected.bounds.minX, 0.001f)
        assertEquals(0.47f, detected.bounds.maxX, 0.001f)
        assertEquals(0.152f, detected.bounds.minY, 0.001f)
        assertEquals(0.848f, detected.bounds.maxY, 0.001f)
        assertEquals(detected.bounds.centerX, detected.anchorX, 0.001f)
        assertEquals(detected.bounds.centerY, detected.anchorY, 0.001f)

        // 4. Valid pose with torso joints visible anchors on exact shoulder/hip mean
        val withTorso = standingPose(centerX = 0.70f, timestampMs = 1_300L)
        val tracker2 = WorshipperTracker()
        val torsoState = tracker2.update(listOf(withTorso), 1_300L)
        assertEquals(1, torsoState.people.size)
        val person = torsoState.people.first()
        assertEquals(0.70f, person.anchorX, 0.001f)
        assertEquals(0.40f, person.anchorY, 0.001f) // mean of shoulders (0.28) and hips (0.52)
    }
}
