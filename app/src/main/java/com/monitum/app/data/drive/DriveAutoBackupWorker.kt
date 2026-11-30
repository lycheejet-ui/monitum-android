package com.monitum.app.data.drive

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.monitum.app.MonitumApplication
import com.monitum.app.data.preferences.DriveBackupFrequency
import com.monitum.app.util.MonitumLogger
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

class DriveAutoBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? MonitumApplication ?: return Result.failure()
        val prefs = app.container.userPreferencesRepository.preferences.first()

        if (!prefs.driveAutoBackupEnabled || prefs.driveAccountEmail.isNullOrBlank()) {
            return Result.success()
        }
        if (!app.container.backupPasswordStore.hasCachedPassword()) {
            return Result.failure()
        }

        val outcome = app.container.googleDriveBackupManager.performBackup(allowResolutionUi = false)
        return when (outcome) {
            is DriveOperationOutcome.Success -> {
                MonitumLogger.d("drive_worker_success", "attempt=$runAttemptCount")
                Result.success()
            }
            is DriveOperationOutcome.RetryableError -> {
                if (runAttemptCount < 3) Result.retry() else Result.failure()
            }
            is DriveOperationOutcome.NeedsResolution,
            is DriveOperationOutcome.Failure -> Result.failure()
        }
    }

    companion object {
        const val PERIODIC_WORK_NAME = "monitum_drive_periodic_backup"
        const val LAUNCH_WORK_NAME = "monitum_drive_launch_backup"
    }
}

class DriveBackupScheduler(private val context: Context) {
    private val appContext = context.applicationContext

    fun syncPeriodicSchedule(
        enabled: Boolean,
        frequency: DriveBackupFrequency,
        wifiOnly: Boolean,
        hasAccount: Boolean
    ) {
        val workManager = WorkManager.getInstance(appContext)
        if (!enabled || !hasAccount) {
            workManager.cancelUniqueWork(DriveAutoBackupWorker.PERIODIC_WORK_NAME)
            return
        }

        val repeatDays = when (frequency) {
            DriveBackupFrequency.DAILY -> 1L
            DriveBackupFrequency.WEEKLY -> 7L
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()

        val request = PeriodicWorkRequestBuilder<DriveAutoBackupWorker>(repeatDays, TimeUnit.DAYS)
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            DriveAutoBackupWorker.PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun scheduleLaunchBackupIfDue(
        enabled: Boolean,
        backupOnLaunch: Boolean,
        wifiOnly: Boolean,
        hasAccount: Boolean,
        hasCachedPassword: Boolean,
        lastBackupAt: Long?,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        if (!enabled || !backupOnLaunch || !hasAccount || !hasCachedPassword) return
        val sixHoursMillis = TimeUnit.HOURS.toMillis(6)
        if (lastBackupAt != null && (nowMillis - lastBackupAt) < sixHoursMillis) return

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<DriveAutoBackupWorker>()
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(appContext).enqueueUniqueWork(
            DriveAutoBackupWorker.LAUNCH_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }
}
