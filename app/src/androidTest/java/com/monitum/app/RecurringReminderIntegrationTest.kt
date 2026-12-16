package com.monitum.app

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.local.entity.TaskPriority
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
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class RecurringReminderIntegrationTest {
    private lateinit var context: Context
    private lateinit var db: MonitumDatabase
    private lateinit var prefsFile: File
    private lateinit var preferencesRepository: UserPreferencesRepository
    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var scheduler: RecordingScheduler
    private lateinit var reminderManager: ReminderManager
    private lateinit var repository: MonitumRepository
    private val zone: ZoneId = ZoneId.systemDefault()
    private var fakeClock: Long = 0L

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
        dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { prefsFile }
        )
        preferencesRepository = UserPreferencesRepository(dataStore)
        fakeClock = LocalDateTime.of(2026, 12, 5, 8, 0).atZone(zone).toInstant().toEpochMilli()
        scheduler = RecordingScheduler()
        reminderManager = ReminderManager(
            database = db,
            preferencesRepository = preferencesRepository,
            scheduler = scheduler,
            notificationHelper = NotificationHelper(context),
            clock = { fakeClock }
        )
        repository = MonitumRepository(
            db,
            clock = { fakeClock },
            preferencesRepository = preferencesRepository
        ).apply {
            reminderSyncHook = reminderManager
        }
        reminderManager.notificationCompletionHandler = { entityType, entityId ->
            when (entityType) {
                ReminderEntityType.TASK -> repository.setTaskCompleted(entityId, true)
                ReminderEntityType.SUBTASK -> repository.setSubtaskCompleted(entityId, true)
            }
        }
    }

    @After
    fun tearDown() {
        db.close()
        dataStoreScope.cancel()
        prefsFile.delete()
    }

    @Test
    fun completingRecurringTaskFromNotificationCreatesIndependentNextTaskAndClonesSubtasks() = runBlocking {
        val group = repository.createGroup("周期事项")
        val list = repository.createList(group.id, "每周跟进")
        val firstSaturday = LocalDateTime.of(2026, 12, 5, 9, 0).atZone(zone).toInstant().toEpochMilli()
        val nextSaturday = LocalDateTime.of(2026, 12, 12, 9, 0).atZone(zone).toInstant().toEpochMilli()
        val task = repository.createTask(
            listId = list.id,
            title = "每周检查进度",
            description = "保留说明",
            dueDate = "2026-12-05",
            reminderAt = firstSaturday,
            priority = TaskPriority.HIGH,
            recurrenceRule = RecurrenceRule(
                type = RecurrenceType.WEEKLY,
                selectedWeekdays = setOf(6),
                timezoneId = zone.id
            )
        )
        val seriesId = task.recurrenceSeriesId!!
        val doneSubtask = repository.createSubtask(task.id, "核对已完成项")
        val openSubtask = repository.createSubtask(task.id, "整理回执")
        repository.setSubtaskCompleted(doneSubtask.id, true)

        val taskReminderId = ReminderTimeCalculator.reminderKey(ReminderEntityType.TASK, task.id)
        assertEquals(TriggerType.EXACT_REMINDER, scheduler.scheduledTriggers[taskReminderId]?.first)
        assertEquals(firstSaturday, scheduler.scheduledTriggers[taskReminderId]?.second)
        assertNull(db.taskDao().getTaskOccurrence(seriesId, 1))

        val revisionBeforeCompletion = db.backupSyncDao().getSyncStateSync()!!.currentRevision
        fakeClock = firstSaturday + 60_000L
        reminderManager.completeFromNotification(
            ReminderEntityType.TASK,
            task.id,
            ReminderTimeCalculator.stableRequestCode(taskReminderId)
        )

        val completed = repository.getTaskById(task.id)!!
        assertTrue(completed.isCompleted)
        assertNotNull(completed.completedAt)
        val nextTask = db.taskDao().getTaskOccurrence(seriesId, 1)!!
        assertNotEquals(task.id, nextTask.id)
        assertEquals(task.listId, nextTask.listId)
        assertEquals(task.title, nextTask.title)
        assertEquals(task.description, nextTask.description)
        assertEquals(task.priority, nextTask.priority)
        assertFalse(nextTask.isCompleted)
        assertNull(nextTask.completedAt)
        assertNull(nextTask.snoozedUntil)
        assertEquals(nextSaturday, nextTask.reminderAt)
        assertEquals("2026-12-12", nextTask.dueDate)

        val clonedSubtasks = db.subtaskDao().getSubtasksForTaskSync(nextTask.id)
        assertEquals(listOf(doneSubtask.sortOrder, openSubtask.sortOrder), clonedSubtasks.map { it.sortOrder })
        assertEquals(setOf("核对已完成项", "整理回执"), clonedSubtasks.map { it.title }.toSet())
        assertTrue(clonedSubtasks.all {
            !it.isCompleted && it.completedAt == null && it.id != doneSubtask.id && it.id != openSubtask.id
        })
        assertEquals(1, db.backupSyncDao().getSyncStateSync()!!.currentRevision - revisionBeforeCompletion)

        val nextReminderId = ReminderTimeCalculator.reminderKey(ReminderEntityType.TASK, nextTask.id)
        assertEquals(TriggerType.EXACT_REMINDER, scheduler.scheduledTriggers[nextReminderId]?.first)
        assertEquals(nextSaturday, scheduler.scheduledTriggers[nextReminderId]?.second)
        assertEquals(2, repository.observeTasksInList(list.id).first().size)
    }

    @Test
    fun snoozeDoesNotGenerateOccurrence_andRepeatedCompletionIsIdempotent() = runBlocking {
        val group = repository.createGroup("周期事项")
        val list = repository.createList(group.id, "案件跟进")
        val anchor = fakeClock + 60_000L
        val task = repository.createTask(
            listId = list.id,
            title = "每日检查状态",
            reminderAt = anchor,
            recurrenceRule = RecurrenceRule(type = RecurrenceType.DAILY, timezoneId = zone.id)
        )
        val seriesId = task.recurrenceSeriesId!!

        reminderManager.snoozeFromNotification(ReminderEntityType.TASK, task.id, 10)
        val snoozeId = ReminderTimeCalculator.snoozeReminderKey(ReminderEntityType.TASK, task.id)
        assertEquals(TriggerType.SNOOZE, scheduler.scheduledTriggers[snoozeId]?.first)
        assertNull(db.taskDao().getTaskOccurrence(seriesId, 1))
        assertEquals(0, repository.getTaskById(task.id)!!.recurrenceOccurrenceIndex)

        fakeClock = anchor + 1_000L
        val revisionBeforeCompletion = db.backupSyncDao().getSyncStateSync()!!.currentRevision
        repository.setTaskCompleted(task.id, true)
        repository.setTaskCompleted(task.id, true)
        val nextTask = db.taskDao().getTaskOccurrence(seriesId, 1)!!
        assertFalse(nextTask.isCompleted)
        assertEquals(1, db.backupSyncDao().getSyncStateSync()!!.currentRevision - revisionBeforeCompletion)

        repository.setTaskCompleted(task.id, false)
        repository.setTaskCompleted(task.id, true)
        assertEquals(nextTask.id, db.taskDao().getTaskOccurrence(seriesId, 1)!!.id)
        assertEquals(2, repository.observeTasksInList(list.id).first().size)
    }

    @Test
    fun completingRecurringSubtaskCreatesOnlySubtaskAndStopsAtOccurrenceLimit() = runBlocking {
        val group = repository.createGroup("周期事项")
        val list = repository.createList(group.id, "每日审核")
        val parent = repository.createTask(list.id, "父任务")
        val anchor = fakeClock + 60_000L
        val subtask = repository.createSubtask(
            taskId = parent.id,
            title = "每日复核",
            reminderAt = anchor,
            recurrenceRule = RecurrenceRule(
                type = RecurrenceType.DAILY,
                endType = RecurrenceEndType.AFTER_COUNT,
                maxOccurrences = 2,
                timezoneId = zone.id
            )
        )
        val seriesId = subtask.recurrenceSeriesId!!
        fakeClock = anchor + 1_000L
        repository.setSubtaskCompleted(subtask.id, true)

        val next = db.subtaskDao().getSubtaskOccurrence(seriesId, 1)!!
        assertNotEquals(subtask.id, next.id)
        assertEquals(parent.id, next.taskId)
        assertFalse(next.isCompleted)
        assertEquals(anchor + 86_400_000L, next.reminderAt)
        assertFalse(repository.getTaskById(parent.id)!!.isCompleted)
        assertEquals(1, repository.observeTasksInList(list.id).first().size)

        fakeClock = next.reminderAt!! + 1_000L
        repository.setSubtaskCompleted(next.id, true)
        assertNull(db.subtaskDao().getSubtaskOccurrence(seriesId, 2))
        assertEquals(2, db.subtaskDao().getSubtasksForTaskSync(parent.id).size)
    }

    @Test
    fun failedCompletionTransactionRollsBackTaskOccurrenceAndBackupRevision() = runBlocking {
        val group = repository.createGroup("周期事项")
        val list = repository.createList(group.id, "原子提交")
        val anchor = fakeClock + 60_000L
        val task = repository.createTask(
            listId = list.id,
            title = "每周复核",
            reminderAt = anchor,
            recurrenceRule = RecurrenceRule(type = RecurrenceType.WEEKLY, timezoneId = zone.id)
        )
        val before = db.backupSyncDao().getSyncStateSync()!!.currentRevision
        repository.beforeCommitHookForTesting = { error("simulated transaction failure") }

        val failure = runCatching { repository.setTaskCompleted(task.id, true) }.exceptionOrNull()
        assertNotNull(failure)
        repository.beforeCommitHookForTesting = null
        assertFalse(repository.getTaskById(task.id)!!.isCompleted)
        assertNull(db.taskDao().getTaskOccurrence(task.recurrenceSeriesId!!, 1))
        assertEquals(before, db.backupSyncDao().getSyncStateSync()!!.currentRevision)
    }
}
