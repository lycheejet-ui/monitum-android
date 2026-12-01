package com.monitum.app.reminder

import androidx.room.withTransaction
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.local.entity.BackupMutationReason
import com.monitum.app.data.local.entity.ScheduledReminderEntity
import com.monitum.app.data.preferences.UserPreferences
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.data.repository.BackupMutationTrigger
import com.monitum.app.data.repository.NoOpBackupMutationTrigger
import com.monitum.app.data.repository.ReminderSyncHook
import com.monitum.app.ui.theme.MonitumColorPalettes
import com.monitum.app.util.MonitumLogger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

data class ReminderPermissionStatus(
    val hasNotificationPermission: Boolean,
    val canScheduleExactAlarms: Boolean
)

data class ReminderDiagnosticsSnapshot(
    val channelHealth: NotificationChannelHealth,
    val canScheduleExactAlarms: Boolean,
    val activeScheduledCount: Int,
    val nextScheduledAt: Long?,
    val diagnostics: ReminderDiagnosticsRecord
)

class ReminderManager(
    private val database: MonitumDatabase,
    private val preferencesRepository: UserPreferencesRepository,
    private val scheduler: AlarmPlatformScheduler,
    private val notificationHelper: NotificationHelper,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val diagnosticsStore: ReminderDiagnosticsStore? = null
) : ReminderSyncHook {

    private val mutex = Mutex()
    private val reminderDao = database.scheduledReminderDao()
    private val taskDao = database.taskDao()
    private val subtaskDao = database.subtaskDao()
    private val listDao = database.caseListDao()
    private val groupDao = database.groupDao()
    private val backupSyncDao = database.backupSyncDao()

    @Volatile
    var backupMutationTrigger: BackupMutationTrigger = NoOpBackupMutationTrigger

    fun getPermissionStatus(): ReminderPermissionStatus = ReminderPermissionStatus(
        hasNotificationPermission = scheduler.hasNotificationPermission(),
        canScheduleExactAlarms = scheduler.canScheduleExactAlarms()
    )

    suspend fun getDiagnosticsSnapshot(): ReminderDiagnosticsSnapshot {
        val active = reminderDao.getAllActive()
        return ReminderDiagnosticsSnapshot(
            channelHealth = notificationHelper.inspectChannelHealth(),
            canScheduleExactAlarms = scheduler.canScheduleExactAlarms(),
            activeScheduledCount = active.size,
            nextScheduledAt = active.minOfOrNull { it.scheduledAt },
            diagnostics = diagnosticsStore?.read() ?: ReminderDiagnosticsRecord()
        )
    }

    override suspend fun onTaskChanged(taskId: String) {
        mutex.withLock {
            val prefs = preferencesRepository.preferences.first()
            syncTaskInternal(taskId, prefs)
            subtaskDao.getSubtasksForTaskSync(taskId).forEach { sub ->
                syncSubtaskInternal(sub.id, prefs)
            }
        }
    }

    override suspend fun onTaskScheduleEdited(taskId: String) {
        mutex.withLock {
            val prefs = preferencesRepository.preferences.first()
            val reminderId = ReminderTimeCalculator.reminderKey(ReminderEntityType.TASK, taskId)
            reminderDao.clearLastFiredAt(reminderId)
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

    override suspend fun onSubtaskScheduleEdited(subtaskId: String) {
        mutex.withLock {
            val prefs = preferencesRepository.preferences.first()
            val reminderId = ReminderTimeCalculator.reminderKey(ReminderEntityType.SUBTASK, subtaskId)
            reminderDao.clearLastFiredAt(reminderId)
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
                val accentColor = MonitumColorPalettes.specFor(prefs.colorTheme).notificationAccentArgb
                if (triggerType == TriggerType.SNOOZE || triggerType == TriggerType.RECURRING_REMINDER) {
                    var rev = 0L
                    database.withTransaction {
                        reminderDao.markFired(reminderId, now)
                        if (triggerType == TriggerType.SNOOZE) {
                            taskDao.setSnoozedUntil(task.id, null, now)
                        } else {
                            taskDao.incrementRecurrenceOccurrenceCount(task.id, now)
                        }
                        rev = backupSyncDao.recordMutationInTx(now, BackupMutationReason.REMINDER_MUTATION)
                    }
                    if (rev > 0L) backupMutationTrigger.onDataMutated(rev, BackupMutationReason.REMINDER_MUTATION)
                } else {
                    reminderDao.markFired(reminderId, now)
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
                val postResult = notificationHelper.showReminderNotification(
                    notificationId = reqCode,
                    taskId = task.id,
                    subtaskId = null,
                    entityType = ReminderEntityType.TASK,
                    entityId = task.id,
                    triggerType = triggerType,
                    title = "$prefix${task.title}",
                    subtitle = subtitle,
                    accentColorArgb = accentColor,
                    hideLockScreenDetails = prefs.appLockHideNotificationDetails
                )
                recordNotificationPostResult(postResult)
                syncTaskInternal(task.id, prefs)
            }

            ReminderEntityType.SUBTASK -> {
                val subtask = subtaskDao.getSubtaskById(entityId) ?: return@withLock
                val parentTask = taskDao.getTaskById(subtask.taskId) ?: return@withLock
                val list = listDao.getListById(parentTask.listId) ?: return@withLock
                val group = groupDao.getGroupById(list.groupId)
                if (subtask.deletedAt != null || parentTask.deletedAt != null || list.deletedAt != null ||
                    list.isArchived || parentTask.isCompleted || subtask.isCompleted
                ) {
                    reminderDao.deactivate(reminderId)
                    return@withLock
                }
                val accentColor = MonitumColorPalettes.specFor(prefs.colorTheme).notificationAccentArgb
                if (triggerType == TriggerType.SNOOZE || triggerType == TriggerType.RECURRING_REMINDER) {
                    var rev = 0L
                    database.withTransaction {
                        reminderDao.markFired(reminderId, now)
                        if (triggerType == TriggerType.SNOOZE) {
                            subtaskDao.setSnoozedUntil(subtask.id, null, now)
                        } else {
                            subtaskDao.incrementRecurrenceOccurrenceCount(subtask.id, now)
                        }
                        rev = backupSyncDao.recordMutationInTx(now, BackupMutationReason.REMINDER_MUTATION)
                    }
                    if (rev > 0L) backupMutationTrigger.onDataMutated(rev, BackupMutationReason.REMINDER_MUTATION)
                } else {
                    reminderDao.markFired(reminderId, now)
                }
                val reqCode = existing?.requestCode ?: ReminderTimeCalculator.stableRequestCode(reminderId)
                val rule = subtask.toRecurrenceRule()
                val title = if (triggerType == TriggerType.RECURRING_REMINDER) {
                    "重复提醒 · ${subtask.title}"
                } else {
                    subtask.title
                }
                val path = listOfNotNull(group?.name, list.title, parentTask.title).joinToString(" › ")
                val subtitle = if (triggerType == TriggerType.RECURRING_REMINDER && rule.isRepeating) {
                    "$path · ${rule.formatSummary(subtask.reminderAt, subtask.dueDate, prefs.dueDateReminderHour, prefs.dueDateReminderMinute)}"
                } else {
                    path
                }
                val postResult = notificationHelper.showReminderNotification(
                    notificationId = reqCode,
                    taskId = parentTask.id,
                    subtaskId = subtask.id,
                    entityType = ReminderEntityType.SUBTASK,
                    entityId = subtask.id,
                    triggerType = triggerType,
                    title = title,
                    subtitle = subtitle,
                    accentColorArgb = accentColor,
                    hideLockScreenDetails = prefs.appLockHideNotificationDetails
                )
                recordNotificationPostResult(postResult)
                syncSubtaskInternal(subtask.id, prefs)
            }
        }
    }

    private fun recordNotificationPostResult(result: NotificationPostResult) {
        val ts = clock()
        when (result) {
            is NotificationPostResult.Posted -> diagnosticsStore?.recordNotificationPosted(ts)
            is NotificationPostResult.Blocked -> diagnosticsStore?.recordError("通知被系统拦截: ${result.reason}", ts)
            is NotificationPostResult.Failed -> diagnosticsStore?.recordError("发送通知失败: ${result.error}", ts)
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
            nowMillis = clock(),
            onSearchExhausted = { detail ->
                diagnosticsStore?.recordError("重复提醒周期计算超出搜索上限：$detail")
            }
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
            nowMillis = clock(),
            onSearchExhausted = { detail ->
                diagnosticsStore?.recordError("重复提醒周期计算超出搜索上限：$detail")
            }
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
