package com.monitum.app.reminder

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.monitum.app.MonitumApplication

class ReminderReconcileWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    companion object {
        const val UNIQUE_WORK_NAME = "monitum_reminder_reconcile"
    }

    override suspend fun doWork(): Result {
        val app = applicationContext as MonitumApplication
        app.container.reminderManager.reconcileAll()
        return Result.success()
    }
}

class TrashCleanupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    companion object {
        const val UNIQUE_WORK_NAME = "monitum_trash_cleanup"
    }

    override suspend fun doWork(): Result {
        val app = applicationContext as MonitumApplication
        app.container.repository.purgeExpiredTrash()
        return Result.success()
    }
}
