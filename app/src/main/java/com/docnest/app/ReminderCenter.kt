package com.docnest.app

import java.util.concurrent.TimeUnit

object ReminderCenter {

    data class NextReminder(
        val triggerAtMillis: Long,
        val label: String
    )

    fun nextReminderForExpiry(expiryMillis: Long, nowMillis: Long = System.currentTimeMillis()): NextReminder? {
        val candidates = listOf(
            expiryMillis - TimeUnit.DAYS.toMillis(2) to "2d",
            expiryMillis - TimeUnit.DAYS.toMillis(1) to "1d",
            expiryMillis - TimeUnit.HOURS.toMillis(5) to "5h"
        ).filter { (t, _) -> t > nowMillis + 5_000 } // future only

        if (candidates.isEmpty()) return null
        val next = candidates.minBy { it.first }
        return NextReminder(next.first, next.second)
    }

    fun countdownTextTo(expiryMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        val diff = expiryMillis - nowMillis
        if (diff <= 0) return "0d"

        val hours = TimeUnit.MILLISECONDS.toHours(diff)
        return if (hours < 24) {
            "${hours}h"
        } else {
            val days = TimeUnit.MILLISECONDS.toDays(diff)
            "${days}d"
        }
    }
}
