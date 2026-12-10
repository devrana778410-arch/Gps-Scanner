package com.devrana.gpsscanner.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Size
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.devrana.gpsscanner.camera.BarcodeAnalyzer
import com.devrana.gpsscanner.camera.FeedbackController
import com.devrana.gpsscanner.domain.FeedbackKind
import com.devrana.gpsscanner.domain.ScanSessionEngine
import java.io.File
import java.util.concurrent.Executors

@Composable
fun ScannerScreen(
    engine: ScanSessionEngine,
    isCameraActive: Boolean,
    onOpenDrawer: () -> Unit,
    onOpenHistory: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onSendImeiToSimulator: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val feedbackController = remember { FeedbackController(context.applicationContext) }
    val uiState by engine.state.collectAsStateWithLifecycle()

    DisposableEffect(Unit) {
        onDispose {
            feedbackController.release()
        }
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var showClearConfirm by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }

    LaunchedEffect(isCameraActive) {
        if (!isCameraActive) {
            camera = null
        }
    }

    LaunchedEffect(camera, uiState.torchEnabled) {
        try {
            camera?.cameraControl?.enableTorch(uiState.torchEnabled)
        } catch (_: Exception) {
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0B0F17))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Status Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF101622))
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onOpenDrawer,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = "Open navigation menu",
                    tint = Color(0xFFE2E8F0)
                )
            }
            Text(
                text = "GPS Scanner",
                color = Color(0xFFF8FAFC),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFF1E293B))
                    .border(1.dp, Color(0xFF334155), RoundedCornerShape(999.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "${uiState.records.size}",
                    color = Color(0xFF6EE7B7),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.weight(1f))

            IconButton(
                onClick = onOpenHistory,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = "Scan history",
                    tint = if (uiState.history.isNotEmpty()) Color(0xFF6EE7B7) else Color(0xFF94A3B8)
                )
            }

            IconButton(
                onClick = { engine.toggleTorch() },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = if (uiState.torchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                    contentDescription = "Toggle flashlight",
                    tint = if (uiState.torchEnabled) Color(0xFFFCD34D) else Color(0xFF94A3B8)
                )
            }

            IconButton(
                onClick = { engine.togglePaused() },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = if (uiState.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                    contentDescription = if (uiState.isPaused) "Resume camera" else "Pause camera",
                    tint = if (uiState.isPaused) Color(0xFFF59E0B) else Color(0xFFCBD5E1)
                )
            }

            IconButton(
                onClick = {
                    if (uiState.records.isNotEmpty()) showClearConfirm = true
                },
                enabled = uiState.records.isNotEmpty(),
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteSweep,
                    contentDescription = "Clear batch",
                    tint = if (uiState.records.isNotEmpty()) Color(0xFFFCA5A5) else Color(0xFF475569)
                )
            }

            Box {
                IconButton(
                    onClick = { showMoreMenu = true },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "More options",
                        tint = Color(0xFF94A3B8)
                    )
                }
                DropdownMenu(
                    expanded = showMoreMenu,
                    onDismissRequest = { showMoreMenu = false },
                    modifier = Modifier.background(Color(0xFF131A26))
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (uiState.soundEnabled) "Beep Sound: ON" else "Beep Sound: OFF",
                                color = Color(0xFFF1F5F9)
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (uiState.soundEnabled) {
                                    Icons.AutoMirrored.Filled.VolumeUp
                                } else {
                                    Icons.AutoMirrored.Filled.VolumeOff
                                },
                                contentDescription = null,
                                tint = Color(0xFFCBD5E1)
                            )
                        },
                        onClick = {
                            engine.toggleSound()
                            showMoreMenu = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Check for Updates", color = Color(0xFFF1F5F9)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.SystemUpdate,
                                contentDescription = null,
                                tint = Color(0xFF94A3B8)
                            )
                        },
                        onClick = {
                            showMoreMenu = false
                            onCheckForUpdates()
                        }
                    )
                }
            }
        }

        // Camera Viewfinder (~45% height)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.45f)
                .clipToBounds()
                .background(Color.Black)
        ) {
            if (hasCameraPermission && isCameraActive) {
                CameraPreviewBox(
                    lifecycleOwner = lifecycleOwner,
                    onCameraBound = { cam -> camera = cam },
                    onFrame = { detected, aspect ->
                        val feedback = engine.onFrame(detected, aspect)
                        if (feedback == FeedbackKind.COMMITTED || feedback == FeedbackKind.BUFFERED) {
                            feedbackController.trigger(feedback, engine.state.value.soundEnabled)
                        }
                    }
                )

                CameraOverlay(
                    overlays = uiState.overlays,
                    sourceAspectRatio = uiState.sourceAspectRatio
                )

                if (uiState.isPaused) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0x88000000)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "⏸ PAUSED — Tap ▶ to resume",
                            color = Color(0xFFFCD34D),
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Camera access is required to scan device barcodes & QR codes.",
                        color = Color(0xFFCBD5E1),
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF10B981),
                            contentColor = Color(0xFF042217)
                        )
                    ) {
                        Text("Grant Camera Permission", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Floating status feedback pill
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (uiState.statusIsWarning) Color(0xDD451A03) else Color(0xCC0F172A)
                    )
                    .border(
                        width = 1.dp,
                        color = if (uiState.statusIsWarning) Color(0xFFF59E0B) else Color(0xFF334155),
                        shape = RoundedCornerShape(999.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Text(
                    text = uiState.statusMessage,
                    color = if (uiState.statusIsWarning) Color(0xFFFDE68A) else Color(0xFFE2E8F0),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Mode Strip + Conditional Buffer Card
        ModeSelectorBar(
            activeMode = uiState.mode,
            buffer = uiState.buffer,
            onSelectMode = { engine.setMode(it) },
            onDiscardBuffer = { engine.discardBuffer(it) }
        )

        // Scrollable Records List + Sticky Action Footer (~43% height)
        RecordsSheet(
            records = uiState.records,
            activeMode = uiState.mode,
            twoStepEnabled = uiState.twoStepEnabled,
            lastCommittedId = uiState.lastCommittedId,
            onToggleTwoStep = { engine.setTwoStep(it) },
            onUndo = { engine.undoLast() },
            onDeleteRow = { engine.deleteRecord(it) },
            onCopySingleRow = { row ->
                copyToClipboard(context, row.tsvLine, "Copied row: ${row.displayLine}")
            },
            onCopyAll = {
                val tsv = engine.exportTsv()
                if (tsv.isNotEmpty()) {
                    val archived = engine.archiveCurrentSession("Copied & archived")
                    val count = archived?.count ?: uiState.records.size
                    copyToClipboard(context, tsv, "Copied $count row(s) & saved to History!")
                }
            },
            onShare = {
                val tsv = engine.exportTsv()
                if (tsv.isNotEmpty()) {
                    shareTsv(context, tsv)
                    engine.archiveCurrentSession("Shared & archived")
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.43f),
            onSimulateImei = onSendImeiToSimulator
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = Color(0xFF131A26),
            titleContentColor = Color(0xFFF1F5F9),
            textContentColor = Color(0xFFCBD5E1),
            title = { Text("Finish Current Batch?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Save all ${uiState.records.size} scanned row(s) into History and start fresh at 0, or discard permanently.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        engine.archiveCurrentSession("Saved to History")
                        showClearConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF10B981),
                        contentColor = Color(0xFF042217)
                    )
                ) {
                    Text("Save & New", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            engine.clearSession()
                            showClearConfirm = false
                        }
                    ) {
                        Text("Discard", color = Color(0xFFFCA5A5))
                    }
                    TextButton(onClick = { showClearConfirm = false }) {
                        Text("Cancel", color = Color(0xFF94A3B8))
                    }
                }
            }
        )
    }
}

@Composable
private fun CameraPreviewBox(
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    onCameraBound: (Camera) -> Unit,
    onFrame: (List<com.devrana.gpsscanner.domain.DetectedBarcode>, Float) -> Unit
) {
    val context = LocalContext.current
    val previewView = remember {
        PreviewView(context).apply {
            // COMPATIBLE (TextureView) composes cleanly inside Jetpack Compose layouts
            // without SurfaceView Z-ordering overlap over the Top Bar.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    DisposableEffect(lifecycleOwner) {
        val executor = Executors.newSingleThreadExecutor()
        val analyzer = BarcodeAnalyzer { barcodes, aspect ->
            onFrame(barcodes, aspect)
        }
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val mainExecutor = ContextCompat.getMainExecutor(context)

        providerFuture.addListener({
            val cameraProvider = providerFuture.get()
            val preview = Preview.Builder()
                .build()
                .also { it.surfaceProvider = previewView.surfaceProvider }

            // Higher resolution analysis ensures dense 20-digit Code128 ICCID barcodes
            // remain crisp even when fitting all 3 barcodes in a single frame.
            val resolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(1280, 960),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build()

            val imageAnalysis = ImageAnalysis.Builder()
                .setResolutionSelector(resolutionSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(executor, analyzer) }

            try {
                cameraProvider.unbindAll()
                val cam = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageAnalysis
                )
                boundCamera = cam
                onCameraBound(cam)
            } catch (_: Exception) {
            }
        }, mainExecutor)

        previewView.setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                val cam = boundCamera ?: return@setOnTouchListener false
                val point = previewView.meteringPointFactory.createPoint(event.x, event.y)
                val action = FocusMeteringAction.Builder(point).build()
                cam.cameraControl.startFocusAndMetering(action)
                v.performClick()
            }
            true
        }

        onDispose {
            try {
                ProcessCameraProvider.getInstance(context).get().unbindAll()
            } catch (_: Exception) {
            }
            analyzer.close()
            executor.shutdown()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, _, zoom, _ ->
                    val cam = boundCamera ?: return@detectTransformGestures
                    val zoomState = cam.cameraInfo.zoomState.value ?: return@detectTransformGestures
                    val nextZoom = (zoomState.zoomRatio * zoom).coerceIn(
                        zoomState.minZoomRatio,
                        zoomState.maxZoomRatio
                    )
                    cam.cameraControl.setZoomRatio(nextZoom)
                }
            }
    )
}

internal fun copyToClipboard(
    context: Context,
    text: String,
    toastMsg: String,
    label: String = "GPS Scanner TSV"
) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
}

internal fun shareTsv(context: Context, tsv: String) {
    val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
    val outFile = File(exportDir, "gps_scans_${System.currentTimeMillis()}.tsv")
    outFile.writeText(tsv, Charsets.UTF_8)

    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/tab-separated-values"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, tsv)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share GPS Scans"))
}
