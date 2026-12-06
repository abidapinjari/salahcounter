package com.namazcounter.platform

import com.namazcounter.ui.AppLocale
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSThread
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.writeToFile
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UIKit.popoverPresentationController
import platform.darwin.DISPATCH_QUEUE_PRIORITY_DEFAULT
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_get_main_queue

/**
 * iOS companion bridge:
 * - Watch companion sync remains cleanly disabled until Phase 8 (WatchConnectivity / watchOS),
 *   guaranteeing zero Play Services Wearable dependencies in iOS builds.
 * - Export sharing presents a real native `UIActivityViewController` on the active foreground
 *   `UIWindowScene` (with iPad popover anchoring), and `clearSyncedStateAndFiles()` purges all
 *   temporary exported files cleanly.
 */
actual object PhoneWatchSyncBridge {
    private const val EXPORT_SUBDIR = "namaz_exports"

    private val _state = MutableStateFlow(
        WatchConnectionState(
            isSupported = false,
            isConnected = false,
            connectedNodeName = null,
            liveMirror = null,
            syncedSessionCount = 0,
            receivedTraceCount = 0,
            lastStatusMessage = AppLocale.strings.watchSyncIosPlanned,
        ),
    )

    actual val state: StateFlow<WatchConnectionState> = _state.asStateFlow()

    actual fun refreshConnection() {
        _state.value = _state.value.copy(
            isSupported = false,
            isConnected = false,
            lastStatusMessage = AppLocale.strings.watchSyncIosPlanned,
        )
    }

    actual fun launchPrayerOnWatch(
        prayerId: String,
        prayerName: String,
        targetRakats: Int,
        masbuqOffset: Int,
    ) {
        // Watch launch is disabled in UI when !state.value.isSupported
    }

    actual fun openWatchCalibrationCoach() {
        // Watch calibration coach is disabled in UI when !state.value.isSupported
    }

    actual fun speakCoachPrompt(text: String, languageCode: String) {
        // Visual prompts remain active on screen; iOS AVSpeechSynthesizer wired in Phase 8
    }

    actual fun stopCoachSpeech() {
        // No-op
    }

    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    actual fun exportTextToLocalFile(
        filename: String,
        content: String,
        mimeType: String,
        shareViaSheet: Boolean,
    ): String? {
        val safeName = filename.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return try {
            val exportDir = exportDirectoryPath()
            NSFileManager.defaultManager.createDirectoryAtPath(
                path = exportDir,
                withIntermediateDirectories = true,
                attributes = null,
                error = null,
            )
            val path = "$exportDir/$safeName"
            val nsText = NSString.create(string = content)
            val ok = nsText.writeToFile(
                path = path,
                atomically = true,
                encoding = NSUTF8StringEncoding,
                error = null,
            )
            if (ok && shareViaSheet) {
                presentShareSheetOnMain(path)
            }
            if (ok) safeName else null
        } catch (_: Throwable) {
            null
        }
    }

    actual fun exportTextToLocalFileAsync(
        filename: String,
        content: String,
        mimeType: String,
        shareViaSheet: Boolean,
        onComplete: (String?) -> Unit,
    ) {
        dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.toLong(), 0u)) {
            val saved = exportTextToLocalFile(
                filename = filename,
                content = content,
                mimeType = mimeType,
                shareViaSheet = shareViaSheet,
            )
            dispatch_async(dispatch_get_main_queue()) {
                onComplete(saved)
            }
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    actual fun clearSyncedStateAndFiles() {
        try {
            val exportDir = exportDirectoryPath()
            val fm = NSFileManager.defaultManager
            if (fm.fileExistsAtPath(exportDir)) {
                fm.removeItemAtPath(exportDir, error = null)
            }
        } catch (_: Throwable) {
            // Non-fatal cleanup error
        }
    }

    private fun exportDirectoryPath(): String {
        val base = NSTemporaryDirectory().trimEnd('/')
        return "$base/$EXPORT_SUBDIR"
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun presentShareSheetOnMain(filePath: String) {
        val presentBlock = {
            try {
                val presenter = findTopMostViewController()
                if (presenter != null) {
                    val fileUrl = NSURL.fileURLWithPath(filePath)
                    val activityController = UIActivityViewController(
                        activityItems = listOf(fileUrl),
                        applicationActivities = null,
                    )
                    // Required on iPadOS to avoid NSGenericException crash on popover presentation
                    activityController.popoverPresentationController?.let { popover ->
                        val sourceView = presenter.view
                        popover.sourceView = sourceView
                        popover.sourceRect = CGRectMake(
                            x = sourceView.bounds.useContents { size.width / 2.0 },
                            y = sourceView.bounds.useContents { size.height / 2.0 },
                            width = 1.0,
                            height = 1.0,
                        )
                        popover.permittedArrowDirections = 0u
                    }
                    presenter.presentViewController(
                        viewControllerToPresent = activityController,
                        animated = true,
                        completion = null,
                    )
                }
            } catch (_: Throwable) {
                // Graceful fallback if no foreground window scene is attached
            }
        }
        if (NSThread.isMainThread()) {
            presentBlock()
        } else {
            dispatch_async(dispatch_get_main_queue()) {
                presentBlock()
            }
        }
    }

    private fun findTopMostViewController(): UIViewController? {
        val scenes = UIApplication.sharedApplication.connectedScenes
        var activeScene: UIWindowScene? = null
        var fallbackScene: UIWindowScene? = null
        for (scene in scenes) {
            val ws = scene as? UIWindowScene ?: continue
            if (ws.activationState == UISceneActivationStateForegroundActive) {
                activeScene = ws
                break
            }
            if (fallbackScene == null) fallbackScene = ws
        }
        val chosenScene = activeScene ?: fallbackScene ?: return null
        val windows = chosenScene.windows
        var rootVc: UIViewController? = null
        for (w in windows) {
            val window = w as? UIWindow ?: continue
            if (window.isKeyWindow()) {
                rootVc = window.rootViewController
                break
            }
            if (rootVc == null) {
                rootVc = window.rootViewController
            }
        }
        var top = rootVc
        while (top?.presentedViewController != null) {
            top = top.presentedViewController
        }
        return top
    }
}
