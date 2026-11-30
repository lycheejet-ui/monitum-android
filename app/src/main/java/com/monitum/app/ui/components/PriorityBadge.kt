package com.monitum.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.ui.theme.LocalMonitumExtendedColors

fun TaskPriority.displayLabel(): String = when (this) {
    TaskPriority.LOW -> "低"
    TaskPriority.NORMAL -> "普通"
    TaskPriority.HIGH -> "高"
    TaskPriority.URGENT -> "紧急"
}

@Composable
fun TaskPriority.badgeContainerColor(): Color {
    val ext = LocalMonitumExtendedColors.current
    return when (this) {
        TaskPriority.URGENT -> ext.priorityUrgentContainer
        TaskPriority.HIGH -> ext.priorityHighContainer
        TaskPriority.NORMAL -> ext.priorityNormalContainer
        TaskPriority.LOW -> ext.priorityLowContainer
    }
}

@Composable
fun TaskPriority.badgeContentColor(): Color {
    val ext = LocalMonitumExtendedColors.current
    return when (this) {
        TaskPriority.URGENT -> ext.onPriorityUrgentContainer
        TaskPriority.HIGH -> ext.onPriorityHighContainer
        TaskPriority.NORMAL -> ext.onPriorityNormalContainer
        TaskPriority.LOW -> ext.onPriorityLowContainer
    }
}

@Composable
fun PriorityBadge(
    priority: TaskPriority,
    modifier: Modifier = Modifier
) {
    if (priority == TaskPriority.NORMAL) return
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = priority.badgeContainerColor()
    ) {
        Text(
            text = priority.displayLabel(),
            style = MaterialTheme.typography.labelSmall,
            color = priority.badgeContentColor(),
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun PrioritySelectorRow(
    selected: TaskPriority,
    onSelect: (TaskPriority) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TaskPriority.entries.forEach { level ->
            FilterChip(
                selected = selected == level,
                onClick = { onSelect(level) },
                label = { Text(level.displayLabel()) }
            )
        }
    }
}
