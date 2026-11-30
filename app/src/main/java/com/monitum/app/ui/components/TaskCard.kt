package com.monitum.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.data.local.entity.TaskWithProgress
import com.monitum.app.util.DateTimeUtils

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskItemCard(
    item: TaskWithProgress,
    todayIso: String,
    onToggleComplete: (Boolean) -> Unit,
    onClick: () -> Unit,
    showHierarchyPath: Boolean = false,
    showDragHandle: Boolean = false,
    onToggleMyDay: (() -> Unit)? = null,
    isDragging: Boolean = false,
    modifier: Modifier = Modifier
) {
    val task = item.task
    val priority = TaskPriority.fromLevel(task.priority)
    val isTaskOverdue = !task.isCompleted && DateTimeUtils.isOverdueDate(task.dueDate, todayIso)
    val isInMyDay = task.myDayDate == todayIso

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = if (isDragging) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        tonalElevation = if (isDragging) 3.dp else 0.dp,
        shadowElevation = if (isDragging) 5.dp else 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Checkbox(
                checked = task.isCompleted,
                onCheckedChange = onToggleComplete
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 8.dp, end = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (showHierarchyPath) {
                    Text(
                        text = "${item.groupName} › ${item.listTitle}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (task.isCompleted) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PriorityBadge(priority = priority)

                    if (!task.dueDate.isNullOrBlank()) {
                        MetaChip(
                            icon = Icons.Outlined.CalendarToday,
                            text = DateTimeUtils.formatShortDate(task.dueDate),
                            isError = isTaskOverdue
                        )
                    }

                    if (task.reminderAt != null || task.snoozedUntil != null) {
                        val timeMillis = task.snoozedUntil ?: task.reminderAt!!
                        MetaChip(
                            icon = Icons.Outlined.NotificationsActive,
                            text = DateTimeUtils.formatEpochMillis(timeMillis).substring(5),
                            isError = false
                        )
                    }

                    val recurrenceRule = task.toRecurrenceRule()
                    if (recurrenceRule.isRepeating) {
                        MetaChip(
                            icon = Icons.Outlined.Repeat,
                            text = recurrenceRule.formatSummary(task.reminderAt, task.dueDate),
                            isError = false
                        )
                    }

                    if (item.subtaskTotal > 0) {
                        MetaChip(
                            icon = Icons.Outlined.CheckCircleOutline,
                            text = "${item.subtaskCompleted}/${item.subtaskTotal}",
                            isError = false
                        )
                    }

                    if (item.overdueSubtaskCount > 0 && !task.isCompleted) {
                        MetaChip(
                            icon = Icons.Outlined.CalendarToday,
                            text = "${item.overdueSubtaskCount} 项步骤逾期",
                            isError = true
                        )
                    }
                }
            }

            if (onToggleMyDay != null && !task.isCompleted) {
                IconButton(onClick = onToggleMyDay) {
                    Icon(
                        imageVector = Icons.Outlined.WbSunny,
                        contentDescription = "我的一天",
                        tint = if (isInMyDay) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                        }
                    )
                }
            }

            if (showDragHandle) {
                Icon(
                    imageVector = Icons.Outlined.DragIndicator,
                    contentDescription = "长按拖拽排序",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier
                        .padding(top = 12.dp, end = 4.dp)
                        .size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun MetaChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    isError: Boolean
) {
    val tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(13.dp)
        )
        Spacer(modifier = Modifier.width(3.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = tint
        )
    }
}
