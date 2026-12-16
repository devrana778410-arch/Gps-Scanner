package com.devrana.gpsscanner.simulator

/**
 * Display-only gateway preset catalog. Network endpoints and wire parameters are stored
 * solely inside the native vault and never exposed as plaintext strings.
 */
data class GatewayPreset(
    val id: Int,
    val label: String,
    val profile: SimulatorProfile
)

object GatewayPresets {
    val ALL: List<GatewayPreset> = listOf(
        GatewayPreset(id = 0, label = "Parivahan VLTD", profile = SimulatorProfile.VLTD),
        GatewayPreset(id = 1, label = "NIC Delhi VLTD", profile = SimulatorProfile.VLTD),
        GatewayPreset(id = 2, label = "GPCB Gujarat", profile = SimulatorProfile.GPCB),
        GatewayPreset(id = 3, label = "Gujarat Mining", profile = SimulatorProfile.GPCB),
        GatewayPreset(id = 4, label = "CGM Gagan", profile = SimulatorProfile.CGM),
        GatewayPreset(id = 5, label = "CGM Gagan (Alt)", profile = SimulatorProfile.CGM),
        GatewayPreset(id = 6, label = "PSDN Gujarat Mining", profile = SimulatorProfile.PSDN),
        GatewayPreset(id = 7, label = "PSDN Mahakhanij", profile = SimulatorProfile.PSDN),
        GatewayPreset(id = 8, label = "PSDN Mahakhanij (Alt 1)", profile = SimulatorProfile.PSDN),
        GatewayPreset(id = 9, label = "PSDN Mahakhanij (Alt 2)", profile = SimulatorProfile.PSDN)
    )

    fun byId(id: Int): GatewayPreset =
        ALL.firstOrNull { it.id == id } ?: ALL.first()

    fun firstForProfile(profile: SimulatorProfile): GatewayPreset =
        ALL.firstOrNull { it.profile == profile } ?: ALL.first()
}
