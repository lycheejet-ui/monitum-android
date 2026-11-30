package com.monitum.app.reminder

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.monitum.app.MainActivity
import com.monitum.app.R
import com.monitum.app.util.MonitumLogger

class NotificationHelper(private val context: Context) {
    companion object {
        const val CHANNEL_TASK_REMINDERS = "monitum_task_reminders"
        const val CHANNEL_DUE_DATE_REMINDERS = "monitum_due_date_reminders"
    }

    fun ensureChannels() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val reminderChannel = NotificationChannel(
            CHANNEL_TASK_REMINDERS,
            "精准提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "任务与步骤的定时提醒通知"
            enableVibration(true)
        }
        val dueDateChannel = NotificationChannel(
            CHANNEL_DUE_DATE_REMINDERS,
            "截止日期提醒",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "任务截止日当日通知"
        }
        manager.createNotificationChannel(reminderChannel)
        manager.createNotificationChannel(dueDateChannel)
    }

    fun showReminderNotification(
        notificationId: Int,
        taskId: String,
        subtaskId: String?,
        entityType: ReminderEntityType,
        entityId: String,
        triggerType: TriggerType,
        title: String,
        subtitle: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                MonitumLogger.w("notification_permission_missing", "entityId=$entityId")
                return
            }
        }

        ensureChannels()

        val channelId = if (triggerType == TriggerType.DUE_DATE) {
            CHANNEL_DUE_DATE_REMINDERS
        } else {
            CHANNEL_TASK_REMINDERS
        }

        val deepLinkUri = Uri.Builder()
            .scheme("monitum")
            .authority("task")
            .appendPath(taskId)
            .apply {
                if (!subtaskId.isNullOrBlank()) {
                    appendQueryParameter("subtaskId", subtaskId)
                }
            }
            .build()

        val openIntent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = deepLinkUri
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val completeIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            action = ReminderActionReceiver.ACTION_COMPLETE
            putExtra(ReminderActionReceiver.EXTRA_ENTITY_TYPE, entityType.name)
            putExtra(ReminderActionReceiver.EXTRA_ENTITY_ID, entityId)
            putExtra(ReminderActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val completePendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 1,
            completeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            action = ReminderActionReceiver.ACTION_SNOOZE
            putExtra(ReminderActionReceiver.EXTRA_ENTITY_TYPE, entityType.name)
            putExtra(ReminderActionReceiver.EXTRA_ENTITY_ID, entityId)
            putExtra(ReminderActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 2,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_monitum)
            .setColor(0xFF556E62.toInt())
            .setContentTitle(title)
            .setContentText(subtitle)
            .setStyle(NotificationCompat.BigTextStyle().bigText(subtitle))
            .setPriority(
                if (triggerType == TriggerType.DUE_DATE) {
                    NotificationCompat.PRIORITY_DEFAULT
                } else {
                    NotificationCompat.PRIORITY_HIGH
                }
            )
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .addAction(0, "完成", completePendingIntent)
            .addAction(0, "稍后提醒", snoozePendingIntent)
            .build()

        NotificationManagerCompat.from(context).notify(notificationId, notification)
        MonitumLogger.d("notification_posted", "type=${entityType.name},id=$entityId")
    }

    fun cancelNotification(notificationId: Int) {
        NotificationManagerCompat.from(context).cancel(notificationId)
    }
}
