package com.monitum.app.reminder

import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.local.entity.ScheduledReminderEntity
import com.monitum.app.data.preferences.UserPreferences
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.data.repository.ReminderSyncHook
import com.monitum.app.util.MonitumLogger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

data class ReminderPermissionStatus(
    val hasNotificationPermission: Boolean,
    val canScheduleExactAlarms: Boolean
)

class ReminderManager(
    private val database: MonitumDatabase,
    private val preferencesRepository: UserPreferencesRepository,
    private val scheduler: AlarmPlatformScheduler,
    private val notificationHelper: NotificationHelper,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : ReminderSyncHook {

    private val mutex = Mutex()
    private val reminderDao = database.scheduledReminderDao()
    private val taskDao = database.taskDao()
    private val subtaskDao = database.subtaskDao()
    private val listDao = database.caseListDao()
    private val groupDao = database.groupDao()

    fun getPermissionStatus(): ReminderPermissionStatus = ReminderPermissionStatus(
        hasNotificationPermission = scheduler.hasNotificationPermission(),
        canScheduleExactAlarms = scheduler.canScheduleExactAlarms()
    )

    override suspend fun onTaskChanged(taskId: String) {
        mutex.withLock {
            val prefs = preferencesRepository.preferences.first()
            syncTaskInternal(taskId, prefs)
            subtaskDao.getSubtasksForTaskSync(taskId).forEach { sub ->
                syncSubtaskInternal(sub.id, prefs)
            }
        }
    }

    override suspend fun onSubtaskChanged(subtaskId: String) {
        mutex.withLock {
            val prefs = preferencesRepository.preferences.first()
            syncSubtaskInternal(subtaskId, prefs)
        }
    }

    override suspend fun onListChanged(listId: String) {
        mutex.withLock {
            val prefs = preferencesRepository.preferences.first()
            val tasks = taskDao.getTasksInListSync(listId)
            tasks.forEach { task ->
                syncTaskInternal(task.id, prefs)
                subtaskDao.getSubtasksForTaskSync(task.id).forEach { sub ->
                    syncSubtaskInternal(sub.id, prefs)
                }
            }
        }
    }

    override suspend fun onReconcileAll() {
        reconcileAll()
    }

    suspend fun reconcileAll() = mutex.withLock {
        val prefs = preferencesRepository.preferences.first()
        val activeRecords = reminderDao.getAllActive()
        activeRecords.forEach { record ->
            scheduler.cancelAlarm(record.requestCode)
            reminderDao.deactivate(record.id)
        }

        val activeTasks = taskDao.getActiveTasksWithPotentialReminders()
        activeTasks.forEach { task ->
            syncTaskInternal(task.id, prefs)
        }

        val activeSubtasks = subtaskDao.getActiveSubtasksWithPotentialReminders()
        activeSubtasks.forEach { subtask ->
            syncSubtaskInternal(subtask.id, prefs)
        }
        MonitumLogger.d(
            "reminders_reconciled",
            "tasks=${activeTasks.size},subtasks=${activeSubtasks.size}"
        )
    }

    suspend fun handleAlarmFired(
        reminderId: String,
        entityType: ReminderEntityType,
        entityId: String,
        triggerType: TriggerType,
        scheduledAt: Long
    ) = mutex.withLock {
        val existing = reminderDao.getById(reminderId)
        val now = clock()
        if (ReminderTimeCalculator.shouldIgnoreDuplicateFire(existing?.lastFiredAt, scheduledAt, now)) {
            MonitumLogger.d("reminder_duplicate_ignored", "id=$reminderId")
            return@withLock
        }

        val prefs = preferencesRepository.preferences.first()
        when (entityType) {
            ReminderEntityType.TASK -> {
                val task = taskDao.getTaskById(entityId) ?: return@withLock
                val list = listDao.getListById(task.listId) ?: return@withLock
                val group = groupDao.getGroupById(list.groupId)
                if (task.deletedAt != null || list.deletedAt != null || list.isArchived || task.isCompleted) {
                    reminderDao.deactivate(reminderId)
                    return@withLock
                }
                reminderDao.markFired(reminderId, now)
                if (triggerType == TriggerType.SNOOZE) {
                    taskDao.setSnoozedUntil(task.id, null, now)
                } else if (triggerType == TriggerType.RECURRING_REMINDER) {
                    taskDao.incrementRecurrenceOccurrenceCount(task.id, now)
                }
                val reqCode = existing?.requestCode ?: ReminderTimeCalculator.stableRequestCode(reminderId)
                val path = listOfNotNull(group?.name, list.title).joinToString(" › ")
                val rule = task.toRecurrenceRule()
                val prefix = when (triggerType) {
                    TriggerType.DUE_DATE -> "今日截止 · "
                    TriggerType.RECURRING_REMINDER -> "重复提醒 · "
                    else -> ""
                }
                val subtitle = if (triggerType == TriggerType.RECURRING_REMINDER && rule.isRepeating) {
                    "$path · ${rule.formatSummary(task.reminderAt, task.dueDate, prefs.dueDateReminderHour, prefs.dueDateReminderMinute)}"
                } else {
                    path
                }
                notificationHelper.showReminderNotification(
                    notificationId = reqCode,
                    taskId = task.id,
                    subtaskId = null,
                    entityType = ReminderEntityType.TASK,
                    entityId = task.id,
                    triggerType = triggerType,
                    title = "$prefix${task.title}",
                    subtitle = subtitle
                )
                syncTaskInternal(task.id, prefs)
            }

            ReminderEntityType.SUBTASK -> {
                val subtask = subtaskDao.getSubtaskById(entityId) ?: return@withLock
                val parentTask = taskDao.getTaskById(subtask.taskId) ?: return@withLock
                val list = listDao.getListById(parentTask.listId) ?: return@withLock
                if (subtask.deletedAt != null || parentTask.deletedAt != null || list.deletedAt != null ||
                    list.isArchived || parentTask.isCompleted || subtask.isCompleted
                ) {
                    reminderDao.deactivate(reminderId)
                    return@withLock
                }
                reminderDao.markFired(reminderId, now)
                if (triggerType == TriggerType.SNOOZE) {
                    subtaskDao.setSnoozedUntil(subtask.id, null, now)
                } else if (triggerType == TriggerType.RECURRING_REMINDER) {
                    subtaskDao.incrementRecurrenceOccurrenceCount(subtask.id, now)
                }
                val reqCode = existing?.requestCode ?: ReminderTimeCalculator.stableRequestCode(reminderId)
                val rule = subtask.toRecurrenceRule()
                val title = if (triggerType == TriggerType.RECURRING_REMINDER) {
                    "重复提醒 · ${subtask.title}"
                } else {
                    subtask.title
                }
                val subtitle = if (triggerType == TriggerType.RECURRING_REMINDER && rule.isRepeating) {
                    "${list.title} › ${parentTask.title} · ${rule.formatSummary(subtask.reminderAt, subtask.dueDate, prefs.dueDateReminderHour, prefs.dueDateReminderMinute)}"
                } else {
                    "${list.title} › ${parentTask.title}"
                }
                notificationHelper.showReminderNotification(
                    notificationId = reqCode,
                    taskId = parentTask.id,
                    subtaskId = subtask.id,
                    entityType = ReminderEntityType.SUBTASK,
                    entityId = subtask.id,
                    triggerType = triggerType,
                    title = title,
                    subtitle = subtitle
                )
                syncSubtaskInternal(subtask.id, prefs)
            }
        }
    }

    suspend fun completeFromNotification(
        entityType: ReminderEntityType,
        entityId: String,
        notificationId: Int
    ) {
        val now = clock()
        when (entityType) {
            ReminderEntityType.TASK -> {
                taskDao.setCompleted(entityId, true, now, now)
                onTaskChanged(entityId)
            }
            ReminderEntityType.SUBTASK -> {
                subtaskDao.setCompleted(entityId, true, now, now)
                onSubtaskChanged(entityId)
            }
        }
        notificationHelper.cancelNotification(notificationId)
    }

    suspend fun snoozeFromNotification(
        entityType: ReminderEntityType,
        entityId: String,
        notificationId: Int
    ) {
        val prefs = preferencesRepository.preferences.first()
        val now = clock()
        val snoozedUntil = now + TimeUnit.MINUTES.toMillis(prefs.snoozeMinutes.toLong())
        when (entityType) {
            ReminderEntityType.TASK -> {
                taskDao.setSnoozedUntil(entityId, snoozedUntil, now)
                onTaskChanged(entityId)
            }
            ReminderEntityType.SUBTASK -> {
                subtaskDao.setSnoozedUntil(entityId, snoozedUntil, now)
                onSubtaskChanged(entityId)
            }
        }
        notificationHelper.cancelNotification(notificationId)
    }

    private suspend fun syncTaskInternal(taskId: String, prefs: UserPreferences) {
        val reminderId = ReminderTimeCalculator.reminderKey(ReminderEntityType.TASK, taskId)
        val reqCode = ReminderTimeCalculator.stableRequestCode(reminderId)
        val existing = reminderDao.getById(reminderId)
        val task = taskDao.getTaskById(taskId)

        if (task == null) {
            scheduler.cancelAlarm(reqCode)
            reminderDao.deactivate(reminderId)
            return
        }

        val list = listDao.getListById(task.listId)
        val candidate = ReminderCandidate(
            id = reminderId,
            entityType = ReminderEntityType.TASK,
            entityId = task.id,
            isDeleted = task.deletedAt != null || list == null || list.deletedAt != null,
            isParentArchived = list?.isArchived != false,
            isCompleted = task.isCompleted,
            dueDate = task.dueDate,
            reminderAt = task.reminderAt,
            snoozedUntil = task.snoozedUntil,
            lastFiredAt = existing?.lastFiredAt,
            recurrenceRule = task.toRecurrenceRule(),
            recurrenceOccurrenceCount = task.recurrenceOccurrenceCount
        )

        val next = ReminderTimeCalculator.computeNextTrigger(
            candidate = candidate,
            dueDateReminderEnabled = prefs.dueDateReminderEnabled,
            dueDateHour = prefs.dueDateReminderHour,
            dueDateMinute = prefs.dueDateReminderMinute,
            nowMillis = clock()
        )

        if (next == null) {
            scheduler.cancelAlarm(reqCode)
            reminderDao.deactivate(reminderId)
        } else {
            scheduler.scheduleAlarm(
                reminderId = reminderId,
                entityType = ReminderEntityType.TASK,
                entityId = task.id,
                triggerType = next.triggerType,
                requestCode = reqCode,
                triggerAtMillis = next.scheduleAtMillis
            )
            reminderDao.upsert(
                ScheduledReminderEntity(
                    id = reminderId,
                    entityType = ReminderEntityType.TASK.name,
                    entityId = task.id,
                    triggerType = next.triggerType.name,
                    requestCode = reqCode,
                    scheduledAt = next.scheduleAtMillis,
                    lastFiredAt = existing?.lastFiredAt,
                    isActive = true
                )
            )
        }
    }

    private suspend fun syncSubtaskInternal(subtaskId: String, prefs: UserPreferences) {
        val reminderId = ReminderTimeCalculator.reminderKey(ReminderEntityType.SUBTASK, subtaskId)
        val reqCode = ReminderTimeCalculator.stableRequestCode(reminderId)
        val existing = reminderDao.getById(reminderId)
        val subtask = subtaskDao.getSubtaskById(subtaskId)

        if (subtask == null) {
            scheduler.cancelAlarm(reqCode)
            reminderDao.deactivate(reminderId)
            return
        }

        val parentTask = taskDao.getTaskById(subtask.taskId)
        val list = parentTask?.let { listDao.getListById(it.listId) }
        val candidate = ReminderCandidate(
            id = reminderId,
            entityType = ReminderEntityType.SUBTASK,
            entityId = subtask.id,
            isDeleted = subtask.deletedAt != null || parentTask == null || parentTask.deletedAt != null ||
                list == null || list.deletedAt != null,
            isParentArchived = list?.isArchived != false,
            isCompleted = subtask.isCompleted || parentTask?.isCompleted == true,
            dueDate = subtask.dueDate,
            reminderAt = subtask.reminderAt,
            snoozedUntil = subtask.snoozedUntil,
            lastFiredAt = existing?.lastFiredAt,
            recurrenceRule = subtask.toRecurrenceRule(),
            recurrenceOccurrenceCount = subtask.recurrenceOccurrenceCount
        )

        val next = ReminderTimeCalculator.computeNextTrigger(
            candidate = candidate,
            dueDateReminderEnabled = prefs.dueDateReminderEnabled,
            dueDateHour = prefs.dueDateReminderHour,
            dueDateMinute = prefs.dueDateReminderMinute,
            nowMillis = clock()
        )

        if (next == null) {
            scheduler.cancelAlarm(reqCode)
            reminderDao.deactivate(reminderId)
        } else {
            scheduler.scheduleAlarm(
                reminderId = reminderId,
                entityType = ReminderEntityType.SUBTASK,
                entityId = subtask.id,
                triggerType = next.triggerType,
                requestCode = reqCode,
                triggerAtMillis = next.scheduleAtMillis
            )
            reminderDao.upsert(
                ScheduledReminderEntity(
                    id = reminderId,
                    entityType = ReminderEntityType.SUBTASK.name,
                    entityId = subtask.id,
                    triggerType = next.triggerType.name,
                    requestCode = reqCode,
                    scheduledAt = next.scheduleAtMillis,
                    lastFiredAt = existing?.lastFiredAt,
                    isActive = true
                )
            )
        }
    }
}
