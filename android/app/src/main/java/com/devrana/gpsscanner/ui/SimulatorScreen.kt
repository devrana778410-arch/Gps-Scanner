package com.devrana.gpsscanner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devrana.gpsscanner.data.SimulatorUiConfig
import com.devrana.gpsscanner.domain.BatchVehicleResolution
import com.devrana.gpsscanner.domain.PortalFilterEngine
import com.devrana.gpsscanner.simulator.GatewayPreset
import com.devrana.gpsscanner.simulator.GatewayPresets
import com.devrana.gpsscanner.simulator.GeoLinkParser
import com.devrana.gpsscanner.simulator.RtoData
import com.devrana.gpsscanner.simulator.RtoItem
import com.devrana.gpsscanner.simulator.SimulatorProfile
import com.devrana.gpsscanner.simulator.SimulatorSnapshot
import java.util.Locale

@Composable
fun SimulatorScreen(
    cfg: SimulatorUiConfig,
    snapshot: SimulatorSnapshot,
    recentImeis: List<String>,
    batchResolutions: List<BatchVehicleResolution>,
    isResolvingBatch: Boolean,
    batchProgressText: String?,
    isFetchingSingleImei: Boolean = false,
    singleFetchFeedback: Pair<String, Boolean>? = null,
    onConfigChange: (SimulatorUiConfig) -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenPortalPicker: () -> Unit,
    onFetchSingleImei: () -> Unit = {},
    onResolveBatchImeis: () -> Unit,
    onStartStop: () -> Unit,
    onSos: (String) -> Unit,
    onSendSingle: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isRunning = snapshot.isRunning
    val editable = !isRunning
    val statusColor = simulatorStatusColor(snapshot.status)
    val parsedBatchPlates = remember(cfg.batchVehiclesText) {
        PortalFilterEngine.parseVehicleBatchInput(cfg.batchVehiclesText)
    }

    var showRtoPicker by remember { mutableStateOf(false) }
    var showImeiPicker by remember { mutableStateOf(false) }
    var showGatewayPicker by remember { mutableStateOf(false) }
    var linkInput by remember { mutableStateOf("") }
    var linkFeedback by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0B0F17))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF101622))
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onOpenDrawer) {
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = "Open navigation menu",
                    tint = Color(0xFFE2E8F0)
                )
            }
            Text(
                text = "AIS-140 Data Push",
                color = Color(0xFFF8FAFC),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Spacer(Modifier.weight(1f))

            val capSuffix = if (snapshot.maxPackets > 0) "/${snapshot.maxPackets}" else ""
            val devPrefix = if (snapshot.activeDeviceCount > 1) " (${snapshot.activeDeviceCount}d)" else ""
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(statusColor.copy(alpha = 0.14f))
                    .border(1.dp, statusColor.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                    .clickable(onClick = onOpenLogs)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "${snapshot.status.label}$devPrefix • ${snapshot.packetsSent}$capSuffix",
                    color = statusColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }

            IconButton(onClick = onOpenLogs) {
                Icon(
                    imageVector = Icons.Default.Terminal,
                    contentDescription = "Open TX socket logs",
                    tint = Color(0xFF93C5FD)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Profile Selector Card
            SectionCard(title = "Protocol Profile") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SimulatorProfile.entries.forEach { profile ->
                        val selected = cfg.profile == profile
                        val bg = if (selected) Color(0xFF10B981).copy(alpha = 0.2f) else Color(0xFF1E293B)
                        val border = if (selected) Color(0xFF10B981) else Color(0xFF334155)
                        val fg = if (selected) Color(0xFF6EE7B7) else Color(0xFFCBD5E1)

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(bg)
                                .border(1.dp, border, RoundedCornerShape(10.dp))
                                .clickable(enabled = editable) {
                                    onConfigChange(
                                        cfg.copy(
                                            profile = profile,
                                            host = profile.defaultHost,
                                            port = profile.defaultPort.toString(),
                                            emergencyPort = profile.emergencyPort.toString()
                                        )
                                    )
                                }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = profile.label,
                                color = if (editable || selected) fg else Color(0xFF64748B),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = cfg.profile.banner,
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp
                )
                Spacer(Modifier.height(8.dp))
                val matchingPreset = GatewayPresets.ALL.firstOrNull {
                    it.profile == cfg.profile &&
                        it.host == cfg.host &&
                        it.port.toString() == cfg.port &&
                        (cfg.profile != SimulatorProfile.CGM || it.useHmac == cfg.useHmac) &&
                        (cfg.profile != SimulatorProfile.PSDN || it.psdnUseNmp == cfg.psdnUseNmp)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0F172A))
                        .border(1.dp, Color(0xFF334155), RoundedCornerShape(10.dp))
                        .clickable(enabled = editable) { showGatewayPicker = true }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Router,
                        contentDescription = null,
                        tint = Color(0xFF38BDF8),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Offline Gateway Preset",
                            color = Color(0xFF94A3B8),
                            fontSize = 10.sp
                        )
                        Text(
                            text = matchingPreset?.label ?: "Custom (${cfg.host}:${cfg.port})",
                            color = Color(0xFFF8FAFC),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = "Choose gateway preset",
                        tint = Color(0xFF94A3B8)
                    )
                }
                if (isRunning) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Stop simulator before switching profile or editing network config.",
                        color = Color(0xFFFBBF24),
                        fontSize = 11.sp
                    )
                }
            }

            // Device & Network Card
            SectionCard(title = "Device & Server") {
                // Single vs Multi-Batch Mode Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(false to "Single Device", true to "Multi-Batch").forEach { (isBatch, label) ->
                        val selected = cfg.batchMode == isBatch
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(
                                    if (selected) Color(0xFF0EA5E9).copy(alpha = 0.2f)
                                    else Color(0xFF0F172A)
                                )
                                .border(
                                    1.dp,
                                    if (selected) Color(0xFF38BDF8) else Color(0xFF334155),
                                    RoundedCornerShape(9.dp)
                                )
                                .clickable(enabled = editable) {
                                    onConfigChange(cfg.copy(batchMode = isBatch))
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (selected) Color(0xFF7DD3FC) else Color(0xFF94A3B8),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                if (!cfg.batchMode) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DarkField(
                            value = cfg.vehicleReg,
                            onValueChange = { onConfigChange(cfg.copy(vehicleReg = it.uppercase(Locale.US))) },
                            label = "Vehicle No. (e.g. GJ16V4587)",
                            enabled = editable,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = onFetchSingleImei,
                            enabled = editable && !isFetchingSingleImei && cfg.vehicleReg.trim().length >= 4,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = Color(0xFF38BDF8)
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cloud,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (isFetchingSingleImei) "Fetching…" else "Fetch IMEI",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    singleFetchFeedback?.let { (msg, isError) ->
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = msg,
                            color = if (isError) Color(0xFFF87171) else Color(0xFF34D399),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    DarkField(
                        value = cfg.imei,
                        onValueChange = { onConfigChange(cfg.copy(imei = it.filter { c -> c.isDigit() }.take(15))) },
                        label = "IMEI (15 digits)",
                        enabled = editable,
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showImeiPicker = true },
                            enabled = editable,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = Color(0xFF6EE7B7)
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.QrCodeScanner,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (recentImeis.isNotEmpty()) "Pick Scanned (${recentImeis.size})" else "Scanned IMEIs",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenPortalPicker,
                            enabled = editable,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = Color(0xFF38BDF8)
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cloud,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "Browse Portal",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = cfg.batchVehiclesText,
                        onValueChange = {
                            onConfigChange(cfg.copy(batchVehiclesText = it.uppercase(Locale.US)))
                        },
                        label = { Text("Vehicle Numbers (one per line)", fontSize = 11.sp) },
                        placeholder = {
                            Text(
                                text = "GJ16V4587\nMH01AB1234",
                                color = Color(0xFF475569),
                                fontSize = 12.sp
                            )
                        },
                        enabled = editable,
                        minLines = 4,
                        maxLines = 7,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color(0xFFF8FAFC),
                            unfocusedTextColor = Color(0xFFE2E8F0),
                            disabledTextColor = Color(0xFF94A3B8),
                            focusedBorderColor = Color(0xFF38BDF8),
                            unfocusedBorderColor = Color(0xFF334155),
                            disabledBorderColor = Color(0xFF1E293B),
                            focusedLabelColor = Color(0xFF7DD3FC),
                            unfocusedLabelColor = Color(0xFF94A3B8),
                            focusedContainerColor = Color(0xFF0F172A),
                            unfocusedContainerColor = Color(0xFF0F172A),
                            disabledContainerColor = Color(0xFF0D131F)
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF0F172A))
                                .border(1.dp, Color(0xFF334155), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = "${parsedBatchPlates.size} vehicle(s)",
                                color = Color(0xFFCBD5E1),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        OutlinedButton(
                            onClick = onResolveBatchImeis,
                            enabled = editable && !isResolvingBatch && parsedBatchPlates.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = Color(0xFF38BDF8)
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cloud,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isResolvingBatch) "Fetching IMEIs…" else "Fetch Latest IMEIs",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (!batchProgressText.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = batchProgressText,
                            color = Color(0xFF7DD3FC),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    if (batchResolutions.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 150.dp)
                                .verticalScroll(rememberScrollState())
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF0F172A))
                                .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(8.dp))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            batchResolutions.forEach { res ->
                                Text(
                                    text = if (res.resolved) {
                                        "${res.vehicleNo} -> ${res.imei}"
                                    } else {
                                        "${res.vehicleNo} -> ${res.message}"
                                    },
                                    color = if (res.resolved) Color(0xFF34D399) else Color(0xFFF87171),
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DarkField(
                        value = cfg.vendor,
                        onValueChange = { onConfigChange(cfg.copy(vendor = it.trim().uppercase(Locale.US))) },
                        label = "Vendor ID",
                        enabled = editable,
                        modifier = Modifier.weight(1f)
                    )
                    DarkField(
                        value = cfg.firmware,
                        onValueChange = { onConfigChange(cfg.copy(firmware = it.trim())) },
                        label = "Firmware",
                        enabled = editable,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (cfg.profile == SimulatorProfile.CGM) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DarkField(
                            value = cfg.hmacKey,
                            onValueChange = { onConfigChange(cfg.copy(hmacKey = it.trim())) },
                            label = "HMAC Key (Hex)",
                            enabled = editable && cfg.useHmac,
                            modifier = Modifier.weight(1f)
                        )
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = if (cfg.useHmac) "HMAC ON" else "NO HMAC",
                                color = if (cfg.useHmac) Color(0xFF6EE7B7) else Color(0xFFFBBF24),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Switch(
                                checked = cfg.useHmac,
                                enabled = editable,
                                onCheckedChange = { onConfigChange(cfg.copy(useHmac = it)) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color(0xFF10B981),
                                    checkedTrackColor = Color(0xFF064E3B)
                                )
                            )
                        }
                    }
                }

                if (cfg.profile == SimulatorProfile.PSDN) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(false to "\$NRM ONTC Format", true to "\$NMP Format").forEach { (useNmp, title) ->
                            val selected = cfg.psdnUseNmp == useNmp
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) Color(0xFF10B981).copy(alpha = 0.2f) else Color(0xFF1E293B))
                                    .border(1.dp, if (selected) Color(0xFF10B981) else Color(0xFF334155), RoundedCornerShape(8.dp))
                                    .clickable(enabled = editable) { onConfigChange(cfg.copy(psdnUseNmp = useNmp)) }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = title,
                                    color = if (selected) Color(0xFF6EE7B7) else Color(0xFFCBD5E1),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                DarkField(
                    value = cfg.host,
                    onValueChange = { onConfigChange(cfg.copy(host = it.trim())) },
                    label = "Server Host / IP",
                    enabled = editable,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DarkField(
                        value = cfg.port,
                        onValueChange = { onConfigChange(cfg.copy(port = it.filter { c -> c.isDigit() })) },
                        label = "Port",
                        enabled = editable,
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f)
                    )
                    if (cfg.profile == SimulatorProfile.VLTD) {
                        DarkField(
                            value = cfg.emergencyPort,
                            onValueChange = { onConfigChange(cfg.copy(emergencyPort = it.filter { c -> c.isDigit() })) },
                            label = "SOS Port",
                            enabled = editable,
                            keyboardType = KeyboardType.Number,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    DarkField(
                        value = cfg.intervalSec,
                        onValueChange = { onConfigChange(cfg.copy(intervalSec = it.filter { c -> c.isDigit() })) },
                        label = "Interval (s)",
                        enabled = editable,
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Location & RTO Card
            SectionCard(title = "GPS Coordinates & RTO") {
                val selectedRto = RtoData.getByCode(cfg.rtoCode)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0F172A))
                        .border(1.dp, Color(0xFF334155), RoundedCornerShape(10.dp))
                        .clickable(enabled = editable) { showRtoPicker = true }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = Color(0xFF6EE7B7),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Gujarat / DD / DN RTO Preset",
                            color = Color(0xFF94A3B8),
                            fontSize = 10.sp
                        )
                        Text(
                            text = selectedRto?.displayLabel ?: cfg.rtoCode,
                            color = Color(0xFFF8FAFC),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = "Choose RTO",
                        tint = Color(0xFF94A3B8)
                    )
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DarkField(
                        value = cfg.latitude,
                        onValueChange = { onConfigChange(cfg.copy(latitude = it)) },
                        label = "Latitude",
                        enabled = editable,
                        keyboardType = KeyboardType.Decimal,
                        modifier = Modifier.weight(1f)
                    )
                    DarkField(
                        value = cfg.longitude,
                        onValueChange = { onConfigChange(cfg.copy(longitude = it)) },
                        label = "Longitude",
                        enabled = editable,
                        keyboardType = KeyboardType.Decimal,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DarkField(
                        value = linkInput,
                        onValueChange = {
                            linkInput = it
                            linkFeedback = null
                        },
                        label = "Maps / WhatsApp / geo: Link",
                        enabled = editable,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val coords = GeoLinkParser.extractCoordinates(linkInput)
                            if (coords != null) {
                                val (lat, lon) = coords
                                val nearest = RtoData.findNearestRto(lat, lon)
                                onConfigChange(
                                    cfg.copy(
                                        latitude = String.format(Locale.US, "%.6f", lat),
                                        longitude = String.format(Locale.US, "%.6f", lon),
                                        rtoCode = nearest.code
                                    )
                                )
                                linkFeedback = "Extracted $lat, $lon (${nearest.code})" to false
                                linkInput = ""
                            } else {
                                linkFeedback = "No coordinates found in link" to true
                            }
                        },
                        enabled = editable && linkInput.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF1D4ED8),
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Extract", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                linkFeedback?.let { (msg, isError) ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = msg,
                        color = if (isError) Color(0xFFF87171) else Color(0xFF34D399),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // Transmission, Auto-Stop Cap & Controls Card
            SectionCard(title = "Data Push Cap & Controls") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DarkField(
                        value = cfg.maxPackets,
                        onValueChange = {
                            onConfigChange(cfg.copy(maxPackets = it.filter { c -> c.isDigit() }.take(6)))
                        },
                        label = "Packet Cap",
                        enabled = editable,
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1.1f)
                    )
                    listOf("100", "250", "500", "1000").forEach { preset ->
                        val selected = cfg.maxPackets == preset
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (selected) Color(0xFF10B981).copy(alpha = 0.2f)
                                    else Color(0xFF1E293B)
                                )
                                .border(
                                    1.dp,
                                    if (selected) Color(0xFF10B981) else Color(0xFF334155),
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable(enabled = editable) {
                                    onConfigChange(cfg.copy(maxPackets = preset))
                                }
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = preset,
                                color = if (editable || selected) {
                                    if (selected) Color(0xFF6EE7B7) else Color(0xFFCBD5E1)
                                } else {
                                    Color(0xFF64748B)
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                if (snapshot.autoStoppedByCap && !isRunning) {
                    Text(
                        text = "Auto-stopped safely at ${snapshot.packetsSent}/${snapshot.maxPackets} packet cap.",
                        color = Color(0xFFFBBF24),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                } else if (cfg.batchMode) {
                    val targetCount = maxOf(1, parsedBatchPlates.size)
                    val totalCap = cfg.maxPackets.trim().toIntOrNull() ?: 0
                    val approxPerDevice = totalCap / targetCount
                    Text(
                        text = "Total cap across $targetCount vehicle(s) (~$approxPerDevice pkts/device). Auto-stops at cap.",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                } else {
                    Text(
                        text = "Stops automatically when packet cap is reached to prevent long-run crashes.",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                }

                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onStartStop,
                    enabled = !isResolvingBatch || isRunning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isRunning) Color(0xFFDC2626) else Color(0xFF10B981),
                        contentColor = if (isRunning) Color.White else Color(0xFF042F2E)
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = if (isRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isRunning) {
                            if (snapshot.activeDeviceCount > 1) {
                                "STOP BATCH (${snapshot.activeDeviceCount} dev • ${snapshot.packetsSent}/${snapshot.maxPackets})"
                            } else {
                                "STOP ${cfg.profile.label} PUSH (${snapshot.packetsSent}/${snapshot.maxPackets})"
                            }
                        } else if (cfg.batchMode) {
                            if (isResolvingBatch) "RESOLVING PORTAL IMEIs…"
                            else "START ${cfg.profile.label} BATCH PUSH (${parsedBatchPlates.size})"
                        } else {
                            "START ${cfg.profile.label} DATA PUSH"
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (cfg.profile == SimulatorProfile.VLTD) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onSos("EMR") },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF7F1D1D),
                                contentColor = Color(0xFFFECACA)
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("SOS ON (EMR)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { onSos("SEM") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = Color(0xFFFBBF24)
                            )
                        ) {
                            Text("SOS OFF (SEM)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("LGN" to "\$LGN", "HEL" to "\$HEL", "PVT" to "\$PVT").forEach { (cmd, label) ->
                            OutlinedButton(
                                onClick = { onSendSingle(cmd) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color(0xFF93C5FD)
                                ),
                                contentPadding = PaddingValues(vertical = 10.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                } else {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onSendSingle("PVT") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = Color(0xFF93C5FD)
                        )
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Send Single ${cfg.profile.label} Test Packet", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = onOpenLogs,
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(
                        text = "View TX Socket Logs (${snapshot.packetsSent}) ->",
                        color = Color(0xFF38BDF8),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    if (showRtoPicker) {
        RtoPickerDialog(
            selectedCode = cfg.rtoCode,
            onSelect = { item ->
                onConfigChange(
                    cfg.copy(
                        rtoCode = item.code,
                        latitude = String.format(Locale.US, "%.6f", item.lat),
                        longitude = String.format(Locale.US, "%.6f", item.lon)
                    )
                )
                showRtoPicker = false
            },
            onDismiss = { showRtoPicker = false }
        )
    }

    if (showImeiPicker) {
        ImeiPickerDialog(
            recentImeis = recentImeis,
            onSelect = { imei ->
                onConfigChange(cfg.copy(imei = imei))
                showImeiPicker = false
            },
            onDismiss = { showImeiPicker = false }
        )
    }

    if (showGatewayPicker) {
        GatewayPresetDialog(
            onSelect = { preset ->
                onConfigChange(
                    cfg.copy(
                        profile = preset.profile,
                        host = preset.host,
                        port = preset.port.toString(),
                        emergencyPort = preset.emergencyPort.toString(),
                        useHmac = preset.useHmac,
                        psdnUseNmp = preset.psdnUseNmp
                    )
                )
                showGatewayPicker = false
            },
            onDismiss = { showGatewayPicker = false }
        )
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF131A26))
            .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        Text(
            text = title.uppercase(Locale.US),
            color = Color(0xFF94A3B8),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp
        )
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun DarkField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 11.sp) },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color(0xFFF8FAFC),
            unfocusedTextColor = Color(0xFFE2E8F0),
            disabledTextColor = Color(0xFF94A3B8),
            focusedBorderColor = Color(0xFF10B981),
            unfocusedBorderColor = Color(0xFF334155),
            disabledBorderColor = Color(0xFF1E293B),
            focusedLabelColor = Color(0xFF6EE7B7),
            unfocusedLabelColor = Color(0xFF94A3B8),
            focusedContainerColor = Color(0xFF0F172A),
            unfocusedContainerColor = Color(0xFF0F172A),
            disabledContainerColor = Color(0xFF0D131F)
        ),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    )
}

@Composable
private fun RtoPickerDialog(
    selectedCode: String,
    onSelect: (RtoItem) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query) {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) RtoData.RTO_LIST
        else RtoData.RTO_LIST.filter {
            it.code.lowercase(Locale.US).contains(q) || it.name.lowercase(Locale.US).contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF131A26),
        titleContentColor = Color(0xFFF8FAFC),
        title = { Text("Select Gujarat / DD / DN RTO", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                DarkField(
                    value = query,
                    onValueChange = { query = it },
                    label = "Search RTO (e.g. GJ-16 or Surat)",
                    enabled = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                ) {
                    items(filtered, key = { it.code }) { item ->
                        val isSelected = item.code == selectedCode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) Color(0xFF10B981).copy(alpha = 0.16f) else Color.Transparent)
                                .clickable { onSelect(item) }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.displayLabel,
                                color = if (isSelected) Color(0xFF6EE7B7) else Color(0xFFE2E8F0),
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                        HorizontalDivider(color = Color(0xFF1E293B))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = Color(0xFF94A3B8))
            }
        }
    )
}

@Composable
private fun ImeiPickerDialog(
    recentImeis: List<String>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF131A26),
        titleContentColor = Color(0xFFF8FAFC),
        title = { Text("Pick IMEI from GPS Scanner", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            if (recentImeis.isEmpty()) {
                Text(
                    text = "No valid 15-digit IMEIs scanned in current session or saved history yet. Open GPS Scanner from the menu to scan a device label.",
                    color = Color(0xFF94A3B8),
                    fontSize = 13.sp
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(recentImeis, key = { it }) { imei ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF0F172A))
                                .border(1.dp, Color(0xFF334155), RoundedCornerShape(10.dp))
                                .clickable { onSelect(imei) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = imei,
                                color = Color(0xFF6EE7B7),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Use",
                                color = Color(0xFF93C5FD),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = Color(0xFF94A3B8))
            }
        }
    )
}

@Composable
private fun GatewayPresetDialog(
    onSelect: (GatewayPreset) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF131A26),
        titleContentColor = Color(0xFFF8FAFC),
        title = { Text("Select Offline Gateway Preset", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(GatewayPresets.ALL, key = { it.id }) { preset ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF0F172A))
                            .border(1.dp, Color(0xFF334155), RoundedCornerShape(10.dp))
                            .clickable { onSelect(preset) }
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = preset.label,
                            color = Color(0xFF6EE7B7),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = preset.subtitle,
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = Color(0xFF94A3B8))
            }
        }
    )
}
