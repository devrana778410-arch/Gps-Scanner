package com.devrana.gpsscanner

import com.devrana.gpsscanner.data.SimulatorUiConfig
import com.devrana.gpsscanner.domain.SavedBatch
import com.devrana.gpsscanner.domain.ScanMode
import com.devrana.gpsscanner.domain.ScanParser
import com.devrana.gpsscanner.domain.ScanRecord
import com.devrana.gpsscanner.simulator.Ais140Packet
import com.devrana.gpsscanner.simulator.GatewayPresets
import com.devrana.gpsscanner.simulator.GeoLinkParser
import com.devrana.gpsscanner.simulator.PacketConfig
import com.devrana.gpsscanner.simulator.RtoData
import com.devrana.gpsscanner.simulator.SimulatorProfile
import com.devrana.gpsscanner.simulator.SimulatorService
import com.devrana.gpsscanner.simulator.SimulatorSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class Ais140SimulatorTest {

    private val fixedDate = Date(1_735_000_000_000L)

    @Test
    fun `cgm packet includes valid xor checksum and 64-char hmac signature`() {
        val cfg = PacketConfig(
            profile = SimulatorProfile.CGM,
            imei = "866334071999821",
            vehicleReg = "GJ16AV1234",
            latitude = 21.7051,
            longitude = 72.9959,
            hmacKey = "6ac1197229afb43f",
            seqNum = 7
        )

        val packet = Ais140Packet.buildCgmPacket(cfg, fixedDate)
        assertTrue(packet.startsWith("\$NRM,ROADRPA,1.3.1,NR,07,L,866334071999821,GJ16AV1234,1,"))
        assertTrue(packet.endsWith("\n"))

        val trimmed = packet.removeSuffix("\n")
        val splitIdx = trimmed.lastIndexOf(',')
        assertTrue(splitIdx > 0)
        val bodyWithXor = trimmed.substring(0, splitIdx)
        val sig = trimmed.substring(splitIdx + 1)

        assertEquals(64, sig.length)
        assertTrue(Regex("^[0-9a-f]{64}$").matches(sig))

        val starIdx = bodyWithXor.indexOf("()*")
        assertTrue(starIdx > 0)
        val preXorBody = bodyWithXor.substring(0, starIdx + 3)
        val xorHex = bodyWithXor.substring(starIdx + 3)
        assertEquals(2, xorHex.length)
        assertEquals(Ais140Packet.computeHexChecksum(preXorBody), xorHex)
        assertEquals(Ais140Packet.hmacSha256(cfg.hmacKey, bodyWithXor), sig)
    }

    @Test
    fun `gpcb psdn and vltd builders produce profile headers`() {
        val base = PacketConfig(
            imei = "864000008067928",
            vehicleReg = "GJ01AC9999",
            latitude = 23.0617,
            longitude = 72.5802
        )

        val gpcb = Ais140Packet.buildPacketForProfile(base.copy(profile = SimulatorProfile.GPCB), fixedDate)
        assertTrue(gpcb.startsWith("\$NMP,TRAXINA,4.0.27,NR,01,L,864000008067928,GJ01AC9999,"))
        assertTrue(gpcb.endsWith("*"))

        val psdn = Ais140Packet.buildPacketForProfile(base.copy(profile = SimulatorProfile.PSDN), fixedDate)
        assertTrue(psdn.startsWith("\$NRM,PSDN,1.ONTC,NR,01,L,864000008067928,GJ01AC9999,"))
        assertTrue(psdn.endsWith("*"))

        val pvt = Ais140Packet.buildPacketForProfile(base.copy(profile = SimulatorProfile.VLTD), fixedDate)
        assertTrue(pvt.startsWith("\$PVT,TRAXINA,4.1.01,NR,1,L,864000008067928,GJ01AC9999,"))

        val lgn = Ais140Packet.buildLoginPacket(base)
        assertEquals("\$LGN,GJ01AC9999,864000008067928,4.1.01,AIS140,23.061700,72.580200,*", lgn)

        val hel = Ais140Packet.buildHealthPacket(base)
        assertTrue(hel.startsWith("\$HEL,TRAXINA,4.1.01,864000008067928,"))

        val emr = Ais140Packet.buildEmergencyPacket(base, mode = "EMR", now = fixedDate)
        assertTrue(emr.startsWith("\$EPB,EMR,864000008067928,"))

        val sem = Ais140Packet.buildEmergencyPacket(base, mode = "SEM", now = fixedDate)
        assertTrue(sem.startsWith("\$EPB,SEM,864000008067928,"))
    }

    @Test
    fun `geo link parser extracts maps whatsapp geo and raw coordinates`() {
        val qCoords = GeoLinkParser.extractCoordinates("https://maps.google.com/?q=21.705100,72.995900")
        assertNotNull(qCoords)
        assertEquals(21.7051, qCoords!!.first, 0.0001)
        assertEquals(72.9959, qCoords.second, 0.0001)

        val atCoords = GeoLinkParser.extractCoordinates("https://www.google.com/maps/place/Test/@23.0617,72.5802,17z")
        assertNotNull(atCoords)
        assertEquals(23.0617, atCoords!!.first, 0.0001)
        assertEquals(72.5802, atCoords.second, 0.0001)

        val geoCoords = GeoLinkParser.extractCoordinates("geo:21.1702,72.8311?q=21.1702%2C72.8311")
        assertNotNull(geoCoords)
        assertEquals(21.1702, geoCoords!!.first, 0.0001)
        assertEquals(72.8311, geoCoords.second, 0.0001)

        val rawCoords = GeoLinkParser.extractCoordinates("Location: 22.307200, 73.181200")
        assertNotNull(rawCoords)
        assertEquals(22.3072, rawCoords!!.first, 0.0001)
        assertEquals(73.1812, rawCoords.second, 0.0001)

        assertNull(GeoLinkParser.extractCoordinates(null))
        assertNull(GeoLinkParser.extractCoordinates("https://example.com/no-coords"))
        assertNull(GeoLinkParser.extractCoordinates("95.1234,72.9959"))
    }

    @Test
    fun `rto data resolves code and nearest rto accurately`() {
        assertEquals(42, RtoData.RTO_LIST.size)
        assertEquals("Surat (City)", RtoData.getByCode("GJ-05")?.name)
        assertEquals("GJ-16", RtoData.findNearestRto(21.705, 72.996).code)
        assertEquals("GJ-01", RtoData.findNearestRto(23.062, 72.580).code)
    }

    @Test
    fun `scanner imei extractor excludes uid and deduplicates newest first`() {
        val active = listOf(
            ScanRecord(id = 1L, columns = listOf("864000008067928", "89914909100030283911"), timestampMs = 1L),
            ScanRecord(id = 2L, columns = listOf("260918112143373", "866334071999821", "8991102606622830118"), timestampMs = 2L)
        )
        val history = listOf(
            SavedBatch(
                id = 10L,
                createdAtMs = 100L,
                mode = ScanMode.PAIR,
                records = listOf(
                    ScanRecord(id = 3L, columns = listOf("864000008067928", "89914909100030283911"), timestampMs = 3L),
                    ScanRecord(id = 4L, columns = listOf("356789012345678", "8991000000000000001"), timestampMs = 4L)
                )
            )
        )

        val collected = ScanParser.collectRecentImeis(active, history)
        assertEquals(
            listOf("866334071999821", "864000008067928", "356789012345678"),
            collected
        )
        assertEquals(null, ScanParser.extractImeiFromRecord(ScanRecord(id = 9L, columns = listOf("260918112143373"), timestampMs = 9L)))
    }

    @Test
    fun `packet cap defaults and bounds clamp cleanly`() {
        assertEquals("500", SimulatorUiConfig().maxPackets)
        assertEquals(SimulatorService.DEFAULT_PACKET_CAP, SimulatorSnapshot().maxPackets)
        assertEquals(SimulatorService.DEFAULT_PACKET_CAP, SimulatorService.normalizePacketCap(0))
        assertEquals(SimulatorService.DEFAULT_PACKET_CAP, SimulatorService.normalizePacketCap(-25))
        assertEquals(250, SimulatorService.normalizePacketCap(250))
        assertEquals(
            SimulatorService.MAX_ALLOWED_PACKET_CAP,
            SimulatorService.normalizePacketCap(999_999)
        )
    }

    @Test
    fun `cgm without hmac and psdn nmp format work independently`() {
        val noHmacCgm = Ais140Packet.buildCgmPacket(
            PacketConfig(
                profile = SimulatorProfile.CGM,
                imei = "866334071999821",
                vehicleReg = "GJ16AV1234",
                hmacKey = "6ac1197229afb43f",
                useHmac = false
            ),
            fixedDate
        )
        assertTrue(noHmacCgm.startsWith("\$NRM,ROADRPA,1.3.1,"))
        assertTrue(Regex("""\(\)\*[0-9A-F]{2}\n$""").containsMatchIn(noHmacCgm))

        val nmpPsdn = Ais140Packet.buildPsdnPacket(
            PacketConfig(
                profile = SimulatorProfile.PSDN,
                imei = "864000008067928",
                vehicleReg = "GJ01AC9999",
                psdnUseNmp = true
            ),
            fixedDate
        )
        assertTrue(nmpPsdn.startsWith("\$NMP,TRAXINA,4.0.27,NR,01,L,864000008067928,GJ01AC9999,"))
        assertTrue(GatewayPresets.ALL.size >= 8)
    }
}
