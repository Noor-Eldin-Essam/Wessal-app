package com.example.wesal

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import java.util.Calendar

object WesalNotificationScheduler {
    const val CHANNEL_REMINDERS = "wesal_reminders"
    const val CHANNEL_CHECKIN = "wesal_checkin"

    const val EXTRA_TYPE = "wesal_notif_type"
    const val EXTRA_REMINDER_ID = "wesal_reminder_id"
    const val EXTRA_TITLE = "wesal_notif_title"
    const val EXTRA_BODY = "wesal_notif_body"
    const val EXTRA_TARGET_VIEW = "wesal_target_view"

    const val TYPE_REMINDER = "reminder"
    const val TYPE_CHECKIN = "checkin"

    private const val CHECKIN_REQUEST_CODE = 900_001
    private const val MAX_TRACKED_REMINDERS = 64

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val remindersChannel = NotificationChannel(
            CHANNEL_REMINDERS,
            context.getString(R.string.notif_channel_reminders_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notif_channel_reminders_desc)
            enableLights(true)
            lightColor = Color.parseColor("#E11D48")
            enableVibration(true)
        }

        val checkInChannel = NotificationChannel(
            CHANNEL_CHECKIN,
            context.getString(R.string.notif_channel_checkin_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notif_channel_checkin_desc)
            enableLights(true)
            lightColor = Color.parseColor("#FBBF24")
            enableVibration(true)
        }

        manager.createNotificationChannel(remindersChannel)
        manager.createNotificationChannel(checkInChannel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun syncReminders(context: Context, remindersJson: String) {
        ensureChannels(context)
        val oldReminders = WesalPreferences.getReminders(context)
        val alarmManager = context.getSystemService(AlarmManager::class.java)

        // Cancel previously scheduled alarms that might have been removed
        oldReminders.forEach { old ->
            alarmManager?.cancel(reminderPendingIntent(context, old.id, old.title))
        }

        WesalPreferences.saveReminders(context, remindersJson)
        val newReminders = WesalPreferences.getReminders(context)
            .filter { it.timeMs > System.currentTimeMillis() + 1_000L }
            .sortedBy { it.timeMs }
            .take(MAX_TRACKED_REMINDERS)

        newReminders.forEach { reminder ->
            scheduleSingleReminder(context, reminder)
        }
    }

    fun scheduleSingleReminder(context: Context, reminder: SavedReminder) {
        if (reminder.timeMs <= System.currentTimeMillis()) return
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = reminderPendingIntent(context, reminder.id, reminder.title)
        runCatching {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.timeMs, pi)
        }
    }

    fun syncCheckIn(context: Context, config: CheckInConfig) {
        ensureChannels(context)
        WesalPreferences.saveCheckInConfig(context, config)

        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = checkInPendingIntent(context)
        alarmManager.cancel(pi)

        if (config.intervalDays <= 0) return

        val now = System.currentTimeMillis()
        val intervalMs = config.intervalDays * 24L * 60L * 60L * 1000L
        val nextTime = if (config.lastCheckInMs > 0L) {
            val candidate = config.lastCheckInMs + intervalMs
            if (candidate > now + 60_000L) candidate else computeNextEveningTime(now, config.intervalDays)
        } else {
            computeNextEveningTime(now, config.intervalDays)
        }

        runCatching {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTime, pi)
        }
    }

    fun scheduleNextCheckInAfterFire(context: Context) {
        val cfg = WesalPreferences.getCheckInConfig(context)
        if (cfg.intervalDays <= 0) return
        val now = System.currentTimeMillis()
        WesalPreferences.updateCheckInLastMs(context, now)
        val updated = cfg.copy(lastCheckInMs = now)
        syncCheckIn(context, updated)
    }

    fun restoreAllAlarms(context: Context) {
        ensureChannels(context)
        val now = System.currentTimeMillis()
        val upcoming = WesalPreferences.getReminders(context).filter { it.timeMs > now }
        upcoming.forEach { scheduleSingleReminder(context, it) }

        val cfg = WesalPreferences.getCheckInConfig(context)
        if (cfg.intervalDays > 0) {
            syncCheckIn(context, cfg)
        }
    }

    fun showNotification(
        context: Context,
        notificationId: Int,
        channelId: String,
        title: String,
        body: String,
        targetView: String
    ) {
        ensureChannels(context)
        if (!hasNotificationPermission(context)) return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_TARGET_VIEW, targetView)
        }
        val contentPi = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val largeIcon = runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.wesal_splash_logo)
        }.getOrNull()

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notif_wesal)
            .setColor(Color.parseColor("#E11D48"))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .setPriority(
                if (channelId == CHANNEL_REMINDERS) NotificationCompat.PRIORITY_HIGH
                else NotificationCompat.PRIORITY_DEFAULT
            )

        if (largeIcon != null) {
            builder.setLargeIcon(largeIcon)
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        }
    }

    fun buildPersonalizedCheckInMessage(config: CheckInConfig): Pair<String, String> {
        val name = config.userName.ifBlank { "بطل" }
        val partner = if (config.partnerName.isNotBlank()) " و${config.partnerName}" else ""
        val messages = listOf(
            "أهلاً يا $name ❤️ طمنا عليك النهاردة! عملت تمرين كيجل الـ 3 دقايق بتاعك ولا لسه؟",
            "إزيك يا $name؟ همسة سريعة ليك$partner: لمسة دافية أو رسالة شغف في نص اليوم بتكسر الروتين قبل بالليل!",
            "يا $name ✨ حسب بياناتك (عمر ${config.age} ومؤشر ${config.bmi})، جرب النهاردة تسحب كارت من «تحديات» أو تلف «عجلة الوضعيات»!",
            "مساء الشغف يا $name 🔥 متنساش تدي لنفسك وشريكك 15 دقيقة بدون موبايلات الليلة.. هتفرق جداً!"
        )
        val body = messages.random()
        return "وِصَال | أهلاً يا $name ❤️" to body
    }

    private fun reminderPendingIntent(context: Context, id: Long, title: String): PendingIntent {
        val intent = Intent(context, WesalNotificationReceiver::class.java).apply {
            putExtra(EXTRA_TYPE, TYPE_REMINDER)
            putExtra(EXTRA_REMINDER_ID, id)
            putExtra(EXTRA_TITLE, "وِصَال | جه ميعاد خطتكم! 🔔")
            putExtra(EXTRA_BODY, title)
            putExtra(EXTRA_TARGET_VIEW, "plans")
        }
        val requestCode = (id % Int.MAX_VALUE).toInt().let { if (it == 0) 1 else it }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun checkInPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, WesalNotificationReceiver::class.java).apply {
            putExtra(EXTRA_TYPE, TYPE_CHECKIN)
            putExtra(EXTRA_TARGET_VIEW, "home")
        }
        return PendingIntent.getBroadcast(
            context,
            CHECKIN_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun computeNextEveningTime(nowMs: Long, daysAhead: Int): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 19)
            set(Calendar.MINUTE, 30)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMs + 60_000L) {
            cal.add(Calendar.DAY_OF_YEAR, daysAhead.coerceAtLeast(1))
        }
        return cal.timeInMillis
    }
}
