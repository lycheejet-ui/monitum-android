package com.monitum.app.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.monitum.app.MonitumApplication
import com.monitum.app.util.MonitumLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_COMPLETE = "com.monitum.app.ACTION_COMPLETE_REMINDER"
        const val ACTION_SNOOZE = "com.monitum.app.ACTION_SNOOZE_REMINDER"
        const val EXTRA_ENTITY_TYPE = "extra_entity_type"
        const val EXTRA_ENTITY_ID = "extra_entity_id"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val entityTypeName = intent.getStringExtra(EXTRA_ENTITY_TYPE) ?: return
        val entityId = intent.getStringExtra(EXTRA_ENTITY_ID) ?: return
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        val entityType = runCatching { ReminderEntityType.valueOf(entityTypeName) }.getOrNull() ?: return

        val app = context.applicationContext as? MonitumApplication ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (action) {
                    ACTION_COMPLETE -> {
                        app.container.reminderManager.completeFromNotification(
                            entityType = entityType,
                            entityId = entityId,
                            notificationId = notificationId
                        )
                    }
                    ACTION_SNOOZE -> {
                        app.container.reminderManager.snoozeFromNotification(
                            entityType = entityType,
                            entityId = entityId,
                            notificationId = notificationId
                        )
                    }
                }
            } catch (t: Throwable) {
                MonitumLogger.w("reminder_action_exception", t.javaClass.simpleName)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
