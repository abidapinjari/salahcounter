package com.namazcounter.domain

/**
 * Immutable diagnostic snapshot of the worshipper's learned prayer tempo.
 * Allocated only when explicitly queried via [PostureMovementGraph.tempoSnapshot].
 */
data class AdaptivePrayerTempo(
    val emaQiyamMs: Long,
    val emaRukuMs: Long,
    val emaSajdaMs: Long,
    val emaJalsaMs: Long,
    val emaRakatMs: Long,
    val adaptiveGlitchHealMs: Long,
    val observedRakats: Int,
    val glitchesHealed: Int,
)

/**
 * Pure Kotlin stdlib, zero-allocation Temporal Movement & Posture Transition Graph.
 *
 * Maintains a fixed-capacity ring buffer of confirmed posture nodes `(posture, enteredAtMs,
 * lastSeenAtMs, dwellMs, entryGapMs, quality)` across ALL 5 tracking modes (Camera, Shirt Pocket,
 * Trouser Pocket, Prayer Mat, Watch IMU) to:
 * 1. Learn adaptive online prayer tempo (fast ~20s/rakat prayers vs slow Taraweeh / Witr Qunoot).
 * 2. Heal brief mid-Sajda occlusion / impossible-transition (`SAJDA -> RUKU`) / low-quality sensor
 *    glitches (`< adaptiveGlitchHealMs`) without adding latency to genuine `SAJDA -> JALSA/QIYAM`
 *    exits or Watch upward-rise transitions.
 * 3. Track canonical prayer graph edges (`Qiyam -> Ruku -> Qawmah -> Sajda 1 -> Jalsa -> Sajda 2 ->
 *    [Tashahhud | Qiyam]`) for sequence validation and diagnostics.
 */
class PostureMovementGraph(
    private val capacity: Int = 32,
) {
    private val postureOrdinals = IntArray(capacity)
    private val enteredAtMs = LongArray(capacity)
    private val lastSeenAtMs = LongArray(capacity)
    private val dwellMs = LongArray(capacity)
    private val entryGapMs = LongArray(capacity)
    private val qualityScores = FloatArray(capacity)

    private var headIndex = -1
    private var count = 0

    // Adaptive tempo EMAs (milliseconds), initialized to typical moderate-pace prayer
    private var emaQiyamMs: Long = 8_000L
    private var emaRukuMs: Long = 2_500L
    private var emaSajdaMs: Long = 2_500L
    private var emaJalsaMs: Long = 2_000L
    private var emaRakatMs: Long = 30_000L
    private var observedRakats: Int = 0
    private var activeRakatStartMs: Long = -1L

    // Mid-Sajda transient glitch healer state (zero allocation)
    private var currentConfirmed: Posture = Posture.UNKNOWN
    private var currentConfirmedSinceMs: Long = -1L
    private var sajdaGlitchStartMs: Long = -1L
    private var glitchesHealedCount: Int = 0

    val nodeCount: Int get() = count
    val currentPosture: Posture get() = currentConfirmed
    val glitchesHealed: Int get() = glitchesHealedCount
    val rakatsObserved: Int get() = observedRakats

    val currentDwellMs: Long
        get() = if (headIndex >= 0) dwellMs[headIndex] else 0L

    val lastTransitionGapMs: Long
        get() = if (headIndex >= 0) entryGapMs[headIndex] else 0L

    /**
     * Adaptive mid-Sajda glitch heal window in `[400..700 ms]` scaled from the user's learned
     * prostration pace. Fast prayers stay snappy (~450ms); slow Taraweeh prayers tolerate slightly
     * longer mid-prostration occlusion/jitter (~650-700ms).
     */
    val adaptiveGlitchHealMs: Long
        get() = (emaSajdaMs * 22L / 100L).coerceIn(MIN_GLITCH_HEAL_MS, MAX_GLITCH_HEAL_MS)

    /**
     * Pre-stabilizer glitch filter (zero heap allocations).
     *
     * When the worshipper is confirmed in [Posture.SAJDA], heals brief transient drops to
     * [Posture.UNKNOWN], anatomically impossible direct [Posture.RUKU] jumps, or low-confidence
     * (`quality < 0.45f`) posture flickers lasting less than [adaptiveGlitchHealMs] when
     * [isUpwardRise] is false. High-confidence `SAJDA -> JALSA/QIYAM` exits and verified Watch
     * upward rises pass through with zero added delay.
     */
    fun filterRawPosture(
        raw: Posture,
        nowMs: Long,
        quality: Float = 1f,
        isUpwardRise: Boolean = false,
    ): Posture {
        val inConfirmedSajda = currentConfirmed == Posture.SAJDA &&
            currentConfirmedSinceMs >= 0L &&
            (nowMs - currentConfirmedSinceMs) >= MIN_SAJDA_DWELL_BEFORE_HEAL_MS

        if (!inConfirmedSajda) {
            sajdaGlitchStartMs = -1L
            return raw
        }

        if (raw == Posture.SAJDA) {
            if (sajdaGlitchStartMs >= 0L) {
                if ((nowMs - sajdaGlitchStartMs).coerceAtLeast(0L) < adaptiveGlitchHealMs) {
                    glitchesHealedCount++
                }
                sajdaGlitchStartMs = -1L
            }
            return Posture.SAJDA
        }

        // Genuine upward rise (Watch IMU) or clean high-confidence JALSA/QIYAM exits pass immediately
        if (isUpwardRise) {
            sajdaGlitchStartMs = -1L
            return raw
        }

        val isImpossibleOrNoisyMidSajda = raw == Posture.UNKNOWN ||
            raw == Posture.RUKU ||
            quality < LOW_QUALITY_GLITCH_THRESHOLD

        if (!isImpossibleOrNoisyMidSajda) {
            sajdaGlitchStartMs = -1L
            return raw
        }

        if (sajdaGlitchStartMs < 0L) {
            sajdaGlitchStartMs = nowMs
        }
        val glitchDuration = (nowMs - sajdaGlitchStartMs).coerceAtLeast(0L)
        return if (glitchDuration < adaptiveGlitchHealMs) {
            Posture.SAJDA
        } else {
            // Do NOT clear sajdaGlitchStartMs here: keep passing raw through continuously so
            // PostureStabilizer can hold & commit genuine sustained exits (e.g. SAJDA -> RUKU/UNKNOWN).
            raw
        }
    }

    /**
     * Records a stabilized [Posture] observation into the fixed ring buffer and updates the
     * online adaptive prayer tempo estimator. Zero heap allocations.
     */
    fun recordStablePosture(
        stable: Posture,
        nowMs: Long,
        quality: Float = 1f,
        rakatCompletedNow: Boolean = false,
    ) {
        val clampedQuality = quality.coerceIn(0f, 1f)

        if (rakatCompletedNow) {
            if (activeRakatStartMs >= 0L) {
                val rakatDur = (nowMs - activeRakatStartMs).coerceIn(10_000L, 180_000L)
                emaRakatMs = blendEma(emaRakatMs, rakatDur)
            }
            observedRakats++
            activeRakatStartMs = -1L
        }

        if (stable == Posture.UNKNOWN) {
            if (currentConfirmed != Posture.UNKNOWN) {
                foldClosedNodeTempo(headIndex)
                currentConfirmed = Posture.UNKNOWN
                currentConfirmedSinceMs = -1L
                sajdaGlitchStartMs = -1L
            }
            return
        }

        if (stable == Posture.QIYAM && activeRakatStartMs < 0L) {
            activeRakatStartMs = nowMs
        }

        if (headIndex >= 0 && postureOrdinals[headIndex] == stable.ordinal && currentConfirmed == stable) {
            lastSeenAtMs[headIndex] = nowMs
            dwellMs[headIndex] = (nowMs - enteredAtMs[headIndex]).coerceAtLeast(0L)
            qualityScores[headIndex] = qualityScores[headIndex] * 0.80f + clampedQuality * 0.20f
            return
        }

        // Transitioning to a new confirmed posture node
        val prevIdx = headIndex
        val gapMs = if (prevIdx >= 0) {
            foldClosedNodeTempo(prevIdx)
            (nowMs - lastSeenAtMs[prevIdx]).coerceAtLeast(0L)
        } else {
            0L
        }

        val nextIdx = (headIndex + 1) % capacity
        postureOrdinals[nextIdx] = stable.ordinal
        enteredAtMs[nextIdx] = nowMs
        lastSeenAtMs[nextIdx] = nowMs
        dwellMs[nextIdx] = 0L
        entryGapMs[nextIdx] = gapMs
        qualityScores[nextIdx] = clampedQuality
        headIndex = nextIdx
        if (count < capacity) count++

        currentConfirmed = stable
        currentConfirmedSinceMs = nowMs
        if (stable != Posture.SAJDA) {
            sajdaGlitchStartMs = -1L
        }
    }

    /** Returns the [Posture] of the N-th most recent node (`0` = latest, `1` = previous). */
    fun recentPosture(stepsBack: Int): Posture {
        if (stepsBack < 0 || stepsBack >= count || headIndex < 0) return Posture.UNKNOWN
        val idx = (headIndex - stepsBack + capacity) % capacity
        val ord = postureOrdinals[idx]
        return if (ord in 0 until POSTURE_VALUES.size) POSTURE_VALUES[ord] else Posture.UNKNOWN
    }

    /** Returns the dwell duration (ms) of the N-th most recent node (`0` = latest). */
    fun recentDwellMs(stepsBack: Int): Long {
        if (stepsBack < 0 || stepsBack >= count || headIndex < 0) return 0L
        val idx = (headIndex - stepsBack + capacity) % capacity
        return dwellMs[idx]
    }

    /** Checks whether moving directly from [from] to [to] is a valid canonical prayer graph edge. */
    fun isCanonicalTransition(from: Posture, to: Posture): Boolean {
        if (from == Posture.UNKNOWN || to == Posture.UNKNOWN || from == to) return true
        return when (from) {
            Posture.QIYAM -> to == Posture.RUKU || to == Posture.SAJDA || to == Posture.JALSA
            Posture.RUKU -> to == Posture.QIYAM || to == Posture.SAJDA
            Posture.SAJDA -> to == Posture.JALSA || to == Posture.QIYAM
            Posture.JALSA -> to == Posture.SAJDA || to == Posture.QIYAM
            Posture.UNKNOWN -> true
        }
    }

    /**
     * Evaluates a stabilized transition `(from -> to)` using canonical prayer edges, recent node
     * history, dwell times, and learned tempo to produce an adjusted confidence score in `0f..1f`.
     * Zero heap allocations.
     */
    fun validateTransitionConfidence(
        from: Posture,
        to: Posture,
        signalQuality: Float,
    ): Float {
        val base = signalQuality.coerceIn(0f, 1f)
        if (to == Posture.UNKNOWN) return 0f
        if (from == Posture.UNKNOWN || from == to) return base
        if (!isCanonicalTransition(from, to)) {
            return (base * 0.35f).coerceIn(0f, 1f)
        }
        val prevDwell = recentDwellMs(0)
        val priorNode = recentPosture(1)
        // Canonical sequence boost: Ruku -> Qiyam -> Sajda, or Sajda -> Jalsa -> Sajda
        val matchesCanonicalChain = (priorNode == Posture.RUKU && from == Posture.QIYAM && to == Posture.SAJDA) ||
            (priorNode == Posture.SAJDA && from == Posture.JALSA && to == Posture.SAJDA) ||
            (priorNode == Posture.QIYAM && from == Posture.RUKU && to == Posture.QIYAM)
        val minExpectedDwell = (emaJalsaMs * 18L / 100L).coerceIn(250L, 600L)
        return when {
            matchesCanonicalChain -> (base + 0.12f).coerceAtMost(1f)
            prevDwell in 1L until minExpectedDwell && to == Posture.SAJDA && from == Posture.JALSA ->
                (base * 0.85f).coerceIn(0.35f, 1f)
            else -> base
        }
    }

    /** Returns true if a direct 1-hop stabilized posture transition is anatomically canonical. */
    fun shouldAcceptStabilizedTransition(from: Posture, to: Posture): Boolean =
        isCanonicalTransition(from, to)

    /**
     * Returns the anatomically required intermediate posture when [PostureStabilizer] has genuinely
     * held a non-adjacent posture (e.g. standing quickly from `JALSA`/`Tashahhud` or `SAJDA` straight
     * into `RUKU`, or sitting directly from `RUKU` to `JALSA`), or [Posture.UNKNOWN] when a direct
     * transition is already canonical.
     *
     * Stepping through [Posture.QIYAM] prevents permanent `prevPosture` deadlocks while transient
     * mid-Sajda flickers remain healed pre-stabilizer by [filterRawPosture]. Zero heap allocations.
     */
    fun inferredBridgePosture(from: Posture, to: Posture): Posture {
        if (isCanonicalTransition(from, to)) return Posture.UNKNOWN
        return when {
            to == Posture.RUKU && (from == Posture.JALSA || from == Posture.SAJDA) -> Posture.QIYAM
            to == Posture.JALSA && from == Posture.RUKU -> Posture.QIYAM
            else -> Posture.UNKNOWN
        }
    }

    /** Returns an immutable snapshot of learned adaptive tempo metrics for diagnostics/tests. */
    fun tempoSnapshot(): AdaptivePrayerTempo = AdaptivePrayerTempo(
        emaQiyamMs = emaQiyamMs,
        emaRukuMs = emaRukuMs,
        emaSajdaMs = emaSajdaMs,
        emaJalsaMs = emaJalsaMs,
        emaRakatMs = emaRakatMs,
        adaptiveGlitchHealMs = adaptiveGlitchHealMs,
        observedRakats = observedRakats,
        glitchesHealed = glitchesHealedCount,
    )

    /** Soft reset on transient pause/guard/mode switch: clears active glitch state, keeps learned tempo. */
    fun clearActiveTransition() {
        currentConfirmed = Posture.UNKNOWN
        currentConfirmedSinceMs = -1L
        sajdaGlitchStartMs = -1L
    }

    /** Full session reset. */
    fun reset() {
        headIndex = -1
        count = 0
        emaQiyamMs = 8_000L
        emaRukuMs = 2_500L
        emaSajdaMs = 2_500L
        emaJalsaMs = 2_000L
        emaRakatMs = 30_000L
        observedRakats = 0
        activeRakatStartMs = -1L
        currentConfirmed = Posture.UNKNOWN
        currentConfirmedSinceMs = -1L
        sajdaGlitchStartMs = -1L
        glitchesHealedCount = 0
    }

    private fun foldClosedNodeTempo(idx: Int) {
        if (idx < 0 || count == 0) return
        val dur = dwellMs[idx]
        if (dur < 400L) return
        when (postureOrdinals[idx]) {
            Posture.QIYAM.ordinal -> emaQiyamMs = blendEma(emaQiyamMs, dur.coerceIn(1_200L, 90_000L))
            Posture.RUKU.ordinal -> emaRukuMs = blendEma(emaRukuMs, dur.coerceIn(700L, 15_000L))
            Posture.SAJDA.ordinal -> emaSajdaMs = blendEma(emaSajdaMs, dur.coerceIn(700L, 15_000L))
            Posture.JALSA.ordinal -> emaJalsaMs = blendEma(emaJalsaMs, dur.coerceIn(600L, 12_000L))
        }
    }

    private fun blendEma(current: Long, sample: Long): Long =
        (current * 3L + sample) / 4L

    companion object {
        private const val MIN_SAJDA_DWELL_BEFORE_HEAL_MS = 350L
        private const val MIN_GLITCH_HEAL_MS = 400L
        private const val MAX_GLITCH_HEAL_MS = 700L
        private const val LOW_QUALITY_GLITCH_THRESHOLD = 0.45f
        private val POSTURE_VALUES = Posture.entries.toTypedArray()
    }
}
