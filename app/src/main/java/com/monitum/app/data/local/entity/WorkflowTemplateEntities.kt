package com.monitum.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "workflow_templates",
    indices = [
        Index(value = ["is_archived"], name = "index_workflow_templates_is_archived"),
        Index(value = ["updated_at"], name = "index_workflow_templates_updated_at")
    ]
)
data class WorkflowTemplateEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val description: String = "",
    val version: Int = 1,
    @ColumnInfo(name = "usage_count")
    val usageCount: Int = 0,
    @ColumnInfo(name = "is_archived")
    val isArchived: Boolean = false,
    @ColumnInfo(name = "archived_at")
    val archivedAt: Long? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long
)

@Entity(
    tableName = "workflow_template_tasks",
    foreignKeys = [
        ForeignKey(
            entity = WorkflowTemplateEntity::class,
            parentColumns = ["id"],
            childColumns = ["template_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["template_id"], name = "index_workflow_template_tasks_template_id"),
        Index(value = ["template_id", "sort_order"], name = "index_workflow_template_tasks_template_sort")
    ]
)
data class WorkflowTemplateTaskEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "template_id")
    val templateId: String,
    val title: String,
    val description: String = "",
    val instructions: String = "",
    val priority: Int = TaskPriority.NORMAL.level,
    @ColumnInfo(name = "default_due_date_offset_days")
    val defaultDueDateOffsetDays: Int? = null,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int = 0,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long
)

@Entity(
    tableName = "workflow_template_subtasks",
    foreignKeys = [
        ForeignKey(
            entity = WorkflowTemplateTaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["template_task_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["template_task_id"], name = "index_workflow_template_subtasks_task_id"),
        Index(value = ["template_task_id", "sort_order"], name = "index_workflow_template_subtasks_task_sort")
    ]
)
data class WorkflowTemplateSubtaskEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "template_task_id")
    val templateTaskId: String,
    val title: String,
    val description: String = "",
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int = 0,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long
)

data class WorkflowTemplateSummary(
    val template: WorkflowTemplateEntity,
    val taskCount: Int,
    val subtaskCount: Int
)

data class WorkflowTemplateTaskWithSubtasks(
    val task: WorkflowTemplateTaskEntity,
    val subtasks: List<WorkflowTemplateSubtaskEntity>
)

data class WorkflowTemplateDetail(
    val template: WorkflowTemplateEntity,
    val tasks: List<WorkflowTemplateTaskWithSubtasks>
)

data class TemplateSubtaskDraft(
    val title: String,
    val description: String = ""
)
