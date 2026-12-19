package com.monitum.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.monitum.app.data.local.entity.SearchHitType
import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.ui.components.PriorityBadge
import com.monitum.app.ui.components.displayLabel
import com.monitum.app.ui.theme.LocalTerminology
import com.monitum.app.ui.viewmodel.SearchCompletionFilter
import com.monitum.app.ui.viewmodel.SearchDueDateFilter
import com.monitum.app.ui.viewmodel.SearchViewModel
import com.monitum.app.util.DateTimeUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onQuickAddTask: () -> Unit,
    onOpenGroup: (String) -> Unit,
    onOpenList: (String) -> Unit,
    onOpenTask: (String) -> Unit,
    onOpenSubtask: (taskId: String, subtaskId: String) -> Unit = { taskId, _ -> onOpenTask(taskId) }
) {
    val terminology = LocalTerminology.current
    val filters by viewModel.filterState.collectAsState()
    val groups by viewModel.groups.collectAsState()
    val results by viewModel.results.collectAsState()

    var groupMenuOpen by remember { mutableStateOf(false) }
    var priorityMenuOpen by remember { mutableStateOf(false) }
    var dueMenuOpen by remember { mutableStateOf(false) }
    var statusMenuOpen by remember { mutableStateOf(false) }

    val selectedGroupName = groups.firstOrNull { it.id == filters.selectedGroupId }?.name

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("全局搜索与筛选") },
                actions = {
                    if (filters.hasActiveFilter) {
                        TextButton(onClick = { viewModel.clearFilters() }) {
                            Text("重置筛选")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onQuickAddTask) {
                Icon(Icons.Outlined.Add, contentDescription = "快速新建${terminology.task}")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            OutlinedTextField(
                value = filters.query,
                onValueChange = { viewModel.updateQuery(it) },
                placeholder = { Text("搜索${terminology.group}、${terminology.list}、${terminology.task}、${terminology.subtask}或备注…") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (filters.query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.updateQuery("") }) {
                            Icon(Icons.Outlined.Clear, contentDescription = "清空")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box {
                    FilterChip(
                        selected = filters.selectedGroupId != null,
                        onClick = { groupMenuOpen = true },
                        label = { Text(selectedGroupName ?: "全部${terminology.group}") }
                    )
                    DropdownMenu(expanded = groupMenuOpen, onDismissRequest = { groupMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("全部${terminology.group}") },
                            onClick = {
                                viewModel.selectGroup(null)
                                groupMenuOpen = false
                            }
                        )
                        groups.forEach { g ->
                            DropdownMenuItem(
                                text = { Text(g.name) },
                                onClick = {
                                    viewModel.selectGroup(g.id)
                                    groupMenuOpen = false
                                }
                            )
                        }
                    }
                }

                Box {
                    FilterChip(
                        selected = filters.selectedPriority != null,
                        onClick = { priorityMenuOpen = true },
                        label = { Text(filters.selectedPriority?.displayLabel() ?: "优先级") }
                    )
                    DropdownMenu(expanded = priorityMenuOpen, onDismissRequest = { priorityMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("全部优先级") },
                            onClick = {
                                viewModel.selectPriority(null)
                                priorityMenuOpen = false
                            }
                        )
                        TaskPriority.entries.forEach { level ->
                            DropdownMenuItem(
                                text = { Text(level.displayLabel()) },
                                onClick = {
                                    viewModel.selectPriority(level)
                                    priorityMenuOpen = false
                                }
                            )
                        }
                    }
                }

                Box {
                    FilterChip(
                        selected = filters.dueDateFilter != SearchDueDateFilter.ALL,
                        onClick = { dueMenuOpen = true },
                        label = { Text(filters.dueDateFilter.label) }
                    )
                    DropdownMenu(expanded = dueMenuOpen, onDismissRequest = { dueMenuOpen = false }) {
                        SearchDueDateFilter.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.label) },
                                onClick = {
                                    viewModel.selectDueDateFilter(option)
                                    dueMenuOpen = false
                                }
                            )
                        }
                    }
                }

                Box {
                    FilterChip(
                        selected = filters.completionFilter != SearchCompletionFilter.ALL,
                        onClick = { statusMenuOpen = true },
                        label = { Text(filters.completionFilter.label) }
                    )
                    DropdownMenu(expanded = statusMenuOpen, onDismissRequest = { statusMenuOpen = false }) {
                        SearchCompletionFilter.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.label) },
                                onClick = {
                                    viewModel.selectCompletionFilter(option)
                                    statusMenuOpen = false
                                }
                            )
                        }
                    }
                }

                FilterChip(
                    selected = filters.includeArchived,
                    onClick = { viewModel.setIncludeArchived(!filters.includeArchived) },
                    label = { Text("包含已归档") }
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (filters.query.isBlank() && !filters.hasActiveFilter) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "输入关键词或选择上方筛选条件，可跨全部分组、清单、任务、子任务与备注精准定位，并直接跳转至原层级位置。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                    }
                } else if (results.isEmpty()) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "未找到匹配结果",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                    }
                } else {
                    items(results, key = { "${it.type}_${it.id}" }) { hit ->
                        val typeLabel = when (hit.type) {
                            SearchHitType.GROUP -> terminology.group
                            SearchHitType.LIST -> terminology.list
                            SearchHitType.TASK -> terminology.task
                            SearchHitType.SUBTASK -> terminology.subtask
                        }
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    when {
                                        hit.type == SearchHitType.SUBTASK && hit.taskId != null ->
                                            onOpenSubtask(hit.taskId, hit.id)
                                        hit.taskId != null -> onOpenTask(hit.taskId)
                                        hit.listId != null -> onOpenList(hit.listId)
                                        else -> onOpenGroup(hit.groupId)
                                    }
                                }
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "$typeLabel · ${hit.hierarchyPath}" +
                                            if (hit.isArchived) " (已归档)" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (hit.type == SearchHitType.TASK) {
                                        PriorityBadge(TaskPriority.fromLevel(hit.priority))
                                    }
                                }
                                Text(
                                    text = hit.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    textDecoration = if (hit.isCompleted) {
                                        TextDecoration.LineThrough
                                    } else {
                                        TextDecoration.None
                                    }
                                )
                                if (hit.subtitle.isNotBlank() || !hit.dueDate.isNullOrBlank()) {
                                    val extra = listOfNotNull(
                                        hit.dueDate?.let { "截止 ${DateTimeUtils.formatShortDate(it)}" },
                                        hit.subtitle.takeIf { it.isNotBlank() }
                                    ).joinToString(" · ")
                                    Text(
                                        text = extra,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
