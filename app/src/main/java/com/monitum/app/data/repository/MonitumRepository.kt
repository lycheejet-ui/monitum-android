package com.monitum.app.data.repository

import androidx.room.withTransaction
import com.monitum.app.data.local.db.MonitumDatabase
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
import com.monitum.app.data.local.entity.TrashEntry
import com.monitum.app.data.local.entity.TrashItemType
import com.monitum.app.reminder.RecurrenceRule
import com.monitum.app.util.DateTimeUtils
import com.monitum.app.util.MonitumLogger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.UUID
import java.util.concurrent.TimeUnit

class MonitumRepository(
    private val database: MonitumDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val todayProvider: () -> String = { DateTimeUtils.todayIsoDate() }
) {
    companion object {
        const val SYSTEM_INBOX_GROUP_ID = "system_inbox_group"
        const val SYSTEM_INBOX_LIST_ID = "system_inbox_list"
    }

    private val groupDao = database.groupDao()
    private val caseListDao = database.caseListDao()
    private val taskDao = database.taskDao()
    private val subtaskDao = database.subtaskDao()

    @Volatile
    var reminderSyncHook: ReminderSyncHook = NoOpReminderSyncHook

    /**
     * Ensures the protected System Inbox ("收集箱 › 待整理") exists for context-free global capture.
     */
    suspend fun ensureSystemInboxExists() {
        val now = clock()
        database.withTransaction {
            if (groupDao.getGroupById(SYSTEM_INBOX_GROUP_ID) == null) {
                groupDao.insertGroup(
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
                )
            }
            val existingList = caseListDao.getListById(SYSTEM_INBOX_LIST_ID)
            if (existingList == null) {
                caseListDao.insertList(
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
                )
            } else if (existingList.deletedAt != null || existingList.isArchived) {
                caseListDao.setDeletedAt(SYSTEM_INBOX_LIST_ID, null, now)
                caseListDao.setArchived(SYSTEM_INBOX_LIST_ID, false, null, now)
            }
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
        val nextOrder = groupDao.getNextSortOrder()
        val entity = GroupEntity(
            id = id,
            name = trimmed,
            colorHex = colorHex,
            iconKey = iconKey,
            sortOrder = nextOrder,
            isExpanded = true,
            createdAt = now,
            updatedAt = now
        )
        groupDao.insertGroup(entity)
        MonitumLogger.d("group_created", "id=${entity.id}")
        return entity
    }

    suspend fun updateGroup(
        groupId: String,
        name: String,
        colorHex: Long,
        iconKey: String
    ) {
        val existing = groupDao.getGroupById(groupId) ?: return
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Group name must not be blank" }
        groupDao.updateGroup(
            existing.copy(
                name = trimmed,
                colorHex = colorHex,
                iconKey = iconKey,
                updatedAt = clock()
            )
        )
        MonitumLogger.d("group_updated", "id=$groupId")
    }

    suspend fun setGroupExpanded(groupId: String, expanded: Boolean) {
        groupDao.setExpanded(groupId, expanded, clock())
    }

    suspend fun reorderGroups(orderedIds: List<String>) {
        val now = clock()
        database.withTransaction {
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
        groupDao.deleteGroupById(groupId)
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
        database.withTransaction {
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
        requireNotNull(groupDao.getGroupById(groupId)) { "Parent group not found: $groupId" }
        val now = clock()
        val nextOrder = caseListDao.getNextSortOrder(groupId)
        val entity = CaseListEntity(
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
        )
        caseListDao.insertList(entity)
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
        val existing = caseListDao.getListById(listId) ?: return
        val trimmed = title.trim()
        require(trimmed.isNotEmpty()) { "List title must not be blank" }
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
        MonitumLogger.d("list_updated", "id=$listId")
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
        database.withTransaction {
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
        val now = clock()
        database.withTransaction {
            orderedListIds.forEachIndexed { index, listId ->
                caseListDao.updateSortOrder(listId, index, now)
            }
        }
    }

    suspend fun setListArchived(listId: String, archived: Boolean) {
        val existing = caseListDao.getListById(listId) ?: return
        if (existing.isSystem && archived) return
        val now = clock()
        caseListDao.setArchived(
            listId = listId,
            archived = archived,
            archivedAt = if (archived) now else null,
            updatedAt = now
        )
        reminderSyncHook.onListChanged(listId)
        MonitumLogger.d("list_archive_changed", "id=$listId,archived=$archived")
    }

    suspend fun softDeleteList(listId: String) {
        val existing = caseListDao.getListById(listId) ?: return
        if (existing.isSystem) return
        val now = clock()
        caseListDao.setDeletedAt(listId, now, now)
        reminderSyncHook.onListChanged(listId)
        MonitumLogger.d("list_soft_deleted", "id=$listId")
    }

    suspend fun restoreList(listId: String) {
        caseListDao.setDeletedAt(listId, null, clock())
        reminderSyncHook.onListChanged(listId)
        MonitumLogger.d("list_restored", "id=$listId")
    }

    suspend fun permanentlyDeleteListWithChildren(listId: String) {
        database.withTransaction {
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
        requireNotNull(caseListDao.getListById(listId)) { "Parent list not found: $listId" }
        val now = clock()
        val nextOrder = taskDao.getNextSortOrder(listId)
        val entity = TaskEntity(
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
            createdAt = now,
            updatedAt = now
        )
        taskDao.insertTask(entity)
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
        val existing = taskDao.getTaskById(taskId) ?: return
        val newTitle = title?.trim() ?: existing.title
        require(newTitle.isNotEmpty()) { "Task title must not be blank" }

        val updated = existing.copy(
            title = newTitle,
            description = description ?: existing.description,
            dueDate = if (clearDueDate) null else (dueDate ?: existing.dueDate),
            reminderAt = if (clearReminder) null else (reminderAt ?: existing.reminderAt),
            snoozedUntil = if (clearReminder || reminderAt != null) null else existing.snoozedUntil,
            priority = priority?.level ?: existing.priority,
            recurrenceType = recurrenceRule?.type?.name ?: existing.recurrenceType,
            recurrenceInterval = recurrenceRule?.interval?.coerceAtLeast(1) ?: existing.recurrenceInterval,
            recurrenceUnit = recurrenceRule?.unit?.name ?: existing.recurrenceUnit,
            recurrenceWeekdays = recurrenceRule?.serializeWeekdays() ?: existing.recurrenceWeekdays,
            recurrenceEndType = recurrenceRule?.endType?.name ?: existing.recurrenceEndType,
            recurrenceEndDate = if (recurrenceRule != null) recurrenceRule.endDate else existing.recurrenceEndDate,
            recurrenceMaxOccurrences = if (recurrenceRule != null) recurrenceRule.maxOccurrences else existing.recurrenceMaxOccurrences,
            recurrenceOccurrenceCount = if (recurrenceRule != null) 0 else existing.recurrenceOccurrenceCount,
            recurrenceTimezone = if (recurrenceRule != null) recurrenceRule.timezoneId else existing.recurrenceTimezone,
            updatedAt = clock()
        )
        val scheduleEdited = (dueDate != null && dueDate != existing.dueDate) ||
            (clearDueDate && existing.dueDate != null) ||
            (reminderAt != null && reminderAt != existing.reminderAt) ||
            (clearReminder && existing.reminderAt != null) ||
            (recurrenceRule != null && recurrenceRule != existing.toRecurrenceRule())

        taskDao.updateTask(updated)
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
        database.withTransaction {
            val nextOrder = taskDao.getNextSortOrder(targetListId)
            taskDao.moveTaskToList(taskId, targetListId, nextOrder, now)
        }
        reminderSyncHook.onTaskChanged(taskId)
        MonitumLogger.d("task_moved", "id=$taskId,to=$targetListId")
        return true
    }

    suspend fun setTaskCompleted(taskId: String, completed: Boolean) {
        val now = clock()
        taskDao.setCompleted(
            taskId = taskId,
            completed = completed,
            completedAt = if (completed) now else null,
            updatedAt = now
        )
        reminderSyncHook.onTaskChanged(taskId)
        MonitumLogger.d("task_completion_changed", "id=$taskId,completed=$completed")
    }

    suspend fun setTaskInMyDay(taskId: String, inMyDay: Boolean) {
        val date = if (inMyDay) todayProvider() else null
        taskDao.setMyDayDate(taskId, date, clock())
    }

    suspend fun setTaskSnoozedUntil(taskId: String, snoozedUntil: Long?) {
        taskDao.setSnoozedUntil(taskId, snoozedUntil, clock())
        reminderSyncHook.onTaskChanged(taskId)
    }

    suspend fun reorderTasksInList(orderedTaskIds: List<String>) {
        val now = clock()
        database.withTransaction {
            orderedTaskIds.forEachIndexed { index, taskId ->
                taskDao.updateSortOrder(taskId, index, now)
            }
        }
    }

    suspend fun softDeleteTask(taskId: String) {
        val now = clock()
        taskDao.setDeletedAt(taskId, now, now)
        reminderSyncHook.onTaskChanged(taskId)
        MonitumLogger.d("task_soft_deleted", "id=$taskId")
    }

    suspend fun restoreTask(taskId: String) {
        taskDao.setDeletedAt(taskId, null, clock())
        reminderSyncHook.onTaskChanged(taskId)
        MonitumLogger.d("task_restored", "id=$taskId")
    }

    suspend fun permanentlyDeleteTaskWithChildren(taskId: String) {
        database.withTransaction {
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
        requireNotNull(taskDao.getTaskById(taskId)) { "Parent task not found: $taskId" }
        val now = clock()
        val nextOrder = subtaskDao.getNextSortOrder(taskId)
        val entity = SubtaskEntity(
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
            createdAt = now,
            updatedAt = now
        )
        subtaskDao.insertSubtask(entity)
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
        val existing = subtaskDao.getSubtaskById(subtaskId) ?: return
        val newTitle = title?.trim() ?: existing.title
        require(newTitle.isNotEmpty()) { "Subtask title must not be blank" }

        val scheduleEdited = (dueDate != null && dueDate != existing.dueDate) ||
            (clearDueDate && existing.dueDate != null) ||
            (reminderAt != null && reminderAt != existing.reminderAt) ||
            (clearReminder && existing.reminderAt != null) ||
            (recurrenceRule != null && recurrenceRule != existing.toRecurrenceRule())

        subtaskDao.updateSubtask(
            existing.copy(
                title = newTitle,
                dueDate = if (clearDueDate) null else (dueDate ?: existing.dueDate),
                reminderAt = if (clearReminder) null else (reminderAt ?: existing.reminderAt),
                snoozedUntil = if (clearReminder || reminderAt != null) null else existing.snoozedUntil,
                recurrenceType = recurrenceRule?.type?.name ?: existing.recurrenceType,
                recurrenceInterval = recurrenceRule?.interval?.coerceAtLeast(1) ?: existing.recurrenceInterval,
                recurrenceUnit = recurrenceRule?.unit?.name ?: existing.recurrenceUnit,
                recurrenceWeekdays = recurrenceRule?.serializeWeekdays() ?: existing.recurrenceWeekdays,
                recurrenceEndType = recurrenceRule?.endType?.name ?: existing.recurrenceEndType,
                recurrenceEndDate = if (recurrenceRule != null) recurrenceRule.endDate else existing.recurrenceEndDate,
                recurrenceMaxOccurrences = if (recurrenceRule != null) recurrenceRule.maxOccurrences else existing.recurrenceMaxOccurrences,
                recurrenceOccurrenceCount = if (recurrenceRule != null) 0 else existing.recurrenceOccurrenceCount,
                recurrenceTimezone = if (recurrenceRule != null) recurrenceRule.timezoneId else existing.recurrenceTimezone,
                updatedAt = clock()
            )
        )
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
        subtaskDao.setCompleted(
            subtaskId = subtaskId,
            completed = completed,
            completedAt = if (completed) now else null,
            updatedAt = now
        )
        reminderSyncHook.onSubtaskChanged(subtaskId)
        MonitumLogger.d("subtask_completion_changed", "id=$subtaskId,completed=$completed")
    }

    suspend fun setSubtaskSnoozedUntil(subtaskId: String, snoozedUntil: Long?) {
        subtaskDao.setSnoozedUntil(subtaskId, snoozedUntil, clock())
        reminderSyncHook.onSubtaskChanged(subtaskId)
    }

    suspend fun reorderSubtasks(orderedSubtaskIds: List<String>) {
        val now = clock()
        database.withTransaction {
            orderedSubtaskIds.forEachIndexed { index, subtaskId ->
                subtaskDao.updateSortOrder(subtaskId, index, now)
            }
        }
    }

    suspend fun softDeleteSubtask(subtaskId: String) {
        val now = clock()
        subtaskDao.setDeletedAt(subtaskId, now, now)
        reminderSyncHook.onSubtaskChanged(subtaskId)
        MonitumLogger.d("subtask_soft_deleted", "id=$subtaskId")
    }

    suspend fun restoreSubtask(subtaskId: String) {
        subtaskDao.setDeletedAt(subtaskId, null, clock())
        reminderSyncHook.onSubtaskChanged(subtaskId)
        MonitumLogger.d("subtask_restored", "id=$subtaskId")
    }

    suspend fun permanentlyDeleteSubtask(subtaskId: String) {
        subtaskDao.permanentlyDeleteSubtask(subtaskId)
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

        database.withTransaction {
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

        database.withTransaction {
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

        database.withTransaction {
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
}
