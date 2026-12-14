package com.namazcounter.replay

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Production real-data accuracy gate over recorded real prayers in `tools/replay/recordings/phone/`.
 *
 * - When fewer than [MIN_REAL_RECORDINGS] (20) recordings exist on disk, skips cleanly with a clear
 *   diagnostic message rather than failing CI before field recordings are collected.
 * - Once `>= 20` recordings exist, enforces:
 *   1. `>= 98%` overall exact-session accuracy
 *   2. `>= 95%` exact accuracy per metadata tag group with `>= 3` sessions
 *   3. `0` false rakats on `negative` recordings
 *   4. `0` silent misses across all recordings
 */
class RealRecordingsGateTest {

    @Test
    fun realRecordingsMeetProductionAccuracyGate() {
        val recordingsDir = resolveRecordingsDir()
        val sessions = PhoneReplayLoader.loadDirectory(recordingsDir)
        if (sessions.size < MIN_REAL_RECORDINGS) {
            println(
                "RealRecordingsGateTest SKIPPED: found ${sessions.size} real recordings in " +
                    "'${recordingsDir.path}' (need >= $MIN_REAL_RECORDINGS to enforce release gate).",
            )
            return
        }

        val report = PhoneReplayRunner.evaluateBatch(sessions)
        assertEquals(
            0,
            report.negativeFalseRakats,
            "Real recordings gate FAILED: negative sessions produced ${report.negativeFalseRakats} false rakats",
        )
        assertEquals(
            0,
            report.totalSilentMisses,
            "Real recordings gate FAILED: ${report.totalSilentMisses} silent misses detected",
        )
        assertTrue(
            report.exactSessionAccuracy >= MIN_OVERALL_ACCURACY,
            "Real recordings gate FAILED: overall exact accuracy ${"%.2f".format(report.exactSessionAccuracy * 100.0)}% < 98.0% " +
                "(${report.exactMatches}/${report.totalSessions})",
        )
        for ((tag, group) in report.byTag) {
            if (group.sessions >= MIN_TAG_GROUP_SESSIONS) {
                assertTrue(
                    group.exactAccuracy >= MIN_TAG_GROUP_ACCURACY,
                    "Real recordings gate FAILED for tag '$tag': ${"%.2f".format(group.exactAccuracy * 100.0)}% < 95.0% " +
                        "(${group.exactMatches}/${group.sessions})",
                )
            }
        }
    }

    private fun resolveRecordingsDir(): File {
        val candidates = listOf(
            File("recordings/phone"),
            File("tools/replay/recordings/phone"),
        )
        return candidates.firstOrNull { it.isDirectory } ?: candidates.first()
    }

    companion object {
        const val MIN_REAL_RECORDINGS: Int = 20
        const val MIN_OVERALL_ACCURACY: Double = 0.98
        const val MIN_TAG_GROUP_ACCURACY: Double = 0.95
        const val MIN_TAG_GROUP_SESSIONS: Int = 3
    }
}
