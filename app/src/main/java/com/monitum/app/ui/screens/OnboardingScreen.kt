package com.monitum.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Balance
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.monitum.app.data.repository.StarterTemplate
import com.monitum.app.ui.components.MonitumBrandMark

@Composable
fun OnboardingScreen(
    onComplete: (StarterTemplate, Boolean) -> Unit
) {
    var selected by remember { mutableStateOf(StarterTemplate.LEGAL_WORKFLOW) }
    var includeSampleCase by remember { mutableStateOf(true) }

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    MonitumBrandMark(size = 56.dp, cornerRadius = 14.dp)
                    Column {
                        Text(
                            text = "MONITUM",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Remember Every Commitment.",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
                Text(
                    text = "选择最适合你的初始工作区模板，稍后可在设置中随时自定义分组与术语风格。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(6.dp))

                TemplateOptionCard(
                    icon = Icons.Outlined.Balance,
                    title = "法律案件工作流",
                    subtitle = "预置「待排期 / 待开庭 / 已开庭·待裁决 / 待执行 / 已结案」5 个阶段分组，自动开启律政术语。",
                    selected = selected == StarterTemplate.LEGAL_WORKFLOW,
                    onClick = { selected = StarterTemplate.LEGAL_WORKFLOW }
                )

                if (selected == StarterTemplate.LEGAL_WORKFLOW) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { includeSampleCase = !includeSampleCase }
                            .padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = includeSampleCase,
                            onCheckedChange = { includeSampleCase = it }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "包含示例案件「张某诉李某合同纠纷」（含 3 项任务与 5 项步骤）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                TemplateOptionCard(
                    icon = Icons.Outlined.FolderOpen,
                    title = "通用项目管理",
                    subtitle = "预置「工作事务 / 个人计划 / 长期目标」3 个通用分组，适合日常任务与多项目推进。",
                    selected = selected == StarterTemplate.GENERAL_PROJECT,
                    onClick = { selected = StarterTemplate.GENERAL_PROJECT }
                )

                TemplateOptionCard(
                    icon = Icons.Outlined.CheckBoxOutlineBlank,
                    title = "空白开始",
                    subtitle = "不预置任何数据，由你从零建立专属四层任务结构。",
                    selected = selected == StarterTemplate.BLANK,
                    onClick = { selected = StarterTemplate.BLANK }
                )
            }

            Button(
                onClick = { onComplete(selected, includeSampleCase) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp)
                    .height(52.dp)
            ) {
                Text("进入 MONITUM")
            }
        }
    }
}

@Composable
private fun TemplateOptionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            }
        )
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(26.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
