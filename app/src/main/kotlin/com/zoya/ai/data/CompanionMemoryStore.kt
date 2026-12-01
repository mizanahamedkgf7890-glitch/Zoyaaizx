package com.zoya.ai.data

import android.content.Context
import com.zoya.ai.model.CompanionMemoryState
import org.json.JSONArray

class CompanionMemoryStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun load(): CompanionMemoryState {
        val memoryEnabled = prefs.getBoolean(KEY_MEMORY_ENABLED, true)
        val wakeEnabled = prefs.getBoolean(KEY_WAKE_ENABLED, true)
        val userName = prefs.getString(KEY_USER_NAME, "Rehan Boss")
            ?.trim()
            ?.ifEmpty { "Rehan Boss" }
            ?.take(48)
            ?: "Rehan Boss"
        val favoriteMusic = prefs.getString(KEY_FAV_MUSIC, "")?.trim()?.take(80).orEmpty()
        val codingFocus = prefs.getString(KEY_CODING_FOCUS, "")?.trim()?.take(80).orEmpty()
        val notesJson = prefs.getString(KEY_NOTES_JSON, "[]").orEmpty()
        val notes = parseNotes(notesJson)

        return CompanionMemoryState(
            memoryEnabled = memoryEnabled,
            wakeGreetingEnabled = wakeEnabled,
            userName = userName,
            favoriteMusic = favoriteMusic,
            codingFocus = codingFocus,
            notes = notes
        )
    }

    fun setMemoryEnabled(enabled: Boolean): CompanionMemoryState {
        prefs.edit().putBoolean(KEY_MEMORY_ENABLED, enabled).apply()
        return load()
    }

    fun setWakeGreetingEnabled(enabled: Boolean): CompanionMemoryState {
        prefs.edit().putBoolean(KEY_WAKE_ENABLED, enabled).apply()
        return load()
    }

    fun updateProfileFields(
        userName: String,
        favoriteMusic: String,
        codingFocus: String
    ): CompanionMemoryState {
        prefs.edit()
            .putString(KEY_USER_NAME, userName.trim().take(48).ifEmpty { "Rehan Boss" })
            .putString(KEY_FAV_MUSIC, favoriteMusic.trim().take(80))
            .putString(KEY_CODING_FOCUS, codingFocus.trim().take(80))
            .apply()
        return load()
    }

    fun addApprovedNote(fact: String): CompanionMemoryState {
        val clean = fact.trim().take(140)
        if (clean.isEmpty()) return load()
        val existing = load().notes.filterNot { it.equals(clean, ignoreCase = true) }
        val updated = (listOf(clean) + existing).take(MAX_NOTES)
        saveNotes(updated)
        prefs.edit().putBoolean(KEY_MEMORY_ENABLED, true).apply()
        return load()
    }

    fun removeNoteAt(index: Int): CompanionMemoryState {
        val current = load().notes.toMutableList()
        if (index in current.indices) {
            current.removeAt(index)
            saveNotes(current)
        }
        return load()
    }

    fun clearAllMemories(): CompanionMemoryState {
        prefs.edit()
            .putString(KEY_FAV_MUSIC, "")
            .putString(KEY_CODING_FOCUS, "")
            .putString(KEY_NOTES_JSON, "[]")
            .apply()
        return load()
    }

    private fun saveNotes(notes: List<String>) {
        val array = JSONArray()
        notes.take(MAX_NOTES).forEach { array.put(it) }
        prefs.edit().putString(KEY_NOTES_JSON, array.toString()).apply()
    }

    private fun parseNotes(rawJson: String): List<String> {
        return try {
            val array = JSONArray(rawJson)
            buildList {
                for (i in 0 until array.length()) {
                    val value = array.optString(i, "").trim()
                    if (value.isNotEmpty()) add(value.take(140))
                }
            }.take(MAX_NOTES)
        } catch (_: Exception) {
            emptyList()
        }
    }

    companion object {
        private const val PREFS_NAME = "zoya_companion_memory_prefs"
        private const val KEY_MEMORY_ENABLED = "memory_enabled"
        private const val KEY_WAKE_ENABLED = "wake_greeting_enabled"
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_FAV_MUSIC = "favorite_music"
        private const val KEY_CODING_FOCUS = "coding_focus"
        private const val KEY_NOTES_JSON = "saved_notes_json"
        private const val MAX_NOTES = 8
    }
}
