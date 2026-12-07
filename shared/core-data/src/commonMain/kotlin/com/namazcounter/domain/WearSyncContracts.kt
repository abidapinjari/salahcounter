package com.namazcounter.domain

import com.namazcounter.platform.AppPreferences
import com.namazcounter.platform.PlatformLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Canonical Google Play Services Wearable Data Layer paths shared between Phone (`:composeApp`)
 * and Wear OS (`:wearApp`). Zero network/internet dependency — peer-to-peer local transport only.
 */
object WearDataLayerPaths {
    const val SESSION_DATA_PREFIX = "/rakaat/session/"
    const val CONFIG_DATA_PATH = "/rakaat/config"
    const val LIVE_MIRROR_PATH = "/rakaat/live_mirror"
    const val LAUNCH_WATCH_PATH = "/rakaat/launch_watch"
    const val CALIBRATION_COACH_PATH = "/rakaat/calibration_coach"
    const val DEBUG_TRACE_CHANNEL_PREFIX = "/rakaat/debug_trace/"
    const val DEBUG_TRACE_ACK_PATH = "/rakaat/debug_trace_ack"

    fun sessionPath(sessionId: String): String = "$SESSION_DATA_PREFIX$sessionId"
    fun debugTracePath(sessionUuid: String): String = "$DEBUG_TRACE_CHANNEL_PREFIX$sessionUuid"
}

/**
 * Pure-Kotlin SHA-256 implementation (RFC 6234) so integrity checksums work identically across
 * Android, Wear OS, iOS, and JVM host tests without platform-specific crypto wrappers.
 */
object Sha256 {
    private val K = intArrayOf(
        0x428a2f98, 0x71374491, 0xb5c0fbcf.toInt(), 0xe9b5dba5.toInt(),
        0x3956c25b, 0x59f111f1, 0x923f82a4.toInt(), 0xab1c5ed5.toInt(),
        0xd807aa98.toInt(), 0x12835b01, 0x243185be, 0x550c7dc3,
        0x72be5d74, 0x80deb1fe.toInt(), 0x9bdc06a7.toInt(), 0xc19bf174.toInt(),
        0xe49b69c1.toInt(), 0xefbe4786.toInt(), 0x0fc19dc6, 0x240ca1cc,
        0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152.toInt(), 0xa831c66d.toInt(), 0xb00327c8.toInt(), 0xbf597fc7.toInt(),
        0xc6e00bf3.toInt(), 0xd5a79147.toInt(), 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13,
        0x650a7354, 0x766a0abb, 0x81c2c92e.toInt(), 0x92722c85.toInt(),
        0xa2bfe8a1.toInt(), 0xa81a664b.toInt(), 0xc24b8b70.toInt(), 0xc76c51a3.toInt(),
        0xd192e819.toInt(), 0xd6990624.toInt(), 0xf40e3585.toInt(), 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5,
        0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814.toInt(), 0x8cc70208.toInt(),
        0x90befffa.toInt(), 0xa4506ceb.toInt(), 0xbef9a3f7.toInt(), 0xc67178f2.toInt(),
    )

    private val HEX = "0123456789abcdef".toCharArray()

    fun hex(text: String): String = hex(text.encodeToByteArray())

    fun hex(input: ByteArray): String {
        val digest = digest(input)
        val out = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            out[i * 2] = HEX[v ushr 4]
            out[i * 2 + 1] = HEX[v and 0x0F]
        }
        return out.concatToString()
    }

    fun digest(input: ByteArray): ByteArray {
        val bitLen = input.size.toLong() * 8L
        val paddedLen = ((input.size + 9 + 63) / 64) * 64
        val padded = ByteArray(paddedLen)
        input.copyInto(padded)
        padded[input.size] = 0x80.toByte()
        for (i in 0 until 8) {
            padded[paddedLen - 1 - i] = ((bitLen ushr (i * 8)) and 0xFFL).toByte()
        }

        var h0 = 0x6a09e667
        var h1 = 0xbb67ae85.toInt()
        var h2 = 0x3c6ef372
        var h3 = 0xa54ff53a.toInt()
        var h4 = 0x510e527f
        var h5 = 0x9b05688c.toInt()
        var h6 = 0x1f83d9ab
        var h7 = 0x5be0cd19

        val w = IntArray(64)
        var offset = 0
        while (offset < paddedLen) {
            for (i in 0 until 16) {
                val base = offset + i * 4
                w[i] = ((padded[base].toInt() and 0xFF) shl 24) or
                    ((padded[base + 1].toInt() and 0xFF) shl 16) or
                    ((padded[base + 2].toInt() and 0xFF) shl 8) or
                    (padded[base + 3].toInt() and 0xFF)
            }
            for (i in 16 until 64) {
                val s0 = ror(w[i - 15], 7) xor ror(w[i - 15], 18) xor (w[i - 15] ushr 3)
                val s1 = ror(w[i - 2], 17) xor ror(w[i - 2], 19) xor (w[i - 2] ushr 10)
                w[i] = w[i - 16] + s0 + w[i - 7] + s1
            }

            var a = h0; var b = h1; var c = h2; var d = h3
            var e = h4; var f = h5; var g = h6; var h = h7

            for (i in 0 until 64) {
                val s1 = ror(e, 6) xor ror(e, 11) xor ror(e, 25)
                val ch = (e and f) xor (e.inv() and g)
                val temp1 = h + s1 + ch + K[i] + w[i]
                val s0 = ror(a, 2) xor ror(a, 13) xor ror(a, 22)
                val maj = (a and b) xor (a and c) xor (b and c)
                val temp2 = s0 + maj

                h = g; g = f; f = e; e = d + temp1
                d = c; c = b; b = a; a = temp1 + temp2
            }

            h0 += a; h1 += b; h2 += c; h3 += d
            h4 += e; h5 += f; h6 += g; h7 += h
            offset += 64
        }

        val out = ByteArray(32)
        val hs = intArrayOf(h0, h1, h2, h3, h4, h5, h6, h7)
        for (i in 0 until 8) {
            out[i * 4] = (hs[i] ushr 24).toByte()
            out[i * 4 + 1] = (hs[i] ushr 16).toByte()
            out[i * 4 + 2] = (hs[i] ushr 8).toByte()
            out[i * 4 + 3] = hs[i].toByte()
        }
        return out
    }

    private fun ror(v: Int, bits: Int): Int = (v ushr bits) or (v shl (32 - bits))
}

/**
 * Completed prayer session synced over Wear DataClient (`/rakaat/session/<id>`),
 * carrying non-destructive [CorrectionEvent]s, optional [CalibrationProfile], and SHA-256 integrity checksum.
 */
@Serializable
data class SyncedSessionPayload(
    val sessionId: String,
    val sequenceNumber: Long,
    val prayerId: String,
    val prayerName: String,
    val rawCompletedRakats: Int,
    val completedRakats: Int,
    val targetRakats: Int,
    val missedRukuCount: Int = 0,
    val missedSujoodWarnings: Int = 0,
    val captureSourceKey: String = CaptureSource.WATCH_WRIST.storageKey,
    val confidenceKey: String = CounterConfidence.HIGH.name,
    val timestampMillis: Long,
    val correctionEvents: List<CorrectionEvent> = emptyList(),
    val calibrationProfile: CalibrationProfile? = null,
    val schemaVersion: Int = 1,
    val sha256Checksum: String = "",
    val masbuqOffset: Int = 0,
    val taraweehSetNumber: Int = 0,
    val taraweehCumulativeRakats: Int = 0,
) {
    /** Canonical payload string excluding [sha256Checksum] for deterministic SHA-256 computation. */
    fun canonicalChecksumInput(): String = buildString {
        append(sessionId).append('|')
        append(sequenceNumber).append('|')
        append(prayerId).append('|')
        append(prayerName).append('|')
        append(rawCompletedRakats).append('|')
        append(completedRakats).append('|')
        append(targetRakats).append('|')
        append(missedRukuCount).append('|')
        append(missedSujoodWarnings).append('|')
        append(captureSourceKey).append('|')
        append(confidenceKey).append('|')
        append(timestampMillis).append('|')
        append(schemaVersion).append('|')
        append(masbuqOffset).append('|')
        append(taraweehSetNumber).append('|')
        append(taraweehCumulativeRakats).append('|')
        correctionEvents.forEach { ev ->
            append(ev.eventId).append(':')
                .append(ev.sessionId).append(':')
                .append(ev.timestampMs).append(':')
                .append(ev.deltaRakats).append(':')
                .append(ev.previousCompleted).append(':')
                .append(ev.newCompleted).append(':')
                .append(ev.reason).append(';')
        }
        append('|')
        calibrationProfile?.let { cp ->
            append(cp.profileId).append(':')
                .append(cp.calibratedAtMs).append(':')
                .append(cp.captureSourceKey).append(':')
                .append(cp.wristSideKey.orEmpty()).append(':')
                .append(cp.crownOrientationKey.orEmpty()).append(':')
                .append(cp.handStyleKey.orEmpty()).append(':')
                .append(cp.baselineGravityX.canonicalBits()).append(':')
                .append(cp.baselineGravityY.canonicalBits()).append(':')
                .append(cp.baselineGravityZ.canonicalBits()).append(':')
                .append(cp.qiyamX.canonicalBitsOrEmpty()).append(':')
                .append(cp.qiyamY.canonicalBitsOrEmpty()).append(':')
                .append(cp.qiyamZ.canonicalBitsOrEmpty()).append(':')
                .append(cp.rukuX.canonicalBitsOrEmpty()).append(':')
                .append(cp.rukuY.canonicalBitsOrEmpty()).append(':')
                .append(cp.rukuZ.canonicalBitsOrEmpty()).append(':')
                .append(cp.sajdaX.canonicalBitsOrEmpty()).append(':')
                .append(cp.sajdaY.canonicalBitsOrEmpty()).append(':')
                .append(cp.sajdaZ.canonicalBitsOrEmpty()).append(':')
                .append(cp.jalsaX.canonicalBitsOrEmpty()).append(':')
                .append(cp.jalsaY.canonicalBitsOrEmpty()).append(':')
                .append(cp.jalsaZ.canonicalBitsOrEmpty())
        }
    }

    /**
     * Pre-`ca96461` legacy v1 canonical string (without `masbuqOffset`, `taraweehSetNumber`,
     * `taraweehCumulativeRakats`, and expanded `CorrectionEvent`/`CalibrationProfile` fields)
     * used as a backward-compatible fallback for payloads synced from older Watch builds.
     */
    internal fun legacyV1CanonicalChecksumInput(): String = buildString {
        append(sessionId).append('|')
        append(sequenceNumber).append('|')
        append(prayerId).append('|')
        append(prayerName).append('|')
        append(rawCompletedRakats).append('|')
        append(completedRakats).append('|')
        append(targetRakats).append('|')
        append(missedRukuCount).append('|')
        append(missedSujoodWarnings).append('|')
        append(captureSourceKey).append('|')
        append(confidenceKey).append('|')
        append(timestampMillis).append('|')
        append(schemaVersion).append('|')
        correctionEvents.forEach { ev ->
            append(ev.eventId).append(':')
                .append(ev.deltaRakats).append(':')
                .append(ev.newCompleted).append(';')
        }
        append('|')
        calibrationProfile?.let { cp ->
            append(cp.profileId).append(':')
                .append(cp.calibratedAtMs).append(':')
                .append(cp.wristSideKey.orEmpty()).append(':')
                .append(cp.crownOrientationKey.orEmpty()).append(':')
                .append(cp.handStyleKey.orEmpty())
        }
    }

    fun withComputedChecksum(): SyncedSessionPayload =
        copy(sha256Checksum = Sha256.hex(canonicalChecksumInput()))

    fun hasValidChecksum(): Boolean {
        if (sha256Checksum.isBlank()) return false
        if (sha256Checksum.equals(Sha256.hex(canonicalChecksumInput()), ignoreCase = true)) {
            return true
        }
        val isLegacyV1Compatible = schemaVersion <= 1 &&
            masbuqOffset == 0 &&
            taraweehSetNumber == 0 &&
            taraweehCumulativeRakats == 0 &&
            calibrationProfile?.watchAnchorsOrNull() == null
        return isLegacyV1Compatible &&
            sha256Checksum.equals(Sha256.hex(legacyV1CanonicalChecksumInput()), ignoreCase = true)
    }

    private fun Float.canonicalBits(): Int = if (this == 0f) 0 else toBits()
    private fun Float?.canonicalBitsOrEmpty(): String = this?.canonicalBits()?.toString() ?: ""
}

/**
 * Best-effort live read-only mirror frame sent from Watch to Phone via MessageClient (`/rakaat/live_mirror`).
 * Bluetooth disconnects never affect Watch tracking or local persistence.
 */
@Serializable
data class LiveMirrorPayload(
    val sessionId: String,
    val prayerId: String,
    val prayerName: String,
    val completedRakats: Int,
    val targetRakats: Int,
    val sajdasInCurrent: Int = 0,
    val postureLabel: String = PostureLabel.UNKNOWN.name,
    val confidenceKey: String = CounterConfidence.HIGH.name,
    val isActive: Boolean = true,
    val updatedAtMs: Long,
    val taraweehSetNumber: Int = 0,
    val taraweehCumulativeRakats: Int = 0,
)

/**
 * Launch command sent from Phone to Watch (`/rakaat/launch_watch`).
 */
@Serializable
data class LaunchWatchCommand(
    val prayerId: String,
    val prayerName: String,
    val targetRakats: Int,
    val masbuqOffset: Int = 0,
    val sentAtMs: Long,
)

/**
 * Acknowledgement sent from Phone to Watch (`/rakaat/debug_trace_ack`) after storing an opt-in
 * ChannelClient diagnostic CSV trace, triggering automatic deletion of the trace on Watch.
 */
@Serializable
data class DebugTraceAckPayload(
    val sessionUuid: String,
    val sha256Checksum: String,
    val receivedAtMs: Long,
)

/**
 * Outcome of validating and deduplicating an incoming [SyncedSessionPayload].
 */
enum class SessionSyncDecision {
    ACCEPTED,
    DUPLICATE_OR_STALE,
    DELETED_TOMBSTONE,
    INVALID_CHECKSUM,
}

/**
 * Shared compact [Json] configuration reused across Phone and Watch sync/storage layers to avoid
 * repeated per-class [Json] instantiation overhead.
 */
val SharedSyncJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/**
 * Shared pretty-printed [Json] configuration used for human-readable local history exports.
 */
internal val SharedPrettyJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = true
}

/**
 * Thread-safe deduplicator for synced Watch sessions by `(sessionId, sequenceNumber)` and
 * deleted-session tombstones, with optional durable persistence in [AppPreferences] so
 * app restarts and `pullExistingDataItems()` never resurrect deleted sessions or overwrite user edits.
 */
class SessionSequenceDeduplicator(
    private val maxTrackedSessions: Int = 512,
    private val persistToPreferences: Boolean = false,
    private val sequencePrefsKey: String = DEFAULT_SEQUENCES_KEY,
    private val tombstonePrefsKey: String = DEFAULT_TOMBSTONES_KEY,
    private val maxTombstones: Int = 4096,
) {
    private val lock = PlatformLock()
    private val json = SharedSyncJson
    private val highestSequenceBySession = LinkedHashMap<String, Long>()
    private val deletedTombstones = LinkedHashSet<String>()
    private var isLoaded = !persistToPreferences

    private fun normalizeKey(sessionId: String): String = PrayerHistoryRepository.sanitizeId(sessionId)

    private fun ensureLoadedLocked() {
        if (isLoaded) return
        isLoaded = true
        highestSequenceBySession.clear()
        deletedTombstones.clear()
        val rawSeq = AppPreferences.getString(sequencePrefsKey, "")
        if (rawSeq.isNotBlank()) {
            try {
                val decoded = json.decodeFromString<Map<String, Long>>(rawSeq)
                decoded.forEach { (k, v) ->
                    val nk = normalizeKey(k)
                    if (nk.isNotBlank()) highestSequenceBySession[nk] = v
                }
            } catch (_: Throwable) {
                // Ignore corrupt legacy entry gracefully
            }
        }
        val rawTombs = AppPreferences.getString(tombstonePrefsKey, "")
        if (rawTombs.isNotBlank()) {
            try {
                val decoded = json.decodeFromString<List<String>>(rawTombs)
                decoded.forEach {
                    val nk = normalizeKey(it)
                    if (nk.isNotBlank()) deletedTombstones.add(nk)
                }
            } catch (_: Throwable) {
                // Ignore corrupt legacy entry gracefully
            }
        }
    }

    private fun persistLocked() {
        if (!persistToPreferences) return
        AppPreferences.setString(sequencePrefsKey, json.encodeToString(highestSequenceBySession.toMap()))
        AppPreferences.setString(tombstonePrefsKey, json.encodeToString(deletedTombstones.toList()))
    }

    fun evaluate(payload: SyncedSessionPayload): SessionSyncDecision = lock.withLock {
        ensureLoadedLocked()
        val safeId = normalizeKey(payload.sessionId)
        if (safeId.isBlank() || payload.sequenceNumber < 0L) {
            return@withLock SessionSyncDecision.INVALID_CHECKSUM
        }
        if (!payload.hasValidChecksum()) {
            return@withLock SessionSyncDecision.INVALID_CHECKSUM
        }
        if (deletedTombstones.contains(safeId)) {
            return@withLock SessionSyncDecision.DELETED_TOMBSTONE
        }
        val prevSeq = highestSequenceBySession[safeId]
        if (prevSeq != null && payload.sequenceNumber <= prevSeq) {
            return@withLock SessionSyncDecision.DUPLICATE_OR_STALE
        }
        highestSequenceBySession[safeId] = payload.sequenceNumber
        while (highestSequenceBySession.size > maxTrackedSessions) {
            val oldestKey = highestSequenceBySession.keys.firstOrNull() ?: break
            highestSequenceBySession.remove(oldestKey)
        }
        persistLocked()
        SessionSyncDecision.ACCEPTED
    }

    /** Records a permanent tombstone so future DataClient pulls never resurrect a deleted session. */
    fun recordTombstone(sessionId: String) = lock.withLock {
        val safeId = normalizeKey(sessionId)
        if (safeId.isBlank()) return@withLock
        ensureLoadedLocked()
        deletedTombstones.add(safeId)
        while (deletedTombstones.size > maxTombstones) {
            val oldest = deletedTombstones.firstOrNull() ?: break
            deletedTombstones.remove(oldest)
        }
        persistLocked()
    }

    fun recordTombstones(sessionIds: Collection<String>) = lock.withLock {
        if (sessionIds.isEmpty()) return@withLock
        ensureLoadedLocked()
        var changed = false
        for (id in sessionIds) {
            val safeId = normalizeKey(id)
            if (safeId.isNotBlank() && deletedTombstones.add(safeId)) {
                changed = true
            }
        }
        while (deletedTombstones.size > maxTombstones) {
            val oldest = deletedTombstones.firstOrNull() ?: break
            deletedTombstones.remove(oldest)
        }
        if (changed) {
            persistLocked()
        }
    }

    fun isTombstoned(sessionId: String): Boolean = lock.withLock {
        ensureLoadedLocked()
        val safeId = normalizeKey(sessionId)
        safeId.isNotBlank() && deletedTombstones.contains(safeId)
    }

    fun highestSequenceFor(sessionId: String): Long? = lock.withLock {
        ensureLoadedLocked()
        highestSequenceBySession[normalizeKey(sessionId)]
    }

    fun reloadFromStorage() = lock.withLock {
        if (!persistToPreferences) return@withLock
        isLoaded = false
        ensureLoadedLocked()
    }

    fun clear(clearTombstones: Boolean = true) = lock.withLock {
        ensureLoadedLocked()
        highestSequenceBySession.clear()
        if (clearTombstones) {
            deletedTombstones.clear()
        }
        persistLocked()
    }

    companion object {
        const val DEFAULT_SEQUENCES_KEY = "wear_sync_dedup_sequences_v1"
        const val DEFAULT_TOMBSTONES_KEY = "wear_sync_deleted_tombstones_v1"
    }
}

/**
 * Non-destructive per-session audit metadata persisted alongside [PrayerHistoryRepository]
 * without altering legacy [PrayerHistoryRecord] serialization or tests.
 */
@Serializable
data class SessionAuditMetadata(
    val sessionId: String,
    val captureSourceKey: String = CaptureSource.CAMERA.storageKey,
    val confidenceKey: String = CounterConfidence.HIGH.name,
    val rawCompletedRakats: Int = 0,
    val masbuqOffset: Int = 0,
    val isManualEntry: Boolean = false,
    val correctionEvents: List<CorrectionEvent> = emptyList(),
    val taraweehSetNumber: Int = 0,
    val taraweehCumulativeRakats: Int = 0,
) {
    fun captureSource(): CaptureSource = CaptureSource.fromStorageKey(captureSourceKey)

    fun confidence(): CounterConfidence =
        CounterConfidence.entries.firstOrNull { it.name == confidenceKey } ?: CounterConfidence.HIGH
}

/**
 * Serializable export container for full offline JSON export of local history + audit records.
 */
@Serializable
data class HistoryExportBundle(
    val exportedAtMs: Long,
    val schemaVersion: Int = 1,
    val sessions: List<HistoryExportRow>,
)

@Serializable
data class HistoryExportRow(
    val sessionId: String,
    val prayerName: String,
    val completedRakats: Int,
    val targetRakats: Int,
    val rawCompletedRakats: Int,
    val missedRukuCount: Int,
    val captureSource: String,
    val confidence: String,
    val isManualEntry: Boolean,
    val timestampMillis: Long,
    val dateLabel: String,
    val timeLabel: String,
    val correctionEvents: List<CorrectionEvent> = emptyList(),
)

/**
 * Thread-safe cross-platform local repository for session audit trails, persistent Watch-sync
 * deduplication & deletion tombstones, Watch-synced [CalibrationProfile]s, opt-in diagnostics
 * toggle (OFF by default), and JSON/CSV history export.
 */
object SessionAuditRepository {
    private const val KEY_AUDIT_MAP = "session_audit_metadata_json"
    private const val KEY_SYNCED_CALIBRATION = "synced_watch_calibration_profile_json"
    private const val KEY_OPT_IN_DIAGNOSTICS = "opt_in_diagnostics_enabled"

    private val lock = PlatformLock()
    private val json = SharedPrettyJson

    /**
     * AppPreferences-backed deduplicator & deletion-tombstone registry shared across restarts.
     */
    val persistentDeduplicator = SessionSequenceDeduplicator(persistToPreferences = true)

    private var isLoaded = false
    private val metadataById = LinkedHashMap<String, SessionAuditMetadata>()
    private val _metadata = MutableStateFlow<Map<String, SessionAuditMetadata>>(emptyMap())
    private val _syncedCalibrationProfile = MutableStateFlow<CalibrationProfile?>(null)

    val metadata: StateFlow<Map<String, SessionAuditMetadata>>
        get() {
            lock.withLock { ensureLoadedLocked() }
            return _metadata.asStateFlow()
        }

    val syncedCalibrationProfile: StateFlow<CalibrationProfile?>
        get() {
            lock.withLock { ensureLoadedLocked() }
            return _syncedCalibrationProfile.asStateFlow()
        }

    private fun ensureLoadedLocked() {
        if (isLoaded) return
        isLoaded = true
        metadataById.clear()
        val raw = AppPreferences.getString(KEY_AUDIT_MAP, "")
        if (raw.isNotBlank()) {
            try {
                val list = json.decodeFromString<List<SessionAuditMetadata>>(raw)
                list.forEach {
                    val safeId = PrayerHistoryRepository.sanitizeId(it.sessionId)
                    if (safeId.isNotBlank()) {
                        metadataById[safeId] = it.copy(sessionId = safeId)
                    }
                }
            } catch (_: Throwable) {
                // Ignore corrupt legacy entry gracefully
            }
        }
        _metadata.value = metadataById.toMap()
        _syncedCalibrationProfile.value = decodeCalibrationLocked()
    }

    private fun decodeCalibrationLocked(): CalibrationProfile? {
        val raw = AppPreferences.getString(KEY_SYNCED_CALIBRATION, "")
        if (raw.isBlank()) return null
        return try {
            json.decodeFromString<CalibrationProfile>(raw)
        } catch (_: Throwable) {
            null
        }
    }

    private fun persistLocked() {
        val list = metadataById.values.toList().takeLast(500)
        AppPreferences.setString(KEY_AUDIT_MAP, json.encodeToString(list))
        _metadata.value = metadataById.toMap()
    }

    fun upsertAudit(audit: SessionAuditMetadata) = lock.withLock {
        ensureLoadedLocked()
        val safeId = PrayerHistoryRepository.sanitizeId(audit.sessionId)
        if (safeId.isBlank()) return@withLock
        metadataById[safeId] = audit.copy(sessionId = safeId)
        persistLocked()
    }

    fun getAudit(sessionId: String): SessionAuditMetadata? = lock.withLock {
        ensureLoadedLocked()
        metadataById[PrayerHistoryRepository.sanitizeId(sessionId)]
    }

    /**
     * Deletes audit metadata for [sessionId]. When [recordTombstone] is true (default), also
     * records a persistent tombstone so Watch DataClient pulls on future restarts never resurrect it.
     */
    fun deleteAudit(sessionId: String, recordTombstone: Boolean = true) = lock.withLock {
        ensureLoadedLocked()
        val safeId = PrayerHistoryRepository.sanitizeId(sessionId)
        val removed = metadataById.remove(safeId) != null
        if (removed) {
            persistLocked()
        }
        if (recordTombstone && safeId.isNotBlank()) {
            persistentDeduplicator.recordTombstone(safeId)
        }
    }

    /**
     * Atomically deletes a prayer session from history + audit metadata and records a persistent
     * tombstone so `pullExistingDataItems()` on next restart never resurrects it.
     */
    fun deleteSessionWithTombstone(sessionId: String) = lock.withLock {
        val safeId = PrayerHistoryRepository.sanitizeId(sessionId)
        PrayerHistoryRepository.deleteSession(safeId)
        deleteAudit(safeId, recordTombstone = true)
    }

    fun saveSyncedCalibrationProfile(profile: CalibrationProfile) = lock.withLock {
        ensureLoadedLocked()
        AppPreferences.setString(KEY_SYNCED_CALIBRATION, json.encodeToString(profile))
        _syncedCalibrationProfile.value = profile
    }

    fun loadSyncedCalibrationProfile(): CalibrationProfile? = lock.withLock {
        ensureLoadedLocked()
        val decoded = decodeCalibrationLocked()
        _syncedCalibrationProfile.value = decoded
        decoded
    }

    /** Opt-in diagnostics toggle (STRICTLY OFF by default). */
    fun isOptInDiagnosticsEnabled(): Boolean = lock.withLock {
        AppPreferences.getBoolean(KEY_OPT_IN_DIAGNOSTICS, false)
    }

    fun setOptInDiagnosticsEnabled(enabled: Boolean) = lock.withLock {
        AppPreferences.setBoolean(KEY_OPT_IN_DIAGNOSTICS, enabled)
    }

    /**
     * Applies a verified [SyncedSessionPayload] into both [PrayerHistoryRepository] and [SessionAuditRepository].
     * Defaults to [persistentDeduplicator] so sequence numbers & tombstones survive process restarts.
     */
    fun applySyncedSession(
        payload: SyncedSessionPayload,
        deduplicator: SessionSequenceDeduplicator = persistentDeduplicator,
    ): SessionSyncDecision = lock.withLock {
        val decision = deduplicator.evaluate(payload)
        if (decision != SessionSyncDecision.ACCEPTED) return@withLock decision

        val safeId = PrayerHistoryRepository.sanitizeId(payload.sessionId)
        if (payload.completedRakats > 0) {
            PrayerHistoryRepository.upsertSession(
                sessionId = safeId,
                prayerName = payload.prayerName,
                completedRakats = payload.completedRakats,
                targetRakats = payload.targetRakats,
                missedRukuCount = payload.missedRukuCount,
                timestampMillis = payload.timestampMillis,
            )
            upsertAudit(
                SessionAuditMetadata(
                    sessionId = safeId,
                    captureSourceKey = payload.captureSourceKey,
                    confidenceKey = payload.confidenceKey,
                    rawCompletedRakats = payload.rawCompletedRakats,
                    masbuqOffset = payload.masbuqOffset,
                    isManualEntry = false,
                    correctionEvents = payload.correctionEvents,
                    taraweehSetNumber = payload.taraweehSetNumber,
                    taraweehCumulativeRakats = payload.taraweehCumulativeRakats,
                ),
            )
        } else {
            // Do not leave orphan audit metadata if completedRakats <= 0
            PrayerHistoryRepository.deleteSession(safeId)
            deleteAudit(safeId, recordTombstone = false)
        }
        payload.calibrationProfile?.let { saveSyncedCalibrationProfile(it) }
        SessionSyncDecision.ACCEPTED
    }

    /** Exports all local prayer history + audit metadata as deterministic formatted JSON. */
    fun exportHistoryAsJson(nowMs: Long): String = lock.withLock {
        ensureLoadedLocked()
        val rows = PrayerHistoryRepository.getAll().map { rec ->
            val audit = metadataById[rec.id]
            HistoryExportRow(
                sessionId = rec.id,
                prayerName = rec.prayerName,
                completedRakats = rec.completedRakats,
                targetRakats = rec.targetRakats,
                rawCompletedRakats = audit?.rawCompletedRakats ?: rec.completedRakats,
                missedRukuCount = rec.missedRukuCount,
                captureSource = audit?.captureSourceKey ?: CaptureSource.CAMERA.storageKey,
                confidence = audit?.confidenceKey ?: CounterConfidence.HIGH.name,
                isManualEntry = audit?.isManualEntry ?: false,
                timestampMillis = rec.timestampMillis,
                dateLabel = rec.dateLabel,
                timeLabel = rec.timeLabel,
                correctionEvents = audit?.correctionEvents ?: emptyList(),
            )
        }
        json.encodeToString(HistoryExportBundle(exportedAtMs = nowMs, sessions = rows))
    }

    /** Exports all local prayer history + audit metadata as RFC-4180 CSV with formula-injection neutralization. */
    fun exportHistoryAsCsv(): String = lock.withLock {
        ensureLoadedLocked()
        val sb = StringBuilder()
        sb.appendLine("session_id,prayer_name,completed_rakats,target_rakats,raw_completed_rakats,missed_ruku,source,confidence,manual_entry,corrections_count,timestamp_ms,date,time")
        for (rec in PrayerHistoryRepository.getAll()) {
            val audit = metadataById[rec.id]
            sb.append(csvEscape(rec.id)).append(',')
                .append(csvEscape(rec.prayerName)).append(',')
                .append(rec.completedRakats).append(',')
                .append(rec.targetRakats).append(',')
                .append(audit?.rawCompletedRakats ?: rec.completedRakats).append(',')
                .append(rec.missedRukuCount).append(',')
                .append(csvEscape(audit?.captureSourceKey ?: CaptureSource.CAMERA.storageKey)).append(',')
                .append(csvEscape(audit?.confidenceKey ?: CounterConfidence.HIGH.name)).append(',')
                .append(audit?.isManualEntry ?: false).append(',')
                .append(audit?.correctionEvents?.size ?: 0).append(',')
                .append(rec.timestampMillis).append(',')
                .append(csvEscape(rec.dateLabel)).append(',')
                .appendLine(csvEscape(rec.timeLabel))
        }
        sb.toString()
    }

    /**
     * Deletes local prayer history and audit metadata ONLY (recording Watch tombstones so cleared
     * sessions are not resurrected), while preserving Watch calibration profile and diagnostics settings.
     */
    fun clearHistoryOnly() = lock.withLock {
        ensureLoadedLocked()
        val idsToTombstone = LinkedHashSet<String>()
        PrayerHistoryRepository.getAll().forEach { idsToTombstone.add(it.id) }
        idsToTombstone.addAll(metadataById.keys)
        if (idsToTombstone.isNotEmpty()) {
            persistentDeduplicator.recordTombstones(idsToTombstone)
        }
        PrayerHistoryRepository.clearAll()
        metadataById.clear()
        AppPreferences.setString(KEY_AUDIT_MAP, "")
        _metadata.value = emptyMap()
    }

    /**
     * Deletes ALL local prayer history, audit metadata, synced profiles, and opt-in diagnostics toggle.
     * Records tombstones for all cleared session IDs before wiping so Watch DataClient items
     * cannot resurrect deleted sessions on the next app launch.
     */
    fun clearAllLocalData() = lock.withLock {
        clearHistoryOnly()
        AppPreferences.setString(KEY_SYNCED_CALIBRATION, "")
        AppPreferences.setBoolean(KEY_OPT_IN_DIAGNOSTICS, false)
        _syncedCalibrationProfile.value = null
    }

    /** Clears persistent deduplicator & tombstones (for deterministic unit test isolation only). */
    fun resetDeduplicatorAndTombstonesForTests() = lock.withLock {
        persistentDeduplicator.clear(clearTombstones = true)
    }

    fun reloadFromStorage() = lock.withLock {
        isLoaded = false
        ensureLoadedLocked()
        persistentDeduplicator.reloadFromStorage()
    }

    internal fun csvEscape(value: String): String {
        val neutralized = if (value.isNotEmpty() && value[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
            "'$value"
        } else {
            value
        }
        val needsQuotes = neutralized.contains(',') ||
            neutralized.contains('"') ||
            neutralized.contains('\n') ||
            neutralized.contains('\r')
        return if (needsQuotes) "\"${neutralized.replace("\"", "\"\"")}\"" else neutralized
    }
}
