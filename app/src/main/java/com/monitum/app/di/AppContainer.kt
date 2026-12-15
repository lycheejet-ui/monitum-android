package com.monitum.app.di

import android.content.Context
import androidx.room.withTransaction
import com.monitum.app.data.backup.BackupManager
import com.monitum.app.data.backup.BackupPasswordStore
import com.monitum.app.data.drive.CloudBackupCoordinator
import com.monitum.app.data.drive.DriveBackupScheduler
import com.monitum.app.data.drive.DriveDiagnosticsStore
import com.monitum.app.data.drive.GoogleDriveAuthManager
import com.monitum.app.data.drive.GoogleDriveBackupManager
import com.monitum.app.data.drive.HttpGoogleDriveApiClient
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.local.entity.BackupMutationReason
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.data.repository.BackupMutationTrigger
import com.monitum.app.data.repository.MonitumRepository
import com.monitum.app.reminder.AndroidAlarmScheduler
import com.monitum.app.reminder.NotificationHelper
import com.monitum.app.reminder.ReminderDiagnosticsStore
import com.monitum.app.reminder.ReminderManager
import com.monitum.app.security.AppLockManager
import com.monitum.app.ui.theme.MonitumColorPalettes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: MonitumDatabase by lazy {
        MonitumDatabase.createEncrypted(appContext)
    }

    val userPreferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository(appContext).apply {
            onBackupEligiblePreferenceChanged = { prefKey ->
                val now = System.currentTimeMillis()
                val reason = "${BackupMutationReason.PREFERENCE_CHANGE}:$prefKey"
                var rev = 0L
                database.withTransaction {
                    rev = database.backupSyncDao().recordMutationInTx(now, reason)
                }
                if (rev > 0L) {
                    cloudBackupCoordinator.onDataMutated(rev, reason)
                }
            }
        }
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

    private val deferredMutationTrigger = object : BackupMutationTrigger {
        override fun onDataMutated(revision: Long, reason: String) {
            cloudBackupCoordinator.onDataMutated(revision, reason)
        }
    }

    val reminderManager: ReminderManager by lazy {
        ReminderManager(
            database = database,
            preferencesRepository = userPreferencesRepository,
            scheduler = alarmScheduler,
            notificationHelper = notificationHelper,
            diagnosticsStore = reminderDiagnosticsStore
        ).apply {
            backupMutationTrigger = deferredMutationTrigger
            notificationCompletionHandler = { entityType, entityId ->
                when (entityType) {
                    com.monitum.app.reminder.ReminderEntityType.TASK -> repository.setTaskCompleted(entityId, true)
                    com.monitum.app.reminder.ReminderEntityType.SUBTASK -> repository.setSubtaskCompleted(entityId, true)
                }
            }
        }
    }

    val repository: MonitumRepository by lazy {
        MonitumRepository(database, preferencesRepository = userPreferencesRepository).apply {
            reminderSyncHook = reminderManager
            backupMutationTrigger = deferredMutationTrigger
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
            backupSyncDao = database.backupSyncDao(),
            ensureInboxHook = { repository.ensureSystemInboxExists() }
        )
    }

    val cloudBackupCoordinator: CloudBackupCoordinator by lazy {
        CloudBackupCoordinator(
            backupSyncDao = database.backupSyncDao(),
            preferencesRepository = userPreferencesRepository,
            driveBackupManager = googleDriveBackupManager,
            hasCachedPassword = { backupPasswordStore.hasCachedPassword() },
            scope = appScope,
            scheduleWorkFallback = { delayMs, wifiOnly ->
                driveBackupScheduler.scheduleEventAutoBackup(delayMs, wifiOnly)
            },
            notifyAttentionRequired = { title, message ->
                appScope.launch {
                    val palette = userPreferencesRepository.preferences.first().colorTheme
                    val accent = MonitumColorPalettes.specFor(palette).notificationAccentArgb
                    notificationHelper.showBackupAttentionNotification(title, message, accent)
                }
            }
        )
    }

    val appLockManager: AppLockManager by lazy {
        AppLockManager(
            preferencesRepository = userPreferencesRepository,
            scope = appScope
        )
    }
}
