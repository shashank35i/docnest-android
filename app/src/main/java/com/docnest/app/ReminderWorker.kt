package com.docnest.app

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class ReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val title = inputData.getString("title") ?: "Reminder"
        val message = inputData.getString("message") ?: "You have an upcoming deadline."

        NotificationHelper.ensureChannel(applicationContext)
        NotificationHelper.show(applicationContext, title, message)

        return Result.success()
    }
}
