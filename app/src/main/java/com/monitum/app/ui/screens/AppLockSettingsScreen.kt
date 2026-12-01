package com.monitum.app.ui.screens

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.monitum.app.data.preferences.AppLockTimeout
import com.monitum.app.security.AppLockManager
import com.monitum.app.security.ExemptionReason
import com.monitum.app.security.BiometricAuthController
import com.monitum.app.security.BiometricCapability
import com.monitum.app.ui.theme.LocalMonitumExtendedColors
import com.monitum.app.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppLockSettingsScreen(
    settingsViewModel: SettingsViewModel,
    appLockManager: AppLockManager,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }
    val prefs by settingsViewModel.preferences.collectAsState()
    val extColors = LocalMonitumExtendedColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var capability by remember { mutableStateOf(BiometricAuthController.inspectCapability(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                capability = BiometricAuthController.inspectCapability(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isBiometricAvailable = capability == BiometricCapability.AVAILABLE

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("应用锁与隐私保护") }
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
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = if (isBiometricAvailable) {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    } else {
                        extColors.pendingContainer
                    },
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Fingerprint,
                                contentDescription = null,
                                tint = if (isBiometricAvailable) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    extColors.pending
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text("系统身份认证能力", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = BiometricAuthController.describeUnavailableCapability(capability),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (capability == BiometricCapability.NONE_ENROLLED) {
                            OutlinedButton(
                                onClick = {
                                    appLockManager.grantExternalActivityExemption(ExemptionReason.SYSTEM_BIOMETRIC_ENROLL)
                                    runCatching {
                                        context.startActivity(BiometricAuthController.buildEnrollSecurityIntent())
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("前往系统设置录入指纹或锁屏密码")
                            }
                        }
                    }
                }
            }

            item {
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
                        ListItem(
                            headlineContent = { Text("启用系统生物识别应用锁") },
                            supportingContent = {
                                Text("使用强生物识别或设备锁屏凭证保护本地敏感数据")
                            },
                            leadingContent = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                            trailingContent = {
                                Switch(
                                    checked = prefs.appLockEnabled,
                                    enabled = isBiometricAvailable || prefs.appLockEnabled,
                                    onCheckedChange = { targetEnabled ->
                                        val host = activity
                                        if (host == null) {
                                            settingsViewModel.setAppLockEnabled(targetEnabled)
                                            return@Switch
                                        }
                                        appLockManager.grantExternalActivityExemption(ExemptionReason.APPLOCK_TOGGLE_PROMPT)
                                        BiometricAuthController.authenticate(
                                            activity = host,
                                            title = if (targetEnabled) "验证以启用应用锁" else "验证以关闭应用锁",
                                            subtitle = "请完成系统生物识别或锁屏密码确认",
                                            onSuccess = {
                                                settingsViewModel.setAppLockEnabled(targetEnabled)
                                            },
                                            onError = { err ->
                                                scope.launch { snackbarHostState.showSnackbar(err) }
                                            }
                                        )
                                    },
                                    modifier = Modifier.testTag("app_lock_master_switch")
                                )
                            }
                        )

                        if (prefs.appLockEnabled) {
                            HorizontalDivider()
                            ListItem(
                                headlineContent = { Text("冷启动时要求验证") },
                                supportingContent = { Text("完全退出或重启应用后，展示任何任务内容前先行锁定") },
                                trailingContent = {
                                    Switch(
                                        checked = prefs.appLockOnColdStart,
                                        onCheckedChange = { settingsViewModel.setAppLockOnColdStart(it) },
                                        modifier = Modifier.testTag("app_lock_cold_start_switch")
                                    )
                                }
                            )
                            HorizontalDivider()
                            Text("切入后台自动锁定时间", style = MaterialTheme.typography.labelMedium)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AppLockTimeout.entries.forEach { timeout ->
                                    FilterChip(
                                        selected = prefs.appLockTimeout == timeout,
                                        onClick = { settingsViewModel.setAppLockTimeout(timeout) },
                                        label = { Text(timeout.labelZh, maxLines = 1, softWrap = false) },
                                        modifier = Modifier.testTag("app_lock_timeout_${timeout.name}")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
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
                            text = "额外隐私防护（可选）",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )

                        ListItem(
                            headlineContent = { Text("禁止截屏与最近任务预览") },
                            supportingContent = { Text("开启 FLAG_SECURE，禁止系统截屏、录屏及最近任务缩略图缓存") },
                            leadingContent = { Icon(Icons.Outlined.Security, contentDescription = null) },
                            trailingContent = {
                                Switch(
                                    checked = prefs.appLockFlagSecure,
                                    enabled = prefs.appLockEnabled,
                                    onCheckedChange = { settingsViewModel.setAppLockFlagSecure(it) },
                                    modifier = Modifier.testTag("app_lock_flag_secure_switch")
                                )
                            }
                        )

                        HorizontalDivider()

                        ListItem(
                            headlineContent = { Text("锁屏通知隐藏任务详情") },
                            supportingContent = { Text("开启后到期提醒照常准时响铃，但在锁屏界面仅显示中性提示") },
                            leadingContent = { Icon(Icons.Outlined.NotificationsOff, contentDescription = null) },
                            trailingContent = {
                                Switch(
                                    checked = prefs.appLockHideNotificationDetails,
                                    enabled = prefs.appLockEnabled,
                                    onCheckedChange = { settingsViewModel.setAppLockHideNotificationDetails(it) },
                                    modifier = Modifier.testTag("app_lock_notification_privacy_switch")
                                )
                            }
                        )
                    }
                }
            }

            item {
                Text(
                    text = "隐私边界说明：应用锁相关开关与超时策略仅保存在当前设备本地（DataStore），绝不会随备份上传至 Google Drive。应用处于锁定状态时，后台自动加密备份与系统定时提醒不受影响。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }
}

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}
