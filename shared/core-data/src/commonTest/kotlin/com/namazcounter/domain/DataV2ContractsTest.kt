package com.namazcounter.domain

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DataV2ContractsTest {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @Test
    fun calibrationProfileRoundTripsThroughJson() {
        val original = CalibrationProfile.fromCalibration(
            profileId = "cal_watch_01",
            source = CaptureSource.WATCH_WRIST,
            baselineGravity = Vec3(0.25f, 9.78f, -0.4f),
            calibratedAtMs = 1_750_000_000_000L,
            wristSide = WristSide.LEFT,
            crownOrientation = CrownOrientation.CROWN_RIGHT,
            handStyle = PrayerHandStyle.FOLDED_CHEST,
            baselinePressureHpa = 1013.25f,
            baselineRoomLux = 180f,
        )

        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<CalibrationProfile>(encoded)

        assertEquals(original, decoded)
        assertEquals(CaptureSource.WATCH_WRIST, decoded.captureSource())
        assertEquals(WristSide.LEFT, decoded.wristSideOrNull())
        assertEquals(CrownOrientation.CROWN_RIGHT, decoded.crownOrientationOrNull())
        assertEquals(PrayerHandStyle.FOLDED_CHEST, decoded.handStyleOrNull())
        assertEquals(Vec3(0.25f, 9.78f, -0.4f), decoded.baselineGravity())
    }

    @Test
    fun sessionCheckpointAndSyncEnvelopeRoundTripThroughJson() {
        val checkpoint = SessionCheckpoint(
            sessionId = "sess_dhuhr_1",
            prayerId = "dhuhr_fard",
            prayerName = "Dhuhr",
            targetRakats = 4,
            completedRakats = 2,
            sajdasInCurrent = 1,
            rukuSeenInCurrent = true,
            qiyamSeenInCurrent = true,
            jalsaSeenInCurrent = true,
            rakatsWithoutRuku = 0,
            captureSourceKey = CaptureSource.POCKET_CHEST.storageKey,
            startedAtMs = 1_750_000_000_000L,
            updatedAtMs = 1_750_000_120_000L,
            sequenceNumber = 7L,
        )
        val envelope = SyncEnvelope(
            envelopeId = "env_0007",
            originDeviceId = "pixel_watch_3",
            createdAtMs = 1_750_000_120_005L,
            payload = checkpoint,
        )

        val encoded = json.encodeToString(envelope)
        val decoded = json.decodeFromString<SyncEnvelope<SessionCheckpoint>>(encoded)

        assertEquals(envelope, decoded)
        assertEquals(CaptureSource.POCKET_CHEST, decoded.payload.captureSource())
    }

    @Test
    fun correctionEventRoundTripsThroughJson() {
        val event = CorrectionEvent(
            eventId = "corr_1",
            sessionId = "sess_dhuhr_1",
            timestampMs = 1_750_000_150_000L,
            deltaRakats = -1,
            previousCompleted = 3,
            newCompleted = 2,
            reason = "manual_minus_one",
        )

        val encoded = json.encodeToString(event)
        val decoded = json.decodeFromString<CorrectionEvent>(encoded)
        assertEquals(event, decoded)
    }

    @Test
    fun syncDeduplicatorRejectsDuplicatesAndEvictsOldestWhenFull() {
        val dedup = SyncDeduplicator(maxTrackedIds = 3)

        assertFalse(dedup.shouldAccept(""))
        assertFalse(dedup.shouldAccept("   "))

        assertTrue(dedup.shouldAccept("env_1"))
        assertFalse(dedup.shouldAccept("env_1"))
        assertTrue(dedup.hasSeen("env_1"))

        assertTrue(dedup.shouldAccept("env_2"))
        assertTrue(dedup.shouldAccept("env_3"))
        assertEquals(3, dedup.trackedCount())

        // Adding 4th ID evicts oldest ("env_1")
        assertTrue(dedup.shouldAccept("env_4"))
        assertEquals(3, dedup.trackedCount())
        assertFalse(dedup.hasSeen("env_1"))
        assertTrue(dedup.hasSeen("env_2"))
        assertTrue(dedup.hasSeen("env_4"))

        dedup.clear()
        assertEquals(0, dedup.trackedCount())
        assertTrue(dedup.shouldAccept("env_4"))
    }

    @Test
    fun correctionEventsPreserveSequentialAuditTrailAcrossManualAdjustments() {
        val events = listOf(
            CorrectionEvent(
                eventId = "corr_masbuq_1",
                sessionId = "sess_isha_1",
                timestampMs = 1_750_000_010_000L,
                deltaRakats = +1,
                previousCompleted = 0,
                newCompleted = 1,
                reason = "masbuq_start_from_2",
            ),
            CorrectionEvent(
                eventId = "corr_plus_2",
                sessionId = "sess_isha_1",
                timestampMs = 1_750_000_060_000L,
                deltaRakats = +1,
                previousCompleted = 1,
                newCompleted = 2,
                reason = "manual_plus_one",
            ),
            CorrectionEvent(
                eventId = "corr_minus_3",
                sessionId = "sess_isha_1",
                timestampMs = 1_750_000_090_000L,
                deltaRakats = -1,
                previousCompleted = 2,
                newCompleted = 1,
                reason = "manual_minus_one",
            ),
        )

        val encoded = json.encodeToString(events)
        val decoded = json.decodeFromString<List<CorrectionEvent>>(encoded)

        assertEquals(events, decoded)
        assertEquals(3, decoded.size)
        val netDelta = decoded.sumOf { it.deltaRakats }
        assertEquals(1, netDelta)
        assertEquals(decoded.first().previousCompleted + netDelta, decoded.last().newCompleted)
        for (i in 1 until decoded.size) {
            assertEquals(decoded[i - 1].newCompleted, decoded[i].previousCompleted)
            assertTrue(decoded[i].timestampMs > decoded[i - 1].timestampMs)
        }
    }

    @Test
    fun syncEnvelopeReplayDeduplicationIsIdempotentAcrossWatchAndPhone() {
        val dedup = SyncDeduplicator(maxTrackedIds = 32)
        val checkpointEnv = SyncEnvelope(
            envelopeId = "watch_env_101",
            originDeviceId = "wear_os_watch",
            createdAtMs = 1_750_000_200_000L,
            payload = SessionCheckpoint(
                sessionId = "sess_fajr_9",
                prayerId = "fajr_fard",
                prayerName = "Fajr",
                targetRakats = 2,
                completedRakats = 2,
                sajdasInCurrent = 0,
                rukuSeenInCurrent = false,
                qiyamSeenInCurrent = false,
                jalsaSeenInCurrent = false,
                rakatsWithoutRuku = 0,
                captureSourceKey = CaptureSource.WATCH_WRIST.storageKey,
                startedAtMs = 1_750_000_000_000L,
                updatedAtMs = 1_750_000_195_000L,
                sequenceNumber = 12L,
            ),
        )
        val correctionEnv = SyncEnvelope(
            envelopeId = "phone_env_102",
            originDeviceId = "android_phone",
            createdAtMs = 1_750_000_210_000L,
            payload = CorrectionEvent(
                eventId = "corr_watch_fix",
                sessionId = "sess_fajr_9",
                timestampMs = 1_750_000_209_000L,
                deltaRakats = -1,
                previousCompleted = 2,
                newCompleted = 1,
                reason = "manual_minus_one",
            ),
        )

        val cpWire = json.encodeToString(checkpointEnv)
        val corrWire = json.encodeToString(correctionEnv)

        // First delivery from Watch & Phone accepted
        val cpDecoded1 = json.decodeFromString<SyncEnvelope<SessionCheckpoint>>(cpWire)
        val corrDecoded1 = json.decodeFromString<SyncEnvelope<CorrectionEvent>>(corrWire)
        assertTrue(dedup.shouldAccept(cpDecoded1.envelopeId))
        assertTrue(dedup.shouldAccept(corrDecoded1.envelopeId))
        assertEquals(CaptureSource.WATCH_WRIST, cpDecoded1.payload.captureSource())

        // Replayed / retried deliveries are dropped idempotently
        val cpDecodedReplay = json.decodeFromString<SyncEnvelope<SessionCheckpoint>>(cpWire)
        val corrDecodedReplay = json.decodeFromString<SyncEnvelope<CorrectionEvent>>(corrWire)
        assertFalse(dedup.shouldAccept(cpDecodedReplay.envelopeId))
        assertFalse(dedup.shouldAccept(corrDecodedReplay.envelopeId))
        assertEquals(2, dedup.trackedCount())
    }

    @Test
    fun prayerSessionSahwHonorsResultTashahhudLockAcrossMatAndFullBody() {
        val session = PrayerSession(Prayers.all.first { it.name == "Fajr" })
        var sahwEvents = 0
        session.onEvent = { ev ->
            if (ev is SessionEvent.SajdaSahwDetected) sahwEvents++
        }

        // Prayer Mat Sajda Sahw: result.inTashahhudLock is false -> counter must NOT enter tashahhud lock
        session.onFusionResult(
            com.namazcounter.domain.fusion.FusionStatus(
                timestampMs = 50_000L,
                mode = TrackingMode.PRAYER_MAT,
                currentState = com.namazcounter.domain.fusion.PrayerPhaseState.IDLE,
                eventType = com.namazcounter.domain.fusion.FusionEventType.SAJDA_SAHW_DETECTED,
                inTashahhudLock = false,
                lastRakatConfidence = CounterConfidence.HIGH,
                completedRakats = 2,
            )
        )
        assertEquals(1, sahwEvents)
        assertFalse(
            session.state.value.counter.inTashahhudLock,
            "Prayer Mat Sajda Sahw must not falsely set inTashahhudLock = true",
        )

        // Full-body Sajda Sahw inside TASHAHHUD: result.inTashahhudLock is true -> preserved
        session.onFusionResult(
            com.namazcounter.domain.fusion.FusionStatus(
                timestampMs = 60_000L,
                mode = TrackingMode.POCKET_CHEST,
                currentState = com.namazcounter.domain.fusion.PrayerPhaseState.TASHAHHUD,
                eventType = com.namazcounter.domain.fusion.FusionEventType.SAJDA_SAHW_DETECTED,
                inTashahhudLock = true,
                lastRakatConfidence = CounterConfidence.HIGH,
                completedRakats = 2,
            )
        )
        assertEquals(2, sahwEvents)
        assertTrue(
            session.state.value.counter.inTashahhudLock,
            "Full-body Sajda Sahw inside TASHAHHUD must preserve inTashahhudLock = true",
        )
    }
}
