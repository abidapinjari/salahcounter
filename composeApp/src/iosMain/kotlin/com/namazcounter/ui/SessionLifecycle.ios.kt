package com.namazcounter.ui

import androidx.compose.runtime.Composable

@Composable
actual fun SessionLifecycleObserver(
    onPause: () -> Unit,
    onResume: () -> Unit,
) {
    // Pause/resume is handled at the shared PrayerSession level without touching iOS camera code.
}
