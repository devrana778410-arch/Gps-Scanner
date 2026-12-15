package com.devrana.gpsscanner.simulator

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs
import kotlin.math.roundToInt

enum class SimulatorProfile(
    val id: String,
    val label: String,
    val defaultHost: String,
    val defaultPort: Int,
    val emergencyPort: Int,
    val banner: String
) {
    VLTD(
        id = "VLTD",
        label = "VLTD",
        defaultHost = "commonlayer.parivahan.gov.in",
        defaultPort = 9031,
        emergencyPort = 9032,
        banner = "Server: commonlayer.parivahan.gov.in | Primary :9031 | Emergency :9032"
    ),
    GPCB(
        id = "GPCB",
        label = "GPCB",
        defaultHost = "103.234.162.31",
        defaultPort = 9999,
        emergencyPort = 9999,
        banner = "Server: 103.234.162.31:9999 (Rapid Auto-Connect 0.5s / 0.1s)"
    ),
    CGM(
        id = "CGM",
        label = "CGM",
        defaultHost = "103.234.162.150",
        defaultPort = 5001,
        emergencyPort = 5001,
        banner = "Server: 103.234.162.150:5001 (Gagan ROADRPA • HMAC-SHA256)"
    ),
    PSDN(
        id = "PSDN",
        label = "PSDN",
        defaultHost = "43.205.159.137",
        defaultPort = 17003,
        emergencyPort = 17003,
        banner = "Server: 43.205.159.137:17003 (ONTC / PSDN GPCB Gateway)"
    )
}

/**
 * Configuration for an AIS 140 packet across VLTD, GPCB, CGM, and PSDN profiles.
 */
data class PacketConfig(
    val profile: SimulatorProfile = SimulatorProfile.VLTD,
    val imei: String = "869833088601301",
    val vehicleReg: String = "GJ01AC0000",
    val firmware: String = "4.1.01",
    val vendor: String = "TRAXINA",
    val protocol: String = "NMP",
    val latitude: Double = 21.705100,
    val longitude: Double = 72.995900,
    val altitude: Double = 37.0,
    val speed: Double = 0.0,
    val heading: Double = 247.54,
    val satellites: Int = 27,
    val operator: String = "AIRTEL",
    val mcc: String = "404",
    val mnc: String = "51",
    val cellId: String = "16D5",
    val lac: String = "56C5",
    val hmacKey: String = "6ac1197229afb43f",
    val useHmac: Boolean = true,
    val psdnUseNmp: Boolean = false,
    val seqNum: Int = 1
)

object Ais140Packet {

    private fun getUtcCalendar(now: Date): Pair<String, String> {
        val dateFmt = SimpleDateFormat("ddMMyyyy", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val timeFmt = SimpleDateFormat("HHmmss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return Pair(dateFmt.format(now), timeFmt.format(now))
    }

    private fun formatCoord(value: Double, intDigits: Int = 3): String {
        val absVal = abs(value)
        val intPart = absVal.toInt()
        val fracPart = ((absVal - intPart) * 1_000_000.0).roundToInt()
        return String.format(Locale.US, "%0${intDigits}d.%06d", intPart, fracPart)
    }

    /**
     * Computes HMAC-SHA256 signature using ASCII key bytes and UTF-8 body bytes.
     */
    internal fun hmacSha256(key: String, body: String): String {
        if (key.isBlank()) return ""
        return try {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key.toByteArray(Charsets.US_ASCII), "HmacSHA256"))
            mac.doFinal(body.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            ""
        }
    }

    /**
     * Computes 1-byte XOR checksum over UTF-8 bytes, formatted as 2-character hex string.
     */
    internal fun computeHexChecksum(payload: String): String {
        var x = 0
        for (b in payload.toByteArray(Charsets.UTF_8)) {
            x = x xor (b.toInt() and 0xFF)
        }
        return String.format(Locale.US, "%02X", x)
    }

    /**
     * Builds standard CGM packet ($NRM Gagan ROADRPA format with pre-HMAC XOR checksum and trailing HMAC-SHA256).
     */
    fun buildCgmPacket(config: PacketConfig, now: Date = Date()): String {
        val (dateStr, timeStr) = getUtcCalendar(now)
        val latStr = String.format(Locale.US, "%.6f", abs(config.latitude))
        val lonStr = String.format(Locale.US, "%.6f", abs(config.longitude))
        val opStr = if (config.operator.equals("airtel", ignoreCase = true)) "Airtel" else config.operator
        val cellData = "14D0,E085,17,14D0,E086,13,14D0,C941,12,14CE,4BA0,00"
        val seqStr = String.format(Locale.US, "%02d", config.seqNum)

        val payload = "\$NRM,ROADRPA,1.3.1,NR,$seqStr,L,${config.imei},${config.vehicleReg},1," +
            "$dateStr,$timeStr," +
            "$latStr,N,$lonStr,E," +
            String.format(Locale.US, "%.1f", config.speed) + "," +
            String.format(Locale.US, "%.2f", config.heading) + "," +
            "50,39.1,0.70,0.40,$opStr,1,1,28.0,5.6,0,C,23,404,98," +
            "$cellData,00,0000,0000,1100,00,010672,44.290,44.640,2963.767,()*"

        val xor = computeHexChecksum(payload)
        val payloadWithXor = payload.replace("()*", "()*$xor")
        if (!config.useHmac || config.hmacKey.isBlank()) {
            return "$payloadWithXor\n"
        }
        val signature = hmacSha256(config.hmacKey, payloadWithXor)
        return "$payloadWithXor,$signature\n"
    }

    /**
     * Builds standard GPCB packet ($NMP format without trailing HMAC signature).
     */
    fun buildGpcbPacket(config: PacketConfig, now: Date = Date()): String {
        val (dateStr, timeStr) = getUtcCalendar(now)
        val latStr = formatCoord(config.latitude, 3)
        val lonStr = formatCoord(config.longitude, 3)
        val cellData = "16D5,56C5,56C2,16D5,14,5909,16D5,14,37CB,16D5,14,5980,16D5,14,0000"

        return "\$NMP,${config.vendor},4.0.27,NR,01,L,${config.imei},${config.vehicleReg},1," +
            "$dateStr,$timeStr," +
            "$latStr,N,$lonStr,E," +
            String.format(Locale.US, "%.1f", config.speed) + "," +
            String.format(Locale.US, "%.2f", config.heading) + "," +
            "46,136.7,0.7,0.4,${config.operator},0,1,25.8,4.0,0,C,13,404,05," +
            "$cellData,00,001994,0.80,0.00,0,(0,0,0)*"
    }

    /**
     * Builds PSDN / ONTC GPCB packet format.
     */
    fun buildPsdnPacket(config: PacketConfig, now: Date = Date()): String {
        if (config.psdnUseNmp) {
            return buildGpcbPacket(config, now)
        }
        val (dateStr, timeStr) = getUtcCalendar(now)
        val latStr = formatCoord(config.latitude, 3)
        val lonStr = formatCoord(config.longitude, 3)
        val op = if (config.operator.isNotBlank()) config.operator.lowercase(Locale.US) else "airtel"

        return "\$NRM,PSDN,1.ONTC,NR,01,L,${config.imei},${config.vehicleReg},1," +
            "$dateStr,$timeStr," +
            "$latStr,N,$lonStr,E," +
            "0.1,000.00,17,0044.98,1.00,0.59,$op,0,1,26.0,4.0,0,O,16,404,98," +
            "140c,ee1,ed8,140c,11,edd,140c,03,0000,0000,00,0000,0000,00,0000,00," +
            "0.000,0.000,002421,0.140,-,1.0,0,0,23_08_23_1_49._C_1_0_1_75,C8CE79AC*"
    }

    /**
     * Builds standard VLTD $LGN (Login) packet.
     */
    fun buildLoginPacket(config: PacketConfig): String {
        val latStr = String.format(Locale.US, "%09.6f", config.latitude)
        val lonStr = String.format(Locale.US, "%09.6f", config.longitude)
        return "\$LGN,${config.vehicleReg},${config.imei},${config.firmware},AIS140,$latStr,$lonStr,*"
    }

    /**
     * Builds standard VLTD $HEL (Health / Diagnostic) packet.
     */
    fun buildHealthPacket(config: PacketConfig): String {
        return "\$HEL,${config.vendor},${config.firmware},${config.imei},100,20,8,10,180,0000,00*"
    }

    /**
     * Builds standard VLTD $PVT periodic tracking packet.
     */
    fun buildPositionPacket(config: PacketConfig, now: Date = Date()): String {
        val (dateStr, timeStr) = getUtcCalendar(now)
        val seqStr = String.format(Locale.US, "%06d", config.seqNum)
        val latStr = String.format(Locale.US, "%.7f", config.latitude)
        val lonStr = String.format(Locale.US, "%.7f", config.longitude)
        val cellData = "20a8,6359,62b9,20a8,17,635a,20a8,15,6357,20a8,12,621a,20a8,11"

        return "\$PVT,${config.vendor},${config.firmware},NR,1,L,${config.imei},${config.vehicleReg},1," +
            "$dateStr,$timeStr," +
            "$latStr,N,$lonStr,E," +
            String.format(Locale.US, "%05.1f", config.speed) + "," +
            String.format(Locale.US, "%.2f", config.heading) + "," +
            String.format(Locale.US, "%.0f", config.altitude) + "," +
            "20.940,0.75,0.46,${config.operator},0,1,12.5,4.2,0,O,${config.satellites}," +
            "${config.mcc},${config.mnc},$cellData,0001,00,$seqStr,D3*"
    }

    /**
     * Builds VLTD $EPB Emergency Alert (mode = "EMR" or "SEM").
     */
    fun buildEmergencyPacket(config: PacketConfig, mode: String = "EMR", now: Date = Date()): String {
        val dtFmt = SimpleDateFormat("ddMMyyyyHHmmss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val dtStr = dtFmt.format(now)
        val seqStr = String.format(Locale.US, "%08d", config.seqNum)
        val latStr = String.format(Locale.US, "%.7f", config.latitude)
        val lonStr = String.format(Locale.US, "%.7f", config.longitude)

        return "\$EPB,$mode,${config.imei},NM,$dtStr,A," +
            "$latStr,N,$lonStr,E," +
            "000.0,0.0,000.0,G,${config.vehicleReg},+910000000000,*,$seqStr"
    }

    fun buildPacketForProfile(config: PacketConfig, now: Date = Date()): String {
        return when (config.profile) {
            SimulatorProfile.CGM -> buildCgmPacket(config, now)
            SimulatorProfile.GPCB -> buildGpcbPacket(config, now)
            SimulatorProfile.PSDN -> buildPsdnPacket(config, now)
            SimulatorProfile.VLTD -> buildPositionPacket(config, now)
        }
    }
}
