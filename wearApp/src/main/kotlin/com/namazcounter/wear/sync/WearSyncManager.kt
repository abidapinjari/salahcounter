package com.namazcounter.wear.sync

import android.content.Context
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.namazcounter.domain.CalibrationProfile
import com.namazcounter.domain.CaptureSource
import com.namazcounter.domain.CorrectionEvent
import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.DebugTraceAckPayload
import com.namazcounter.domain.LiveMirrorPayload
import com.namazcounter.domain.PostureLabel
import com.namazcounter.domain.Sha256
import com.namazcounter.domain.SyncedSessionPayload
import com.namazcounter.domain.WearDataLayerPaths
import com.namazcounter.wear.session.ReviewDraft
import com.namazcounter.wear.session.WearCalibrationRecord
import com.namazcounter.wear.session.WearCalibrationStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * Standalone-safe Wear OS Data Layer publisher.
 *
 * All operations are strictly fire-and-forget / best-effort:
 * - If Phone is powered off or Bluetooth is disconnected, Watch sensing and local storage are NEVER blocked.
 * - Completed sessions use DataClient (`/rakaat/session/<id>`) with SHA-256 checksum and monotonic sequenceNumber
 *   so Google Play Services automatically syncs them whenever Phone reconnects.
 * - Live count mirroring uses MessageClient (`/rakaat/live_mirror`) best-effort.
 * - Opt-in diagnostic CSV transfer uses ChannelClient (`/rakaat/debug_trace/<id>`) and deletes the local
 *   CSV + meta file ONLY after Phone sends `/rakaat/debug_trace_ack`.
 */
object WearSyncManager {

    private const val KEY_PAYLOAD_JSON = "payload_json"
    private const val KEY_CHECKSUM = "sha256"
    private const val KEY_SEQUENCE = "seq"
    private const val KEY_UPDATED_AT = "updated_at_ms"
    private const val PREF_SYNC_SEQ_COUNTER = "wear_sync_seq_counter"
    internal const val NODE_CACHE_TTL_MS = 20_000L

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val sequenceLock = Any()
    private val sequenceCounter = AtomicLong(0L)
    private val nodeCacheLock = Any()
    private var cachedNodeIds: List<String> = emptyList()
    private var nodeCacheUpdatedAtMs: Long = -1L
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "WearSyncIoThread").apply { isDaemon = true }
    }

    internal fun resolveCachedNodeIds(nowMs: Long): List<String>? = synchronized(nodeCacheLock) {
        if (nodeCacheUpdatedAtMs >= 0L && (nowMs - nodeCacheUpdatedAtMs) in 0L until NODE_CACHE_TTL_MS) {
            cachedNodeIds
        } else {
            null
        }
    }

    internal fun updateNodeCache(nodeIds: List<String>, nowMs: Long) = synchronized(nodeCacheLock) {
        cachedNodeIds = nodeIds
        nodeCacheUpdatedAtMs = nowMs
    }

    fun invalidateNodeCache() = synchronized(nodeCacheLock) {
        cachedNodeIds = emptyList()
        nodeCacheUpdatedAtMs = -1L
    }

    private fun nextSequenceNumber(): Long = synchronized(sequenceLock) {
        if (sequenceCounter.get() == 0L) {
            val persisted = com.namazcounter.platform.AppPreferences
                .getString(PREF_SYNC_SEQ_COUNTER, "0")
                .toLongOrNull() ?: 0L
            sequenceCounter.set(persisted.coerceAtLeast(0L))
        }
        val next = sequenceCounter.incrementAndGet()
        com.namazcounter.platform.AppPreferences.setString(PREF_SYNC_SEQ_COUNTER, next.toString())
        next
    }

    /**
     * Pushes a completed & reviewed session (including non-destructive [CorrectionEvent]s and latest
     * [CalibrationProfile]) to Wear DataClient (`/rakaat/session/<id>`).
     */
    fun pushCompletedSession(
        context: Context,
        draft: ReviewDraft,
        timestampMillis: Long = System.currentTimeMillis(),
    ): SyncedSessionPayload {
        val calProfile = buildCalibrationProfile(WearCalibrationStore.load())
        val payload = buildSyncedSessionPayload(
            sessionId = draft.sessionId,
            sequenceNumber = nextSequenceNumber(),
            prayerId = draft.prayer.id,
            prayerName = if (draft.isTaraweeh && draft.taraweehSetIndex > 0) {
                "${draft.prayer.name} #${draft.taraweehSetIndex}"
            } else {
                draft.prayer.name
            },
            rawCompletedRakats = draft.rawCompletedRakats,
            completedRakats = draft.adjustedCompletedRakats,
            targetRakats = draft.targetRakats,
            missedRukuCount = draft.missedRukuCount,
            missedSujoodWarnings = draft.missedSujoodWarnings,
            confidence = draft.confidence,
            timestampMillis = timestampMillis,
            correctionEvents = draft.correctionEvents,
            calibrationProfile = calProfile,
            masbuqOffset = draft.masbuqOffset,
            taraweehSetNumber = if (draft.isTaraweeh) draft.taraweehSetIndex else 0,
            taraweehCumulativeRakats = if (draft.isTaraweeh) draft.taraweehCumulativeRakats else 0,
        )

        val appCtx = context.applicationContext
        ioExecutor.execute {
            try {
                val serialized = json.encodeToString(payload)
                val req = PutDataMapRequest.create(WearDataLayerPaths.sessionPath(payload.sessionId)).apply {
                    dataMap.putString(KEY_PAYLOAD_JSON, serialized)
                    dataMap.putString(KEY_CHECKSUM, payload.sha256Checksum)
                    dataMap.putLong(KEY_SEQUENCE, payload.sequenceNumber)
                    dataMap.putLong(KEY_UPDATED_AT, timestampMillis)
                }.asPutDataRequest().setUrgent()
                Wearable.getDataClient(appCtx).putDataItem(req)
            } catch (_: Throwable) {
                // Standalone offline Watch: swallow Play Services / Bluetooth unavailability cleanly
            }
        }
        return payload
    }

    /** Pure-Kotlin builder exposed for deterministic unit testing of checksum & sequence generation. */
    fun buildSyncedSessionPayload(
        sessionId: String,
        sequenceNumber: Long,
        prayerId: String,
        prayerName: String,
        rawCompletedRakats: Int,
        completedRakats: Int,
        targetRakats: Int,
        missedRukuCount: Int,
        missedSujoodWarnings: Int,
        confidence: CounterConfidence,
        timestampMillis: Long,
        correctionEvents: List<CorrectionEvent>,
        calibrationProfile: CalibrationProfile?,
        masbuqOffset: Int = 0,
        taraweehSetNumber: Int = 0,
        taraweehCumulativeRakats: Int = 0,
    ): SyncedSessionPayload = SyncedSessionPayload(
        sessionId = sessionId,
        sequenceNumber = sequenceNumber,
        prayerId = prayerId,
        prayerName = prayerName,
        rawCompletedRakats = rawCompletedRakats,
        completedRakats = completedRakats,
        targetRakats = targetRakats,
        missedRukuCount = missedRukuCount,
        missedSujoodWarnings = missedSujoodWarnings,
        captureSourceKey = CaptureSource.WATCH_WRIST.storageKey,
        confidenceKey = confidence.name,
        timestampMillis = timestampMillis,
        correctionEvents = correctionEvents,
        calibrationProfile = calibrationProfile,
        masbuqOffset = masbuqOffset,
        taraweehSetNumber = taraweehSetNumber,
        taraweehCumulativeRakats = taraweehCumulativeRakats,
    ).withComputedChecksum()

    /**
     * Publishes a newly saved [WearCalibrationRecord] immediately to Phone via Wear DataClient
     * (`/rakaat/config`) without waiting for the next completed prayer session.
     */
    fun pushCalibrationProfile(
        context: Context,
        record: WearCalibrationRecord,
    ): CalibrationProfile {
        val profile = requireNotNull(buildCalibrationProfile(record))
        val appCtx = context.applicationContext
        ioExecutor.execute {
            try {
                val serialized = json.encodeToString(profile)
                val checksum = Sha256.hex(serialized.encodeToByteArray())
                val req = PutDataMapRequest.create(WearDataLayerPaths.CONFIG_DATA_PATH).apply {
                    dataMap.putString(KEY_PAYLOAD_JSON, serialized)
                    dataMap.putString(KEY_CHECKSUM, checksum)
                    dataMap.putLong(KEY_UPDATED_AT, record.calibratedAtMs)
                }.asPutDataRequest().setUrgent()
                Wearable.getDataClient(appCtx).putDataItem(req)
            } catch (_: Throwable) {
                // Standalone offline Watch: swallow Play Services / Bluetooth unavailability cleanly
            }
        }
        return profile
    }

    /**
     * Best-effort live count mirror to connected Phone node via MessageClient (`/rakaat/live_mirror`).
     * Uses a 20-second node-ID cache to avoid polling Play Services `connectedNodes` every second.
     * Never blocks the sensor thread; Bluetooth drops are silently ignored.
     */
    fun sendLiveMirrorBestEffort(
        context: Context,
        sessionId: String,
        prayerId: String,
        prayerName: String,
        completedRakats: Int,
        targetRakats: Int,
        sajdasInCurrent: Int,
        posture: PostureLabel,
        confidence: CounterConfidence,
        isActive: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        taraweehSetNumber: Int = 0,
        taraweehCumulativeRakats: Int = 0,
    ) {
        val appCtx = context.applicationContext
        val payload = LiveMirrorPayload(
            sessionId = sessionId,
            prayerId = prayerId,
            prayerName = prayerName,
            completedRakats = completedRakats,
            targetRakats = targetRakats,
            sajdasInCurrent = sajdasInCurrent,
            postureLabel = posture.name,
            confidenceKey = confidence.name,
            isActive = isActive,
            updatedAtMs = nowMs,
            taraweehSetNumber = taraweehSetNumber,
            taraweehCumulativeRakats = taraweehCumulativeRakats,
        )
        ioExecutor.execute {
            try {
                val bytes = json.encodeToString(payload).encodeToByteArray()
                val messageClient = Wearable.getMessageClient(appCtx)
                val freshNodes = resolveCachedNodeIds(nowMs)
                if (freshNodes != null) {
                    for (nodeId in freshNodes) {
                        messageClient.sendMessage(nodeId, WearDataLayerPaths.LIVE_MIRROR_PATH, bytes)
                            .addOnFailureListener { invalidateNodeCache() }
                    }
                    return@execute
                }
                Wearable.getNodeClient(appCtx).connectedNodes
                    .addOnSuccessListener { nodes ->
                        val ids = nodes.map { it.id }
                        updateNodeCache(ids, System.currentTimeMillis())
                        for (nodeId in ids) {
                            messageClient.sendMessage(nodeId, WearDataLayerPaths.LIVE_MIRROR_PATH, bytes)
                                .addOnFailureListener { invalidateNodeCache() }
                        }
                    }
                    .addOnFailureListener {
                        invalidateNodeCache()
                    }
            } catch (_: Throwable) {
                // Best-effort only: Bluetooth drop NEVER affects Watch
            }
        }
    }

    /**
     * Transfers an opt-in recorded debug CSV + companion `.meta.json` file to Phone over ChannelClient
     * (`/rakaat/debug_trace/<uuid>` and `/rakaat/debug_trace/<uuid>.meta.json`).
     * Local files remain on Watch until Phone acknowledges with a verified SHA-256 via [handleDebugTraceAck].
     */
    fun transferDebugTraceBestEffort(
        context: Context,
        filesDir: File,
        sessionUuid: String,
    ) {
        if (!isSafeSessionUuid(sessionUuid)) return
        val recDir = File(filesDir, "debug_recordings")
        val csvFile = File(recDir, "$sessionUuid.csv")
        if (!csvFile.isFile) return
        val metaFile = File(recDir, "$sessionUuid.meta.json")
        val appCtx = context.applicationContext

        ioExecutor.execute {
            try {
                Wearable.getNodeClient(appCtx).connectedNodes.addOnSuccessListener { nodes ->
                    val targetNode = nodes.firstOrNull() ?: return@addOnSuccessListener
                    val channelClient = Wearable.getChannelClient(appCtx)
                    // Upload companion metadata first (if present) so Phone has context alongside CSV
                    if (metaFile.isFile) {
                        streamFileOverChannel(
                            channelClient = channelClient,
                            nodeId = targetNode.id,
                            channelPath = WearDataLayerPaths.debugTracePath("$sessionUuid.meta.json"),
                            sourceFile = metaFile,
                        )
                    }
                    streamFileOverChannel(
                        channelClient = channelClient,
                        nodeId = targetNode.id,
                        channelPath = WearDataLayerPaths.debugTracePath(sessionUuid),
                        sourceFile = csvFile,
                    )
                }
            } catch (_: Throwable) {
                // Best-effort only
            }
        }
    }

    private fun streamFileOverChannel(
        channelClient: com.google.android.gms.wearable.ChannelClient,
        nodeId: String,
        channelPath: String,
        sourceFile: File,
    ) {
        channelClient.openChannel(nodeId, channelPath).addOnSuccessListener { channel ->
            channelClient.getOutputStream(channel)
                .addOnSuccessListener { out ->
                    ioExecutor.execute {
                        try {
                            out.use { stream ->
                                sourceFile.inputStream().use { input -> input.copyTo(stream) }
                            }
                        } catch (_: Throwable) {
                            // Keep local file untouched until acknowledged
                        } finally {
                            channelClient.close(channel)
                        }
                    }
                }
                .addOnFailureListener {
                    channelClient.close(channel)
                }
        }
    }

    /**
     * Auto-deletes transferred debug CSV + meta files on Watch after receiving Phone's ack payload.
     * Strictly requires a non-blank SHA-256 checksum matching the local CSV before deleting.
     */
    fun handleDebugTraceAck(filesDir: File, ack: DebugTraceAckPayload): Boolean {
        val uuid = ack.sessionUuid
        if (!isSafeSessionUuid(uuid) || ack.sha256Checksum.isBlank()) {
            return false
        }
        val dir = File(filesDir, "debug_recordings")
        val csvFile = File(dir, "$uuid.csv")
        val metaFile = File(dir, "$uuid.meta.json")
        if (!csvFile.isFile) return false
        val actualHash = Sha256.hex(csvFile.readBytes())
        if (!actualHash.equals(ack.sha256Checksum.trim(), ignoreCase = true)) {
            return false
        }
        val deletedCsv = csvFile.delete()
        if (metaFile.isFile) {
            metaFile.delete()
        }
        return deletedCsv
    }

    internal fun isSafeSessionUuid(uuid: String): Boolean =
        uuid.isNotBlank() &&
            !uuid.contains('/') &&
            !uuid.contains('\\') &&
            !uuid.contains("..") &&
            uuid.all { it.isLetterOrDigit() || it == '-' || it == '_' }

    private fun buildCalibrationProfile(record: WearCalibrationRecord?): CalibrationProfile? {
        if (record == null) return null
        return CalibrationProfile.fromCalibration(
            profileId = "wear_cal_${record.calibratedAtMs}",
            source = CaptureSource.WATCH_WRIST,
            baselineGravity = record.anchors.qiyam,
            calibratedAtMs = record.calibratedAtMs,
            wristSide = record.wristSide,
            crownOrientation = record.crownOrientation,
            handStyle = record.anchors.handStyle,
            anchors = record.anchors,
        )
    }
}
