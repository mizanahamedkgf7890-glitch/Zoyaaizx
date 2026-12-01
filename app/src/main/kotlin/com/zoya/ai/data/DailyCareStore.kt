package com.zoya.ai.data

import android.content.Context
import com.zoya.ai.model.CareReminder
import com.zoya.ai.model.CareReminderType
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class DailyCareStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadReminders(): List<CareReminder> {
        val raw = prefs.getString(KEY_REMINDERS, null) ?: return emptyList()
        return deserializeReminders(raw)
    }

    fun saveReminders(reminders: List<CareReminder>): List<CareReminder> {
        val sanitized = reminders.take(MAX_REMINDERS)
        prefs.edit().putString(KEY_REMINDERS, serializeReminders(sanitized)).apply()
        return sanitized
    }

    fun addOrUpdateConfirmedReminder(
        type: CareReminderType,
        title: String,
        message: String,
        timeLabel: String,
        dateLabel: String,
        repeatMinutes: Int
    ): Pair<CareReminder, List<CareReminder>> {
        val current = loadReminders().toMutableList()
        val created = CareReminder(
            id = UUID.randomUUID().toString(),
            type = type,
            title = title.trim().ifEmpty { type.defaultTitle }.take(80),
            message = message.trim().ifEmpty { type.defaultMessage }.take(200),
            timeLabel = normalizeTimeLabel(timeLabel, type.defaultTime),
            dateLabel = dateLabel.trim().take(16),
            repeatMinutes = repeatMinutes.coerceIn(0, 1440),
            enabled = true
        )
        current.add(0, created)
        val saved = saveReminders(current)
        return created to saved
    }

    fun setReminderEnabled(id: String, enabled: Boolean): Pair<CareReminder?, List<CareReminder>> {
        var target: CareReminder? = null
        val updated = loadReminders().map { item ->
            if (item.id == id) {
                val next = item.copy(enabled = enabled)
                target = next
                next
            } else {
                item
            }
        }
        return target to saveReminders(updated)
    }

    fun removeReminder(id: String): List<CareReminder> {
        val updated = loadReminders().filterNot { it.id == id }
        return saveReminders(updated)
    }

    companion object {
        private const val PREFS_NAME = "zoya_daily_care_prefs"
        private const val KEY_REMINDERS = "daily_care_reminders_json"
        private const val MAX_REMINDERS = 25

        fun normalizeTimeLabel(raw: String, fallback: String = "09:00"): String {
            val match = Regex("(\\d{1,2})[:.](\\d{2})").find(raw.trim()) ?: return fallback
            val hh = match.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: return fallback
            val mm = match.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: return fallback
            return String.format("%02d:%02d", hh, mm)
        }

        fun serializeReminders(reminders: List<CareReminder>): String {
            val array = JSONArray()
            reminders.forEach { r ->
                array.put(
                    JSONObject()
                        .put("id", r.id)
                        .put("type", r.type.name)
                        .put("title", r.title)
                        .put("message", r.message)
                        .put("timeLabel", r.timeLabel)
                        .put("dateLabel", r.dateLabel)
                        .put("repeatMinutes", r.repeatMinutes)
                        .put("enabled", r.enabled)
                )
            }
            return array.toString()
        }

        fun deserializeReminders(json: String): List<CareReminder> {
            return try {
                val arr = JSONArray(json)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id", "").trim()
                        val typeName = obj.optString("type", "")
                        val type = CareReminderType.entries.firstOrNull { it.name == typeName }
                            ?: CareReminderType.MOTIVATION
                        if (id.isNotEmpty()) {
                            add(
                                CareReminder(
                                    id = id,
                                    type = type,
                                    title = obj.optString("title", type.defaultTitle),
                                    message = obj.optString("message", type.defaultMessage),
                                    timeLabel = normalizeTimeLabel(obj.optString("timeLabel", type.defaultTime), type.defaultTime),
                                    dateLabel = obj.optString("dateLabel", ""),
                                    repeatMinutes = obj.optInt("repeatMinutes", 0).coerceIn(0, 1440),
                                    enabled = obj.optBoolean("enabled", true)
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
