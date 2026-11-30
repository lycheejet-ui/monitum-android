package com.monitum.app

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.data.repository.MonitumRepository
import com.monitum.app.reminder.AlarmPlatformScheduler
import com.monitum.app.reminder.NotificationHelper
import com.monitum.app.reminder.RecurrenceEndType
import com.monitum.app.reminder.RecurrenceRule
import com.monitum.app.reminder.RecurrenceType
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class RecurringReminderIntegrationTest {
    private lateinit var context: Context
    private lateinit var db: MonitumDatabase
    private lateinit var prefsFile: File
    private lateinit var scheduler: RecordingScheduler
    private lateinit var reminderManager: ReminderManager
    private lateinit var repository: MonitumRepository
    private var fakeClock: Long = 1_796_086_800_000L // fixed baseline

    private class RecordingScheduler : AlarmPlatformScheduler {
        val scheduledTriggers = mutableMapOf<String, Pair<TriggerType, Long>>()
        val canceledCodes = mutableSetOf<Int>()

        override fun canScheduleExactAlarms() = true
        override fun hasNotificationPermission() = false

        override fun scheduleAlarm(
            reminderId: String,
            entityType: ReminderEntityType,
            entityId: String,
            triggerType: TriggerType,
            requestCode: Int,
            triggerAtMillis: Long
        ): Boolean {
            scheduledTriggers[reminderId] = triggerType to triggerAtMillis
            canceledCodes.remove(requestCode)
            return true
        }

        override fun cancelAlarm(requestCode: Int) {
            canceledCodes.add(requestCode)
        }
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MonitumDatabase::class.java).build()
        prefsFile = File(context.cacheDir, "recur_test_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { prefsFile }
        )
        scheduler = RecordingScheduler()
        reminderManager = ReminderManager(
            database = db,
            preferencesRepository = UserPreferencesRepository(dataStore),
            scheduler = scheduler,
            notificationHelper = NotificationHelper(context),
            clock = { fakeClock }
        )
        repository = MonitumRepository(db, clock = { fakeClock }).apply {
            reminderSyncHook = reminderManager
        }
    }

    @After
    fun tearDown() {
        db.close()
        prefsFile.delete()
    }

    @Test
    fun recurringTaskAndSubtask_fireWithoutDuplicates_snoozeIndependently_andCancelOnComplete() = runBlocking {
        val g = repository.createGroup("待执行")
        val l = repository.createList(g.id, "日常保全跟进")
        val anchor = fakeClock + 60_000L

        val task = repository.createTask(
            listId = l.id,
            title = "每日查询冻结账户状态",
            reminderAt = anchor,
            recurrenceRule = RecurrenceRule(
                type = RecurrenceType.DAILY,
                endType = RecurrenceEndType.AFTER_COUNT,
                maxOccurrences = 3
            )
        )
        val subtask = repository.createSubtask(
            taskId = task.id,
            title = "核对银行回执",
            reminderAt = anchor + 120_000L,
            recurrenceRule = RecurrenceRule(type = RecurrenceType.DAILY)
        )

        val taskKey = ReminderTimeCalculator.reminderKey(ReminderEntityType.TASK, task.id)
        val subKey = ReminderTimeCalculator.reminderKey(ReminderEntityType.SUBTASK, subtask.id)

        assertEquals(TriggerType.RECURRING_REMINDER, scheduler.scheduledTriggers[taskKey]?.first)
        assertEquals(anchor, scheduler.scheduledTriggers[taskKey]?.second)
        assertEquals(TriggerType.RECURRING_REMINDER, scheduler.scheduledTriggers[subKey]?.first)

        // Advance clock to first fire -> fires, increments count without duplicating Task rows, schedules Day +1
        fakeClock = anchor + 1_000L
        reminderManager.handleAlarmFired(taskKey, ReminderEntityType.TASK, task.id, TriggerType.RECURRING_REMINDER, anchor)
        assertEquals(1, repository.observeTasksInList(l.id).first().size)
        assertEquals(1, repository.getTaskById(task.id)!!.recurrenceOccurrenceCount)
        val secondScheduled = scheduler.scheduledTriggers[taskKey]
        assertNotNull(secondScheduled)
        assertEquals(TriggerType.RECURRING_REMINDER, secondScheduled!!.first)
        assertEquals(anchor + 86_400_000L, secondScheduled.second)

        // Snooze schedules SNOOZE independently; after snooze fires, recurrence cadence resumes cleanly at Day +1
        reminderManager.snoozeFromNotification(ReminderEntityType.TASK, task.id, 100)
        assertEquals(TriggerType.SNOOZE, scheduler.scheduledTriggers[taskKey]?.first)
        assertEquals(1, repository.getTaskById(task.id)!!.recurrenceOccurrenceCount)

        val snoozeTime = repository.getTaskById(task.id)!!.snoozedUntil!!
        fakeClock = snoozeTime + 500L
        reminderManager.handleAlarmFired(taskKey, ReminderEntityType.TASK, task.id, TriggerType.SNOOZE, snoozeTime)
        assertEquals(1, repository.getTaskById(task.id)!!.recurrenceOccurrenceCount)
        assertEquals(anchor + 86_400_000L, scheduler.scheduledTriggers[taskKey]?.second)

        // Fire subtask occurrence too
        fakeClock = anchor + 121_000L
        reminderManager.handleAlarmFired(subKey, ReminderEntityType.SUBTASK, subtask.id, TriggerType.RECURRING_REMINDER, anchor + 120_000L)
        assertEquals(1, repository.getSubtaskById(subtask.id)!!.recurrenceOccurrenceCount)

        // Completing parent cancels both task and child subtask recurring alarms
        repository.setTaskCompleted(task.id, true)
        assertTrue(db.scheduledReminderDao().getAllActive().isEmpty())
    }
}
