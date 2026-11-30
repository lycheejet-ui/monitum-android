package com.monitum.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monitum.app.data.local.entity.CloudSyncState
import com.monitum.app.data.local.entity.GroupEntity
import com.monitum.app.data.local.entity.GroupWithStats
import com.monitum.app.data.local.entity.ListWithStats
import com.monitum.app.data.preferences.DriveAuthState
import com.monitum.app.ui.components.CreateCaseSheet
import com.monitum.app.ui.components.DraggableItem
import com.monitum.app.ui.components.GroupEditorDialog
import com.monitum.app.ui.components.GroupMigrationDialog
import com.monitum.app.ui.components.MonitumIcons
import com.monitum.app.ui.components.dragContainer
import com.monitum.app.ui.components.rememberDragDropState
import com.monitum.app.ui.theme.LocalMonitumExtendedColors
import com.monitum.app.ui.theme.LocalTerminology
import com.monitum.app.ui.viewmodel.UiEvent
import com.monitum.app.ui.viewmodel.WorkspaceViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(
    viewModel: WorkspaceViewModel,
    onQuickAddTask: () -> Unit,
    onOpenGroup: (String) -> Unit,
    onOpenList: (String) -> Unit,
    onOpenArchive: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenBackup: () -> Unit = {},
    onOpenTemplates: () -> Unit = {},
    onOpenSettings: () -> Unit
) {
    val terminology = LocalTerminology.current
    val extColors = LocalMonitumExtendedColors.current
    val groupsFromDb by viewModel.groupsWithStats.collectAsState()
    val allActiveLists by viewModel.allActiveLists.collectAsState()
    val listsByGroup by viewModel.activeListsByGroup.collectAsState()
    val workflowTemplates by viewModel.workflowTemplates.collectAsState()
    val syncState by viewModel.backupSyncState.collectAsState()
    val prefs by viewModel.userPreferences.collectAsState()

    var localGroups by remember(groupsFromDb) { mutableStateOf(groupsFromDb) }
    val snackbarHostState = remember { SnackbarHostState() }

    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<GroupEntity?>(null) }
    var quickAddListGroupId by remember { mutableStateOf<String?>(null) }
    var migrationPrompt by remember { mutableStateOf<UiEvent.RequireGroupMigration?>(null) }
    var topMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is UiEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is UiEvent.RequireGroupMigration -> migrationPrompt = event
                is UiEvent.ShowUndoSnackbar -> snackbarHostState.showSnackbar(event.message)
            }
        }
    }

    val lazyListState = rememberLazyListState()
    val dragDropState = rememberDragDropState(
        listState = lazyListState,
        headerCount = 1,
        keysProvider = { localGroups.map { it.group.id } },
        onMove = { from, to ->
            if (from in localGroups.indices && to in localGroups.indices) {
                val mutable = localGroups.toMutableList()
                val item = mutable.removeAt(from)
                mutable.add(to, item)
                localGroups = mutable
            }
        },
        onDragEnd = {
            viewModel.reorderGroups(localGroups.map { it.group.id })
        }
    )

    val totalLists = localGroups.sumOf { it.listCount }
    val totalOutstanding = localGroups.sumOf { it.outstandingTaskCount }
    val totalOverdue = localGroups.sumOf { it.overdueTaskCount }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "MONITUM",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "工作区 · 四层任务视图",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    val effectiveSyncState = when {
                        syncState != null -> syncState!!.parsedSyncState
                        prefs.driveAccountEmail.isNullOrBlank() || prefs.driveAuthState != DriveAuthState.AUTHORIZED ->
                            CloudSyncState.NOT_CONFIGURED
                        else -> CloudSyncState.SYNCHRONIZED
                    }
                    val (backupIcon, backupTint, backupDesc) = when (effectiveSyncState) {
                        CloudSyncState.SYNCHRONIZED ->
                            Triple(Icons.Outlined.CloudDone, extColors.synchronized, "云端备份已同步")
                        CloudSyncState.PENDING_UPLOAD ->
                            Triple(Icons.Outlined.CloudUpload, extColors.pending, "有变更等待自动备份")
                        CloudSyncState.UPLOADING ->
                            Triple(Icons.Outlined.CloudUpload, MaterialTheme.colorScheme.primary, "正在上传云端备份")
                        CloudSyncState.OFFLINE_PENDING ->
                            Triple(Icons.Outlined.CloudQueue, MaterialTheme.colorScheme.onSurfaceVariant, "离线待同步")
                        CloudSyncState.NEEDS_AUTH,
                        CloudSyncState.ERROR ->
                            Triple(Icons.Outlined.ErrorOutline, extColors.overdue, "云端备份需要关注")
                        CloudSyncState.NEEDS_PASSWORD ->
                            Triple(Icons.Outlined.ErrorOutline, extColors.pending, "需设置备份密码")
                        CloudSyncState.NOT_CONFIGURED ->
                            Triple(Icons.Outlined.CloudOff, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f), "数据保护与云端备份")
                    }
                    IconButton(
                        onClick = onOpenBackup,
                        modifier = Modifier.testTag("workspace_backup_status_indicator")
                    ) {
                        Icon(
                            imageVector = backupIcon,
                            contentDescription = backupDesc,
                            tint = backupTint
                        )
                    }
                    IconButton(
                        onClick = onOpenTemplates,
                        modifier = Modifier.testTag("workspace_templates_btn")
                    ) {
                        Icon(Icons.Outlined.AccountTree, contentDescription = "流程模板")
                    }
                    IconButton(onClick = { showCreateGroupDialog = true }) {
                        Icon(Icons.Outlined.CreateNewFolder, contentDescription = terminology.createGroup)
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "设置")
                    }
                    Box {
                        IconButton(onClick = { topMenuExpanded = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "更多")
                        }
                        DropdownMenu(
                            expanded = topMenuExpanded,
                            onDismissRequest = { topMenuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("流程模板库") },
                                leadingIcon = { Icon(Icons.Outlined.AccountTree, contentDescription = null) },
                                onClick = {
                                    topMenuExpanded = false
                                    onOpenTemplates()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("已归档") },
                                leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                                onClick = {
                                    topMenuExpanded = false
                                    onOpenArchive()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("回收站") },
                                leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                                onClick = {
                                    topMenuExpanded = false
                                    onOpenTrash()
                                }
                            )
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
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .dragContainer(dragDropState, enabled = localGroups.size > 1),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "workspace_summary") {
                WorkspaceMetricsStrip(
                    listLabel = terminology.list,
                    taskLabel = terminology.task,
                    totalLists = totalLists,
                    totalOutstanding = totalOutstanding,
                    totalOverdue = totalOverdue
                )
            }

            if (localGroups.isEmpty()) {
                item(key = "empty_groups") {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "暂无${terminology.group}",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "点击右下角「+」创建第一个${terminology.group}，建立你的四层工作流。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = localGroups,
                    key = { _, item -> item.group.id }
                ) { _, item ->
                    DraggableItem(
                        itemKey = item.group.id,
                        dragDropState = dragDropState
                    ) { isDragging ->
                        GroupDashboardCard(
                            stats = item,
                            previewLists = listsByGroup[item.group.id].orEmpty(),
                            isDragging = isDragging,
                            onToggleExpand = {
                                viewModel.toggleExpanded(item.group.id, item.group.isExpanded)
                            },
                            onOpenGroup = { onOpenGroup(item.group.id) },
                            onOpenList = onOpenList,
                            onQuickAddList = { quickAddListGroupId = item.group.id },
                            onEditGroup = { editingGroup = item.group },
                            onDeleteGroup = { viewModel.deleteGroup(item.group) }
                        )
                    }
                }
            }
        }
    }

    if (showCreateGroupDialog) {
        GroupEditorDialog(
            title = terminology.createGroup,
            onDismiss = { showCreateGroupDialog = false },
            onConfirm = { name, colorHex, iconKey ->
                viewModel.createGroup(name, colorHex, iconKey)
                showCreateGroupDialog = false
            }
        )
    }

    editingGroup?.let { target ->
        GroupEditorDialog(
            title = "编辑${terminology.group}",
            initialName = target.name,
            initialColorHex = target.colorHex,
            initialIconKey = target.iconKey,
            onDismiss = { editingGroup = null },
            onConfirm = { name, colorHex, iconKey ->
                viewModel.updateGroup(target.id, name, colorHex, iconKey)
                editingGroup = null
            }
        )
    }

    quickAddListGroupId?.let { targetGroupId ->
        CreateCaseSheet(
            groups = localGroups.map { it.group },
            activeLists = allActiveLists,
            templates = workflowTemplates,
            observeTemplateDetail = viewModel::observeTemplateDetail,
            initialGroupId = targetGroupId,
            onDismiss = { quickAddListGroupId = null },
            onCreateBlank = { groupId, title, desc, notes, colorHex, iconKey ->
                viewModel.createListInGroup(groupId, title, desc, notes, colorHex, iconKey) { createdId ->
                    quickAddListGroupId = null
                    onOpenList(createdId)
                }
            },
            onCreateFromTemplate = { templateId, groupId, caseTitle, desc, notes, colorHex, iconKey ->
                viewModel.createCaseFromTemplate(
                    templateId = templateId,
                    targetGroupId = groupId,
                    caseTitle = caseTitle,
                    caseDescription = desc,
                    notes = notes,
                    colorHex = colorHex,
                    iconKey = iconKey
                ) { createdId ->
                    quickAddListGroupId = null
                    onOpenList(createdId)
                }
            },
            onDuplicateList = { sourceListId, groupId, newTitle ->
                viewModel.duplicateCaseList(sourceListId, newTitle, groupId) { createdId ->
                    quickAddListGroupId = null
                    onOpenList(createdId)
                }
            }
        )
    }

    migrationPrompt?.let { prompt ->
        GroupMigrationDialog(
            sourceGroupName = prompt.groupName,
            listCount = prompt.listCount,
            targetGroups = localGroups.map { it.group }.filter { it.id != prompt.groupId && !it.isSystem },
            onDismiss = { migrationPrompt = null },
            onConfirmMigrateAndDelete = { targetId ->
                viewModel.migrateAndDeleteGroup(prompt.groupId, targetId)
                migrationPrompt = null
            }
        )
    }
}

@Composable
private fun WorkspaceMetricsStrip(
    listLabel: String,
    taskLabel: String,
    totalLists: Int,
    totalOutstanding: Int,
    totalOverdue: Int
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MetricChipCard("活跃$listLabel", totalLists.toString(), false, Modifier.weight(1f))
        MetricChipCard("待办$taskLabel", totalOutstanding.toString(), false, Modifier.weight(1f))
        MetricChipCard("已逾期", totalOverdue.toString(), totalOverdue > 0, Modifier.weight(1f))
    }
}

@Composable
private fun MetricChipCard(
    label: String,
    value: String,
    isWarning: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = if (isWarning) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isWarning) MaterialTheme.colorScheme.error.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = if (isWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun GroupDashboardCard(
    stats: GroupWithStats,
    previewLists: List<ListWithStats>,
    isDragging: Boolean,
    onToggleExpand: () -> Unit,
    onOpenGroup: () -> Unit,
    onOpenList: (String) -> Unit,
    onQuickAddList: () -> Unit,
    onEditGroup: () -> Unit,
    onDeleteGroup: () -> Unit
) {
    val terminology = LocalTerminology.current
    val group = stats.group
    val totalTasks = stats.outstandingTaskCount + stats.completedTaskCount
    val progress = if (totalTasks > 0) stats.completedTaskCount.toFloat() / totalTasks else 0f
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = when {
            isDragging -> MaterialTheme.colorScheme.surfaceContainerHigh
            group.isSystem -> MaterialTheme.colorScheme.surfaceContainerLow
            else -> MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        tonalElevation = if (isDragging) 3.dp else 0.dp,
        shadowElevation = if (isDragging) 5.dp else 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenGroup)
                    .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(group.colorHex).copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = MonitumIcons.fromKey(group.iconKey),
                        contentDescription = null,
                        tint = Color(group.colorHex),
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${stats.listCount} ${terminology.list} · ${stats.outstandingTaskCount} 待办" +
                            if (stats.overdueTaskCount > 0) " · ${stats.overdueTaskCount} 逾期" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (stats.overdueTaskCount > 0) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                IconButton(onClick = onToggleExpand) {
                    Icon(
                        imageVector = if (group.isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = if (group.isExpanded) "折叠" else "展开"
                    )
                }

                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "操作")
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(terminology.createList) },
                            onClick = {
                                menuExpanded = false
                                onQuickAddList()
                            }
                        )
                        if (!group.isSystem) {
                            DropdownMenuItem(
                                text = { Text("编辑${terminology.group}") },
                                onClick = {
                                    menuExpanded = false
                                    onEditGroup()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("删除${terminology.group}") },
                                onClick = {
                                    menuExpanded = false
                                    onDeleteGroup()
                                }
                            )
                        }
                    }
                }
            }

            if (totalTasks > 0) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .height(4.dp)
                        .clip(CircleShape),
                    color = Color(group.colorHex),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
            }

            AnimatedVisibility(visible = group.isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    Spacer(modifier = Modifier.height(6.dp))
                    if (previewLists.isEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "暂无${terminology.list}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = onQuickAddList) {
                                Text("+ ${terminology.createList}")
                            }
                        }
                    } else {
                        previewLists.take(4).forEach { listStats ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenList(listStats.list.id) }
                                    .padding(vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = MonitumIcons.fromKey(listStats.list.iconKey),
                                    contentDescription = null,
                                    tint = Color(listStats.list.colorHex ?: group.colorHex),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = listStats.list.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${listStats.outstandingTaskCount} 待办",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (listStats.overdueTaskCount > 0) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                        if (previewLists.size > 4) {
                            TextButton(
                                onClick = onOpenGroup,
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text("查看全部 ${previewLists.size} 个${terminology.list} ›")
                            }
                        }
                    }
                }
            }
        }
    }
}
