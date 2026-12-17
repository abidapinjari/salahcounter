package com.namazcounter.replay

import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.trace.FusionTraceSnapshot
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActionGraphCliTest {

    private fun resolveFixtureCsv(): File {
        val candidates = listOf(
            File("src/test/resources/synthetic_trouser_pocket.csv"),
            File("tools/replay/src/test/resources/synthetic_trouser_pocket.csv"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate synthetic_trouser_pocket.csv fixture")
    }

    @Test
    fun generateGraphForSyntheticTrouserFixtureWritesValidHtmlAndTraceCsv() {
        val fixture = resolveFixtureCsv()
        val tempDir = createTempDirectory("action_graph_single_").toFile()
        try {
            val outHtml = File(tempDir, "synthetic_trouser_pocket.action-graph.html")
            val result = ActionGraphCli.generateGraphForRecording(
                csvFile = fixture,
                outputHtmlOverride = outHtml,
            )

            assertEquals(TrackingMode.POCKET_TROUSER, result.mode)
            assertTrue(result.htmlFile.isFile)
            assertTrue(result.traceCsvFile.isFile)
            assertTrue(result.sampleCount > 50, "Expected > 50 trace samples, got ${result.sampleCount}")
            assertTrue(result.eventCount > 0, "Expected trace events from trouser replay")

            val html = result.htmlFile.readText(Charsets.UTF_8)
            assertTrue(html.contains("<svg"))
            assertFalse(html.contains("http://"))
            assertFalse(html.contains("https://"))
            assertFalse(html.contains("<script src"))

            val decoded = FusionTraceSnapshot.decodeCsv(result.traceCsvFile.readText(Charsets.UTF_8))
            assertNotNull(decoded)
            assertEquals(result.sampleCount, decoded.sampleCount)
            assertEquals(result.eventCount, decoded.events.size)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun generateGraphsForDirectoryCreatesIndexAndSkipsCleanlyWhenMissing() {
        val tempRoot = createTempDirectory("action_graph_batch_").toFile()
        try {
            val missing = File(tempRoot, "does_not_exist")
            val skipped = ActionGraphCli.generateGraphsForDirectory(missing, File(tempRoot, "out_missing"))
            assertNotNull(skipped.skippedReason)
            assertTrue(skipped.results.isEmpty())
            assertNull(skipped.indexHtmlFile)

            // Now copy fixture into a real directory and verify batch index.html
            val recDir = File(tempRoot, "recordings").apply { mkdirs() }
            val fixture = resolveFixtureCsv()
            fixture.copyTo(File(recDir, fixture.name))
            File(fixture.parentFile, "synthetic_trouser_pocket.meta.json")
                .copyTo(File(recDir, "synthetic_trouser_pocket.meta.json"))

            val outDir = File(tempRoot, "out")
            val batch = ActionGraphCli.generateGraphsForDirectory(recDir, outDir)
            assertNull(batch.skippedReason)
            assertEquals(1, batch.results.size)
            val indexFile = batch.indexHtmlFile
            assertNotNull(indexFile)
            assertTrue(indexFile.isFile)
            val indexHtml = indexFile.readText(Charsets.UTF_8)
            assertTrue(indexHtml.contains("synthetic_trouser_pocket.action-graph.html"))
            assertFalse(indexHtml.contains("http://"))
            assertFalse(indexHtml.contains("https://"))
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
