package com.monitum.app.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.monitum.app.MonitumApplication

class ReminderReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_FIRE_REMINDER = "com.monitum.app.ACTION_FIRE_REMINDER"
        const val ACTION_FIRE_TEST_REMINDER = "com.monitum.app.ACTION_FIRE_TEST_REMINDER"
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
        const val EXTRA_ENTITY_TYPE = "extra_entity_type"
        const val EXTRA_ENTITY_ID = "extra_entity_id"
        const val EXTRA_TRIGGER_TYPE = "extra_trigger_type"
        const val EXTRA_SCHEDULED_AT = "extra_scheduled_at"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? MonitumApplication ?: return
        val diagnostics = app.container.reminderDiagnosticsStore

        when (intent.action) {
            ACTION_FIRE_TEST_REMINDER -> {
                diagnostics.recordAlarmReceived("DIAGNOSTIC_TEST")
                when (val postRes = app.container.notificationHelper.showTestNotificationNow("10秒闹钟测试")) {
                    NotificationPostResult.Posted -> diagnostics.recordNotificationPosted()
                    is NotificationPostResult.Blocked -> diagnostics.recordError(postRes.reason)
                    is NotificationPostResult.Failed -> diagnostics.recordError(postRes.error)
                }
                return
            }
            ACTION_FIRE_REMINDER -> Unit
            else -> return
        }

        val reminderId = intent.getStringExtra(EXTRA_REMINDER_ID) ?: run {
            diagnostics.recordError("收到闹钟广播但缺少 reminderId")
            return
        }
        val entityTypeName = intent.getStringExtra(EXTRA_ENTITY_TYPE) ?: run {
            diagnostics.recordError("收到闹钟广播但缺少 entityType")
            return
        }
        val entityId = intent.getStringExtra(EXTRA_ENTITY_ID) ?: run {
            diagnostics.recordError("收到闹钟广播但缺少 entityId")
            return
        }
        val triggerTypeName = intent.getStringExtra(EXTRA_TRIGGER_TYPE) ?: run {
            diagnostics.recordError("收到闹钟广播但缺少 triggerType")
            return
        }
        val scheduledAt = intent.getLongExtra(EXTRA_SCHEDULED_AT, 0L)

        val entityType = runCatching { ReminderEntityType.valueOf(entityTypeName) }.getOrNull() ?: run {
            diagnostics.recordError("未知提醒实体类型：$entityTypeName")
            return
        }
        val triggerType = runCatching { TriggerType.valueOf(triggerTypeName) }.getOrNull() ?: run {
            diagnostics.recordError("未知提醒触发类型：$triggerTypeName")
            return
        }

        diagnostics.recordAlarmReceived("${entityType.name} / ${triggerType.name}")

        val workRequest = OneTimeWorkRequestBuilder<ReminderAlarmWorker>()
            .setInputData(
                workDataOf(
                    EXTRA_REMINDER_ID to reminderId,
                    EXTRA_ENTITY_TYPE to entityType.name,
                    EXTRA_ENTITY_ID to entityId,
                    EXTRA_TRIGGER_TYPE to triggerType.name,
                    EXTRA_SCHEDULED_AT to scheduledAt
                )
            )
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            "monitum_alarm_fire_$reminderId",
            ExistingWorkPolicy.REPLACE,
            workRequest
        )
    }
}
