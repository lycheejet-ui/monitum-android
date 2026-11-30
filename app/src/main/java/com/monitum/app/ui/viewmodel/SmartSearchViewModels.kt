package com.monitum.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.monitum.app.data.local.entity.GroupEntity
import com.monitum.app.data.local.entity.ListWithStats
import com.monitum.app.data.local.entity.SearchHit
import com.monitum.app.data.local.entity.SearchHitType
import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.data.local.entity.TaskWithProgress
import com.monitum.app.data.repository.MonitumRepository
import com.monitum.app.util.DateTimeUtils
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MyDayViewModel(
    private val repository: MonitumRepository
) : ViewModel() {
    val myDayTasks: StateFlow<List<TaskWithProgress>> = repository.observeMyDayTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val suggestions: StateFlow<List<TaskWithProgress>> = repository.observeMyDaySuggestions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activeLists: StateFlow<List<ListWithStats>> = repository.observeAllActiveLists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addToMyDay(taskId: String) {
        viewModelScope.launch { repository.setTaskInMyDay(taskId, true) }
    }

    fun removeFromMyDay(taskId: String) {
        viewModelScope.launch { repository.setTaskInMyDay(taskId, false) }
    }

    fun setTaskCompleted(taskId: String, completed: Boolean) {
        viewModelScope.launch { repository.setTaskCompleted(taskId, completed) }
    }

    fun createMyDayTask(
        listId: String,
        title: String,
        description: String,
        dueDate: String?,
        priority: TaskPriority
    ) {
        viewModelScope.launch {
            repository.createTask(
                listId = listId,
                title = title,
                description = description,
                dueDate = dueDate,
                priority = priority,
                addToMyDay = true
            )
        }
    }
}

enum class SmartViewKind(val label: String) {
    PLANNED("计划内"),
    IMPORTANT("重要"),
    OVERDUE("逾期"),
    COMPLETED("已完成"),
    ALL_TASKS("所有任务")
}

enum class AllTasksSortMode(val label: String) {
    BY_GROUP("按分组"),
    BY_DUE_DATE("按截止日期"),
    BY_PRIORITY("按优先级")
}

class SmartViewsViewModel(
    private val repository: MonitumRepository
) : ViewModel() {
    private val _selectedKind = MutableStateFlow(SmartViewKind.PLANNED)
    val selectedKind: StateFlow<SmartViewKind> = _selectedKind.asStateFlow()

    private val _includeArchivedCompleted = MutableStateFlow(false)
    val includeArchivedCompleted: StateFlow<Boolean> = _includeArchivedCompleted.asStateFlow()

    private val _allTasksSortMode = MutableStateFlow(AllTasksSortMode.BY_GROUP)
    val allTasksSortMode: StateFlow<AllTasksSortMode> = _allTasksSortMode.asStateFlow()

    val planned: StateFlow<List<TaskWithProgress>> = repository.observePlannedTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val important: StateFlow<List<TaskWithProgress>> = repository.observeImportantTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val overdue: StateFlow<List<TaskWithProgress>> = repository.observeOverdueTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val completed: StateFlow<List<TaskWithProgress>> = _includeArchivedCompleted
        .flatMapLatest { includeArchived -> repository.observeCompletedTasks(includeArchived) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allTasks: StateFlow<List<TaskWithProgress>> = repository.observeAllActiveTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun selectView(kind: SmartViewKind) {
        _selectedKind.value = kind
    }

    fun setIncludeArchivedCompleted(include: Boolean) {
        _includeArchivedCompleted.value = include
    }

    fun setAllTasksSortMode(mode: AllTasksSortMode) {
        _allTasksSortMode.value = mode
    }

    fun setTaskCompleted(taskId: String, completed: Boolean) {
        viewModelScope.launch { repository.setTaskCompleted(taskId, completed) }
    }

    fun toggleMyDay(taskId: String, currentlyInMyDay: Boolean) {
        viewModelScope.launch { repository.setTaskInMyDay(taskId, !currentlyInMyDay) }
    }
}

enum class SearchDueDateFilter(val label: String) {
    ALL("全部日期"),
    TODAY("今天"),
    THIS_WEEK("本周"),
    OVERDUE("已逾期"),
    NO_DATE("无日期")
}

enum class SearchCompletionFilter(val label: String) {
    ALL("全部状态"),
    ACTIVE("未完成"),
    COMPLETED("已完成")
}

data class SearchFilterState(
    val query: String = "",
    val selectedGroupId: String? = null,
    val selectedPriority: TaskPriority? = null,
    val dueDateFilter: SearchDueDateFilter = SearchDueDateFilter.ALL,
    val completionFilter: SearchCompletionFilter = SearchCompletionFilter.ALL,
    val includeArchived: Boolean = true
) {
    val hasActiveFilter: Boolean
        get() = selectedGroupId != null ||
            selectedPriority != null ||
            dueDateFilter != SearchDueDateFilter.ALL ||
            completionFilter != SearchCompletionFilter.ALL
}

class SearchViewModel(
    private val repository: MonitumRepository
) : ViewModel() {
    private val _filterState = MutableStateFlow(SearchFilterState())
    val filterState: StateFlow<SearchFilterState> = _filterState.asStateFlow()

    val groups: StateFlow<List<GroupEntity>> = repository.observeAllGroups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _results = MutableStateFlow<List<SearchHit>>(emptyList())
    val results: StateFlow<List<SearchHit>> = _results.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                _filterState,
                repository.observeAllActiveTasks(),
                repository.observeCompletedTasks(includeArchived = true)
            ) { filters, activeTasks, completedTasks ->
                val today = DateTimeUtils.todayIsoDate()
                val weekEnd = DateTimeUtils.plusDaysIsoDate(7)

                val rawHits = if (filters.query.isNotBlank()) {
                    repository.searchGlobal(filters.query, filters.includeArchived)
                } else if (filters.hasActiveFilter) {
                    (activeTasks + completedTasks)
                        .filter { filters.includeArchived || !it.listIsArchived }
                        .map { t ->
                            SearchHit(
                                id = t.task.id,
                                type = SearchHitType.TASK,
                                title = t.task.title,
                                subtitle = t.task.description.take(60),
                                hierarchyPath = "${t.groupName} › ${t.listTitle}",
                                groupId = t.groupId,
                                listId = t.task.listId,
                                taskId = t.task.id,
                                priority = t.task.priority,
                                dueDate = t.task.dueDate,
                                isCompleted = t.task.isCompleted,
                                isArchived = t.listIsArchived
                            )
                        }
                } else {
                    emptyList()
                }

                rawHits.filter { hit ->
                    val groupMatch = filters.selectedGroupId == null || hit.groupId == filters.selectedGroupId
                    val priorityMatch = filters.selectedPriority == null ||
                        ((hit.type == SearchHitType.TASK || hit.type == SearchHitType.SUBTASK) &&
                            hit.priority == filters.selectedPriority.level)
                    val completionMatch = when (filters.completionFilter) {
                        SearchCompletionFilter.ALL -> true
                        SearchCompletionFilter.ACTIVE ->
                            (hit.type == SearchHitType.TASK || hit.type == SearchHitType.SUBTASK) && !hit.isCompleted
                        SearchCompletionFilter.COMPLETED ->
                            (hit.type == SearchHitType.TASK || hit.type == SearchHitType.SUBTASK) && hit.isCompleted
                    }
                    val dueMatch = when (filters.dueDateFilter) {
                        SearchDueDateFilter.ALL -> true
                        SearchDueDateFilter.TODAY -> hit.dueDate == today
                        SearchDueDateFilter.THIS_WEEK ->
                            hit.dueDate != null && hit.dueDate >= today && hit.dueDate <= weekEnd
                        SearchDueDateFilter.OVERDUE ->
                            !hit.isCompleted && DateTimeUtils.isOverdueDate(hit.dueDate, today)
                        SearchDueDateFilter.NO_DATE ->
                            (hit.type == SearchHitType.TASK || hit.type == SearchHitType.SUBTASK) && hit.dueDate == null
                    }
                    groupMatch && priorityMatch && completionMatch && dueMatch
                }
            }.collect { filtered ->
                _results.value = filtered
            }
        }
    }

    fun updateQuery(query: String) {
        _filterState.update { it.copy(query = query) }
    }

    fun selectGroup(groupId: String?) {
        _filterState.update { it.copy(selectedGroupId = groupId) }
    }

    fun selectPriority(priority: TaskPriority?) {
        _filterState.update { it.copy(selectedPriority = priority) }
    }

    fun selectDueDateFilter(filter: SearchDueDateFilter) {
        _filterState.update { it.copy(dueDateFilter = filter) }
    }

    fun selectCompletionFilter(filter: SearchCompletionFilter) {
        _filterState.update { it.copy(completionFilter = filter) }
    }

    fun setIncludeArchived(include: Boolean) {
        _filterState.update { it.copy(includeArchived = include) }
    }

    fun clearFilters() {
        _filterState.update { SearchFilterState(query = it.query) }
    }
}
