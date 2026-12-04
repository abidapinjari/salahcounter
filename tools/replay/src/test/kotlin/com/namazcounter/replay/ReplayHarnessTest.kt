package com.namazcounter.replay

import com.namazcounter.domain.CrownOrientation
import com.namazcounter.domain.PrayerHandStyle
import com.namazcounter.domain.Vec3
import com.namazcounter.domain.WatchPostureAnchors
import com.namazcounter.domain.WristSide
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReplayHarnessTest {

    private fun toRawWristGravity(
        canonicalUnit: Vec3,
        wrist: WristSide,
        crown: CrownOrientation,
    ): Vec3 {
        val mirrorX = if (wrist == WristSide.RIGHT) -1f else 1f
        val flipCrown = if (crown == CrownOrientation.CROWN_LEFT) -1f else 1f
        // Inverse of normalizeWristGravity, scaled to 9.81 m/s^2
        return Vec3(
            x = canonicalUnit.x * mirrorX * flipCrown * 9.81f,
            y = canonicalUnit.y * flipCrown * 9.81f,
            z = canonicalUnit.z * 9.81f,
        )
    }

    private fun buildSynthetic50HzSessionCsv(
        rakats: Int,
        anchors: WatchPostureAnchors,
        wrist: WristSide = WristSide.LEFT,
        crown: CrownOrientation = CrownOrientation.CROWN_RIGHT,
        abortMidLastRakatAfterSajda1: Boolean = false,
    ): String {
        val sb = StringBuilder()
        sb.appendLine("timestamp_ms,gx,gy,gz,ax,ay,az,wx,wy,wz")
        var t = 0L
        val dt = 20L // 50 Hz

        fun appendHold(canonical: Vec3, durationMs: Long) {
            val raw = toRawWristGravity(canonical, wrist, crown)
            val steps = (durationMs / dt).toInt()
            repeat(steps) {
                sb.appendLine("$t,${raw.x},${raw.y},${raw.z},0.02,-0.01,0.01,0.01,0.01,0.0")
                t += dt
            }
        }

        for (r in 1..rakats) {
            appendHold(anchors.qiyam, 1_500L)
            appendHold(anchors.ruku, 1_500L)
            appendHold(anchors.qiyam, 1_200L)
            appendHold(anchors.sajda, 1_500L)
            if (abortMidLastRakatAfterSajda1 && r == rakats) {
                break
            }
            appendHold(anchors.jalsa, 1_200L)
            appendHold(anchors.sajda, 1_500L)
            // Sit in Jalsa/Tashahhud after completing rakat (longer on final rakat)
            appendHold(anchors.jalsa, if (r == rakats) 3_500L else 1_200L)
        }
        return sb.toString()
    }

    @Test
    fun parsesCsvAndMetaJsonFromDirectoryAndComputesExactMetricsAndAblation() {
        val anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)
        val tmpDir = Files.createTempDirectory("namaz_replay_test").toFile()
        try {
            // Session 1: Fajr 2 rakats (Left wrist, Crown right, 50 Hz)
            File(tmpDir, "01_fajr.csv").writeText(
                buildSynthetic50HzSessionCsv(rakats = 2, anchors = anchors)
            )
            File(tmpDir, "01_fajr.meta.json").writeText(
                """
                {
                  "sessionId": "fajr_50hz_left",
                  "prayerId": "fajr_fard",
                  "prayerName": "Fajr",
                  "targetRakats": 2,
                  "expectedRakats": 2,
                  "wristSide": "left",
                  "crownOrientation": "crown_right",
                  "handStyle": "folded_chest",
                  "nominalHz": 50,
                  "anchors": {
                    "qiyam": [${anchors.qiyam.x}, ${anchors.qiyam.y}, ${anchors.qiyam.z}],
                    "ruku": [${anchors.ruku.x}, ${anchors.ruku.y}, ${anchors.ruku.z}],
                    "sajda": [${anchors.sajda.x}, ${anchors.sajda.y}, ${anchors.sajda.z}],
                    "jalsa": [${anchors.jalsa.x}, ${anchors.jalsa.y}, ${anchors.jalsa.z}]
                  }
                }
                """.trimIndent()
            )

            // Session 2: Maghrib 3 rakats (Right wrist, Crown left, 50 Hz)
            File(tmpDir, "02_maghrib.csv").writeText(
                buildSynthetic50HzSessionCsv(
                    rakats = 3,
                    anchors = anchors,
                    wrist = WristSide.RIGHT,
                    crown = CrownOrientation.CROWN_LEFT,
                )
            )
            File(tmpDir, "02_maghrib.meta.json").writeText(
                """
                {
                  "sessionId": "maghrib_50hz_right_crown_left",
                  "prayerId": "maghrib_fard",
                  "prayerName": "Maghrib",
                  "targetRakats": 3,
                  "expectedRakats": 3,
                  "wristSide": "right",
                  "crownOrientation": "crown_left",
                  "handStyle": "folded_chest",
                  "nominalHz": 50
                }
                """.trimIndent()
            )

            // Session 3: Aborted during Rakat 2 after Sajda 1 -> stopSession must NOT promote to 2
            File(tmpDir, "03_aborted.csv").writeText(
                buildSynthetic50HzSessionCsv(
                    rakats = 2,
                    anchors = anchors,
                    abortMidLastRakatAfterSajda1 = true,
                )
            )
            File(tmpDir, "03_aborted.meta.json").writeText(
                """
                {
                  "sessionId": "aborted_after_sajda1",
                  "prayerId": "fajr_fard",
                  "prayerName": "Fajr",
                  "targetRakats": 2,
                  "expectedRakats": 1,
                  "wristSide": "left",
                  "crownOrientation": "crown_right",
                  "handStyle": "folded_chest",
                  "nominalHz": 50
                }
                """.trimIndent()
            )

            val loaded = ReplayLoader.loadDirectory(tmpDir)
            assertEquals(3, loaded.size)
            assertEquals("fajr_50hz_left", loaded[0].metadata.sessionId)
            assertTrue(loaded[0].metadata.anchors != null)

            val ablation = ReplayRunner.run50HzTo25HzAblation(loaded)

            // 50 Hz full-rate assertions
            assertEquals(3, ablation.fullRateMetrics.totalSessions)
            assertEquals(3, ablation.fullRateMetrics.exactMatches)
            assertEquals(1.0, ablation.fullRateMetrics.exactSessionAccuracy)
            assertEquals(0, ablation.fullRateMetrics.totalFalseExtras)
            assertEquals(0, ablation.fullRateMetrics.totalMisses)

            // 25 Hz downsampled ablation assertions (every 2nd sample processed)
            assertEquals(3, ablation.downsampled25HzMetrics.totalSessions)
            assertEquals(3, ablation.downsampled25HzMetrics.exactMatches)
            assertEquals(1.0, ablation.downsampled25HzMetrics.exactSessionAccuracy)
            assertEquals(0, ablation.downsampled25HzMetrics.totalFalseExtras)
            assertEquals(0, ablation.downsampled25HzMetrics.totalMisses)
            assertEquals(0.0, ablation.accuracyDelta)
            assertTrue(
                ablation.downsampled25HzMetrics.outcomes[0].processedSamples <
                    ablation.fullRateMetrics.outcomes[0].processedSamples
            )
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun metricsAccuratelyCountFalseExtrasAndMisses() {
        val anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)
        val twoRakatSamples = ReplayLoader.parseCsv(
            buildSynthetic50HzSessionCsv(rakats = 2, anchors = anchors)
        )

        // Expected 1 but predicted 2 -> 1 false extra
        val extraSession = RecordedSession(
            metadata = ReplayMetadata(sessionId = "extra_case", targetRakats = 2, expectedRakats = 1),
            samples = twoRakatSamples,
        )
        // Expected 4 but predicted 2 -> 2 misses
        val missSession = RecordedSession(
            metadata = ReplayMetadata(sessionId = "miss_case", targetRakats = 4, expectedRakats = 4),
            samples = twoRakatSamples,
        )

        val metrics = ReplayRunner.evaluateBatch(listOf(extraSession, missSession))
        assertEquals(2, metrics.totalSessions)
        assertEquals(0, metrics.exactMatches)
        assertEquals(0.0, metrics.exactSessionAccuracy)
        assertEquals(1, metrics.sessionsWithFalseExtras)
        assertEquals(1, metrics.totalFalseExtras)
        assertEquals(1, metrics.sessionsWithMisses)
        assertEquals(2, metrics.totalMisses)
    }
}
