package com.namazcounter.domain

enum class Phase { WAITING, IN_PROGRESS, TARGET_REACHED, OVERSHOOT }

enum class MatchStatus { NOT_STARTED, FEWER, MATCHED, EXTRA }

/** Confidence classification of the current rakat count after safety-guard checks. */
enum class CounterConfidence { HIGH, MEDIUM, UNCERTAIN }

/**
 * Emitted when a worshipper performs Ruku + only 1 Sajda and then stands back up in Qiyam,
 * indicating a likely missed second prostration rather than Sujood al-Tilawah.
 */
data class MissedSujoodWarning(
    val completedRakats: Int,
    val timestampMs: Long,
    val message: String = "Only 1 Sajda detected after Ruku before standing — verify count",
)

data class CounterState(
    val target: Int,
    val completed: Int = 0,
    /** sajdas seen in the rakat currently in progress (0..2) */
    val sajdasInCurrent: Int = 0,
    val rukuSeenInCurrent: Boolean = false,
    val qiyamSeenInCurrent: Boolean = false,
    val jalsaSeenInCurrent: Boolean = false,
    /** rakats that finished without a ruku being seen (possible camera miss) */
    val rakatsWithoutRuku: Int = 0,
    val phase: Phase = Phase.WAITING,
    /** Confidence indicator degraded to UNCERTAIN on sensor gaps or missed-sujood anomalies. */
    val confidence: CounterConfidence = CounterConfidence.HIGH,
    /** Count of MissedSujoodWarning events emitted during this session. */
    val missedSujoodWarnings: Int = 0,
    /** Most recent MissedSujoodWarning, if any. */
    val lastWarning: MissedSujoodWarning? = null,
    /** True while sitting continuously in Tashahhud (>= 2.5s after rakat completion). */
    val inTashahhudLock: Boolean = false,
    /** True when Sajda 2 was armed via opt-in Watch upward-rise re-arming. */
    val riseRearmArmed: Boolean = false,
    /** True after explicit [RakatCounter.stopSession] has finalized the session. */
    val sessionStopped: Boolean = false,
) {
    val match: MatchStatus
        get() = when {
            completed == 0 -> MatchStatus.NOT_STARTED
            completed < target -> MatchStatus.FEWER
            completed == target -> MatchStatus.MATCHED
            else -> MatchStatus.EXTRA
        }
}

/**
 * Feeds on *stable* postures. A rakat is counted when its second sajda ends,
 * strictly verifying that the worshipper stood in Qiyam and performed Jalsa
 * between the two prostrations. This completely prevents phantom rakat counts
 * in empty rooms or from random background movement.
 *
 * Supports both legacy stateless-time [onPosture] and timestamp-aware [onPosture] with additive
 * Fiqh & wearable safety guards:
 * - Ruku-return expiry after [RUKU_QIYAM_EXPIRY_MS] (`25_000 ms`) in Qiyam
 * - Explicit Tashahhud sitting lock after [TASHAHHUD_LOCK_MS] (`2_500 ms`) seated post-rakat
 * - Missed Sujood warning vs Sujood al-Tilawah distinction when standing after 1 Sajda
 * - Opt-in [allowRiseRearm] (true for Watch IMU, false for Camera/Phone) for verified upward-rise
 *   transitions (`>= 400 ms` within `<= 60_000 ms` of Sajda 1 exit)
 * - Explicit [stopSession] (never promotes `sajdasInCurrent == 1`) and [freezeOnGap] (`UNCERTAIN`).
 */
class RakatCounter(
    target: Int,
    private val allowRiseRearm: Boolean = false,
    initialConfidence: CounterConfidence = CounterConfidence.HIGH,
) {
    var state = CounterState(target = target.coerceIn(1, 20), confidence = initialConfidence)
        private set

    /** Optional listener invoked immediately when a [MissedSujoodWarning] is emitted. */
    var onMissedSujoodWarning: ((MissedSujoodWarning) -> Unit)? = null

    private var last = Posture.UNKNOWN
    private var rukuReturnedToQiyamAtMs: Long = -1L
    private var postRakatSittingSinceMs: Long = -1L
    private var sujud1EnteredAtMs: Long = -1L
    private var sujud1ExitMs: Long = -1L

    /** Backwards-compatible stateless-time posture update (untouched semantics). */
    fun onPosture(p: Posture): CounterState = processPosture(p, nowMs = -1L)

    /** Timestamp-aware posture update with additive Fiqh & wearable safety guards. */
    fun onPosture(p: Posture, nowMs: Long): CounterState = processPosture(p, nowMs = nowMs)

    private fun processPosture(p: Posture, nowMs: Long): CounterState {
        if (state.sessionStopped) return state
        if (p == Posture.UNKNOWN) return state

        // Time-based guards evaluated even while holding the same posture when nowMs >= 0L
        if (p == last) {
            if (nowMs >= 0L) {
                var s = state
                var changed = false

                // 1. Expire rukuSeenInCurrent after 25_000 ms standing back in Qiyam
                if (p == Posture.QIYAM &&
                    s.rukuSeenInCurrent &&
                    rukuReturnedToQiyamAtMs >= 0L &&
                    (nowMs - rukuReturnedToQiyamAtMs) >= RUKU_QIYAM_EXPIRY_MS
                ) {
                    s = s.copy(rukuSeenInCurrent = false)
                    rukuReturnedToQiyamAtMs = -1L
                    changed = true
                }

                // 2. Engage explicit Tashahhud sitting lock after >= 2_500 ms sitting post-rakat
                if (p == Posture.JALSA &&
                    postRakatSittingSinceMs >= 0L &&
                    !s.inTashahhudLock &&
                    (nowMs - postRakatSittingSinceMs) >= TASHAHHUD_LOCK_MS
                ) {
                    s = s.copy(inTashahhudLock = true, qiyamSeenInCurrent = false)
                    changed = true
                }

                if (changed) {
                    s = s.copy(phase = phaseOf(s))
                    state = s
                }
            }
            return state
        }

        val prev = last
        last = p
        var s = state

        // Evaluate pending time-based guards on edge-only transitions when nowMs >= 0L
        if (nowMs >= 0L) {
            if (prev == Posture.QIYAM &&
                s.rukuSeenInCurrent &&
                rukuReturnedToQiyamAtMs >= 0L &&
                (nowMs - rukuReturnedToQiyamAtMs) >= RUKU_QIYAM_EXPIRY_MS
            ) {
                s = s.copy(rukuSeenInCurrent = false)
                rukuReturnedToQiyamAtMs = -1L
            }
            if (prev == Posture.JALSA &&
                postRakatSittingSinceMs >= 0L &&
                !s.inTashahhudLock &&
                (nowMs - postRakatSittingSinceMs) >= TASHAHHUD_LOCK_MS
            ) {
                s = s.copy(inTashahhudLock = true, qiyamSeenInCurrent = false)
            }
        }

        if (p == Posture.QIYAM) {
            // Standing up cleanly releases Tashahhud lock and arms Qiyam for the active/next rakat
            if (s.inTashahhudLock || postRakatSittingSinceMs >= 0L) {
                s = s.copy(inTashahhudLock = false)
                postRakatSittingSinceMs = -1L
            }
            // Track return from Ruku to Qiyam (I'tidal) for 25s expiry window
            if (nowMs >= 0L && prev == Posture.RUKU && s.rukuSeenInCurrent) {
                rukuReturnedToQiyamAtMs = nowMs
            } else if (nowMs >= 0L &&
                s.rukuSeenInCurrent &&
                rukuReturnedToQiyamAtMs >= 0L &&
                (nowMs - rukuReturnedToQiyamAtMs) >= RUKU_QIYAM_EXPIRY_MS
            ) {
                s = s.copy(rukuSeenInCurrent = false)
                rukuReturnedToQiyamAtMs = -1L
            }
            s = s.copy(qiyamSeenInCurrent = true)
        }

        if (p == Posture.RUKU) {
            rukuReturnedToQiyamAtMs = -1L
            if (s.qiyamSeenInCurrent) {
                s = s.copy(rukuSeenInCurrent = true)
            }
        }

        // Sajda 1 requires prior standing (Qiyam). Sajda 2 strictly requires Jalsa (or opt-in Watch rise-rearm) in between!
        if (p == Posture.SAJDA) {
            rukuReturnedToQiyamAtMs = -1L
            s = when {
                s.sajdasInCurrent == 0 && s.qiyamSeenInCurrent && !s.inTashahhudLock -> {
                    sujud1EnteredAtMs = if (nowMs >= 0L) nowMs else -1L
                    sujud1ExitMs = -1L
                    s.copy(sajdasInCurrent = 1, riseRearmArmed = false)
                }
                s.sajdasInCurrent == 1 && s.jalsaSeenInCurrent -> {
                    s.copy(sajdasInCurrent = 2)
                }
                else -> s
            }
        }

        // Jalsa (sitting between the two sajdas, or sitting in Tashahhud after rakat completion)
        if (p == Posture.JALSA) {
            if (s.sajdasInCurrent == 1) {
                s = s.copy(jalsaSeenInCurrent = true)
                if (nowMs >= 0L && prev == Posture.SAJDA && sujud1ExitMs < 0L) {
                    sujud1ExitMs = nowMs
                }
            } else if (nowMs >= 0L && s.completed > 0 && s.sajdasInCurrent == 0 && !s.qiyamSeenInCurrent) {
                if (postRakatSittingSinceMs < 0L) {
                    postRakatSittingSinceMs = nowMs
                }
            }
        }

        // When rising out of Sajda
        if (prev == Posture.SAJDA && p != Posture.SAJDA) {
            if (s.sajdasInCurrent == 1 && nowMs >= 0L && sujud1ExitMs < 0L) {
                sujud1ExitMs = nowMs
            }
            s = when {
                s.sajdasInCurrent >= 2 && s.qiyamSeenInCurrent && s.jalsaSeenInCurrent -> {
                    // Reject ultra-rapid non-prayer double-bends (< 2.4s total without any Ruku),
                    // while never interfering with real prayer, Prayer Mat (~4s+), or Sujood al-Tilawah.
                    val tooFastWithoutRuku = !s.rukuSeenInCurrent &&
                        nowMs >= 0L &&
                        sujud1EnteredAtMs >= 0L &&
                        (nowMs - sujud1EnteredAtMs) < MIN_DOUBLE_SAJDA_WITHOUT_RUKU_MS
                    sujud1EnteredAtMs = -1L
                    sujud1ExitMs = -1L
                    rukuReturnedToQiyamAtMs = -1L
                    if (tooFastWithoutRuku) {
                        s.copy(
                            sajdasInCurrent = 0,
                            jalsaSeenInCurrent = false,
                            riseRearmArmed = false,
                            qiyamSeenInCurrent = p == Posture.QIYAM,
                        )
                    } else {
                        val done = completeRakat(s)
                        if (nowMs >= 0L && p == Posture.JALSA) {
                            postRakatSittingSinceMs = nowMs
                        } else {
                            postRakatSittingSinceMs = -1L
                        }
                        if (p == Posture.QIYAM) {
                            done.copy(qiyamSeenInCurrent = true)
                        } else {
                            done
                        }
                    }
                }
                // After the first sajda the person must sit (jalsa); rising straight to ruku discards the single sajda
                s.sajdasInCurrent == 1 && p == Posture.RUKU -> {
                    sujud1EnteredAtMs = -1L
                    sujud1ExitMs = -1L
                    rukuReturnedToQiyamAtMs = -1L
                    s.copy(
                        sajdasInCurrent = 0,
                        jalsaSeenInCurrent = false,
                        riseRearmArmed = false,
                    )
                }
                else -> s
            }
        }

        // Standing in Qiyam after only 1 Sajda (whether directly from SAJDA or after sitting in JALSA):
        // - Keeps completed unchanged and resets sajdasInCurrent = 0.
        // - If Ruku was seen in this cycle: emit MissedSujoodWarning + mark confidence = UNCERTAIN.
        // - If Ruku was NOT seen: ignore cleanly as Sujood al-Tilawah (no warning, confidence unchanged).
        if (s.sajdasInCurrent == 1 && p == Posture.QIYAM) {
            sujud1EnteredAtMs = -1L
            sujud1ExitMs = -1L
            rukuReturnedToQiyamAtMs = -1L
            s = if (s.rukuSeenInCurrent) {
                val warning = MissedSujoodWarning(
                    completedRakats = s.completed,
                    timestampMs = if (nowMs >= 0L) nowMs else 0L,
                )
                onMissedSujoodWarning?.invoke(warning)
                s.copy(
                    sajdasInCurrent = 0,
                    jalsaSeenInCurrent = false,
                    rukuSeenInCurrent = false,
                    riseRearmArmed = false,
                    confidence = CounterConfidence.UNCERTAIN,
                    missedSujoodWarnings = s.missedSujoodWarnings + 1,
                    lastWarning = warning,
                )
            } else {
                s.copy(
                    sajdasInCurrent = 0,
                    jalsaSeenInCurrent = false,
                    riseRearmArmed = false,
                )
            }
        }

        s = s.copy(phase = phaseOf(s))
        state = s
        return s
    }

    /**
     * Opt-in Watch IMU transition hook: when [allowRiseRearm] is true and the user has completed
     * Sajda 1, a verified upward-rise `TRANSITION` of at least [RISE_REARM_MIN_MS] (`400 ms`)
     * occurring within [RISE_REARM_MAX_WINDOW_MS] (`60_000 ms`) of `sujud1ExitMs` arms Sajda 2.
     *
     * Strictly a no-op when [allowRiseRearm] is false (Camera / Phone modes).
     */
    fun onTransition(
        durationMs: Long,
        isUpwardRise: Boolean,
        nowMs: Long,
    ): CounterState {
        if (state.sessionStopped) return state
        if (!allowRiseRearm) return state
        if (!isUpwardRise) return state
        if (state.sajdasInCurrent != 1 || state.jalsaSeenInCurrent) return state

        if (sujud1ExitMs < 0L) {
            sujud1ExitMs = (nowMs - durationMs.coerceAtLeast(0L)).coerceAtLeast(0L)
        }
        val elapsedSinceExit = (nowMs - sujud1ExitMs).coerceAtLeast(0L)
        if (durationMs >= RISE_REARM_MIN_MS && elapsedSinceExit <= RISE_REARM_MAX_WINDOW_MS) {
            // Clear last from SAJDA so re-entering SAJDA registers Sajda 2 cleanly
            if (last == Posture.SAJDA) {
                last = Posture.UNKNOWN
            }
            val updated = state.copy(
                jalsaSeenInCurrent = true,
                riseRearmArmed = true,
            )
            state = updated.copy(phase = phaseOf(updated))
        }
        return state
    }

    /**
     * Explicitly finalizes the prayer session. NEVER promotes an in-progress single Sajda
     * (`sajdasInCurrent == 1`) into a completed rakat, and freezes the counter until [reset].
     */
    fun stopSession(): CounterState {
        last = Posture.UNKNOWN
        rukuReturnedToQiyamAtMs = -1L
        postRakatSittingSinceMs = -1L
        sujud1EnteredAtMs = -1L
        sujud1ExitMs = -1L
        val stopped = state.copy(
            sajdasInCurrent = 0,
            rukuSeenInCurrent = false,
            qiyamSeenInCurrent = false,
            jalsaSeenInCurrent = false,
            inTashahhudLock = false,
            riseRearmArmed = false,
            sessionStopped = true,
        )
        state = stopped.copy(phase = phaseOf(stopped))
        return state
    }

    /**
     * Freezes active posture transition tracking on a sensor gap (`delta > 1.0s` or `< 10 Hz for > 2s`),
     * marking confidence as [CounterConfidence.UNCERTAIN] while preserving confirmed completed rakats.
     */
    fun freezeOnGap(): CounterState {
        if (state.sessionStopped) return state
        last = Posture.UNKNOWN
        rukuReturnedToQiyamAtMs = -1L
        postRakatSittingSinceMs = -1L
        state = state.copy(confidence = CounterConfidence.UNCERTAIN)
        return state
    }

    private fun completeRakat(s: CounterState): CounterState {
        if (!s.qiyamSeenInCurrent || s.sajdasInCurrent < 2 || !s.jalsaSeenInCurrent) {
            return s
        }
        val done = s.completed + 1
        return s.copy(
            completed = done,
            sajdasInCurrent = 0,
            rukuSeenInCurrent = false,
            qiyamSeenInCurrent = false,
            jalsaSeenInCurrent = false,
            inTashahhudLock = false,
            riseRearmArmed = false,
            rakatsWithoutRuku = s.rakatsWithoutRuku + if (s.rukuSeenInCurrent) 0 else 1,
        )
    }

    private fun phaseOf(s: CounterState) = when {
        s.completed > s.target -> Phase.OVERSHOOT
        s.completed == s.target -> Phase.TARGET_REACHED
        s.completed > 0 || s.sajdasInCurrent > 0 || s.rukuSeenInCurrent -> Phase.IN_PROGRESS
        else -> Phase.WAITING
    }

    /** Manual correction (+1 / -1). */
    fun adjust(delta: Int): CounterState {
        val n = (state.completed + delta).coerceAtLeast(0)
        rukuReturnedToQiyamAtMs = -1L
        postRakatSittingSinceMs = -1L
        sujud1EnteredAtMs = -1L
        sujud1ExitMs = -1L
        state = state.copy(
            completed = n,
            sajdasInCurrent = 0,
            rukuSeenInCurrent = false,
            qiyamSeenInCurrent = false,
            jalsaSeenInCurrent = false,
            inTashahhudLock = false,
            riseRearmArmed = false,
        )
        state = state.copy(phase = phaseOf(state))
        return state
    }

    /** Masbuq: joined late, start counting from rakat [n]. */
    fun startFrom(n: Int): CounterState {
        rukuReturnedToQiyamAtMs = -1L
        postRakatSittingSinceMs = -1L
        sujud1EnteredAtMs = -1L
        sujud1ExitMs = -1L
        state = state.copy(
            completed = (n - 1).coerceAtLeast(0),
            sajdasInCurrent = 0,
            rukuSeenInCurrent = false,
            qiyamSeenInCurrent = false,
            jalsaSeenInCurrent = false,
            inTashahhudLock = false,
            riseRearmArmed = false,
        )
        state = state.copy(phase = phaseOf(state))
        return state
    }

    fun setTarget(target: Int): CounterState {
        state = state.copy(target = target.coerceIn(1, 20))
        state = state.copy(phase = phaseOf(state))
        return state
    }

    /**
     * Applies a validated state-machine update from Detection V3 directly onto [RakatCounter.state]
     * without running legacy posture bridging. Preserves [target], manual [adjust]/[startFrom],
     * [stopSession], [freezeOnGap], Tashahhud lock, and [onMissedSujoodWarning] callbacks.
     */
    fun applyFusionUpdate(
        sajdasInCurrent: Int,
        rukuSeenInCurrent: Boolean,
        qiyamSeenInCurrent: Boolean,
        jalsaSeenInCurrent: Boolean,
        inTashahhudLock: Boolean,
        rakatCompletedDelta: Int = 0,
        rakatWithoutRuku: Boolean = false,
        confidence: CounterConfidence = state.confidence,
        missedSujoodWarningAtMs: Long? = null,
        gapFrozen: Boolean = false,
    ): CounterState {
        if (state.sessionStopped) return state
        if (gapFrozen) {
            return freezeOnGap()
        }

        var s = state
        if (missedSujoodWarningAtMs != null) {
            val warning = MissedSujoodWarning(
                completedRakats = s.completed,
                timestampMs = missedSujoodWarningAtMs,
            )
            s = s.copy(
                sajdasInCurrent = 0,
                rukuSeenInCurrent = false,
                qiyamSeenInCurrent = qiyamSeenInCurrent,
                jalsaSeenInCurrent = false,
                inTashahhudLock = false,
                confidence = CounterConfidence.UNCERTAIN,
                missedSujoodWarnings = s.missedSujoodWarnings + 1,
                lastWarning = warning,
            )
            s = s.copy(phase = phaseOf(s))
            state = s
            onMissedSujoodWarning?.invoke(warning)
            return state
        }

        val nextCompleted = (s.completed + rakatCompletedDelta).coerceAtLeast(0)
        val nextNoRuku = s.rakatsWithoutRuku + if (rakatCompletedDelta > 0 && rakatWithoutRuku) rakatCompletedDelta else 0
        s = s.copy(
            completed = nextCompleted,
            sajdasInCurrent = sajdasInCurrent.coerceIn(0, 2),
            rukuSeenInCurrent = rukuSeenInCurrent,
            qiyamSeenInCurrent = qiyamSeenInCurrent,
            jalsaSeenInCurrent = jalsaSeenInCurrent,
            inTashahhudLock = inTashahhudLock,
            rakatsWithoutRuku = nextNoRuku,
            confidence = confidence,
        )
        s = s.copy(phase = phaseOf(s))
        state = s
        return state
    }

    fun clearLastPosture() {
        last = Posture.UNKNOWN
    }

    fun reset() {
        state = CounterState(target = state.target)
        last = Posture.UNKNOWN
        rukuReturnedToQiyamAtMs = -1L
        postRakatSittingSinceMs = -1L
        sujud1EnteredAtMs = -1L
        sujud1ExitMs = -1L
    }

    companion object {
        const val RUKU_QIYAM_EXPIRY_MS: Long = 25_000L
        const val TASHAHHUD_LOCK_MS: Long = 2_500L
        const val RISE_REARM_MIN_MS: Long = 400L
        const val RISE_REARM_MAX_WINDOW_MS: Long = 60_000L
        const val MIN_DOUBLE_SAJDA_WITHOUT_RUKU_MS: Long = 2_400L
    }
}
