package com.devrana.gpsscanner.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devrana.gpsscanner.domain.OverlayBox
import com.devrana.gpsscanner.domain.OverlayStatus

@Composable
fun CameraOverlay(
    overlays: List<OverlayBox>,
    sourceAspectRatio: Float,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()

    Canvas(modifier = modifier.fillMaxSize()) {
        if (overlays.isEmpty() || size.width <= 0f || size.height <= 0f) return@Canvas

        // PreviewView uses FILL_CENTER (center-crop) by default
        val viewAspect = size.width / size.height
        val safeSrcAspect = if (sourceAspectRatio > 0.1f) sourceAspectRatio else 0.75f
        val contentWidth: Float
        val contentHeight: Float
        if (safeSrcAspect > viewAspect) {
            contentHeight = size.height
            contentWidth = size.height * safeSrcAspect
        } else {
            contentWidth = size.width
            contentHeight = size.width / safeSrcAspect
        }
        val offsetX = (size.width - contentWidth) / 2f
        val offsetY = (size.height - contentHeight) / 2f

        val dashedEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
        val strokePx = 3.dp.toPx()
        val cornerPx = 8.dp.toPx()

        for (box in overlays) {
            val left = box.left * contentWidth + offsetX
            val top = box.top * contentHeight + offsetY
            val right = box.right * contentWidth + offsetX
            val bottom = box.bottom * contentHeight + offsetY
            val boxW = (right - left).coerceAtLeast(24f)
            val boxH = (bottom - top).coerceAtLeast(24f)

            val color = when (box.status) {
                OverlayStatus.MATCHED -> Color(0xFF10B981)
                OverlayStatus.BUFFERED -> Color(0xFFF59E0B)
                OverlayStatus.ALREADY_SCANNED -> Color(0xFF06B6D4)
                OverlayStatus.IGNORED -> Color(0xFF94A3B8)
            }

            drawRoundRect(
                color = color.copy(alpha = if (box.status == OverlayStatus.IGNORED) 0.08f else 0.16f),
                topLeft = Offset(left, top),
                size = Size(boxW, boxH),
                cornerRadius = CornerRadius(cornerPx, cornerPx)
            )
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(boxW, boxH),
                cornerRadius = CornerRadius(cornerPx, cornerPx),
                style = Stroke(
                    width = if (box.status == OverlayStatus.IGNORED) strokePx * 0.7f else strokePx,
                    pathEffect = if (box.status == OverlayStatus.IGNORED) dashedEffect else null
                )
            )

            val labelLayout = textMeasurer.measure(
                text = box.label,
                style = TextStyle(
                    color = Color(0xFF090D14),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            )
            val padH = 6.dp.toPx()
            val padV = 2.dp.toPx()
            val badgeW = labelLayout.size.width + padH * 2
            val badgeH = labelLayout.size.height + padV * 2
            val badgeTop = (top - badgeH - 4.dp.toPx()).coerceAtLeast(4f)
            val badgeLeft = left.coerceIn(4f, (size.width - badgeW - 4f).coerceAtLeast(4f))

            drawRoundRect(
                color = color,
                topLeft = Offset(badgeLeft, badgeTop),
                size = Size(badgeW, badgeH),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
            )
            drawText(
                textLayoutResult = labelLayout,
                topLeft = Offset(badgeLeft + padH, badgeTop + padV)
            )
        }
    }
}
