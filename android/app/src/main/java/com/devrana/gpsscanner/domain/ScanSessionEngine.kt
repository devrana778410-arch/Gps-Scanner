package com.devrana.gpsscanner.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Pure Kotlin state machine handling multi-barcode same-frame pairing, optional 2-step
 * fallback buffering, cross-box anti-bounce cooldown, deduplication, and undo.
 */
class ScanSessionEngine(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val cooldownMs: Long = 1200L
) {
    private val lock = Any()
    private val _state = MutableStateFlow(ScannerUiState())
    val state: StateFlow<ScannerUiState> = _state.asStateFlow()

    private val committedKeys = LinkedHashSet<String>()
    private val recentCommittedValues = HashMap<String, Long>()
    private var nextRecordId = 1L
    private var nextBatchId = 1L

    fun onFrame(
        barcodes: List<DetectedBarcode>,
        sourceAspectRatio: Float = 0.75f
    ): FeedbackKind = synchronized(lock) {
        val current = _state.value
        if (current.isPaused) {
            if (current.overlays.isNotEmpty()) {
                _state.update { it.copy(overlays = emptyList()) }
            }
            return FeedbackKind.NONE
        }

        val now = clockMs()
        pruneCooldown(now)

        if (barcodes.isEmpty()) {
            if (current.overlays.isNotEmpty()) {
                _state.update { it.copy(overlays = emptyList(), sourceAspectRatio = sourceAspectRatio) }
            }
            return FeedbackKind.NONE
        }

        val parsed = ScanParser.parseFrame(barcodes)
        if (parsed.isEmpty()) {
            _state.update { it.copy(overlays = emptyList(), sourceAspectRatio = sourceAspectRatio) }
            return FeedbackKind.NONE
        }

        if (current.sourceAspectRatio != sourceAspectRatio) {
            _state.update { it.copy(sourceAspectRatio = sourceAspectRatio) }
        }

        return when (current.mode) {
            ScanMode.PAIR -> handlePairMode(parsed, current, now)
            ScanMode.ALL_THREE -> handleAllThreeMode(parsed, current, now)
            ScanMode.IMEI_ONLY -> handleSingleMode(parsed, "IMEI") { (it as? ScanToken.Imei)?.value }
            ScanMode.ICCID_ONLY -> handleSingleMode(parsed, "ICCID") { (it as? ScanToken.Iccid)?.value }
            ScanMode.UID_ONLY -> handleSingleMode(parsed, "UID") { (it as? ScanToken.Uid)?.value }
            ScanMode.RAW -> handleSingleMode(parsed, "RAW") { it.rawValue.trim().ifEmpty { null } }
        }
    }

    private fun handlePairMode(
        parsed: List<Pair<DetectedBarcode, ScanToken>>,
        current: ScannerUiState,
        now: Long
    ): FeedbackKind {
        // Priority 1: Combined QR (e.g. Traxsmart)
        val combined = parsed.firstOrNull { it.second is ScanToken.CombinedPair }
        if (combined != null) {
            val token = combined.second as ScanToken.CombinedPair
            val cols = listOf(token.imei, token.iccid)
            val isDup = isDuplicateOrCooldown(cols, now)
            val overlays = parsed.map { (bc, tok) ->
                if (tok is ScanToken.CombinedPair) {
                    bc.toOverlay(
                        if (isDup) "ALREADY SCANNED" else "QR PAIR ✓",
                        if (isDup) OverlayStatus.ALREADY_SCANNED else OverlayStatus.MATCHED
                    )
                } else {
                    bc.toIgnoredOverlay(tok)
                }
            }
            if (isDup) {
                _state.update {
                    it.copy(
                        overlays = overlays,
                        statusMessage = "Already scanned: ${token.imei}",
                        statusIsWarning = false
                    )
                }
                return FeedbackKind.DUPLICATE
            }
            commitColumns(cols, now, clearBuffer = false, overlays = overlays, label = "Paired (QR)")
            return FeedbackKind.COMMITTED
        }

        // Priority 2: Simultaneous IMEI + ICCID in the exact same camera frame (0% mismatch)
        val imeiItem = parsed.firstOrNull { it.second is ScanToken.Imei }
        val iccidItem = parsed.firstOrNull { it.second is ScanToken.Iccid }
        if (imeiItem != null && iccidItem != null) {
            val imei = (imeiItem.second as ScanToken.Imei).value
            val iccid = (iccidItem.second as ScanToken.Iccid).value
            val cols = listOf(imei, iccid)
            val isDup = isDuplicateOrCooldown(cols, now)

            val overlays = parsed.map { (bc, tok) ->
                when (tok) {
                    is ScanToken.Imei -> bc.toOverlay(
                        if (isDup) "ALREADY SCANNED" else "IMEI ✓",
                        if (isDup) OverlayStatus.ALREADY_SCANNED else OverlayStatus.MATCHED
                    )
                    is ScanToken.Iccid -> bc.toOverlay(
                        if (isDup) "ALREADY SCANNED" else "ICCID ✓",
                        if (isDup) OverlayStatus.ALREADY_SCANNED else OverlayStatus.MATCHED
                    )
                    else -> bc.toIgnoredOverlay(tok)
                }
            }
            if (isDup) {
                _state.update {
                    it.copy(
                        overlays = overlays,
                        statusMessage = "Already scanned: $imei",
                        statusIsWarning = false
                    )
                }
                return FeedbackKind.DUPLICATE
            }
            commitColumns(cols, now, clearBuffer = true, overlays = overlays, label = "Paired")
            return FeedbackKind.COMMITTED
        }

        // Only 1 half visible in frame
        if (!current.twoStepEnabled) {
            val hasHalf = imeiItem != null || iccidItem != null
            val overlays = parsed.map { (bc, tok) ->
                when (tok) {
                    is ScanToken.Imei -> bc.toOverlay("IMEI (show ICCID too)", OverlayStatus.BUFFERED)
                    is ScanToken.Iccid -> bc.toOverlay("ICCID (show IMEI too)", OverlayStatus.BUFFERED)
                    else -> bc.toIgnoredOverlay(tok)
                }
            }
            val msg = if (hasHalf) {
                "Pull slightly back so IMEI & ICCID both fit (or turn on 2-Step)"
            } else {
                ignoredStatusMessage(parsed)
            }
            _state.update { it.copy(overlays = overlays, statusMessage = msg, statusIsWarning = hasHalf) }
            return FeedbackKind.NONE
        }

        // 2-Step Fallback Enabled
        return processTwoStepPair(parsed, current, now)
    }

    private fun processTwoStepPair(
        parsed: List<Pair<DetectedBarcode, ScanToken>>,
        current: ScannerUiState,
        now: Long
    ): FeedbackKind {
        var buffer = current.buffer
        var bufferedChanged = false

        val imei = (parsed.firstOrNull { it.second is ScanToken.Imei }?.second as? ScanToken.Imei)?.value
        val iccid = (parsed.firstOrNull { it.second is ScanToken.Iccid }?.second as? ScanToken.Iccid)?.value

        if (imei != null && !isInCooldown(imei, now) && buffer.imei != imei) {
            buffer = buffer.copy(imei = imei)
            bufferedChanged = true
        }
        if (iccid != null && !isInCooldown(iccid, now) && buffer.iccid != iccid) {
            buffer = buffer.copy(iccid = iccid)
            bufferedChanged = true
        }

        if (buffer.imei != null && buffer.iccid != null) {
            val cols = listOf(buffer.imei!!, buffer.iccid!!)
            val isDup = isDuplicateOrCooldown(cols, now)
            val overlays = parsed.map { (bc, tok) ->
                when (tok) {
                    is ScanToken.Imei, is ScanToken.Iccid -> bc.toOverlay(
                        if (isDup) "ALREADY SCANNED" else "PAIRED ✓",
                        if (isDup) OverlayStatus.ALREADY_SCANNED else OverlayStatus.MATCHED
                    )
                    else -> bc.toIgnoredOverlay(tok)
                }
            }
            if (isDup) {
                _state.update {
                    it.copy(
                        buffer = BufferState(),
                        overlays = overlays,
                        statusMessage = "Already scanned: ${cols[0]}",
                        statusIsWarning = false
                    )
                }
                return FeedbackKind.DUPLICATE
            }
            commitColumns(cols, now, clearBuffer = true, overlays = overlays, label = "Paired (2-Step)")
            return FeedbackKind.COMMITTED
        }

        val overlays = parsed.map { (bc, tok) ->
            when (tok) {
                is ScanToken.Imei -> bc.toOverlay("IMEI buffered", OverlayStatus.BUFFERED)
                is ScanToken.Iccid -> bc.toOverlay("ICCID buffered", OverlayStatus.BUFFERED)
                else -> bc.toIgnoredOverlay(tok)
            }
        }

        if (bufferedChanged) {
            val waitingFor = if (buffer.imei != null) "ICCID" else "IMEI"
            val captured = buffer.imei ?: buffer.iccid ?: ""
            _state.update {
                it.copy(
                    buffer = buffer,
                    overlays = overlays,
                    statusMessage = "Buffered $captured — scan $waitingFor next",
                    statusIsWarning = false
                )
            }
            return FeedbackKind.BUFFERED
        }

        _state.update { it.copy(overlays = overlays) }
        return FeedbackKind.NONE
    }

    private fun handleAllThreeMode(
        parsed: List<Pair<DetectedBarcode, ScanToken>>,
        current: ScannerUiState,
        now: Long
    ): FeedbackKind {
        val uidItem = parsed.firstOrNull { it.second is ScanToken.Uid }
        val imeiItem = parsed.firstOrNull { it.second is ScanToken.Imei }
        val iccidItem = parsed.firstOrNull { it.second is ScanToken.Iccid }

        if (uidItem != null && imeiItem != null && iccidItem != null) {
            val uid = (uidItem.second as ScanToken.Uid).value
            val imei = (imeiItem.second as ScanToken.Imei).value
            val iccid = (iccidItem.second as ScanToken.Iccid).value
            val cols = listOf(uid, imei, iccid)
            val isDup = isDuplicateOrCooldown(cols, now)

            val overlays = parsed.map { (bc, tok) ->
                when (tok) {
                    is ScanToken.Uid, is ScanToken.Imei, is ScanToken.Iccid -> bc.toOverlay(
                        if (isDup) "ALREADY SCANNED" else "ALL 3 ✓",
                        if (isDup) OverlayStatus.ALREADY_SCANNED else OverlayStatus.MATCHED
                    )
                    else -> bc.toIgnoredOverlay(tok)
                }
            }
            if (isDup) {
                _state.update {
                    it.copy(overlays = overlays, statusMessage = "Already scanned: $imei", statusIsWarning = false)
                }
                return FeedbackKind.DUPLICATE
            }
            commitColumns(cols, now, clearBuffer = true, overlays = overlays, label = "Logged All 3")
            return FeedbackKind.COMMITTED
        }

        if (!current.twoStepEnabled) {
            val hasAny = uidItem != null || imeiItem != null || iccidItem != null
            val overlays = parsed.map { (bc, tok) ->
                when (tok) {
                    is ScanToken.Uid -> bc.toOverlay("UID (fit all 3)", OverlayStatus.BUFFERED)
                    is ScanToken.Imei -> bc.toOverlay("IMEI (fit all 3)", OverlayStatus.BUFFERED)
                    is ScanToken.Iccid -> bc.toOverlay("ICCID (fit all 3)", OverlayStatus.BUFFERED)
                    else -> bc.toIgnoredOverlay(tok)
                }
            }
            val msg = if (hasAny) {
                "Fit UID + IMEI + ICCID in frame (or turn on 2-Step)"
            } else {
                ignoredStatusMessage(parsed)
            }
            _state.update { it.copy(overlays = overlays, statusMessage = msg, statusIsWarning = hasAny) }
            return FeedbackKind.NONE
        }

        var buffer = current.buffer
        var changed = false
        (uidItem?.second as? ScanToken.Uid)?.value?.let {
            if (!isInCooldown(it, now) && buffer.uid != it) {
                buffer = buffer.copy(uid = it)
                changed = true
            }
        }
        (imeiItem?.second as? ScanToken.Imei)?.value?.let {
            if (!isInCooldown(it, now) && buffer.imei != it) {
                buffer = buffer.copy(imei = it)
                changed = true
            }
        }
        (iccidItem?.second as? ScanToken.Iccid)?.value?.let {
            if (!isInCooldown(it, now) && buffer.iccid != it) {
                buffer = buffer.copy(iccid = it)
                changed = true
            }
        }

        if (buffer.uid != null && buffer.imei != null && buffer.iccid != null) {
            val cols = listOf(buffer.uid!!, buffer.imei!!, buffer.iccid!!)
            val key = cols.joinToString("\t")
            val isDup = key in committedKeys
            val overlays = parsed.map { (bc, tok) ->
                when (tok) {
                    is ScanToken.Uid, is ScanToken.Imei, is ScanToken.Iccid -> bc.toOverlay(
                        if (isDup) "ALREADY SCANNED" else "ALL 3 ✓",
                        if (isDup) OverlayStatus.ALREADY_SCANNED else OverlayStatus.MATCHED
                    )
                    else -> bc.toIgnoredOverlay(tok)
                }
            }
            if (isDup) {
                _state.update {
                    it.copy(
                        buffer = BufferState(),
                        overlays = overlays,
                        statusMessage = "Already scanned: ${cols[1]}",
                        statusIsWarning = false
                    )
                }
                return FeedbackKind.DUPLICATE
            }
            commitColumns(cols, now, clearBuffer = true, overlays = overlays, label = "Logged All 3")
            return FeedbackKind.COMMITTED
        }

        val overlays = parsed.map { (bc, tok) ->
            when (tok) {
                is ScanToken.Uid -> bc.toOverlay("UID buffered", OverlayStatus.BUFFERED)
                is ScanToken.Imei -> bc.toOverlay("IMEI buffered", OverlayStatus.BUFFERED)
                is ScanToken.Iccid -> bc.toOverlay("ICCID buffered", OverlayStatus.BUFFERED)
                else -> bc.toIgnoredOverlay(tok)
            }
        }
        if (changed) {
            val missing = buildList {
                if (buffer.uid == null) add("UID")
                if (buffer.imei == null) add("IMEI")
                if (buffer.iccid == null) add("ICCID")
            }.joinToString(" + ")
            _state.update {
                it.copy(
                    buffer = buffer,
                    overlays = overlays,
                    statusMessage = "Buffered — scan $missing next",
                    statusIsWarning = false
                )
            }
            return FeedbackKind.BUFFERED
        }
        _state.update { it.copy(overlays = overlays) }
        return FeedbackKind.NONE
    }

    private inline fun handleSingleMode(
        parsed: List<Pair<DetectedBarcode, ScanToken>>,
        label: String,
        extractor: (ScanToken) -> String?
    ): FeedbackKind {
        var committed = false
        var sawDuplicate = false
        var lastMessage: String? = null
        val now = clockMs()

        val overlays = ArrayList<OverlayBox>(parsed.size)
        val newRecords = ArrayList<ScanRecord>()

        for ((bc, tok) in parsed) {
            val value = extractor(tok)
            if (value == null) {
                overlays.add(bc.toIgnoredOverlay(tok))
                continue
            }
            if (isDuplicateOrCooldown(listOf(value), now)) {
                sawDuplicate = true
                overlays.add(bc.toOverlay("ALREADY SCANNED", OverlayStatus.ALREADY_SCANNED))
                if (lastMessage == null) lastMessage = "Already scanned: $value"
            } else {
                committedKeys.add(value)
                recentCommittedValues[value] = now
                val rec = ScanRecord(id = nextRecordId++, columns = listOf(value), timestampMs = now)
                newRecords.add(rec)
                committed = true
                overlays.add(bc.toOverlay("$label ✓", OverlayStatus.MATCHED))
                lastMessage = "Captured $label #${_state.value.records.size + newRecords.size}: $value"
            }
        }

        if (committed) {
            _state.update {
                it.copy(
                    records = it.records + newRecords,
                    overlays = overlays,
                    statusMessage = lastMessage ?: "Captured $label",
                    statusIsWarning = false,
                    lastCommittedId = newRecords.last().id
                )
            }
            return FeedbackKind.COMMITTED
        }

        _state.update {
            it.copy(
                overlays = overlays,
                statusMessage = lastMessage ?: ignoredStatusMessage(parsed),
                statusIsWarning = false
            )
        }
        return if (sawDuplicate) FeedbackKind.DUPLICATE else FeedbackKind.NONE
    }

    private fun commitColumns(
        cols: List<String>,
        now: Long,
        clearBuffer: Boolean,
        overlays: List<OverlayBox>,
        label: String
    ) {
        val key = cols.joinToString("\t")
        committedKeys.add(key)
        cols.forEach { recentCommittedValues[it] = now }
        val record = ScanRecord(id = nextRecordId++, columns = cols, timestampMs = now)
        _state.update { state ->
            val updated = state.records + record
            state.copy(
                buffer = if (clearBuffer) BufferState() else state.buffer,
                records = updated,
                overlays = overlays,
                statusMessage = "$label #${updated.size}: ${cols.joinToString(" / ")}",
                statusIsWarning = false,
                lastCommittedId = record.id
            )
        }
    }

    fun undoLast(): Boolean = synchronized(lock) {
        val current = _state.value
        if (current.records.isEmpty()) return false
        val popped = current.records.last()
        val remaining = current.records.dropLast(1)
        rebuildKeys(remaining)

        val now = clockMs()
        popped.columns.forEach { recentCommittedValues[it] = now }

        val restoredBuffer = if (current.twoStepEnabled) {
            when {
                current.mode == ScanMode.PAIR && popped.columns.size == 2 ->
                    BufferState(imei = popped.columns[0], iccid = popped.columns[1])
                current.mode == ScanMode.ALL_THREE && popped.columns.size == 3 ->
                    BufferState(uid = popped.columns[0], imei = popped.columns[1], iccid = popped.columns[2])
                else -> current.buffer
            }
        } else {
            current.buffer
        }

        _state.update {
            it.copy(
                records = remaining,
                buffer = restoredBuffer,
                statusMessage = if (restoredBuffer != current.buffer) {
                    "Undid #${current.records.size} — moved back to buffer"
                } else {
                    "Removed last entry (${popped.displayLine})"
                },
                statusIsWarning = false
            )
        }
        return true
    }

    fun deleteRecord(recordId: Long): Boolean = synchronized(lock) {
        val current = _state.value
        val remaining = current.records.filterNot { it.id == recordId }
        if (remaining.size == current.records.size) return false
        rebuildKeys(remaining)
        _state.update {
            it.copy(records = remaining, statusMessage = "Deleted row", statusIsWarning = false)
        }
        return true
    }

    fun discardBuffer(field: String? = null): Boolean = synchronized(lock) {
        val current = _state.value
        if (current.buffer.isEmpty) return false
        val nextBuffer = when (field) {
            "uid" -> current.buffer.copy(uid = null)
            "imei" -> current.buffer.copy(imei = null)
            "iccid" -> current.buffer.copy(iccid = null)
            else -> BufferState()
        }
        if (nextBuffer == current.buffer) return false
        _state.update {
            it.copy(
                buffer = nextBuffer,
                statusMessage = if (nextBuffer.isEmpty) "Buffer discarded" else "Cleared $field from buffer",
                statusIsWarning = false
            )
        }
        return true
    }

    fun setMode(mode: ScanMode) = synchronized(lock) {
        _state.update {
            it.copy(
                mode = mode,
                buffer = BufferState(),
                overlays = emptyList(),
                statusMessage = "Mode: ${mode.label} — ${mode.shortHint}",
                statusIsWarning = false
            )
        }
    }

    fun setTwoStep(enabled: Boolean) = synchronized(lock) {
        _state.update {
            it.copy(
                twoStepEnabled = enabled,
                buffer = if (enabled) it.buffer else BufferState(),
                overlays = emptyList(),
                statusMessage = if (enabled) "2-Step buffer ON" else "Strict same-frame mode ON",
                statusIsWarning = false
            )
        }
    }

    fun togglePaused() = synchronized(lock) {
        _state.update {
            val next = !it.isPaused
            it.copy(
                isPaused = next,
                overlays = if (next) emptyList() else it.overlays,
                statusMessage = if (next) "Camera paused" else "Scanning resumed",
                statusIsWarning = false
            )
        }
    }

    fun toggleTorch() = synchronized(lock) {
        _state.update { it.copy(torchEnabled = !it.torchEnabled) }
    }

    fun toggleSound() = synchronized(lock) {
        _state.update { it.copy(soundEnabled = !it.soundEnabled) }
    }

    /**
     * Archives the active batch into [ScannerUiState.history] and clears the active list
     * so the operator starts cleanly at 0 for the next batch. Keeps a short anti-bounce
     * cooldown on the most recently scanned values to prevent accidental immediate re-scan.
     */
    fun archiveCurrentSession(reasonLabel: String = "Saved to History"): SavedBatch? = synchronized(lock) {
        val current = _state.value
        if (current.records.isEmpty()) return null

        val now = clockMs()
        current.records.lastOrNull()?.columns?.forEach { recentCommittedValues[it] = now }
        committedKeys.clear()

        val batch = SavedBatch(
            id = nextBatchId++,
            createdAtMs = now,
            mode = current.mode,
            records = current.records
        )
        val updatedHistory = (listOf(batch) + current.history).take(MAX_HISTORY_BATCHES)

        _state.update {
            it.copy(
                records = emptyList(),
                history = updatedHistory,
                buffer = BufferState(),
                overlays = emptyList(),
                lastCommittedId = null,
                statusMessage = "$reasonLabel (${batch.count} row(s)) — Ready for next batch",
                statusIsWarning = false
            )
        }
        return batch
    }

    fun restoreBatchToActive(batchId: Long): Boolean = synchronized(lock) {
        val current = _state.value
        val batch = current.history.firstOrNull { it.id == batchId } ?: return false
        val merged = current.records.toMutableList()
        for (rec in batch.records) {
            if (rec.tsvLine !in committedKeys) {
                committedKeys.add(rec.tsvLine)
                merged.add(rec.copy(id = nextRecordId++))
            }
        }
        val nextMode = if (current.records.isEmpty()) batch.mode else current.mode
        _state.update {
            it.copy(
                mode = nextMode,
                records = merged,
                lastCommittedId = merged.lastOrNull()?.id,
                statusMessage = "Loaded batch into active (${merged.size} row(s))",
                statusIsWarning = false
            )
        }
        return true
    }

    fun deleteHistoryBatch(batchId: Long): Boolean = synchronized(lock) {
        val current = _state.value
        val remaining = current.history.filterNot { it.id == batchId }
        if (remaining.size == current.history.size) return false
        _state.update { it.copy(history = remaining) }
        return true
    }

    fun clearHistory() = synchronized(lock) {
        _state.update { it.copy(history = emptyList()) }
    }

    fun clearSession() = synchronized(lock) {
        committedKeys.clear()
        recentCommittedValues.clear()
        _state.update {
            it.copy(
                records = emptyList(),
                buffer = BufferState(),
                overlays = emptyList(),
                lastCommittedId = null,
                statusMessage = "Session cleared — ready for new batch",
                statusIsWarning = false
            )
        }
    }

    fun restore(
        records: List<ScanRecord>,
        history: List<SavedBatch>,
        mode: ScanMode,
        twoStepEnabled: Boolean
    ) = synchronized(lock) {
        rebuildKeys(records)
        nextRecordId = (records.maxOfOrNull { it.id } ?: 0L) + 1L
        nextBatchId = (history.maxOfOrNull { it.id } ?: 0L) + 1L
        _state.update {
            it.copy(
                records = records,
                history = history,
                mode = mode,
                twoStepEnabled = twoStepEnabled,
                statusMessage = if (records.isEmpty()) {
                    "Point camera at Traxsmart QR or GPS Bull label"
                } else {
                    "Restored ${records.size} saved row(s)"
                }
            )
        }
    }

    fun exportTsv(): String = synchronized(lock) {
        _state.value.records.joinToString("\n") { it.tsvLine }
    }

    private fun isDuplicateOrCooldown(cols: List<String>, now: Long): Boolean {
        val key = cols.joinToString("\t")
        return key in committedKeys || cols.all { isInCooldown(it, now) }
    }

    private fun rebuildKeys(records: List<ScanRecord>) {
        committedKeys.clear()
        records.forEach { committedKeys.add(it.tsvLine) }
    }

    private fun isInCooldown(value: String, now: Long): Boolean {
        val ts = recentCommittedValues[value] ?: return false
        return (now - ts) < cooldownMs
    }

    private fun pruneCooldown(now: Long) {
        val it = recentCommittedValues.entries.iterator()
        while (it.hasNext()) {
            if ((now - it.next().value) >= cooldownMs) {
                it.remove()
            }
        }
    }

    private fun ignoredStatusMessage(parsed: List<Pair<DetectedBarcode, ScanToken>>): String {
        val url = parsed.firstOrNull { it.second is ScanToken.IgnoredUrl }?.second as? ScanToken.IgnoredUrl
        if (url != null) return "Ignored web link: ${url.url}"
        val uid = parsed.firstOrNull { it.second is ScanToken.Uid }?.second as? ScanToken.Uid
        if (uid != null) return "Ignored UID: ${uid.value}"
        return "Scanning..."
    }

    private fun DetectedBarcode.toOverlay(label: String, status: OverlayStatus) =
        OverlayBox(left, top, right, bottom, label, status)

    private fun DetectedBarcode.toIgnoredOverlay(tok: ScanToken): OverlayBox {
        val tag = when (tok) {
            is ScanToken.IgnoredUrl -> "URL ignored"
            is ScanToken.Uid -> "UID ignored"
            is ScanToken.Imei -> "IMEI ignored"
            is ScanToken.Iccid -> "ICCID ignored"
            else -> "Ignored"
        }
        return OverlayBox(left, top, right, bottom, tag, OverlayStatus.IGNORED)
    }

    companion object {
        private const val MAX_HISTORY_BATCHES = 200
    }
}
