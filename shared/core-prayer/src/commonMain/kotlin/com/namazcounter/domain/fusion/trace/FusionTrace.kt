package com.namazcounter.domain.fusion.trace

import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.ActivityGateReason
import com.namazcounter.domain.fusion.ActivityState
import com.namazcounter.domain.fusion.EvidenceReason
import com.namazcounter.domain.fusion.OcclusionState
import com.namazcounter.domain.fusion.PrayerPhaseState
import com.namazcounter.domain.fusion.UncertainRakatReason

/**
 * Exhaustive reasons why a candidate posture transition or rakat count was held or rejected.
 * Pure Kotlin stdlib enum (zero hot-path allocations).
 */
enum class RejectReason(val shortLabel: String) {
    GATE_HELD("Gate held"),
    NOT_SETTLED("Body not settled"),
    FLOOR_NOT_MET("Hold floor not met"),
    TROUSER_DROP_TOO_SMALL("Drop < 0.30 m"),
    IDLE_DIRECT_TO_RUKU_OR_SAJDA("Must start in Qiyam"),
    QIYAM_DIRECT_TO_SAJDA("Ruku not seen before Sajda"),
    RUKU_DIRECT_TO_SAJDA("Must rise to I'tidal first"),
    RISE_NOT_OBSERVED("Rise between Sajdas not seen"),
    STAND_UP_NOT_CONFIRMED("Stand-up not confirmed"),
    MAT_PAIR_TOO_FAST("Mat pair too fast"),
    MAT_GAP_BETWEEN_PAIRS("Too soon after previous rakat"),
    MAT_NO_FLOOR_IMPULSE("No floor impulse"),
    SCORE_BELOW_THRESHOLD("Rakat score < 0.60"),
    CYCLE_CONTAMINATED("Cycle contaminated by hold"),
    OCCLUDED_TOO_LONG("View blocked too long");

    companion object {
        fun fromOrdinalOrNull(ord: Int): RejectReason? =
            if (ord in entries.indices) entries[ord] else null

        fun fromNameOrNull(name: String): RejectReason? =
            entries.firstOrNull { it.name == name }
    }
}

/** Optional unit tag carried in `TraceEvent.TransitionRejected.detailBits` when a reason may report degrees or meters. */
object RejectDetailUnit {
    const val UNSPECIFIED: Int = 0
    const val DEGREES: Int = 1
    const val METERS: Int = 2
}

/**
 * Immutable discrete trace event emitted alongside the 10 Hz sample ring buffer.
 * Materialized ONLY when [FusionTraceRecorder.snapshot] or [FusionTraceSnapshot.decodeCsv] is called.
 */
sealed interface TraceEvent {
    val tMs: Long

    data class PhaseChange(
        override val tMs: Long,
        val from: PrayerPhaseState,
        val to: PrayerPhaseState,
    ) : TraceEvent

    data class GateHoldStart(
        override val tMs: Long,
        val state: ActivityState,
        val reasonBits: Int,
    ) : TraceEvent

    data class GateHoldEnd(
        override val tMs: Long,
        val state: ActivityState,
        val durationMs: Long,
    ) : TraceEvent

    data class TransitionRejected(
        override val tMs: Long,
        val from: PrayerPhaseState,
        val wanted: PrayerPhaseState,
        val reason: RejectReason,
        val detailValue: Float,
        val detailBits: Int = 0,
    ) : TraceEvent

    data class RakatCounted(
        override val tMs: Long,
        val rakatNumber: Int,
        val score: Float,
        val confidence: CounterConfidence,
        val bridged: Boolean,
        val withoutRuku: Boolean,
    ) : TraceEvent

    data class RakatUncertain(
        override val tMs: Long,
        val score: Float,
        val reasonBits: Int,
    ) : TraceEvent

    data class SajdaSahw(
        override val tMs: Long,
        val sahwCount: Int,
    ) : TraceEvent

    data class GapFrozen(
        override val tMs: Long,
        val gapDurationMs: Long,
    ) : TraceEvent

    data class OcclusionChange(
        override val tMs: Long,
        val from: OcclusionState,
        val to: OcclusionState,
    ) : TraceEvent

    data class ManualAdjust(
        override val tMs: Long,
        val delta: Int,
        val newCompleted: Int,
        val reason: String,
    ) : TraceEvent

    data class CalibrationApplied(
        override val tMs: Long,
        val isUserCalibrated: Boolean,
        val summary: String,
    ) : TraceEvent

    data class MoveSegment(
        override val tMs: Long,
        val deltaHM: Float,
        val gravAngleDeg: Float,
        val durMs: Long,
        val slip: Boolean,
        val transition: String,
        val s1: Float,
        val s2: Float,
        val s3: Float,
        val s4: Float,
        val s5: Float,
        val rejectReason: String,
    ) : TraceEvent
}

/** Bit flags packed into each sample's [FusionTraceSnapshot.flags] byte. */
object TraceSampleFlags {
    const val IS_STILL: Int = 1 shl 0
    const val IN_TRANSITION_WINDOW: Int = 1 shl 1
    const val PROXIMITY_NEAR: Int = 1 shl 2
    const val HAS_PROXIMITY: Int = 1 shl 3
    const val HAS_LIGHT: Int = 1 shl 4
    const val MAT_FLOOR_CORROBORATED: Int = 1 shl 5
    const val MAT_PHONE_COVERED: Int = 1 shl 6
    const val BODY_SETTLED: Int = 1 shl 7
}

/**
 * Allocation-free ring-buffered side-channel trace recorder for Detection V3.
 *
 * - Stores up to [capacitySamples] (default 36,000 = 60 min @ 10 Hz) samples in primitive arrays.
 * - Stores up to [capacityEvents] (default 4,000) discrete events in primitive arrays.
 * - Downsamples 50 Hz sensor steps to 10 Hz (every 5th frame) while ALWAYS recording frames on
 *   which any discrete event fired, and downsamples variable-rate camera frames to <= 10 Hz.
 * - Rate-limits `TransitionRejected` to at most 1 event per `(from, wanted, reason)` per 1,000 ms
 *   using a fixed-size primitive slot table (zero hot-path allocations).
 * - Sets [truncated] = true if either ring buffer wraps.
 */
class FusionTraceRecorder(
    val capacitySamples: Int = DEFAULT_SAMPLE_CAPACITY,
    val capacityEvents: Int = DEFAULT_EVENT_CAPACITY,
    val enabled: Boolean = true,
) {
    init {
        require(capacitySamples > 0) { "capacitySamples must be positive" }
        require(capacityEvents > 0) { "capacityEvents must be positive" }
    }

    // Contiguous AoS sample ring buffer (2 cache lines per sample instead of 26 scattered arrays).
    // Allocates zero backing memory when trace recording is disabled.
    private val capS = if (enabled) capacitySamples else 0
    private val capE = if (enabled) capacityEvents else 0
    private val sTMs = LongArray(capS)
    private val sData = IntArray(capS * SAMPLE_STRIDE)

    private var sampleHead: Int = 0
    private var sampleCountVal: Int = 0
    private var totalSamplesWritten: Long = 0L

    // Event ring buffer (primitive arrays; evText only touched on cold ManualAdjust/CalibrationApplied)
    private val eTMs = LongArray(capE)
    private val eKind = ByteArray(capE)
    private val eA = IntArray(capE)
    private val eB = IntArray(capE)
    private val eC = IntArray(capE)
    private val eF = FloatArray(capE)
    private val eL = LongArray(capE)
    private val eText = arrayOfNulls<String>(capE)

    private var eventHead: Int = 0
    private var eventCountVal: Int = 0
    private var totalEventsWritten: Long = 0L

    // Downsampling & per-frame state (countdown avoids integer division/modulo on 50 Hz hot path)
    private var sensorStrideRemaining: Int = 0
    private var lastSampleRecordedMs: Long = Long.MIN_VALUE
    private var pendingStepsSinceSample: Int = 0
    private var eventsBeforeStep: Long = 0L

    // Zero-allocation rate limiter for TransitionRejected (<= 1 per (from, wanted, reason) per 1 s)
    private val rateKeys = IntArray(if (enabled) REJECT_RATE_SLOTS else 0)
    private val rateLastMs = LongArray(if (enabled) REJECT_RATE_SLOTS else 0)
    private var rateCount: Int = 0
    private var lastRejectKey: Int = -1
    private var lastRejectMs: Long = Long.MIN_VALUE

    var truncated: Boolean = false
        private set

    val sampleCount: Int get() = sampleCountVal
    val eventCount: Int get() = eventCountVal

    /** Marks the start of a pipeline step so [maybeRecordSample] knows if an event fired on this frame. */
    fun beginFrame(stepEventsInFrame: Int = 0) {
        if (!enabled) return
        eventsBeforeStep = totalEventsWritten
        pendingStepsSinceSample += stepEventsInFrame
    }

    /**
     * Fast-path gate for 50 Hz sensor frames: advances the 10 Hz downsample countdown and returns
     * `false` on the 4-of-5 skipped frames (when no event fired) so callers can skip `sqrt` and
     * flag-packing entirely. When this returns `true`, call [maybeRecordSample] with `force = true`.
     */
    fun advanceSensorSampleGate(): Boolean {
        if (!enabled) return false
        val rem = sensorStrideRemaining
        if (rem > 0 && totalEventsWritten == eventsBeforeStep) {
            sensorStrideRemaining = rem - 1
            return false
        }
        sensorStrideRemaining = if (rem <= 0) SENSOR_DOWNSAMPLE_STRIDE - 1 else rem - 1
        return true
    }

    /**
     * Records a sample if [force] is true, an event fired during this frame, this is the first
     * sample, or the 10 Hz downsample gate opens (every 5th sensor frame or >= 100 ms for camera).
     */
    fun maybeRecordSample(
        isCameraFrame: Boolean,
        tMs: Long,
        phase: PrayerPhaseState,
        activityState: ActivityState,
        activityReasonBits: Int,
        occlusionState: OcclusionState,
        evidenceReasonBits: Int,
        flags: Int,
        stillDurationMs: Long,
        qiyamCandMs: Long,
        rukuCandMs: Long,
        sajdaCandMs: Long,
        jalsaCandMs: Long,
        pQiyam: Float,
        pRuku: Float,
        pSajda: Float,
        pJalsa: Float,
        beliefConf: Float,
        flexionDeg: Float,
        lateralDeg: Float,
        twistDeg: Float,
        heightRelQiyamM: Float,
        lastTransitionDeltaM: Float,
        gyroMag: Float,
        linMag: Float,
        lightLux: Float,
        force: Boolean = false,
    ) {
        if (!enabled) return
        val shouldRecord = if (force) {
            true
        } else {
            val eventFired = totalEventsWritten != eventsBeforeStep
            if (eventFired || sampleCountVal == 0) {
                if (!isCameraFrame) {
                    sensorStrideRemaining = if (sensorStrideRemaining <= 0) SENSOR_DOWNSAMPLE_STRIDE - 1 else sensorStrideRemaining - 1
                }
                true
            } else if (isCameraFrame) {
                lastSampleRecordedMs == Long.MIN_VALUE || (tMs - lastSampleRecordedMs) >= CAMERA_MIN_SAMPLE_PERIOD_MS
            } else {
                val rem = sensorStrideRemaining
                if (rem <= 0) {
                    sensorStrideRemaining = SENSOR_DOWNSAMPLE_STRIDE - 1
                    true
                } else {
                    sensorStrideRemaining = rem - 1
                    false
                }
            }
        }

        if (!shouldRecord) return

        // Align any pre-session CalibrationApplied events stamped at 0L before the first frame arrived
        // so boot-relative sensor clocks (e.g. hours after reboot) never stretch the timeline.
        if (sampleCountVal == 0 && tMs > 0L && eventCountVal > 0) {
            val eStart = if (eventCountVal < capE) 0 else eventHead
            for (i in 0 until eventCountVal) {
                val r = (eStart + i) % capE
                if (eKind[r] == KIND_CALIBRATION_APPLIED && eTMs[r] == 0L) {
                    eTMs[r] = tMs
                }
            }
        }

        val idx = sampleHead
        val base = idx * SAMPLE_STRIDE
        val buf = sData
        sTMs[idx] = tMs
        buf[base + OFF_PACKED_STATES] =
            (phase.ordinal and 0xFF) or
                ((activityState.ordinal and 0xFF) shl 8) or
                ((occlusionState.ordinal and 0xFF) shl 16) or
                ((flags and 0xFF) shl 24)
        buf[base + OFF_ACT_BITS] = activityReasonBits
        buf[base + OFF_EV_BITS] = evidenceReasonBits
        buf[base + OFF_STEPS] = pendingStepsSinceSample
        buf[base + OFF_STILL_MS] = clampMsInt(stillDurationMs)
        buf[base + OFF_Q_CAND] = clampMsInt(qiyamCandMs)
        buf[base + OFF_R_CAND] = clampMsInt(rukuCandMs)
        buf[base + OFF_S_CAND] = clampMsInt(sajdaCandMs)
        buf[base + OFF_J_CAND] = clampMsInt(jalsaCandMs)
        buf[base + OFF_P_QIYAM] = pQiyam.toRawBits()
        buf[base + OFF_P_RUKU] = pRuku.toRawBits()
        buf[base + OFF_P_SAJDA] = pSajda.toRawBits()
        buf[base + OFF_P_JALSA] = pJalsa.toRawBits()
        buf[base + OFF_CONF] = beliefConf.toRawBits()
        buf[base + OFF_FLEX] = flexionDeg.toRawBits()
        buf[base + OFF_LAT] = lateralDeg.toRawBits()
        buf[base + OFF_TWIST] = twistDeg.toRawBits()
        buf[base + OFF_H_REL] = heightRelQiyamM.toRawBits()
        buf[base + OFF_H_DELTA] = lastTransitionDeltaM.toRawBits()
        buf[base + OFF_GYRO] = gyroMag.toRawBits()
        buf[base + OFF_LIN] = linMag.toRawBits()
        buf[base + OFF_LUX] = lightLux.toRawBits()

        pendingStepsSinceSample = 0
        lastSampleRecordedMs = tMs

        val nextHead = idx + 1
        sampleHead = if (nextHead == capS) 0 else nextHead
        if (sampleCountVal < capS) {
            sampleCountVal += 1
        } else {
            truncated = true
        }
        totalSamplesWritten += 1L
    }

    private fun clampMsInt(ms: Long): Int =
        if (ms <= 0L) 0 else if (ms >= Int.MAX_VALUE.toLong()) Int.MAX_VALUE else ms.toInt()

    fun recordPhaseChange(tMs: Long, from: PrayerPhaseState, to: PrayerPhaseState) {
        if (!enabled || from == to) return
        pushEvent(tMs, KIND_PHASE_CHANGE, from.ordinal, to.ordinal, 0, 0f, 0L, null)
    }

    fun recordGateHoldStart(tMs: Long, state: ActivityState, reasonBits: Int) {
        if (!enabled) return
        pushEvent(tMs, KIND_GATE_HOLD_START, state.ordinal, reasonBits, 0, 0f, 0L, null)
    }

    fun recordGateHoldEnd(tMs: Long, state: ActivityState, durationMs: Long) {
        if (!enabled) return
        pushEvent(tMs, KIND_GATE_HOLD_END, state.ordinal, 0, 0, 0f, durationMs, null)
    }

    /**
     * Records a `TransitionRejected` event, rate-limited to at most 1 per `(from, wanted, reason)`
     * per 1,000 ms using a fixed-size primitive slot table (zero hot-path allocations).
     */
    fun recordTransitionRejected(
        tMs: Long,
        from: PrayerPhaseState,
        wanted: PrayerPhaseState,
        reason: RejectReason,
        detailValue: Float,
        detailBits: Int = 0,
    ) {
        if (!enabled) return
        val key = (from.ordinal shl 12) or (wanted.ordinal shl 6) or reason.ordinal
        if (key == lastRejectKey && tMs >= lastRejectMs && (tMs - lastRejectMs) < REJECT_RATE_LIMIT_MS) {
            return
        }
        var slot = -1
        var oldestSlot = 0
        var oldestMs = Long.MAX_VALUE
        for (i in 0 until rateCount) {
            if (rateKeys[i] == key) {
                slot = i
                break
            }
            if (rateLastMs[i] < oldestMs) {
                oldestMs = rateLastMs[i]
                oldestSlot = i
            }
        }
        if (slot >= 0) {
            val prevMs = rateLastMs[slot]
            if (tMs >= prevMs && (tMs - prevMs) < REJECT_RATE_LIMIT_MS) {
                lastRejectKey = key
                lastRejectMs = prevMs
                return
            }
            rateLastMs[slot] = tMs
        } else if (rateCount < REJECT_RATE_SLOTS) {
            rateKeys[rateCount] = key
            rateLastMs[rateCount] = tMs
            rateCount += 1
        } else {
            rateKeys[oldestSlot] = key
            rateLastMs[oldestSlot] = tMs
        }
        lastRejectKey = key
        lastRejectMs = tMs
        pushEvent(
            tMs = tMs,
            kind = KIND_TRANSITION_REJECTED,
            a = from.ordinal,
            b = wanted.ordinal,
            c = (reason.ordinal and 0xFF) or (detailBits shl 8),
            f = detailValue,
            l = 0L,
            text = null,
        )
    }

    fun recordRakatCounted(
        tMs: Long,
        rakatNumber: Int,
        score: Float,
        confidence: CounterConfidence,
        bridged: Boolean,
        withoutRuku: Boolean,
    ) {
        if (!enabled) return
        val flags = (if (bridged) 1 else 0) or (if (withoutRuku) 2 else 0)
        pushEvent(tMs, KIND_RAKAT_COUNTED, rakatNumber, confidence.ordinal, flags, score, 0L, null)
    }

    fun recordRakatUncertain(tMs: Long, score: Float, reasonBits: Int) {
        if (!enabled) return
        pushEvent(tMs, KIND_RAKAT_UNCERTAIN, reasonBits, 0, 0, score, 0L, null)
    }

    fun recordSajdaSahw(tMs: Long, sahwCount: Int) {
        if (!enabled) return
        pushEvent(tMs, KIND_SAJDA_SAHW, sahwCount, 0, 0, 0f, 0L, null)
    }

    fun recordGapFrozen(tMs: Long, gapDurationMs: Long) {
        if (!enabled) return
        pushEvent(tMs, KIND_GAP_FROZEN, 0, 0, 0, 0f, gapDurationMs, null)
    }

    fun recordOcclusionChange(tMs: Long, from: OcclusionState, to: OcclusionState) {
        if (!enabled || from == to) return
        pushEvent(tMs, KIND_OCCLUSION_CHANGE, from.ordinal, to.ordinal, 0, 0f, 0L, null)
    }

    fun recordManualAdjust(tMs: Long, delta: Int, newCompleted: Int, reason: String) {
        if (!enabled) return
        pushEvent(tMs, KIND_MANUAL_ADJUST, delta, newCompleted, 0, 0f, 0L, reason)
    }

    fun recordCalibrationApplied(tMs: Long, isUserCalibrated: Boolean, summary: String) {
        if (!enabled) return
        pushEvent(tMs, KIND_CALIBRATION_APPLIED, if (isUserCalibrated) 1 else 0, 0, 0, 0f, 0L, summary)
    }

    /** Records a closed motion-first MOVE segment with relative displacement, angle change, slip, and 5-signal scores. */
    fun recordMoveSegment(
        tMs: Long,
        deltaHM: Float,
        gravAngleDeg: Float,
        durMs: Long,
        slip: Boolean,
        transition: String,
        s1: Float,
        s2: Float,
        s3: Float,
        s4: Float,
        s5: Float,
        rejectReason: String = "",
    ) {
        if (!enabled) return
        val packedS = packSignals(s1, s2, s3, s4, s5)
        val grav10 = (gravAngleDeg.coerceIn(0f, 360f) * 10f).toInt()
        val text = if (rejectReason.isEmpty()) transition else "$transition|$rejectReason"
        pushEvent(
            tMs = tMs,
            kind = KIND_MOVE_SEGMENT,
            a = if (slip) 1 else 0,
            b = grav10,
            c = packedS,
            f = deltaHM,
            l = durMs,
            text = text,
        )
    }

    private fun pushEvent(
        tMs: Long,
        kind: Byte,
        a: Int,
        b: Int,
        c: Int,
        f: Float,
        l: Long,
        text: String?,
    ) {
        val idx = eventHead
        eTMs[idx] = tMs
        eKind[idx] = kind
        eA[idx] = a
        eB[idx] = b
        eC[idx] = c
        eF[idx] = f
        eL[idx] = l
        eText[idx] = text

        eventHead += 1
        if (eventHead == capE) eventHead = 0
        if (eventCountVal < capE) {
            eventCountVal += 1
        } else {
            truncated = true
        }
        totalEventsWritten += 1L
    }

    /** Resets all ring buffers, counters, and rate-limiter slots without reallocating arrays. */
    fun reset() {
        sampleHead = 0
        sampleCountVal = 0
        totalSamplesWritten = 0L
        eventHead = 0
        eventCountVal = 0
        totalEventsWritten = 0L
        sensorStrideRemaining = 0
        lastSampleRecordedMs = Long.MIN_VALUE
        pendingStepsSinceSample = 0
        eventsBeforeStep = 0L
        rateCount = 0
        lastRejectKey = -1
        lastRejectMs = Long.MIN_VALUE
        truncated = false
        for (i in eText.indices) eText[i] = null
    }

    /**
     * Captures a thread-isolated immutable [FusionTraceSnapshot] copying ring contents in chronological order.
     * Cold path — call for post-session review, live graph refresh (<= 2 Hz), or export.
     */
    fun snapshot(
        mode: TrackingMode,
        appVersion: String,
        calibrationSummary: String,
        isUserCalibrated: Boolean,
        expectedRakats: Int,
        countedRakats: Int,
        sajdaSahwCount: Int,
        qiyamFlexDeg: Float,
        rukuFlexDeg: Float,
        sajdaFlexDeg: Float,
        jalsaFlexDeg: Float,
        qiyamFlexSigmaDeg: Float,
        rukuFlexSigmaDeg: Float,
        sajdaFlexSigmaDeg: Float,
        jalsaFlexSigmaDeg: Float,
        qiyamHeightM: Float,
        rukuHeightM: Float,
        sajdaHeightM: Float,
        jalsaHeightM: Float,
        roomLux: Float,
        enterP: Float,
        trouserSajdaMinDropM: Float,
        matShadowEnter: Float,
        matShadowExit: Float,
        handlingLeanDeg: Float,
        lastWindowMs: Long = 0L,
    ): FusionTraceSnapshot {
        val totalS = sampleCountVal
        val sStart = if (totalS < capS || capS == 0) 0 else sampleHead

        val minKeepMs = if (lastWindowMs > 0L && totalS > 0 && capS > 0) {
            val newestIdx = (sampleHead - 1 + capS) % capS
            sTMs[newestIdx] - lastWindowMs
        } else {
            Long.MIN_VALUE
        }

        // Count kept samples when windowing (for live last-60s graph)
        var skipS = 0
        if (minKeepMs != Long.MIN_VALUE && capS > 0) {
            while (skipS < totalS) {
                val ringIdx = (sStart + skipS) % capS
                if (sTMs[ringIdx] >= minKeepMs) break
                skipS += 1
            }
        }
        val n = (totalS - skipS).coerceAtLeast(0)

        val outT = LongArray(n)
        val outPhase = ByteArray(n)
        val outAct = ByteArray(n)
        val outOcc = ByteArray(n)
        val outFlags = ByteArray(n)
        val outActBits = IntArray(n)
        val outEvBits = IntArray(n)
        val outSteps = IntArray(n)
        val outStill = IntArray(n)
        val outQC = IntArray(n)
        val outRC = IntArray(n)
        val outSC = IntArray(n)
        val outJC = IntArray(n)
        val outPQ = FloatArray(n)
        val outPR = FloatArray(n)
        val outPS = FloatArray(n)
        val outPJ = FloatArray(n)
        val outConf = FloatArray(n)
        val outFlex = FloatArray(n)
        val outLat = FloatArray(n)
        val outTwist = FloatArray(n)
        val outHRel = FloatArray(n)
        val outHDelta = FloatArray(n)
        val outGyro = FloatArray(n)
        val outLin = FloatArray(n)
        val outLux = FloatArray(n)

        val buf = sData
        for (i in 0 until n) {
            val r = (sStart + skipS + i) % capS
            val base = r * SAMPLE_STRIDE
            val packed = buf[base + OFF_PACKED_STATES]
            outT[i] = sTMs[r]
            outPhase[i] = (packed and 0xFF).toByte()
            outAct[i] = ((packed ushr 8) and 0xFF).toByte()
            outOcc[i] = ((packed ushr 16) and 0xFF).toByte()
            outFlags[i] = ((packed ushr 24) and 0xFF).toByte()
            outActBits[i] = buf[base + OFF_ACT_BITS]
            outEvBits[i] = buf[base + OFF_EV_BITS]
            outSteps[i] = buf[base + OFF_STEPS]
            outStill[i] = buf[base + OFF_STILL_MS]
            outQC[i] = buf[base + OFF_Q_CAND]
            outRC[i] = buf[base + OFF_R_CAND]
            outSC[i] = buf[base + OFF_S_CAND]
            outJC[i] = buf[base + OFF_J_CAND]
            outPQ[i] = Float.fromBits(buf[base + OFF_P_QIYAM])
            outPR[i] = Float.fromBits(buf[base + OFF_P_RUKU])
            outPS[i] = Float.fromBits(buf[base + OFF_P_SAJDA])
            outPJ[i] = Float.fromBits(buf[base + OFF_P_JALSA])
            outConf[i] = Float.fromBits(buf[base + OFF_CONF])
            outFlex[i] = Float.fromBits(buf[base + OFF_FLEX])
            outLat[i] = Float.fromBits(buf[base + OFF_LAT])
            outTwist[i] = Float.fromBits(buf[base + OFF_TWIST])
            outHRel[i] = Float.fromBits(buf[base + OFF_H_REL])
            outHDelta[i] = Float.fromBits(buf[base + OFF_H_DELTA])
            outGyro[i] = Float.fromBits(buf[base + OFF_GYRO])
            outLin[i] = Float.fromBits(buf[base + OFF_LIN])
            outLux[i] = Float.fromBits(buf[base + OFF_LUX])
        }

        val totalE = eventCountVal
        val eStart = if (totalE < capE || capE == 0) 0 else eventHead
        val events = ArrayList<TraceEvent>(totalE)
        for (i in 0 until totalE) {
            val r = (eStart + i) % capE
            val ts = eTMs[r]
            if (minKeepMs != Long.MIN_VALUE && ts < minKeepMs) continue
            materializeEvent(
                tMs = ts,
                kind = eKind[r],
                a = eA[r],
                b = eB[r],
                c = eC[r],
                f = eF[r],
                l = eL[r],
                text = eText[r],
            )?.let { events.add(it) }
        }

        return FusionTraceSnapshot(
            mode = mode,
            appVersion = appVersion,
            calibrationSummary = calibrationSummary,
            isUserCalibrated = isUserCalibrated,
            expectedRakats = expectedRakats,
            countedRakats = countedRakats,
            sajdaSahwCount = sajdaSahwCount,
            qiyamFlexDeg = qiyamFlexDeg,
            rukuFlexDeg = rukuFlexDeg,
            sajdaFlexDeg = sajdaFlexDeg,
            jalsaFlexDeg = jalsaFlexDeg,
            qiyamFlexSigmaDeg = qiyamFlexSigmaDeg,
            rukuFlexSigmaDeg = rukuFlexSigmaDeg,
            sajdaFlexSigmaDeg = sajdaFlexSigmaDeg,
            jalsaFlexSigmaDeg = jalsaFlexSigmaDeg,
            qiyamHeightM = qiyamHeightM,
            rukuHeightM = rukuHeightM,
            sajdaHeightM = sajdaHeightM,
            jalsaHeightM = jalsaHeightM,
            roomLux = roomLux,
            enterP = enterP,
            trouserSajdaMinDropM = trouserSajdaMinDropM,
            matShadowEnter = matShadowEnter,
            matShadowExit = matShadowExit,
            handlingLeanDeg = handlingLeanDeg,
            truncated = truncated,
            tMs = outT,
            phaseOrd = outPhase,
            activityOrd = outAct,
            occlusionOrd = outOcc,
            flags = outFlags,
            activityReasonBits = outActBits,
            evidenceReasonBits = outEvBits,
            stepEvents = outSteps,
            stillDurationMs = outStill,
            qiyamCandMs = outQC,
            rukuCandMs = outRC,
            sajdaCandMs = outSC,
            jalsaCandMs = outJC,
            pQiyam = outPQ,
            pRuku = outPR,
            pSajda = outPS,
            pJalsa = outPJ,
            beliefConf = outConf,
            flexionDeg = outFlex,
            lateralDeg = outLat,
            twistDeg = outTwist,
            heightRelQiyamM = outHRel,
            lastTransitionDeltaM = outHDelta,
            gyroMag = outGyro,
            linMag = outLin,
            lightLux = outLux,
            events = events,
        )
    }

    private fun materializeEvent(
        tMs: Long,
        kind: Byte,
        a: Int,
        b: Int,
        c: Int,
        f: Float,
        l: Long,
        text: String?,
    ): TraceEvent? = when (kind) {
        KIND_PHASE_CHANGE -> TraceEvent.PhaseChange(
            tMs = tMs,
            from = phaseFromOrd(a),
            to = phaseFromOrd(b),
        )
        KIND_GATE_HOLD_START -> TraceEvent.GateHoldStart(
            tMs = tMs,
            state = activityFromOrd(a),
            reasonBits = b,
        )
        KIND_GATE_HOLD_END -> TraceEvent.GateHoldEnd(
            tMs = tMs,
            state = activityFromOrd(a),
            durationMs = l,
        )
        KIND_TRANSITION_REJECTED -> TraceEvent.TransitionRejected(
            tMs = tMs,
            from = phaseFromOrd(a),
            wanted = phaseFromOrd(b),
            reason = RejectReason.fromOrdinalOrNull(c and 0xFF) ?: RejectReason.SCORE_BELOW_THRESHOLD,
            detailValue = f,
            detailBits = c ushr 8,
        )
        KIND_RAKAT_COUNTED -> TraceEvent.RakatCounted(
            tMs = tMs,
            rakatNumber = a,
            score = f,
            confidence = confidenceFromOrd(b),
            bridged = (c and 1) != 0,
            withoutRuku = (c and 2) != 0,
        )
        KIND_RAKAT_UNCERTAIN -> TraceEvent.RakatUncertain(
            tMs = tMs,
            score = f,
            reasonBits = a,
        )
        KIND_SAJDA_SAHW -> TraceEvent.SajdaSahw(
            tMs = tMs,
            sahwCount = a,
        )
        KIND_GAP_FROZEN -> TraceEvent.GapFrozen(
            tMs = tMs,
            gapDurationMs = l,
        )
        KIND_OCCLUSION_CHANGE -> TraceEvent.OcclusionChange(
            tMs = tMs,
            from = occlusionFromOrd(a),
            to = occlusionFromOrd(b),
        )
        KIND_MANUAL_ADJUST -> TraceEvent.ManualAdjust(
            tMs = tMs,
            delta = a,
            newCompleted = b,
            reason = text ?: "manual",
        )
        KIND_CALIBRATION_APPLIED -> TraceEvent.CalibrationApplied(
            tMs = tMs,
            isUserCalibrated = a != 0,
            summary = text ?: "",
        )
        KIND_MOVE_SEGMENT -> {
            val rawText = text ?: ""
            val sep = rawText.indexOf('|')
            val trans = if (sep >= 0) rawText.substring(0, sep) else rawText
            val rej = if (sep >= 0) rawText.substring(sep + 1) else ""
            TraceEvent.MoveSegment(
                tMs = tMs,
                deltaHM = f,
                gravAngleDeg = b / 10f,
                durMs = l,
                slip = a != 0,
                transition = trans,
                s1 = unpackSignal(c, 0),
                s2 = unpackSignal(c, 1),
                s3 = unpackSignal(c, 2),
                s4 = unpackSignal(c, 3),
                s5 = unpackSignal(c, 4),
                rejectReason = rej,
            )
        }
        else -> null
    }

    companion object {
        const val DEFAULT_SAMPLE_CAPACITY: Int = 36_000
        const val DEFAULT_EVENT_CAPACITY: Int = 4_000
        const val SENSOR_DOWNSAMPLE_STRIDE: Int = 5
        const val CAMERA_MIN_SAMPLE_PERIOD_MS: Long = 100L
        const val REJECT_RATE_LIMIT_MS: Long = 1_000L
        private const val REJECT_RATE_SLOTS: Int = 64

        private const val SAMPLE_STRIDE: Int = 22
        private const val OFF_PACKED_STATES: Int = 0
        private const val OFF_ACT_BITS: Int = 1
        private const val OFF_EV_BITS: Int = 2
        private const val OFF_STEPS: Int = 3
        private const val OFF_STILL_MS: Int = 4
        private const val OFF_Q_CAND: Int = 5
        private const val OFF_R_CAND: Int = 6
        private const val OFF_S_CAND: Int = 7
        private const val OFF_J_CAND: Int = 8
        private const val OFF_P_QIYAM: Int = 9
        private const val OFF_P_RUKU: Int = 10
        private const val OFF_P_SAJDA: Int = 11
        private const val OFF_P_JALSA: Int = 12
        private const val OFF_CONF: Int = 13
        private const val OFF_FLEX: Int = 14
        private const val OFF_LAT: Int = 15
        private const val OFF_TWIST: Int = 16
        private const val OFF_H_REL: Int = 17
        private const val OFF_H_DELTA: Int = 18
        private const val OFF_GYRO: Int = 19
        private const val OFF_LIN: Int = 20
        private const val OFF_LUX: Int = 21

        private const val KIND_PHASE_CHANGE: Byte = 0
        private const val KIND_GATE_HOLD_START: Byte = 1
        private const val KIND_GATE_HOLD_END: Byte = 2
        private const val KIND_TRANSITION_REJECTED: Byte = 3
        private const val KIND_RAKAT_COUNTED: Byte = 4
        private const val KIND_RAKAT_UNCERTAIN: Byte = 5
        private const val KIND_SAJDA_SAHW: Byte = 6
        private const val KIND_GAP_FROZEN: Byte = 7
        private const val KIND_OCCLUSION_CHANGE: Byte = 8
        private const val KIND_MANUAL_ADJUST: Byte = 9
        private const val KIND_CALIBRATION_APPLIED: Byte = 10
        private const val KIND_MOVE_SEGMENT: Byte = 11

        internal fun packSignals(s1: Float, s2: Float, s3: Float, s4: Float, s5: Float): Int {
            val q1 = (s1.coerceIn(0f, 1f) * 63f + 0.5f).toInt() and 0x3F
            val q2 = (s2.coerceIn(0f, 1f) * 63f + 0.5f).toInt() and 0x3F
            val q3 = (s3.coerceIn(0f, 1f) * 63f + 0.5f).toInt() and 0x3F
            val q4 = (s4.coerceIn(0f, 1f) * 63f + 0.5f).toInt() and 0x3F
            val q5 = (s5.coerceIn(0f, 1f) * 63f + 0.5f).toInt() and 0x3F
            return q1 or (q2 shl 6) or (q3 shl 12) or (q4 shl 18) or (q5 shl 24)
        }

        internal fun unpackSignal(packed: Int, slot: Int): Float =
            ((packed ushr (slot * 6)) and 0x3F) / 63f

        internal fun phaseFromOrd(ord: Int): PrayerPhaseState =
            PrayerPhaseState.entries.getOrElse(ord) { PrayerPhaseState.IDLE }

        internal fun activityFromOrd(ord: Int): ActivityState =
            ActivityState.entries.getOrElse(ord) { ActivityState.STILL }

        internal fun occlusionFromOrd(ord: Int): OcclusionState =
            OcclusionState.entries.getOrElse(ord) { OcclusionState.FULL }

        internal fun confidenceFromOrd(ord: Int): CounterConfidence =
            CounterConfidence.entries.getOrElse(ord) { CounterConfidence.HIGH }
    }
}

/**
 * Immutable snapshot of a session's Detection V3 trace (samples + events + metadata/anchors).
 * Supports lossless pure-Kotlin CSV round-trip via [encodeCsv] / [decodeCsv].
 */
class FusionTraceSnapshot(
    val mode: TrackingMode,
    val appVersion: String,
    val calibrationSummary: String,
    val isUserCalibrated: Boolean,
    val expectedRakats: Int,
    val countedRakats: Int,
    val sajdaSahwCount: Int,
    val qiyamFlexDeg: Float,
    val rukuFlexDeg: Float,
    val sajdaFlexDeg: Float,
    val jalsaFlexDeg: Float,
    val qiyamFlexSigmaDeg: Float,
    val rukuFlexSigmaDeg: Float,
    val sajdaFlexSigmaDeg: Float,
    val jalsaFlexSigmaDeg: Float,
    val qiyamHeightM: Float,
    val rukuHeightM: Float,
    val sajdaHeightM: Float,
    val jalsaHeightM: Float,
    val roomLux: Float,
    val enterP: Float,
    val trouserSajdaMinDropM: Float,
    val matShadowEnter: Float,
    val matShadowExit: Float,
    val handlingLeanDeg: Float,
    val truncated: Boolean,
    val tMs: LongArray,
    val phaseOrd: ByteArray,
    val activityOrd: ByteArray,
    val occlusionOrd: ByteArray,
    val flags: ByteArray,
    val activityReasonBits: IntArray,
    val evidenceReasonBits: IntArray,
    val stepEvents: IntArray,
    val stillDurationMs: IntArray,
    val qiyamCandMs: IntArray,
    val rukuCandMs: IntArray,
    val sajdaCandMs: IntArray,
    val jalsaCandMs: IntArray,
    val pQiyam: FloatArray,
    val pRuku: FloatArray,
    val pSajda: FloatArray,
    val pJalsa: FloatArray,
    val beliefConf: FloatArray,
    val flexionDeg: FloatArray,
    val lateralDeg: FloatArray,
    val twistDeg: FloatArray,
    val heightRelQiyamM: FloatArray,
    val lastTransitionDeltaM: FloatArray,
    val gyroMag: FloatArray,
    val linMag: FloatArray,
    val lightLux: FloatArray,
    val events: List<TraceEvent>,
) {
    val sampleCount: Int get() = tMs.size

    val startMs: Long
        get() = when {
            tMs.isNotEmpty() -> tMs[0]
            events.isNotEmpty() -> events.first().tMs
            else -> 0L
        }

    val endMs: Long
        get() = when {
            tMs.isNotEmpty() -> maxOf(tMs[tMs.lastIndex], events.lastOrNull()?.tMs ?: tMs[tMs.lastIndex])
            events.isNotEmpty() -> events.last().tMs
            else -> 0L
        }

    val durationMs: Long
        get() = (endMs - startMs).coerceAtLeast(0L)

    fun phaseAt(i: Int): PrayerPhaseState = FusionTraceRecorder.phaseFromOrd(phaseOrd[i].toInt())
    fun activityAt(i: Int): ActivityState = FusionTraceRecorder.activityFromOrd(activityOrd[i].toInt())
    fun occlusionAt(i: Int): OcclusionState = FusionTraceRecorder.occlusionFromOrd(occlusionOrd[i].toInt())
    fun flagSetAt(i: Int, bit: Int): Boolean = (flags[i].toInt() and bit) != 0

    /** Finds the sample index nearest to [targetMs] via binary search, or -1 if empty. */
    fun nearestSampleIndex(targetMs: Long): Int {
        val n = tMs.size
        if (n == 0) return -1
        if (targetMs <= tMs[0]) return 0
        if (targetMs >= tMs[n - 1]) return n - 1
        var lo = 0
        var hi = n - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val v = tMs[mid]
            when {
                v < targetMs -> lo = mid + 1
                v > targetMs -> hi = mid - 1
                else -> return mid
            }
        }
        val prev = (lo - 1).coerceIn(0, n - 1)
        val next = lo.coerceIn(0, n - 1)
        return if ((targetMs - tMs[prev]) <= (tMs[next] - targetMs)) prev else next
    }

    /** Encodes the full trace snapshot (metadata, samples, events) into a lossless CSV string. */
    fun encodeCsv(): String {
        val sb = StringBuilder(sampleCount * 120 + events.size * 64 + 512)
        sb.append("# format,namaz_trace_v1\n")
        appendMeta(sb, "mode", mode.name)
        appendMeta(sb, "appVersion", appVersion)
        appendMeta(sb, "calibrationSummary", calibrationSummary)
        appendMeta(sb, "isUserCalibrated", if (isUserCalibrated) "1" else "0")
        appendMeta(sb, "expectedRakats", expectedRakats.toString())
        appendMeta(sb, "countedRakats", countedRakats.toString())
        appendMeta(sb, "sajdaSahwCount", sajdaSahwCount.toString())
        appendMeta(sb, "qiyamFlexDeg", qiyamFlexDeg.toString())
        appendMeta(sb, "rukuFlexDeg", rukuFlexDeg.toString())
        appendMeta(sb, "sajdaFlexDeg", sajdaFlexDeg.toString())
        appendMeta(sb, "jalsaFlexDeg", jalsaFlexDeg.toString())
        appendMeta(sb, "qiyamFlexSigmaDeg", qiyamFlexSigmaDeg.toString())
        appendMeta(sb, "rukuFlexSigmaDeg", rukuFlexSigmaDeg.toString())
        appendMeta(sb, "sajdaFlexSigmaDeg", sajdaFlexSigmaDeg.toString())
        appendMeta(sb, "jalsaFlexSigmaDeg", jalsaFlexSigmaDeg.toString())
        appendMeta(sb, "qiyamHeightM", qiyamHeightM.toString())
        appendMeta(sb, "rukuHeightM", rukuHeightM.toString())
        appendMeta(sb, "sajdaHeightM", sajdaHeightM.toString())
        appendMeta(sb, "jalsaHeightM", jalsaHeightM.toString())
        appendMeta(sb, "roomLux", roomLux.toString())
        appendMeta(sb, "enterP", enterP.toString())
        appendMeta(sb, "trouserSajdaMinDropM", trouserSajdaMinDropM.toString())
        appendMeta(sb, "matShadowEnter", matShadowEnter.toString())
        appendMeta(sb, "matShadowExit", matShadowExit.toString())
        appendMeta(sb, "handlingLeanDeg", handlingLeanDeg.toString())
        appendMeta(sb, "truncated", if (truncated) "1" else "0")
        sb.append("row,t_ms,phase,act,act_bits,occ,ev_bits,flags,steps,still_ms,q_cand,r_cand,s_cand,j_cand,p_q,p_r,p_s,p_j,conf,flex,lat,twist,h_rel,h_delta,gyro,lin,lux\n")

        for (i in 0 until sampleCount) {
            sb.append("S,")
                .append(tMs[i]).append(',')
                .append(phaseOrd[i].toInt()).append(',')
                .append(activityOrd[i].toInt()).append(',')
                .append(activityReasonBits[i]).append(',')
                .append(occlusionOrd[i].toInt()).append(',')
                .append(evidenceReasonBits[i]).append(',')
                .append(flags[i].toInt() and 0xFF).append(',')
                .append(stepEvents[i]).append(',')
                .append(stillDurationMs[i]).append(',')
                .append(qiyamCandMs[i]).append(',')
                .append(rukuCandMs[i]).append(',')
                .append(sajdaCandMs[i]).append(',')
                .append(jalsaCandMs[i]).append(',')
                .append(pQiyam[i]).append(',')
                .append(pRuku[i]).append(',')
                .append(pSajda[i]).append(',')
                .append(pJalsa[i]).append(',')
                .append(beliefConf[i]).append(',')
                .append(flexionDeg[i]).append(',')
                .append(lateralDeg[i]).append(',')
                .append(twistDeg[i]).append(',')
                .append(heightRelQiyamM[i]).append(',')
                .append(lastTransitionDeltaM[i]).append(',')
                .append(gyroMag[i]).append(',')
                .append(linMag[i]).append(',')
                .append(lightLux[i])
                .append('\n')
        }

        for (ev in events) {
            sb.append("E,").append(ev.tMs).append(',')
            when (ev) {
                is TraceEvent.PhaseChange ->
                    sb.append("PHASE,").append(ev.from.name).append(',').append(ev.to.name).append(",0,0,0,")
                is TraceEvent.GateHoldStart ->
                    sb.append("GATE_START,").append(ev.state.name).append(',').append(ev.reasonBits).append(",0,0,0,")
                is TraceEvent.GateHoldEnd ->
                    sb.append("GATE_END,").append(ev.state.name).append(",0,0,0,").append(ev.durationMs).append(',')
                is TraceEvent.TransitionRejected ->
                    sb.append("REJECT,").append(ev.from.name).append(',').append(ev.wanted.name).append(',')
                        .append(ev.reason.name).append(',').append(ev.detailValue).append(',')
                        .append(ev.detailBits).append(',')
                is TraceEvent.RakatCounted ->
                    sb.append("RAKAT,").append(ev.rakatNumber).append(',').append(ev.confidence.name).append(',')
                        .append((if (ev.bridged) 1 else 0) or (if (ev.withoutRuku) 2 else 0)).append(',')
                        .append(ev.score).append(",0,")
                is TraceEvent.RakatUncertain ->
                    sb.append("UNCERTAIN,").append(ev.reasonBits).append(",0,0,").append(ev.score).append(",0,")
                is TraceEvent.SajdaSahw ->
                    sb.append("SAHW,").append(ev.sahwCount).append(",0,0,0,0,")
                is TraceEvent.GapFrozen ->
                    sb.append("GAP,0,0,0,0,").append(ev.gapDurationMs).append(',')
                is TraceEvent.OcclusionChange ->
                    sb.append("OCC,").append(ev.from.name).append(',').append(ev.to.name).append(",0,0,0,")
                is TraceEvent.ManualAdjust ->
                    sb.append("MANUAL,").append(ev.delta).append(',').append(ev.newCompleted).append(",0,0,0,")
                        .append(escapeField(ev.reason))
                is TraceEvent.CalibrationApplied ->
                    sb.append("CALIB,").append(if (ev.isUserCalibrated) "1" else "0").append(",0,0,0,0,")
                        .append(escapeField(ev.summary))
                is TraceEvent.MoveSegment -> {
                    val packedS = FusionTraceRecorder.packSignals(ev.s1, ev.s2, ev.s3, ev.s4, ev.s5)
                    val grav10 = (ev.gravAngleDeg.coerceIn(0f, 360f) * 10f).toInt()
                    val payload = if (ev.rejectReason.isEmpty()) ev.transition else "${ev.transition}|${ev.rejectReason}"
                    sb.append("MOVE,").append(if (ev.slip) "1" else "0").append(',')
                        .append(grav10).append(',')
                        .append(packedS).append(',')
                        .append(ev.deltaHM).append(',')
                        .append(ev.durMs).append(',')
                        .append(escapeField(payload))
                }
            }
            sb.append('\n')
        }
        return sb.toString()
    }

    companion object {
        fun empty(mode: TrackingMode = TrackingMode.POCKET_TROUSER): FusionTraceSnapshot =
            FusionTraceSnapshot(
                mode = mode,
                appVersion = "1.0.0",
                calibrationSummary = "Default",
                isUserCalibrated = false,
                expectedRakats = 0,
                countedRakats = 0,
                sajdaSahwCount = 0,
                qiyamFlexDeg = 0f,
                rukuFlexDeg = 82f,
                sajdaFlexDeg = 52f,
                jalsaFlexDeg = 96f,
                qiyamFlexSigmaDeg = 18f,
                rukuFlexSigmaDeg = 18f,
                sajdaFlexSigmaDeg = 14f,
                jalsaFlexSigmaDeg = 14f,
                qiyamHeightM = 0f,
                rukuHeightM = -0.20f,
                sajdaHeightM = -0.55f,
                jalsaHeightM = -0.45f,
                roomLux = 120f,
                enterP = 0.70f,
                trouserSajdaMinDropM = 0.30f,
                matShadowEnter = 0.38f,
                matShadowExit = 0.62f,
                handlingLeanDeg = 35f,
                truncated = false,
                tMs = LongArray(0),
                phaseOrd = ByteArray(0),
                activityOrd = ByteArray(0),
                occlusionOrd = ByteArray(0),
                flags = ByteArray(0),
                activityReasonBits = IntArray(0),
                evidenceReasonBits = IntArray(0),
                stepEvents = IntArray(0),
                stillDurationMs = IntArray(0),
                qiyamCandMs = IntArray(0),
                rukuCandMs = IntArray(0),
                sajdaCandMs = IntArray(0),
                jalsaCandMs = IntArray(0),
                pQiyam = FloatArray(0),
                pRuku = FloatArray(0),
                pSajda = FloatArray(0),
                pJalsa = FloatArray(0),
                beliefConf = FloatArray(0),
                flexionDeg = FloatArray(0),
                lateralDeg = FloatArray(0),
                twistDeg = FloatArray(0),
                heightRelQiyamM = FloatArray(0),
                lastTransitionDeltaM = FloatArray(0),
                gyroMag = FloatArray(0),
                linMag = FloatArray(0),
                lightLux = FloatArray(0),
                events = emptyList(),
            )

        /** Decodes a CSV string produced by [encodeCsv] back into a [FusionTraceSnapshot]. */
        fun decodeCsv(csv: String): FusionTraceSnapshot? {
            if (csv.isBlank()) return null
            var hasFormatHeader = false
            var mode = TrackingMode.POCKET_CHEST
            var appVersion = "1.0.0"
            var calibrationSummary = "Default"
            var isUserCalibrated = false
            var expectedRakats = 0
            var countedRakats = 0
            var sajdaSahwCount = 0
            var qf = 0f; var rf = 82f; var sf = 125f; var jf = 12f
            var qfs = 18f; var rfs = 18f; var sfs = 18f; var jfs = 18f
            var qh = 0f; var rh = -0.20f; var sh = -0.95f; var jh = -0.48f
            var roomLux = 120f
            var enterP = 0.70f
            var trouserDrop = 0.30f
            var matShadowEnter = 0.38f
            var matShadowExit = 0.62f
            var handlingLeanDeg = 35f
            var truncated = false

            val sRows = ArrayList<List<String>>()
            val events = ArrayList<TraceEvent>()

            for (rawLine in csv.lineSequence()) {
                val line = rawLine.trimEnd('\r')
                if (line.isEmpty()) continue
                if (line.startsWith("# format,namaz_trace_v1")) {
                    hasFormatHeader = true
                    continue
                }
                if (line.startsWith("# meta,")) {
                    val rest = line.removePrefix("# meta,")
                    val comma = rest.indexOf(',')
                    if (comma <= 0) continue
                    val key = rest.substring(0, comma)
                    val value = unescapeField(rest.substring(comma + 1))
                    when (key) {
                        "mode" -> mode = TrackingMode.entries.firstOrNull { it.name == value } ?: mode
                        "appVersion" -> appVersion = value
                        "calibrationSummary" -> calibrationSummary = value
                        "isUserCalibrated" -> isUserCalibrated = value == "1"
                        "expectedRakats" -> expectedRakats = value.toIntOrNull() ?: expectedRakats
                        "countedRakats" -> countedRakats = value.toIntOrNull() ?: countedRakats
                        "sajdaSahwCount" -> sajdaSahwCount = value.toIntOrNull() ?: sajdaSahwCount
                        "qiyamFlexDeg" -> qf = value.toFloatOrNull() ?: qf
                        "rukuFlexDeg" -> rf = value.toFloatOrNull() ?: rf
                        "sajdaFlexDeg" -> sf = value.toFloatOrNull() ?: sf
                        "jalsaFlexDeg" -> jf = value.toFloatOrNull() ?: jf
                        "qiyamFlexSigmaDeg" -> qfs = value.toFloatOrNull() ?: qfs
                        "rukuFlexSigmaDeg" -> rfs = value.toFloatOrNull() ?: rfs
                        "sajdaFlexSigmaDeg" -> sfs = value.toFloatOrNull() ?: sfs
                        "jalsaFlexSigmaDeg" -> jfs = value.toFloatOrNull() ?: jfs
                        "qiyamHeightM" -> qh = value.toFloatOrNull() ?: qh
                        "rukuHeightM" -> rh = value.toFloatOrNull() ?: rh
                        "sajdaHeightM" -> sh = value.toFloatOrNull() ?: sh
                        "jalsaHeightM" -> jh = value.toFloatOrNull() ?: jh
                        "roomLux" -> roomLux = value.toFloatOrNull() ?: roomLux
                        "enterP" -> enterP = value.toFloatOrNull() ?: enterP
                        "trouserSajdaMinDropM" -> trouserDrop = value.toFloatOrNull() ?: trouserDrop
                        "matShadowEnter" -> matShadowEnter = value.toFloatOrNull() ?: matShadowEnter
                        "matShadowExit" -> matShadowExit = value.toFloatOrNull() ?: matShadowExit
                        "handlingLeanDeg" -> handlingLeanDeg = value.toFloatOrNull() ?: handlingLeanDeg
                        "truncated" -> truncated = value == "1"
                    }
                    continue
                }
                if (line.startsWith("#") || line.startsWith("row,")) continue

                if (line.startsWith("S,")) {
                    val cols = line.split(',')
                    if (cols.size >= 27) sRows.add(cols)
                } else if (line.startsWith("E,")) {
                    parseEventRow(line)?.let { events.add(it) }
                }
            }

            if (!hasFormatHeader && sRows.isEmpty() && events.isEmpty()) return null

            val n = sRows.size
            val outT = LongArray(n)
            val outPhase = ByteArray(n)
            val outAct = ByteArray(n)
            val outOcc = ByteArray(n)
            val outFlags = ByteArray(n)
            val outActBits = IntArray(n)
            val outEvBits = IntArray(n)
            val outSteps = IntArray(n)
            val outStill = IntArray(n)
            val outQC = IntArray(n)
            val outRC = IntArray(n)
            val outSC = IntArray(n)
            val outJC = IntArray(n)
            val outPQ = FloatArray(n)
            val outPR = FloatArray(n)
            val outPS = FloatArray(n)
            val outPJ = FloatArray(n)
            val outConf = FloatArray(n)
            val outFlex = FloatArray(n)
            val outLat = FloatArray(n)
            val outTwist = FloatArray(n)
            val outHRel = FloatArray(n)
            val outHDelta = FloatArray(n)
            val outGyro = FloatArray(n)
            val outLin = FloatArray(n)
            val outLux = FloatArray(n)

            for (i in 0 until n) {
                val c = sRows[i]
                outT[i] = c[1].toLongOrNull() ?: 0L
                outPhase[i] = (c[2].toIntOrNull() ?: 0).toByte()
                outAct[i] = (c[3].toIntOrNull() ?: 0).toByte()
                outActBits[i] = c[4].toIntOrNull() ?: 0
                outOcc[i] = (c[5].toIntOrNull() ?: 0).toByte()
                outEvBits[i] = c[6].toIntOrNull() ?: 0
                outFlags[i] = (c[7].toIntOrNull() ?: 0).toByte()
                outSteps[i] = c[8].toIntOrNull() ?: 0
                outStill[i] = c[9].toIntOrNull() ?: 0
                outQC[i] = c[10].toIntOrNull() ?: 0
                outRC[i] = c[11].toIntOrNull() ?: 0
                outSC[i] = c[12].toIntOrNull() ?: 0
                outJC[i] = c[13].toIntOrNull() ?: 0
                outPQ[i] = c[14].toFloatOrNull() ?: 0f
                outPR[i] = c[15].toFloatOrNull() ?: 0f
                outPS[i] = c[16].toFloatOrNull() ?: 0f
                outPJ[i] = c[17].toFloatOrNull() ?: 0f
                outConf[i] = c[18].toFloatOrNull() ?: 0f
                outFlex[i] = c[19].toFloatOrNull() ?: 0f
                outLat[i] = c[20].toFloatOrNull() ?: 0f
                outTwist[i] = c[21].toFloatOrNull() ?: 0f
                outHRel[i] = c[22].toFloatOrNull() ?: 0f
                outHDelta[i] = c[23].toFloatOrNull() ?: 0f
                outGyro[i] = c[24].toFloatOrNull() ?: 0f
                outLin[i] = c[25].toFloatOrNull() ?: 0f
                outLux[i] = c[26].toFloatOrNull() ?: Float.NaN
            }

            return FusionTraceSnapshot(
                mode = mode,
                appVersion = appVersion,
                calibrationSummary = calibrationSummary,
                isUserCalibrated = isUserCalibrated,
                expectedRakats = expectedRakats,
                countedRakats = countedRakats,
                sajdaSahwCount = sajdaSahwCount,
                qiyamFlexDeg = qf,
                rukuFlexDeg = rf,
                sajdaFlexDeg = sf,
                jalsaFlexDeg = jf,
                qiyamFlexSigmaDeg = qfs,
                rukuFlexSigmaDeg = rfs,
                sajdaFlexSigmaDeg = sfs,
                jalsaFlexSigmaDeg = jfs,
                qiyamHeightM = qh,
                rukuHeightM = rh,
                sajdaHeightM = sh,
                jalsaHeightM = jh,
                roomLux = roomLux,
                enterP = enterP,
                trouserSajdaMinDropM = trouserDrop,
                matShadowEnter = matShadowEnter,
                matShadowExit = matShadowExit,
                handlingLeanDeg = handlingLeanDeg,
                truncated = truncated,
                tMs = outT,
                phaseOrd = outPhase,
                activityOrd = outAct,
                occlusionOrd = outOcc,
                flags = outFlags,
                activityReasonBits = outActBits,
                evidenceReasonBits = outEvBits,
                stepEvents = outSteps,
                stillDurationMs = outStill,
                qiyamCandMs = outQC,
                rukuCandMs = outRC,
                sajdaCandMs = outSC,
                jalsaCandMs = outJC,
                pQiyam = outPQ,
                pRuku = outPR,
                pSajda = outPS,
                pJalsa = outPJ,
                beliefConf = outConf,
                flexionDeg = outFlex,
                lateralDeg = outLat,
                twistDeg = outTwist,
                heightRelQiyamM = outHRel,
                lastTransitionDeltaM = outHDelta,
                gyroMag = outGyro,
                linMag = outLin,
                lightLux = outLux,
                events = events,
            )
        }

        private fun parseEventRow(line: String): TraceEvent? {
            // Format: E,t_ms,KIND,a,b,c,f,l,escaped_text
            val cols = splitLimit(line, ',', 9)
            if (cols.size < 9) return null
            val tMs = cols[1].toLongOrNull() ?: return null
            val kind = cols[2]
            val a = cols[3]
            val b = cols[4]
            val c = cols[5]
            val f = cols[6].toFloatOrNull() ?: 0f
            val l = cols[7].toLongOrNull() ?: 0L
            val text = unescapeField(cols[8])
            return when (kind) {
                "PHASE" -> TraceEvent.PhaseChange(
                    tMs = tMs,
                    from = parsePhase(a),
                    to = parsePhase(b),
                )
                "GATE_START" -> TraceEvent.GateHoldStart(
                    tMs = tMs,
                    state = parseActivity(a),
                    reasonBits = b.toIntOrNull() ?: 0,
                )
                "GATE_END" -> TraceEvent.GateHoldEnd(
                    tMs = tMs,
                    state = parseActivity(a),
                    durationMs = l,
                )
                "REJECT" -> TraceEvent.TransitionRejected(
                    tMs = tMs,
                    from = parsePhase(a),
                    wanted = parsePhase(b),
                    reason = RejectReason.fromNameOrNull(c) ?: RejectReason.SCORE_BELOW_THRESHOLD,
                    detailValue = f,
                    detailBits = l.toInt(),
                )
                "RAKAT" -> {
                    val flags = c.toIntOrNull() ?: 0
                    TraceEvent.RakatCounted(
                        tMs = tMs,
                        rakatNumber = a.toIntOrNull() ?: 0,
                        score = f,
                        confidence = parseConfidence(b),
                        bridged = (flags and 1) != 0,
                        withoutRuku = (flags and 2) != 0,
                    )
                }
                "UNCERTAIN" -> TraceEvent.RakatUncertain(
                    tMs = tMs,
                    score = f,
                    reasonBits = a.toIntOrNull() ?: 0,
                )
                "SAHW" -> TraceEvent.SajdaSahw(
                    tMs = tMs,
                    sahwCount = a.toIntOrNull() ?: 0,
                )
                "GAP" -> TraceEvent.GapFrozen(
                    tMs = tMs,
                    gapDurationMs = l,
                )
                "OCC" -> TraceEvent.OcclusionChange(
                    tMs = tMs,
                    from = parseOcclusion(a),
                    to = parseOcclusion(b),
                )
                "MANUAL" -> TraceEvent.ManualAdjust(
                    tMs = tMs,
                    delta = a.toIntOrNull() ?: 0,
                    newCompleted = b.toIntOrNull() ?: 0,
                    reason = text,
                )
                "CALIB" -> TraceEvent.CalibrationApplied(
                    tMs = tMs,
                    isUserCalibrated = a == "1",
                    summary = text,
                )
                "MOVE" -> {
                    val packedS = c.toIntOrNull() ?: 0
                    val grav10 = b.toIntOrNull() ?: 0
                    val sep = text.indexOf('|')
                    val trans = if (sep >= 0) text.substring(0, sep) else text
                    val rej = if (sep >= 0) text.substring(sep + 1) else ""
                    TraceEvent.MoveSegment(
                        tMs = tMs,
                        deltaHM = f,
                        gravAngleDeg = grav10 / 10f,
                        durMs = l,
                        slip = a == "1",
                        transition = trans,
                        s1 = FusionTraceRecorder.unpackSignal(packedS, 0),
                        s2 = FusionTraceRecorder.unpackSignal(packedS, 1),
                        s3 = FusionTraceRecorder.unpackSignal(packedS, 2),
                        s4 = FusionTraceRecorder.unpackSignal(packedS, 3),
                        s5 = FusionTraceRecorder.unpackSignal(packedS, 4),
                        rejectReason = rej,
                    )
                }
                else -> null
            }
        }

        private fun parsePhase(s: String): PrayerPhaseState =
            PrayerPhaseState.entries.firstOrNull { it.name == s } ?: PrayerPhaseState.IDLE

        private fun parseActivity(s: String): ActivityState =
            ActivityState.entries.firstOrNull { it.name == s } ?: ActivityState.STILL

        private fun parseOcclusion(s: String): OcclusionState =
            OcclusionState.entries.firstOrNull { it.name == s } ?: OcclusionState.FULL

        private fun parseConfidence(s: String): CounterConfidence =
            CounterConfidence.entries.firstOrNull { it.name == s } ?: CounterConfidence.HIGH

        private fun appendMeta(sb: StringBuilder, key: String, value: String) {
            sb.append("# meta,").append(key).append(',').append(escapeField(value)).append('\n')
        }

        private fun escapeField(raw: String): String {
            if (raw.isEmpty()) return ""
            val sb = StringBuilder(raw.length + 4)
            for (ch in raw) {
                when (ch) {
                    '\\' -> sb.append("\\\\")
                    ',' -> sb.append("\\c")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    else -> sb.append(ch)
                }
            }
            return sb.toString()
        }

        private fun unescapeField(raw: String): String {
            if (!raw.contains('\\')) return raw
            val sb = StringBuilder(raw.length)
            var i = 0
            while (i < raw.length) {
                val ch = raw[i]
                if (ch == '\\' && i + 1 < raw.length) {
                    when (val next = raw[i + 1]) {
                        '\\' -> sb.append('\\')
                        'c' -> sb.append(',')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        else -> sb.append(next)
                    }
                    i += 2
                } else {
                    sb.append(ch)
                    i += 1
                }
            }
            return sb.toString()
        }

        private fun splitLimit(line: String, sep: Char, limit: Int): List<String> {
            val out = ArrayList<String>(limit)
            var start = 0
            var count = 1
            for (i in line.indices) {
                if (count < limit && line[i] == sep) {
                    out.add(line.substring(start, i))
                    start = i + 1
                    count += 1
                }
            }
            out.add(line.substring(start))
            return out
        }

        /** Human-readable decoding of [ActivityGateReason] bitmask. */
        fun describeActivityReasons(bits: Int): String {
            if (bits == ActivityGateReason.NONE) return "None"
            val parts = ArrayList<String>(4)
            if ((bits and ActivityGateReason.WALK_STEP_DETECTOR) != 0) parts.add("WALK_STEP_DETECTOR")
            if ((bits and ActivityGateReason.WALK_CADENCE_ACF) != 0) parts.add("WALK_CADENCE_ACF")
            if ((bits and ActivityGateReason.HANDLING_LATERAL_LEAN) != 0) parts.add("HANDLING_LATERAL_LEAN")
            if ((bits and ActivityGateReason.HANDLING_TWIST) != 0) parts.add("HANDLING_TWIST")
            if ((bits and ActivityGateReason.HANDLING_POCKET_REMOVED) != 0) parts.add("HANDLING_POCKET_REMOVED")
            if ((bits and ActivityGateReason.HANDLING_SIG_MOTION) != 0) parts.add("HANDLING_SIG_MOTION")
            if ((bits and ActivityGateReason.NOT_IN_PLACE_POCKET) != 0) parts.add("NOT_IN_PLACE_POCKET")
            if ((bits and ActivityGateReason.NOT_IN_PLACE_MAT_TILT) != 0) parts.add("NOT_IN_PLACE_MAT_TILT")
            if ((bits and ActivityGateReason.NOT_IN_PLACE_CAMERA_GUARD) != 0) parts.add("NOT_IN_PLACE_CAMERA_GUARD")
            if ((bits and ActivityGateReason.POCKET_BUMP) != 0) parts.add("POCKET_BUMP")
            return if (parts.isEmpty()) "0x${bits.toString(16)}" else parts.joinToString("+")
        }

        /** Human-readable decoding of [UncertainRakatReason] bitmask. */
        fun describeUncertainReasons(bits: Int): String = UncertainRakatReason.describe(bits)

        /** Human-readable decoding of [EvidenceReason] bitmask. */
        fun describeEvidenceReasons(bits: Int): String {
            if (bits == EvidenceReason.NONE) return "None"
            val parts = ArrayList<String>(4)
            if ((bits and EvidenceReason.MISSING_GYRO) != 0) parts.add("MISSING_GYRO")
            if ((bits and EvidenceReason.MISSING_ROTVEC) != 0) parts.add("MISSING_ROTVEC")
            if ((bits and EvidenceReason.LOW_ORIENTATION_QUALITY) != 0) parts.add("LOW_ORIENT_QUAL")
            if ((bits and EvidenceReason.MAT_PROXIMITY_NEAR) != 0) parts.add("MAT_PROX_NEAR")
            if ((bits and EvidenceReason.MAT_OPTICAL_SHADOW) != 0) parts.add("MAT_SHADOW")
            if ((bits and EvidenceReason.MAT_FLOOR_IMPULSE) != 0) parts.add("MAT_IMPULSE")
            if ((bits and EvidenceReason.MAT_LIGHT_SWITCH_REJECTED) != 0) parts.add("MAT_LIGHT_SWITCH")
            if ((bits and EvidenceReason.CHEST_HEIGHT_DISAMBIGUATED) != 0) parts.add("CHEST_H_DISAMB")
            if ((bits and EvidenceReason.TROUSER_RUKU_LOW_OBS) != 0) parts.add("TROUSER_RUKU_LO")
            if ((bits and EvidenceReason.CAMERA_WORLD_LANDMARKS) != 0) parts.add("CAM_WORLD")
            if ((bits and EvidenceReason.CAMERA_LOWER_OCCLUDED) != 0) parts.add("CAM_LOWER_OCC")
            if ((bits and EvidenceReason.CAMERA_UPPER_ONLY) != 0) parts.add("CAM_UPPER_ONLY")
            if ((bits and EvidenceReason.MAT_PHONE_COVERED) != 0) parts.add("MAT_COVERED")
            return if (parts.isEmpty()) "0x${bits.toString(16)}" else parts.joinToString("+")
        }
    }
}
