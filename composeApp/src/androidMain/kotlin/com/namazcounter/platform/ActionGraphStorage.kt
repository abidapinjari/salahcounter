@file:JvmName("ActionGraphStoragePlatformKt")

package com.namazcounter.platform

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.namazcounter.domain.fusion.trace.ActionGraphHtml
import com.namazcounter.domain.fusion.trace.FusionTraceSnapshot
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.io.File

internal actual fun actionGraphIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

internal actual fun currentAppVersionName(): String = ActionGraphStorage.resolveAppVersionName()

actual object ActionGraphStorage {
    private const val TRACES_DIR = "traces"
    private const val TRACE_SUFFIX = ".trace.csv"

    private val lock = Any()
    private var appContext: Context? = null

    // Fallback in-memory ring used only in JVM host unit tests where init(Context) was not called
    private val memoryOrder = ArrayDeque<String>()
    private val memoryStore = HashMap<String, String>()

    fun init(context: Context) {
        synchronized(lock) {
            appContext = context.applicationContext
        }
    }

    internal fun resolveAppVersionName(): String {
        val ctx = synchronized(lock) { appContext } ?: return "unknown"
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ctx.packageManager.getPackageInfo(
                    ctx.packageName,
                    PackageManager.PackageInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            }
            info.versionName?.takeIf { it.isNotBlank() } ?: "unknown"
        } catch (_: Throwable) {
            "unknown"
        }
    }

    private fun tracesDirLocked(): File? {
        val ctx = appContext ?: return null
        val dir = File(ctx.filesDir, TRACES_DIR)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    actual fun saveTrace(sessionId: String, snapshot: FusionTraceSnapshot): Boolean {
        val safeId = sanitizeTraceId(sessionId)
        val csv = snapshot.encodeCsv()
        synchronized(lock) {
            val dir = tracesDirLocked()
            if (dir == null) {
                memoryOrder.remove(safeId)
                memoryOrder.addFirst(safeId)
                memoryStore[safeId] = csv
                while (memoryOrder.size > MAX_SAVED_ACTION_TRACES) {
                    val evicted = memoryOrder.removeLast()
                    memoryStore.remove(evicted)
                }
                return true
            }
            return try {
                val target = File(dir, "$safeId$TRACE_SUFFIX")
                target.writeText(csv, Charsets.UTF_8)
                pruneDiskTracesLocked(dir)
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    actual fun loadTrace(sessionId: String): FusionTraceSnapshot? {
        val safeId = sanitizeTraceId(sessionId)
        val csv = synchronized(lock) {
            val dir = tracesDirLocked()
            if (dir == null) {
                memoryStore[safeId]
            } else {
                val file = File(dir, "$safeId$TRACE_SUFFIX")
                if (!file.isFile) return null
                try {
                    file.readText(Charsets.UTF_8)
                } catch (_: Throwable) {
                    null
                }
            }
        } ?: return null
        return FusionTraceSnapshot.decodeCsv(csv)
    }

    actual fun hasTrace(sessionId: String): Boolean {
        val safeId = sanitizeTraceId(sessionId)
        synchronized(lock) {
            val dir = tracesDirLocked()
            if (dir == null) return memoryStore.containsKey(safeId)
            return File(dir, "$safeId$TRACE_SUFFIX").isFile
        }
    }

    actual fun deleteTrace(sessionId: String) {
        val safeId = sanitizeTraceId(sessionId)
        synchronized(lock) {
            val dir = tracesDirLocked()
            if (dir == null) {
                memoryOrder.remove(safeId)
                memoryStore.remove(safeId)
                return
            }
            try {
                File(dir, "$safeId$TRACE_SUFFIX").delete()
            } catch (_: Throwable) {
            }
        }
    }

    actual fun clearAllTraces() {
        synchronized(lock) {
            memoryOrder.clear()
            memoryStore.clear()
            val dir = tracesDirLocked() ?: return
            try {
                dir.listFiles()?.forEach { it.delete() }
            } catch (_: Throwable) {
            }
        }
    }

    actual fun shareActionGraph(snapshot: FusionTraceSnapshot, baseName: String): Boolean {
        val ctx = synchronized(lock) { appContext } ?: return false
        val safeBase = sanitizeTraceId(baseName)
        return try {
            val dir = synchronized(lock) { tracesDirLocked() } ?: return false
            val htmlFile = File(dir, "$safeBase.action-graph.html")
            val csvFile = File(dir, "$safeBase.share.trace.csv")
            dir.listFiles { f ->
                f.isFile &&
                    (f.name.endsWith(".action-graph.html") || f.name.endsWith(".share.trace.csv")) &&
                    f.name != htmlFile.name && f.name != csvFile.name
            }?.forEach { stale ->
                try {
                    stale.delete()
                } catch (_: Throwable) {
                }
            }
            htmlFile.writeText(ActionGraphHtml.render(snapshot, title = "Namaz Counter — $safeBase"), Charsets.UTF_8)
            csvFile.writeText(snapshot.encodeCsv(), Charsets.UTF_8)

            val authority = "${ctx.packageName}.fileprovider"
            val htmlUri = FileProvider.getUriForFile(ctx, authority, htmlFile)
            val csvUri = FileProvider.getUriForFile(ctx, authority, csvFile)
            val uris = ArrayList<Uri>(2).apply {
                add(htmlUri)
                add(csvUri)
            }
            val shareIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                putExtra(Intent.EXTRA_SUBJECT, "$safeBase action graph")
                clipData = ClipData.newRawUri(htmlFile.name, htmlUri).apply {
                    addItem(ClipData.Item(csvUri))
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "$safeBase.action-graph.html").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(chooser)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun pruneDiskTracesLocked(dir: File) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(TRACE_SUFFIX) && !f.name.endsWith(".share.trace.csv") }
            ?: return
        if (files.size <= MAX_SAVED_ACTION_TRACES) return
        val orderedNewestFirst = files.sortedByDescending { it.lastModified() }
        for (i in MAX_SAVED_ACTION_TRACES until orderedNewestFirst.size) {
            try {
                orderedNewestFirst[i].delete()
            } catch (_: Throwable) {
            }
        }
    }
}
