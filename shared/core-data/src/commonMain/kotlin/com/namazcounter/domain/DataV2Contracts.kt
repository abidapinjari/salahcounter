package com.namazcounter.domain

import kotlinx.serialization.Serializable

/**
 * Persisted sensor calibration profile for a specific [CaptureSource] (e.g. chest pocket,
 * trouser pocket, prayer mat, or smartwatch wrist).
 */
@Serializable
data class CalibrationProfile(
    val profileId: String,
    val captureSourceKey: String,
    val wristSideKey: String? = null,
    val crownOrientationKey: String? = null,
    val handStyleKey: String? = null,
    val baselineGravityX: Float = 0f,
    val baselineGravityY: Float = 9.81f,
    val baselineGravityZ: Float = 0f,
    val baselinePressureHpa: Float? = null,
    val baselineRoomLux: Float? = null,
    val calibratedAtMs: Long = 0L,
    val schemaVersion: Int = 1,
    val qiyamX: Float? = null,
    val qiyamY: Float? = null,
    val qiyamZ: Float? = null,
    val rukuX: Float? = null,
    val rukuY: Float? = null,
    val rukuZ: Float? = null,
    val sajdaX: Float? = null,
    val sajdaY: Float? = null,
    val sajdaZ: Float? = null,
    val jalsaX: Float? = null,
    val jalsaY: Float? = null,
    val jalsaZ: Float? = null,
) {
    fun captureSource(): CaptureSource = CaptureSource.fromStorageKey(captureSourceKey)

    fun wristSideOrNull(): WristSide? =
        wristSideKey?.let { key ->
            WristSide.entries.firstOrNull { it.storageKey.equals(key.trim(), ignoreCase = true) }
        }

    fun crownOrientationOrNull(): CrownOrientation? =
        crownOrientationKey?.let { key ->
            CrownOrientation.entries.firstOrNull { it.storageKey.equals(key.trim(), ignoreCase = true) }
        }

    fun handStyleOrNull(): PrayerHandStyle? =
        handStyleKey?.let { key ->
            PrayerHandStyle.entries.firstOrNull { it.storageKey.equals(key.trim(), ignoreCase = true) }
        }

    fun baselineGravity(): Vec3 = Vec3(baselineGravityX, baselineGravityY, baselineGravityZ)

    fun watchAnchorsOrNull(): WatchPostureAnchors? {
        val qx = qiyamX ?: return null
        val qy = qiyamY ?: return null
        val qz = qiyamZ ?: return null
        val rx = rukuX ?: return null
        val ry = rukuY ?: return null
        val rz = rukuZ ?: return null
        val sx = sajdaX ?: return null
        val sy = sajdaY ?: return null
        val sz = sajdaZ ?: return null
        val jx = jalsaX ?: return null
        val jy = jalsaY ?: return null
        val jz = jalsaZ ?: return null
        return WatchPostureAnchors(
            qiyam = Vec3(qx, qy, qz).normalized(),
            ruku = Vec3(rx, ry, rz).normalized(),
            sajda = Vec3(sx, sy, sz).normalized(),
            jalsa = Vec3(jx, jy, jz).normalized(),
            handStyle = handStyleOrNull() ?: PrayerHandStyle.FOLDED_CHEST,
        )
    }

    companion object {
        fun fromCalibration(
            profileId: String,
            source: CaptureSource,
            baselineGravity: Vec3,
            calibratedAtMs: Long,
            wristSide: WristSide? = null,
            crownOrientation: CrownOrientation? = null,
            handStyle: PrayerHandStyle? = null,
            baselinePressureHpa: Float? = null,
            baselineRoomLux: Float? = null,
            anchors: WatchPostureAnchors? = null,
        ): CalibrationProfile = CalibrationProfile(
            profileId = profileId,
            captureSourceKey = source.storageKey,
            wristSideKey = wristSide?.storageKey,
            crownOrientationKey = crownOrientation?.storageKey,
            handStyleKey = handStyle?.storageKey,
            baselineGravityX = baselineGravity.x,
            baselineGravityY = baselineGravity.y,
            baselineGravityZ = baselineGravity.z,
            baselinePressureHpa = baselinePressureHpa,
            baselineRoomLux = baselineRoomLux,
            calibratedAtMs = calibratedAtMs,
            qiyamX = anchors?.qiyam?.x,
            qiyamY = anchors?.qiyam?.y,
            qiyamZ = anchors?.qiyam?.z,
            rukuX = anchors?.ruku?.x,
            rukuY = anchors?.ruku?.y,
            rukuZ = anchors?.ruku?.z,
            sajdaX = anchors?.sajda?.x,
            sajdaY = anchors?.sajda?.y,
            sajdaZ = anchors?.sajda?.z,
            jalsaX = anchors?.jalsa?.x,
            jalsaY = anchors?.jalsa?.y,
            jalsaZ = anchors?.jalsa?.z,
        )
    }
}

/**
 * Serializable crash-recovery and watch-to-phone handoff checkpoint for an active prayer session.
 */
@Serializable
data class SessionCheckpoint(
    val sessionId: String,
    val prayerId: String,
    val prayerName: String,
    val targetRakats: Int,
    val completedRakats: Int,
    val sajdasInCurrent: Int = 0,
    val rukuSeenInCurrent: Boolean = false,
    val qiyamSeenInCurrent: Boolean = false,
    val jalsaSeenInCurrent: Boolean = false,
    val rakatsWithoutRuku: Int = 0,
    val captureSourceKey: String = CaptureSource.CAMERA.storageKey,
    val startedAtMs: Long,
    val updatedAtMs: Long,
    val sequenceNumber: Long = 0L,
) {
    fun captureSource(): CaptureSource = CaptureSource.fromStorageKey(captureSourceKey)
}

/**
 * Auditable manual correction event (+1 / -1 / Masbuq adjustment) recorded during a session.
 */
@Serializable
data class CorrectionEvent(
    val eventId: String,
    val sessionId: String,
    val timestampMs: Long,
    val deltaRakats: Int,
    val previousCompleted: Int,
    val newCompleted: Int,
    val reason: String = "manual_adjustment",
)

/**
 * Versioned idempotent transport envelope for local watch/phone relay or backup synchronization.
 */
@Serializable
data class SyncEnvelope<T>(
    val envelopeId: String,
    val originDeviceId: String,
    val createdAtMs: Long,
    val schemaVersion: Int = 1,
    val payload: T,
)

/**
 * Deterministic bounded FIFO deduplicator ensuring replayed [SyncEnvelope] messages
 * are never double-applied across watch/phone reconnects.
 */
class SyncDeduplicator(
    private val maxTrackedIds: Int = 512,
) {
    init {
        require(maxTrackedIds > 0) { "maxTrackedIds must be > 0" }
    }

    private val orderedIds = ArrayDeque<String>()
    private val seenIds = HashSet<String>()

    /**
     * Returns true and records [envelopeId] if it has not been processed yet;
     * returns false for blank IDs or duplicates.
     */
    fun shouldAccept(envelopeId: String): Boolean {
        if (envelopeId.isBlank()) return false
        if (!seenIds.add(envelopeId)) return false
        orderedIds.addLast(envelopeId)
        while (orderedIds.size > maxTrackedIds) {
            val evicted = orderedIds.removeFirst()
            seenIds.remove(evicted)
        }
        return true
    }

    fun hasSeen(envelopeId: String): Boolean = envelopeId in seenIds

    fun markSeen(envelopeId: String) {
        shouldAccept(envelopeId)
    }

    fun trackedCount(): Int = seenIds.size

    fun clear() {
        orderedIds.clear()
        seenIds.clear()
    }
}
