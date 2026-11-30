package com.monitum.app.ui.components

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import com.monitum.app.MonitumApplication
import com.monitum.app.reminder.AndroidAlarmScheduler
import com.monitum.app.reminder.NotificationChannelHealth
import com.monitum.app.reminder.NotificationHelper
import kotlinx.coroutines.launch

internal fun openAppNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
        .onFailure {
            val fallback = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(fallback) }
        }
}

internal fun openChannelNotificationSettings(
    context: Context,
    channelId: String = NotificationHelper.CHANNEL_TASK_REMINDERS
) {
    val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { openAppNotificationSettings(context) }
}

internal fun openExactAlarmSettings(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    val intent = Intent(
        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { context.startActivity(intent) }.isSuccess
}

private data class BannerPermissionSnapshot(
    val channelHealth: NotificationChannelHealth,
    val canScheduleExactAlarms: Boolean
) {
    val isNotificationsHealthy: Boolean
        get() = channelHealth.hasNotificationPermission &&
            channelHealth.areAppNotificationsEnabled &&
            channelHealth.channelEnabled &&
            channelHealth.channelSoundEnabled

    val isAllHealthy: Boolean
        get() = isNotificationsHealthy &&
            (canScheduleExactAlarms || Build.VERSION.SDK_INT < Build.VERSION_CODES.S)
}

@Composable
fun ReminderPermissionBanner(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val notificationHelper = remember(context) { NotificationHelper(context) }
    val scheduler = remember(context) { AndroidAlarmScheduler(context) }

    fun readSnapshot(): BannerPermissionSnapshot = BannerPermissionSnapshot(
        channelHealth = notificationHelper.inspectChannelHealth(NotificationHelper.CHANNEL_TASK_REMINDERS),
        canScheduleExactAlarms = scheduler.canScheduleExactAlarms()
    )

    var snapshot by remember { mutableStateOf(readSnapshot()) }
    var wasAllHealthy by remember { mutableStateOf(snapshot.isAllHealthy) }

    fun refreshAndReconcileIfRestored() {
        val latest = readSnapshot()
        snapshot = latest
        if (!wasAllHealthy && latest.isNotificationsHealthy) {
            (context.applicationContext as? MonitumApplication)?.let { app ->
                scope.launch { app.container.reminderManager.reconcileAll() }
            }
        }
        wasAllHealthy = latest.isAllHealthy
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshAndReconcileIfRestored()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            openAppNotificationSettings(context)
        }
        refreshAndReconcileIfRestored()
    }

    if (snapshot.isAllHealthy) return

    val health = snapshot.channelHealth
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!health.hasNotificationPermission || !health.areAppNotificationsEnabled) {
            BannerRowCard(
                isError = true,
                icon = Icons.Outlined.NotificationsOff,
                message = if (!health.hasNotificationPermission) {
                    "未开启通知权限，提醒将无法弹出系统通知。"
                } else {
                    "系统设置中已禁用本应用通知，请前往重新开启。"
                },
                actionLabel = "去开启",
                onAction = {
                    if (!health.hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        openAppNotificationSettings(context)
                    }
                }
            )
        } else if (!health.channelEnabled || !health.channelSoundEnabled) {
            BannerRowCard(
                isError = true,
                icon = Icons.AutoMirrored.Outlined.VolumeOff,
                message = if (!health.channelEnabled) {
                    "「精准任务提醒」通知渠道已关闭，到期将不会显示通知。"
                } else {
                    "「精准任务提醒」通知渠道当前已静音或重要性不足，请开启提示音与横幅通知。"
                },
                actionLabel = "去设置",
                onAction = {
                    openChannelNotificationSettings(context, NotificationHelper.CHANNEL_TASK_REMINDERS)
                }
            )
        }

        if (!snapshot.canScheduleExactAlarms && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            BannerRowCard(
                isError = false,
                icon = Icons.Outlined.Schedule,
                message = "未授予「闹钟和提醒」精确权限，当前仅能保证近似时间送达。",
                actionLabel = "去授权",
                onAction = { openExactAlarmSettings(context) }
            )
        }
    }
}

@Composable
private fun BannerRowCard(
    isError: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    message: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    val containerColor = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}
