package com.devrana.gpsscanner.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanParserTest {

    @Test
    fun parsesTraxsmartCombinedQr() {
        val tok = ScanParser.parseSingle("866334071999821-8991102606622830118")
        assertTrue(tok is ScanToken.CombinedPair)
        val pair = tok as ScanToken.CombinedPair
        assertEquals("866334071999821", pair.imei)
        assertEquals("8991102606622830118", pair.iccid)
    }

    @Test
    fun parsesCombinedQrInReverseOrderWithLabels() {
        val tok = ScanParser.parseSingle("ICCID:89914909100030283911 | IMEI:864000080679280")
        assertTrue(tok is ScanToken.CombinedPair)
        val pair = tok as ScanToken.CombinedPair
        assertEquals("864000080679280", pair.imei)
        assertEquals("89914909100030283911", pair.iccid)
    }

    @Test
    fun parsesGpsBullIndividualBarcodesAndIgnoresWebsiteQr() {
        val urlTok = ScanParser.parseSingle("https://www.gpsbull.com/")
        assertTrue(urlTok is ScanToken.IgnoredUrl)

        val uidTok = ScanParser.parseSingle("260918112143373")
        assertTrue(uidTok is ScanToken.Uid)
        assertEquals("260918112143373", (uidTok as ScanToken.Uid).value)

        val uidLabeled = ScanParser.parseSingle("UID: 260918112143373")
        assertTrue(uidLabeled is ScanToken.Uid)
        assertEquals("260918112143373", (uidLabeled as ScanToken.Uid).value)

        val imeiTok = ScanParser.parseSingle("864000080679280")
        assertTrue(imeiTok is ScanToken.Imei)
        assertEquals("864000080679280", (imeiTok as ScanToken.Imei).value)

        val iccidTok = ScanParser.parseSingle("89914909100030283911")
        assertTrue(iccidTok is ScanToken.Iccid)
        assertEquals("89914909100030283911", (iccidTok as ScanToken.Iccid).value)
    }

    @Test
    fun disambiguatesTwo15DigitCodesInSameFrameUsingTacPrefix() {
        val frame = listOf(
            DetectedBarcode("123456789012345", 0.1f, 0.1f, 0.4f, 0.2f),
            DetectedBarcode("864000080679280", 0.1f, 0.3f, 0.4f, 0.4f),
            DetectedBarcode("89914909100030283911", 0.1f, 0.5f, 0.4f, 0.6f)
        )
        val parsed = ScanParser.parseFrame(frame)
        assertTrue(parsed[0].second is ScanToken.Uid)
        assertTrue(parsed[1].second is ScanToken.Imei)
        assertTrue(parsed[2].second is ScanToken.Iccid)
    }
}
