package com.zoya.ai.data

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.zoya.ai.model.CareReminder
import com.zoya.ai.service.DailyCareReminderReceiver
import java.util.Calendar
import java.util.TimeZone

data class ReminderScheduleOutcome(
    val scheduled: Boolean,
    val message: String
)

object DailyCareScheduler {

    const val EXTRA_REMINDER_ID = "extra_reminder_id"
    const val EXTRA_REMINDER_TITLE = "extra_reminder_title"
    const val EXTRA_REMINDER_MESSAGE = "extra_reminder_message"
    const val EXTRA_REMINDER_TYPE = "extra_reminder_type"
    const val EXTRA_REPEAT_MINUTES = "extra_repeat_minutes"

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun scheduleReminder(context: Context, reminder: CareReminder): ReminderScheduleOutcome {
        if (!reminder.enabled) {
            cancelReminder(context, reminder.id)
            return ReminderScheduleOutcome(true, "Reminder paused.")
        }

        if (!hasNotificationPermission(context)) {
            return ReminderScheduleOutcome(
                scheduled = false,
                message = "Saved in Daily Care, but Android Notifications permission is off. Allow notifications to get alerts."
            )
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return ReminderScheduleOutcome(false, "AlarmManager is unavailable on this device.")

        val triggerAtMillis = computeNextTriggerMillis(
            timeLabel = reminder.timeLabel,
            dateLabel = reminder.dateLabel,
            repeatMinutes = reminder.repeatMinutes,
            nowMillis = System.currentTimeMillis()
        )

        val pendingIntent = buildPendingIntent(context, reminder)
        return try {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            val cadence = if (reminder.repeatMinutes > 0) {
                "every ${reminder.repeatMinutes} min"
            } else if (reminder.dateLabel.isNotBlank()) {
                "${reminder.dateLabel} at ${reminder.timeLabel}"
            } else {
                "daily around ${reminder.timeLabel}"
            }
            ReminderScheduleOutcome(
                scheduled = true,
                message = "Reminder & notification confirmed ($cadence)."
            )
        } catch (ex: SecurityException) {
            ReminderScheduleOutcome(
                scheduled = false,
                message = "Android restricted scheduling background alarm: ${ex.message ?: "SecurityException"}"
            )
        }
    }

    fun cancelReminder(context: Context, reminderId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, DailyCareReminderReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context,
            reminderId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pending)
    }

    private fun buildPendingIntent(context: Context, reminder: CareReminder): PendingIntent {
        val intent = Intent(context, DailyCareReminderReceiver::class.java).apply {
            putExtra(EXTRA_REMINDER_ID, reminder.id)
            putExtra(EXTRA_REMINDER_TITLE, reminder.title)
            putExtra(EXTRA_REMINDER_MESSAGE, reminder.message)
            putExtra(EXTRA_REMINDER_TYPE, reminder.type.name)
            putExtra(EXTRA_REPEAT_MINUTES, reminder.repeatMinutes)
        }
        return PendingIntent.getBroadcast(
            context,
            reminder.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun computeNextTriggerMillis(
        timeLabel: String,
        dateLabel: String,
        repeatMinutes: Int,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        if (repeatMinutes > 0) {
            return nowMillis + repeatMinutes.coerceIn(1, 1440) * 60_000L
        }

        val normalized = DailyCareStore.normalizeTimeLabel(timeLabel, "09:00")
        val parts = normalized.split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull() ?: 9
        val minute = parts.getOrNull(1)?.toIntOrNull() ?: 0

        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
        }

        val dateMatch = Regex("^(\\d{2})-(\\d{2})$").find(dateLabel.trim())
        if (dateMatch != null) {
            val month = (dateMatch.groupValues[1].toIntOrNull() ?: 1).coerceIn(1, 12) - 1
            val day = (dateMatch.groupValues[2].toIntOrNull() ?: 1).coerceIn(1, 31)
            cal.set(Calendar.MONTH, month)
            cal.set(Calendar.DAY_OF_MONTH, day)
            if (cal.timeInMillis <= nowMillis) {
                cal.add(Calendar.YEAR, 1)
            }
            return cal.timeInMillis
        }

        if (cal.timeInMillis <= nowMillis) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }
}
