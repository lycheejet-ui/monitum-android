package com.monitum.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.outlined.AllInbox
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monitum.app.data.repository.MonitumRepository
import com.monitum.app.ui.components.TaskItemCard
import com.monitum.app.util.DateTimeUtils
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyDayTabPlaceholder(
    repository: MonitumRepository,
    onOpenTask: (String) -> Unit
) {
    val tasks by repository.observeMyDayTasks().collectAsState(initial = emptyList())
    val todayIso = remember { DateTimeUtils.todayIsoDate() }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = { TopAppBar(title = { Text("我的一天") }) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (tasks.isEmpty()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "今日暂无任务，可在任意任务卡片点击太阳图标加入「我的一天」。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                }
            } else {
                items(tasks, key = { it.task.id }) { item ->
                    TaskItemCard(
                        item = item,
                        todayIso = todayIso,
                        showHierarchyPath = true,
                        onToggleComplete = { checked ->
                            scope.launch { repository.setTaskCompleted(item.task.id, checked) }
                        },
                        onClick = { onOpenTask(item.task.id) },
                        onToggleMyDay = {
                            scope.launch { repository.setTaskInMyDay(item.task.id, false) }
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewsTabPlaceholder(
    repository: MonitumRepository,
    onOpenTask: (String) -> Unit
) {
    var selectedView by remember { mutableStateOf("planned") }
    val planned by repository.observePlannedTasks().collectAsState(initial = emptyList())
    val important by repository.observeImportantTasks().collectAsState(initial = emptyList())
    val overdue by repository.observeOverdueTasks().collectAsState(initial = emptyList())
    val completed by repository.observeCompletedTasks().collectAsState(initial = emptyList())
    val allTasks by repository.observeAllActiveTasks().collectAsState(initial = emptyList())
    val todayIso = remember { DateTimeUtils.todayIsoDate() }
    val scope = rememberCoroutineScope()

    val shownTasks = when (selectedView) {
        "planned" -> planned
        "important" -> important
        "overdue" -> overdue
        "completed" -> completed
        else -> allTasks
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("智能视图") }) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                    Column {
                        ListItem(
                            headlineContent = { Text("计划内 (${planned.size})") },
                            leadingContent = { Icon(Icons.AutoMirrored.Outlined.EventNote, contentDescription = null) },
                            modifier = Modifier.clickable { selectedView = "planned" }
                        )
                        ListItem(
                            headlineContent = { Text("重要 (${important.size})") },
                            leadingContent = { Icon(Icons.Outlined.PriorityHigh, contentDescription = null) },
                            modifier = Modifier.clickable { selectedView = "important" }
                        )
                        ListItem(
                            headlineContent = { Text("逾期 (${overdue.size})") },
                            leadingContent = { Icon(Icons.Outlined.WarningAmber, contentDescription = null) },
                            modifier = Modifier.clickable { selectedView = "overdue" }
                        )
                        ListItem(
                            headlineContent = { Text("已完成 (${completed.size})") },
                            leadingContent = { Icon(Icons.Outlined.CheckCircle, contentDescription = null) },
                            modifier = Modifier.clickable { selectedView = "completed" }
                        )
                        ListItem(
                            headlineContent = { Text("所有任务 (${allTasks.size})") },
                            leadingContent = { Icon(Icons.Outlined.AllInbox, contentDescription = null) },
                            modifier = Modifier.clickable { selectedView = "all" }
                        )
                    }
                }
            }

            items(shownTasks, key = { it.task.id }) { item ->
                TaskItemCard(
                    item = item,
                    todayIso = todayIso,
                    showHierarchyPath = true,
                    onToggleComplete = { checked ->
                        scope.launch { repository.setTaskCompleted(item.task.id, checked) }
                    },
                    onClick = { onOpenTask(item.task.id) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchTabPlaceholder(
    repository: MonitumRepository,
    onOpenGroup: (String) -> Unit,
    onOpenList: (String) -> Unit,
    onOpenTask: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<com.monitum.app.data.local.entity.SearchHit>()) }

    androidx.compose.runtime.LaunchedEffect(query) {
        results = repository.searchGlobal(query, includeArchived = true)
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("全局搜索") }) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("搜索分组、清单、任务、子任务或备注…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(results, key = { "${it.type}_${it.id}" }) { hit ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                when {
                                    hit.taskId != null -> onOpenTask(hit.taskId)
                                    hit.listId != null -> onOpenList(hit.listId)
                                    else -> onOpenGroup(hit.groupId)
                                }
                            }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = hit.hierarchyPath,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = hit.title,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                }
            }
        }
    }
}
