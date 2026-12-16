package com.monitum.app.data.backup

import com.monitum.app.data.local.entity.CaseListEntity
import com.monitum.app.data.local.entity.GroupEntity
import com.monitum.app.data.local.entity.SubtaskEntity
import com.monitum.app.data.local.entity.TaskEntity
import com.monitum.app.data.local.entity.WorkflowTemplateEntity
import com.monitum.app.data.local.entity.WorkflowTemplateSubtaskEntity
import com.monitum.app.data.local.entity.WorkflowTemplateTaskEntity
import com.monitum.app.data.preferences.AppLanguage
import com.monitum.app.data.preferences.ColorThemePalette
import com.monitum.app.data.preferences.TerminologyMode
import com.monitum.app.data.preferences.ThemeMode
import com.monitum.app.data.preferences.UserPreferences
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
    val updatedAt: Long,
    val isSystem: Boolean = false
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
    val deletedAt: Long? = null,
    val isSystem: Boolean = false,
    val sourceTemplateId: String? = null,
    val sourceTemplateVersion: Int? = null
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
    val deletedAt: Long? = null,
    val recurrenceType: String = "NONE",
    val recurrenceInterval: Int = 1,
    val recurrenceUnit: String = "DAYS",
    val recurrenceWeekdays: String = "",
    val recurrenceEndType: String = "NEVER",
    val recurrenceEndDate: String? = null,
    val recurrenceMaxOccurrences: Int? = null,
    val recurrenceOccurrenceCount: Int = 0,
    val recurrenceTimezone: String? = null,
    val recurrenceSeriesId: String? = null,
    val recurrenceOccurrenceIndex: Int = 0,
    val recurrenceAnchorAt: Long? = null,
    val occurrenceScheduledAt: Long? = null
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
    val deletedAt: Long? = null,
    val recurrenceType: String = "NONE",
    val recurrenceInterval: Int = 1,
    val recurrenceUnit: String = "DAYS",
    val recurrenceWeekdays: String = "",
    val recurrenceEndType: String = "NEVER",
    val recurrenceEndDate: String? = null,
    val recurrenceMaxOccurrences: Int? = null,
    val recurrenceOccurrenceCount: Int = 0,
    val recurrenceTimezone: String? = null,
    val recurrenceSeriesId: String? = null,
    val recurrenceOccurrenceIndex: Int = 0,
    val recurrenceAnchorAt: Long? = null,
    val occurrenceScheduledAt: Long? = null
)

@Serializable
data class BackupPreferencesSnapshot(
    val terminologyMode: String = TerminologyMode.GENERAL.name,
    val themeMode: String = ThemeMode.SYSTEM.name,
    val useDynamicColor: Boolean = false,
    val appLanguage: String = AppLanguage.ZH_CN.name,
    val dueDateReminderEnabled: Boolean = true,
    val dueDateReminderHour: Int = 9,
    val dueDateReminderMinute: Int = 0,
    val snoozeMinutes: Int = 15,
    val colorTheme: String? = null
)

@Serializable
data class BackupWorkflowTemplate(
    val id: String,
    val name: String,
    val description: String = "",
    val version: Int = 1,
    val usageCount: Int = 0,
    val isArchived: Boolean = false,
    val archivedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
data class BackupWorkflowTemplateTask(
    val id: String,
    val templateId: String,
    val title: String,
    val description: String = "",
    val instructions: String = "",
    val priority: Int = 1,
    val defaultDueDateOffsetDays: Int? = null,
    val sortOrder: Int = 0,
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
data class BackupWorkflowTemplateSubtask(
    val id: String,
    val templateTaskId: String,
    val title: String,
    val description: String = "",
    val sortOrder: Int = 0,
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
data class BackupPayload(
    val groups: List<BackupGroup>,
    val lists: List<BackupList>,
    val tasks: List<BackupTask>,
    val subtasks: List<BackupSubtask>,
    val preferencesSnapshot: BackupPreferencesSnapshot? = null,
    val workflowTemplates: List<BackupWorkflowTemplate> = emptyList(),
    val workflowTemplateTasks: List<BackupWorkflowTemplateTask> = emptyList(),
    val workflowTemplateSubtasks: List<BackupWorkflowTemplateSubtask> = emptyList()
)

@Serializable
data class BackupDocument(
    val schemaVersion: Int,
    val exportedAt: Long,
    val appVersion: String,
    val checksumSha256: String,
    val payload: BackupPayload,
    val dataRevision: Long = 0L,
    val backupTrigger: String = "MANUAL"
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
    val conflictingIdsCount: Int,
    val workflowTemplateCount: Int = 0,
    val recurrenceOccurrenceConflictsCount: Int = 0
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
    val importedSubtasks: Int,
    val importedWorkflowTemplates: Int = 0,
    val skippedRecurrenceOccurrences: Int = 0
)

fun UserPreferences.toBackupSnapshot() = BackupPreferencesSnapshot(
    terminologyMode = terminologyMode.name,
    themeMode = themeMode.name,
    useDynamicColor = useDynamicColor,
    appLanguage = appLanguage.name,
    dueDateReminderEnabled = dueDateReminderEnabled,
    dueDateReminderHour = dueDateReminderHour,
    dueDateReminderMinute = dueDateReminderMinute,
    snoozeMinutes = snoozeMinutes,
    colorTheme = colorTheme.name
)

fun GroupEntity.toBackup() = BackupGroup(
    id = id,
    name = name,
    colorHex = colorHex,
    iconKey = iconKey,
    sortOrder = sortOrder,
    isExpanded = isExpanded,
    createdAt = createdAt,
    updatedAt = updatedAt,
    isSystem = isSystem
)

fun BackupGroup.toEntity() = GroupEntity(
    id = id,
    name = name,
    colorHex = colorHex,
    iconKey = iconKey,
    sortOrder = sortOrder,
    isExpanded = isExpanded,
    createdAt = createdAt,
    updatedAt = updatedAt,
    isSystem = isSystem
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
    deletedAt = deletedAt,
    isSystem = isSystem,
    sourceTemplateId = sourceTemplateId,
    sourceTemplateVersion = sourceTemplateVersion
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
    deletedAt = deletedAt,
    isSystem = isSystem,
    sourceTemplateId = sourceTemplateId,
    sourceTemplateVersion = sourceTemplateVersion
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
    deletedAt = deletedAt,
    recurrenceType = recurrenceType,
    recurrenceInterval = recurrenceInterval,
    recurrenceUnit = recurrenceUnit,
    recurrenceWeekdays = recurrenceWeekdays,
    recurrenceEndType = recurrenceEndType,
    recurrenceEndDate = recurrenceEndDate,
    recurrenceMaxOccurrences = recurrenceMaxOccurrences,
    recurrenceOccurrenceCount = recurrenceOccurrenceCount,
    recurrenceTimezone = recurrenceTimezone,
    recurrenceSeriesId = recurrenceSeriesId,
    recurrenceOccurrenceIndex = recurrenceOccurrenceIndex,
    recurrenceAnchorAt = recurrenceAnchorAt,
    occurrenceScheduledAt = occurrenceScheduledAt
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
    deletedAt = deletedAt,
    recurrenceType = recurrenceType,
    recurrenceInterval = recurrenceInterval.coerceAtLeast(1),
    recurrenceUnit = recurrenceUnit,
    recurrenceWeekdays = recurrenceWeekdays,
    recurrenceEndType = recurrenceEndType,
    recurrenceEndDate = recurrenceEndDate,
    recurrenceMaxOccurrences = recurrenceMaxOccurrences,
    recurrenceOccurrenceCount = recurrenceOccurrenceCount.coerceAtLeast(0),
    recurrenceTimezone = recurrenceTimezone,
    recurrenceSeriesId = recurrenceSeriesId,
    recurrenceOccurrenceIndex = recurrenceOccurrenceIndex.coerceAtLeast(0),
    recurrenceAnchorAt = recurrenceAnchorAt,
    occurrenceScheduledAt = occurrenceScheduledAt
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
    deletedAt = deletedAt,
    recurrenceType = recurrenceType,
    recurrenceInterval = recurrenceInterval,
    recurrenceUnit = recurrenceUnit,
    recurrenceWeekdays = recurrenceWeekdays,
    recurrenceEndType = recurrenceEndType,
    recurrenceEndDate = recurrenceEndDate,
    recurrenceMaxOccurrences = recurrenceMaxOccurrences,
    recurrenceOccurrenceCount = recurrenceOccurrenceCount,
    recurrenceTimezone = recurrenceTimezone,
    recurrenceSeriesId = recurrenceSeriesId,
    recurrenceOccurrenceIndex = recurrenceOccurrenceIndex,
    recurrenceAnchorAt = recurrenceAnchorAt,
    occurrenceScheduledAt = occurrenceScheduledAt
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
    deletedAt = deletedAt,
    recurrenceType = recurrenceType,
    recurrenceInterval = recurrenceInterval.coerceAtLeast(1),
    recurrenceUnit = recurrenceUnit,
    recurrenceWeekdays = recurrenceWeekdays,
    recurrenceEndType = recurrenceEndType,
    recurrenceEndDate = recurrenceEndDate,
    recurrenceMaxOccurrences = recurrenceMaxOccurrences,
    recurrenceOccurrenceCount = recurrenceOccurrenceCount.coerceAtLeast(0),
    recurrenceTimezone = recurrenceTimezone,
    recurrenceSeriesId = recurrenceSeriesId,
    recurrenceOccurrenceIndex = recurrenceOccurrenceIndex.coerceAtLeast(0),
    recurrenceAnchorAt = recurrenceAnchorAt,
    occurrenceScheduledAt = occurrenceScheduledAt
)

fun WorkflowTemplateEntity.toBackup() = BackupWorkflowTemplate(
    id = id,
    name = name,
    description = description,
    version = version,
    usageCount = usageCount,
    isArchived = isArchived,
    archivedAt = archivedAt,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun BackupWorkflowTemplate.toEntity() = WorkflowTemplateEntity(
    id = id,
    name = name,
    description = description,
    version = version.coerceAtLeast(1),
    usageCount = usageCount.coerceAtLeast(0),
    isArchived = isArchived,
    archivedAt = archivedAt,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun WorkflowTemplateTaskEntity.toBackup() = BackupWorkflowTemplateTask(
    id = id,
    templateId = templateId,
    title = title,
    description = description,
    instructions = instructions,
    priority = priority,
    defaultDueDateOffsetDays = defaultDueDateOffsetDays,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun BackupWorkflowTemplateTask.toEntity() = WorkflowTemplateTaskEntity(
    id = id,
    templateId = templateId,
    title = title,
    description = description,
    instructions = instructions,
    priority = priority,
    defaultDueDateOffsetDays = defaultDueDateOffsetDays,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun WorkflowTemplateSubtaskEntity.toBackup() = BackupWorkflowTemplateSubtask(
    id = id,
    templateTaskId = templateTaskId,
    title = title,
    description = description,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun BackupWorkflowTemplateSubtask.toEntity() = WorkflowTemplateSubtaskEntity(
    id = id,
    templateTaskId = templateTaskId,
    title = title,
    description = description,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt
)
