package com.namazcounter.replay

import com.namazcounter.domain.Posture
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.Quat
import com.namazcounter.domain.fusion.RawSensorType
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PhoneReplayRunnerTest {

    private fun buildSyntheticChestCsv(rakats: Int, includeGt: Boolean = true): String {
        val sb = StringBuilder()
        sb.append("t_ns,type,v0,v1,v2,v3,accuracy\n")

        var tMs = 1000L
        var curFlex = 0f
        var curH = 0f

        fun emitSample(flexDeg: Float, hM: Float, azWorld: Float) {
            val tsNs = tMs * 1_000_000L
            val rad = flexDeg * PI.toFloat() / 180f
            // World +Z up; upright device has +Y = world +Z, so start from q0 = Rx(+90 deg) and pitch forward by -rad
            val q = Quat.fromAxisAngle(1f, 0f, 0f, (PI.toFloat() * 0.5f) - rad)
            val gx = 0f
            val gy = 9.80665f * cos(rad)
            val gz = 9.80665f * sin(rad)
            // Device components of world +Z acceleration azWorld (aligned with gravity vector direction)
            val lx = 0f
            val ly = azWorld * cos(rad)
            val lz = azWorld * sin(rad)
            sb.append("$tsNs,GAME_ROTATION_VECTOR,${q.x},${q.y},${q.z},${q.w},3\n")
            sb.append("$tsNs,GRAVITY,$gx,$gy,$gz,0,3\n")
            sb.append("$tsNs,LINEAR_ACCEL,$lx,$ly,$lz,0,3\n")
            sb.append("$tsNs,ACCEL,${gx + lx},${gy + ly},${gz + lz},0,3\n")
            sb.append("$tsNs,GYRO,0,0,0,0,3\n")
            sb.append("$tsNs,PROXIMITY,0,1,0,0,3\n")
            sb.append("$tsNs,LIGHT,2,0,0,0,3\n")
            tMs += 20L
        }

        fun hold(flexDeg: Float, hM: Float, durMs: Long, gtLabel: String?) {
            val transSteps = 40 // 800 ms minimum-jerk transition
            val dtSec = 0.02f
            val startF = curFlex
            val startH = curH
            val dh = hM - startH
            if (startF != flexDeg || dh != 0f) {
                val totalT = transSteps * dtSec
                for (i in 1..transSteps) {
                    val u = i.toFloat() / transSteps.toFloat()
                    val s = u * u * u * (10f - 15f * u + 6f * u * u)
                    val sdd = (60f * u - 180f * u * u + 120f * u * u * u) / (totalT * totalT)
                    emitSample(startF + (flexDeg - startF) * s, startH + dh * s, dh * sdd)
                }
            }
            curFlex = flexDeg
            curH = hM
            if (includeGt && gtLabel != null) {
                sb.append("${(tMs + 600L) * 1_000_000L},gt,$gtLabel,0,0,0,3\n")
            }
            val holdSteps = (durMs / 20L).toInt()
            for (i in 0 until holdSteps) {
                emitSample(flexDeg, hM, 0f)
            }
        }

        for (r in 1..rakats) {
            hold(0f, 0f, 3500L, "Q")
            hold(82f, -0.20f, 2500L, "R")
            hold(0f, 0f, 1500L, "Q")
            hold(125f, -0.95f, 3000L, "S")
            hold(12f, -0.48f, 2200L, "J")
            hold(125f, -0.95f, 3000L, "S")
        }
        hold(12f, -0.48f, 4000L, "J")
        return sb.toString()
    }

    private fun buildSyntheticWalkingNegativeCsv(durationSec: Int = 60): String {
        val sb = StringBuilder()
        sb.append("t_ns,type,v0,v1,v2,v3,accuracy\n")
        var tMs = 1000L
        val steps = durationSec * 50
        for (i in 0 until steps) {
            val tSec = i * 0.02f
            val tsNs = tMs * 1_000_000L
            val bounce = 3.2f * sin(2f * PI.toFloat() * 1.85f * tSec)
            sb.append("$tsNs,GAME_ROTATION_VECTOR,0,0,0,1,3\n")
            sb.append("$tsNs,GRAVITY,0,9.80665,0,0,3\n")
            sb.append("$tsNs,LINEAR_ACCEL,0,$bounce,0,0,3\n")
            sb.append("$tsNs,ACCEL,0,${9.80665f + bounce},0,0,3\n")
            sb.append("$tsNs,GYRO,0.2,0.1,0.1,0,3\n")
            sb.append("$tsNs,PROXIMITY,0,1,0,0,3\n")
            sb.append("$tsNs,LIGHT,2,0,0,0,3\n")
            tMs += 20L
        }
        return sb.toString()
    }

    @Test
    fun syntheticPositiveAndNegativePhoneCsvReplay() {
        val posCsv = buildSyntheticChestCsv(rakats = 2, includeGt = true)
        val (posEvents, posGt) = PhoneReplayLoader.parseCsv(posCsv)
        val posMeta = PhoneReplayLoader.parseMetaJson(
            """{"sessionId":"syn_pos_2r","mode":"POCKET_CHEST","prayer":"Fajr","expectedRakats":2,"isNegative":false}"""
        )
        val posSession = RecordedPhoneSession(posMeta, posEvents, posGt)

        val negCsv = buildSyntheticWalkingNegativeCsv(durationSec = 45)
        val (negEvents, negGt) = PhoneReplayLoader.parseCsv(negCsv)
        val negMeta = PhoneReplayLoader.parseMetaJson(
            """{"sessionId":"syn_neg_walk","mode":"POCKET_CHEST","prayer":"Walk","expectedRakats":0,"isNegative":true}"""
        )
        val negSession = RecordedPhoneSession(negMeta, negEvents, negGt)

        val report = PhoneReplayRunner.evaluateBatch(listOf(posSession, negSession))
        assertEquals(2, report.totalSessions)
        assertEquals(1.0, report.exactSessionAccuracy, 1e-6)
        assertEquals(0, report.negativeFalseRakats)
        assertEquals(0, report.totalMissedRakats)
        val sajdaStats = report.aggregateStepStats[Posture.SAJDA]!!
        assertTrue(sajdaStats.recall >= 0.98, "Expected Sajda recall >= 0.98, got ${sajdaStats.recall}")
        assertTrue(sajdaStats.precision >= 0.98, "Expected Sajda precision >= 0.98, got ${sajdaStats.precision}")
    }

    @Test
    fun realPhoneRecordingsAcceptanceWhenPresent() {
        val dir = File("recordings/phone")
        val sessions = PhoneReplayLoader.loadDirectory(dir)
        if (sessions.isEmpty()) {
            // Gracefully skip when no physical phone recordings are checked in
            return
        }
        val report = PhoneReplayRunner.evaluateBatch(sessions)
        assertTrue(
            report.exactSessionAccuracy >= 0.95,
            "Phone replay exact-session accuracy ${report.exactSessionAccuracy} < 0.95",
        )
        assertEquals(0, report.negativeFalseRakats, "Expected 0 false rakats on negative phone recordings")
        val sajda = report.aggregateStepStats[Posture.SAJDA]
        if (sajda != null && (sajda.truePositives + sajda.falseNegatives) > 0) {
            assertTrue(sajda.recall >= 0.98, "Sajda recall ${sajda.recall} < 0.98")
            assertTrue(sajda.precision >= 0.98, "Sajda precision ${sajda.precision} < 0.98")
        }
    }

    @Test
    fun loaderFromFilesHandlesOutOfOrderNaNCommentsMarkersAndEscapedMeta() {
        val csvFile = File.createTempFile("namaz_replay_test_", ".csv")
        val metaFile = File.createTempFile("namaz_replay_test_", ".meta.json")
        try {
            csvFile.writeText(
                """
                # Comment header line
                t_ns,type,v0,v1,v2,v3,accuracy
                2000000000,PROXIMITY,0,1,0,0,3
                1000000000,PROXIMITY,5,0,0,0,3
                1500000000,PROXIMITY,NaN,0,0,0,3
                1600000000,LIGHT,Infinity,0,0,0,3
                1700000000,ACCEL,0.1,bad,9.8,0,3
                1800000000,GAME_ROTATION_VECTOR,0,0,0,NaN,3
                1900000000,gt,M,0,0,0,3
                1200000000,gt,S,0,0,0,3
                """.trimIndent()
            )
            metaFile.writeText(
                """
                {
                  "sessionId": "test_escaped_meta",
                  "mode": "POCKET_TROUSER",
                  "prayer": "Maghrib",
                  "expectedRakats": 3,
                  "isNegative": TRUE,
                  "deviceModel": "Pixel 9 \"Pro\" \\ Fold"
                }
                """.trimIndent()
            )

            val session = PhoneReplayLoader.loadFromFiles(csvFile, metaFile)
            assertEquals("test_escaped_meta", session.metadata.sessionId)
            assertEquals(TrackingMode.POCKET_TROUSER, session.metadata.mode)
            assertEquals("Maghrib", session.metadata.prayer)
            assertEquals(3, session.metadata.expectedRakats)
            assertEquals(true, session.metadata.isNegative)
            assertEquals("Pixel 9 \"Pro\" \\ Fold", session.metadata.deviceModel)

            // Only the 2 finite valid sensor rows survive, sorted chronologically (1000 ms then 2000 ms)
            assertEquals(2, session.events.size, "Malformed and NaN/Infinity rows must be skipped, never coerced to 0f")
            assertEquals(1_000_000_000L, session.events[0].timestampNanos)
            assertEquals(5f, session.events[0].v0)
            assertEquals(0f, session.events[0].v1)
            assertEquals(2_000_000_000L, session.events[1].timestampNanos)
            assertEquals(0f, session.events[1].v0)
            assertEquals(1f, session.events[1].v1)

            // Ground-truth markers sorted chronologically; 'M' preserved with null posture
            assertEquals(2, session.groundTruth.size)
            assertEquals("S", session.groundTruth[0].label)
            assertEquals(Posture.SAJDA, session.groundTruth[0].posture)
            assertEquals("M", session.groundTruth[1].label)
            assertEquals(null, session.groundTruth[1].posture)
        } finally {
            csvFile.delete()
            metaFile.delete()
        }
    }

    @Test
    fun evaluateGroundTruthTracksTpFpFnAndIgnoresManualMMarker() {
        val gt = listOf(
            PhoneGroundTruthMarker(10_000L, "Q", Posture.QIYAM),
            PhoneGroundTruthMarker(20_000L, "R", Posture.RUKU),
            PhoneGroundTruthMarker(30_000L, "S", Posture.SAJDA),
            PhoneGroundTruthMarker(35_000L, "M", null), // Generic manual marker -> ignored
            PhoneGroundTruthMarker(40_000L, "S", Posture.SAJDA),
        )
        val predicted = listOf(
            10_400L to Posture.QIYAM, // TP (within 1800 ms)
            25_000L to Posture.RUKU,  // FP (> 1800 ms from 20_000) -> RUKU has 1 FP, 1 FN
            30_200L to Posture.SAJDA, // TP for first Sajda
            30_900L to Posture.SAJDA, // Extra duplicate Sajda -> FP
            // Second Sajda at 40_000 missed -> FN
        )

        val stats = PhoneReplayRunner.evaluateGroundTruth(gt, predicted)
        val qiyam = stats[Posture.QIYAM]!!
        assertEquals(1, qiyam.truePositives)
        assertEquals(0, qiyam.falsePositives)
        assertEquals(0, qiyam.falseNegatives)

        val ruku = stats[Posture.RUKU]!!
        assertEquals(0, ruku.truePositives)
        assertEquals(1, ruku.falsePositives)
        assertEquals(1, ruku.falseNegatives)

        val sajda = stats[Posture.SAJDA]!!
        assertEquals(1, sajda.truePositives)
        assertEquals(1, sajda.falsePositives)
        assertEquals(1, sajda.falseNegatives)
    }

    @Test
    fun replaySessionDoesNotDuplicateOnsetOnSajdaUnknownSajdaFlicker() {
        // Prayer Mat session: Sajda 1 -> 2.0 s sensor gap (GAP_FROZEN -> IDLE/UNKNOWN) -> resume Sajda 1
        val sb = StringBuilder()
        sb.append("t_ns,type,v0,v1,v2,v3,accuracy\n")
        var tMs = 1_000L
        fun emitMat(proxNear: Boolean, lux: Float, az: Float) {
            val tsNs = tMs * 1_000_000L
            sb.append("$tsNs,ACCEL,0,0,${9.80665f + az},0,3\n")
            sb.append("$tsNs,LINEAR_ACCEL,0,0,$az,0,3\n")
            sb.append("$tsNs,PROXIMITY,${if (proxNear) "0,1" else "5,0"},0,0,3\n")
            sb.append("$tsNs,LIGHT,$lux,0,0,0,3\n")
            tMs += 20L
        }
        // Baseline room lux for 1 s
        repeat(50) { emitMat(proxNear = false, lux = 120f, az = 0f) }
        // First Sajda 1 hold (2.0 s) with ground truth marker
        sb.append("${(tMs + 1_500L) * 1_000_000L},gt,S,0,0,0,3\n")
        repeat(100) { i -> emitMat(proxNear = true, lux = 8f, az = if (i == 2) 0.35f else 0f) }
        // Inject 2.0 s sensor gap (triggers GAP_FROZEN -> IDLE/UNKNOWN) then resume same Sajda 1 hold
        tMs += 2_000L
        repeat(100) { i -> emitMat(proxNear = true, lux = 8f, az = if (i == 2) 0.35f else 0f) }

        val (events, gt) = PhoneReplayLoader.parseCsv(sb.toString())
        val meta = PhoneReplayMetadata(
            sessionId = "mat_flicker",
            mode = TrackingMode.PRAYER_MAT,
            expectedRakats = 0,
            isNegative = true,
        )
        val outcome = PhoneReplayRunner.replaySession(RecordedPhoneSession(meta, events, gt))
        val sajdaStats = outcome.stepStats[Posture.SAJDA]!!
        assertEquals(1, sajdaStats.truePositives, "First Sajda onset must match ground truth")
        assertEquals(0, sajdaStats.falsePositives, "SAJDA_1 -> UNKNOWN -> SAJDA_1 flicker must not emit a duplicate onset")
    }
}
