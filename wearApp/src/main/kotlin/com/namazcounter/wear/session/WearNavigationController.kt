package com.namazcounter.wear.session

import com.namazcounter.domain.CaptureSource
import com.namazcounter.domain.CorrectionEvent
import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.PrayerHistoryRepository
import com.namazcounter.domain.Prayers
import com.namazcounter.domain.SessionAuditMetadata
import com.namazcounter.domain.SessionAuditRepository
import com.namazcounter.domain.SessionCheckpoint
import com.namazcounter.wear.ui.WearLocalization
import java.util.UUID

/**
 * Canonical standalone Wear OS navigation graph (W1 through W8).
 */
enum class WearRoute {
    W1_PICKER,
    W2_PRECHECK,
    W3_ACTIVE,
    W4_REVIEW,
    W5_SAVED,
    W6_CALIBRATION,
    W7_INTERRUPTION,
    W8_SETTINGS,
}

enum class InterruptionReason {
    RECOVERED_CHECKPOINT,
    SENSOR_GAP,
    INTERRUPTED,
}

enum class AccuracyFeedback {
    UNSET,
    YES_ACCURATE,
    ADJUSTED,
}

/**
 * Prayer selection payload passed from W1 to W2 / W3.
 */
data class PrayerSelection(
    val prayer: Prayer,
    val masbuqOffset: Int = 0,
    val isTaraweeh: Boolean = false,
    val taraweehSetSize: Int = 2,
    val taraweehSetIndex: Int = 1,
)

/**
 * Non-destructive W4 Review state.
 * [rawCompletedRakats] is NEVER mutated; every `[ - ]` / `[ + ]` tap appends an auditable [CorrectionEvent].
 */
data class ReviewDraft(
    val sessionId: String,
    val prayer: Prayer,
    val rawCompletedRakats: Int,
    val adjustedCompletedRakats: Int = rawCompletedRakats,
    val targetRakats: Int = prayer.rakats,
    val confidence: CounterConfidence = CounterConfidence.HIGH,
    val missedRukuCount: Int = 0,
    val missedSujoodWarnings: Int = 0,
    val correctionEvents: List<CorrectionEvent> = emptyList(),
    val accuracyFeedback: AccuracyFeedback = AccuracyFeedback.UNSET,
    val isTaraweeh: Boolean = false,
    val taraweehSetIndex: Int = 0,
    val taraweehPriorCompletedRakats: Int = 0,
    val masbuqOffset: Int = 0,
) {
    val netDelta: Int get() = adjustedCompletedRakats - rawCompletedRakats
    val taraweehCumulativeRakats: Int
        get() = if (isTaraweeh) {
            (taraweehPriorCompletedRakats + adjustedCompletedRakats).coerceAtLeast(0)
        } else {
            adjustedCompletedRakats
        }

    /**
     * Applies a non-destructive +/- adjustment and appends a [CorrectionEvent] if the clamped value changes.
     */
    fun applyAdjustment(
        delta: Int,
        nowMs: Long = System.currentTimeMillis(),
        eventId: String = UUID.randomUUID().toString(),
    ): ReviewDraft {
        val next = (adjustedCompletedRakats + delta).coerceIn(0, 20)
        val actualDelta = next - adjustedCompletedRakats
        if (actualDelta == 0) return this
        val event = CorrectionEvent(
            eventId = eventId,
            sessionId = sessionId,
            timestampMs = nowMs,
            deltaRakats = actualDelta,
            previousCompleted = adjustedCompletedRakats,
            newCompleted = next,
            reason = "w4_review_adjustment",
        )
        return copy(
            adjustedCompletedRakats = next,
            correctionEvents = correctionEvents + event,
            accuracyFeedback = AccuracyFeedback.ADJUSTED,
        )
    }

    fun markAccuracy(feedback: AccuracyFeedback): ReviewDraft =
        copy(accuracyFeedback = feedback)
}

/**
 * Payload held while displaying W7 Interruption / Resume Modal.
 */
data class InterruptionModalState(
    val reason: InterruptionReason,
    val checkpoint: SessionCheckpoint,
    val masbuqOffset: Int = 0,
    val taraweehSetIndex: Int = 0,
    val taraweehPriorCompletedRakats: Int = 0,
)

/**
 * Immutable navigation state snapshot for W1–W8.
 */
data class WearNavState(
    val backStack: List<WearRoute> = listOf(WearRoute.W1_PICKER),
    val pendingSelection: PrayerSelection? = null,
    val reviewDraft: ReviewDraft? = null,
    val interruption: InterruptionModalState? = null,
    val lastSavedSummary: String = "",
) {
    val currentRoute: WearRoute
        get() = backStack.lastOrNull() ?: WearRoute.W1_PICKER

    /**
     * Hardware Back & Swipe-to-Dismiss are strictly locked on W3 Active Prayer, W4 Review,
     * and W7 Interruption so accidental taps or Back presses cannot bypass review or lose checkpoints.
     */
    val isBackLocked: Boolean
        get() = currentRoute == WearRoute.W3_ACTIVE ||
            currentRoute == WearRoute.W4_REVIEW ||
            currentRoute == WearRoute.W7_INTERRUPTION
}

/**
 * Thread-safe, pure-Kotlin deterministic navigation controller enforcing Wear OS UX invariants:
 * - Auto-redirects cold start W1 -> W7 when a `< 2h` [SessionCheckpoint] exists.
 * - Clears entire back-stack when entering W3 Active Prayer (from W2 START or 1-Tap Quick Start).
 * - Strictly blocks Back button and Swipe-to-Dismiss while on W3 Active Prayer, W4 Review, and W7 Interruption.
 * - Creates non-destructive [CorrectionEvent] audit entries on W4 Review `[ - ]` / `[ + ]`.
 * - Persists final prayer, audit metadata & corrections on W4 Save and transitions to W5 Saved Confirmation.
 */
class WearNavigationController(
    private val initialNowMs: Long = System.currentTimeMillis(),
) {
    private val lock = Any()

    @Volatile
    var state: WearNavState = WearNavState()
        private set

    init {
        initialize(initialNowMs)
    }

    /** Executes [block] under the controller monitor so state mutations and snapshot reads stay atomic. */
    fun <T> withLock(block: (WearNavigationController) -> T): T = synchronized(lock) {
        block(this)
    }

    /**
     * Checks persisted `< 2h` checkpoint on cold start and routes to W7 if recoverable, else W1.
     */
    fun initialize(nowMs: Long = System.currentTimeMillis()): WearNavState = synchronized(lock) {
        val recoverable = WearCheckpointStore.loadRecoverable(nowMs)
        state = if (recoverable != null) {
            WearNavState(
                backStack = listOf(WearRoute.W7_INTERRUPTION),
                interruption = InterruptionModalState(
                    reason = InterruptionReason.RECOVERED_CHECKPOINT,
                    checkpoint = recoverable.checkpoint,
                    masbuqOffset = recoverable.masbuqOffset,
                    taraweehSetIndex = recoverable.taraweehSetIndex,
                    taraweehPriorCompletedRakats = recoverable.taraweehPriorCompletedRakats,
                ),
            )
        } else {
            WearNavState(backStack = listOf(WearRoute.W1_PICKER))
        }
        state
    }

    /**
     * Selects a prayer from W1.
     * - If [quickStartEnabled] is true, skips W2 and clears back-stack directly to `[W3_ACTIVE]`.
     * - Otherwise navigates to `[W1_PICKER, W2_PRECHECK]`.
     * Returns true when active prayer should start immediately (Quick Start).
     */
    fun selectPrayer(
        selection: PrayerSelection,
        quickStartEnabled: Boolean,
    ): Boolean = synchronized(lock) {
        if (quickStartEnabled) {
            state = state.copy(
                backStack = listOf(WearRoute.W3_ACTIVE),
                pendingSelection = selection,
                interruption = null,
                reviewDraft = null,
            )
            true
        } else {
            state = state.copy(
                backStack = listOf(WearRoute.W1_PICKER, WearRoute.W2_PRECHECK),
                pendingSelection = selection,
                interruption = null,
            )
            false
        }
    }

    /**
     * Confirmed START on W2: strictly clears back-stack to `[W3_ACTIVE]`.
     */
    fun confirmStartFromW2(): PrayerSelection? = synchronized(lock) {
        val selection = state.pendingSelection ?: return null
        state = state.copy(
            backStack = listOf(WearRoute.W3_ACTIVE),
            interruption = null,
            reviewDraft = null,
        )
        selection
    }

    /**
     * Transitions directly into `[W3_ACTIVE]` (e.g., when returning to an already-running FGS session).
     */
    fun enterActiveSession(selection: PrayerSelection) = synchronized(lock) {
        state = state.copy(
            backStack = listOf(WearRoute.W3_ACTIVE),
            pendingSelection = selection,
            interruption = null,
        )
    }

    fun openCalibration() = synchronized(lock) {
        if (state.isBackLocked) return
        state = state.copy(backStack = listOf(WearRoute.W1_PICKER, WearRoute.W6_CALIBRATION))
    }

    fun openSettings() = synchronized(lock) {
        if (state.isBackLocked) return
        state = state.copy(backStack = listOf(WearRoute.W1_PICKER, WearRoute.W8_SETTINGS))
    }

    /**
     * Handles system Back button or swipe-to-dismiss.
     * Strictly blocked (returns `false`) while on [WearRoute.W3_ACTIVE], [WearRoute.W4_REVIEW],
     * or [WearRoute.W7_INTERRUPTION].
     */
    fun onBackOrSwipeDismiss(): Boolean = synchronized(lock) {
        if (state.isBackLocked) return false
        val stack = state.backStack
        if (stack.size <= 1) {
            if (state.currentRoute == WearRoute.W1_PICKER) return false
            state = state.copy(backStack = listOf(WearRoute.W1_PICKER))
            return true
        }
        state = state.copy(backStack = stack.dropLast(1))
        true
    }

    /**
     * Transitions from W3 Active Prayer (after 1.0s Stop hold) to W4 Review.
     */
    fun onStopPrayerToReview(draft: ReviewDraft) = synchronized(lock) {
        state = state.copy(
            backStack = listOf(WearRoute.W4_REVIEW),
            reviewDraft = draft,
            interruption = null,
        )
    }

    /**
     * Opens W7 Interruption / Resume Modal on SensorGap > 1s or external interruption.
     */
    fun onSessionInterrupted(
        reason: InterruptionReason,
        checkpoint: SessionCheckpoint,
        masbuqOffset: Int = 0,
        taraweehSetIndex: Int = 0,
        taraweehPriorCompletedRakats: Int = 0,
    ) = synchronized(lock) {
        WearCheckpointStore.save(
            checkpoint = checkpoint,
            masbuqOffset = masbuqOffset,
            taraweehSetIndex = taraweehSetIndex,
            taraweehPriorCompletedRakats = taraweehPriorCompletedRakats,
        )
        state = state.copy(
            backStack = listOf(WearRoute.W7_INTERRUPTION),
            interruption = InterruptionModalState(
                reason = reason,
                checkpoint = checkpoint,
                masbuqOffset = masbuqOffset,
                taraweehSetIndex = taraweehSetIndex,
                taraweehPriorCompletedRakats = taraweehPriorCompletedRakats,
            ),
        )
    }

    /**
     * Resumes from W7 directly back to `[W3_ACTIVE]`, preserving `cp.targetRakats` (Witr 1/3, Taraweeh 2/4, Custom).
     */
    fun onResumeFromW7(): InterruptionModalState? = synchronized(lock) {
        val modal = state.interruption ?: return null
        val cp = modal.checkpoint
        val prayer = Prayers.all.firstOrNull { it.id == cp.prayerId }
            ?.copy(rakats = cp.targetRakats.coerceIn(1, 20))
            ?: Prayer(cp.prayerId, cp.prayerName, cp.targetRakats.coerceIn(1, 20))
        state = state.copy(
            backStack = listOf(WearRoute.W3_ACTIVE),
            pendingSelection = PrayerSelection(
                prayer = prayer,
                masbuqOffset = modal.masbuqOffset,
                isTaraweeh = cp.prayerId == "taraweeh",
                taraweehSetSize = cp.targetRakats.coerceIn(2, 4),
                taraweehSetIndex = modal.taraweehSetIndex.coerceAtLeast(1),
            ),
            interruption = null,
        )
        modal
    }

    /**
     * Transitions from W7 Interruption Modal to W4 Review for the recovered/paused session.
     */
    fun onReviewFromW7() = synchronized(lock) {
        val modal = state.interruption ?: return
        val cp = modal.checkpoint
        val prayer = Prayers.all.firstOrNull { it.id == cp.prayerId }
            ?.copy(rakats = cp.targetRakats.coerceIn(1, 20))
            ?: Prayer(cp.prayerId, cp.prayerName, cp.targetRakats.coerceIn(1, 20))
        val draft = ReviewDraft(
            sessionId = cp.sessionId,
            prayer = prayer,
            rawCompletedRakats = cp.completedRakats,
            adjustedCompletedRakats = cp.completedRakats,
            targetRakats = cp.targetRakats,
            confidence = CounterConfidence.UNCERTAIN,
            missedRukuCount = cp.rakatsWithoutRuku,
            missedSujoodWarnings = 0,
            isTaraweeh = cp.prayerId == "taraweeh",
            taraweehSetIndex = modal.taraweehSetIndex,
            taraweehPriorCompletedRakats = modal.taraweehPriorCompletedRakats,
            masbuqOffset = modal.masbuqOffset,
        )
        state = state.copy(
            backStack = listOf(WearRoute.W4_REVIEW),
            reviewDraft = draft,
            interruption = null,
        )
    }

    /**
     * Discards a recovered/interrupted session from W7 and returns to W1.
     */
    fun onDiscardFromW7() = synchronized(lock) {
        WearCheckpointStore.clear()
        state = state.copy(
            backStack = listOf(WearRoute.W1_PICKER),
            interruption = null,
            reviewDraft = null,
        )
    }

    /**
     * Applies a non-destructive `[ - ]` or `[ + ]` tap on W4 Review, creating a [CorrectionEvent].
     */
    fun adjustReviewRakats(
        delta: Int,
        nowMs: Long = System.currentTimeMillis(),
        eventId: String = UUID.randomUUID().toString(),
    ): ReviewDraft? = synchronized(lock) {
        val current = state.reviewDraft ?: return null
        val updated = current.applyAdjustment(delta = delta, nowMs = nowMs, eventId = eventId)
        state = state.copy(reviewDraft = updated)
        updated
    }

    fun setReviewAccuracy(feedback: AccuracyFeedback) = synchronized(lock) {
        val current = state.reviewDraft ?: return
        state = state.copy(reviewDraft = current.markAccuracy(feedback))
    }

    /**
     * Saves the reviewed prayer + audit metadata + non-destructive [CorrectionEvent]s locally,
     * clears active checkpoint, and transitions to W5 Saved Confirmation.
     */
    fun saveReview(
        nowMs: Long = System.currentTimeMillis(),
        language: WearLanguage = WearSettingsStore.load().language,
    ): ReviewDraft? = synchronized(lock) {
        val draft = state.reviewDraft ?: return null
        if (draft.adjustedCompletedRakats > 0) {
            val label = if (draft.isTaraweeh && draft.taraweehSetIndex > 0) {
                "${draft.prayer.name} #${draft.taraweehSetIndex}"
            } else {
                draft.prayer.name
            }
            PrayerHistoryRepository.upsertSession(
                sessionId = draft.sessionId,
                prayerName = label,
                completedRakats = draft.adjustedCompletedRakats,
                targetRakats = draft.targetRakats,
                missedRukuCount = draft.missedRukuCount,
                timestampMillis = nowMs,
            )
            SessionAuditRepository.upsertAudit(
                SessionAuditMetadata(
                    sessionId = draft.sessionId,
                    captureSourceKey = CaptureSource.WATCH_WRIST.storageKey,
                    rawCompletedRakats = draft.rawCompletedRakats,
                    confidenceKey = draft.confidence.name,
                    correctionEvents = draft.correctionEvents,
                    masbuqOffset = draft.masbuqOffset,
                    taraweehSetNumber = if (draft.isTaraweeh) draft.taraweehSetIndex else 0,
                    taraweehCumulativeRakats = if (draft.isTaraweeh) draft.taraweehCumulativeRakats else 0,
                ),
            )
        }
        WearCorrectionStore.appendAll(draft.correctionEvents)
        WearCheckpointStore.clear()
        val strings = WearLocalization.forLanguage(language)
        val localizedPrayer = strings.prayerName(draft.prayer.id, draft.prayer.name)
        val countToken = strings.ltrToken("${draft.adjustedCompletedRakats}/${draft.targetRakats}")
        val summary = if (draft.isTaraweeh) {
            val setLabel = if (draft.taraweehSetIndex > 0) {
                " ${strings.ltrToken("#${draft.taraweehSetIndex}")}"
            } else {
                ""
            }
            val totalToken = strings.ltrToken("${draft.taraweehCumulativeRakats}")
            "$localizedPrayer$setLabel $countToken (${strings.taraweehTotalPrefix}: $totalToken)"
        } else {
            "$localizedPrayer $countToken"
        }
        state = state.copy(
            backStack = listOf(WearRoute.W5_SAVED),
            reviewDraft = null,
            interruption = null,
            lastSavedSummary = summary,
        )
        draft
    }

    /**
     * Discards the current W4 review session and returns to W1.
     */
    fun discardReview() = synchronized(lock) {
        WearCheckpointStore.clear()
        state = state.copy(
            backStack = listOf(WearRoute.W1_PICKER),
            reviewDraft = null,
            interruption = null,
        )
    }

    /**
     * Called automatically after `< 1.2s` checkmark display on W5 Saved Confirmation.
     */
    fun onSavedAutoReturn() = synchronized(lock) {
        state = state.copy(
            backStack = listOf(WearRoute.W1_PICKER),
            reviewDraft = null,
            interruption = null,
        )
    }

    fun onCalibrationComplete() = synchronized(lock) {
        state = state.copy(backStack = listOf(WearRoute.W1_PICKER))
    }

    /**
     * Cleanly resets navigation back to W1 Picker (e.g., when service destroys without review draft
     * or user wipes local watch data).
     */
    fun resetToPicker() = synchronized(lock) {
        state = state.copy(
            backStack = listOf(WearRoute.W1_PICKER),
            pendingSelection = null,
            reviewDraft = null,
            interruption = null,
        )
    }
}
