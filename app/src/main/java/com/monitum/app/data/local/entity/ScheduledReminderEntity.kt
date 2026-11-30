package com.monitum.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "scheduled_reminders",
    indices = [
        Index(value = ["entity_type", "entity_id"], name = "index_scheduled_reminders_entity"),
        Index(value = ["is_active", "scheduled_at"], name = "index_scheduled_reminders_active"),
        Index(value = ["request_code"], unique = true, name = "index_scheduled_reminders_request_code")
    ]
)
data class ScheduledReminderEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "entity_type")
    val entityType: String,
    @ColumnInfo(name = "entity_id")
    val entityId: String,
    @ColumnInfo(name = "trigger_type")
    val triggerType: String,
    @ColumnInfo(name = "request_code")
    val requestCode: Int,
    @ColumnInfo(name = "scheduled_at")
    val scheduledAt: Long,
    @ColumnInfo(name = "last_fired_at")
    val lastFiredAt: Long? = null,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true
)
