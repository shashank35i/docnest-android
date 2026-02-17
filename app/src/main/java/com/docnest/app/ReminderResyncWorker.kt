package com.docnest.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Safety-net worker that re-scans reminders periodically.
 * Mitigates OEM alarm killing by invoking the same daily tick logic.
 */
class ReminderResyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            RemindersScheduler.handleDailyTick(applicationContext)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
