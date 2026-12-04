package com.namazcounter.wear.session

import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.CrownOrientation
import com.namazcounter.domain.PostureLabel
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.PrayerHandStyle
import com.namazcounter.domain.Prayers
import com.namazcounter.domain.WristSide
import com.namazcounter.platform.AppPreferences
import com.namazcounter.wear.recording.DebugCsvRecorder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/**
 * Immutable UI snapshot shared between [com.namazcounter.wear.service.WearPrayerSensorService]
 * and [com.namazcounter.wear.WearMainActivity].
 */
data class WearSessionUiState(
    val isTracking: Boolean = false,
    val activePrayer: Prayer = Prayers.all.first(),
    val completedRakats: Int = 0,
    val targetRakats: Int = 2,
    val sajdasInCurrent: Int = 0,
    val currentPosture: PostureLabel = PostureLabel.UNKNOWN,
    val confidence: CounterConfidence = CounterConfidence.HIGH,
    val missedSujoodWarnings: Int = 0,
    val wristSide: WristSide = WristSide.LEFT,
    val crownOrientation: CrownOrientation = CrownOrientation.CROWN_RIGHT,
    val handStyle: PrayerHandStyle = PrayerHandStyle.FOLDED_CHEST,
    val debugRecorderAvailable: Boolean = DebugCsvRecorder.isFeatureAvailable,
    val debugRecorderEnabled: Boolean = false, // Strictly OFF by default
    val isActivelyRecordingCsv: Boolean = false,
    val activeRecordingUuid: String? = null,
    val lastRecordingUuid: String? = null,
    val savedRecordingsCount: Int = 0,
    val sampleCount: Long = 0L,
    val maxGapMs: Long = 0L,
    val gapsOver1Sec: Int = 0,
    val elapsedMs: Long = 0L,
)

/**
 * Thread-safe coordinator bridging the Wear Foreground Service and Compose UI.
 * All persisted settings flow through [AppPreferences] (initialized in both Service and Activity).
 */
object WearSessionCoordinator {
    private const val KEY_WRIST_SIDE = "wear_wrist_side"
    private const val KEY_CROWN_ORIENTATION = "wear_crown_orientation"
    private const val KEY_HAND_STYLE = "wear_hand_style"
    private const val KEY_DEBUG_CSV_ENABLED = "wear_debug_csv_enabled"

    private val _state = MutableStateFlow(WearSessionUiState())
    val state: StateFlow<WearSessionUiState> = _state.asStateFlow()

    @Volatile
    private var adjustHandler: ((Int) -> Unit)? = null

    fun loadPreferences(filesDir: File) {
        val wrist = WristSide.fromStorageKey(AppPreferences.getString(KEY_WRIST_SIDE, WristSide.LEFT.storageKey))
        val crown = CrownOrientation.fromStorageKey(
            AppPreferences.getString(KEY_CROWN_ORIENTATION, CrownOrientation.CROWN_RIGHT.storageKey)
        )
        val hand = PrayerHandStyle.fromStorageKey(
            AppPreferences.getString(KEY_HAND_STYLE, PrayerHandStyle.FOLDED_CHEST.storageKey)
        )
        val recorderAvailable = DebugCsvRecorder.isFeatureAvailable
        val recorderEnabled = if (recorderAvailable) {
            AppPreferences.getBoolean(KEY_DEBUG_CSV_ENABLED, false)
        } else {
            false
        }
        val savedCount = DebugCsvRecorder(filesDir).savedRecordingCount()

        _state.update {
            it.copy(
                wristSide = wrist,
                crownOrientation = crown,
                handStyle = hand,
                debugRecorderAvailable = recorderAvailable,
                debugRecorderEnabled = recorderEnabled,
                savedRecordingsCount = savedCount,
            )
        }
    }

    fun toggleWristSide() {
        val next = if (_state.value.wristSide == WristSide.LEFT) WristSide.RIGHT else WristSide.LEFT
        AppPreferences.setString(KEY_WRIST_SIDE, next.storageKey)
        _state.update { it.copy(wristSide = next) }
    }

    fun toggleCrownOrientation() {
        val next = if (_state.value.crownOrientation == CrownOrientation.CROWN_RIGHT) {
            CrownOrientation.CROWN_LEFT
        } else {
            CrownOrientation.CROWN_RIGHT
        }
        AppPreferences.setString(KEY_CROWN_ORIENTATION, next.storageKey)
        _state.update { it.copy(crownOrientation = next) }
    }

    fun setDebugRecorderEnabled(enabled: Boolean) {
        if (!DebugCsvRecorder.isFeatureAvailable) return
        AppPreferences.setBoolean(KEY_DEBUG_CSV_ENABLED, enabled)
        _state.update { it.copy(debugRecorderEnabled = enabled) }
    }

    fun registerAdjustHandler(handler: ((Int) -> Unit)?) {
        adjustHandler = handler
    }

    fun requestManualAdjust(delta: Int) {
        adjustHandler?.invoke(delta)
    }

    fun onSessionStarted(
        prayer: Prayer,
        isRecordingCsv: Boolean,
        recordingUuid: String?,
    ) {
        _state.update {
            it.copy(
                isTracking = true,
                activePrayer = prayer,
                completedRakats = 0,
                targetRakats = prayer.rakats,
                sajdasInCurrent = 0,
                currentPosture = PostureLabel.UNKNOWN,
                confidence = CounterConfidence.HIGH,
                missedSujoodWarnings = 0,
                isActivelyRecordingCsv = isRecordingCsv,
                activeRecordingUuid = recordingUuid,
                sampleCount = 0L,
                maxGapMs = 0L,
                gapsOver1Sec = 0,
                elapsedMs = 0L,
            )
        }
    }

    fun onEngineUpdate(
        completedRakats: Int,
        targetRakats: Int,
        sajdasInCurrent: Int,
        posture: PostureLabel,
        confidence: CounterConfidence,
        missedSujoodWarnings: Int,
        sampleCount: Long,
        maxGapMs: Long,
        gapsOver1Sec: Int,
        elapsedMs: Long,
    ) {
        _state.update {
            it.copy(
                completedRakats = completedRakats,
                targetRakats = targetRakats,
                sajdasInCurrent = sajdasInCurrent,
                currentPosture = posture,
                confidence = confidence,
                missedSujoodWarnings = missedSujoodWarnings,
                sampleCount = sampleCount,
                maxGapMs = maxGapMs,
                gapsOver1Sec = gapsOver1Sec,
                elapsedMs = elapsedMs,
            )
        }
    }

    fun onSessionStopped(
        lastRecordingUuid: String?,
        savedRecordingsCount: Int,
    ) {
        _state.update {
            it.copy(
                isTracking = false,
                isActivelyRecordingCsv = false,
                activeRecordingUuid = null,
                lastRecordingUuid = lastRecordingUuid ?: it.lastRecordingUuid,
                savedRecordingsCount = savedRecordingsCount,
            )
        }
    }
}
