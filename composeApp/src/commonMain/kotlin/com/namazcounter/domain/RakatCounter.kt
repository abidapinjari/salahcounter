package com.namazcounter.domain

enum class Phase { WAITING, IN_PROGRESS, TARGET_REACHED, OVERSHOOT }

enum class MatchStatus { NOT_STARTED, FEWER, MATCHED, EXTRA }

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
 */
class RakatCounter(target: Int) {
    var state = CounterState(target = target.coerceIn(1, 12))
        private set

    private var last = Posture.UNKNOWN

    fun onPosture(p: Posture): CounterState {
        if (p == Posture.UNKNOWN || p == last) return state
        val prev = last
        last = p
        var s = state

        if (p == Posture.QIYAM) {
            s = s.copy(qiyamSeenInCurrent = true)
        }
        if (p == Posture.RUKU && s.qiyamSeenInCurrent) {
            s = s.copy(rukuSeenInCurrent = true)
        }

        // Sajda 1 requires prior standing (Qiyam). Sajda 2 strictly requires Jalsa in between!
        if (p == Posture.SAJDA) {
            s = when {
                s.sajdasInCurrent == 0 && s.qiyamSeenInCurrent -> {
                    s.copy(sajdasInCurrent = 1)
                }
                s.sajdasInCurrent == 1 && s.jalsaSeenInCurrent -> {
                    s.copy(sajdasInCurrent = 2)
                }
                else -> s
            }
        }

        // Jalsa (sitting between the two sajdas)
        if (p == Posture.JALSA && s.sajdasInCurrent == 1) {
            s = s.copy(jalsaSeenInCurrent = true)
        }

        // When rising out of Sajda
        if (prev == Posture.SAJDA && p != Posture.SAJDA) {
            s = when {
                s.sajdasInCurrent >= 2 && s.qiyamSeenInCurrent && s.jalsaSeenInCurrent -> {
                    completeRakat(s)
                }
                // After the first sajda the person must sit (jalsa). Rising straight to standing or ruku
                // means the "sajda" was a false glitch, so discard it.
                s.sajdasInCurrent == 1 && (p == Posture.QIYAM || p == Posture.RUKU) -> {
                    s.copy(sajdasInCurrent = 0, jalsaSeenInCurrent = false)
                }
                else -> s
            }
        }

        s = s.copy(phase = phaseOf(s))
        state = s
        return s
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
        state = state.copy(
            completed = n,
            sajdasInCurrent = 0,
            rukuSeenInCurrent = false,
            qiyamSeenInCurrent = false,
            jalsaSeenInCurrent = false,
        )
        state = state.copy(phase = phaseOf(state))
        return state
    }

    /** Masbuq: joined late, start counting from rakat [n]. */
    fun startFrom(n: Int): CounterState {
        state = state.copy(
            completed = (n - 1).coerceAtLeast(0),
            sajdasInCurrent = 0,
            rukuSeenInCurrent = false,
            qiyamSeenInCurrent = false,
            jalsaSeenInCurrent = false,
        )
        state = state.copy(phase = phaseOf(state))
        return state
    }

    fun setTarget(target: Int): CounterState {
        state = state.copy(target = target.coerceIn(1, 12))
        state = state.copy(phase = phaseOf(state))
        return state
    }

    fun clearLastPosture() {
        last = Posture.UNKNOWN
    }

    fun reset() {
        state = CounterState(target = state.target)
        last = Posture.UNKNOWN
    }
}
