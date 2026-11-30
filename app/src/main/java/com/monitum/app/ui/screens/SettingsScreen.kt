package com.monitum.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.monitum.app.BuildConfig
import com.monitum.app.data.local.entity.CloudSyncState
import com.monitum.app.data.preferences.AppLanguage
import com.monitum.app.data.preferences.DriveAuthState
import com.monitum.app.data.preferences.DriveBackupStatus
import com.monitum.app.data.preferences.TerminologyMode
import com.monitum.app.data.preferences.ThemeMode
import com.monitum.app.reminder.AndroidAlarmScheduler
import com.monitum.app.reminder.NotificationHelper
import com.monitum.app.util.DateTimeUtils
import com.monitum.app.ui.components.MonitumBrandMark
import com.monitum.app.ui.components.ReminderPermissionBanner
import com.monitum.app.ui.theme.MonitumColorPalettes
import com.monitum.app.ui.viewmodel.SettingsViewModel
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
    onOpenTemplates: () -> Unit = {},
    onOpenColorTheme: () -> Unit = {},
    onOpenAppLockSettings: () -> Unit = {},
    onOpenArchive: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenReminderDiagnostics: () -> Unit
) {
    val prefs by viewModel.preferences.collectAsState()
    val syncState by viewModel.backupSyncState.collectAsState()
    var showDueTimePicker by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val notificationHelper = remember(context) { NotificationHelper(context) }
    val alarmScheduler = remember(context) { AndroidAlarmScheduler(context) }
    var channelHealth by remember { mutableStateOf(notificationHelper.inspectChannelHealth()) }
    var canExactAlarm by remember { mutableStateOf(alarmScheduler.canScheduleExactAlarms()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                channelHealth = notificationHelper.inspectChannelHealth()
                canExactAlarm = alarmScheduler.canScheduleExactAlarms()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("设置") }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SectionCard(title = "术语与语言") {
                    Text("界面术语风格", style = MaterialTheme.typography.labelMedium)
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TerminologyCategorySection(
                            title = "通用",
                            hierarchySummary = "分组 · 清单 · 任务 · 子任务",
                            selected = prefs.terminologyMode == TerminologyMode.GENERAL,
                            onClick = { viewModel.setTerminologyMode(TerminologyMode.GENERAL) },
                            modifier = Modifier.testTag("terminology_option_GENERAL")
                        )
                        TerminologyCategorySection(
                            title = "律政",
                            hierarchySummary = "阶段 · 案件 · 任务 · 步骤",
                            selected = prefs.terminologyMode == TerminologyMode.LEGAL,
                            onClick = { viewModel.setTerminologyMode(TerminologyMode.LEGAL) },
                            modifier = Modifier.testTag("terminology_option_LEGAL")
                        )
                    }

                    Text("应用语言", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = prefs.appLanguage == AppLanguage.ZH_CN,
                            onClick = { viewModel.setAppLanguage(AppLanguage.ZH_CN) },
                            label = { Text("简体中文", maxLines = 1, softWrap = false) }
                        )
                        FilterChip(
                            selected = prefs.appLanguage == AppLanguage.EN,
                            onClick = { viewModel.setAppLanguage(AppLanguage.EN) },
                            label = { Text("English", maxLines = 1, softWrap = false) }
                        )
                        FilterChip(
                            selected = prefs.appLanguage == AppLanguage.SYSTEM,
                            onClick = { viewModel.setAppLanguage(AppLanguage.SYSTEM) },
                            label = { Text("跟随系统", maxLines = 1, softWrap = false) }
                        )
                    }
                }
            }

            item {
                val activeSpec = MonitumColorPalettes.specFor(prefs.colorTheme)
                val previewDark = when (prefs.themeMode) {
                    ThemeMode.LIGHT -> false
                    ThemeMode.DARK -> true
                    ThemeMode.SYSTEM -> isSystemInDarkTheme()
                }
                SectionCard(title = "外观与主题") {
                    ListItem(
                        headlineContent = { Text("配色主题") },
                        supportingContent = {
                            Text(
                                if (prefs.useDynamicColor) {
                                    "当前正在跟随系统动态取色（已选：${activeSpec.displayNameZh}）"
                                } else {
                                    "${activeSpec.displayNameZh}（${activeSpec.displayNameEn}）"
                                }
                            )
                        },
                        leadingContent = { Icon(Icons.Outlined.Palette, contentDescription = null) },
                        trailingContent = {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                activeSpec.swatchesFor(previewDark).take(4).forEach { swatch ->
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(swatch)
                                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .clickable(onClick = onOpenColorTheme)
                            .testTag("settings_color_theme_item")
                    )
                    HorizontalDivider()
                    Text("明暗模式", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = prefs.themeMode == ThemeMode.SYSTEM,
                            onClick = { viewModel.setThemeMode(ThemeMode.SYSTEM) },
                            label = { Text("跟随系统", maxLines = 1, softWrap = false) }
                        )
                        FilterChip(
                            selected = prefs.themeMode == ThemeMode.LIGHT,
                            onClick = { viewModel.setThemeMode(ThemeMode.LIGHT) },
                            label = { Text("浅色", maxLines = 1, softWrap = false) }
                        )
                        FilterChip(
                            selected = prefs.themeMode == ThemeMode.DARK,
                            onClick = { viewModel.setThemeMode(ThemeMode.DARK) },
                            label = { Text("深色", maxLines = 1, softWrap = false) }
                        )
                    }

                    ListItem(
                        headlineContent = { Text("跟随系统 Material You 动态取色") },
                        supportingContent = { Text("关闭时使用「${activeSpec.displayNameZh}」MONITUM 精选主题") },
                        trailingContent = {
                            Switch(
                                checked = prefs.useDynamicColor,
                                onCheckedChange = { viewModel.setUseDynamicColor(it) }
                            )
                        }
                    )
                }
            }

            item {
                SectionCard(title = "隐私与安全") {
                    ListItem(
                        headlineContent = { Text("应用锁") },
                        supportingContent = {
                            Text(
                                if (prefs.appLockEnabled) {
                                    "已开启 · 切入后台 ${prefs.appLockTimeout.labelZh}"
                                } else {
                                    "未开启 · 支持系统生物识别与锁屏密码保护"
                                }
                            )
                        },
                        leadingContent = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                        modifier = Modifier
                            .clickable(onClick = onOpenAppLockSettings)
                            .testTag("settings_app_lock_item")
                    )
                }
            }

            item {
                SectionCard(title = "提醒默认设置") {
                    ReminderPermissionBanner()
                    ListItem(
                        headlineContent = { Text("截止日期当日通知") },
                        supportingContent = {
                            Text(
                                if (prefs.dueDateReminderEnabled) {
                                    String.format(
                                        Locale.US,
                                        "仅设截止日期时，默认于 %02d:%02d 发送到期通知",
                                        prefs.dueDateReminderHour,
                                        prefs.dueDateReminderMinute
                                    )
                                } else {
                                    "已关闭自动截止日通知"
                                }
                            )
                        },
                        trailingContent = {
                            Switch(
                                checked = prefs.dueDateReminderEnabled,
                                onCheckedChange = {
                                    viewModel.setDueDateReminder(
                                        it,
                                        prefs.dueDateReminderHour,
                                        prefs.dueDateReminderMinute
                                    )
                                }
                            )
                        },
                        modifier = Modifier.clickable { showDueTimePicker = true }
                    )
                    HorizontalDivider()
                    val isReminderHealthy = channelHealth.hasNotificationPermission &&
                        channelHealth.areAppNotificationsEnabled &&
                        channelHealth.channelEnabled &&
                        channelHealth.channelSoundEnabled &&
                        canExactAlarm
                    val reminderHealthText = if (isReminderHealthy) {
                        "正常（渠道 ${channelHealth.channelId} · 已开启提示音与精确闹钟）"
                    } else {
                        "需要检查权限或声音设置（点击查看诊断与即时测试）"
                    }
                    ListItem(
                        headlineContent = { Text("提醒诊断与测试") },
                        supportingContent = { Text(reminderHealthText) },
                        leadingContent = { Icon(Icons.Outlined.NotificationsActive, contentDescription = null) },
                        modifier = Modifier.clickable(onClick = onOpenReminderDiagnostics)
                    )
                    Text("通知稍后提醒时长", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(15, 30, 60).forEach { mins ->
                            FilterChip(
                                selected = prefs.snoozeMinutes == mins,
                                onClick = { viewModel.setSnoozeMinutes(mins) },
                                label = { Text("${mins} 分钟", maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                }
            }

            item {
                SectionCard(title = "数据与备份") {
                    ListItem(
                        headlineContent = { Text("流程模板库") },
                        supportingContent = { Text("管理可复用的标准办案与工作流程模板") },
                        leadingContent = { Icon(Icons.Outlined.AccountTree, contentDescription = null) },
                        modifier = Modifier
                            .clickable(onClick = onOpenTemplates)
                            .testTag("settings_templates_item")
                    )
                    HorizontalDivider()
                    ListItem(
                        headlineContent = { Text("已归档项目") },
                        leadingContent = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                        modifier = Modifier.clickable(onClick = onOpenArchive)
                    )
                    HorizontalDivider()
                    ListItem(
                        headlineContent = { Text("回收站") },
                        leadingContent = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                        modifier = Modifier.clickable(onClick = onOpenTrash)
                    )
                    HorizontalDivider()
                    val driveSummary = when {
                        prefs.driveAccountEmail.isNullOrBlank() ->
                            "Google Drive 未连接 · 本地 SQLCipher 加密已启用"
                        prefs.driveAuthState != DriveAuthState.AUTHORIZED ->
                            "Google 账号：${prefs.driveAccountEmail}（待完成 Drive 授权）"
                        syncState?.parsedSyncState == CloudSyncState.PENDING_UPLOAD ||
                            syncState?.parsedSyncState == CloudSyncState.UPLOADING ->
                            "有待自动同步变更（修订 v${syncState?.currentRevision ?: 0}）"
                        syncState?.parsedSyncState == CloudSyncState.OFFLINE_PENDING ->
                            "离线待同步 · 联网后自动补传"
                        prefs.driveBackupStatus == DriveBackupStatus.SUCCESS && prefs.driveLastBackupAt != null ->
                            "Google Drive 已同步：${prefs.driveAccountEmail} · 上次 ${DateTimeUtils.formatEpochMillis(prefs.driveLastBackupAt!!)}"
                        else ->
                            "Google Drive 已授权：${prefs.driveAccountEmail}"
                    }
                    ListItem(
                        headlineContent = { Text("数据保护与云端备份") },
                        supportingContent = { Text(driveSummary) },
                        leadingContent = { Icon(Icons.Outlined.Backup, contentDescription = null) },
                        modifier = Modifier
                            .clickable(onClick = onOpenBackup)
                            .testTag("settings_backup_item")
                    )
                }
            }

            item {
                SectionCard(title = "关于 MONITUM") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        MonitumBrandMark(size = 48.dp, cornerRadius = 12.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "MONITUM v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Remember Every Commitment.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDueTimePicker) {
        val timeState = rememberTimePickerState(
            initialHour = prefs.dueDateReminderHour,
            initialMinute = prefs.dueDateReminderMinute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showDueTimePicker = false },
            title = { Text("设置截止日通知时间") },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.setDueDateReminder(true, timeState.hour, timeState.minute)
                        showDueTimePicker = false
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showDueTimePicker = false }) { Text("取消") }
            }
        )
    }
}

@Composable
fun TerminologyCategorySection(
    title: String,
    hierarchySummary: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        shape = shape,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RadioButton(
                selected = selected,
                onClick = null
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = hierarchySummary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}
