package com.devrana.gpsscanner.data

import android.content.Context
import com.devrana.gpsscanner.domain.PortalFilterState
import com.devrana.gpsscanner.domain.PortalOwnerMode
import com.devrana.gpsscanner.domain.PortalVehicle
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter

data class PortalSavedState(
    val baseUrl: String = VandeTrackPortalClient.DEFAULT_BASE_URL,
    val lastUsername: String = "",
    val lastSyncMs: Long = 0L,
    val filter: PortalFilterState = PortalFilterState(),
    val clients: List<String> = emptyList(),
    val vehicles: List<PortalVehicle> = emptyList()
)

/**
 * Persists portal preferences, client list, and synced vehicle cache in app-private storage.
 * Passwords and JWT bearer tokens are NEVER written to disk so portal login remains non-permanent.
 */
class PortalStore(context: Context) {
    private val cfgFile = File(context.filesDir, "portal_cfg_v1.json")
    private val cfgTmpFile = File(context.filesDir, "portal_cfg_v1.json.tmp")
    private val fleetFile = File(context.filesDir, "portal_fleet_v1.json")
    private val fleetTmpFile = File(context.filesDir, "portal_fleet_v1.json.tmp")

    fun load(): PortalSavedState {
        var baseUrl = VandeTrackPortalClient.DEFAULT_BASE_URL
        var lastUsername = ""
        var lastSyncMs = 0L
        var filterClient = ""
        var filterOwnerMode = PortalOwnerMode.ALL
        var filterOwnerValue = ""
        var filterStatus = "ALL"
        var filterQuery = ""
        val clients = mutableListOf<String>()

        if (cfgFile.exists()) {
            try {
                BufferedReader(InputStreamReader(FileInputStream(cfgFile), Charsets.UTF_8)).use { br ->
                    val r = StreamingJsonReader(br)
                    r.beginObject()
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "baseUrl" -> baseUrl = r.nextScalarAsString()?.ifBlank { baseUrl } ?: baseUrl
                            "lastUsername" -> lastUsername = r.nextScalarAsString().orEmpty()
                            "lastSyncMs" -> lastSyncMs = r.nextScalarAsString()?.toLongOrNull() ?: 0L
                            "filterClient" -> filterClient = r.nextScalarAsString().orEmpty()
                            "filterOwnerMode" -> {
                                val raw = r.nextScalarAsString().orEmpty()
                                filterOwnerMode = PortalOwnerMode.entries.firstOrNull { it.name == raw }
                                    ?: PortalOwnerMode.ALL
                            }
                            "filterOwnerValue" -> filterOwnerValue = r.nextScalarAsString().orEmpty()
                            "filterStatus" -> filterStatus = r.nextScalarAsString()?.ifBlank { "ALL" } ?: "ALL"
                            "filterQuery" -> filterQuery = r.nextScalarAsString().orEmpty()
                            "clients" -> {
                                if (r.peek() == StreamingJsonReader.Token.BEGIN_ARRAY) {
                                    r.beginArray()
                                    while (r.hasNext()) {
                                        r.nextScalarAsString()?.takeIf { it.isNotBlank() }?.let { clients.add(it) }
                                    }
                                    r.endArray()
                                } else {
                                    r.skipValue()
                                }
                            }
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                }
            } catch (_: Exception) {
            }
        }

        val vehicles = if (fleetFile.exists()) {
            try {
                BufferedReader(InputStreamReader(FileInputStream(fleetFile), Charsets.UTF_8)).use { br ->
                    VandeTrackPortalClient.parseFleetStream(br)
                }
            } catch (_: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }

        return PortalSavedState(
            baseUrl = baseUrl,
            lastUsername = lastUsername,
            lastSyncMs = lastSyncMs,
            filter = PortalFilterState(
                client = filterClient,
                ownerMode = filterOwnerMode,
                ownerValue = filterOwnerValue,
                status = filterStatus,
                query = filterQuery
            ),
            clients = clients,
            vehicles = vehicles
        )
    }

    fun saveConfig(
        baseUrl: String,
        lastUsername: String,
        lastSyncMs: Long,
        filter: PortalFilterState,
        clients: List<String>
    ) {
        try {
            BufferedWriter(OutputStreamWriter(FileOutputStream(cfgTmpFile), Charsets.UTF_8)).use { w ->
                w.write("{")
                w.write("\"baseUrl\":${jsonEscape(baseUrl)},")
                w.write("\"lastUsername\":${jsonEscape(lastUsername)},")
                w.write("\"lastSyncMs\":$lastSyncMs,")
                w.write("\"filterClient\":${jsonEscape(filter.client)},")
                w.write("\"filterOwnerMode\":${jsonEscape(filter.ownerMode.name)},")
                w.write("\"filterOwnerValue\":${jsonEscape(filter.ownerValue)},")
                w.write("\"filterStatus\":${jsonEscape(filter.status)},")
                w.write("\"filterQuery\":${jsonEscape(filter.query)},")
                w.write("\"clients\":[")
                clients.forEachIndexed { idx, c ->
                    if (idx > 0) w.write(",")
                    w.write(jsonEscape(c))
                }
                w.write("]}")
            }
            if (!cfgTmpFile.renameTo(cfgFile)) {
                cfgTmpFile.copyTo(cfgFile, overwrite = true)
                cfgTmpFile.delete()
            }
        } catch (_: Exception) {
        }
    }

    fun saveFleet(vehicles: List<PortalVehicle>) {
        try {
            BufferedWriter(OutputStreamWriter(FileOutputStream(fleetTmpFile), Charsets.UTF_8)).use { w ->
                w.write("{\"data\":[")
                vehicles.forEachIndexed { idx, v ->
                    if (idx > 0) w.write(",")
                    w.write("{")
                    w.write("\"ouid\":${jsonEscape(v.ouid)},")
                    w.write("\"vehicleNo\":${jsonEscape(v.vehicleNo)},")
                    w.write("\"imei\":${jsonEscape(v.imei)},")
                    w.write("\"simNo\":${jsonEscape(v.simNo)},")
                    w.write("\"clientUsername\":${jsonEscape(v.clientUsername)},")
                    w.write("\"transporterUsername\":${jsonEscape(v.transporterUsername)},")
                    w.write("\"companyName\":${jsonEscape(v.companyName)},")
                    w.write("\"deviceType\":${jsonEscape(v.deviceType)},")
                    w.write("\"state\":${jsonEscape(v.state)},")
                    w.write("\"vehicleStatus\":${jsonEscape(v.vehicleStatus)},")
                    w.write("\"deviceStatus\":${jsonEscape(v.deviceStatus)},")
                    w.write("\"lu\":${jsonEscape(v.lastUpdated)},")
                    w.write("\"port\":${jsonEscape(v.port)}")
                    w.write("}")
                }
                w.write("]}")
            }
            if (!fleetTmpFile.renameTo(fleetFile)) {
                fleetTmpFile.copyTo(fleetFile, overwrite = true)
                fleetTmpFile.delete()
            }
        } catch (_: Exception) {
        }
    }

    fun clearFleet() {
        try {
            fleetFile.delete()
            fleetTmpFile.delete()
        } catch (_: Exception) {
        }
    }
}
