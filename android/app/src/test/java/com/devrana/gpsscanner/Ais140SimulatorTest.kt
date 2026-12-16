package com.devrana.gpsscanner

import com.devrana.gpsscanner.data.SimulatorUiConfig
import com.devrana.gpsscanner.simulator.GatewayPresets
import com.devrana.gpsscanner.simulator.GeoLinkParser
import com.devrana.gpsscanner.simulator.PacketConfig
import com.devrana.gpsscanner.simulator.RtoData
import com.devrana.gpsscanner.simulator.SimulatorProfile
import com.devrana.gpsscanner.simulator.SimulatorService
import com.devrana.gpsscanner.simulator.SimulatorSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Ais140SimulatorTest {

    @Test
    fun `gateway presets and profiles expose zero plaintext ip port or protocol secrets`() {
        assertTrue(GatewayPresets.ALL.size >= 8)
        val ipRegex = Regex("""\b\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}\b""")
        val forbiddenTokens = listOf(
            "9031", "9032", "5001", "5011", "5012", "9999", "17003", "17008",
            "6ac1197229afb43f", "TRAXINA", "ROADRPA", "\$NRM", "\$NMP", "\$LGN",
            "\$HEL", "\$PVT", "\$EPB", "HMAC", "navilap", "commonlayer", ".gov.in", ".com"
        )
        val combinedTexts = GatewayPresets.ALL.map { it.label } +
            SimulatorProfile.entries.map { it.label }

        for (text in combinedTexts) {
            assertFalse("IP leaked in UI catalog: $text", ipRegex.containsMatchIn(text))
            for (token in forbiddenTokens) {
                assertFalse(
                    "Secret token '$token' leaked in UI catalog: $text",
                    text.contains(token, ignoreCase = true)
                )
            }
        }
    }

    @Test
    fun `preset resolution maps profiles deterministically`() {
        assertEquals(SimulatorProfile.VLTD, GatewayPresets.byId(0).profile)
        assertEquals(SimulatorProfile.GPCB, GatewayPresets.firstForProfile(SimulatorProfile.GPCB).profile)
        assertEquals(SimulatorProfile.CGM, GatewayPresets.firstForProfile(SimulatorProfile.CGM).profile)
        assertEquals(SimulatorProfile.PSDN, GatewayPresets.firstForProfile(SimulatorProfile.PSDN).profile)
        assertEquals(0, PacketConfig().presetId)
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
    fun `simulator config starts with empty imei and plate until fetched from portal`() {
        val def = SimulatorUiConfig()
        assertEquals("", def.imei)
        assertEquals("", def.vehicleReg)
        assertEquals(false, def.batchMode)
        assertEquals("", def.batchVehiclesText)
        assertEquals(0, def.presetId)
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
}
