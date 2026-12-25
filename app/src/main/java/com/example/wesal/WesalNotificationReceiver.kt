package com.example.wesal

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receives scheduled reminder and personalized check-in alarms even when the app is closed.
 */
class WesalNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val type = intent.getStringExtra(WesalNotificationScheduler.EXTRA_TYPE) ?: return

        when (type) {
            WesalNotificationScheduler.TYPE_REMINDER -> {
                val reminderId = intent.getLongExtra(WesalNotificationScheduler.EXTRA_REMINDER_ID, 0L)
                val cfg = WesalPreferences.getCheckInConfig(context)
                val name = cfg.userName.ifBlank { "بطل" }
                val title = "وِصَال | يا $name جه الميعاد! 🔔"
                val body = intent.getStringExtra(WesalNotificationScheduler.EXTRA_BODY)
                    ?: "جه ميعاد خطتكم في وِصَال"
                val notifId = ((reminderId % 100_000L).toInt()).let { if (it <= 0) 2001 else it }

                WesalNotificationScheduler.showNotification(
                    context = context,
                    notificationId = notifId,
                    channelId = WesalNotificationScheduler.CHANNEL_REMINDERS,
                    title = title,
                    body = body,
                    targetView = "plans"
                )
                if (reminderId > 0L) {
                    WesalPreferences.removeReminderById(context, reminderId)
                }
            }

            WesalNotificationScheduler.TYPE_CHECKIN -> {
                val cfg = WesalPreferences.getCheckInConfig(context)
                if (cfg.intervalDays <= 0) return
                val (title, body) = WesalNotificationScheduler.buildPersonalizedCheckInMessage(cfg)
                WesalNotificationScheduler.showNotification(
                    context = context,
                    notificationId = 900_002,
                    channelId = WesalNotificationScheduler.CHANNEL_CHECKIN,
                    title = title,
                    body = body,
                    targetView = "home"
                )
                WesalNotificationScheduler.scheduleNextCheckInAfterFire(context)
            }
        }
    }
}
