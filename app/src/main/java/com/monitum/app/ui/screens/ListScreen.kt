package com.monitum.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monitum.app.ui.components.BreadcrumbBar
import com.monitum.app.ui.components.BreadcrumbSegment
import com.monitum.app.ui.components.DraggableItem
import com.monitum.app.ui.components.DuplicateCaseDialog
import com.monitum.app.ui.components.ListEditorDialog
import com.monitum.app.ui.components.MoveListSheet
import com.monitum.app.ui.components.QuickAddTaskSheet
import com.monitum.app.ui.components.SaveAsTemplateDialog
import com.monitum.app.ui.components.TaskItemCard
import com.monitum.app.ui.components.dragContainer
import com.monitum.app.ui.components.rememberDragDropState
import com.monitum.app.ui.theme.LocalTerminology
import com.monitum.app.ui.theme.MonitumColors
import com.monitum.app.ui.viewmodel.ListViewModel
import com.monitum.app.ui.viewmodel.UiEvent
import com.monitum.app.util.DateTimeUtils
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(
    viewModel: ListViewModel,
    onNavigateBack: () -> Unit,
    onOpenWorkspace: () -> Unit,
    onOpenGroup: (String) -> Unit,
    onOpenTask: (String) -> Unit,
    onOpenList: (String) -> Unit = {},
    onOpenTemplateDetail: (String) -> Unit = {}
) {
    val terminology = LocalTerminology.current
    val listStats by viewModel.listWithStats.collectAsState()
    val tasksFromDb by viewModel.tasks.collectAsState()
    val allGroups by viewModel.allGroups.collectAsState()
    val todayIso = remember { DateTimeUtils.todayIsoDate() }

    val activeFromDb = remember(tasksFromDb) { tasksFromDb.filter { !it.task.isCompleted } }
    val completedTasks = remember(tasksFromDb) { tasksFromDb.filter { it.task.isCompleted } }
    var localActive by remember(activeFromDb) { mutableStateOf(activeFromDb) }

    var showQuickAdd by remember { mutableStateOf(false) }
    var showEditList by remember { mutableStateOf(false) }
    var showMoveSheet by remember { mutableStateOf(false) }
    var topMenuExpanded by remember { mutableStateOf(false) }
    var showSaveAsTemplateDialog by remember { mutableStateOf(false) }
    var showDuplicateCaseDialog by remember { mutableStateOf(false) }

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
        headerCount = 1,
        keysProvider = { localActive.map { it.task.id } },
        onMove = { from, to ->
            if (from in localActive.indices && to in localActive.indices) {
                val mutable = localActive.toMutableList()
                val item = mutable.removeAt(from)
                mutable.add(to, item)
                localActive = mutable
            }
        },
        onDragEnd = {
            viewModel.reorderTasks(localActive.map { it.task.id })
        }
    )

    val currentList = listStats?.list

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    Text(
                        text = currentList?.title ?: terminology.list,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    if (currentList != null && !currentList.isSystem) {
                        IconButton(onClick = { showMoveSheet = true }) {
                            Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = terminology.moveList)
                        }
                        IconButton(onClick = { showEditList = true }) {
                            Icon(Icons.Outlined.Edit, contentDescription = "编辑")
                        }
                        Box {
                            IconButton(
                                onClick = { topMenuExpanded = true },
                                modifier = Modifier.testTag("list_more_menu_btn")
                            ) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = "更多操作")
                            }
                            DropdownMenu(
                                expanded = topMenuExpanded,
                                onDismissRequest = { topMenuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("保存为流程模板") },
                                    leadingIcon = { Icon(Icons.Outlined.AccountTree, contentDescription = null) },
                                    modifier = Modifier.testTag("list_menu_save_as_template"),
                                    onClick = {
                                        topMenuExpanded = false
                                        showSaveAsTemplateDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("复制当前${terminology.list}") },
                                    leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                                    modifier = Modifier.testTag("list_menu_duplicate_case"),
                                    onClick = {
                                        topMenuExpanded = false
                                        showDuplicateCaseDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(if (currentList.isArchived) "取消归档" else "归档${terminology.list}")
                                    },
                                    leadingIcon = {
                                        Icon(
                                            if (currentList.isArchived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        topMenuExpanded = false
                                        viewModel.setArchived(!currentList.isArchived)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("删除${terminology.list}") },
                                    leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                                    onClick = {
                                        topMenuExpanded = false
                                        viewModel.softDeleteCurrentList(onNavigateBack)
                                    }
                                )
                            }
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showQuickAdd = true }) {
                Icon(Icons.Outlined.Add, contentDescription = terminology.createTask)
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            listStats?.let { stats ->
                BreadcrumbBar(
                    segments = listOf(
                        BreadcrumbSegment("工作区", onClick = onOpenWorkspace),
                        BreadcrumbSegment(stats.groupName, onClick = { onOpenGroup(stats.list.groupId) }),
                        BreadcrumbSegment(stats.list.title)
                    )
                )
            }

            LazyColumn(
                state = lazyListState,
                modifier = Modifier
                    .fillMaxSize()
                    .dragContainer(dragDropState, enabled = localActive.size > 1),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "list_header") {
                    listStats?.let { stats ->
                        val total = stats.outstandingTaskCount + stats.completedTaskCount
                        val progress = if (total > 0) stats.completedTaskCount.toFloat() / total else 0f
                        val accent = Color(stats.list.colorHex ?: stats.groupColorHex)

                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (stats.list.description.isNotBlank()) {
                                    Text(
                                        text = stats.list.description,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                if (stats.list.notes.isNotBlank()) {
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = stats.list.notes,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "进度 ${stats.completedTaskCount}/$total",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (stats.list.isArchived) {
                                        Text(
                                            text = "已归档",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                }
                                if (total > 0) {
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(CircleShape),
                                        color = accent,
                                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AssistChip(
                                        onClick = { showQuickAdd = true },
                                        leadingIcon = { Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                        label = { Text(terminology.createTask) }
                                    )
                                    if (!stats.list.isSystem) {
                                        AssistChip(
                                            onClick = { showMoveSheet = true },
                                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                            label = { Text("移动至${terminology.group}") }
                                        )
                                        AssistChip(
                                            onClick = { showEditList = true },
                                            leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                            label = { Text("编辑") }
                                        )
                                        AssistChip(
                                            onClick = { viewModel.setArchived(!stats.list.isArchived) },
                                            leadingIcon = {
                                                Icon(
                                                    if (stats.list.isArchived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            },
                                            label = { Text(if (stats.list.isArchived) "取消归档" else "归档") }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (localActive.isEmpty() && completedTasks.isEmpty()) {
                    item(key = "empty_tasks") {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = terminology.emptyListHint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(24.dp)
                            )
                        }
                    }
                }

                itemsIndexed(
                    items = localActive,
                    key = { _, item -> item.task.id }
                ) { _, item ->
                    DraggableItem(
                        itemKey = item.task.id,
                        dragDropState = dragDropState
                    ) { isDragging ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TaskItemCard(
                                item = item,
                                todayIso = todayIso,
                                onToggleComplete = { checked -> viewModel.setTaskCompleted(item.task.id, checked) },
                                onClick = { onOpenTask(item.task.id) },
                                showDragHandle = true,
                                onToggleMyDay = {
                                    viewModel.toggleTaskMyDay(item.task.id, item.task.myDayDate == todayIso)
                                },
                                isDragging = isDragging,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { viewModel.softDeleteTask(item.task.id, item.task.title) }
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "删除${terminology.task}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                )
                            }
                        }
                    }
                }

                if (completedTasks.isNotEmpty()) {
                    item(key = "completed_header") {
                        Text(
                            text = "已完成 (${completedTasks.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }

                    itemsIndexed(
                        items = completedTasks,
                        key = { _, item -> "done_${item.task.id}" }
                    ) { _, item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TaskItemCard(
                                item = item,
                                todayIso = todayIso,
                                onToggleComplete = { checked -> viewModel.setTaskCompleted(item.task.id, checked) },
                                onClick = { onOpenTask(item.task.id) },
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { viewModel.softDeleteTask(item.task.id, item.task.title) }
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "删除${terminology.task}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showQuickAdd) {
        QuickAddTaskSheet(
            onDismiss = { showQuickAdd = false },
            onConfirm = { title, desc, dueDate, priority, addToMyDay ->
                viewModel.createTask(title, desc, dueDate, priority, addToMyDay)
                showQuickAdd = false
            }
        )
    }

    if (showEditList && currentList != null) {
        ListEditorDialog(
            title = "编辑${terminology.list}",
            initialTitle = currentList.title,
            initialDescription = currentList.description,
            initialNotes = currentList.notes,
            initialColorHex = currentList.colorHex ?: listStats?.groupColorHex ?: MonitumColors.SwatchColors.first(),
            initialIconKey = currentList.iconKey,
            onDismiss = { showEditList = false },
            onConfirm = { title, desc, notes, colorHex, iconKey ->
                viewModel.updateList(title, desc, notes, colorHex, iconKey)
                showEditList = false
            }
        )
    }

    if (showMoveSheet && currentList != null) {
        MoveListSheet(
            listTitle = currentList.title,
            currentGroupId = currentList.groupId,
            groups = allGroups.filter { !it.isSystem },
            onDismiss = { showMoveSheet = false },
            onSelectTargetGroup = { target ->
                viewModel.moveListToGroup(target.id, target.name)
                showMoveSheet = false
            }
        )
    }

    if (showSaveAsTemplateDialog && currentList != null) {
        SaveAsTemplateDialog(
            initialName = "${currentList.title} - 流程模板",
            initialDescription = currentList.description,
            taskCount = tasksFromDb.size,
            onDismiss = { showSaveAsTemplateDialog = false },
            onConfirm = { name, description ->
                viewModel.saveCurrentCaseAsTemplate(name, description) { templateId ->
                    showSaveAsTemplateDialog = false
                    onOpenTemplateDetail(templateId)
                }
            }
        )
    }

    if (showDuplicateCaseDialog && currentList != null) {
        DuplicateCaseDialog(
            sourceTitle = currentList.title,
            currentGroupId = currentList.groupId,
            groups = allGroups,
            onDismiss = { showDuplicateCaseDialog = false },
            onConfirm = { newTitle, targetGroupId ->
                viewModel.duplicateCurrentCase(newTitle, targetGroupId) { createdListId ->
                    showDuplicateCaseDialog = false
                    onOpenList(createdListId)
                }
            }
        )
    }
}
