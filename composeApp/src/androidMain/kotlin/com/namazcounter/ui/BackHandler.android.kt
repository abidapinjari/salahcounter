package com.namazcounter.ui

import androidx.activity.compose.BackHandler as AndroidBackHandler
import androidx.compose.runtime.Composable

@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    AndroidBackHandler(enabled = enabled, onBack = onBack)
}
