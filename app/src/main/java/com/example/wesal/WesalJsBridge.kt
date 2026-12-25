package com.example.wesal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import com.example.R

/**
 * Native Android bridge exposed to Wesal's web frontend as `window.WesalNative`.
 */
class WesalJsBridge(
    private val context: Context,
    private val onRequestNotifPermission: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun syncReminders(remindersJson: String) {
        runCatching {
            WesalNotificationScheduler.syncReminders(context.applicationContext, remindersJson)
        }
    }

    @JavascriptInterface
    fun syncCheckIn(
        intervalDays: Int,
        userName: String,
        partnerName: String,
        age: Int,
        bmi: Double,
        lastCheckInMs: Long
    ) {
        runCatching {
            WesalNotificationScheduler.syncCheckIn(
                context.applicationContext,
                CheckInConfig(
                    intervalDays = intervalDays,
                    userName = userName,
                    partnerName = partnerName,
                    age = age,
                    bmi = bmi,
                    lastCheckInMs = lastCheckInMs
                )
            )
        }
    }

    @JavascriptInterface
    fun showInstantNotification(title: String, body: String, targetView: String) {
        val channel = if (targetView == "plans") {
            WesalNotificationScheduler.CHANNEL_REMINDERS
        } else {
            WesalNotificationScheduler.CHANNEL_CHECKIN
        }
        val notifId = (System.currentTimeMillis() % 100_000L).toInt() + 5000
        WesalNotificationScheduler.showNotification(
            context = context.applicationContext,
            notificationId = notifId,
            channelId = channel,
            title = title,
            body = body,
            targetView = targetView
        )
    }

    @JavascriptInterface
    fun requestNotificationPermission(): String {
        return if (WesalNotificationScheduler.hasNotificationPermission(context)) {
            "granted"
        } else {
            mainHandler.post { onRequestNotifPermission() }
            "requested"
        }
    }

    @JavascriptInterface
    fun getNotificationStatus(): String {
        return if (WesalNotificationScheduler.hasNotificationPermission(context)) "granted" else "denied"
    }

    @JavascriptInterface
    fun openNotificationSettings() {
        mainHandler.post {
            val intent = android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val opened = runCatching { context.startActivity(intent) }.isSuccess
            if (!opened) {
                val fallback = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(fallback) }
            }
        }
    }

    @JavascriptInterface
    fun scheduleTestNotification(delaySeconds: Int) {
        val safeDelay = delaySeconds.coerceIn(1, 60)
        val cfg = WesalPreferences.getCheckInConfig(context.applicationContext)
        val name = cfg.userName.ifBlank { "بطل" }
        val fireAt = System.currentTimeMillis() + (safeDelay * 1000L)
        WesalNotificationScheduler.scheduleSingleReminder(
            context.applicationContext,
            SavedReminder(
                id = 999_000L + (System.currentTimeMillis() % 1000L),
                title = "إشعار تجريبي ناجح يا $name! التنبيهات شغالة حتى لو قفلت التطبيق 🔔",
                timeMs = fireAt
            )
        )
    }

    @JavascriptInterface
    fun shareWhatsApp(message: String) {
        mainHandler.post {
            val whatsappPkg = findInstalledWhatsAppPackage()
            if (whatsappPkg != null) {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    setPackage(whatsappPkg)
                    putExtra(Intent.EXTRA_TEXT, message)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val launched = runCatching { context.startActivity(sendIntent) }.isSuccess
                if (launched) return@post
            }
            // Graceful fallback to wa.me URL in browser, or native share chooser
            val webIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://wa.me/?text=${Uri.encode(message)}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val openedWeb = runCatching { context.startActivity(webIntent) }.isSuccess
            if (!openedWeb) {
                shareText(context.getString(R.string.app_name), message)
            }
        }
    }

    @JavascriptInterface
    fun shareText(title: String, message: String): Boolean {
        return try {
            mainHandler.post {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, title)
                    putExtra(Intent.EXTRA_TEXT, message)
                }
                val chooser = Intent.createChooser(
                    sendIntent,
                    context.getString(R.string.share_chooser_title)
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(chooser) }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun copyToClipboard(text: String): Boolean {
        return try {
            val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
            val clip = ClipData.newPlainText(context.getString(R.string.app_name), text)
            clipboard.setPrimaryClip(clip)
            true
        } catch (_: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun saveStateBackup(stateJson: String) {
        WesalPreferences.saveStateBackup(context.applicationContext, stateJson)
    }

    @JavascriptInterface
    fun getStateBackup(): String {
        return WesalPreferences.getStateBackup(context.applicationContext)
    }

    private fun findInstalledWhatsAppPackage(): String? {
        val pm = context.packageManager
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            val installed = runCatching {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
            }.isSuccess
            if (installed) return pkg
        }
        return null
    }
}
