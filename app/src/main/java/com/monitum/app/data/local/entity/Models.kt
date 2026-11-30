package com.monitum.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded

data class GroupWithStats(
    @Embedded val group: GroupEntity,
    @ColumnInfo(name = "list_count") val listCount: Int,
    @ColumnInfo(name = "outstanding_task_count") val outstandingTaskCount: Int,
    @ColumnInfo(name = "completed_task_count") val completedTaskCount: Int,
    @ColumnInfo(name = "overdue_task_count") val overdueTaskCount: Int
)

data class ListWithStats(
    @Embedded val list: CaseListEntity,
    @ColumnInfo(name = "group_name") val groupName: String,
    @ColumnInfo(name = "group_color_hex") val groupColorHex: Long,
    @ColumnInfo(name = "outstanding_task_count") val outstandingTaskCount: Int,
    @ColumnInfo(name = "completed_task_count") val completedTaskCount: Int,
    @ColumnInfo(name = "overdue_task_count") val overdueTaskCount: Int,
    @ColumnInfo(name = "next_deadline") val nextDeadline: String?
)

data class TaskWithProgress(
    @Embedded val task: TaskEntity,
    @ColumnInfo(name = "list_title") val listTitle: String,
    @ColumnInfo(name = "list_is_archived") val listIsArchived: Boolean,
    @ColumnInfo(name = "group_id") val groupId: String,
    @ColumnInfo(name = "group_name") val groupName: String,
    @ColumnInfo(name = "group_color_hex") val groupColorHex: Long,
    @ColumnInfo(name = "subtask_total") val subtaskTotal: Int,
    @ColumnInfo(name = "subtask_completed") val subtaskCompleted: Int,
    @ColumnInfo(name = "overdue_subtask_count") val overdueSubtaskCount: Int,
    @ColumnInfo(name = "planned_subtask_count") val plannedSubtaskCount: Int
)

enum class TrashItemType {
    LIST,
    TASK,
    SUBTASK
}

data class TrashEntry(
    val id: String,
    val type: TrashItemType,
    val title: String,
    val hierarchyContext: String,
    val deletedAt: Long
)

enum class SearchHitType {
    GROUP,
    LIST,
    TASK,
    SUBTASK
}

data class SearchHit(
    val id: String,
    val type: SearchHitType,
    val title: String,
    val subtitle: String,
    val hierarchyPath: String,
    val groupId: String,
    val listId: String? = null,
    val taskId: String? = null,
    val priority: Int = TaskPriority.NORMAL.level,
    val dueDate: String? = null,
    val isCompleted: Boolean = false,
    val isArchived: Boolean = false
)
