package com.monitum.app.data.repository

enum class StarterTemplate {
    LEGAL_WORKFLOW,
    GENERAL_PROJECT,
    BLANK
}

sealed interface DeleteGroupResult {
    data object Deleted : DeleteGroupResult
    data class RequiresListMigration(val listCount: Int) : DeleteGroupResult
    data object ProtectedSystemGroup : DeleteGroupResult
    data object NotFound : DeleteGroupResult
}

interface ReminderSyncHook {
    suspend fun onTaskChanged(taskId: String) {}
    suspend fun onTaskScheduleEdited(taskId: String) { onTaskChanged(taskId) }
    suspend fun onSubtaskChanged(subtaskId: String) {}
    suspend fun onSubtaskScheduleEdited(subtaskId: String) { onSubtaskChanged(subtaskId) }
    suspend fun onListChanged(listId: String) {}
    suspend fun onReconcileAll() {}
}

object NoOpReminderSyncHook : ReminderSyncHook

interface BackupMutationTrigger {
    fun onDataMutated(revision: Long, reason: String)
}

object NoOpBackupMutationTrigger : BackupMutationTrigger {
    override fun onDataMutated(revision: Long, reason: String) {}
}
