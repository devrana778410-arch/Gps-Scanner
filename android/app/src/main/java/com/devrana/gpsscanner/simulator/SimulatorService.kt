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
import com.devrana.gpsscanner.nativebridge.NativeVault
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
 * Foreground Service managing single- or multi-device telemetry streaming through NativeVault.
 * Never logs hosts, ports, HMAC signatures, or raw payload strings.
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
    private val fdLock = Any()
    private val activeFds = linkedSetOf<Int>()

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
    var sendIntervalMs = 10_000L

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    inner class SimulatorBinder : Binder() {
        val snapshot: StateFlow<SimulatorSnapshot> get() = this@SimulatorService.snapshot
        val logs: StateFlow<List<TxLogEntry>> get() = this@SimulatorService.logs

        fun startSimulation(
            intervalMs: Long,
            packetCap: Int = DEFAULT_PACKET_CAP
        ) {
            sendIntervalMs = intervalMs
            maxPackets = normalizePacketCap(packetCap)
            startSimulatorLoop(devices = emptyList())
        }

        fun startBatchSimulation(
            intervalMs: Long,
            packetCap: Int = DEFAULT_PACKET_CAP,
            devices: List<BatchDeviceTarget>
        ) {
            if (devices.isEmpty()) return
            sendIntervalMs = intervalMs
            maxPackets = normalizePacketCap(packetCap)
            startSimulatorLoop(devices = devices)
        }

        fun stopSimulation() {
            stopSimulatorLoop(autoStopped = false)
        }

        fun sendSinglePacket(packetKind: Int, label: String) {
            serviceScope.launch {
                val cfg = nextSinglePacketConfig()
                sendInstantPacketFor(
                    cfg = cfg,
                    packetKind = packetKind,
                    packetLabel = label,
                    useEmergency = false,
                    deviceTag = "",
                    partOfLoop = false
                )
            }
        }

        fun triggerSos(mode: String) {
            emergencyMode = mode
            val kind = if (mode == "EMR") NativeVault.PACKET_EMR else NativeVault.PACKET_SEM
            serviceScope.launch {
                val cfg = nextSinglePacketConfig()
                sendInstantPacketFor(
                    cfg = cfg,
                    packetKind = kind,
                    packetLabel = mode,
                    useEmergency = true,
                    deviceTag = "",
                    partOfLoop = false
                )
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
        NativeVault.ensureInitialized(applicationContext)
        createNotificationChannel()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification("Simulator Ready"), type)
        appendLog("Simulator service ready", TxLogLevel.INFO)
    }

    override fun onDestroy() {
        stopSimulatorLoop(autoStopped = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun registerFd(fd: Int) {
        if (fd < 0) return
        synchronized(fdLock) {
            activeFds.add(fd)
        }
    }

    private fun closeTrackedFd(fd: Int) {
        if (fd < 0) return
        val removed = synchronized(fdLock) { activeFds.remove(fd) }
        if (removed) {
            NativeVault.nativeCloseSocket(fd)
        }
    }

    private fun closeAllFds() {
        val snapshotFds = synchronized(fdLock) {
            val copy = activeFds.toList()
            activeFds.clear()
            copy
        }
        snapshotFds.forEach { NativeVault.nativeCloseSocket(it) }
    }

    private fun isCapReached(): Boolean = synchronized(stateLock) {
        maxPackets > 0 && packetsSent >= maxPackets
    }

    private fun nextSinglePacketConfig(): PacketConfig {
        val nextSeq = synchronized(stateLock) { (packetsSent % 999_999) + 1 }
        return config.copy(seqNum = nextSeq)
    }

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
        updateNotification("Sent: $count/$cap ($prefix)")
        return hitCap
    }

    private suspend fun ensureWorkerFd(
        currentFd: Int,
        presetId: Int,
        presetLabel: String,
        timeoutMs: Int,
        retryDelayMs: Long,
        deviceTag: String
    ): Int = withContext(Dispatchers.IO) {
        if (currentFd >= 0) return@withContext currentFd

        var attempt = 0
        while (isActive && isRunning && !isCapReached()) {
            attempt++
            appendLog("Connecting$deviceTag ($presetLabel, attempt $attempt)…", TxLogLevel.WARNING)
            publishStatus(SimulatorStatus.CONNECTING)
            updateNotification("Connecting ($presetLabel)…")

            val fd = NativeVault.nativeConnectSocket(
                presetId = presetId,
                useEmergency = false,
                connectTimeoutMs = timeoutMs,
                ioTimeoutMs = 15_000
            )
            if (fd >= 0) {
                registerFd(fd)
                appendLog("Connected$deviceTag ($presetLabel)", TxLogLevel.SUCCESS)
                publishStatus(SimulatorStatus.CONNECTED)
                updateNotification("Connected ($presetLabel)", force = true)
                return@withContext fd
            }
            appendLog("Connect timed out$deviceTag (attempt $attempt)", TxLogLevel.ERROR)
            delay(retryDelayMs)
        }
        -1
    }

    private fun startSimulatorLoop(devices: List<BatchDeviceTarget>) {
        if (isRunning) return
        if (!NativeVault.ensureInitialized(applicationContext)) {
            appendLog("Security verification failed — cannot start", TxLogLevel.ERROR)
            publishStatus(SimulatorStatus.ERROR)
            return
        }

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
            val preset = GatewayPresets.byId(baseCfg.presetId)
            publishStatus(SimulatorStatus.CONNECTING)
            val modeDesc = if (targets.size > 1) "${targets.size} devices simultaneously" else targets.first().vehicleReg
            appendLog(
                "Starting ${preset.label} ($modeDesc • ${sendIntervalMs / 1000}s interval • Cap $maxPackets)",
                TxLogLevel.INFO
            )
            updateNotification("Starting ${preset.label} ($modeDesc)…", force = true)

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
                        val tag = if (isBatch || targets.size > 1) " [${target.vehicleReg}]" else ""
                        when (baseCfg.profile) {
                            SimulatorProfile.VLTD -> runVltdWorker(deviceCfg, tag)
                            SimulatorProfile.GPCB -> runPersistentTcpWorker(
                                deviceConfig = deviceCfg,
                                presetLabel = preset.label,
                                deviceTag = tag,
                                timeoutMs = 500,
                                retryDelayMs = 250L
                            )
                            SimulatorProfile.CGM,
                            SimulatorProfile.PSDN -> runPersistentTcpWorker(
                                deviceConfig = deviceCfg,
                                presetLabel = preset.label,
                                deviceTag = tag,
                                timeoutMs = 10_000,
                                retryDelayMs = 5_000L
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
        sendInstantPacketFor(nextCfg(), NativeVault.PACKET_LGN, "LGN", false, deviceTag, partOfLoop = true)
        if (!isActive || !isRunning || isCapReached()) return

        delay(1000)
        if (!isActive || !isRunning || isCapReached()) return
        sendInstantPacketFor(nextCfg(), NativeVault.PACKET_HEL, "HEL", false, deviceTag, partOfLoop = true)
        if (!isActive || !isRunning || isCapReached()) return

        delay(1000)
        publishStatus(SimulatorStatus.SENDING)
        var cycle = 0

        while (isActive && isRunning && !isCapReached()) {
            cycle++
            sendInstantPacketFor(nextCfg(), NativeVault.PACKET_PVT, "PVT", false, deviceTag, partOfLoop = true)
            if (!isActive || !isRunning || isCapReached()) break

            if (emergencyMode == "EMR") {
                delay(600)
                if (!isActive || !isRunning || isCapReached()) break
                sendInstantPacketFor(nextCfg(), NativeVault.PACKET_EMR, "EMR", true, deviceTag, partOfLoop = true)
            } else if (emergencyMode == "SEM") {
                delay(600)
                if (!isActive || !isRunning || isCapReached()) break
                sendInstantPacketFor(nextCfg(), NativeVault.PACKET_SEM, "SEM", true, deviceTag, partOfLoop = true)
                emergencyMode = null
            }

            if (!isActive || !isRunning || isCapReached()) break
            if (cycle % 5 == 0) {
                delay(600)
                if (!isActive || !isRunning || isCapReached()) break
                sendInstantPacketFor(nextCfg(), NativeVault.PACKET_HEL, "HEL", false, deviceTag, partOfLoop = true)
            }

            if (!isActive || !isRunning || isCapReached()) break
            delay(sendIntervalMs)
        }
    }

    private suspend fun CoroutineScope.runPersistentTcpWorker(
        deviceConfig: PacketConfig,
        presetLabel: String,
        deviceTag: String,
        timeoutMs: Int,
        retryDelayMs: Long
    ) {
        var workerFd = -1
        var seq = 0
        try {
            while (isActive && isRunning && !isCapReached()) {
                workerFd = ensureWorkerFd(
                    currentFd = workerFd,
                    presetId = deviceConfig.presetId,
                    presetLabel = presetLabel,
                    timeoutMs = timeoutMs,
                    retryDelayMs = retryDelayMs,
                    deviceTag = deviceTag
                )
                if (workerFd < 0 || !isRunning || isCapReached()) break

                seq = (seq % 999_999) + 1
                val result = NativeVault.nativeSendFrame(
                    fd = workerFd,
                    presetId = deviceConfig.presetId,
                    packetKind = NativeVault.PACKET_PVT,
                    imei = deviceConfig.imei,
                    vehicleReg = deviceConfig.vehicleReg,
                    lat = deviceConfig.latitude,
                    lon = deviceConfig.longitude,
                    seqNum = seq,
                    epochMs = System.currentTimeMillis()
                )

                if (result >= 1 || result == -3) {
                    val hitCap = recordPacketSentAndCheckCap(partOfLoop = true) { count ->
                        "TX #${String.format(Locale.US, "%04d", count)}$deviceTag sent"
                    }
                    if (result == 2) {
                        appendLog("RX$deviceTag: ACK received", TxLogLevel.SUCCESS)
                    } else if (result == -3) {
                        appendLog("Gateway closed connection$deviceTag — reconnecting", TxLogLevel.WARNING)
                        closeTrackedFd(workerFd)
                        workerFd = -1
                    }
                    if (hitCap) {
                        stopSimulatorLoop(autoStopped = true)
                        break
                    }
                } else {
                    appendLog("Send failed$deviceTag — reconnecting…", TxLogLevel.ERROR)
                    closeTrackedFd(workerFd)
                    workerFd = -1
                    continue
                }

                if (!isActive || !isRunning || isCapReached()) break
                delay(sendIntervalMs)
            }
        } finally {
            closeTrackedFd(workerFd)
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
        closeAllFds()
        publishStatus(SimulatorStatus.STOPPED)
        if (autoStopped) {
            appendLog("Packet cap reached ($sentCount/$capCount) — Data Push auto-stopped.", TxLogLevel.WARNING)
            updateNotification("Completed: $sentCount/$capCount packets", force = true)
        } else {
            if (wasRunning) {
                appendLog("Simulator Stopped.", TxLogLevel.WARNING)
            }
            updateNotification("Stopped", force = true)
        }
    }

    private suspend fun sendInstantPacketFor(
        cfg: PacketConfig,
        packetKind: Int,
        packetLabel: String,
        useEmergency: Boolean,
        deviceTag: String,
        partOfLoop: Boolean
    ) = withContext(Dispatchers.IO) {
        if (!NativeVault.ensureInitialized(applicationContext)) {
            appendLog("Security check failed — frame blocked", TxLogLevel.ERROR)
            return@withContext
        }

        val result = NativeVault.nativeSendOneShot(
            presetId = cfg.presetId,
            useEmergency = useEmergency,
            packetKind = packetKind,
            imei = cfg.imei,
            vehicleReg = cfg.vehicleReg,
            lat = cfg.latitude,
            lon = cfg.longitude,
            seqNum = cfg.seqNum,
            epochMs = System.currentTimeMillis(),
            connectTimeoutMs = 6_000,
            ioTimeoutMs = 8_000
        )

        if (result >= 1 || result == -3) {
            val hitCap = recordPacketSentAndCheckCap(partOfLoop = partOfLoop) { count ->
                "TX #${String.format(Locale.US, "%04d", count)} [$packetLabel]$deviceTag sent"
            }
            if (result == 2) {
                appendLog("RX$deviceTag: ACK received", TxLogLevel.SUCCESS)
            }
            if (hitCap) {
                stopSimulatorLoop(autoStopped = true)
            }
        } else {
            appendLog("Send failed [$packetLabel$deviceTag] (code $result)", TxLogLevel.ERROR)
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
            .setContentTitle("VandeTrack AIS-140 • Data Push")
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
