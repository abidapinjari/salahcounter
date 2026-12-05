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
    }

    @Test
    fun diagnosticsDefaultOffAndExportAndWipeWorkEndToEnd() {
        SessionAuditRepository.clearAllLocalData()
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
