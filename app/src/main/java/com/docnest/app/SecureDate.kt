package com.docnest.app

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

object SecureDate {
    private val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getDefault()
        isLenient = false
    }

    fun parseYyyyMmDdToMillis(s: String): Long? {
        return try { fmt.parse(s)?.time } catch (_: Exception) { null }
    }
}
