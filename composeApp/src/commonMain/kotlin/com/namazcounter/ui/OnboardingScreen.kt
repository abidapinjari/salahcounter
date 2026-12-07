package com.namazcounter.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.platform.AppPreferences
import com.namazcounter.platform.PhoneWatchSyncBridge
import kotlinx.coroutines.launch

/**
 * Onboarding experience version & preference key.
 * Presents all 6 dedicated swipeable slides:
 * 1. Rakat Tracking & Doubt Resolution
 * 2. Posture & Omission Engine
 * 3. Corner Camera & 1.5m Auto-Zoom
 * 4. Pocket / Trouser Mode (Screen Locked)
 * 5. Prayer Mat Mode (Flat on Mussalla)
 * 6. 100% On-Device Privacy, Camera Permission & Primary Mode
 */
const val ONBOARDING_VERSION: Int = 2
const val PREF_ONBOARDING_V2_DONE: String = "has_completed_onboarding_v2"

internal const val ONBOARDING_V2_PAGE_COUNT: Int = 6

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

    NeoTactileBackground {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
            contentAlignment = Alignment.Center
        ) {
            val isCompactHeight = maxHeight < 520.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 520.dp)
                    .padding(horizontal = if (isCompactHeight) 16.dp else 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(if (isCompactHeight) 4.dp else 16.dp))

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("onboarding_v2_pager")
                ) { page ->
                    when (page) {
                        0 -> OnboardingV2PrecisionSlide()
                        1 -> OnboardingV2PostureSlide()
                        2 -> OnboardingV2CameraSlide()
                        3 -> OnboardingV2PocketSlide()
                        4 -> OnboardingV2MatSlide()
                        5 -> OnboardingV2PrivacySlide(cameraPermission = cameraPermission)
                    }
                }

                // Refined Bottom Navigation Dock (no top bar — clean executive layout)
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
                    isCompactHeight = isCompactHeight,
                    onBack = { navigateToPage(pagerState.currentPage - 1) },
                    onSkip = onFinish,
                    onPrimaryClick = {
                        if (pagerState.currentPage == ONBOARDING_V2_PAGE_COUNT - 1) {
                            if (!cameraPermission.isGranted) {
                                cameraPermission.launchPermissionRequest()
                            }
                            onFinish()
                        } else {
                            navigateToPage(pagerState.currentPage + 1)
                        }
                    }
                )
            }
        }
    }
}

// -----------------------------------------------------------------------------
// Slide 1: Precision Rakat Tracking (Calm Doubt Resolution)
// -----------------------------------------------------------------------------
@Composable
private fun OnboardingV2PrecisionSlide() {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }

    OnboardingV2SlideScaffold(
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
private fun OnboardingV2PostureSlide() {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }

    OnboardingV2SlideScaffold(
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
private fun OnboardingV2CameraSlide() {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }

    OnboardingV2SlideScaffold(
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
private fun OnboardingV2PocketSlide() {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }

    OnboardingV2SlideScaffold(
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
private fun OnboardingV2MatSlide() {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }

    OnboardingV2SlideScaffold(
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
// Slide 6: 100% On-Device Privacy & Optional Camera Access
// -----------------------------------------------------------------------------
@Composable
private fun OnboardingV2PrivacySlide(cameraPermission: CameraPermissionState) {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }

    OnboardingV2SlideScaffold(
        eyebrow = strings.onboardingEyebrowPrivacy,
        title = strings.slide4Title,
        description = strings.slide4Desc,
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
                        testTag = "slide6_privacy_preview_chip_0",
                        onClick = { focusedStage = if (focusedStage == 0) null else 0 },
                        modifier = Modifier.weight(1f)
                    )
                    OnboardingFocusChip(
                        text = strings.slide4Tag2,
                        isSelected = focusedStage == 1,
                        testTag = "slide6_privacy_preview_chip_1",
                        onClick = { focusedStage = if (focusedStage == 1) null else 1 },
                        modifier = Modifier.weight(1f)
                    )
                }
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
                                    modifier = Modifier.padding(horizontal = 8.dp)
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

                val watchState by PhoneWatchSyncBridge.state.collectAsState()
                if (watchState.isSupported) {
                    var preferWatch by remember {
                        mutableStateOf(AppPreferences.getBoolean("picker_watch_selected", false))
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = strings.onboardingPrimaryModeLabel,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AppTheme.TextSecondary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OnboardingFocusChip(
                                text = strings.onboardingPrimaryWatch,
                                isSelected = preferWatch,
                                testTag = "onboarding_v2_primary_watch",
                                onClick = {
                                    preferWatch = true
                                    AppPreferences.setBoolean("picker_watch_selected", true)
                                },
                                modifier = Modifier.weight(1f)
                            )
                            OnboardingFocusChip(
                                text = strings.onboardingPrimaryPhone,
                                isSelected = !preferWatch,
                                testTag = "onboarding_v2_primary_phone",
                                onClick = {
                                    preferWatch = false
                                    AppPreferences.setBoolean("picker_watch_selected", false)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Text(
                    text = strings.countingDisclaimer,
                    fontSize = 12.sp,
                    color = AppTheme.TextMuted,
                    textAlign = TextAlign.Center,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        }
    )
}

// -----------------------------------------------------------------------------
// Shared Architectural Slide Layout & Refined UI Primitives
// -----------------------------------------------------------------------------
@Composable
private fun OnboardingV2SlideScaffold(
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
        val isCompact = maxHeight < 420.dp
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(vertical = if (isCompact) 4.dp else 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Architectural Glass Animation Viewport (clean 1.dp hairline, no loud neon ring)
            Box(
                modifier = Modifier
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

            Spacer(Modifier.height(if (isCompact) 12.dp else 24.dp))

            // Restrained Warm-Gold Section Eyebrow
            Text(
                text = eyebrow.uppercase(),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.6.sp,
                color = AppTheme.SanctuaryGold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(if (isCompact) 4.dp else 8.dp))

            // Crisp Display Title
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
                    textAlign = TextAlign.Center,
                    lineHeight = if (isCompact) 25.sp else 30.sp,
                    letterSpacing = (-0.4).sp,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(if (isCompact) 6.dp else 10.dp))

            // Generously Leaded Editorial Body Copy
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
                    textAlign = TextAlign.Center,
                    lineHeight = if (isCompact) 18.sp else 21.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                )
            }

            Spacer(Modifier.height(if (isCompact) 12.dp else 20.dp))

            controls()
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
) {
    val bgColor by animateColorAsState(
        targetValue = if (isSelected) {
            AppTheme.SanctuaryTeal.copy(alpha = if (AppTheme.isDark) 0.18f else 0.14f)
        } else {
            AppTheme.PillBackground
        },
        animationSpec = tween(durationMillis = AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut),
        label = "focus_chip_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) AppTheme.SanctuaryTeal else AppTheme.PillBorder,
        animationSpec = tween(durationMillis = AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut),
        label = "focus_chip_border"
    )
    val labelColor by animateColorAsState(
        targetValue = if (isSelected) AppTheme.SanctuaryTeal else AppTheme.TextPrimary,
        animationSpec = tween(durationMillis = AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut),
        label = "focus_chip_label"
    )

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(
                width = if (isSelected) 1.3.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(role = Role.Button, onClick = onClick)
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
                    .clip(CircleShape)
                    .background(if (isSelected) AppTheme.AccentEmerald else AppTheme.SanctuaryGold.copy(alpha = 0.70f))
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
