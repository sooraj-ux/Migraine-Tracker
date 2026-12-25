package com.soorajux.migrainelog.data

import android.content.Context

/** Small on/off choices, kept outside the database. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var reminderOn: Boolean
        get() = prefs.getBoolean("reminderOn", false)
        set(v) = prefs.edit().putBoolean("reminderOn", v).apply()
    var reminderMinutes: Int
        get() = prefs.getInt("reminderMinutes", 21 * 60)
        set(v) = prefs.edit().putInt("reminderMinutes", v).apply()
    var trackPeriods: Boolean
        get() = prefs.getBoolean("trackPeriods", false)
        set(v) = prefs.edit().putBoolean("trackPeriods", v).apply()
}
