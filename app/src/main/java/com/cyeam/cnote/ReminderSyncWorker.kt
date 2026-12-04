package com.cyeam.cnote

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class ReminderSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? CNoteApp ?: return Result.failure()
        return try {
            val ok = app.shared.syncReminders()
            if (ok || runAttemptCount >= 2) Result.success() else Result.retry()
        } catch (_: Exception) {
            if (runAttemptCount >= 2) Result.failure() else Result.retry()
        }
    }
}
