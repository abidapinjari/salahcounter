package com.namazcounter.wear

import com.namazcounter.domain.CorrectionEvent
import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.DebugTraceAckPayload
import com.namazcounter.domain.Sha256
import com.namazcounter.wear.sync.WearSyncManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WearSyncManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun buildSyncedSessionPayloadProducesValidSha256AndPreservesCorrections() {
        val ev = CorrectionEvent(
            eventId = "c1",
            sessionId = "w_sess_42",
            timestampMs = 5_000L,
            deltaRakats = -1,
            previousCompleted = 4,
            newCompleted = 3,
            reason = "watch_w4_review",
        )
        val payload = WearSyncManager.buildSyncedSessionPayload(
            sessionId = "w_sess_42",
            sequenceNumber = 7L,
            prayerId = "maghrib_fard",
            prayerName = "Maghrib",
            rawCompletedRakats = 4,
            completedRakats = 3,
            targetRakats = 3,
            missedRukuCount = 0,
            missedSujoodWarnings = 0,
            confidence = CounterConfidence.HIGH,
            timestampMillis = 1_735_000_000_000L,
            correctionEvents = listOf(ev),
            calibrationProfile = null,
        )

        assertTrue(payload.hasValidChecksum())
        assertEquals(1, payload.correctionEvents.size)
        assertEquals(4, payload.rawCompletedRakats)
        assertEquals(3, payload.completedRakats)
        assertEquals(7L, payload.sequenceNumber)
    }

    @Test
    fun handleDebugTraceAckDeletesCsvAndMetaOnlyOnMatchingChecksum() {
        val filesDir = tempFolder.newFolder("wear_files")
        val recDir = File(filesDir, "debug_recordings").apply { mkdirs() }
        val uuid = "trace-abc-123"
        val csvFile = File(recDir, "$uuid.csv")
        val metaFile = File(recDir, "$uuid.meta.json")
        val csvBytes = "t_ns,gx,gy,gz,ax,ay,az,wx,wy,wz\n1000,0,9.81,0,0,0,0,0,0,0\n".encodeToByteArray()
        csvFile.writeBytes(csvBytes)
        metaFile.writeText("""{"sessionUuid":"$uuid"}""")

        // Mismatched checksum must NOT delete local recording
        val badAck = DebugTraceAckPayload(
            sessionUuid = uuid,
            sha256Checksum = "0000000000000000000000000000000000000000000000000000000000000000",
            receivedAtMs = 1_000L,
        )
        assertFalse(WearSyncManager.handleDebugTraceAck(filesDir, badAck))
        assertTrue(csvFile.exists())
        assertTrue(metaFile.exists())

        // Matching checksum MUST auto-delete both CSV and meta files
        val goodAck = DebugTraceAckPayload(
            sessionUuid = uuid,
            sha256Checksum = Sha256.hex(csvBytes),
            receivedAtMs = 2_000L,
        )
        assertTrue(WearSyncManager.handleDebugTraceAck(filesDir, goodAck))
        assertFalse(csvFile.exists())
        assertFalse(metaFile.exists())
    }
}
