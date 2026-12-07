package com.namazcounter.wear.ui

import android.graphics.Rect
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import androidx.wear.compose.material.SwipeToDismissBox
import com.namazcounter.wear.session.AccuracyFeedback
import com.namazcounter.wear.session.PrayerSelection
import com.namazcounter.wear.session.WearCalibrationRecord
import com.namazcounter.wear.session.WearRoute
import com.namazcounter.wear.session.WearSessionUiState

/**
 * Root Wear OS Composable routing all 8 standalone screens (W1–W8) on pure `#000000` OLED canvas:
 * - Enforces hardware Back lock and disables Swipe-to-Dismiss while on W3 Active Prayer.
 * - Applies 4-language (EN / AR-RTL / HI / UR-RTL) locale & RTL LayoutDirection via [ProvideWearLocale].
 */
@Composable
fun WearAppRoot(
    state: WearSessionUiState,
    onSelectPrayer: (PrayerSelection) -> Unit,
    onConfirmStartFromW2: () -> Unit,
    onStopPrayer: () -> Unit,
    onTaraweehNextSet: () -> Unit,
    onCycleMasbuq: () -> Unit,
    onCycleWitr: () -> Unit,
    onCycleTaraweeh: () -> Unit,
    onAdjustCustomRakats: (Int) -> Unit,
    onOpenCalibration: () -> Unit,
    onOpenSettings: () -> Unit,
    onBackOrSwipeDismiss: () -> Unit,
    onSaveCalibration: (WearCalibrationRecord) -> Unit,
    onResumeFromW7: () -> Unit,
    onReviewFromW7: () -> Unit,
    onDiscardFromW7: () -> Unit,
    onAdjustReviewRakats: (Int) -> Unit,
    onSetReviewAccuracy: (AccuracyFeedback) -> Unit,
    onSaveReview: () -> Unit,
    onDiscardReview: () -> Unit,
    onSavedAutoReturn: () -> Unit,
    onCycleHapticMode: () -> Unit,
    onToggleQuickStart: (Boolean) -> Unit,
    onToggleMissedSujoodWarning: (Boolean) -> Unit,
    onCycleLanguage: () -> Unit,
    onToggleWrist: () -> Unit,
    onToggleCrown: () -> Unit,
    onCycleHandStyle: () -> Unit,
    onToggleDebugRecorder: (Boolean) -> Unit,
    onDeleteAllWatchData: () -> Unit,
    needsNotificationPermission: Boolean = false,
    onRequestNotificationPermission: () -> Unit = {},
) {
    val route = state.nav.currentRoute
    val isRouteBackLocked = state.nav.isBackLocked
    val hostView = LocalView.current

    // Intercept system Back button: strictly locked on W3/W4/W7, pops stack on W2/W5/W6/W8, allows clean exit on W1
    BackHandler(enabled = isRouteBackLocked || route != WearRoute.W1_PICKER) {
        if (!isRouteBackLocked) {
            onBackOrSwipeDismiss()
        }
    }

    // Scope Wear swipe-to-dismiss exclusion strictly to locked routes (W3 Active Prayer, W4 Review,
    // W7 Interruption) while keeping native Wear swipe-to-dismiss exit enabled on W1 Picker.
    DisposableEffect(hostView, isRouteBackLocked) {
        fun applyGestureExclusion() {
            val rects = if (isRouteBackLocked && hostView.width > 0 && hostView.height > 0) {
                listOf(Rect(0, 0, hostView.width, hostView.height))
            } else {
                emptyList()
            }
            ViewCompat.setSystemGestureExclusionRects(hostView, rects)
        }
        applyGestureExclusion()
        val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            applyGestureExclusion()
        }
        hostView.addOnLayoutChangeListener(layoutListener)
        onDispose {
            hostView.removeOnLayoutChangeListener(layoutListener)
            ViewCompat.setSystemGestureExclusionRects(hostView, emptyList())
        }
    }

    NamazWearTheme {
        ProvideWearLocale(language = state.settings.language) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(WearPalette.OledBlack)
                    .then(
                        if (isRouteBackLocked) {
                            Modifier.pointerInput(hostView, true) {
                                awaitEachGesture {
                                    awaitFirstDown(
                                        requireUnconsumed = false,
                                        pass = PointerEventPass.Initial,
                                    )
                                    hostView.parent?.requestDisallowInterceptTouchEvent(true)
                                }
                            }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                val canSwipeBack = !isRouteBackLocked && (
                    route == WearRoute.W2_PRECHECK ||
                        route == WearRoute.W6_CALIBRATION ||
                        route == WearRoute.W8_SETTINGS
                    )

                @Composable
                fun CurrentRouteContent() {
                    when (route) {
                        WearRoute.W1_PICKER -> WearPrayerPickerScreen(
                            state = state,
                            onSelectPrayer = onSelectPrayer,
                            onCycleMasbuq = onCycleMasbuq,
                            onCycleWitr = onCycleWitr,
                            onCycleTaraweeh = onCycleTaraweeh,
                            onAdjustCustomRakats = onAdjustCustomRakats,
                            onOpenCalibration = onOpenCalibration,
                            onOpenSettings = onOpenSettings,
                            needsNotificationPermission = needsNotificationPermission,
                            onRequestNotificationPermission = onRequestNotificationPermission,
                        )

                        WearRoute.W2_PRECHECK -> {
                            val selection = state.nav.pendingSelection
                            if (selection != null) {
                                WearPreCheckScreen(
                                    state = state,
                                    selection = selection,
                                    onConfirmStart = onConfirmStartFromW2,
                                    onOpenCalibration = onOpenCalibration,
                                    needsNotificationPermission = needsNotificationPermission,
                                    onRequestNotificationPermission = onRequestNotificationPermission,
                                )
                            } else {
                                WearPrayerPickerScreen(
                                    state = state,
                                    onSelectPrayer = onSelectPrayer,
                                    onCycleMasbuq = onCycleMasbuq,
                                    onCycleWitr = onCycleWitr,
                                    onCycleTaraweeh = onCycleTaraweeh,
                                    onAdjustCustomRakats = onAdjustCustomRakats,
                                    onOpenCalibration = onOpenCalibration,
                                    onOpenSettings = onOpenSettings,
                                    needsNotificationPermission = needsNotificationPermission,
                                    onRequestNotificationPermission = onRequestNotificationPermission,
                                )
                            }
                        }

                        WearRoute.W3_ACTIVE -> WearActivePrayerScreen(
                            state = state,
                            onStopPrayer = onStopPrayer,
                            onTaraweehNextSet = onTaraweehNextSet,
                        )

                        WearRoute.W4_REVIEW -> {
                            val draft = state.nav.reviewDraft
                            if (draft != null) {
                                WearReviewScreen(
                                    draft = draft,
                                    onAdjustRakats = onAdjustReviewRakats,
                                    onSetAccuracy = onSetReviewAccuracy,
                                    onSave = onSaveReview,
                                    onDiscard = onDiscardReview,
                                )
                            } else {
                                WearPrayerPickerScreen(
                                    state = state,
                                    onSelectPrayer = onSelectPrayer,
                                    onCycleMasbuq = onCycleMasbuq,
                                    onCycleWitr = onCycleWitr,
                                    onCycleTaraweeh = onCycleTaraweeh,
                                    onAdjustCustomRakats = onAdjustCustomRakats,
                                    onOpenCalibration = onOpenCalibration,
                                    onOpenSettings = onOpenSettings,
                                    needsNotificationPermission = needsNotificationPermission,
                                    onRequestNotificationPermission = onRequestNotificationPermission,
                                )
                            }
                        }

                        WearRoute.W5_SAVED -> WearSavedConfirmationScreen(
                            summary = state.nav.lastSavedSummary,
                            onAutoReturn = onSavedAutoReturn,
                        )

                        WearRoute.W6_CALIBRATION -> WearCalibrationScreen(
                            state = state,
                            onSaveCalibration = onSaveCalibration,
                            onCancel = onBackOrSwipeDismiss,
                        )

                        WearRoute.W7_INTERRUPTION -> {
                            val modal = state.nav.interruption
                            if (modal != null) {
                                WearInterruptionModalScreen(
                                    modal = modal,
                                    onResume = onResumeFromW7,
                                    onReview = onReviewFromW7,
                                    onDiscard = onDiscardFromW7,
                                )
                            } else {
                                WearPrayerPickerScreen(
                                    state = state,
                                    onSelectPrayer = onSelectPrayer,
                                    onCycleMasbuq = onCycleMasbuq,
                                    onCycleWitr = onCycleWitr,
                                    onCycleTaraweeh = onCycleTaraweeh,
                                    onAdjustCustomRakats = onAdjustCustomRakats,
                                    onOpenCalibration = onOpenCalibration,
                                    onOpenSettings = onOpenSettings,
                                    needsNotificationPermission = needsNotificationPermission,
                                    onRequestNotificationPermission = onRequestNotificationPermission,
                                )
                            }
                        }

                        WearRoute.W8_SETTINGS -> WearSettingsScreen(
                            state = state,
                            onCycleHapticMode = onCycleHapticMode,
                            onToggleQuickStart = onToggleQuickStart,
                            onToggleMissedSujoodWarning = onToggleMissedSujoodWarning,
                            onCycleLanguage = onCycleLanguage,
                            onToggleWrist = onToggleWrist,
                            onToggleCrown = onToggleCrown,
                            onCycleHandStyle = onCycleHandStyle,
                            onToggleDebugRecorder = onToggleDebugRecorder,
                            onDeleteAllWatchData = onDeleteAllWatchData,
                        )
                    }
                }

                if (canSwipeBack) {
                    val swipeState = rememberSwipeToDismissBoxState()
                    SwipeToDismissBox(
                        onDismissed = onBackOrSwipeDismiss,
                        state = swipeState,
                        hasBackground = true,
                    ) { isBackground ->
                        if (isBackground) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(WearPalette.OledBlack),
                            )
                        } else {
                            CurrentRouteContent()
                        }
                    }
                } else {
                    // W3 Active Prayer (and W1/W4/W5/W7): zero SwipeToDismissBox wrapper — swipe-to-dismiss physically disabled
                    CurrentRouteContent()
                }
            }
        }
    }
}
