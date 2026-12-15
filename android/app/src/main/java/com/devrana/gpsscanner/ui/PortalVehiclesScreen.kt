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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devrana.gpsscanner.domain.PortalFilterEngine
import com.devrana.gpsscanner.domain.PortalFilterState
import com.devrana.gpsscanner.domain.PortalOwnerMode
import com.devrana.gpsscanner.domain.PortalTransporterOption
import com.devrana.gpsscanner.domain.PortalVehicle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PortalVehiclesScreen(
    isLoggedIn: Boolean,
    username: String,
    companyName: String,
    isBusy: Boolean,
    statusMessage: String?,
    lastSyncMs: Long,
    vehicles: List<PortalVehicle>,
    clients: List<String>,
    transportersMap: Map<String, String>,
    filter: PortalFilterState,
    onFilterChange: (PortalFilterState) -> Unit,
    onOpenDrawer: () -> Unit,
    onSyncFleet: () -> Unit,
    onDirectLookup: (String) -> Unit,
    onSelectClient: (String) -> Unit,
    onSignOutOrPromptLogin: () -> Unit,
    onUseInSinglePush: (PortalVehicle) -> Unit,
    onAddToBatch: (PortalVehicle) -> Unit,
    modifier: Modifier = Modifier
) {
    val filtered = remember(vehicles, filter) {
        PortalFilterEngine.filter(vehicles, filter)
    }
    val clientOptions = remember(vehicles, clients) {
        PortalFilterEngine.distinctClients(vehicles, clients)
    }
    val ownerOptions = remember(vehicles, filter.client, filter.ownerMode, transportersMap) {
        PortalFilterEngine.ownerOptionsFor(vehicles, filter.client, filter.ownerMode, transportersMap)
    }

    var showClientPicker by remember { mutableStateOf(false) }
    var showOwnerPicker by remember { mutableStateOf(false) }

    val syncLabel = remember(lastSyncMs) {
        if (lastSyncMs > 0L) {
            "Synced " + SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date(lastSyncMs))
        } else {
            "Not synced yet"
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0B0F17))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF101622))
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onOpenDrawer,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = "Open navigation menu",
                    tint = Color(0xFFE2E8F0)
                )
            }
            Text(
                text = "Fleet Vehicles",
                color = Color(0xFFF8FAFC),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFF1E293B))
                    .border(1.dp, Color(0xFF334155), RoundedCornerShape(999.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "${filtered.size}/${vehicles.size}",
                    color = Color(0xFF6EE7B7),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.weight(1f))

            if (isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(20.dp),
                    strokeWidth = 2.dp,
                    color = Color(0xFF10B981)
                )
            } else {
                IconButton(onClick = onSyncFleet, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Sync fleet from portal",
                        tint = Color(0xFF6EE7B7)
                    )
                }
            }

            IconButton(onClick = onSignOutOrPromptLogin, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = if (isLoggedIn) Icons.AutoMirrored.Filled.Logout else Icons.AutoMirrored.Filled.Login,
                    contentDescription = if (isLoggedIn) "Clear portal session" else "Sign in to portal",
                    tint = if (isLoggedIn) Color(0xFFFBBF24) else Color(0xFF93C5FD)
                )
            }
        }

        // Session Banner (On-Demand Login)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (isLoggedIn) Color(0xFF0D2821) else Color(0xFF131A26))
                .border(1.dp, Color(0xFF1E293B))
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isLoggedIn) {
                        "Session active: $username${if (companyName.isNotBlank()) " ($companyName)" else ""}"
                    } else {
                        "Portal auth inactive (on-demand only)"
                    },
                    color = if (isLoggedIn) Color(0xFF6EE7B7) else Color(0xFFE2E8F0),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = statusMessage ?: syncLabel,
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onSyncFleet,
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF10B981),
                    contentColor = Color(0xFF042F2E)
                ),
                contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp),
                shape = RoundedCornerShape(9.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.CloudDownload,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = if (isLoggedIn) "Sync" else "Sign In & Sync",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Search & Cascading Filters Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF111827))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PortalTextField(
                    value = filter.query,
                    onValueChange = { onFilterChange(filter.copy(query = it)) },
                    label = "Search Vehicle No., IMEI, SIM",
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = { onDirectLookup(filter.query) },
                    enabled = !isBusy && filter.query.trim().length >= 4,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF38BDF8))
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Live", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            val ownerAllLabel = when (filter.ownerMode) {
                PortalOwnerMode.ALL -> "All Owners"
                PortalOwnerMode.TRANSPORTER -> "All Transporters"
                PortalOwnerMode.COMPANY -> "All Companies"
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterSelectorBox(
                    caption = "Client",
                    value = filter.client.ifBlank { "All Clients" },
                    onClick = { showClientPicker = true },
                    modifier = Modifier.weight(1f)
                )
                FilterSelectorBox(
                    caption = "Owner (${filter.ownerMode.label})",
                    value = filter.ownerValue.ifBlank { ownerAllLabel },
                    onClick = { showOwnerPicker = true },
                    modifier = Modifier.weight(1.15f)
                )
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(PortalOwnerMode.entries) { mode ->
                    val selected = filter.ownerMode == mode
                    FilterChipBox(
                        label = "By ${mode.label}",
                        selected = selected,
                        accent = Color(0xFF38BDF8),
                        onClick = {
                            onFilterChange(filter.copy(ownerMode = mode, ownerValue = ""))
                        }
                    )
                }
                items(PortalFilterEngine.STATUS_FILTERS) { st ->
                    val selected = filter.status.equals(st, ignoreCase = true)
                    FilterChipBox(
                        label = st,
                        selected = selected,
                        accent = Color(0xFF10B981),
                        onClick = { onFilterChange(filter.copy(status = st)) }
                    )
                }
                item {
                    FilterChipBox(
                        label = "Reset",
                        selected = false,
                        accent = Color(0xFFF87171),
                        onClick = { onFilterChange(PortalFilterState()) }
                    )
                }
            }
        }

        // Vehicle List
        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (vehicles.isEmpty()) {
                        "No cached vehicles yet.\nTap Sign In & Sync to load your fleet, or type a Vehicle No. (e.g. GJ16V4587) and tap Live."
                    } else {
                        "No vehicles match the active filters.\nTap Reset to clear Client / Transporter / Status filters."
                    },
                    color = Color(0xFF94A3B8),
                    fontSize = 13.sp
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.ouid.ifBlank { "${it.vehicleNo}_${it.imei}" } }) { vehicle ->
                    PortalVehicleCard(
                        vehicle = vehicle,
                        onUseInSinglePush = { onUseInSinglePush(vehicle) },
                        onAddToBatch = { onAddToBatch(vehicle) }
                    )
                }
            }
        }
    }

    if (showClientPicker) {
        SearchableListDialog(
            title = "Select Client",
            allOptionLabel = "All Clients",
            options = clientOptions.map { PortalTransporterOption(it, "") },
            selectedKey = filter.client,
            onSelect = { selected ->
                onFilterChange(filter.copy(client = selected, ownerValue = ""))
                onSelectClient(selected)
                showClientPicker = false
            },
            onDismiss = { showClientPicker = false }
        )
    }

    if (showOwnerPicker) {
        val ownerAllDialogLabel = when (filter.ownerMode) {
            PortalOwnerMode.ALL -> "All Owners"
            PortalOwnerMode.TRANSPORTER -> "All Transporters"
            PortalOwnerMode.COMPANY -> "All Companies"
        }
        SearchableListDialog(
            title = "Select ${filter.ownerMode.label}",
            allOptionLabel = ownerAllDialogLabel,
            options = ownerOptions,
            selectedKey = filter.ownerValue,
            onSelect = { selected ->
                onFilterChange(filter.copy(ownerValue = selected))
                showOwnerPicker = false
            },
            onDismiss = { showOwnerPicker = false }
        )
    }
}

@Composable
private fun PortalVehicleCard(
    vehicle: PortalVehicle,
    onUseInSinglePush: () -> Unit,
    onAddToBatch: () -> Unit
) {
    val stateColor = when (vehicle.effectiveState.uppercase(Locale.US)) {
        "RUNNING" -> Color(0xFF34D399)
        "IDLE", "OVERSPEED" -> Color(0xFFFBBF24)
        "STOPPED", "UNREACHABLE" -> Color(0xFFF87171)
        else -> Color(0xFF94A3B8)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF131A26))
            .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(12.dp))
            .padding(11.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = vehicle.vehicleNo.ifBlank { "(No Reg)" },
                color = Color(0xFFF8FAFC),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(stateColor.copy(alpha = 0.14f))
                    .border(1.dp, stateColor.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = vehicle.effectiveState,
                    color = stateColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        Text(
            text = "IMEI: ${vehicle.imei.ifBlank { "N/A" }}",
            color = Color(0xFF6EE7B7),
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold
        )
        if (vehicle.simNo.isNotBlank() || vehicle.deviceType.isNotBlank()) {
            Text(
                text = listOfNotNull(
                    vehicle.deviceType.takeIf { it.isNotBlank() },
                    vehicle.simNo.takeIf { it.isNotBlank() }?.let { "SIM: $it" },
                    vehicle.port.takeIf { it.isNotBlank() && it != "0" }?.let { ":$it" }
                ).joinToString(" • "),
                color = Color(0xFF94A3B8),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        val ownerLine = listOfNotNull(
            vehicle.clientUsername.takeIf { it.isNotBlank() }?.let { "Client: $it" },
            vehicle.ownerLabel.takeIf { it.isNotBlank() }
        ).joinToString(" | ")
        if (ownerLine.isNotBlank()) {
            Text(
                text = ownerLine,
                color = Color(0xFFCBD5E1),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (vehicle.lastUpdated.isNotBlank()) {
            Text(
                text = "Last: ${vehicle.lastUpdated}",
                color = Color(0xFF64748B),
                fontSize = 10.sp
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onAddToBatch,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(9.dp),
                contentPadding = PaddingValues(vertical = 7.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF93C5FD))
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add to Batch", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Button(
                onClick = onUseInSinglePush,
                enabled = vehicle.imei.isNotBlank(),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(9.dp),
                contentPadding = PaddingValues(vertical = 7.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF10B981),
                    contentColor = Color(0xFF042F2E)
                )
            ) {
                Icon(Icons.Default.Sensors, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Use in Push", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * Shared On-Demand Portal Login Dialog: never saves passwords or keeps a permanent background login.
 */
@Composable
fun PortalLoginDialog(
    initialBaseUrl: String,
    initialUsername: String,
    isSigningIn: Boolean,
    errorMessage: String?,
    onSubmit: (baseUrl: String, username: String, password: String) -> Unit,
    onDismiss: () -> Unit
) {
    var baseUrl by remember(initialBaseUrl) { mutableStateOf(initialBaseUrl) }
    var username by remember(initialUsername) { mutableStateOf(initialUsername) }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!isSigningIn) onDismiss() },
        containerColor = Color(0xFF131A26),
        titleContentColor = Color(0xFFF8FAFC),
        title = { Text("VandeTrack Portal Sign In", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Session token stays in memory only until app exit or sign out.",
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp
                )
                PortalTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = "Portal Base URL",
                    enabled = !isSigningIn,
                    modifier = Modifier.fillMaxWidth()
                )
                PortalTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = "User ID",
                    enabled = !isSigningIn,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password", fontSize = 11.sp) },
                    singleLine = true,
                    enabled = !isSigningIn,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle password",
                                tint = Color(0xFF94A3B8)
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color(0xFFF8FAFC),
                        unfocusedTextColor = Color(0xFFE2E8F0),
                        focusedBorderColor = Color(0xFF10B981),
                        unfocusedBorderColor = Color(0xFF334155),
                        focusedLabelColor = Color(0xFF6EE7B7),
                        unfocusedLabelColor = Color(0xFF94A3B8),
                        focusedContainerColor = Color(0xFF0F172A),
                        unfocusedContainerColor = Color(0xFF0F172A)
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        color = Color(0xFFF87171),
                        fontSize = 11.sp
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(baseUrl, username.trim(), password) },
                enabled = !isSigningIn && username.isNotBlank() && password.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF10B981),
                    contentColor = Color(0xFF042F2E)
                )
            ) {
                if (isSigningIn) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Color(0xFF042F2E)
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text("Sign In", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSigningIn) {
                Text("Cancel", color = Color(0xFF94A3B8))
            }
        }
    )
}

/**
 * Inline quick-picker modal opened from the Data Push IMEI row.
 */
@Composable
fun PortalVehiclePickerDialog(
    vehicles: List<PortalVehicle>,
    clients: List<String>,
    isBusy: Boolean,
    onSyncOrLogin: () -> Unit,
    onDirectLookup: (String) -> Unit,
    onSelectVehicle: (PortalVehicle) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedClient by remember { mutableStateOf("") }
    var selectedOwner by remember { mutableStateOf("") }

    val distinctClients = remember(vehicles, clients) {
        PortalFilterEngine.distinctClients(vehicles, clients)
    }
    val ownerOptions = remember(vehicles, selectedClient) {
        PortalFilterEngine.ownerOptionsFor(vehicles, selectedClient, PortalOwnerMode.ALL)
    }
    val matches = remember(vehicles, query, selectedClient, selectedOwner) {
        PortalFilterEngine.filter(
            vehicles,
            PortalFilterState(
                client = selectedClient,
                ownerMode = PortalOwnerMode.ALL,
                ownerValue = selectedOwner,
                status = "ALL",
                query = query
            )
        ).take(80)
    }

    var pickClientOpen by remember { mutableStateOf(false) }
    var pickOwnerOpen by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF131A26),
        titleContentColor = Color(0xFFF8FAFC),
        title = { Text("Pick Vehicle from VandeTrack", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PortalTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = "Vehicle No. / IMEI",
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = { onDirectLookup(query) },
                        enabled = !isBusy && query.trim().length >= 4,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF38BDF8))
                    ) {
                        Text("Live", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterSelectorBox(
                        caption = "Client",
                        value = selectedClient.ifBlank { "All" },
                        onClick = { pickClientOpen = true },
                        modifier = Modifier.weight(1f)
                    )
                    FilterSelectorBox(
                        caption = "Transporter",
                        value = selectedOwner.ifBlank { "All" },
                        onClick = { pickOwnerOpen = true },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (vehicles.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Fleet not synced yet. Tap Sync Fleet or enter an exact plate above and tap Live.",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp
                        )
                        Button(
                            onClick = onSyncOrLogin,
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF10B981),
                                contentColor = Color(0xFF042F2E)
                            )
                        ) {
                            Text(if (isBusy) "Syncing…" else "Sign In & Sync Fleet", fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(matches, key = { it.ouid.ifBlank { "${it.vehicleNo}_${it.imei}" } }) { v ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF0F172A))
                                    .border(1.dp, Color(0xFF334155), RoundedCornerShape(10.dp))
                                    .clickable { onSelectVehicle(v) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = v.vehicleNo,
                                        color = Color(0xFFF8FAFC),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = v.effectiveState,
                                        color = Color(0xFF93C5FD),
                                        fontSize = 10.sp
                                    )
                                }
                                Text(
                                    text = v.imei,
                                    color = Color(0xFF6EE7B7),
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                                val owner = v.ownerLabel.ifBlank { v.clientUsername }
                                if (owner.isNotBlank()) {
                                    Text(
                                        text = owner,
                                        color = Color(0xFF94A3B8),
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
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

    if (pickClientOpen) {
        SearchableListDialog(
            title = "Filter by Client",
            allOptionLabel = "All Clients",
            options = distinctClients.map { PortalTransporterOption(it, "") },
            selectedKey = selectedClient,
            onSelect = {
                selectedClient = it
                selectedOwner = ""
                pickClientOpen = false
            },
            onDismiss = { pickClientOpen = false }
        )
    }

    if (pickOwnerOpen) {
        SearchableListDialog(
            title = "Filter by Transporter",
            allOptionLabel = "All Transporters",
            options = ownerOptions,
            selectedKey = selectedOwner,
            onSelect = {
                selectedOwner = it
                pickOwnerOpen = false
            },
            onDismiss = { pickOwnerOpen = false }
        )
    }
}

@Composable
private fun PortalTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 11.sp) },
        singleLine = true,
        enabled = enabled,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color(0xFFF8FAFC),
            unfocusedTextColor = Color(0xFFE2E8F0),
            disabledTextColor = Color(0xFF94A3B8),
            focusedBorderColor = Color(0xFF10B981),
            unfocusedBorderColor = Color(0xFF334155),
            focusedLabelColor = Color(0xFF6EE7B7),
            unfocusedLabelColor = Color(0xFF94A3B8),
            focusedContainerColor = Color(0xFF0F172A),
            unfocusedContainerColor = Color(0xFF0F172A)
        ),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    )
}

@Composable
private fun FilterSelectorBox(
    caption: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0F172A))
            .border(1.dp, Color(0xFF334155), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = caption, color = Color(0xFF94A3B8), fontSize = 10.sp)
            Text(
                text = value,
                color = Color(0xFFF8FAFC),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Default.ArrowDropDown,
            contentDescription = null,
            tint = Color(0xFF94A3B8),
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun FilterChipBox(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) accent.copy(alpha = 0.18f) else Color(0xFF1E293B))
            .border(1.dp, if (selected) accent else Color(0xFF334155), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            color = if (selected) accent else Color(0xFFCBD5E1),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun SearchableListDialog(
    title: String,
    allOptionLabel: String,
    options: List<PortalTransporterOption>,
    selectedKey: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var q by remember { mutableStateOf("") }
    val filtered = remember(q, options) {
        val needle = q.trim().lowercase(Locale.US)
        if (needle.isEmpty()) options
        else options.filter {
            it.key.lowercase(Locale.US).contains(needle) ||
                it.displayName.lowercase(Locale.US).contains(needle)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF131A26),
        titleContentColor = Color(0xFFF8FAFC),
        title = { Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                PortalTextField(
                    value = q,
                    onValueChange = { q = it },
                    label = "Filter list…",
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                ) {
                    item {
                        val isAll = selectedKey.isBlank()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isAll) Color(0xFF10B981).copy(alpha = 0.16f) else Color.Transparent)
                                .clickable { onSelect("") }
                                .padding(horizontal = 10.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = allOptionLabel,
                                color = if (isAll) Color(0xFF6EE7B7) else Color(0xFFF8FAFC),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        HorizontalDivider(color = Color(0xFF1E293B))
                    }
                    items(filtered, key = { it.key }) { item ->
                        val isSel = item.key.equals(selectedKey, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSel) Color(0xFF10B981).copy(alpha = 0.16f) else Color.Transparent)
                                .clickable { onSelect(item.key) }
                                .padding(horizontal = 10.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = item.label,
                                color = if (isSel) Color(0xFF6EE7B7) else Color(0xFFE2E8F0),
                                fontSize = 13.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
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
