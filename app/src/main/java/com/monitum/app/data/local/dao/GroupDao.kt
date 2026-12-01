package com.monitum.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.monitum.app.data.local.entity.GroupEntity
import com.monitum.app.data.local.entity.GroupWithStats
import kotlinx.coroutines.flow.Flow

@Dao
interface GroupDao {
    @Query(
        """
        SELECT 
            g.*,
            (
                SELECT COUNT(*) FROM case_lists cl
                WHERE cl.group_id = g.id AND cl.deleted_at IS NULL AND cl.is_archived = 0
            ) AS list_count,
            (
                SELECT COUNT(*) FROM tasks t
                INNER JOIN case_lists cl ON t.list_id = cl.id
                WHERE cl.group_id = g.id
                  AND cl.deleted_at IS NULL AND cl.is_archived = 0
                  AND t.deleted_at IS NULL AND t.is_completed = 0
            ) AS outstanding_task_count,
            (
                SELECT COUNT(*) FROM tasks t
                INNER JOIN case_lists cl ON t.list_id = cl.id
                WHERE cl.group_id = g.id
                  AND cl.deleted_at IS NULL AND cl.is_archived = 0
                  AND t.deleted_at IS NULL AND t.is_completed = 1
            ) AS completed_task_count,
            (
                SELECT COUNT(*) FROM tasks t
                INNER JOIN case_lists cl ON t.list_id = cl.id
                WHERE cl.group_id = g.id
                  AND cl.deleted_at IS NULL AND cl.is_archived = 0
                  AND t.deleted_at IS NULL AND t.is_completed = 0
                  AND t.due_date IS NOT NULL AND t.due_date < :todayIso
            ) AS overdue_task_count
        FROM groups g
        ORDER BY g.sort_order ASC, g.created_at ASC
        """
    )
    fun observeGroupsWithStats(todayIso: String): Flow<List<GroupWithStats>>

    @Query("SELECT * FROM groups ORDER BY sort_order ASC, created_at ASC")
    fun observeAllGroups(): Flow<List<GroupEntity>>

    @Query("SELECT * FROM groups ORDER BY sort_order ASC, created_at ASC")
    suspend fun getAllGroupsSync(): List<GroupEntity>

    @Query("SELECT * FROM groups WHERE id = :groupId")
    fun observeGroupById(groupId: String): Flow<GroupEntity?>

    @Query("SELECT * FROM groups WHERE id = :groupId")
    suspend fun getGroupById(groupId: String): GroupEntity?

    @Query("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM groups")
    suspend fun getNextSortOrder(): Int

    @Query("SELECT COUNT(*) FROM case_lists WHERE group_id = :groupId")
    suspend fun countAllListsInGroupIncludingTrash(groupId: String): Int

    @Query("SELECT COUNT(*) FROM case_lists WHERE group_id = :groupId AND deleted_at IS NULL")
    suspend fun countNonDeletedListsInGroup(groupId: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertGroup(group: GroupEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGroupIfAbsent(group: GroupEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGroups(groups: List<GroupEntity>)

    @Update
    suspend fun updateGroup(group: GroupEntity)

    @Query("UPDATE groups SET is_expanded = :expanded, updated_at = :updatedAt WHERE id = :groupId")
    suspend fun setExpanded(groupId: String, expanded: Boolean, updatedAt: Long)

    @Query("UPDATE groups SET sort_order = :sortOrder, updated_at = :updatedAt WHERE id = :groupId")
    suspend fun updateSortOrder(groupId: String, sortOrder: Int, updatedAt: Long)

    @Query("DELETE FROM groups WHERE id = :groupId")
    suspend fun deleteGroupById(groupId: String)

    @Query("DELETE FROM groups")
    suspend fun deleteAllGroups()

    @Query("SELECT * FROM groups WHERE name LIKE '%' || :query || '%' ORDER BY sort_order ASC")
    suspend fun searchGroups(query: String): List<GroupEntity>
}
