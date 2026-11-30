package com.monitum.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AllInbox
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monitum.app.data.local.entity.TaskWithProgress
import com.monitum.app.ui.components.TaskItemCard
import com.monitum.app.ui.viewmodel.AllTasksSortMode
import com.monitum.app.ui.viewmodel.SmartViewKind
import com.monitum.app.ui.viewmodel.SmartViewsViewModel
import com.monitum.app.util.DateTimeUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartViewsScreen(
    viewModel: SmartViewsViewModel,
    onQuickAddTask: (SmartViewKind) -> Unit,
    onOpenTask: (String) -> Unit
) {
    val selectedKind by viewModel.selectedKind.collectAsState()
    val includeArchived by viewModel.includeArchivedCompleted.collectAsState()
    val sortMode by viewModel.allTasksSortMode.collectAsState()

    val planned by viewModel.planned.collectAsState()
    val important by viewModel.important.collectAsState()
    val overdue by viewModel.overdue.collectAsState()
    val completed by viewModel.completed.collectAsState()
    val allTasks by viewModel.allTasks.collectAsState()

    val todayIso = remember { DateTimeUtils.todayIsoDate() }
    val tomorrowIso = remember { DateTimeUtils.tomorrowIsoDate() }
    val weekEndIso = remember { DateTimeUtils.plusDaysIsoDate(7) }

    val counts = mapOf(
        SmartViewKind.PLANNED to planned.size,
        SmartViewKind.IMPORTANT to important.size,
        SmartViewKind.OVERDUE to overdue.size,
        SmartViewKind.COMPLETED to completed.size,
        SmartViewKind.ALL_TASKS to allTasks.size
    )

    Scaffold(
        topBar = { TopAppBar(title = { Text("智能视图") }) },
        floatingActionButton = {
            FloatingActionButton(onClick = { onQuickAddTask(selectedKind) }) {
                Icon(Icons.Outlined.Add, contentDescription = "新建任务")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SmartViewKind.entries.forEach { kind ->
                    val icon = when (kind) {
                        SmartViewKind.PLANNED -> Icons.AutoMirrored.Outlined.EventNote
                        SmartViewKind.IMPORTANT -> Icons.Outlined.PriorityHigh
                        SmartViewKind.OVERDUE -> Icons.Outlined.WarningAmber
                        SmartViewKind.COMPLETED -> Icons.Outlined.CheckCircle
                        SmartViewKind.ALL_TASKS -> Icons.Outlined.AllInbox
                    }
                    FilterChip(
                        selected = selectedKind == kind,
                        onClick = { viewModel.selectView(kind) },
                        leadingIcon = { Icon(icon, contentDescription = null) },
                        label = { Text("${kind.label} (${counts[kind] ?: 0})") }
                    )
                }
            }

            if (selectedKind == SmartViewKind.COMPLETED) {
                Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    FilterChip(
                        selected = includeArchived,
                        onClick = { viewModel.setIncludeArchivedCompleted(!includeArchived) },
                        label = { Text("包含已归档项目") }
                    )
                }
            }

            if (selectedKind == SmartViewKind.ALL_TASKS) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AllTasksSortMode.entries.forEach { mode ->
                        FilterChip(
                            selected = sortMode == mode,
                            onClick = { viewModel.setAllTasksSortMode(mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (selectedKind) {
                    SmartViewKind.PLANNED -> {
                        if (planned.isEmpty()) {
                            item { EmptyViewBanner("暂无已安排截止日期的任务") }
                        } else {
                            val grouped = groupPlannedTasks(planned, todayIso, tomorrowIso, weekEndIso)
                            grouped.forEach { (sectionTitle, sectionItems) ->
                                item(key = "header_$sectionTitle") {
                                    Text(
                                        text = "$sectionTitle (${sectionItems.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (sectionTitle == "已逾期") {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                items(sectionItems, key = { "planned_${it.task.id}" }) { item ->
                                    TaskItemCard(
                                        item = item,
                                        todayIso = todayIso,
                                        showHierarchyPath = true,
                                        onToggleComplete = { viewModel.setTaskCompleted(item.task.id, it) },
                                        onClick = { onOpenTask(item.task.id) },
                                        onToggleMyDay = {
                                            viewModel.toggleMyDay(item.task.id, item.task.myDayDate == todayIso)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    SmartViewKind.IMPORTANT -> {
                        if (important.isEmpty()) {
                            item { EmptyViewBanner("暂无「高」或「紧急」优先级的待办任务") }
                        } else {
                            items(important, key = { "important_${it.task.id}" }) { item ->
                                TaskItemCard(
                                    item = item,
                                    todayIso = todayIso,
                                    showHierarchyPath = true,
                                    onToggleComplete = { viewModel.setTaskCompleted(item.task.id, it) },
                                    onClick = { onOpenTask(item.task.id) },
                                    onToggleMyDay = {
                                        viewModel.toggleMyDay(item.task.id, item.task.myDayDate == todayIso)
                                    }
                                )
                            }
                        }
                    }

                    SmartViewKind.OVERDUE -> {
                        if (overdue.isEmpty()) {
                            item { EmptyViewBanner("状态良好，当前没有逾期任务") }
                        } else {
                            items(overdue, key = { "overdue_${it.task.id}" }) { item ->
                                TaskItemCard(
                                    item = item,
                                    todayIso = todayIso,
                                    showHierarchyPath = true,
                                    onToggleComplete = { viewModel.setTaskCompleted(item.task.id, it) },
                                    onClick = { onOpenTask(item.task.id) },
                                    onToggleMyDay = {
                                        viewModel.toggleMyDay(item.task.id, item.task.myDayDate == todayIso)
                                    }
                                )
                            }
                        }
                    }

                    SmartViewKind.COMPLETED -> {
                        if (completed.isEmpty()) {
                            item { EmptyViewBanner("暂无已完成任务") }
                        } else {
                            items(completed, key = { "completed_${it.task.id}" }) { item ->
                                TaskItemCard(
                                    item = item,
                                    todayIso = todayIso,
                                    showHierarchyPath = true,
                                    onToggleComplete = { viewModel.setTaskCompleted(item.task.id, it) },
                                    onClick = { onOpenTask(item.task.id) }
                                )
                            }
                        }
                    }

                    SmartViewKind.ALL_TASKS -> {
                        if (allTasks.isEmpty()) {
                            item { EmptyViewBanner("所有活跃任务都已完成") }
                        } else {
                            val sorted = when (sortMode) {
                                AllTasksSortMode.BY_GROUP -> allTasks
                                AllTasksSortMode.BY_DUE_DATE -> allTasks.sortedWith(
                                    compareBy<TaskWithProgress> { it.task.dueDate ?: "9999-12-31" }
                                        .thenByDescending { it.task.priority }
                                )
                                AllTasksSortMode.BY_PRIORITY -> allTasks.sortedWith(
                                    compareByDescending<TaskWithProgress> { it.task.priority }
                                        .thenBy { it.task.dueDate ?: "9999-12-31" }
                                )
                            }
                            if (sortMode == AllTasksSortMode.BY_GROUP) {
                                sorted.groupBy { it.groupName }.forEach { (groupName, groupItems) ->
                                    item(key = "all_group_$groupName") {
                                        Text(
                                            text = "$groupName (${groupItems.size})",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(top = 4.dp)
                                        )
                                    }
                                    items(groupItems, key = { "all_${it.task.id}" }) { item ->
                                        TaskItemCard(
                                            item = item,
                                            todayIso = todayIso,
                                            showHierarchyPath = true,
                                            onToggleComplete = { viewModel.setTaskCompleted(item.task.id, it) },
                                            onClick = { onOpenTask(item.task.id) },
                                            onToggleMyDay = {
                                                viewModel.toggleMyDay(item.task.id, item.task.myDayDate == todayIso)
                                            }
                                        )
                                    }
                                }
                            } else {
                                items(sorted, key = { "all_sorted_${it.task.id}" }) { item ->
                                    TaskItemCard(
                                        item = item,
                                        todayIso = todayIso,
                                        showHierarchyPath = true,
                                        onToggleComplete = { viewModel.setTaskCompleted(item.task.id, it) },
                                        onClick = { onOpenTask(item.task.id) },
                                        onToggleMyDay = {
                                            viewModel.toggleMyDay(item.task.id, item.task.myDayDate == todayIso)
                                        }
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

@Composable
private fun EmptyViewBanner(text: String) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(24.dp)
        )
    }
}

private fun groupPlannedTasks(
    tasks: List<TaskWithProgress>,
    todayIso: String,
    tomorrowIso: String,
    weekEndIso: String
): List<Pair<String, List<TaskWithProgress>>> {
    val buckets = linkedMapOf<String, MutableList<TaskWithProgress>>(
        "已逾期" to mutableListOf(),
        "今天" to mutableListOf(),
        "明天" to mutableListOf(),
        "本周" to mutableListOf(),
        "更晚 / 仅子步骤排期" to mutableListOf()
    )

    tasks.forEach { item ->
        val due = item.task.dueDate
        val bucket = when {
            (due != null && due < todayIso) || item.overdueSubtaskCount > 0 -> "已逾期"
            due == todayIso -> "今天"
            due == tomorrowIso -> "明天"
            due != null && due <= weekEndIso -> "本周"
            else -> "更晚 / 仅子步骤排期"
        }
        buckets.getValue(bucket).add(item)
    }
    return buckets.entries.filter { it.value.isNotEmpty() }.map { it.key to it.value }
}
