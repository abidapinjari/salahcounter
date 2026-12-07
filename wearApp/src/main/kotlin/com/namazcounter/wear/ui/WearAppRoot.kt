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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.compose.runtime.key
import androidx.wear.compose.foundation.BasicSwipeToDismissBox
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import com.namazcounter.wear.session.AccuracyFeedback
import com.namazcounter.wear.session.PrayerSelection
import com.namazcounter.wear.session.WearCalibrationRecord
import com.namazcounter.wear.session.WearRoute
import com.namazcounter.wear.session.WearSessionUiState

/**
 * Pure Wear OS swipe-to-dismiss routing policy:
 * - On W1 Picker, allow native Android Activity swipe-to-dismiss to exit the app cleanly.
 * - On all non-root routes (W2–W8), block native Android Window swipe-to-dismiss so it never
 *   races with Compose [SwipeToDismissBox] (W2/W5/W6/W8) or bypasses back-locked routes (W3/W4/W7).
 */
internal fun shouldBlockNativeWindowSwipe(route: WearRoute): Boolean =
    route != WearRoute.W1_PICKER

/**
 * Pure policy for Compose-handled in-app swipe-to-dismiss:
 * - Enabled on W2 Pre-Check, W5 Saved, W6 Calibration (setup/error only), and W8 Settings.
 * - Disabled on W1 Picker (native exit), W3 Active Prayer, W4 Review, W7 Interruption, and W6 during
 *   active live IMU holds or the 2-Rakaah guided check.
 */
internal fun canComposeSwipeBack(
    route: WearRoute,
    isBackLocked: Boolean,
    isCalibrationHoldActive: Boolean = false,
): Boolean {
    if (isBackLocked) return false
    if (route == WearRoute.W6_CALIBRATION && isCalibrationHoldActive) return false
    return usesComposeSwipeContainer(route)
}

/**
 * Pure structural policy: determines whether a route is hosted inside a persistent
 * [BasicSwipeToDismissBox] container. Depends STRICTLY on [route] (never on transient hold flags
 * like `isCalibrationHoldActive`) so toggling `userSwipeEnabled` NEVER switches Compose call sites
 * or tears down [WearCalibrationScreen] state/sensors mid-calibration.
 */
internal fun usesComposeSwipeContainer(route: WearRoute): Boolean =
    route == WearRoute.W2_PRECHECK ||
        route == WearRoute.W5_SAVED ||
        route == WearRoute.W6_CALIBRATION ||
        route == WearRoute.W8_SETTINGS

/**
 * Root Wear OS Composable routing all 8 standalone screens (W1–W8) on pure `#000000` OLED canvas:
 * - Enforces hardware Back lock and disables Swipe-to-Dismiss while on W3 Active Prayer, W4 Review,
 *   W7 Interruption, and active W6 calibration holds.
 * - Prevents Android Window swipe-to-dismiss from racing with Compose [SwipeToDismissBox] on W2/W5/W6/W8.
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
    var isCalibrationHoldActive by remember(route) { mutableStateOf(false) }
    val blockNativeActivitySwipe = shouldBlockNativeWindowSwipe(route)
    val canSwipeBack = canComposeSwipeBack(
        route = route,
        isBackLocked = isRouteBackLocked,
        isCalibrationHoldActive = isCalibrationHoldActive,
    )

    // Intercept system Back button: strictly locked on W3/W4/W7, pops stack on W2/W5/W6/W8, allows clean exit on W1
    BackHandler(enabled = isRouteBackLocked || route != WearRoute.W1_PICKER) {
        if (!isRouteBackLocked) {
            onBackOrSwipeDismiss()
        }
    }

    // Block native Wear Window swipe-to-dismiss on all non-root routes (W2–W8) so Android's
    // SwipeDismissLayout never races with Compose SwipeToDismissBox (W2/W5/W6/W8) or bypasses
    // locked prayer/review/interruption screens (W3/W4/W7), while keeping native exit on W1 Picker.
    DisposableEffect(hostView, blockNativeActivitySwipe) {
        fun applyGestureExclusion() {
            val rects = if (blockNativeActivitySwipe && hostView.width > 0 && hostView.height > 0) {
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
                        if (blockNativeActivitySwipe) {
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
                            onCalibrationActiveChanged = { isCalibrationHoldActive = it },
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

                if (usesComposeSwipeContainer(route)) {
                    key(route) {
                        val swipeState = rememberSwipeToDismissBoxState()
                        BasicSwipeToDismissBox(
                            onDismissed = if (route == WearRoute.W5_SAVED) onSavedAutoReturn else onBackOrSwipeDismiss,
                            state = swipeState,
                            userSwipeEnabled = canSwipeBack,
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
                    }
                } else {
                    // W1 (native exit) and W3/W4/W7 (locked): zero Compose swipe container
                    CurrentRouteContent()
                }
            }
        }
    }
}
