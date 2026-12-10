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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devrana.gpsscanner.simulator.SimulatorSnapshot
import com.devrana.gpsscanner.simulator.SimulatorStatus
import com.devrana.gpsscanner.simulator.TxLogEntry
import com.devrana.gpsscanner.simulator.TxLogLevel

@Composable
fun TxLogsScreen(
    logs: List<TxLogEntry>,
    snapshot: SimulatorSnapshot,
    onOpenDrawer: () -> Unit,
    onGoToSimulator: () -> Unit,
    onCopyLogs: () -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()

    LaunchedEffect(logs.lastOrNull()?.id) {
        if (logs.isNotEmpty()) {
            listState.scrollToItem(logs.lastIndex)
        }
    }

    val statusColor = simulatorStatusColor(snapshot.status)
    val txLabel = if (snapshot.maxPackets > 0) {
        "${snapshot.packetsSent}/${snapshot.maxPackets}"
    } else {
        "${snapshot.packetsSent}"
    }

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
                text = "TX Socket Logs",
                color = Color(0xFFF8FAFC),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Spacer(Modifier.width(8.dp))
            Spacer(Modifier.weight(1f))

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(statusColor.copy(alpha = 0.14f))
                    .border(1.dp, statusColor.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                    .clickable(onClick = onGoToSimulator)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "${snapshot.status.label} • $txLabel",
                    color = statusColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }

            IconButton(
                onClick = onCopyLogs,
                enabled = logs.isNotEmpty(),
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Copy TX logs",
                    tint = if (logs.isNotEmpty()) Color(0xFF93C5FD) else Color(0xFF475569)
                )
            }
            IconButton(
                onClick = onClearLogs,
                enabled = logs.isNotEmpty(),
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteSweep,
                    contentDescription = "Clear TX logs",
                    tint = if (logs.isNotEmpty()) Color(0xFFFCA5A5) else Color(0xFF475569)
                )
            }
        }

        // Active Profile Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF131A26))
                .border(1.dp, Color(0xFF1E293B))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Profile: ${snapshot.activeProfile.label} • ${logs.size} entry(s)",
                    color = Color(0xFFE2E8F0),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = snapshot.activeProfile.banner,
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onGoToSimulator,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF1E293B),
                    contentColor = Color(0xFF6EE7B7)
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Sensors,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Data Push", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (logs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Terminal,
                        contentDescription = null,
                        tint = Color(0xFF475569),
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = "No TCP Socket Activity Yet",
                        color = Color(0xFFE2E8F0),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Start AIS-140 Data Push or tap a manual packet button (\$LGN, \$HEL, \$PVT) to inspect raw frames and socket acknowledgements.",
                        color = Color(0xFF94A3B8),
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = onGoToSimulator,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF10B981),
                            contentColor = Color(0xFF042F2E)
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Open Data Push", fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(logs, key = { it.id }) { entry ->
                    TxLogRow(entry = entry)
                }
            }
        }
    }
}

@Composable
private fun TxLogRow(entry: TxLogEntry) {
    val accent = when (entry.level) {
        TxLogLevel.TX -> Color(0xFF38BDF8)
        TxLogLevel.SUCCESS -> Color(0xFF34D399)
        TxLogLevel.ERROR -> Color(0xFFF87171)
        TxLogLevel.WARNING -> Color(0xFFFBBF24)
        TxLogLevel.INFO -> Color(0xFF94A3B8)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF111827))
            .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = entry.timeLabel,
            color = Color(0xFF64748B),
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = entry.level.name,
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = entry.message,
            color = if (entry.level == TxLogLevel.ERROR) Color(0xFFFECACA) else Color(0xFFE2E8F0),
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f)
        )
    }
}

fun simulatorStatusColor(status: SimulatorStatus): Color = when (status) {
    SimulatorStatus.STOPPED -> Color(0xFF94A3B8)
    SimulatorStatus.CONNECTING -> Color(0xFFFBBF24)
    SimulatorStatus.CONNECTED -> Color(0xFF34D399)
    SimulatorStatus.SENDING -> Color(0xFF38BDF8)
    SimulatorStatus.ERROR -> Color(0xFFF87171)
}
