package com.docnest.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class ReminderFireWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val docId = inputData.getString("docId") ?: return Result.success()
        val title = inputData.getString("title") ?: "Document"
        val kind = inputData.getString("kind") ?: "EXPIRY"
        val dateIso = inputData.getString("dateIso") ?: return Result.success()
        val offsetDays = inputData.getInt("offsetDays", -1).takeIf { it >= 0 }
        val offsetHours = inputData.getInt("offsetHours", -1).takeIf { it >= 0 }

        return try {
            RemindersScheduler.handleDocReminder(
                applicationContext,
                docId,
                title,
                kind,
                dateIso,
                offsetDays ?: 0,
                offsetHours
            )
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
