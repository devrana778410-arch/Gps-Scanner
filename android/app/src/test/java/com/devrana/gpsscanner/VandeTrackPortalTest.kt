package com.devrana.gpsscanner

import com.devrana.gpsscanner.data.VandeTrackPortalClient
import com.devrana.gpsscanner.domain.PortalFilterEngine
import com.devrana.gpsscanner.domain.PortalFilterState
import com.devrana.gpsscanner.domain.PortalOwnerMode
import com.devrana.gpsscanner.domain.PortalVehicle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

class VandeTrackPortalTest {

    @Test
    fun normalizeBaseUrl_handlesSchemesTrailingSlashesAndGpsSuffix() {
        assertEquals(VandeTrackPortalClient.DEFAULT_BASE_URL, VandeTrackPortalClient.normalizeBaseUrl(""))
        assertEquals("https://navilap.com", VandeTrackPortalClient.normalizeBaseUrl("navilap.com/"))
        assertEquals("https://navilap.com", VandeTrackPortalClient.normalizeBaseUrl("https://navilap.com/gps/"))
        assertEquals("http://localhost:8080", VandeTrackPortalClient.normalizeBaseUrl("http://localhost:8080/gps"))
    }

    @Test
    fun parseSignInJson_extractsBearerTokenAndProfileMetadata() {
        val sample = """
            {
              "status": "Success",
              "message": "Login ok",
              "data": {
                "token": "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.test.sig",
                "username": "sampleclient",
                "roleName": "CLIENT_ADMIN",
                "userClientData": {
                  "companyName": "VandeTrack"
                }
              }
            }
        """.trimIndent()

        val session = VandeTrackPortalClient.parseSignInJson(sample, fallbackUsername = "fallback")
        assertEquals("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.test.sig", session.token)
        assertEquals("sampleclient", session.username)
        assertEquals("CLIENT_ADMIN", session.roleName)
        assertEquals("VandeTrack", session.companyName)
    }

    @Test
    fun parseVehicleDetailStream_handlesUnmaskedImeiAndNumericPortAndNestedUnknownFields() {
        val sample = """
            {
              "status": "Success",
              "data": {
                "ouid": "672efadc41622056c4418a89",
                "vehicleNo": "GJ16V4587",
                "imei": "863070045123550",
                "simNo": "5752051235319",
                "clientUsername": "client_a",
                "transporterUsername": "tr_4159",
                "companyName": "ACME LOGISTICS",
                "deviceType": "ATLANTA_AIS-140",
                "state": "Unreachable",
                "vehicleStatus": "Inactive",
                "deviceStatus": "Active",
                "lu": "02/11/2026 11:03:59",
                "port": 8600,
                "active": true,
                "extraMeta": {"tags": [1, 2, 3], "nested": {"ok": false}}
              }
            }
        """.trimIndent()

        val vehicle = VandeTrackPortalClient.parseVehicleDetailStream(StringReader(sample))
        assertNotNull(vehicle)
        assertEquals("GJ16V4587", vehicle?.vehicleNo)
        assertEquals("863070045123550", vehicle?.imei)
        assertEquals("5752051235319", vehicle?.simNo)
        assertEquals("client_a", vehicle?.clientUsername)
        assertEquals("tr_4159", vehicle?.transporterUsername)
        assertEquals("ACME LOGISTICS", vehicle?.companyName)
        assertEquals("ATLANTA_AIS-140", vehicle?.deviceType)
        assertEquals("Unreachable", vehicle?.state)
        assertEquals("8600", vehicle?.port)

        val emptyDetail = """{"status":"Error","data":null}"""
        assertNull(VandeTrackPortalClient.parseVehicleDetailStream(StringReader(emptyDetail)))
    }

    @Test
    fun parseFleetAndClientsAndTransportersStreams_parseAllStructures() {
        val fleetJson = """
            {
              "status": "Success",
              "data": [
                {
                  "ouid": "1",
                  "vehicleNo": "MH01AB1234",
                  "imei": "864000008067928",
                  "clientUsername": "client_a",
                  "transporterUsername": "tr_01",
                  "companyName": "ALPHA FLEET",
                  "state": "Running",
                  "port": 8600
                },
                {
                  "ouid": "2",
                  "vehicleNo": "GJ05XY9999",
                  "imei": "866334071999821",
                  "clientUsername": "client_b",
                  "transporterUsername": "tr_02",
                  "companyName": "BETA TRANS",
                  "state": "Stopped",
                  "port": "8601"
                }
              ]
            }
        """.trimIndent()

        val fleet = VandeTrackPortalClient.parseFleetStream(StringReader(fleetJson))
        assertEquals(2, fleet.size)
        assertEquals("MH01AB1234", fleet[0].vehicleNo)
        assertEquals("864000008067928", fleet[0].imei)
        assertEquals("8600", fleet[0].port)
        assertEquals("BETA TRANS", fleet[1].companyName)

        val clients = VandeTrackPortalClient.parseClientsStream(
            StringReader("""{"status":"Success","data":["client_a","client_b"]}""")
        )
        assertEquals(listOf("client_a", "client_b"), clients)

        val transporters = VandeTrackPortalClient.parseTransporterMapStream(
            StringReader("""{"status":"Success","data":{"tr_01":"ALPHA FLEET","tr_02":"BETA TRANS"}}""")
        )
        assertEquals(2, transporters.size)
        assertEquals("ALPHA FLEET", transporters["tr_01"])
    }

    @Test
    fun parseVehicleBatchInput_splitsDeduplicatesAndPreservesOrder() {
        val raw = """
            gj16v4587
            MH01AB1234, gj16v4587
               gj05xy9999 ;
            MH02CD5678
        """.trimIndent()

        val parsed = PortalFilterEngine.parseVehicleBatchInput(raw)
        assertEquals(listOf("GJ16V4587", "MH01AB1234", "GJ05XY9999", "MH02CD5678"), parsed)
        assertTrue(PortalFilterEngine.parseVehicleBatchInput("   \n  ").isEmpty())
    }

    @Test
    fun filterEngine_filtersByClientOwnerStatusAndSearchQuery() {
        val v1 = PortalVehicle(
            vehicleNo = "GJ16V4587",
            imei = "863070045123550",
            simNo = "5752051235319",
            clientUsername = "client_a",
            transporterUsername = "tr_01",
            companyName = "ALPHA FLEET",
            state = "Unreachable"
        )
        val v2 = PortalVehicle(
            vehicleNo = "MH01AB1234",
            imei = "864000008067928",
            simNo = "899100000000001",
            clientUsername = "client_a",
            transporterUsername = "tr_02",
            companyName = "BETA TRANS",
            state = "Running"
        )
        val v3 = PortalVehicle(
            vehicleNo = "KA01ZZ0001",
            imei = "352000000000009",
            clientUsername = "client_b",
            transporterUsername = "tr_09",
            companyName = "GAMMA CARGO",
            state = "Stopped"
        )
        val all = listOf(v1, v2, v3)

        val clientA = PortalFilterEngine.filter(all, PortalFilterState(client = "client_a"))
        assertEquals(2, clientA.size)

        val ownerFiltered = PortalFilterEngine.filter(
            all,
            PortalFilterState(client = "client_a", ownerMode = PortalOwnerMode.COMPANY, ownerValue = "BETA TRANS")
        )
        assertEquals(listOf(v2), ownerFiltered)

        val queryFiltered = PortalFilterEngine.filter(
            all,
            PortalFilterState(status = "UNREACHABLE", query = "5123550")
        )
        assertEquals(listOf(v1), queryFiltered)
    }

    @Test
    fun extractErrorMessage_prioritizesMessageOverStatus() {
        val body = """{"status":"NOT_ACCEPTABLE","code":406,"message":"Vehicle does not exists or active"}"""
        assertEquals("Vehicle does not exists or active", VandeTrackPortalClient.extractErrorMessage(body))
    }
}
