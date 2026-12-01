package com.namazcounter

import androidx.compose.ui.window.ComposeUIViewController
import com.namazcounter.ui.App

fun MainViewController() = ComposeUIViewController(configure = {
    enforceStrictPlistSanityCheck = false
}) { App() }
