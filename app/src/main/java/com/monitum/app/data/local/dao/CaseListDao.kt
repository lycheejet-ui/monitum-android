package com.monitum.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.monitum.app.data.local.entity.CaseListEntity
import com.monitum.app.data.local.entity.ListWithStats
import kotlinx.coroutines.flow.Flow

@Dao
interface CaseListDao {
    @Query(
        """
        SELECT
            cl.*,
            g.name AS group_name,
            g.color_hex AS group_color_hex,
            (
                SELECT COUNT(*) FROM tasks t
                WHERE t.list_id = cl.id AND t.deleted_at IS NULL AND t.is_completed = 0
            ) AS outstanding_task_count,
            (
                SELECT COUNT(*) FROM tasks t
                WHERE t.list_id = cl.id AND t.deleted_at IS NULL AND t.is_completed = 1
            ) AS completed_task_count,
            (
                SELECT COUNT(*) FROM tasks t
                WHERE t.list_id = cl.id AND t.deleted_at IS NULL AND t.is_completed = 0
                  AND t.due_date IS NOT NULL AND t.due_date < :todayIso
            ) AS overdue_task_count,
            (
                SELECT MIN(t.due_date) FROM tasks t
                WHERE t.list_id = cl.id AND t.deleted_at IS NULL AND t.is_completed = 0
                  AND t.due_date IS NOT NULL
            ) AS next_deadline
        FROM case_lists cl
        INNER JOIN groups g ON cl.group_id = g.id
        WHERE cl.group_id = :groupId
          AND cl.deleted_at IS NULL
          AND (:includeArchived = 1 OR cl.is_archived = 0)
        ORDER BY cl.is_archived ASC, cl.sort_order ASC, cl.created_at ASC
        """
    )
    fun observeListsByGroup(
        groupId: String,
        includeArchived: Boolean,
        todayIso: String
    ): Flow<List<ListWithStats>>

    @Query(
        """
        SELECT
            cl.*,
            g.name AS group_name,
            g.color_hex AS group_color_hex,
            (
                SELECT COUNT(*) FROM tasks t
                WHERE t.list_id = cl.id AND t.deleted_at IS NULL AND t.is_completed = 0
            ) AS outstanding_task_count,
            (
                SELECT COUNT(*) FROM tasks t
                WHERE t.list_id = cl.id AND t.deleted_at IS NULL AND t.is_completed = 1
            ) AS completed_task_count,
            (
                SELECT COUNT(*) FROM tasks t
                WHERE t.list_id = cl.id AND t.deleted_at IS NULL AND t.is_completed = 0
                  AND t.due_date IS NOT NULL AND t.due_date < :todayIso
            ) AS overdue_task_count,
            (
                SELECT MIN(t.due_date) FROM tasks t
                WHERE t.list_id = cl.id AND t.deleted_at IS NULL AND t.is_completed = 0
                  AND t.due_date IS NOT NULL
            ) AS next_deadline
        FROM case_lists cl
        INNER JOIN groups g ON cl.group_id = g.id
        WHERE cl.deleted_at IS NULL AND cl.is_archived = 0
        ORDER BY g.sort_order ASC, cl.sort_order ASC
        """
    )
    fun observeAllActiveLists(todayIso: String): Flow<List<ListWithStats>>

    @Query(
        """
        SELECT
            cl.*,
            g.name AS group_name,
            g.color_hex AS group_color_hex,
            (
                SELECT COUNT(*) FROM tasks t
                WHERE t.list_id = cl.id AND t.deleted_at IS NULL AND t.is_completed = 0
            ) AS outstanding_task_count,
            (
                SELECT COUNT(*) FROM tasks t
                WHERE t.list_id = cl.id AND t.deleted_at IS NULL AND t.is_completed = 1
            ) AS completed_task_count,
            (
                SELECT COUNT(*) FROM tasks t
                WHERE t.list_id = cl.id AND t.deleted_at IS NULL AND t.is_completed = 0
                  AND t.due_date IS NOT NULL AND t.due_date < :todayIso
            ) AS overdue_task_count,
            (
                SELECT MIN(t.due_date) FROM tasks t
                WHERE t.list_id = cl.id AND t.deleted_at IS NULL AND t.is_completed = 0
                  AND t.due_date IS NOT NULL
            ) AS next_deadline
        FROM case_lists cl
        INNER JOIN groups g ON cl.group_id = g.id
        WHERE cl.deleted_at IS NULL AND cl.is_archived = 1
        ORDER BY cl.archived_at DESC, cl.updated_at DESC
        """
    )
    fun observeArchivedLists(todayIso: String): Flow<List<ListWithStats>>

    @Query(
        """
        SELECT
            cl.*,
            g.name AS group_name,
            g.color_hex AS group_color_hex,
            (
                SELECT COUNT(*) FROM tasks t
                WHERE t.list_id = cl.id AND t.deleted_at IS NULL AND t.is_completed = 0
            ) AS outstanding_task_count,
            (
                SELECT COUNT(*) FROM tasks t
                WHERE t.list_id = cl.id AND t.deleted_at IS NULL AND t.is_completed = 1
            ) AS completed_task_count,
            (
                SELECT COUNT(*) FROM tasks t
                WHERE t.list_id = cl.id AND t.deleted_at IS NULL AND t.is_completed = 0
                  AND t.due_date IS NOT NULL AND t.due_date < :todayIso
            ) AS overdue_task_count,
            (
                SELECT MIN(t.due_date) FROM tasks t
                WHERE t.list_id = cl.id AND t.deleted_at IS NULL AND t.is_completed = 0
                  AND t.due_date IS NOT NULL
            ) AS next_deadline
        FROM case_lists cl
        INNER JOIN groups g ON cl.group_id = g.id
        WHERE cl.id = :listId AND cl.deleted_at IS NULL
        """
    )
    fun observeListWithStats(listId: String, todayIso: String): Flow<ListWithStats?>

    @Query("SELECT * FROM case_lists WHERE id = :listId")
    suspend fun getListById(listId: String): CaseListEntity?

    @Query("SELECT * FROM case_lists ORDER BY sort_order ASC, created_at ASC")
    suspend fun getAllListsSync(): List<CaseListEntity>

    @Query("SELECT * FROM case_lists WHERE deleted_at IS NOT NULL ORDER BY deleted_at DESC")
    fun observeSoftDeletedLists(): Flow<List<CaseListEntity>>

    @Query("SELECT * FROM case_lists WHERE deleted_at IS NOT NULL AND deleted_at < :cutoffMillis")
    suspend fun getExpiredDeletedLists(cutoffMillis: Long): List<CaseListEntity>

    @Query("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM case_lists WHERE group_id = :groupId")
    suspend fun getNextSortOrder(groupId: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertList(list: CaseListEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertListIfAbsent(list: CaseListEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLists(lists: List<CaseListEntity>)

    @Update
    suspend fun updateList(list: CaseListEntity)

    @Query(
        """
        UPDATE case_lists
        SET group_id = :targetGroupId, sort_order = :newSortOrder, updated_at = :updatedAt
        WHERE id = :listId
        """
    )
    suspend fun moveListToGroup(
        listId: String,
        targetGroupId: String,
        newSortOrder: Int,
        updatedAt: Long
    )

    @Query(
        """
        UPDATE case_lists
        SET group_id = :targetGroupId, updated_at = :updatedAt
        WHERE group_id = :sourceGroupId
        """
    )
    suspend fun moveAllListsToGroup(
        sourceGroupId: String,
        targetGroupId: String,
        updatedAt: Long
    )

    @Query("UPDATE case_lists SET sort_order = :sortOrder, updated_at = :updatedAt WHERE id = :listId")
    suspend fun updateSortOrder(listId: String, sortOrder: Int, updatedAt: Long)

    @Query(
        """
        UPDATE case_lists
        SET is_archived = :archived, archived_at = :archivedAt, updated_at = :updatedAt
        WHERE id = :listId
        """
    )
    suspend fun setArchived(listId: String, archived: Boolean, archivedAt: Long?, updatedAt: Long)

    @Query("UPDATE case_lists SET deleted_at = :deletedAt, updated_at = :updatedAt WHERE id = :listId")
    suspend fun setDeletedAt(listId: String, deletedAt: Long?, updatedAt: Long)

    @Query("DELETE FROM case_lists WHERE id = :listId")
    suspend fun permanentlyDeleteList(listId: String)

    @Query("DELETE FROM case_lists")
    suspend fun deleteAllLists()

    @Query(
        """
        SELECT * FROM case_lists
        WHERE deleted_at IS NULL
          AND (:includeArchived = 1 OR is_archived = 0)
          AND (title LIKE '%' || :query || '%' OR description LIKE '%' || :query || '%' OR notes LIKE '%' || :query || '%')
        ORDER BY updated_at DESC
        """
    )
    suspend fun searchLists(query: String, includeArchived: Boolean): List<CaseListEntity>
}
