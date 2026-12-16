package com.monitum.app.data.repository

import androidx.room.withTransaction
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.local.entity.BackupMutationReason
import com.monitum.app.data.local.entity.CaseListEntity
import com.monitum.app.data.local.entity.GroupEntity
import com.monitum.app.data.local.entity.GroupWithStats
import com.monitum.app.data.local.entity.ListWithStats
import com.monitum.app.data.local.entity.SearchHit
import com.monitum.app.data.local.entity.SearchHitType
import com.monitum.app.data.local.entity.SubtaskEntity
import com.monitum.app.data.local.entity.TaskEntity
import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.data.local.entity.TaskWithProgress
import com.monitum.app.data.local.entity.TemplateSubtaskDraft
import com.monitum.app.data.local.entity.TrashEntry
import com.monitum.app.data.local.entity.TrashItemType
import com.monitum.app.data.local.entity.WorkflowTemplateDetail
import com.monitum.app.data.local.entity.WorkflowTemplateEntity
import com.monitum.app.data.local.entity.WorkflowTemplateSubtaskEntity
import com.monitum.app.data.local.entity.WorkflowTemplateSummary
import com.monitum.app.data.local.entity.WorkflowTemplateTaskEntity
import com.monitum.app.data.local.entity.WorkflowTemplateTaskWithSubtasks
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.data.preferences.UserPreferences
import com.monitum.app.reminder.RecurrenceCalculator
import com.monitum.app.reminder.RecurrenceRule
import com.monitum.app.util.DateTimeUtils
import com.monitum.app.util.MonitumLogger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.util.UUID
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

data class GeneratedCaseResult(
    val list: CaseListEntity,
    val generatedTaskCount: Int,
    val generatedSubtaskCount: Int,
    val revision: Long
)

class MonitumRepository(
    private val database: MonitumDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val todayProvider: () -> String = { DateTimeUtils.todayIsoDate() },
    private val preferencesRepository: UserPreferencesRepository? = null
) {
    companion object {
        const val SYSTEM_INBOX_GROUP_ID = "system_inbox_group"
        const val SYSTEM_INBOX_LIST_ID = "system_inbox_list"
    }

    private val groupDao = database.groupDao()
    private val caseListDao = database.caseListDao()
    private val taskDao = database.taskDao()
    private val subtaskDao = database.subtaskDao()
    private val backupSyncDao = database.backupSyncDao()
    private val workflowTemplateDao = database.workflowTemplateDao()

    @Volatile
    var reminderSyncHook: ReminderSyncHook = NoOpReminderSyncHook

    @Volatile
    var backupMutationTrigger: BackupMutationTrigger = NoOpBackupMutationTrigger

    @Volatile
    internal var beforeCommitHookForTesting: (suspend () -> Unit)? = null

    private suspend fun <T> runTrackedMutationWithRevision(
        reason: String,
        now: Long = clock(),
        block: suspend () -> T
    ): Pair<T, Long> {
        var revision = 0L
        val result = database.withTransaction {
            val out = block()
            beforeCommitHookForTesting?.invoke()
            revision = backupSyncDao.recordMutationInTx(now, reason)
            out
        }
        if (revision > 0L) {
            backupMutationTrigger.onDataMutated(revision, reason)
        }
        return result to revision
    }

    private suspend fun <T> runTrackedMutation(
        reason: String,
        now: Long = clock(),
        block: suspend () -> T
    ): T = runTrackedMutationWithRevision(reason, now, block).first

    private suspend fun currentPreferences(): UserPreferences =
        preferencesRepository?.preferences?.first() ?: UserPreferences()

    private fun occurrenceTimestamp(
        reminderAt: Long?,
        dueDate: String?,
        preferences: UserPreferences,
        rule: RecurrenceRule
    ): Long? = reminderAt ?: DateTimeUtils.computeDueDateReminderEpochMillis(
        dueDate = dueDate,
        hour = preferences.dueDateReminderHour,
        minute = preferences.dueDateReminderMinute,
        zoneId = rule.timezoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
            ?: ZoneId.systemDefault()
    )

    private fun shiftedDueDate(
        dueDate: String?,
        currentOccurrenceAt: Long,
        nextOccurrenceAt: Long,
        rule: RecurrenceRule
    ): String? {
        val currentDueDate = DateTimeUtils.parseIsoDate(dueDate) ?: return null
        val zone = rule.timezoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
            ?: ZoneId.systemDefault()
        val currentScheduleDate = Instant.ofEpochMilli(currentOccurrenceAt).atZone(zone).toLocalDate()
        val nextScheduleDate = Instant.ofEpochMilli(nextOccurrenceAt).atZone(zone).toLocalDate()
        val dueOffset = ChronoUnit.DAYS.between(currentScheduleDate, currentDueDate)
        return nextScheduleDate.plusDays(dueOffset).toString()
    }

    private fun shiftSubtaskReminder(
        reminderAt: Long?,
        dayOffset: Long,
        zoneId: ZoneId
    ): Long? = reminderAt?.let {
        Instant.ofEpochMilli(it).atZone(zoneId).plusDays(dayOffset).toInstant().toEpochMilli()
    }

    /**
     * Ensures the protected System Inbox ("收集箱 › 待整理") exists for context-free global capture.
     */
    suspend fun ensureSystemInboxExists() {
        val now = clock()
        var modified = false
        var revision = 0L
        database.withTransaction {
            val groupInserted = groupDao.insertGroupIfAbsent(
                GroupEntity(
                    id = SYSTEM_INBOX_GROUP_ID,
                    name = "收集箱",
                    colorHex = 0xFF647C70L,
                    iconKey = "inbox",
                    sortOrder = 9999,
                    isExpanded = true,
                    isSystem = true,
                    createdAt = now,
                    updatedAt = now
                )
            ) != -1L
            if (groupInserted) {
                modified = true
            }
            val listInserted = caseListDao.insertListIfAbsent(
                CaseListEntity(
                    id = SYSTEM_INBOX_LIST_ID,
                    groupId = SYSTEM_INBOX_GROUP_ID,
                    title = "待整理",
                    description = "全局快速录入的默认收件箱，可随时整理归类到具体清单或案件",
                    colorHex = 0xFF647C70L,
                    iconKey = "inbox",
                    sortOrder = 0,
                    isSystem = true,
                    createdAt = now,
                    updatedAt = now
                )
            ) != -1L
            if (listInserted) {
                modified = true
            } else {
                val existingList = caseListDao.getListById(SYSTEM_INBOX_LIST_ID)
                if (existingList != null && (existingList.deletedAt != null || existingList.isArchived)) {
                    caseListDao.setDeletedAt(SYSTEM_INBOX_LIST_ID, null, now)
                    caseListDao.setArchived(SYSTEM_INBOX_LIST_ID, false, null, now)
                    modified = true
                }
            }
            if (modified) {
                revision = backupSyncDao.recordMutationInTx(now, BackupMutationReason.SYSTEM_INIT)
            }
        }
        if (modified && revision > 0L) {
            backupMutationTrigger.onDataMutated(revision, BackupMutationReason.SYSTEM_INIT)
        }
    }

    // --- Group queries & mutations ---

    fun observeGroupsWithStats(): Flow<List<GroupWithStats>> =
        groupDao.observeGroupsWithStats(todayProvider())

    fun observeAllGroups(): Flow<List<GroupEntity>> =
        groupDao.observeAllGroups()

    fun observeGroupById(groupId: String): Flow<GroupEntity?> =
        groupDao.observeGroupById(groupId)

    suspend fun getGroupById(groupId: String): GroupEntity? =
        groupDao.getGroupById(groupId)

    suspend fun createGroup(
        name: String,
        colorHex: Long = 0xFF556E62L,
        iconKey: String = "folder",
        id: String = UUID.randomUUID().toString()
    ): GroupEntity {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Group name must not be blank" }
        val now = clock()
        val entity = runTrackedMutation(BackupMutationReason.GROUP_MUTATION, now) {
            val nextOrder = groupDao.getNextSortOrder()
            GroupEntity(
                id = id,
                name = trimmed,
                colorHex = colorHex,
                iconKey = iconKey,
                sortOrder = nextOrder,
                isExpanded = true,
                createdAt = now,
                updatedAt = now
            ).also { groupDao.insertGroup(it) }
        }
        MonitumLogger.d("group_created", "id=${entity.id}")
        return entity
    }

    suspend fun updateGroup(
        groupId: String,
        name: String,
        colorHex: Long,
        iconKey: String
    ) {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Group name must not be blank" }
        val updated = runTrackedMutation(BackupMutationReason.GROUP_MUTATION) {
            val existing = groupDao.getGroupById(groupId) ?: return@runTrackedMutation false
            groupDao.updateGroup(
                existing.copy(
                    name = trimmed,
                    colorHex = colorHex,
                    iconKey = iconKey,
                    updatedAt = clock()
                )
            )
            true
        }
        if (updated) MonitumLogger.d("group_updated", "id=$groupId")
    }

    suspend fun setGroupExpanded(groupId: String, expanded: Boolean) {
        groupDao.setExpanded(groupId, expanded, clock())
    }

    suspend fun reorderGroups(orderedIds: List<String>) {
        if (orderedIds.isEmpty()) return
        val now = clock()
        runTrackedMutation(BackupMutationReason.GROUP_MUTATION, now) {
            orderedIds.forEachIndexed { index, groupId ->
                groupDao.updateSortOrder(groupId, index, now)
            }
        }
    }

    suspend fun deleteGroupSafely(groupId: String): DeleteGroupResult {
        val group = groupDao.getGroupById(groupId) ?: return DeleteGroupResult.NotFound
        if (group.isSystem) {
            return DeleteGroupResult.ProtectedSystemGroup
        }
        val totalLists = groupDao.countAllListsInGroupIncludingTrash(groupId)
        if (totalLists > 0) {
            return DeleteGroupResult.RequiresListMigration(totalLists)
        }
        runTrackedMutation(BackupMutationReason.GROUP_MUTATION) {
            groupDao.deleteGroupById(groupId)
        }
        MonitumLogger.d("group_deleted", "id=$groupId")
        return DeleteGroupResult.Deleted
    }

    suspend fun migrateListsAndDeleteGroup(
        sourceGroupId: String,
        targetGroupId: String
    ): Boolean {
        if (sourceGroupId == targetGroupId) return false
        val source = groupDao.getGroupById(sourceGroupId) ?: return false
        if (source.isSystem) return false
        groupDao.getGroupById(targetGroupId) ?: return false

        val now = clock()
        runTrackedMutation(BackupMutationReason.GROUP_MUTATION, now) {
            caseListDao.moveAllListsToGroup(sourceGroupId, targetGroupId, now)
            groupDao.deleteGroupById(sourceGroupId)
        }
        reminderSyncHook.onReconcileAll()
        MonitumLogger.d("group_migrated_and_deleted", "from=$sourceGroupId,to=$targetGroupId")
        return true
    }

    // --- List / Case queries & mutations ---

    fun observeListsByGroup(groupId: String, includeArchived: Boolean = false): Flow<List<ListWithStats>> =
        caseListDao.observeListsByGroup(groupId, includeArchived, todayProvider())

    fun observeAllActiveLists(): Flow<List<ListWithStats>> =
        caseListDao.observeAllActiveLists(todayProvider())

    fun observeArchivedLists(): Flow<List<ListWithStats>> =
        caseListDao.observeArchivedLists(todayProvider())

    fun observeListWithStats(listId: String): Flow<ListWithStats?> =
        caseListDao.observeListWithStats(listId, todayProvider())

    suspend fun getListById(listId: String): CaseListEntity? =
        caseListDao.getListById(listId)

    suspend fun createList(
        groupId: String,
        title: String,
        description: String = "",
        notes: String = "",
        colorHex: Long? = null,
        iconKey: String = "briefcase",
        id: String = UUID.randomUUID().toString()
    ): CaseListEntity {
        val trimmed = title.trim()
        require(trimmed.isNotEmpty()) { "List title must not be blank" }
        val now = clock()
        val entity = runTrackedMutation(BackupMutationReason.LIST_MUTATION, now) {
            requireNotNull(groupDao.getGroupById(groupId)) { "Parent group not found: $groupId" }
            val nextOrder = caseListDao.getNextSortOrder(groupId)
            CaseListEntity(
                id = id,
                groupId = groupId,
                title = trimmed,
                description = description.trim(),
                notes = notes,
                colorHex = colorHex,
                iconKey = iconKey,
                sortOrder = nextOrder,
                createdAt = now,
                updatedAt = now
            ).also { caseListDao.insertList(it) }
        }
        MonitumLogger.d("list_created", "id=${entity.id},groupId=$groupId")
        return entity
    }

    suspend fun updateList(
        listId: String,
        title: String,
        description: String,
        notes: String,
        colorHex: Long?,
        iconKey: String
    ) {
        val trimmed = title.trim()
        require(trimmed.isNotEmpty()) { "List title must not be blank" }
        val updated = runTrackedMutation(BackupMutationReason.LIST_MUTATION) {
            val existing = caseListDao.getListById(listId) ?: return@runTrackedMutation false
            caseListDao.updateList(
                existing.copy(
                    title = trimmed,
                    description = description.trim(),
                    notes = notes,
                    colorHex = colorHex,
                    iconKey = iconKey,
                    updatedAt = clock()
                )
            )
            true
        }
        if (updated) MonitumLogger.d("list_updated", "id=$listId")
    }

    /**
     * Atomically moves an entire List/Case to another Group without recreating any child items.
     */
    suspend fun moveListToGroup(listId: String, targetGroupId: String): Boolean {
        val existing = caseListDao.getListById(listId) ?: return false
        if (existing.isSystem) return false
        if (existing.groupId == targetGroupId) return true
        groupDao.getGroupById(targetGroupId) ?: return false

        val now = clock()
        runTrackedMutation(BackupMutationReason.LIST_MUTATION, now) {
            val nextOrder = caseListDao.getNextSortOrder(targetGroupId)
            caseListDao.moveListToGroup(
                listId = listId,
                targetGroupId = targetGroupId,
                newSortOrder = nextOrder,
                updatedAt = now
            )
        }
        MonitumLogger.d("list_moved", "id=$listId,to=$targetGroupId")
        return true
    }

    suspend fun reorderListsInGroup(orderedListIds: List<String>) {
        if (orderedListIds.isEmpty()) return
        val now = clock()
        runTrackedMutation(BackupMutationReason.LIST_MUTATION, now) {
            orderedListIds.forEachIndexed { index, listId ->
                caseListDao.updateSortOrder(listId, index, now)
            }
        }
    }

    suspend fun setListArchived(listId: String, archived: Boolean) {
        val existing = caseListDao.getListById(listId) ?: return
        if (existing.isSystem && archived) return
        val now = clock()
        runTrackedMutation(BackupMutationReason.LIST_MUTATION, now) {
            caseListDao.setArchived(
                listId = listId,
                archived = archived,
                archivedAt = if (archived) now else null,
                updatedAt = now
            )
        }
        reminderSyncHook.onListChanged(listId)
        MonitumLogger.d("list_archive_changed", "id=$listId,archived=$archived")
    }

    suspend fun softDeleteList(listId: String) {
        val existing = caseListDao.getListById(listId) ?: return
        if (existing.isSystem) return
        val now = clock()
        runTrackedMutation(BackupMutationReason.LIST_MUTATION, now) {
            caseListDao.setDeletedAt(listId, now, now)
        }
        reminderSyncHook.onListChanged(listId)
        MonitumLogger.d("list_soft_deleted", "id=$listId")
    }

    suspend fun restoreList(listId: String) {
        val now = clock()
        runTrackedMutation(BackupMutationReason.LIST_MUTATION, now) {
            caseListDao.setDeletedAt(listId, null, now)
        }
        reminderSyncHook.onListChanged(listId)
        MonitumLogger.d("list_restored", "id=$listId")
    }

    suspend fun permanentlyDeleteListWithChildren(listId: String) {
        runTrackedMutation(BackupMutationReason.LIST_MUTATION) {
            subtaskDao.permanentlyDeleteSubtasksByList(listId)
            taskDao.permanentlyDeleteTasksByList(listId)
            caseListDao.permanentlyDeleteList(listId)
        }
        reminderSyncHook.onListChanged(listId)
        MonitumLogger.d("list_permanently_deleted", "id=$listId")
    }

    // --- Task queries & mutations ---

    fun observeTasksInList(listId: String): Flow<List<TaskWithProgress>> =
        taskDao.observeTasksInList(listId, todayProvider())

    fun observeTaskWithProgress(taskId: String): Flow<TaskWithProgress?> =
        taskDao.observeTaskWithProgress(taskId, todayProvider())

    suspend fun getTaskById(taskId: String): TaskEntity? =
        taskDao.getTaskById(taskId)

    suspend fun createTask(
        listId: String,
        title: String,
        description: String = "",
        dueDate: String? = null,
        reminderAt: Long? = null,
        priority: TaskPriority = TaskPriority.NORMAL,
        addToMyDay: Boolean = false,
        recurrenceRule: RecurrenceRule = RecurrenceRule(),
        id: String = UUID.randomUUID().toString()
    ): TaskEntity {
        val trimmed = title.trim()
        require(trimmed.isNotEmpty()) { "Task title must not be blank" }
        if (listId == SYSTEM_INBOX_LIST_ID) {
            ensureSystemInboxExists()
        }
        val now = clock()
        val prefs = currentPreferences()
        val occurrenceAt = if (recurrenceRule.isRepeating) {
            occurrenceTimestamp(reminderAt, dueDate, prefs, recurrenceRule)
        } else {
            null
        }
        val entity = runTrackedMutation(BackupMutationReason.TASK_MUTATION, now) {
            requireNotNull(caseListDao.getListById(listId)) { "Parent list not found: $listId" }
            val nextOrder = taskDao.getNextSortOrder(listId)
            TaskEntity(
                id = id,
                listId = listId,
                title = trimmed,
                description = description.trim(),
                dueDate = dueDate,
                reminderAt = reminderAt,
                priority = priority.level,
                isCompleted = false,
                myDayDate = if (addToMyDay) todayProvider() else null,
                sortOrder = nextOrder,
                recurrenceType = recurrenceRule.type.name,
                recurrenceInterval = recurrenceRule.interval.coerceAtLeast(1),
                recurrenceUnit = recurrenceRule.unit.name,
                recurrenceWeekdays = recurrenceRule.serializeWeekdays(),
                recurrenceEndType = recurrenceRule.endType.name,
                recurrenceEndDate = recurrenceRule.endDate,
                recurrenceMaxOccurrences = recurrenceRule.maxOccurrences,
                recurrenceOccurrenceCount = 0,
                recurrenceTimezone = recurrenceRule.timezoneId,
                recurrenceSeriesId = if (recurrenceRule.isRepeating) UUID.randomUUID().toString() else null,
                recurrenceOccurrenceIndex = 0,
                recurrenceAnchorAt = occurrenceAt,
                occurrenceScheduledAt = occurrenceAt,
                createdAt = now,
                updatedAt = now
            ).also { taskDao.insertTask(it) }
        }
        reminderSyncHook.onTaskChanged(entity.id)
        MonitumLogger.d("task_created", "id=${entity.id},listId=$listId")
        return entity
    }

    suspend fun updateTask(
        taskId: String,
        title: String? = null,
        description: String? = null,
        dueDate: String? = null,
        clearDueDate: Boolean = false,
        reminderAt: Long? = null,
        clearReminder: Boolean = false,
        priority: TaskPriority? = null,
        recurrenceRule: RecurrenceRule? = null
    ) {
        val now = clock()
        val prefs = currentPreferences()
        var scheduleEdited = false
        val didUpdate = runTrackedMutation(BackupMutationReason.TASK_MUTATION, now) {
            val existing = taskDao.getTaskById(taskId) ?: return@runTrackedMutation false
            val newTitle = title?.trim() ?: existing.title
            require(newTitle.isNotEmpty()) { "Task title must not be blank" }
            val newDueDate = if (clearDueDate) null else (dueDate ?: existing.dueDate)
            val newReminderAt = if (clearReminder) null else (reminderAt ?: existing.reminderAt)
            val previousRule = existing.toRecurrenceRule()
            val newRule = recurrenceRule ?: previousRule
            val ruleChanged = recurrenceRule != null && recurrenceRule != previousRule
            val wasRepeating = previousRule.isRepeating
            val isRepeating = newRule.isRepeating
            val scheduleFieldsChanged = (dueDate != null && dueDate != existing.dueDate) ||
                (clearDueDate && existing.dueDate != null) ||
                (reminderAt != null && reminderAt != existing.reminderAt) ||
                (clearReminder && existing.reminderAt != null)
            val anchorMustReset = scheduleFieldsChanged || ruleChanged
            val effectiveScheduleAt = if (isRepeating) {
                if (anchorMustReset || existing.occurrenceScheduledAt == null) {
                    occurrenceTimestamp(newReminderAt, newDueDate, prefs, newRule)
                } else {
                    existing.occurrenceScheduledAt
                }
            } else {
                existing.occurrenceScheduledAt
            }
            val seriesId = if (isRepeating) {
                existing.recurrenceSeriesId ?: if (!wasRepeating) UUID.randomUUID().toString() else existing.id
            } else {
                existing.recurrenceSeriesId
            }
            val occurrenceIndex = if (isRepeating && !wasRepeating && existing.recurrenceSeriesId == null) {
                0
            } else {
                existing.recurrenceOccurrenceIndex.coerceAtLeast(0)
            }

            val updated = existing.copy(
                title = newTitle,
                description = description ?: existing.description,
                dueDate = newDueDate,
                reminderAt = newReminderAt,
                snoozedUntil = if (clearReminder || reminderAt != null) null else existing.snoozedUntil,
                priority = priority?.level ?: existing.priority,
                recurrenceType = recurrenceRule?.type?.name ?: existing.recurrenceType,
                recurrenceInterval = recurrenceRule?.interval?.coerceAtLeast(1) ?: existing.recurrenceInterval,
                recurrenceUnit = recurrenceRule?.unit?.name ?: existing.recurrenceUnit,
                recurrenceWeekdays = recurrenceRule?.serializeWeekdays() ?: existing.recurrenceWeekdays,
                recurrenceEndType = recurrenceRule?.endType?.name ?: existing.recurrenceEndType,
                recurrenceEndDate = if (recurrenceRule != null) recurrenceRule.endDate else existing.recurrenceEndDate,
                recurrenceMaxOccurrences = if (recurrenceRule != null) recurrenceRule.maxOccurrences else existing.recurrenceMaxOccurrences,
                recurrenceOccurrenceCount = 0,
                recurrenceTimezone = if (recurrenceRule != null) recurrenceRule.timezoneId else existing.recurrenceTimezone,
                recurrenceSeriesId = seriesId,
                recurrenceOccurrenceIndex = occurrenceIndex,
                recurrenceAnchorAt = if (isRepeating && (anchorMustReset || existing.recurrenceAnchorAt == null)) {
                    effectiveScheduleAt
                } else {
                    existing.recurrenceAnchorAt
                },
                occurrenceScheduledAt = if (anchorMustReset || existing.occurrenceScheduledAt == null) {
                    effectiveScheduleAt
                } else {
                    existing.occurrenceScheduledAt
                },
                updatedAt = now
            )
            scheduleEdited = scheduleFieldsChanged || ruleChanged

            taskDao.updateTask(updated)
            true
        }
        if (!didUpdate) return
        if (scheduleEdited) {
            reminderSyncHook.onTaskScheduleEdited(taskId)
        } else {
            reminderSyncHook.onTaskChanged(taskId)
        }
        MonitumLogger.d("task_updated", "id=$taskId")
    }

    suspend fun moveTaskToList(taskId: String, targetListId: String): Boolean {
        val existing = taskDao.getTaskById(taskId) ?: return false
        if (existing.listId == targetListId) return true
        caseListDao.getListById(targetListId) ?: return false

        val now = clock()
        runTrackedMutation(BackupMutationReason.TASK_MUTATION, now) {
            val nextOrder = taskDao.getNextSortOrder(targetListId)
            taskDao.moveTaskToList(taskId, targetListId, nextOrder, now)
        }
        reminderSyncHook.onTaskChanged(taskId)
        MonitumLogger.d("task_moved", "id=$taskId,to=$targetListId")
        return true
    }

    suspend fun setTaskCompleted(taskId: String, completed: Boolean) {
        val now = clock()
        val prefs = currentPreferences()
        var revision = 0L
        var didChange = false
        var generatedTask: TaskEntity? = null
        database.withTransaction {
            val task = taskDao.getTaskById(taskId) ?: return@withTransaction
            if (task.isCompleted == completed) return@withTransaction

            taskDao.setCompleted(
                taskId = taskId,
                completed = completed,
                completedAt = if (completed) now else null,
                updatedAt = now
            )
            if (completed) {
                generatedTask = generateNextTaskOccurrenceInTransaction(task, now, prefs)
            }
            beforeCommitHookForTesting?.invoke()
            revision = backupSyncDao.recordMutationInTx(now, BackupMutationReason.TASK_MUTATION)
            didChange = true
        }
        if (!didChange) return
        if (revision > 0L) backupMutationTrigger.onDataMutated(revision, BackupMutationReason.TASK_MUTATION)
        reminderSyncHook.onTaskChanged(taskId)
        generatedTask?.let { reminderSyncHook.onTaskChanged(it.id) }
        MonitumLogger.d("task_completion_changed", "id=$taskId,completed=$completed,generated=${generatedTask != null}")
    }

    private suspend fun generateNextTaskOccurrenceInTransaction(
        task: TaskEntity,
        now: Long,
        preferences: UserPreferences
    ): TaskEntity? {
        val rule = task.toRecurrenceRule()
        if (!rule.isRepeating) return null
        val seriesId = task.recurrenceSeriesId ?: task.id
        val currentIndex = task.recurrenceOccurrenceIndex.coerceAtLeast(0)
        if (taskDao.hasTaskOccurrenceAfter(seriesId, currentIndex)) return null

        val fallbackAt = occurrenceTimestamp(task.reminderAt, task.dueDate, preferences, rule) ?: return null
        val currentAt = task.occurrenceScheduledAt ?: task.recurrenceAnchorAt ?: fallbackAt
        val anchorAt = task.recurrenceAnchorAt ?: fallbackAt
        val nextOccurrence = RecurrenceCalculator.computeNextTaskOccurrenceWithIndex(
            rule = rule,
            seriesAnchorMillis = anchorAt,
            currentOccurrenceAtMillis = currentAt,
            currentOccurrenceIndex = currentIndex,
            completedAtMillis = now
        ) ?: return null
        val nextAt = nextOccurrence.scheduledAtMillis
        val nextIndex = nextOccurrence.occurrenceIndex
        if (taskDao.getTaskOccurrence(seriesId, nextIndex) != null) return null

        val nextDueDate = shiftedDueDate(task.dueDate, currentAt, nextAt, rule)
        val nextTask = task.copy(
            id = UUID.randomUUID().toString(),
            dueDate = nextDueDate,
            reminderAt = if (task.reminderAt != null) nextAt else null,
            snoozedUntil = null,
            isCompleted = false,
            completedAt = null,
            myDayDate = null,
            recurrenceOccurrenceCount = 0,
            recurrenceSeriesId = seriesId,
            recurrenceOccurrenceIndex = nextIndex,
            recurrenceAnchorAt = anchorAt,
            occurrenceScheduledAt = nextAt,
            createdAt = now,
            updatedAt = now,
            deletedAt = null
        )
        taskDao.insertTask(nextTask)

        val zone = rule.timezoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
            ?: ZoneId.systemDefault()
        val currentDate = Instant.ofEpochMilli(currentAt).atZone(zone).toLocalDate()
        val nextDate = Instant.ofEpochMilli(nextAt).atZone(zone).toLocalDate()
        val dayOffset = ChronoUnit.DAYS.between(currentDate, nextDate)
        subtaskDao.getSubtasksForTaskSync(task.id)
            .filter { it.deletedAt == null }
            .forEach { source ->
                val childReminderAt = shiftSubtaskReminder(source.reminderAt, dayOffset, zone)
                val childDueDate = DateTimeUtils.parseIsoDate(source.dueDate)
                    ?.plusDays(dayOffset)
                    ?.toString()
                val childRule = source.toRecurrenceRule()
                val childScheduleAt = if (childRule.isRepeating) {
                    occurrenceTimestamp(childReminderAt, childDueDate, preferences, childRule)
                } else {
                    null
                }
                subtaskDao.insertSubtask(
                    source.copy(
                        id = UUID.randomUUID().toString(),
                        taskId = nextTask.id,
                        isCompleted = false,
                        completedAt = null,
                        dueDate = childDueDate,
                        reminderAt = childReminderAt,
                        snoozedUntil = null,
                        recurrenceOccurrenceCount = 0,
                        recurrenceSeriesId = if (childRule.isRepeating) UUID.randomUUID().toString() else null,
                        recurrenceOccurrenceIndex = 0,
                        recurrenceAnchorAt = childScheduleAt,
                        occurrenceScheduledAt = childScheduleAt,
                        createdAt = now,
                        updatedAt = now,
                        deletedAt = null
                    )
                )
            }
        return nextTask
    }

    suspend fun setTaskInMyDay(taskId: String, inMyDay: Boolean) {
        val date = if (inMyDay) todayProvider() else null
        val now = clock()
        runTrackedMutation(BackupMutationReason.TASK_MUTATION, now) {
            taskDao.setMyDayDate(taskId, date, now)
        }
    }

    suspend fun setTaskSnoozedUntil(taskId: String, snoozedUntil: Long?) {
        val now = clock()
        runTrackedMutation(BackupMutationReason.TASK_MUTATION, now) {
            taskDao.setSnoozedUntil(taskId, snoozedUntil, now)
        }
        reminderSyncHook.onTaskChanged(taskId)
    }

    suspend fun reorderTasksInList(orderedTaskIds: List<String>) {
        if (orderedTaskIds.isEmpty()) return
        val now = clock()
        runTrackedMutation(BackupMutationReason.TASK_MUTATION, now) {
            orderedTaskIds.forEachIndexed { index, taskId ->
                taskDao.updateSortOrder(taskId, index, now)
            }
        }
    }

    suspend fun softDeleteTask(taskId: String) {
        val now = clock()
        runTrackedMutation(BackupMutationReason.TASK_MUTATION, now) {
            taskDao.setDeletedAt(taskId, now, now)
        }
        reminderSyncHook.onTaskChanged(taskId)
        MonitumLogger.d("task_soft_deleted", "id=$taskId")
    }

    suspend fun restoreTask(taskId: String) {
        val now = clock()
        runTrackedMutation(BackupMutationReason.TASK_MUTATION, now) {
            taskDao.setDeletedAt(taskId, null, now)
        }
        reminderSyncHook.onTaskChanged(taskId)
        MonitumLogger.d("task_restored", "id=$taskId")
    }

    suspend fun permanentlyDeleteTaskWithChildren(taskId: String) {
        runTrackedMutation(BackupMutationReason.TASK_MUTATION) {
            subtaskDao.permanentlyDeleteSubtasksByTask(taskId)
            taskDao.permanentlyDeleteTask(taskId)
        }
        reminderSyncHook.onTaskChanged(taskId)
        MonitumLogger.d("task_permanently_deleted", "id=$taskId")
    }

    // --- Subtask queries & mutations ---

    fun observeSubtasksForTask(taskId: String): Flow<List<SubtaskEntity>> =
        subtaskDao.observeSubtasksForTask(taskId)

    suspend fun getSubtaskById(subtaskId: String): SubtaskEntity? =
        subtaskDao.getSubtaskById(subtaskId)

    suspend fun createSubtask(
        taskId: String,
        title: String,
        dueDate: String? = null,
        reminderAt: Long? = null,
        recurrenceRule: RecurrenceRule = RecurrenceRule(),
        id: String = UUID.randomUUID().toString()
    ): SubtaskEntity {
        val trimmed = title.trim()
        require(trimmed.isNotEmpty()) { "Subtask title must not be blank" }
        val now = clock()
        val prefs = currentPreferences()
        val occurrenceAt = if (recurrenceRule.isRepeating) {
            occurrenceTimestamp(reminderAt, dueDate, prefs, recurrenceRule)
        } else {
            null
        }
        val entity = runTrackedMutation(BackupMutationReason.SUBTASK_MUTATION, now) {
            requireNotNull(taskDao.getTaskById(taskId)) { "Parent task not found: $taskId" }
            val nextOrder = subtaskDao.getNextSortOrder(taskId)
            SubtaskEntity(
                id = id,
                taskId = taskId,
                title = trimmed,
                isCompleted = false,
                dueDate = dueDate,
                reminderAt = reminderAt,
                sortOrder = nextOrder,
                recurrenceType = recurrenceRule.type.name,
                recurrenceInterval = recurrenceRule.interval.coerceAtLeast(1),
                recurrenceUnit = recurrenceRule.unit.name,
                recurrenceWeekdays = recurrenceRule.serializeWeekdays(),
                recurrenceEndType = recurrenceRule.endType.name,
                recurrenceEndDate = recurrenceRule.endDate,
                recurrenceMaxOccurrences = recurrenceRule.maxOccurrences,
                recurrenceOccurrenceCount = 0,
                recurrenceTimezone = recurrenceRule.timezoneId,
                recurrenceSeriesId = if (recurrenceRule.isRepeating) UUID.randomUUID().toString() else null,
                recurrenceOccurrenceIndex = 0,
                recurrenceAnchorAt = occurrenceAt,
                occurrenceScheduledAt = occurrenceAt,
                createdAt = now,
                updatedAt = now
            ).also { subtaskDao.insertSubtask(it) }
        }
        reminderSyncHook.onSubtaskChanged(entity.id)
        MonitumLogger.d("subtask_created", "id=${entity.id},taskId=$taskId")
        return entity
    }

    suspend fun updateSubtask(
        subtaskId: String,
        title: String? = null,
        dueDate: String? = null,
        clearDueDate: Boolean = false,
        reminderAt: Long? = null,
        clearReminder: Boolean = false,
        recurrenceRule: RecurrenceRule? = null
    ) {
        val now = clock()
        val prefs = currentPreferences()
        var scheduleEdited = false
        val didUpdate = runTrackedMutation(BackupMutationReason.SUBTASK_MUTATION, now) {
            val existing = subtaskDao.getSubtaskById(subtaskId) ?: return@runTrackedMutation false
            val newTitle = title?.trim() ?: existing.title
            require(newTitle.isNotEmpty()) { "Subtask title must not be blank" }
            val newDueDate = if (clearDueDate) null else (dueDate ?: existing.dueDate)
            val newReminderAt = if (clearReminder) null else (reminderAt ?: existing.reminderAt)
            val previousRule = existing.toRecurrenceRule()
            val newRule = recurrenceRule ?: previousRule
            val ruleChanged = recurrenceRule != null && recurrenceRule != previousRule
            val wasRepeating = previousRule.isRepeating
            val isRepeating = newRule.isRepeating
            val scheduleFieldsChanged = (dueDate != null && dueDate != existing.dueDate) ||
                (clearDueDate && existing.dueDate != null) ||
                (reminderAt != null && reminderAt != existing.reminderAt) ||
                (clearReminder && existing.reminderAt != null)
            val anchorMustReset = scheduleFieldsChanged || ruleChanged
            val effectiveScheduleAt = if (isRepeating) {
                if (anchorMustReset || existing.occurrenceScheduledAt == null) {
                    occurrenceTimestamp(newReminderAt, newDueDate, prefs, newRule)
                } else {
                    existing.occurrenceScheduledAt
                }
            } else {
                existing.occurrenceScheduledAt
            }
            val seriesId = if (isRepeating) {
                existing.recurrenceSeriesId ?: if (!wasRepeating) UUID.randomUUID().toString() else existing.id
            } else {
                existing.recurrenceSeriesId
            }
            val occurrenceIndex = if (isRepeating && !wasRepeating && existing.recurrenceSeriesId == null) {
                0
            } else {
                existing.recurrenceOccurrenceIndex.coerceAtLeast(0)
            }
            scheduleEdited = scheduleFieldsChanged || ruleChanged

            subtaskDao.updateSubtask(
                existing.copy(
                    title = newTitle,
                    dueDate = newDueDate,
                    reminderAt = newReminderAt,
                    snoozedUntil = if (clearReminder || reminderAt != null) null else existing.snoozedUntil,
                    recurrenceType = recurrenceRule?.type?.name ?: existing.recurrenceType,
                    recurrenceInterval = recurrenceRule?.interval?.coerceAtLeast(1) ?: existing.recurrenceInterval,
                    recurrenceUnit = recurrenceRule?.unit?.name ?: existing.recurrenceUnit,
                    recurrenceWeekdays = recurrenceRule?.serializeWeekdays() ?: existing.recurrenceWeekdays,
                    recurrenceEndType = recurrenceRule?.endType?.name ?: existing.recurrenceEndType,
                    recurrenceEndDate = if (recurrenceRule != null) recurrenceRule.endDate else existing.recurrenceEndDate,
                    recurrenceMaxOccurrences = if (recurrenceRule != null) recurrenceRule.maxOccurrences else existing.recurrenceMaxOccurrences,
                    recurrenceOccurrenceCount = 0,
                    recurrenceTimezone = if (recurrenceRule != null) recurrenceRule.timezoneId else existing.recurrenceTimezone,
                    recurrenceSeriesId = seriesId,
                    recurrenceOccurrenceIndex = occurrenceIndex,
                    recurrenceAnchorAt = if (isRepeating && (anchorMustReset || existing.recurrenceAnchorAt == null)) {
                        effectiveScheduleAt
                    } else {
                        existing.recurrenceAnchorAt
                    },
                    occurrenceScheduledAt = if (anchorMustReset || existing.occurrenceScheduledAt == null) {
                        effectiveScheduleAt
                    } else {
                        existing.occurrenceScheduledAt
                    },
                    updatedAt = now
                )
            )
            true
        }
        if (!didUpdate) return
        if (scheduleEdited) {
            reminderSyncHook.onSubtaskScheduleEdited(subtaskId)
        } else {
            reminderSyncHook.onSubtaskChanged(subtaskId)
        }
        MonitumLogger.d("subtask_updated", "id=$subtaskId")
    }

    /**
     * Intentionally does NOT auto-complete parent task when all subtasks are checked.
     */
    suspend fun setSubtaskCompleted(subtaskId: String, completed: Boolean) {
        val now = clock()
        val prefs = currentPreferences()
        var revision = 0L
        var didChange = false
        var generatedSubtask: SubtaskEntity? = null
        database.withTransaction {
            val subtask = subtaskDao.getSubtaskById(subtaskId) ?: return@withTransaction
            if (subtask.isCompleted == completed) return@withTransaction
            subtaskDao.setCompleted(
                subtaskId = subtaskId,
                completed = completed,
                completedAt = if (completed) now else null,
                updatedAt = now
            )
            if (completed) {
                generatedSubtask = generateNextSubtaskOccurrenceInTransaction(subtask, now, prefs)
            }
            beforeCommitHookForTesting?.invoke()
            revision = backupSyncDao.recordMutationInTx(now, BackupMutationReason.SUBTASK_MUTATION)
            didChange = true
        }
        if (!didChange) return
        if (revision > 0L) backupMutationTrigger.onDataMutated(revision, BackupMutationReason.SUBTASK_MUTATION)
        reminderSyncHook.onSubtaskChanged(subtaskId)
        generatedSubtask?.let { reminderSyncHook.onSubtaskChanged(it.id) }
        MonitumLogger.d(
            "subtask_completion_changed",
            "id=$subtaskId,completed=$completed,generated=${generatedSubtask != null}"
        )
    }

    private suspend fun generateNextSubtaskOccurrenceInTransaction(
        subtask: SubtaskEntity,
        now: Long,
        preferences: UserPreferences
    ): SubtaskEntity? {
        val parentTask = taskDao.getTaskById(subtask.taskId) ?: return null
        if (parentTask.isCompleted || parentTask.deletedAt != null || subtask.deletedAt != null) return null
        val rule = subtask.toRecurrenceRule()
        if (!rule.isRepeating) return null
        val seriesId = subtask.recurrenceSeriesId ?: subtask.id
        val currentIndex = subtask.recurrenceOccurrenceIndex.coerceAtLeast(0)
        if (subtaskDao.hasSubtaskOccurrenceAfter(seriesId, currentIndex)) return null

        val fallbackAt = occurrenceTimestamp(subtask.reminderAt, subtask.dueDate, preferences, rule) ?: return null
        val currentAt = subtask.occurrenceScheduledAt ?: subtask.recurrenceAnchorAt ?: fallbackAt
        val anchorAt = subtask.recurrenceAnchorAt ?: fallbackAt
        val nextOccurrence = RecurrenceCalculator.computeNextTaskOccurrenceWithIndex(
            rule = rule,
            seriesAnchorMillis = anchorAt,
            currentOccurrenceAtMillis = currentAt,
            currentOccurrenceIndex = currentIndex,
            completedAtMillis = now
        ) ?: return null
        val nextAt = nextOccurrence.scheduledAtMillis
        val nextIndex = nextOccurrence.occurrenceIndex
        if (subtaskDao.getSubtaskOccurrence(seriesId, nextIndex) != null) return null

        val nextSubtask = subtask.copy(
            id = UUID.randomUUID().toString(),
            dueDate = shiftedDueDate(subtask.dueDate, currentAt, nextAt, rule),
            reminderAt = if (subtask.reminderAt != null) nextAt else null,
            snoozedUntil = null,
            isCompleted = false,
            completedAt = null,
            recurrenceOccurrenceCount = 0,
            recurrenceSeriesId = seriesId,
            recurrenceOccurrenceIndex = nextIndex,
            recurrenceAnchorAt = anchorAt,
            occurrenceScheduledAt = nextAt,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
            sortOrder = subtaskDao.getNextSortOrder(subtask.taskId)
        )
        subtaskDao.insertSubtask(nextSubtask)
        return nextSubtask
    }

    suspend fun setSubtaskSnoozedUntil(subtaskId: String, snoozedUntil: Long?) {
        val now = clock()
        runTrackedMutation(BackupMutationReason.SUBTASK_MUTATION, now) {
            subtaskDao.setSnoozedUntil(subtaskId, snoozedUntil, now)
        }
        reminderSyncHook.onSubtaskChanged(subtaskId)
    }

    suspend fun reorderSubtasks(orderedSubtaskIds: List<String>) {
        if (orderedSubtaskIds.isEmpty()) return
        val now = clock()
        runTrackedMutation(BackupMutationReason.SUBTASK_MUTATION, now) {
            orderedSubtaskIds.forEachIndexed { index, subtaskId ->
                subtaskDao.updateSortOrder(subtaskId, index, now)
            }
        }
    }

    suspend fun softDeleteSubtask(subtaskId: String) {
        val now = clock()
        runTrackedMutation(BackupMutationReason.SUBTASK_MUTATION, now) {
            subtaskDao.setDeletedAt(subtaskId, now, now)
        }
        reminderSyncHook.onSubtaskChanged(subtaskId)
        MonitumLogger.d("subtask_soft_deleted", "id=$subtaskId")
    }

    suspend fun restoreSubtask(subtaskId: String) {
        val now = clock()
        runTrackedMutation(BackupMutationReason.SUBTASK_MUTATION, now) {
            subtaskDao.setDeletedAt(subtaskId, null, now)
        }
        reminderSyncHook.onSubtaskChanged(subtaskId)
        MonitumLogger.d("subtask_restored", "id=$subtaskId")
    }

    suspend fun permanentlyDeleteSubtask(subtaskId: String) {
        runTrackedMutation(BackupMutationReason.SUBTASK_MUTATION) {
            subtaskDao.permanentlyDeleteSubtask(subtaskId)
        }
        reminderSyncHook.onSubtaskChanged(subtaskId)
    }

    // --- Smart Views ---

    fun observeMyDayTasks(): Flow<List<TaskWithProgress>> =
        taskDao.observeMyDayTasks(todayProvider())

    fun observeMyDaySuggestions(): Flow<List<TaskWithProgress>> =
        taskDao.observeMyDaySuggestions(todayProvider())

    fun observePlannedTasks(): Flow<List<TaskWithProgress>> =
        taskDao.observePlannedTasks(todayProvider())

    fun observeImportantTasks(): Flow<List<TaskWithProgress>> =
        taskDao.observeImportantTasks(todayProvider())

    fun observeOverdueTasks(): Flow<List<TaskWithProgress>> =
        taskDao.observeOverdueTasks(todayProvider())

    fun observeCompletedTasks(includeArchived: Boolean = false): Flow<List<TaskWithProgress>> =
        taskDao.observeCompletedTasks(includeArchived, todayProvider())

    fun observeAllActiveTasks(): Flow<List<TaskWithProgress>> =
        taskDao.observeAllActiveTasks(todayProvider())

    // --- Trash ---

    fun observeTrashEntries(): Flow<List<TrashEntry>> {
        return combine(
            caseListDao.observeSoftDeletedLists(),
            taskDao.observeSoftDeletedTasks(),
            subtaskDao.observeSoftDeletedSubtasks()
        ) { lists, tasks, subtasks ->
            val listEntries = lists.map { list ->
                val group = groupDao.getGroupById(list.groupId)
                TrashEntry(
                    id = list.id,
                    type = TrashItemType.LIST,
                    title = list.title,
                    hierarchyContext = group?.name ?: "",
                    deletedAt = list.deletedAt ?: list.updatedAt
                )
            }
            val taskEntries = tasks.map { task ->
                val list = caseListDao.getListById(task.listId)
                val group = list?.let { groupDao.getGroupById(it.groupId) }
                TrashEntry(
                    id = task.id,
                    type = TrashItemType.TASK,
                    title = task.title,
                    hierarchyContext = listOfNotNull(group?.name, list?.title).joinToString(" › "),
                    deletedAt = task.deletedAt ?: task.updatedAt
                )
            }
            val subtaskEntries = subtasks.map { subtask ->
                val task = taskDao.getTaskById(subtask.taskId)
                val list = task?.let { caseListDao.getListById(it.listId) }
                TrashEntry(
                    id = subtask.id,
                    type = TrashItemType.SUBTASK,
                    title = subtask.title,
                    hierarchyContext = listOfNotNull(list?.title, task?.title).joinToString(" › "),
                    deletedAt = subtask.deletedAt ?: subtask.updatedAt
                )
            }
            (listEntries + taskEntries + subtaskEntries).sortedByDescending { it.deletedAt }
        }
    }

    suspend fun emptyTrash() {
        val deletedSubtasks = subtaskDao.getExpiredDeletedSubtasks(Long.MAX_VALUE)
        val deletedTasks = taskDao.getExpiredDeletedTasks(Long.MAX_VALUE)
        val deletedLists = caseListDao.getExpiredDeletedLists(Long.MAX_VALUE)
        if (deletedSubtasks.isEmpty() && deletedTasks.isEmpty() && deletedLists.isEmpty()) return

        runTrackedMutation(BackupMutationReason.TRASH_MUTATION) {
            deletedSubtasks.forEach { subtaskDao.permanentlyDeleteSubtask(it.id) }
            deletedTasks.forEach { task ->
                subtaskDao.permanentlyDeleteSubtasksByTask(task.id)
                taskDao.permanentlyDeleteTask(task.id)
            }
            deletedLists.forEach { list ->
                subtaskDao.permanentlyDeleteSubtasksByList(list.id)
                taskDao.permanentlyDeleteTasksByList(list.id)
                caseListDao.permanentlyDeleteList(list.id)
            }
        }
        reminderSyncHook.onReconcileAll()
        MonitumLogger.d("trash_emptied")
    }

    suspend fun purgeExpiredTrash(retentionDays: Long = DateTimeUtils.TRASH_RETENTION_DAYS) {
        val cutoff = clock() - TimeUnit.DAYS.toMillis(retentionDays)
        val expiredSubtasks = subtaskDao.getExpiredDeletedSubtasks(cutoff)
        val expiredTasks = taskDao.getExpiredDeletedTasks(cutoff)
        val expiredLists = caseListDao.getExpiredDeletedLists(cutoff)
        if (expiredSubtasks.isEmpty() && expiredTasks.isEmpty() && expiredLists.isEmpty()) return

        runTrackedMutation(BackupMutationReason.TRASH_MUTATION) {
            expiredSubtasks.forEach { subtaskDao.permanentlyDeleteSubtask(it.id) }
            expiredTasks.forEach { task ->
                subtaskDao.permanentlyDeleteSubtasksByTask(task.id)
                taskDao.permanentlyDeleteTask(task.id)
            }
            expiredLists.forEach { list ->
                subtaskDao.permanentlyDeleteSubtasksByList(list.id)
                taskDao.permanentlyDeleteTasksByList(list.id)
                caseListDao.permanentlyDeleteList(list.id)
            }
        }
    }

    // --- Global Search ---

    suspend fun searchGlobal(
        rawQuery: String,
        includeArchived: Boolean = false
    ): List<SearchHit> {
        val query = rawQuery.trim()
        if (query.isEmpty()) return emptyList()

        val today = todayProvider()
        val groupsMap = groupDao.getAllGroupsSync().associateBy { it.id }
        val listsMap = caseListDao.getAllListsSync().associateBy { it.id }
        val tasksMap = taskDao.getAllTasksSync().associateBy { it.id }

        val hits = mutableListOf<SearchHit>()

        groupDao.searchGroups(query).forEach { group ->
            hits += SearchHit(
                id = group.id,
                type = SearchHitType.GROUP,
                title = group.name,
                subtitle = "",
                hierarchyPath = group.name,
                groupId = group.id
            )
        }

        caseListDao.searchLists(query, includeArchived).forEach { list ->
            val group = groupsMap[list.groupId]
            hits += SearchHit(
                id = list.id,
                type = SearchHitType.LIST,
                title = list.title,
                subtitle = list.description.ifBlank { list.notes.take(60) },
                hierarchyPath = listOfNotNull(group?.name, list.title).joinToString(" › "),
                groupId = list.groupId,
                listId = list.id,
                isArchived = list.isArchived
            )
        }

        taskDao.searchTasks(query, includeArchived, today).forEach { taskWithProgress ->
            val t = taskWithProgress.task
            hits += SearchHit(
                id = t.id,
                type = SearchHitType.TASK,
                title = t.title,
                subtitle = t.description.take(60),
                hierarchyPath = "${taskWithProgress.groupName} › ${taskWithProgress.listTitle}",
                groupId = taskWithProgress.groupId,
                listId = t.listId,
                taskId = t.id,
                priority = t.priority,
                dueDate = t.dueDate,
                isCompleted = t.isCompleted,
                isArchived = taskWithProgress.listIsArchived
            )
        }

        subtaskDao.searchSubtasks(query, includeArchived).forEach { subtask ->
            val parentTask = tasksMap[subtask.taskId]
            val parentList = parentTask?.let { listsMap[it.listId] }
            val parentGroup = parentList?.let { groupsMap[it.groupId] }
            if (parentTask != null && parentList != null && parentGroup != null) {
                hits += SearchHit(
                    id = subtask.id,
                    type = SearchHitType.SUBTASK,
                    title = subtask.title,
                    subtitle = parentTask.title,
                    hierarchyPath = "${parentGroup.name} › ${parentList.title} › ${parentTask.title}",
                    groupId = parentGroup.id,
                    listId = parentList.id,
                    taskId = parentTask.id,
                    priority = parentTask.priority,
                    dueDate = subtask.dueDate,
                    isCompleted = subtask.isCompleted,
                    isArchived = parentList.isArchived
                )
            }
        }

        return hits
    }

    // --- Onboarding Template Seeding ---

    suspend fun seedStarterTemplate(
        template: StarterTemplate,
        includeSampleCase: Boolean = true
    ) {
        ensureSystemInboxExists()
        if (groupDao.getAllGroupsSync().any { !it.isSystem }) return
        val now = clock()
        val today = todayProvider()
        val inThreeDays = DateTimeUtils.plusDaysIsoDate(3)
        val inSevenDays = DateTimeUtils.plusDaysIsoDate(7)

        runTrackedMutation(BackupMutationReason.TEMPLATE_SEED, now) {
            when (template) {
                StarterTemplate.LEGAL_WORKFLOW -> {
                    val stageNames = listOf(
                        "待排期" to 0xFF556E62L,
                        "待开庭" to 0xFF8C7254L,
                        "已开庭 · 待裁决" to 0xFF5D737EL,
                        "待执行" to 0xFF8C5E58L,
                        "已结案" to 0xFF7A9A82L
                    )
                    val groups = stageNames.mapIndexed { index, (name, color) ->
                        GroupEntity(
                            id = UUID.randomUUID().toString(),
                            name = name,
                            colorHex = color,
                            iconKey = "gavel",
                            sortOrder = index,
                            isExpanded = true,
                            createdAt = now,
                            updatedAt = now
                        )
                    }
                    groupDao.upsertGroups(groups)

                    if (includeSampleCase) {
                        val firstGroup = groups.first()
                        val listId = UUID.randomUUID().toString()
                        caseListDao.insertList(
                            CaseListEntity(
                                id = listId,
                                groupId = firstGroup.id,
                                title = "张某诉李某合同纠纷",
                                description = "买卖合同违约及货款追偿一审程序",
                                notes = "标的额 48 万元；管辖法院：某区人民法院民二庭。",
                                colorHex = 0xFF556E62L,
                                iconKey = "briefcase",
                                sortOrder = 0,
                                createdAt = now,
                                updatedAt = now
                            )
                        )

                        val prepTaskId = UUID.randomUUID().toString()
                        val evidenceTaskId = UUID.randomUUID().toString()
                        val briefTaskId = UUID.randomUUID().toString()

                        taskDao.upsertTasks(
                            listOf(
                                TaskEntity(
                                    id = prepTaskId,
                                    listId = listId,
                                    title = "准备起诉材料",
                                    description = "完成立案前材料核验与装订",
                                    dueDate = inThreeDays,
                                    priority = TaskPriority.HIGH.level,
                                    myDayDate = today,
                                    sortOrder = 0,
                                    createdAt = now,
                                    updatedAt = now
                                ),
                                TaskEntity(
                                    id = evidenceTaskId,
                                    listId = listId,
                                    title = "整理质证意见与证据清单",
                                    description = "按证明目的分组编排书证与电子数据",
                                    dueDate = inSevenDays,
                                    priority = TaskPriority.NORMAL.level,
                                    sortOrder = 1,
                                    createdAt = now,
                                    updatedAt = now
                                ),
                                TaskEntity(
                                    id = briefTaskId,
                                    listId = listId,
                                    title = "核对送达地址与保全申请",
                                    priority = TaskPriority.NORMAL.level,
                                    sortOrder = 2,
                                    createdAt = now,
                                    updatedAt = now
                                )
                            )
                        )

                        val subtasks = listOf(
                            "收集合同",
                            "核对付款记录",
                            "整理聊天记录",
                            "制作证据目录",
                            "检查文件格式"
                        ).mapIndexed { idx, title ->
                            SubtaskEntity(
                                id = UUID.randomUUID().toString(),
                                taskId = prepTaskId,
                                title = title,
                                isCompleted = idx == 0,
                                completedAt = if (idx == 0) now else null,
                                sortOrder = idx,
                                createdAt = now,
                                updatedAt = now
                            )
                        }
                        subtaskDao.upsertSubtasks(subtasks)
                    }
                }

                StarterTemplate.GENERAL_PROJECT -> {
                    val generalGroups = listOf(
                        "工作事务" to 0xFF556E62L,
                        "个人计划" to 0xFF7A9A82L,
                        "长期目标" to 0xFF8C7254L
                    ).mapIndexed { index, (name, color) ->
                        GroupEntity(
                            id = UUID.randomUUID().toString(),
                            name = name,
                            colorHex = color,
                            iconKey = "folder",
                            sortOrder = index,
                            isExpanded = true,
                            createdAt = now,
                            updatedAt = now
                        )
                    }
                    groupDao.upsertGroups(generalGroups)
                }

                StarterTemplate.BLANK -> Unit
            }
        }
        reminderSyncHook.onReconcileAll()
        MonitumLogger.d("starter_template_seeded", "template=${template.name}")
    }

    // --- Case Workflow Templates & Duplication ---

    /**
     * One-time seeding of the user's initial editable 7-step legal workflow template.
     * Never recreates the template if the user later deletes or renames it.
     */
    suspend fun seedInitialWorkflowTemplateIfNeeded(preferencesRepository: UserPreferencesRepository) {
        val prefs = preferencesRepository.preferences.first()
        if (prefs.hasSeededDefaultWorkflowTemplate) return

        val existing = workflowTemplateDao.getTemplateByNameSync("常规民事诉讼代理流程")
        if (existing == null && workflowTemplateDao.getAllTemplatesSync().isEmpty()) {
            val now = clock()
            val templateId = UUID.randomUUID().toString()
            val initialSteps = listOf(
                "签合同",
                "交合同",
                "交代理费",
                "交发票",
                "准备起诉材料",
                "立案",
                "交诉讼费"
            )
            database.withTransaction {
                workflowTemplateDao.insertTemplate(
                    WorkflowTemplateEntity(
                        id = templateId,
                        name = "常规民事诉讼代理流程",
                        description = "初始用户工作流模板，可自由修改、增删步骤、配置子任务并扩展至 10–20 步以上。",
                        version = 1,
                        usageCount = 0,
                        isArchived = false,
                        createdAt = now,
                        updatedAt = now
                    )
                )
                workflowTemplateDao.upsertTemplateTasks(
                    initialSteps.mapIndexed { idx, title ->
                        WorkflowTemplateTaskEntity(
                            id = UUID.randomUUID().toString(),
                            templateId = templateId,
                            title = title,
                            sortOrder = idx,
                            createdAt = now,
                            updatedAt = now
                        )
                    }
                )
            }
            MonitumLogger.d("initial_workflow_template_seeded", "steps=${initialSteps.size}")
        }
        preferencesRepository.setHasSeededDefaultWorkflowTemplate(true)
    }

    fun observeWorkflowTemplates(includeArchived: Boolean = false): Flow<List<WorkflowTemplateSummary>> =
        workflowTemplateDao.observeTemplatesWithCounts(includeArchived)

    fun observeWorkflowTemplateDetail(templateId: String): Flow<WorkflowTemplateDetail?> =
        combine(
            workflowTemplateDao.observeTemplateById(templateId),
            workflowTemplateDao.observeTasksForTemplate(templateId),
            workflowTemplateDao.observeSubtasksForTemplate(templateId)
        ) { template, tasks, subtasks ->
            if (template == null) return@combine null
            val subtasksByTask = subtasks.groupBy { it.templateTaskId }
            WorkflowTemplateDetail(
                template = template,
                tasks = tasks.map { task ->
                    WorkflowTemplateTaskWithSubtasks(
                        task = task,
                        subtasks = subtasksByTask[task.id].orEmpty()
                    )
                }
            )
        }

    suspend fun createWorkflowTemplate(
        name: String,
        description: String = "",
        initialTaskTitles: List<String> = emptyList(),
        id: String = UUID.randomUUID().toString()
    ): WorkflowTemplateEntity {
        val trimmedName = name.trim()
        require(trimmedName.isNotEmpty()) { "Template name must not be blank" }
        val cleanTitles = initialTaskTitles.mapNotNull { it.trim().takeIf { t -> t.isNotEmpty() } }
        val now = clock()

        val entity = runTrackedMutation(BackupMutationReason.TEMPLATE_MUTATION, now) {
            val tpl = WorkflowTemplateEntity(
                id = id,
                name = trimmedName,
                description = description.trim(),
                version = 1,
                usageCount = 0,
                isArchived = false,
                createdAt = now,
                updatedAt = now
            )
            workflowTemplateDao.insertTemplate(tpl)
            if (cleanTitles.isNotEmpty()) {
                workflowTemplateDao.upsertTemplateTasks(
                    cleanTitles.mapIndexed { idx, title ->
                        WorkflowTemplateTaskEntity(
                            id = UUID.randomUUID().toString(),
                            templateId = tpl.id,
                            title = title,
                            sortOrder = idx,
                            createdAt = now,
                            updatedAt = now
                        )
                    }
                )
            }
            tpl
        }
        MonitumLogger.d("workflow_template_created", "id=${entity.id},tasks=${cleanTitles.size}")
        return entity
    }

    suspend fun updateWorkflowTemplateMeta(
        templateId: String,
        name: String,
        description: String
    ) {
        val trimmedName = name.trim()
        require(trimmedName.isNotEmpty()) { "Template name must not be blank" }
        val now = clock()
        runTrackedMutation(BackupMutationReason.TEMPLATE_MUTATION, now) {
            val existing = workflowTemplateDao.getTemplateByIdSync(templateId) ?: return@runTrackedMutation
            workflowTemplateDao.updateTemplate(
                existing.copy(
                    name = trimmedName,
                    description = description.trim(),
                    version = existing.version + 1,
                    updatedAt = now
                )
            )
        }
    }

    suspend fun duplicateWorkflowTemplate(
        templateId: String,
        newName: String? = null
    ): WorkflowTemplateEntity? {
        val now = clock()
        return runTrackedMutation(BackupMutationReason.TEMPLATE_MUTATION, now) {
            val source = workflowTemplateDao.getTemplateByIdSync(templateId) ?: return@runTrackedMutation null
            val sourceTasks = workflowTemplateDao.getTasksForTemplateSync(templateId)
            val newTemplateId = UUID.randomUUID().toString()
            val copyName = (newName?.trim()?.takeIf { it.isNotEmpty() }) ?: "${source.name} (副本)"
            val copied = WorkflowTemplateEntity(
                id = newTemplateId,
                name = copyName,
                description = source.description,
                version = 1,
                usageCount = 0,
                isArchived = false,
                createdAt = now,
                updatedAt = now
            )
            workflowTemplateDao.insertTemplate(copied)

            val copiedTasks = mutableListOf<WorkflowTemplateTaskEntity>()
            val copiedSubtasks = mutableListOf<WorkflowTemplateSubtaskEntity>()
            sourceTasks.forEachIndexed { idx, task ->
                val newTaskId = UUID.randomUUID().toString()
                copiedTasks += WorkflowTemplateTaskEntity(
                    id = newTaskId,
                    templateId = newTemplateId,
                    title = task.title,
                    description = task.description,
                    instructions = task.instructions,
                    priority = task.priority,
                    defaultDueDateOffsetDays = task.defaultDueDateOffsetDays,
                    sortOrder = idx,
                    createdAt = now,
                    updatedAt = now
                )
                val subs = workflowTemplateDao.getSubtasksForTaskSync(task.id)
                subs.forEachIndexed { subIdx, sub ->
                    copiedSubtasks += WorkflowTemplateSubtaskEntity(
                        id = UUID.randomUUID().toString(),
                        templateTaskId = newTaskId,
                        title = sub.title,
                        description = sub.description,
                        sortOrder = subIdx,
                        createdAt = now,
                        updatedAt = now
                    )
                }
            }
            if (copiedTasks.isNotEmpty()) workflowTemplateDao.upsertTemplateTasks(copiedTasks)
            if (copiedSubtasks.isNotEmpty()) workflowTemplateDao.upsertTemplateSubtasks(copiedSubtasks)
            copied
        }
    }

    suspend fun setWorkflowTemplateArchived(templateId: String, archived: Boolean) {
        val now = clock()
        runTrackedMutation(BackupMutationReason.TEMPLATE_MUTATION, now) {
            workflowTemplateDao.setArchived(
                templateId = templateId,
                archived = archived,
                archivedAt = if (archived) now else null,
                updatedAt = now
            )
        }
    }

    /**
     * Deletes the template definition and its template steps ONLY.
     * Existing cases generated from this template stay completely intact.
     */
    suspend fun deleteWorkflowTemplate(templateId: String) {
        runTrackedMutation(BackupMutationReason.TEMPLATE_MUTATION) {
            workflowTemplateDao.deleteTemplateById(templateId)
        }
        MonitumLogger.d("workflow_template_deleted", "id=$templateId")
    }

    suspend fun addTemplateTasksBatch(
        templateId: String,
        titles: List<String>,
        insertAfterTaskId: String? = null
    ): List<WorkflowTemplateTaskEntity> {
        val cleanTitles = titles.mapNotNull { it.trim().takeIf { t -> t.isNotEmpty() } }
        if (cleanTitles.isEmpty()) return emptyList()
        val now = clock()

        return runTrackedMutation(BackupMutationReason.TEMPLATE_MUTATION, now) {
            requireNotNull(workflowTemplateDao.getTemplateByIdSync(templateId)) { "Template not found: $templateId" }
            val currentTasks = workflowTemplateDao.getTasksForTemplateSync(templateId).toMutableList()
            val insertIndex = if (insertAfterTaskId == null) {
                currentTasks.size
            } else {
                val foundIdx = currentTasks.indexOfFirst { it.id == insertAfterTaskId }
                if (foundIdx >= 0) foundIdx + 1 else currentTasks.size
            }

            val inserted = cleanTitles.map { title ->
                WorkflowTemplateTaskEntity(
                    id = UUID.randomUUID().toString(),
                    templateId = templateId,
                    title = title,
                    sortOrder = 0,
                    createdAt = now,
                    updatedAt = now
                )
            }
            currentTasks.addAll(insertIndex, inserted)
            currentTasks.forEachIndexed { idx, item ->
                if (item in inserted) {
                    workflowTemplateDao.insertTemplateTask(item.copy(sortOrder = idx))
                } else if (item.sortOrder != idx) {
                    workflowTemplateDao.updateTaskSortOrder(item.id, idx, now)
                }
            }
            workflowTemplateDao.bumpVersionAndTimestamp(templateId, now)
            inserted.mapIndexed { i, t -> t.copy(sortOrder = insertIndex + i) }
        }
    }

    suspend fun updateTemplateTask(
        taskId: String,
        title: String,
        description: String = "",
        instructions: String = "",
        priority: TaskPriority = TaskPriority.NORMAL,
        defaultDueDateOffsetDays: Int? = null,
        subtaskDrafts: List<TemplateSubtaskDraft> = emptyList()
    ) {
        val trimmedTitle = title.trim()
        require(trimmedTitle.isNotEmpty()) { "Template task title must not be blank" }
        val now = clock()

        runTrackedMutation(BackupMutationReason.TEMPLATE_MUTATION, now) {
            val existing = workflowTemplateDao.getTemplateTaskByIdSync(taskId) ?: return@runTrackedMutation
            workflowTemplateDao.updateTemplateTask(
                existing.copy(
                    title = trimmedTitle,
                    description = description.trim(),
                    instructions = instructions.trim(),
                    priority = priority.level,
                    defaultDueDateOffsetDays = defaultDueDateOffsetDays?.coerceIn(0, 3650),
                    updatedAt = now
                )
            )
            workflowTemplateDao.deleteSubtasksForTask(taskId)
            val cleanSubtasks = subtaskDrafts
                .mapNotNull { draft ->
                    draft.title.trim().takeIf { it.isNotEmpty() }?.let { clean ->
                        TemplateSubtaskDraft(clean, draft.description.trim())
                    }
                }
                .mapIndexed { idx, draft ->
                    WorkflowTemplateSubtaskEntity(
                        id = UUID.randomUUID().toString(),
                        templateTaskId = taskId,
                        title = draft.title,
                        description = draft.description,
                        sortOrder = idx,
                        createdAt = now,
                        updatedAt = now
                    )
                }
            if (cleanSubtasks.isNotEmpty()) {
                workflowTemplateDao.upsertTemplateSubtasks(cleanSubtasks)
            }
            workflowTemplateDao.bumpVersionAndTimestamp(existing.templateId, now)
        }
    }

    suspend fun deleteTemplateTask(taskId: String) {
        val now = clock()
        runTrackedMutation(BackupMutationReason.TEMPLATE_MUTATION, now) {
            val existing = workflowTemplateDao.getTemplateTaskByIdSync(taskId) ?: return@runTrackedMutation
            workflowTemplateDao.deleteTemplateTaskById(taskId)
            val remaining = workflowTemplateDao.getTasksForTemplateSync(existing.templateId)
            remaining.forEachIndexed { idx, task ->
                if (task.sortOrder != idx) {
                    workflowTemplateDao.updateTaskSortOrder(task.id, idx, now)
                }
            }
            workflowTemplateDao.bumpVersionAndTimestamp(existing.templateId, now)
        }
    }

    suspend fun reorderTemplateTasks(templateId: String, orderedTaskIds: List<String>) {
        if (orderedTaskIds.isEmpty()) return
        val now = clock()
        runTrackedMutation(BackupMutationReason.TEMPLATE_MUTATION, now) {
            orderedTaskIds.forEachIndexed { index, taskId ->
                workflowTemplateDao.updateTaskSortOrder(taskId, index, now)
            }
            workflowTemplateDao.bumpVersionAndTimestamp(templateId, now)
        }
    }

    /**
     * Converts an existing active Case / List into an independent reusable Workflow Template.
     * Copies task/subtask structure, ordering, and descriptions while excluding completion history,
     * timestamps, absolute due dates, reminders, and notification IDs. Original case stays intact.
     */
    suspend fun saveCaseAsWorkflowTemplate(
        listId: String,
        templateName: String,
        description: String = ""
    ): WorkflowTemplateEntity {
        val trimmedName = templateName.trim()
        require(trimmedName.isNotEmpty()) { "Template name must not be blank" }
        val now = clock()

        val saved = runTrackedMutation(BackupMutationReason.TEMPLATE_MUTATION, now) {
            val sourceList = caseListDao.getListById(listId)
                ?: throw IllegalArgumentException("Source list not found: $listId")
            val activeTasks = taskDao.getAllTasksSync()
                .filter { it.listId == listId && it.deletedAt == null }
                .sortedWith(compareBy<TaskEntity> { it.sortOrder }.thenBy { it.createdAt })
            val allSubtasksByTask = subtaskDao.getAllSubtasksSync()
                .filter { it.deletedAt == null }
                .groupBy { it.taskId }

            val templateId = UUID.randomUUID().toString()
            val tpl = WorkflowTemplateEntity(
                id = templateId,
                name = trimmedName,
                description = description.trim().ifBlank { sourceList.description },
                version = 1,
                usageCount = 0,
                isArchived = false,
                createdAt = now,
                updatedAt = now
            )
            workflowTemplateDao.insertTemplate(tpl)

            val templateTasks = mutableListOf<WorkflowTemplateTaskEntity>()
            val templateSubtasks = mutableListOf<WorkflowTemplateSubtaskEntity>()

            activeTasks.forEachIndexed { taskIdx, task ->
                val tplTaskId = UUID.randomUUID().toString()
                templateTasks += WorkflowTemplateTaskEntity(
                    id = tplTaskId,
                    templateId = templateId,
                    title = task.title,
                    description = task.description,
                    instructions = "",
                    priority = task.priority,
                    defaultDueDateOffsetDays = null,
                    sortOrder = taskIdx,
                    createdAt = now,
                    updatedAt = now
                )

                val subtasks = allSubtasksByTask[task.id].orEmpty()
                    .sortedWith(compareBy<SubtaskEntity> { it.sortOrder }.thenBy { it.createdAt })
                subtasks.forEachIndexed { subIdx, sub ->
                    templateSubtasks += WorkflowTemplateSubtaskEntity(
                        id = UUID.randomUUID().toString(),
                        templateTaskId = tplTaskId,
                        title = sub.title,
                        description = "",
                        sortOrder = subIdx,
                        createdAt = now,
                        updatedAt = now
                    )
                }
            }

            if (templateTasks.isNotEmpty()) workflowTemplateDao.upsertTemplateTasks(templateTasks)
            if (templateSubtasks.isNotEmpty()) workflowTemplateDao.upsertTemplateSubtasks(templateSubtasks)
            tpl
        }
        MonitumLogger.d("case_saved_as_template", "sourceList=$listId,templateId=${saved.id}")
        return saved
    }

    /**
     * Method A: Generates an independent Case List + ordered Tasks + ordered Subtasks
     * from a Workflow Template inside a SINGLE atomic Room transaction and ONE logical backup revision.
     */
    suspend fun applyWorkflowTemplateToNewCase(
        templateId: String,
        targetGroupId: String,
        caseTitle: String,
        caseDescription: String = "",
        notes: String = "",
        colorHex: Long? = null,
        iconKey: String = "briefcase"
    ): GeneratedCaseResult {
        val trimmedTitle = caseTitle.trim()
        require(trimmedTitle.isNotEmpty()) { "Case title must not be blank" }
        val now = clock()
        val baseDate = todayProvider()
        var hasExplicitDueOffsets = false

        val (result, revision) = runTrackedMutationWithRevision(BackupMutationReason.TEMPLATE_APPLY, now) {
            val template = workflowTemplateDao.getTemplateByIdSync(templateId)
                ?: throw IllegalArgumentException("Workflow template not found: $templateId")
            requireNotNull(groupDao.getGroupById(targetGroupId)) { "Parent group not found: $targetGroupId" }

            val tplTasks = workflowTemplateDao.getTasksForTemplateSync(templateId)
            val nextOrder = caseListDao.getNextSortOrder(targetGroupId)
            val newListId = UUID.randomUUID().toString()
            val newList = CaseListEntity(
                id = newListId,
                groupId = targetGroupId,
                title = trimmedTitle,
                description = caseDescription.trim().ifBlank { template.description },
                notes = notes,
                colorHex = colorHex,
                iconKey = iconKey,
                sortOrder = nextOrder,
                isArchived = false,
                isSystem = false,
                sourceTemplateId = template.id,
                sourceTemplateVersion = template.version,
                createdAt = now,
                updatedAt = now
            )
            caseListDao.insertList(newList)

            val generatedTasks = mutableListOf<TaskEntity>()
            val generatedSubtasks = mutableListOf<SubtaskEntity>()

            tplTasks.forEachIndexed { taskIdx, tplTask ->
                val combinedDesc = buildString {
                    if (tplTask.description.isNotBlank()) append(tplTask.description.trim())
                    if (tplTask.instructions.isNotBlank()) {
                        if (isNotEmpty()) append("\n\n")
                        append("操作指引：")
                        append("\n")
                        append(tplTask.instructions.trim())
                    }
                }
                val computedDueDate = tplTask.defaultDueDateOffsetDays?.let { offsetDays ->
                    hasExplicitDueOffsets = true
                    java.time.LocalDate.parse(baseDate).plusDays(offsetDays.toLong()).toString()
                }

                val newTaskId = UUID.randomUUID().toString()
                generatedTasks += TaskEntity(
                    id = newTaskId,
                    listId = newListId,
                    title = tplTask.title,
                    description = combinedDesc,
                    dueDate = computedDueDate,
                    reminderAt = null,
                    snoozedUntil = null,
                    priority = tplTask.priority,
                    isCompleted = false,
                    completedAt = null,
                    myDayDate = null,
                    sortOrder = taskIdx,
                    createdAt = now,
                    updatedAt = now
                )

                val tplSubtasks = workflowTemplateDao.getSubtasksForTaskSync(tplTask.id)
                tplSubtasks.forEachIndexed { subIdx, tplSub ->
                    val subTitle = if (tplSub.description.isNotBlank()) {
                        "${tplSub.title}（${tplSub.description}）"
                    } else {
                        tplSub.title
                    }
                    generatedSubtasks += SubtaskEntity(
                        id = UUID.randomUUID().toString(),
                        taskId = newTaskId,
                        title = subTitle,
                        isCompleted = false,
                        completedAt = null,
                        dueDate = null,
                        reminderAt = null,
                        snoozedUntil = null,
                        sortOrder = subIdx,
                        createdAt = now,
                        updatedAt = now
                    )
                }
            }

            if (generatedTasks.isNotEmpty()) taskDao.upsertTasks(generatedTasks)
            if (generatedSubtasks.isNotEmpty()) subtaskDao.upsertSubtasks(generatedSubtasks)
            workflowTemplateDao.incrementUsageCount(templateId)

            GeneratedCaseResult(
                list = newList,
                generatedTaskCount = generatedTasks.size,
                generatedSubtaskCount = generatedSubtasks.size,
                revision = 0L
            )
        }

        if (hasExplicitDueOffsets) {
            reminderSyncHook.onListChanged(result.list.id)
        }
        MonitumLogger.d(
            "case_created_from_template",
            "listId=${result.list.id},templateId=$templateId,tasks=${result.generatedTaskCount},subtasks=${result.generatedSubtaskCount},rev=$revision"
        )
        return result.copy(revision = revision)
    }

    /**
     * Method B: Duplicates an existing Case List and its active Tasks/Subtasks with brand-new IDs,
     * reset completion states, and NO copied deadlines, reminders, or notification identifiers.
     */
    suspend fun duplicateCaseList(
        sourceListId: String,
        newTitle: String,
        targetGroupId: String
    ): GeneratedCaseResult {
        val trimmedTitle = newTitle.trim()
        require(trimmedTitle.isNotEmpty()) { "New case title must not be blank" }
        val now = clock()

        val (result, revision) = runTrackedMutationWithRevision(BackupMutationReason.LIST_DUPLICATE, now) {
            val source = caseListDao.getListById(sourceListId)
                ?: throw IllegalArgumentException("Source list not found: $sourceListId")
            requireNotNull(groupDao.getGroupById(targetGroupId)) { "Parent group not found: $targetGroupId" }

            val activeTasks = taskDao.getAllTasksSync()
                .filter { it.listId == sourceListId && it.deletedAt == null }
                .sortedWith(compareBy<TaskEntity> { it.sortOrder }.thenBy { it.createdAt })
            val allSubtasksByTask = subtaskDao.getAllSubtasksSync()
                .filter { it.deletedAt == null }
                .groupBy { it.taskId }

            val nextOrder = caseListDao.getNextSortOrder(targetGroupId)
            val newListId = UUID.randomUUID().toString()
            val newList = CaseListEntity(
                id = newListId,
                groupId = targetGroupId,
                title = trimmedTitle,
                description = source.description,
                notes = source.notes,
                colorHex = source.colorHex,
                iconKey = source.iconKey,
                sortOrder = nextOrder,
                isArchived = false,
                isSystem = false,
                sourceTemplateId = null,
                sourceTemplateVersion = null,
                createdAt = now,
                updatedAt = now
            )
            caseListDao.insertList(newList)

            val newTasks = mutableListOf<TaskEntity>()
            val newSubtasks = mutableListOf<SubtaskEntity>()

            activeTasks.forEachIndexed { taskIdx, srcTask ->
                val newTaskId = UUID.randomUUID().toString()
                newTasks += TaskEntity(
                    id = newTaskId,
                    listId = newListId,
                    title = srcTask.title,
                    description = srcTask.description,
                    dueDate = null,
                    reminderAt = null,
                    snoozedUntil = null,
                    priority = srcTask.priority,
                    isCompleted = false,
                    completedAt = null,
                    myDayDate = null,
                    sortOrder = taskIdx,
                    createdAt = now,
                    updatedAt = now
                )
                val subs = allSubtasksByTask[srcTask.id].orEmpty()
                    .sortedWith(compareBy<SubtaskEntity> { it.sortOrder }.thenBy { it.createdAt })
                subs.forEachIndexed { subIdx, srcSub ->
                    newSubtasks += SubtaskEntity(
                        id = UUID.randomUUID().toString(),
                        taskId = newTaskId,
                        title = srcSub.title,
                        isCompleted = false,
                        completedAt = null,
                        dueDate = null,
                        reminderAt = null,
                        snoozedUntil = null,
                        sortOrder = subIdx,
                        createdAt = now,
                        updatedAt = now
                    )
                }
            }

            if (newTasks.isNotEmpty()) taskDao.upsertTasks(newTasks)
            if (newSubtasks.isNotEmpty()) subtaskDao.upsertSubtasks(newSubtasks)

            GeneratedCaseResult(
                list = newList,
                generatedTaskCount = newTasks.size,
                generatedSubtaskCount = newSubtasks.size,
                revision = 0L
            )
        }

        MonitumLogger.d(
            "case_duplicated",
            "src=$sourceListId,new=${result.list.id},tasks=${result.generatedTaskCount},subtasks=${result.generatedSubtaskCount},rev=$revision"
        )
        return result.copy(revision = revision)
    }
}
