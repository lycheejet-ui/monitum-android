package com.monitum.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.monitum.app.data.local.entity.SubtaskEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SubtaskDao {
    @Query("SELECT * FROM subtasks WHERE task_id = :taskId AND deleted_at IS NULL ORDER BY sort_order ASC, created_at ASC")
    fun observeSubtasksForTask(taskId: String): Flow<List<SubtaskEntity>>

    @Query("SELECT * FROM subtasks WHERE task_id = :taskId ORDER BY sort_order ASC, created_at ASC")
    suspend fun getSubtasksForTaskSync(taskId: String): List<SubtaskEntity>

    @Query("SELECT * FROM subtasks WHERE id = :subtaskId")
    suspend fun getSubtaskById(subtaskId: String): SubtaskEntity?

    @Query("SELECT * FROM subtasks WHERE recurrence_series_id = :seriesId AND recurrence_occurrence_index = :occurrenceIndex LIMIT 1")
    suspend fun getSubtaskOccurrence(seriesId: String, occurrenceIndex: Int): SubtaskEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM subtasks WHERE recurrence_series_id = :seriesId AND recurrence_occurrence_index > :afterIndex)")
    suspend fun hasSubtaskOccurrenceAfter(seriesId: String, afterIndex: Int): Boolean

    @Query("SELECT * FROM subtasks ORDER BY sort_order ASC, created_at ASC")
    suspend fun getAllSubtasksSync(): List<SubtaskEntity>

    @Query(
        """
        SELECT s.* FROM subtasks s
        INNER JOIN tasks t ON s.task_id = t.id
        INNER JOIN case_lists cl ON t.list_id = cl.id
        WHERE s.deleted_at IS NULL AND t.deleted_at IS NULL AND cl.deleted_at IS NULL
          AND cl.is_archived = 0 AND t.is_completed = 0 AND s.is_completed = 0
          AND (s.reminder_at IS NOT NULL OR s.snoozed_until IS NOT NULL OR s.due_date IS NOT NULL OR s.recurrence_type != 'NONE')
        """
    )
    suspend fun getActiveSubtasksWithPotentialReminders(): List<SubtaskEntity>

    @Query("SELECT * FROM subtasks WHERE deleted_at IS NOT NULL ORDER BY deleted_at DESC")
    fun observeSoftDeletedSubtasks(): Flow<List<SubtaskEntity>>

    @Query("SELECT * FROM subtasks WHERE deleted_at IS NOT NULL AND deleted_at < :cutoffMillis")
    suspend fun getExpiredDeletedSubtasks(cutoffMillis: Long): List<SubtaskEntity>

    @Query("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM subtasks WHERE task_id = :taskId")
    suspend fun getNextSortOrder(taskId: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSubtask(subtask: SubtaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSubtasks(subtasks: List<SubtaskEntity>)

    @Update
    suspend fun updateSubtask(subtask: SubtaskEntity)

    @Query("UPDATE subtasks SET sort_order = :sortOrder, updated_at = :updatedAt WHERE id = :subtaskId")
    suspend fun updateSortOrder(subtaskId: String, sortOrder: Int, updatedAt: Long)

    @Query("UPDATE subtasks SET recurrence_occurrence_count = recurrence_occurrence_count + 1, updated_at = :updatedAt WHERE id = :subtaskId")
    suspend fun incrementRecurrenceOccurrenceCount(subtaskId: String, updatedAt: Long)

    @Query(
        """
        UPDATE subtasks
        SET is_completed = :completed, completed_at = :completedAt, updated_at = :updatedAt
        WHERE id = :subtaskId
        """
    )
    suspend fun setCompleted(subtaskId: String, completed: Boolean, completedAt: Long?, updatedAt: Long)

    @Query("UPDATE subtasks SET snoozed_until = :snoozedUntil, updated_at = :updatedAt WHERE id = :subtaskId")
    suspend fun setSnoozedUntil(subtaskId: String, snoozedUntil: Long?, updatedAt: Long)

    @Query("UPDATE subtasks SET deleted_at = :deletedAt, updated_at = :updatedAt WHERE id = :subtaskId")
    suspend fun setDeletedAt(subtaskId: String, deletedAt: Long?, updatedAt: Long)

    @Query("DELETE FROM subtasks WHERE id = :subtaskId")
    suspend fun permanentlyDeleteSubtask(subtaskId: String)

    @Query("DELETE FROM subtasks WHERE task_id = :taskId")
    suspend fun permanentlyDeleteSubtasksByTask(taskId: String)

    @Query("DELETE FROM subtasks WHERE task_id IN (SELECT id FROM tasks WHERE list_id = :listId)")
    suspend fun permanentlyDeleteSubtasksByList(listId: String)

    @Query("DELETE FROM subtasks")
    suspend fun deleteAllSubtasks()

    @Query(
        """
        SELECT s.* FROM subtasks s
        INNER JOIN tasks t ON s.task_id = t.id
        INNER JOIN case_lists cl ON t.list_id = cl.id
        WHERE s.deleted_at IS NULL AND t.deleted_at IS NULL AND cl.deleted_at IS NULL
          AND (:includeArchived = 1 OR cl.is_archived = 0)
          AND s.title LIKE '%' || :query || '%'
        ORDER BY s.is_completed ASC, s.updated_at DESC
        """
    )
    suspend fun searchSubtasks(query: String, includeArchived: Boolean): List<SubtaskEntity>
}
