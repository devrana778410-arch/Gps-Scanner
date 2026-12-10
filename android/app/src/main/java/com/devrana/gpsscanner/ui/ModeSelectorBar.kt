package com.devrana.gpsscanner.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devrana.gpsscanner.domain.BufferState
import com.devrana.gpsscanner.domain.ScanMode

@Composable
fun ModeSelectorBar(
    activeMode: ScanMode,
    buffer: BufferState,
    onSelectMode: (ScanMode) -> Unit,
    onDiscardBuffer: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF101622))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ScanMode.entries.forEach { mode ->
                val selected = mode == activeMode
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) Color(0xFF10B981) else Color(0xFF1B2434))
                        .border(
                            width = 1.dp,
                            color = if (selected) Color(0xFF34D399) else Color(0xFF2B374D),
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelectMode(mode) }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = mode.label,
                        color = if (selected) Color(0xFF062319) else Color(0xFFE2E8F0),
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        AnimatedVisibility(visible = !buffer.isEmpty) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x22F59E0B))
                    .border(1.dp, Color(0xFFF59E0B), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "🟡 BUFFER (2-Step waiting)",
                        color = Color(0xFFFCD34D),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(
                        onClick = { onDiscardBuffer(null) },
                        colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFFCA5A5)),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text("Discard All", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (activeMode == ScanMode.ALL_THREE) {
                    BufferFieldRow("UID", buffer.uid) { onDiscardBuffer("uid") }
                }
                BufferFieldRow("IMEI", buffer.imei) { onDiscardBuffer("imei") }
                BufferFieldRow("ICCID", buffer.iccid) { onDiscardBuffer("iccid") }
            }
        }
    }
}

@Composable
private fun BufferFieldRow(
    label: String,
    value: String?,
    onClear: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = Color(0xFF94A3B8),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(44.dp)
        )
        Text(
            text = value ?: "—",
            color = if (value != null) Color(0xFFF8FAFC) else Color(0xFF64748B),
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        if (value != null) {
            IconButton(
                onClick = onClear,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Clear $label",
                    tint = Color(0xFFFCA5A5),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
