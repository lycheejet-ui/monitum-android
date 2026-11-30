package com.monitum.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Unarchive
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monitum.app.data.local.entity.CaseListEntity
import com.monitum.app.data.local.entity.ListWithStats
import com.monitum.app.ui.components.BreadcrumbBar
import com.monitum.app.ui.components.BreadcrumbSegment
import com.monitum.app.ui.components.CreateCaseSheet
import com.monitum.app.ui.components.DraggableItem
import com.monitum.app.ui.components.GroupEditorDialog
import com.monitum.app.ui.components.ListEditorDialog
import com.monitum.app.ui.components.MonitumIcons
import com.monitum.app.ui.components.MoveListSheet
import com.monitum.app.ui.components.dragContainer
import com.monitum.app.ui.components.rememberDragDropState
import com.monitum.app.ui.theme.LocalTerminology
import com.monitum.app.ui.theme.MonitumColors
import com.monitum.app.ui.viewmodel.GroupViewModel
import com.monitum.app.ui.viewmodel.UiEvent
import com.monitum.app.util.DateTimeUtils
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupScreen(
    viewModel: GroupViewModel,
    onQuickAddTask: () -> Unit,
    onNavigateBack: () -> Unit,
    onOpenList: (String) -> Unit
) {
    val terminology = LocalTerminology.current
    val group by viewModel.group.collectAsState()
    val allGroups by viewModel.allGroups.collectAsState()
    val allLists by viewModel.lists.collectAsState()
    val allActiveLists by viewModel.allActiveLists.collectAsState()
    val workflowTemplates by viewModel.workflowTemplates.collectAsState()

    val activeFromDb = remember(allLists) { allLists.filter { !it.list.isArchived } }
    val archivedLists = remember(allLists) { allLists.filter { it.list.isArchived } }
    var localActive by remember(activeFromDb) { mutableStateOf(activeFromDb) }

    var showCreateList by remember { mutableStateOf(false) }
    var showEditGroup by remember { mutableStateOf(false) }
    var editingList by remember { mutableStateOf<CaseListEntity?>(null) }
    var movingList by remember { mutableStateOf<CaseListEntity?>(null) }
    var showArchivedSection by remember { mutableStateOf(false) }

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
        headerCount = 0,
        keysProvider = { localActive.map { it.list.id } },
        onMove = { from, to ->
            if (from in localActive.indices && to in localActive.indices) {
                val mutable = localActive.toMutableList()
                val item = mutable.removeAt(from)
                mutable.add(to, item)
                localActive = mutable
            }
        },
        onDragEnd = {
            viewModel.reorderActiveLists(localActive.map { it.list.id })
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
                title = {
                    Text(
                        text = group?.name ?: terminology.group,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    IconButton(onClick = { showCreateList = true }) {
                        Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, contentDescription = terminology.createList)
                    }
                    if (group != null && !group!!.isSystem) {
                        IconButton(onClick = { showEditGroup = true }) {
                            Icon(Icons.Outlined.Edit, contentDescription = "编辑${terminology.group}")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onQuickAddTask) {
                Icon(Icons.Outlined.Add, contentDescription = terminology.createTask)
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            BreadcrumbBar(
                segments = listOf(
                    BreadcrumbSegment("工作区", onClick = onNavigateBack),
                    BreadcrumbSegment(group?.name ?: terminology.group)
                )
            )

            LazyColumn(
                state = lazyListState,
                modifier = Modifier
                    .fillMaxSize()
                    .dragContainer(dragDropState, enabled = localActive.size > 1),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (localActive.isEmpty() && archivedLists.isEmpty()) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = terminology.emptyGroupHint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(24.dp)
                            )
                        }
                    }
                }

                itemsIndexed(
                    items = localActive,
                    key = { _, item -> item.list.id }
                ) { _, stats ->
                    DraggableItem(
                        itemKey = stats.list.id,
                        dragDropState = dragDropState
                    ) { isDragging ->
                        ListSummaryCard(
                            stats = stats,
                            isDragging = isDragging,
                            onClick = { onOpenList(stats.list.id) },
                            onMove = { movingList = stats.list },
                            onEdit = { editingList = stats.list },
                            onToggleArchive = { viewModel.setListArchived(stats.list.id, true) },
                            onDelete = { viewModel.softDeleteList(stats.list) }
                        )
                    }
                }

                if (archivedLists.isNotEmpty()) {
                    item(key = "archived_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showArchivedSection = !showArchivedSection }
                                .padding(top = 8.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (showArchivedSection) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "已归档 (${archivedLists.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (showArchivedSection) {
                        itemsIndexed(
                            items = archivedLists,
                            key = { _, item -> "archived_${item.list.id}" }
                        ) { _, stats ->
                            ListSummaryCard(
                                stats = stats,
                                isDragging = false,
                                onClick = { onOpenList(stats.list.id) },
                                onMove = { movingList = stats.list },
                                onEdit = { editingList = stats.list },
                                onToggleArchive = { viewModel.setListArchived(stats.list.id, false) },
                                onDelete = { viewModel.softDeleteList(stats.list) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateList) {
        CreateCaseSheet(
            groups = allGroups,
            activeLists = allActiveLists,
            templates = workflowTemplates,
            observeTemplateDetail = viewModel::observeTemplateDetail,
            initialGroupId = group?.id,
            onDismiss = { showCreateList = false },
            onCreateBlank = { _, title, desc, notes, colorHex, iconKey ->
                viewModel.createList(title, desc, notes, colorHex, iconKey) { createdId ->
                    showCreateList = false
                    onOpenList(createdId)
                }
            },
            onCreateFromTemplate = { templateId, targetGroupId, caseTitle, desc, notes, colorHex, iconKey ->
                viewModel.createCaseFromTemplate(
                    templateId = templateId,
                    targetGroupId = targetGroupId,
                    caseTitle = caseTitle,
                    caseDescription = desc,
                    notes = notes,
                    colorHex = colorHex,
                    iconKey = iconKey
                ) { createdId ->
                    showCreateList = false
                    onOpenList(createdId)
                }
            },
            onDuplicateList = { sourceListId, targetGroupId, newTitle ->
                viewModel.duplicateCaseList(sourceListId, newTitle, targetGroupId) { createdId ->
                    showCreateList = false
                    onOpenList(createdId)
                }
            }
        )
    }

    if (showEditGroup && group != null) {
        val current = group!!
        GroupEditorDialog(
            title = "编辑${terminology.group}",
            initialName = current.name,
            initialColorHex = current.colorHex,
            initialIconKey = current.iconKey,
            onDismiss = { showEditGroup = false },
            onConfirm = { name, colorHex, iconKey ->
                viewModel.updateGroup(name, colorHex, iconKey)
                showEditGroup = false
            }
        )
    }

    editingList?.let { target ->
        ListEditorDialog(
            title = "编辑${terminology.list}",
            initialTitle = target.title,
            initialDescription = target.description,
            initialNotes = target.notes,
            initialColorHex = target.colorHex ?: group?.colorHex ?: MonitumColors.SwatchColors.first(),
            initialIconKey = target.iconKey,
            onDismiss = { editingList = null },
            onConfirm = { title, desc, notes, colorHex, iconKey ->
                viewModel.updateList(target.id, title, desc, notes, colorHex, iconKey)
                editingList = null
            }
        )
    }

    movingList?.let { target ->
        MoveListSheet(
            listTitle = target.title,
            currentGroupId = target.groupId,
            groups = allGroups.filter { !it.isSystem },
            onDismiss = { movingList = null },
            onSelectTargetGroup = { destination ->
                viewModel.moveListToGroup(target.id, destination.id, destination.name)
                movingList = null
            }
        )
    }
}

@Composable
private fun ListSummaryCard(
    stats: ListWithStats,
    isDragging: Boolean,
    onClick: () -> Unit,
    onMove: () -> Unit,
    onEdit: () -> Unit,
    onToggleArchive: () -> Unit,
    onDelete: () -> Unit
) {
    val terminology = LocalTerminology.current
    val list = stats.list
    val total = stats.outstandingTaskCount + stats.completedTaskCount
    val progress = if (total > 0) stats.completedTaskCount.toFloat() / total else 0f
    val accent = Color(list.colorHex ?: stats.groupColorHex)
    var menuOpen by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = if (isDragging) 3.dp else 0.dp,
        shadowElevation = if (isDragging) 4.dp else 0.dp
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = MonitumIcons.fromKey(list.iconKey),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = list.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (list.description.isNotBlank()) {
                        Text(
                            text = list.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (!list.isArchived) {
                    Icon(
                        imageVector = Icons.Outlined.DragIndicator,
                        contentDescription = "长按拖拽排序",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.size(20.dp)
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "操作")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (!list.isSystem) {
                            DropdownMenuItem(
                                text = { Text(terminology.moveList) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onMove()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("编辑") },
                            leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onEdit()
                            }
                        )
                        if (!list.isSystem) {
                            DropdownMenuItem(
                                text = { Text(if (list.isArchived) "取消归档" else "归档") },
                                leadingIcon = {
                                    Icon(
                                        if (list.isArchived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    onToggleArchive()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("删除") },
                                leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onDelete()
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${stats.completedTaskCount}/$total 已完成 · ${stats.outstandingTaskCount} 待办",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!stats.nextDeadline.isNullOrBlank()) {
                        Text(
                            text = "最近截止 ${DateTimeUtils.formatShortDate(stats.nextDeadline)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (stats.overdueTaskCount > 0) {
                        Text(
                            text = "${stats.overdueTaskCount} 逾期",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            if (total > 0) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = accent,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }
        }
    }
}
