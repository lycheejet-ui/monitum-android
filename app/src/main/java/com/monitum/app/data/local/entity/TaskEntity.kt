package com.monitum.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "tasks",
    foreignKeys = [
        ForeignKey(
            entity = CaseListEntity::class,
            parentColumns = ["id"],
            childColumns = ["list_id"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["list_id"], name = "index_tasks_list_id"),
        Index(value = ["is_completed"], name = "index_tasks_is_completed"),
        Index(value = ["due_date"], name = "index_tasks_due_date"),
        Index(value = ["reminder_at"], name = "index_tasks_reminder_at"),
        Index(value = ["priority"], name = "index_tasks_priority"),
        Index(value = ["my_day_date"], name = "index_tasks_my_day_date"),
        Index(value = ["deleted_at"], name = "index_tasks_deleted_at"),
        Index(value = ["list_id", "sort_order"], name = "index_tasks_list_sort")
    ]
)
data class TaskEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "list_id")
    val listId: String,
    val title: String,
    val description: String = "",
    @ColumnInfo(name = "due_date")
    val dueDate: String? = null,
    @ColumnInfo(name = "reminder_at")
    val reminderAt: Long? = null,
    @ColumnInfo(name = "snoozed_until")
    val snoozedUntil: Long? = null,
    val priority: Int = TaskPriority.NORMAL.level,
    @ColumnInfo(name = "is_completed")
    val isCompleted: Boolean = false,
    @ColumnInfo(name = "completed_at")
    val completedAt: Long? = null,
    @ColumnInfo(name = "my_day_date")
    val myDayDate: String? = null,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int = 0,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null
)
