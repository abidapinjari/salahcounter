package com.namazcounter.replay

import com.namazcounter.domain.PoseIndex
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.Quat
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Tests Camera `POSE` / `POSE_OCCLUDED` CSV loading & replay, tag-grouped batch metrics,
 * and leave-one-session-out [ConfigTuner] cross-validation.
 */
class CameraReplayAndTunerTest {

    private fun buildCameraPoseCsv(rakats: Int, includeBriefJalsaOcclusion: Boolean = false): String {
        val sb = StringBuilder()
        sb.append("t_ns,type,v0,v1,v2,v3,accuracy\n")
        var tMs = 1_000L
        val dtMs = 66L
        val degToRad = (PI / 180.0).toFloat()

        fun emitPose(posture: String, durMs: Long) {
            val (torsoDeg, hipDrop, kneeFolded, headBelowHip) = when (posture) {
                "RUKU" -> listOf(84f, 0.12f, 0f, 0f)
                "SAJDA" -> listOf(124f, 0.92f, 1f, 1f)
                "JALSA" -> listOf(14f, 0.88f, 1f, 0f)
                else -> listOf(6f, 0f, 0f, 0f)
            }
            val steps = (durMs / dtMs).toInt().coerceAtLeast(1)
            repeat(steps) {
                val tsNs = tMs * 1_000_000L
                val hipY = 0.48f + hipDrop * 0.22f
                val torsoLen = 0.22f
                val rad = torsoDeg * degToRad
                val shX = 0.50f + torsoLen * sin(rad)
                val shY = hipY - torsoLen * cos(rad)
                val noseX = shX + 0.06f * sin(rad)
                val noseY = if (headBelowHip > 0.5f) hipY + 0.05f else shY - 0.06f * cos(rad)
                val kneeX = if (kneeFolded > 0.5f) 0.64f else 0.50f
                val kneeY = if (kneeFolded > 0.5f) hipY + 0.08f else hipY + 0.18f
                val ankleX = if (kneeFolded > 0.5f) 0.46f else 0.50f
                val ankleY = if (kneeFolded > 0.5f) hipY + 0.12f else hipY + 0.36f

                sb.append(tsNs).append(",POSE,0,9.81,0,0")
                for (idx in 0 until PoseIndex.COUNT) {
                    val (x, y) = when (idx) {
                        PoseIndex.NOSE -> noseX to noseY
                        PoseIndex.LEFT_SHOULDER -> (shX - 0.03f) to shY
                        PoseIndex.RIGHT_SHOULDER -> (shX + 0.03f) to shY
                        PoseIndex.LEFT_HIP -> 0.47f to hipY
                        PoseIndex.RIGHT_HIP -> 0.53f to hipY
                        PoseIndex.LEFT_KNEE -> (kneeX - 0.02f) to kneeY
                        PoseIndex.RIGHT_KNEE -> (kneeX + 0.02f) to kneeY
                        PoseIndex.LEFT_ANKLE -> (ankleX - 0.02f) to ankleY
                        PoseIndex.RIGHT_ANKLE -> (ankleX + 0.02f) to ankleY
                        else -> 0.5f to 0.5f
                    }
                    sb.append(',').append(x).append(',').append(y).append(",0,0.95")
                }
                sb.append('\n')
                tMs += dtMs
            }
        }

        for (r in 1..rakats) {
            emitPose("QIYAM", 3_500L)
            emitPose("RUKU", 2_200L)
            emitPose("QIYAM", 1_400L)
            emitPose("SAJDA", 2_400L)
            if (includeBriefJalsaOcclusion && r == 1) {
                val occSteps = (1_800L / dtMs).toInt()
                repeat(occSteps) {
                    sb.append(tMs * 1_000_000L).append(",POSE_OCCLUDED,1,0,0,0,0\n")
                    tMs += dtMs
                }
            } else {
                emitPose("JALSA", 1_600L)
            }
            emitPose("SAJDA", 2_400L)
            emitPose(if (r == rakats) "JALSA" else "QIYAM", 2_800L)
            sb.append(tMs * 1_000_000L).append(",gt,RAKAT_DONE,0,0,0,3\n")
        }
        return sb.toString()
    }

    private fun buildChestSession(id: String, rakats: Int, negative: Boolean, participant: String): RecordedPhoneSession {
        val sb = StringBuilder("t_ns,type,v0,v1,v2,v3,accuracy\n")
        var tMs = 1_000L
        var curF = 0f
        var curH = 0f
        fun emit(flexDeg: Float, hM: Float, azW: Float) {
            val tsNs = tMs * 1_000_000L
            val rad = flexDeg * PI.toFloat() / 180f
            val q = Quat.fromAxisAngle(1f, 0f, 0f, (PI.toFloat() * 0.5f) - rad)
            val gy = 9.80665f * cos(rad)
            val gz = 9.80665f * sin(rad)
            val ly = azW * cos(rad)
            val lz = azW * sin(rad)
            sb.append("$tsNs,GAME_ROTATION_VECTOR,${q.x},${q.y},${q.z},${q.w},3\n")
            sb.append("$tsNs,GRAVITY,0,$gy,$gz,0,3\n")
            sb.append("$tsNs,LINEAR_ACCEL,0,$ly,$lz,0,3\n")
            sb.append("$tsNs,ACCEL,0,${gy + ly},${gz + lz},0,3\n")
            sb.append("$tsNs,GYRO,0,0,0,0,3\n")
            sb.append("$tsNs,PROXIMITY,1,0,0,0,3\n")
            sb.append("$tsNs,LIGHT,2,0,0,0,3\n")
            tMs += 20L
        }
        if (negative) {
            repeat(1500) { i ->
                val bounce = 3.1f * sin(2f * PI.toFloat() * 1.85f * (i * 0.02f))
                emit(0f, 0f, bounce)
            }
        } else {
            fun hold(f: Float, h: Float, ms: Long) {
                val steps = 35
                val df = f - curF
                val dh = h - curH
                if (df != 0f || dh != 0f) {
                    val dur = steps * 0.02f
                    for (i in 1..steps) {
                        val u = i.toFloat() / steps
                        val s = u * u * u * (10f - 15f * u + 6f * u * u)
                        val sdd = (60f * u - 180f * u * u + 120f * u * u * u) / (dur * dur)
                        emit(curF + df * s, curH + dh * s, dh * sdd)
                    }
                }
                curF = f; curH = h
                repeat((ms / 20L).toInt()) { emit(f, h, 0f) }
            }
            for (r in 1..rakats) {
                hold(0f, 0f, 3_000L)
                hold(82f, -0.20f, 2_200L)
                hold(0f, 0f, 1_400L)
                hold(125f, -0.95f, 2_600L)
                hold(12f, -0.48f, 1_800L)
                hold(125f, -0.95f, 2_600L)
            }
            hold(12f, -0.48f, 3_000L)
        }
        val parsed = PhoneReplayLoader.parseCsvFull(sb.toString())
        val meta = PhoneReplayMetadata(
            sessionId = id,
            mode = TrackingMode.POCKET_CHEST,
            prayer = if (negative) "Walk" else "Fajr",
            expectedRakats = if (negative) 0 else rakats,
            isNegative = negative,
            tempo = "normal",
            placement = "chest",
            occlusion = "none",
            participant = participant,
        )
        return RecordedPhoneSession(meta, parsed.events, parsed.groundTruth, parsed.poseFrames)
    }

    @Test
    fun cameraPoseCsvReplaySupportsFullAndBridgedOcclusion() {
        val fullCsv = buildCameraPoseCsv(rakats = 2, includeBriefJalsaOcclusion = false)
        val fullParsed = PhoneReplayLoader.parseCsvFull(fullCsv)
        val fullMeta = PhoneReplayLoader.parseMetaJson(
            """{"sessionId":"cam_full","mode":"CAMERA","prayer":"Fajr","expectedRakats":2,"tempo":"normal","placement":"front","occlusion":"none","negative":"none","participant":"p1"}"""
        )
        val fullSession = RecordedPhoneSession(fullMeta, fullParsed.events, fullParsed.groundTruth, fullParsed.poseFrames)

        val bridgedCsv = buildCameraPoseCsv(rakats = 2, includeBriefJalsaOcclusion = true)
        val bridgedParsed = PhoneReplayLoader.parseCsvFull(bridgedCsv)
        val bridgedMeta = PhoneReplayLoader.parseMetaJson(
            """{"sessionId":"cam_bridged","mode":"CAMERA","prayer":"Fajr","expectedRakats":2,"tempo":"normal","placement":"front","occlusion":"brief_jalsa","negative":"none","participant":"p1"}"""
        )
        val bridgedSession = RecordedPhoneSession(bridgedMeta, bridgedParsed.events, bridgedParsed.groundTruth, bridgedParsed.poseFrames)

        val report = PhoneReplayRunner.evaluateBatch(listOf(fullSession, bridgedSession))
        assertEquals(2, report.totalSessions)
        assertEquals(1.0, report.exactSessionAccuracy, 1e-6)
        assertEquals(0, report.totalSilentMisses)
        val bridgedTotal = report.outcomes.sumOf { it.bridgedRakats }
        assertTrue(bridgedTotal >= 1, "Bridged camera session should report >= 1 bridged rakat")
        assertTrue(report.byTag.containsKey("mode:camera"))
        assertTrue(report.byTag.containsKey("occlusion:brief_jalsa"))
    }

    @Test
    fun configTunerLosoProducesValidReportWithZeroFalsePositives() {
        val sessions = listOf(
            buildChestSession("s1", 2, negative = false, participant = "p1"),
            buildChestSession("s2", 2, negative = false, participant = "p2"),
            buildChestSession("s3", 0, negative = true, participant = "p1"),
        )
        val outDir = File.createTempFile("namaz_tuner_", "_dir").apply {
            delete()
            mkdirs()
        }
        try {
            val result = ConfigTuner.tune(sessions)
            ConfigTuner.writeArtifacts(result, outDir)
            assertEquals(0, result.tunedReport.negativeFalseRakats, "Tuner must enforce 0 negative false rakats")
            assertEquals(1.0, result.tunedReport.exactSessionAccuracy, 1e-6)
            assertTrue(File(outDir, "FusionConfig.tuned.txt").exists())
            assertTrue(File(outDir, "tuning_report.md").exists())
        } finally {
            outDir.deleteRecursively()
        }
    }
}
