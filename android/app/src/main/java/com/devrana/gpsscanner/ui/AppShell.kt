package com.devrana.gpsscanner.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.material.icons.filled.Cloud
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
import com.devrana.gpsscanner.data.PortalAuthExpiredException
import com.devrana.gpsscanner.data.PortalSession
import com.devrana.gpsscanner.data.PortalStore
import com.devrana.gpsscanner.data.SimulatorConfigStore
import com.devrana.gpsscanner.data.SimulatorUiConfig
import com.devrana.gpsscanner.data.VandeTrackPortalClient
import com.devrana.gpsscanner.domain.BatchVehicleResolution
import com.devrana.gpsscanner.domain.PortalFilterEngine
import com.devrana.gpsscanner.domain.PortalVehicle
import com.devrana.gpsscanner.nativebridge.NativeVault
import com.devrana.gpsscanner.simulator.BatchDeviceTarget
import com.devrana.gpsscanner.simulator.PacketConfig
import com.devrana.gpsscanner.simulator.RtoData
import com.devrana.gpsscanner.simulator.SimulatorService
import com.devrana.gpsscanner.simulator.SimulatorSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

enum class AppDestination(val title: String, val subtitle: String) {
    SIMULATOR("Data Push (AIS-140)", "VLTD / GPCB / CGM / PSDN"),
    PORTAL("Fleet Vehicles", "VandeTrack IMEI & client filters"),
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

    val simStore = remember { SimulatorConfigStore(context.applicationContext) }
    var simCfg by remember { mutableStateOf(simStore.load()) }

    LaunchedEffect(simCfg) {
        simStore.save(simCfg)
    }

    val portalStore = remember { PortalStore(context.applicationContext) }
    val initialPortalState = remember { portalStore.load() }
    var portalLastUsername by remember { mutableStateOf(initialPortalState.lastUsername) }

    LaunchedEffect(Unit) {
        NativeVault.ensureInitialized(context.applicationContext)
    }
    var portalLastSyncMs by remember { mutableStateOf(initialPortalState.lastSyncMs) }
    var portalFilter by remember { mutableStateOf(initialPortalState.filter) }
    var portalClients by remember { mutableStateOf(initialPortalState.clients) }
    var portalVehicles by remember { mutableStateOf(initialPortalState.vehicles) }
    var portalTransportersMap by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    // Ephemeral in-memory auth only: never persisted to disk and never triggered at app startup.
    // On first portal action, silently signs in with configured BuildConfig defaults; only prompts on failure.
    var portalSession by remember { mutableStateOf<PortalSession?>(null) }
    var defaultCredsFailed by remember { mutableStateOf(false) }
    var isPortalBusy by remember { mutableStateOf(false) }
    var portalStatusMsg by remember { mutableStateOf<String?>(null) }
    var showPortalPickerDialog by remember { mutableStateOf(false) }
    var showPortalLoginDialog by remember { mutableStateOf(false) }
    var isSigningIn by remember { mutableStateOf(false) }
    var loginErrorMsg by remember { mutableStateOf<String?>(null) }
    var pendingPortalAction by remember { mutableStateOf<(suspend (PortalSession) -> Unit)?>(null) }

    var batchResolutions by remember { mutableStateOf<List<BatchVehicleResolution>>(emptyList()) }
    var isResolvingBatch by remember { mutableStateOf(false) }
    var batchProgressText by remember { mutableStateOf<String?>(null) }
    var isFetchingSingleImei by remember { mutableStateOf(false) }
    var singleFetchFeedback by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    // Live VandeTrack-verified IMEIs (imei -> vehicleNo) checked in the current session.
    var liveVerifiedImeis by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val isSingleImeiVerified = remember(simCfg.imei, liveVerifiedImeis) {
        val clean = simCfg.imei.trim()
        clean.length >= 10 && liveVerifiedImeis.containsKey(clean)
    }

    LaunchedEffect(portalLastUsername, portalLastSyncMs, portalFilter, portalClients) {
        portalStore.saveConfig(
            lastUsername = portalLastUsername,
            lastSyncMs = portalLastSyncMs,
            filter = portalFilter,
            clients = portalClients
        )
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

    val openDrawer: () -> Unit = {
        scope.launch { drawerState.open() }
    }
    val closeAndGo: (AppDestination) -> Unit = { dest ->
        currentDestination = dest
        scope.launch { drawerState.close() }
    }

    val runWithPortalAuth: (suspend (PortalSession) -> Unit) -> Unit = { action ->
        scope.launch {
            if (!NativeVault.ensureInitialized(context.applicationContext)) {
                isPortalBusy = false
                isFetchingSingleImei = false
                isResolvingBatch = false
                Toast.makeText(context, "App integrity verification failed", Toast.LENGTH_LONG).show()
                return@launch
            }
            var active = portalSession
            if (active == null) {
                val defaultUser = NativeVault.nativePortalUser().trim()
                val defaultPass = NativeVault.nativePortalPass()
                if (!defaultCredsFailed && defaultUser.isNotBlank() && defaultPass.isNotBlank()) {
                    isPortalBusy = true
                    portalStatusMsg = "Auto signing in to VandeTrack…"
                    try {
                        active = VandeTrackPortalClient.signIn(defaultUser, defaultPass)
                        portalSession = active
                        portalLastUsername = active.username
                        isPortalBusy = false
                    } catch (e: CancellationException) {
                        isPortalBusy = false
                        isFetchingSingleImei = false
                        isResolvingBatch = false
                        throw e
                    } catch (e: Exception) {
                        isPortalBusy = false
                        isFetchingSingleImei = false
                        isResolvingBatch = false
                        batchProgressText = null
                        singleFetchFeedback = "Auto sign-in failed — enter credentials." to true
                        defaultCredsFailed = true
                        pendingPortalAction = action
                        loginErrorMsg = "Auto sign-in failed (${e.message ?: "invalid credentials"}). Enter credentials:"
                        showPortalLoginDialog = true
                        return@launch
                    }
                } else {
                    isPortalBusy = false
                    isFetchingSingleImei = false
                    isResolvingBatch = false
                    batchProgressText = null
                    singleFetchFeedback = null
                    pendingPortalAction = action
                    loginErrorMsg = null
                    showPortalLoginDialog = true
                    return@launch
                }
            }

            try {
                action(active)
            } catch (_: PortalAuthExpiredException) {
                portalSession = null
                val defaultUser = NativeVault.nativePortalUser().trim()
                val defaultPass = NativeVault.nativePortalPass()
                if (!defaultCredsFailed && defaultUser.isNotBlank() && defaultPass.isNotBlank()) {
                    try {
                        val refreshed = VandeTrackPortalClient.signIn(defaultUser, defaultPass)
                        portalSession = refreshed
                        portalLastUsername = refreshed.username
                        action(refreshed)
                        return@launch
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        defaultCredsFailed = true
                    }
                }
                isPortalBusy = false
                isFetchingSingleImei = false
                isResolvingBatch = false
                batchProgressText = null
                singleFetchFeedback = null
                pendingPortalAction = action
                loginErrorMsg = "Session expired or credentials failed. Sign in again to continue."
                showPortalLoginDialog = true
            }
        }
    }

    val syncPortalFleet: suspend (PortalSession) -> Unit = { sess ->
        isPortalBusy = true
        portalStatusMsg = "Syncing fleet from VandeTrack…"
        try {
            val fetchedClients = VandeTrackPortalClient.fetchClients(sess.token)
            val fetchedVehicles = VandeTrackPortalClient.fetchFleet(sess.token)
            val syncMs = System.currentTimeMillis()
            portalClients = fetchedClients
            portalVehicles = fetchedVehicles
            portalLastSyncMs = syncMs
            portalStore.saveFleet(fetchedVehicles)
            val syncedMap = buildMap<String, String> {
                fetchedVehicles.forEach { v ->
                    val ci = v.imei.filter { it.isDigit() }.take(15)
                    if (ci.length >= 10) put(ci, v.vehicleNo.uppercase(Locale.US))
                }
            }
            liveVerifiedImeis = liveVerifiedImeis + syncedMap
            val activeClient = portalFilter.client.ifBlank { fetchedClients.firstOrNull().orEmpty() }
            if (activeClient.isNotBlank()) {
                val tMap = runCatching {
                    VandeTrackPortalClient.fetchTransportersForClient(sess.token, activeClient)
                }.getOrElse { err ->
                    if (err is PortalAuthExpiredException) throw err
                    emptyMap()
                }
                if (tMap.isNotEmpty()) portalTransportersMap = tMap
            }
            portalStatusMsg = "Synced ${fetchedVehicles.size} vehicles across ${fetchedClients.size} clients."
            Toast.makeText(context, "Synced ${fetchedVehicles.size} vehicles", Toast.LENGTH_SHORT).show()
        } catch (e: CancellationException) {
            throw e
        } catch (e: PortalAuthExpiredException) {
            throw e
        } catch (e: Exception) {
            portalStatusMsg = "Sync failed: ${e.message ?: "network error"}"
            Toast.makeText(context, portalStatusMsg, Toast.LENGTH_LONG).show()
        } finally {
            isPortalBusy = false
        }
    }

    val lookupSingleVehicle: (String) -> Unit = { rawQuery ->
        val cleanQuery = rawQuery.trim().uppercase(Locale.US)
        if (cleanQuery.isNotEmpty()) {
            runWithPortalAuth { sess ->
                isPortalBusy = true
                portalStatusMsg = "Looking up $cleanQuery live…"
                try {
                    val detail = VandeTrackPortalClient.lookupVehicleDetail(sess.token, cleanQuery)
                    if (detail != null) {
                        val updated = listOf(detail) + portalVehicles.filterNot {
                            it.vehicleNo.equals(detail.vehicleNo, ignoreCase = true)
                        }
                        portalVehicles = updated
                        portalStore.saveFleet(updated)
                        portalStatusMsg = "Loaded ${detail.vehicleNo} -> IMEI ${detail.imei}"
                    } else {
                        portalStatusMsg = "No vehicle returned for '$cleanQuery'."
                        Toast.makeText(context, portalStatusMsg, Toast.LENGTH_SHORT).show()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: PortalAuthExpiredException) {
                    throw e
                } catch (e: Exception) {
                    portalStatusMsg = "Lookup error: ${e.message ?: "failed"}"
                    Toast.makeText(context, portalStatusMsg, Toast.LENGTH_LONG).show()
                } finally {
                    isPortalBusy = false
                }
            }
        }
    }

    val loadTransportersForClient: (String) -> Unit = { client ->
        val sess = portalSession
        if (sess != null && client.isNotBlank()) {
            scope.launch {
                try {
                    val tMap = VandeTrackPortalClient.fetchTransportersForClient(sess.token, client)
                    if (tMap.isNotEmpty()) portalTransportersMap = tMap
                } catch (_: PortalAuthExpiredException) {
                    portalSession = null
                } catch (_: Exception) {
                }
            }
        }
    }

    val resolveAndMaybeStartBatch: (Boolean) -> Unit = { startAfterResolve ->
        val plates = PortalFilterEngine.parseVehicleBatchInput(simCfg.batchVehiclesText)
        if (plates.isEmpty()) {
            Toast.makeText(context, "Enter at least one vehicle number", Toast.LENGTH_SHORT).show()
        } else {
            isResolvingBatch = true
            batchProgressText = if (portalSession == null) "Signing in & fetching IMEIs (0/${plates.size})…"
            else "Fetching latest IMEIs (0/${plates.size})…"
            runWithPortalAuth { sess ->
                isResolvingBatch = true
                batchProgressText = "Fetching latest IMEIs (0/${plates.size})…"
                try {
                    val result = VandeTrackPortalClient.resolveBatchVehicles(
                        token = sess.token,
                        vehicleNumbers = plates,
                        onProgress = { done, total ->
                            batchProgressText = "Fetching latest IMEIs ($done/$total)…"
                        }
                    )
                    batchResolutions = result.resolutions
                    result.refreshedFleet?.let { fleet ->
                        portalVehicles = fleet
                        portalStore.saveFleet(fleet)
                    }
                    val resolvedDevices = result.resolutions
                        .filter { it.resolved && it.imei.length >= 10 }
                        .map { BatchDeviceTarget(vehicleReg = it.vehicleNo, imei = it.imei) }
                    val skipped = result.resolutions.size - resolvedDevices.size

                    if (!startAfterResolve) {
                        batchProgressText = "Resolved ${resolvedDevices.size}/${plates.size} latest IMEI(s)." +
                            if (skipped > 0) " ($skipped unresolved)" else ""
                    } else if (resolvedDevices.isEmpty()) {
                        batchProgressText = "No valid IMEIs resolved from VandeTrack."
                        Toast.makeText(context, "Could not resolve any IMEIs to start batch.", Toast.LENGTH_LONG).show()
                    } else {
                        val binder = simBinder
                        val intervalSec = simCfg.intervalSec.trim().toLongOrNull()
                        val packetCap = simCfg.maxPackets.trim().toIntOrNull()
                        if (binder != null && intervalSec != null && intervalSec > 0L &&
                            packetCap != null && packetCap in 1..SimulatorService.MAX_ALLOWED_PACKET_CAP
                        ) {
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
                            binder.startBatchSimulation(
                                intervalMs = intervalSec * 1000L,
                                packetCap = packetCap,
                                devices = resolvedDevices
                            )
                            batchProgressText = "Streaming ${resolvedDevices.size} device(s) from shared location" +
                                if (skipped > 0) " ($skipped skipped)" else ""
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: PortalAuthExpiredException) {
                    batchProgressText = null
                    throw e
                } catch (e: Exception) {
                    batchProgressText = "Batch fetch failed: ${e.message ?: "network error"}"
                    Toast.makeText(context, batchProgressText, Toast.LENGTH_LONG).show()
                } finally {
                    isResolvingBatch = false
                }
            }
        }
    }

    val verifySingleImeiWithVandeTrack: ((PacketConfig) -> Unit) -> Unit = { onVerified ->
        val cleanImei = simCfg.imei.trim().filter { it.isDigit() }.take(15)
        if (cleanImei.length < 10) {
            singleFetchFeedback = "Enter a valid 15-digit IMEI or fetch by Vehicle No." to true
            Toast.makeText(context, "Enter a valid 15-digit IMEI first", Toast.LENGTH_SHORT).show()
        } else {
            val cachedPlate = liveVerifiedImeis[cleanImei]
            if (cachedPlate != null) {
                val cfgToUse = if (simCfg.vehicleReg.isBlank() && cachedPlate.isNotBlank()) {
                    simCfg.copy(imei = cleanImei, vehicleReg = cachedPlate).also { simCfg = it }
                } else {
                    simCfg.copy(imei = cleanImei)
                }
                onVerified(cfgToUse.toPacketConfig())
            } else {
                isFetchingSingleImei = true
                singleFetchFeedback = if (portalSession == null) {
                    "Signing in & verifying IMEI $cleanImei…" to false
                } else {
                    "Cross-checking IMEI $cleanImei on VandeTrack…" to false
                }
                runWithPortalAuth { sess ->
                    isFetchingSingleImei = true
                    singleFetchFeedback = "Cross-checking IMEI $cleanImei on VandeTrack…" to false
                    try {
                        val detail = VandeTrackPortalClient.lookupVehicleDetail(sess.token, cleanImei)
                        val returnedImei = detail?.imei?.filter { it.isDigit() }?.take(15).orEmpty()
                        if (detail != null && returnedImei == cleanImei) {
                            val resolvedPlate = detail.vehicleNo.ifBlank { simCfg.vehicleReg }.uppercase(Locale.US)
                            liveVerifiedImeis = liveVerifiedImeis + (cleanImei to resolvedPlate)
                            val updated = listOf(detail) + portalVehicles.filterNot {
                                it.vehicleNo.equals(detail.vehicleNo, ignoreCase = true)
                            }
                            portalVehicles = updated
                            portalStore.saveFleet(updated)
                            val updatedCfg = simCfg.copy(
                                imei = cleanImei,
                                vehicleReg = resolvedPlate
                            )
                            simCfg = updatedCfg
                            singleFetchFeedback = "Verified: ${resolvedPlate.ifBlank { cleanImei }} -> $cleanImei (${detail.effectiveState})" to false
                            onVerified(updatedCfg.toPacketConfig())
                        } else {
                            singleFetchFeedback = "Blocked: IMEI $cleanImei not found in VandeTrack." to true
                            Toast.makeText(
                                context,
                                "IMEI $cleanImei does not exist in VandeTrack — cannot start.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: PortalAuthExpiredException) {
                        singleFetchFeedback = null
                        throw e
                    } catch (e: Exception) {
                        singleFetchFeedback = "Verification failed: ${e.message ?: "network error"}" to true
                        Toast.makeText(context, singleFetchFeedback?.first, Toast.LENGTH_LONG).show()
                    } finally {
                        isFetchingSingleImei = false
                    }
                }
            }
        }
    }

    val fetchSingleDeviceImei: () -> Unit = {
        val plate = simCfg.vehicleReg.trim().uppercase(Locale.US)
        if (plate.length < 4) {
            singleFetchFeedback = "Enter a valid Vehicle No. (e.g. GJ16V4587)" to true
        } else {
            isFetchingSingleImei = true
            singleFetchFeedback = if (portalSession == null) "Signing in & fetching $plate…" to false
            else "Fetching latest IMEI for $plate…" to false
            runWithPortalAuth { sess ->
                isFetchingSingleImei = true
                singleFetchFeedback = "Fetching latest IMEI for $plate…" to false
                try {
                    val detail = VandeTrackPortalClient.lookupVehicleDetail(sess.token, plate)
                    val cleanImei = detail?.imei?.filter { it.isDigit() }?.take(15).orEmpty()
                    if (detail != null && cleanImei.length >= 10) {
                        val resolvedPlate = detail.vehicleNo.ifBlank { plate }.uppercase(Locale.US)
                        liveVerifiedImeis = liveVerifiedImeis + (cleanImei to resolvedPlate)
                        simCfg = simCfg.copy(
                            imei = cleanImei,
                            vehicleReg = resolvedPlate
                        )
                        val updated = listOf(detail) + portalVehicles.filterNot {
                            it.vehicleNo.equals(detail.vehicleNo, ignoreCase = true)
                        }
                        portalVehicles = updated
                        portalStore.saveFleet(updated)
                        singleFetchFeedback = "$resolvedPlate -> $cleanImei (${detail.effectiveState})" to false
                        Toast.makeText(context, "Loaded IMEI $cleanImei", Toast.LENGTH_SHORT).show()
                    } else {
                        singleFetchFeedback = "No active IMEI found for $plate on VandeTrack." to true
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: PortalAuthExpiredException) {
                    singleFetchFeedback = null
                    throw e
                } catch (e: Exception) {
                    singleFetchFeedback = "Fetch failed: ${e.message ?: "network error"}" to true
                } finally {
                    isFetchingSingleImei = false
                }
            }
        }
    }

    val useVehicleInSinglePush: (PortalVehicle) -> Unit = { vehicle ->
        if (snapshot.isRunning) {
            Toast.makeText(context, "Stop active simulator before loading vehicle IMEI", Toast.LENGTH_LONG).show()
        } else {
            val cleanImei = vehicle.imei.filter { it.isDigit() }.take(15)
            val cleanPlate = vehicle.vehicleNo.uppercase(Locale.US)
            if (cleanImei.length >= 10) {
                liveVerifiedImeis = liveVerifiedImeis + (cleanImei to cleanPlate)
            }
            simCfg = simCfg.copy(
                batchMode = false,
                imei = cleanImei,
                vehicleReg = cleanPlate
            )
            singleFetchFeedback = "$cleanPlate -> $cleanImei (${vehicle.effectiveState})" to false
            Toast.makeText(context, "Loaded ${vehicle.vehicleNo} (${vehicle.imei})", Toast.LENGTH_SHORT).show()
            showPortalPickerDialog = false
            currentDestination = AppDestination.SIMULATOR
        }
    }

    val addVehicleToBatch: (PortalVehicle) -> Unit = { vehicle ->
        if (snapshot.isRunning) {
            Toast.makeText(context, "Stop active simulator before editing Multi-Batch list", Toast.LENGTH_LONG).show()
        } else {
            val existing = PortalFilterEngine.parseVehicleBatchInput(simCfg.batchVehiclesText)
            val plate = vehicle.vehicleNo.trim().uppercase(Locale.US)
            val merged = if (existing.any { it.equals(plate, ignoreCase = true) }) existing else existing + plate
            simCfg = simCfg.copy(
                batchMode = true,
                batchVehiclesText = merged.joinToString("\n")
            )
            Toast.makeText(context, "Added $plate to Multi-Batch (${merged.size})", Toast.LENGTH_SHORT).show()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = Color(0xFF101622),
                drawerContentColor = Color(0xFFE2E8F0)
            ) {
                DrawerHeader(snapshot = snapshot, fleetCount = portalVehicles.size)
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
                    label = AppDestination.PORTAL.title,
                    icon = Icons.Default.Cloud,
                    badge = "${portalVehicles.size}",
                    selected = currentDestination == AppDestination.PORTAL,
                    onClick = { closeAndGo(AppDestination.PORTAL) }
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
            AppDestination.SIMULATOR -> SimulatorScreen(
                cfg = simCfg,
                snapshot = snapshot,
                batchResolutions = batchResolutions,
                isResolvingBatch = isResolvingBatch,
                batchProgressText = batchProgressText,
                isFetchingSingleImei = isFetchingSingleImei,
                isImeiVerified = isSingleImeiVerified,
                singleFetchFeedback = singleFetchFeedback,
                onConfigChange = { simCfg = it },
                onOpenDrawer = openDrawer,
                onOpenLogs = { currentDestination = AppDestination.TX_LOGS },
                onOpenPortalPicker = { showPortalPickerDialog = true },
                onFetchSingleImei = fetchSingleDeviceImei,
                onResolveBatchImeis = { resolveAndMaybeStartBatch(false) },
                onStartStop = {
                    val binder = simBinder
                    if (binder == null) {
                        Toast.makeText(context, "Simulator service starting…", Toast.LENGTH_SHORT).show()
                        return@SimulatorScreen
                    }
                    if (snapshot.isRunning) {
                        binder.stopSimulation()
                    } else {
                        val intervalSec = simCfg.intervalSec.trim().toLongOrNull()
                        val packetCap = simCfg.maxPackets.trim().toIntOrNull()
                        if (intervalSec == null || intervalSec <= 0L ||
                            packetCap == null || packetCap !in 1..SimulatorService.MAX_ALLOWED_PACKET_CAP
                        ) {
                            Toast.makeText(
                                context,
                                "Enter valid Interval (> 0s) and Packet Cap (1-${SimulatorService.MAX_ALLOWED_PACKET_CAP})",
                                Toast.LENGTH_LONG
                            ).show()
                            return@SimulatorScreen
                        }
                        if (simCfg.batchMode) {
                            resolveAndMaybeStartBatch(true)
                        } else {
                            verifySingleImeiWithVandeTrack { verifiedPacketCfg ->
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
                                binder.updateConfig(verifiedPacketCfg)
                                binder.startSimulation(
                                    intervalMs = intervalSec * 1000L,
                                    packetCap = packetCap
                                )
                            }
                        }
                    }
                },
                onSos = { mode ->
                    val binder = simBinder ?: return@SimulatorScreen
                    if (simCfg.batchMode) {
                        Toast.makeText(context, "SOS sends in Single Device mode only", Toast.LENGTH_SHORT).show()
                        return@SimulatorScreen
                    }
                    verifySingleImeiWithVandeTrack { verifiedPacketCfg ->
                        binder.updateConfig(verifiedPacketCfg)
                        binder.triggerSos(mode)
                        Toast.makeText(context, "Sent emergency frame", Toast.LENGTH_SHORT).show()
                    }
                },
                onSendSingle = { packetType ->
                    val binder = simBinder ?: return@SimulatorScreen
                    if (simCfg.batchMode) {
                        Toast.makeText(context, "Test frame sends in Single Device mode only", Toast.LENGTH_SHORT).show()
                        return@SimulatorScreen
                    }
                    val kind = when (packetType) {
                        "LGN" -> NativeVault.PACKET_LGN
                        "HEL" -> NativeVault.PACKET_HEL
                        else -> NativeVault.PACKET_PVT
                    }
                    verifySingleImeiWithVandeTrack { verifiedPacketCfg ->
                        binder.updateConfig(verifiedPacketCfg)
                        binder.sendSinglePacket(kind, packetType)
                        Toast.makeText(context, "Queued frame", Toast.LENGTH_SHORT).show()
                    }
                }
            )

            AppDestination.PORTAL -> PortalVehiclesScreen(
                isLoggedIn = portalSession != null,
                username = portalSession?.username.orEmpty(),
                companyName = portalSession?.companyName.orEmpty(),
                isBusy = isPortalBusy,
                statusMessage = portalStatusMsg,
                lastSyncMs = portalLastSyncMs,
                vehicles = portalVehicles,
                clients = portalClients,
                transportersMap = portalTransportersMap,
                filter = portalFilter,
                onFilterChange = { portalFilter = it },
                onOpenDrawer = openDrawer,
                onSyncFleet = { runWithPortalAuth(syncPortalFleet) },
                onDirectLookup = lookupSingleVehicle,
                onSelectClient = loadTransportersForClient,
                onSignOutOrPromptLogin = {
                    if (portalSession != null) {
                        portalSession = null
                        portalStatusMsg = "Signed out of VandeTrack session."
                        Toast.makeText(context, "Signed out of VandeTrack", Toast.LENGTH_SHORT).show()
                    } else {
                        pendingPortalAction = null
                        loginErrorMsg = null
                        showPortalLoginDialog = true
                    }
                },
                onUseInSinglePush = useVehicleInSinglePush,
                onAddToBatch = addVehicleToBatch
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

    if (showPortalPickerDialog) {
        PortalVehiclePickerDialog(
            vehicles = portalVehicles,
            clients = portalClients,
            isBusy = isPortalBusy,
            onSyncOrLogin = { runWithPortalAuth(syncPortalFleet) },
            onDirectLookup = lookupSingleVehicle,
            onSelectVehicle = useVehicleInSinglePush,
            onDismiss = { showPortalPickerDialog = false }
        )
    }

    if (showPortalLoginDialog) {
        val defaultUserFallback = remember {
            if (NativeVault.ensureInitialized(context.applicationContext)) {
                NativeVault.nativePortalUser()
            } else {
                ""
            }
        }
        PortalLoginDialog(
            initialUsername = portalLastUsername.ifBlank { defaultUserFallback },
            isSigningIn = isSigningIn,
            errorMessage = loginErrorMsg,
            onSubmit = { userInput, passInput ->
                val cleanUser = userInput.trim()
                if (cleanUser.isBlank() || passInput.isBlank()) {
                    loginErrorMsg = "Enter both Username and Password"
                    return@PortalLoginDialog
                }
                portalLastUsername = cleanUser
                isSigningIn = true
                loginErrorMsg = null
                scope.launch {
                    try {
                        val session = VandeTrackPortalClient.signIn(cleanUser, passInput)
                        portalSession = session
                        showPortalLoginDialog = false
                        val pending = pendingPortalAction
                        pendingPortalAction = null
                        isSigningIn = false
                        if (pending != null) {
                            try {
                                pending.invoke(session)
                            } catch (_: PortalAuthExpiredException) {
                                portalSession = null
                                pendingPortalAction = pending
                                loginErrorMsg = "Session expired or rejected. Sign in again."
                                showPortalLoginDialog = true
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        isSigningIn = false
                        loginErrorMsg = e.message ?: "Sign in failed"
                    }
                }
            },
            onDismiss = {
                if (!isSigningIn) {
                    pendingPortalAction = null
                    loginErrorMsg = null
                    showPortalLoginDialog = false
                }
            }
        )
    }

    UpdateDialog(
        state = updateDialogState,
        onInstall = { release ->
            if (!AppUpdater.canRequestPackageInstalls(context)) {
                Toast.makeText(
                    context,
                    "Allow 'Install unknown apps' for VandeTrack AIS-140, then tap Update again.",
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
    fleetCount: Int
) {
    val simColor = simulatorStatusColor(snapshot.status)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Text(
            text = "VandeTrack AIS-140",
            color = Color(0xFFF8FAFC),
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "VandeTrack-Locked Simulator • v${BuildConfig.VERSION_NAME}",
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
                    text = "Fleet: $fleetCount",
                    color = Color(0xFF38BDF8),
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

private fun copyToClipboard(
    context: Context,
    text: String,
    toastMessage: String,
    label: String = "Clipboard"
) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
}

private fun SimulatorUiConfig.toPacketConfig(): PacketConfig = PacketConfig(
    presetId = presetId,
    profile = profile,
    imei = imei.trim(),
    vehicleReg = vehicleReg.trim(),
    latitude = latitude.toDoubleOrNull() ?: 21.705100,
    longitude = longitude.toDoubleOrNull() ?: 72.995900
)
