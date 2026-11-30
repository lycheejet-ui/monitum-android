package com.monitum.app

import android.app.Application
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.monitum.app.di.AppContainer
import com.monitum.app.reminder.ReminderReconcileWorker
import com.monitum.app.reminder.TrashCleanupWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class MonitumApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notificationHelper.ensureChannels()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { container.repository.ensureSystemInboxExists() }
        }

        val workManager = WorkManager.getInstance(this)
        workManager.enqueueUniqueWork(
            ReminderReconcileWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ReminderReconcileWorker>().build()
        )
        workManager.enqueueUniquePeriodicWork(
            TrashCleanupWorker.UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<TrashCleanupWorker>(1, TimeUnit.DAYS).build()
        )
    }
}
