package com.namazcounter.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.namazcounter.platform.PlatformLock
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSThread
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

private object IosIdleTimerRefCounter {
    private val lock = PlatformLock()
    private var refCount = 0

    fun acquire() = lock.withLock {
        refCount += 1
        applyIdleTimer(disabled = true)
    }

    fun release() = lock.withLock {
        if (refCount > 0) {
            refCount -= 1
        }
        if (refCount == 0) {
            applyIdleTimer(disabled = false)
        }
    }

    private fun applyIdleTimer(disabled: Boolean) {
        if (NSThread.isMainThread) {
            UIApplication.sharedApplication.idleTimerDisabled = disabled
        } else {
            dispatch_async(dispatch_get_main_queue()) {
                lock.withLock {
                    UIApplication.sharedApplication.idleTimerDisabled = refCount > 0
                }
            }
        }
    }
}

@Composable
actual fun SessionLifecycleObserver(
    onPause: () -> Unit,
    onResume: () -> Unit,
) {
    val latestOnPause by rememberUpdatedState(onPause)
    val latestOnResume by rememberUpdatedState(onResume)

    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        var pausedByBackground = false

        val bgObserver = center.addObserverForName(
            name = UIApplicationDidEnterBackgroundNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { _ ->
            pausedByBackground = true
            latestOnPause()
        }

        val fgObserver = center.addObserverForName(
            name = UIApplicationWillEnterForegroundNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { _ ->
            if (pausedByBackground) {
                pausedByBackground = false
                latestOnResume()
            }
        }

        onDispose {
            center.removeObserver(bgObserver)
            center.removeObserver(fgObserver)
        }
    }
}

actual fun shouldKeepScreenAwakeInPocket(): Boolean = true

@Composable
actual fun KeepScreenAwakeEffect(enabled: Boolean) {
    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose { }
        IosIdleTimerRefCounter.acquire()
        onDispose {
            IosIdleTimerRefCounter.release()
        }
    }
}
