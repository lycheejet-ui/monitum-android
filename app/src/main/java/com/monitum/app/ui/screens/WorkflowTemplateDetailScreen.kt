package com.monitum.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.data.local.entity.TemplateSubtaskDraft
import com.monitum.app.data.local.entity.WorkflowTemplateSummary
import com.monitum.app.data.local.entity.WorkflowTemplateTaskWithSubtasks
import com.monitum.app.domain.WorkflowBatchParser
import com.monitum.app.ui.components.CaseCreateMode
import com.monitum.app.ui.components.CreateCaseSheet
import com.monitum.app.ui.components.DraggableItem
import com.monitum.app.ui.components.PriorityBadge
import com.monitum.app.ui.components.PrioritySelectorRow
import com.monitum.app.ui.components.dragContainer
import com.monitum.app.ui.components.rememberDragDropState
import com.monitum.app.ui.theme.LocalMonitumExtendedColors
import com.monitum.app.ui.theme.LocalTerminology
import com.monitum.app.ui.viewmodel.UiEvent
import com.monitum.app.ui.viewmodel.WorkflowTemplateDetailViewModel
import kotlinx.coroutines.flow.flowOf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkflowTemplateDetailScreen(
    viewModel: WorkflowTemplateDetailViewModel,
    onNavigateBack: () -> Unit,
    onOpenCreatedList: (String) -> Unit,
    onOpenDuplicatedTemplate: (String) -> Unit
) {
    val terminology = LocalTerminology.current
    val detail by viewModel.detail.collectAsState()
    val groups by viewModel.groups.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    var quickStepTitle by remember { mutableStateOf("") }
    var showBatchAddSheet by remember { mutableStateOf(false) }
    var showEditMetaDialog by remember { mutableStateOf(false) }
    var showApplySheet by remember { mutableStateOf(false) }
    var showDeleteTemplateDialog by remember { mutableStateOf(false) }
    var topMenuExpanded by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<WorkflowTemplateTaskWithSubtasks?>(null) }

    val expandedTaskIds = remember { mutableStateListOf<String>() }
    val localTasks = remember { mutableStateListOf<WorkflowTemplateTaskWithSubtasks>() }

    LaunchedEffect(detail?.tasks) {
        val incoming = detail?.tasks.orEmpty()
        localTasks.clear()
        localTasks.addAll(incoming)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            if (event is UiEvent.ShowMessage) {
                snackbarHostState.showSnackbar(event.message)
            }
        }
    }

    val lazyListState = rememberLazyListState()
    val dragDropState = rememberDragDropState(
        listState = lazyListState,
        headerCount = 1,
        keysProvider = { localTasks.map { it.task.id } },
        onMove = { fromIndex, toIndex ->
            if (fromIndex in localTasks.indices && toIndex in localTasks.indices) {
                val moved = localTasks.removeAt(fromIndex)
                localTasks.add(toIndex, moved)
            }
        },
        onDragEnd = {
            if (localTasks.isNotEmpty()) {
                viewModel.reorderTasks(localTasks.map { it.task.id })
            }
        }
    )

    val template = detail?.template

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
                        text = template?.name ?: "流程模板",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    if (template != null) {
                        IconButton(
                            onClick = { showBatchAddSheet = true },
                            modifier = Modifier.testTag("template_detail_batch_add_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, contentDescription = "批量添加步骤")
                        }
                        IconButton(
                            onClick = { showApplySheet = true },
                            enabled = !template.isArchived,
                            modifier = Modifier.testTag("template_detail_apply_btn")
                        ) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = "套用模板创建")
                        }
                        Box {
                            IconButton(onClick = { topMenuExpanded = true }) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = "更多操作")
                            }
                            androidx.compose.material3.DropdownMenu(
                                expanded = topMenuExpanded,
                                onDismissRequest = { topMenuExpanded = false }
                            ) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("编辑模板名称与说明") },
                                    leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                                    onClick = {
                                        topMenuExpanded = false
                                        showEditMetaDialog = true
                                    }
                                )
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("复制模板") },
                                    leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                                    onClick = {
                                        topMenuExpanded = false
                                        viewModel.duplicateTemplate(onOpenDuplicatedTemplate)
                                    }
                                )
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(if (template.isArchived) "恢复模板" else "归档模板") },
                                    leadingIcon = {
                                        Icon(
                                            if (template.isArchived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        topMenuExpanded = false
                                        viewModel.setArchived(!template.isArchived)
                                    }
                                )
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("删除模板") },
                                    leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                                    onClick = {
                                        topMenuExpanded = false
                                        showDeleteTemplateDialog = true
                                    }
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .dragContainer(dragDropState, enabled = localTasks.size > 1),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "template_detail_header") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    template?.let { tpl ->
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "版本 v${tpl.version} · 共 ${localTasks.size} 项步骤",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "已复用 ${tpl.usageCount} 次",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (tpl.description.isNotBlank()) {
                                    Text(
                                        text = tpl.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "长按步骤卡片可拖拽调整顺序；点击步骤可编辑详情、指令与子任务。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = quickStepTitle,
                            onValueChange = { quickStepTitle = it },
                            label = { Text("快速添加步骤") },
                            placeholder = { Text("输入步骤标题...") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("template_quick_step_input")
                        )
                        Button(
                            onClick = {
                                viewModel.addQuickTask(quickStepTitle)
                                quickStepTitle = ""
                            },
                            enabled = quickStepTitle.trim().isNotEmpty(),
                            modifier = Modifier.testTag("template_quick_step_add_btn")
                        ) {
                            Text("添加")
                        }
                    }
                }
            }

            if (localTasks.isEmpty()) {
                item(key = "template_empty_steps") {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("当前模板暂无步骤", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "可在上方快速添加单步，或点击右上角批量录入多行 / 「→」流程。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = localTasks,
                    key = { _, item -> item.task.id }
                ) { index, item ->
                    val isExpanded = item.task.id in expandedTaskIds
                    DraggableItem(
                        itemKey = item.task.id,
                        dragDropState = dragDropState
                    ) { isDragging ->
                        TemplateStepCard(
                            index = index,
                            item = item,
                            isDragging = isDragging,
                            isExpanded = isExpanded,
                            onToggleExpand = {
                                if (isExpanded) expandedTaskIds.remove(item.task.id) else expandedTaskIds.add(item.task.id)
                            },
                            onEdit = { editingTask = item },
                            onDelete = { viewModel.deleteTask(item.task.id, item.task.title) }
                        )
                    }
                }
            }
        }
    }

    if (showBatchAddSheet) {
        BatchAddStepsSheet(
            existingTasks = localTasks,
            onDismiss = { showBatchAddSheet = false },
            onConfirm = { rawInput, stripPrefixes, insertAfterTaskId ->
                viewModel.addBatchTasks(rawInput, stripPrefixes, insertAfterTaskId)
                showBatchAddSheet = false
            }
        )
    }

    editingTask?.let { target ->
        EditTemplateTaskSheet(
            taskWithSubtasks = target,
            onDismiss = { editingTask = null },
            onConfirm = { title, description, instructions, priority, offsetDays, subtaskDrafts ->
                viewModel.updateTaskAndSubtasks(
                    taskId = target.task.id,
                    title = title,
                    description = description,
                    instructions = instructions,
                    priority = priority,
                    defaultDueDateOffsetDays = offsetDays,
                    subtaskDrafts = subtaskDrafts
                )
                editingTask = null
            }
        )
    }

    if (showEditMetaDialog && template != null) {
        EditTemplateMetaDialog(
            initialName = template.name,
            initialDescription = template.description,
            onDismiss = { showEditMetaDialog = false },
            onConfirm = { name, desc ->
                viewModel.updateMeta(name, desc)
                showEditMetaDialog = false
            }
        )
    }

    if (showApplySheet && detail != null) {
        val loaded = detail!!
        val summary = WorkflowTemplateSummary(
            template = loaded.template,
            taskCount = loaded.tasks.size,
            subtaskCount = loaded.tasks.sumOf { it.subtasks.size }
        )
        CreateCaseSheet(
            groups = groups,
            activeLists = emptyList(),
            templates = listOf(summary),
            observeTemplateDetail = { id ->
                if (id == loaded.template.id) viewModel.detail else flowOf(null)
            },
            initialTemplateId = loaded.template.id,
            initialMode = CaseCreateMode.FROM_TEMPLATE,
            onDismiss = { showApplySheet = false },
            onCreateBlank = { _, _, _, _, _, _ -> showApplySheet = false },
            onCreateFromTemplate = { _, groupId, caseTitle, desc, notes, colorHex, iconKey ->
                viewModel.applyTemplateToNewCase(
                    targetGroupId = groupId,
                    caseTitle = caseTitle,
                    caseDescription = desc,
                    notes = notes,
                    colorHex = colorHex,
                    iconKey = iconKey
                ) { createdListId ->
                    showApplySheet = false
                    onOpenCreatedList(createdListId)
                }
            },
            onDuplicateList = { _, _, _ -> showApplySheet = false }
        )
    }

    if (showDeleteTemplateDialog && template != null) {
        AlertDialog(
            onDismissRequest = { showDeleteTemplateDialog = false },
            title = { Text("删除流程模板？") },
            text = {
                Text("将删除模板「${template.name}」，但不会影响任何已生成的${terminology.list}或任务。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteTemplateDialog = false
                        viewModel.deleteTemplate(onNavigateBack)
                    }
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteTemplateDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun TemplateStepCard(
    index: Int,
    item: WorkflowTemplateTaskWithSubtasks,
    isDragging: Boolean,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val extColors = LocalMonitumExtendedColors.current
    val task = item.task
    val hasDetails = task.description.isNotBlank() ||
        task.instructions.isNotBlank() ||
        item.subtasks.isNotEmpty()
    val priority = TaskPriority.fromLevel(task.priority)

    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = if (isDragging) 3.dp else 0.dp,
        shadowElevation = if (isDragging) 4.dp else 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.DragHandle,
                    contentDescription = "长按拖拽排序",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "${index + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = task.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        PriorityBadge(priority = priority)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (item.subtasks.isNotEmpty()) {
                            Text(
                                text = "${item.subtasks.size} 项子任务",
                                style = MaterialTheme.typography.labelSmall,
                                color = extColors.brandTint
                            )
                        }
                        task.defaultDueDateOffsetDays?.let { days ->
                            Text(
                                text = "默认期限：T+$days 天",
                                style = MaterialTheme.typography.labelSmall,
                                color = extColors.pending
                            )
                        }
                    }
                }

                if (hasDetails) {
                    IconButton(onClick = onToggleExpand) {
                        Icon(
                            imageVector = if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (isExpanded) "收起详情" else "展开详情"
                        )
                    }
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Outlined.Edit, contentDescription = "编辑步骤")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除步骤")
                }
            }

            if (isExpanded && hasDetails) {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                Column(
                    modifier = Modifier.padding(start = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (task.description.isNotBlank()) {
                        Text(
                            text = "说明：${task.description}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (task.instructions.isNotBlank()) {
                        Text(
                            text = "指引：${task.instructions}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    item.subtasks.forEachIndexed { subIdx, sub ->
                        Text(
                            text = "· ${subIdx + 1}. ${sub.title}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun BatchAddStepsSheet(
    existingTasks: List<WorkflowTemplateTaskWithSubtasks>,
    onDismiss: () -> Unit,
    onConfirm: (rawInput: String, stripPrefixes: Boolean, insertAfterTaskId: String?) -> Unit
) {
    val extColors = LocalMonitumExtendedColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var rawInput by remember { mutableStateOf("") }
    var stripPrefixes by remember { mutableStateOf(true) }
    var insertAfterTaskId by remember { mutableStateOf<String?>(null) }

    val parsed = remember(rawInput, stripPrefixes) {
        WorkflowBatchParser.parseTasks(rawInput, stripPrefixes)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("批量添加流程步骤", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = rawInput,
                onValueChange = { rawInput = it },
                label = { Text("流程步骤文本") },
                placeholder = { Text("每行一项，或用 → / -> / => 分隔：\n1. 签合同\n2. 交合同 → 交代理费") },
                minLines = 5,
                maxLines = 9,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("batch_add_steps_input")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "自动清除前缀（1.、1、、-、(1)）",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Switch(checked = stripPrefixes, onCheckedChange = { stripPrefixes = it })
            }

            if (existingTasks.isNotEmpty()) {
                Text("插入位置", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = insertAfterTaskId == null,
                        onClick = { insertAfterTaskId = null },
                        label = { Text("追加到末尾") }
                    )
                    existingTasks.forEachIndexed { idx, item ->
                        FilterChip(
                            selected = insertAfterTaskId == item.task.id,
                            onClick = { insertAfterTaskId = item.task.id },
                            label = {
                                Text(
                                    text = "${idx + 1}.${item.task.title} 之后",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            }

            if (parsed.items.isNotEmpty()) {
                Text(
                    text = "即将追加 ${parsed.items.size} 个步骤",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (parsed.duplicateTitles.isNotEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = extColors.pendingContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "检测到重复步骤名：${parsed.duplicateTitles.joinToString("、")}（已保留所有项，可在列表继续调整）",
                        style = MaterialTheme.typography.bodySmall,
                        color = extColors.pending,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = { onConfirm(rawInput, stripPrefixes, insertAfterTaskId) },
                    enabled = parsed.items.isNotEmpty(),
                    modifier = Modifier.testTag("batch_add_steps_confirm_btn")
                ) {
                    Text("确认添加 (${parsed.items.size})")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditTemplateTaskSheet(
    taskWithSubtasks: WorkflowTemplateTaskWithSubtasks,
    onDismiss: () -> Unit,
    onConfirm: (
        title: String,
        description: String,
        instructions: String,
        priority: TaskPriority,
        offsetDays: Int?,
        subtaskDrafts: List<TemplateSubtaskDraft>
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val task = taskWithSubtasks.task

    var title by remember(task.id) { mutableStateOf(task.title) }
    var description by remember(task.id) { mutableStateOf(task.description) }
    var instructions by remember(task.id) { mutableStateOf(task.instructions) }
    var priority by remember(task.id) { mutableStateOf(TaskPriority.fromLevel(task.priority)) }
    var enableOffset by remember(task.id) { mutableStateOf(task.defaultDueDateOffsetDays != null) }
    var offsetDaysText by remember(task.id) {
        mutableStateOf(task.defaultDueDateOffsetDays?.toString() ?: "3")
    }

    val drafts = remember(task.id) {
        mutableStateListOf<TemplateSubtaskDraft>().apply {
            addAll(taskWithSubtasks.subtasks.map { TemplateSubtaskDraft(title = it.title, description = it.description) })
        }
    }
    var newSubtaskTitle by remember { mutableStateOf("") }
    var showBatchSubtasks by remember { mutableStateOf(false) }
    var batchSubtaskRaw by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("编辑步骤详情与子任务", style = MaterialTheme.typography.titleLarge)

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("步骤标题") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("步骤说明（可选）") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = instructions,
                onValueChange = { instructions = it },
                label = { Text("操作指引（可选，将合并生成至任务详情）") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )

            Text("默认优先级", style = MaterialTheme.typography.labelLarge)
            PrioritySelectorRow(selected = priority, onSelect = { priority = it })

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("预设创建后相对截止天数", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "关闭则生成任务不设截止日期与提醒；开启将按创建日起第 N 天自动计算。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = enableOffset, onCheckedChange = { enableOffset = it })
                    }
                    if (enableOffset) {
                        OutlinedTextField(
                            value = offsetDaysText,
                            onValueChange = { raw ->
                                if (raw.all { it.isDigit() } && raw.length <= 4) {
                                    offsetDaysText = raw
                                }
                            },
                            label = { Text("创建后第 N 天截止（0 = 当天）") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("子任务列表（${drafts.size}）", style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { showBatchSubtasks = !showBatchSubtasks }) {
                    Text(if (showBatchSubtasks) "收起批量录入" else "批量录入子任务")
                }
            }

            if (showBatchSubtasks) {
                OutlinedTextField(
                    value = batchSubtaskRaw,
                    onValueChange = { batchSubtaskRaw = it },
                    label = { Text("多行或 → 分隔子任务") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = {
                            val parsed = WorkflowBatchParser.parseSubtasks(batchSubtaskRaw, stripListPrefixes = true)
                            drafts.addAll(parsed.items.map { TemplateSubtaskDraft(title = it) })
                            batchSubtaskRaw = ""
                            showBatchSubtasks = false
                        },
                        enabled = batchSubtaskRaw.isNotBlank()
                    ) {
                        Text("追加子任务")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newSubtaskTitle,
                    onValueChange = { newSubtaskTitle = it },
                    label = { Text("添加单个子任务") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        val trimmed = newSubtaskTitle.trim()
                        if (trimmed.isNotEmpty()) {
                            drafts.add(TemplateSubtaskDraft(title = trimmed))
                            newSubtaskTitle = ""
                        }
                    },
                    enabled = newSubtaskTitle.trim().isNotEmpty()
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "添加子任务")
                }
            }

            drafts.forEachIndexed { idx, sub ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${idx + 1}. ${sub.title}",
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (idx > 0) {
                            IconButton(
                                onClick = {
                                    val moved = drafts.removeAt(idx)
                                    drafts.add(idx - 1, moved)
                                }
                            ) {
                                Icon(Icons.Outlined.ArrowUpward, contentDescription = "上移", modifier = Modifier.size(18.dp))
                            }
                        }
                        if (idx < drafts.lastIndex) {
                            IconButton(
                                onClick = {
                                    val moved = drafts.removeAt(idx)
                                    drafts.add(idx + 1, moved)
                                }
                            ) {
                                Icon(Icons.Outlined.ArrowDownward, contentDescription = "下移", modifier = Modifier.size(18.dp))
                            }
                        }
                        IconButton(onClick = { drafts.removeAt(idx) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            val parsedOffset = if (enableOffset) offsetDaysText.toIntOrNull()?.coerceAtLeast(0) else null
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        onConfirm(
                            title.trim(),
                            description.trim(),
                            instructions.trim(),
                            priority,
                            parsedOffset,
                            drafts.toList()
                        )
                    },
                    enabled = title.trim().isNotEmpty() && (!enableOffset || parsedOffset != null)
                ) {
                    Text("保存步骤")
                }
            }
        }
    }
}

@Composable
private fun EditTemplateMetaDialog(
    initialName: String,
    initialDescription: String,
    onDismiss: () -> Unit,
    onConfirm: (name: String, description: String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var description by remember(initialDescription) { mutableStateOf(initialDescription) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑模板信息") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("模板名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("模板说明（可选）") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim(), description.trim()) },
                enabled = name.trim().isNotEmpty()
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
