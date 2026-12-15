package com.devrana.gpsscanner.domain

import java.util.Locale

data class PortalVehicle(
    val ouid: String = "",
    val vehicleNo: String = "",
    val imei: String = "",
    val simNo: String = "",
    val clientUsername: String = "",
    val transporterUsername: String = "",
    val companyName: String = "",
    val deviceType: String = "",
    val state: String = "",
    val vehicleStatus: String = "",
    val deviceStatus: String = "",
    val lastUpdated: String = "",
    val port: String = ""
) {
    val effectiveState: String
        get() = state.ifBlank { vehicleStatus }.ifBlank { "Unknown" }

    val ownerLabel: String
        get() = listOf(transporterUsername, companyName)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" • ")
}

enum class PortalOwnerMode(val label: String) {
    ALL("All"),
    TRANSPORTER("Transporter"),
    COMPANY("Company")
}

data class PortalTransporterOption(
    val key: String,
    val displayName: String
) {
    val label: String
        get() = if (displayName.isNotBlank() && !displayName.equals(key, ignoreCase = true)) {
            "$key – $displayName"
        } else {
            key
        }
}

data class PortalFilterState(
    val client: String = "",
    val ownerMode: PortalOwnerMode = PortalOwnerMode.ALL,
    val ownerValue: String = "",
    val status: String = "ALL",
    val query: String = ""
)

data class BatchVehicleResolution(
    val vehicleNo: String,
    val imei: String = "",
    val message: String = "",
    val resolved: Boolean = false
)

object PortalFilterEngine {

    val STATUS_FILTERS: List<String> = listOf(
        "ALL", "RUNNING", "IDLE", "STOPPED", "UNREACHABLE", "OVERSPEED", "NEW", "INACTIVE"
    )

    private val BATCH_SPLIT_REGEX = Regex("""[\r\n,;\s]+""")

    /**
     * Splits newline/comma/whitespace-separated vehicle numbers into normalized,
     * deduplicated uppercase registration numbers preserving input order.
     */
    fun parseVehicleBatchInput(rawText: String): List<String> {
        if (rawText.isBlank()) return emptyList()
        return rawText
            .split(BATCH_SPLIT_REGEX)
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun filter(vehicles: List<PortalVehicle>, state: PortalFilterState): List<PortalVehicle> {
        val clientFilter = state.client.trim()
        val ownerFilter = state.ownerValue.trim()
        val statusFilter = state.status.trim().uppercase(Locale.US)
        val q = state.query.trim().lowercase(Locale.US)

        return vehicles.filter { v ->
            if (clientFilter.isNotEmpty() && !v.clientUsername.equals(clientFilter, ignoreCase = true)) {
                return@filter false
            }

            if (ownerFilter.isNotEmpty()) {
                val matchedOwner = when (state.ownerMode) {
                    PortalOwnerMode.TRANSPORTER -> v.transporterUsername.equals(ownerFilter, ignoreCase = true)
                    PortalOwnerMode.COMPANY -> v.companyName.equals(ownerFilter, ignoreCase = true)
                    PortalOwnerMode.ALL ->
                        v.transporterUsername.equals(ownerFilter, ignoreCase = true) ||
                            v.companyName.equals(ownerFilter, ignoreCase = true)
                }
                if (!matchedOwner) return@filter false
            }

            if (statusFilter != "ALL" && statusFilter.isNotEmpty()) {
                val st = v.effectiveState.uppercase(Locale.US)
                val vSt = v.vehicleStatus.uppercase(Locale.US)
                if (st != statusFilter && vSt != statusFilter) {
                    return@filter false
                }
            }

            if (q.isNotEmpty()) {
                val hit = v.vehicleNo.lowercase(Locale.US).contains(q) ||
                    v.imei.lowercase(Locale.US).contains(q) ||
                    v.simNo.lowercase(Locale.US).contains(q) ||
                    v.transporterUsername.lowercase(Locale.US).contains(q) ||
                    v.companyName.lowercase(Locale.US).contains(q) ||
                    v.clientUsername.lowercase(Locale.US).contains(q)
                if (!hit) return@filter false
            }

            true
        }
    }

    fun distinctClients(vehicles: List<PortalVehicle>, fetchedClients: List<String>): List<String> {
        val merged = linkedSetOf<String>()
        fetchedClients.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { merged.add(it) }
        vehicles.asSequence()
            .map { it.clientUsername.trim() }
            .filter { it.isNotEmpty() }
            .sortedBy { it.lowercase(Locale.US) }
            .forEach { merged.add(it) }
        return merged.toList()
    }

    fun ownerOptionsFor(
        vehicles: List<PortalVehicle>,
        selectedClient: String,
        ownerMode: PortalOwnerMode,
        fetchedTransporters: Map<String, String> = emptyMap()
    ): List<PortalTransporterOption> {
        val map = linkedMapOf<String, String>()
        val clientTrimmed = selectedClient.trim()

        if (ownerMode != PortalOwnerMode.COMPANY) {
            fetchedTransporters.forEach { (username, displayName) ->
                val clean = username.trim()
                if (clean.isNotEmpty()) {
                    map[clean] = displayName.trim()
                }
            }
        }

        vehicles.asSequence()
            .filter { clientTrimmed.isEmpty() || it.clientUsername.equals(clientTrimmed, ignoreCase = true) }
            .forEach { v ->
                when (ownerMode) {
                    PortalOwnerMode.TRANSPORTER -> {
                        val t = v.transporterUsername.trim()
                        if (t.isNotEmpty()) map.putIfAbsent(t, v.companyName.trim())
                    }
                    PortalOwnerMode.COMPANY -> {
                        val c = v.companyName.trim()
                        if (c.isNotEmpty()) map.putIfAbsent(c, "")
                    }
                    PortalOwnerMode.ALL -> {
                        val t = v.transporterUsername.trim()
                        val c = v.companyName.trim()
                        if (t.isNotEmpty()) {
                            map.putIfAbsent(t, c)
                        } else if (c.isNotEmpty()) {
                            map.putIfAbsent(c, "")
                        }
                    }
                }
            }

        return map.entries
            .map { PortalTransporterOption(it.key, it.value) }
            .sortedBy { it.key.lowercase(Locale.US) }
    }
}
