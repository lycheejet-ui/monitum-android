package com.monitum.app.data.backup

import com.monitum.app.data.local.entity.CaseListEntity
import com.monitum.app.data.local.entity.GroupEntity
import com.monitum.app.data.local.entity.SubtaskEntity
import com.monitum.app.data.local.entity.TaskEntity
import kotlinx.serialization.Serializable

@Serializable
data class BackupGroup(
    val id: String,
    val name: String,
    val colorHex: Long,
    val iconKey: String,
    val sortOrder: Int,
    val isExpanded: Boolean,
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
data class BackupList(
    val id: String,
    val groupId: String,
    val title: String,
    val description: String = "",
    val notes: String = "",
    val colorHex: Long? = null,
    val iconKey: String = "briefcase",
    val isArchived: Boolean = false,
    val archivedAt: Long? = null,
    val sortOrder: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null
)

@Serializable
data class BackupTask(
    val id: String,
    val listId: String,
    val title: String,
    val description: String = "",
    val dueDate: String? = null,
    val reminderAt: Long? = null,
    val snoozedUntil: Long? = null,
    val priority: Int = 1,
    val isCompleted: Boolean = false,
    val completedAt: Long? = null,
    val myDayDate: String? = null,
    val sortOrder: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null
)

@Serializable
data class BackupSubtask(
    val id: String,
    val taskId: String,
    val title: String,
    val isCompleted: Boolean = false,
    val completedAt: Long? = null,
    val dueDate: String? = null,
    val reminderAt: Long? = null,
    val snoozedUntil: Long? = null,
    val sortOrder: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null
)

@Serializable
data class BackupPayload(
    val groups: List<BackupGroup>,
    val lists: List<BackupList>,
    val tasks: List<BackupTask>,
    val subtasks: List<BackupSubtask>
)

@Serializable
data class BackupDocument(
    val schemaVersion: Int,
    val exportedAt: Long,
    val appVersion: String,
    val checksumSha256: String,
    val payload: BackupPayload
)

enum class ImportMode {
    MERGE_KEEP_EXISTING,
    REPLACE_ALL
}

data class BackupPreview(
    val document: BackupDocument,
    val groupCount: Int,
    val listCount: Int,
    val taskCount: Int,
    val subtaskCount: Int,
    val conflictingIdsCount: Int
)

sealed interface BackupValidationResult {
    data class Valid(val preview: BackupPreview) : BackupValidationResult
    data class Invalid(val reason: String) : BackupValidationResult
}

data class BackupImportSummary(
    val mode: ImportMode,
    val importedGroups: Int,
    val importedLists: Int,
    val importedTasks: Int,
    val importedSubtasks: Int
)

fun GroupEntity.toBackup() = BackupGroup(
    id = id,
    name = name,
    colorHex = colorHex,
    iconKey = iconKey,
    sortOrder = sortOrder,
    isExpanded = isExpanded,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun BackupGroup.toEntity() = GroupEntity(
    id = id,
    name = name,
    colorHex = colorHex,
    iconKey = iconKey,
    sortOrder = sortOrder,
    isExpanded = isExpanded,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun CaseListEntity.toBackup() = BackupList(
    id = id,
    groupId = groupId,
    title = title,
    description = description,
    notes = notes,
    colorHex = colorHex,
    iconKey = iconKey,
    isArchived = isArchived,
    archivedAt = archivedAt,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt
)

fun BackupList.toEntity() = CaseListEntity(
    id = id,
    groupId = groupId,
    title = title,
    description = description,
    notes = notes,
    colorHex = colorHex,
    iconKey = iconKey,
    isArchived = isArchived,
    archivedAt = archivedAt,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt
)

fun TaskEntity.toBackup() = BackupTask(
    id = id,
    listId = listId,
    title = title,
    description = description,
    dueDate = dueDate,
    reminderAt = reminderAt,
    snoozedUntil = snoozedUntil,
    priority = priority,
    isCompleted = isCompleted,
    completedAt = completedAt,
    myDayDate = myDayDate,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt
)

fun BackupTask.toEntity() = TaskEntity(
    id = id,
    listId = listId,
    title = title,
    description = description,
    dueDate = dueDate,
    reminderAt = reminderAt,
    snoozedUntil = snoozedUntil,
    priority = priority,
    isCompleted = isCompleted,
    completedAt = completedAt,
    myDayDate = myDayDate,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt
)

fun SubtaskEntity.toBackup() = BackupSubtask(
    id = id,
    taskId = taskId,
    title = title,
    isCompleted = isCompleted,
    completedAt = completedAt,
    dueDate = dueDate,
    reminderAt = reminderAt,
    snoozedUntil = snoozedUntil,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt
)

fun BackupSubtask.toEntity() = SubtaskEntity(
    id = id,
    taskId = taskId,
    title = title,
    isCompleted = isCompleted,
    completedAt = completedAt,
    dueDate = dueDate,
    reminderAt = reminderAt,
    snoozedUntil = snoozedUntil,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt
)
