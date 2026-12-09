package com.namazcounter.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

private tailrec fun Context.findLifecycleOwner(): LifecycleOwner? = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> baseContext.findLifecycleOwner()
    else -> null
}

@Composable
actual fun SessionLifecycleObserver(
    onPause: () -> Unit,
    onResume: () -> Unit,
) {
    val context = LocalContext.current
    val latestOnPause by rememberUpdatedState(onPause)
    val latestOnResume by rememberUpdatedState(onResume)

    DisposableEffect(context) {
        val owner = context.findLifecycleOwner()
        if (owner == null) {
            return@DisposableEffect onDispose { }
        }
        var pausedByBackground = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    pausedByBackground = true
                    latestOnPause()
                }
                Lifecycle.Event.ON_START -> {
                    if (pausedByBackground) {
                        pausedByBackground = false
                        latestOnResume()
                    }
                }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
        }
    }
}

actual fun shouldKeepScreenAwakeInPocket(): Boolean = false

@Composable
actual fun KeepScreenAwakeEffect(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        val previous = view.keepScreenOn
        view.keepScreenOn = enabled
        onDispose {
            view.keepScreenOn = previous
        }
    }
}
