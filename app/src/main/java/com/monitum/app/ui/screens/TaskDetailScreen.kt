package com.monitum.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.monitum.app.data.local.entity.SubtaskEntity
import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.reminder.RecurrenceRule
import com.monitum.app.ui.components.BreadcrumbBar
import com.monitum.app.ui.components.BreadcrumbSegment
import com.monitum.app.ui.components.DraggableItem
import com.monitum.app.ui.components.MonitumDatePickerDialog
import com.monitum.app.ui.components.MonitumDateTimePickerDialog
import com.monitum.app.ui.components.MoveTaskSheet
import com.monitum.app.ui.components.PrioritySelectorRow
import com.monitum.app.ui.components.RecurrencePickerSheet
import com.monitum.app.ui.components.ReminderPermissionBanner
import com.monitum.app.ui.components.dragContainer
import com.monitum.app.ui.components.rememberDragDropState
import com.monitum.app.ui.theme.LocalTerminology
import com.monitum.app.ui.viewmodel.TaskDetailViewModel
import com.monitum.app.ui.viewmodel.UiEvent
import com.monitum.app.util.DateTimeUtils
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailScreen(
    viewModel: TaskDetailViewModel,
    highlightSubtaskId: String? = null,
    onNavigateBack: () -> Unit,
    onOpenWorkspace: () -> Unit,
    onOpenGroup: (String) -> Unit,
    onOpenList: (String) -> Unit
) {
    val terminology = LocalTerminology.current
    val taskWithProgress by viewModel.taskWithProgress.collectAsState()
    val subtasksFromDb by viewModel.subtasks.collectAsState()
    val activeLists by viewModel.activeLists.collectAsState()
    val todayIso = remember { DateTimeUtils.todayIsoDate() }

    var localSubtasks by remember(subtasksFromDb) { mutableStateOf(subtasksFromDb) }

    val task = taskWithProgress?.task
    var titleDraft by remember(task?.id, task?.title) { mutableStateOf(task?.title.orEmpty()) }
    var descDraft by remember(task?.id, task?.description) { mutableStateOf(task?.description.orEmpty()) }
    var newSubtaskTitle by remember { mutableStateOf("") }

    var showTaskDatePicker by remember { mutableStateOf(false) }
    var showTaskReminderPicker by remember { mutableStateOf(false) }
    var showTaskRecurrencePicker by remember { mutableStateOf(false) }
    var showMoveTaskSheet by remember { mutableStateOf(false) }
    var editingSubtask by remember { mutableStateOf<SubtaskEntity?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is UiEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is UiEvent.ShowUndoSnackbar -> {
                    val res = snackbarHostState.showSnackbar(
                        message = event.message,
                        actionLabel = "撤销",
                        duration = SnackbarDuration.Short
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        scope.launch { event.onUndo() }
                    }
                }
                is UiEvent.RequireGroupMigration -> Unit
            }
        }
    }

    val lazyListState = rememberLazyListState()
    val dragDropState = rememberDragDropState(
        listState = lazyListState,
        headerCount = 2,
        keysProvider = { localSubtasks.map { it.id } },
        onMove = { from, to ->
            if (from in localSubtasks.indices && to in localSubtasks.indices) {
                val mutable = localSubtasks.toMutableList()
                val item = mutable.removeAt(from)
                mutable.add(to, item)
                localSubtasks = mutable
            }
        },
        onDragEnd = {
            viewModel.reorderSubtasks(localSubtasks.map { it.id })
        }
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("${terminology.task}详情") },
                actions = {
                    TextButton(
                        onClick = { viewModel.saveTitleAndDescription(titleDraft, descDraft) },
                        enabled = titleDraft.trim().isNotEmpty()
                    ) {
                        Text("保存")
                    }
                    IconButton(onClick = { viewModel.softDeleteTask(onNavigateBack) }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            taskWithProgress?.let { info ->
                BreadcrumbBar(
                    segments = listOf(
                        BreadcrumbSegment("工作区", onClick = onOpenWorkspace),
                        BreadcrumbSegment(info.groupName, onClick = { onOpenGroup(info.groupId) }),
                        BreadcrumbSegment(info.listTitle, onClick = { onOpenList(info.task.listId) }),
                        BreadcrumbSegment("${terminology.task}详情")
                    )
                )
            }

            if (task == null) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("加载中或任务不存在", style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                val isInMyDay = task.myDayDate == todayIso
                val doneCount = localSubtasks.count { it.isCompleted }
                val totalCount = localSubtasks.size
                val subtaskProgress = if (totalCount > 0) doneCount.toFloat() / totalCount else 0f

                LazyColumn(
                    state = lazyListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("task_detail_list")
                        .dragContainer(dragDropState, enabled = localSubtasks.size > 1),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "task_core_card") {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = task.isCompleted,
                                        onCheckedChange = { viewModel.setCompleted(it) }
                                    )
                                    OutlinedTextField(
                                        value = titleDraft,
                                        onValueChange = { titleDraft = it },
                                        label = { Text("${terminology.task}标题") },
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                OutlinedTextField(
                                    value = descDraft,
                                    onValueChange = { descDraft = it },
                                    label = { Text("详细说明 / 备注") },
                                    minLines = 2,
                                    maxLines = 5,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Text("优先级", style = MaterialTheme.typography.labelMedium)
                                PrioritySelectorRow(
                                    selected = TaskPriority.fromLevel(task.priority),
                                    onSelect = { viewModel.setPriority(it) }
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = isInMyDay,
                                        onClick = { viewModel.setInMyDay(!isInMyDay) },
                                        leadingIcon = {
                                            Icon(Icons.Outlined.WbSunny, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        label = { Text(if (isInMyDay) "已加入我的一天" else "加入我的一天") }
                                    )
                                    FilterChip(
                                        selected = false,
                                        onClick = { showMoveTaskSheet = true },
                                        leadingIcon = {
                                            Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        label = { Text("移至其他${terminology.list}") }
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { showTaskDatePicker = true }
                                            .padding(vertical = 6.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.CalendarToday,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = task.dueDate?.let { "截止日期：$it" } ?: "设置截止日期",
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                    if (task.dueDate != null) {
                                        IconButton(onClick = { viewModel.setDueDate(null) }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "清除截止日期")
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { showTaskReminderPicker = true }
                                            .padding(vertical = 6.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.NotificationsActive,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = task.reminderAt?.let {
                                                "提醒：${DateTimeUtils.formatEpochMillis(it)}"
                                            } ?: "设置精准提醒时间",
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                    if (task.reminderAt != null) {
                                        IconButton(onClick = { viewModel.setReminder(null) }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "清除提醒")
                                        }
                                    }
                                }

                                val taskRecurrenceRule = task.toRecurrenceRule()
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { showTaskRecurrencePicker = true }
                                            .padding(vertical = 6.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.Repeat,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = if (taskRecurrenceRule.isRepeating) {
                                                "重复：${taskRecurrenceRule.formatSummary(task.reminderAt, task.dueDate)}"
                                            } else {
                                                "设置重复提醒"
                                            },
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                    if (taskRecurrenceRule.isRepeating) {
                                        IconButton(onClick = { viewModel.setRecurrence(RecurrenceRule()) }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "清除重复提醒")
                                        }
                                    }
                                }
                                if (task.reminderAt != null || task.dueDate != null || taskRecurrenceRule.isRepeating) {
                                    ReminderPermissionBanner()
                                }
                            }
                        }
                    }

                    item(key = "subtask_header") {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${terminology.subtask}清单 ($doneCount/$totalCount)",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    if (totalCount > 0 && doneCount == totalCount && !task.isCompleted) {
                                        TextButton(onClick = { viewModel.setCompleted(true) }) {
                                            Text("完成父${terminology.task}")
                                        }
                                    }
                                }
                                if (totalCount > 0) {
                                    LinearProgressIndicator(
                                        progress = { subtaskProgress },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(CircleShape)
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = newSubtaskTitle,
                                        onValueChange = { newSubtaskTitle = it },
                                        placeholder = { Text(terminology.createSubtask) },
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("subtask_input")
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    IconButton(
                                        modifier = Modifier.testTag("subtask_add_button"),
                                        onClick = {
                                            viewModel.addSubtask(newSubtaskTitle)
                                            newSubtaskTitle = ""
                                        },
                                        enabled = newSubtaskTitle.trim().isNotEmpty()
                                    ) {
                                        Icon(Icons.Outlined.Add, contentDescription = terminology.createSubtask)
                                    }
                                }
                            }
                        }
                    }

                    itemsIndexed(
                        items = localSubtasks,
                        key = { _, sub -> sub.id }
                    ) { _, subtask ->
                        DraggableItem(
                            itemKey = subtask.id,
                            dragDropState = dragDropState
                        ) { isDragging ->
                            val isHighlighted = highlightSubtaskId == subtask.id
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = when {
                                    isDragging -> MaterialTheme.colorScheme.surfaceContainerHigh
                                    isHighlighted -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                                    else -> MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                tonalElevation = if (isDragging) 3.dp else 0.dp,
                                shadowElevation = if (isDragging) 4.dp else 0.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { editingSubtask = subtask }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = subtask.isCompleted,
                                        onCheckedChange = { viewModel.setSubtaskCompleted(subtask.id, it) }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = subtask.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            textDecoration = if (subtask.isCompleted) {
                                                TextDecoration.LineThrough
                                            } else {
                                                TextDecoration.None
                                            },
                                            color = if (subtask.isCompleted) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                        val subRule = subtask.toRecurrenceRule()
                                        val meta = buildList {
                                            subtask.dueDate?.let { add("截止 ${DateTimeUtils.formatShortDate(it)}") }
                                            subtask.reminderAt?.let { add("提醒 ${DateTimeUtils.formatEpochMillis(it).substring(5)}") }
                                            if (subRule.isRepeating) {
                                                add("重复 ${subRule.formatSummary(subtask.reminderAt, subtask.dueDate)}")
                                            }
                                        }.joinToString(" · ")
                                        if (meta.isNotEmpty()) {
                                            Text(
                                                text = meta,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (!subtask.isCompleted &&
                                                    DateTimeUtils.isOverdueDate(subtask.dueDate, todayIso)
                                                ) {
                                                    MaterialTheme.colorScheme.error
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                            )
                                        }
                                    }
                                    Icon(
                                        imageVector = Icons.Outlined.DragIndicator,
                                        contentDescription = "长按拖拽排序",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    IconButton(onClick = { viewModel.softDeleteSubtask(subtask) }) {
                                        Icon(
                                            Icons.Outlined.DeleteOutline,
                                            contentDescription = "删除",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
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

    if (showTaskDatePicker && task != null) {
        MonitumDatePickerDialog(
            initialDate = task.dueDate,
            onDismiss = { showTaskDatePicker = false },
            onConfirm = { picked ->
                viewModel.setDueDate(picked)
                showTaskDatePicker = false
            }
        )
    }

    if (showTaskReminderPicker && task != null) {
        MonitumDateTimePickerDialog(
            initialEpochMillis = task.reminderAt,
            onDismiss = { showTaskReminderPicker = false },
            onConfirm = { pickedMillis ->
                viewModel.setReminder(pickedMillis)
                showTaskReminderPicker = false
            }
        )
    }

    if (showTaskRecurrencePicker && task != null) {
        RecurrencePickerSheet(
            initialRule = task.toRecurrenceRule(),
            anchorMillis = task.reminderAt,
            dueDate = task.dueDate,
            onDismiss = { showTaskRecurrencePicker = false },
            onConfirm = { rule ->
                viewModel.setRecurrence(rule)
                showTaskRecurrencePicker = false
            }
        )
    }

    editingSubtask?.let { sub ->
        SubtaskEditDialog(
            subtask = sub,
            onDismiss = { editingSubtask = null },
            onSave = { title, dueDate, reminderAt, recurrenceRule ->
                val effectiveReminder = reminderAt ?: if (recurrenceRule.isRepeating && dueDate == null) {
                    val zone = java.time.ZoneId.systemDefault()
                    val nine = java.time.LocalDate.now(zone).atTime(9, 0).atZone(zone)
                    val target = if (nine.toInstant().toEpochMilli() > System.currentTimeMillis()) nine else nine.plusDays(1)
                    target.toInstant().toEpochMilli()
                } else {
                    null
                }
                viewModel.updateSubtask(sub.id, title, dueDate, effectiveReminder, recurrenceRule)
                editingSubtask = null
            }
        )
    }

    if (showMoveTaskSheet && task != null) {
        MoveTaskSheet(
            taskTitle = task.title,
            currentListId = task.listId,
            activeLists = activeLists,
            onDismiss = { showMoveTaskSheet = false },
            onSelectTargetList = { target ->
                viewModel.moveTaskToList(target.list.id, "${target.groupName} › ${target.list.title}")
                showMoveTaskSheet = false
            }
        )
    }
}

@Composable
private fun SubtaskEditDialog(
    subtask: SubtaskEntity,
    onDismiss: () -> Unit,
    onSave: (title: String, dueDate: String?, reminderAt: Long?, recurrenceRule: RecurrenceRule) -> Unit
) {
    val terminology = LocalTerminology.current
    var title by remember(subtask.id) { mutableStateOf(subtask.title) }
    var dueDate by remember(subtask.id) { mutableStateOf(subtask.dueDate) }
    var reminderAt by remember(subtask.id) { mutableStateOf(subtask.reminderAt) }
    var recurrenceRule by remember(subtask.id) { mutableStateOf(subtask.toRecurrenceRule()) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showReminderPicker by remember { mutableStateOf(false) }
    var showRecurrencePicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑${terminology.subtask}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { showDatePicker = true }) {
                        Text(dueDate?.let { "截止：$it" } ?: "+ 设置截止日期")
                    }
                    if (dueDate != null) {
                        TextButton(onClick = { dueDate = null }) { Text("清除") }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { showReminderPicker = true }) {
                        Text(
                            reminderAt?.let { "提醒：${DateTimeUtils.formatEpochMillis(it)}" }
                                ?: "+ 设置提醒时间"
                        )
                    }
                    if (reminderAt != null) {
                        TextButton(onClick = { reminderAt = null }) { Text("清除") }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { showRecurrencePicker = true }) {
                        Text(
                            if (recurrenceRule.isRepeating) {
                                "重复：${recurrenceRule.formatSummary(reminderAt, dueDate)}"
                            } else {
                                "+ 设置重复提醒"
                            }
                        )
                    }
                    if (recurrenceRule.isRepeating) {
                        TextButton(onClick = { recurrenceRule = RecurrenceRule() }) { Text("清除") }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title.trim(), dueDate, reminderAt, recurrenceRule) },
                enabled = title.trim().isNotEmpty()
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )

    if (showDatePicker) {
        MonitumDatePickerDialog(
            initialDate = dueDate,
            onDismiss = { showDatePicker = false },
            onConfirm = { picked ->
                dueDate = picked
                showDatePicker = false
            }
        )
    }

    if (showReminderPicker) {
        MonitumDateTimePickerDialog(
            initialEpochMillis = reminderAt,
            onDismiss = { showReminderPicker = false },
            onConfirm = { picked ->
                reminderAt = picked
                showReminderPicker = false
            }
        )
    }

    if (showRecurrencePicker) {
        RecurrencePickerSheet(
            initialRule = recurrenceRule,
            anchorMillis = reminderAt,
            dueDate = dueDate,
            onDismiss = { showRecurrencePicker = false },
            onConfirm = { picked ->
                recurrenceRule = picked
                showRecurrencePicker = false
            }
        )
    }
}
