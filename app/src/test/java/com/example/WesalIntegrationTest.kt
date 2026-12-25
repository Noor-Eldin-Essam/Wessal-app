package com.example

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.wesal.CheckInConfig
import com.example.wesal.WesalAssetLoader
import com.example.wesal.WesalBootReceiver
import com.example.wesal.WesalNotificationScheduler
import com.example.wesal.WesalPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WesalIntegrationTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `app metadata matches wesal requirements`() {
        assertEquals("com.wesal.app", context.packageName)
        assertEquals("وِصَال", context.getString(R.string.app_name))

        val activityInfo = context.packageManager.getActivityInfo(
            android.content.ComponentName(context, MainActivity::class.java),
            0
        )
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activityInfo.screenOrientation)
    }

    @Test
    fun `asset loader serves bundled offline web files and blocks traversal`() {
        val indexResp = WesalAssetLoader.intercept(
            context,
            Uri.parse("https://appassets.androidplatform.net/assets/www/index.html")
        )
        assertNotNull("Expected index.html to be served locally", indexResp)
        assertEquals("text/html", indexResp?.mimeType)
        assertEquals("UTF-8", indexResp?.encoding)
        val html = indexResp?.data?.bufferedReader()?.use { it.readText() }.orEmpty()
        assertTrue("Expected Wesal title in bundled HTML", html.contains("وِصَال"))
        assertTrue("Expected zero Tailwind CDN", !html.contains("cdn.tailwindcss.com"))
        assertTrue("Expected zero Google Fonts CDN", !html.contains("fonts.googleapis.com"))

        val cssResp = WesalAssetLoader.intercept(
            context,
            Uri.parse("https://appassets.androidplatform.net/assets/www/styles/tailwind.css")
        )
        assertNotNull(cssResp)
        assertEquals("text/css", cssResp?.mimeType)
        cssResp?.data?.close()

        val fontResp = WesalAssetLoader.intercept(
            context,
            Uri.parse("https://appassets.androidplatform.net/assets/www/fonts/cairo-700.ttf")
        )
        assertNotNull(fontResp)
        assertEquals("font/ttf", fontResp?.mimeType)
        fontResp?.data?.close()

        val blockedTraversal = WesalAssetLoader.intercept(
            context,
            Uri.parse("https://appassets.androidplatform.net/assets/www/../secret.txt")
        )
        assertNull("Path traversal must be blocked", blockedTraversal)

        val ignoredExternal = WesalAssetLoader.intercept(
            context,
            Uri.parse("https://example.com/assets/www/index.html")
        )
        assertNull("External hosts must not be intercepted", ignoredExternal)
    }

    @Test
    fun `preferences persist and remove reminders and check-in config`() {
        val futureMs = System.currentTimeMillis() + 3_600_000L
        val json = """[{"id":101,"title":"سهرة الخميس","timeMs":$futureMs},{"id":102,"title":"مساج دافيء","timeMs":${futureMs + 1000}}]"""
        WesalPreferences.saveReminders(context, json)
        val loaded = WesalPreferences.getReminders(context)
        assertEquals(2, loaded.size)
        assertEquals("سهرة الخميس", loaded[0].title)

        WesalPreferences.removeReminderById(context, 101L)
        val afterDelete = WesalPreferences.getReminders(context)
        assertEquals(1, afterDelete.size)
        assertEquals(102L, afterDelete[0].id)

        val cfg = CheckInConfig(
            intervalDays = 2,
            userName = "أحمد",
            partnerName = "سارة",
            age = 31,
            bmi = 24.5,
            lastCheckInMs = futureMs
        )
        WesalPreferences.saveCheckInConfig(context, cfg)
        val restored = WesalPreferences.getCheckInConfig(context)
        assertEquals(2, restored.intervalDays)
        assertEquals("أحمد", restored.userName)
        assertEquals("سارة", restored.partnerName)
        assertEquals(31, restored.age)

        val backup = """{"role":"wife","himScore":20}"""
        WesalPreferences.saveStateBackup(context, backup)
        assertEquals(backup, WesalPreferences.getStateBackup(context))
    }

    @Test
    fun `notification channels and boot receiver work cleanly`() {
        WesalNotificationScheduler.ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        assertNotNull(nm.getNotificationChannel(WesalNotificationScheduler.CHANNEL_REMINDERS))
        assertNotNull(nm.getNotificationChannel(WesalNotificationScheduler.CHANNEL_CHECKIN))

        val (title, body) = WesalNotificationScheduler.buildPersonalizedCheckInMessage(
            CheckInConfig(1, "كريم", "منى", 29, 23.2, 0L)
        )
        assertTrue(title.contains("كريم"))
        assertTrue(body.contains("كريم"))

        // Verify BootReceiver handles BOOT_COMPLETED without throwing
        WesalBootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
    }
}
