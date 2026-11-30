package com.monitum.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class CloudSyncState {
    NOT_CONFIGURED,
    SYNCHRONIZED,
    PENDING_UPLOAD,
    UPLOADING,
    OFFLINE_PENDING,
    NEEDS_AUTH,
    NEEDS_PASSWORD,
    ERROR
}

enum class BackupOutboxStatus {
    PENDING,
    IN_FLIGHT,
    COMPLETED,
    SUPERSEDED
}

object BackupMutationReason {
    const val SYSTEM_INIT = "SYSTEM_INIT"
    const val GROUP_MUTATION = "GROUP_MUTATION"
    const val LIST_MUTATION = "LIST_MUTATION"
    const val TASK_MUTATION = "TASK_MUTATION"
    const val SUBTASK_MUTATION = "SUBTASK_MUTATION"
    const val TRASH_MUTATION = "TRASH_MUTATION"
    const val REMINDER_MUTATION = "REMINDER_MUTATION"
    const val PREFERENCE_CHANGE = "PREFERENCE_CHANGE"
    const val TEMPLATE_SEED = "TEMPLATE_SEED"
    const val TEMPLATE_MUTATION = "TEMPLATE_MUTATION"
    const val TEMPLATE_APPLY = "TEMPLATE_APPLY"
    const val LIST_DUPLICATE = "LIST_DUPLICATE"
    const val MANUAL = "MANUAL"
}

@Entity(tableName = "backup_sync_state")
data class BackupSyncStateEntity(
    @PrimaryKey
    val id: Int = SINGLETON_ID,
    @ColumnInfo(name = "current_revision")
    val currentRevision: Long = 0L,
    @ColumnInfo(name = "last_backed_up_revision")
    val lastBackedUpRevision: Long = 0L,
    @ColumnInfo(name = "last_modified_at")
    val lastModifiedAt: Long? = null,
    @ColumnInfo(name = "last_successful_backup_at")
    val lastSuccessfulBackupAt: Long? = null,
    @ColumnInfo(name = "pending_backup")
    val pendingBackup: Boolean = false,
    @ColumnInfo(name = "sync_state")
    val syncState: String = CloudSyncState.NOT_CONFIGURED.name,
    @ColumnInfo(name = "last_error")
    val lastError: String? = null,
    @ColumnInfo(name = "latest_remote_file_id")
    val latestRemoteFileId: String? = null,
    @ColumnInfo(name = "latest_remote_file_name")
    val latestRemoteFileName: String? = null,
    @ColumnInfo(name = "latest_backup_size_bytes")
    val latestBackupSizeBytes: Long? = null,
    @ColumnInfo(name = "consecutive_failures")
    val consecutiveFailures: Int = 0,
    @ColumnInfo(name = "last_failure_notified_at")
    val lastFailureNotifiedAt: Long? = null
) {
    val parsedSyncState: CloudSyncState
        get() = runCatching { CloudSyncState.valueOf(syncState) }.getOrDefault(CloudSyncState.NOT_CONFIGURED)

    companion object {
        const val SINGLETON_ID = 1
    }
}

@Entity(
    tableName = "backup_outbox",
    indices = [Index(value = ["status", "revision"])]
)
data class BackupOutboxEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "revision")
    val revision: Long,
    @ColumnInfo(name = "reason")
    val reason: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "status")
    val status: String = BackupOutboxStatus.PENDING.name
)
