package com.namazcounter.replay

import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.CrownOrientation
import com.namazcounter.domain.PrayerHandStyle
import com.namazcounter.domain.Vec3
import com.namazcounter.domain.WatchPostureAnchors
import com.namazcounter.domain.WristSide
import java.io.File
import java.nio.file.Files
import kotlin.math.sin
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
        injectGapMidRakat2Ms: Long = 0L,
        useBriefRiseRearm: Boolean = false,
        tashahhudTailMs: Long = 3_500L,
        tiltNoiseDeg: Float = 0f,
    ): String {
        val sb = StringBuilder()
        sb.appendLine("timestamp_ms,gx,gy,gz,ax,ay,az,wx,wy,wz")
        var t = 0L
        val dt = 20L // 50 Hz
        var sampleIdx = 0

        fun appendHold(
            canonical: Vec3,
            durationMs: Long,
            ax: Float = 0.02f,
            ay: Float = -0.01f,
            az: Float = 0.01f,
            wx: Float = 0.01f,
            wy: Float = 0.01f,
            wz: Float = 0.0f,
        ) {
            val steps = (durationMs / dt).toInt()
            repeat(steps) {
                val jitter = if (tiltNoiseDeg > 0f) {
                    (sin(sampleIdx * 0.37) * (tiltNoiseDeg / 57.3f)).toFloat()
                } else {
                    0f
                }
                val perturbed = Vec3(
                    canonical.x + jitter * 0.5f,
                    canonical.y + jitter * 0.3f,
                    canonical.z - jitter * 0.4f,
                ).normalized()
                val raw = toRawWristGravity(perturbed, wrist, crown)
                sb.appendLine("$t,${raw.x},${raw.y},${raw.z},$ax,$ay,$az,$wx,$wy,$wz")
                t += dt
                sampleIdx++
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
            if (injectGapMidRakat2Ms > 0L && r == 2) {
                // Inject monotonic sensor gap > 1.0s
                t += injectGapMidRakat2Ms
            }
            if (useBriefRiseRearm) {
                // Fast upward rise transition (~900ms so 500ms smoothing window sustains >=400ms verified rise)
                // ~65% toward Jalsa (~48 deg outside Jalsa's 25 deg entry cone, so never enters static Jalsa)
                val midRise = Vec3(
                    anchors.sajda.x * 0.35f + anchors.jalsa.x * 0.65f,
                    anchors.sajda.y * 0.35f + anchors.jalsa.y * 0.65f,
                    anchors.sajda.z * 0.35f + anchors.jalsa.z * 0.65f,
                ).normalized()
                appendHold(
                    midRise,
                    900L,
                    ax = midRise.x * 0.9f,
                    ay = midRise.y * 0.9f,
                    az = midRise.z * 0.9f,
                    wx = 0.6f,
                    wy = 0.2f,
                    wz = 0.1f,
                )
            } else {
                appendHold(anchors.jalsa, 1_200L)
            }
            appendHold(anchors.sajda, 1_500L)
            appendHold(anchors.jalsa, if (r == rakats) tashahhudTailMs else 1_200L)
        }
        return sb.toString()
    }

    @Test
    fun parsesCsvAndMetaJsonFromDirectoryAndComputesExactMetricsAndAblation() {
        val anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)
        val tmpDir = Files.createTempDirectory("namaz_replay_test").toFile()
        try {
            File(tmpDir, "01_fajr.csv").writeText(
                buildSynthetic50HzSessionCsv(rakats = 2, anchors = anchors),
            )
            File(tmpDir, "01_fajr.meta.json").writeText(
                """
                {
                  "sessionId": "fajr_50hz_left",
                  "participantId": "P01",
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
                """.trimIndent(),
            )

            File(tmpDir, "02_maghrib.csv").writeText(
                buildSynthetic50HzSessionCsv(
                    rakats = 3,
                    anchors = anchors,
                    wrist = WristSide.RIGHT,
                    crown = CrownOrientation.CROWN_LEFT,
                ),
            )
            File(tmpDir, "02_maghrib.meta.json").writeText(
                """
                {
                  "sessionId": "maghrib_50hz_right_crown_left",
                  "participantId": "P02",
                  "prayerId": "maghrib_fard",
                  "prayerName": "Maghrib",
                  "targetRakats": 3,
                  "expectedRakats": 3,
                  "wristSide": "right",
                  "crownOrientation": "crown_left",
                  "handStyle": "folded_chest",
                  "nominalHz": 50
                }
                """.trimIndent(),
            )

            File(tmpDir, "03_aborted.csv").writeText(
                buildSynthetic50HzSessionCsv(
                    rakats = 2,
                    anchors = anchors,
                    abortMidLastRakatAfterSajda1 = true,
                ),
            )
            File(tmpDir, "03_aborted.meta.json").writeText(
                """
                {
                  "sessionId": "aborted_after_sajda1",
                  "participantId": "P03",
                  "prayerId": "fajr_fard",
                  "prayerName": "Fajr",
                  "targetRakats": 2,
                  "expectedRakats": 1,
                  "wristSide": "left",
                  "crownOrientation": "crown_right",
                  "handStyle": "folded_chest",
                  "nominalHz": 50
                }
                """.trimIndent(),
            )

            val loaded = ReplayLoader.loadDirectory(tmpDir)
            assertEquals(3, loaded.size)
            assertEquals("fajr_50hz_left", loaded[0].metadata.sessionId)
            assertEquals("P01", loaded[0].metadata.participantId)
            assertTrue(loaded[0].metadata.anchors != null)

            val ablation = ReplayRunner.run50HzTo25HzAblation(loaded)
            assertEquals(3, ablation.fullRateMetrics.totalSessions)
            assertEquals(3, ablation.fullRateMetrics.exactMatches)
            assertEquals(1.0, ablation.fullRateMetrics.exactSessionAccuracy)
            assertEquals(0, ablation.fullRateMetrics.totalFalseExtras)
            assertEquals(0, ablation.fullRateMetrics.totalMisses)

            assertEquals(3, ablation.downsampled25HzMetrics.totalSessions)
            assertEquals(3, ablation.downsampled25HzMetrics.exactMatches)
            assertEquals(1.0, ablation.downsampled25HzMetrics.exactSessionAccuracy)
            assertEquals(0.0, ablation.accuracyDelta)
            assertTrue(
                ablation.downsampled25HzMetrics.outcomes[0].processedSamples <
                    ablation.fullRateMetrics.outcomes[0].processedSamples,
            )
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun losoCrossValidationAnd2x3SensorRateAblationMatrixHoldZeroFalseExtras() {
        val p1Anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)
        val p2Anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_NAVEL)
        val p3Anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.HANDS_AT_SIDES)
        val p4Anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)

        val cohort = listOf(
            RecordedSession(
                metadata = ReplayMetadata(
                    sessionId = "p01_fajr",
                    participantId = "P01",
                    prayerId = "fajr_fard",
                    prayerName = "Fajr",
                    targetRakats = 2,
                    expectedRakats = 2,
                    wristSide = WristSide.LEFT,
                    crownOrientation = CrownOrientation.CROWN_RIGHT,
                    handStyle = PrayerHandStyle.FOLDED_CHEST,
                    anchors = p1Anchors,
                ),
                samples = ReplayLoader.parseCsv(
                    buildSynthetic50HzSessionCsv(2, p1Anchors, WristSide.LEFT, CrownOrientation.CROWN_RIGHT, tiltNoiseDeg = 6f),
                ),
            ),
            RecordedSession(
                metadata = ReplayMetadata(
                    sessionId = "p02_maghrib",
                    participantId = "P02",
                    prayerId = "maghrib_fard",
                    prayerName = "Maghrib",
                    targetRakats = 3,
                    expectedRakats = 3,
                    wristSide = WristSide.RIGHT,
                    crownOrientation = CrownOrientation.CROWN_LEFT,
                    handStyle = PrayerHandStyle.FOLDED_NAVEL,
                    anchors = p2Anchors,
                ),
                samples = ReplayLoader.parseCsv(
                    buildSynthetic50HzSessionCsv(3, p2Anchors, WristSide.RIGHT, CrownOrientation.CROWN_LEFT, tiltNoiseDeg = 7f),
                ),
            ),
            RecordedSession(
                metadata = ReplayMetadata(
                    sessionId = "p03_dhuhr",
                    participantId = "P03",
                    prayerId = "dhuhr_fard",
                    prayerName = "Dhuhr",
                    targetRakats = 4,
                    expectedRakats = 4,
                    wristSide = WristSide.LEFT,
                    crownOrientation = CrownOrientation.CROWN_LEFT,
                    handStyle = PrayerHandStyle.HANDS_AT_SIDES,
                    anchors = p3Anchors,
                ),
                samples = ReplayLoader.parseCsv(
                    buildSynthetic50HzSessionCsv(4, p3Anchors, WristSide.LEFT, CrownOrientation.CROWN_LEFT, tiltNoiseDeg = 5f),
                ),
            ),
            RecordedSession(
                metadata = ReplayMetadata(
                    sessionId = "p04_isha_brief_rise",
                    participantId = "P04",
                    prayerId = "isha_fard",
                    prayerName = "Isha",
                    targetRakats = 4,
                    expectedRakats = 4,
                    wristSide = WristSide.RIGHT,
                    crownOrientation = CrownOrientation.CROWN_RIGHT,
                    handStyle = PrayerHandStyle.FOLDED_CHEST,
                    anchors = p4Anchors,
                ),
                samples = ReplayLoader.parseCsv(
                    buildSynthetic50HzSessionCsv(
                        4,
                        p4Anchors,
                        WristSide.RIGHT,
                        CrownOrientation.CROWN_RIGHT,
                        useBriefRiseRearm = true,
                        tiltNoiseDeg = 5f,
                    ),
                ),
            ),
        )

        // 1. Full 2x3 Rate x Sensor Ablation Matrix (clean cohort — fidget rejection is tested separately in regression fixtures)
        val matrix = ReplayRunner.runFullSensorAndRateAblation(cohort)
        assertEquals(6, matrix.rows.size)
        for (row in matrix.rows) {
            assertEquals(4, row.metrics.totalSessions, "Row ${row.rateLabel}/${row.channelMode}")
            assertEquals(4, row.metrics.exactMatches, "Exact match expected for ${row.rateLabel}/${row.channelMode}")
            assertEquals(0, row.metrics.totalFalseExtras, "Zero false extras for ${row.rateLabel}/${row.channelMode}")
            assertEquals(0, row.metrics.totalMisses, "Zero misses for ${row.rateLabel}/${row.channelMode}")
        }

        // 2. Zero-leakage Leave-One-Subject-Out (LOSO) evaluation at 25 Hz
        val loso25 = ReplayRunner.runLosoTuning(cohort, decimationFactor = 2)
        assertEquals(4, loso25.folds.size)
        assertEquals(4, loso25.aggregateHeldOutMetrics.totalSessions)
        assertEquals(4, loso25.aggregateHeldOutMetrics.exactMatches)
        assertEquals(1.0, loso25.aggregateHeldOutMetrics.exactSessionAccuracy)
        assertEquals(0, loso25.aggregateHeldOutMetrics.totalFalseExtras)
        assertEquals(0, loso25.aggregateHeldOutMetrics.totalMisses)
        // Regularization keeps default 25°/32°/600ms when defaults already achieve optimal training cost
        assertTrue(loso25.folds.all { it.selectedConfig == ReplayRunner.DEFAULT_TUNING })
    }

    @Test
    fun permanentFieldEdgeCaseRegressionFixturesPass() {
        val anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)

        fun buildCustomTrace(block: (append: (Vec3, Long, Float, Float, Float, Float, Float, Float) -> Unit, jumpMs: (Long) -> Unit) -> Unit): List<ReplaySample> {
            val out = mutableListOf<ReplaySample>()
            var t = 0L
            val dt = 20L
            block(
                { vec, durMs, ax, ay, az, wx, wy, wz ->
                    val raw = toRawWristGravity(vec, WristSide.LEFT, CrownOrientation.CROWN_RIGHT)
                    repeat((durMs / dt).toInt()) {
                        out.add(ReplaySample(t, raw.x, raw.y, raw.z, ax, ay, az, wx, wy, wz))
                        t += dt
                    }
                },
                { delta -> t += delta },
            )
            return out
        }

        // Edge 1: Sujood al-Tilawah (1 Sajda without Ruku -> Qiyam) -> 0 rakats, 0 missed-sujood warnings
        val tilawah = RecordedSession(
            metadata = ReplayMetadata(sessionId = "edge_sujood_tilawah", expectedRakats = 0, targetRakats = 2),
            samples = buildCustomTrace { append, _ ->
                append(anchors.qiyam, 1_400L, 0f, 0f, 0f, 0f, 0f, 0f)
                append(anchors.sajda, 1_500L, 0f, 0f, 0f, 0f, 0f, 0f)
                append(anchors.qiyam, 1_500L, 0f, 0f, 0f, 0f, 0f, 0f)
            },
        )
        val tilawahOut = ReplayRunner.replaySession(tilawah, decimationFactor = 2)
        assertEquals(0, tilawahOut.predictedRakats)
        assertEquals(0, tilawahOut.missedSujoodWarnings)

        // Edge 2: Missed Sujood after Ruku (Qiyam -> Ruku -> Qiyam -> Sajda 1 -> Qiyam) -> 0 rakats, warning + UNCERTAIN
        val missedSujood = RecordedSession(
            metadata = ReplayMetadata(sessionId = "edge_missed_sujood_after_ruku", expectedRakats = 0, targetRakats = 2),
            samples = buildCustomTrace { append, _ ->
                append(anchors.qiyam, 1_400L, 0f, 0f, 0f, 0f, 0f, 0f)
                append(anchors.ruku, 1_400L, 0f, 0f, 0f, 0f, 0f, 0f)
                append(anchors.qiyam, 1_200L, 0f, 0f, 0f, 0f, 0f, 0f)
                append(anchors.sajda, 1_500L, 0f, 0f, 0f, 0f, 0f, 0f)
                append(anchors.qiyam, 1_500L, 0f, 0f, 0f, 0f, 0f, 0f)
            },
        )
        val missedOut = ReplayRunner.replaySession(missedSujood, decimationFactor = 2)
        assertEquals(0, missedOut.predictedRakats)
        assertTrue(missedOut.missedSujoodWarnings >= 1)
        assertEquals(CounterConfidence.UNCERTAIN, missedOut.confidence)

        // Edge 3: Sensor gap > 1.0s mid-Rakat 2 freezes counter with UNCERTAIN and zero false extras
        val gapSession = RecordedSession(
            metadata = ReplayMetadata(sessionId = "edge_sensor_gap", targetRakats = 2, expectedRakats = 1),
            samples = ReplayLoader.parseCsv(
                buildSynthetic50HzSessionCsv(rakats = 2, anchors = anchors, injectGapMidRakat2Ms = 1_600L),
            ),
        )
        val gapOut = ReplayRunner.replaySession(gapSession, decimationFactor = 2)
        assertTrue(gapOut.gapEvents >= 1)
        assertEquals(CounterConfidence.UNCERTAIN, gapOut.confidence)
        assertTrue(gapOut.predictedRakats <= 2)

        // Edge 4: Violent wrist fidgeting / arm waving rejected by Gravity+LinAccel+Gyro (0 false rakats)
        val fidgetSession = RecordedSession(
            metadata = ReplayMetadata(sessionId = "edge_violent_fidget", targetRakats = 2, expectedRakats = 0),
            samples = buildCustomTrace { append, _ ->
                append(anchors.qiyam, 1_400L, 0f, 0f, 0f, 0f, 0f, 0f)
                // Rapid violent wrist shakes crossing Sajda/Jalsa gravity angles with high accel + gyro
                append(anchors.sajda, 1_200L, 3.8f, 2.5f, 1.9f, 3.2f, 2.1f, 1.8f)
                append(anchors.jalsa, 1_200L, 3.6f, 2.4f, 1.7f, 3.1f, 2.0f, 1.5f)
                append(anchors.sajda, 1_200L, 3.9f, 2.6f, 1.8f, 3.4f, 2.2f, 1.9f)
                append(anchors.jalsa, 1_200L, 3.5f, 2.3f, 1.6f, 3.0f, 1.9f, 1.4f)
            },
        )
        val fidgetFull9Axis = ReplayRunner.replaySession(
            fidgetSession,
            decimationFactor = 2,
            channelMode = SensorChannelMode.GRAVITY_LINACCEL_GYRO,
        )
        val fidgetGravityOnly = ReplayRunner.replaySession(
            fidgetSession,
            decimationFactor = 2,
            channelMode = SensorChannelMode.GRAVITY_ONLY,
        )
        assertEquals(0, fidgetFull9Axis.predictedRakats, "9-axis LinAccel+Gyro gating must reject violent wrist fidgeting")
        assertEquals(1, fidgetGravityOnly.predictedRakats, "Gravity-only ablation lacks motion gating and demonstrates value of LinAccel+Gyro")

        // Edge 5: Full 20-Rakaat Taraweeh (10 sets x 2 rakats) completes with 0 drift across all 10 sets
        val taraweehSets = (1..10).map { setIndex ->
            RecordedSession(
                metadata = ReplayMetadata(
                    sessionId = "edge_taraweeh_set_$setIndex",
                    participantId = "P01",
                    prayerId = "taraweeh",
                    prayerName = "Taraweeh #$setIndex",
                    targetRakats = 2,
                    expectedRakats = 2,
                    anchors = anchors,
                ),
                samples = ReplayLoader.parseCsv(
                    buildSynthetic50HzSessionCsv(rakats = 2, anchors = anchors, tashahhudTailMs = 3_000L),
                ),
            )
        }
        val taraweehMetrics = ReplayRunner.evaluateBatch(taraweehSets, decimationFactor = 2)
        assertEquals(10, taraweehMetrics.exactMatches)
        assertEquals(20, taraweehMetrics.outcomes.sumOf { it.predictedRakats })
        assertEquals(0, taraweehMetrics.totalFalseExtras)
        assertEquals(0, taraweehMetrics.totalMisses)
    }

    @Test
    fun metricsAccuratelyCountFalseExtrasAndMisses() {
        val anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)
        val twoRakatSamples = ReplayLoader.parseCsv(
            buildSynthetic50HzSessionCsv(rakats = 2, anchors = anchors),
        )

        val extraSession = RecordedSession(
            metadata = ReplayMetadata(sessionId = "extra_case", targetRakats = 2, expectedRakats = 1),
            samples = twoRakatSamples,
        )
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

    @Test
    fun parsesTrpNanosecondHeadersCaseInsensitiveEnumsAndComputesExitSujud2Latency() {
        assertEquals(1200L, ReplayTuningConfig().graceMs)
        val anchors = WatchPostureAnchors.defaultFor(PrayerHandStyle.FOLDED_CHEST)
        val trpCsv = buildString {
            appendLine("ts_ns,grav_x,grav_y,grav_z,lin_ax,lin_ay,lin_az,gyro_x,gyro_y,gyro_z")
            val debugLines = buildSynthetic50HzSessionCsv(rakats = 2, anchors = anchors).lines().drop(1)
            for (line in debugLines) {
                if (line.isBlank()) continue
                val parts = line.split(",")
                val tsNs = parts[0].toLong() * 1_000_000L
                appendLine("$tsNs,${parts.drop(1).joinToString(",")}")
            }
        }
        val meta = ReplayLoader.parseMetaJson(
            """
            {
              "session_id": "trp_case_test",
              "wrist_side": "RIGHT",
              "crown_orientation": "CROWN_LEFT",
              "hand_style": "HANDS_AT_SIDES",
              "target_rakats": 2,
              "expected_rakats": 2
            }
            """.trimIndent(),
        )
        assertEquals(WristSide.RIGHT, meta.wristSide)
        assertEquals(CrownOrientation.CROWN_LEFT, meta.crownOrientation)
        assertEquals(PrayerHandStyle.HANDS_AT_SIDES, meta.handStyle)

        val samples = ReplayLoader.parseCsv(trpCsv)
        assertTrue(samples.isNotEmpty())
        val metrics = ReplayRunner.evaluateBatch(
            listOf(
                RecordedSession(
                    metadata = ReplayMetadata(
                        sessionId = "latency_test",
                        targetRakats = 2,
                        expectedRakats = 2,
                        anchors = anchors,
                    ),
                    samples = samples,
                ),
            ),
        )
        assertEquals(1, metrics.exactMatches)
        assertTrue(metrics.outcomes.first().exitSujud2LatenciesMs.size == 2)
        assertTrue(metrics.exitSujud2LatencyP50Ms > 0L)
        assertTrue(metrics.exitSujud2LatencyP95Ms >= metrics.exitSujud2LatencyP50Ms)
    }
}
