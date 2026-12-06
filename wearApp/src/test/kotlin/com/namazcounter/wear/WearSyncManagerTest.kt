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

        // Blank checksum must ALSO be rejected
        val blankAck = DebugTraceAckPayload(
            sessionUuid = uuid,
            sha256Checksum = "",
            receivedAtMs = 1_500L,
        )
        assertFalse(WearSyncManager.handleDebugTraceAck(filesDir, blankAck))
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

    @Test
    fun connectedNodeCacheHonorsTtlAndInvalidation() {
        WearSyncManager.invalidateNodeCache()
        assertEquals(null, WearSyncManager.resolveCachedNodeIds(10_000L))

        WearSyncManager.updateNodeCache(listOf("phone-node-1"), nowMs = 10_000L)
        assertEquals(listOf("phone-node-1"), WearSyncManager.resolveCachedNodeIds(10_000L))
        assertEquals(
            listOf("phone-node-1"),
            WearSyncManager.resolveCachedNodeIds(10_000L + WearSyncManager.NODE_CACHE_TTL_MS - 1L),
        )
        // At TTL boundary, cache expires and returns null
        assertEquals(
            null,
            WearSyncManager.resolveCachedNodeIds(10_000L + WearSyncManager.NODE_CACHE_TTL_MS),
        )

        // Manual invalidation (e.g. send failure) immediately clears cache
        WearSyncManager.updateNodeCache(listOf("phone-node-2"), nowMs = 50_000L)
        WearSyncManager.invalidateNodeCache()
        assertEquals(null, WearSyncManager.resolveCachedNodeIds(50_001L))
    }

    @Test
    fun remoteLaunchAndCalibrationCommandsIgnoredDuringActiveReviewOrInterruption() {
        val base = com.namazcounter.wear.session.WearSessionUiState()

        // Idle on W1 Picker or W8 Settings -> remote command allowed
        assertFalse(
            com.namazcounter.wear.sync.WearCommandListenerService.shouldIgnoreRemoteCommand(
                base.copy(isTracking = false, nav = base.nav.copy(backStack = listOf(com.namazcounter.wear.session.WearRoute.W1_PICKER))),
            ),
        )
        assertFalse(
            com.namazcounter.wear.sync.WearCommandListenerService.shouldIgnoreRemoteCommand(
                base.copy(isTracking = false, nav = base.nav.copy(backStack = listOf(com.namazcounter.wear.session.WearRoute.W8_SETTINGS))),
            ),
        )

        // Actively tracking OR on W3, W4, W7 -> remote command MUST be ignored
        assertTrue(
            com.namazcounter.wear.sync.WearCommandListenerService.shouldIgnoreRemoteCommand(
                base.copy(isTracking = true, nav = base.nav.copy(backStack = listOf(com.namazcounter.wear.session.WearRoute.W1_PICKER))),
            ),
        )
        assertTrue(
            com.namazcounter.wear.sync.WearCommandListenerService.shouldIgnoreRemoteCommand(
                base.copy(isTracking = false, nav = base.nav.copy(backStack = listOf(com.namazcounter.wear.session.WearRoute.W3_ACTIVE))),
            ),
        )
        assertTrue(
            com.namazcounter.wear.sync.WearCommandListenerService.shouldIgnoreRemoteCommand(
                base.copy(isTracking = false, nav = base.nav.copy(backStack = listOf(com.namazcounter.wear.session.WearRoute.W4_REVIEW))),
            ),
        )
        assertTrue(
            com.namazcounter.wear.sync.WearCommandListenerService.shouldIgnoreRemoteCommand(
                base.copy(isTracking = false, nav = base.nav.copy(backStack = listOf(com.namazcounter.wear.session.WearRoute.W6_CALIBRATION))),
            ),
        )
        assertTrue(
            com.namazcounter.wear.sync.WearCommandListenerService.shouldIgnoreRemoteCommand(
                base.copy(isTracking = false, nav = base.nav.copy(backStack = listOf(com.namazcounter.wear.session.WearRoute.W7_INTERRUPTION))),
            ),
        )
    }

    @Test
    fun concurrentRepositoryReadsAndWritesStayThreadSafe() {
        com.namazcounter.domain.SessionAuditRepository.clearAllLocalData()
        com.namazcounter.domain.SessionAuditRepository.resetDeduplicatorAndTombstonesForTests()

        val errors = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
        val latch = java.util.concurrent.CountDownLatch(4)
        val threads = (0 until 4).map { worker ->
            Thread {
                try {
                    for (i in 1..40) {
                        val id = "mt_${worker}_$i"
                        com.namazcounter.domain.PrayerHistoryRepository.upsertSession(
                            sessionId = id,
                            prayerName = "Dhuhr",
                            completedRakats = 4,
                            targetRakats = 4,
                            missedRukuCount = 0,
                            timestampMillis = 1_735_100_000_000L + worker * 1000L + i,
                        )
                        com.namazcounter.domain.SessionAuditRepository.upsertAudit(
                            com.namazcounter.domain.SessionAuditMetadata(
                                sessionId = id,
                                rawCompletedRakats = 4,
                            ),
                        )
                        com.namazcounter.domain.PrayerHistoryRepository.getAll()
                        com.namazcounter.domain.SessionAuditRepository.getAudit(id)
                        if (i % 10 == 0) {
                            com.namazcounter.domain.SessionAuditRepository.deleteSessionWithTombstone(id)
                        }
                    }
                } catch (t: Throwable) {
                    errors.add(t)
                } finally {
                    latch.countDown()
                }
            }
        }
        threads.forEach { it.start() }
        assertTrue(latch.await(15, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue("Unexpected concurrency errors: $errors", errors.isEmpty())
        // 4 workers * (40 inserted - 4 deleted) = 144 sessions remaining
        assertEquals(144, com.namazcounter.domain.PrayerHistoryRepository.getAll().size)

        com.namazcounter.domain.SessionAuditRepository.clearAllLocalData()
        com.namazcounter.domain.SessionAuditRepository.resetDeduplicatorAndTombstonesForTests()
    }
}
