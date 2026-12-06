package com.namazcounter.platform

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.core.content.FileProvider
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.namazcounter.domain.CalibrationProfile
import com.namazcounter.domain.DebugTraceAckPayload
import com.namazcounter.domain.LaunchWatchCommand
import com.namazcounter.domain.LiveMirrorPayload
import com.namazcounter.domain.SessionAuditRepository
import com.namazcounter.domain.SessionSyncDecision
import com.namazcounter.domain.Sha256
import com.namazcounter.domain.SyncedSessionPayload
import com.namazcounter.domain.WearDataLayerPaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Android Phone companion adapter for Wear OS Data Layer transport (`play-services-wearable`)
 * and offline on-device `TextToSpeech` calibration audio coaching.
 *
 * Transport channels:
 * - DataClient (`/rakaat/session/<id>`): completed sessions + non-destructive CorrectionEvents
 *   + CalibrationProfiles, verified by SHA-256 checksum & deduplicated by `(sessionId, sequenceNumber)`.
 * - MessageClient (`/rakaat/live_mirror`): optional best-effort live count mirror from Watch;
 *   outbound `/rakaat/launch_watch` and `/rakaat/calibration_coach` commands.
 * - ChannelClient (`/rakaat/debug_trace/<id>` & `<id>.meta.json`): opt-in diagnostic trace transfer
 *   (OFF by default); streams directly to app-private `filesDir/watch_traces/` with streaming SHA-256
 *   (zero large RAM buffer) and sends `/rakaat/debug_trace_ack` so Watch auto-deletes its local copy.
 */
object AndroidPhoneWatchSyncAdapter {

    private const val KEY_PAYLOAD_JSON = "payload_json"
    private const val KEY_CHECKSUM = "sha256"
    private const val PREF_LAST_WATCH_SYNC_MS = "watch_last_sync_ms"
    private const val MAX_TRACE_BYTES = 20 * 1024 * 1024 // 20 MB defensive ceiling
    private const val MAX_META_BYTES = 2 * 1024 * 1024 // 2 MB defensive ceiling for .meta.json
    private val SAFE_TRACE_UUID_REGEX = Regex("^[A-Za-z0-9._-]{1,128}$")

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "PhoneWatchSyncIo").apply { isDaemon = true }
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * In-flight channel guard eliminating duplicate callback races between the foreground
     * `ChannelClient.ChannelCallback` and background `PhoneWearableListenerService.onChannelOpened`.
     */
    private val inFlightTraceChannels = Collections.synchronizedSet(HashSet<String>())

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var listenersRegistered = false

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var ttsReady = false

    @Volatile
    private var pendingSpeech: String? = null

    @Volatile
    private var pendingSpeechLanguageCode: String = "en"

    private val _state = MutableStateFlow(
        WatchConnectionState(
            isSupported = true,
            isConnected = false,
            lastStatusMessage = "Ready to pair with Wear OS watch",
        ),
    )
    val state: StateFlow<WatchConnectionState> = _state.asStateFlow()

    private val dataListener = com.google.android.gms.wearable.DataClient.OnDataChangedListener { events ->
        onDataChanged(events)
    }
    private val messageListener = com.google.android.gms.wearable.MessageClient.OnMessageReceivedListener { event ->
        onMessageReceived(event)
    }

    fun ensureContext(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        AppPreferences.init(ctx)
        val persistedLastSync = AppPreferences.getString(PREF_LAST_WATCH_SYNC_MS, "").toLongOrNull()
        if (persistedLastSync != null && _state.value.lastSyncedAtMs == null) {
            _state.update { it.copy(lastSyncedAtMs = persistedLastSync) }
        }
    }

    fun init(context: Context) {
        val ctx = context.applicationContext
        ensureContext(ctx)
        registerLiveListeners(ctx)
        refreshConnection()
        pullExistingDataItems(ctx)
    }

    private fun registerLiveListeners(ctx: Context) {
        if (listenersRegistered) return
        synchronized(this) {
            if (listenersRegistered) return
            try {
                // Note: ChannelClient incoming traces are owned exclusively by PhoneWearableListenerService
                // (declared in AndroidManifest.xml) so foreground + background listeners never race on
                // the same ChannelClient stream.
                Wearable.getDataClient(ctx).addListener(dataListener)
                Wearable.getMessageClient(ctx).addListener(messageListener)
                listenersRegistered = true
            } catch (_: Throwable) {
                // Play Services Wearable unavailable on this device (e.g. emulator without Wear companion)
            }
        }
    }

    fun refreshConnection() {
        val ctx = appContext ?: return
        ioExecutor.execute {
            try {
                Wearable.getNodeClient(ctx).connectedNodes
                    .addOnSuccessListener { nodes ->
                        val primary = nodes.firstOrNull()
                        _state.update {
                            it.copy(
                                isSupported = true,
                                isConnected = primary != null,
                                connectedNodeName = primary?.displayName,
                                lastStatusMessage = if (primary != null) {
                                    "Connected to ${primary.displayName}"
                                } else {
                                    "No Wear OS watch connected"
                                },
                            )
                        }
                    }
                    .addOnFailureListener {
                        _state.update {
                            it.copy(
                                isSupported = true,
                                isConnected = false,
                                connectedNodeName = null,
                                lastStatusMessage = "Wear OS companion service unavailable",
                            )
                        }
                    }
            } catch (_: Throwable) {
                _state.update {
                    it.copy(
                        isSupported = true,
                        isConnected = false,
                        connectedNodeName = null,
                        lastStatusMessage = "Wear OS companion service unavailable",
                    )
                }
            }
        }
        pullExistingDataItems(ctx)
    }

    fun pullExistingDataItems(context: Context) {
        val ctx = context.applicationContext
        ioExecutor.execute {
            try {
                Wearable.getDataClient(ctx).dataItems.addOnSuccessListener { buffer ->
                    try {
                        for (item in buffer) {
                            ingestDataItem(item)
                        }
                    } finally {
                        buffer.release()
                    }
                }
            } catch (_: Throwable) {
                // Best-effort pull
            }
        }
    }

    fun onDataChanged(events: DataEventBuffer) {
        for (event in events) {
            if (event.type == DataEvent.TYPE_CHANGED) {
                ingestDataItem(event.dataItem)
            }
        }
    }

    private fun ingestDataItem(item: DataItem) {
        val path = item.uri.path ?: return
        val dataMap = try {
            DataMapItem.fromDataItem(item).dataMap
        } catch (_: Throwable) {
            return
        }
        val payloadJson = dataMap.getString(KEY_PAYLOAD_JSON) ?: return
        when {
            path.startsWith(WearDataLayerPaths.SESSION_DATA_PREFIX) -> {
                processIncomingSessionJson(payloadJson)
            }
            path == WearDataLayerPaths.CONFIG_DATA_PATH -> {
                val expectedSha = dataMap.getString(KEY_CHECKSUM)
                processIncomingConfigJson(payloadJson, expectedSha)
            }
        }
    }

    /**
     * Parses, SHA-256-verifies, and deduplicates an incoming Watch session JSON payload using the
     * durable [SessionAuditRepository.persistentDeduplicator] (backed by AppPreferences + tombstones).
     * Exposed as a pure testable entry point for JVM/Robolectric unit tests.
     */
    fun processIncomingSessionJson(payloadJson: String): SessionSyncDecision {
        val payload = try {
            json.decodeFromString<SyncedSessionPayload>(payloadJson)
        } catch (_: Throwable) {
            return SessionSyncDecision.INVALID_CHECKSUM
        }
        val decision = SessionAuditRepository.applySyncedSession(
            payload = payload,
            deduplicator = SessionAuditRepository.persistentDeduplicator,
        )
        if (decision == SessionSyncDecision.ACCEPTED) {
            val nowMs = System.currentTimeMillis()
            AppPreferences.setString(PREF_LAST_WATCH_SYNC_MS, nowMs.toString())
            _state.update {
                it.copy(
                    syncedSessionCount = it.syncedSessionCount + 1,
                    lastSyncedAtMs = nowMs,
                    lastStatusMessage = "Synced ${payload.prayerName} (${payload.completedRakats}/${payload.targetRakats}) from Watch",
                )
            }
        }
        return decision
    }

    /**
     * Parses, optionally SHA-256-verifies, and persists an incoming Watch [CalibrationProfile]
     * sent over `/rakaat/config` immediately after W6 calibration completes.
     */
    fun processIncomingConfigJson(
        profileJson: String,
        expectedSha256: String? = null,
    ): Boolean {
        if (!expectedSha256.isNullOrBlank()) {
            val actual = Sha256.hex(profileJson.encodeToByteArray())
            if (!actual.equals(expectedSha256, ignoreCase = true)) {
                return false
            }
        }
        val profile = try {
            json.decodeFromString<CalibrationProfile>(profileJson)
        } catch (_: Throwable) {
            return false
        }
        SessionAuditRepository.saveSyncedCalibrationProfile(profile)
        val nowMs = System.currentTimeMillis()
        AppPreferences.setString(PREF_LAST_WATCH_SYNC_MS, nowMs.toString())
        _state.update {
            it.copy(
                lastSyncedAtMs = nowMs,
                lastStatusMessage = "Synced Watch calibration (${profile.wristSideKey ?: "left"} wrist)",
            )
        }
        return true
    }

    fun onMessageReceived(event: MessageEvent) {
        if (event.path == WearDataLayerPaths.LIVE_MIRROR_PATH) {
            val payload = try {
                json.decodeFromString<LiveMirrorPayload>(event.data.decodeToString())
            } catch (_: Throwable) {
                null
            } ?: return
            val nowMs = System.currentTimeMillis()
            _state.update {
                it.copy(
                    isConnected = true,
                    liveMirror = if (payload.isActive) payload else null,
                    lastMirrorReceivedAtMs = if (payload.isActive) nowMs else null,
                    lastStatusMessage = if (payload.isActive) {
                        "Watch active: ${payload.prayerName} (${payload.completedRakats}/${payload.targetRakats})"
                    } else {
                        "Watch finished ${payload.prayerName}"
                    },
                )
            }
        }
    }

    internal fun isSafeTraceUuid(candidate: String): Boolean =
        candidate.isNotBlank() &&
            !candidate.contains("..") &&
            SAFE_TRACE_UUID_REGEX.matches(candidate)

    fun handleChannelOpened(channel: ChannelClient.Channel) {
        val ctx = appContext ?: return
        val path = channel.path
        if (!path.startsWith(WearDataLayerPaths.DEBUG_TRACE_CHANNEL_PREFIX)) return
        val rawSuffix = path.removePrefix(WearDataLayerPaths.DEBUG_TRACE_CHANNEL_PREFIX)
        val isMetadataFile = rawSuffix.endsWith(".meta.json")
        val rawUuid = if (isMetadataFile) rawSuffix.removeSuffix(".meta.json") else rawSuffix
        val safeUuid = rawUuid.takeIf { isSafeTraceUuid(it) }

        val channelClient = Wearable.getChannelClient(ctx)
        if (safeUuid == null || !SessionAuditRepository.isOptInDiagnosticsEnabled()) {
            // Diagnostics are OFF by default: refuse trace and do NOT ack Watch
            try {
                channelClient.close(channel)
            } catch (_: Throwable) {
            }
            return
        }

        val channelKey = "${channel.nodeId}:$path"
        if (!inFlightTraceChannels.add(channelKey)) {
            // Duplicate callback already streaming this channel
            return
        }

        try {
            channelClient.getInputStream(channel)
                .addOnSuccessListener { input ->
                    ioExecutor.execute {
                        val traceDir = File(ctx.filesDir, "watch_traces").apply { mkdirs() }
                        val finalFile = File(traceDir, if (isMetadataFile) "$safeUuid.meta.json" else "$safeUuid.csv")
                        val tmpFile = File(traceDir, "${finalFile.name}.tmp")
                        val maxBytes = if (isMetadataFile) MAX_META_BYTES else MAX_TRACE_BYTES
                        try {
                            val digest = if (isMetadataFile) null else MessageDigest.getInstance("SHA-256")
                            val chunk = ByteArray(8192)
                            var total = 0
                            input.use { stream ->
                                FileOutputStream(tmpFile).use { fos ->
                                    while (true) {
                                        val read = stream.read(chunk)
                                        if (read <= 0) break
                                        total += read
                                        if (total > maxBytes) {
                                            throw IllegalStateException("Trace exceeds size limit")
                                        }
                                        fos.write(chunk, 0, read)
                                        digest?.update(chunk, 0, read)
                                    }
                                    fos.flush()
                                }
                            }
                            if (finalFile.exists()) {
                                finalFile.delete()
                            }
                            if (!tmpFile.renameTo(finalFile)) {
                                tmpFile.copyTo(finalFile, overwrite = true)
                                tmpFile.delete()
                            }

                            if (!isMetadataFile && digest != null) {
                                val shaHex = digest.digest().joinToString("") { b ->
                                    val v = b.toInt() and 0xFF
                                    val hi = "0123456789abcdef"[v ushr 4]
                                    val lo = "0123456789abcdef"[v and 0x0F]
                                    "$hi$lo"
                                }
                                val ack = DebugTraceAckPayload(
                                    sessionUuid = safeUuid,
                                    sha256Checksum = shaHex,
                                    receivedAtMs = System.currentTimeMillis(),
                                )
                                val ackBytes = json.encodeToString(ack).encodeToByteArray()
                                Wearable.getMessageClient(ctx).sendMessage(
                                    channel.nodeId,
                                    WearDataLayerPaths.DEBUG_TRACE_ACK_PATH,
                                    ackBytes,
                                )
                                _state.update {
                                    it.copy(
                                        receivedTraceCount = it.receivedTraceCount + 1,
                                        lastStatusMessage = "Saved diagnostic trace $safeUuid.csv",
                                    )
                                }
                            }
                        } catch (_: Throwable) {
                            // Remove partial file and do not ack so Watch retains the trace
                            try {
                                tmpFile.delete()
                            } catch (_: Throwable) {
                            }
                        } finally {
                            inFlightTraceChannels.remove(channelKey)
                            try {
                                channelClient.close(channel)
                            } catch (_: Throwable) {
                            }
                        }
                    }
                }
                .addOnFailureListener {
                    inFlightTraceChannels.remove(channelKey)
                    try {
                        channelClient.close(channel)
                    } catch (_: Throwable) {
                    }
                }
        } catch (_: Throwable) {
            inFlightTraceChannels.remove(channelKey)
            try {
                channelClient.close(channel)
            } catch (_: Throwable) {
            }
        }
    }

    fun launchPrayerOnWatch(
        prayerId: String,
        prayerName: String,
        targetRakats: Int,
        masbuqOffset: Int,
    ) {
        val ctx = appContext ?: return
        val safeTarget = targetRakats.coerceIn(1, 20)
        val safeMasbuq = masbuqOffset.coerceIn(0, (safeTarget - 1).coerceIn(0, 3))
        val cmd = LaunchWatchCommand(
            prayerId = prayerId,
            prayerName = prayerName,
            targetRakats = safeTarget,
            masbuqOffset = safeMasbuq,
            sentAtMs = System.currentTimeMillis(),
        )
        sendToConnectedNodes(
            ctx = ctx,
            path = WearDataLayerPaths.LAUNCH_WATCH_PATH,
            payload = json.encodeToString(cmd).encodeToByteArray(),
            successMessage = "Sent $prayerName to Watch",
        )
    }

    fun openWatchCalibrationCoach() {
        val ctx = appContext ?: return
        sendToConnectedNodes(
            ctx = ctx,
            path = WearDataLayerPaths.CALIBRATION_COACH_PATH,
            payload = ByteArray(0),
            successMessage = "Opened Calibration Wizard on Watch",
        )
    }

    private fun sendToConnectedNodes(
        ctx: Context,
        path: String,
        payload: ByteArray,
        successMessage: String,
    ) {
        ioExecutor.execute {
            try {
                Wearable.getNodeClient(ctx).connectedNodes.addOnSuccessListener { nodes ->
                    if (nodes.isEmpty()) {
                        _state.update {
                            it.copy(
                                isConnected = false,
                                connectedNodeName = null,
                                lastStatusMessage = "No connected Watch found — start directly on Watch",
                            )
                        }
                        return@addOnSuccessListener
                    }
                    val messageClient = Wearable.getMessageClient(ctx)
                    for (node in nodes) {
                        messageClient.sendMessage(node.id, path, payload)
                    }
                    _state.update {
                        it.copy(
                            isConnected = true,
                            connectedNodeName = nodes.first().displayName,
                            lastStatusMessage = successMessage,
                        )
                    }
                }
            } catch (_: Throwable) {
                _state.update {
                    it.copy(lastStatusMessage = "Could not reach Watch")
                }
            }
        }
    }

    fun speakCoachPrompt(text: String, languageCode: String = "en") {
        val ctx = appContext ?: return
        if (text.isBlank()) return
        val normalizedLang = languageCode.ifBlank { "en" }
        val engine = tts
        if (engine != null && ttsReady) {
            applyTtsLocale(engine, normalizedLang)
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "cal_coach")
            return
        }
        pendingSpeech = text
        pendingSpeechLanguageCode = normalizedLang
        if (engine == null) {
            try {
                tts = TextToSpeech(ctx) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        ttsReady = true
                        val readyEngine = tts
                        if (readyEngine != null) {
                            applyTtsLocale(readyEngine, pendingSpeechLanguageCode)
                            val queued = pendingSpeech
                            pendingSpeech = null
                            if (!queued.isNullOrBlank()) {
                                readyEngine.speak(queued, TextToSpeech.QUEUE_FLUSH, null, "cal_coach")
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                pendingSpeech = null
            }
        }
    }

    private fun applyTtsLocale(engine: TextToSpeech, languageCode: String) {
        try {
            val targetLocale = Locale.forLanguageTag(languageCode)
            val availability = engine.isLanguageAvailable(targetLocale)
            if (availability >= TextToSpeech.LANG_AVAILABLE) {
                engine.language = targetLocale
            } else {
                engine.language = Locale.getDefault()
            }
        } catch (_: Throwable) {
            // Keep default engine locale if language pack is unavailable offline
        }
    }

    fun stopCoachSpeech() {
        pendingSpeech = null
        try {
            tts?.stop()
        } catch (_: Throwable) {
        }
    }

    /** Releases on-device TextToSpeech engine resources when MainActivity is destroyed. */
    fun shutdown() {
        pendingSpeech = null
        ttsReady = false
        val engine = tts
        tts = null
        try {
            engine?.stop()
            engine?.shutdown()
        } catch (_: Throwable) {
        }
    }

    fun exportTextToLocalFile(
        filename: String,
        content: String,
        mimeType: String = "text/plain",
        shareViaSheet: Boolean = true,
    ): String? {
        val ctx = appContext ?: return null
        val safeName = filename.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return try {
            val dir = File(ctx.filesDir, "exports").apply { mkdirs() }
            val out = File(dir, safeName)
            out.writeText(content)
            if (shareViaSheet) {
                launchShareSheet(ctx, out, safeName, mimeType)
            }
            out.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Writes export files on background [ioExecutor] (never blocking Compose Main Thread),
     * then presents the Android FileProvider share sheet and delivers [onComplete] on the Main thread.
     */
    fun exportTextToLocalFileAsync(
        filename: String,
        content: String,
        mimeType: String = "text/plain",
        shareViaSheet: Boolean = true,
        onComplete: (String?) -> Unit,
    ) {
        val ctx = appContext
        if (ctx == null) {
            mainHandler.post { onComplete(null) }
            return
        }
        val safeName = filename.replace(Regex("[^A-Za-z0-9._-]"), "_")
        ioExecutor.execute {
            val writtenFile = try {
                val dir = File(ctx.filesDir, "exports").apply { mkdirs() }
                File(dir, safeName).apply { writeText(content) }
            } catch (_: Throwable) {
                null
            }
            mainHandler.post {
                if (writtenFile != null && shareViaSheet) {
                    launchShareSheet(ctx, writtenFile, safeName, mimeType)
                }
                onComplete(writtenFile?.absolutePath)
            }
        }
    }

    private fun launchShareSheet(ctx: Context, file: File, safeName: String, mimeType: String) {
        try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, safeName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, "Share $safeName").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(chooser)
        } catch (_: Throwable) {
            // File is already safely written to app-private exports/; ignore if headless/no share handler
        }
    }

    /** Resets persistent deduplicator & tombstones for clean unit test isolation. */
    fun resetDeduplicatorForTestsOrWipe() {
        SessionAuditRepository.resetDeduplicatorAndTombstonesForTests()
        _state.update {
            it.copy(
                liveMirror = null,
                lastMirrorReceivedAtMs = null,
                lastSyncedAtMs = null,
                syncedSessionCount = 0,
                receivedTraceCount = 0,
            )
        }
    }

    /**
     * Clears transient mirror/counters and deletes local exported files & diagnostic traces.
     * Deliberately preserves persisted delete tombstones so Watch DataItems never resurrect wiped sessions.
     */
    fun clearAllSyncedStateAndFiles() {
        AppPreferences.setString(PREF_LAST_WATCH_SYNC_MS, "")
        _state.update {
            it.copy(
                liveMirror = null,
                lastMirrorReceivedAtMs = null,
                lastSyncedAtMs = null,
                syncedSessionCount = 0,
                receivedTraceCount = 0,
            )
        }
        val ctx = appContext ?: return
        ioExecutor.execute {
            try {
                File(ctx.filesDir, "exports").deleteRecursively()
                File(ctx.filesDir, "watch_traces").deleteRecursively()
            } catch (_: Throwable) {
                // Best-effort local cleanup
            }
        }
    }
}
