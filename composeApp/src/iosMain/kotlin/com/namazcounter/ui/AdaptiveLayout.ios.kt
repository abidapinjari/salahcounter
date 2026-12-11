package com.namazcounter.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * iOS / iPhone Duo / iPad adaptive fold info provider.
 * iOS devices adapt dynamically to folded cover widths, unfolded dual-screen bounds,
 * and Split View / Slide Over resizes via [computeAdaptiveLayoutSpec] from live container constraints.
 */
@Composable
actual fun rememberDeviceFoldInfo(): DeviceFoldInfo = remember { DeviceFoldInfo() }
