package com.namazcounter.platform

import com.namazcounter.domain.fusion.trace.ActionGraphHtml
import com.namazcounter.domain.fusion.trace.FusionTraceSnapshot
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSDate
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSThread
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeToFile
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UIKit.popoverPresentationController
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import platform.Foundation.NSBundle
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

internal actual fun actionGraphIoDispatcher(): CoroutineDispatcher = Dispatchers.Default

internal actual fun currentAppVersionName(): String =
    (NSBundle.mainBundle.infoDictionary?.get("CFBundleShortVersionString") as? String)
        ?.takeIf { it.isNotBlank() }
        ?: "unknown"

actual object ActionGraphStorage {
    private const val TRACES_SUBDIR = "traces"
    private const val TRACE_SUFFIX = ".trace.csv"

    @OptIn(ExperimentalForeignApi::class)
    private fun tracesDirectoryPath(): String {
        val fm = NSFileManager.defaultManager
        val docs = fm.URLsForDirectory(NSDocumentDirectory, NSUserDomainMask).firstOrNull() as? NSURL
        val base = docs?.path?.trimEnd('/') ?: NSTemporaryDirectory().trimEnd('/')
        val dir = "$base/$TRACES_SUBDIR"
        if (!fm.fileExistsAtPath(dir)) {
            fm.createDirectoryAtPath(
                path = dir,
                withIntermediateDirectories = true,
                attributes = null,
                error = null,
            )
        }
        return dir
    }

    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    actual fun saveTrace(sessionId: String, snapshot: FusionTraceSnapshot): Boolean {
        val safeId = sanitizeTraceId(sessionId)
        return try {
            val dir = tracesDirectoryPath()
            val path = "$dir/$safeId$TRACE_SUFFIX"
            val nsText = NSString.create(string = snapshot.encodeCsv())
            val ok = nsText.writeToFile(
                path = path,
                atomically = true,
                encoding = NSUTF8StringEncoding,
                error = null,
            )
            if (ok) pruneDiskTraces(dir)
            ok
        } catch (_: Throwable) {
            false
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    actual fun loadTrace(sessionId: String): FusionTraceSnapshot? {
        val safeId = sanitizeTraceId(sessionId)
        return try {
            val path = "${tracesDirectoryPath()}/$safeId$TRACE_SUFFIX"
            val fm = NSFileManager.defaultManager
            if (!fm.fileExistsAtPath(path)) return null
            val content = NSString.stringWithContentsOfFile(
                path = path,
                encoding = NSUTF8StringEncoding,
                error = null,
            ) ?: return null
            FusionTraceSnapshot.decodeCsv(content)
        } catch (_: Throwable) {
            null
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    actual fun hasTrace(sessionId: String): Boolean {
        val safeId = sanitizeTraceId(sessionId)
        return try {
            val path = "${tracesDirectoryPath()}/$safeId$TRACE_SUFFIX"
            NSFileManager.defaultManager.fileExistsAtPath(path)
        } catch (_: Throwable) {
            false
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    actual fun deleteTrace(sessionId: String) {
        val safeId = sanitizeTraceId(sessionId)
        try {
            val path = "${tracesDirectoryPath()}/$safeId$TRACE_SUFFIX"
            val fm = NSFileManager.defaultManager
            if (fm.fileExistsAtPath(path)) {
                fm.removeItemAtPath(path, error = null)
            }
        } catch (_: Throwable) {
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    actual fun clearAllTraces() {
        try {
            val dir = tracesDirectoryPath()
            val fm = NSFileManager.defaultManager
            if (fm.fileExistsAtPath(dir)) {
                fm.removeItemAtPath(dir, error = null)
            }
        } catch (_: Throwable) {
        }
    }

    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    actual fun shareActionGraph(snapshot: FusionTraceSnapshot, baseName: String): Boolean {
        val safeBase = sanitizeTraceId(baseName)
        return try {
            val dir = tracesDirectoryPath()
            val htmlName = "$safeBase.action-graph.html"
            val csvName = "$safeBase.share.trace.csv"
            val fm = NSFileManager.defaultManager
            val existing = fm.contentsOfDirectoryAtPath(dir, error = null)
            existing?.mapNotNull { it as? String }
                ?.filter {
                    (it.endsWith(".action-graph.html") || it.endsWith(".share.trace.csv")) &&
                        it != htmlName && it != csvName
                }
                ?.forEach { stale -> fm.removeItemAtPath("$dir/$stale", error = null) }
            val htmlPath = "$dir/$htmlName"
            val csvPath = "$dir/$csvName"
            val htmlOk = NSString.create(
                string = ActionGraphHtml.render(snapshot, title = "Namaz Counter — $safeBase"),
            ).writeToFile(
                path = htmlPath,
                atomically = true,
                encoding = NSUTF8StringEncoding,
                error = null,
            )
            val csvOk = NSString.create(string = snapshot.encodeCsv()).writeToFile(
                path = csvPath,
                atomically = true,
                encoding = NSUTF8StringEncoding,
                error = null,
            )
            if (!htmlOk || !csvOk) return false
            presentShareSheetOnMain(listOf(htmlPath, csvPath))
            true
        } catch (_: Throwable) {
            false
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun pruneDiskTraces(dir: String) {
        val fm = NSFileManager.defaultManager
        val names = fm.contentsOfDirectoryAtPath(dir, error = null) ?: return
        val traceNames = names.mapNotNull { it as? String }
            .filter { it.endsWith(TRACE_SUFFIX) && !it.endsWith(".share.trace.csv") }
        if (traceNames.size <= MAX_SAVED_ACTION_TRACES) return
        val sortedNewestFirst = traceNames.sortedByDescending { name ->
            val attrs = fm.attributesOfItemAtPath("$dir/$name", error = null)
            val modDate = attrs?.get(NSFileModificationDate) as? NSDate
            modDate?.timeIntervalSince1970 ?: 0.0
        }
        for (stale in selectTraceIdsToPrune(sortedNewestFirst, MAX_SAVED_ACTION_TRACES)) {
            fm.removeItemAtPath("$dir/$stale", error = null)
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun presentShareSheetOnMain(filePaths: List<String>) {
        val block = {
            try {
                val presenter = findTopMostViewController()
                if (presenter != null) {
                    val urls = filePaths.map { NSURL.fileURLWithPath(it) }
                    val controller = UIActivityViewController(
                        activityItems = urls,
                        applicationActivities = null,
                    )
                    controller.popoverPresentationController?.let { popover ->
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
                        viewControllerToPresent = controller,
                        animated = true,
                        completion = null,
                    )
                }
            } catch (_: Throwable) {
            }
        }
        if (NSThread.isMainThread()) {
            block()
        } else {
            dispatch_async(dispatch_get_main_queue()) { block() }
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
        val chosen = activeScene ?: fallbackScene ?: return null
        var rootVc: UIViewController? = null
        for (w in chosen.windows) {
            val window = w as? UIWindow ?: continue
            if (window.isKeyWindow()) {
                rootVc = window.rootViewController
                break
            }
            if (rootVc == null) rootVc = window.rootViewController
        }
        var top = rootVc
        while (top?.presentedViewController != null) {
            top = top.presentedViewController
        }
        return top
    }
}
