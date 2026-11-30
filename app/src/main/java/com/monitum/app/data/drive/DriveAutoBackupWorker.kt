package com.monitum.app.data.drive

import android.content.Context
import androidx.work.BackoffPolicy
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
import java.util.concurrent.TimeUnit

class DriveAutoBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? MonitumApplication ?: return Result.failure()
        return when (app.container.cloudBackupCoordinator.executeBackgroundWork(runAttemptCount)) {
            BackgroundBackupOutcome.SUCCESS -> {
                MonitumLogger.d("drive_worker_success", "attempt=$runAttemptCount")
                Result.success()
            }
            BackgroundBackupOutcome.RETRY -> {
                MonitumLogger.w("drive_worker_retry", "attempt=$runAttemptCount")
                Result.retry()
            }
            BackgroundBackupOutcome.FAILURE -> Result.failure()
        }
    }

    companion object {
        const val PERIODIC_WORK_NAME = "monitum_drive_periodic_backup"
        const val LAUNCH_WORK_NAME = "monitum_drive_launch_backup"
        const val EVENT_AUTO_WORK_NAME = "monitum_drive_event_auto_backup"
    }
}

class DriveBackupScheduler(private val context: Context) {
    private val appContext = context.applicationContext

    fun scheduleEventAutoBackup(
        delayMillis: Long,
        wifiOnly: Boolean
    ) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val requestBuilder = OneTimeWorkRequestBuilder<DriveAutoBackupWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.SECONDS)

        if (delayMillis > 0L) {
            requestBuilder.setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
        }

        WorkManager.getInstance(appContext).enqueueUniqueWork(
            DriveAutoBackupWorker.EVENT_AUTO_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            requestBuilder.build()
        )
    }

    fun cancelEventAutoBackup() {
        WorkManager.getInstance(appContext).cancelUniqueWork(DriveAutoBackupWorker.EVENT_AUTO_WORK_NAME)
    }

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
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.MINUTES)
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
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.SECONDS)
            .build()

        WorkManager.getInstance(appContext).enqueueUniqueWork(
            DriveAutoBackupWorker.LAUNCH_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }
}
