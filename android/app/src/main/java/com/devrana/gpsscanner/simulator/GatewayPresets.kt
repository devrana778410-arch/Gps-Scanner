package com.devrana.gpsscanner.simulator

/**
 * Offline gateway preset combining profile, host, port(s), and wire flags so VT Utility
 * remains completely independent of any external emulator app or config server.
 */
data class GatewayPreset(
    val id: String,
    val label: String,
    val subtitle: String,
    val profile: SimulatorProfile,
    val host: String,
    val port: Int,
    val emergencyPort: Int = port,
    val useHmac: Boolean = true,
    val psdnUseNmp: Boolean = false
)

object GatewayPresets {
    val ALL: List<GatewayPreset> = listOf(
        GatewayPreset(
            id = "parivahan_vltd",
            label = "Parivahan VLTD",
            subtitle = "commonlayer.parivahan.gov.in :9031 / SOS :9032 (\$LGN/\$PVT)",
            profile = SimulatorProfile.VLTD,
            host = "commonlayer.parivahan.gov.in",
            port = 9031,
            emergencyPort = 9032
        ),
        GatewayPreset(
            id = "nic_delhi_vltd",
            label = "NIC Delhi VLTD",
            subtitle = "vltspvt.delhi.gov.in :9031 / SOS :9032 (\$PVT)",
            profile = SimulatorProfile.VLTD,
            host = "vltspvt.delhi.gov.in",
            port = 9031,
            emergencyPort = 9032
        ),
        GatewayPreset(
            id = "gpcb_gujarat",
            label = "GPCB Gujarat",
            subtitle = "103.234.162.31 :9999 (\$NMP direct TCP)",
            profile = SimulatorProfile.GPCB,
            host = "103.234.162.31",
            port = 9999
        ),
        GatewayPreset(
            id = "gujarat_mining",
            label = "Gujarat Mining",
            subtitle = "27.109.4.187 :5011 (\$NMP direct TCP)",
            profile = SimulatorProfile.GPCB,
            host = "27.109.4.187",
            port = 5011
        ),
        GatewayPreset(
            id = "cgm_roadrpa",
            label = "CGM Gagan (With HMAC)",
            subtitle = "103.234.162.150 :5001 (\$NRM ROADRPA + XOR + HMAC)",
            profile = SimulatorProfile.CGM,
            host = "103.234.162.150",
            port = 5001,
            useHmac = true
        ),
        GatewayPreset(
            id = "cgm_no_hmac",
            label = "CGM Gagan (No HMAC)",
            subtitle = "103.234.162.150 :5001 (\$NRM ROADRPA + XOR only)",
            profile = SimulatorProfile.CGM,
            host = "103.234.162.150",
            port = 5001,
            useHmac = false
        ),
        GatewayPreset(
            id = "psdn_gujarat_mining",
            label = "PSDN Gujarat Mining",
            subtitle = "103.234.162.150 :5012 (\$NMP, no HMAC needed)",
            profile = SimulatorProfile.PSDN,
            host = "103.234.162.150",
            port = 5012,
            psdnUseNmp = true
        ),
        GatewayPreset(
            id = "psdn_mahakhanij_ontc",
            label = "PSDN Mahakhanij (ONTC)",
            subtitle = "43.205.159.137 :17003 (\$NRM,PSDN,1.ONTC)",
            profile = SimulatorProfile.PSDN,
            host = "43.205.159.137",
            port = 17003,
            psdnUseNmp = false
        ),
        GatewayPreset(
            id = "psdn_mahakhanij_nmp",
            label = "PSDN Mahakhanij (\$NMP)",
            subtitle = "43.205.159.137 :17003 (\$NMP gateway template)",
            profile = SimulatorProfile.PSDN,
            host = "43.205.159.137",
            port = 17003,
            psdnUseNmp = true
        ),
        GatewayPreset(
            id = "mahakhanij_17008",
            label = "Mahakhanij Primary",
            subtitle = "43.205.159.137 :17008 (\$NMP)",
            profile = SimulatorProfile.PSDN,
            host = "43.205.159.137",
            port = 17008,
            psdnUseNmp = true
        )
    )
}
