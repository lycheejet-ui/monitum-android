package com.monitum.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.monitum.app.reminder.AndroidAlarmScheduler
import com.monitum.app.reminder.NotificationHelper
import com.monitum.app.reminder.NotificationPostResult
import com.monitum.app.reminder.ReminderDiagnosticsSnapshot
import com.monitum.app.reminder.ReminderDiagnosticsStore
import com.monitum.app.reminder.ReminderManager
import com.monitum.app.ui.components.ReminderPermissionBanner
import com.monitum.app.ui.components.openChannelNotificationSettings
import com.monitum.app.ui.components.openExactAlarmSettings
import com.monitum.app.util.DateTimeUtils
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderDiagnosticsScreen(
    reminderManager: ReminderManager,
    notificationHelper: NotificationHelper,
    alarmScheduler: AndroidAlarmScheduler,
    diagnosticsStore: ReminderDiagnosticsStore,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var snapshot by remember { mutableStateOf<ReminderDiagnosticsSnapshot?>(null) }

    suspend fun reload(reconcileFirst: Boolean = false) {
        if (reconcileFirst) {
            reminderManager.reconcileAll()
        }
        snapshot = reminderManager.getDiagnosticsSnapshot()
    }

    LaunchedEffect(Unit) {
        reload(reconcileFirst = false)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch { reload(reconcileFirst = false) }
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
                title = { Text("提醒诊断与测试") },
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            reload(reconcileFirst = true)
                            snackbarHostState.showSnackbar("已重新对账活跃提醒并刷新状态")
                        }
                    }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "刷新诊断状态")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ReminderPermissionBanner()
            }

            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("即时测试与权限快捷入口", style = MaterialTheme.typography.titleMedium)

                        Button(
                            onClick = {
                                scope.launch {
                                    val result = notificationHelper.showTestNotificationNow("诊断页即时测试")
                                    val msg = when (result) {
                                        is NotificationPostResult.Posted -> {
                                            diagnosticsStore.recordNotificationPosted()
                                            "已发送测试通知，请查看系统通知栏与提示音"
                                        }
                                        is NotificationPostResult.Blocked -> {
                                            diagnosticsStore.recordError("测试通知被拦截：${result.reason}")
                                            "测试通知被拦截：${result.reason}"
                                        }
                                        is NotificationPostResult.Failed -> {
                                            diagnosticsStore.recordError("测试通知异常：${result.error}")
                                            "测试通知发送失败：${result.error}"
                                        }
                                    }
                                    reload(reconcileFirst = false)
                                    snackbarHostState.showSnackbar(msg)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.NotificationsActive, contentDescription = null)
                            Text("  立即发送测试通知")
                        }

                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val (triggerAt, isExact) = alarmScheduler.scheduleTestReminderInSeconds(10)
                                    reload(reconcileFirst = false)
                                    snackbarHostState.showSnackbar(
                                        "已安排 10 秒后触发（${DateTimeUtils.formatEpochMillis(triggerAt)} · ${if (isExact) "精确闹钟" else "近似闹钟"}）"
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.Schedule, contentDescription = null)
                            Text("  10 秒后测试定时提醒")
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    openChannelNotificationSettings(context, NotificationHelper.CHANNEL_TASK_REMINDERS)
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.Settings, contentDescription = null)
                                Text(" 打开通知设置")
                            }
                            OutlinedButton(
                                onClick = {
                                    if (!openExactAlarmSettings(context)) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar("当前系统版本无需额外开启精确闹钟授权")
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.Alarm, contentDescription = null)
                                Text(" 打开精确闹钟权限")
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    reload(reconcileFirst = true)
                                    snackbarHostState.showSnackbar("已完成全部提醒重新对账与状态刷新")
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null)
                            Text("  刷新诊断状态")
                        }
                    }
                }
            }

            snapshot?.let { data ->
                item {
                    val health = data.channelHealth
                    val diag = data.diagnostics
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("系统与通道诊断详情（11 项）", style = MaterialTheme.typography.titleMedium)

                            DiagnosticStatusRow(
                                label = "1. POST_NOTIFICATIONS 权限",
                                value = if (health.hasNotificationPermission) "已授予" else "未授予（将无法弹窗）",
                                isHealthy = health.hasNotificationPermission
                            )
                            DiagnosticStatusRow(
                                label = "2. 应用通知总开关",
                                value = if (health.areAppNotificationsEnabled) "已开启" else "系统已禁用",
                                isHealthy = health.areAppNotificationsEnabled
                            )
                            DiagnosticStatusRow(
                                label = "3. 提醒通知渠道 ID",
                                value = "${health.channelId}（${if (health.channelExists) "已创建" else "缺失"}）",
                                isHealthy = health.channelExists
                            )
                            DiagnosticStatusRow(
                                label = "4. 通知渠道开关状态",
                                value = if (health.channelEnabled) "已启用" else "已关闭",
                                isHealthy = health.channelEnabled
                            )
                            DiagnosticStatusRow(
                                label = "5. 通知渠道重要性",
                                value = health.channelImportanceLabel,
                                isHealthy = health.channelImportance >= android.app.NotificationManager.IMPORTANCE_DEFAULT
                            )
                            DiagnosticStatusRow(
                                label = "6. 渠道提示音配置",
                                value = if (health.channelSoundEnabled) {
                                    "已启用（${health.channelSoundUri ?: "系统默认"}）"
                                } else {
                                    "已静音（无提示音 URI）"
                                },
                                isHealthy = health.channelSoundEnabled
                            )
                            DiagnosticStatusRow(
                                label = "7. 精确闹钟权限",
                                value = if (data.canScheduleExactAlarms) "已授予（准点触发）" else "未授予（系统可能延迟）",
                                isHealthy = data.canScheduleExactAlarms
                            )
                            DiagnosticStatusRow(
                                label = "8. 当前活跃提醒与下次计划",
                                value = "共 ${data.activeScheduledCount} 条 · 下次 ${data.nextScheduledAt?.let(DateTimeUtils::formatEpochMillis) ?: "无"}",
                                isHealthy = true
                            )
                            DiagnosticStatusRow(
                                label = "9. 最近收到闹钟触发",
                                value = buildString {
                                    append(diag.lastAlarmReceivedAt?.let(DateTimeUtils::formatEpochMillis) ?: "尚无记录")
                                    diag.lastAlarmSummary?.let { append("（$it）") }
                                },
                                isHealthy = true
                            )
                            DiagnosticStatusRow(
                                label = "10. 最近成功发送通知",
                                value = diag.lastNotificationPostedAt?.let(DateTimeUtils::formatEpochMillis) ?: "尚无记录",
                                isHealthy = true
                            )
                            DiagnosticStatusRow(
                                label = "11. 最近执行异常 / 拦截",
                                value = diag.lastExecutionError?.let {
                                    val at = diag.lastExecutionErrorAt?.let(DateTimeUtils::formatEpochMillis).orEmpty()
                                    if (at.isNotEmpty()) "$it（$at）" else it
                                } ?: "无",
                                isHealthy = diag.lastExecutionError == null,
                                showDivider = false
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticStatusRow(
    label: String,
    value: String,
    isHealthy: Boolean,
    showDivider: Boolean = true
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.46f)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = if (isHealthy) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.error
                },
                modifier = Modifier.weight(0.54f)
            )
        }
        if (showDivider) {
            HorizontalDivider()
        }
    }
}
