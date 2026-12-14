package com.namazcounter.replay

import com.namazcounter.domain.fusion.FusionConfig
import java.io.File

/**
 * Result of a leave-one-session-out (LOSO) cross-validated coordinate-descent tuning pass
 * produced by [ConfigTuner].
 */
data class ConfigTuningResult(
    val baselineConfig: FusionConfig,
    val tunedConfig: FusionConfig,
    val baselineReport: PhoneReplayReport,
    val tunedReport: PhoneReplayReport,
    val losoExactMatches: Int,
    val losoTotalSessions: Int,
    val losoSilentMisses: Int,
    val losoNegativeFalseRakats: Int,
) {
    val losoAccuracy: Double
        get() = if (losoTotalSessions > 0) losoExactMatches.toDouble() / losoTotalSessions.toDouble() else 1.0
}

/**
 * Offline leave-one-session-out cross-validated coordinate-descent tuner over a declared subset
 * of [FusionConfig] parameters on recorded sessions (`tools/replay/recordings/phone/`).
 *
 * Objective:
 * 1. Hard constraint: **0 false rakats** on `negative` sessions.
 * 2. Maximize exact-session accuracy.
 * 3. Tie-break by minimizing total silent misses (`silentMisses`), then total missed/false rakats.
 *
 * Writes suggested config & markdown report to `tools/replay/tuned/FusionConfig.tuned.txt` and
 * `tools/replay/tuned/tuning_report.md` — **never** auto-modifies production `FusionConfig.kt`.
 */
object ConfigTuner {

    private data class ParamCandidate(
        val name: String,
        val candidates: List<(FusionConfig) -> FusionConfig>,
    )

    private val TUNABLE_PARAMS: List<ParamCandidate> = listOf(
        ParamCandidate(
            name = "enterP",
            candidates = listOf(0.65f, 0.70f, 0.75f).map { v -> { c: FusionConfig -> c.copy(enterP = v) } },
        ),
        ParamCandidate(
            name = "exitP",
            candidates = listOf(0.35f, 0.40f, 0.45f).map { v -> { c: FusionConfig -> c.copy(exitP = v) } },
        ),
        ParamCandidate(
            name = "settleMs",
            candidates = listOf(120L, 150L, 200L).map { v -> { c: FusionConfig -> c.copy(settleMs = v) } },
        ),
        ParamCandidate(
            name = "cameraSettleSpeedNormPerSec",
            candidates = listOf(0.22f, 0.28f, 0.35f).map { v -> { c: FusionConfig -> c.copy(cameraSettleSpeedNormPerSec = v) } },
        ),
        ParamCandidate(
            name = "riseMinFlexDeg",
            candidates = listOf(35f, 40f, 45f).map { v -> { c: FusionConfig -> c.copy(riseMinFlexDeg = v) } },
        ),
        ParamCandidate(
            name = "riseMinHeightM",
            candidates = listOf(0.20f, 0.25f, 0.30f).map { v -> { c: FusionConfig -> c.copy(riseMinHeightM = v) } },
        ),
        ParamCandidate(
            name = "matFloorImpulseMin",
            candidates = listOf(0.08f, 0.14f, 0.20f).map { v -> { c: FusionConfig -> c.copy(matFloorImpulseMin = v) } },
        ),
        ParamCandidate(
            name = "cadenceAcfMin",
            candidates = listOf(0.45f, 0.50f, 0.55f).map { v -> { c: FusionConfig -> c.copy(cadenceAcfMin = v) } },
        ),
    )

    /**
     * Runs coordinate descent on [sessions] and estimates out-of-sample generalization via
     * leave-one-session-out cross-validation.
     */
    fun tune(
        sessions: List<RecordedPhoneSession>,
        initialConfig: FusionConfig = FusionConfig.DEFAULT,
    ): ConfigTuningResult {
        val baselineReport = PhoneReplayRunner.evaluateBatch(sessions, initialConfig)
        if (sessions.isEmpty()) {
            return ConfigTuningResult(
                baselineConfig = initialConfig,
                tunedConfig = initialConfig,
                baselineReport = baselineReport,
                tunedReport = baselineReport,
                losoExactMatches = 0,
                losoTotalSessions = 0,
                losoSilentMisses = 0,
                losoNegativeFalseRakats = 0,
            )
        }

        // 1. Full-dataset coordinate descent for suggested tuned config
        val bestFull = coordinateDescent(sessions, initialConfig)
        val tunedReport = PhoneReplayRunner.evaluateBatch(sessions, bestFull)

        // 2. Leave-one-session-out CV (if >= 2 sessions)
        var losoExact = 0
        var losoSilent = 0
        var losoNegFalse = 0
        if (sessions.size >= 2) {
            for (heldOutIdx in sessions.indices) {
                val train = sessions.filterIndexed { i, _ -> i != heldOutIdx }
                val foldConfig = coordinateDescent(train, initialConfig)
                val heldOutOutcome = PhoneReplayRunner.replaySession(sessions[heldOutIdx], foldConfig)
                if (heldOutOutcome.exactMatch) losoExact += 1
                losoSilent += heldOutOutcome.silentMisses
                if (heldOutOutcome.isNegative) losoNegFalse += heldOutOutcome.falseRakats
            }
        } else {
            val single = tunedReport.outcomes.first()
            losoExact = if (single.exactMatch) 1 else 0
            losoSilent = single.silentMisses
            losoNegFalse = if (single.isNegative) single.falseRakats else 0
        }

        return ConfigTuningResult(
            baselineConfig = initialConfig,
            tunedConfig = bestFull,
            baselineReport = baselineReport,
            tunedReport = tunedReport,
            losoExactMatches = losoExact,
            losoTotalSessions = sessions.size,
            losoSilentMisses = losoSilent,
            losoNegativeFalseRakats = losoNegFalse,
        )
    }

    private fun coordinateDescent(
        trainSessions: List<RecordedPhoneSession>,
        start: FusionConfig,
    ): FusionConfig {
        var current = start
        var currentReport = PhoneReplayRunner.evaluateBatch(trainSessions, current)
        for (param in TUNABLE_PARAMS) {
            var bestForParam = current
            var bestReport = currentReport
            for (mutate in param.candidates) {
                val candidate = mutate(current)
                val rep = PhoneReplayRunner.evaluateBatch(trainSessions, candidate)
                if (isStrictlyBetter(rep, bestReport)) {
                    bestForParam = candidate
                    bestReport = rep
                }
            }
            current = bestForParam
            currentReport = bestReport
        }
        return current
    }

    private fun isStrictlyBetter(candidate: PhoneReplayReport, incumbent: PhoneReplayReport): Boolean {
        // Hard constraint: zero false rakats on negative sessions
        if (candidate.negativeFalseRakats > 0) return false
        if (incumbent.negativeFalseRakats > 0) return true

        // 1. Maximize exact-session accuracy
        if (candidate.exactMatches != incumbent.exactMatches) {
            return candidate.exactMatches > incumbent.exactMatches
        }
        // 2. Minimize silent misses
        if (candidate.totalSilentMisses != incumbent.totalSilentMisses) {
            return candidate.totalSilentMisses < incumbent.totalSilentMisses
        }
        // 3. Minimize total errors (false + missed)
        val candErr = candidate.totalFalseRakats + candidate.totalMissedRakats
        val incErr = incumbent.totalFalseRakats + incumbent.totalMissedRakats
        return candErr < incErr
    }

    /**
     * Writes `FusionConfig.tuned.txt` and `tuning_report.md` into [outputDir] without touching production code.
     */
    fun writeArtifacts(result: ConfigTuningResult, outputDir: File) {
        if (!outputDir.exists()) outputDir.mkdirs()
        val cfg = result.tunedConfig
        val configFile = File(outputDir, "FusionConfig.tuned.txt")
        configFile.writeText(
            buildString {
                appendLine("# Suggested FusionConfig parameters from ConfigTuner (review before applying manually)")
                appendLine("enterP=${cfg.enterP}f")
                appendLine("exitP=${cfg.exitP}f")
                appendLine("settleMs=${cfg.settleMs}L")
                appendLine("cameraSettleSpeedNormPerSec=${cfg.cameraSettleSpeedNormPerSec}f")
                appendLine("riseMinFlexDeg=${cfg.riseMinFlexDeg}f")
                appendLine("riseMinHeightM=${cfg.riseMinHeightM}f")
                appendLine("matFloorImpulseMin=${cfg.matFloorImpulseMin}f")
                appendLine("cadenceAcfMin=${cfg.cadenceAcfMin}f")
            }
        )

        val reportFile = File(outputDir, "tuning_report.md")
        reportFile.writeText(
            buildString {
                appendLine("# Detection V3 Offline Config Tuning Report")
                appendLine()
                appendLine("- **Sessions evaluated**: ${result.losoTotalSessions}")
                appendLine("- **Baseline exact accuracy**: ${"%.2f".format(result.baselineReport.exactSessionAccuracy * 100.0)}% (${result.baselineReport.exactMatches}/${result.baselineReport.totalSessions})")
                appendLine("- **Tuned exact accuracy (in-sample)**: ${"%.2f".format(result.tunedReport.exactSessionAccuracy * 100.0)}% (${result.tunedReport.exactMatches}/${result.tunedReport.totalSessions})")
                appendLine("- **LOSO cross-validated accuracy**: ${"%.2f".format(result.losoAccuracy * 100.0)}% (${result.losoExactMatches}/${result.losoTotalSessions})")
                appendLine("- **LOSO silent misses**: ${result.losoSilentMisses}")
                appendLine("- **LOSO negative false rakats**: ${result.losoNegativeFalseRakats}")
                appendLine()
                appendLine("## Accuracy by Tag Group (Tuned)")
                for ((tag, grp) in result.tunedReport.byTag) {
                    appendLine("- `$tag`: ${"%.1f".format(grp.exactAccuracy * 100.0)}% (${grp.exactMatches}/${grp.sessions}), false=${grp.falseRakats}, missed=${grp.missedRakats}, silentMisses=${grp.silentMisses}")
                }
            }
        )
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val recordingsDir = File(args.getOrNull(0) ?: "tools/replay/recordings/phone")
        val outputDir = File(args.getOrNull(1) ?: "tools/replay/tuned")
        val sessions = PhoneReplayLoader.loadDirectory(recordingsDir)
        if (sessions.isEmpty()) {
            println("ConfigTuner: no recordings found in ${recordingsDir.absolutePath}")
            return
        }
        val result = tune(sessions)
        writeArtifacts(result, outputDir)
        println(
            "ConfigTuner complete: ${sessions.size} sessions | " +
                "baseline=${"%.1f".format(result.baselineReport.exactSessionAccuracy * 100.0)}% -> " +
                "LOSO=${"%.1f".format(result.losoAccuracy * 100.0)}% | " +
                "silentMisses=${result.losoSilentMisses} | negFalse=${result.losoNegativeFalseRakats}",
        )
    }
}
