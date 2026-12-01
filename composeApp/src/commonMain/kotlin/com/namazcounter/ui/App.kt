package com.namazcounter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.namazcounter.domain.MatchStatus
import com.namazcounter.domain.Phase
import com.namazcounter.domain.Prayer
import com.namazcounter.domain.PrayerHistoryRepository
import com.namazcounter.domain.PrayerSession
import com.namazcounter.domain.Prayers
import com.namazcounter.platform.AppPreferences
import com.namazcounter.platform.CameraPoseView
import com.namazcounter.platform.PlatformFeedback
import com.namazcounter.platform.currentTimeMillis

@Composable
fun App() {
    CompositionLocalProvider(
        LocalAppLanguage provides AppLocale.currentLanguage,
        LocalAppStrings provides AppLocale.strings,
        LocalLayoutDirection provides (if (AppLocale.currentLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr)
    ) {
        MaterialTheme {
            var onboarded by remember {
                mutableStateOf(AppPreferences.getBoolean("has_completed_onboarding", false))
            }
            var selected by remember { mutableStateOf<Prayer?>(null) }

            when {
                !onboarded -> OnboardingScreen {
                    AppPreferences.setBoolean("has_completed_onboarding", true)
                    onboarded = true
                }
                selected == null -> PrayerPickerScreen(
                    onPick = { selected = it },
                    onOpenTutorial = { onboarded = false }
                )
                else -> {
                    BackHandler { selected = null }
                    SessionScreen(selected!!, onBack = { selected = null })
                }
            }
        }
    }
}

@Composable
private fun PrayerPickerScreen(
    onPick: (Prayer) -> Unit,
    onOpenTutorial: () -> Unit = {}
) {
    val strings = LocalAppStrings.current
    var selectedTab by remember { mutableStateOf(0) } // 0 = Fard, 1 = Sunnah & Nafl, 2 = History
    var customRakats by remember { mutableStateOf(2) }
    var showLanguageDialog by remember { mutableStateOf(false) }

    if (showLanguageDialog) {
        BackHandler { showLanguageDialog = false }
        LanguageSelectorDialog(onDismiss = { showLanguageDialog = false })
    } else if (selectedTab != 0) {
        BackHandler { selectedTab = 0 }
    }

    val fardPrayers = remember {
        Prayers.all.filter { it.detail.contains("Fard", ignoreCase = true) }
    }
    val otherPrayers = remember {
        Prayers.all.filterNot { it.detail.contains("Fard", ignoreCase = true) }
    }
    val currentList = if (selectedTab == 0) fardPrayers else otherPrayers

    NeoTactileBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            // Top App Bar / Brand Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left Brand Logo & Title
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NeoConcentricRing(
                        modifier = Modifier.size(42.dp),
                        progress = 0.85f
                    ) {
                        Text(
                            text = "ن",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppTheme.ElectricBlueTop
                        )
                    }

                    Spacer(Modifier.width(12.dp))

                    Column {
                        Text(
                            text = strings.appName,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = AppTheme.TextPrimary,
                            letterSpacing = (-0.5).sp
                        )
                        Text(
                            text = strings.appSubtitle,
                            fontSize = 12.sp,
                            color = AppTheme.TextSecondary
                        )
                    }
                }

                // Right Controls: Language Selector & Theme Toggle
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

                    // Theme Switcher Pill (🌙 / ☀️)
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

                    // Tutorial / Setup Guide Pill
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.2.dp, AppTheme.PillBorder, RoundedCornerShape(14.dp))
                            .clickable { onOpenTutorial() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "ℹ️",
                            fontSize = 13.sp
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Tactile Segmented Tabs: Fard, Sunnah, History
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Tab 0: Fard
                NeoTactileButton(
                    text = strings.fardTab,
                    onClick = { selectedTab = 0 },
                    isActive = selectedTab == 0,
                    height = 42.dp,
                    modifier = Modifier.weight(1f)
                )

                // Tab 1: Sunnah & Nafl
                NeoTactileButton(
                    text = strings.sunnahTab,
                    onClick = { selectedTab = 1 },
                    isActive = selectedTab == 1,
                    height = 42.dp,
                    modifier = Modifier.weight(1f)
                )

                // Tab 2: History (Tracked Rakats)
                NeoTactileButton(
                    text = strings.historyTab,
                    onClick = { selectedTab = 2 },
                    isActive = selectedTab == 2,
                    height = 42.dp,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(14.dp))

            if (selectedTab == 2) {
                // PRAYER HISTORY TRACKER VIEW
                val historyRecords = remember { PrayerHistoryRepository.getAll() }
                val totalRakats = remember { PrayerHistoryRepository.totalRakatsPrayed() }

                // Hero Summary Frosted Glass Slab
                NeoGlassSlab(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(26.dp),
                    backgroundColor = AppTheme.NeoGlassBackground,
                    hasNeonGlow = true
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(AppTheme.ElectricBlueTop)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = strings.savedPrayerHistory,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AppTheme.ElectricBlueTop,
                                    letterSpacing = 1.sp
                                )
                            }
                            Text(
                                text = "$totalRakats ${strings.rakatsPrayedSuffix}",
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = AppTheme.TextPrimary,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                            Text(
                                text = strings.historySubtitle,
                                fontSize = 12.sp,
                                color = AppTheme.TextSecondary
                            )
                        }

                        NeoConcentricRing(
                            modifier = Modifier.size(50.dp),
                            progress = 1.0f
                        ) {
                            Text(
                                text = "✓",
                                color = AppTheme.ElectricBlueTop,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                if (historyRecords.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        NeoGlassSlab(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                            shape = RoundedCornerShape(24.dp),
                            backgroundColor = AppTheme.NeoGlassBackground
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(text = "🤲", fontSize = 38.sp)
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = strings.historyTab,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp,
                                    color = AppTheme.TextPrimary
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "No prayers recorded yet.\nComplete your first prayer to see your saved history here.",
                                    fontSize = 13.sp,
                                    color = AppTheme.TextSecondary,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }
                } else {
                    // Chronological Prayer History List
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 6.dp)
                    ) {
                        items(historyRecords) { rec ->
                            NeoGlassSlab(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                backgroundColor = AppTheme.NeoGlassBackground
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    Brush.radialGradient(
                                                        colors = listOf(
                                                            Color(0xFF38BDF8).copy(alpha = 0.22f),
                                                            Color(0xFF0284C7).copy(alpha = 0.08f)
                                                        )
                                                    )
                                                )
                                                .border(1.2.dp, Color(0xFF38BDF8).copy(alpha = 0.45f), CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = getPrayerMonogram(strings.getPrayerName(rec.prayerName, rec.prayerName), AppLocale.currentLanguage),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 17.sp,
                                                color = Color(0xFF38BDF8)
                                            )
                                        }

                                        Spacer(Modifier.width(14.dp))

                                        Column {
                                            Text(
                                                text = strings.getPrayerName(rec.prayerName, rec.prayerName),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 16.sp,
                                                color = AppTheme.TextPrimary
                                            )
                                            Text(
                                                text = "${strings.getDateLabel(rec.dateLabel)} • ${rec.timeLabel}",
                                                fontSize = 12.sp,
                                                color = AppTheme.TextSecondary
                                            )
                                        }
                                    }

                                    Column(horizontalAlignment = Alignment.End) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(AppTheme.PillBackground)
                                                .border(1.2.dp, AppTheme.PillBorder, RoundedCornerShape(12.dp))
                                                .padding(horizontal = 12.dp, vertical = 5.dp)
                                        ) {
                                            Text(
                                                text = "${rec.completedRakats}/${rec.targetRakats} ${strings.rakatsLabel.uppercase()} ✓",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.5.sp,
                                                color = Color(0xFF38BDF8),
                                                letterSpacing = 0.5.sp
                                            )
                                        }

                                        if (rec.missedRukuCount > 0) {
                                            Text(
                                                text = strings.sujudSahwNoted,
                                                fontSize = 10.5.sp,
                                                color = AppTheme.AccentRose,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(top = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Hero "Quick Start Upcoming Prayer" Frosted Glass Slab
                val heroPrayer = if (selectedTab == 0) fardPrayers.firstOrNull() ?: Prayers.all.first() else otherPrayers.firstOrNull() ?: Prayers.all.first()
                NeoGlassSlab(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(26.dp),
                    backgroundColor = AppTheme.NeoGlassBackground,
                    hasNeonGlow = true,
                    onClick = { onPick(heroPrayer) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(AppTheme.ElectricBlueTop)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = strings.quickStart,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AppTheme.ElectricBlueTop,
                                    letterSpacing = 1.sp
                                )
                            }
                            Text(
                                text = strings.getPrayerName(heroPrayer.id, heroPrayer.name),
                                fontSize = 24.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = AppTheme.TextPrimary,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                            Text(
                                text = "${heroPrayer.rakats} ${strings.rakatsLabel} • ${strings.getPrayerDetail(heroPrayer.id, heroPrayer.detail)}",
                                fontSize = 12.5.sp,
                                color = AppTheme.TextSecondary
                            )
                        }

                        NeoTactileButton(
                            text = strings.begin,
                            onClick = { onPick(heroPrayer) },
                            isActive = true,
                            height = 42.dp,
                            horizontalPadding = 12.dp,
                            modifier = Modifier.wrapContentWidth().defaultMinSize(minWidth = 100.dp)
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Prayer List Items (Frosted Ice Glass Slabs)
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 6.dp)
                ) {
                    items(currentList) { p ->
                        NeoGlassSlab(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            backgroundColor = AppTheme.NeoGlassBackground,
                            hasNeonGlow = true,
                            onClick = { onPick(p) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Brush.radialGradient(
                                                colors = listOf(
                                                    Color(0xFF38BDF8).copy(alpha = 0.22f),
                                                    Color(0xFF0284C7).copy(alpha = 0.08f)
                                                )
                                            )
                                        )
                                        .border(1.2.dp, Color(0xFF38BDF8).copy(alpha = 0.45f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = getPrayerMonogram(strings.getPrayerName(p.id, p.name), AppLocale.currentLanguage),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 17.sp,
                                        color = Color(0xFF38BDF8)
                                    )
                                }

                                Spacer(Modifier.width(14.dp))

                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = strings.getPrayerName(p.id, p.name),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.5.sp,
                                        color = AppTheme.TextPrimary
                                    )
                                    val detailStr = strings.getPrayerDetail(p.id, p.detail)
                                    if (detailStr.isNotEmpty()) {
                                        Text(
                                            text = detailStr,
                                            fontSize = 12.sp,
                                            color = AppTheme.TextSecondary
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(AppTheme.PillBackground)
                                        .border(1.2.dp, AppTheme.PillBorder, RoundedCornerShape(12.dp))
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "${p.rakats} ${strings.rakatsLabel.uppercase()}",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        color = Color(0xFF38BDF8),
                                        letterSpacing = 0.5.sp
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Custom Session Dock
                NeoDock(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    backgroundColor = AppTheme.NeoDockBackground
                ) {
                    Column(Modifier.weight(1f).padding(start = 6.dp)) {
                        Text(
                            text = strings.customSession,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AppTheme.TextSecondary
                        )
                        Text(
                            text = "$customRakats ${strings.rakatsLabel}",
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = AppTheme.ElectricBlueTop
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        NeoTactileIconButton(
                            onClick = { if (customRakats > 1) customRakats-- },
                            modifier = Modifier.size(38.dp),
                            isElectric = false
                        ) {
                            Text(
                                text = "−",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.TextPrimary
                            )
                        }

                        NeoTactileIconButton(
                            onClick = { if (customRakats < 12) customRakats++ },
                            modifier = Modifier.size(38.dp),
                            isElectric = false
                        ) {
                            Text(
                                text = "+",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.TextPrimary
                            )
                        }

                        Spacer(Modifier.width(2.dp))

                        NeoTactileButton(
                            text = strings.start,
                            onClick = { onPick(Prayers.custom(customRakats)) },
                            isActive = true,
                            height = 38.dp,
                            horizontalPadding = 12.dp,
                            modifier = Modifier.wrapContentWidth().defaultMinSize(minWidth = 84.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionScreen(prayer: Prayer, onBack: () -> Unit) {
    val strings = LocalAppStrings.current
    val session = remember(prayer) { PrayerSession(prayer) }
    val state by session.state.collectAsState()
    val c = state.counter
    var front by remember { mutableStateOf(false) }

    var lastCompletedCount by remember { mutableStateOf(c.completed) }
    LaunchedEffect(c.completed) {
        if (c.completed > lastCompletedCount) {
            if (c.completed >= c.target) {
                PlatformFeedback.prayerCompleted()
            } else {
                PlatformFeedback.rakatCounted()
            }
        }
        lastCompletedCount = c.completed
    }

    var pausedByBackground by remember(session) { mutableStateOf(false) }
    var pausedByCamera by remember(session) { mutableStateOf(false) }

    fun syncPauseState() {
        if (pausedByBackground || pausedByCamera) {
            session.pause()
        } else {
            session.resume()
        }
    }

    SessionLifecycleObserver(
        onPause = {
            pausedByBackground = true
            syncPauseState()
        },
        onResume = {
            pausedByBackground = false
            syncPauseState()
        }
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Live Camera Viewfinder with MediaPipe Pose Estimation
        CompositionLocalProvider(
            LocalOnCameraInterrupted provides { interrupted ->
                pausedByCamera = interrupted
                syncPauseState()
            }
        ) {
            CameraPoseView(
                modifier = Modifier.fillMaxSize(),
                useFrontCamera = front,
                onPose = { frame ->
                    if (!session.state.value.paused) {
                        session.onFrame(frame, currentTimeMillis())
                    }
                }
            )
        }

        // Viewfinder reticle overlay
        WaitingViewfinderOverlay(
            personVisible = state.personVisible,
            isWaiting = !state.paused && c.phase == Phase.WAITING
        )

        // Floating Semi-Transparent HUD Controls
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // TOP SECTION: Top Dock + Standing Instruction Banner
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NeoDock(
                    modifier = Modifier.fillMaxWidth(),
                    backgroundColor = AppTheme.NeoDockBackground
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(14.dp))
                            .clickable {
                                if (c.completed > 0) {
                                    PrayerHistoryRepository.recordSession(
                                        prayerName = prayer.name,
                                        completedRakats = c.completed,
                                        targetRakats = c.target,
                                        missedRukuCount = c.rakatsWithoutRuku,
                                        timestampMillis = currentTimeMillis()
                                    )
                                }
                                onBack()
                            }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "‹ ${strings.getPrayerName(prayer.id, prayer.name)}",
                            color = AppTheme.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = if (state.paused) Modifier.clickable {
                            pausedByBackground = false
                            pausedByCamera = false
                            session.resume()
                        } else Modifier
                    ) {
                        NeoConcentricRing(
                            modifier = Modifier.size(32.dp),
                            progress = when {
                                state.paused -> 0.25f
                                state.personVisible -> 1.0f
                                else -> 0.4f
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            state.paused -> AppTheme.AccentAmber
                                            state.personVisible -> Color(0xFF059669)
                                            else -> AppTheme.AccentAmber
                                        }
                                    )
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when {
                                state.paused -> strings.sessionPaused
                                state.personVisible -> strings.inFrame
                                else -> strings.stepBack
                            },
                            color = when {
                                state.paused -> AppTheme.AccentAmber
                                state.personVisible -> Color(0xFF059669)
                                else -> AppTheme.AccentAmber
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(14.dp))
                            .clickable { front = !front }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (front) strings.cameraRear else strings.cameraFlip,
                            color = AppTheme.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                StandingInstructionBanner(state = state)
            }

            // BOTTOM SECTION: Floating Semi-Transparent HUD with Sequential Action Carousel + Controls
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NeoGlassSlab(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(26.dp),
                    backgroundColor = AppTheme.NeoGlassCamera,
                    hasNeonGlow = true
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${strings.getPrayerName(prayer.id, prayer.name)} • ${prayer.rakats} ${strings.rakatsLabel}",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppTheme.TextSecondary
                            )

                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(AppTheme.PillBackground)
                                    .border(1.2.dp, AppTheme.ElectricBlueTop, RoundedCornerShape(14.dp))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    PostureMiniAvatar(
                                        posture = state.posture,
                                        modifier = Modifier.size(18.dp),
                                        color = if (state.personVisible) AppTheme.ElectricBlueTop else AppTheme.AccentAmber
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = strings.getPostureName(state.posture),
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AppTheme.TextPrimary
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(4.dp))

                        Text(
                            text = "${c.completed} / ${c.target}",
                            fontSize = 46.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = AppTheme.TextPrimary,
                            letterSpacing = (-1.5).sp,
                            lineHeight = 48.sp
                        )

                        Text(
                            text = strings.rakatsCompleted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = AppTheme.TextSecondary,
                            letterSpacing = 1.2.sp
                        )

                        Spacer(Modifier.height(8.dp))

                        PrayerActionCarousel(
                            counter = c,
                            currentPosture = state.posture,
                            modifier = Modifier.fillMaxWidth(),
                            onActionClick = { session.simulatePosture(it.posture) }
                        )

                        Spacer(Modifier.height(8.dp))

                        val (msg, msgColor) = when (c.match) {
                            MatchStatus.NOT_STARTED -> strings.matchWaiting to AppTheme.TextSecondary
                            MatchStatus.FEWER -> (if (strings.matchFewer.contains("%d")) strings.matchFewer.replace("%d", (c.target - c.completed).toString()) else "${c.target - c.completed} ${strings.rakatsLabel}") to AppTheme.TextPrimary
                            MatchStatus.MATCHED -> (if (strings.matchComplete.contains("%d")) strings.matchComplete.replace("%d", c.target.toString()) else strings.matchComplete) to AppTheme.AccentEmerald
                            MatchStatus.EXTRA -> (if (strings.matchExtra.contains("%d")) strings.matchExtra.replace("%d", (c.completed - c.target).toString()) else strings.matchExtra) to AppTheme.AccentRose
                        }

                        Text(
                            text = msg,
                            color = msgColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                            textAlign = TextAlign.Center
                        )

                        if (c.rakatsWithoutRuku > 0) {
                            val rukuWarn = if (strings.missedRukuWarning.contains("%d")) {
                                strings.missedRukuWarning.replace("%d", c.rakatsWithoutRuku.toString())
                            } else {
                                "⚠️ ${c.rakatsWithoutRuku} ${strings.missedRukuWarning}"
                            }
                            Text(
                                text = rukuWarn,
                                fontSize = 11.sp,
                                color = AppTheme.AccentRose,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }

                // Quick Adjustment Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Tactile −1 Button
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(AppTheme.PillBackground)
                            .border(1.2.dp, AppTheme.PillBorder, RoundedCornerShape(22.dp))
                            .clickable { session.adjust(-1) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "−1",
                            color = AppTheme.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Semi-transparent +1 Button with Radiant Aqua Gradient (preserving user instruction for transparency)
                    Box(
                        modifier = Modifier
                            .weight(1.3f)
                            .height(44.dp)
                            .coloredShadow(
                                color = AppTheme.ElectricBlueShadow,
                                alpha = 0.35f,
                                borderRadius = 22.dp,
                                shadowRadius = 10.dp,
                                offsetY = 3.dp
                            )
                            .clip(RoundedCornerShape(22.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        Color(0xFF22D3EE).copy(alpha = 0.65f),
                                        Color(0xFF0284C7).copy(alpha = 0.65f)
                                    )
                                )
                            )
                            .border(1.2.dp, Color.White.copy(alpha = 0.60f), RoundedCornerShape(22.dp))
                            .clickable { session.adjust(+1) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "+1",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    // Tactile Reset Button
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(if (AppTheme.isDark) Color(0xFF7F1D1D).copy(alpha = 0.35f) else Color.White.copy(alpha = 0.85f))
                            .border(1.2.dp, AppTheme.AccentRose.copy(alpha = 0.50f), RoundedCornerShape(22.dp))
                            .clickable { session.reset() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = strings.resetButton,
                            color = AppTheme.AccentRose,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
