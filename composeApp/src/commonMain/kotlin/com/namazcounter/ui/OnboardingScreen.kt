package com.namazcounter.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.platform.AppPreferences
import com.namazcounter.platform.PhoneWatchSyncBridge
import kotlinx.coroutines.launch

/**
 * Onboarding experience version & preference keys.
 * Presents 8 focused, single-purpose swipeable slides:
 * 1. Precision Rakat Tracking
 * 2. Posture & Sequence Verification
 * 3. Corner Camera Vision (1.5m Auto-Zoom)
 * 4. Pocket Mode (Screen Locked)
 * 5. Prayer Mat Mode (Flat on Mussalla)
 * 6. Wear OS Watch Mode (Wrist IMU & Offline Sync)
 * 7. 100% On-Device Privacy & Disclaimer
 * 8. Quick Setup (Primary Device & Optional Camera Access)
 */
const val ONBOARDING_VERSION: Int = 2
const val PREF_ONBOARDING_V2_DONE: String = "has_completed_onboarding_v2"
internal const val PREF_PRIMARY_WATCH_SELECTED: String = "picker_watch_selected"
internal const val ONBOARDING_FINISH_FORCES_CAMERA_PROMPT: Boolean = false

internal const val ONBOARDING_V2_PAGE_COUNT: Int = 8

internal fun persistOnboardingPrimaryDevice(preferWatch: Boolean) {
    AppPreferences.setBoolean(PREF_PRIMARY_WATCH_SELECTED, preferWatch)
}

internal fun isOnboardingPrimaryWatchSelected(): Boolean =
    AppPreferences.getBoolean(PREF_PRIMARY_WATCH_SELECTED, false)

internal fun resolveOnboardingPrimaryDeviceSelection(
    requestedWatch: Boolean,
    isWatchSupported: Boolean,
): Boolean = requestedWatch && isWatchSupported

internal fun resolveOnboardingPrimaryAction(
    currentPage: Int,
    pageCount: Int = ONBOARDING_V2_PAGE_COUNT,
    onNextPage: (Int) -> Unit,
    onFinish: () -> Unit,
) {
    if (currentPage >= pageCount - 1) {
        onFinish()
    } else {
        onNextPage(currentPage + 1)
    }
}

@Composable
fun OnboardingScreen(onFinish: () -> Unit) {
    OnboardingV2Screen(onFinish = onFinish)
}

@Composable
fun OnboardingV2Screen(onFinish: () -> Unit) {
    val strings = LocalAppStrings.current
    val pagerState = rememberPagerState(pageCount = { ONBOARDING_V2_PAGE_COUNT })
    val scope = rememberCoroutineScope()
    val cameraPermission = rememberCameraPermissionState()

    val navigateToPage: (Int) -> Unit = { targetPage ->
        val clamped = targetPage.coerceIn(0, ONBOARDING_V2_PAGE_COUNT - 1)
        scope.launch {
            pagerState.animateScrollToPage(
                page = clamped,
                animationSpec = tween(
                    durationMillis = AppTheme.MotionSlowMs,
                    easing = AppTheme.SubtleEaseInOut
                )
            )
        }
    }

    // Hardware/gesture back steps back cleanly through slides instead of exiting mid-flow
    BackHandler(enabled = pagerState.currentPage > 0) {
        navigateToPage(pagerState.currentPage - 1)
    }

    val foldInfo = rememberDeviceFoldInfo()

    NeoTactileBackground {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
            contentAlignment = Alignment.Center
        ) {
            val layoutSpec = computeAdaptiveLayoutSpec(maxWidth, maxHeight, foldInfo)
            val isCompactHeight = layoutSpec.isCompactHeight
            val containerMaxWidth = if (layoutSpec.isDualPane || layoutSpec.isTabletopSplit) {
                layoutSpec.contentMaxWidthDp.dp
            } else {
                520.dp
            }

            @Composable
            fun BottomDockContainer() {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp),
                    contentAlignment = Alignment.Center
                ) {
                    OnboardingV2BottomDock(
                        currentPage = pagerState.currentPage,
                        pageCount = ONBOARDING_V2_PAGE_COUNT,
                        backLabel = strings.backButton,
                        skipLabel = strings.skip,
                        primaryLabel = if (pagerState.currentPage == ONBOARDING_V2_PAGE_COUNT - 1) {
                            strings.startPraying
                        } else {
                            strings.continueButton
                        },
                        isLastPage = pagerState.currentPage == ONBOARDING_V2_PAGE_COUNT - 1,
                        isCompactHeight = isCompactHeight || layoutSpec.isTabletopSplit,
                        onBack = { navigateToPage(pagerState.currentPage - 1) },
                        onSkip = onFinish,
                        onPrimaryClick = {
                            resolveOnboardingPrimaryAction(
                                currentPage = pagerState.currentPage,
                                pageCount = ONBOARDING_V2_PAGE_COUNT,
                                onNextPage = navigateToPage,
                                onFinish = onFinish
                            )
                        }
                    )
                }
            }

            val tabletopBottomDock: (@Composable () -> Unit)? = if (layoutSpec.isTabletopSplit) {
                { BottomDockContainer() }
            } else {
                null
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = containerMaxWidth)
                    .padding(horizontal = if (isCompactHeight) 16.dp else layoutSpec.horizontalPaddingDp.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (!layoutSpec.isTabletopSplit) {
                    Spacer(Modifier.height(if (isCompactHeight) 4.dp else 16.dp))
                }

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("onboarding_v2_pager")
                ) { page ->
                    when (page) {
                        0 -> OnboardingV2PrecisionSlide(layoutSpec, tabletopBottomDock)
                        1 -> OnboardingV2PostureSlide(layoutSpec, tabletopBottomDock)
                        2 -> OnboardingV2CameraSlide(layoutSpec, tabletopBottomDock)
                        3 -> OnboardingV2PocketSlide(layoutSpec, tabletopBottomDock)
                        4 -> OnboardingV2MatSlide(layoutSpec, tabletopBottomDock)
                        5 -> OnboardingV2WatchSlide(layoutSpec, tabletopBottomDock)
                        6 -> OnboardingV2PrivacySlide(layoutSpec, tabletopBottomDock)
                        7 -> OnboardingV2SetupSlide(
                            cameraPermission = cameraPermission,
                            layoutSpec = layoutSpec,
                            tabletopBottomDock = tabletopBottomDock,
                        )
                    }
                }

                // Refined Bottom Navigation Dock (in Tabletop mode it lives inside the lower hinge pane)
                if (!layoutSpec.isTabletopSplit) {
                    BottomDockContainer()
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Slide 1: Precision Rakat Tracking (Calm Doubt Resolution)
// -----------------------------------------------------------------------------
@Composable
private fun OnboardingV2PrecisionSlide(
    layoutSpec: AdaptiveLayoutSpec,
    tabletopBottomDock: (@Composable () -> Unit)?,
) {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }

    OnboardingV2SlideScaffold(
        layoutSpec = layoutSpec,
        tabletopBottomDock = tabletopBottomDock,
        eyebrow = strings.onboardingEyebrowTrack,
        title = strings.slide1Title,
        description = strings.slide1Desc,
        viewport = {
            AnimatedRakatExplainer(
                modifier = Modifier.fillMaxWidth(),
                focusedStage = focusedStage,
            )
        },
        controls = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
            ) {
                OnboardingFocusChip(
                    text = strings.slide1Tag1,
                    isSelected = focusedStage == 0,
                    testTag = "slide1_preview_chip_0",
                    onClick = { focusedStage = if (focusedStage == 0) null else 0 },
                    modifier = Modifier.weight(1f)
                )
                OnboardingFocusChip(
                    text = strings.slide1Tag2,
                    isSelected = focusedStage == 1,
                    testTag = "slide1_preview_chip_1",
                    onClick = { focusedStage = if (focusedStage == 1) null else 1 },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    )
}

// -----------------------------------------------------------------------------
// Slide 2: Posture Verification (Ruku & Sajda Sequence)
// -----------------------------------------------------------------------------
@Composable
private fun OnboardingV2PostureSlide(
    layoutSpec: AdaptiveLayoutSpec,
    tabletopBottomDock: (@Composable () -> Unit)?,
) {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }

    OnboardingV2SlideScaffold(
        layoutSpec = layoutSpec,
        tabletopBottomDock = tabletopBottomDock,
        eyebrow = strings.onboardingEyebrowPosture,
        title = strings.slide2Title,
        description = strings.slide2Desc,
        viewport = {
            AnimatedPostureExplainer(
                modifier = Modifier.fillMaxWidth(),
                focusedStage = focusedStage,
            )
        },
        controls = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
            ) {
                OnboardingFocusChip(
                    text = strings.slide2Tag1,
                    isSelected = focusedStage == 0,
                    testTag = "slide2_preview_chip_0",
                    onClick = { focusedStage = if (focusedStage == 0) null else 0 },
                    modifier = Modifier.weight(1f)
                )
                OnboardingFocusChip(
                    text = strings.slide2Tag2,
                    isSelected = focusedStage == 1,
                    testTag = "slide2_preview_chip_1",
                    onClick = { focusedStage = if (focusedStage == 1) null else 1 },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    )
}

// -----------------------------------------------------------------------------
// Slide 3: Corner Camera & 1.5m Auto-Zoom Framing
// -----------------------------------------------------------------------------
@Composable
private fun OnboardingV2CameraSlide(
    layoutSpec: AdaptiveLayoutSpec,
    tabletopBottomDock: (@Composable () -> Unit)?,
) {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }

    OnboardingV2SlideScaffold(
        layoutSpec = layoutSpec,
        tabletopBottomDock = tabletopBottomDock,
        eyebrow = strings.onboardingModeCamera,
        title = strings.slide3Title,
        description = strings.slide3Desc,
        viewport = {
            AnimatedAutoZoomExplainer(
                modifier = Modifier.fillMaxWidth(),
                focusedStage = focusedStage,
            )
        },
        controls = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
            ) {
                OnboardingFocusChip(
                    text = strings.slide3Tag1,
                    isSelected = focusedStage == 0,
                    testTag = "slide3_preview_chip_0",
                    onClick = { focusedStage = if (focusedStage == 0) null else 0 },
                    modifier = Modifier.weight(1f)
                )
                OnboardingFocusChip(
                    text = strings.slide3Tag2,
                    isSelected = focusedStage == 1,
                    testTag = "slide3_preview_chip_1",
                    onClick = { focusedStage = if (focusedStage == 1) null else 1 },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    )
}

// -----------------------------------------------------------------------------
// Slide 4: Pocket / Trouser Mode (Screen Locked, Multi-Sensor Fusion)
// -----------------------------------------------------------------------------
@Composable
private fun OnboardingV2PocketSlide(
    layoutSpec: AdaptiveLayoutSpec,
    tabletopBottomDock: (@Composable () -> Unit)?,
) {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }

    OnboardingV2SlideScaffold(
        layoutSpec = layoutSpec,
        tabletopBottomDock = tabletopBottomDock,
        eyebrow = strings.onboardingModePocket,
        title = strings.onboardingPocketTitle,
        description = strings.onboardingPocketDesc,
        viewport = {
            AnimatedPocketExplainer(
                modifier = Modifier.fillMaxWidth(),
                focusedStage = focusedStage,
            )
        },
        controls = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
            ) {
                OnboardingFocusChip(
                    text = strings.onboardingPocketTag1,
                    isSelected = focusedStage == 0,
                    testTag = "slide4_pocket_preview_chip_0",
                    onClick = { focusedStage = if (focusedStage == 0) null else 0 },
                    modifier = Modifier.weight(1f)
                )
                OnboardingFocusChip(
                    text = strings.onboardingPocketTag2,
                    isSelected = focusedStage == 1,
                    testTag = "slide4_pocket_preview_chip_1",
                    onClick = { focusedStage = if (focusedStage == 1) null else 1 },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    )
}

// -----------------------------------------------------------------------------
// Slide 5: Prayer Mat Mode (Flat on Mussalla, Zero Camera)
// -----------------------------------------------------------------------------
@Composable
private fun OnboardingV2MatSlide(
    layoutSpec: AdaptiveLayoutSpec,
    tabletopBottomDock: (@Composable () -> Unit)?,
) {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }

    OnboardingV2SlideScaffold(
        layoutSpec = layoutSpec,
        tabletopBottomDock = tabletopBottomDock,
        eyebrow = strings.onboardingModeMat,
        title = strings.onboardingMatTitle,
        description = strings.onboardingMatDesc,
        viewport = {
            AnimatedPrayerMatExplainer(
                modifier = Modifier.fillMaxWidth(),
                focusedStage = focusedStage,
            )
        },
        controls = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
            ) {
                OnboardingFocusChip(
                    text = strings.onboardingMatTag1,
                    isSelected = focusedStage == 0,
                    testTag = "slide5_mat_preview_chip_0",
                    onClick = { focusedStage = if (focusedStage == 0) null else 0 },
                    modifier = Modifier.weight(1f)
                )
                OnboardingFocusChip(
                    text = strings.onboardingMatTag2,
                    isSelected = focusedStage == 1,
                    testTag = "slide5_mat_preview_chip_1",
                    onClick = { focusedStage = if (focusedStage == 1) null else 1 },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    )
}

// -----------------------------------------------------------------------------
// Slide 6 (NEW): Wear OS Watch Mode (Wrist IMU Calibration & Offline Sync)
// -----------------------------------------------------------------------------
@Composable
private fun OnboardingV2WatchSlide(
    layoutSpec: AdaptiveLayoutSpec,
    tabletopBottomDock: (@Composable () -> Unit)?,
) {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }

    OnboardingV2SlideScaffold(
        layoutSpec = layoutSpec,
        tabletopBottomDock = tabletopBottomDock,
        eyebrow = strings.onboardingModeWatch,
        title = strings.onboardingWatchTitle,
        description = strings.onboardingWatchDesc,
        viewport = {
            AnimatedWatchExplainer(
                modifier = Modifier.fillMaxWidth(),
                focusedStage = focusedStage,
            )
        },
        controls = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
            ) {
                OnboardingFocusChip(
                    text = strings.onboardingWatchTag1,
                    isSelected = focusedStage == 0,
                    testTag = "slide6_watch_preview_chip_0",
                    onClick = { focusedStage = if (focusedStage == 0) null else 0 },
                    modifier = Modifier.weight(1f)
                )
                OnboardingFocusChip(
                    text = strings.onboardingWatchTag2,
                    isSelected = focusedStage == 1,
                    testTag = "slide6_watch_preview_chip_1",
                    onClick = { focusedStage = if (focusedStage == 1) null else 1 },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    )
}

// -----------------------------------------------------------------------------
// Slide 7: 100% On-Device Privacy & Calm Counting Disclaimer
// -----------------------------------------------------------------------------
@Composable
private fun OnboardingV2PrivacySlide(
    layoutSpec: AdaptiveLayoutSpec,
    tabletopBottomDock: (@Composable () -> Unit)?,
) {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }

    OnboardingV2SlideScaffold(
        layoutSpec = layoutSpec,
        tabletopBottomDock = tabletopBottomDock,
        eyebrow = strings.onboardingEyebrowPrivacy,
        title = strings.onboardingPrivacyTitle,
        description = strings.onboardingPrivacyDesc,
        viewport = {
            AnimatedPrivacyExplainer(
                modifier = Modifier.fillMaxWidth(),
                focusedStage = focusedStage,
            )
        },
        controls = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
                ) {
                    OnboardingFocusChip(
                        text = strings.slide4Tag1,
                        isSelected = focusedStage == 0,
                        testTag = "slide7_privacy_preview_chip_0",
                        onClick = { focusedStage = if (focusedStage == 0) null else 0 },
                        modifier = Modifier.weight(1f)
                    )
                    OnboardingFocusChip(
                        text = strings.slide4Tag2,
                        isSelected = focusedStage == 1,
                        testTag = "slide7_privacy_preview_chip_1",
                        onClick = { focusedStage = if (focusedStage == 1) null else 1 },
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(
                    text = strings.countingDisclaimer,
                    fontSize = 12.sp,
                    color = AppTheme.TextMuted,
                    textAlign = TextAlign.Center,
                    lineHeight = 17.sp,
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .testTag("slide7_counting_disclaimer")
                )
            }
        }
    )
}

// -----------------------------------------------------------------------------
// Slide 8 (NEW): Dedicated Quick Setup (Primary Device & Optional Camera Access)
// -----------------------------------------------------------------------------
@Composable
private fun OnboardingV2SetupSlide(
    cameraPermission: CameraPermissionState,
    layoutSpec: AdaptiveLayoutSpec,
    tabletopBottomDock: (@Composable () -> Unit)?,
) {
    val strings = LocalAppStrings.current
    val scrollState = rememberScrollState()
    val watchState by PhoneWatchSyncBridge.state.collectAsState()
    var preferWatch by remember {
        mutableStateOf(
            resolveOnboardingPrimaryDeviceSelection(
                requestedWatch = isOnboardingPrimaryWatchSelected(),
                isWatchSupported = watchState.isSupported,
            )
        )
    }
    LaunchedEffect(watchState.isSupported) {
        if (watchState.isSupported) {
            PhoneWatchSyncBridge.refreshConnection()
        } else if (preferWatch) {
            preferWatch = false
            persistOnboardingPrimaryDevice(false)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .testTag("onboarding_v2_setup_slide"),
        contentAlignment = Alignment.Center
    ) {
        val isCompact = maxHeight < 440.dp || layoutSpec.isTabletopSplit
        val notificationPermission = rememberNotificationPermissionState()
        val showNotifCard = notificationPermission.isRequiredOnPlatform && !notificationPermission.isGranted

        @Composable
        fun PrimaryDeviceCard(modifier: Modifier = Modifier) {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(AppTheme.NeoGlassBackgroundBrush)
                    .border(1.dp, AppTheme.GlassStroke, RoundedCornerShape(22.dp))
                    .padding(if (isCompact) 14.dp else 18.dp)
                    .testTag("onboarding_v2_primary_device_card"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.onboardingPrimaryModeLabel,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextPrimary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                    WatchLiveConnectionStatusChip(
                        isSupported = watchState.isSupported,
                        isConnected = watchState.isConnected,
                        statusText = when {
                            !watchState.isSupported -> strings.watchIosPhase8
                            watchState.isConnected -> strings.watchConnectedPrefix.replace(
                                "%1",
                                watchState.connectedNodeName ?: strings.onboardingModeWatch
                            )
                            else -> strings.onboardingWatchStatusStandby
                        },
                        onRefresh = {
                            if (watchState.isSupported) {
                                PhoneWatchSyncBridge.refreshConnection()
                            }
                        },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OnboardingFocusChip(
                        text = strings.onboardingPrimaryPhone,
                        isSelected = !preferWatch || !watchState.isSupported,
                        testTag = "onboarding_v2_primary_phone",
                        onClick = {
                            preferWatch = false
                            persistOnboardingPrimaryDevice(false)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    OnboardingFocusChip(
                        text = strings.onboardingPrimaryWatch,
                        isSelected = preferWatch && watchState.isSupported,
                        enabled = watchState.isSupported,
                        testTag = "onboarding_v2_primary_watch",
                        onClick = {
                            val resolved = resolveOnboardingPrimaryDeviceSelection(
                                requestedWatch = true,
                                isWatchSupported = watchState.isSupported,
                            )
                            preferWatch = resolved
                            persistOnboardingPrimaryDevice(resolved)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                AnimatedContent(
                    targetState = Pair(watchState.isSupported, preferWatch),
                    transitionSpec = {
                        val enterSpec = tween<Float>(
                            durationMillis = AppTheme.MotionStandardMs,
                            easing = AppTheme.SubtleEaseInOut,
                        )
                        val exitSpec = tween<Float>(
                            durationMillis = AppTheme.MotionFastMs,
                            easing = AppTheme.SubtleEaseInOut,
                        )
                        (fadeIn(enterSpec) + scaleIn(initialScale = 0.96f, animationSpec = enterSpec))
                            .togetherWith(fadeOut(exitSpec) + scaleOut(targetScale = 0.98f, animationSpec = exitSpec))
                    },
                    label = "onboarding_primary_device_hint_transition",
                ) { (supported, watchPreferred) ->
                    Text(
                        text = when {
                            !supported -> strings.watchSyncIosPlanned
                            watchPreferred -> strings.onboardingPrimaryWatchHint
                            else -> strings.onboardingPrimaryPhoneHint
                        },
                        fontSize = 12.sp,
                        color = AppTheme.TextSecondary,
                        lineHeight = 17.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_v2_primary_device_hint")
                    )
                }
            }
        }

        @Composable
        fun CameraSetupCard(modifier: Modifier = Modifier) {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(AppTheme.NeoGlassBackgroundBrush)
                    .border(1.dp, AppTheme.GlassStroke, RoundedCornerShape(22.dp))
                    .padding(if (isCompact) 14.dp else 18.dp)
                    .testTag("onboarding_v2_camera_setup_card"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = strings.onboardingCameraOptionalTitle,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppTheme.TextPrimary
                )
                Text(
                    text = strings.onboardingCameraOptionalDesc,
                    fontSize = 12.sp,
                    color = AppTheme.TextSecondary,
                    lineHeight = 17.sp
                )

                AnimatedContent(
                    targetState = cameraPermission.isGranted,
                    transitionSpec = {
                        val enterSpec = tween<Float>(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)
                        val exitSpec = tween<Float>(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
                        (fadeIn(enterSpec) + scaleIn(initialScale = 0.96f, animationSpec = enterSpec))
                            .togetherWith(fadeOut(exitSpec))
                    },
                    label = "onboarding_v2_permission_transition"
                ) { granted ->
                    if (!granted) {
                        val isDenied = cameraPermission.isPermanentlyDenied
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag(
                                        if (isDenied) "onboarding_v2_open_settings_button"
                                        else "onboarding_v2_allow_camera_button"
                                    )
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        if (AppTheme.isDark) {
                                            AppTheme.SanctuaryTeal.copy(alpha = 0.14f)
                                        } else {
                                            AppTheme.SanctuaryTeal.copy(alpha = 0.10f)
                                        }
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = AppTheme.SanctuaryTeal.copy(alpha = 0.55f),
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                    .clickable(
                                        role = Role.Button,
                                        onClick = {
                                            if (isDenied) {
                                                cameraPermission.openAppSettings()
                                            } else {
                                                cameraPermission.launchPermissionRequest()
                                            }
                                        }
                                    )
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (isDenied) strings.openSettings else strings.allowCamera,
                                    color = AppTheme.SanctuaryTeal,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.3.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isDenied) {
                                Text(
                                    text = strings.cameraDeniedHint,
                                    fontSize = 11.5.sp,
                                    color = AppTheme.AccentAmber,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 16.sp,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("onboarding_v2_camera_ready_badge")
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (AppTheme.isDark) {
                                        AppTheme.AccentEmerald.copy(alpha = 0.16f)
                                    } else {
                                        AppTheme.AccentEmerald.copy(alpha = 0.12f)
                                    }
                                )
                                .border(
                                    width = 1.dp,
                                    color = AppTheme.AccentEmerald.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = strings.cameraAccessReady,
                                color = AppTheme.AccentEmerald,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        @Composable
        fun NotificationSetupCard(modifier: Modifier = Modifier) {
            if (showNotifCard) {
                val openNotifSettings = shouldOpenNotificationSettingsInsteadOfPrompt(
                    hasRequestedOnce = notificationPermission.hasRequestedOnce,
                    shouldShowRationale = notificationPermission.shouldShowRationale,
                )
                Column(
                    modifier = modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(AppTheme.NeoGlassBackgroundBrush)
                        .border(1.dp, AppTheme.GlassStroke, RoundedCornerShape(22.dp))
                        .padding(if (isCompact) 14.dp else 18.dp)
                        .testTag("onboarding_v2_notification_setup_card"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = strings.settingsNotificationsTitle,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = AppTheme.TextPrimary
                    )
                    Text(
                        text = strings.notificationPermissionHint,
                        fontSize = 12.sp,
                        color = AppTheme.TextSecondary,
                        lineHeight = 17.sp
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("onboarding_v2_allow_notifications_button")
                            .clip(RoundedCornerShape(16.dp))
                            .background(AppTheme.ElectricBlueTop.copy(alpha = if (AppTheme.isDark) 0.14f else 0.10f))
                            .border(
                                width = 1.dp,
                                color = AppTheme.ElectricBlueTop.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable(
                                role = Role.Button,
                                onClick = {
                                    if (openNotifSettings) {
                                        notificationPermission.openAppSettings()
                                    } else {
                                        notificationPermission.launchPermissionRequest()
                                    }
                                }
                            )
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (openNotifSettings) strings.openSettings else strings.notificationPermissionAllow,
                            color = AppTheme.ElectricBlueTop,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.3.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        @Composable
        fun SetupHeader() {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = strings.onboardingEyebrowSetup.uppercase(),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.6.sp,
                    color = AppTheme.SanctuaryGold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(if (isCompact) 4.dp else 8.dp))
                Text(
                    text = strings.onboardingSetupTitle,
                    fontSize = if (isCompact) 20.sp else 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AppTheme.TextPrimary,
                    textAlign = TextAlign.Center,
                    lineHeight = if (isCompact) 25.sp else 30.sp,
                    letterSpacing = (-0.4).sp,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(if (isCompact) 4.dp else 8.dp))
                Text(
                    text = strings.onboardingSetupDesc,
                    fontSize = if (isCompact) 13.sp else 14.sp,
                    color = AppTheme.TextSecondary,
                    textAlign = TextAlign.Center,
                    lineHeight = if (isCompact) 18.sp else 21.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                )
            }
        }

        if (layoutSpec.isTabletopSplit) {
            val topScrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 4.dp)
                    .testTag("onboarding_v2_setup_tabletop"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(topScrollState),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                ) {
                    SetupHeader()
                    Box(modifier = Modifier.widthIn(max = 560.dp)) {
                        PrimaryDeviceCard()
                    }
                }
                Spacer(Modifier.height(layoutSpec.hingeGapDp.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(scrollState),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                    ) {
                        Box(modifier = Modifier.widthIn(max = 560.dp)) {
                            CameraSetupCard()
                        }
                        if (showNotifCard) {
                            Box(modifier = Modifier.widthIn(max = 560.dp)) {
                                NotificationSetupCard()
                            }
                        }
                    }
                    tabletopBottomDock?.invoke()
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(vertical = if (isCompact) 4.dp else 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (isCompact) 10.dp else 16.dp)
            ) {
                SetupHeader()

                if (layoutSpec.isDualPane) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(layoutSpec.hingeGapDp.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            PrimaryDeviceCard()
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CameraSetupCard()
                            NotificationSetupCard()
                        }
                    }
                } else {
                    PrimaryDeviceCard()
                    CameraSetupCard()
                    NotificationSetupCard()
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Shared Architectural Slide Layout & Refined UI Primitives
// -----------------------------------------------------------------------------
@Composable
private fun OnboardingV2SlideScaffold(
    layoutSpec: AdaptiveLayoutSpec,
    tabletopBottomDock: (@Composable () -> Unit)?,
    eyebrow: String,
    title: String,
    description: String,
    viewport: @Composable () -> Unit,
    controls: @Composable () -> Unit,
) {
    val scrollState = rememberScrollState()

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val isCompact = maxHeight < 420.dp || layoutSpec.isTabletopSplit

        @Composable
        fun ViewportCard(modifier: Modifier = Modifier) {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(AppTheme.NeoGlassBackgroundBrush)
                    .border(
                        width = 1.dp,
                        brush = AppTheme.GlassStroke,
                        shape = RoundedCornerShape(24.dp)
                    )
                    .padding(if (isCompact) 6.dp else 10.dp),
                contentAlignment = Alignment.Center
            ) {
                viewport()
            }
        }

        @Composable
        fun CopyAndControlsColumn(
            modifier: Modifier = Modifier,
            textAlign: TextAlign = TextAlign.Center,
            horizontalAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = modifier,
                horizontalAlignment = horizontalAlignment
            ) {
                Text(
                    text = eyebrow.uppercase(),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.6.sp,
                    color = AppTheme.SanctuaryGold,
                    textAlign = textAlign,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(if (isCompact) 4.dp else 8.dp))

                AnimatedContent(
                    targetState = title,
                    transitionSpec = {
                        fadeIn(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut))
                            .togetherWith(fadeOut(tween(150, easing = AppTheme.SubtleEaseInOut)))
                    },
                    label = "onboarding_v2_title"
                ) { animatedTitle ->
                    Text(
                        text = animatedTitle,
                        fontSize = if (isCompact) 20.sp else 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AppTheme.TextPrimary,
                        textAlign = textAlign,
                        lineHeight = if (isCompact) 25.sp else 30.sp,
                        letterSpacing = (-0.4).sp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(if (isCompact) 6.dp else 10.dp))

                AnimatedContent(
                    targetState = description,
                    transitionSpec = {
                        fadeIn(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut))
                            .togetherWith(fadeOut(tween(150, easing = AppTheme.SubtleEaseInOut)))
                    },
                    label = "onboarding_v2_description"
                ) { animatedDesc ->
                    Text(
                        text = animatedDesc,
                        fontSize = if (isCompact) 13.sp else 14.sp,
                        color = AppTheme.TextSecondary,
                        textAlign = textAlign,
                        lineHeight = if (isCompact) 18.sp else 21.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = if (textAlign == TextAlign.Center) 4.dp else 0.dp)
                    )
                }

                Spacer(Modifier.height(if (isCompact) 12.dp else 20.dp))

                controls()
            }
        }

        if (layoutSpec.isTabletopSplit) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    ViewportCard(modifier = Modifier.widthIn(max = 520.dp))
                }
                Spacer(Modifier.height(layoutSpec.hingeGapDp.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(scrollState),
                        contentAlignment = Alignment.Center
                    ) {
                        CopyAndControlsColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 520.dp)
                        )
                    }
                    tabletopBottomDock?.invoke()
                }
            }
        } else if (layoutSpec.isDualPane && maxHeight >= 360.dp) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(layoutSpec.hingeGapDp.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center
                ) {
                    ViewportCard()
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center
                ) {
                    CopyAndControlsColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(scrollState),
                        textAlign = TextAlign.Start,
                        horizontalAlignment = Alignment.Start
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(vertical = if (isCompact) 4.dp else 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ViewportCard()
                Spacer(Modifier.height(if (isCompact) 12.dp else 24.dp))
                CopyAndControlsColumn(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun WatchLiveConnectionStatusChip(
    isSupported: Boolean,
    isConnected: Boolean,
    statusText: String,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val targetTint = when {
        isConnected -> AppTheme.AccentEmerald
        isSupported -> AppTheme.SanctuaryGold
        else -> AppTheme.TextSecondary
    }
    val statusTint by animateColorAsState(
        targetValue = targetTint,
        animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut),
        label = "watch_status_tint",
    )
    val pulseTransition = rememberInfiniteTransition(label = "watch_status_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = if (isConnected) 1.75f else if (isSupported) 1.35f else 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isConnected) 1250 else 1800,
                easing = FastOutSlowInEasing,
            ),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "watch_status_dot_scale",
    )
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = if (isSupported) 0.55f else 0.0f,
        targetValue = if (isConnected) 0.10f else if (isSupported) 0.16f else 0.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isConnected) 1250 else 1800,
                easing = FastOutSlowInEasing,
            ),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "watch_status_dot_alpha",
    )

    Box(
        modifier = modifier
            .heightIn(min = if (isSupported) 48.dp else 28.dp)
            .semantics { contentDescription = statusText }
            .then(
                if (isSupported) {
                    Modifier.clickable(role = Role.Button, onClick = onRefresh)
                } else {
                    Modifier
                }
            )
            .testTag("onboarding_v2_watch_status_badge"),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(statusTint.copy(alpha = if (AppTheme.isDark) 0.16f else 0.12f))
                .border(1.dp, statusTint.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                .padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier.size(10.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isSupported) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .graphicsLayer {
                                scaleX = pulseScale
                                scaleY = pulseScale
                                alpha = pulseAlpha
                            }
                            .clip(CircleShape)
                            .background(statusTint)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(statusTint)
                )
            }
            AnimatedContent(
                targetState = statusText,
                transitionSpec = {
                    val enterSpec = tween<Float>(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
                    (fadeIn(enterSpec) + scaleIn(initialScale = 0.94f, animationSpec = enterSpec))
                        .togetherWith(fadeOut(enterSpec))
                },
                label = "watch_status_label_transition",
            ) { labelText ->
                Text(
                    text = labelText,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = statusTint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun OnboardingFocusChip(
    text: String,
    isSelected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val activeSelected = enabled && isSelected
    val chipScale by animateFloatAsState(
        targetValue = when {
            !enabled -> 0.97f
            activeSelected -> 1.02f
            else -> 0.985f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "focus_chip_scale",
    )
    val chipAlpha by animateFloatAsState(
        targetValue = when {
            !enabled -> 0.48f
            activeSelected -> 1.0f
            else -> 0.84f
        },
        animationSpec = tween(durationMillis = AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut),
        label = "focus_chip_alpha",
    )
    val bgColor by animateColorAsState(
        targetValue = if (activeSelected) {
            AppTheme.SanctuaryTeal.copy(alpha = if (AppTheme.isDark) 0.18f else 0.14f)
        } else {
            AppTheme.PillBackground
        },
        animationSpec = tween(durationMillis = AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut),
        label = "focus_chip_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            !enabled -> AppTheme.PillBorder.copy(alpha = 0.55f)
            activeSelected -> AppTheme.SanctuaryTeal
            else -> AppTheme.PillBorder
        },
        animationSpec = tween(durationMillis = AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut),
        label = "focus_chip_border"
    )
    val labelColor by animateColorAsState(
        targetValue = when {
            !enabled -> AppTheme.TextMuted
            activeSelected -> AppTheme.SanctuaryTeal
            else -> AppTheme.TextPrimary
        },
        animationSpec = tween(durationMillis = AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut),
        label = "focus_chip_label"
    )
    val dotScale by animateFloatAsState(
        targetValue = if (activeSelected) 1.2f else 0.9f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "focus_chip_dot_scale",
    )

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
            .graphicsLayer {
                scaleX = chipScale
                scaleY = chipScale
                alpha = chipAlpha
            }
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(
                width = if (activeSelected) 1.3.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .graphicsLayer {
                        scaleX = dotScale
                        scaleY = dotScale
                    }
                    .clip(CircleShape)
                    .background(
                        when {
                            !enabled -> AppTheme.TextMuted.copy(alpha = 0.45f)
                            activeSelected -> AppTheme.AccentEmerald
                            else -> AppTheme.SanctuaryGold.copy(alpha = 0.70f)
                        }
                    )
            )
            Text(
                text = text,
                color = labelColor,
                fontSize = 12.5.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun OnboardingV2BottomDock(
    currentPage: Int,
    pageCount: Int,
    backLabel: String,
    skipLabel: String,
    primaryLabel: String,
    isLastPage: Boolean,
    isCompactHeight: Boolean = false,
    onBack: () -> Unit,
    onSkip: () -> Unit,
    onPrimaryClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                top = if (isCompactHeight) 6.dp else 12.dp,
                bottom = if (isCompactHeight) 8.dp else 20.dp,
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AnimatedPageIndicator(
            pageCount = pageCount,
            currentPage = currentPage,
            modifier = Modifier.padding(bottom = if (isCompactHeight) 8.dp else 18.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .height(52.dp)
                        .widthIn(min = 84.dp)
                        .testTag(
                            if (currentPage > 0) "onboarding_v2_back_button"
                            else "onboarding_v2_skip_button"
                        )
                        .clip(RoundedCornerShape(26.dp))
                        .background(AppTheme.PillBackground)
                        .border(1.dp, AppTheme.PillBorder, RoundedCornerShape(26.dp))
                        .clickable(
                            role = Role.Button,
                            onClick = if (currentPage > 0) onBack else onSkip
                        )
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (currentPage > 0) backLabel else skipLabel,
                        color = if (currentPage > 0) AppTheme.TextPrimary else AppTheme.TextSecondary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Spacer(Modifier.width(12.dp))
            }

            NeoTactileButton(
                text = primaryLabel,
                showArrow = !isLastPage,
                isActive = true,
                height = 52.dp,
                onClick = onPrimaryClick,
                modifier = Modifier
                    .weight(1f)
                    .testTag("onboarding_v2_primary_cta")
            )
        }
    }
}
