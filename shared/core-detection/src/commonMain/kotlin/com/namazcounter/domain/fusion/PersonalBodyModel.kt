package com.namazcounter.domain.fusion

import kotlin.math.abs

/**
 * Pure Kotlin stdlib, zero-allocation personal relative body model learned online per user & mode.
 *
 * Stores ONLY **relative** movement metrics (never absolute phone orientation or compass heading!):
 * - Descent magnitude (`Qiyam -> Sajda` vertical drop)
 * - Gravity change between Sajda and Jalsa
 * - Relative height change between Sajda and Jalsa (and polarity sign for style-change detection)
 * - Sajda 1 <-> Sajda 2 similarity gravity spread
 * - Hold & move durations
 * - Learned sensor noise floors
 *
 * Updated strictly from **confidently counted** rakats (never uncertain, slipped, or manual edits).
 * Uses a rolling median ring of size [WINDOW] so outliers cannot corrupt learned values.
 * If front/back pocket polarity flips consistently, resets relative metrics and re-learns automatically.
 */
class PersonalBodyModel {
    private val descentRing = FloatArray(WINDOW)
    private val sjGravRing = FloatArray(WINDOW)
    private val sjHeightAbsRing = FloatArray(WINDOW)
    private val sjSimGravRing = FloatArray(WINDOW)
    private val sajdaHoldMsRing = LongArray(WINDOW)
    private val jalsaHoldMsRing = LongArray(WINDOW)
    private val moveMsRing = LongArray(WINDOW)

    private val fScratch = FloatArray(WINDOW)
    private val lScratch = LongArray(WINDOW)

    private var count: Int = 0
    private var head: Int = 0

    // Tracks recent Sajda->Jalsa height polarity (front/back/sitting style change detection)
    private var lastPolaritySign: Int = 0
    private var oppositePolarityStreak: Int = 0

    var learnedRakats: Int = 0
        private set
    val hasHistory: Boolean get() = learnedRakats > 0

    var descentM: Float = 0f
        private set
    var sajdaJalsaGravDeg: Float = 0f
        private set
    var sajdaJalsaHeightAbsM: Float = 0f
        private set
    var sajdaSimGravDeg: Float = 0f
        private set
    var sajdaHoldMs: Long = 0L
        private set
    var jalsaHoldMs: Long = 0L
        private set
    var moveMs: Long = 0L
        private set
    var gyroNoiseFloorRad: Float = 0f
        private set
    var linNoiseFloorMps2: Float = 0f
        private set
    /** Learned standing gravity-tilt tolerance (deg), bounded to [15, 65] deg, default 25 deg. */
    var standingTiltTolDeg: Float = DEFAULT_STAND_TILT_TOL_DEG
        private set

    fun recordStandingTiltDiff(tiltDiffDeg: Float, minTolDeg: Float = 15f, maxTolDeg: Float = 65f) {
        if (!tiltDiffDeg.isFinite() || tiltDiffDeg < 0f) return
        val observed = (tiltDiffDeg * 1.4f + 8f).coerceIn(minTolDeg, maxTolDeg)
        standingTiltTolDeg = (standingTiltTolDeg * 0.85f + observed * 0.15f).coerceIn(minTolDeg, maxTolDeg)
    }

    fun recordConfidentRakat(
        descentMagM: Float,
        sajdaJalsaGravChangeDeg: Float,
        sajdaJalsaSignedDeltaHM: Float,
        sajda12GravDiffDeg: Float,
        holdSajdaMs: Long,
        holdJalsaMs: Long,
        typicalMoveMs: Long,
        gyroNoiseRad: Float,
        linNoiseMps2: Float,
    ) {
        if (!descentMagM.isFinite() || descentMagM < 0.08f) return
        if (!sajdaJalsaGravChangeDeg.isFinite() || sajdaJalsaGravChangeDeg < 5f) return

        // Detect front-pocket vs back-pocket sitting-height polarity switch (3 consecutive flips -> reset)
        val sign = when {
            sajdaJalsaSignedDeltaHM > 0.06f -> 1
            sajdaJalsaSignedDeltaHM < -0.06f -> -1
            else -> 0
        }
        if (sign != 0) {
            if (lastPolaritySign != 0 && sign == -lastPolaritySign) {
                oppositePolarityStreak += 1
                if (oppositePolarityStreak >= 3) {
                    reset()
                }
            } else {
                oppositePolarityStreak = 0
                lastPolaritySign = sign
            }
        }

        val idx = head
        descentRing[idx] = descentMagM.coerceIn(0.10f, 1.40f)
        sjGravRing[idx] = sajdaJalsaGravChangeDeg.coerceIn(8f, 160f)
        sjHeightAbsRing[idx] = abs(sajdaJalsaSignedDeltaHM).coerceIn(0f, 1.0f)
        sjSimGravRing[idx] = sajda12GravDiffDeg.coerceIn(0f, 45f)
        sajdaHoldMsRing[idx] = holdSajdaMs.coerceIn(200L, 120_000L)
        jalsaHoldMsRing[idx] = holdJalsaMs.coerceIn(150L, 120_000L)
        moveMsRing[idx] = typicalMoveMs.coerceIn(150L, 8_000L)

        head = (head + 1) % WINDOW
        if (count < WINDOW) count += 1
        learnedRakats += 1

        descentM = medianFloat(descentRing, count)
        sajdaJalsaGravDeg = medianFloat(sjGravRing, count)
        sajdaJalsaHeightAbsM = medianFloat(sjHeightAbsRing, count)
        sajdaSimGravDeg = medianFloat(sjSimGravRing, count)
        sajdaHoldMs = medianLong(sajdaHoldMsRing, count)
        jalsaHoldMs = medianLong(jalsaHoldMsRing, count)
        moveMs = medianLong(moveMsRing, count)
        if (gyroNoiseRad.isFinite() && gyroNoiseRad > 0f) gyroNoiseFloorRad = gyroNoiseRad
        if (linNoiseMps2.isFinite() && linNoiseMps2 > 0f) linNoiseFloorMps2 = linNoiseMps2
    }

    private fun medianFloat(ring: FloatArray, n: Int): Float {
        if (n <= 0) return 0f
        for (i in 0 until n) fScratch[i] = ring[i]
        for (i in 1 until n) {
            val k = fScratch[i]
            var j = i - 1
            while (j >= 0 && fScratch[j] > k) {
                fScratch[j + 1] = fScratch[j]
                j -= 1
            }
            fScratch[j + 1] = k
        }
        val mid = n / 2
        return if (n % 2 == 1) fScratch[mid] else 0.5f * (fScratch[mid - 1] + fScratch[mid])
    }

    private fun medianLong(ring: LongArray, n: Int): Long {
        if (n <= 0) return 0L
        for (i in 0 until n) lScratch[i] = ring[i]
        for (i in 1 until n) {
            val k = lScratch[i]
            var j = i - 1
            while (j >= 0 && lScratch[j] > k) {
                lScratch[j + 1] = lScratch[j]
                j -= 1
            }
            lScratch[j + 1] = k
        }
        val mid = n / 2
        return if (n % 2 == 1) lScratch[mid] else (lScratch[mid - 1] + lScratch[mid]) / 2L
    }

    fun reset() {
        count = 0
        head = 0
        learnedRakats = 0
        lastPolaritySign = 0
        oppositePolarityStreak = 0
        descentM = 0f
        sajdaJalsaGravDeg = 0f
        sajdaJalsaHeightAbsM = 0f
        sajdaSimGravDeg = 0f
        sajdaHoldMs = 0L
        jalsaHoldMs = 0L
        moveMs = 0L
        standingTiltTolDeg = DEFAULT_STAND_TILT_TOL_DEG
    }

    fun encodeToString(): String {
        if (learnedRakats <= 0) return ""
        return "bm1|$learnedRakats|$descentM|$sajdaJalsaGravDeg|$sajdaJalsaHeightAbsM|$sajdaSimGravDeg|$sajdaHoldMs|$jalsaHoldMs|$moveMs|$gyroNoiseFloorRad|$linNoiseFloorMps2|$standingTiltTolDeg"
    }

    fun loadFromString(raw: String?) {
        reset()
        if (raw.isNullOrBlank()) return
        val p = raw.split('|')
        if (p.size < 11 || p[0] != "bm1") return
        learnedRakats = p[1].toIntOrNull()?.coerceAtLeast(0) ?: return
        descentM = p[2].toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
        sajdaJalsaGravDeg = p[3].toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
        sajdaJalsaHeightAbsM = p[4].toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
        sajdaSimGravDeg = p[5].toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
        sajdaHoldMs = p[6].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        jalsaHoldMs = p[7].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        moveMs = p[8].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
        gyroNoiseFloorRad = p[9].toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
        linNoiseFloorMps2 = p[10].toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
        standingTiltTolDeg = if (p.size >= 12) {
            p[11].toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(15f, 65f) ?: DEFAULT_STAND_TILT_TOL_DEG
        } else {
            DEFAULT_STAND_TILT_TOL_DEG
        }
    }

    companion object {
        const val WINDOW: Int = 8
        const val DEFAULT_STAND_TILT_TOL_DEG: Float = 25f
    }
}
