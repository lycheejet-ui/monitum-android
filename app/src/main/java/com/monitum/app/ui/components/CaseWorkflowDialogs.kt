package com.monitum.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.monitum.app.data.local.entity.GroupEntity
import com.monitum.app.data.local.entity.ListWithStats
import com.monitum.app.ui.theme.LocalTerminology

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveListSheet(
    listTitle: String,
    currentGroupId: String,
    groups: List<GroupEntity>,
    onDismiss: () -> Unit,
    onSelectTargetGroup: (GroupEntity) -> Unit
) {
    val terminology = LocalTerminology.current
    val candidates = groups.filter { it.id != currentGroupId }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.DriveFileMove,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = terminology.moveList,
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "「$listTitle」的全部${terminology.task}、${terminology.subtask}与提醒将完整保留",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            if (candidates.isEmpty()) {
                Text(
                    text = "暂无其他目标${terminology.group}，请先新建一个${terminology.group}。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                candidates.forEach { target ->
                    ListItem(
                        headlineContent = { Text(target.name) },
                        leadingContent = {
                            Icon(
                                imageVector = MonitumIcons.fromKey(target.iconKey),
                                contentDescription = null,
                                tint = Color(target.colorHex),
                                modifier = Modifier.size(22.dp)
                            )
                        },
                        modifier = Modifier.clickable { onSelectTargetGroup(target) }
                    )
                }
            }
        }
    }
}

@Composable
fun GroupMigrationDialog(
    sourceGroupName: String,
    listCount: Int,
    targetGroups: List<GroupEntity>,
    onDismiss: () -> Unit,
    onConfirmMigrateAndDelete: (targetGroupId: String) -> Unit
) {
    val terminology = LocalTerminology.current
    var selectedTargetId by remember(targetGroups) {
        mutableStateOf(targetGroups.firstOrNull()?.id)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("无法直接删除非空${terminology.group}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "「$sourceGroupName」下仍有 $listCount 个${terminology.list}（含已归档或回收站中的项目）。为防误删整案层级，请先将其迁移至其他${terminology.group}。",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (targetGroups.isEmpty()) {
                    Text(
                        text = "当前没有其他可用${terminology.group}，请先新建目标${terminology.group}后再迁移删除。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    targetGroups.forEach { target ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedTargetId = target.id }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedTargetId == target.id,
                                onClick = { selectedTargetId = target.id }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(target.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { selectedTargetId?.let(onConfirmMigrateAndDelete) },
                enabled = selectedTargetId != null
            ) {
                Text("迁移并删除")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveTaskSheet(
    taskTitle: String,
    currentListId: String,
    activeLists: List<ListWithStats>,
    onDismiss: () -> Unit,
    onSelectTargetList: (ListWithStats) -> Unit
) {
    val terminology = LocalTerminology.current
    val candidates = activeLists.filter { it.list.id != currentListId }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.DriveFileMove,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "整理归类${terminology.task}",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "将「$taskTitle」移入目标${terminology.list}（保留全部子步骤与提醒）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            if (candidates.isEmpty()) {
                Text(
                    text = "暂无其他目标${terminology.list}，请先新建一个${terminology.list}。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                candidates.forEach { target ->
                    ListItem(
                        headlineContent = { Text(target.list.title) },
                        supportingContent = { Text(target.groupName) },
                        leadingContent = {
                            Icon(
                                imageVector = MonitumIcons.fromKey(target.list.iconKey),
                                contentDescription = null,
                                tint = Color(target.list.colorHex ?: target.groupColorHex),
                                modifier = Modifier.size(22.dp)
                            )
                        },
                        modifier = Modifier.clickable { onSelectTargetList(target) }
                    )
                }
            }
        }
    }
}
