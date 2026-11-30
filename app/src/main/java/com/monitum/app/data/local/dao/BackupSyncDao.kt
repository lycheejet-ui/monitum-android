package com.monitum.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.monitum.app.data.local.entity.BackupOutboxEntity
import com.monitum.app.data.local.entity.BackupOutboxStatus
import com.monitum.app.data.local.entity.BackupSyncStateEntity
import com.monitum.app.data.local.entity.CloudSyncState
import kotlinx.coroutines.flow.Flow

@Dao
interface BackupSyncDao {
    @Query("SELECT * FROM backup_sync_state WHERE id = 1")
    fun observeSyncState(): Flow<BackupSyncStateEntity?>

    @Query("SELECT * FROM backup_sync_state WHERE id = 1")
    suspend fun getSyncStateSync(): BackupSyncStateEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSyncStateIfAbsent(state: BackupSyncStateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncState(state: BackupSyncStateEntity)

    @Query(
        "UPDATE backup_sync_state " +
            "SET current_revision = current_revision + 1, " +
            "last_modified_at = :now, " +
            "pending_backup = 1 " +
            "WHERE id = 1"
    )
    suspend fun incrementRevisionSql(now: Long)

    @Query(
        "UPDATE backup_sync_state " +
            "SET sync_state = :syncState " +
            "WHERE id = 1 AND sync_state NOT IN ('UPLOADING')"
    )
    suspend fun updateSyncStateIfNotUploading(syncState: String)

    @Insert
    suspend fun insertOutbox(entry: BackupOutboxEntity): Long

    @Query("SELECT COUNT(*) FROM backup_outbox WHERE status IN ('PENDING', 'IN_FLIGHT')")
    suspend fun getPendingOutboxCountSync(): Int

    @Query("SELECT * FROM backup_outbox ORDER BY id DESC")
    suspend fun getAllOutboxEntriesSync(): List<BackupOutboxEntity>

    @Query("UPDATE backup_outbox SET status = :status WHERE revision <= :upToRevision AND status IN ('PENDING', 'IN_FLIGHT')")
    suspend fun updateOutboxStatusUpTo(upToRevision: Long, status: String)

    @Query(
        "DELETE FROM backup_outbox WHERE status = 'COMPLETED' AND id NOT IN (" +
            "SELECT id FROM backup_outbox WHERE status = 'COMPLETED' ORDER BY id DESC LIMIT 50" +
            ")"
    )
    suspend fun pruneCompletedOutbox()

    @Query("DELETE FROM backup_outbox")
    suspend fun clearAllOutbox()

    @Query("UPDATE backup_sync_state SET last_failure_notified_at = :notifiedAt WHERE id = 1")
    suspend fun markFailureNotified(notifiedAt: Long)

    /**
     * Atomically bumps [BackupSyncStateEntity.currentRevision] and writes a durable outbox entry.
     * Must be invoked inside the same Room write transaction as the business mutation.
     */
    @Transaction
    suspend fun recordMutationInTx(now: Long, reason: String): Long {
        insertSyncStateIfAbsent(BackupSyncStateEntity())
        incrementRevisionSql(now)
        val updated = getSyncStateSync() ?: BackupSyncStateEntity(
            currentRevision = 1L,
            lastModifiedAt = now,
            pendingBackup = true,
            syncState = CloudSyncState.PENDING_UPLOAD.name
        )
        if (updated.parsedSyncState != CloudSyncState.UPLOADING) {
            val nextState = when (updated.parsedSyncState) {
                CloudSyncState.NOT_CONFIGURED -> CloudSyncState.NOT_CONFIGURED.name
                CloudSyncState.NEEDS_AUTH -> CloudSyncState.NEEDS_AUTH.name
                CloudSyncState.NEEDS_PASSWORD -> CloudSyncState.NEEDS_PASSWORD.name
                else -> CloudSyncState.PENDING_UPLOAD.name
            }
            updateSyncStateIfNotUploading(nextState)
        }
        insertOutbox(
            BackupOutboxEntity(
                revision = updated.currentRevision,
                reason = reason,
                createdAt = now,
                status = BackupOutboxStatus.PENDING.name
            )
        )
        return updated.currentRevision
    }

    @Transaction
    suspend fun markUploadStarted(targetRevision: Long) {
        insertSyncStateIfAbsent(BackupSyncStateEntity())
        val existing = getSyncStateSync() ?: return
        upsertSyncState(
            existing.copy(
                syncState = CloudSyncState.UPLOADING.name,
                lastError = null
            )
        )
        updateOutboxStatusUpTo(targetRevision, BackupOutboxStatus.IN_FLIGHT.name)
    }

    /**
     * Race-condition safe completion: only clears [BackupSyncStateEntity.pendingBackup] when
     * no newer revision arrived during upload ([currentRevision] <= [uploadedRevision]).
     */
    @Transaction
    suspend fun markUploadSucceeded(
        uploadedRevision: Long,
        backedUpAt: Long,
        remoteFileId: String,
        remoteFileName: String,
        sizeBytes: Long
    ): Boolean {
        insertSyncStateIfAbsent(BackupSyncStateEntity())
        val current = getSyncStateSync() ?: BackupSyncStateEntity()
        val hasNewerMutations = current.currentRevision > uploadedRevision
        val nextBackedUpRevision = maxOf(current.lastBackedUpRevision, uploadedRevision)
        upsertSyncState(
            current.copy(
                lastBackedUpRevision = nextBackedUpRevision,
                lastSuccessfulBackupAt = backedUpAt,
                pendingBackup = hasNewerMutations,
                syncState = if (hasNewerMutations) {
                    CloudSyncState.PENDING_UPLOAD.name
                } else {
                    CloudSyncState.SYNCHRONIZED.name
                },
                lastError = null,
                latestRemoteFileId = remoteFileId,
                latestRemoteFileName = remoteFileName,
                latestBackupSizeBytes = sizeBytes,
                consecutiveFailures = 0
            )
        )
        updateOutboxStatusUpTo(uploadedRevision, BackupOutboxStatus.COMPLETED.name)
        pruneCompletedOutbox()
        return hasNewerMutations
    }

    @Transaction
    suspend fun markUploadFailed(
        state: CloudSyncState,
        errorMessage: String?,
        incrementFailureCount: Boolean
    ) {
        insertSyncStateIfAbsent(BackupSyncStateEntity())
        val current = getSyncStateSync() ?: BackupSyncStateEntity()
        val stillDirty = current.currentRevision > current.lastBackedUpRevision
        upsertSyncState(
            current.copy(
                pendingBackup = stillDirty && state != CloudSyncState.NOT_CONFIGURED,
                syncState = state.name,
                lastError = errorMessage,
                consecutiveFailures = if (incrementFailureCount) current.consecutiveFailures + 1 else current.consecutiveFailures
            )
        )
    }

    @Transaction
    suspend fun markStateWhenDisconnected(notConfigured: Boolean) {
        insertSyncStateIfAbsent(BackupSyncStateEntity())
        val current = getSyncStateSync() ?: BackupSyncStateEntity()
        val stillDirty = current.currentRevision > current.lastBackedUpRevision
        upsertSyncState(
            current.copy(
                pendingBackup = if (notConfigured) false else stillDirty,
                syncState = if (notConfigured) {
                    CloudSyncState.NOT_CONFIGURED.name
                } else if (stillDirty) {
                    CloudSyncState.PENDING_UPLOAD.name
                } else {
                    CloudSyncState.SYNCHRONIZED.name
                }
            )
        )
    }

    @Transaction
    suspend fun resetAfterRestore(restoredRevision: Long, now: Long) {
        insertSyncStateIfAbsent(BackupSyncStateEntity())
        val current = getSyncStateSync() ?: BackupSyncStateEntity()
        val alignedRevision = maxOf(restoredRevision, current.currentRevision)
        upsertSyncState(
            current.copy(
                currentRevision = alignedRevision,
                lastBackedUpRevision = alignedRevision,
                lastModifiedAt = now,
                pendingBackup = false,
                syncState = if (current.latestRemoteFileId != null) {
                    CloudSyncState.SYNCHRONIZED.name
                } else {
                    current.syncState
                },
                lastError = null,
                consecutiveFailures = 0
            )
        )
        clearAllOutbox()
    }
}
