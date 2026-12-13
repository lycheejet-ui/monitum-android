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
            reminderDao.clearLastFiredAt(ReminderTimeCalculator.reminderKey(ReminderEntityType.TASK, taskId))
            reminderDao.clearLastFiredAt(ReminderTimeCalculator.snoozeReminderKey(ReminderEntityType.TASK, taskId))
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
            reminderDao.clearLastFiredAt(ReminderTimeCalculator.reminderKey(ReminderEntityType.SUBTASK, subtaskId))
            reminderDao.clearLastFiredAt(ReminderTimeCalculator.snoozeReminderKey(ReminderEntityType.SUBTASK, subtaskId))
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
        val activeIds = mutableSetOf<String>()

        val activeTasks = taskDao.getActiveTasksWithPotentialReminders()
        activeTasks.forEach { task ->
            syncTaskInternal(task.id, prefs, activeIds)
        }

        val activeSubtasks = subtaskDao.getActiveSubtasksWithPotentialReminders()
        activeSubtasks.forEach { subtask ->
            syncSubtaskInternal(subtask.id, prefs, activeIds)
        }

        val existingActive = reminderDao.getAllActive()
        existingActive.forEach { record ->
            if (record.id !in activeIds) {
                scheduler.cancelAlarm(record.requestCode, record.id)
                reminderDao.deactivate(record.id)
            }
        }
        MonitumLogger.d(
            "reminders_reconciled",
            "tasks=${activeTasks.size},subtasks=${activeSubtasks.size},active=${activeIds.size}"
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
        val effectiveFiredAt = maxOf(now, scheduledAt)
        val prefs = preferencesRepository.preferences.first()
        if (ReminderTimeCalculator.shouldIgnoreDuplicateFire(existing?.lastFiredAt, scheduledAt, now)) {
            MonitumLogger.d("reminder_duplicate_ignored", "id=$reminderId")
            if (triggerType == TriggerType.RECURRING_REMINDER &&
                (existing == null || !existing.isActive || existing.scheduledAt <= now)
            ) {
                when (entityType) {
                    ReminderEntityType.TASK -> syncTaskInternal(entityId, prefs)
                    ReminderEntityType.SUBTASK -> syncSubtaskInternal(entityId, prefs)
                }
            }
            return@withLock
        }

        when (entityType) {
            ReminderEntityType.TASK -> {
                val task = taskDao.getTaskById(entityId) ?: return@withLock
                val list = listDao.getListById(task.listId) ?: return@withLock
                val group = groupDao.getGroupById(list.groupId)
                val primaryId = ReminderTimeCalculator.reminderKey(ReminderEntityType.TASK, task.id)
                val primaryReqCode = ReminderTimeCalculator.stableRequestCode(primaryId)
                val snoozeId = ReminderTimeCalculator.snoozeReminderKey(ReminderEntityType.TASK, task.id)
                val snoozeReqCode = distinctSnoozeRequestCode(primaryReqCode, snoozeId)

                if (task.deletedAt != null || list.deletedAt != null || list.isArchived || task.isCompleted) {
                    scheduler.cancelAlarm(primaryReqCode, primaryId)
                    scheduler.cancelAlarm(snoozeReqCode, snoozeId)
                    reminderDao.deactivate(primaryId)
                    reminderDao.deactivate(snoozeId)
                    return@withLock
                }

                var rev = 0L
                var nextPrimaryTrigger: ComputedTrigger? = null
                database.withTransaction {
                    reminderDao.markFired(reminderId, effectiveFiredAt)
                    if (triggerType == TriggerType.SNOOZE) {
                        taskDao.setSnoozedUntil(task.id, null, now)
                        rev = backupSyncDao.recordMutationInTx(now, BackupMutationReason.REMINDER_MUTATION)
                    } else {
                        if (triggerType == TriggerType.RECURRING_REMINDER) {
                            taskDao.incrementRecurrenceOccurrenceCount(task.id, now)
                            rev = backupSyncDao.recordMutationInTx(now, BackupMutationReason.REMINDER_MUTATION)
                        }
                        val updatedTask = taskDao.getTaskById(task.id)
                        if (updatedTask != null) {
                            val candidate = ReminderCandidate(
                                id = primaryId,
                                entityType = ReminderEntityType.TASK,
                                entityId = updatedTask.id,
                                isDeleted = false,
                                isParentArchived = false,
                                isCompleted = updatedTask.isCompleted,
                                dueDate = updatedTask.dueDate,
                                reminderAt = updatedTask.reminderAt,
                                snoozedUntil = updatedTask.snoozedUntil,
                                lastFiredAt = effectiveFiredAt,
                                recurrenceRule = updatedTask.toRecurrenceRule(),
                                recurrenceOccurrenceCount = updatedTask.recurrenceOccurrenceCount
                            )
                            nextPrimaryTrigger = ReminderTimeCalculator.computePrimaryTrigger(
                                candidate = candidate,
                                dueDateReminderEnabled = prefs.dueDateReminderEnabled,
                                dueDateHour = prefs.dueDateReminderHour,
                                dueDateMinute = prefs.dueDateReminderMinute,
                                nowMillis = effectiveFiredAt,
                                onSearchExhausted = { detail ->
                                    diagnosticsStore?.recordError("重复提醒周期计算超出搜索上限：$detail")
                                }
                            )
                            nextPrimaryTrigger?.let { next ->
                                reminderDao.upsert(
                                    ScheduledReminderEntity(
                                        id = primaryId,
                                        entityType = ReminderEntityType.TASK.name,
                                        entityId = updatedTask.id,
                                        triggerType = next.triggerType.name,
                                        requestCode = primaryReqCode,
                                        scheduledAt = next.scheduleAtMillis,
                                        lastFiredAt = effectiveFiredAt,
                                        isActive = true
                                    )
                                )
                            }
                        }
                    }
                }

                // Register next alarm BEFORE posting notification so process death cannot drop the series.
                if (triggerType == TriggerType.SNOOZE) {
                    scheduler.cancelAlarm(existing?.requestCode ?: snoozeReqCode, reminderId)
                    syncTaskInternal(task.id, prefs)
                } else {
                    val next = nextPrimaryTrigger
                    if (next != null) {
                        scheduler.scheduleAlarm(
                            reminderId = primaryId,
                            entityType = ReminderEntityType.TASK,
                            entityId = task.id,
                            triggerType = next.triggerType,
                            requestCode = primaryReqCode,
                            triggerAtMillis = next.scheduleAtMillis
                        )
                    } else {
                        scheduler.cancelAlarm(primaryReqCode, primaryId)
                    }
                }

                if (rev > 0L) {
                    runCatching { backupMutationTrigger.onDataMutated(rev, BackupMutationReason.REMINDER_MUTATION) }
                }

                val accentColor = MonitumColorPalettes.specFor(prefs.colorTheme).notificationAccentArgb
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
            }

            ReminderEntityType.SUBTASK -> {
                val subtask = subtaskDao.getSubtaskById(entityId) ?: return@withLock
                val parentTask = taskDao.getTaskById(subtask.taskId) ?: return@withLock
                val list = listDao.getListById(parentTask.listId) ?: return@withLock
                val group = groupDao.getGroupById(list.groupId)
                val primaryId = ReminderTimeCalculator.reminderKey(ReminderEntityType.SUBTASK, subtask.id)
                val primaryReqCode = ReminderTimeCalculator.stableRequestCode(primaryId)
                val snoozeId = ReminderTimeCalculator.snoozeReminderKey(ReminderEntityType.SUBTASK, subtask.id)
                val snoozeReqCode = distinctSnoozeRequestCode(primaryReqCode, snoozeId)

                if (subtask.deletedAt != null || parentTask.deletedAt != null || list.deletedAt != null ||
                    list.isArchived || parentTask.isCompleted || subtask.isCompleted
                ) {
                    scheduler.cancelAlarm(primaryReqCode, primaryId)
                    scheduler.cancelAlarm(snoozeReqCode, snoozeId)
                    reminderDao.deactivate(primaryId)
                    reminderDao.deactivate(snoozeId)
                    return@withLock
                }

                var rev = 0L
                var nextPrimaryTrigger: ComputedTrigger? = null
                database.withTransaction {
                    reminderDao.markFired(reminderId, effectiveFiredAt)
                    if (triggerType == TriggerType.SNOOZE) {
                        subtaskDao.setSnoozedUntil(subtask.id, null, now)
                        rev = backupSyncDao.recordMutationInTx(now, BackupMutationReason.REMINDER_MUTATION)
                    } else {
                        if (triggerType == TriggerType.RECURRING_REMINDER) {
                            subtaskDao.incrementRecurrenceOccurrenceCount(subtask.id, now)
                            rev = backupSyncDao.recordMutationInTx(now, BackupMutationReason.REMINDER_MUTATION)
                        }
                        val updatedSubtask = subtaskDao.getSubtaskById(subtask.id)
                        if (updatedSubtask != null) {
                            val candidate = ReminderCandidate(
                                id = primaryId,
                                entityType = ReminderEntityType.SUBTASK,
                                entityId = updatedSubtask.id,
                                isDeleted = false,
                                isParentArchived = false,
                                isCompleted = updatedSubtask.isCompleted || parentTask.isCompleted,
                                dueDate = updatedSubtask.dueDate,
                                reminderAt = updatedSubtask.reminderAt,
                                snoozedUntil = updatedSubtask.snoozedUntil,
                                lastFiredAt = effectiveFiredAt,
                                recurrenceRule = updatedSubtask.toRecurrenceRule(),
                                recurrenceOccurrenceCount = updatedSubtask.recurrenceOccurrenceCount
                            )
                            nextPrimaryTrigger = ReminderTimeCalculator.computePrimaryTrigger(
                                candidate = candidate,
                                dueDateReminderEnabled = prefs.dueDateReminderEnabled,
                                dueDateHour = prefs.dueDateReminderHour,
                                dueDateMinute = prefs.dueDateReminderMinute,
                                nowMillis = effectiveFiredAt,
                                onSearchExhausted = { detail ->
                                    diagnosticsStore?.recordError("重复提醒周期计算超出搜索上限：$detail")
                                }
                            )
                            nextPrimaryTrigger?.let { next ->
                                reminderDao.upsert(
                                    ScheduledReminderEntity(
                                        id = primaryId,
                                        entityType = ReminderEntityType.SUBTASK.name,
                                        entityId = updatedSubtask.id,
                                        triggerType = next.triggerType.name,
                                        requestCode = primaryReqCode,
                                        scheduledAt = next.scheduleAtMillis,
                                        lastFiredAt = effectiveFiredAt,
                                        isActive = true
                                    )
                                )
                            }
                        }
                    }
                }

                if (triggerType == TriggerType.SNOOZE) {
                    scheduler.cancelAlarm(existing?.requestCode ?: snoozeReqCode, reminderId)
                    syncSubtaskInternal(subtask.id, prefs)
                } else {
                    val next = nextPrimaryTrigger
                    if (next != null) {
                        scheduler.scheduleAlarm(
                            reminderId = primaryId,
                            entityType = ReminderEntityType.SUBTASK,
                            entityId = subtask.id,
                            triggerType = next.triggerType,
                            requestCode = primaryReqCode,
                            triggerAtMillis = next.scheduleAtMillis
                        )
                    } else {
                        scheduler.cancelAlarm(primaryReqCode, primaryId)
                    }
                }

                if (rev > 0L) {
                    runCatching { backupMutationTrigger.onDataMutated(rev, BackupMutationReason.REMINDER_MUTATION) }
                }

                val accentColor = MonitumColorPalettes.specFor(prefs.colorTheme).notificationAccentArgb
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

    private fun distinctSnoozeRequestCode(primaryReqCode: Int, snoozeId: String): Int {
        val code = ReminderTimeCalculator.stableRequestCode(snoozeId)
        return if (code == primaryReqCode) code + 1 else code
    }

    private suspend fun syncTaskInternal(
        taskId: String,
        prefs: UserPreferences,
        activeIds: MutableSet<String>? = null
    ) {
        val primaryId = ReminderTimeCalculator.reminderKey(ReminderEntityType.TASK, taskId)
        val primaryReqCode = ReminderTimeCalculator.stableRequestCode(primaryId)
        val snoozeId = ReminderTimeCalculator.snoozeReminderKey(ReminderEntityType.TASK, taskId)
        val snoozeReqCode = distinctSnoozeRequestCode(primaryReqCode, snoozeId)
        val existingPrimary = reminderDao.getById(primaryId)
        val existingSnooze = reminderDao.getById(snoozeId)
        val task = taskDao.getTaskById(taskId)

        if (task == null) {
            scheduler.cancelAlarm(primaryReqCode, primaryId)
            scheduler.cancelAlarm(snoozeReqCode, snoozeId)
            reminderDao.deactivate(primaryId)
            reminderDao.deactivate(snoozeId)
            return
        }

        val list = listDao.getListById(task.listId)
        val now = clock()
        val isDeleted = task.deletedAt != null || list == null || list.deletedAt != null
        val isParentArchived = list?.isArchived != false

        val primaryCandidate = ReminderCandidate(
            id = primaryId,
            entityType = ReminderEntityType.TASK,
            entityId = task.id,
            isDeleted = isDeleted,
            isParentArchived = isParentArchived,
            isCompleted = task.isCompleted,
            dueDate = task.dueDate,
            reminderAt = task.reminderAt,
            snoozedUntil = task.snoozedUntil,
            lastFiredAt = existingPrimary?.lastFiredAt,
            recurrenceRule = task.toRecurrenceRule(),
            recurrenceOccurrenceCount = task.recurrenceOccurrenceCount
        )
        val nextPrimary = ReminderTimeCalculator.computePrimaryTrigger(
            candidate = primaryCandidate,
            dueDateReminderEnabled = prefs.dueDateReminderEnabled,
            dueDateHour = prefs.dueDateReminderHour,
            dueDateMinute = prefs.dueDateReminderMinute,
            nowMillis = now,
            onSearchExhausted = { detail ->
                diagnosticsStore?.recordError("重复提醒周期计算超出搜索上限：$detail")
            }
        )

        if (nextPrimary == null) {
            scheduler.cancelAlarm(primaryReqCode, primaryId)
            reminderDao.deactivate(primaryId)
        } else {
            reminderDao.upsert(
                ScheduledReminderEntity(
                    id = primaryId,
                    entityType = ReminderEntityType.TASK.name,
                    entityId = task.id,
                    triggerType = nextPrimary.triggerType.name,
                    requestCode = primaryReqCode,
                    scheduledAt = nextPrimary.scheduleAtMillis,
                    lastFiredAt = existingPrimary?.lastFiredAt,
                    isActive = true
                )
            )
            scheduler.scheduleAlarm(
                reminderId = primaryId,
                entityType = ReminderEntityType.TASK,
                entityId = task.id,
                triggerType = nextPrimary.triggerType,
                requestCode = primaryReqCode,
                triggerAtMillis = nextPrimary.scheduleAtMillis
            )
            activeIds?.add(primaryId)
        }

        val snoozeCandidate = primaryCandidate.copy(
            id = snoozeId,
            lastFiredAt = existingSnooze?.lastFiredAt
        )
        val nextSnooze = ReminderTimeCalculator.computeSnoozeTrigger(snoozeCandidate, now)
        if (nextSnooze == null) {
            scheduler.cancelAlarm(snoozeReqCode, snoozeId)
            reminderDao.deactivate(snoozeId)
        } else {
            reminderDao.upsert(
                ScheduledReminderEntity(
                    id = snoozeId,
                    entityType = ReminderEntityType.TASK.name,
                    entityId = task.id,
                    triggerType = TriggerType.SNOOZE.name,
                    requestCode = snoozeReqCode,
                    scheduledAt = nextSnooze.scheduleAtMillis,
                    lastFiredAt = existingSnooze?.lastFiredAt,
                    isActive = true
                )
            )
            scheduler.scheduleAlarm(
                reminderId = snoozeId,
                entityType = ReminderEntityType.TASK,
                entityId = task.id,
                triggerType = TriggerType.SNOOZE,
                requestCode = snoozeReqCode,
                triggerAtMillis = nextSnooze.scheduleAtMillis
            )
            activeIds?.add(snoozeId)
        }
    }

    private suspend fun syncSubtaskInternal(
        subtaskId: String,
        prefs: UserPreferences,
        activeIds: MutableSet<String>? = null
    ) {
        val primaryId = ReminderTimeCalculator.reminderKey(ReminderEntityType.SUBTASK, subtaskId)
        val primaryReqCode = ReminderTimeCalculator.stableRequestCode(primaryId)
        val snoozeId = ReminderTimeCalculator.snoozeReminderKey(ReminderEntityType.SUBTASK, subtaskId)
        val snoozeReqCode = distinctSnoozeRequestCode(primaryReqCode, snoozeId)
        val existingPrimary = reminderDao.getById(primaryId)
        val existingSnooze = reminderDao.getById(snoozeId)
        val subtask = subtaskDao.getSubtaskById(subtaskId)

        if (subtask == null) {
            scheduler.cancelAlarm(primaryReqCode, primaryId)
            scheduler.cancelAlarm(snoozeReqCode, snoozeId)
            reminderDao.deactivate(primaryId)
            reminderDao.deactivate(snoozeId)
            return
        }

        val parentTask = taskDao.getTaskById(subtask.taskId)
        val list = parentTask?.let { listDao.getListById(it.listId) }
        val now = clock()
        val isDeleted = subtask.deletedAt != null || parentTask == null || parentTask.deletedAt != null ||
            list == null || list.deletedAt != null
        val isParentArchived = list?.isArchived != false

        val primaryCandidate = ReminderCandidate(
            id = primaryId,
            entityType = ReminderEntityType.SUBTASK,
            entityId = subtask.id,
            isDeleted = isDeleted,
            isParentArchived = isParentArchived,
            isCompleted = subtask.isCompleted || parentTask?.isCompleted == true,
            dueDate = subtask.dueDate,
            reminderAt = subtask.reminderAt,
            snoozedUntil = subtask.snoozedUntil,
            lastFiredAt = existingPrimary?.lastFiredAt,
            recurrenceRule = subtask.toRecurrenceRule(),
            recurrenceOccurrenceCount = subtask.recurrenceOccurrenceCount
        )
        val nextPrimary = ReminderTimeCalculator.computePrimaryTrigger(
            candidate = primaryCandidate,
            dueDateReminderEnabled = prefs.dueDateReminderEnabled,
            dueDateHour = prefs.dueDateReminderHour,
            dueDateMinute = prefs.dueDateReminderMinute,
            nowMillis = now,
            onSearchExhausted = { detail ->
                diagnosticsStore?.recordError("重复提醒周期计算超出搜索上限：$detail")
            }
        )

        if (nextPrimary == null) {
            scheduler.cancelAlarm(primaryReqCode, primaryId)
            reminderDao.deactivate(primaryId)
        } else {
            reminderDao.upsert(
                ScheduledReminderEntity(
                    id = primaryId,
                    entityType = ReminderEntityType.SUBTASK.name,
                    entityId = subtask.id,
                    triggerType = nextPrimary.triggerType.name,
                    requestCode = primaryReqCode,
                    scheduledAt = nextPrimary.scheduleAtMillis,
                    lastFiredAt = existingPrimary?.lastFiredAt,
                    isActive = true
                )
            )
            scheduler.scheduleAlarm(
                reminderId = primaryId,
                entityType = ReminderEntityType.SUBTASK,
                entityId = subtask.id,
                triggerType = nextPrimary.triggerType,
                requestCode = primaryReqCode,
                triggerAtMillis = nextPrimary.scheduleAtMillis
            )
            activeIds?.add(primaryId)
        }

        val snoozeCandidate = primaryCandidate.copy(
            id = snoozeId,
            lastFiredAt = existingSnooze?.lastFiredAt
        )
        val nextSnooze = ReminderTimeCalculator.computeSnoozeTrigger(snoozeCandidate, now)
        if (nextSnooze == null) {
            scheduler.cancelAlarm(snoozeReqCode, snoozeId)
            reminderDao.deactivate(snoozeId)
        } else {
            reminderDao.upsert(
                ScheduledReminderEntity(
                    id = snoozeId,
                    entityType = ReminderEntityType.SUBTASK.name,
                    entityId = subtask.id,
                    triggerType = TriggerType.SNOOZE.name,
                    requestCode = snoozeReqCode,
                    scheduledAt = nextSnooze.scheduleAtMillis,
                    lastFiredAt = existingSnooze?.lastFiredAt,
                    isActive = true
                )
            )
            scheduler.scheduleAlarm(
                reminderId = snoozeId,
                entityType = ReminderEntityType.SUBTASK,
                entityId = subtask.id,
                triggerType = TriggerType.SNOOZE,
                requestCode = snoozeReqCode,
                triggerAtMillis = nextSnooze.scheduleAtMillis
            )
            activeIds?.add(snoozeId)
        }
    }
}
