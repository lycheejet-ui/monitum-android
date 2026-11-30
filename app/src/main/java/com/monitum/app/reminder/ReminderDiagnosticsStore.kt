package com.monitum.app.reminder

import android.content.Context

data class ReminderDiagnosticsRecord(
    val lastAlarmReceivedAt: Long? = null,
    val lastAlarmSummary: String? = null,
    val lastNotificationPostedAt: Long? = null,
    val lastExecutionError: String? = null,
    val lastExecutionErrorAt: Long? = null
)

class ReminderDiagnosticsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    companion object {
        private const val PREFS_NAME = "monitum_reminder_diagnostics"
        private const val KEY_LAST_ALARM_AT = "last_alarm_received_at"
        private const val KEY_LAST_ALARM_SUMMARY = "last_alarm_summary"
        private const val KEY_LAST_NOTIF_AT = "last_notification_posted_at"
        private const val KEY_LAST_ERROR = "last_execution_error"
        private const val KEY_LAST_ERROR_AT = "last_execution_error_at"
    }

    fun recordAlarmReceived(summary: String, timestampMillis: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putLong(KEY_LAST_ALARM_AT, timestampMillis)
            .putString(KEY_LAST_ALARM_SUMMARY, summary)
            .apply()
    }

    fun recordNotificationPosted(timestampMillis: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putLong(KEY_LAST_NOTIF_AT, timestampMillis)
            .remove(KEY_LAST_ERROR)
            .remove(KEY_LAST_ERROR_AT)
            .apply()
    }

    fun recordError(reason: String, timestampMillis: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putString(KEY_LAST_ERROR, reason)
            .putLong(KEY_LAST_ERROR_AT, timestampMillis)
            .apply()
    }

    fun read(): ReminderDiagnosticsRecord {
        val lastAlarm = prefs.getLong(KEY_LAST_ALARM_AT, -1L).takeIf { it > 0L }
        val lastNotif = prefs.getLong(KEY_LAST_NOTIF_AT, -1L).takeIf { it > 0L }
        val lastErrorAt = prefs.getLong(KEY_LAST_ERROR_AT, -1L).takeIf { it > 0L }
        return ReminderDiagnosticsRecord(
            lastAlarmReceivedAt = lastAlarm,
            lastAlarmSummary = prefs.getString(KEY_LAST_ALARM_SUMMARY, null),
            lastNotificationPostedAt = lastNotif,
            lastExecutionError = prefs.getString(KEY_LAST_ERROR, null),
            lastExecutionErrorAt = lastErrorAt
        )
    }
}
