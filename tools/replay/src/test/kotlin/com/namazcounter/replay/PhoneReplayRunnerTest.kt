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
            sb.append("$tsNs,PROXIMITY,1,0,0,0,3\n")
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
            sb.append("$tsNs,PROXIMITY,1,0,0,0,3\n")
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
}
