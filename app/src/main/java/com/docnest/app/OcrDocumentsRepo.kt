package com.docnest.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object OcrDocumentsRepo {

    private const val PREF = "ocr_docs_repo"
    private const val KEY = "docs_index_v1"

    data class DocRow(
        val docId: String,
        val title: String,
        val subtitle: String,
        val savedUri: String,
        val docType: String?,
        val createdAt: Long
    )

    fun upsert(context: Context, row: DocRow) {
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val arr = JSONArray(prefs.getString(KEY, "[]") ?: "[]")

        // remove existing same docId
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("docId", "")
            if (id.isNotBlank() && id != row.docId) out.put(o)
        }

        // add latest on top
        val o = JSONObject()
        o.put("docId", row.docId)
        o.put("title", row.title)
        o.put("subtitle", row.subtitle)
        o.put("savedUri", row.savedUri)
        o.put("docType", row.docType)
        o.put("createdAt", row.createdAt)
        out.put(o)

        prefs.edit().putString(KEY, out.toString()).apply()
    }

    fun list(context: Context): List<DocRow> {
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val arr = JSONArray(prefs.getString(KEY, "[]") ?: "[]")

        val out = ArrayList<DocRow>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("docId", "")
            val title = o.optString("title", "")
            val sub = o.optString("subtitle", "")
            val uri = o.optString("savedUri", "")
            val type = o.optString("docType", null)
            val createdAt = o.optLong("createdAt", 0L)

            if (id.isBlank() || uri.isBlank()) continue
            out.add(DocRow(id, title.ifBlank { "Document" }, sub.ifBlank { "Saved" }, uri, type, createdAt))
        }

        // newest first
        return out.sortedByDescending { it.createdAt }
    }

    fun clearAll(context: Context) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
