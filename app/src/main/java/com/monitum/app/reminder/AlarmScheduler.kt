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

    companion object {
        const val TEST_REMINDER_REQUEST_CODE = 999_001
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
        return schedulePendingIntent(pendingIntent, triggerAtMillis, logTag = "id=$reminderId")
    }

    fun scheduleTestReminderInSeconds(seconds: Int = 10): Pair<Long, Boolean> {
        val triggerAt = System.currentTimeMillis() + (seconds.coerceAtLeast(1) * 1000L)
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_FIRE_TEST_REMINDER
            putExtra(ReminderReceiver.EXTRA_SCHEDULED_AT, triggerAt)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            TEST_REMINDER_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val usedExact = schedulePendingIntent(pendingIntent, triggerAt, logTag = "diagnostic_test")
        return triggerAt to usedExact
    }

    private fun schedulePendingIntent(
        pendingIntent: PendingIntent,
        triggerAtMillis: Long,
        logTag: String
    ): Boolean {
        if (canScheduleExactAlarms()) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
                MonitumLogger.d("alarm_scheduled_exact", "$logTag,at=$triggerAtMillis")
                return true
            } catch (sec: SecurityException) {
                MonitumLogger.w("alarm_exact_security_fallback", logTag)
            }
        }
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerAtMillis,
            pendingIntent
        )
        MonitumLogger.d("alarm_scheduled_inexact_fallback", "$logTag,at=$triggerAtMillis")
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
