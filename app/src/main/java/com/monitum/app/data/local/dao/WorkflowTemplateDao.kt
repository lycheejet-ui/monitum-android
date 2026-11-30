package com.monitum.app.data.local.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.monitum.app.data.local.entity.WorkflowTemplateEntity
import com.monitum.app.data.local.entity.WorkflowTemplateSubtaskEntity
import com.monitum.app.data.local.entity.WorkflowTemplateSummary
import com.monitum.app.data.local.entity.WorkflowTemplateTaskEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class WorkflowTemplateSummaryRow(
    @Embedded
    val template: WorkflowTemplateEntity,
    val taskCount: Int,
    val subtaskCount: Int
)

@Dao
interface WorkflowTemplateDao {

    @Query(
        """
        SELECT t.*,
               (SELECT COUNT(*) FROM workflow_template_tasks tt WHERE tt.template_id = t.id) AS taskCount,
               (SELECT COUNT(*) FROM workflow_template_subtasks ts
                INNER JOIN workflow_template_tasks tt2 ON ts.template_task_id = tt2.id
                WHERE tt2.template_id = t.id) AS subtaskCount
        FROM workflow_templates t
        WHERE (:includeArchived = 1 OR t.is_archived = 0)
        ORDER BY t.is_archived ASC, t.updated_at DESC, t.name ASC
        """
    )
    fun observeTemplateSummaryRows(includeArchived: Boolean): Flow<List<WorkflowTemplateSummaryRow>>

    fun observeTemplatesWithCounts(includeArchived: Boolean): Flow<List<WorkflowTemplateSummary>> =
        observeTemplateSummaryRows(includeArchived).map { rows ->
            rows.map { WorkflowTemplateSummary(it.template, it.taskCount, it.subtaskCount) }
        }

    @Query("SELECT * FROM workflow_templates WHERE id = :templateId")
    fun observeTemplateById(templateId: String): Flow<WorkflowTemplateEntity?>

    @Query("SELECT * FROM workflow_template_tasks WHERE template_id = :templateId ORDER BY sort_order ASC, created_at ASC")
    fun observeTasksForTemplate(templateId: String): Flow<List<WorkflowTemplateTaskEntity>>

    @Query(
        """
        SELECT ts.* FROM workflow_template_subtasks ts
        INNER JOIN workflow_template_tasks tt ON ts.template_task_id = tt.id
        WHERE tt.template_id = :templateId
        ORDER BY tt.sort_order ASC, ts.sort_order ASC, ts.created_at ASC
        """
    )
    fun observeSubtasksForTemplate(templateId: String): Flow<List<WorkflowTemplateSubtaskEntity>>

    @Query("SELECT * FROM workflow_templates ORDER BY created_at ASC")
    suspend fun getAllTemplatesSync(): List<WorkflowTemplateEntity>

    @Query("SELECT * FROM workflow_template_tasks ORDER BY template_id ASC, sort_order ASC, created_at ASC")
    suspend fun getAllTemplateTasksSync(): List<WorkflowTemplateTaskEntity>

    @Query("SELECT * FROM workflow_template_subtasks ORDER BY template_task_id ASC, sort_order ASC, created_at ASC")
    suspend fun getAllTemplateSubtasksSync(): List<WorkflowTemplateSubtaskEntity>

    @Query("SELECT * FROM workflow_templates WHERE id = :templateId")
    suspend fun getTemplateByIdSync(templateId: String): WorkflowTemplateEntity?

    @Query("SELECT * FROM workflow_templates WHERE name = :name LIMIT 1")
    suspend fun getTemplateByNameSync(name: String): WorkflowTemplateEntity?

    @Query("SELECT * FROM workflow_template_tasks WHERE id = :taskId")
    suspend fun getTemplateTaskByIdSync(taskId: String): WorkflowTemplateTaskEntity?

    @Query("SELECT * FROM workflow_template_tasks WHERE template_id = :templateId ORDER BY sort_order ASC, created_at ASC")
    suspend fun getTasksForTemplateSync(templateId: String): List<WorkflowTemplateTaskEntity>

    @Query("SELECT * FROM workflow_template_subtasks WHERE template_task_id = :templateTaskId ORDER BY sort_order ASC, created_at ASC")
    suspend fun getSubtasksForTaskSync(templateTaskId: String): List<WorkflowTemplateSubtaskEntity>

    @Query("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM workflow_template_tasks WHERE template_id = :templateId")
    suspend fun getNextTaskSortOrder(templateId: String): Int

    @Query("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM workflow_template_subtasks WHERE template_task_id = :templateTaskId")
    suspend fun getNextSubtaskSortOrder(templateTaskId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTemplate(template: WorkflowTemplateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplates(templates: List<WorkflowTemplateEntity>)

    @Update
    suspend fun updateTemplate(template: WorkflowTemplateEntity)

    @Query("UPDATE workflow_templates SET is_archived = :archived, archived_at = :archivedAt, updated_at = :updatedAt WHERE id = :templateId")
    suspend fun setArchived(templateId: String, archived: Boolean, archivedAt: Long?, updatedAt: Long)

    @Query("UPDATE workflow_templates SET version = version + 1, updated_at = :updatedAt WHERE id = :templateId")
    suspend fun bumpVersionAndTimestamp(templateId: String, updatedAt: Long)

    @Query("UPDATE workflow_templates SET usage_count = usage_count + 1 WHERE id = :templateId")
    suspend fun incrementUsageCount(templateId: String)

    @Query("DELETE FROM workflow_templates WHERE id = :templateId")
    suspend fun deleteTemplateById(templateId: String)

    @Query("DELETE FROM workflow_templates")
    suspend fun deleteAllTemplates()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTemplateTask(task: WorkflowTemplateTaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplateTasks(tasks: List<WorkflowTemplateTaskEntity>)

    @Update
    suspend fun updateTemplateTask(task: WorkflowTemplateTaskEntity)

    @Query("UPDATE workflow_template_tasks SET sort_order = :sortOrder, updated_at = :updatedAt WHERE id = :taskId")
    suspend fun updateTaskSortOrder(taskId: String, sortOrder: Int, updatedAt: Long)

    @Query("DELETE FROM workflow_template_tasks WHERE id = :taskId")
    suspend fun deleteTemplateTaskById(taskId: String)

    @Query("DELETE FROM workflow_template_tasks")
    suspend fun deleteAllTemplateTasks()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTemplateSubtask(subtask: WorkflowTemplateSubtaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplateSubtasks(subtasks: List<WorkflowTemplateSubtaskEntity>)

    @Update
    suspend fun updateTemplateSubtask(subtask: WorkflowTemplateSubtaskEntity)

    @Query("DELETE FROM workflow_template_subtasks WHERE template_task_id = :templateTaskId")
    suspend fun deleteSubtasksForTask(templateTaskId: String)

    @Query("DELETE FROM workflow_template_subtasks")
    suspend fun deleteAllTemplateSubtasks()
}
