package com.monitum.app

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import com.monitum.app.data.drive.DriveAutoBackupWorker
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.preferences.DriveBackupFrequency
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.data.repository.MonitumRepository
import com.monitum.app.reminder.AlarmPlatformScheduler
import com.monitum.app.reminder.NotificationHelper
import com.monitum.app.reminder.PostBootBackupCheckWorker
import com.monitum.app.reminder.ReminderDiagnosticsStore
import com.monitum.app.reminder.ReminderEntityType
import com.monitum.app.reminder.ReminderManager
import com.monitum.app.reminder.ReminderTimeCalculator
import com.monitum.app.reminder.TriggerType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ReminderPipelineAndDiagnosticsTest {

    private lateinit var context: Context
    private lateinit var db: MonitumDatabase
    private lateinit var prefsFile: File
    private lateinit var prefsRepo: UserPreferencesRepository
    private lateinit var notificationHelper: NotificationHelper
    private lateinit var diagnosticsStore: ReminderDiagnosticsStore
    private lateinit var scheduler: RecordingAlarmScheduler
    private lateinit var reminderManager: ReminderManager
    private lateinit var repository: MonitumRepository
    private var clock: Long = 1_796_200_000_000L

    private class RecordingAlarmScheduler : AlarmPlatformScheduler {
        val scheduled = linkedMapOf<Int, Long>()
        val canceled = mutableSetOf<Int>()

        override fun canScheduleExactAlarms() = true
        override fun hasNotificationPermission() = true

        override fun scheduleAlarm(
            reminderId: String,
            entityType: ReminderEntityType,
            entityId: String,
            triggerType: TriggerType,
            requestCode: Int,
            triggerAtMillis: Long
        ): Boolean {
            scheduled[requestCode] = triggerAtMillis
            canceled.remove(requestCode)
            return true
        }

        override fun cancelAlarm(requestCode: Int) {
            scheduled.remove(requestCode)
            canceled.add(requestCode)
        }
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        clearDiagnosticsPrefs()
        db = Room.inMemoryDatabaseBuilder(context, MonitumDatabase::class.java).build()
        prefsFile = File(context.cacheDir, "reminder_diag_test_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { prefsFile }
        )
        prefsRepo = UserPreferencesRepository(dataStore)
        notificationHelper = NotificationHelper(context)
        diagnosticsStore = ReminderDiagnosticsStore(context)
        scheduler = RecordingAlarmScheduler()
        reminderManager = ReminderManager(
            database = db,
            preferencesRepository = prefsRepo,
            scheduler = scheduler,
            notificationHelper = notificationHelper,
            clock = { clock },
            diagnosticsStore = diagnosticsStore
        )
        repository = MonitumRepository(db, clock = { clock }).apply {
            reminderSyncHook = reminderManager
        }
    }

    @After
    fun tearDown() {
        db.close()
        prefsFile.delete()
        clearDiagnosticsPrefs()
    }

    private fun clearDiagnosticsPrefs() {
        context.getSharedPreferences("monitum_reminder_diagnostics", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun notificationChannels_v2ConfiguredWithSound_andLegacyV1Deleted() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            android.app.NotificationChannel(
                "monitum_task_reminders",
                "Legacy Silent",
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )

        notificationHelper.ensureChannels()

        assertNull(nm.getNotificationChannel("monitum_task_reminders"))
        assertNull(nm.getNotificationChannel("monitum_due_date_reminders"))

        val taskChannel = nm.getNotificationChannel(NotificationHelper.CHANNEL_TASK_REMINDERS)
        assertNotNull(taskChannel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, taskChannel!!.importance)
        assertTrue(taskChannel.lockscreenVisibility != Notification.VISIBILITY_PUBLIC)
        assertNotNull(taskChannel.sound)
        assertEquals(AudioAttributes.USAGE_NOTIFICATION, taskChannel.audioAttributes.usage)

        val dueChannel = nm.getNotificationChannel(NotificationHelper.CHANNEL_DUE_DATE_REMINDERS)
        assertNotNull(dueChannel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, dueChannel!!.importance)
        assertTrue(dueChannel.lockscreenVisibility != Notification.VISIBILITY_PUBLIC)
        assertNotNull(dueChannel.sound)

        val health = notificationHelper.inspectChannelHealth()
        assertTrue(health.channelExists)
        assertTrue(health.channelSoundEnabled)
        assertNotNull(health.channelSoundUri)
    }

    @Test
    fun scheduleEdit_clearsStaleLastFiredAt_completedTaskCancels_andDiagnosticsSnapshotTracksState() = runBlocking {
        val g = repository.createGroup("待开庭")
        val l = repository.createList(g.id, "林某仲裁案")
        val firstReminder = clock + 120_000L
        val t = repository.createTask(l.id, "核对庭前材料", reminderAt = firstReminder)

        val reminderId = ReminderTimeCalculator.reminderKey(ReminderEntityType.TASK, t.id)
        val reqCode = ReminderTimeCalculator.stableRequestCode(reminderId)
        assertEquals(firstReminder, scheduler.scheduled[reqCode])

        // Mark fired as if the alarm triggered earlier
        db.scheduledReminderDao().markFired(reminderId, clock + 120_000L)
        diagnosticsStore.recordAlarmReceived("TASK:${t.id}", clock + 120_000L)
        assertNotNull(db.scheduledReminderDao().getById(reminderId)?.lastFiredAt)

        // Edit schedule -> onTaskScheduleEdited must clear lastFiredAt and schedule newly edited time
        clock += 125_000L
        val editedReminder = clock + 300_000L
        repository.updateTask(t.id, reminderAt = editedReminder)

        val afterEdit = db.scheduledReminderDao().getById(reminderId)
        assertNull(afterEdit?.lastFiredAt)
        assertTrue(afterEdit?.isActive == true)
        assertEquals(editedReminder, scheduler.scheduled[reqCode])

        val snapshotBeforeComplete = reminderManager.getDiagnosticsSnapshot()
        assertEquals(1, snapshotBeforeComplete.activeScheduledCount)
        assertEquals(editedReminder, snapshotBeforeComplete.nextScheduledAt)
        assertEquals("TASK:${t.id}", snapshotBeforeComplete.diagnostics.lastAlarmSummary)

        // DiagnosticsStore error -> cleared when notification posted
        diagnosticsStore.recordError("模拟权限被关闭", clock)
        assertNotNull(diagnosticsStore.read().lastExecutionError)
        diagnosticsStore.recordNotificationPosted(clock + 1_000L)
        assertNull(diagnosticsStore.read().lastExecutionError)

        // Completing task cancels alarm and marks reminder inactive
        repository.setTaskCompleted(t.id, true)
        assertTrue(scheduler.canceled.contains(reqCode))
        assertEquals(0, reminderManager.getDiagnosticsSnapshot().activeScheduledCount)
    }

    @Test
    fun userPreferences_defaultsToPrivateLockscreenNotifications() = runBlocking {
        assertTrue(prefsRepo.preferences.first().appLockHideNotificationDetails)
    }

    @Test
    fun postBootBackupCheckWorker_respectsWifiOnlyAndEnabledPreferences() = runBlocking {
        val app = context.applicationContext as MonitumApplication
        val wm = WorkManager.getInstance(context)
        val appPrefs = app.container.userPreferencesRepository
        val prevPrefs = appPrefs.preferences.first()

        try {
            wm.cancelUniqueWork(DriveAutoBackupWorker.EVENT_AUTO_WORK_NAME).result.get()

            // 1. Enabled with wifiOnly=true -> schedules UNMETERED constraint
            appPrefs.setSelectedDriveAccount("test@example.com")
            appPrefs.setDriveAutoBackupConfig(
                enabled = true,
                frequency = DriveBackupFrequency.DAILY,
                backupOnLaunch = true,
                wifiOnly = true,
                retentionCount = 5
            )
            val workerEnabled = TestListenableWorkerBuilder<PostBootBackupCheckWorker>(context).build()
            assertEquals(ListenableWorker.Result.success(), workerEnabled.doWork())

            val infosAfterEnabled = wm.getWorkInfosForUniqueWork(DriveAutoBackupWorker.EVENT_AUTO_WORK_NAME).get()
            assertFalse(infosAfterEnabled.isEmpty())
            assertEquals(NetworkType.UNMETERED, infosAfterEnabled.first().constraints.requiredNetworkType)

            // 2. Disabled -> does not schedule new event backup
            wm.cancelUniqueWork(DriveAutoBackupWorker.EVENT_AUTO_WORK_NAME).result.get()
            appPrefs.setDriveAutoBackupConfig(
                enabled = false,
                frequency = DriveBackupFrequency.DAILY,
                backupOnLaunch = true,
                wifiOnly = true,
                retentionCount = 5
            )
            val workerDisabled = TestListenableWorkerBuilder<PostBootBackupCheckWorker>(context).build()
            assertEquals(ListenableWorker.Result.success(), workerDisabled.doWork())

            val infosAfterDisabled = wm.getWorkInfosForUniqueWork(DriveAutoBackupWorker.EVENT_AUTO_WORK_NAME).get()
            assertTrue(infosAfterDisabled.all { it.state.isFinished })
        } finally {
            wm.cancelUniqueWork(DriveAutoBackupWorker.EVENT_AUTO_WORK_NAME).result.get()
            appPrefs.setDriveAutoBackupConfig(
                enabled = prevPrefs.driveAutoBackupEnabled,
                frequency = prevPrefs.driveAutoBackupFrequency,
                backupOnLaunch = prevPrefs.driveBackupOnLaunch,
                wifiOnly = prevPrefs.driveWifiOnly,
                retentionCount = prevPrefs.driveRetentionCount
            )
            if (prevPrefs.driveAccountEmail.isNullOrBlank()) {
                appPrefs.clearDriveAccount()
            } else {
                appPrefs.setSelectedDriveAccount(prevPrefs.driveAccountEmail)
            }
        }
    }
}
