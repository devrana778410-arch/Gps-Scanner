package com.devrana.gpsscanner.data

import com.devrana.gpsscanner.domain.BatchVehicleResolution
import com.devrana.gpsscanner.domain.PortalVehicle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.Reader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

class PortalAuthExpiredException(message: String) : Exception(message)

data class PortalSession(
    val token: String,
    val username: String,
    val roleName: String,
    val companyName: String
)

data class BatchResolveResult(
    val resolutions: List<BatchVehicleResolution>,
    val refreshedFleet: List<PortalVehicle>? = null
)

/**
 * Pure HttpURLConnection + StreamingJsonReader client for the VandeTrack / Navilap portal API.
 * Never persists credentials or bypasses TLS checks.
 */
object VandeTrackPortalClient {

    const val DEFAULT_BASE_URL = "https://navilap.com"
    private const val LARGE_BATCH_THRESHOLD = 25

    fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return DEFAULT_BASE_URL
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return if (withScheme.endsWith("/gps", ignoreCase = true)) {
            withScheme.dropLast(4)
        } else {
            withScheme
        }
    }

    suspend fun signIn(
        baseUrl: String,
        username: String,
        password: String
    ): PortalSession = withContext(Dispatchers.IO) {
        val host = normalizeBaseUrl(baseUrl)
        val url = URL("$host/gps/v3/signin")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 12_000
            readTimeout = 15_000
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-Requested-With", "XMLHttpRequest")
            setRequestProperty("User-Agent", "VTUtility-Android")
        }
        try {
            val payload = "{\"username\":${jsonEscape(username.trim())},\"password\":${jsonEscape(password)}}"
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                error("Sign-in failed (HTTP $code): ${extractErrorMessage(body)}")
            }
            parseSignInJson(body, username.trim())
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchFleet(baseUrl: String, token: String): List<PortalVehicle> =
        withContext(Dispatchers.IO) {
            openAuthedGet(baseUrl, "/gps/ajax/v3/vehicle/list/detail", token, readTimeoutMs = 45_000) { reader ->
                parseFleetStream(reader)
            }
        }

    suspend fun fetchClients(baseUrl: String, token: String): List<String> =
        withContext(Dispatchers.IO) {
            openAuthedGet(baseUrl, "/gps/ajax/v3/client/list", token) { reader ->
                parseClientsStream(reader)
            }
        }

    suspend fun fetchTransportersForClient(
        baseUrl: String,
        token: String,
        client: String
    ): Map<String, String> = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(client.trim(), "UTF-8").replace("+", "%20")
        openAuthedGet(baseUrl, "/gps/ajax/v3/transporter/company/list/$encoded", token) { reader ->
            parseTransporterMapStream(reader)
        }
    }

    suspend fun lookupVehicleDetail(
        baseUrl: String,
        token: String,
        vehicleNo: String
    ): PortalVehicle? = withContext(Dispatchers.IO) {
        val clean = vehicleNo.trim().uppercase(Locale.US)
        if (clean.isEmpty()) return@withContext null
        val encoded = URLEncoder.encode(clean, "UTF-8").replace("+", "%20")
        openAuthedGet(baseUrl, "/gps/ajax/v3/vehicle/detail/$encoded", token, allowNotFound = true) { reader ->
            parseVehicleDetailStream(reader)
        }
    }

    /**
     * Resolves the latest IMEI for every requested vehicle number from VandeTrack.
     * For <= 25 vehicles, queries `/vehicle/detail/<vehicleNo>` in bounded parallel calls;
     * for larger batches, fetches `/vehicle/list/detail` once and resolves against the fresh map.
     */
    suspend fun resolveBatchVehicles(
        baseUrl: String,
        token: String,
        vehicleNumbers: List<String>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): BatchResolveResult {
        if (vehicleNumbers.isEmpty()) return BatchResolveResult(emptyList())

        if (vehicleNumbers.size > LARGE_BATCH_THRESHOLD) {
            onProgress(0, vehicleNumbers.size)
            val freshFleet = fetchFleet(baseUrl, token)
            val byPlate = freshFleet.associateBy { it.vehicleNo.trim().uppercase(Locale.US) }
            val results = vehicleNumbers.map { plate ->
                val hit = byPlate[plate]
                if (hit != null && hit.imei.isNotBlank()) {
                    BatchVehicleResolution(plate, hit.imei, "Latest IMEI fetched", resolved = true)
                } else {
                    BatchVehicleResolution(plate, message = "Not found on VandeTrack", resolved = false)
                }
            }
            onProgress(vehicleNumbers.size, vehicleNumbers.size)
            return BatchResolveResult(resolutions = results, refreshedFleet = freshFleet)
        }

        val sem = Semaphore(4)
        var completed = 0
        val lock = Any()
        val results = coroutineScope {
            vehicleNumbers.map { plate ->
                async {
                    sem.withPermit {
                        val hit = try {
                            lookupVehicleDetail(baseUrl, token, plate)
                        } catch (authErr: PortalAuthExpiredException) {
                            throw authErr
                        } catch (e: Exception) {
                            synchronized(lock) {
                                completed++
                                onProgress(completed, vehicleNumbers.size)
                            }
                            return@withPermit BatchVehicleResolution(
                                vehicleNo = plate,
                                message = e.message ?: "Lookup error",
                                resolved = false
                            )
                        }
                        synchronized(lock) {
                            completed++
                            onProgress(completed, vehicleNumbers.size)
                        }
                        if (hit != null && hit.imei.isNotBlank()) {
                            BatchVehicleResolution(plate, hit.imei, "Latest IMEI fetched", resolved = true)
                        } else {
                            BatchVehicleResolution(plate, message = "Not found on VandeTrack", resolved = false)
                        }
                    }
                }
            }.awaitAll()
        }
        return BatchResolveResult(resolutions = results)
    }

    private fun <T> openAuthedGet(
        baseUrl: String,
        path: String,
        token: String,
        readTimeoutMs: Int = 20_000,
        allowNotFound: Boolean = false,
        parser: (Reader) -> T
    ): T {
        val host = normalizeBaseUrl(baseUrl)
        val url = URL("$host$path")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = readTimeoutMs
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-Requested-With", "XMLHttpRequest")
            setRequestProperty("User-Agent", "VTUtility-Android")
        }
        try {
            val code = conn.responseCode
            if (code == 401 || code == 403) {
                throw PortalAuthExpiredException("Portal session expired (HTTP $code). Please sign in again.")
            }
            if (allowNotFound && code == 404) {
                return BufferedReader(java.io.StringReader("{}")).use(parser)
            }
            if (code !in 200..299) {
                val errBody = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (allowNotFound && code == 406 &&
                    (errBody.contains("exist", ignoreCase = true) ||
                        errBody.contains("not found", ignoreCase = true) ||
                        errBody.contains("inactive", ignoreCase = true))
                ) {
                    return BufferedReader(java.io.StringReader("{}")).use(parser)
                }
                error("Portal API HTTP $code: ${extractErrorMessage(errBody)}")
            }
            return BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8), 32 * 1024).use(parser)
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseSignInJson(rawJson: String, fallbackUsername: String): PortalSession {
        var token = ""
        var username = fallbackUsername
        var roleName = ""
        var companyName = ""
        var status = ""
        var message = ""

        java.io.StringReader(rawJson).use { sr ->
            val r = StreamingJsonReader(sr)
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "status" -> status = r.nextScalarAsString().orEmpty()
                    "message" -> message = r.nextScalarAsString().orEmpty()
                    "data" -> {
                        if (r.peek() == StreamingJsonReader.Token.BEGIN_OBJECT) {
                            r.beginObject()
                            while (r.hasNext()) {
                                when (r.nextName()) {
                                    "token" -> token = r.nextScalarAsString().orEmpty()
                                    "username" -> username = r.nextScalarAsString()?.ifBlank { fallbackUsername } ?: fallbackUsername
                                    "roleName" -> roleName = r.nextScalarAsString().orEmpty()
                                    "userClientData" -> {
                                        if (r.peek() == StreamingJsonReader.Token.BEGIN_OBJECT) {
                                            r.beginObject()
                                            while (r.hasNext()) {
                                                when (r.nextName()) {
                                                    "companyName" -> companyName = r.nextScalarAsString().orEmpty()
                                                    else -> r.skipValue()
                                                }
                                            }
                                            r.endObject()
                                        } else {
                                            r.skipValue()
                                        }
                                    }
                                    else -> r.skipValue()
                                }
                            }
                            r.endObject()
                        } else {
                            r.skipValue()
                        }
                    }
                    else -> r.skipValue()
                }
            }
            r.endObject()
        }

        if (token.isBlank()) {
            error(message.ifBlank { "Sign-in succeeded ($status) but returned no Bearer token" })
        }
        return PortalSession(token = token, username = username, roleName = roleName, companyName = companyName)
    }

    internal fun parseFleetStream(reader: Reader): List<PortalVehicle> {
        val list = mutableListOf<PortalVehicle>()
        val r = StreamingJsonReader(reader)
        if (r.peek() != StreamingJsonReader.Token.BEGIN_OBJECT) return list
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "data" -> {
                    if (r.peek() == StreamingJsonReader.Token.BEGIN_ARRAY) {
                        r.beginArray()
                        while (r.hasNext()) {
                            if (r.peek() == StreamingJsonReader.Token.BEGIN_OBJECT) {
                                val v = readVehicleObject(r)
                                if (v.vehicleNo.isNotBlank() || v.imei.isNotBlank()) {
                                    list.add(v)
                                }
                            } else {
                                r.skipValue()
                            }
                        }
                        r.endArray()
                    } else {
                        r.skipValue()
                    }
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        return list
    }

    internal fun parseVehicleDetailStream(reader: Reader): PortalVehicle? {
        var vehicle: PortalVehicle? = null
        val r = StreamingJsonReader(reader)
        if (r.peek() != StreamingJsonReader.Token.BEGIN_OBJECT) return null
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "data" -> {
                    when (r.peek()) {
                        StreamingJsonReader.Token.BEGIN_OBJECT -> vehicle = readVehicleObject(r)
                        StreamingJsonReader.Token.BEGIN_ARRAY -> {
                            r.beginArray()
                            if (r.hasNext() && r.peek() == StreamingJsonReader.Token.BEGIN_OBJECT) {
                                vehicle = readVehicleObject(r)
                            }
                            while (r.hasNext()) r.skipValue()
                            r.endArray()
                        }
                        else -> r.skipValue()
                    }
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        return vehicle?.takeIf { it.vehicleNo.isNotBlank() || it.imei.isNotBlank() }
    }

    internal fun parseClientsStream(reader: Reader): List<String> {
        val out = mutableListOf<String>()
        val r = StreamingJsonReader(reader)
        if (r.peek() != StreamingJsonReader.Token.BEGIN_OBJECT) return out
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "data" -> {
                    if (r.peek() == StreamingJsonReader.Token.BEGIN_ARRAY) {
                        r.beginArray()
                        while (r.hasNext()) {
                            r.nextScalarAsString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
                        }
                        r.endArray()
                    } else {
                        r.skipValue()
                    }
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        return out
    }

    internal fun parseTransporterMapStream(reader: Reader): Map<String, String> {
        val out = linkedMapOf<String, String>()
        val r = StreamingJsonReader(reader)
        if (r.peek() != StreamingJsonReader.Token.BEGIN_OBJECT) return out
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "data" -> {
                    if (r.peek() == StreamingJsonReader.Token.BEGIN_OBJECT) {
                        r.beginObject()
                        while (r.hasNext()) {
                            val key = r.nextName().trim()
                            val value = r.nextScalarAsString()?.trim().orEmpty()
                            if (key.isNotEmpty()) out[key] = value
                        }
                        r.endObject()
                    } else {
                        r.skipValue()
                    }
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        return out
    }

    private fun readVehicleObject(r: StreamingJsonReader): PortalVehicle {
        var ouid = ""
        var vehicleNo = ""
        var imei = ""
        var simNo = ""
        var clientUsername = ""
        var transporterUsername = ""
        var companyName = ""
        var deviceType = ""
        var state = ""
        var vehicleStatus = ""
        var deviceStatus = ""
        var lastUpdated = ""
        var port = ""

        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "ouid" -> ouid = r.nextScalarAsString().orEmpty()
                "vehicleNo" -> vehicleNo = r.nextScalarAsString().orEmpty().trim()
                "imei" -> imei = r.nextScalarAsString().orEmpty().trim()
                "simNo" -> simNo = r.nextScalarAsString().orEmpty().trim()
                "clientUsername" -> clientUsername = r.nextScalarAsString().orEmpty().trim()
                "transporterUsername" -> transporterUsername = r.nextScalarAsString().orEmpty().trim()
                "companyName" -> companyName = r.nextScalarAsString().orEmpty().trim()
                "deviceType" -> deviceType = r.nextScalarAsString().orEmpty().trim()
                "state" -> state = r.nextScalarAsString().orEmpty().trim()
                "vehicleStatus" -> vehicleStatus = r.nextScalarAsString().orEmpty().trim()
                "deviceStatus" -> deviceStatus = r.nextScalarAsString().orEmpty().trim()
                "lu" -> lastUpdated = r.nextScalarAsString().orEmpty().trim()
                "port" -> port = r.nextScalarAsString().orEmpty().trim()
                else -> r.skipValue()
            }
        }
        r.endObject()

        return PortalVehicle(
            ouid = ouid,
            vehicleNo = vehicleNo,
            imei = imei,
            simNo = simNo,
            clientUsername = clientUsername,
            transporterUsername = transporterUsername,
            companyName = companyName,
            deviceType = deviceType,
            state = state,
            vehicleStatus = vehicleStatus,
            deviceStatus = deviceStatus,
            lastUpdated = lastUpdated,
            port = port
        )
    }

    internal fun extractErrorMessage(body: String): String {
        if (body.isBlank()) return "Empty response"
        return try {
            var message = ""
            var errorText = ""
            var status = ""
            java.io.StringReader(body).use { sr ->
                val r = StreamingJsonReader(sr)
                if (r.peek() == StreamingJsonReader.Token.BEGIN_OBJECT) {
                    r.beginObject()
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "message" -> {
                                val v = r.nextScalarAsString().orEmpty()
                                if (message.isBlank() && v.isNotBlank()) message = v
                            }
                            "error" -> {
                                val v = r.nextScalarAsString().orEmpty()
                                if (errorText.isBlank() && v.isNotBlank()) errorText = v
                            }
                            "status" -> {
                                val v = r.nextScalarAsString().orEmpty()
                                if (status.isBlank() && v.isNotBlank()) status = v
                            }
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                }
            }
            message.ifBlank { errorText }.ifBlank { status }.ifBlank { body.take(120) }
        } catch (_: Exception) {
            body.take(120)
        }
    }
}
