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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monitum.app.data.local.entity.WorkflowTemplateEntity
import com.monitum.app.data.local.entity.WorkflowTemplateSummary
import com.monitum.app.domain.WorkflowBatchParser
import com.monitum.app.ui.components.CaseCreateMode
import com.monitum.app.ui.components.CreateCaseSheet
import com.monitum.app.ui.theme.LocalMonitumExtendedColors
import com.monitum.app.ui.theme.LocalTerminology
import com.monitum.app.ui.viewmodel.UiEvent
import com.monitum.app.ui.viewmodel.WorkflowTemplateListViewModel
import kotlinx.coroutines.flow.flowOf
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkflowTemplatesScreen(
    viewModel: WorkflowTemplateListViewModel,
    onNavigateBack: () -> Unit,
    onOpenTemplateDetail: (String) -> Unit,
    onOpenCreatedList: (String) -> Unit
) {
    val terminology = LocalTerminology.current
    val extColors = LocalMonitumExtendedColors.current
    val templates by viewModel.templates.collectAsState()
    val includeArchived by viewModel.includeArchived.collectAsState()
    val groups by viewModel.groups.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    var showCreateTemplateDialog by remember { mutableStateOf(false) }
    var previewTemplateId by remember { mutableStateOf<String?>(null) }
    var applyTemplateId by remember { mutableStateOf<String?>(null) }
    var deleteCandidate by remember { mutableStateOf<WorkflowTemplateEntity?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            if (event is UiEvent.ShowMessage) {
                snackbarHostState.showSnackbar(event.message)
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("流程模板库") },
                actions = {
                    IconButton(
                        onClick = { viewModel.setIncludeArchived(!includeArchived) },
                        modifier = Modifier.testTag("templates_toggle_archived")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Inventory2,
                            contentDescription = if (includeArchived) "隐藏已归档模板" else "显示已归档模板",
                            tint = if (includeArchived) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    IconButton(
                        onClick = { showCreateTemplateDialog = true },
                        modifier = Modifier.testTag("templates_top_add_btn")
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = "新建模板")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateTemplateDialog = true },
                modifier = Modifier.testTag("templates_fab_add")
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "新建流程模板")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "templates_intro") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AccountTree,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "一次定义标准步骤，多${terminology.list}一键复用",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "模板支持多行 / 「→」箭头批量录入，生成后的${terminology.list}彼此独立修改。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (templates.isEmpty()) {
                item(key = "templates_empty") {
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
                            Text(
                                text = if (includeArchived) "暂无流程模板" else "暂无活跃流程模板",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "点击右下角「+」新建模板，也可在任意${terminology.list}右上角菜单点击「保存为流程模板」。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(
                    items = templates,
                    key = { it.template.id }
                ) { summary ->
                    WorkflowTemplateCard(
                        summary = summary,
                        listLabel = terminology.list,
                        onOpenDetail = { onOpenTemplateDetail(summary.template.id) },
                        onPreview = { previewTemplateId = summary.template.id },
                        onApply = { applyTemplateId = summary.template.id },
                        onDuplicate = { viewModel.duplicateTemplate(summary.template.id) },
                        onToggleArchive = {
                            viewModel.setArchived(summary.template.id, !summary.template.isArchived)
                        },
                        onDelete = { deleteCandidate = summary.template }
                    )
                }
            }
        }
    }

    if (showCreateTemplateDialog) {
        CreateTemplateDialog(
            onDismiss = { showCreateTemplateDialog = false },
            onConfirm = { name, description, batchRawInput, stripPrefixes ->
                viewModel.createTemplate(
                    name = name,
                    description = description,
                    batchRawInput = batchRawInput,
                    stripPrefixes = stripPrefixes
                ) { createdId ->
                    showCreateTemplateDialog = false
                    onOpenTemplateDetail(createdId)
                }
            }
        )
    }

    previewTemplateId?.let { targetId ->
        val detailFlow = remember(targetId) { viewModel.observeTemplateDetail(targetId) }
        val detail by detailFlow.collectAsState(initial = null)
        detail?.let { loaded ->
            AlertDialog(
                onDismissRequest = { previewTemplateId = null },
                title = {
                    Text(
                        text = "${loaded.template.name}（v${loaded.template.version}）",
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (loaded.template.description.isNotBlank()) {
                            Text(
                                text = loaded.template.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider()
                        }
                        if (loaded.tasks.isEmpty()) {
                            Text(
                                text = "当前模板尚未添加步骤。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            loaded.tasks.forEachIndexed { idx, taskWithSub ->
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${idx + 1}. ${taskWithSub.task.title}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    if (taskWithSub.task.instructions.isNotBlank()) {
                                        Text(
                                            text = "指引：${taskWithSub.task.instructions}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (taskWithSub.subtasks.isNotEmpty()) {
                                        Text(
                                            text = "子任务：${taskWithSub.subtasks.joinToString(" / ") { it.title }}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = extColors.brandTint
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            previewTemplateId = null
                            applyTemplateId = loaded.template.id
                        }
                    ) {
                        Text("套用创建")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            previewTemplateId = null
                            onOpenTemplateDetail(loaded.template.id)
                        }
                    ) {
                        Text("编辑步骤")
                    }
                }
            )
        }
    }

    applyTemplateId?.let { targetId ->
        val activeTemplates = remember(templates) { templates.filter { !it.template.isArchived } }
        val pool = activeTemplates.ifEmpty { templates }
        CreateCaseSheet(
            groups = groups,
            activeLists = emptyList(),
            templates = pool,
            observeTemplateDetail = { id ->
                if (id.isBlank()) flowOf(null) else viewModel.observeTemplateDetail(id)
            },
            initialTemplateId = targetId,
            initialMode = CaseCreateMode.FROM_TEMPLATE,
            onDismiss = { applyTemplateId = null },
            onCreateBlank = { _, _, _, _, _, _ -> applyTemplateId = null },
            onCreateFromTemplate = { templateId, groupId, caseTitle, desc, notes, colorHex, iconKey ->
                viewModel.applyTemplateToNewCase(
                    templateId = templateId,
                    targetGroupId = groupId,
                    caseTitle = caseTitle,
                    caseDescription = desc,
                    notes = notes,
                    colorHex = colorHex,
                    iconKey = iconKey
                ) { createdListId ->
                    applyTemplateId = null
                    onOpenCreatedList(createdListId)
                }
            },
            onDuplicateList = { _, _, _ -> applyTemplateId = null }
        )
    }

    deleteCandidate?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("删除流程模板？") },
            text = {
                Text("将删除模板「${target.name}」及其所有预设步骤。删除模板不会影响已经生成的任何${terminology.list}或任务。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteTemplate(target)
                        deleteCandidate = null
                    }
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun WorkflowTemplateCard(
    summary: WorkflowTemplateSummary,
    listLabel: String,
    onOpenDetail: () -> Unit,
    onPreview: () -> Unit,
    onApply: () -> Unit,
    onDuplicate: () -> Unit,
    onToggleArchive: () -> Unit,
    onDelete: () -> Unit
) {
    val extColors = LocalMonitumExtendedColors.current
    val template = summary.template
    var menuExpanded by remember { mutableStateOf(false) }

    val updatedText = remember(template.updatedAt) {
        Instant.ofEpochMilli(template.updatedAt)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetail)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = template.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "v${template.version}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        if (template.isArchived) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = "已归档",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    if (template.description.isNotBlank()) {
                        Text(
                            text = template.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "模板操作")
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("编辑步骤") },
                            leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onOpenDetail()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("复制模板") },
                            leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onDuplicate()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (template.isArchived) "恢复至活跃" else "归档模板") },
                            leadingIcon = {
                                Icon(
                                    if (template.isArchived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onToggleArchive()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("删除模板") },
                            leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${summary.taskCount} 项步骤 · ${summary.subtaskCount} 项子任务 · 已复用 ${template.usageCount} 次",
                    style = MaterialTheme.typography.labelMedium,
                    color = extColors.brandTint
                )
            }
            Text(
                text = "最近修改：$updatedText",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onPreview) {
                    Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("预览")
                }
                Spacer(modifier = Modifier.width(6.dp))
                FilledTonalButton(
                    onClick = onApply,
                    enabled = !template.isArchived
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("套用创建$listLabel")
                }
            }
        }
    }
}

@Composable
private fun CreateTemplateDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, description: String, batchRawInput: String, stripPrefixes: Boolean) -> Unit
) {
    val extColors = LocalMonitumExtendedColors.current
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var rawSteps by remember { mutableStateOf("") }
    var stripPrefixes by remember { mutableStateOf(true) }

    val parseResult = remember(rawSteps, stripPrefixes) {
        WorkflowBatchParser.parseTasks(rawSteps, stripPrefixes)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建流程模板") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("模板名称") },
                    placeholder = { Text("例如：劳动仲裁标准流程") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_template_name_input")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("模板说明（可选）") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = rawSteps,
                    onValueChange = { rawSteps = it },
                    label = { Text("批量录入初始步骤（可选）") },
                    placeholder = { Text("支持每行一步，或使用 → / -> 分隔：\n签合同 → 交合同 → 交代理费") },
                    minLines = 4,
                    maxLines = 7,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_template_batch_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "自动清除前缀（1.、1、、-）",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = stripPrefixes,
                        onCheckedChange = { stripPrefixes = it }
                    )
                }
                if (parseResult.items.isNotEmpty()) {
                    Text(
                        text = "将立即生成 ${parseResult.items.size} 个步骤",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (parseResult.duplicateTitles.isNotEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = extColors.pendingContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "检测到重复步骤名：${parseResult.duplicateTitles.joinToString("、")}（已全部保留，可随后调整）",
                            style = MaterialTheme.typography.bodySmall,
                            color = extColors.pending,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim(), description.trim(), rawSteps, stripPrefixes) },
                enabled = name.trim().isNotEmpty(),
                modifier = Modifier.testTag("new_template_confirm_btn")
            ) {
                Text("创建模板")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
