package com.monitum.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "case_lists",
    foreignKeys = [
        ForeignKey(
            entity = GroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["group_id"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["group_id"], name = "index_case_lists_group_id"),
        Index(value = ["is_archived"], name = "index_case_lists_is_archived"),
        Index(value = ["deleted_at"], name = "index_case_lists_deleted_at"),
        Index(value = ["group_id", "sort_order"], name = "index_case_lists_group_sort")
    ]
)
data class CaseListEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "group_id")
    val groupId: String,
    val title: String,
    val description: String = "",
    val notes: String = "",
    @ColumnInfo(name = "color_hex")
    val colorHex: Long? = null,
    @ColumnInfo(name = "icon_key")
    val iconKey: String = "briefcase",
    @ColumnInfo(name = "is_archived")
    val isArchived: Boolean = false,
    @ColumnInfo(name = "archived_at")
    val archivedAt: Long? = null,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int = 0,
    @ColumnInfo(name = "is_system")
    val isSystem: Boolean = false,
    @ColumnInfo(name = "source_template_id")
    val sourceTemplateId: String? = null,
    @ColumnInfo(name = "source_template_version")
    val sourceTemplateVersion: Int? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null
)
