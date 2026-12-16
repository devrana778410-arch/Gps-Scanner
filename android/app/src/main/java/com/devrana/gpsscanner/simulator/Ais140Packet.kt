package com.devrana.gpsscanner.simulator

enum class SimulatorProfile(
    val code: Int,
    val label: String,
    val defaultPresetId: Int
) {
    VLTD(code = 0, label = "VLTD", defaultPresetId = 0),
    GPCB(code = 1, label = "GPCB", defaultPresetId = 2),
    CGM(code = 2, label = "CGM", defaultPresetId = 4),
    PSDN(code = 3, label = "PSDN", defaultPresetId = 7)
}

/**
 * Runtime parameters passed to NativeVault for packet construction & transmission.
 * Gateway hosts, ports, vendor IDs, firmware, and HMAC secrets stay inside the stripped native vault.
 */
data class PacketConfig(
    val presetId: Int = 0,
    val profile: SimulatorProfile = SimulatorProfile.VLTD,
    val imei: String = "",
    val vehicleReg: String = "",
    val latitude: Double = 21.705100,
    val longitude: Double = 72.995900,
    val seqNum: Int = 1
)
