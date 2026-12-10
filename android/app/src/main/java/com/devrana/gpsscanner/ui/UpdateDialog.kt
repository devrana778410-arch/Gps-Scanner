package com.devrana.gpsscanner.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devrana.gpsscanner.BuildConfig
import com.devrana.gpsscanner.data.ReleaseInfo

sealed interface UpdateDialogState {
    data object Hidden : UpdateDialogState
    data object Checking : UpdateDialogState
    data class Available(val release: ReleaseInfo) : UpdateDialogState
    data class UpToDate(val currentTag: String) : UpdateDialogState
    data class Downloading(val progress: Float, val tagName: String) : UpdateDialogState
    data class Error(val message: String) : UpdateDialogState
}

@Composable
fun UpdateDialog(
    state: UpdateDialogState,
    onInstall: (ReleaseInfo) -> Unit,
    onDismiss: () -> Unit
) {
    when (state) {
        UpdateDialogState.Hidden -> Unit
        UpdateDialogState.Checking -> AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = Color(0xFF131A26),
            titleContentColor = Color(0xFFF1F5F9),
            textContentColor = Color(0xFF94A3B8),
            title = { Text("Checking for Updates…", fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    Text("Current version: v${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE})")
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = Color(0xFF10B981)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        )
        is UpdateDialogState.UpToDate -> AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = Color(0xFF131A26),
            titleContentColor = Color(0xFFF1F5F9),
            textContentColor = Color(0xFFCBD5E1),
            title = { Text("Up to Date", fontWeight = FontWeight.Bold) },
            text = {
                Text("You're running the latest build (${state.currentTag}, local v${BuildConfig.VERSION_NAME}).")
            },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text("OK", color = Color(0xFF10B981)) }
            }
        )
        is UpdateDialogState.Available -> AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = Color(0xFF131A26),
            titleContentColor = Color(0xFFF1F5F9),
            textContentColor = Color(0xFFCBD5E1),
            title = { Text("Update Available: ${state.release.tagName}", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(
                        text = state.release.releaseNotes.take(400),
                        fontSize = 13.sp,
                        color = Color(0xFF94A3B8)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { onInstall(state.release) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF10B981),
                        contentColor = Color(0xFF042217)
                    )
                ) {
                    Text("Download & Install", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("Later", color = Color(0xFF94A3B8)) }
            }
        )
        is UpdateDialogState.Downloading -> AlertDialog(
            onDismissRequest = {},
            containerColor = Color(0xFF131A26),
            titleContentColor = Color(0xFFF1F5F9),
            textContentColor = Color(0xFFCBD5E1),
            title = { Text("Downloading ${state.tagName}…", fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = Color(0xFF10B981)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("${(state.progress * 100).toInt()}%", fontSize = 12.sp)
                }
            },
            confirmButton = {}
        )
        is UpdateDialogState.Error -> AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = Color(0xFF131A26),
            titleContentColor = Color(0xFFFCA5A5),
            textContentColor = Color(0xFFCBD5E1),
            title = { Text("Update Check Failed", fontWeight = FontWeight.Bold) },
            text = { Text(state.message, fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        )
    }
}
