package com.namazcounter.domain.fusion.trace

import com.namazcounter.domain.CounterConfidence
import com.namazcounter.domain.TrackingMode
import com.namazcounter.domain.fusion.ActivityState
import com.namazcounter.domain.fusion.EvidenceReason
import com.namazcounter.domain.fusion.OcclusionState
import com.namazcounter.domain.fusion.PrayerPhaseState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ActionGraphLayoutAndHtmlTest {

    @Test
    fun trouserLayoutEmitsUnreachableSajdaDiagnosticCallout() {
        val rec = FusionTraceRecorder(capacitySamples = 200, capacityEvents = 50)
        // Max observed thigh flexion is only 30° vs default Sajda anchor 52° ± 14° (lower bound 38°)
        for (i in 0 until 50) {
            rec.beginFrame(0)
            rec.maybeRecordSample(
                isCameraFrame = false,
                tMs = 1_000L + i * 100L,
                phase = PrayerPhaseState.QIYAM,
                activityState = ActivityState.STILL,
                activityReasonBits = 0,
                occlusionState = OcclusionState.FULL,
                evidenceReasonBits = 0,
                flags = TraceSampleFlags.IS_STILL,
                stillDurationMs = 1000L,
                qiyamCandMs = 1000L,
                rukuCandMs = 0L,
                sajdaCandMs = 0L,
                jalsaCandMs = 0L,
                pQiyam = 0.85f,
                pRuku = 0.05f,
                pSajda = 0.05f,
                pJalsa = 0.05f,
                beliefConf = 0.85f,
                flexionDeg = if (i in 20..35) 30f else 4f,
                lateralDeg = 1f,
                twistDeg = 0f,
                heightRelQiyamM = -0.15f,
                lastTransitionDeltaM = -0.15f,
                gyroMag = 0.1f,
                linMag = 0.2f,
                lightLux = 2f,
                force = true,
            )
        }
        val snap = rec.snapshot(
            mode = TrackingMode.POCKET_TROUSER,
            appVersion = "1.0.0",
            calibrationSummary = "Default Q=0° S=52°±14° J=96°±14°",
            isUserCalibrated = false,
            expectedRakats = 2,
            countedRakats = 0,
            sajdaSahwCount = 0,
            qiyamFlexDeg = 0f,
            rukuFlexDeg = 20f,
            sajdaFlexDeg = 52f,
            jalsaFlexDeg = 96f,
            qiyamFlexSigmaDeg = 14f,
            rukuFlexSigmaDeg = 14f,
            sajdaFlexSigmaDeg = 14f,
            jalsaFlexSigmaDeg = 14f,
            qiyamHeightM = 0f,
            rukuHeightM = 0f,
            sajdaHeightM = -0.60f,
            jalsaHeightM = -0.35f,
            roomLux = 120f,
            enterP = 0.70f,
            trouserSajdaMinDropM = 0.30f,
            matShadowEnter = 0.38f,
            matShadowExit = 0.62f,
            handlingLeanDeg = 45f,
        )

        val model = ActionGraphLayout.build(snap)
        assertEquals(6, model.lanes.size)
        val modeLane = model.lanes.first { it.id == ActionGraphLaneId.MODE_SIGNAL }
        assertTrue(modeLane.hasSecondaryAxis, "Trouser mode should expose secondary height axis")
        assertTrue(modeLane.hLines.any { it.label.contains("drop") && it.useSecondaryAxis })
        assertTrue(
            model.summary.diagnosticCallouts.any { it.contains("sajda never reachable", ignoreCase = true) },
            "Expected unreachable sajda callout, got: ${model.summary.diagnosticCallouts}",
        )
    }

    @Test
    fun matAndCameraLayoutsProduceModeSpecificLanes() {
        val matRec = FusionTraceRecorder(capacitySamples = 100, capacityEvents = 50)
        for (i in 0 until 20) {
            val near = i in 8..14
            matRec.beginFrame(0)
            matRec.maybeRecordSample(
                isCameraFrame = false,
                tMs = 1_000L + i * 100L,
                phase = if (near) PrayerPhaseState.SAJDA_1 else PrayerPhaseState.IDLE,
                activityState = ActivityState.STILL,
                activityReasonBits = 0,
                occlusionState = OcclusionState.FULL,
                evidenceReasonBits = if (i == 8) EvidenceReason.MAT_FLOOR_IMPULSE else 0,
                flags = if (near) TraceSampleFlags.PROXIMITY_NEAR or TraceSampleFlags.MAT_FLOOR_CORROBORATED else 0,
                stillDurationMs = 1000L,
                qiyamCandMs = 0L, rukuCandMs = 0L, sajdaCandMs = 0L, jalsaCandMs = 0L,
                pQiyam = 0f, pRuku = 0f, pSajda = if (near) 0.95f else 0.05f, pJalsa = 0f,
                beliefConf = 0.9f, flexionDeg = 0f, lateralDeg = 0f, twistDeg = 0f,
                heightRelQiyamM = 0f, lastTransitionDeltaM = 0f, gyroMag = 0f, linMag = 0.2f,
                lightLux = if (near) 18f else 120f,
                force = true,
            )
        }
        val matSnap = matRec.snapshot(
            mode = TrackingMode.PRAYER_MAT, appVersion = "1.0.0", calibrationSummary = "Default",
            isUserCalibrated = false, expectedRakats = 2, countedRakats = 1, sajdaSahwCount = 0,
            qiyamFlexDeg = 0f, rukuFlexDeg = 0f, sajdaFlexDeg = 0f, jalsaFlexDeg = 0f,
            qiyamFlexSigmaDeg = 10f, rukuFlexSigmaDeg = 10f, sajdaFlexSigmaDeg = 10f, jalsaFlexSigmaDeg = 10f,
            qiyamHeightM = 0f, rukuHeightM = 0f, sajdaHeightM = 0f, jalsaHeightM = 0f,
            roomLux = 120f, enterP = 0.70f, trouserSajdaMinDropM = 0.30f,
            matShadowEnter = 0.38f, matShadowExit = 0.62f, handlingLeanDeg = 45f,
        )
        val matLane = ActionGraphLayout.build(matSnap).lanes.first { it.id == ActionGraphLaneId.MODE_SIGNAL }
        assertTrue(matLane.hLines.any { it.label.contains("shadowEnter") })
        assertTrue(matLane.bands.any { it.label == "PROX NEAR" })
        assertTrue(matLane.markers.any { it.label == "Impulse" })

        val camRec = FusionTraceRecorder(capacitySamples = 100, capacityEvents = 50)
        for (i in 0 until 20) {
            camRec.beginFrame(0)
            camRec.maybeRecordSample(
                isCameraFrame = true,
                tMs = 1_000L + i * 100L,
                phase = PrayerPhaseState.QIYAM,
                activityState = ActivityState.STILL,
                activityReasonBits = 0,
                occlusionState = if (i in 10..15) OcclusionState.TARGET_OCCLUDED else OcclusionState.FULL,
                evidenceReasonBits = 0, flags = 0,
                stillDurationMs = 500L, qiyamCandMs = 0L, rukuCandMs = 0L, sajdaCandMs = 0L, jalsaCandMs = 0L,
                pQiyam = 0.8f, pRuku = 0.05f, pSajda = 0.05f, pJalsa = 0.1f,
                beliefConf = if (i in 10..15) 0f else 0.9f,
                flexionDeg = 12f, lateralDeg = 175f, twistDeg = 175f,
                heightRelQiyamM = 0f, lastTransitionDeltaM = 0f, gyroMag = 0f, linMag = 0.1f,
                lightLux = Float.NaN,
                force = true,
            )
        }
        val camSnap = camRec.snapshot(
            mode = TrackingMode.CAMERA, appVersion = "1.0.0", calibrationSummary = "Default",
            isUserCalibrated = false, expectedRakats = 2, countedRakats = 0, sajdaSahwCount = 0,
            qiyamFlexDeg = 0f, rukuFlexDeg = 0f, sajdaFlexDeg = 0f, jalsaFlexDeg = 0f,
            qiyamFlexSigmaDeg = 10f, rukuFlexSigmaDeg = 10f, sajdaFlexSigmaDeg = 10f, jalsaFlexSigmaDeg = 10f,
            qiyamHeightM = 0f, rukuHeightM = 0f, sajdaHeightM = 0f, jalsaHeightM = 0f,
            roomLux = 120f, enterP = 0.70f, trouserSajdaMinDropM = 0.30f,
            matShadowEnter = 0.38f, matShadowExit = 0.62f, handlingLeanDeg = 45f,
        )
        val camLane = ActionGraphLayout.build(camSnap).lanes.first { it.id == ActionGraphLaneId.MODE_SIGNAL }
        assertTrue(camLane.bands.any { it.label == "TARGET_OCCLUDED" })
        assertTrue(camLane.polylines.any { it.name == "beliefConf" })
        assertTrue(camLane.polylines.any { it.name == "torsoDeg" })
    }

    @Test
    fun htmlExportIsSelfContainedEscapedAndUnder3MbFor30MinuteSession() {
        val rec = FusionTraceRecorder(capacitySamples = 20_000, capacityEvents = 2_000)
        // 30 minutes @ 10 Hz = 18,000 samples (every 100 ms forced directly)
        for (i in 0 until 18_000) {
            val tMs = 1_000L + i * 100L
            rec.beginFrame(0)
            rec.maybeRecordSample(
                isCameraFrame = false,
                tMs = tMs,
                phase = PrayerPhaseState.entries[(i / 300) % PrayerPhaseState.entries.size],
                activityState = if (i % 1000 < 50) ActivityState.WALKING else ActivityState.STILL,
                activityReasonBits = 0,
                occlusionState = OcclusionState.FULL,
                evidenceReasonBits = 0,
                flags = TraceSampleFlags.IS_STILL,
                stillDurationMs = 1000L,
                qiyamCandMs = 0L, rukuCandMs = 0L, sajdaCandMs = 0L, jalsaCandMs = 0L,
                pQiyam = 0.7f, pRuku = 0.1f, pSajda = 0.1f, pJalsa = 0.1f,
                beliefConf = 0.85f,
                flexionDeg = (i % 120).toFloat(),
                lateralDeg = ((i % 20) - 10).toFloat(),
                twistDeg = ((i % 15) - 7).toFloat(),
                heightRelQiyamM = -((i % 90) / 100f),
                lastTransitionDeltaM = -0.4f,
                gyroMag = (i % 5) * 0.3f,
                linMag = (i % 4) * 0.4f,
                lightLux = 2f,
                force = true,
            )
        }
        // Inject 60 discrete events including HTML-special chars to verify escaping
        rec.recordCalibrationApplied(1_000L, true, "User <script>alert(1)</script> & \"safe\"")
        for (r in 1..20) {
            rec.recordRakatCounted(1_000L + r * 60_000L, r, 0.91f, CounterConfidence.HIGH, bridged = false, withoutRuku = false)
            rec.recordTransitionRejected(1_500L + r * 60_000L, PrayerPhaseState.QIYAM, PrayerPhaseState.SAJDA_1, RejectReason.TROUSER_DROP_TOO_SMALL, -0.18f)
        }

        val snap = rec.snapshot(
            mode = TrackingMode.POCKET_TROUSER,
            appVersion = "1.0.0",
            calibrationSummary = "User <script>alert(1)</script> & \"safe\"",
            isUserCalibrated = true,
            expectedRakats = 20,
            countedRakats = 20,
            sajdaSahwCount = 0,
            qiyamFlexDeg = 0f, rukuFlexDeg = 20f, sajdaFlexDeg = 52f, jalsaFlexDeg = 96f,
            qiyamFlexSigmaDeg = 14f, rukuFlexSigmaDeg = 14f, sajdaFlexSigmaDeg = 14f, jalsaFlexSigmaDeg = 14f,
            qiyamHeightM = 0f, rukuHeightM = 0f, sajdaHeightM = -0.60f, jalsaHeightM = -0.35f,
            roomLux = 120f, enterP = 0.70f, trouserSajdaMinDropM = 0.30f,
            matShadowEnter = 0.38f, matShadowExit = 0.62f, handlingLeanDeg = 45f,
        )

        val html = ActionGraphHtml.render(snap)
        val byteSize = html.encodeToByteArray().size
        println("[ActionGraphHtml] 30-min (18,000 samples, ${snap.events.size} events) HTML size = $byteSize bytes (${byteSize / 1024} KB)")

        assertTrue(html.contains("<svg"), "HTML must contain inline <svg>")
        assertFalse(html.contains("http://"), "HTML must contain zero http:// external URLs")
        assertFalse(html.contains("https://"), "HTML must contain zero https:// external URLs")
        assertFalse(html.contains("<script src"), "HTML must contain zero external <script src>")
        assertFalse(html.contains("<script>alert(1)</script>"), "User text must be HTML-escaped")
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"), "Escaped script tag must appear safely")
        assertTrue(byteSize < 3 * 1024 * 1024, "30-min HTML must be < 3 MB, was $byteSize bytes")

        // Verify tbody <tr> row count == snapshot.events.size (ALL events kept despite polyline downsampling)
        val tbodyStart = html.indexOf("<tbody>")
        val tbodyEnd = html.indexOf("</tbody>")
        assertTrue(tbodyStart > 0 && tbodyEnd > tbodyStart)
        val tbody = html.substring(tbodyStart, tbodyEnd)
        val trCount = tbody.split("<tr>").size - 1
        assertEquals(snap.events.size, trCount, "Event table row count must equal snapshot.events.size")
    }

    @Test
    fun rejectDetailAndExtremeFloatsFormatSafelyWithUnits() {
        assertEquals("1420ms", ActionGraphLayout.formatRejectDetail(RejectReason.GATE_HELD, 1420f))
        assertEquals("45.50°", ActionGraphLayout.formatRejectDetail(RejectReason.STAND_UP_NOT_CONFIRMED, 45.5f, RejectDetailUnit.DEGREES))
        assertEquals("-0.35m", ActionGraphLayout.formatRejectDetail(RejectReason.STAND_UP_NOT_CONFIRMED, -0.35f, RejectDetailUnit.METERS))
        assertEquals(">9e16", ActionGraphLayout.format2(Float.MAX_VALUE))
        assertEquals("<-9e16", ActionGraphLayout.format2(-Float.MAX_VALUE))
        assertEquals("-", ActionGraphLayout.format2(Float.NaN))

        val trouserMotion = ActionGraphLayout.build(FusionTraceSnapshot.empty(TrackingMode.POCKET_TROUSER))
            .lanes.first { it.id == ActionGraphLaneId.MOTION }
        assertEquals("rad/s | m/s²", trouserMotion.yUnit)

        val camMotion = ActionGraphLayout.build(FusionTraceSnapshot.empty(TrackingMode.CAMERA))
            .lanes.first { it.id == ActionGraphLaneId.MOTION }
        assertEquals("t/s", camMotion.yUnit)
    }
}
