package com.kalsu.relive.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ChatMessage(
    val id: Long,
    val author: String,
    val text: String,
    val timestamp: Long
)

/** Persistent local conversation store. Messages remain available after app restarts. */
class ChatStore(context: Context) {
    private val prefs = SecurePreferences.open(context, "relive_chat")
    @Volatile private var corruptionDetected = prefs.getBoolean(CORRUPT_KEY, false)

    val isCorrupted: Boolean
        get() = corruptionDetected || prefs.getBoolean(CORRUPT_KEY, false)

    val hasCorruptBackup: Boolean
        get() = prefs.contains(CORRUPT_BACKUP_KEY)

    @Synchronized
    fun load(): List<ChatMessage> {
        if (isCorrupted) return emptyList()
        return when (val snapshot = readSnapshot(prefs.getString(KEY_MESSAGES, null), ::decode)) {
            SnapshotRead.Empty -> emptyList()
            is SnapshotRead.Valid -> snapshot.value
            is SnapshotRead.Corrupt -> {
                preserveCorruptSnapshot(snapshot.raw)
                emptyList()
            }
        }
    }

    private fun decode(raw: String): List<ChatMessage> {
        val array = JSONArray(raw)
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                add(ChatMessage(
                    id = item.optLong("id"),
                    author = item.optString("author"),
                    text = item.optString("text"),
                    timestamp = item.optLong("timestamp")
                ))
            }
        }
    }

    private fun preserveCorruptSnapshot(raw: String) {
        corruptionDetected = true
        // Keep the original encrypted value and a second copy for recovery.
        prefs.edit()
            .putString(CORRUPT_BACKUP_KEY, raw)
            .putBoolean(CORRUPT_KEY, true)
            .commit()
    }

    @Synchronized
    fun append(author: String, text: String): ChatMessage {
        val existing = load()
        check(!isCorrupted) { CORRUPTION_MESSAGE }
        val now = System.currentTimeMillis()
        val message = ChatMessage(
            id = maxOf(now, (existing.lastOrNull()?.id ?: 0L) + 1L),
            author = author,
            text = text.trim(),
            timestamp = now
        )
        val messages = (existing + message).takeLast(MAX_MESSAGES)
        val array = JSONArray()
        messages.forEach { item ->
            array.put(JSONObject()
                .put("id", item.id)
                .put("author", item.author)
                .put("text", item.text)
                .put("timestamp", item.timestamp))
        }
        prefs.edit().putString(KEY_MESSAGES, array.toString()).apply()
        return message
    }

    /** Explicitly clears both the active snapshot and its recovery copy. */
    @Synchronized
    fun clear() {
        val saved = prefs.edit()
            .remove(KEY_MESSAGES)
            .remove(CORRUPT_BACKUP_KEY)
            .remove(CORRUPT_KEY)
            .commit()
        check(saved) { "Impossible de réinitialiser l'historique de conversation." }
        corruptionDetected = false
    }

    companion object {
        private const val KEY_MESSAGES = "messages_json"
        private const val CORRUPT_KEY = "messages_json_corrupt"
        private const val CORRUPT_BACKUP_KEY = "messages_json_corrupt_backup"
        private const val MAX_MESSAGES = 1000
        private const val CORRUPTION_MESSAGE = "L'historique de conversation est illisible. Aucune écriture n'a été effectuée."
    }
}
