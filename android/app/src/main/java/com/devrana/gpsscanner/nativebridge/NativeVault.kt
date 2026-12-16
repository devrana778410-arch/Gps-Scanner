package com.devrana.gpsscanner.nativebridge

import android.content.Context
import androidx.annotation.Keep

/**
 * Isolated JNI boundary into the stripped native C++ vault (`libvtcore.so`).
 * Endpoint hosts, ports, HMAC keys, AIS-140 framing, and portal defaults remain outside DEX.
 */
@Keep
object NativeVault {
    const val PACKET_PVT = 0
    const val PACKET_LGN = 1
    const val PACKET_HEL = 2
    const val PACKET_EMR = 3
    const val PACKET_SEM = 4

    const val PORTAL_PATH_SIGNIN = 0
    const val PORTAL_PATH_FLEET = 1
    const val PORTAL_PATH_CLIENTS = 2
    const val PORTAL_PATH_TRANSPORTERS = 3
    const val PORTAL_PATH_DETAIL = 4

    @Volatile
    private var loaded = false

    @Volatile
    private var initialized = false

    @Synchronized
    fun ensureInitialized(context: Context): Boolean {
        if (!loaded) {
            System.loadLibrary("vtcore")
            loaded = true
        }
        if (!initialized) {
            initialized = nativeInit(context.applicationContext)
        }
        return initialized
    }

    @JvmStatic external fun nativeInit(appContext: Context): Boolean
    @JvmStatic external fun nativeConnectSocket(
        presetId: Int,
        useEmergency: Boolean,
        connectTimeoutMs: Int,
        ioTimeoutMs: Int
    ): Int

    @JvmStatic external fun nativeSendFrame(
        fd: Int,
        presetId: Int,
        packetKind: Int,
        imei: String,
        vehicleReg: String,
        lat: Double,
        lon: Double,
        seqNum: Int,
        epochMs: Long
    ): Int

    @JvmStatic external fun nativeSendOneShot(
        presetId: Int,
        useEmergency: Boolean,
        packetKind: Int,
        imei: String,
        vehicleReg: String,
        lat: Double,
        lon: Double,
        seqNum: Int,
        epochMs: Long,
        connectTimeoutMs: Int,
        ioTimeoutMs: Int
    ): Int

    @JvmStatic external fun nativeCloseSocket(fd: Int)
    @JvmStatic external fun nativePortalBaseUrl(): String
    @JvmStatic external fun nativePortalPath(pathId: Int): String
    @JvmStatic external fun nativePortalUser(): String
    @JvmStatic external fun nativePortalPass(): String
    @JvmStatic external fun nativeUpdaterConfig(): Array<String>
}
