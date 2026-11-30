package com.monitum.app.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.monitum.app.MonitumApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_FIRE_REMINDER = "com.monitum.app.ACTION_FIRE_REMINDER"
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
        const val EXTRA_ENTITY_TYPE = "extra_entity_type"
        const val EXTRA_ENTITY_ID = "extra_entity_id"
        const val EXTRA_TRIGGER_TYPE = "extra_trigger_type"
        const val EXTRA_SCHEDULED_AT = "extra_scheduled_at"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE_REMINDER) return
        val reminderId = intent.getStringExtra(EXTRA_REMINDER_ID) ?: return
        val entityTypeName = intent.getStringExtra(EXTRA_ENTITY_TYPE) ?: return
        val entityId = intent.getStringExtra(EXTRA_ENTITY_ID) ?: return
        val triggerTypeName = intent.getStringExtra(EXTRA_TRIGGER_TYPE) ?: return
        val scheduledAt = intent.getLongExtra(EXTRA_SCHEDULED_AT, 0L)

        val entityType = runCatching { ReminderEntityType.valueOf(entityTypeName) }.getOrNull() ?: return
        val triggerType = runCatching { TriggerType.valueOf(triggerTypeName) }.getOrNull() ?: return

        val app = context.applicationContext as MonitumApplication
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.container.reminderManager.handleAlarmFired(
                    reminderId = reminderId,
                    entityType = entityType,
                    entityId = entityId,
                    triggerType = triggerType,
                    scheduledAt = scheduledAt
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}
