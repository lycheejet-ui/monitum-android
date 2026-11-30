package com.monitum.app

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.local.db.MonitumMigrations
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.data.repository.MonitumRepository
import com.monitum.app.reminder.AlarmPlatformScheduler
import com.monitum.app.reminder.NotificationHelper
import com.monitum.app.reminder.ReminderEntityType
import com.monitum.app.reminder.ReminderManager
import com.monitum.app.reminder.TriggerType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class MonitumMigrationAndReminderTest {

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        MonitumDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    private lateinit var context: Context
    private lateinit var db: MonitumDatabase
    private lateinit var prefsFile: File
    private lateinit var fakeScheduler: FakeAlarmScheduler
    private lateinit var reminderManager: ReminderManager
    private lateinit var repository: MonitumRepository
    private val testDbName = "monitum-m4-test.db"

    private class FakeAlarmScheduler(
        var exactAllowed: Boolean = true,
        var notifAllowed: Boolean = true
    ) : AlarmPlatformScheduler {
        val scheduled = mutableMapOf<Int, Long>()
        val canceled = mutableSetOf<Int>()

        override fun canScheduleExactAlarms() = exactAllowed
        override fun hasNotificationPermission() = notifAllowed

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
            return exactAllowed
        }

        override fun cancelAlarm(requestCode: Int) {
            scheduled.remove(requestCode)
            canceled.add(requestCode)
        }
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(testDbName)
        db = Room.databaseBuilder(context, MonitumDatabase::class.java, testDbName)
            .addMigrations(MonitumMigrations.MIGRATION_1_2)
            .build()
        prefsFile = File(context.cacheDir, "m4_test_prefs_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { prefsFile }
        )
        val prefsRepo = UserPreferencesRepository(dataStore)
        fakeScheduler = FakeAlarmScheduler()
        reminderManager = ReminderManager(
            database = db,
            preferencesRepository = prefsRepo,
            scheduler = fakeScheduler,
            notificationHelper = NotificationHelper(context)
        )
        repository = MonitumRepository(db).apply {
            reminderSyncHook = reminderManager
        }
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(testDbName)
        prefsFile.delete()
    }

    @Test
    fun migrate1To2_preservesExistingFourLevelHierarchy() {
        migrationHelper.createDatabase("migration-test-db", 1).apply {
            execSQL(
                "INSERT INTO groups (id, name, color_hex, icon_key, sort_order, is_expanded, created_at, updated_at) " +
                    "VALUES ('g1', '待开庭', 1981023, 'gavel', 0, 1, 1000, 1000)"
            )
            execSQL(
                "INSERT INTO case_lists (id, group_id, title, description, notes, color_hex, icon_key, is_archived, archived_at, sort_order, created_at, updated_at, deleted_at) " +
                    "VALUES ('l1', 'g1', '张某案', '', '', NULL, 'briefcase', 0, NULL, 0, 1000, 1000, NULL)"
            )
            execSQL(
                "INSERT INTO tasks (id, list_id, title, description, due_date, reminder_at, snoozed_until, priority, is_completed, completed_at, my_day_date, sort_order, created_at, updated_at, deleted_at) " +
                    "VALUES ('t1', 'l1', '提交证据', '', '2026-12-05', NULL, NULL, 2, 0, NULL, NULL, 0, 1000, 1000, NULL)"
            )
            execSQL(
                "INSERT INTO subtasks (id, task_id, title, is_completed, completed_at, due_date, reminder_at, snoozed_until, sort_order, created_at, updated_at, deleted_at) " +
                    "VALUES ('s1', 't1', '盖章', 0, NULL, NULL, NULL, NULL, 0, 1000, 1000, NULL)"
            )
            close()
        }

        val migratedDb = migrationHelper.runMigrationsAndValidate(
            "migration-test-db",
            2,
            true,
            MonitumMigrations.MIGRATION_1_2
        )
        migratedDb.query("SELECT title FROM tasks WHERE id = 't1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("提交证据", cursor.getString(0))
        }
        migratedDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='scheduled_reminders'").use { cursor ->
            assertTrue(cursor.moveToFirst())
        }
    }

    @Test
    fun reminderLifecycle_scheduleCancelArchiveSnoozeAndFallback() = runBlocking {
        fakeScheduler.exactAllowed = false // Verify inexact fallback still schedules cleanly

        val g = repository.createGroup("待开庭")
        val l = repository.createList(g.id, "案件一")
        val futureTime = System.currentTimeMillis() + 3_600_000L
        val t = repository.createTask(l.id, "提交代理词", reminderAt = futureTime)

        assertEquals(1, fakeScheduler.scheduled.size)
        assertEquals(1, db.scheduledReminderDao().getAllActive().size)

        // Completing cancels alarm
        repository.setTaskCompleted(t.id, true)
        assertTrue(fakeScheduler.scheduled.isEmpty())
        assertTrue(db.scheduledReminderDao().getAllActive().isEmpty())

        // Reopening reschedules
        repository.setTaskCompleted(t.id, false)
        assertEquals(1, fakeScheduler.scheduled.size)

        // Archiving list cancels alarm; unarchiving reschedules
        repository.setListArchived(l.id, true)
        assertTrue(fakeScheduler.scheduled.isEmpty())
        repository.setListArchived(l.id, false)
        assertEquals(1, fakeScheduler.scheduled.size)

        // Snooze reschedules to future snoozedUntil
        reminderManager.snoozeFromNotification(ReminderEntityType.TASK, t.id, 999)
        assertEquals(1, fakeScheduler.scheduled.size)
        val active = db.scheduledReminderDao().getAllActive().first()
        assertEquals(TriggerType.SNOOZE.name, active.triggerType)

        // Soft deleting task cancels alarm
        repository.softDeleteTask(t.id)
        assertFalse(db.scheduledReminderDao().getAllActive().isNotEmpty())
    }
}
