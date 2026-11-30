package com.monitum.app.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.monitum.app.util.MonitumLogger

interface AlarmPlatformScheduler {
    fun canScheduleExactAlarms(): Boolean
    fun hasNotificationPermission(): Boolean
    fun scheduleAlarm(
        reminderId: String,
        entityType: ReminderEntityType,
        entityId: String,
        triggerType: TriggerType,
        requestCode: Int,
        triggerAtMillis: Long
    ): Boolean

    fun cancelAlarm(requestCode: Int)
}

class AndroidAlarmScheduler(
    private val context: Context
) : AlarmPlatformScheduler {
    private val alarmManager: AlarmManager by lazy {
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    }

    override fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    override fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    override fun scheduleAlarm(
        reminderId: String,
        entityType: ReminderEntityType,
        entityId: String,
        triggerType: TriggerType,
        requestCode: Int,
        triggerAtMillis: Long
    ): Boolean {
        val pendingIntent = buildPendingIntent(
            reminderId = reminderId,
            entityType = entityType,
            entityId = entityId,
            triggerType = triggerType,
            requestCode = requestCode,
            scheduledAt = triggerAtMillis
        )
        val exactAllowed = canScheduleExactAlarms()
        if (exactAllowed) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
                MonitumLogger.d("alarm_scheduled_exact", "id=$reminderId,at=$triggerAtMillis")
                return true
            } catch (sec: SecurityException) {
                MonitumLogger.w("alarm_exact_security_fallback", "id=$reminderId")
            }
        }
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerAtMillis,
            pendingIntent
        )
        MonitumLogger.d("alarm_scheduled_inexact_fallback", "id=$reminderId,at=$triggerAtMillis")
        return false
    }

    override fun cancelAlarm(requestCode: Int) {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_FIRE_REMINDER
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    private fun buildPendingIntent(
        reminderId: String,
        entityType: ReminderEntityType,
        entityId: String,
        triggerType: TriggerType,
        requestCode: Int,
        scheduledAt: Long
    ): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_FIRE_REMINDER
            putExtra(ReminderReceiver.EXTRA_REMINDER_ID, reminderId)
            putExtra(ReminderReceiver.EXTRA_ENTITY_TYPE, entityType.name)
            putExtra(ReminderReceiver.EXTRA_ENTITY_ID, entityId)
            putExtra(ReminderReceiver.EXTRA_TRIGGER_TYPE, triggerType.name)
            putExtra(ReminderReceiver.EXTRA_SCHEDULED_AT, scheduledAt)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
