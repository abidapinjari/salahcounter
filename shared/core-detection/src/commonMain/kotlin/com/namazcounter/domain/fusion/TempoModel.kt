package com.namazcounter.domain.fusion

/**
 * Posture and cycle duration slots tracked by [TempoModel].
 */
enum class TempoSlot(val index: Int, val code: String, val defaultMedianMs: Long) {
    QIYAM(0, "q", 12_000L),
    RUKU(1, "r", 2_500L),
    ITIDAL(2, "i", 1_500L),
    SAJDA(3, "s", 2_500L),
    JALSA(4, "j", 1_500L),
    RAKAT(5, "k", 30_000L),
    SAJDA_PAIR_SPAN(6, "p", 7_000L);

    companion object {
        const val SLOT_COUNT: Int = 7
        fun fromCode(code: String): TempoSlot? = entries.firstOrNull { it.code == code }
    }
}

/**
 * Pure Kotlin stdlib, zero-allocation personal tempo model learned online per user and per mode.
 *
 * Maintains a rolling median over the last [WINDOW_SIZE] (8) observations per posture and cycle
 * metric, seeded from population defaults when no user history exists. Updated **only** from
 * rakats counted with `HIGH` confidence so false or noisy cycles never skew personal timing bounds.
 *
 * Units: all durations in milliseconds (`ms`).
 */
class TempoModel(
    private val config: FusionConfig = FusionConfig.DEFAULT,
) {
    private val rings = Array(TempoSlot.SLOT_COUNT) { LongArray(WINDOW_SIZE) }
    private val counts = IntArray(TempoSlot.SLOT_COUNT)
    private val heads = IntArray(TempoSlot.SLOT_COUNT)
    private val medians = LongArray(TempoSlot.SLOT_COUNT) { idx -> TempoSlot.entries[idx].defaultMedianMs }
    private val sortScratch = LongArray(WINDOW_SIZE)

    /** Total number of `HIGH`-confidence rakats incorporated into this model. */
    var completedHighRakats: Int = 0
        private set

    /** Monotonic revision incremented on each persisted-worthy update. */
    var version: Int = 0
        private set

    /** True once at least one `HIGH`-confidence rakat has been recorded. */
    val hasHistory: Boolean
        get() = completedHighRakats > 0

    /** Expected (median) duration in `ms` for [slot], falling back to population defaults. */
    fun expected(slot: TempoSlot): Long = medians[slot.index]

    /** Physiological lower bound in `ms` for [slot]. */
    fun physioFloor(slot: TempoSlot): Long = when (slot) {
        TempoSlot.QIYAM, TempoSlot.ITIDAL -> config.physioFloorQiyamMs
        TempoSlot.RUKU -> config.physioFloorRukuMs
        TempoSlot.SAJDA -> config.physioFloorSajdaMs
        TempoSlot.JALSA -> config.physioFloorJalsaMs
        TempoSlot.RAKAT -> MIN_RAKAT_FLOOR_MS
        TempoSlot.SAJDA_PAIR_SPAN -> MIN_MAT_PAIR_SPAN_FLOOR_MS
    }

    /** Lower plausible bound: `max(physioFloor(p), 0.35 * median)`. */
    fun fastBound(slot: TempoSlot): Long {
        val scaled = (expected(slot) * FAST_BOUND_RATIO).toLong()
        return maxOf(physioFloor(slot), scaled)
    }

    /** Upper plausible bound: `max(3 * median, 120_000 ms)`. */
    fun slowBound(slot: TempoSlot): Long = maxOf(expected(slot) * 3L, MIN_SLOW_BOUND_MS)

    /** Adaptive minimum full-rakat duration: `max(4_000 ms, 0.35 * medianRakat)`. */
    fun minRakatMs(): Long = maxOf(MIN_RAKAT_FLOOR_MS, (expected(TempoSlot.RAKAT) * FAST_BOUND_RATIO).toLong())

    /** Adaptive minimum prayer-mat sajda-pair span: `max(1_800 ms, 0.40 * medianSajdaPairSpan)`. */
    fun matMinPairSpanMs(): Long =
        maxOf(MIN_MAT_PAIR_SPAN_FLOOR_MS, (expected(TempoSlot.SAJDA_PAIR_SPAN) * 0.40f).toLong())

    /** Adaptive maximum prayer-mat gap between Sajda 1 and Sajda 2: `max(20_000 ms, 4 * medianJalsa)`. */
    fun matPairGapMaxMs(): Long = maxOf(20_000L, expected(TempoSlot.JALSA) * 4L)

    /** Adaptive minimum prayer-mat gap between Sajda 1 release and Sajda 2 onset (allows fast Jalsa >= 200 ms). */
    fun matPairGapMinMs(): Long = minOf(config.matPairGapMinMs, fastBound(TempoSlot.JALSA))

    /** Adaptive minimum interval between consecutive prayer-mat sajda pairs. */
    fun matMinBetweenPairsMs(): Long {
        val scaled = (expected(TempoSlot.RAKAT) * 0.12f).toLong()
        return scaled.coerceIn(1_800L, 6_000L)
    }

    /** Adaptive Ruku->I'tidal expiry window: `max(25_000 ms, 3 * medianQiyam)`. */
    fun rukuQiyamExpiryMs(): Long = maxOf(25_000L, expected(TempoSlot.QIYAM) * 3L)

    /** Adaptive prayer-mat phone-covered timeout: `max(60_000 ms, 5 * medianSajda)`. */
    fun matCoverTimeoutMs(): Long = maxOf(config.matCoverMinMs, expected(TempoSlot.SAJDA) * 5L)

    /** Maximum occlusion duration eligible for single-step bridging: `1.5 * expected(slot)`. */
    fun occlusionBridgeMaxMs(slot: TempoSlot): Long =
        (expected(slot) * config.occlusionBridgeMaxRatio).toLong().coerceAtLeast(1_500L)

    /**
     * Records observed posture & cycle durations from a `HIGH`-confidence rakat.
     * Pass `0L` (or negative) for any posture not directly observed in the active tracking mode.
     * Allocation-free on the hot path.
     */
    fun recordHighConfidenceRakat(
        qiyamMs: Long = 0L,
        rukuMs: Long = 0L,
        itidalMs: Long = 0L,
        sajda1Ms: Long = 0L,
        jalsaMs: Long = 0L,
        sajda2Ms: Long = 0L,
        rakatMs: Long = 0L,
        sajdaPairSpanMs: Long = 0L,
    ) {
        var pushedAny = false
        if (qiyamMs > 0L) {
            pushSample(TempoSlot.QIYAM, qiyamMs.coerceIn(250L, 600_000L))
            pushedAny = true
        }
        if (rukuMs > 0L) {
            pushSample(TempoSlot.RUKU, rukuMs.coerceIn(250L, 120_000L))
            pushedAny = true
        }
        if (itidalMs > 0L) {
            pushSample(TempoSlot.ITIDAL, itidalMs.coerceIn(200L, 120_000L))
            pushedAny = true
        }
        if (sajda1Ms > 0L) {
            pushSample(TempoSlot.SAJDA, sajda1Ms.coerceIn(300L, 120_000L))
            pushedAny = true
        }
        if (sajda2Ms > 0L) {
            pushSample(TempoSlot.SAJDA, sajda2Ms.coerceIn(300L, 120_000L))
            pushedAny = true
        }
        if (jalsaMs > 0L) {
            pushSample(TempoSlot.JALSA, jalsaMs.coerceIn(200L, 120_000L))
            pushedAny = true
        }
        if (rakatMs > 0L) {
            pushSample(TempoSlot.RAKAT, rakatMs.coerceIn(3_000L, 900_000L))
            pushedAny = true
        }
        if (sajdaPairSpanMs > 0L) {
            pushSample(TempoSlot.SAJDA_PAIR_SPAN, sajdaPairSpanMs.coerceIn(1_200L, 240_000L))
            pushedAny = true
        }
        if (pushedAny) {
            completedHighRakats += 1
            version += 1
        }
    }

    private fun pushSample(slot: TempoSlot, valueMs: Long, applyOutlierClamp: Boolean = true) {
        val idx = slot.index
        val floor = physioFloor(slot)
        val sanitized = if (applyOutlierClamp && counts[idx] >= OUTLIER_CLAMP_MIN_SAMPLES) {
            val med = medians[idx]
            val low = maxOf(floor, med / 2L)
            val high = maxOf(low, (med * 5L) / 2L)
            valueMs.coerceIn(low, high)
        } else {
            valueMs.coerceAtLeast(floor)
        }
        val ring = rings[idx]
        val head = heads[idx]
        ring[head] = sanitized
        heads[idx] = (head + 1) % WINDOW_SIZE
        val count = (counts[idx] + 1).coerceAtMost(WINDOW_SIZE)
        counts[idx] = count
        medians[idx] = computeMedian(ring, count)
    }

    private fun computeMedian(ring: LongArray, count: Int): Long {
        if (count <= 0) return 0L
        for (i in 0 until count) {
            sortScratch[i] = ring[i]
        }
        // In-place insertion sort over <= 8 longs (zero allocations)
        for (i in 1 until count) {
            val key = sortScratch[i]
            var j = i - 1
            while (j >= 0 && sortScratch[j] > key) {
                sortScratch[j + 1] = sortScratch[j]
                j -= 1
            }
            sortScratch[j + 1] = key
        }
        val mid = count / 2
        return if (count % 2 == 1) {
            sortScratch[mid]
        } else {
            (sortScratch[mid - 1] + sortScratch[mid]) / 2L
        }
    }

    private fun clearBuffersInternal() {
        for (i in 0 until TempoSlot.SLOT_COUNT) {
            counts[i] = 0
            heads[i] = 0
            medians[i] = TempoSlot.entries[i].defaultMedianMs
            val ring = rings[i]
            for (j in 0 until WINDOW_SIZE) ring[j] = 0L
        }
        completedHighRakats = 0
    }

    /** Resets all learned history back to population defaults. */
    fun reset() {
        clearBuffersInternal()
        version += 1
    }

    /** Copies all buffers and learned medians from [other]. */
    fun copyFrom(other: TempoModel) {
        for (i in 0 until TempoSlot.SLOT_COUNT) {
            counts[i] = other.counts[i]
            heads[i] = other.heads[i]
            medians[i] = other.medians[i]
            for (j in 0 until WINDOW_SIZE) {
                rings[i][j] = other.rings[i][j]
            }
        }
        completedHighRakats = other.completedHighRakats
        version += 1
    }

    /** Encodes learned ring buffers into a compact persistence string (`AppPreferences`). */
    fun encodeToString(): String {
        val sb = StringBuilder(192)
        sb.append("v1|").append(completedHighRakats)
        for (slot in TempoSlot.entries) {
            val idx = slot.index
            val count = counts[idx]
            if (count <= 0) continue
            sb.append('|').append(slot.code).append(':')
            val ring = rings[idx]
            // Emit in chronological order (oldest -> newest)
            val start = if (count < WINDOW_SIZE) 0 else heads[idx]
            for (k in 0 until count) {
                if (k > 0) sb.append(',')
                sb.append(ring[(start + k) % WINDOW_SIZE])
            }
        }
        return sb.toString()
    }

    /** Loads previously encoded tempo history from [raw]. Invalid strings leave defaults intact. */
    fun loadFromString(raw: String?) {
        clearBuffersInternal()
        if (raw.isNullOrBlank()) return
        val parts = raw.split('|')
        if (parts.size < 2 || parts[0] != "v1") return
        val savedHigh = parts[1].toIntOrNull()?.coerceAtLeast(0) ?: 0
        var loadedAnySample = false
        for (p in 2 until parts.size) {
            val seg = parts[p]
            val colon = seg.indexOf(':')
            if (colon <= 0 || colon >= seg.length - 1) continue
            val slot = TempoSlot.fromCode(seg.substring(0, colon)) ?: continue
            val nums = seg.substring(colon + 1).split(',')
            for (nStr in nums) {
                val v = nStr.toLongOrNull() ?: continue
                if (v in 150L..900_000L) {
                    pushSample(slot, v, applyOutlierClamp = false)
                    loadedAnySample = true
                }
            }
        }
        completedHighRakats = if (loadedAnySample) savedHigh else 0
    }

    companion object {
        const val WINDOW_SIZE: Int = 8
        const val FAST_BOUND_RATIO: Float = 0.35f
        const val OUTLIER_CLAMP_MIN_SAMPLES: Int = 3
        const val OUTLIER_LOW_RATIO: Float = 0.5f
        const val OUTLIER_HIGH_RATIO: Float = 2.5f
        const val MIN_RAKAT_FLOOR_MS: Long = 4_000L
        const val MIN_MAT_PAIR_SPAN_FLOOR_MS: Long = 1_800L
        const val MIN_SLOW_BOUND_MS: Long = 120_000L
    }
}
