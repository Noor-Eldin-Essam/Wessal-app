package com.example.wesal

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

data class SavedReminder(
    val id: Long,
    val title: String,
    val timeMs: Long
)

data class CheckInConfig(
    val intervalDays: Int,
    val userName: String,
    val partnerName: String,
    val age: Int,
    val bmi: Double,
    val lastCheckInMs: Long
)

/**
 * Local-only SharedPreferences storage used for:
 * 1) Persisting scheduled alarm metadata so BootReceiver restores them without opening WebView.
 * 2) Keeping a safe local backup mirror of Wesal's LocalStorage state (never uploaded anywhere).
 */
object WesalPreferences {
    private const val PREFS_NAME = "wesal_native_prefs"
    private const val KEY_REMINDERS_JSON = "reminders_json"
    private const val KEY_CHECKIN_DAYS = "checkin_days"
    private const val KEY_CHECKIN_NAME = "checkin_name"
    private const val KEY_CHECKIN_PARTNER = "checkin_partner"
    private const val KEY_CHECKIN_AGE = "checkin_age"
    private const val KEY_CHECKIN_BMI = "checkin_bmi"
    private const val KEY_CHECKIN_LAST_MS = "checkin_last_ms"
    private const val KEY_STATE_BACKUP = "state_backup_json"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveReminders(context: Context, json: String) {
        prefs(context).edit().putString(KEY_REMINDERS_JSON, json).apply()
    }

    fun getReminders(context: Context): List<SavedReminder> {
        val raw = prefs(context).getString(KEY_REMINDERS_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optLong("id", -1L)
                    val title = obj.optString("title", "").trim()
                    val timeMs = obj.optLong("timeMs", 0L)
                    if (id > 0L && title.isNotEmpty() && timeMs > 0L) {
                        add(SavedReminder(id, title, timeMs))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun removeReminderById(context: Context, id: Long) {
        val remaining = getReminders(context).filter { it.id != id }
        val arr = JSONArray()
        remaining.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("title", r.title)
                put("timeMs", r.timeMs)
            })
        }
        saveReminders(context, arr.toString())
    }

    fun saveCheckInConfig(context: Context, config: CheckInConfig) {
        prefs(context).edit()
            .putInt(KEY_CHECKIN_DAYS, config.intervalDays)
            .putString(KEY_CHECKIN_NAME, config.userName)
            .putString(KEY_CHECKIN_PARTNER, config.partnerName)
            .putInt(KEY_CHECKIN_AGE, config.age)
            .putString(KEY_CHECKIN_BMI, config.bmi.toString())
            .putLong(KEY_CHECKIN_LAST_MS, config.lastCheckInMs)
            .apply()
    }

    fun getCheckInConfig(context: Context): CheckInConfig {
        val p = prefs(context)
        return CheckInConfig(
            intervalDays = p.getInt(KEY_CHECKIN_DAYS, 0),
            userName = p.getString(KEY_CHECKIN_NAME, "") ?: "",
            partnerName = p.getString(KEY_CHECKIN_PARTNER, "") ?: "",
            age = p.getInt(KEY_CHECKIN_AGE, 30),
            bmi = p.getString(KEY_CHECKIN_BMI, "24.0")?.toDoubleOrNull() ?: 24.0,
            lastCheckInMs = p.getLong(KEY_CHECKIN_LAST_MS, 0L)
        )
    }

    fun updateCheckInLastMs(context: Context, timeMs: Long) {
        prefs(context).edit().putLong(KEY_CHECKIN_LAST_MS, timeMs).apply()
    }

    fun saveStateBackup(context: Context, json: String) {
        if (json.isNotBlank() && json.length < 512_000) {
            prefs(context).edit().putString(KEY_STATE_BACKUP, json).apply()
        }
    }

    fun getStateBackup(context: Context): String =
        prefs(context).getString(KEY_STATE_BACKUP, "") ?: ""
}
