package com.devrana.gpsscanner.data

import android.content.Context
import com.devrana.gpsscanner.simulator.SimulatorProfile
import org.json.JSONObject
import java.io.File

data class SimulatorUiConfig(
    val profile: SimulatorProfile = SimulatorProfile.VLTD,
    val host: String = SimulatorProfile.VLTD.defaultHost,
    val port: String = SimulatorProfile.VLTD.defaultPort.toString(),
    val emergencyPort: String = SimulatorProfile.VLTD.emergencyPort.toString(),
    val intervalSec: String = "10",
    val imei: String = "869833088601301",
    val vehicleReg: String = "GJ01AC0000",
    val vendor: String = "TRAXINA",
    val firmware: String = "4.1.01",
    val hmacKey: String = "6ac1197229afb43f",
    val useHmac: Boolean = true,
    val psdnUseNmp: Boolean = false,
    val rtoCode: String = "GJ-16",
    val latitude: String = "21.705100",
    val longitude: String = "72.995900",
    val maxPackets: String = "500",
    val batchMode: Boolean = false,
    val batchVehiclesText: String = ""
)

/**
 * Atomically saves the last used AIS-140 Simulator configuration across app restarts.
 */
class SimulatorConfigStore(context: Context) {
    private val file = File(context.filesDir, "simulator_cfg_v1.json")
    private val tmpFile = File(context.filesDir, "simulator_cfg_v1.json.tmp")

    fun load(): SimulatorUiConfig {
        if (!file.exists()) return SimulatorUiConfig()
        return try {
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            val profName = obj.optString("profile", SimulatorProfile.VLTD.name)
            val profile = SimulatorProfile.entries.firstOrNull { it.name == profName }
                ?: SimulatorProfile.VLTD
            SimulatorUiConfig(
                profile = profile,
                host = obj.optString("host", profile.defaultHost),
                port = obj.optString("port", profile.defaultPort.toString()),
                emergencyPort = obj.optString("emergencyPort", profile.emergencyPort.toString()),
                intervalSec = obj.optString("intervalSec", "10"),
                imei = obj.optString("imei", "869833088601301"),
                vehicleReg = obj.optString("vehicleReg", "GJ01AC0000"),
                vendor = obj.optString("vendor", "TRAXINA"),
                firmware = obj.optString("firmware", "4.1.01"),
                hmacKey = obj.optString("hmacKey", "6ac1197229afb43f"),
                useHmac = obj.optBoolean("useHmac", true),
                psdnUseNmp = obj.optBoolean("psdnUseNmp", false),
                rtoCode = obj.optString("rtoCode", "GJ-16"),
                latitude = obj.optString("latitude", "21.705100"),
                longitude = obj.optString("longitude", "72.995900"),
                maxPackets = obj.optString("maxPackets", "500"),
                batchMode = obj.optBoolean("batchMode", false),
                batchVehiclesText = obj.optString("batchVehiclesText", "")
            )
        } catch (_: Exception) {
            SimulatorUiConfig()
        }
    }

    fun save(cfg: SimulatorUiConfig) {
        try {
            val obj = JSONObject().apply {
                put("profile", cfg.profile.name)
                put("host", cfg.host)
                put("port", cfg.port)
                put("emergencyPort", cfg.emergencyPort)
                put("intervalSec", cfg.intervalSec)
                put("imei", cfg.imei)
                put("vehicleReg", cfg.vehicleReg)
                put("vendor", cfg.vendor)
                put("firmware", cfg.firmware)
                put("hmacKey", cfg.hmacKey)
                put("useHmac", cfg.useHmac)
                put("psdnUseNmp", cfg.psdnUseNmp)
                put("rtoCode", cfg.rtoCode)
                put("latitude", cfg.latitude)
                put("longitude", cfg.longitude)
                put("maxPackets", cfg.maxPackets)
                put("batchMode", cfg.batchMode)
                put("batchVehiclesText", cfg.batchVehiclesText)
            }
            tmpFile.writeText(obj.toString(), Charsets.UTF_8)
            if (!tmpFile.renameTo(file)) {
                file.writeText(obj.toString(), Charsets.UTF_8)
                tmpFile.delete()
            }
        } catch (_: Exception) {
        }
    }
}
