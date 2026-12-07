package com.namazcounter.wear.session

import com.namazcounter.domain.CaptureSource
import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.CrownOrientation
import com.namazcounter.domain.PostureLabel
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.PrayerHandStyle
import com.namazcounter.domain.PrayerHistoryRepository
import com.namazcounter.domain.Prayers
import com.namazcounter.domain.SessionAuditRepository
import com.namazcounter.domain.SessionCheckpoint
import com.namazcounter.domain.WristSide
import com.namazcounter.platform.AppPreferences
import com.namazcounter.wear.haptics.WearHapticMode
import com.namazcounter.wear.recording.DebugCsvRecorder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.UUID

/**
 * Ambient display state forwarded from [androidx.wear.ambient.AmbientLifecycleObserver]
 * so W3 Active Prayer renders a low-bit pure `#000000` dimmed face while the screen is dimmed.
 */
data class WearAmbientState(
    val isAmbient: Boolean = false,
    val isLowBitAmbient: Boolean = false,
    val doBurnInProtection: Boolean = false,
    val burnInTick: Int = 0,
)

/**
 * Immutable UI snapshot shared between [com.namazcounter.wear.service.WearPrayerSensorService]
 * and [com.namazcounter.wear.WearMainActivity] across all screens W1–W8.
 */
data class WearSessionUiState(
    val nav: WearNavState = WearNavState(),
    val settings: WearUserSettings = WearUserSettings(),
    val calibrationRecord: WearCalibrationRecord? = null,
    val ambient: WearAmbientState = WearAmbientState(),
    val masbuqOffset: Int = 0,
    val isTracking: Boolean = false,
    val activeSessionId: String = "",
    val activePrayer: Prayer = Prayers.all.first(),
    val isTaraweehSession: Boolean = false,
    val taraweehSetIndex: Int = 1,
    val taraweehPriorCompletedRakats: Int = 0,
    val completedRakats: Int = 0,
    val targetRakats: Int = 2,
    val sajdasInCurrent: Int = 0,
    val currentPosture: PostureLabel = PostureLabel.UNKNOWN,
    val confidence: CounterConfidence = CounterConfidence.HIGH,
    val missedSujoodWarnings: Int = 0,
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
) {
    val wristSide: WristSide get() = settings.wristSide
    val crownOrientation: CrownOrientation get() = settings.crownOrientation
    val handStyle: PrayerHandStyle get() = settings.handStyle
    val taraweehCumulativeRakats: Int
        get() = if (isTaraweehSession) {
            (taraweehPriorCompletedRakats + completedRakats).coerceAtLeast(0)
        } else {
            completedRakats
        }
}

/**
 * Thread-safe coordinator bridging the Wear Foreground Service, WearNavigationController,
 * AppPreferences persistence, and Compose UI (W1–W8).
 */
object WearSessionCoordinator {
    private const val KEY_DEBUG_CSV_ENABLED = "wear_debug_csv_enabled"

    private val navController = WearNavigationController()
    private val _state = MutableStateFlow(WearSessionUiState(nav = navController.state))
    val state: StateFlow<WearSessionUiState> = _state.asStateFlow()

    @Volatile
    private var adjustHandler: ((Int) -> Unit)? = null

    @Volatile
    private var tileRefreshHandler: (() -> Unit)? = null

    @Volatile
    private var initializedOnColdStart = false

    fun registerTileRefreshHandler(handler: (() -> Unit)?) {
        tileRefreshHandler = handler
    }

    fun loadPreferences(filesDir: File, nowMs: Long = System.currentTimeMillis()) {
        val loadedSettings = WearSettingsStore.load()
        val calibration = WearCalibrationStore.load()
        val recorderAvailable = DebugCsvRecorder.isFeatureAvailable
        val recorderEnabled = if (recorderAvailable) {
            AppPreferences.getBoolean(KEY_DEBUG_CSV_ENABLED, false)
        } else {
            false
        }
        val savedCount = DebugCsvRecorder(filesDir).savedRecordingCount()

        navController.withLock { nav ->
            if (!initializedOnColdStart && !_state.value.isTracking) {
                initializedOnColdStart = true
                nav.initialize(nowMs)
            }
            val navSnapshot = nav.state
            _state.update { current ->
                current.copy(
                    nav = navSnapshot,
                    settings = loadedSettings,
                    calibrationRecord = calibration,
                    debugRecorderAvailable = recorderAvailable,
                    debugRecorderEnabled = recorderEnabled,
                    savedRecordingsCount = savedCount,
                )
            }
        }
    }

    fun updateAmbientState(ambient: WearAmbientState) {
        _state.update { it.copy(ambient = ambient) }
    }

    fun incrementAmbientBurnInTick() {
        _state.update { current ->
            if (!current.ambient.isAmbient) {
                current
            } else {
                current.copy(
                    ambient = current.ambient.copy(
                        burnInTick = (current.ambient.burnInTick + 1) % 8,
                    ),
                )
            }
        }
    }

    fun cycleMasbuqOffset() {
        _state.update { it.copy(masbuqOffset = (it.masbuqOffset + 1) % 4) }
    }

    fun cycleWitrRakats() {
        updateSettings(refreshTile = true) { it.copy(witrRakats = if (it.witrRakats == 3) 1 else 3) }
    }

    fun cycleTaraweehSetSize() {
        updateSettings(refreshTile = true) { it.copy(taraweehSetSize = if (it.taraweehSetSize == 2) 4 else 2) }
    }

    fun adjustCustomRakats(delta: Int) {
        updateSettings(refreshTile = true) { it.copy(customRakats = (it.customRakats + delta).coerceIn(1, 12)) }
    }

    fun setHapticMode(mode: WearHapticMode) {
        updateSettings { it.copy(hapticMode = mode) }
    }

    fun cycleHapticMode() {
        updateSettings { it.copy(hapticMode = it.hapticMode.next()) }
    }

    fun setQuickStartEnabled(enabled: Boolean) {
        updateSettings { it.copy(quickStartEnabled = enabled) }
    }

    fun setMissedSujoodWarningEnabled(enabled: Boolean) {
        updateSettings { it.copy(missedSujoodWarningEnabled = enabled) }
    }

    fun setLanguage(language: WearLanguage) {
        updateSettings(refreshTile = true) { it.copy(language = language) }
    }

    fun cycleLanguage() {
        updateSettings(refreshTile = true) { it.copy(language = it.language.next()) }
    }

    fun setWristSide(wristSide: WristSide) {
        updateSettings { it.copy(wristSide = wristSide) }
    }

    fun setCrownOrientation(crownOrientation: CrownOrientation) {
        updateSettings { it.copy(crownOrientation = crownOrientation) }
    }

    fun setHandStyle(handStyle: PrayerHandStyle) {
        updateSettings { it.copy(handStyle = handStyle) }
    }

    fun cycleHandStyle() {
        updateSettings {
            val next = when (it.handStyle) {
                PrayerHandStyle.FOLDED_CHEST -> PrayerHandStyle.FOLDED_NAVEL
                PrayerHandStyle.FOLDED_NAVEL -> PrayerHandStyle.HANDS_AT_SIDES
                PrayerHandStyle.HANDS_AT_SIDES -> PrayerHandStyle.FOLDED_CHEST
            }
            it.copy(handStyle = next)
        }
    }

    fun toggleWristSide() {
        updateSettings {
            it.copy(wristSide = if (it.wristSide == WristSide.LEFT) WristSide.RIGHT else WristSide.LEFT)
        }
    }

    fun toggleCrownOrientation() {
        updateSettings {
            it.copy(
                crownOrientation = if (it.crownOrientation == CrownOrientation.CROWN_RIGHT) {
                    CrownOrientation.CROWN_LEFT
                } else {
                    CrownOrientation.CROWN_RIGHT
                },
            )
        }
    }

    fun setDebugRecorderEnabled(enabled: Boolean) {
        if (!DebugCsvRecorder.isFeatureAvailable) return
        AppPreferences.setBoolean(KEY_DEBUG_CSV_ENABLED, enabled)
        _state.update { it.copy(debugRecorderEnabled = enabled) }
    }

    /**
     * Permanently deletes local Watch prayer history, audit logs, correction events, checkpoints,
     * calibration anchors, and any recorded Stage 1 debug CSV traces.
     */
    fun deleteAllLocalWatchData(filesDir: File) {
        PrayerHistoryRepository.clearAll()
        SessionAuditRepository.clearAllLocalData()
        WearCorrectionStore.clearAll()
        WearCheckpointStore.clear()
        WearCalibrationStore.clear()
        try {
            val recDir = DebugCsvRecorder(filesDir).recordingsDir()
            if (recDir.isDirectory) {
                recDir.listFiles()?.forEach { file ->
                    if (file.isFile) file.delete()
                }
            }
        } catch (_: Throwable) {
            // Best-effort file cleanup
        }
        _state.update {
            it.copy(
                calibrationRecord = null,
                masbuqOffset = 0,
                lastRecordingUuid = null,
                savedRecordingsCount = 0,
            )
        }
    }

    private fun updateSettings(
        refreshTile: Boolean = false,
        transform: (WearUserSettings) -> WearUserSettings,
    ) {
        val next = transform(_state.value.settings)
        WearSettingsStore.save(next)
        _state.update { it.copy(settings = next) }
        if (refreshTile) {
            tileRefreshHandler?.invoke()
        }
    }

    // -------------------------------------------------------------------------
    // Navigation Intents (W1 – W8)
    // -------------------------------------------------------------------------

    /**
     * Selects a prayer from W1. Clamps Masbuq offset strictly below target rakats
     * (e.g., Fajr max +1, Witr-1 max +0, Witr-3 max +2). Returns `true` if 1-Tap Quick Start
     * is enabled and caller should immediately start the Foreground Service on W3.
     */
    fun onSelectPrayerFromW1(selection: PrayerSelection): Boolean {
        val clampedMasbuq = selection.masbuqOffset.coerceIn(0, (selection.prayer.rakats - 1).coerceAtLeast(0))
        val normalizedSelection = selection.copy(masbuqOffset = clampedMasbuq)
        updateSettings(refreshTile = true) { it.copy(lastPrayerId = normalizedSelection.prayer.id) }
        return navController.withLock { nav ->
            val startImmediately = nav.selectPrayer(
                selection = normalizedSelection,
                quickStartEnabled = _state.value.settings.quickStartEnabled,
            )
            val navSnapshot = nav.state
            _state.update { it.copy(nav = navSnapshot) }
            startImmediately
        }
    }

    fun onConfirmStartFromW2(): PrayerSelection? = navController.withLock { nav ->
        val selection = nav.confirmStartFromW2()
        val navSnapshot = nav.state
        _state.update { it.copy(nav = navSnapshot) }
        selection
    }

    fun openCalibration() = navController.withLock { nav ->
        nav.openCalibration()
        val navSnapshot = nav.state
        _state.update { it.copy(nav = navSnapshot) }
    }

    fun openSettings() = navController.withLock { nav ->
        nav.openSettings()
        val navSnapshot = nav.state
        _state.update { it.copy(nav = navSnapshot) }
    }

    fun onBackOrSwipeDismiss(): Boolean = navController.withLock { nav ->
        val consumed = nav.onBackOrSwipeDismiss()
        val navSnapshot = nav.state
        _state.update { it.copy(nav = navSnapshot) }
        consumed
    }

    fun onCalibrationSaved(record: WearCalibrationRecord) {
        WearCalibrationStore.save(record)
        updateSettings {
            it.copy(
                wristSide = record.wristSide,
                crownOrientation = record.crownOrientation,
                handStyle = record.anchors.handStyle,
            )
        }
        navController.withLock { nav ->
            nav.onCalibrationComplete()
            val navSnapshot = nav.state
            _state.update {
                it.copy(
                    calibrationRecord = record,
                    nav = navSnapshot,
                )
            }
        }
    }

    fun onResumeFromW7(): InterruptionModalState? = navController.withLock { nav ->
        val modal = nav.onResumeFromW7()
        val navSnapshot = nav.state
        _state.update { it.copy(nav = navSnapshot) }
        modal
    }

    fun onReviewFromW7() = navController.withLock { nav ->
        nav.onReviewFromW7()
        val navSnapshot = nav.state
        _state.update { it.copy(nav = navSnapshot) }
    }

    fun onDiscardFromW7() = navController.withLock { nav ->
        nav.onDiscardFromW7()
        val navSnapshot = nav.state
        _state.update { it.copy(nav = navSnapshot, masbuqOffset = 0) }
    }

    fun onAdjustReviewRakats(delta: Int) = navController.withLock { nav ->
        nav.adjustReviewRakats(delta)
        val navSnapshot = nav.state
        _state.update { it.copy(nav = navSnapshot) }
    }

    fun onSetReviewAccuracy(feedback: AccuracyFeedback) = navController.withLock { nav ->
        nav.setReviewAccuracy(feedback)
        val navSnapshot = nav.state
        _state.update { it.copy(nav = navSnapshot) }
    }

    fun onSaveReview(): ReviewDraft? = navController.withLock { nav ->
        val saved = nav.saveReview(language = _state.value.settings.language)
        val navSnapshot = nav.state
        _state.update { it.copy(nav = navSnapshot, masbuqOffset = 0) }
        saved
    }

    fun onDiscardReview() = navController.withLock { nav ->
        nav.discardReview()
        val navSnapshot = nav.state
        _state.update { it.copy(nav = navSnapshot, masbuqOffset = 0) }
    }

    fun onSavedAutoReturn() = navController.withLock { nav ->
        nav.onSavedAutoReturn()
        val navSnapshot = nav.state
        _state.update { it.copy(nav = navSnapshot, masbuqOffset = 0) }
    }

    // -------------------------------------------------------------------------
    // Service Callbacks
    // -------------------------------------------------------------------------

    fun registerAdjustHandler(handler: ((Int) -> Unit)?) {
        adjustHandler = handler
    }

    fun requestManualAdjust(delta: Int) {
        adjustHandler?.invoke(delta)
    }

    fun onSessionStarted(
        sessionId: String,
        prayer: Prayer,
        initialCompleted: Int,
        masbuqOffset: Int,
        isTaraweeh: Boolean,
        taraweehSetIndex: Int,
        isRecordingCsv: Boolean,
        recordingUuid: String?,
        initialConfidence: CounterConfidence = CounterConfidence.HIGH,
        taraweehPriorCompletedRakats: Int = 0,
    ) {
        val clampedMasbuq = masbuqOffset.coerceIn(0, (prayer.rakats - 1).coerceAtLeast(0))
        navController.withLock { nav ->
            nav.enterActiveSession(
                PrayerSelection(
                    prayer = prayer,
                    masbuqOffset = clampedMasbuq,
                    isTaraweeh = isTaraweeh,
                    taraweehSetSize = prayer.rakats,
                    taraweehSetIndex = taraweehSetIndex,
                ),
            )
            val navSnapshot = nav.state
            _state.update {
                it.copy(
                    nav = navSnapshot,
                    isTracking = true,
                    activeSessionId = sessionId,
                    activePrayer = prayer,
                    masbuqOffset = clampedMasbuq,
                    isTaraweehSession = isTaraweeh,
                    taraweehSetIndex = taraweehSetIndex,
                    taraweehPriorCompletedRakats = if (isTaraweeh) taraweehPriorCompletedRakats.coerceAtLeast(0) else 0,
                    completedRakats = initialCompleted,
                    targetRakats = prayer.rakats,
                    sajdasInCurrent = 0,
                    currentPosture = PostureLabel.UNKNOWN,
                    confidence = initialConfidence,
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

    fun onTaraweehSetAdvanced(
        newSessionId: String,
        newSetIndex: Int,
        targetRakats: Int,
        taraweehPriorCompletedRakats: Int = 0,
    ) {
        _state.update {
            it.copy(
                activeSessionId = newSessionId,
                taraweehSetIndex = newSetIndex,
                taraweehPriorCompletedRakats = taraweehPriorCompletedRakats.coerceAtLeast(0),
                masbuqOffset = 0,
                completedRakats = 0,
                targetRakats = targetRakats,
                sajdasInCurrent = 0,
                currentPosture = PostureLabel.UNKNOWN,
                confidence = CounterConfidence.HIGH,
                missedSujoodWarnings = 0,
            )
        }
    }

    fun onSensorGapDetected(
        checkpoint: SessionCheckpoint,
        masbuqOffset: Int,
        taraweehSetIndex: Int,
        taraweehPriorCompletedRakats: Int = 0,
    ) = navController.withLock { nav ->
        nav.onSessionInterrupted(
            reason = InterruptionReason.SENSOR_GAP,
            checkpoint = checkpoint,
            masbuqOffset = masbuqOffset,
            taraweehSetIndex = taraweehSetIndex,
            taraweehPriorCompletedRakats = taraweehPriorCompletedRakats,
        )
        val navSnapshot = nav.state
        _state.update {
            it.copy(
                nav = navSnapshot,
                isTracking = false,
                confidence = CounterConfidence.UNCERTAIN,
            )
        }
    }

    fun onSessionStoppedForReview(
        reviewDraft: ReviewDraft?,
        lastRecordingUuid: String?,
        savedRecordingsCount: Int,
        routeToReview: Boolean,
        isReplacingSession: Boolean = false,
    ) = navController.withLock { nav ->
        var returnedToPicker = false
        if (routeToReview && reviewDraft != null) {
            nav.onStopPrayerToReview(reviewDraft)
        } else if (!routeToReview && !isReplacingSession && nav.state.currentRoute == WearRoute.W3_ACTIVE) {
            // Prevent W3 soft-lock if service stops or is destroyed externally without routing to W4
            val recoverable = WearCheckpointStore.loadRecoverable()
            if (recoverable != null && recoverable.checkpoint.completedRakats > 0) {
                nav.onSessionInterrupted(
                    reason = InterruptionReason.INTERRUPTED,
                    checkpoint = recoverable.checkpoint,
                    masbuqOffset = recoverable.masbuqOffset,
                    taraweehSetIndex = recoverable.taraweehSetIndex,
                    taraweehPriorCompletedRakats = recoverable.taraweehPriorCompletedRakats,
                )
            } else {
                WearCheckpointStore.clear()
                nav.resetToPicker()
                returnedToPicker = true
            }
        }
        val navSnapshot = nav.state
        _state.update {
            it.copy(
                nav = navSnapshot,
                masbuqOffset = if (returnedToPicker) 0 else it.masbuqOffset,
                isTracking = false,
                isActivelyRecordingCsv = false,
                activeRecordingUuid = null,
                lastRecordingUuid = lastRecordingUuid ?: it.lastRecordingUuid,
                savedRecordingsCount = savedRecordingsCount,
            )
        }
    }

    /** Convenience helper for building a checkpoint from current UI state if interrupted externally. */
    fun buildFallbackCheckpoint(nowMs: Long = System.currentTimeMillis()): SessionCheckpoint {
        val s = _state.value
        return SessionCheckpoint(
            sessionId = s.activeSessionId.ifBlank { UUID.randomUUID().toString() },
            prayerId = s.activePrayer.id,
            prayerName = s.activePrayer.name,
            targetRakats = s.targetRakats,
            completedRakats = s.completedRakats,
            sajdasInCurrent = s.sajdasInCurrent,
            captureSourceKey = CaptureSource.WATCH_WRIST.storageKey,
            startedAtMs = (nowMs - s.elapsedMs).coerceAtLeast(0L),
            updatedAtMs = nowMs,
        )
    }
}
