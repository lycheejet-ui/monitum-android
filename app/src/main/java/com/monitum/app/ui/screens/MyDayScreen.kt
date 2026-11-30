package com.monitum.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monitum.app.data.local.entity.ListWithStats
import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.ui.components.PrioritySelectorRow
import com.monitum.app.ui.components.TaskItemCard
import com.monitum.app.ui.theme.LocalTerminology
import com.monitum.app.ui.viewmodel.MyDayViewModel
import com.monitum.app.util.DateTimeUtils
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyDayScreen(
    viewModel: MyDayViewModel,
    onOpenTask: (String) -> Unit
) {
    val terminology = LocalTerminology.current
    val tasks by viewModel.myDayTasks.collectAsState()
    val suggestions by viewModel.suggestions.collectAsState()
    val activeLists by viewModel.activeLists.collectAsState()
    val todayIso = remember { DateTimeUtils.todayIsoDate() }
    val todayDisplay = remember {
        LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy年M月d日 · EEEE", Locale.SIMPLIFIED_CHINESE))
    }

    val openTasks = remember(tasks) { tasks.filter { !it.task.isCompleted } }
    val completedTasks = remember(tasks) { tasks.filter { it.task.isCompleted } }

    var showSuggestions by remember { mutableStateOf(true) }
    var showCompleted by remember { mutableStateOf(false) }
    var showQuickAdd by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.WbSunny,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("我的一天", style = MaterialTheme.typography.titleLarge)
                        }
                        Text(
                            text = todayDisplay,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            if (activeLists.isNotEmpty()) {
                FloatingActionButton(onClick = { showQuickAdd = true }) {
                    Icon(Icons.Outlined.Add, contentDescription = "添加到我的一天")
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (openTasks.isEmpty() && completedTasks.isEmpty()) {
                item(key = "my_day_empty") {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("今日聚焦清单为空", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "可从下方「今日建议」一键加入，或在任意${terminology.task}上点击太阳图标加入「我的一天」。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            items(openTasks, key = { it.task.id }) { item ->
                TaskItemCard(
                    item = item,
                    todayIso = todayIso,
                    showHierarchyPath = true,
                    onToggleComplete = { checked -> viewModel.setTaskCompleted(item.task.id, checked) },
                    onClick = { onOpenTask(item.task.id) },
                    onToggleMyDay = { viewModel.removeFromMyDay(item.task.id) }
                )
            }

            if (suggestions.isNotEmpty()) {
                item(key = "suggestions_section") {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showSuggestions = !showSuggestions },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.Lightbulb,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "今日建议（今日到期 / 已逾期 · ${suggestions.size}）",
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    if (showSuggestions) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                    contentDescription = null
                                )
                            }

                            AnimatedVisibility(visible = showSuggestions) {
                                Column(
                                    modifier = Modifier.padding(top = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    suggestions.forEach { suggestion ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onOpenTask(suggestion.task.id) }
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${suggestion.groupName} › ${suggestion.listTitle}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                                Text(
                                                    text = suggestion.task.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(onClick = { viewModel.addToMyDay(suggestion.task.id) }) {
                                                Icon(
                                                    Icons.Outlined.Add,
                                                    contentDescription = "加入我的一天",
                                                    tint = MaterialTheme.colorScheme.primary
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

            if (completedTasks.isNotEmpty()) {
                item(key = "my_day_completed_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showCompleted = !showCompleted }
                            .padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (showCompleted) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "今日已完成 (${completedTasks.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (showCompleted) {
                    items(completedTasks, key = { "myday_done_${it.task.id}" }) { item ->
                        TaskItemCard(
                            item = item,
                            todayIso = todayIso,
                            showHierarchyPath = true,
                            onToggleComplete = { checked -> viewModel.setTaskCompleted(item.task.id, checked) },
                            onClick = { onOpenTask(item.task.id) }
                        )
                    }
                }
            }
        }
    }

    if (showQuickAdd && activeLists.isNotEmpty()) {
        QuickAddMyDaySheet(
            activeLists = activeLists,
            onDismiss = { showQuickAdd = false },
            onConfirm = { listId, title, desc, dueDate, priority ->
                viewModel.createMyDayTask(listId, title, desc, dueDate, priority)
                showQuickAdd = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickAddMyDaySheet(
    activeLists: List<ListWithStats>,
    onDismiss: () -> Unit,
    onConfirm: (listId: String, title: String, description: String, dueDate: String?, priority: TaskPriority) -> Unit
) {
    val terminology = LocalTerminology.current
    var selectedListId by remember(activeLists) { mutableStateOf(activeLists.first().list.id) }
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var priority by remember { mutableStateOf(TaskPriority.NORMAL) }
    var dueToday by remember { mutableStateOf(true) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("快速加入我的一天", style = MaterialTheme.typography.titleLarge)
            Text("归属${terminology.list}", style = MaterialTheme.typography.labelMedium)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                activeLists.forEach { listItem ->
                    FilterChip(
                        selected = selectedListId == listItem.list.id,
                        onClick = { selectedListId = listItem.list.id },
                        label = { Text("${listItem.groupName} › ${listItem.list.title}") }
                    )
                }
            }
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("${terminology.task}标题") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("说明（可选）") },
                maxLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
            PrioritySelectorRow(selected = priority, onSelect = { priority = it })
            FilterChip(
                selected = dueToday,
                onClick = { dueToday = !dueToday },
                label = { Text("设为今日截止") }
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        onConfirm(
                            selectedListId,
                            title.trim(),
                            description.trim(),
                            if (dueToday) DateTimeUtils.todayIsoDate() else null,
                            priority
                        )
                    },
                    enabled = title.trim().isNotEmpty()
                ) {
                    Text("创建并加入")
                }
            }
        }
    }
}
