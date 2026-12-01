package com.namazcounter.ui

import androidx.compose.runtime.Composable

/**
 * Multiplatform BackHandler allowing screen and session back handling on Android
 * and no-op on platforms without a hardware/system back action.
 */
@Composable
expect fun BackHandler(enabled: Boolean = true, onBack: () -> Unit)
