package com.monitum.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.monitum.app.reminder.CustomRecurrenceUnit
import com.monitum.app.reminder.RecurrenceEndType
import com.monitum.app.reminder.RecurrenceRule
import com.monitum.app.reminder.RecurrenceType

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
        Index(value = ["list_id", "sort_order"], name = "index_tasks_list_sort"),
        Index(value = ["recurrence_series_id", "recurrence_occurrence_index"], unique = true, name = "index_tasks_recurrence_series_occurrence")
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
    @ColumnInfo(name = "recurrence_type")
    val recurrenceType: String = RecurrenceType.NONE.name,
    @ColumnInfo(name = "recurrence_interval")
    val recurrenceInterval: Int = 1,
    @ColumnInfo(name = "recurrence_unit")
    val recurrenceUnit: String = CustomRecurrenceUnit.DAYS.name,
    @ColumnInfo(name = "recurrence_weekdays")
    val recurrenceWeekdays: String = "",
    @ColumnInfo(name = "recurrence_end_type")
    val recurrenceEndType: String = RecurrenceEndType.NEVER.name,
    @ColumnInfo(name = "recurrence_end_date")
    val recurrenceEndDate: String? = null,
    @ColumnInfo(name = "recurrence_max_occurrences")
    val recurrenceMaxOccurrences: Int? = null,
    @ColumnInfo(name = "recurrence_occurrence_count")
    val recurrenceOccurrenceCount: Int = 0,
    @ColumnInfo(name = "recurrence_timezone")
    val recurrenceTimezone: String? = null,
    @ColumnInfo(name = "recurrence_series_id")
    val recurrenceSeriesId: String? = null,
    @ColumnInfo(name = "recurrence_occurrence_index")
    val recurrenceOccurrenceIndex: Int = 0,
    @ColumnInfo(name = "recurrence_anchor_at")
    val recurrenceAnchorAt: Long? = null,
    @ColumnInfo(name = "occurrence_scheduled_at")
    val occurrenceScheduledAt: Long? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null
) {
    fun toRecurrenceRule(): RecurrenceRule = RecurrenceRule(
        type = runCatching { RecurrenceType.valueOf(recurrenceType) }.getOrDefault(RecurrenceType.NONE),
        interval = recurrenceInterval.coerceAtLeast(1),
        unit = runCatching { CustomRecurrenceUnit.valueOf(recurrenceUnit) }
            .getOrDefault(CustomRecurrenceUnit.DAYS),
        selectedWeekdays = RecurrenceRule.parseWeekdays(recurrenceWeekdays),
        endType = runCatching { RecurrenceEndType.valueOf(recurrenceEndType) }
            .getOrDefault(RecurrenceEndType.NEVER),
        endDate = recurrenceEndDate,
        maxOccurrences = recurrenceMaxOccurrences,
        timezoneId = recurrenceTimezone
    )
}
