package com.docnest.app

import android.content.Context

object RemindersPrefs {

    private const val PREFS = "dn_reminder_settings"

    const val KEY_ENABLE_ALL = "enable_all"
    const val KEY_REMIND_DAYS = "remind_days"
    const val KEY_TIME_MINUTES = "time_minutes" // minutes from 00:00

    const val KEY_TOGGLE_DOC = "toggle_doc"
    const val KEY_TOGGLE_EMI = "toggle_emi"
    const val KEY_TOGGLE_WARRANTY = "toggle_warranty"

    const val DEFAULT_ENABLE_ALL = true
    const val DEFAULT_REMIND_DAYS = 7
    const val DEFAULT_TIME_MINUTES = 9 * 60 // 9:00 AM

    data class Settings(
        val enableAll: Boolean,
        val remindDays: Int,
        val timeMinutes: Int,
        val docEnabled: Boolean,
        val emiEnabled: Boolean,
        val warrantyEnabled: Boolean
    )

    fun get(ctx: Context): Settings {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Settings(
            enableAll = p.getBoolean(KEY_ENABLE_ALL, DEFAULT_ENABLE_ALL),
            remindDays = p.getInt(KEY_REMIND_DAYS, DEFAULT_REMIND_DAYS),
            timeMinutes = p.getInt(KEY_TIME_MINUTES, DEFAULT_TIME_MINUTES),
            docEnabled = p.getBoolean(KEY_TOGGLE_DOC, true),
            emiEnabled = p.getBoolean(KEY_TOGGLE_EMI, true),
            warrantyEnabled = p.getBoolean(KEY_TOGGLE_WARRANTY, true),
        )
    }

    fun putEnableAll(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLE_ALL, enabled).apply()
    }

    fun putRemindDays(ctx: Context, days: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_REMIND_DAYS, days).apply()
    }

    fun putTimeMinutes(ctx: Context, minutes: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_TIME_MINUTES, minutes).apply()
    }

    fun putToggle(ctx: Context, key: String, enabled: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(key, enabled).apply()
    }
}
