package com.devrana.gpsscanner.data

import android.content.Context
import com.devrana.gpsscanner.simulator.GatewayPresets
import com.devrana.gpsscanner.simulator.SimulatorProfile
import org.json.JSONObject
import java.io.File

data class SimulatorUiConfig(
    val presetId: Int = 0,
    val profile: SimulatorProfile = SimulatorProfile.VLTD,
    val intervalSec: String = "10",
    val imei: String = "",
    val vehicleReg: String = "",
    val rtoCode: String = "GJ-16",
    val latitude: String = "21.705100",
    val longitude: String = "72.995900",
    val maxPackets: String = "500",
    val batchMode: Boolean = false,
    val batchVehiclesText: String = ""
)

/**
 * Atomically saves non-sensitive simulator UI selections (preset ID, location, cap, batch mode).
 * Hosts, ports, HMAC keys, and protocol secrets are never written to disk.
 */
class SimulatorConfigStore(context: Context) {
    private val file = File(context.filesDir, "simulator_cfg_v1.json")
    private val tmpFile = File(context.filesDir, "simulator_cfg_v1.json.tmp")

    fun load(): SimulatorUiConfig {
        if (!file.exists()) return SimulatorUiConfig()
        return try {
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            val profName = obj.optString("profile", SimulatorProfile.VLTD.name)
            val parsedProfile = SimulatorProfile.entries.firstOrNull { it.name == profName }
                ?: SimulatorProfile.VLTD
            val savedPresetId = obj.optInt("presetId", parsedProfile.defaultPresetId)
            val preset = GatewayPresets.ALL.firstOrNull { it.id == savedPresetId }
                ?: GatewayPresets.firstForProfile(parsedProfile)
            SimulatorUiConfig(
                presetId = preset.id,
                profile = preset.profile,
                intervalSec = obj.optString("intervalSec", "10"),
                imei = obj.optString("imei", ""),
                vehicleReg = obj.optString("vehicleReg", ""),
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
                put("presetId", cfg.presetId)
                put("profile", cfg.profile.name)
                put("intervalSec", cfg.intervalSec)
                put("imei", cfg.imei)
                put("vehicleReg", cfg.vehicleReg)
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
