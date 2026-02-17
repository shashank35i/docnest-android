package com.docnest.app

data class ReminderHistoryItem(
    val title: String,
    val dateText: String,
    val status: ReminderStatus
)
