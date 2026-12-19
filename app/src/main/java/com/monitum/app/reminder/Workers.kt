package com.monitum.app.reminder

import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.monitum.app.MonitumApplication
import com.monitum.app.R
import com.monitum.app.data.drive.DriveBackupScheduler
import com.monitum.app.util.MonitumLogger
import kotlinx.coroutines.flow.first

class ReminderReconcileWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    companion object {
        const val UNIQUE_WORK_NAME = "monitum_reminder_reconcile"
    }

    override suspend fun doWork(): Result {
        val app = applicationContext as? MonitumApplication ?: return Result.failure()
        return try {
            app.container.reminderManager.reconcileAll()
            Result.success()
        } catch (t: Throwable) {
            MonitumLogger.w("reminder_reconcile_failed", t.javaClass.simpleName)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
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
        val app = applicationContext as? MonitumApplication ?: return Result.failure()
        return try {
            app.container.repository.purgeExpiredTrash()
            Result.success()
        } catch (t: Throwable) {
            MonitumLogger.w("trash_cleanup_failed", t.javaClass.simpleName)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}

class ReminderAlarmWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        NotificationHelper(applicationContext).ensureChannels()
        val notification = NotificationCompat.Builder(
            applicationContext,
            NotificationHelper.CHANNEL_TASK_REMINDERS
        )
            .setSmallIcon(R.drawable.ic_stat_monitum)
            .setContentTitle("Monitum 提醒")
            .setContentText("正在触发日程提醒…")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .build()
        return ForegroundInfo(FOREGROUND_NOTIFICATION_ID, notification)
    }

    override suspend fun doWork(): Result {
        val app = applicationContext as? MonitumApplication ?: return Result.failure()
        val reminderId = inputData.getString(ReminderReceiver.EXTRA_REMINDER_ID)
        val entityTypeName = inputData.getString(ReminderReceiver.EXTRA_ENTITY_TYPE)
        val entityId = inputData.getString(ReminderReceiver.EXTRA_ENTITY_ID)
        val triggerTypeName = inputData.getString(ReminderReceiver.EXTRA_TRIGGER_TYPE)
        val scheduledAt = inputData.getLong(ReminderReceiver.EXTRA_SCHEDULED_AT, -1L)

        if (reminderId.isNullOrBlank() || entityTypeName.isNullOrBlank() ||
            entityId.isNullOrBlank() || triggerTypeName.isNullOrBlank() || scheduledAt <= 0L
        ) {
            app.container.reminderDiagnosticsStore.recordError("提醒后台任务缺少必要参数")
            return Result.failure()
        }

        val entityType = runCatching { ReminderEntityType.valueOf(entityTypeName) }.getOrNull()
        val triggerType = runCatching { TriggerType.valueOf(triggerTypeName) }.getOrNull()
        if (entityType == null || triggerType == null) {
            app.container.reminderDiagnosticsStore.recordError("提醒后台任务枚举参数无效")
            return Result.failure()
        }

        return try {
            app.container.reminderManager.handleAlarmFired(
                reminderId = reminderId,
                entityType = entityType,
                entityId = entityId,
                triggerType = triggerType,
                scheduledAt = scheduledAt
            )
            Result.success()
        } catch (t: Throwable) {
            MonitumLogger.w("reminder_worker_failed", t.javaClass.simpleName)
            app.container.reminderDiagnosticsStore.recordError("提醒触发执行失败：${t.javaClass.simpleName}")
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val FOREGROUND_NOTIFICATION_ID = NotificationHelper.TEST_NOTIFICATION_ID + 10
    }
}

class PostBootBackupCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? MonitumApplication ?: return Result.failure()
        val prefs = app.container.userPreferencesRepository.preferences.first()
        if (prefs.driveAutoBackupEnabled && !prefs.driveAccountEmail.isNullOrBlank()) {
            DriveBackupScheduler(applicationContext).scheduleEventAutoBackup(
                delayMillis = 5_000L,
                wifiOnly = prefs.driveWifiOnly
            )
        }
        return Result.success()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "monitum_post_boot_backup_check"
    }
}
