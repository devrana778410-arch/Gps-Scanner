package com.devrana.gpsscanner.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.devrana.gpsscanner.BuildConfig
import com.devrana.gpsscanner.data.AppUpdater
import com.devrana.gpsscanner.data.SessionStore
import com.devrana.gpsscanner.data.SimulatorConfigStore
import com.devrana.gpsscanner.data.SimulatorUiConfig
import com.devrana.gpsscanner.domain.ScanParser
import com.devrana.gpsscanner.domain.ScanSessionEngine
import com.devrana.gpsscanner.simulator.PacketConfig
import com.devrana.gpsscanner.simulator.RtoData
import com.devrana.gpsscanner.simulator.SimulatorService
import com.devrana.gpsscanner.simulator.SimulatorSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

enum class AppDestination(val title: String, val subtitle: String) {
    SIMULATOR("Data Push (AIS-140)", "VLTD / GPCB / CGM / PSDN"),
    SCANNER("GPS Scanner", "Camera barcode & QR scanner"),
    TX_LOGS("TX Socket Logs", "Live packets & server replies")
}

@Composable
fun AppShell(
    incomingGeoCoordinates: Pair<Double, Double>?,
    onConsumeIncomingGeo: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    var currentDestination by rememberSaveable { mutableStateOf(AppDestination.SIMULATOR) }

    val sessionStore = remember { SessionStore(context.applicationContext) }
    val engine = remember {
        ScanSessionEngine().apply {
            val saved = sessionStore.load()
            restore(saved.records, saved.history, saved.mode, saved.twoStepEnabled)
        }
    }
    val uiState by engine.state.collectAsStateWithLifecycle()

    LaunchedEffect(uiState.records, uiState.history, uiState.mode, uiState.twoStepEnabled) {
        sessionStore.save(uiState.records, uiState.history, uiState.mode, uiState.twoStepEnabled)
    }

    val simStore = remember { SimulatorConfigStore(context.applicationContext) }
    var simCfg by remember { mutableStateOf(simStore.load()) }

    LaunchedEffect(simCfg) {
        simStore.save(simCfg)
    }

    var simBinder by remember { mutableStateOf<SimulatorService.SimulatorBinder?>(null) }

    DisposableEffect(Unit) {
        val intent = Intent(context, SimulatorService::class.java)
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val binder = service as? SimulatorService.SimulatorBinder
                simBinder = binder
                binder?.updateConfig(simCfg.toPacketConfig())
                binder?.updateCap(
                    SimulatorService.normalizePacketCap(
                        simCfg.maxPackets.toIntOrNull() ?: SimulatorService.DEFAULT_PACKET_CAP
                    )
                )
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                simBinder = null
            }
        }
        context.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        onDispose {
            try {
                context.unbindService(conn)
            } catch (_: Exception) {
            }
        }
    }

    val snapshotFlow = remember(simBinder) {
        simBinder?.snapshot ?: MutableStateFlow(
            SimulatorSnapshot(
                activeProfile = simCfg.profile,
                maxPackets = SimulatorService.normalizePacketCap(
                    simCfg.maxPackets.toIntOrNull() ?: SimulatorService.DEFAULT_PACKET_CAP
                )
            )
        )
    }
    val logsFlow = remember(simBinder) {
        simBinder?.logs ?: MutableStateFlow(emptyList())
    }
    val snapshot by snapshotFlow.collectAsStateWithLifecycle()
    val logs by logsFlow.collectAsStateWithLifecycle()

    LaunchedEffect(simBinder, simCfg, snapshot.isRunning) {
        if (!snapshot.isRunning) {
            simBinder?.updateConfig(simCfg.toPacketConfig())
            simBinder?.updateCap(
                SimulatorService.normalizePacketCap(
                    simCfg.maxPackets.toIntOrNull() ?: SimulatorService.DEFAULT_PACKET_CAP
                )
            )
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    var showHistorySheet by remember { mutableStateOf(false) }
    var updateDialogState by remember { mutableStateOf<UpdateDialogState>(UpdateDialogState.Hidden) }

    val triggerUpdateCheck: () -> Unit = {
        updateDialogState = UpdateDialogState.Checking
        scope.launch {
            val res = AppUpdater.checkLatestRelease()
            updateDialogState = res.fold(
                onSuccess = { rel ->
                    if (rel.isNewer) UpdateDialogState.Available(rel)
                    else UpdateDialogState.UpToDate(rel.tagName)
                },
                onFailure = { err ->
                    UpdateDialogState.Error(err.message ?: "Unable to reach GitHub Releases")
                }
            )
        }
    }

    val sendImeiToSimulator: (String) -> Unit = { imei ->
        if (snapshot.isRunning) {
            Toast.makeText(
                context,
                "Stop active simulator before changing IMEI ($imei)",
                Toast.LENGTH_LONG
            ).show()
        } else {
            simCfg = simCfg.copy(imei = imei)
            simBinder?.updateConfig(simCfg.copy(imei = imei).toPacketConfig())
            Toast.makeText(context, "Loaded IMEI $imei into AIS-140", Toast.LENGTH_SHORT).show()
        }
        showHistorySheet = false
        currentDestination = AppDestination.SIMULATOR
    }

    LaunchedEffect(incomingGeoCoordinates) {
        incomingGeoCoordinates?.let { (lat, lon) ->
            if (!snapshot.isRunning) {
                val nearest = RtoData.findNearestRto(lat, lon)
                simCfg = simCfg.copy(
                    latitude = String.format(Locale.US, "%.6f", lat),
                    longitude = String.format(Locale.US, "%.6f", lon),
                    rtoCode = nearest.code
                )
                Toast.makeText(
                    context,
                    "Maps coordinates applied (Nearest: ${nearest.code})",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(
                    context,
                    "Stop simulator first to apply incoming link coordinates",
                    Toast.LENGTH_LONG
                ).show()
            }
            currentDestination = AppDestination.SIMULATOR
            onConsumeIncomingGeo()
        }
    }

    val recentImeis = remember(uiState.records, uiState.history) {
        ScanParser.collectRecentImeis(uiState.records, uiState.history)
    }

    val openDrawer: () -> Unit = {
        scope.launch { drawerState.open() }
    }
    val closeAndGo: (AppDestination) -> Unit = { dest ->
        currentDestination = dest
        scope.launch { drawerState.close() }
    }

    val parseNetworkTarget: () -> Triple<String, Int, Int>? = {
        val host = simCfg.host.trim()
        val port = simCfg.port.trim().toIntOrNull()
        if (host.isEmpty() || port == null || port !in 1..65535) {
            null
        } else {
            val emergPort = if (simCfg.emergencyPort.isBlank()) {
                port
            } else {
                simCfg.emergencyPort.trim().toIntOrNull()
            }
            if (emergPort == null || emergPort !in 1..65535) null else Triple(host, port, emergPort)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen || currentDestination != AppDestination.SCANNER,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = Color(0xFF101622),
                drawerContentColor = Color(0xFFE2E8F0)
            ) {
                DrawerHeader(snapshot = snapshot, activeScanCount = uiState.records.size)
                HorizontalDivider(color = Color(0xFF1E293B))
                Spacer(Modifier.height(8.dp))

                DrawerItem(
                    label = AppDestination.SIMULATOR.title,
                    icon = Icons.Default.Sensors,
                    badge = simCfg.profile.label,
                    selected = currentDestination == AppDestination.SIMULATOR,
                    onClick = { closeAndGo(AppDestination.SIMULATOR) }
                )
                DrawerItem(
                    label = AppDestination.SCANNER.title,
                    icon = Icons.Default.QrCodeScanner,
                    badge = "${uiState.records.size}",
                    selected = currentDestination == AppDestination.SCANNER,
                    onClick = { closeAndGo(AppDestination.SCANNER) }
                )
                DrawerItem(
                    label = AppDestination.TX_LOGS.title,
                    icon = Icons.Default.Terminal,
                    badge = "${snapshot.packetsSent}/${snapshot.maxPackets}",
                    selected = currentDestination == AppDestination.TX_LOGS,
                    onClick = { closeAndGo(AppDestination.TX_LOGS) }
                )

                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = Color(0xFF1E293B))
                Spacer(Modifier.height(8.dp))

                DrawerItem(
                    label = "Scan History",
                    icon = Icons.Default.History,
                    badge = "${uiState.history.size}",
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        showHistorySheet = true
                    }
                )
                DrawerItem(
                    label = "Check for Updates",
                    icon = Icons.Default.SystemUpdate,
                    badge = "v${BuildConfig.VERSION_NAME}",
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        triggerUpdateCheck()
                    }
                )
            }
        }
    ) {
        when (currentDestination) {
            AppDestination.SCANNER -> ScannerScreen(
                engine = engine,
                isCameraActive = currentDestination == AppDestination.SCANNER,
                onOpenDrawer = openDrawer,
                onOpenHistory = { showHistorySheet = true },
                onCheckForUpdates = triggerUpdateCheck,
                onSendImeiToSimulator = sendImeiToSimulator
            )

            AppDestination.SIMULATOR -> SimulatorScreen(
                cfg = simCfg,
                snapshot = snapshot,
                recentImeis = recentImeis,
                onConfigChange = { simCfg = it },
                onOpenDrawer = openDrawer,
                onOpenLogs = { currentDestination = AppDestination.TX_LOGS },
                onStartStop = {
                    val binder = simBinder
                    if (binder == null) {
                        Toast.makeText(context, "Simulator service starting…", Toast.LENGTH_SHORT).show()
                        return@SimulatorScreen
                    }
                    if (snapshot.isRunning) {
                        binder.stopSimulation()
                    } else {
                        val target = parseNetworkTarget()
                        val intervalSec = simCfg.intervalSec.trim().toLongOrNull()
                        val packetCap = simCfg.maxPackets.trim().toIntOrNull()
                        if (target == null || intervalSec == null || intervalSec <= 0L ||
                            packetCap == null || packetCap !in 1..SimulatorService.MAX_ALLOWED_PACKET_CAP
                        ) {
                            Toast.makeText(
                                context,
                                "Enter valid Host, Port (1-65535), Interval (> 0s), and Packet Cap (1-${SimulatorService.MAX_ALLOWED_PACKET_CAP})",
                                Toast.LENGTH_LONG
                            ).show()
                            return@SimulatorScreen
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        ContextCompat.startForegroundService(
                            context,
                            Intent(context, SimulatorService::class.java)
                        )
                        binder.updateConfig(simCfg.toPacketConfig())
                        binder.startSimulation(
                            host = target.first,
                            port = target.second,
                            emergPort = target.third,
                            intervalMs = intervalSec * 1000L,
                            packetCap = packetCap
                        )
                    }
                },
                onSos = { mode ->
                    val binder = simBinder ?: return@SimulatorScreen
                    val target = parseNetworkTarget()
                    if (target == null) {
                        Toast.makeText(context, "Enter valid Server Host and Port", Toast.LENGTH_SHORT).show()
                        return@SimulatorScreen
                    }
                    binder.updateTarget(target.first, target.second, target.third)
                    binder.updateConfig(simCfg.toPacketConfig())
                    binder.triggerSos(mode)
                    Toast.makeText(context, "Sent $mode emergency frame", Toast.LENGTH_SHORT).show()
                },
                onSendSingle = { packetType ->
                    val binder = simBinder ?: return@SimulatorScreen
                    val target = parseNetworkTarget()
                    if (target == null) {
                        Toast.makeText(context, "Enter valid Server Host and Port", Toast.LENGTH_SHORT).show()
                        return@SimulatorScreen
                    }
                    binder.updateTarget(target.first, target.second, target.third)
                    binder.updateConfig(simCfg.toPacketConfig())
                    binder.sendSinglePacket(packetType)
                    Toast.makeText(context, "Queued $packetType packet", Toast.LENGTH_SHORT).show()
                }
            )

            AppDestination.TX_LOGS -> TxLogsScreen(
                logs = logs,
                snapshot = snapshot,
                onOpenDrawer = openDrawer,
                onGoToSimulator = { currentDestination = AppDestination.SIMULATOR },
                onCopyLogs = {
                    val dump = logs.joinToString("\n") { "[${it.timeLabel}] ${it.level.name}: ${it.message}" }
                    if (dump.isNotEmpty()) {
                        copyToClipboard(context, dump, "Copied ${logs.size} TX log lines", "AIS-140 TX Logs")
                    }
                },
                onClearLogs = {
                    simBinder?.clearLogs()
                    Toast.makeText(context, "Cleared TX logs", Toast.LENGTH_SHORT).show()
                }
            )
        }
    }

    if (showHistorySheet) {
        HistorySheet(
            history = uiState.history,
            onCopyBatch = { batch ->
                copyToClipboard(context, batch.tsvBlock, "Copied ${batch.count} row(s) from History!")
            },
            onShareBatch = { batch ->
                shareTsv(context, batch.tsvBlock)
            },
            onRestoreBatch = { batch ->
                engine.restoreBatchToActive(batch.id)
                showHistorySheet = false
                currentDestination = AppDestination.SCANNER
            },
            onDeleteBatch = { batchId ->
                engine.deleteHistoryBatch(batchId)
            },
            onClearHistory = {
                engine.clearHistory()
            },
            onDismiss = { showHistorySheet = false },
            onSimulateImei = sendImeiToSimulator
        )
    }

    UpdateDialog(
        state = updateDialogState,
        onInstall = { release ->
            if (!AppUpdater.canRequestPackageInstalls(context)) {
                Toast.makeText(
                    context,
                    "Allow 'Install unknown apps' for VT Utility, then tap Update again.",
                    Toast.LENGTH_LONG
                ).show()
                context.startActivity(AppUpdater.unknownSourcesIntent(context))
                return@UpdateDialog
            }
            updateDialogState = UpdateDialogState.Downloading(0f, release.tagName)
            scope.launch {
                val res = AppUpdater.downloadAndInstall(context, release.apkUrl) { progress ->
                    updateDialogState = UpdateDialogState.Downloading(progress, release.tagName)
                }
                res.fold(
                    onSuccess = { installIntent ->
                        updateDialogState = UpdateDialogState.Hidden
                        context.startActivity(installIntent)
                    },
                    onFailure = { err ->
                        updateDialogState = UpdateDialogState.Error(err.message ?: "Download failed")
                    }
                )
            }
        },
        onDismiss = { updateDialogState = UpdateDialogState.Hidden }
    )
}

@Composable
private fun DrawerHeader(
    snapshot: SimulatorSnapshot,
    activeScanCount: Int
) {
    val simColor = simulatorStatusColor(snapshot.status)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Text(
            text = "VT Utility",
            color = Color(0xFFF8FAFC),
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Data Push + GPS Scanner • v${BuildConfig.VERSION_NAME}",
            color = Color(0xFF94A3B8),
            fontSize = 12.sp
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFF1E293B))
                    .border(1.dp, Color(0xFF334155), RoundedCornerShape(999.dp))
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Scans: $activeScanCount",
                    color = Color(0xFF6EE7B7),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(simColor.copy(alpha = 0.14f))
                    .border(1.dp, simColor.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "${snapshot.activeProfile.label}: ${snapshot.status.label}",
                    color = simColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun DrawerItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    badge: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    NavigationDrawerItem(
        label = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFF1E293B))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badge,
                        color = if (selected) Color(0xFF6EE7B7) else Color(0xFF94A3B8),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        icon = {
            Icon(
                imageVector = icon,
                contentDescription = null
            )
        },
        selected = selected,
        onClick = onClick,
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = Color(0xFF10B981).copy(alpha = 0.16f),
            selectedIconColor = Color(0xFF6EE7B7),
            selectedTextColor = Color(0xFFF8FAFC),
            unselectedContainerColor = Color.Transparent,
            unselectedIconColor = Color(0xFF94A3B8),
            unselectedTextColor = Color(0xFFCBD5E1)
        ),
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
    )
}

private fun SimulatorUiConfig.toPacketConfig(): PacketConfig = PacketConfig(
    profile = profile,
    imei = imei.trim().ifEmpty { "869833088601301" },
    vehicleReg = vehicleReg.trim().ifEmpty { "GJ01AC0000" },
    latitude = latitude.toDoubleOrNull() ?: 21.705100,
    longitude = longitude.toDoubleOrNull() ?: 72.995900,
    hmacKey = hmacKey.trim().ifEmpty { "6ac1197229afb43f" }
)
