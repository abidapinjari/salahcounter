package com.namazcounter.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SessionState(
    val prayer: Prayer,
    val counter: CounterState,
    val posture: Posture = Posture.UNKNOWN,
    val personVisible: Boolean = false,
    val running: Boolean = true,
)

/** Wires classifier -> stabilizer -> counter. Call [onFrame] for every camera frame (null = nobody detected). */
class PrayerSession(
    prayer: Prayer,
    private val classifier: PostureClassifier = PostureClassifier(),
    private val stabilizer: PostureStabilizer = PostureStabilizer(),
    private val absentAfterMs: Long = 2000,
) {
    private var counter = RakatCounter(prayer.rakats)
    private var lastSeenAt = 0L

    private val _state = MutableStateFlow(
        SessionState(prayer = prayer, counter = counter.state)
    )
    val state: StateFlow<SessionState> = _state.asStateFlow()

    fun onFrame(frame: PoseFrame?, nowMs: Long) {
        val cur = _state.value
        if (!cur.running) return
        val raw = classifier.classify(frame)
        if (frame != null && raw != Posture.UNKNOWN) {
            lastSeenAt = nowMs
        }
        val visible = (frame != null && raw != Posture.UNKNOWN) || (lastSeenAt > 0L && nowMs - lastSeenAt <= absentAfterMs)
        val stable = stabilizer.update(raw, nowMs)
        val c = counter.onPosture(stable)
        _state.value = cur.copy(
            counter = c,
            posture = if (visible) stable else Posture.UNKNOWN,
            personVisible = visible
        )
    }

    fun setPrayer(prayer: Prayer) {
        counter = RakatCounter(prayer.rakats)
        stabilizer.reset()
        _state.value = SessionState(prayer = prayer, counter = counter.state, running = _state.value.running)
    }

    fun adjust(delta: Int) = publish(counter.adjust(delta))
    fun startFrom(n: Int) = publish(counter.startFrom(n))

    fun simulatePosture(p: Posture) {
        val cur = _state.value
        val c = counter.onPosture(p)
        _state.value = cur.copy(counter = c, posture = p, personVisible = true)
    }

    fun reset() {
        counter.reset()
        stabilizer.reset()
        _state.value = _state.value.copy(counter = counter.state, posture = Posture.UNKNOWN)
    }

    fun setRunning(running: Boolean) {
        _state.value = _state.value.copy(running = running)
    }

    private fun publish(c: CounterState) {
        _state.value = _state.value.copy(counter = c)
    }
}
