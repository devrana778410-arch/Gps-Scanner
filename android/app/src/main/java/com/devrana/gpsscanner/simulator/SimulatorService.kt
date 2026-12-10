package com.devrana.gpsscanner.simulator

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.devrana.gpsscanner.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class SimulatorStatus(val label: String) {
    STOPPED("STOPPED"),
    CONNECTING("CONNECTING"),
    CONNECTED("CONNECTED"),
    SENDING("SENDING"),
    ERROR("ERROR")
}

enum class TxLogLevel {
    TX,
    SUCCESS,
    ERROR,
    WARNING,
    INFO
}

data class TxLogEntry(
    val id: Long,
    val timeLabel: String,
    val message: String,
    val level: TxLogLevel
)

data class SimulatorSnapshot(
    val status: SimulatorStatus = SimulatorStatus.STOPPED,
    val isRunning: Boolean = false,
    val packetsSent: Int = 0,
    val maxPackets: Int = SimulatorService.DEFAULT_PACKET_CAP,
    val autoStoppedByCap: Boolean = false,
    val activeProfile: SimulatorProfile = SimulatorProfile.VLTD
)

/**
 * Foreground Service managing TCP telemetry streaming to Parivahan VLTD, GPCB, CGM, and PSDN.
 * Enforces a configurable packet cap and throttles notification updates to stay stable over long runs.
 */
class SimulatorService : Service() {

    companion object {
        const val CHANNEL_ID = "ais140_simulator_channel"
        const val NOTIFICATION_ID = 1001
        const val DEFAULT_PACKET_CAP = 500
        const val MAX_ALLOWED_PACKET_CAP = 100_000
        private const val MAX_LOG_ENTRIES = 300
        private const val MIN_NOTIFICATION_INTERVAL_MS = 1_500L

        /** Clamps user-entered packet cap into a safe positive bound [1, MAX_ALLOWED_PACKET_CAP]. */
        fun normalizePacketCap(rawCap: Int): Int =
            if (rawCap <= 0) DEFAULT_PACKET_CAP else rawCap.coerceAtMost(MAX_ALLOWED_PACKET_CAP)
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null

    private val _snapshot = MutableStateFlow(SimulatorSnapshot())
    val snapshot: StateFlow<SimulatorSnapshot> = _snapshot.asStateFlow()

    private val _logs = MutableStateFlow<List<TxLogEntry>>(emptyList())
    val logs: StateFlow<List<TxLogEntry>> = _logs.asStateFlow()

    private val stateLock = Any()
    private val logLock = Any()

    @Volatile
    private var packetsSent = 0
    @Volatile
    private var maxPackets = DEFAULT_PACKET_CAP
    @Volatile
    private var autoStoppedByCap = false
    @Volatile
    private var isRunning = false
    @Volatile
    private var emergencyMode: String? = null
    private var currentSocket: Socket? = null
    private var connectAttempt = 0
    private var nextLogId = 1L
    private var lastNotificationAtMs = 0L

    var config = PacketConfig()
    var serverHost = SimulatorProfile.VLTD.defaultHost
    var serverPort = SimulatorProfile.VLTD.defaultPort
    var emergencyPort = SimulatorProfile.VLTD.emergencyPort
    var sendIntervalMs = 10_000L

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    inner class SimulatorBinder : Binder() {
        val snapshot: StateFlow<SimulatorSnapshot> get() = this@SimulatorService.snapshot
        val logs: StateFlow<List<TxLogEntry>> get() = this@SimulatorService.logs

        fun startSimulation(
            host: String,
            port: Int,
            emergPort: Int,
            intervalMs: Long,
            packetCap: Int = DEFAULT_PACKET_CAP
        ) {
            serverHost = host
            serverPort = port
            emergencyPort = emergPort
            sendIntervalMs = intervalMs
            maxPackets = normalizePacketCap(packetCap)
            startSimulatorLoop()
        }

        fun stopSimulation() {
            stopSimulatorLoop(autoStopped = false)
        }

        fun sendSinglePacket(packetType: String) {
            serviceScope.launch {
                sendInstantPacket(packetType, partOfLoop = false)
            }
        }

        fun triggerSos(mode: String) {
            emergencyMode = mode
            serviceScope.launch {
                sendInstantPacket(mode, partOfLoop = false)
            }
        }

        fun updateConfig(newConfig: PacketConfig) {
            config = newConfig
            publishStatus(_snapshot.value.status)
        }

        fun updateCap(packetCap: Int) {
            maxPackets = normalizePacketCap(packetCap)
            publishStatus(_snapshot.value.status)
        }

        fun updateTarget(host: String, port: Int, emergPort: Int) {
            serverHost = host
            serverPort = port
            emergencyPort = emergPort
        }

        fun clearLogs() {
            synchronized(logLock) {
                _logs.value = emptyList()
            }
        }
    }

    private val binder = SimulatorBinder()
    override fun onBind(intent: Intent): IBinder = binder

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification("Simulator Ready"), type)
        appendLog("Simulator service initialized", TxLogLevel.INFO)
    }

    override fun onDestroy() {
        stopSimulatorLoop(autoStopped = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun closeSocket() {
        try {
            currentSocket?.shutdownInput()
        } catch (_: Throwable) {
        }
        try {
            currentSocket?.shutdownOutput()
        } catch (_: Throwable) {
        }
        try {
            currentSocket?.close()
        } catch (_: Throwable) {
        }
        currentSocket = null
    }

    private fun isCapReached(): Boolean = synchronized(stateLock) {
        maxPackets > 0 && packetsSent >= maxPackets
    }

    private fun nextPacketConfig(): PacketConfig {
        val nextSeq = synchronized(stateLock) { (packetsSent % 999_999) + 1 }
        return config.copy(seqNum = nextSeq)
    }

    /**
     * Atomically records a transmitted packet, logs it, and returns true if the streaming packet cap has been reached.
     */
    private fun recordPacketSentAndCheckCap(
        partOfLoop: Boolean,
        logMessage: (Int) -> String
    ): Boolean {
        val count: Int
        val cap: Int
        val hitCap: Boolean
        synchronized(stateLock) {
            packetsSent++
            count = packetsSent
            cap = maxPackets
            hitCap = partOfLoop && isRunning && cap > 0 && count >= cap
        }
        appendLog(logMessage(count), TxLogLevel.TX)
        publishStatus(if (isRunning) SimulatorStatus.SENDING else SimulatorStatus.STOPPED)
        updateNotification("Sent: $count/$cap packets (${config.profile.label})")
        return hitCap
    }

    private suspend fun ensurePersistentSocket(
        host: String,
        port: Int,
        timeoutMs: Int,
        retryDelayMs: Long
    ): Socket? = withContext(Dispatchers.IO) {
        while (isActive && isRunning && !isCapReached()) {
            val existing = currentSocket
            if (existing != null && !existing.isClosed && existing.isConnected) {
                return@withContext existing
            }
            closeSocket()

            connectAttempt++
            appendLog("Connecting to $host:$port (attempt $connectAttempt)…", TxLogLevel.WARNING)
            publishStatus(SimulatorStatus.CONNECTING)
            updateNotification("Connecting (attempt $connectAttempt)…")

            try {
                val sock = Socket()
                sock.soTimeout = 15_000
                sock.connect(InetSocketAddress(host, port), timeoutMs)
                appendLog("Connected to $host:$port", TxLogLevel.SUCCESS)
                publishStatus(SimulatorStatus.CONNECTED)
                updateNotification("Connected to $host:$port", force = true)
                currentSocket = sock
                connectAttempt = 0
                return@withContext sock
            } catch (e: Exception) {
                appendLog(
                    "Connect failed (attempt $connectAttempt): ${e.message ?: "Connection timed out"}",
                    TxLogLevel.ERROR
                )
                delay(retryDelayMs)
            }
        }
        null
    }

    private fun startSimulatorLoop() {
        if (isRunning) return
        synchronized(stateLock) {
            isRunning = true
            packetsSent = 0
            autoStoppedByCap = false
            emergencyMode = null
            connectAttempt = 0
        }

        loopJob?.cancel()
        loopJob = serviceScope.launch {
            val profile = config.profile
            publishStatus(SimulatorStatus.CONNECTING)
            appendLog(
                "Starting ${profile.label} Data Push: $serverHost:$serverPort (Interval: ${sendIntervalMs / 1000}s, Cap: $maxPackets)",
                TxLogLevel.INFO
            )
            updateNotification("Connecting to $serverHost…", force = true)

            when (profile) {
                SimulatorProfile.VLTD -> runVltdLoop()
                SimulatorProfile.GPCB -> runPersistentTcpLoop(
                    timeoutMs = 500,
                    retryDelayMs = 250L,
                    packetBuilder = Ais140Packet::buildGpcbPacket
                )
                SimulatorProfile.CGM -> runPersistentTcpLoop(
                    timeoutMs = 10_000,
                    retryDelayMs = 5_000L,
                    packetBuilder = Ais140Packet::buildCgmPacket
                )
                SimulatorProfile.PSDN -> runPersistentTcpLoop(
                    timeoutMs = 10_000,
                    retryDelayMs = 5_000L,
                    packetBuilder = Ais140Packet::buildPsdnPacket
                )
            }
        }
    }

    private suspend fun CoroutineScope.runVltdLoop() {
        appendLog("--- Sending Login & Health Sequence ---", TxLogLevel.INFO)
        if (!isActive || !isRunning || isCapReached()) return
        sendInstantPacket("LGN", partOfLoop = true)
        if (!isActive || !isRunning || isCapReached()) return

        delay(1000)
        if (!isActive || !isRunning || isCapReached()) return
        sendInstantPacket("HEL", partOfLoop = true)
        if (!isActive || !isRunning || isCapReached()) return

        delay(1000)
        publishStatus(SimulatorStatus.SENDING)
        var cycle = 0

        while (isActive && isRunning && !isCapReached()) {
            cycle++
            sendInstantPacket("PVT", partOfLoop = true)
            if (!isActive || !isRunning || isCapReached()) break

            if (emergencyMode == "EMR") {
                delay(600)
                if (!isActive || !isRunning || isCapReached()) break
                sendInstantPacket("EMR", partOfLoop = true)
            } else if (emergencyMode == "SEM") {
                delay(600)
                if (!isActive || !isRunning || isCapReached()) break
                sendInstantPacket("SEM", partOfLoop = true)
                emergencyMode = null
            }

            if (!isActive || !isRunning || isCapReached()) break
            if (cycle % 5 == 0) {
                delay(600)
                if (!isActive || !isRunning || isCapReached()) break
                sendInstantPacket("HEL", partOfLoop = true)
            }

            if (!isActive || !isRunning || isCapReached()) break
            delay(sendIntervalMs)
        }
    }

    private suspend fun CoroutineScope.runPersistentTcpLoop(
        timeoutMs: Int,
        retryDelayMs: Long,
        packetBuilder: (PacketConfig) -> String
    ) {
        while (isActive && isRunning && !isCapReached()) {
            val sock = ensurePersistentSocket(serverHost, serverPort, timeoutMs, retryDelayMs)
            if (sock == null || !isRunning || isCapReached()) break

            val cfg = nextPacketConfig()
            val packet = packetBuilder(cfg)

            try {
                val bytes = packet.toByteArray(Charsets.UTF_8)
                sock.getOutputStream().apply {
                    write(bytes)
                    flush()
                }
                val preview = if (packet.length > 76) packet.substring(0, 76) + "…" else packet.trimEnd()
                val hitCap = recordPacketSentAndCheckCap(partOfLoop = true) { count ->
                    "TX [${String.format(Locale.US, "%04d", count)}]: $preview"
                }
                if (hitCap) {
                    stopSimulatorLoop(autoStopped = true)
                    break
                }
            } catch (e: Exception) {
                appendLog("Send failed (${e.message}) — reconnecting…", TxLogLevel.ERROR)
                closeSocket()
                continue
            }

            if (!isActive || !isRunning || isCapReached()) break
            delay(sendIntervalMs)
        }
    }

    private fun stopSimulatorLoop(autoStopped: Boolean) {
        val wasRunning: Boolean
        val sentCount: Int
        val capCount: Int
        synchronized(stateLock) {
            wasRunning = isRunning
            isRunning = false
            autoStoppedByCap = autoStopped
            emergencyMode = null
            connectAttempt = 0
            sentCount = packetsSent
            capCount = maxPackets
        }
        loopJob?.cancel()
        closeSocket()
        publishStatus(SimulatorStatus.STOPPED)
        if (autoStopped) {
            appendLog("Packet cap reached ($sentCount/$capCount) — Data Push auto-stopped.", TxLogLevel.WARNING)
            updateNotification("Completed: $sentCount/$capCount packets (Cap reached)", force = true)
        } else {
            if (wasRunning) {
                appendLog("Simulator Stopped.", TxLogLevel.WARNING)
            }
            updateNotification("Stopped", force = true)
        }
    }

    /**
     * Direct socket connect-and-close send for VLTD & manual packet pushes.
     */
    private suspend fun sendInstantPacket(packetType: String, partOfLoop: Boolean) = withContext(Dispatchers.IO) {
        val targetPort = if (packetType == "EMR" || packetType == "SEM") emergencyPort else serverPort
        val cfg = nextPacketConfig()

        val packet = when (packetType) {
            "LGN" -> Ais140Packet.buildLoginPacket(cfg)
            "HEL" -> Ais140Packet.buildHealthPacket(cfg)
            "EMR" -> Ais140Packet.buildEmergencyPacket(cfg, mode = "EMR")
            "SEM" -> Ais140Packet.buildEmergencyPacket(cfg, mode = "SEM")
            else -> Ais140Packet.buildPacketForProfile(cfg)
        }

        try {
            Socket().use { sock ->
                sock.soTimeout = 8_000
                sock.connect(InetSocketAddress(serverHost, targetPort), 6_000)
                val bytes = packet.toByteArray(Charsets.UTF_8)
                sock.getOutputStream().apply {
                    write(bytes)
                    flush()
                }
            }

            val preview = if (packet.length > 76) packet.substring(0, 76) + "…" else packet.trimEnd()
            val hitCap = recordPacketSentAndCheckCap(partOfLoop = partOfLoop) { count ->
                "TX [${String.format(Locale.US, "%04d", count)}/$packetType] -> :$targetPort: $preview"
            }
            if (hitCap) {
                stopSimulatorLoop(autoStopped = true)
            }
        } catch (e: Exception) {
            appendLog("Send failed [$packetType] on :$targetPort: ${e.message}", TxLogLevel.ERROR)
            if (isRunning) {
                publishStatus(SimulatorStatus.ERROR)
            }
        }
    }

    private fun appendLog(message: String, level: TxLogLevel) {
        val entry = synchronized(logLock) {
            TxLogEntry(
                id = nextLogId++,
                timeLabel = timeFormat.format(Date()),
                message = message,
                level = level
            )
        }
        _logs.update { current ->
            (current + entry).takeLast(MAX_LOG_ENTRIES)
        }
    }

    private fun publishStatus(status: SimulatorStatus) {
        synchronized(stateLock) {
            _snapshot.value = SimulatorSnapshot(
                status = status,
                isRunning = isRunning,
                packetsSent = packetsSent,
                maxPackets = maxPackets,
                autoStoppedByCap = autoStoppedByCap,
                activeProfile = config.profile
            )
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "AIS 140 Data Push",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "AIS-140 Background Telematics Stream"
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("VT Utility • AIS-140 Data Push")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_menu_send)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateNotification(contentText: String, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && (now - lastNotificationAtMs) < MIN_NOTIFICATION_INTERVAL_MS) return
        lastNotificationAtMs = now
        try {
            getSystemService(NotificationManager::class.java)?.notify(
                NOTIFICATION_ID,
                buildNotification(contentText)
            )
        } catch (_: Exception) {
        }
    }
}
