package dev.macroid.filedrop

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class FileTransferHistoryEntry(
    val filename: String,
    val kind: Kind,
    val recordedAtMs: Long
) {
    enum class Kind {
        RECEIVED,
        SENT,
        DELIVERED,
        DECLINED,
        CANCELLED,
        FAILED
    }

    fun summary(): String = when (kind) {
        Kind.RECEIVED -> "Received $filename"
        Kind.SENT -> "Sent $filename"
        Kind.DELIVERED -> "$filename received by the Mac"
        Kind.DECLINED -> "Declined $filename"
        Kind.CANCELLED -> "Cancelled $filename"
        Kind.FAILED -> "Failed $filename"
    }
}

class FileTransferHistory(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun entries(): List<FileTransferHistoryEntry> {
        val raw = prefs.getString(KEY, "[]") ?: "[]"
        val array = runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
        val items = mutableListOf<FileTransferHistoryEntry>()
        for (index in 0 until array.length()) {
            val obj = array.optJSONObject(index) ?: continue
            val filename = obj.optString("filename")
            val kind = runCatching { FileTransferHistoryEntry.Kind.valueOf(obj.optString("kind")) }.getOrNull()
            val recordedAt = obj.optLong("recordedAtMs")
            if (filename.isBlank() || kind == null) continue
            items += FileTransferHistoryEntry(filename, kind, recordedAt)
        }
        return items
    }

    fun record(filename: String, kind: FileTransferHistoryEntry.Kind, atMs: Long = System.currentTimeMillis()) {
        val trimmed = filename.trim()
        if (trimmed.isEmpty()) return
        val next = mutableListOf(FileTransferHistoryEntry(trimmed, kind, atMs))
        next += entries()
        val capped = next.take(CAPACITY)
        val array = JSONArray()
        for (entry in capped) {
            array.put(
                JSONObject()
                    .put("filename", entry.filename)
                    .put("kind", entry.kind.name)
                    .put("recordedAtMs", entry.recordedAtMs)
            )
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    companion object {
        const val CAPACITY = 30
        private const val PREFS = "macroid.file.history"
        private const val KEY = "entries"
    }
}
