package com.monitum.app

import android.app.Application
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.monitum.app.di.AppContainer
import com.monitum.app.reminder.ReminderReconcileWorker
import com.monitum.app.reminder.TrashCleanupWorker
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class MonitumApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notificationHelper.ensureChannels()
        ProcessLifecycleOwner.get().lifecycle.addObserver(container.appLockManager)

        container.appScope.launch {
            runCatching { container.repository.ensureSystemInboxExists() }
            runCatching {
                container.repository.seedInitialWorkflowTemplateIfNeeded(container.userPreferencesRepository)
            }
            runCatching { container.cloudBackupCoordinator.syncPendingStateIfNeeded() }
            runCatching {
                val prefs = container.userPreferencesRepository.preferences.first()
                val hasAccount = !prefs.driveAccountEmail.isNullOrBlank()
                container.driveBackupScheduler.syncPeriodicSchedule(
                    enabled = prefs.driveAutoBackupEnabled,
                    frequency = prefs.driveAutoBackupFrequency,
                    wifiOnly = prefs.driveWifiOnly,
                    hasAccount = hasAccount
                )
                container.driveBackupScheduler.scheduleLaunchBackupIfDue(
                    enabled = prefs.driveAutoBackupEnabled,
                    backupOnLaunch = prefs.driveBackupOnLaunch,
                    wifiOnly = prefs.driveWifiOnly,
                    hasAccount = hasAccount,
                    hasCachedPassword = container.backupPasswordStore.hasCachedPassword(),
                    lastBackupAt = prefs.driveLastBackupAt
                )
            }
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
