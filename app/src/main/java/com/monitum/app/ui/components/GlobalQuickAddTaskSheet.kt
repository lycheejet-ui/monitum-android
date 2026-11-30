package com.monitum.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monitum.app.data.local.entity.GroupEntity
import com.monitum.app.data.local.entity.ListWithStats
import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.data.repository.MonitumRepository
import com.monitum.app.reminder.RecurrenceRule
import com.monitum.app.ui.theme.LocalTerminology
import com.monitum.app.util.DateTimeUtils

data class GlobalQuickAddData(
    val listId: String,
    val groupId: String,
    val title: String,
    val description: String,
    val dueDate: String?,
    val reminderAt: Long?,
    val priority: TaskPriority,
    val addToMyDay: Boolean,
    val recurrenceRule: RecurrenceRule = RecurrenceRule()
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GlobalQuickAddTaskSheet(
    groups: List<GroupEntity>,
    activeLists: List<ListWithStats>,
    contextGroupId: String? = null,
    contextListId: String? = null,
    lastUsedGroupId: String? = null,
    lastUsedListId: String? = null,
    defaultDueDate: String? = null,
    defaultPriority: TaskPriority = TaskPriority.NORMAL,
    defaultMyDay: Boolean = false,
    onDismiss: () -> Unit,
    onCreateTask: (data: GlobalQuickAddData, saveAndContinue: Boolean) -> Unit
) {
    val terminology = LocalTerminology.current

    // Resolve initial destination cleanly: explicit context > last-used > System Inbox
    val resolvedInitialList: ListWithStats? = remember(
        activeLists,
        contextGroupId,
        contextListId,
        lastUsedGroupId,
        lastUsedListId
    ) {
        when {
            contextListId != null -> activeLists.firstOrNull { it.list.id == contextListId }
            contextGroupId != null -> activeLists.firstOrNull { it.list.groupId == contextGroupId }
                ?: activeLists.firstOrNull { it.list.id == MonitumRepository.SYSTEM_INBOX_LIST_ID }
            lastUsedListId != null -> activeLists.firstOrNull { it.list.id == lastUsedListId }
            lastUsedGroupId != null -> activeLists.firstOrNull { it.list.groupId == lastUsedGroupId }
            else -> activeLists.firstOrNull { it.list.id == MonitumRepository.SYSTEM_INBOX_LIST_ID }
        } ?: activeLists.firstOrNull()
    }

    var selectedGroupId by remember(resolvedInitialList) {
        mutableStateOf(
            resolvedInitialList?.list?.groupId
                ?: contextGroupId
                ?: MonitumRepository.SYSTEM_INBOX_GROUP_ID
        )
    }
    var selectedListId by remember(resolvedInitialList) {
        mutableStateOf(
            resolvedInitialList?.list?.id
                ?: MonitumRepository.SYSTEM_INBOX_LIST_ID
        )
    }

    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var dueDate by remember { mutableStateOf(defaultDueDate) }
    var reminderAt by remember { mutableStateOf<Long?>(null) }
    var priority by remember { mutableStateOf(defaultPriority) }
    var addToMyDay by remember { mutableStateOf(defaultMyDay) }
    var recurrenceRule by remember { mutableStateOf(RecurrenceRule()) }
    var showDestinationPicker by remember { mutableStateOf(false) }
    var showMoreOptions by remember { mutableStateOf(defaultDueDate != null || defaultPriority != TaskPriority.NORMAL) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showReminderPicker by remember { mutableStateOf(false) }
    var showRecurrencePicker by remember { mutableStateOf(false) }
    var consecutiveSavedNotice by remember { mutableStateOf<String?>(null) }

    val listsInSelectedGroup = remember(activeLists, selectedGroupId) {
        activeLists.filter { it.list.groupId == selectedGroupId }
    }
    LaunchedEffect(listsInSelectedGroup) {
        if (listsInSelectedGroup.isNotEmpty() &&
            listsInSelectedGroup.none { it.list.id == selectedListId }
        ) {
            selectedListId = listsInSelectedGroup.first().list.id
        }
    }

    val selectedGroupName = groups.firstOrNull { it.id == selectedGroupId }?.name ?: "收集箱"
    val selectedListName = activeLists.firstOrNull { it.list.id == selectedListId }?.list?.title ?: "待整理"
    val isInboxSelected = selectedListId == MonitumRepository.SYSTEM_INBOX_LIST_ID

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "快速新建${terminology.task}",
                    style = MaterialTheme.typography.titleLarge
                )
                FilterChip(
                    selected = isInboxSelected,
                    onClick = {
                        selectedGroupId = MonitumRepository.SYSTEM_INBOX_GROUP_ID
                        selectedListId = MonitumRepository.SYSTEM_INBOX_LIST_ID
                    },
                    leadingIcon = {
                        Icon(Icons.Outlined.Inbox, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("放入收集箱") }
                )
            }

            // Destination Path Banner (clickable 2-level selector)
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showDestinationPicker = !showDestinationPicker }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isInboxSelected) Icons.Outlined.Inbox else Icons.Outlined.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "归属位置",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "$selectedGroupName › $selectedListName",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = if (showDestinationPicker) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = "选择归属位置"
                    )
                }
            }

            AnimatedVisibility(visible = showDestinationPicker) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "1. 选择${terminology.group}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            groups.forEach { group ->
                                FilterChip(
                                    selected = selectedGroupId == group.id,
                                    onClick = {
                                        selectedGroupId = group.id
                                        activeLists.firstOrNull { it.list.groupId == group.id }?.let {
                                            selectedListId = it.list.id
                                        }
                                    },
                                    label = { Text(group.name) }
                                )
                            }
                        }

                        HorizontalDivider()

                        Text(
                            text = "2. 选择${terminology.list}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (listsInSelectedGroup.isEmpty()) {
                            Text(
                                text = "该${terminology.group}下暂无活跃${terminology.list}，将自动使用「收集箱 › 待整理」或请切换其他${terminology.group}。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listsInSelectedGroup.forEach { item ->
                                    FilterChip(
                                        selected = selectedListId == item.list.id,
                                        onClick = { selectedListId = item.list.id },
                                        label = { Text(item.list.title) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = {
                    title = it
                    consecutiveSavedNotice = null
                },
                label = { Text("${terminology.task}标题") },
                placeholder = { Text("输入标题即可立即保存") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (consecutiveSavedNotice != null) {
                Text(
                    text = consecutiveSavedNotice!!,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showMoreOptions = !showMoreOptions },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (showMoreOptions) "收起详细选项" else "展开备注 / 截止日期 / 提醒 / 优先级",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(
                    imageVector = if (showMoreOptions) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }

            AnimatedVisibility(visible = showMoreOptions) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("说明 / 备注（可选）") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("优先级", style = MaterialTheme.typography.labelMedium)
                    PrioritySelectorRow(selected = priority, onSelect = { priority = it })

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = dueDate == DateTimeUtils.todayIsoDate(),
                            onClick = {
                                val today = DateTimeUtils.todayIsoDate()
                                dueDate = if (dueDate == today) null else today
                            },
                            label = { Text("今天截止") }
                        )
                        FilterChip(
                            selected = dueDate == DateTimeUtils.tomorrowIsoDate(),
                            onClick = {
                                val tomorrow = DateTimeUtils.tomorrowIsoDate()
                                dueDate = if (dueDate == tomorrow) null else tomorrow
                            },
                            label = { Text("明天截止") }
                        )
                        FilterChip(
                            selected = dueDate != null &&
                                dueDate != DateTimeUtils.todayIsoDate() &&
                                dueDate != DateTimeUtils.tomorrowIsoDate(),
                            onClick = { showDatePicker = true },
                            leadingIcon = {
                                Icon(Icons.Outlined.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = {
                                Text(dueDate?.let { "截止 ${DateTimeUtils.formatShortDate(it)}" } ?: "选日期")
                            }
                        )
                        FilterChip(
                            selected = reminderAt != null,
                            onClick = { showReminderPicker = true },
                            leadingIcon = {
                                Icon(Icons.Outlined.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = {
                                Text(
                                    reminderAt?.let {
                                        DateTimeUtils.formatEpochMillis(it).substring(5)
                                    } ?: "提醒时刻"
                                )
                            }
                        )
                        if (reminderAt != null) {
                            IconButton(onClick = { reminderAt = null }) {
                                Icon(Icons.Outlined.Close, contentDescription = "清除提醒")
                            }
                        }
                        FilterChip(
                            selected = addToMyDay,
                            onClick = { addToMyDay = !addToMyDay },
                            leadingIcon = {
                                Icon(Icons.Outlined.WbSunny, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text("我的一天") }
                        )
                        FilterChip(
                            selected = recurrenceRule.isRepeating,
                            onClick = { showRecurrencePicker = true },
                            leadingIcon = {
                                Icon(Icons.Outlined.Repeat, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = {
                                Text(
                                    if (recurrenceRule.isRepeating) {
                                        recurrenceRule.formatSummary(reminderAt, dueDate)
                                    } else {
                                        "设置重复"
                                    }
                                )
                            }
                        )
                    }
                }
            }

            AnimatedVisibility(visible = reminderAt != null || dueDate != null || recurrenceRule.isRepeating) {
                ReminderPermissionBanner()
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(modifier = Modifier.weight(1f))
                OutlinedButton(
                    enabled = title.trim().isNotEmpty(),
                    onClick = {
                        val effectiveListId = if (listsInSelectedGroup.isEmpty()) {
                            MonitumRepository.SYSTEM_INBOX_LIST_ID
                        } else {
                            selectedListId
                        }
                        val effectiveGroupId = if (listsInSelectedGroup.isEmpty()) {
                            MonitumRepository.SYSTEM_INBOX_GROUP_ID
                        } else {
                            selectedGroupId
                        }
                        val effectiveReminderAt = reminderAt ?: if (recurrenceRule.isRepeating && dueDate == null) {
                            val zone = java.time.ZoneId.systemDefault()
                            val nine = java.time.LocalDate.now(zone).atTime(9, 0).atZone(zone)
                            val target = if (nine.toInstant().toEpochMilli() > System.currentTimeMillis()) nine else nine.plusDays(1)
                            target.toInstant().toEpochMilli()
                        } else {
                            null
                        }
                        onCreateTask(
                            GlobalQuickAddData(
                                listId = effectiveListId,
                                groupId = effectiveGroupId,
                                title = title.trim(),
                                description = description.trim(),
                                dueDate = dueDate,
                                reminderAt = effectiveReminderAt,
                                priority = priority,
                                addToMyDay = addToMyDay,
                                recurrenceRule = recurrenceRule
                            ),
                            true
                        )
                        consecutiveSavedNotice = "已添加「${title.trim()}」至 $selectedGroupName › $selectedListName"
                        title = ""
                        description = ""
                    }
                ) {
                    Text("保存并继续")
                }
                Button(
                    enabled = title.trim().isNotEmpty(),
                    onClick = {
                        val effectiveListId = if (listsInSelectedGroup.isEmpty()) {
                            MonitumRepository.SYSTEM_INBOX_LIST_ID
                        } else {
                            selectedListId
                        }
                        val effectiveGroupId = if (listsInSelectedGroup.isEmpty()) {
                            MonitumRepository.SYSTEM_INBOX_GROUP_ID
                        } else {
                            selectedGroupId
                        }
                        val effectiveReminderAt = reminderAt ?: if (recurrenceRule.isRepeating && dueDate == null) {
                            val zone = java.time.ZoneId.systemDefault()
                            val nine = java.time.LocalDate.now(zone).atTime(9, 0).atZone(zone)
                            val target = if (nine.toInstant().toEpochMilli() > System.currentTimeMillis()) nine else nine.plusDays(1)
                            target.toInstant().toEpochMilli()
                        } else {
                            null
                        }
                        onCreateTask(
                            GlobalQuickAddData(
                                listId = effectiveListId,
                                groupId = effectiveGroupId,
                                title = title.trim(),
                                description = description.trim(),
                                dueDate = dueDate,
                                reminderAt = effectiveReminderAt,
                                priority = priority,
                                addToMyDay = addToMyDay,
                                recurrenceRule = recurrenceRule
                            ),
                            false
                        )
                    }
                ) {
                    Text("保存")
                }
            }
        }
    }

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
            onConfirm = { rule ->
                recurrenceRule = rule
                showRecurrencePicker = false
            }
        )
    }
}
