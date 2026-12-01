package com.kalsu.relive.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ReliveMemory(
    val id: Long,
    val text: String,
    val createdAt: Long,
    val category: String = MemoryCategories.GENERAL
)

object MemoryCategories {
    const val IDENTITY = "identity"
    const val PREFERENCES = "preferences"
    const val PROJECTS = "projects"
    const val IMPORTANT = "important"
    const val GENERAL = "general"

    val all = setOf(IDENTITY, PREFERENCES, PROJECTS, IMPORTANT, GENERAL)

    fun normalize(value: String): String = value.takeIf { it in all } ?: GENERAL
}

class MemoryStore(context: Context) {
    private val prefs = SecurePreferences.open(context, "relive_memories")
    @Volatile private var corruptionDetected = prefs.getBoolean(CORRUPT_KEY, false)

    val isCorrupted: Boolean
        get() = corruptionDetected || prefs.getBoolean(CORRUPT_KEY, false)

    val hasCorruptBackup: Boolean
        get() = prefs.contains(CORRUPT_BACKUP_KEY)

    @Synchronized
    fun load(): List<ReliveMemory> {
        if (isCorrupted) return emptyList()
        return when (val snapshot = readSnapshot(prefs.getString(KEY, null), ::decode)) {
            SnapshotRead.Empty -> emptyList()
            is SnapshotRead.Valid -> snapshot.value
            is SnapshotRead.Corrupt -> {
                preserveCorruptSnapshot(snapshot.raw)
                emptyList()
            }
        }
    }

    private fun decode(raw: String): List<ReliveMemory> {
        val array = JSONArray(raw)
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(ReliveMemory(
                    id = item.optLong("id"),
                    text = item.optString("text"),
                    createdAt = item.optLong("createdAt"),
                    category = MemoryCategories.normalize(item.optString("category", MemoryCategories.GENERAL))
                ))
            }
        }
    }

    private fun preserveCorruptSnapshot(raw: String) {
        corruptionDetected = true
        // The original key is deliberately left untouched. A second encrypted
        // copy gives a recovery path before the user chooses an explicit reset.
        prefs.edit()
            .putString(CORRUPT_BACKUP_KEY, raw)
            .putBoolean(CORRUPT_KEY, true)
            .commit()
    }

    @Synchronized
    fun add(text: String, category: String = MemoryCategories.GENERAL): ReliveMemory {
        require(text.isNotBlank()) { "Le souvenir ne peut pas être vide." }
        val existing = load()
        check(!isCorrupted) { CORRUPTION_MESSAGE }
        val now = System.currentTimeMillis()
        val item = ReliveMemory(
            id = maxOf(now, (existing.lastOrNull()?.id ?: 0L) + 1L),
            text = text.trim(),
            createdAt = now,
            category = MemoryCategories.normalize(category)
        )
        val next = (existing + item).takeLast(MAX_ITEMS)
        val array = JSONArray()
        next.forEach { memory ->
            array.put(JSONObject().put("id", memory.id).put("text", memory.text).put("createdAt", memory.createdAt)
                .put("category", memory.category))
        }
        prefs.edit().putString(KEY, array.toString()).apply()
        return item
    }

    @Synchronized
    fun delete(id: Long) {
        val existing = load()
        check(!isCorrupted) { CORRUPTION_MESSAGE }
        val array = JSONArray()
        existing.filterNot { it.id == id }.forEach { memory ->
            array.put(JSONObject().put("id", memory.id).put("text", memory.text)
                .put("createdAt", memory.createdAt).put("category", memory.category))
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    /** Explicitly clears both the active snapshot and its recovery copy. */
    @Synchronized
    fun clear() {
        val saved = prefs.edit()
            .remove(KEY)
            .remove(CORRUPT_BACKUP_KEY)
            .remove(CORRUPT_KEY)
            .commit()
        check(saved) { "Impossible de réinitialiser le stockage des souvenirs." }
        corruptionDetected = false
    }

    companion object {
        private const val KEY = "saved_memories"
        private const val CORRUPT_KEY = "saved_memories_corrupt"
        private const val CORRUPT_BACKUP_KEY = "saved_memories_corrupt_backup"
        private const val MAX_ITEMS = 500
        private const val CORRUPTION_MESSAGE = "Le stockage des souvenirs est illisible. Aucune écriture n'a été effectuée."
    }
}
