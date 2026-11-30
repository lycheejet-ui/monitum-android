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
import com.monitum.app.ui.theme.MonitumColors

fun TaskPriority.displayLabel(): String = when (this) {
    TaskPriority.LOW -> "低"
    TaskPriority.NORMAL -> "普通"
    TaskPriority.HIGH -> "高"
    TaskPriority.URGENT -> "紧急"
}

@Composable
fun TaskPriority.badgeContainerColor(): Color = when (this) {
    TaskPriority.URGENT -> MaterialTheme.colorScheme.errorContainer
    TaskPriority.HIGH -> Color(0xFFFBE7C6)
    TaskPriority.NORMAL -> MaterialTheme.colorScheme.surfaceVariant
    TaskPriority.LOW -> MaterialTheme.colorScheme.surfaceContainerLow
}

@Composable
fun TaskPriority.badgeContentColor(): Color = when (this) {
    TaskPriority.URGENT -> MaterialTheme.colorScheme.onErrorContainer
    TaskPriority.HIGH -> MonitumColors.HighAmber
    TaskPriority.NORMAL -> MaterialTheme.colorScheme.onSurfaceVariant
    TaskPriority.LOW -> MonitumColors.LowSlate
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
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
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
