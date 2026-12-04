package com.namazcounter.wear.recording

import com.namazcounter.domain.CrownOrientation
import com.namazcounter.domain.PrayerHandStyle
import com.namazcounter.domain.Prayers
import com.namazcounter.domain.WatchPostureAnchors
import com.namazcounter.domain.WristSide
import com.namazcounter.wear.session.WearSessionUiState
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DebugCsvRecorderTest {

    @Test
    fun recorderIsDisabledByDefaultInUiStateAndBlockedWhenFeatureGatedOff() {
        val defaultUi = WearSessionUiState()
        assertFalse(defaultUi.debugRecorderEnabled, "Debug CSV recorder must default to OFF")

        val tmpDir = Files.createTempDirectory("wear_rec_blocked").toFile()
        try {
            val blocked = DebugCsvRecorder(
                baseFilesDir = tmpDir,
                featureAllowed = false,
                deviceModel = "Pixel Watch Test",
                androidSdkInt = 35,
            )
            val uuid = blocked.start(
                prayer = Prayers.all.first { it.name == "Fajr" },
                wristSide = WristSide.LEFT,
                crownOrientation = CrownOrientation.CROWN_RIGHT,
                handStyle = PrayerHandStyle.FOLDED_CHEST,
                anchors = WatchPostureAnchors.defaultFor(),
            )
            assertNull(uuid, "Release/gated recorder must refuse to start")
            assertFalse(blocked.isRecording)
            assertEquals(0, blocked.savedRecordingCount())
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun writesReplayCompatibleUuidCsvAndMetaJson() {
        val tmpDir = Files.createTempDirectory("wear_rec_ok").toFile()
        try {
            val recorder = DebugCsvRecorder(
                baseFilesDir = tmpDir,
                featureAllowed = true,
                deviceModel = "Pixel Watch 3",
                androidSdkInt = 35,
            )
            val prayer = Prayers.all.first { it.name == "Maghrib" }
            val anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)
            val fixedUuid = "11111111-2222-3333-4444-555555555555"

            val started = recorder.start(
                prayer = prayer,
                wristSide = WristSide.RIGHT,
                crownOrientation = CrownOrientation.CROWN_LEFT,
                handStyle = PrayerHandStyle.FOLDED_CHEST,
                anchors = anchors,
                nominalHz = 50,
                startedEpochMs = 1_750_000_000_000L,
                sessionUuid = fixedUuid,
            )
            assertEquals(fixedUuid, started)
            assertTrue(recorder.isRecording)

            var nanos = 50_000_000_000L
            repeat(100) {
                recorder.appendSample(
                    elapsedRealtimeNanos = nanos,
                    gx = 0.2f, gy = 9.7f, gz = 0.3f,
                    ax = 0.01f, ay = -0.02f, az = 0.03f,
                    wx = 0.0f, wy = 0.01f, wz = -0.01f,
                )
                nanos += 20_000_000L // 50 Hz
            }

            val summary = recorder.stop(expectedRakats = 3, endedEpochMs = 1_750_000_002_000L)
            assertNotNull(summary)
            assertFalse(recorder.isRecording)
            assertEquals(fixedUuid, summary.sessionUuid)
            assertEquals(100L, summary.sampleCount)
            assertEquals(0, summary.gapsOver1Sec)
            assertEquals(20L, summary.maxGapMs)
            assertEquals(1, recorder.savedRecordingCount())

            val csvLines = summary.csvFile.readLines()
            assertEquals("timestamp_ms,gx,gy,gz,ax,ay,az,wx,wy,wz", csvLines.first())
            assertEquals(101, csvLines.size)
            assertTrue(csvLines[1].startsWith("0,"))
            assertTrue(csvLines[2].startsWith("20,"))

            val metaText = summary.metaFile.readText()
            assertTrue(metaText.contains(""""sessionId": "$fixedUuid""""))
            assertTrue(metaText.contains(""""prayerName": "Maghrib""""))
            assertTrue(metaText.contains(""""wristSide": "right""""))
            assertTrue(metaText.contains(""""crownOrientation": "crown_left""""))
            assertTrue(metaText.contains(""""nominalHz": 50"""))
            assertTrue(metaText.contains(""""gapsOver1Sec": 0"""))
            assertTrue(metaText.contains(""""qiyam": ["""))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun twentyMinuteMonotonicCaptureHasZeroGapsAndDetectsInjectedStall() {
        val stats25Hz = SensorTimingStats(gapThresholdMs = 1_000L)
        var nanos = 100_000_000_000L
        // 20 minutes at 25 Hz = 30,001 samples (0..1,200,000 ms)
        repeat(30_001) {
            stats25Hz.onSampleNanos(nanos)
            nanos += 40_000_000L
        }
        assertEquals(30_001L, stats25Hz.sampleCount)
        assertEquals(1_200_000L, stats25Hz.elapsedMs)
        assertEquals(40L, stats25Hz.maxGapMs)
        assertEquals(0, stats25Hz.gapsOverThreshold)

        // Inject a 1.25s stall -> must increment gapsOverThreshold to 1
        nanos += 1_210_000_000L // total delta = 1_250 ms
        stats25Hz.onSampleNanos(nanos)
        assertEquals(1, stats25Hz.gapsOverThreshold)
        assertEquals(1_250L, stats25Hz.maxGapMs)
    }
}
