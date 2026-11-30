package com.monitum.app.di

import android.content.Context
import com.monitum.app.data.backup.BackupManager
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.data.repository.MonitumRepository
import com.monitum.app.reminder.AndroidAlarmScheduler
import com.monitum.app.reminder.NotificationHelper
import com.monitum.app.reminder.ReminderManager

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: MonitumDatabase by lazy {
        MonitumDatabase.createEncrypted(appContext)
    }

    val userPreferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository(appContext)
    }

    val notificationHelper: NotificationHelper by lazy {
        NotificationHelper(appContext)
    }

    val alarmScheduler: AndroidAlarmScheduler by lazy {
        AndroidAlarmScheduler(appContext)
    }

    val reminderManager: ReminderManager by lazy {
        ReminderManager(
            database = database,
            preferencesRepository = userPreferencesRepository,
            scheduler = alarmScheduler,
            notificationHelper = notificationHelper
        )
    }

    val repository: MonitumRepository by lazy {
        MonitumRepository(database).apply {
            reminderSyncHook = reminderManager
        }
    }

    val backupManager: BackupManager by lazy {
        BackupManager(appContext, database, reminderManager, userPreferencesRepository)
    }
}
