package com.zoya.ai.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.zoya.ai.MainActivity
import com.zoya.ai.R
import com.zoya.ai.data.DailyCareScheduler
import com.zoya.ai.data.DailyCareStore

class DailyCareReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null) return
        val reminderId = intent.getStringExtra(DailyCareScheduler.EXTRA_REMINDER_ID).orEmpty()
        val title = intent.getStringExtra(DailyCareScheduler.EXTRA_REMINDER_TITLE).orEmpty()
            .ifBlank { "Zoya Daily Care" }
        val message = intent.getStringExtra(DailyCareScheduler.EXTRA_REMINDER_MESSAGE).orEmpty()
            .ifBlank { "Aap apna khayal rakh rahe ho na? Thoda paani pee lo!" }

        val hasNotifPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        if (hasNotifPermission) {
            ensureChannel(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val openPending = PendingIntent.getActivity(
                context,
                reminderId.hashCode(),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("ZOYA AI · $title")
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(openPending)
                .build()

            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            try {
                manager?.notify(4500 + (reminderId.hashCode() and 0x0FFF), notification)
            } catch (_: SecurityException) {
            }
        }

        // Reschedule recurring daily or interval reminder if still enabled
        if (reminderId.isNotEmpty()) {
            val saved = DailyCareStore(context).loadReminders().firstOrNull { it.id == reminderId }
            if (saved != null && saved.enabled) {
                DailyCareScheduler.scheduleReminder(context, saved)
            }
        }
    }

    private fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "ZOYA Daily Care & Check-Ins",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "User-approved morning greetings, evening check-ins, water/break reminders, and birthdays"
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "zoya_daily_care_channel"
    }
}
