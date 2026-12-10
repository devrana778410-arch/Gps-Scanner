package com.devrana.gpsscanner.data

import android.content.Context
import com.devrana.gpsscanner.domain.SavedBatch
import com.devrana.gpsscanner.domain.ScanMode
import com.devrana.gpsscanner.domain.ScanRecord
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class SavedSession(
    val records: List<ScanRecord>,
    val history: List<SavedBatch>,
    val mode: ScanMode,
    val twoStepEnabled: Boolean
)

/**
 * Atomically persists active scan records, archived batch history, and mode settings
 * in app-private storage so batches survive screen lock, task switching, or restarts.
 */
class SessionStore(context: Context) {
    private val file = File(context.filesDir, "session_v1.json")
    private val tmpFile = File(context.filesDir, "session_v1.json.tmp")

    fun load(): SavedSession {
        if (!file.exists()) {
            return SavedSession(emptyList(), emptyList(), ScanMode.PAIR, false)
        }
        return try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val mode = parseMode(root.optString("mode", ScanMode.PAIR.name))
            val twoStep = root.optBoolean("twoStep", false)
            val records = decodeRecords(root.optJSONArray("records") ?: JSONArray())
            val historyArr = root.optJSONArray("history") ?: JSONArray()
            val history = buildList {
                for (i in 0 until historyArr.length()) {
                    val obj = historyArr.getJSONObject(i)
                    add(
                        SavedBatch(
                            id = obj.getLong("id"),
                            createdAtMs = obj.optLong("createdAtMs", 0L),
                            mode = parseMode(obj.optString("mode", ScanMode.PAIR.name)),
                            records = decodeRecords(obj.optJSONArray("records") ?: JSONArray())
                        )
                    )
                }
            }
            SavedSession(records, history, mode, twoStep)
        } catch (_: Exception) {
            SavedSession(emptyList(), emptyList(), ScanMode.PAIR, false)
        }
    }

    fun save(
        records: List<ScanRecord>,
        history: List<SavedBatch>,
        mode: ScanMode,
        twoStepEnabled: Boolean
    ) {
        try {
            val historyArr = JSONArray()
            for (batch in history) {
                val obj = JSONObject()
                obj.put("id", batch.id)
                obj.put("createdAtMs", batch.createdAtMs)
                obj.put("mode", batch.mode.name)
                obj.put("records", encodeRecords(batch.records))
                historyArr.put(obj)
            }

            val root = JSONObject()
            root.put("mode", mode.name)
            root.put("twoStep", twoStepEnabled)
            root.put("records", encodeRecords(records))
            root.put("history", historyArr)

            tmpFile.writeText(root.toString(), Charsets.UTF_8)
            if (!tmpFile.renameTo(file)) {
                file.writeText(root.toString(), Charsets.UTF_8)
                tmpFile.delete()
            }
        } catch (_: Exception) {
            // Non-fatal persistence safeguard
        }
    }

    private fun parseMode(name: String): ScanMode =
        ScanMode.entries.firstOrNull { it.name == name } ?: ScanMode.PAIR

    private fun encodeRecords(records: List<ScanRecord>): JSONArray {
        val arr = JSONArray()
        for (rec in records) {
            val obj = JSONObject()
            obj.put("id", rec.id)
            obj.put("timestampMs", rec.timestampMs)
            obj.put("columns", JSONArray(rec.columns))
            arr.put(obj)
        }
        return arr
    }

    private fun decodeRecords(arr: JSONArray): List<ScanRecord> = buildList {
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val colsJson = obj.getJSONArray("columns")
            val cols = buildList {
                for (j in 0 until colsJson.length()) {
                    add(colsJson.getString(j))
                }
            }
            add(
                ScanRecord(
                    id = obj.getLong("id"),
                    columns = cols,
                    timestampMs = obj.optLong("timestampMs", 0L)
                )
            )
        }
    }
}
