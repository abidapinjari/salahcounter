package com.namazcounter.platform

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.RawSensorEvent
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter

@Composable
actual fun rememberActivityRecognitionPermissionState(): ActivityRecognitionPermissionState {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isRequired = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    fun checkGranted(): Boolean {
        if (!isRequired) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACTIVITY_RECOGNITION,
        ) == PackageManager.PERMISSION_GRANTED
    }

    var granted by remember { mutableStateOf(checkGranted()) }

    DisposableEffect(lifecycleOwner, isRequired) {
        if (!isRequired) return@DisposableEffect onDispose { }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = checkGranted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isOk ->
        granted = isOk
    }

    return remember(isRequired, granted) {
        object : ActivityRecognitionPermissionState {
            override val isRequiredOnPlatform: Boolean get() = isRequired
            override val isGranted: Boolean get() = granted

            override fun launchPermissionRequest() {
                if (!isRequired || granted) return
                launcher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
            }
        }
    }
}

/**
 * Android debug-only raw sensor CSV & metadata recorder writing to `files/recordings/<sessionId>.csv`
 * and `<sessionId>.meta.json` and sharing both files via `FileProvider`.
 *
 * Units: `t_ns` in monotonic elapsedRealtimeNanos, values in SI units (`m/s²`, `rad/s`, `hPa`, `lux`).
 * Frame: Android device sensor frame.
 */
actual object PhoneDebugRecorder {
    private val lock = Any()
    @Volatile private var appContext: Context? = null
    @Volatile private var debuggable: Boolean = false
    @Volatile private var recording: Boolean = false
    @Volatile private var lastCsvFile: File? = null
    @Volatile private var lastMetaFile: File? = null

    private var writer: BufferedWriter? = null
    private var rowCounter: Int = 0

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        debuggable = (ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }

    actual val isDebugBuild: Boolean
        get() = debuggable

    actual val isRecording: Boolean
        get() = debuggable && recording

    actual val lastRecordingPath: String?
        get() = if (debuggable) lastCsvFile?.absolutePath else null

    actual fun startRecording(
        mode: TrackingMode,
        prayerName: String,
        expectedRakats: Int,
        calibrationProfileEncoded: String,
    ): Boolean {
        val ctx = appContext ?: return false
        if (!debuggable) return false
        synchronized(lock) {
            closeWriterLocked()
            return try {
                val dir = File(ctx.filesDir, "recordings")
                if (!dir.exists()) dir.mkdirs()
                val sessionId = "phone_${mode.storageKey}_${System.currentTimeMillis()}"
                val csvFile = File(dir, "$sessionId.csv")
                val metaFile = File(dir, "$sessionId.meta.json")

                val bw = BufferedWriter(FileWriter(csvFile, false), 16384)
                bw.write("t_ns,type,v0,v1,v2,v3,accuracy\n")
                bw.flush()

                val safePrayer = escapeJson(prayerName)
                val safeDevice = escapeJson("${Build.MANUFACTURER} ${Build.MODEL} (API ${Build.VERSION.SDK_INT})")
                val safeProfile = escapeJson(calibrationProfileEncoded)
                val metaJson = buildString {
                    append("{\n")
                    append("  \"sessionId\": \"$sessionId\",\n")
                    append("  \"mode\": \"${mode.name}\",\n")
                    append("  \"prayer\": \"$safePrayer\",\n")
                    append("  \"expectedRakats\": $expectedRakats,\n")
                    append("  \"isNegative\": false,\n")
                    append("  \"deviceModel\": \"$safeDevice\",\n")
                    append("  \"calibrationProfile\": \"$safeProfile\"\n")
                    append("}\n")
                }
                metaFile.writeText(metaJson)

                writer = bw
                lastCsvFile = csvFile
                lastMetaFile = metaFile
                rowCounter = 0
                recording = true
                true
            } catch (_: Throwable) {
                closeWriterLocked()
                recording = false
                false
            }
        }
    }

    actual fun recordRawEvent(event: RawSensorEvent) {
        if (!debuggable || !recording) return
        synchronized(lock) {
            val bw = writer ?: return
            try {
                bw.write(event.timestampNanos.toString())
                bw.write(",")
                bw.write(event.type.name)
                bw.write(",")
                bw.write(event.v0.toString())
                bw.write(",")
                bw.write(event.v1.toString())
                bw.write(",")
                bw.write(event.v2.toString())
                bw.write(",")
                bw.write(event.v3.toString())
                bw.write(",")
                bw.write(event.accuracy.toString())
                bw.write("\n")
                rowCounter += 1
                if (rowCounter % 100 == 0) {
                    bw.flush()
                }
            } catch (_: Throwable) {
                // Non-fatal debug logging I/O error
            }
        }
    }

    actual fun markGroundTruth(label: String) {
        if (!debuggable || !recording) return
        val cleanLabel = label.trim().ifEmpty { "M" }.replace(",", "_")
        val nowNs = SystemClock.elapsedRealtimeNanos()
        synchronized(lock) {
            val bw = writer ?: return
            try {
                bw.write("$nowNs,gt,$cleanLabel,0,0,0,3\n")
                bw.flush()
            } catch (_: Throwable) {
            }
        }
    }

    actual fun stopRecording(): String? {
        if (!debuggable) return null
        synchronized(lock) {
            recording = false
            closeWriterLocked()
            return lastCsvFile?.absolutePath
        }
    }

    actual fun shareLastRecording(): Boolean {
        if (!debuggable) return false
        val ctx = appContext ?: return false
        val csv = lastCsvFile?.takeIf { it.isFile } ?: return false
        val meta = lastMetaFile?.takeIf { it.isFile }
        return try {
            val authority = "${ctx.packageName}.fileprovider"
            val uris = ArrayList<Uri>(2)
            val csvUri = FileProvider.getUriForFile(ctx, authority, csv)
            uris.add(csvUri)
            if (meta != null) {
                uris.add(FileProvider.getUriForFile(ctx, authority, meta))
            }
            val shareIntent = if (uris.size > 1) {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    putExtra(Intent.EXTRA_SUBJECT, csv.name)
                    clipData = ClipData.newRawUri(csv.name, csvUri).apply {
                        addItem(ClipData.Item(uris[1]))
                    }
                }
            } else {
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/csv"
                    putExtra(Intent.EXTRA_STREAM, csvUri)
                    putExtra(Intent.EXTRA_SUBJECT, csv.name)
                    clipData = ClipData.newRawUri(csv.name, csvUri)
                }
            }.apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, csv.name).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(chooser)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun closeWriterLocked() {
        try {
            writer?.flush()
            writer?.close()
        } catch (_: Throwable) {
        }
        writer = null
    }

    private fun escapeJson(s: String): String =
        s.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "")
}
