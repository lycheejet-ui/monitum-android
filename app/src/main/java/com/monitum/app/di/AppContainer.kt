package com.monitum.app.di

import android.content.Context
import com.monitum.app.data.backup.BackupManager
import com.monitum.app.data.backup.BackupPasswordStore
import com.monitum.app.data.drive.DriveBackupScheduler
import com.monitum.app.data.drive.DriveDiagnosticsStore
import com.monitum.app.data.drive.GoogleDriveAuthManager
import com.monitum.app.data.drive.GoogleDriveBackupManager
import com.monitum.app.data.drive.HttpGoogleDriveApiClient
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.data.repository.MonitumRepository
import com.monitum.app.reminder.AndroidAlarmScheduler
import com.monitum.app.reminder.NotificationHelper
import com.monitum.app.reminder.ReminderDiagnosticsStore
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

    val reminderDiagnosticsStore: ReminderDiagnosticsStore by lazy {
        ReminderDiagnosticsStore(appContext)
    }

    val reminderManager: ReminderManager by lazy {
        ReminderManager(
            database = database,
            preferencesRepository = userPreferencesRepository,
            scheduler = alarmScheduler,
            notificationHelper = notificationHelper,
            diagnosticsStore = reminderDiagnosticsStore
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

    val backupPasswordStore: BackupPasswordStore by lazy {
        BackupPasswordStore(appContext)
    }

    val driveDiagnosticsStore: DriveDiagnosticsStore by lazy {
        DriveDiagnosticsStore(appContext)
    }

    val googleDriveAuthManager: GoogleDriveAuthManager by lazy {
        GoogleDriveAuthManager(appContext, driveDiagnosticsStore)
    }

    val googleDriveApiClient: HttpGoogleDriveApiClient by lazy {
        HttpGoogleDriveApiClient(diagnosticsStore = driveDiagnosticsStore)
    }

    val driveBackupScheduler: DriveBackupScheduler by lazy {
        DriveBackupScheduler(appContext)
    }

    val googleDriveBackupManager: GoogleDriveBackupManager by lazy {
        GoogleDriveBackupManager(
            backupManager = backupManager,
            preferencesRepository = userPreferencesRepository,
            tokenProvider = googleDriveAuthManager,
            remoteStorage = googleDriveApiClient,
            passwordProvider = { backupPasswordStore.getCachedPassword() },
            ensureInboxHook = { repository.ensureSystemInboxExists() }
        )
    }
}
