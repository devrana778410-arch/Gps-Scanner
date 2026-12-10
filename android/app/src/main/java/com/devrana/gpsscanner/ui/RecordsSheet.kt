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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devrana.gpsscanner.domain.ScanMode
import com.devrana.gpsscanner.domain.ScanParser
import com.devrana.gpsscanner.domain.ScanRecord

@Composable
fun RecordsSheet(
    records: List<ScanRecord>,
    activeMode: ScanMode,
    twoStepEnabled: Boolean,
    lastCommittedId: Long?,
    onToggleTwoStep: (Boolean) -> Unit,
    onUndo: () -> Unit,
    onDeleteRow: (Long) -> Unit,
    onCopySingleRow: (ScanRecord) -> Unit,
    onCopyAll: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
    onSimulateImei: ((String) -> Unit)? = null
) {
    val listState = rememberLazyListState()

    LaunchedEffect(records.size) {
        if (records.isNotEmpty()) {
            listState.animateScrollToItem(records.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0B0F17))
    ) {
        // Sub-header with batch count + 2-Step toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0D131E))
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Captured (${records.size}) • ${activeMode.shortHint}",
                color = Color(0xFF94A3B8),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )

            if (activeMode == ScanMode.PAIR || activeMode == ScanMode.ALL_THREE) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onToggleTwoStep(!twoStepEnabled) }
                        .padding(start = 6.dp)
                ) {
                    Text(
                        text = if (twoStepEnabled) "2-Step ON" else "2-Step OFF",
                        color = if (twoStepEnabled) Color(0xFFFCD34D) else Color(0xFF64748B),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Switch(
                        checked = twoStepEnabled,
                        onCheckedChange = onToggleTwoStep,
                        modifier = Modifier
                            .scale(0.78f)
                            .height(26.dp),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFF111827),
                            checkedTrackColor = Color(0xFFF59E0B),
                            uncheckedThumbColor = Color(0xFF94A3B8),
                            uncheckedTrackColor = Color(0xFF1E293B)
                        )
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (records.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No barcodes logged yet.\nAim camera at a Traxsmart QR or GPS Bull sticker.",
                        color = Color(0xFF64748B),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 19.sp
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(records, key = { _, item -> item.id }) { idx, record ->
                        val isLatest = record.id == lastCommittedId || idx == records.lastIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isLatest) Color(0x1810B981) else Color(0xFF131A26)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isLatest) Color(0x6610B981) else Color(0xFF232E42),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { onCopySingleRow(record) }
                                .padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "#${idx + 1}",
                                color = Color(0xFF94A3B8),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.width(34.dp)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                val labels = columnLabelsFor(record.columns.size, activeMode)
                                record.columns.forEachIndexed { colIdx, colVal ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        val colTag = labels.getOrNull(colIdx)
                                        if (colTag != null) {
                                            Text(
                                                text = colTag,
                                                color = Color(0xFF64748B),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.width(42.dp)
                                            )
                                        }
                                        Text(
                                            text = colVal,
                                            color = Color(0xFFF1F5F9),
                                            fontSize = 13.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                            val rowImei = ScanParser.extractImeiFromRecord(record)
                            if (rowImei != null && onSimulateImei != null) {
                                IconButton(
                                    onClick = { onSimulateImei(rowImei) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Sensors,
                                        contentDescription = "Simulate IMEI in AIS-140",
                                        tint = Color(0xFF38BDF8),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onDeleteRow(record.id) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Delete row",
                                    tint = Color(0xFF64748B),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Sticky thumb-friendly footer
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF101622))
                .border(1.dp, Color(0xFF1E293B))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onUndo,
                enabled = records.isNotEmpty(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(48.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = Color(0xFFFDE68A),
                    disabledContentColor = Color(0xFF475569)
                )
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Undo,
                    contentDescription = "Undo",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("Undo", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }

            Button(
                onClick = onCopyAll,
                enabled = records.isNotEmpty(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF10B981),
                    contentColor = Color(0xFF042217),
                    disabledContainerColor = Color(0xFF1E293B),
                    disabledContentColor = Color(0xFF475569)
                )
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Copy TSV",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (records.isEmpty()) "Copy TSV" else "Copy TSV (${records.size})",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }

            OutlinedButton(
                onClick = onShare,
                enabled = records.isNotEmpty(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(48.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = Color(0xFFCBD5E1),
                    disabledContentColor = Color(0xFF475569)
                )
            ) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = "Share TSV",
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

private fun columnLabelsFor(colCount: Int, activeMode: ScanMode): List<String?> {
    return when (colCount) {
        3 -> listOf("UID", "IMEI", "ICCID")
        2 -> listOf("IMEI", "ICCID")
        1 -> when (activeMode) {
            ScanMode.IMEI_ONLY -> listOf("IMEI")
            ScanMode.ICCID_ONLY -> listOf("ICCID")
            ScanMode.UID_ONLY -> listOf("UID")
            else -> listOf(null)
        }
        else -> emptyList()
    }
}
