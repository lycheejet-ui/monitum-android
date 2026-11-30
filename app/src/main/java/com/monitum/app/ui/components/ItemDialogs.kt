package com.monitum.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.ui.theme.LocalTerminology
import com.monitum.app.ui.theme.MonitumColors
import com.monitum.app.util.DateTimeUtils
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

@Composable
fun GroupEditorDialog(
    title: String,
    initialName: String = "",
    initialColorHex: Long = MonitumColors.SwatchColors.first(),
    initialIconKey: String = "folder",
    onDismiss: () -> Unit,
    onConfirm: (name: String, colorHex: Long, iconKey: String) -> Unit
) {
    val terminology = LocalTerminology.current
    var name by remember(initialName) { mutableStateOf(initialName) }
    var colorHex by remember(initialColorHex) { mutableLongStateOf(initialColorHex) }
    var iconKey by remember(initialIconKey) { mutableStateOf(initialIconKey) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("${terminology.group}名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                ColorSwatchRow(selected = colorHex, onSelect = { colorHex = it })
                IconPickerRow(selected = iconKey, onSelect = { iconKey = it })
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim(), colorHex, iconKey) },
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

@Composable
fun ListEditorDialog(
    title: String,
    initialTitle: String = "",
    initialDescription: String = "",
    initialNotes: String = "",
    initialColorHex: Long = MonitumColors.SwatchColors.first(),
    initialIconKey: String = "briefcase",
    onDismiss: () -> Unit,
    onConfirm: (title: String, description: String, notes: String, colorHex: Long, iconKey: String) -> Unit
) {
    val terminology = LocalTerminology.current
    var listTitle by remember(initialTitle) { mutableStateOf(initialTitle) }
    var description by remember(initialDescription) { mutableStateOf(initialDescription) }
    var notes by remember(initialNotes) { mutableStateOf(initialNotes) }
    var colorHex by remember(initialColorHex) { mutableLongStateOf(initialColorHex) }
    var iconKey by remember(initialIconKey) { mutableStateOf(initialIconKey) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = listTitle,
                    onValueChange = { listTitle = it },
                    label = { Text("${terminology.list}名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("简要描述（可选）") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("备注 / 案情摘要（可选）") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                ColorSwatchRow(selected = colorHex, onSelect = { colorHex = it })
                IconPickerRow(selected = iconKey, onSelect = { iconKey = it })
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(listTitle.trim(), description.trim(), notes, colorHex, iconKey)
                },
                enabled = listTitle.trim().isNotEmpty()
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuickAddTaskSheet(
    defaultMyDay: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (
        title: String,
        description: String,
        dueDate: String?,
        priority: TaskPriority,
        addToMyDay: Boolean
    ) -> Unit
) {
    val terminology = LocalTerminology.current
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var dueDate by remember { mutableStateOf<String?>(null) }
    var priority by remember { mutableStateOf(TaskPriority.NORMAL) }
    var addToMyDay by remember { mutableStateOf(defaultMyDay) }
    var showDatePicker by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = terminology.createTask,
                style = MaterialTheme.typography.titleLarge
            )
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
                        Icon(
                            imageVector = Icons.Outlined.CalendarToday,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            if (dueDate != null) {
                                "截止 ${DateTimeUtils.formatShortDate(dueDate)}"
                            } else {
                                "选择日期"
                            }
                        )
                    }
                )
                FilterChip(
                    selected = addToMyDay,
                    onClick = { addToMyDay = !addToMyDay },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.WbSunny,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("加入我的一天") }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(modifier = Modifier.size(8.dp))
                Button(
                    onClick = {
                        onConfirm(title.trim(), description.trim(), dueDate, priority, addToMyDay)
                    },
                    enabled = title.trim().isNotEmpty()
                ) {
                    Text("创建")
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitumDatePickerDialog(
    initialDate: String?,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val initialMillis = remember(initialDate) {
        DateTimeUtils.parseIsoDate(initialDate)
            ?.atStartOfDay(ZoneOffset.UTC)
            ?.toInstant()
            ?.toEpochMilli()
            ?: LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }
    val state = rememberDatePickerState(initialSelectedDateMillis = initialMillis)

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = state.selectedDateMillis
                    if (millis != null) {
                        val date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        onConfirm(date.toString())
                    }
                }
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    ) {
        DatePicker(state = state)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitumDateTimePickerDialog(
    initialEpochMillis: Long?,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    val defaultDateTime = remember(initialEpochMillis) {
        initialEpochMillis?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDateTime()
        } ?: LocalDateTime.now().plusMinutes(5)
    }
    var step by remember { mutableStateOf(0) }
    var pickedDate by remember(initialEpochMillis) {
        mutableStateOf(defaultDateTime.toLocalDate())
    }
    val initialTime = remember(initialEpochMillis) {
        defaultDateTime.toLocalTime()
    }

    if (step == 0) {
        MonitumDatePickerDialog(
            initialDate = pickedDate.toString(),
            onDismiss = onDismiss,
            onConfirm = { iso ->
                pickedDate = DateTimeUtils.parseIsoDate(iso) ?: LocalDate.now()
                step = 1
            }
        )
    } else {
        val timeState = rememberTimePickerState(
            initialHour = initialTime.hour,
            initialMinute = initialTime.minute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("选择提醒时刻") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    TimePicker(state = timeState)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val dt = LocalDateTime.of(
                            pickedDate,
                            LocalTime.of(timeState.hour, timeState.minute)
                        )
                        onConfirm(dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
                    }
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        )
    }
}

@Composable
fun ColorSwatchRow(
    selected: Long,
    onSelect: (Long) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MonitumColors.SwatchColors.forEach { hex ->
            val isSelected = selected == hex
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(hex))
                    .then(
                        if (isSelected) {
                            Modifier.border(2.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                        } else {
                            Modifier
                        }
                    )
                    .clickable { onSelect(hex) }
            )
        }
    }
}

@Composable
fun IconPickerRow(
    selected: String,
    onSelect: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MonitumIcons.availableIcons.forEach { (key, icon) ->
            val isSelected = selected == key
            IconButton(
                onClick = { onSelect(key) },
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            Color.Transparent
                        }
                    )
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = key,
                    tint = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}
