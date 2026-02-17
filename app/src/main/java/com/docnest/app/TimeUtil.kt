package com.docnest.app

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object TimeUtil {
    fun nowPretty(): String {
        val fmt = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
        return fmt.format(Date())
    }
    fun formatBackupTime(ts: Long): String {
        if (ts <= 0L) return "Never"
        return SimpleDateFormat("MMM dd, hh:mm a", Locale.US).format(Date(ts))
    }
}
