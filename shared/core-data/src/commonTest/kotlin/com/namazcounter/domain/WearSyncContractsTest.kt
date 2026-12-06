package com.namazcounter.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WearSyncContractsTest {

    @Test
    fun sha256MatchesRfc6234KnownVectors() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            Sha256.hex(""),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256.hex("abc"),
        )
    }

    @Test
    fun syncedSessionDeduplicatesBySessionIdAndSequenceAndVerifiesChecksum() {
        SessionAuditRepository.clearAllLocalData()
        SessionAuditRepository.resetDeduplicatorAndTombstonesForTests()
        val dedup = SessionSequenceDeduplicator()
        val cal = CalibrationProfile.fromCalibration(
            profileId = "wear_cal_1000",
            source = CaptureSource.WATCH_WRIST,
            baselineGravity = Vec3(0f, 9.81f, 0f),
            calibratedAtMs = 1_000L,
            wristSide = WristSide.LEFT,
            crownOrientation = CrownOrientation.CROWN_RIGHT,
            handStyle = PrayerHandStyle.FOLDED_CHEST,
        )
        val corr = CorrectionEvent(
            eventId = "ev_1",
            sessionId = "watch_sess_1",
            timestampMs = 2_000L,
            deltaRakats = 1,
            previousCompleted = 3,
            newCompleted = 4,
            reason = "watch_w4_review",
        )
        val validSeq1 = SyncedSessionPayload(
            sessionId = "watch_sess_1",
            sequenceNumber = 1L,
            prayerId = "dhuhr_fard",
            prayerName = "Dhuhr",
            rawCompletedRakats = 3,
            completedRakats = 4,
            targetRakats = 4,
            captureSourceKey = CaptureSource.WATCH_WRIST.storageKey,
            confidenceKey = CounterConfidence.HIGH.name,
            timestampMillis = 1_735_000_000_000L,
            correctionEvents = listOf(corr),
            calibrationProfile = cal,
        ).withComputedChecksum()

        // 1. Valid payload accepted
        assertEquals(
            SessionSyncDecision.ACCEPTED,
            SessionAuditRepository.applySyncedSession(validSeq1, dedup),
        )
        assertEquals(4, PrayerHistoryRepository.getAll().first { it.id == "watch_sess_1" }.completedRakats)
        val audit = SessionAuditRepository.getAudit("watch_sess_1")
        assertNotNull(audit)
        assertEquals(3, audit.rawCompletedRakats)
        assertEquals(CaptureSource.WATCH_WRIST, audit.captureSource())
        assertEquals(1, audit.correctionEvents.size)
        assertEquals("wear_cal_1000", SessionAuditRepository.loadSyncedCalibrationProfile()?.profileId)

        // 2. Replayed same (sessionId, seq) rejected as duplicate
        assertEquals(
            SessionSyncDecision.DUPLICATE_OR_STALE,
            SessionAuditRepository.applySyncedSession(validSeq1, dedup),
        )

        // 3. Tampered payload (modified count without recomputing SHA-256) rejected
        val tampered = validSeq1.copy(sequenceNumber = 2L, completedRakats = 9)
        assertFalse(tampered.hasValidChecksum())
        assertEquals(
            SessionSyncDecision.INVALID_CHECKSUM,
            SessionAuditRepository.applySyncedSession(tampered, dedup),
        )

        // 4. Strictly higher sequenceNumber with valid checksum accepted & updates session
        val validSeq2 = validSeq1.copy(sequenceNumber = 2L, completedRakats = 4, confidenceKey = CounterConfidence.UNCERTAIN.name)
            .withComputedChecksum()
        assertEquals(
            SessionSyncDecision.ACCEPTED,
            SessionAuditRepository.applySyncedSession(validSeq2, dedup),
        )
        assertEquals(CounterConfidence.UNCERTAIN, SessionAuditRepository.getAudit("watch_sess_1")?.confidence())

        SessionAuditRepository.clearAllLocalData()
        SessionAuditRepository.resetDeduplicatorAndTombstonesForTests()
    }

    @Test
    fun persistentDeduplicatorSurvivesProcessRestart() {
        val seqKey = "test_persist_dedup_seq"
        val tombKey = "test_persist_dedup_tomb"
        val firstProcess = SessionSequenceDeduplicator(
            persistToPreferences = true,
            sequencePrefsKey = seqKey,
            tombstonePrefsKey = tombKey,
        )
        firstProcess.clear(clearTombstones = true)

        val seq1 = SyncedSessionPayload(
            sessionId = "restart_sess_1",
            sequenceNumber = 5L,
            prayerId = "asr_fard",
            prayerName = "Asr",
            rawCompletedRakats = 4,
            completedRakats = 4,
            targetRakats = 4,
            timestampMillis = 1_735_001_000_000L,
        ).withComputedChecksum()

        assertEquals(SessionSyncDecision.ACCEPTED, firstProcess.evaluate(seq1))

        // Fresh instance simulates cold process restart reading persisted sequences from AppPreferences
        val secondProcess = SessionSequenceDeduplicator(
            persistToPreferences = true,
            sequencePrefsKey = seqKey,
            tombstonePrefsKey = tombKey,
        )
        assertEquals(5L, secondProcess.highestSequenceFor("restart_sess_1"))
        assertEquals(SessionSyncDecision.DUPLICATE_OR_STALE, secondProcess.evaluate(seq1))

        val seq2 = seq1.copy(sequenceNumber = 6L).withComputedChecksum()
        assertEquals(SessionSyncDecision.ACCEPTED, secondProcess.evaluate(seq2))
        assertEquals(6L, secondProcess.highestSequenceFor("restart_sess_1"))

        secondProcess.clear(clearTombstones = true)
    }

    @Test
    fun deleteSessionWithTombstonePreventsResurrectionAcrossRestart() {
        SessionAuditRepository.clearAllLocalData()
        SessionAuditRepository.resetDeduplicatorAndTombstonesForTests()

        val seq1 = SyncedSessionPayload(
            sessionId = "watch_delete_test_1",
            sequenceNumber = 1L,
            prayerId = "fajr_fard",
            prayerName = "Fajr",
            rawCompletedRakats = 2,
            completedRakats = 2,
            targetRakats = 2,
            timestampMillis = 1_735_002_000_000L,
        ).withComputedChecksum()

        assertEquals(SessionSyncDecision.ACCEPTED, SessionAuditRepository.applySyncedSession(seq1))
        assertTrue(PrayerHistoryRepository.getAll().any { it.id == "watch_delete_test_1" })

        // User deletes the Watch-synced session from Phone History
        SessionAuditRepository.deleteSessionWithTombstone("watch_delete_test_1")
        assertFalse(PrayerHistoryRepository.getAll().any { it.id == "watch_delete_test_1" })
        assertNull(SessionAuditRepository.getAudit("watch_delete_test_1"))
        assertTrue(SessionAuditRepository.persistentDeduplicator.isTombstoned("watch_delete_test_1"))

        // Simulate app restart reloading repositories and persistent deduplicator from AppPreferences
        PrayerHistoryRepository.reloadFromStorage()
        SessionAuditRepository.reloadFromStorage()

        // pullExistingDataItems() replaying seq 1 OR even a higher seq 2 MUST NOT resurrect it
        assertEquals(SessionSyncDecision.DELETED_TOMBSTONE, SessionAuditRepository.applySyncedSession(seq1))
        val seq2 = seq1.copy(sequenceNumber = 2L).withComputedChecksum()
        assertEquals(SessionSyncDecision.DELETED_TOMBSTONE, SessionAuditRepository.applySyncedSession(seq2))
        assertFalse(PrayerHistoryRepository.getAll().any { it.id == "watch_delete_test_1" })

        SessionAuditRepository.clearAllLocalData()
        SessionAuditRepository.resetDeduplicatorAndTombstonesForTests()
    }

    @Test
    fun clearAllLocalDataTombstonesSyncedSessionsAgainstFuturePulls() {
        SessionAuditRepository.clearAllLocalData()
        SessionAuditRepository.resetDeduplicatorAndTombstonesForTests()

        val synced = SyncedSessionPayload(
            sessionId = "watch_wipe_test_1",
            sequenceNumber = 3L,
            prayerId = "maghrib_fard",
            prayerName = "Maghrib",
            rawCompletedRakats = 3,
            completedRakats = 3,
            targetRakats = 3,
            timestampMillis = 1_735_003_000_000L,
        ).withComputedChecksum()

        assertEquals(SessionSyncDecision.ACCEPTED, SessionAuditRepository.applySyncedSession(synced))
        SessionAuditRepository.clearAllLocalData()

        // Simulate next process launch
        PrayerHistoryRepository.reloadFromStorage()
        SessionAuditRepository.reloadFromStorage()

        assertEquals(SessionSyncDecision.DELETED_TOMBSTONE, SessionAuditRepository.applySyncedSession(synced))
        assertTrue(PrayerHistoryRepository.getAll().isEmpty())

        SessionAuditRepository.resetDeduplicatorAndTombstonesForTests()
    }

    @Test
    fun diagnosticsDefaultOffAndExportAndWipeWorkEndToEnd() {
        SessionAuditRepository.clearAllLocalData()
        SessionAuditRepository.resetDeduplicatorAndTombstonesForTests()
        assertFalse(SessionAuditRepository.isOptInDiagnosticsEnabled())

        SessionAuditRepository.setOptInDiagnosticsEnabled(true)
        assertTrue(SessionAuditRepository.isOptInDiagnosticsEnabled())

        PrayerHistoryRepository.upsertSession(
            sessionId = "s_export_1",
            prayerName = "Fajr",
            completedRakats = 2,
            targetRakats = 2,
            missedRukuCount = 0,
            timestampMillis = 1_735_000_000_000L,
        )
        SessionAuditRepository.upsertAudit(
            SessionAuditMetadata(
                sessionId = "s_export_1",
                captureSourceKey = CaptureSource.POCKET_CHEST.storageKey,
                confidenceKey = CounterConfidence.HIGH.name,
                rawCompletedRakats = 2,
                isManualEntry = false,
            ),
        )

        val jsonExport = SessionAuditRepository.exportHistoryAsJson(nowMs = 1_735_000_100_000L)
        assertTrue(jsonExport.contains("s_export_1"))
        assertTrue(jsonExport.contains("pocket_chest"))

        val csvExport = SessionAuditRepository.exportHistoryAsCsv()
        assertTrue(csvExport.startsWith("session_id,prayer_name,"))
        assertTrue(csvExport.contains("s_export_1,Fajr,2,2,2,0,pocket_chest,HIGH,false,0"))

        SessionAuditRepository.clearAllLocalData()
        SessionAuditRepository.resetDeduplicatorAndTombstonesForTests()
        assertTrue(PrayerHistoryRepository.getAll().isEmpty())
        assertNull(SessionAuditRepository.getAudit("s_export_1"))
        assertNull(SessionAuditRepository.loadSyncedCalibrationProfile())
        assertFalse(SessionAuditRepository.isOptInDiagnosticsEnabled())
    }

    @Test
    fun masbuqOffsetUsesExistingPrayerSessionStartFrom() {
        val dhuhr = Prayers.all.first { it.id == "dhuhr_fard" }
        for (offset in 0..3) {
            val session = PrayerSession(dhuhr)
            if (offset > 0) {
                session.startFrom(offset + 1)
            }
            assertEquals(offset, session.state.value.counter.completed)
        }
    }
}
