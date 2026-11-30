package com.monitum.app.ui.components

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Repeat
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.monitum.app.reminder.CustomRecurrenceUnit
import com.monitum.app.reminder.RecurrenceEndType
import com.monitum.app.reminder.RecurrenceRule
import com.monitum.app.reminder.RecurrenceType
import com.monitum.app.util.DateTimeUtils
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RecurrencePickerSheet(
    initialRule: RecurrenceRule,
    anchorMillis: Long?,
    dueDate: String?,
    onDismiss: () -> Unit,
    onConfirm: (RecurrenceRule) -> Unit
) {
    val defaultWeekday = remember(anchorMillis, dueDate) {
        if (anchorMillis != null) {
            Instant.ofEpochMilli(anchorMillis).atZone(ZoneId.systemDefault()).dayOfWeek.value
        } else {
            DateTimeUtils.parseIsoDate(dueDate)?.dayOfWeek?.value
                ?: java.time.LocalDate.now().dayOfWeek.value
        }
    }

    var type by remember(initialRule) { mutableStateOf(initialRule.type) }
    var interval by remember(initialRule) { mutableIntStateOf(initialRule.interval.coerceAtLeast(1)) }
    var unit by remember(initialRule) { mutableStateOf(initialRule.unit) }
    var selectedWeekdays by remember(initialRule) {
        mutableStateOf(initialRule.selectedWeekdays.ifEmpty { setOf(defaultWeekday) })
    }
    var endType by remember(initialRule) { mutableStateOf(initialRule.endType) }
    var endDate by remember(initialRule) {
        mutableStateOf(initialRule.endDate ?: DateTimeUtils.plusDaysIsoDate(30))
    }
    var maxOccurrencesText by remember(initialRule) {
        mutableStateOf((initialRule.maxOccurrences ?: 5).toString())
    }
    var showEndDatePicker by remember { mutableStateOf(false) }

    val draftRule = remember(
        type, interval, unit, selectedWeekdays, endType, endDate, maxOccurrencesText
    ) {
        if (type == RecurrenceType.NONE) {
            RecurrenceRule(type = RecurrenceType.NONE)
        } else {
            val effectiveWeekdays = when {
                type == RecurrenceType.WEEKLY ||
                    type == RecurrenceType.BIWEEKLY ||
                    (type == RecurrenceType.CUSTOM && unit == CustomRecurrenceUnit.WEEKS) ->
                    selectedWeekdays.ifEmpty { setOf(defaultWeekday) }
                else -> emptySet()
            }
            RecurrenceRule(
                type = type,
                interval = interval.coerceAtLeast(1),
                unit = unit,
                selectedWeekdays = effectiveWeekdays,
                endType = endType,
                endDate = if (endType == RecurrenceEndType.ON_DATE) endDate else null,
                maxOccurrences = if (endType == RecurrenceEndType.AFTER_COUNT) {
                    (maxOccurrencesText.toIntOrNull() ?: 5).coerceIn(1, 999)
                } else {
                    null
                },
                timezoneId = ZoneId.systemDefault().id
            )
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Repeat,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "设置重复提醒",
                    style = MaterialTheme.typography.titleLarge
                )
            }

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "当前规则预览",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = draftRule.formatSummary(anchorMillis, dueDate),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Text("重复频率", style = MaterialTheme.typography.labelMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val options = listOf(
                    RecurrenceType.NONE to "不重复",
                    RecurrenceType.DAILY to "每天",
                    RecurrenceType.WEEKDAYS to "工作日",
                    RecurrenceType.WEEKLY to "每周",
                    RecurrenceType.BIWEEKLY to "每两周",
                    RecurrenceType.MONTHLY to "每月",
                    RecurrenceType.YEARLY to "每年",
                    RecurrenceType.CUSTOM to "自定义"
                )
                options.forEach { (optionType, label) ->
                    FilterChip(
                        selected = type == optionType,
                        onClick = { type = optionType },
                        label = { Text(label) }
                    )
                }
            }

            if (type == RecurrenceType.CUSTOM) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("自定义周期", style = MaterialTheme.typography.labelMedium)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("每", style = MaterialTheme.typography.bodyMedium)
                            IconButton(
                                onClick = { if (interval > 1) interval -= 1 },
                                enabled = interval > 1
                            ) {
                                Icon(Icons.Outlined.Remove, contentDescription = "减少间隔")
                            }
                            Text(
                                text = "$interval",
                                style = MaterialTheme.typography.titleMedium
                            )
                            IconButton(onClick = { if (interval < 99) interval += 1 }) {
                                Icon(Icons.Outlined.Add, contentDescription = "增加间隔")
                            }
                            FilterChip(
                                selected = unit == CustomRecurrenceUnit.DAYS,
                                onClick = { unit = CustomRecurrenceUnit.DAYS },
                                label = { Text("天") }
                            )
                            FilterChip(
                                selected = unit == CustomRecurrenceUnit.WEEKS,
                                onClick = { unit = CustomRecurrenceUnit.WEEKS },
                                label = { Text("周") }
                            )
                        }
                    }
                }
            }

            if (type == RecurrenceType.WEEKLY ||
                type == RecurrenceType.BIWEEKLY ||
                (type == RecurrenceType.CUSTOM && unit == CustomRecurrenceUnit.WEEKS)
            ) {
                Text("指定星期", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val weekdays = listOf(
                        1 to "一",
                        2 to "二",
                        3 to "三",
                        4 to "四",
                        5 to "五",
                        6 to "六",
                        7 to "日"
                    )
                    weekdays.forEach { (isoDay, label) ->
                        val isSelected = isoDay in selectedWeekdays
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                selectedWeekdays = if (isSelected && selectedWeekdays.size > 1) {
                                    selectedWeekdays - isoDay
                                } else {
                                    selectedWeekdays + isoDay
                                }
                            },
                            label = { Text(label) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (type != RecurrenceType.NONE) {
                HorizontalDivider()
                Text("结束条件", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = endType == RecurrenceEndType.NEVER,
                        onClick = { endType = RecurrenceEndType.NEVER },
                        label = { Text("永不结束") }
                    )
                    FilterChip(
                        selected = endType == RecurrenceEndType.ON_DATE,
                        onClick = { endType = RecurrenceEndType.ON_DATE },
                        label = { Text("截止到日期") }
                    )
                    FilterChip(
                        selected = endType == RecurrenceEndType.AFTER_COUNT,
                        onClick = { endType = RecurrenceEndType.AFTER_COUNT },
                        label = { Text("重复次数") }
                    )
                }

                when (endType) {
                    RecurrenceEndType.ON_DATE -> {
                        OutlinedButton(
                            onClick = { showEndDatePicker = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("结束日期：$endDate（点击修改）")
                        }
                    }
                    RecurrenceEndType.AFTER_COUNT -> {
                        OutlinedTextField(
                            value = maxOccurrencesText,
                            onValueChange = { raw ->
                                maxOccurrencesText = raw.filter { it.isDigit() }.take(3)
                            },
                            label = { Text("总重复次数（1-999）") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    RecurrenceEndType.NEVER -> Unit
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (initialRule.isRepeating) {
                    TextButton(
                        onClick = { onConfirm(RecurrenceRule()) }
                    ) {
                        Text("清除重复")
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) {
                    Text("取消")
                }
                Button(onClick = { onConfirm(draftRule) }) {
                    Text("确定")
                }
            }
        }
    }

    if (showEndDatePicker) {
        MonitumDatePickerDialog(
            initialDate = endDate,
            onDismiss = { showEndDatePicker = false },
            onConfirm = { picked ->
                endDate = picked
                showEndDatePicker = false
            }
        )
    }
}
