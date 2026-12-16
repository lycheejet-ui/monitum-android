package com.monitum.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.monitum.app.data.local.entity.TaskEntity
import com.monitum.app.data.local.entity.TaskWithProgress
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query(
        """
        SELECT
            t.*,
            cl.title AS list_title,
            cl.is_archived AS list_is_archived,
            g.id AS group_id,
            g.name AS group_name,
            g.color_hex AS group_color_hex,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL) AS subtask_total,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 1) AS subtask_completed,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL AND s.due_date < :todayIso) AS overdue_subtask_count,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL) AS planned_subtask_count
        FROM tasks t
        INNER JOIN case_lists cl ON t.list_id = cl.id
        INNER JOIN groups g ON cl.group_id = g.id
        WHERE t.list_id = :listId
          AND t.deleted_at IS NULL
          AND cl.deleted_at IS NULL
        ORDER BY t.is_completed ASC, t.sort_order ASC, t.created_at ASC
        """
    )
    fun observeTasksInList(listId: String, todayIso: String): Flow<List<TaskWithProgress>>

    @Query(
        """
        SELECT
            t.*,
            cl.title AS list_title,
            cl.is_archived AS list_is_archived,
            g.id AS group_id,
            g.name AS group_name,
            g.color_hex AS group_color_hex,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL) AS subtask_total,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 1) AS subtask_completed,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL AND s.due_date < :todayIso) AS overdue_subtask_count,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL) AS planned_subtask_count
        FROM tasks t
        INNER JOIN case_lists cl ON t.list_id = cl.id
        INNER JOIN groups g ON cl.group_id = g.id
        WHERE t.id = :taskId AND t.deleted_at IS NULL AND cl.deleted_at IS NULL
        """
    )
    fun observeTaskWithProgress(taskId: String, todayIso: String): Flow<TaskWithProgress?>

    @Query(
        """
        SELECT
            t.*,
            cl.title AS list_title,
            cl.is_archived AS list_is_archived,
            g.id AS group_id,
            g.name AS group_name,
            g.color_hex AS group_color_hex,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL) AS subtask_total,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 1) AS subtask_completed,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL AND s.due_date < :todayIso) AS overdue_subtask_count,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL) AS planned_subtask_count
        FROM tasks t
        INNER JOIN case_lists cl ON t.list_id = cl.id
        INNER JOIN groups g ON cl.group_id = g.id
        WHERE t.deleted_at IS NULL
          AND cl.deleted_at IS NULL AND cl.is_archived = 0
          AND t.my_day_date = :todayIso
        ORDER BY t.is_completed ASC, t.priority DESC, t.due_date ASC, t.sort_order ASC
        """
    )
    fun observeMyDayTasks(todayIso: String): Flow<List<TaskWithProgress>>

    @Query(
        """
        SELECT
            t.*,
            cl.title AS list_title,
            cl.is_archived AS list_is_archived,
            g.id AS group_id,
            g.name AS group_name,
            g.color_hex AS group_color_hex,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL) AS subtask_total,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 1) AS subtask_completed,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL AND s.due_date < :todayIso) AS overdue_subtask_count,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL) AS planned_subtask_count
        FROM tasks t
        INNER JOIN case_lists cl ON t.list_id = cl.id
        INNER JOIN groups g ON cl.group_id = g.id
        WHERE t.deleted_at IS NULL
          AND cl.deleted_at IS NULL AND cl.is_archived = 0
          AND t.is_completed = 0
          AND (t.my_day_date IS NULL OR t.my_day_date != :todayIso)
          AND (
              (t.due_date IS NOT NULL AND t.due_date <= :todayIso)
              OR EXISTS (
                  SELECT 1 FROM subtasks s
                  WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0
                    AND s.due_date IS NOT NULL AND s.due_date <= :todayIso
              )
          )
        ORDER BY t.due_date ASC, t.priority DESC
        """
    )
    fun observeMyDaySuggestions(todayIso: String): Flow<List<TaskWithProgress>>

    @Query(
        """
        SELECT
            t.*,
            cl.title AS list_title,
            cl.is_archived AS list_is_archived,
            g.id AS group_id,
            g.name AS group_name,
            g.color_hex AS group_color_hex,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL) AS subtask_total,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 1) AS subtask_completed,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL AND s.due_date < :todayIso) AS overdue_subtask_count,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL) AS planned_subtask_count
        FROM tasks t
        INNER JOIN case_lists cl ON t.list_id = cl.id
        INNER JOIN groups g ON cl.group_id = g.id
        WHERE t.deleted_at IS NULL
          AND cl.deleted_at IS NULL AND cl.is_archived = 0
          AND t.is_completed = 0
          AND (
              t.due_date IS NOT NULL
              OR EXISTS (
                  SELECT 1 FROM subtasks s
                  WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL
              )
          )
        ORDER BY COALESCE(t.due_date, '9999-12-31') ASC, t.priority DESC
        """
    )
    fun observePlannedTasks(todayIso: String): Flow<List<TaskWithProgress>>

    @Query(
        """
        SELECT
            t.*,
            cl.title AS list_title,
            cl.is_archived AS list_is_archived,
            g.id AS group_id,
            g.name AS group_name,
            g.color_hex AS group_color_hex,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL) AS subtask_total,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 1) AS subtask_completed,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL AND s.due_date < :todayIso) AS overdue_subtask_count,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL) AS planned_subtask_count
        FROM tasks t
        INNER JOIN case_lists cl ON t.list_id = cl.id
        INNER JOIN groups g ON cl.group_id = g.id
        WHERE t.deleted_at IS NULL
          AND cl.deleted_at IS NULL AND cl.is_archived = 0
          AND t.is_completed = 0
          AND t.priority >= 2
        ORDER BY t.priority DESC, COALESCE(t.due_date, '9999-12-31') ASC
        """
    )
    fun observeImportantTasks(todayIso: String): Flow<List<TaskWithProgress>>

    @Query(
        """
        SELECT
            t.*,
            cl.title AS list_title,
            cl.is_archived AS list_is_archived,
            g.id AS group_id,
            g.name AS group_name,
            g.color_hex AS group_color_hex,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL) AS subtask_total,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 1) AS subtask_completed,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL AND s.due_date < :todayIso) AS overdue_subtask_count,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL) AS planned_subtask_count
        FROM tasks t
        INNER JOIN case_lists cl ON t.list_id = cl.id
        INNER JOIN groups g ON cl.group_id = g.id
        WHERE t.deleted_at IS NULL
          AND cl.deleted_at IS NULL AND cl.is_archived = 0
          AND t.is_completed = 0
          AND (
              (t.due_date IS NOT NULL AND t.due_date < :todayIso)
              OR EXISTS (
                  SELECT 1 FROM subtasks s
                  WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0
                    AND s.due_date IS NOT NULL AND s.due_date < :todayIso
              )
          )
        ORDER BY COALESCE(t.due_date, '9999-12-31') ASC, t.priority DESC
        """
    )
    fun observeOverdueTasks(todayIso: String): Flow<List<TaskWithProgress>>

    @Query(
        """
        SELECT
            t.*,
            cl.title AS list_title,
            cl.is_archived AS list_is_archived,
            g.id AS group_id,
            g.name AS group_name,
            g.color_hex AS group_color_hex,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL) AS subtask_total,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 1) AS subtask_completed,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL AND s.due_date < :todayIso) AS overdue_subtask_count,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL) AS planned_subtask_count
        FROM tasks t
        INNER JOIN case_lists cl ON t.list_id = cl.id
        INNER JOIN groups g ON cl.group_id = g.id
        WHERE t.deleted_at IS NULL
          AND cl.deleted_at IS NULL
          AND (:includeArchived = 1 OR cl.is_archived = 0)
          AND t.is_completed = 1
        ORDER BY COALESCE(t.completed_at, t.updated_at) DESC
        """
    )
    fun observeCompletedTasks(includeArchived: Boolean, todayIso: String): Flow<List<TaskWithProgress>>

    @Query(
        """
        SELECT
            t.*,
            cl.title AS list_title,
            cl.is_archived AS list_is_archived,
            g.id AS group_id,
            g.name AS group_name,
            g.color_hex AS group_color_hex,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL) AS subtask_total,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 1) AS subtask_completed,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL AND s.due_date < :todayIso) AS overdue_subtask_count,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL) AS planned_subtask_count
        FROM tasks t
        INNER JOIN case_lists cl ON t.list_id = cl.id
        INNER JOIN groups g ON cl.group_id = g.id
        WHERE t.deleted_at IS NULL
          AND cl.deleted_at IS NULL AND cl.is_archived = 0
          AND t.is_completed = 0
        ORDER BY g.sort_order ASC, cl.sort_order ASC, t.sort_order ASC
        """
    )
    fun observeAllActiveTasks(todayIso: String): Flow<List<TaskWithProgress>>

    @Query("SELECT * FROM tasks WHERE id = :taskId")
    suspend fun getTaskById(taskId: String): TaskEntity?

    @Query("SELECT * FROM tasks WHERE recurrence_series_id = :seriesId AND recurrence_occurrence_index = :occurrenceIndex LIMIT 1")
    suspend fun getTaskOccurrence(seriesId: String, occurrenceIndex: Int): TaskEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM tasks WHERE recurrence_series_id = :seriesId AND recurrence_occurrence_index > :afterIndex)")
    suspend fun hasTaskOccurrenceAfter(seriesId: String, afterIndex: Int): Boolean

    @Query("SELECT * FROM tasks WHERE list_id = :listId ORDER BY sort_order ASC")
    suspend fun getTasksInListSync(listId: String): List<TaskEntity>

    @Query("SELECT * FROM tasks ORDER BY sort_order ASC, created_at ASC")
    suspend fun getAllTasksSync(): List<TaskEntity>

    @Query(
        """
        SELECT t.* FROM tasks t
        INNER JOIN case_lists cl ON t.list_id = cl.id
        WHERE t.deleted_at IS NULL
          AND cl.deleted_at IS NULL AND cl.is_archived = 0
          AND t.is_completed = 0
          AND (t.reminder_at IS NOT NULL OR t.snoozed_until IS NOT NULL OR t.due_date IS NOT NULL OR t.recurrence_type != 'NONE')
        """
    )
    suspend fun getActiveTasksWithPotentialReminders(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE deleted_at IS NOT NULL ORDER BY deleted_at DESC")
    fun observeSoftDeletedTasks(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE deleted_at IS NOT NULL AND deleted_at < :cutoffMillis")
    suspend fun getExpiredDeletedTasks(cutoffMillis: Long): List<TaskEntity>

    @Query("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM tasks WHERE list_id = :listId")
    suspend fun getNextSortOrder(listId: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTask(task: TaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTasks(tasks: List<TaskEntity>)

    @Update
    suspend fun updateTask(task: TaskEntity)

    @Query("UPDATE tasks SET sort_order = :sortOrder, updated_at = :updatedAt WHERE id = :taskId")
    suspend fun updateSortOrder(taskId: String, sortOrder: Int, updatedAt: Long)

    @Query("UPDATE tasks SET list_id = :targetListId, sort_order = :newSortOrder, updated_at = :updatedAt WHERE id = :taskId")
    suspend fun moveTaskToList(taskId: String, targetListId: String, newSortOrder: Int, updatedAt: Long)

    @Query("UPDATE tasks SET recurrence_occurrence_count = recurrence_occurrence_count + 1, updated_at = :updatedAt WHERE id = :taskId")
    suspend fun incrementRecurrenceOccurrenceCount(taskId: String, updatedAt: Long)

    @Query(
        """
        UPDATE tasks
        SET is_completed = :completed, completed_at = :completedAt, updated_at = :updatedAt
        WHERE id = :taskId
        """
    )
    suspend fun setCompleted(taskId: String, completed: Boolean, completedAt: Long?, updatedAt: Long)

    @Query("UPDATE tasks SET my_day_date = :myDayDate, updated_at = :updatedAt WHERE id = :taskId")
    suspend fun setMyDayDate(taskId: String, myDayDate: String?, updatedAt: Long)

    @Query("UPDATE tasks SET snoozed_until = :snoozedUntil, updated_at = :updatedAt WHERE id = :taskId")
    suspend fun setSnoozedUntil(taskId: String, snoozedUntil: Long?, updatedAt: Long)

    @Query("UPDATE tasks SET deleted_at = :deletedAt, updated_at = :updatedAt WHERE id = :taskId")
    suspend fun setDeletedAt(taskId: String, deletedAt: Long?, updatedAt: Long)

    @Query("DELETE FROM tasks WHERE id = :taskId")
    suspend fun permanentlyDeleteTask(taskId: String)

    @Query("DELETE FROM tasks WHERE list_id = :listId")
    suspend fun permanentlyDeleteTasksByList(listId: String)

    @Query("DELETE FROM tasks")
    suspend fun deleteAllTasks()

    @Query(
        """
        SELECT
            t.*,
            cl.title AS list_title,
            cl.is_archived AS list_is_archived,
            g.id AS group_id,
            g.name AS group_name,
            g.color_hex AS group_color_hex,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL) AS subtask_total,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 1) AS subtask_completed,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL AND s.due_date < :todayIso) AS overdue_subtask_count,
            (SELECT COUNT(*) FROM subtasks s WHERE s.task_id = t.id AND s.deleted_at IS NULL AND s.is_completed = 0 AND s.due_date IS NOT NULL) AS planned_subtask_count
        FROM tasks t
        INNER JOIN case_lists cl ON t.list_id = cl.id
        INNER JOIN groups g ON cl.group_id = g.id
        WHERE t.deleted_at IS NULL
          AND cl.deleted_at IS NULL
          AND (:includeArchived = 1 OR cl.is_archived = 0)
          AND (t.title LIKE '%' || :query || '%' OR t.description LIKE '%' || :query || '%')
        ORDER BY t.is_completed ASC, t.updated_at DESC
        """
    )
    suspend fun searchTasks(
        query: String,
        includeArchived: Boolean,
        todayIso: String
    ): List<TaskWithProgress>
}
