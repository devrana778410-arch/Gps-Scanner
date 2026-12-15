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
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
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

data class BatchDeviceTarget(
    val vehicleReg: String,
    val imei: String
)

data class SimulatorSnapshot(
    val status: SimulatorStatus = SimulatorStatus.STOPPED,
    val isRunning: Boolean = false,
    val packetsSent: Int = 0,
    val maxPackets: Int = SimulatorService.DEFAULT_PACKET_CAP,
    val autoStoppedByCap: Boolean = false,
    val activeDeviceCount: Int = 1,
    val activeProfile: SimulatorProfile = SimulatorProfile.VLTD
)

/**
 * Foreground Service managing single- or multi-device TCP telemetry streaming to Parivahan VLTD, GPCB, CGM, and PSDN.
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
        private const val BATCH_STAGGER_MS = 75L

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
    private val socketLock = Any()
    private val activeSockets = linkedSetOf<Socket>()

    @Volatile
    private var packetsSent = 0
    @Volatile
    private var maxPackets = DEFAULT_PACKET_CAP
    @Volatile
    private var autoStoppedByCap = false
    @Volatile
    private var activeDeviceCount = 1
    @Volatile
    private var isRunning = false
    @Volatile
    private var emergencyMode: String? = null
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
            startSimulatorLoop(devices = emptyList())
        }

        fun startBatchSimulation(
            host: String,
            port: Int,
            emergPort: Int,
            intervalMs: Long,
            packetCap: Int = DEFAULT_PACKET_CAP,
            devices: List<BatchDeviceTarget>
        ) {
            if (devices.isEmpty()) return
            serverHost = host
            serverPort = port
            emergencyPort = emergPort
            sendIntervalMs = intervalMs
            maxPackets = normalizePacketCap(packetCap)
            startSimulatorLoop(devices = devices)
        }

        fun stopSimulation() {
            stopSimulatorLoop(autoStopped = false)
        }

        fun sendSinglePacket(packetType: String) {
            serviceScope.launch {
                val cfg = nextSinglePacketConfig()
                sendInstantPacketFor(cfg, packetType = packetType, deviceTag = "", partOfLoop = false)
            }
        }

        fun triggerSos(mode: String) {
            emergencyMode = mode
            serviceScope.launch {
                val cfg = nextSinglePacketConfig()
                sendInstantPacketFor(cfg, packetType = mode, deviceTag = "", partOfLoop = false)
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

    private fun registerSocket(sock: Socket) {
        synchronized(socketLock) {
            activeSockets.add(sock)
        }
    }

    private fun closeTrackedSocket(sock: Socket?) {
        if (sock == null) return
        synchronized(socketLock) {
            activeSockets.remove(sock)
        }
        closeSocketQuietly(sock)
    }

    private fun closeAllSockets() {
        val snapshotSockets = synchronized(socketLock) {
            val copy = activeSockets.toList()
            activeSockets.clear()
            copy
        }
        snapshotSockets.forEach { closeSocketQuietly(it) }
    }

    private fun closeSocketQuietly(sock: Socket) {
        try {
            sock.shutdownInput()
        } catch (_: Throwable) {
        }
        try {
            sock.shutdownOutput()
        } catch (_: Throwable) {
        }
        try {
            sock.close()
        } catch (_: Throwable) {
        }
    }

    private fun isCapReached(): Boolean = synchronized(stateLock) {
        maxPackets > 0 && packetsSent >= maxPackets
    }

    private fun nextSinglePacketConfig(): PacketConfig {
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
        val devCount: Int
        synchronized(stateLock) {
            packetsSent++
            count = packetsSent
            cap = maxPackets
            devCount = activeDeviceCount
            hitCap = partOfLoop && isRunning && cap > 0 && count >= cap
        }
        appendLog(logMessage(count), TxLogLevel.TX)
        publishStatus(if (isRunning) SimulatorStatus.SENDING else SimulatorStatus.STOPPED)
        val prefix = if (devCount > 1) "Batch ($devCount dev)" else config.profile.label
        updateNotification("Sent: $count/$cap pkts ($prefix)")
        return hitCap
    }

    private suspend fun ensureWorkerSocket(
        current: Socket?,
        host: String,
        port: Int,
        timeoutMs: Int,
        retryDelayMs: Long,
        deviceTag: String
    ): Socket? = withContext(Dispatchers.IO) {
        if (current != null && !current.isClosed && current.isConnected) {
            return@withContext current
        }
        closeTrackedSocket(current)
        var attempt = 0
        while (isActive && isRunning && !isCapReached()) {
            attempt++
            appendLog("Connecting$deviceTag to $host:$port (attempt $attempt)…", TxLogLevel.WARNING)
            publishStatus(SimulatorStatus.CONNECTING)
            updateNotification("Connecting to $host…")

            try {
                val sock = Socket()
                sock.soTimeout = 15_000
                sock.connect(InetSocketAddress(host, port), timeoutMs)
                registerSocket(sock)
                appendLog("Connected$deviceTag to $host:$port", TxLogLevel.SUCCESS)
                publishStatus(SimulatorStatus.CONNECTED)
                updateNotification("Connected to $host:$port", force = true)
                return@withContext sock
            } catch (e: Exception) {
                appendLog(
                    "Connect failed$deviceTag (attempt $attempt): ${e.message ?: "Connection timed out"}",
                    TxLogLevel.ERROR
                )
                delay(retryDelayMs)
            }
        }
        null
    }

    private fun startSimulatorLoop(devices: List<BatchDeviceTarget>) {
        if (isRunning) return
        val targets = if (devices.isNotEmpty()) {
            devices
        } else {
            listOf(BatchDeviceTarget(vehicleReg = config.vehicleReg, imei = config.imei))
        }
        val isBatch = devices.size > 1 || (devices.isNotEmpty() && devices.first().vehicleReg != config.vehicleReg)

        synchronized(stateLock) {
            isRunning = true
            packetsSent = 0
            autoStoppedByCap = false
            activeDeviceCount = targets.size
            emergencyMode = null
        }

        loopJob?.cancel()
        loopJob = serviceScope.launch {
            val baseCfg = config
            val profile = baseCfg.profile
            publishStatus(SimulatorStatus.CONNECTING)
            val modeDesc = if (targets.size > 1) "${targets.size} devices simultaneously" else targets.first().vehicleReg
            appendLog(
                "Starting ${profile.label} Push ($modeDesc) -> $serverHost:$serverPort (Interval: ${sendIntervalMs / 1000}s, Cap: $maxPackets)",
                TxLogLevel.INFO
            )
            updateNotification("Starting ${profile.label} ($modeDesc)…", force = true)

            supervisorScope {
                targets.forEachIndexed { idx, target ->
                    launch {
                        if (idx > 0) {
                            delay((idx * BATCH_STAGGER_MS).coerceAtMost(3_000L))
                        }
                        if (!isActive || !isRunning || isCapReached()) return@launch
                        val deviceCfg = baseCfg.copy(
                            imei = target.imei,
                            vehicleReg = target.vehicleReg
                        )
                        val tag = if (isBatch || targets.size > 1) " • ${target.vehicleReg}" else ""
                        when (profile) {
                            SimulatorProfile.VLTD -> runVltdWorker(deviceCfg, tag)
                            SimulatorProfile.GPCB -> runPersistentTcpWorker(
                                deviceConfig = deviceCfg,
                                deviceTag = tag,
                                timeoutMs = 500,
                                retryDelayMs = 250L,
                                packetBuilder = Ais140Packet::buildGpcbPacket
                            )
                            SimulatorProfile.CGM -> runPersistentTcpWorker(
                                deviceConfig = deviceCfg,
                                deviceTag = tag,
                                timeoutMs = 10_000,
                                retryDelayMs = 5_000L,
                                packetBuilder = Ais140Packet::buildCgmPacket
                            )
                            SimulatorProfile.PSDN -> runPersistentTcpWorker(
                                deviceConfig = deviceCfg,
                                deviceTag = tag,
                                timeoutMs = 10_000,
                                retryDelayMs = 5_000L,
                                packetBuilder = Ais140Packet::buildPsdnPacket
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun CoroutineScope.runVltdWorker(
        baseDeviceConfig: PacketConfig,
        deviceTag: String
    ) {
        var seq = 0
        fun nextCfg(): PacketConfig {
            seq = (seq % 999_999) + 1
            return baseDeviceConfig.copy(seqNum = seq)
        }

        appendLog("--- Login & Health Sequence$deviceTag ---", TxLogLevel.INFO)
        if (!isActive || !isRunning || isCapReached()) return
        sendInstantPacketFor(nextCfg(), "LGN", deviceTag, partOfLoop = true)
        if (!isActive || !isRunning || isCapReached()) return

        delay(1000)
        if (!isActive || !isRunning || isCapReached()) return
        sendInstantPacketFor(nextCfg(), "HEL", deviceTag, partOfLoop = true)
        if (!isActive || !isRunning || isCapReached()) return

        delay(1000)
        publishStatus(SimulatorStatus.SENDING)
        var cycle = 0

        while (isActive && isRunning && !isCapReached()) {
            cycle++
            sendInstantPacketFor(nextCfg(), "PVT", deviceTag, partOfLoop = true)
            if (!isActive || !isRunning || isCapReached()) break

            if (emergencyMode == "EMR") {
                delay(600)
                if (!isActive || !isRunning || isCapReached()) break
                sendInstantPacketFor(nextCfg(), "EMR", deviceTag, partOfLoop = true)
            } else if (emergencyMode == "SEM") {
                delay(600)
                if (!isActive || !isRunning || isCapReached()) break
                sendInstantPacketFor(nextCfg(), "SEM", deviceTag, partOfLoop = true)
                emergencyMode = null
            }

            if (!isActive || !isRunning || isCapReached()) break
            if (cycle % 5 == 0) {
                delay(600)
                if (!isActive || !isRunning || isCapReached()) break
                sendInstantPacketFor(nextCfg(), "HEL", deviceTag, partOfLoop = true)
            }

            if (!isActive || !isRunning || isCapReached()) break
            delay(sendIntervalMs)
        }
    }

    private suspend fun CoroutineScope.runPersistentTcpWorker(
        deviceConfig: PacketConfig,
        deviceTag: String,
        timeoutMs: Int,
        retryDelayMs: Long,
        packetBuilder: (PacketConfig) -> String
    ) {
        var workerSocket: Socket? = null
        var seq = 0
        try {
            while (isActive && isRunning && !isCapReached()) {
                workerSocket = ensureWorkerSocket(
                    current = workerSocket,
                    host = serverHost,
                    port = serverPort,
                    timeoutMs = timeoutMs,
                    retryDelayMs = retryDelayMs,
                    deviceTag = deviceTag
                )
                val sock = workerSocket ?: break
                if (!isRunning || isCapReached()) break

                seq = (seq % 999_999) + 1
                val cfg = deviceConfig.copy(seqNum = seq)
                val packet = packetBuilder(cfg)

                try {
                    val bytes = packet.toByteArray(Charsets.UTF_8)
                    sock.getOutputStream().apply {
                        write(bytes)
                        flush()
                    }
                    val preview = if (packet.length > 76) packet.substring(0, 76) + "…" else packet.trimEnd()
                    val hitCap = recordPacketSentAndCheckCap(partOfLoop = true) { count ->
                        "TX [${String.format(Locale.US, "%04d", count)}$deviceTag]: $preview"
                    }
                    val eof = readServerReply(sock, waitMs = if (hitCap) 200 else 300, closeOnEof = true, deviceTag = deviceTag)
                    if (eof) {
                        workerSocket = null
                    }
                    if (hitCap) {
                        stopSimulatorLoop(autoStopped = true)
                        break
                    }
                } catch (e: Exception) {
                    appendLog("Send failed$deviceTag (${e.message}) — reconnecting…", TxLogLevel.ERROR)
                    closeTrackedSocket(workerSocket)
                    workerSocket = null
                    continue
                }

                if (!isActive || !isRunning || isCapReached()) break
                delay(sendIntervalMs)
            }
        } finally {
            closeTrackedSocket(workerSocket)
        }
    }

    private fun stopSimulatorLoop(autoStopped: Boolean) {
        val wasRunning: Boolean
        val sentCount: Int
        val capCount: Int
        synchronized(stateLock) {
            wasRunning = isRunning
            isRunning = false
            if (wasRunning || !autoStopped) {
                autoStoppedByCap = autoStopped
            }
            emergencyMode = null
            sentCount = packetsSent
            capCount = maxPackets
        }
        if (autoStopped && !wasRunning) return

        loopJob?.cancel()
        closeAllSockets()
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
    private suspend fun sendInstantPacketFor(
        cfg: PacketConfig,
        packetType: String,
        deviceTag: String,
        partOfLoop: Boolean
    ) = withContext(Dispatchers.IO) {
        val targetPort = if (packetType == "EMR" || packetType == "SEM") emergencyPort else serverPort
        val packet = when (packetType) {
            "LGN" -> Ais140Packet.buildLoginPacket(cfg)
            "HEL" -> Ais140Packet.buildHealthPacket(cfg)
            "EMR" -> Ais140Packet.buildEmergencyPacket(cfg, mode = "EMR")
            "SEM" -> Ais140Packet.buildEmergencyPacket(cfg, mode = "SEM")
            else -> Ais140Packet.buildPacketForProfile(cfg)
        }

        try {
            var packetReply: String? = null
            val sock = Socket()
            registerSocket(sock)
            try {
                sock.soTimeout = 8_000
                sock.connect(InetSocketAddress(serverHost, targetPort), 6_000)
                val bytes = packet.toByteArray(Charsets.UTF_8)
                sock.getOutputStream().apply {
                    write(bytes)
                    flush()
                }
                packetReply = readServerReplyText(sock, waitMs = 450)
            } finally {
                closeTrackedSocket(sock)
            }

            val preview = if (packet.length > 76) packet.substring(0, 76) + "…" else packet.trimEnd()
            val hitCap = recordPacketSentAndCheckCap(partOfLoop = partOfLoop) { count ->
                "TX [${String.format(Locale.US, "%04d", count)}/$packetType$deviceTag] -> :$targetPort: $preview"
            }
            packetReply?.let { appendLog("RX$deviceTag <- $it", TxLogLevel.SUCCESS) }
            if (hitCap) {
                stopSimulatorLoop(autoStopped = true)
            }
        } catch (e: Exception) {
            appendLog("Send failed [$packetType$deviceTag] on :$targetPort: ${e.message}", TxLogLevel.ERROR)
            if (isRunning) {
                publishStatus(SimulatorStatus.ERROR)
            }
        }
    }

    private fun readServerReplyText(sock: Socket, waitMs: Int): String? {
        return try {
            sock.soTimeout = waitMs
            val buf = ByteArray(1024)
            val n = sock.getInputStream().read(buf)
            if (n > 0) String(buf, 0, n, Charsets.UTF_8).trim().ifEmpty { null } else null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Reads reply bytes from a persistent worker socket; returns true if the server closed the socket (EOF).
     */
    private fun readServerReply(
        sock: Socket,
        waitMs: Int,
        closeOnEof: Boolean,
        deviceTag: String
    ): Boolean {
        val prevTimeout = try {
            sock.soTimeout
        } catch (_: Exception) {
            8_000
        }
        try {
            sock.soTimeout = waitMs
            val buf = ByteArray(1024)
            val n = sock.getInputStream().read(buf)
            if (n > 0) {
                val text = String(buf, 0, n, Charsets.UTF_8).trim()
                if (text.isNotEmpty()) {
                    appendLog("RX$deviceTag <- $text", TxLogLevel.SUCCESS)
                }
            } else if (n < 0 && closeOnEof) {
                appendLog("Server closed TCP socket$deviceTag after TX (EOF) — will reconnect", TxLogLevel.WARNING)
                closeTrackedSocket(sock)
                return true
            }
        } catch (_: SocketTimeoutException) {
            // Normal when server accepts TCP payload without returning an immediate inline ACK string.
        } catch (_: Exception) {
        } finally {
            try {
                sock.soTimeout = prevTimeout
            } catch (_: Exception) {
            }
        }
        return false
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
                activeDeviceCount = activeDeviceCount,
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
