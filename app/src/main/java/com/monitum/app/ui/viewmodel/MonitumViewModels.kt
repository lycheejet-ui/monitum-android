package com.monitum.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.monitum.app.data.local.dao.BackupSyncDao
import com.monitum.app.data.local.entity.BackupSyncStateEntity
import com.monitum.app.data.local.entity.CaseListEntity
import com.monitum.app.data.local.entity.GroupEntity
import com.monitum.app.data.local.entity.GroupWithStats
import com.monitum.app.data.local.entity.ListWithStats
import com.monitum.app.data.local.entity.SubtaskEntity
import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.data.local.entity.TaskWithProgress
import com.monitum.app.data.local.entity.TemplateSubtaskDraft
import com.monitum.app.data.local.entity.TrashEntry
import com.monitum.app.data.local.entity.TrashItemType
import com.monitum.app.data.local.entity.WorkflowTemplateDetail
import com.monitum.app.data.local.entity.WorkflowTemplateEntity
import com.monitum.app.data.local.entity.WorkflowTemplateSummary
import com.monitum.app.data.preferences.AppLanguage
import com.monitum.app.data.preferences.AppLockTimeout
import com.monitum.app.data.preferences.ColorThemePalette
import com.monitum.app.data.preferences.TerminologyMode
import com.monitum.app.data.preferences.ThemeMode
import com.monitum.app.data.preferences.UserPreferences
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.data.repository.DeleteGroupResult
import com.monitum.app.data.repository.MonitumRepository
import com.monitum.app.data.repository.StarterTemplate
import com.monitum.app.di.AppContainer
import com.monitum.app.domain.WorkflowBatchParser
import com.monitum.app.reminder.RecurrenceRule
import com.monitum.app.ui.components.GlobalQuickAddData
import com.monitum.app.ui.screens.BackupViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UiEvent {
    data class ShowUndoSnackbar(
        val message: String,
        val onUndo: suspend () -> Unit
    ) : UiEvent

    data class ShowMessage(val message: String) : UiEvent
    data class RequireGroupMigration(
        val groupId: String,
        val groupName: String,
        val listCount: Int
    ) : UiEvent
}

class MainViewModel(
    private val repository: MonitumRepository,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {
    val userPreferences: StateFlow<UserPreferences?> = preferencesRepository.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun completeOnboarding(template: StarterTemplate, includeSampleCase: Boolean) {
        viewModelScope.launch {
            repository.seedStarterTemplate(template, includeSampleCase)
            if (template == StarterTemplate.LEGAL_WORKFLOW) {
                preferencesRepository.setTerminologyMode(TerminologyMode.LEGAL)
            }
            preferencesRepository.setOnboardingCompleted(true)
        }
    }
}

class WorkspaceViewModel(
    private val repository: MonitumRepository,
    backupSyncDao: BackupSyncDao? = null,
    preferencesRepository: UserPreferencesRepository? = null
) : ViewModel() {
    private val _events = MutableSharedFlow<UiEvent>()
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    val groupsWithStats: StateFlow<List<GroupWithStats>> = repository.observeGroupsWithStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allActiveLists: StateFlow<List<ListWithStats>> =
        repository.observeAllActiveLists()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activeListsByGroup: StateFlow<Map<String, List<ListWithStats>>> =
        allActiveLists
            .combine(MutableStateFlow(Unit)) { lists, _ -> lists.groupBy { it.list.groupId } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val workflowTemplates: StateFlow<List<WorkflowTemplateSummary>> =
        repository.observeWorkflowTemplates(includeArchived = false)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun observeTemplateDetail(templateId: String): Flow<WorkflowTemplateDetail?> =
        repository.observeWorkflowTemplateDetail(templateId)

    val backupSyncState: StateFlow<BackupSyncStateEntity?> =
        (backupSyncDao?.observeSyncState() ?: flowOf(null))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val userPreferences: StateFlow<UserPreferences> =
        (preferencesRepository?.preferences ?: flowOf(UserPreferences()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    fun createGroup(name: String, colorHex: Long, iconKey: String) {
        viewModelScope.launch {
            repository.createGroup(name, colorHex, iconKey)
        }
    }

    fun updateGroup(groupId: String, name: String, colorHex: Long, iconKey: String) {
        viewModelScope.launch {
            repository.updateGroup(groupId, name, colorHex, iconKey)
        }
    }

    fun toggleExpanded(groupId: String, currentExpanded: Boolean) {
        viewModelScope.launch {
            repository.setGroupExpanded(groupId, !currentExpanded)
        }
    }

    fun reorderGroups(orderedIds: List<String>) {
        viewModelScope.launch {
            repository.reorderGroups(orderedIds)
        }
    }

    fun createListInGroup(
        groupId: String,
        title: String,
        description: String,
        notes: String,
        colorHex: Long?,
        iconKey: String,
        onCreated: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val created = repository.createList(groupId, title, description, notes, colorHex, iconKey)
            onCreated(created.id)
        }
    }

    fun createCaseFromTemplate(
        templateId: String,
        targetGroupId: String,
        caseTitle: String,
        caseDescription: String,
        notes: String,
        colorHex: Long?,
        iconKey: String,
        onCreated: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = repository.applyWorkflowTemplateToNewCase(
                templateId = templateId,
                targetGroupId = targetGroupId,
                caseTitle = caseTitle,
                caseDescription = caseDescription,
                notes = notes,
                colorHex = colorHex,
                iconKey = iconKey
            )
            _events.emit(UiEvent.ShowMessage("已根据模板生成「${result.list.title}」（${result.generatedTaskCount} 项任务）"))
            onCreated(result.list.id)
        }
    }

    fun duplicateCaseList(
        sourceListId: String,
        newTitle: String,
        targetGroupId: String,
        onCreated: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = repository.duplicateCaseList(sourceListId, newTitle, targetGroupId)
            _events.emit(UiEvent.ShowMessage("已复制生成「${result.list.title}」（${result.generatedTaskCount} 项任务）"))
            onCreated(result.list.id)
        }
    }

    fun deleteGroup(group: GroupEntity) {
        viewModelScope.launch {
            when (val result = repository.deleteGroupSafely(group.id)) {
                DeleteGroupResult.Deleted -> _events.emit(UiEvent.ShowMessage("已删除「${group.name}」"))
                is DeleteGroupResult.RequiresListMigration -> {
                    _events.emit(
                        UiEvent.RequireGroupMigration(
                            groupId = group.id,
                            groupName = group.name,
                            listCount = result.listCount
                        )
                    )
                }
                DeleteGroupResult.ProtectedSystemGroup -> {
                    _events.emit(UiEvent.ShowMessage("系统内置「收集箱」受保护，不可删除"))
                }
                DeleteGroupResult.NotFound -> Unit
            }
        }
    }

    fun migrateAndDeleteGroup(sourceGroupId: String, targetGroupId: String) {
        viewModelScope.launch {
            if (repository.migrateListsAndDeleteGroup(sourceGroupId, targetGroupId)) {
                _events.emit(UiEvent.ShowMessage("已迁移并删除原分组"))
            } else {
                _events.emit(UiEvent.ShowMessage("无法迁移至当前选定目标"))
            }
        }
    }
}

class GroupViewModel(
    private val groupId: String,
    private val repository: MonitumRepository
) : ViewModel() {
    private val _events = MutableSharedFlow<UiEvent>()
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    val group: StateFlow<GroupEntity?> = repository.observeGroupById(groupId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val allGroups: StateFlow<List<GroupEntity>> = repository.observeAllGroups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val lists: StateFlow<List<ListWithStats>> =
        repository.observeListsByGroup(groupId, includeArchived = true)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allActiveLists: StateFlow<List<ListWithStats>> =
        repository.observeAllActiveLists()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val workflowTemplates: StateFlow<List<WorkflowTemplateSummary>> =
        repository.observeWorkflowTemplates(includeArchived = false)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun observeTemplateDetail(templateId: String): Flow<WorkflowTemplateDetail?> =
        repository.observeWorkflowTemplateDetail(templateId)

    fun createList(
        title: String,
        description: String,
        notes: String,
        colorHex: Long?,
        iconKey: String,
        onCreated: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val created = repository.createList(groupId, title, description, notes, colorHex, iconKey)
            onCreated(created.id)
        }
    }

    fun createCaseFromTemplate(
        templateId: String,
        targetGroupId: String,
        caseTitle: String,
        caseDescription: String,
        notes: String,
        colorHex: Long?,
        iconKey: String,
        onCreated: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = repository.applyWorkflowTemplateToNewCase(
                templateId = templateId,
                targetGroupId = targetGroupId,
                caseTitle = caseTitle,
                caseDescription = caseDescription,
                notes = notes,
                colorHex = colorHex,
                iconKey = iconKey
            )
            _events.emit(UiEvent.ShowMessage("已根据模板生成「${result.list.title}」（${result.generatedTaskCount} 项任务）"))
            onCreated(result.list.id)
        }
    }

    fun duplicateCaseList(
        sourceListId: String,
        newTitle: String,
        targetGroupId: String,
        onCreated: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = repository.duplicateCaseList(sourceListId, newTitle, targetGroupId)
            _events.emit(UiEvent.ShowMessage("已复制生成「${result.list.title}」（${result.generatedTaskCount} 项任务）"))
            onCreated(result.list.id)
        }
    }

    fun updateList(
        listId: String,
        title: String,
        description: String,
        notes: String,
        colorHex: Long?,
        iconKey: String
    ) {
        viewModelScope.launch {
            repository.updateList(listId, title, description, notes, colorHex, iconKey)
        }
    }

    fun moveListToGroup(listId: String, targetGroupId: String, targetGroupName: String) {
        viewModelScope.launch {
            if (repository.moveListToGroup(listId, targetGroupId)) {
                _events.emit(UiEvent.ShowMessage("已移至「$targetGroupName」"))
            }
        }
    }

    fun setListArchived(listId: String, archived: Boolean) {
        viewModelScope.launch {
            repository.setListArchived(listId, archived)
            _events.emit(
                UiEvent.ShowUndoSnackbar(
                    message = if (archived) "已归档" else "已恢复至活跃列表",
                    onUndo = { repository.setListArchived(listId, !archived) }
                )
            )
        }
    }

    fun softDeleteList(list: CaseListEntity) {
        viewModelScope.launch {
            repository.softDeleteList(list.id)
            _events.emit(
                UiEvent.ShowUndoSnackbar(
                    message = "已将「${list.title}」移入回收站",
                    onUndo = { repository.restoreList(list.id) }
                )
            )
        }
    }

    fun reorderActiveLists(orderedIds: List<String>) {
        viewModelScope.launch {
            repository.reorderListsInGroup(orderedIds)
        }
    }

    fun updateGroup(name: String, colorHex: Long, iconKey: String) {
        viewModelScope.launch {
            repository.updateGroup(groupId, name, colorHex, iconKey)
        }
    }
}

class ListViewModel(
    private val listId: String,
    private val repository: MonitumRepository
) : ViewModel() {
    private val _events = MutableSharedFlow<UiEvent>()
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    val listWithStats: StateFlow<ListWithStats?> = repository.observeListWithStats(listId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val tasks: StateFlow<List<TaskWithProgress>> = repository.observeTasksInList(listId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allGroups: StateFlow<List<GroupEntity>> = repository.observeAllGroups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun createTask(
        title: String,
        description: String,
        dueDate: String?,
        priority: TaskPriority,
        addToMyDay: Boolean
    ) {
        viewModelScope.launch {
            repository.createTask(
                listId = listId,
                title = title,
                description = description,
                dueDate = dueDate,
                priority = priority,
                addToMyDay = addToMyDay
            )
        }
    }

    fun setTaskCompleted(taskId: String, completed: Boolean) {
        viewModelScope.launch {
            repository.setTaskCompleted(taskId, completed)
        }
    }

    fun toggleTaskMyDay(taskId: String, currentlyInMyDay: Boolean) {
        viewModelScope.launch {
            repository.setTaskInMyDay(taskId, !currentlyInMyDay)
        }
    }

    fun softDeleteTask(taskId: String, title: String) {
        viewModelScope.launch {
            repository.softDeleteTask(taskId)
            _events.emit(
                UiEvent.ShowUndoSnackbar(
                    message = "已将「$title」移入回收站",
                    onUndo = { repository.restoreTask(taskId) }
                )
            )
        }
    }

    fun reorderTasks(orderedIds: List<String>) {
        viewModelScope.launch {
            repository.reorderTasksInList(orderedIds)
        }
    }

    fun updateList(
        title: String,
        description: String,
        notes: String,
        colorHex: Long?,
        iconKey: String
    ) {
        viewModelScope.launch {
            repository.updateList(listId, title, description, notes, colorHex, iconKey)
        }
    }

    fun moveListToGroup(targetGroupId: String, targetGroupName: String) {
        viewModelScope.launch {
            if (repository.moveListToGroup(listId, targetGroupId)) {
                _events.emit(UiEvent.ShowMessage("已完整迁移至「$targetGroupName」"))
            }
        }
    }

    fun setArchived(archived: Boolean) {
        viewModelScope.launch {
            repository.setListArchived(listId, archived)
            _events.emit(
                UiEvent.ShowUndoSnackbar(
                    message = if (archived) "已归档" else "已取消归档",
                    onUndo = { repository.setListArchived(listId, !archived) }
                )
            )
        }
    }

    fun softDeleteCurrentList(onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.softDeleteList(listId)
            onDeleted()
        }
    }

    fun saveCurrentCaseAsTemplate(
        templateName: String,
        description: String = "",
        onSaved: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val template = repository.saveCaseAsWorkflowTemplate(listId, templateName, description)
            _events.emit(UiEvent.ShowMessage("已保存为流程模板「${template.name}」"))
            onSaved(template.id)
        }
    }

    fun duplicateCurrentCase(
        newTitle: String,
        targetGroupId: String,
        onCreated: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = repository.duplicateCaseList(listId, newTitle, targetGroupId)
            _events.emit(UiEvent.ShowMessage("已复制生成「${result.list.title}」（${result.generatedTaskCount} 项任务）"))
            onCreated(result.list.id)
        }
    }
}

class TaskDetailViewModel(
    private val taskId: String,
    private val repository: MonitumRepository
) : ViewModel() {
    private val _events = MutableSharedFlow<UiEvent>()
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    val taskWithProgress: StateFlow<TaskWithProgress?> = repository.observeTaskWithProgress(taskId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val subtasks: StateFlow<List<SubtaskEntity>> = repository.observeSubtasksForTask(taskId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activeLists: StateFlow<List<ListWithStats>> = repository.observeAllActiveLists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun moveTaskToList(targetListId: String, targetLabel: String) {
        viewModelScope.launch {
            if (repository.moveTaskToList(taskId, targetListId)) {
                _events.emit(UiEvent.ShowMessage("已移至「$targetLabel」"))
            }
        }
    }

    fun setRecurrence(rule: RecurrenceRule) {
        viewModelScope.launch {
            val currentTask = taskWithProgress.value?.task
            val defaultAnchor = if (rule.isRepeating && currentTask?.reminderAt == null && currentTask?.dueDate == null) {
                val zone = java.time.ZoneId.systemDefault()
                val todayNine = java.time.LocalDate.now(zone).atTime(9, 0).atZone(zone)
                val target = if (todayNine.toInstant().toEpochMilli() > System.currentTimeMillis()) {
                    todayNine
                } else {
                    todayNine.plusDays(1)
                }
                target.toInstant().toEpochMilli()
            } else {
                null
            }
            repository.updateTask(
                taskId = taskId,
                reminderAt = defaultAnchor,
                recurrenceRule = rule
            )
        }
    }

    fun saveTitleAndDescription(title: String, description: String) {
        viewModelScope.launch {
            if (title.trim().isNotEmpty()) {
                repository.updateTask(taskId, title = title, description = description)
                _events.emit(UiEvent.ShowMessage("已保存"))
            }
        }
    }

    fun setPriority(priority: TaskPriority) {
        viewModelScope.launch {
            repository.updateTask(taskId, priority = priority)
        }
    }

    fun setDueDate(dueDate: String?) {
        viewModelScope.launch {
            repository.updateTask(
                taskId = taskId,
                dueDate = dueDate,
                clearDueDate = dueDate == null
            )
        }
    }

    fun setReminder(reminderAt: Long?) {
        viewModelScope.launch {
            repository.updateTask(
                taskId = taskId,
                reminderAt = reminderAt,
                clearReminder = reminderAt == null
            )
        }
    }

    fun setCompleted(completed: Boolean) {
        viewModelScope.launch {
            repository.setTaskCompleted(taskId, completed)
        }
    }

    fun setInMyDay(inMyDay: Boolean) {
        viewModelScope.launch {
            repository.setTaskInMyDay(taskId, inMyDay)
        }
    }

    fun addSubtask(title: String) {
        if (title.trim().isEmpty()) return
        viewModelScope.launch {
            repository.createSubtask(taskId, title)
        }
    }

    fun setSubtaskCompleted(subtaskId: String, completed: Boolean) {
        viewModelScope.launch {
            repository.setSubtaskCompleted(subtaskId, completed)
        }
    }

    fun updateSubtask(
        subtaskId: String,
        title: String,
        dueDate: String?,
        reminderAt: Long?,
        recurrenceRule: RecurrenceRule? = null
    ) {
        viewModelScope.launch {
            repository.updateSubtask(
                subtaskId = subtaskId,
                title = title,
                dueDate = dueDate,
                clearDueDate = dueDate == null,
                reminderAt = reminderAt,
                clearReminder = reminderAt == null,
                recurrenceRule = recurrenceRule
            )
        }
    }

    fun softDeleteSubtask(subtask: SubtaskEntity) {
        viewModelScope.launch {
            repository.softDeleteSubtask(subtask.id)
            _events.emit(
                UiEvent.ShowUndoSnackbar(
                    message = "已删除步骤「${subtask.title}」",
                    onUndo = { repository.restoreSubtask(subtask.id) }
                )
            )
        }
    }

    fun reorderSubtasks(orderedIds: List<String>) {
        viewModelScope.launch {
            repository.reorderSubtasks(orderedIds)
        }
    }

    fun softDeleteTask(onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.softDeleteTask(taskId)
            onDeleted()
        }
    }
}

class ArchiveViewModel(
    private val repository: MonitumRepository
) : ViewModel() {
    val archivedLists: StateFlow<List<ListWithStats>> = repository.observeArchivedLists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun unarchive(listId: String) {
        viewModelScope.launch {
            repository.setListArchived(listId, false)
        }
    }

    fun softDelete(listId: String) {
        viewModelScope.launch {
            repository.softDeleteList(listId)
        }
    }
}

class TrashViewModel(
    private val repository: MonitumRepository
) : ViewModel() {
    val entries: StateFlow<List<TrashEntry>> = repository.observeTrashEntries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun restore(entry: TrashEntry) {
        viewModelScope.launch {
            when (entry.type) {
                TrashItemType.LIST -> repository.restoreList(entry.id)
                TrashItemType.TASK -> repository.restoreTask(entry.id)
                TrashItemType.SUBTASK -> repository.restoreSubtask(entry.id)
            }
        }
    }

    fun deletePermanently(entry: TrashEntry) {
        viewModelScope.launch {
            when (entry.type) {
                TrashItemType.LIST -> repository.permanentlyDeleteListWithChildren(entry.id)
                TrashItemType.TASK -> repository.permanentlyDeleteTaskWithChildren(entry.id)
                TrashItemType.SUBTASK -> repository.permanentlyDeleteSubtask(entry.id)
            }
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            repository.emptyTrash()
        }
    }
}

class SettingsViewModel(
    private val preferencesRepository: UserPreferencesRepository,
    private val onReminderSettingsChanged: suspend () -> Unit,
    backupSyncDao: BackupSyncDao? = null
) : ViewModel() {
    val preferences: StateFlow<UserPreferences> = preferencesRepository.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    val backupSyncState: StateFlow<BackupSyncStateEntity?> =
        (backupSyncDao?.observeSyncState() ?: flowOf(null))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferencesRepository.setThemeMode(mode) }
    }

    fun setColorTheme(palette: ColorThemePalette) {
        viewModelScope.launch { preferencesRepository.setColorTheme(palette) }
    }

    fun applyColorTheme(palette: ColorThemePalette) {
        viewModelScope.launch { preferencesRepository.applyColorTheme(palette) }
    }

    fun setUseDynamicColor(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setUseDynamicColor(enabled) }
    }

    fun setTerminologyMode(mode: TerminologyMode) {
        viewModelScope.launch { preferencesRepository.setTerminologyMode(mode) }
    }

    fun setAppLanguage(language: AppLanguage) {
        viewModelScope.launch { preferencesRepository.setAppLanguage(language) }
    }

    fun setDueDateReminder(enabled: Boolean, hour: Int, minute: Int) {
        viewModelScope.launch {
            preferencesRepository.setDueDateReminder(enabled, hour, minute)
            onReminderSettingsChanged()
        }
    }

    fun setSnoozeMinutes(minutes: Int) {
        viewModelScope.launch { preferencesRepository.setSnoozeMinutes(minutes) }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAppLockEnabled(enabled) }
    }

    fun setAppLockOnColdStart(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAppLockOnColdStart(enabled) }
    }

    fun setAppLockTimeout(timeout: AppLockTimeout) {
        viewModelScope.launch { preferencesRepository.setAppLockTimeout(timeout) }
    }

    fun setAppLockFlagSecure(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAppLockFlagSecure(enabled) }
    }

    fun setAppLockHideNotificationDetails(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAppLockHideNotificationDetails(enabled) }
    }
}

class GlobalQuickAddViewModel(
    private val repository: MonitumRepository,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {
    val groups: StateFlow<List<GroupEntity>> = repository.observeAllGroups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activeLists: StateFlow<List<ListWithStats>> = repository.observeAllActiveLists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val lastDestination: StateFlow<Pair<String?, String?>> =
        preferencesRepository.preferences
            .combine(MutableStateFlow(Unit)) { prefs, _ ->
                prefs.lastQuickAddGroupId to prefs.lastQuickAddListId
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null to null)

    fun ensureInbox() {
        viewModelScope.launch { repository.ensureSystemInboxExists() }
    }

    fun createTask(data: GlobalQuickAddData) {
        viewModelScope.launch {
            repository.ensureSystemInboxExists()
            repository.createTask(
                listId = data.listId,
                title = data.title,
                description = data.description,
                dueDate = data.dueDate,
                reminderAt = data.reminderAt,
                priority = data.priority,
                addToMyDay = data.addToMyDay,
                recurrenceRule = data.recurrenceRule
            )
            preferencesRepository.setLastQuickAddDestination(data.groupId, data.listId)
        }
    }
}

class WorkflowTemplateListViewModel(
    private val repository: MonitumRepository
) : ViewModel() {
    private val _events = MutableSharedFlow<UiEvent>()
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    private val _includeArchived = MutableStateFlow(false)
    val includeArchived: StateFlow<Boolean> = _includeArchived.asStateFlow()

    val templates: StateFlow<List<WorkflowTemplateSummary>> =
        repository.observeWorkflowTemplates(includeArchived = true)
            .combine(_includeArchived) { items, showArchived ->
                if (showArchived) items else items.filter { !it.template.isArchived }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val groups: StateFlow<List<GroupEntity>> = repository.observeAllGroups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun observeTemplateDetail(templateId: String): Flow<WorkflowTemplateDetail?> =
        repository.observeWorkflowTemplateDetail(templateId)

    fun setIncludeArchived(include: Boolean) {
        _includeArchived.value = include
    }

    fun createTemplate(
        name: String,
        description: String,
        batchRawInput: String,
        stripPrefixes: Boolean,
        onCreated: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val parsed = WorkflowBatchParser.parseTasks(batchRawInput, stripPrefixes)
            val created = repository.createWorkflowTemplate(
                name = name,
                description = description,
                initialTaskTitles = parsed.items
            )
            _events.emit(UiEvent.ShowMessage("已创建模板「${created.name}」（${parsed.items.size} 项步骤）"))
            onCreated(created.id)
        }
    }

    fun duplicateTemplate(templateId: String) {
        viewModelScope.launch {
            val copy = repository.duplicateWorkflowTemplate(templateId)
            if (copy != null) {
                _events.emit(UiEvent.ShowMessage("已复制模板「${copy.name}」"))
            }
        }
    }

    fun setArchived(templateId: String, archived: Boolean) {
        viewModelScope.launch {
            repository.setWorkflowTemplateArchived(templateId, archived)
            _events.emit(UiEvent.ShowMessage(if (archived) "模板已归档" else "模板已恢复"))
        }
    }

    fun deleteTemplate(template: WorkflowTemplateEntity) {
        viewModelScope.launch {
            repository.deleteWorkflowTemplate(template.id)
            _events.emit(UiEvent.ShowMessage("已删除模板「${template.name}」"))
        }
    }

    fun applyTemplateToNewCase(
        templateId: String,
        targetGroupId: String,
        caseTitle: String,
        caseDescription: String,
        notes: String,
        colorHex: Long?,
        iconKey: String,
        onCreated: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = repository.applyWorkflowTemplateToNewCase(
                templateId = templateId,
                targetGroupId = targetGroupId,
                caseTitle = caseTitle,
                caseDescription = caseDescription,
                notes = notes,
                colorHex = colorHex,
                iconKey = iconKey
            )
            _events.emit(UiEvent.ShowMessage("已生成「${result.list.title}」（${result.generatedTaskCount} 项任务）"))
            onCreated(result.list.id)
        }
    }
}

class WorkflowTemplateDetailViewModel(
    private val templateId: String,
    private val repository: MonitumRepository
) : ViewModel() {
    private val _events = MutableSharedFlow<UiEvent>()
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    val detail: StateFlow<WorkflowTemplateDetail?> = repository.observeWorkflowTemplateDetail(templateId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val groups: StateFlow<List<GroupEntity>> = repository.observeAllGroups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun updateMeta(name: String, description: String) {
        viewModelScope.launch {
            repository.updateWorkflowTemplateMeta(templateId, name, description)
            _events.emit(UiEvent.ShowMessage("已更新模板信息"))
        }
    }

    fun addQuickTask(title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.addTemplateTasksBatch(templateId, listOf(trimmed))
        }
    }

    fun addBatchTasks(
        rawInput: String,
        stripPrefixes: Boolean,
        insertAfterTaskId: String? = null
    ) {
        val parsed = WorkflowBatchParser.parseTasks(rawInput, stripPrefixes)
        if (parsed.items.isEmpty()) return
        viewModelScope.launch {
            repository.addTemplateTasksBatch(
                templateId = templateId,
                titles = parsed.items,
                insertAfterTaskId = insertAfterTaskId
            )
            _events.emit(UiEvent.ShowMessage("已添加 ${parsed.items.size} 个步骤"))
        }
    }

    fun updateTaskAndSubtasks(
        taskId: String,
        title: String,
        description: String,
        instructions: String,
        priority: TaskPriority,
        defaultDueDateOffsetDays: Int?,
        subtaskDrafts: List<TemplateSubtaskDraft>
    ) {
        viewModelScope.launch {
            repository.updateTemplateTask(
                taskId = taskId,
                title = title,
                description = description,
                instructions = instructions,
                priority = priority,
                defaultDueDateOffsetDays = defaultDueDateOffsetDays,
                subtaskDrafts = subtaskDrafts
            )
            _events.emit(UiEvent.ShowMessage("已保存步骤详情"))
        }
    }

    fun deleteTask(taskId: String, title: String) {
        viewModelScope.launch {
            repository.deleteTemplateTask(taskId)
            _events.emit(UiEvent.ShowMessage("已删除步骤「$title」"))
        }
    }

    fun reorderTasks(orderedTaskIds: List<String>) {
        viewModelScope.launch {
            repository.reorderTemplateTasks(templateId, orderedTaskIds)
        }
    }

    fun setArchived(archived: Boolean) {
        viewModelScope.launch {
            repository.setWorkflowTemplateArchived(templateId, archived)
            _events.emit(UiEvent.ShowMessage(if (archived) "模板已归档" else "模板已恢复"))
        }
    }

    fun duplicateTemplate(onDuplicated: (String) -> Unit = {}) {
        viewModelScope.launch {
            val copy = repository.duplicateWorkflowTemplate(templateId)
            if (copy != null) {
                _events.emit(UiEvent.ShowMessage("已复制模板「${copy.name}」"))
                onDuplicated(copy.id)
            }
        }
    }

    fun deleteTemplate(onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.deleteWorkflowTemplate(templateId)
            onDeleted()
        }
    }

    fun applyTemplateToNewCase(
        targetGroupId: String,
        caseTitle: String,
        caseDescription: String,
        notes: String,
        colorHex: Long?,
        iconKey: String,
        onCreated: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = repository.applyWorkflowTemplateToNewCase(
                templateId = templateId,
                targetGroupId = targetGroupId,
                caseTitle = caseTitle,
                caseDescription = caseDescription,
                notes = notes,
                colorHex = colorHex,
                iconKey = iconKey
            )
            _events.emit(UiEvent.ShowMessage("已生成「${result.list.title}」（${result.generatedTaskCount} 项任务）"))
            onCreated(result.list.id)
        }
    }
}

class MonitumViewModelFactory(
    private val container: AppContainer,
    private val argId: String = ""
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
        MainViewModel::class.java -> MainViewModel(container.repository, container.userPreferencesRepository) as T
        WorkspaceViewModel::class.java -> WorkspaceViewModel(
            repository = container.repository,
            backupSyncDao = container.database.backupSyncDao(),
            preferencesRepository = container.userPreferencesRepository
        ) as T
        GroupViewModel::class.java -> GroupViewModel(argId, container.repository) as T
        ListViewModel::class.java -> ListViewModel(argId, container.repository) as T
        TaskDetailViewModel::class.java -> TaskDetailViewModel(argId, container.repository) as T
        ArchiveViewModel::class.java -> ArchiveViewModel(container.repository) as T
        TrashViewModel::class.java -> TrashViewModel(container.repository) as T
        SettingsViewModel::class.java -> SettingsViewModel(
            preferencesRepository = container.userPreferencesRepository,
            onReminderSettingsChanged = { container.reminderManager.reconcileAll() },
            backupSyncDao = container.database.backupSyncDao()
        ) as T
        MyDayViewModel::class.java -> MyDayViewModel(container.repository) as T
        SmartViewsViewModel::class.java -> SmartViewsViewModel(container.repository) as T
        SearchViewModel::class.java -> SearchViewModel(container.repository) as T
        BackupViewModel::class.java -> BackupViewModel(
            backupManager = container.backupManager,
            driveBackupManager = container.googleDriveBackupManager,
            driveAuthManager = container.googleDriveAuthManager,
            passwordStore = container.backupPasswordStore,
            preferencesRepository = container.userPreferencesRepository,
            scheduler = container.driveBackupScheduler,
            diagnosticsStore = container.driveDiagnosticsStore,
            cloudBackupCoordinator = container.cloudBackupCoordinator,
            appLockManager = container.appLockManager
        ) as T
        GlobalQuickAddViewModel::class.java -> GlobalQuickAddViewModel(
            container.repository,
            container.userPreferencesRepository
        ) as T
        WorkflowTemplateListViewModel::class.java -> WorkflowTemplateListViewModel(container.repository) as T
        WorkflowTemplateDetailViewModel::class.java -> WorkflowTemplateDetailViewModel(argId, container.repository) as T
        else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
