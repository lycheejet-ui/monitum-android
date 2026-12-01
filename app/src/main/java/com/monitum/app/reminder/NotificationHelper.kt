package com.monitum.app.reminder

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.monitum.app.MainActivity
import com.monitum.app.R
import com.monitum.app.util.MonitumLogger

data class NotificationChannelHealth(
    val hasNotificationPermission: Boolean,
    val areAppNotificationsEnabled: Boolean,
    val channelId: String,
    val channelExists: Boolean,
    val channelEnabled: Boolean,
    val channelImportance: Int,
    val channelImportanceLabel: String,
    val channelSoundEnabled: Boolean,
    val channelSoundUri: String?
)

sealed interface NotificationPostResult {
    data object Posted : NotificationPostResult
    data class Blocked(val reason: String) : NotificationPostResult
    data class Failed(val error: String) : NotificationPostResult
}

class NotificationHelper(private val context: Context) {
    companion object {
        const val CHANNEL_TASK_REMINDERS = "task_reminders_v2"
        const val CHANNEL_DUE_DATE_REMINDERS = "due_date_reminders_v2"
        const val CHANNEL_BACKUP_ALERTS = "monitum_backup_alerts"
        private const val LEGACY_CHANNEL_TASK_REMINDERS = "monitum_task_reminders"
        private const val LEGACY_CHANNEL_DUE_DATE_REMINDERS = "monitum_due_date_reminders"
        const val TEST_NOTIFICATION_ID = 999_001
        const val BACKUP_ATTENTION_NOTIFICATION_ID = 999_002
    }

    /**
     * Ensures versioned v2 notification channels exist with IMPORTANCE_HIGH and default notification sound.
     * Never mutates or recreates channels once created so user channel overrides are preserved.
     */
    fun ensureChannels() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Clean up legacy v1 channels if upgrading so settings aren't cluttered by silent v1 channels
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_TASK_REMINDERS) }
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_DUE_DATE_REMINDERS) }

        val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        if (manager.getNotificationChannel(CHANNEL_TASK_REMINDERS) == null) {
            val reminderChannel = NotificationChannel(
                CHANNEL_TASK_REMINDERS,
                "精准任务提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "任务与步骤的定时提醒与重复提醒通知（含提示音与横幅弹出）"
                setSound(defaultSoundUri, audioAttributes)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 250L, 150L, 250L)
                enableLights(true)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
            manager.createNotificationChannel(reminderChannel)
        }

        if (manager.getNotificationChannel(CHANNEL_DUE_DATE_REMINDERS) == null) {
            val dueDateChannel = NotificationChannel(
                CHANNEL_DUE_DATE_REMINDERS,
                "截止日期提醒",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "任务截止日当日到期提醒通知"
                setSound(defaultSoundUri, audioAttributes)
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 200L, 120L, 200L)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
            manager.createNotificationChannel(dueDateChannel)
        }

        if (manager.getNotificationChannel(CHANNEL_BACKUP_ALERTS) == null) {
            val backupChannel = NotificationChannel(
                CHANNEL_BACKUP_ALERTS,
                "云端备份提醒",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "仅在自动云端备份授权失效或连续异常需要处理时提示"
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
            manager.createNotificationChannel(backupChannel)
        }
    }

    fun inspectChannelHealth(channelId: String = CHANNEL_TASK_REMINDERS): NotificationChannelHealth {
        ensureChannels()
        val hasPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val appEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = manager.getNotificationChannel(channelId)
        val importance = channel?.importance ?: NotificationManager.IMPORTANCE_NONE
        val importanceLabel = when (importance) {
            NotificationManager.IMPORTANCE_HIGH -> "高（响铃并弹出横幅）"
            NotificationManager.IMPORTANCE_DEFAULT -> "中（响铃不弹出）"
            NotificationManager.IMPORTANCE_LOW -> "低（静音）"
            NotificationManager.IMPORTANCE_MIN -> "极低（折叠静音）"
            NotificationManager.IMPORTANCE_NONE -> "已关闭（无通知）"
            else -> "未知 ($importance)"
        }
        val soundUri = channel?.sound?.toString()
        val soundEnabled = channel != null &&
            importance >= NotificationManager.IMPORTANCE_DEFAULT &&
            !soundUri.isNullOrBlank()

        return NotificationChannelHealth(
            hasNotificationPermission = hasPerm,
            areAppNotificationsEnabled = appEnabled,
            channelId = channelId,
            channelExists = channel != null,
            channelEnabled = channel != null && importance != NotificationManager.IMPORTANCE_NONE,
            channelImportance = importance,
            channelImportanceLabel = importanceLabel,
            channelSoundEnabled = soundEnabled,
            channelSoundUri = soundUri
        )
    }

    fun showReminderNotification(
        notificationId: Int,
        taskId: String,
        subtaskId: String?,
        entityType: ReminderEntityType,
        entityId: String,
        triggerType: TriggerType,
        title: String,
        subtitle: String,
        accentColorArgb: Int = 0xFF4D6658.toInt(),
        hideLockScreenDetails: Boolean = false
    ): NotificationPostResult {
        val channelId = if (triggerType == TriggerType.DUE_DATE) {
            CHANNEL_DUE_DATE_REMINDERS
        } else {
            CHANNEL_TASK_REMINDERS
        }

        val health = inspectChannelHealth(channelId)
        if (!health.hasNotificationPermission) {
            val msg = "缺少 POST_NOTIFICATIONS 运行时通知权限"
            MonitumLogger.w("notification_permission_missing", "entityId=$entityId")
            return NotificationPostResult.Blocked(msg)
        }
        if (!health.areAppNotificationsEnabled) {
            val msg = "系统设置中已关闭 MONITUM 应用通知"
            MonitumLogger.w("app_notifications_disabled", "entityId=$entityId")
            return NotificationPostResult.Blocked(msg)
        }
        if (!health.channelEnabled) {
            val msg = "系统设置中已关闭「$channelId」通知渠道"
            MonitumLogger.w("channel_disabled", "channel=$channelId")
            return NotificationPostResult.Blocked(msg)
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

        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val publicPlaceholder = if (hideLockScreenDetails) {
            NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_stat_monitum)
                .setColor(accentColorArgb)
                .setContentTitle("Monitum 提醒")
                .setContentText("有一条待处理的日程提醒，解锁后查看详情")
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .build()
        } else {
            null
        }
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_monitum)
            .setColor(accentColorArgb)
            .setSubText("Monitum")
            .setContentTitle(title)
            .setContentText(subtitle)
            .setStyle(NotificationCompat.BigTextStyle().bigText(subtitle))
            .setSound(soundUri)
            .setDefaults(NotificationCompat.DEFAULT_VIBRATE or NotificationCompat.DEFAULT_LIGHTS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(
                if (hideLockScreenDetails) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC
            )
            .apply {
                if (publicPlaceholder != null) {
                    setPublicVersion(publicPlaceholder)
                }
            }
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .addAction(0, "完成", completePendingIntent)
            .addAction(0, "稍后提醒", snoozePendingIntent)
            .build()

        return postNotification(
            notificationId = notificationId,
            notification = notification,
            logEvent = "notification_posted",
            logDetails = "type=${entityType.name},id=$entityId,channel=$channelId"
        )
    }

    fun showTestNotificationNow(
        sourceLabel: String = "即时测试",
        accentColorArgb: Int = 0xFF4D6658.toInt()
    ): NotificationPostResult {
        val health = inspectChannelHealth(CHANNEL_TASK_REMINDERS)
        if (!health.hasNotificationPermission) {
            return NotificationPostResult.Blocked("缺少 POST_NOTIFICATIONS 运行时权限")
        }
        if (!health.areAppNotificationsEnabled) {
            return NotificationPostResult.Blocked("系统设置中已禁用本应用通知")
        }
        if (!health.channelEnabled) {
            return NotificationPostResult.Blocked("系统设置中已关闭「${CHANNEL_TASK_REMINDERS}」渠道")
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            TEST_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val notification = NotificationCompat.Builder(context, CHANNEL_TASK_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_monitum)
            .setColor(accentColorArgb)
            .setSubText("Monitum 诊断")
            .setContentTitle("MONITUM 提醒测试（$sourceLabel）")
            .setContentText("通知权限与声音渠道（$CHANNEL_TASK_REMINDERS）运行正常。")
            .setSound(soundUri)
            .setDefaults(NotificationCompat.DEFAULT_VIBRATE or NotificationCompat.DEFAULT_LIGHTS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .build()

        return postNotification(
            notificationId = TEST_NOTIFICATION_ID,
            notification = notification,
            logEvent = "test_notification_posted",
            logDetails = "source=$sourceLabel"
        )
    }

    fun showBackupAttentionNotification(
        title: String,
        message: String,
        accentColorArgb: Int = 0xFF4D6658.toInt()
    ): NotificationPostResult {
        ensureChannels()
        val hasPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        if (!hasPerm || !NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return NotificationPostResult.Blocked("通知权限未启用")
        }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse("monitum://backup")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            BACKUP_ATTENTION_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_BACKUP_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_monitum)
            .setColor(accentColorArgb)
            .setSubText("Monitum 数据保护")
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        return postNotification(
            notificationId = BACKUP_ATTENTION_NOTIFICATION_ID,
            notification = notification,
            logEvent = "backup_attention_notification_posted",
            logDetails = title
        )
    }

    private fun postNotification(
        notificationId: Int,
        notification: Notification,
        logEvent: String,
        logDetails: String
    ): NotificationPostResult {
        return try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
            MonitumLogger.d(logEvent, logDetails)
            NotificationPostResult.Posted
        } catch (sec: SecurityException) {
            val err = "发送通知被系统安全策略拦截：${sec.localizedMessage ?: "SecurityException"}"
            MonitumLogger.w("notification_security_error", err)
            NotificationPostResult.Failed(err)
        } catch (t: Throwable) {
            val err = "发送通知异常：${t.localizedMessage ?: t.javaClass.simpleName}"
            MonitumLogger.w("notification_post_failed", err)
            NotificationPostResult.Failed(err)
        }
    }

    fun cancelNotification(notificationId: Int) {
        NotificationManagerCompat.from(context).cancel(notificationId)
    }
}
