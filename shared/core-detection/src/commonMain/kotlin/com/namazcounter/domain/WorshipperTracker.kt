package com.namazcounter.domain

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Normalized 0..1 image-space bounding box for a detected person in the camera viewfinder. */
data class NormalizedBounds(
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float,
) {
    val width: Float get() = (maxX - minX).coerceAtLeast(0f)
    val height: Float get() = (maxY - minY).coerceAtLeast(0f)
    val centerX: Float get() = (minX + maxX) * 0.5f
    val centerY: Float get() = (minY + maxY) * 0.5f
    val area: Float get() = width * height

    fun iou(other: NormalizedBounds): Float {
        val ix1 = max(minX, other.minX)
        val iy1 = max(minY, other.minY)
        val ix2 = min(maxX, other.maxX)
        val iy2 = min(maxY, other.maxY)
        val iw = (ix2 - ix1).coerceAtLeast(0f)
        val ih = (iy2 - iy1).coerceAtLeast(0f)
        val inter = iw * ih
        val union = area + other.area - inter
        return if (union <= 1e-6f) 0f else (inter / union).coerceIn(0f, 1f)
    }

    fun contains(x: Float, y: Float, padding: Float = 0.04f): Boolean =
        x >= (minX - padding) && x <= (maxX + padding) &&
            y >= (minY - padding) && y <= (maxY + padding)

    fun distanceToPoint(x: Float, y: Float): Float =
        hypot(x - centerX, y - centerY)
}

/** Snapshot of one plausible human pose tracked across camera frames. */
data class DetectedPerson(
    val trackId: Int,
    val frame: PoseFrame,
    val bounds: NormalizedBounds,
    val anchorX: Float,
    val anchorY: Float,
    val isLockedTarget: Boolean,
    val posture: Posture,
)

/** Frame-by-frame output of [WorshipperTracker] driving both counting and the selection overlay. */
data class MultiPersonTrackState(
    val people: List<DetectedPerson> = emptyList(),
    val lockedTrackId: Int? = null,
    val lockedFrame: PoseFrame? = null,
    val isTargetTemporarilyLost: Boolean = false,
    val needsSelection: Boolean = false,
    val isManuallyLocked: Boolean = false,
)

/**
 * Pure Kotlin stdlib multi-person spatial tracker for Camera Mode.
 *
 * Solves multi-person confusion (e.g., 2 people in frame: 1 praying, 1 walking/sitting) by:
 * - Assigning stable [DetectedPerson.trackId]s across frames using horizontal prayer-mat column
 *   stability + IoU (allowing large vertical Y travel between Qiyam and Sajda without losing lock).
 * - Prompting the user to tap who is praying whenever 2+ people appear with no active lock,
 *   preventing bystanders from corrupting the rakat count.
 * - Auto-anchoring a solo worshipper after [SOLO_AUTO_LOCK_MS] of continuous tracking so that if
 *   a second person enters the room mid-prayer, tracking stays locked on the praying worshipper.
 * - Never jumping a locked track to a bystander during momentary occlusion ([LOCKED_OCCLUSION_MEMORY_MS]).
 */
class WorshipperTracker(
    private val soloAutoLockMs: Long = SOLO_AUTO_LOCK_MS,
    private val trackStaleMs: Long = TRACK_STALE_MS,
    private val lockedOcclusionMemoryMs: Long = LOCKED_OCCLUSION_MEMORY_MS,
    private val postureClassifier: PostureClassifier = PostureClassifier(),
) {
    private data class Candidate(
        val frame: PoseFrame,
        val bounds: NormalizedBounds,
        val anchorX: Float,
        val anchorY: Float,
        val hipAnchorX: Float,
        val posture: Posture,
        val torsoLen: Float,
        val shoulderWidth: Float,
        val isUpright: Boolean,
    )

    private data class InternalTrack(
        val id: Int,
        var bounds: NormalizedBounds,
        var anchorX: Float,
        var anchorY: Float,
        var matAnchorX: Float,
        var standingTorsoLen: Float,
        var firstSeenMs: Long,
        var lastSeenMs: Long,
        var lastFrame: PoseFrame,
        var lastPosture: Posture,
        var activeThisFrame: Boolean = true,
    )

    private var nextTrackId: Int = 1
    private val tracks = mutableListOf<InternalTrack>()
    private var lockedTrackId: Int? = null
    private var isManuallyLocked: Boolean = false
    private var lockedLastBounds: NormalizedBounds? = null
    private var lockedMatAnchorX: Float = 0.5f
    private var lockedStandingTorsoLen: Float = 0f
    private var lastState: MultiPersonTrackState = MultiPersonTrackState()

    fun currentState(): MultiPersonTrackState = lastState

    fun update(poses: List<PoseFrame>, nowMs: Long): MultiPersonTrackState {
        // 1. Extract plausible human candidates (filters out carpet/furniture hallucinations)
        val candidates = ArrayList<Candidate>(poses.size)
        for (pose in poses) {
            extractCandidate(pose)?.let { candidates.add(it) }
        }

        for (t in tracks) {
            t.activeThisFrame = false
        }

        // 2. Greedy minimum-cost bipartite matching (prioritizing locked track first)
        val matchedTrackIds = HashSet<Int>()
        val matchedCandidateIndices = HashSet<Int>()

        data class MatchPair(val trackIdx: Int, val candIdx: Int, val cost: Float)
        val pairs = ArrayList<MatchPair>(tracks.size * max(1, candidates.size))

        for (ti in tracks.indices) {
            val track = tracks[ti]
            val isLocked = track.id == lockedTrackId
            val timeSinceSeen = (nowMs - track.lastSeenMs).coerceAtLeast(0L)
            val isOcclusionRelockWindow = isLocked && timeSinceSeen in 1L..lockedOcclusionMemoryMs
            val maxAllowedDx = when {
                isLocked && timeSinceSeen > 500L -> LOCKED_REACQUIRE_MAX_DX
                isLocked -> LOCKED_FRAME_MAX_DX
                else -> GENERAL_FRAME_MAX_DX
            }
            val lockedRefTorso = if (isLocked) max(track.standingTorsoLen, lockedStandingTorsoLen) else 0f
            for (ci in candidates.indices) {
                val cand = candidates[ci]

                // Reject much smaller upright child/bystander (< 0.6x locked standing torso) from ever taking over lock
                if (isLocked && lockedRefTorso > 0.08f && cand.torsoLen > 0f) {
                    val isForeshortened = cand.torsoLen < 0.08f ||
                        (cand.shoulderWidth > 0.05f && cand.torsoLen < cand.shoulderWidth * 0.75f)
                    if (cand.torsoLen < CHILD_TORSO_RATIO * lockedRefTorso && cand.isUpright && !isForeshortened) {
                        continue
                    }
                }

                val dx = abs(cand.anchorX - track.anchorX)
                val lockedMatDx = abs(cand.hipAnchorX - lockedMatAnchorX)
                // Hard mat-anchor X gate for locked target: uses pelvis/hip column so side-profile
                // close-range Ruku/Sajda torso leans never drop lock while rejecting side-by-side bystanders.
                if (isLocked && lockedMatDx > LOCKED_MAT_HARD_MAX_DX) {
                    continue
                }
                val matDx = min(
                    abs(cand.hipAnchorX - track.matAnchorX),
                    if (isLocked) lockedMatDx else Float.POSITIVE_INFINITY,
                )
                val effectiveDx = if (isLocked) min(dx, matDx) else dx
                val iou = track.bounds.iou(cand.bounds)
                val lastBoundsIou = if (isLocked) (lockedLastBounds?.iou(cand.bounds) ?: 0f) else 0f
                val bestIou = max(iou, lastBoundsIou)
                val relockByBoundsOrMat = isOcclusionRelockWindow &&
                    lockedMatDx <= LOCKED_MAT_HARD_MAX_DX &&
                    (bestIou >= LOCKED_RELOCK_MIN_IOU || matDx <= LOCKED_MAT_HARD_MAX_DX)
                if (effectiveDx > maxAllowedDx && !relockByBoundsOrMat) continue

                val dy = abs(cand.anchorY - track.anchorY)
                // Prayer postures move heavily along Y (standing <-> prostration) while X stays
                // anchored on the mussalla; weight X stability strongly to resist bystander swaps.
                val cost = effectiveDx * 1.85f + dy * 0.40f + (1f - bestIou) * 0.65f
                if (cost <= MAX_ASSOCIATION_COST || relockByBoundsOrMat) {
                    // Slight priority bonus only when the locked track is actively visible; during
                    // occlusion relock rely on genuine IoU/mat geometry so an occluded locked track
                    // cannot steal an actively-tracked bystander walking across the frame.
                    val adjustedCost = when {
                        isLocked && !isOcclusionRelockWindow -> cost - 0.08f
                        else -> cost
                    }
                    pairs.add(MatchPair(ti, ci, adjustedCost))
                }
            }
        }
        pairs.sortBy { it.cost }

        for (pair in pairs) {
            val track = tracks[pair.trackIdx]
            if (track.id in matchedTrackIds || pair.candIdx in matchedCandidateIndices) continue
            val cand = candidates[pair.candIdx]
            matchedTrackIds.add(track.id)
            matchedCandidateIndices.add(pair.candIdx)

            track.bounds = cand.bounds
            track.anchorX = cand.anchorX
            track.anchorY = cand.anchorY
            // Slowly adapt prayer-mat X column on pelvis/hip anchor so torso leans never drift matAnchorX
            track.matAnchorX = track.matAnchorX * 0.92f + cand.hipAnchorX * 0.08f
            if (cand.isUpright && cand.torsoLen > 0.10f) {
                track.standingTorsoLen = if (track.standingTorsoLen <= 0.08f) {
                    cand.torsoLen
                } else if (cand.torsoLen >= track.standingTorsoLen * 0.72f) {
                    track.standingTorsoLen * 0.90f + cand.torsoLen * 0.10f
                } else {
                    track.standingTorsoLen
                }
            }
            if (track.id == lockedTrackId) {
                lockedLastBounds = track.bounds
                lockedMatAnchorX = track.matAnchorX
                if (track.standingTorsoLen > 0.08f) {
                    lockedStandingTorsoLen = track.standingTorsoLen
                }
            }
            track.lastSeenMs = nowMs
            track.lastFrame = cand.frame
            track.lastPosture = cand.posture
            track.activeThisFrame = true
        }

        // 3. Create new tracks for unmatched candidates
        for (ci in candidates.indices) {
            if (ci in matchedCandidateIndices) continue
            val cand = candidates[ci]
            tracks.add(
                InternalTrack(
                    id = nextTrackId++,
                    bounds = cand.bounds,
                    anchorX = cand.anchorX,
                    anchorY = cand.anchorY,
                    matAnchorX = cand.hipAnchorX,
                    standingTorsoLen = if (cand.isUpright && cand.torsoLen > 0.10f) cand.torsoLen else 0f,
                    firstSeenMs = nowMs,
                    lastSeenMs = nowMs,
                    lastFrame = cand.frame,
                    lastPosture = cand.posture,
                    activeThisFrame = true,
                ),
            )
        }

        // 4. Prune expired non-locked tracks (keep locked track longer across brief occlusions)
        val iterator = tracks.iterator()
        while (iterator.hasNext()) {
            val t = iterator.next()
            if (t.activeThisFrame) continue
            val ageMs = (nowMs - t.lastSeenMs).coerceAtLeast(0L)
            val ttl = if (t.id == lockedTrackId) lockedOcclusionMemoryMs else trackStaleMs
            if (ageMs > ttl) {
                if (t.id == lockedTrackId) {
                    lockedTrackId = null
                    isManuallyLocked = false
                    lockedLastBounds = null
                    lockedStandingTorsoLen = 0f
                }
                iterator.remove()
            }
        }

        // 5. Auto-anchor solo worshipper once continuously tracked for soloAutoLockMs
        val activeTracks = tracks.filter { it.activeThisFrame }
        if (lockedTrackId == null && activeTracks.size == 1) {
            val solo = activeTracks[0]
            if ((nowMs - solo.firstSeenMs) >= soloAutoLockMs) {
                lockedTrackId = solo.id
                isManuallyLocked = false
                lockedLastBounds = solo.bounds
                lockedMatAnchorX = solo.matAnchorX
                lockedStandingTorsoLen = solo.standingTorsoLen
            }
        }

        return buildState(activeTracks)
    }

    /** Manually locks tracking onto a specific [trackId] till session end or [unlockTarget]. */
    fun selectPersonById(trackId: Int): MultiPersonTrackState {
        val target = tracks.firstOrNull { it.id == trackId } ?: return lastState
        lockedTrackId = target.id
        isManuallyLocked = true
        lockedLastBounds = target.bounds
        lockedMatAnchorX = target.matAnchorX
        lockedStandingTorsoLen = target.standingTorsoLen
        return buildState(tracks.filter { it.activeThisFrame })
    }

    /**
     * Selects whichever active detected person contains normalized tap ([normalizedX], [normalizedY]),
     * or falls back to the nearest active person within [TAP_SNAP_RADIUS].
     */
    fun selectPersonAt(normalizedX: Float, normalizedY: Float): MultiPersonTrackState {
        val active = tracks.filter { it.activeThisFrame }
        if (active.isEmpty()) return lastState

        val containing = active
            .filter { it.bounds.contains(normalizedX, normalizedY, padding = 0.05f) }
            .minByOrNull { it.bounds.distanceToPoint(normalizedX, normalizedY) }

        val chosen = containing ?: active
            .map { it to it.bounds.distanceToPoint(normalizedX, normalizedY) }
            .filter { it.second <= TAP_SNAP_RADIUS }
            .minByOrNull { it.second }
            ?.first
            ?: return lastState

        return selectPersonById(chosen.id)
    }

    /** Unlocks the current target so the user can re-select who is praying. */
    fun unlockTarget(): MultiPersonTrackState {
        lockedTrackId = null
        isManuallyLocked = false
        lockedLastBounds = null
        lockedStandingTorsoLen = 0f
        return buildState(tracks.filter { it.activeThisFrame })
    }

    /** Resets all tracked people and target lock (call on session reset or camera flip). */
    fun reset() {
        tracks.clear()
        lockedTrackId = null
        isManuallyLocked = false
        lockedLastBounds = null
        lockedMatAnchorX = 0.5f
        lockedStandingTorsoLen = 0f
        postureClassifier.reset()
        lastState = MultiPersonTrackState()
    }

    private fun buildState(activeTracks: List<InternalTrack>): MultiPersonTrackState {
        val sortedActive = activeTracks.sortedBy { it.bounds.centerX }
        val people = sortedActive.map { t ->
            DetectedPerson(
                trackId = t.id,
                frame = t.lastFrame,
                bounds = t.bounds,
                anchorX = t.anchorX,
                anchorY = t.anchorY,
                isLockedTarget = t.id == lockedTrackId,
                posture = t.lastPosture,
            )
        }

        val currentLockId = lockedTrackId
        val state = when {
            currentLockId != null -> {
                val locked = people.firstOrNull { it.trackId == currentLockId }
                MultiPersonTrackState(
                    people = people,
                    lockedTrackId = currentLockId,
                    lockedFrame = locked?.frame,
                    isTargetTemporarilyLost = locked == null,
                    needsSelection = false,
                    isManuallyLocked = isManuallyLocked,
                )
            }
            people.size >= 2 -> {
                // 2+ people in frame with no lock yet -> hold counting & prompt user to tap worshipper
                MultiPersonTrackState(
                    people = people,
                    lockedTrackId = null,
                    lockedFrame = null,
                    isTargetTemporarilyLost = false,
                    needsSelection = true,
                    isManuallyLocked = false,
                )
            }
            people.size == 1 -> {
                MultiPersonTrackState(
                    people = people,
                    lockedTrackId = null,
                    lockedFrame = people[0].frame,
                    isTargetTemporarilyLost = false,
                    needsSelection = false,
                    isManuallyLocked = false,
                )
            }
            else -> MultiPersonTrackState()
        }

        lastState = state
        return state
    }

    private fun extractCandidate(frame: PoseFrame): Candidate? {
        val landmarks = frame.landmarks
        var visibleCount = 0
        var bodyVisibleCount = 0
        var hasShoulder = false
        var hasHip = false
        var hasLowerBody = false
        var hasArm = false
        var minX = 1f
        var minY = 1f
        var maxX = 0f
        var maxY = 0f
        for (i in 0 until landmarks.size) {
            val lm = landmarks[i]
            if (lm.visibility >= MIN_VISIBILITY) {
                visibleCount++
                if (i >= PoseIndex.LEFT_SHOULDER) {
                    bodyVisibleCount++
                    if (i == PoseIndex.LEFT_SHOULDER || i == PoseIndex.RIGHT_SHOULDER) hasShoulder = true
                    if (i == PoseIndex.LEFT_HIP || i == PoseIndex.RIGHT_HIP) hasHip = true
                    if (i == PoseIndex.LEFT_ELBOW || i == PoseIndex.RIGHT_ELBOW ||
                        i == PoseIndex.LEFT_WRIST || i == PoseIndex.RIGHT_WRIST) {
                        hasArm = true
                    }
                    if (i == PoseIndex.LEFT_KNEE || i == PoseIndex.RIGHT_KNEE ||
                        i == PoseIndex.LEFT_ANKLE || i == PoseIndex.RIGHT_ANKLE) {
                        hasLowerBody = true
                    }
                }
                val x = lm.x.coerceIn(0f, 1f)
                val y = lm.y.coerceIn(0f, 1f)
                if (x < minX) minX = x
                if (y < minY) minY = y
                if (x > maxX) maxX = x
                if (y > maxY) maxY = y
            }
        }
        // Reject face-only busts (zero structural body joints) while accepting face-free
        // structural side/back rigs (>= 4 body joints with shoulder + hip + knee/ankle)
        // as well as foreshortened front-on Ruku/Sajda rigs where knees/ankles tuck behind hips.
        val hasStructuralBodyRig = hasShoulder && hasHip && (hasLowerBody || hasArm) && bodyVisibleCount >= 4
        if (!hasStructuralBodyRig && (visibleCount < MIN_CONFIDENT_LANDMARKS || bodyVisibleCount < 2)) {
            return null
        }
        val spanX = maxX - minX
        val spanY = maxY - minY
        val isCompactForeshortenedSajda = hasStructuralBodyRig && spanX >= 0.14f && spanY >= 0.04f
        if (spanY < 0.06f && !isCompactForeshortenedSajda) return null
        if (spanX < 0.04f && !(hasStructuralBodyRig && spanY >= 0.18f)) return null

        // Add subtle visual margin around skeletal landmarks so the tap box covers head & shoulders
        val padX = ((maxX - minX) * 0.10f).coerceIn(0.02f, 0.05f)
        val padY = ((maxY - minY) * 0.08f).coerceIn(0.02f, 0.05f)
        val bounds = NormalizedBounds(
            minX = (minX - padX).coerceIn(0f, 1f),
            minY = (minY - padY).coerceIn(0f, 1f),
            maxX = (maxX + padX).coerceIn(0f, 1f),
            maxY = (maxY + padY).coerceIn(0f, 1f),
        )

        // Anchor X/Y on torso (hips + shoulders) when available — far more stable across postures
        var torsoSumX = 0.0
        var torsoSumY = 0.0
        var torsoCount = 0
        for (i in 0 until TORSO_ANCHOR_INDICES.size) {
            val lm = frame[TORSO_ANCHOR_INDICES[i]]
            if (lm != null && lm.visibility >= MIN_VISIBILITY) {
                torsoSumX += lm.x.toDouble()
                torsoSumY += lm.y.toDouble()
                torsoCount++
            }
        }
        val anchorX = if (torsoCount > 0) (torsoSumX.toFloat() / torsoCount) else bounds.centerX
        val anchorY = if (torsoCount > 0) (torsoSumY.toFloat() / torsoCount) else bounds.centerY

        val ls = frame[PoseIndex.LEFT_SHOULDER]?.takeIf { it.visibility >= MIN_VISIBILITY }
        val rs = frame[PoseIndex.RIGHT_SHOULDER]?.takeIf { it.visibility >= MIN_VISIBILITY }
        val lh = frame[PoseIndex.LEFT_HIP]?.takeIf { it.visibility >= MIN_VISIBILITY }
        val rh = frame[PoseIndex.RIGHT_HIP]?.takeIf { it.visibility >= MIN_VISIBILITY }
        val shoulderWidth = if (ls != null && rs != null) hypot(ls.x - rs.x, ls.y - rs.y) else 0f
        var torsoLen = 0f
        var isUpright = false
        if ((ls != null || rs != null) && (lh != null || rh != null)) {
            val shX = when {
                ls != null && rs != null -> (ls.x + rs.x) * 0.5f
                ls != null -> ls.x
                rs != null -> rs.x
                else -> 0f
            }
            val shY = when {
                ls != null && rs != null -> (ls.y + rs.y) * 0.5f
                ls != null -> ls.y
                rs != null -> rs.y
                else -> 0f
            }
            val hipX = when {
                lh != null && rh != null -> (lh.x + rh.x) * 0.5f
                lh != null -> lh.x
                rh != null -> rh.x
                else -> 0f
            }
            val hipY = when {
                lh != null && rh != null -> (lh.y + rh.y) * 0.5f
                lh != null -> lh.y
                rh != null -> rh.y
                else -> 0f
            }
            torsoLen = hypot(shX - hipX, shY - hipY)
            isUpright = shY < hipY && abs(shX - hipX) <= (hipY - shY) * 0.70f
        }

        val hipAnchorX = when {
            lh != null && rh != null -> (lh.x + rh.x) * 0.5f
            lh != null -> lh.x
            rh != null -> rh.x
            else -> anchorX
        }

        val posture = postureClassifier.classify(frame)
        return Candidate(
            frame = frame,
            bounds = bounds,
            anchorX = anchorX.coerceIn(0f, 1f),
            anchorY = anchorY.coerceIn(0f, 1f),
            hipAnchorX = hipAnchorX.coerceIn(0f, 1f),
            posture = posture,
            torsoLen = torsoLen,
            shoulderWidth = shoulderWidth,
            isUpright = isUpright,
        )
    }

    companion object {
        const val MIN_CONFIDENT_LANDMARKS = 6
        const val MIN_VISIBILITY = 0.36f
        const val SOLO_AUTO_LOCK_MS = 1_500L
        const val TRACK_STALE_MS = 2_500L
        const val LOCKED_OCCLUSION_MEMORY_MS = 12_000L
        private const val LOCKED_RELOCK_MIN_IOU = 0.25f
        private const val CHILD_TORSO_RATIO = 0.60f
        private const val GENERAL_FRAME_MAX_DX = 0.28f
        private const val LOCKED_FRAME_MAX_DX = 0.15f
        private const val LOCKED_REACQUIRE_MAX_DX = 0.15f
        const val LOCKED_MAT_HARD_MAX_DX = 0.15f
        private const val MAX_ASSOCIATION_COST = 1.15f
        private const val TAP_SNAP_RADIUS = 0.18f
        private val TORSO_ANCHOR_INDICES = intArrayOf(
            PoseIndex.LEFT_SHOULDER,
            PoseIndex.RIGHT_SHOULDER,
            PoseIndex.LEFT_HIP,
            PoseIndex.RIGHT_HIP,
        )
    }
}
