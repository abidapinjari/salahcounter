package com.namazcounter.domain

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val LEGACY_TEST_JSON = Json { ignoreUnknownKeys = true }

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

    @Test
    fun csvEscapeNeutralizesFormulaInjectionAndCarriageReturns() {
        assertEquals("'=SUM(A1:A2)", SessionAuditRepository.csvEscape("=SUM(A1:A2)"))
        assertEquals("'+1+2", SessionAuditRepository.csvEscape("+1+2"))
        assertEquals("'-cmd", SessionAuditRepository.csvEscape("-cmd"))
        assertEquals("'@IMPORT", SessionAuditRepository.csvEscape("@IMPORT"))
        assertEquals("'\tbad", SessionAuditRepository.csvEscape("\tbad"))
        assertEquals("\"'\\r\\nline\"".replace("\\r", "\r").replace("\\n", "\n"), SessionAuditRepository.csvEscape("\r\nline"))
        assertEquals("\"hello\rworld\"", SessionAuditRepository.csvEscape("hello\rworld"))
    }

    @Test
    fun zeroCompletedSyncedSessionDoesNotCreateOrphanAuditAndChecksumCoversAllNewFields() {
        SessionAuditRepository.clearAllLocalData()
        SessionAuditRepository.resetDeduplicatorAndTombstonesForTests()

        val anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)
        val cal = CalibrationProfile.fromCalibration(
            profileId = "cal_anchors_1",
            source = CaptureSource.WATCH_WRIST,
            baselineGravity = Vec3(0f, 9.81f, 0f),
            calibratedAtMs = 5_000L,
            wristSide = WristSide.LEFT,
            crownOrientation = CrownOrientation.CROWN_RIGHT,
            handStyle = PrayerHandStyle.FOLDED_CHEST,
            anchors = anchors,
        )
        val zeroPayload = SyncedSessionPayload(
            sessionId = "zero_sess;;raw\n",
            sequenceNumber = 1L,
            prayerId = "fajr_fard",
            prayerName = "Fajr",
            rawCompletedRakats = 0,
            completedRakats = 0,
            targetRakats = 2,
            masbuqOffset = 1,
            taraweehSetNumber = 2,
            taraweehCumulativeRakats = 4,
            timestampMillis = 1_735_004_000_000L,
            calibrationProfile = cal,
        ).withComputedChecksum()

        // Mutating masbuqOffset, taraweehSetNumber, or calibration anchors must invalidate checksum
        assertFalse(zeroPayload.copy(masbuqOffset = 0).hasValidChecksum())
        assertFalse(zeroPayload.copy(taraweehSetNumber = 3).hasValidChecksum())
        assertFalse(zeroPayload.copy(calibrationProfile = cal.copy(qiyamX = 0.99f)).hasValidChecksum())

        assertEquals(SessionSyncDecision.ACCEPTED, SessionAuditRepository.applySyncedSession(zeroPayload))
        assertNull(SessionAuditRepository.getAudit("zero_sess raw"), "completedRakats <= 0 must never leave orphan audit")
        assertTrue(PrayerHistoryRepository.getAll().isEmpty())
        assertEquals("cal_anchors_1", SessionAuditRepository.syncedCalibrationProfile.value?.profileId)
        assertNotNull(SessionAuditRepository.syncedCalibrationProfile.value?.watchAnchorsOrNull())

        // clearHistoryOnly preserves synced calibration & diagnostics toggle
        SessionAuditRepository.setOptInDiagnosticsEnabled(true)
        SessionAuditRepository.clearHistoryOnly()
        assertNotNull(SessionAuditRepository.syncedCalibrationProfile.value)
        assertTrue(SessionAuditRepository.isOptInDiagnosticsEnabled())

        SessionAuditRepository.clearAllLocalData()
        SessionAuditRepository.resetDeduplicatorAndTombstonesForTests()
    }

    @Test
    fun recordSessionPreventsSameMillisecondCollisionAcrossReloads() {
        SessionAuditRepository.clearAllLocalData()
        val ts = 1_735_005_000_000L
        PrayerHistoryRepository.recordSession("Fajr", 2, 2, 0, ts)
        PrayerHistoryRepository.reloadFromStorage()
        PrayerHistoryRepository.recordSession("Dhuhr", 4, 4, 0, ts)
        val all = PrayerHistoryRepository.getAll()
        assertEquals(2, all.size, "Same-millisecond sessions across reload must not overwrite each other")
        assertEquals(2, all.map { it.id }.toSet().size)
        SessionAuditRepository.clearAllLocalData()
    }

    @Test
    fun legacyV1JsonPayloadDecodesAndPassesBackwardCompatibleChecksum() {
        SessionAuditRepository.clearAllLocalData()
        SessionAuditRepository.resetDeduplicatorAndTombstonesForTests()

        val legacyInput = buildString {
            append("legacy_watch_1|1|fajr_fard|Fajr|2|2|2|0|0|watch_wrist|HIGH|1735006000000|1|")
            append("corr_legacy_1:1:2;")
            append("|cal_legacy_1:1735000000000:LEFT:CROWN_RIGHT:FOLDED_CHEST")
        }
        val legacyChecksum = Sha256.hex(legacyInput)
        val legacyJson = """
            {
              "sessionId": "legacy_watch_1",
              "sequenceNumber": 1,
              "prayerId": "fajr_fard",
              "prayerName": "Fajr",
              "rawCompletedRakats": 2,
              "completedRakats": 2,
              "targetRakats": 2,
              "missedRukuCount": 0,
              "missedSujoodWarnings": 0,
              "captureSourceKey": "watch_wrist",
              "confidenceKey": "HIGH",
              "timestampMillis": 1735006000000,
              "correctionEvents": [
                {
                  "eventId": "corr_legacy_1",
                  "sessionId": "legacy_watch_1",
                  "timestampMs": 1735005990000,
                  "deltaRakats": 1,
                  "previousCompleted": 1,
                  "newCompleted": 2,
                  "reason": "manual"
                }
              ],
              "calibrationProfile": {
                "profileId": "cal_legacy_1",
                "captureSourceKey": "watch_wrist",
                "baselineGravityX": 0.0,
                "baselineGravityY": 9.81,
                "baselineGravityZ": 0.0,
                "calibratedAtMs": 1735000000000,
                "wristSideKey": "LEFT",
                "crownOrientationKey": "CROWN_RIGHT",
                "handStyleKey": "FOLDED_CHEST"
              },
              "schemaVersion": 1,
              "sha256Checksum": "$legacyChecksum"
            }
        """.trimIndent()

        val decoded = LEGACY_TEST_JSON.decodeFromString(SyncedSessionPayload.serializer(), legacyJson)

        assertTrue(decoded.hasValidChecksum(), "Legacy v1 payload from older Watch build must pass checksum verification")
        assertFalse(decoded.copy(completedRakats = 3).hasValidChecksum(), "Tampered legacy v1 payload must fail checksum")
        assertFalse(decoded.copy(masbuqOffset = 1).hasValidChecksum(), "Injected v2 masbuqOffset must fail legacy v1 checksum")
        assertEquals(SessionSyncDecision.ACCEPTED, SessionAuditRepository.applySyncedSession(decoded))
        assertEquals(1, PrayerHistoryRepository.getAll().size)

        SessionAuditRepository.clearAllLocalData()
        SessionAuditRepository.resetDeduplicatorAndTombstonesForTests()
    }
}
