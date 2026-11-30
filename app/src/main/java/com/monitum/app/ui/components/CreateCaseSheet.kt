package com.monitum.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monitum.app.data.local.entity.GroupEntity
import com.monitum.app.data.local.entity.ListWithStats
import com.monitum.app.data.local.entity.WorkflowTemplateDetail
import com.monitum.app.data.local.entity.WorkflowTemplateSummary
import com.monitum.app.ui.theme.LocalMonitumExtendedColors
import com.monitum.app.ui.theme.LocalTerminology
import com.monitum.app.ui.theme.MonitumColors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.LocalDate
import java.time.format.DateTimeFormatter

enum class CaseCreateMode {
    FROM_TEMPLATE,
    BLANK,
    DUPLICATE
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CreateCaseSheet(
    groups: List<GroupEntity>,
    activeLists: List<ListWithStats>,
    templates: List<WorkflowTemplateSummary>,
    observeTemplateDetail: (String) -> Flow<WorkflowTemplateDetail?>,
    initialGroupId: String? = null,
    initialTemplateId: String? = null,
    initialMode: CaseCreateMode = when {
        initialTemplateId != null || templates.isNotEmpty() -> CaseCreateMode.FROM_TEMPLATE
        else -> CaseCreateMode.BLANK
    },
    onDismiss: () -> Unit,
    onCreateBlank: (
        groupId: String,
        title: String,
        description: String,
        notes: String,
        colorHex: Long?,
        iconKey: String
    ) -> Unit,
    onCreateFromTemplate: (
        templateId: String,
        groupId: String,
        caseTitle: String,
        caseDescription: String,
        notes: String,
        colorHex: Long?,
        iconKey: String
    ) -> Unit,
    onDuplicateList: (sourceListId: String, targetGroupId: String, newTitle: String) -> Unit
) {
    val terminology = LocalTerminology.current
    val extColors = LocalMonitumExtendedColors.current
    val selectableGroups = remember(groups) {
        val nonSystem = groups.filter { !it.isSystem }
        nonSystem.ifEmpty { groups }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var mode by remember(initialMode, templates.isEmpty(), activeLists.isEmpty()) {
        mutableStateOf(
            when {
                initialMode == CaseCreateMode.FROM_TEMPLATE && templates.isNotEmpty() -> CaseCreateMode.FROM_TEMPLATE
                initialMode == CaseCreateMode.DUPLICATE && activeLists.isNotEmpty() -> CaseCreateMode.DUPLICATE
                else -> CaseCreateMode.BLANK
            }
        )
    }
    var selectedGroupId by remember(initialGroupId, selectableGroups) {
        mutableStateOf(
            initialGroupId?.takeIf { id -> selectableGroups.any { it.id == id } }
                ?: selectableGroups.firstOrNull()?.id.orEmpty()
        )
    }
    var selectedTemplateId by remember(initialTemplateId, templates) {
        mutableStateOf(
            initialTemplateId?.takeIf { id -> templates.any { it.template.id == id } }
                ?: templates.firstOrNull()?.template?.id.orEmpty()
        )
    }
    var selectedSourceListId by remember(activeLists) {
        mutableStateOf(activeLists.firstOrNull()?.list?.id.orEmpty())
    }

    var title by remember { mutableStateOf("") }
    var lastAutoDuplicateTitle by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var colorHex by remember(selectedGroupId, selectableGroups) {
        val groupColor = selectableGroups.firstOrNull { it.id == selectedGroupId }?.colorHex
        mutableLongStateOf(groupColor ?: MonitumColors.SwatchColors.first())
    }
    var iconKey by remember { mutableStateOf("briefcase") }

    LaunchedEffect(mode, selectedSourceListId, activeLists) {
        if (mode == CaseCreateMode.DUPLICATE) {
            val sourceTitle = activeLists.firstOrNull { it.list.id == selectedSourceListId }?.list?.title
            if (!sourceTitle.isNullOrBlank() && (title.isBlank() || title == lastAutoDuplicateTitle)) {
                val suggested = "${sourceTitle}（副本）"
                title = suggested
                lastAutoDuplicateTitle = suggested
            }
        }
    }

    val templateDetailFlow = remember(selectedTemplateId) {
        if (selectedTemplateId.isBlank()) flowOf(null) else observeTemplateDetail(selectedTemplateId)
    }
    val templateDetail by templateDetailFlow.collectAsState(initial = null)
    val baseDate = remember { LocalDate.now() }
    val dateFormatter = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
            Text(
                text = terminology.createList,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = mode == CaseCreateMode.FROM_TEMPLATE,
                    enabled = templates.isNotEmpty(),
                    onClick = { mode = CaseCreateMode.FROM_TEMPLATE },
                    leadingIcon = {
                        Icon(Icons.Outlined.AccountTree, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("从流程模板创建") },
                    modifier = Modifier.testTag("create_mode_template")
                )
                FilterChip(
                    selected = mode == CaseCreateMode.BLANK,
                    onClick = { mode = CaseCreateMode.BLANK },
                    leadingIcon = {
                        Icon(Icons.Outlined.AddCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("空白新建") },
                    modifier = Modifier.testTag("create_mode_blank")
                )
                FilterChip(
                    selected = mode == CaseCreateMode.DUPLICATE,
                    enabled = activeLists.isNotEmpty(),
                    onClick = { mode = CaseCreateMode.DUPLICATE },
                    leadingIcon = {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("复制现有${terminology.list}") },
                    modifier = Modifier.testTag("create_mode_duplicate")
                )
            }

            if (selectableGroups.size > 1) {
                Text(
                    text = "所属${terminology.group}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    selectableGroups.forEach { grp ->
                        FilterChip(
                            selected = selectedGroupId == grp.id,
                            onClick = { selectedGroupId = grp.id },
                            label = { Text(grp.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
            }

            when (mode) {
                CaseCreateMode.FROM_TEMPLATE -> {
                    Text(
                        text = "选择流程模板",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        templates.forEach { summary ->
                            FilterChip(
                                selected = selectedTemplateId == summary.template.id,
                                onClick = { selectedTemplateId = summary.template.id },
                                label = {
                                    Text("${summary.template.name} (${summary.taskCount})")
                                }
                            )
                        }
                    }

                    templateDetail?.let { detail ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "步骤预览（v${detail.template.version} · 共 ${detail.tasks.size} 项）",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    val hasOffsets = detail.tasks.any { it.task.defaultDueDateOffsetDays != null }
                                    Text(
                                        text = if (hasOffsets) "含模板预设期限" else "默认无截止/提醒",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 170.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    if (detail.tasks.isEmpty()) {
                                        Text(
                                            text = "当前模板暂无预设步骤，将生成空白${terminology.list}并保留模板来源。",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        detail.tasks.forEachIndexed { idx, item ->
                                            val offsetDays = item.task.defaultDueDateOffsetDays
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "${idx + 1}. ${item.task.title}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    if (item.subtasks.isNotEmpty()) {
                                                        Text(
                                                            text = "${item.subtasks.size} 子项",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                    if (offsetDays != null) {
                                                        val previewDate = baseDate.plusDays(offsetDays.toLong()).format(dateFormatter)
                                                        Text(
                                                            text = "T+$offsetDays ($previewDate)",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = extColors.pending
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
                }

                CaseCreateMode.BLANK -> Unit

                CaseCreateMode.DUPLICATE -> {
                    Text(
                        text = "选择要复制的现有${terminology.list}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        activeLists.forEach { stats ->
                            FilterChip(
                                selected = selectedSourceListId == stats.list.id,
                                onClick = { selectedSourceListId = stats.list.id },
                                label = {
                                    Text(
                                        text = "${stats.list.title} (${stats.outstandingTaskCount + stats.completedTaskCount})",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }

                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "将完整复制所有未删除任务与子任务（包含结构与说明），全部重置为未完成，不复制旧截止日期与提醒。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("${terminology.list}名称") },
                placeholder = {
                    Text(
                        when (mode) {
                            CaseCreateMode.FROM_TEMPLATE -> "例如：张三诉李四民间借贷案"
                            CaseCreateMode.DUPLICATE -> "请输入新${terminology.list}名称"
                            CaseCreateMode.BLANK -> "请输入${terminology.list}名称"
                        }
                    )
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("create_case_title_input")
            )

            if (mode != CaseCreateMode.DUPLICATE) {
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("案由 / 说明（可选）") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("备注（可选）") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                ColorSwatchRow(selected = colorHex, onSelect = { colorHex = it })
                IconPickerRow(selected = iconKey, onSelect = { iconKey = it })
            }

            }

            val canSubmit = title.trim().isNotEmpty() &&
                selectedGroupId.isNotBlank() &&
                when (mode) {
                    CaseCreateMode.FROM_TEMPLATE -> selectedTemplateId.isNotBlank()
                    CaseCreateMode.BLANK -> true
                    CaseCreateMode.DUPLICATE -> selectedSourceListId.isNotBlank()
                }

            HorizontalDivider(modifier = Modifier.padding(top = 8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        val trimmedTitle = title.trim()
                        when (mode) {
                            CaseCreateMode.FROM_TEMPLATE -> onCreateFromTemplate(
                                selectedTemplateId,
                                selectedGroupId,
                                trimmedTitle,
                                description.trim(),
                                notes.trim(),
                                colorHex,
                                iconKey
                            )
                            CaseCreateMode.BLANK -> onCreateBlank(
                                selectedGroupId,
                                trimmedTitle,
                                description.trim(),
                                notes.trim(),
                                colorHex,
                                iconKey
                            )
                            CaseCreateMode.DUPLICATE -> onDuplicateList(
                                selectedSourceListId,
                                selectedGroupId,
                                trimmedTitle
                            )
                        }
                    },
                    enabled = canSubmit,
                    modifier = Modifier.testTag("create_case_submit_btn")
                ) {
                    Text(
                        when (mode) {
                            CaseCreateMode.FROM_TEMPLATE -> "生成${terminology.list}"
                            CaseCreateMode.DUPLICATE -> "确认复制"
                            CaseCreateMode.BLANK -> "创建"
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun SaveAsTemplateDialog(
    initialName: String,
    initialDescription: String = "",
    taskCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (name: String, description: String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var description by remember(initialDescription) { mutableStateOf(initialDescription) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("保存为流程模板") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("模板名称") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_template_name_input")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("模板说明（可选）") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "将基于当前 $taskCount 项未删除步骤及子任务生成可复用模板；自动重置完成状态并剥离个人截止日期、提醒及所属分案历史，不影响原记录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim(), description.trim()) },
                enabled = name.trim().isNotEmpty(),
                modifier = Modifier.testTag("save_template_confirm_btn")
            ) {
                Text("保存模板")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DuplicateCaseDialog(
    sourceTitle: String,
    currentGroupId: String,
    groups: List<GroupEntity>,
    onDismiss: () -> Unit,
    onConfirm: (newTitle: String, targetGroupId: String) -> Unit
) {
    val terminology = LocalTerminology.current
    val selectableGroups = remember(groups) {
        val nonSystem = groups.filter { !it.isSystem }
        nonSystem.ifEmpty { groups }
    }
    var newTitle by remember(sourceTitle) { mutableStateOf("${sourceTitle}（副本）") }
    var targetGroupId by remember(currentGroupId, selectableGroups) {
        mutableStateOf(
            currentGroupId.takeIf { id -> selectableGroups.any { it.id == id } }
                ?: selectableGroups.firstOrNull()?.id.orEmpty()
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("复制当前${terminology.list}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    label = { Text("新${terminology.list}名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (selectableGroups.size > 1) {
                    Text("目标${terminology.group}", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        selectableGroups.forEach { grp ->
                            FilterChip(
                                selected = targetGroupId == grp.id,
                                onClick = { targetGroupId = grp.id },
                                label = { Text(grp.name) }
                            )
                        }
                    }
                }
                Text(
                    text = "将复制所有未删除任务与子任务并重置完成状态，不复制旧截止日期与闹钟提醒。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(newTitle.trim(), targetGroupId) },
                enabled = newTitle.trim().isNotEmpty() && targetGroupId.isNotBlank()
            ) {
                Text("确认复制")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
