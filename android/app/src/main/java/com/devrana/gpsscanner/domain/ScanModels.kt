package com.devrana.gpsscanner.domain

enum class ScanMode(val label: String, val shortHint: String) {
    PAIR("Pair", "IMEI + ICCID (or QR)"),
    ALL_THREE("All 3", "UID + IMEI + ICCID"),
    IMEI_ONLY("IMEI", "15-digit IMEI only"),
    ICCID_ONLY("ICCID", "19-20 digit ICCID only"),
    UID_ONLY("UID", "UID / serial only"),
    RAW("Raw", "Any barcode or QR")
}

sealed interface ScanToken {
    val rawValue: String

    data class CombinedPair(
        val imei: String,
        val iccid: String,
        override val rawValue: String
    ) : ScanToken

    data class Imei(
        val value: String,
        override val rawValue: String
    ) : ScanToken

    data class Iccid(
        val value: String,
        override val rawValue: String
    ) : ScanToken

    data class Uid(
        val value: String,
        override val rawValue: String
    ) : ScanToken

    data class IgnoredUrl(
        val url: String,
        override val rawValue: String
    ) : ScanToken

    data class Raw(
        val value: String,
        override val rawValue: String
    ) : ScanToken
}

/**
 * Detected barcode normalized to [0f, 1f] coordinates in upright preview space.
 */
data class DetectedBarcode(
    val rawText: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

enum class OverlayStatus {
    MATCHED,
    BUFFERED,
    ALREADY_SCANNED,
    IGNORED
}

data class OverlayBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val label: String,
    val status: OverlayStatus
)

data class ScanRecord(
    val id: Long,
    val columns: List<String>,
    val timestampMs: Long
) {
    val tsvLine: String get() = columns.joinToString("\t")
    val displayLine: String get() = columns.joinToString("  |  ")
}

data class SavedBatch(
    val id: Long,
    val createdAtMs: Long,
    val mode: ScanMode,
    val records: List<ScanRecord>
) {
    val tsvBlock: String get() = records.joinToString("\n") { it.tsvLine }
    val count: Int get() = records.size
}

data class BufferState(
    val uid: String? = null,
    val imei: String? = null,
    val iccid: String? = null
) {
    val isEmpty: Boolean get() = uid == null && imei == null && iccid == null
}

enum class FeedbackKind {
    NONE,
    COMMITTED,
    BUFFERED,
    IGNORED,
    DUPLICATE
}

data class ScannerUiState(
    val mode: ScanMode = ScanMode.PAIR,
    val twoStepEnabled: Boolean = false,
    val buffer: BufferState = BufferState(),
    val records: List<ScanRecord> = emptyList(),
    val history: List<SavedBatch> = emptyList(),
    val overlays: List<OverlayBox> = emptyList(),
    val sourceAspectRatio: Float = 0.75f,
    val statusMessage: String = "Point camera at Traxsmart QR or GPS Bull label",
    val statusIsWarning: Boolean = false,
    val isPaused: Boolean = false,
    val torchEnabled: Boolean = false,
    val soundEnabled: Boolean = true,
    val lastCommittedId: Long? = null
)
