package com.devrana.gpsscanner.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanSessionEngineTest {

    private fun bc(text: String) = DetectedBarcode(text, 0.1f, 0.1f, 0.8f, 0.3f)

    @Test
    fun sameFrameGpsBullCommitsPairAndIgnoresUidAndUrl() {
        var now = 1000L
        val engine = ScanSessionEngine(clockMs = { now })

        val feedback = engine.onFrame(
            listOf(
                bc("https://www.gpsbull.com/"),
                bc("260918112143373"),
                bc("864000080679280"),
                bc("89914909100030283911")
            )
        )

        assertEquals(FeedbackKind.COMMITTED, feedback)
        assertEquals(1, engine.state.value.records.size)
        assertEquals("864000080679280\t89914909100030283911", engine.exportTsv())

        // Repeat frame is deduplicated and flagged ALREADY_SCANNED
        now += 100L
        val dupFeedback = engine.onFrame(
            listOf(bc("864000080679280"), bc("89914909100030283911"))
        )
        assertEquals(FeedbackKind.DUPLICATE, dupFeedback)
        assertEquals(1, engine.state.value.records.size)
        assertTrue(engine.state.value.overlays.all { it.status == OverlayStatus.ALREADY_SCANNED })
    }

    @Test
    fun strictModeDoesNotCrossPairAcrossSeparateFrames() {
        var now = 1000L
        val engine = ScanSessionEngine(clockMs = { now })

        // Box 1 IMEI only
        assertEquals(FeedbackKind.NONE, engine.onFrame(listOf(bc("864000080679280"))))
        assertTrue(engine.state.value.buffer.isEmpty)
        assertTrue(engine.state.value.statusIsWarning)

        // Box 2 ICCID only
        now += 500L
        assertEquals(FeedbackKind.NONE, engine.onFrame(listOf(bc("8991102606622830118"))))
        assertEquals(0, engine.state.value.records.size)
    }

    @Test
    fun twoStepFallbackBuffersAndCooldownPreventsCrossBoxLeak() {
        var now = 1000L
        val engine = ScanSessionEngine(clockMs = { now }, cooldownMs = 1200L)
        engine.setTwoStep(true)

        // Box 1: IMEI then ICCID
        assertEquals(FeedbackKind.BUFFERED, engine.onFrame(listOf(bc("864000080679280"))))
        assertEquals("864000080679280", engine.state.value.buffer.imei)

        now += 300L
        assertEquals(FeedbackKind.COMMITTED, engine.onFrame(listOf(bc("89914909100030283911"))))
        assertTrue(engine.state.value.buffer.isEmpty)

        // Trailing frame 200ms later still holding Box 1's IMEI must NOT buffer into Box 2!
        now += 200L
        assertEquals(FeedbackKind.NONE, engine.onFrame(listOf(bc("864000080679280"))))
        assertTrue(engine.state.value.buffer.isEmpty)

        // After cooldown expires (>1200ms), new scan works normally
        now += 1500L
        assertEquals(FeedbackKind.BUFFERED, engine.onFrame(listOf(bc("866334071999821"))))
        assertEquals("866334071999821", engine.state.value.buffer.imei)
    }

    @Test
    fun allThreeModeCapturesUidImeiIccidInSameFrameAndTwoStep() {
        var now = 1000L
        val engine = ScanSessionEngine(clockMs = { now })
        engine.setMode(ScanMode.ALL_THREE)

        assertEquals(
            FeedbackKind.COMMITTED,
            engine.onFrame(
                listOf(
                    bc("260918112143373"),
                    bc("864000080679280"),
                    bc("89914909100030283911")
                )
            )
        )
        assertEquals("260918112143373\t864000080679280\t89914909100030283911", engine.exportTsv())

        // 2-step in All 3 mode
        engine.setTwoStep(true)
        now += 2000L
        assertEquals(FeedbackKind.BUFFERED, engine.onFrame(listOf(bc("260000000000001"))))
        now += 200L
        assertEquals(FeedbackKind.BUFFERED, engine.onFrame(listOf(bc("860000000000002"))))
        now += 200L
        assertEquals(FeedbackKind.COMMITTED, engine.onFrame(listOf(bc("89910000000000000003"))))
        assertEquals(2, engine.state.value.records.size)
        assertEquals(
            "260000000000001\t860000000000002\t89910000000000000003",
            engine.state.value.records.last().tsvLine
        )
    }

    @Test
    fun singleFieldModesCaptureOnlyTargetTypeAndDeduplicate() {
        var now = 1000L
        val engine = ScanSessionEngine(clockMs = { now })
        val mixedFrame = listOf(
            bc("https://www.gpsbull.com/"),
            bc("260918112143373"),
            bc("864000080679280"),
            bc("89914909100030283911")
        )

        engine.setMode(ScanMode.IMEI_ONLY)
        assertEquals(FeedbackKind.COMMITTED, engine.onFrame(mixedFrame))
        assertEquals("864000080679280", engine.exportTsv())

        engine.clearSession()
        engine.setMode(ScanMode.ICCID_ONLY)
        assertEquals(FeedbackKind.COMMITTED, engine.onFrame(mixedFrame))
        assertEquals("89914909100030283911", engine.exportTsv())

        engine.clearSession()
        engine.setMode(ScanMode.UID_ONLY)
        assertEquals(FeedbackKind.COMMITTED, engine.onFrame(mixedFrame))
        assertEquals("260918112143373", engine.exportTsv())
    }

    @Test
    fun undoRestoresBufferInTwoStepModeAndAllowsDeletingRows() {
        var now = 1000L
        val engine = ScanSessionEngine(clockMs = { now })
        engine.setTwoStep(true)

        engine.onFrame(listOf(bc("866334071999821-8991102606622830118")))
        assertEquals(1, engine.state.value.records.size)

        assertTrue(engine.undoLast())
        assertEquals(0, engine.state.value.records.size)
        assertEquals("866334071999821", engine.state.value.buffer.imei)
        assertEquals("8991102606622830118", engine.state.value.buffer.iccid)

        // Discard just ICCID and rescan corrected ICCID
        assertTrue(engine.discardBuffer("iccid"))
        assertEquals("866334071999821", engine.state.value.buffer.imei)
        assertNull(engine.state.value.buffer.iccid)

        now += 2000L
        assertEquals(FeedbackKind.COMMITTED, engine.onFrame(listOf(bc("89919999999999999999"))))
        assertEquals("866334071999821\t89919999999999999999", engine.exportTsv())

        val id = engine.state.value.records.first().id
        assertTrue(engine.deleteRecord(id))
        assertFalse(engine.deleteRecord(id))
        assertEquals("", engine.exportTsv())
    }

    @Test
    fun archiveMovesBatchToHistoryResetsActiveAndRespectsCooldown() {
        var now = 1000L
        val engine = ScanSessionEngine(clockMs = { now }, cooldownMs = 1200L)

        // Empty session does not create a blank history batch
        assertNull(engine.archiveCurrentSession())
        assertTrue(engine.state.value.history.isEmpty())

        engine.onFrame(listOf(bc("864000080679280"), bc("89914909100030283911")))
        assertEquals(1, engine.state.value.records.size)

        val archived = engine.archiveCurrentSession("Copied & archived")
        assertEquals(1, archived?.count)
        assertEquals(0, engine.state.value.records.size)
        assertEquals(1, engine.state.value.history.size)
        assertEquals("864000080679280\t89914909100030283911", archived?.tsvBlock)

        // Immediate trailing frame while camera is still over the same sticker must not re-add it
        now += 200L
        assertEquals(
            FeedbackKind.DUPLICATE,
            engine.onFrame(listOf(bc("864000080679280"), bc("89914909100030283911")))
        )
        assertEquals(0, engine.state.value.records.size)

        // After cooldown expires, re-scanning the same box into a new batch works cleanly
        now += 1500L
        assertEquals(
            FeedbackKind.COMMITTED,
            engine.onFrame(listOf(bc("864000080679280"), bc("89914909100030283911")))
        )
        assertEquals(1, engine.state.value.records.size)
    }

    @Test
    fun historyRestoreDeleteAndClearManageBatchesProperly() {
        var now = 1000L
        val engine = ScanSessionEngine(clockMs = { now })

        engine.onFrame(listOf(bc("866334071999821-8991102606622830118")))
        val batch1 = engine.archiveCurrentSession()!!

        now += 2000L
        engine.onFrame(listOf(bc("864000080679280"), bc("89914909100030283911")))
        val batch2 = engine.archiveCurrentSession()!!

        assertEquals(2, engine.state.value.history.size)
        // Newest batch appears first
        assertEquals(batch2.id, engine.state.value.history.first().id)

        // Restore batch1 into active list
        assertTrue(engine.restoreBatchToActive(batch1.id))
        assertEquals("866334071999821\t8991102606622830118", engine.exportTsv())

        // Delete single batch and clear remaining history
        assertTrue(engine.deleteHistoryBatch(batch1.id))
        assertFalse(engine.deleteHistoryBatch(batch1.id))
        assertEquals(1, engine.state.value.history.size)

        engine.clearHistory()
        assertTrue(engine.state.value.history.isEmpty())
    }
}
