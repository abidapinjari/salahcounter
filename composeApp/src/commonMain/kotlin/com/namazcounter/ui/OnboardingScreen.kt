package com.namazcounter.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(onFinish: () -> Unit) {
    val strings = LocalAppStrings.current
    val pagerState = rememberPagerState(pageCount = { 6 })
    val scope = rememberCoroutineScope()
    val cameraPermission = rememberCameraPermissionState()
    var showLanguageDialog by remember { mutableStateOf(false) }

    if (showLanguageDialog) {
        LanguageSelectorDialog(onDismiss = { showLanguageDialog = false })
    }

    NeoTactileBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            // Top Navigation Bar
            SmoothEntrance(
                delayMillis = 0,
                durationMillis = AppTheme.MotionStandardMs,
                initialOffsetY = (-10).dp
            ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Step Pill Capsule
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(AppTheme.PillBackground)
                        .border(1.2.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "0",
                            color = AppTheme.ElectricBlueTop,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        AnimatedRakatCount(count = pagerState.currentPage + 1) { step ->
                            Text(
                                text = "$step",
                                color = AppTheme.ElectricBlueTop,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp
                            )
                        }
                        Text(
                            text = " / 06",
                            color = AppTheme.ElectricBlueTop,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                    }
                }

                // Controls Row: Language Switcher, Theme Switcher, Skip Capsule
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Language Switcher Pill
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.2.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                            .clickable { showLanguageDialog = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "🌐 ${AppLocale.currentLanguage.nativeName}",
                            color = AppTheme.TextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Theme Toggle Pill (🌙 / ☀️)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.2.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                            .clickable { AppTheme.toggleTheme() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (AppTheme.isDark) "🌙" else "☀️",
                            fontSize = 13.sp
                        )
                    }

                    // Skip Capsule (Visible on slides 0..4)
                    AnimatedVisibility(
                        visible = pagerState.currentPage < 5,
                        enter = fadeIn(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)),
                        exit = fadeOut(tween(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut))
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(AppTheme.PillBackground)
                                .border(1.2.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                                .clickable(onClick = onFinish)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = strings.skip,
                                color = AppTheme.TextPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
            }

            Spacer(Modifier.height(8.dp))

            // Main Carousel Pages with Rich Animated Explainers
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) { page ->
                SmoothEntrance(
                    delayMillis = 40,
                    durationMillis = AppTheme.MotionStandardMs,
                    initialOffsetY = 12.dp
                ) {
                    when (page) {
                        0 -> OnboardingSlideDoubt()
                        1 -> OnboardingSlideMissed()
                        2 -> OnboardingSlideSetup()
                        3 -> OnboardingSlidePocket()
                        4 -> OnboardingSlidePrayerMat()
                        5 -> OnboardingSlidePermission(cameraPermission)
                    }
                }
            }

            // Bottom Navigation Controls
            SmoothEntrance(
                delayMillis = 90,
                durationMillis = AppTheme.MotionStandardMs,
                initialOffsetY = 14.dp
            ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Animated Expanding Page Indicator
                AnimatedPageIndicator(
                    pageCount = 6,
                    currentPage = pagerState.currentPage,
                    modifier = Modifier.padding(bottom = 18.dp)
                )

                val isLastPage = pagerState.currentPage == 5
                NeoTactileButton(
                    text = if (isLastPage) strings.startPraying else strings.continueButton,
                    showArrow = !isLastPage,
                    isActive = true,
                    onClick = {
                        if (isLastPage) {
                            if (!cameraPermission.isGranted) {
                                cameraPermission.launchPermissionRequest()
                            }
                            onFinish()
                        } else {
                            scope.launch {
                                pagerState.animateScrollToPage(
                                    page = pagerState.currentPage + 1,
                                    animationSpec = tween(
                                        durationMillis = AppTheme.MotionSlowMs,
                                        easing = AppTheme.SubtleEaseInOut
                                    )
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            }
        }
    }
}

// -------------------------------------------------------------
// Slide 1: Did you lose count? (Was that Rakat 2 or 3? Check at the end)
// -------------------------------------------------------------
@Composable
private fun OnboardingSlideDoubt() {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }
    NeoGlassSlab(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(28.dp),
        hasNeonGlow = true
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            AnimatedRakatExplainer(
                modifier = Modifier.fillMaxWidth(),
                focusedStage = focusedStage,
            )

            Spacer(Modifier.height(14.dp))

            Text(
                text = strings.slide1Title,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AppTheme.TextPrimary,
                textAlign = TextAlign.Center,
                letterSpacing = (-0.5).sp
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = strings.slide1Desc,
                fontSize = 13.sp,
                color = AppTheme.TextSecondary,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            Spacer(Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NeoPreviewChip(
                    text = strings.slide1Tag1,
                    isSelected = focusedStage == 0,
                    testTag = "slide1_preview_chip_0",
                    onClick = { focusedStage = if (focusedStage == 0) null else 0 }
                )
                NeoPreviewChip(
                    text = strings.slide1Tag2,
                    isSelected = focusedStage == 1,
                    testTag = "slide1_preview_chip_1",
                    onClick = { focusedStage = if (focusedStage == 1) null else 1 }
                )
            }
        }
    }
}

// -------------------------------------------------------------
// Slide 2: Did you miss anything? (Ruku & Sajda detection)
// -------------------------------------------------------------
@Composable
private fun OnboardingSlideMissed() {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }
    NeoGlassSlab(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(28.dp),
        hasNeonGlow = true
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            AnimatedPostureExplainer(
                modifier = Modifier.fillMaxWidth(),
                focusedStage = focusedStage,
            )

            Spacer(Modifier.height(14.dp))

            Text(
                text = strings.slide2Title,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AppTheme.TextPrimary,
                textAlign = TextAlign.Center,
                letterSpacing = (-0.5).sp
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = strings.slide2Desc,
                fontSize = 13.sp,
                color = AppTheme.TextSecondary,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            Spacer(Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NeoPreviewChip(
                    text = strings.slide2Tag1,
                    isSelected = focusedStage == 0,
                    testTag = "slide2_preview_chip_0",
                    onClick = { focusedStage = if (focusedStage == 0) null else 0 }
                )
                NeoPreviewChip(
                    text = strings.slide2Tag2,
                    isSelected = focusedStage == 1,
                    testTag = "slide2_preview_chip_1",
                    onClick = { focusedStage = if (focusedStage == 1) null else 1 }
                )
            }
        }
    }
}

// -------------------------------------------------------------
// Slide 3: Hands-Free Setup & Smart Auto-Zoom
// -------------------------------------------------------------
@Composable
private fun OnboardingSlideSetup() {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }
    NeoGlassSlab(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(28.dp),
        hasNeonGlow = true
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            AnimatedAutoZoomExplainer(
                modifier = Modifier.fillMaxWidth(),
                focusedStage = focusedStage,
            )

            Spacer(Modifier.height(14.dp))

            Text(
                text = strings.slide3Title,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AppTheme.TextPrimary,
                textAlign = TextAlign.Center,
                letterSpacing = (-0.5).sp
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = strings.slide3Desc,
                fontSize = 13.sp,
                color = AppTheme.TextSecondary,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            Spacer(Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NeoPreviewChip(
                    text = strings.slide3Tag1,
                    isSelected = focusedStage == 0,
                    testTag = "slide3_preview_chip_0",
                    onClick = { focusedStage = if (focusedStage == 0) null else 0 }
                )
                NeoPreviewChip(
                    text = strings.slide3Tag2,
                    isSelected = focusedStage == 1,
                    testTag = "slide3_preview_chip_1",
                    onClick = { focusedStage = if (focusedStage == 1) null else 1 }
                )
            }
        }
    }
}

// -------------------------------------------------------------
// Slide 4: Trouser & Shirt Pocket Mode (Runs Even When Screen Locked)
// -------------------------------------------------------------
@Composable
private fun OnboardingSlidePocket() {
    var focusedStage by remember { mutableStateOf<Int?>(null) }
    NeoGlassSlab(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(28.dp),
        hasNeonGlow = true
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            AnimatedPocketExplainer(
                modifier = Modifier.fillMaxWidth(),
                focusedStage = focusedStage,
            )

            Spacer(Modifier.height(14.dp))

            Text(
                text = "Trouser & Pocket Mode",
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AppTheme.TextPrimary,
                textAlign = TextAlign.Center,
                letterSpacing = (-0.5).sp
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = "Lock your screen and keep your phone in your front trouser or shirt pocket. Multi-sensor fusion tracks every Ruku and Sajda with gentle haptic confirmation — zero camera needed.",
                fontSize = 13.sp,
                color = AppTheme.TextSecondary,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            Spacer(Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NeoPreviewChip(
                    text = "Thigh Tilt",
                    isSelected = focusedStage == 0,
                    testTag = "slide_pocket_preview_chip_0",
                    onClick = { focusedStage = if (focusedStage == 0) null else 0 }
                )
                NeoPreviewChip(
                    text = "Locked Fusion",
                    isSelected = focusedStage == 1,
                    testTag = "slide_pocket_preview_chip_1",
                    onClick = { focusedStage = if (focusedStage == 1) null else 1 }
                )
            }
        }
    }
}

// -------------------------------------------------------------
// Slide 5: Prayer Mat Mode (Phone Flat on Mussalla)
// -------------------------------------------------------------
@Composable
private fun OnboardingSlidePrayerMat() {
    var focusedStage by remember { mutableStateOf<Int?>(null) }
    NeoGlassSlab(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(28.dp),
        hasNeonGlow = true
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            AnimatedPrayerMatExplainer(
                modifier = Modifier.fillMaxWidth(),
                focusedStage = focusedStage,
            )

            Spacer(Modifier.height(14.dp))

            Text(
                text = "Prayer Mat Mode",
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AppTheme.TextPrimary,
                textAlign = TextAlign.Center,
                letterSpacing = (-0.5).sp
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = "Place your phone flat face-up near the top of your prayer mat. Proximity, ambient shadow, and gravity stillness detect both Sajdas cleanly — even in a dark room or masjid.",
                fontSize = 13.sp,
                color = AppTheme.TextSecondary,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            Spacer(Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NeoPreviewChip(
                    text = "Flat on Mat",
                    isSelected = focusedStage == 0,
                    testTag = "slide_mat_preview_chip_0",
                    onClick = { focusedStage = if (focusedStage == 0) null else 0 }
                )
                NeoPreviewChip(
                    text = "Sajda Pulse",
                    isSelected = focusedStage == 1,
                    testTag = "slide_mat_preview_chip_1",
                    onClick = { focusedStage = if (focusedStage == 1) null else 1 }
                )
            }
        }
    }
}

// -------------------------------------------------------------
// Slide 6: Camera Permission & 100% On-Device Privacy
// -------------------------------------------------------------
@Composable
private fun OnboardingSlidePermission(permissionState: CameraPermissionState) {
    val strings = LocalAppStrings.current
    var focusedStage by remember { mutableStateOf<Int?>(null) }
    NeoGlassSlab(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(28.dp),
        hasNeonGlow = true
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            AnimatedPrivacyExplainer(
                modifier = Modifier.fillMaxWidth(),
                focusedStage = focusedStage,
            )

            Spacer(Modifier.height(10.dp))

            AnimatedContent(
                targetState = permissionState.isGranted,
                transitionSpec = {
                    val enterSpec = tween<Float>(AppTheme.MotionStandardMs, easing = AppTheme.SubtleEaseInOut)
                    val exitSpec = tween<Float>(AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
                    (fadeIn(enterSpec) + scaleIn(initialScale = 0.95f, animationSpec = enterSpec))
                        .togetherWith(fadeOut(exitSpec))
                },
                label = "permission_state_transition"
            ) { granted ->
                if (!granted) {
                    NeoTactileButton(
                        text = strings.allowCamera,
                        isActive = true,
                        onClick = { permissionState.launchPermissionRequest() },
                        height = 42.dp,
                        modifier = Modifier
                            .fillMaxWidth(0.90f)
                            .padding(bottom = 4.dp)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (AppTheme.isDark) Color(0xFF064E3B).copy(alpha = 0.50f) else Color(0xFFDCFCE7))
                            .border(1.dp, AppTheme.AccentEmerald, RoundedCornerShape(14.dp))
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = strings.cameraAccessReady,
                            color = AppTheme.AccentEmerald,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Text(
                text = strings.slide4Title,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AppTheme.TextPrimary,
                textAlign = TextAlign.Center,
                letterSpacing = (-0.5).sp
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = strings.slide4Desc,
                fontSize = 13.sp,
                color = AppTheme.TextSecondary,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            Spacer(Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NeoPreviewChip(
                    text = strings.slide4Tag1,
                    isSelected = focusedStage == 0,
                    testTag = "slide4_preview_chip_0",
                    onClick = { focusedStage = if (focusedStage == 0) null else 0 }
                )
                NeoPreviewChip(
                    text = strings.slide4Tag2,
                    isSelected = focusedStage == 1,
                    testTag = "slide4_preview_chip_1",
                    onClick = { focusedStage = if (focusedStage == 1) null else 1 }
                )
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = strings.countingDisclaimer,
                fontSize = 11.sp,
                color = AppTheme.TextSecondary,
                textAlign = TextAlign.Center,
                lineHeight = 15.sp,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }
    }
}

// -------------------------------------------------------------
// Helper UI Components
// -------------------------------------------------------------

@Composable
private fun NeoPreviewChip(
    text: String,
    isSelected: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    val bgColor by animateColorAsState(
        targetValue = if (isSelected) {
            if (AppTheme.isDark) Color(0xFF0C4A6E).copy(alpha = 0.65f) else Color(0xFFE0F2FE)
        } else {
            AppTheme.PillBackground
        },
        animationSpec = tween(durationMillis = AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) AppTheme.ElectricBlueTop else AppTheme.PillBorder,
        animationSpec = tween(durationMillis = AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
    )
    val labelColor by animateColorAsState(
        targetValue = if (isSelected) AppTheme.ElectricBlueTop else AppTheme.TextPrimary,
        animationSpec = tween(durationMillis = AppTheme.MotionFastMs, easing = AppTheme.SubtleEaseInOut)
    )

    Box(
        modifier = Modifier
            .testTag(testTag)
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .border(if (isSelected) 1.5.dp else 1.2.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = if (isSelected) "●" else "▸",
                color = if (isSelected) AppTheme.AccentEmerald else AppTheme.ElectricBlueTop,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = text,
                color = labelColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
