package com.devrana.gpsscanner.simulator

import java.net.URLDecoder
import java.util.regex.Pattern

/**
 * Extracts (latitude, longitude) from Google Maps URLs, WhatsApp shared locations,
 * geo: URIs, and raw coordinate strings.
 */
object GeoLinkParser {

    private val QUERY_PATTERN = Pattern.compile("[?&](?:q|query|ll)=(-?\\d{1,2}\\.\\d+)\\s*,\\s*(-?\\d{1,3}\\.\\d+)")
    private val AT_PATTERN = Pattern.compile("@(-?\\d{1,2}\\.\\d+)\\s*,\\s*(-?\\d{1,3}\\.\\d+)")
    private val GEO_PATTERN = Pattern.compile("geo:(-?\\d{1,2}\\.\\d+)\\s*,\\s*(-?\\d{1,3}\\.\\d+)")
    private val RAW_PATTERN = Pattern.compile("\\b(-?\\d{1,2}\\.\\d{3,})\\s*,\\s*(-?\\d{1,3}\\.\\d{3,})\\b")

    fun extractCoordinates(raw: String?): Pair<Double, Double>? {
        if (raw.isNullOrBlank()) return null

        val text = try {
            URLDecoder.decode(raw.trim(), "UTF-8")
        } catch (_: Exception) {
            raw.trim()
        }

        for (pattern in listOf(QUERY_PATTERN, AT_PATTERN, GEO_PATTERN, RAW_PATTERN)) {
            val matcher = pattern.matcher(text)
            if (matcher.find()) {
                val lat = matcher.group(1)?.toDoubleOrNull()
                val lon = matcher.group(2)?.toDoubleOrNull()
                if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
                    return Pair(lat, lon)
                }
            }
        }
        return null
    }
}
