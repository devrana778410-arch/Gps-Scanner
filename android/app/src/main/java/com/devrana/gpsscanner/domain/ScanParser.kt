package com.devrana.gpsscanner.domain

/**
 * Classifies raw barcode and QR payloads into strongly typed [ScanToken] values.
 *
 * Uses explicit cellular TAC / UID prefix differentiation rather than Luhn alone because
 * proprietary 15-digit UIDs (e.g. 260918112143373) can also satisfy the Luhn check digit.
 */
object ScanParser {
    private val URL_PREFIX_REGEX = Regex("""^(?:https?://|www\.)""", RegexOption.IGNORE_CASE)
    private val URL_DOMAIN_REGEX = Regex("""\.(?:com|in|org|net|io|gov|co\.in)(?:/|\b)""", RegexOption.IGNORE_CASE)

    private val ICCID_PREFIX_REGEX = Regex("""^ICCID[:\s-]*""", RegexOption.IGNORE_CASE)
    private val IMEI_PREFIX_REGEX = Regex("""^IMEI[:\s-]*""", RegexOption.IGNORE_CASE)
    private val UID_PREFIX_REGEX = Regex("""^UID[:\s-]*""", RegexOption.IGNORE_CASE)

    private val ICCID_EXACT_REGEX = Regex("""^89\d{17,18}$""")
    private val IMEI_EXACT_REGEX = Regex("""^\d{15}$""")
    private val UID_NUMERIC_REGEX = Regex("""^26\d{13}$""")

    private val EMBEDDED_15_REGEX = Regex("""\b(\d{15})\b""")
    private val EMBEDDED_ICCID_REGEX = Regex("""\b(89\d{17,18})\b""")

    private val KNOWN_CELLULAR_TAC_PREFIXES = listOf("86", "35", "01", "99")

    fun isUrl(text: String): Boolean {
        val t = text.trim()
        return URL_PREFIX_REGEX.containsMatchIn(t) || URL_DOMAIN_REGEX.containsMatchIn(t)
    }

    fun extractIccid(text: String): String? {
        val clean = ICCID_PREFIX_REGEX.replace(text.trim(), "")
        return if (ICCID_EXACT_REGEX.matches(clean)) clean else null
    }

    fun extractImei(text: String): String? {
        val clean = IMEI_PREFIX_REGEX.replace(text.trim(), "")
        if (!IMEI_EXACT_REGEX.matches(clean)) return null
        if (clean.startsWith("26")) return null
        return clean
    }

    fun extractUid(text: String): String? {
        val trimmed = text.trim()
        if (UID_PREFIX_REGEX.containsMatchIn(trimmed)) {
            val cleaned = UID_PREFIX_REGEX.replace(trimmed, "").trim()
            return cleaned.ifEmpty { null }
        }
        return if (UID_NUMERIC_REGEX.matches(trimmed)) trimmed else null
    }

    fun parseSingle(rawText: String): ScanToken? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return null

        // 1. Ignore web links (e.g. https://www.gpsbull.com/)
        if (isUrl(trimmed)) {
            return ScanToken.IgnoredUrl(trimmed, rawText)
        }

        // 2. Combined QR payloads (e.g. Traxsmart: 866334071999821-8991102606622830118)
        tryParseCombined(trimmed, rawText)?.let { return it }

        // 3. UID barcode (explicit "UID:" prefix or 26... 15-digit serial)
        extractUid(trimmed)?.let { return ScanToken.Uid(it, rawText) }

        // 4. ICCID barcode (19-20 digits starting with 89)
        extractIccid(trimmed)?.let { return ScanToken.Iccid(it, rawText) }

        // 5. IMEI barcode (15 digits, excluding 26... UIDs)
        extractImei(trimmed)?.let { return ScanToken.Imei(it, rawText) }

        return ScanToken.Raw(trimmed, rawText)
    }

    private fun tryParseCombined(trimmed: String, rawText: String): ScanToken.CombinedPair? {
        val imeiMatch = EMBEDDED_15_REGEX.findAll(trimmed)
            .map { it.groupValues[1] }
            .firstOrNull { !it.startsWith("26") }
        val iccidMatch = EMBEDDED_ICCID_REGEX.find(trimmed)?.groupValues?.get(1)

        if (imeiMatch != null && iccidMatch != null && !iccidMatch.contains(imeiMatch)) {
            return ScanToken.CombinedPair(imeiMatch, iccidMatch, rawText)
        }

        val parts = trimmed.split('-', ',', '|', '\t', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (parts.size >= 2) {
            var foundImei: String? = null
            var foundIccid: String? = null
            for (part in parts) {
                if (foundImei == null) foundImei = extractImei(part)
                if (foundIccid == null) foundIccid = extractIccid(part)
            }
            if (foundImei != null && foundIccid != null) {
                return ScanToken.CombinedPair(foundImei, foundIccid, rawText)
            }
        }
        return null
    }

    /**
     * Parses all barcodes detected in the same frame and disambiguates multiple
     * 15-digit numeric codes when one carries a standard cellular TAC prefix.
     */
    fun parseFrame(barcodes: List<DetectedBarcode>): List<Pair<DetectedBarcode, ScanToken>> {
        val initial = barcodes.mapNotNull { bc ->
            parseSingle(bc.rawText)?.let { bc to it }
        }

        val imeiCandidates = initial.filter { it.second is ScanToken.Imei }
        if (imeiCandidates.size < 2) return initial

        val hasTac = imeiCandidates.any { pair ->
            val v = (pair.second as ScanToken.Imei).value
            KNOWN_CELLULAR_TAC_PREFIXES.any { v.startsWith(it) }
        }
        val hasNonTac = imeiCandidates.any { pair ->
            val v = (pair.second as ScanToken.Imei).value
            KNOWN_CELLULAR_TAC_PREFIXES.none { v.startsWith(it) }
        }
        if (!hasTac || !hasNonTac) return initial

        return initial.map { (bc, token) ->
            if (token is ScanToken.Imei && KNOWN_CELLULAR_TAC_PREFIXES.none { token.value.startsWith(it) }) {
                bc to ScanToken.Uid(token.value, token.rawValue)
            } else {
                bc to token
            }
        }
    }

    /** Extracts the first valid 15-digit IMEI from a committed [ScanRecord], or null. */
    fun extractImeiFromRecord(record: ScanRecord): String? =
        record.columns.firstNotNullOfOrNull { extractImei(it) }

    /** Returns distinct recent IMEIs across active records (newest first) and saved history. */
    fun collectRecentImeis(records: List<ScanRecord>, history: List<SavedBatch>): List<String> =
        buildList {
            records.asReversed().forEach { rec ->
                extractImeiFromRecord(rec)?.let { add(it) }
            }
            history.forEach { batch ->
                batch.records.asReversed().forEach { rec ->
                    extractImeiFromRecord(rec)?.let { add(it) }
                }
            }
        }.distinct()
}
