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
    val paused: Boolean = false,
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
        if (!cur.running || cur.paused) return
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

    fun pause() {
        val cur = _state.value
        if (cur.paused) return
        stabilizer.reset()
        counter.clearLastPosture()
        lastSeenAt = 0L
        _state.value = cur.copy(
            running = false,
            paused = true,
            posture = Posture.UNKNOWN,
            personVisible = false,
        )
    }

    fun resume() {
        val cur = _state.value
        if (!cur.paused && cur.running) return
        stabilizer.reset()
        counter.clearLastPosture()
        lastSeenAt = 0L
        _state.value = cur.copy(
            running = true,
            paused = false,
            posture = Posture.UNKNOWN,
            personVisible = false,
        )
    }

    /**
     * Feeds a raw posture inferred by [SensorFusionPostureClassifier] (Pocket Mode or Prayer Mat Mode)
     * through the exact same [PostureStabilizer] and [RakatCounter] pipeline used by Camera Mode.
     */
    fun onSensorPosture(raw: Posture, nowMs: Long, isSensorReady: Boolean) {
        val cur = _state.value
        if (!cur.running || cur.paused) return
        if (!isSensorReady) {
            stabilizer.reset()
            _state.value = cur.copy(posture = Posture.UNKNOWN, personVisible = false)
            return
        }
        if (raw != Posture.UNKNOWN) {
            lastSeenAt = nowMs
        }
        val stable = stabilizer.update(raw, nowMs)
        val c = counter.onPosture(stable)
        _state.value = cur.copy(
            counter = c,
            posture = stable,
            personVisible = true,
        )
    }

    /**
     * Temporarily freezes posture transitions and resets stabilizer hold timers during a transient
     * [CameraContextGuard] hold (e.g. user walking up to check the screen or bumping the phone),
     * preserving the current rakat count without requiring manual resume.
     */
    fun holdForContextGuard() {
        val cur = _state.value
        if (cur.paused) return
        stabilizer.reset()
        counter.clearLastPosture()
        _state.value = cur.copy(posture = Posture.UNKNOWN)
    }

    fun setPrayer(prayer: Prayer) {
        counter = RakatCounter(prayer.rakats)
        stabilizer.reset()
        lastSeenAt = 0L
        _state.value = SessionState(
            prayer = prayer,
            counter = counter.state,
            running = _state.value.running,
            paused = _state.value.paused,
        )
    }

    fun adjust(delta: Int) = publish(counter.adjust(delta))
    fun startFrom(n: Int) = publish(counter.startFrom(n))

    fun simulatePosture(p: Posture) {
        val cur = _state.value
        if (cur.paused) return
        val c = counter.onPosture(p)
        _state.value = cur.copy(counter = c, posture = p, personVisible = true)
    }

    fun reset() {
        counter.reset()
        stabilizer.reset()
        lastSeenAt = 0L
        _state.value = _state.value.copy(counter = counter.state, posture = Posture.UNKNOWN)
    }

    fun setRunning(running: Boolean) {
        if (running) resume() else pause()
    }

    private fun publish(c: CounterState) {
        _state.value = _state.value.copy(counter = c)
    }
}
