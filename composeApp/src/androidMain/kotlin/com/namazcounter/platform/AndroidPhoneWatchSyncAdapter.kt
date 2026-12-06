package com.namazcounter.platform

import android.content.Context
import android.content.Intent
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
import java.io.ByteArrayOutputStream
import java.io.File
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
 * - ChannelClient (`/rakaat/debug_trace/<id>`): opt-in diagnostic CSV transfer (OFF by default);
 *   writes to app-private `filesDir/watch_traces/` and sends `/rakaat/debug_trace_ack` so Watch
 *   auto-deletes its local copy.
 */
object AndroidPhoneWatchSyncAdapter {

    private const val KEY_PAYLOAD_JSON = "payload_json"
    private const val KEY_CHECKSUM = "sha256"
    private const val MAX_TRACE_BYTES = 20 * 1024 * 1024 // 20 MB defensive ceiling

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "PhoneWatchSyncIo").apply { isDaemon = true }
    }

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
    private val channelCallback = object : ChannelClient.ChannelCallback() {
        override fun onChannelOpened(channel: ChannelClient.Channel) {
            handleChannelOpened(channel)
        }
    }

    fun ensureContext(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        AppPreferences.init(ctx)
    }

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        AppPreferences.init(ctx)
        registerLiveListeners(ctx)
        refreshConnection()
        pullExistingDataItems(ctx)
    }

    private fun registerLiveListeners(ctx: Context) {
        if (listenersRegistered) return
        synchronized(this) {
            if (listenersRegistered) return
            try {
                Wearable.getDataClient(ctx).addListener(dataListener)
                Wearable.getMessageClient(ctx).addListener(messageListener)
                Wearable.getChannelClient(ctx).registerChannelCallback(channelCallback)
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
            _state.update {
                it.copy(
                    syncedSessionCount = it.syncedSessionCount + 1,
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
        _state.update {
            it.copy(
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
            _state.update {
                it.copy(
                    isConnected = true,
                    liveMirror = if (payload.isActive) payload else null,
                    lastStatusMessage = if (payload.isActive) {
                        "Watch active: ${payload.prayerName} (${payload.completedRakats}/${payload.targetRakats})"
                    } else {
                        "Watch finished ${payload.prayerName}"
                    },
                )
            }
        }
    }

    fun handleChannelOpened(channel: ChannelClient.Channel) {
        val ctx = appContext ?: return
        val path = channel.path
        if (!path.startsWith(WearDataLayerPaths.DEBUG_TRACE_CHANNEL_PREFIX)) return
        val rawUuid = path.removePrefix(WearDataLayerPaths.DEBUG_TRACE_CHANNEL_PREFIX)
        val safeUuid = rawUuid.takeIf {
            it.isNotBlank() && !it.contains('/') && !it.contains('\\') && !it.contains("..")
        }

        val channelClient = Wearable.getChannelClient(ctx)
        if (safeUuid == null || !SessionAuditRepository.isOptInDiagnosticsEnabled()) {
            // Diagnostics are OFF by default: refuse trace and do NOT ack Watch
            try {
                channelClient.close(channel)
            } catch (_: Throwable) {
            }
            return
        }

        try {
            channelClient.getInputStream(channel)
                .addOnSuccessListener { input ->
                    ioExecutor.execute {
                        try {
                            val buffer = ByteArrayOutputStream()
                            val chunk = ByteArray(8192)
                            var total = 0
                            input.use { stream ->
                                while (true) {
                                    val read = stream.read(chunk)
                                    if (read <= 0) break
                                    total += read
                                    if (total > MAX_TRACE_BYTES) {
                                        throw IllegalStateException("Trace exceeds size limit")
                                    }
                                    buffer.write(chunk, 0, read)
                                }
                            }
                            val bytes = buffer.toByteArray()
                            val traceDir = File(ctx.filesDir, "watch_traces").apply { mkdirs() }
                            File(traceDir, "$safeUuid.csv").writeBytes(bytes)

                            val ack = DebugTraceAckPayload(
                                sessionUuid = safeUuid,
                                sha256Checksum = Sha256.hex(bytes),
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
                        } catch (_: Throwable) {
                            // Do not ack partial/corrupted transfers so Watch retains the CSV
                        } finally {
                            try {
                                channelClient.close(channel)
                            } catch (_: Throwable) {
                            }
                        }
                    }
                }
                .addOnFailureListener {
                    try {
                        channelClient.close(channel)
                    } catch (_: Throwable) {
                    }
                }
        } catch (_: Throwable) {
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
        val cmd = LaunchWatchCommand(
            prayerId = prayerId,
            prayerName = prayerName,
            targetRakats = targetRakats.coerceIn(1, 12),
            masbuqOffset = masbuqOffset.coerceIn(0, 3),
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
                try {
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", out)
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
            out.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    /** Resets persistent deduplicator & tombstones for clean unit test isolation. */
    fun resetDeduplicatorForTestsOrWipe() {
        SessionAuditRepository.resetDeduplicatorAndTombstonesForTests()
        _state.update { it.copy(liveMirror = null, syncedSessionCount = 0, receivedTraceCount = 0) }
    }

    /**
     * Clears transient mirror/counters and deletes local exported files & diagnostic traces.
     * Deliberately preserves persisted delete tombstones so Watch DataItems never resurrect wiped sessions.
     */
    fun clearAllSyncedStateAndFiles() {
        _state.update { it.copy(liveMirror = null, syncedSessionCount = 0, receivedTraceCount = 0) }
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
