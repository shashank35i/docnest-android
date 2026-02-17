package com.docnest.app

import android.content.Context

object ShareSession {
    private const val PREF = "share_session"
    private const val KEY = "payload_json"

    fun save(ctx: Context, payloadJson: String) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putString(KEY, payloadJson).apply()
    }

    fun load(ctx: Context): String? {
        return ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY, null)
    }

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().remove(KEY).apply()
    }
}
