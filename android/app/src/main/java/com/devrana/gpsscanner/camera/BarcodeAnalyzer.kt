package com.devrana.gpsscanner.camera

import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.devrana.gpsscanner.domain.DetectedBarcode
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.atomic.AtomicBoolean

/**
 * CameraX ImageAnalysis.Analyzer backed by Bundled Google ML Kit Barcode Scanning.
 * Converts bounding boxes into upright normalized [0f, 1f] coordinates alongside frame aspect ratio.
 */
class BarcodeAnalyzer(
    private val onFrameDetected: (barcodes: List<DetectedBarcode>, uprightAspectRatio: Float) -> Unit
) : ImageAnalysis.Analyzer {

    private val options = BarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
        .build()

    private val scanner = BarcodeScanning.getClient(options)
    private val isBusy = AtomicBoolean(false)

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null || !isBusy.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }

        val rotation = imageProxy.imageInfo.rotationDegrees
        val uprightW = if (rotation == 90 || rotation == 270) imageProxy.height else imageProxy.width
        val uprightH = if (rotation == 90 || rotation == 270) imageProxy.width else imageProxy.height
        val aspect = if (uprightH > 0) uprightW.toFloat() / uprightH.toFloat() else 0.75f

        val inputImage = InputImage.fromMediaImage(mediaImage, rotation)
        scanner.process(inputImage)
            .addOnSuccessListener { barcodes ->
                val detected = barcodes.mapNotNull { bc ->
                    val raw = bc.rawValue ?: return@mapNotNull null
                    val box = bc.boundingBox ?: return@mapNotNull null
                    DetectedBarcode(
                        rawText = raw,
                        left = (box.left.toFloat() / uprightW).coerceIn(0f, 1f),
                        top = (box.top.toFloat() / uprightH).coerceIn(0f, 1f),
                        right = (box.right.toFloat() / uprightW).coerceIn(0f, 1f),
                        bottom = (box.bottom.toFloat() / uprightH).coerceIn(0f, 1f)
                    )
                }
                onFrameDetected(detected, aspect)
            }
            .addOnCompleteListener {
                isBusy.set(false)
                imageProxy.close()
            }
    }

    fun close() {
        try {
            scanner.close()
        } catch (_: Exception) {
        }
    }
}
