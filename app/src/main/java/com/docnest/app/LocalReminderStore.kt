package com.docnest.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class LocalReminder(
    val id: String,
    val title: String,
    val dateIso: String,   // yyyy-MM-dd
    val message: String,
    val docType: String,
    val docId: String? = null
)

object LocalReminderStore {
    private const val PREF = "docnest_reminders"
    private const val KEY = "items"

    fun add(context: Context, item: LocalReminder) {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val arr = JSONArray(sp.getString(KEY, "[]") ?: "[]")
        val o = JSONObject()
        o.put("id", item.id)
        o.put("title", item.title)
        o.put("dateIso", item.dateIso)
        o.put("message", item.message)
        o.put("docType", item.docType)
        o.put("docId", item.docId)
        arr.put(o)
        sp.edit().putString(KEY, arr.toString()).apply()
    }

    fun list(context: Context): List<LocalReminder> {
        val sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val arr = JSONArray(sp.getString(KEY, "[]") ?: "[]")
        val out = ArrayList<LocalReminder>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                LocalReminder(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    title = o.optString("title", ""),
                    dateIso = o.optString("dateIso", ""),
                    message = o.optString("message", ""),
                    docType = o.optString("docType", OcrDocType.GENERIC.name),
                    docId = o.optString("docId", null).takeIf { !it.isNullOrBlank() && it != "null" }
                )
            )
        }
        return out
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
