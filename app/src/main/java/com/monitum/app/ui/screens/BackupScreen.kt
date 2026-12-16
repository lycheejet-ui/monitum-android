package com.monitum.app.ui.screens

import android.accounts.AccountManager
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.monitum.app.data.backup.BackupManager
import com.monitum.app.data.backup.BackupPasswordStore
import com.monitum.app.data.backup.BackupPreview
import com.monitum.app.data.backup.BackupValidationResult
import com.monitum.app.data.backup.ImportMode
import com.monitum.app.data.drive.BackupTriggerKind
import com.monitum.app.data.drive.CloudBackupCoordinator
import com.monitum.app.data.drive.DriveBackupFile
import com.monitum.app.data.drive.DriveBackupInspection
import com.monitum.app.data.drive.DriveBackupNaming
import com.monitum.app.data.drive.DriveBackupScheduler
import com.monitum.app.data.drive.DriveDiagnosticSnapshot
import com.monitum.app.data.drive.DriveDiagnosticsStore
import com.monitum.app.data.drive.DriveOperationOutcome
import com.monitum.app.data.drive.DriveTokenResult
import com.monitum.app.data.drive.GoogleDriveAuthManager
import com.monitum.app.data.drive.GoogleDriveBackupManager
import com.monitum.app.data.drive.PendingResolutionException
import com.monitum.app.data.local.entity.BackupSyncStateEntity
import com.monitum.app.data.local.entity.CloudSyncState
import com.monitum.app.data.preferences.DriveAuthState
import com.monitum.app.data.preferences.DriveBackupFrequency
import com.monitum.app.data.preferences.DriveBackupStatus
import com.monitum.app.data.preferences.UserPreferences
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.security.AppLockManager
import com.monitum.app.ui.theme.LocalMonitumExtendedColors
import com.monitum.app.util.DateTimeUtils
import com.monitum.app.util.MonitumLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

sealed interface PendingConsentAction {
    data object AuthorizeOnly : PendingConsentAction
    data object Backup : PendingConsentAction
    data object RefreshHistory : PendingConsentAction
    data class InspectRestore(val file: DriveBackupFile) : PendingConsentAction
    data class DeleteRemote(val file: DriveBackupFile) : PendingConsentAction
}

class BackupViewModel(
    private val backupManager: BackupManager,
    private val driveBackupManager: GoogleDriveBackupManager,
    private val driveAuthManager: GoogleDriveAuthManager,
    private val passwordStore: BackupPasswordStore,
    private val preferencesRepository: UserPreferencesRepository,
    private val scheduler: DriveBackupScheduler,
    private val diagnosticsStore: DriveDiagnosticsStore? = null,
    private val cloudBackupCoordinator: CloudBackupCoordinator? = null,
    private val appLockManager: AppLockManager? = null
) : ViewModel() {
    val preferences: StateFlow<UserPreferences> = preferencesRepository.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    val syncState: StateFlow<BackupSyncStateEntity?> =
        (cloudBackupCoordinator?.observeSyncState() ?: flowOf(null))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val driveProgress = driveBackupManager.progress
    val remoteFiles = driveBackupManager.remoteFiles
    val diagnosticsSnapshot: StateFlow<DriveDiagnosticSnapshot> =
        diagnosticsStore?.snapshot ?: MutableStateFlow(DriveDiagnosticSnapshot()).asStateFlow()

    fun grantExternalExemption(reason: com.monitum.app.security.ExemptionReason) {
        appLockManager?.grantExternalActivityExemption(reason)
    }

    private val _hasCachedPassword = MutableStateFlow(passwordStore.hasCachedPassword())
    val hasCachedPassword = _hasCachedPassword.asStateFlow()

    private val _pendingPreview = MutableStateFlow<BackupPreview?>(null)
    val pendingPreview = _pendingPreview.asStateFlow()

    private val _pendingDriveInspection = MutableStateFlow<DriveBackupInspection?>(null)
    val pendingDriveInspection = _pendingDriveInspection.asStateFlow()

    private var activeConsentAction: PendingConsentAction = PendingConsentAction.AuthorizeOnly
    private val _resolutionEvents = Channel<PendingIntent>(Channel.BUFFERED)
    val resolutionEvents = _resolutionEvents.receiveAsFlow()

    private val _messages = MutableSharedFlow<String>()
    val messages = _messages.asSharedFlow()

    fun buildAccountChooserIntent() = driveAuthManager.buildGoogleAccountChooserIntent()

    fun recordPendingIntentLaunch(launched: Boolean, detail: String? = null) {
        diagnosticsStore?.recordPendingIntentLaunched(launched, detail)
    }

    fun onGoogleAccountPicked(email: String) {
        viewModelScope.launch {
            preferencesRepository.setSelectedDriveAccount(email)
            syncWorkManagerFromPrefs()
            connectOrAuthorizeGoogleDrive(PendingConsentAction.AuthorizeOnly)
        }
    }

    fun onAccountChooserCanceled() {
        viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            if (prefs.driveAccountEmail.isNullOrBlank()) {
                _messages.emit("未指定系统账号，请点击「连接并授权 Google Drive」完成授权。")
            } else {
                _messages.emit("已保留当前账号选择。")
            }
        }
    }

    /**
     * Initiates Google Identity Services authorization directly.
     * Supports both Path A (hasResolution == false -> immediate token & Drive API verification)
     * and Path B (hasResolution == true -> one-shot PendingIntent consent resolution).
     */
    fun connectOrAuthorizeGoogleDrive(action: PendingConsentAction = PendingConsentAction.AuthorizeOnly) {
        viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            val email = prefs.driveAccountEmail.orEmpty()
            val res = driveAuthManager.acquireAccessToken(
                email = email,
                allowResolutionUi = true,
                forceRefresh = false
            )
            handleTokenAcquisitionResult(res, action)
        }
    }

    fun onConsentResolutionResult(
        activity: Activity?,
        resultCode: Int,
        data: Intent?
    ) {
        val action = activeConsentAction
        viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            val email = prefs.driveAccountEmail.orEmpty()
            val parsed = driveAuthManager.parseResolutionResult(
                activity = activity,
                resultCode = resultCode,
                data = data,
                fallbackEmail = email
            )
            handleTokenAcquisitionResult(parsed, action)
        }
    }

    private suspend fun enqueueResolution(
        pendingIntent: PendingIntent,
        action: PendingConsentAction
    ) {
        activeConsentAction = action
        preferencesRepository.setDriveAuthState(DriveAuthState.DRIVE_AUTH_PENDING)
        _resolutionEvents.send(pendingIntent)
    }

    private suspend fun handleTokenAcquisitionResult(
        result: DriveTokenResult,
        action: PendingConsentAction
    ) {
        val prefs = preferencesRepository.preferences.first()
        val existingEmail = prefs.driveAccountEmail
        when (result) {
            is DriveTokenResult.Token -> {
                val candidateEmail = result.grantedEmail ?: existingEmail
                when (val outcome = driveBackupManager.completeAndVerifyAuthorization(result.accessToken, candidateEmail)) {
                    is DriveOperationOutcome.Success -> {
                        syncWorkManagerFromPrefs()
                        cloudBackupCoordinator?.syncPendingStateIfNeeded()
                        when (action) {
                            PendingConsentAction.AuthorizeOnly -> _messages.emit(outcome.message)
                            PendingConsentAction.RefreshHistory -> _messages.emit(outcome.message)
                            PendingConsentAction.Backup -> triggerManualDriveBackup()
                            is PendingConsentAction.InspectRestore -> inspectDriveBackupForRestore(action.file)
                            is PendingConsentAction.DeleteRemote -> deleteDriveBackup(action.file)
                        }
                    }
                    is DriveOperationOutcome.NeedsResolution -> enqueueResolution(outcome.pendingIntent, action)
                    is DriveOperationOutcome.RetryableError -> _messages.emit(outcome.message)
                    is DriveOperationOutcome.Failure -> _messages.emit(outcome.message)
                }
            }
            is DriveTokenResult.NeedsResolution -> enqueueResolution(result.pendingIntent, action)
            DriveTokenResult.Canceled -> {
                preferencesRepository.setDriveAuthState(
                    DriveAuthState.DRIVE_AUTH_CANCELED,
                    detail = "已取消 Google Drive 访问授权，可随时点击「连接并授权 Google Drive」重试。"
                )
                _messages.emit("已取消 Google Drive 访问授权。")
            }
            DriveTokenResult.ScopeDenied -> {
                preferencesRepository.setDriveAuthState(
                    DriveAuthState.DRIVE_AUTH_DENIED,
                    detail = "授权完成但未授予「Google Drive 文件（drive.file）」权限，请在授权页面勾选后重试。"
                )
                _messages.emit("未授予 Google Drive 文件权限，无法备份。")
            }
            is DriveTokenResult.AuthRevoked -> {
                preferencesRepository.setDriveAuthState(DriveAuthState.AUTH_REVOKED, detail = result.message)
                _messages.emit(result.message)
            }
            is DriveTokenResult.NetworkUnavailable -> {
                preferencesRepository.setDriveAuthState(DriveAuthState.NETWORK_UNAVAILABLE, detail = result.message)
                _messages.emit(result.message)
            }
            is DriveTokenResult.ApiUnavailable -> {
                preferencesRepository.setDriveAuthState(DriveAuthState.DRIVE_API_UNAVAILABLE, detail = result.message)
                _messages.emit(result.message)
            }
            DriveTokenResult.AccountNotSelected -> {
                preferencesRepository.setDriveAuthState(DriveAuthState.ACCOUNT_NOT_SELECTED)
                _messages.emit("请点击「连接并授权 Google Drive」完成登录与授权。")
            }
        }
    }

    fun disconnectGoogleAccount() {
        viewModelScope.launch {
            val currentEmail = preferencesRepository.preferences.first().driveAccountEmail
            driveAuthManager.revokeAccessOnDisconnect(currentEmail)
            preferencesRepository.clearDriveAccount()
            driveBackupManager.clearLocalHistoryCache()
            syncWorkManagerFromPrefs()
            _messages.emit("已断开并撤销本应用的 Google Drive 授权。")
        }
    }

    fun setEncryptionPassword(password: String) {
        viewModelScope.launch {
            passwordStore.savePassword(password.toCharArray())
            _hasCachedPassword.value = passwordStore.hasCachedPassword()
            cloudBackupCoordinator?.syncPendingStateIfNeeded()
            _messages.emit("备份加密密码已设置并受 Android Keystore 本地保护。")
        }
    }

    fun clearCachedPassword() {
        passwordStore.clearPassword()
        _hasCachedPassword.value = false
        viewModelScope.launch {
            _messages.emit("已清除本地自动备份密码缓存。下次上传或自动备份需重新设置。")
        }
    }

    fun triggerManualDriveBackup() {
        viewModelScope.launch {
            val outcome = cloudBackupCoordinator?.runManualBackupNow(
                allowResolutionUi = true,
                trigger = BackupTriggerKind.MANUAL
            ) ?: driveBackupManager.performBackup(
                allowResolutionUi = true,
                trigger = BackupTriggerKind.MANUAL
            )
            when (outcome) {
                is DriveOperationOutcome.Success -> _messages.emit(outcome.message)
                is DriveOperationOutcome.NeedsResolution ->
                    enqueueResolution(outcome.pendingIntent, PendingConsentAction.Backup)
                is DriveOperationOutcome.RetryableError -> _messages.emit(outcome.message)
                is DriveOperationOutcome.Failure -> _messages.emit(outcome.message)
            }
        }
    }

    fun refreshHistory() {
        viewModelScope.launch {
            when (val outcome = driveBackupManager.refreshBackupHistory(allowResolutionUi = true)) {
                is DriveOperationOutcome.NeedsResolution ->
                    enqueueResolution(outcome.pendingIntent, PendingConsentAction.RefreshHistory)
                is DriveOperationOutcome.Failure -> _messages.emit(outcome.message)
                is DriveOperationOutcome.RetryableError -> _messages.emit(outcome.message)
                is DriveOperationOutcome.Success -> Unit
            }
        }
    }

    fun inspectDriveBackupForRestore(file: DriveBackupFile) {
        viewModelScope.launch {
            driveBackupManager.inspectBackup(file, allowResolutionUi = true)
                .onSuccess { inspection -> _pendingDriveInspection.value = inspection }
                .onFailure { err ->
                    if (err is PendingResolutionException) {
                        enqueueResolution(err.pendingIntent, PendingConsentAction.InspectRestore(file))
                    } else {
                        _messages.emit("读取云端备份失败：${err.localizedMessage ?: "未知错误"}")
                    }
                }
        }
    }

    fun dismissDriveInspection() {
        _pendingDriveInspection.value = null
    }

    fun confirmDriveRestore(
        file: DriveBackupFile,
        passwordInput: String,
        mode: ImportMode
    ) {
        viewModelScope.launch {
            val effectivePwd = if (passwordInput.isNotBlank()) {
                passwordInput.toCharArray()
            } else {
                passwordStore.getCachedPassword() ?: charArrayOf()
            }
            if (effectivePwd.isEmpty()) {
                _messages.emit("请输入备份加密密码。")
                return@launch
            }
            driveBackupManager.restoreBackup(file, effectivePwd, mode, allowResolutionUi = true)
                .onSuccess { summary ->
                    _pendingDriveInspection.value = null
                    _messages.emit(
                        "已从 Google Drive 恢复：${summary.importedGroups} 分组 · ${summary.importedLists} 清单 · ${summary.importedTasks} 任务 · ${summary.importedSubtasks} 步骤" +
                            summary.skippedRecurrenceOccurrences.takeIf { it > 0 }
                                ?.let { " · 跳过重复期次 $it" }.orEmpty()
                    )
                }
                .onFailure { err ->
                    if (err is PendingResolutionException) {
                        enqueueResolution(err.pendingIntent, PendingConsentAction.InspectRestore(file))
                    } else {
                        _messages.emit("云端恢复失败：${err.localizedMessage ?: "请检查加密密码或网络连接"}")
                    }
                }
        }
    }

    fun deleteDriveBackup(file: DriveBackupFile) {
        viewModelScope.launch {
            driveBackupManager.deleteBackup(file, allowResolutionUi = true)
                .onSuccess { _messages.emit("已删除云端备份：${file.name}") }
                .onFailure { err ->
                    if (err is PendingResolutionException) {
                        enqueueResolution(err.pendingIntent, PendingConsentAction.DeleteRemote(file))
                    } else {
                        _messages.emit("删除失败：${err.localizedMessage ?: "未知错误"}")
                    }
                }
        }
    }

    fun updateAutoBackupConfig(
        enabled: Boolean,
        frequency: DriveBackupFrequency,
        backupOnLaunch: Boolean,
        wifiOnly: Boolean,
        retentionCount: Int
    ) {
        viewModelScope.launch {
            preferencesRepository.setDriveAutoBackupConfig(
                enabled = enabled,
                frequency = frequency,
                backupOnLaunch = backupOnLaunch,
                wifiOnly = wifiOnly,
                retentionCount = retentionCount
            )
            val hasAccount = !preferencesRepository.preferences.first().driveAccountEmail.isNullOrBlank()
            scheduler.syncPeriodicSchedule(enabled, frequency, wifiOnly, hasAccount)
            if (enabled) {
                cloudBackupCoordinator?.syncPendingStateIfNeeded()
            }
        }
    }

    private suspend fun syncWorkManagerFromPrefs() {
        val p = preferencesRepository.preferences.first()
        scheduler.syncPeriodicSchedule(
            enabled = p.driveAutoBackupEnabled,
            frequency = p.driveAutoBackupFrequency,
            wifiOnly = p.driveWifiOnly,
            hasAccount = !p.driveAccountEmail.isNullOrBlank()
        )
    }

    // --- Local JSON Export/Import ---

    fun exportToUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val json = withContext(Dispatchers.IO) { backupManager.exportBackupJson() }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入目标文件")
                }
            }.onSuccess {
                _messages.emit("JSON 备份导出成功")
            }.onFailure {
                _messages.emit("导出失败：${it.localizedMessage ?: "未知错误"}")
            }
        }
    }

    fun inspectImportUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                        it.readText()
                    } ?: error("无法读取备份文件")
                }
                withContext(Dispatchers.IO) { backupManager.parseAndValidateBackup(raw) }
            }.onSuccess { result ->
                when (result) {
                    is BackupValidationResult.Valid -> _pendingPreview.value = result.preview
                    is BackupValidationResult.Invalid -> _messages.emit(result.reason)
                }
            }.onFailure {
                _messages.emit("读取失败：${it.localizedMessage ?: "未知错误"}")
            }
        }
    }

    fun dismissPreview() {
        _pendingPreview.value = null
    }

    fun confirmImport(mode: ImportMode) {
        val preview = _pendingPreview.value ?: return
        viewModelScope.launch {
            _pendingPreview.value = null
            runCatching {
                withContext(Dispatchers.IO) {
                    backupManager.importBackup(preview.document, mode)
                }
            }.onSuccess { summary ->
                _messages.emit(
                    "导入完成：分组 ${summary.importedGroups} · 清单 ${summary.importedLists} · 任务 ${summary.importedTasks} · 步骤 ${summary.importedSubtasks}" +
                        summary.skippedRecurrenceOccurrences.takeIf { it > 0 }
                            ?.let { " · 跳过重复期次 $it" }.orEmpty()
                )
            }.onFailure {
                _messages.emit("导入失败：${it.localizedMessage ?: "事务已回滚"}")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BackupScreen(
    viewModel: BackupViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val extColors = LocalMonitumExtendedColors.current
    val prefs by viewModel.preferences.collectAsState()
    val syncState by viewModel.syncState.collectAsState()
    val driveProgress by viewModel.driveProgress.collectAsState()
    val remoteFiles by viewModel.remoteFiles.collectAsState()
    val hasCachedPassword by viewModel.hasCachedPassword.collectAsState()
    val preview by viewModel.pendingPreview.collectAsState()
    val pendingInspection by viewModel.pendingDriveInspection.collectAsState()
    val diagnostics by viewModel.diagnosticsSnapshot.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    var confirmReplaceAll by remember { mutableStateOf(false) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var showDisconnectConfirm by remember { mutableStateOf(false) }
    var showOAuthDiagnostics by remember { mutableStateOf(false) }
    var deletingRemoteFile by remember { mutableStateOf<DriveBackupFile?>(null) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val accountPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val email = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
            if (!email.isNullOrBlank()) {
                viewModel.onGoogleAccountPicked(email)
            } else {
                viewModel.onAccountChooserCanceled()
            }
        } else {
            viewModel.onAccountChooserCanceled()
        }
    }

    val consentResolutionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onConsentResolutionResult(
            activity = context.findActivity(),
            resultCode = result.resultCode,
            data = result.data
        )
    }

    LaunchedEffect(viewModel) {
        viewModel.resolutionEvents.collect { pendingIntent ->
            runCatching {
                viewModel.grantExternalExemption(com.monitum.app.security.ExemptionReason.DRIVE_OAUTH)
                val req = IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                consentResolutionLauncher.launch(req)
            }.onSuccess {
                MonitumLogger.i("drive_pending_intent_launched", "launched=true")
                viewModel.recordPendingIntentLaunch(true)
            }.onFailure { err ->
                MonitumLogger.w("drive_pending_intent_launch_failed", "err=${err.javaClass.simpleName}")
                viewModel.recordPendingIntentLaunch(false, detail = err.localizedMessage)
                snackbarHostState.showSnackbar("无法拉起 Google 授权界面：${err.localizedMessage ?: "未知错误"}")
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            viewModel.exportToUri(context, uri)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.inspectImportUri(context, uri)
        }
    }

    val hasSelectedAccount = !prefs.driveAccountEmail.isNullOrBlank()
    val isDriveAuthorized = hasSelectedAccount && prefs.driveAuthState == DriveAuthState.AUTHORIZED

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("数据保护与备份恢复") }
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
            // Live Data Protection Summary Card
            item {
                val resolvedCloudState = when {
                    driveProgress.isBusy -> CloudSyncState.UPLOADING
                    syncState != null -> syncState!!.parsedSyncState
                    !isDriveAuthorized -> CloudSyncState.NOT_CONFIGURED
                    prefs.driveBackupStatus == DriveBackupStatus.SUCCESS -> CloudSyncState.SYNCHRONIZED
                    prefs.driveBackupStatus == DriveBackupStatus.FAILED -> CloudSyncState.ERROR
                    else -> CloudSyncState.PENDING_UPLOAD
                }
                val (syncBadgeText, syncBadgeBg, syncBadgeFg) = when (resolvedCloudState) {
                    CloudSyncState.SYNCHRONIZED -> Triple(
                        "云端已同步",
                        extColors.synchronizedContainer,
                        extColors.synchronized
                    )
                    CloudSyncState.PENDING_UPLOAD -> Triple(
                        "有待同步变更",
                        extColors.pendingContainer,
                        extColors.pending
                    )
                    CloudSyncState.UPLOADING -> Triple(
                        "正在加密上传…",
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.primary
                    )
                    CloudSyncState.OFFLINE_PENDING -> Triple(
                        "离线待补传",
                        extColors.pendingContainer,
                        extColors.pending
                    )
                    CloudSyncState.NEEDS_AUTH -> Triple(
                        "需要重新授权",
                        extColors.overdueContainer,
                        extColors.overdue
                    )
                    CloudSyncState.NEEDS_PASSWORD -> Triple(
                        "需设置备份密码",
                        extColors.pendingContainer,
                        extColors.pending
                    )
                    CloudSyncState.ERROR -> Triple(
                        "同步遇到异常",
                        extColors.overdueContainer,
                        extColors.overdue
                    )
                    CloudSyncState.NOT_CONFIGURED -> Triple(
                        "未连接云端",
                        MaterialTheme.colorScheme.surfaceVariant,
                        MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text("数据保护总览", style = MaterialTheme.typography.titleMedium)
                            }
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = syncBadgeBg
                            ) {
                                Text(
                                    text = syncBadgeText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = syncBadgeFg,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        val currentRev = syncState?.currentRevision ?: 0L
                        val backedRev = syncState?.lastBackedUpRevision ?: 0L
                        val lastOkAt = syncState?.lastSuccessfulBackupAt ?: prefs.driveLastBackupAt
                        val latestSize = syncState?.latestBackupSizeBytes
                        Text(
                            text = buildString {
                                append("数据修订：v$currentRev（云端已备份 v$backedRev）")
                                if (lastOkAt != null) {
                                    append(" · 上次成功 ${DateTimeUtils.formatEpochMillis(lastOkAt)}")
                                }
                                if (latestSize != null && latestSize > 0L) {
                                    append(" · ${formatFileSize(latestSize)}")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "本地存储采用 SQLCipher + Android Keystore 静态加密；云端备份仅申请 drive.file 最小权限，经 PBKDF2 + AES-256-GCM 独立密码加密后上传。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Google Drive Account & Status Card
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (isDriveAuthorized) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                                contentDescription = null,
                                tint = when {
                                    isDriveAuthorized -> extColors.success
                                    hasSelectedAccount -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Google Drive 加密云端备份", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = when {
                                        isDriveAuthorized -> "已授权连接：${prefs.driveAccountEmail}"
                                        hasSelectedAccount -> "已选账号：${prefs.driveAccountEmail}（尚未完成 Drive 授权）"
                                        else -> "未选择 Google 账号 · 目录：My Drive/${DriveBackupNaming.BACKUP_FOLDER_NAME}"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Explicit Authorization State Indicator (never conflates account pick with authorization)
                        val (authLabel, authColor) = when (prefs.driveAuthState) {
                            DriveAuthState.AUTHORIZED -> "授权状态：已授权访问 drive.file 专属目录" to extColors.success
                            DriveAuthState.ACCOUNT_NOT_SELECTED -> "授权状态：未选择 Google 账号" to MaterialTheme.colorScheme.onSurfaceVariant
                            DriveAuthState.AUTH_CANCELED -> "授权状态：已取消账号选择" to MaterialTheme.colorScheme.onSurfaceVariant
                            DriveAuthState.DRIVE_AUTH_PENDING -> "授权状态：等待完成 Google Drive 权限确认" to MaterialTheme.colorScheme.secondary
                            DriveAuthState.DRIVE_AUTH_CANCELED -> "授权状态：已取消 Drive 访问授权（未连接）" to MaterialTheme.colorScheme.error
                            DriveAuthState.DRIVE_AUTH_DENIED -> "授权状态：未授予 Drive 文件访问权限" to MaterialTheme.colorScheme.error
                            DriveAuthState.TOKEN_EXPIRED -> "授权状态：访问令牌已过期，请重新确认授权" to MaterialTheme.colorScheme.error
                            DriveAuthState.AUTH_REVOKED -> "授权状态：授权已失效或被外部撤销" to MaterialTheme.colorScheme.error
                            DriveAuthState.NETWORK_UNAVAILABLE -> "授权状态：网络不可用，无法验证授权" to MaterialTheme.colorScheme.error
                            DriveAuthState.DRIVE_API_UNAVAILABLE -> "授权状态：Google Drive API 或 OAuth 客户端不可用" to MaterialTheme.colorScheme.error
                        }
                        Text(
                            text = authLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = authColor
                        )
                        if (!prefs.driveAuthDetail.isNullOrBlank()) {
                            Text(
                                text = prefs.driveAuthDetail!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        // Explicit Backup Status Indicator
                        val (statusText, statusColor) = when {
                            driveProgress.isBusy ->
                                (driveProgress.message ?: "正在备份…") to MaterialTheme.colorScheme.primary
                            !isDriveAuthorized ->
                                "备份状态：等待完成 Drive 授权" to MaterialTheme.colorScheme.onSurfaceVariant
                            prefs.driveBackupStatus == DriveBackupStatus.SUCCESS ->
                                "备份状态：已成功备份 · ${prefs.driveLastBackupAt?.let { DateTimeUtils.formatEpochMillis(it) } ?: ""}" to extColors.success
                            prefs.driveBackupStatus == DriveBackupStatus.FAILED ->
                                "备份状态：备份失败 · ${prefs.driveLastError ?: "请检查网络或授权"}" to MaterialTheme.colorScheme.error
                            prefs.driveBackupStatus == DriveBackupStatus.IN_PROGRESS ->
                                "备份状态：备份进行中…" to MaterialTheme.colorScheme.primary
                            else ->
                                "备份状态：从未备份" to MaterialTheme.colorScheme.onSurfaceVariant
                        }

                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = statusColor
                        )

                        if (driveProgress.isBusy) {
                            LinearProgressIndicator(
                                progress = { driveProgress.progressFraction ?: 0.5f },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (!isDriveAuthorized) {
                            Button(
                                onClick = { viewModel.connectOrAuthorizeGoogleDrive(PendingConsentAction.AuthorizeOnly) },
                                enabled = !driveProgress.isBusy,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    if (hasSelectedAccount) {
                                        "完成 / 重新授权 Google Drive"
                                    } else {
                                        "连接并授权 Google Drive"
                                    }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.grantExternalExemption(com.monitum.app.security.ExemptionReason.GOOGLE_ACCOUNT_CHOOSER)
                                    accountPickerLauncher.launch(viewModel.buildAccountChooserIntent())
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (hasSelectedAccount) "切换账号" else "指定系统账号")
                            }
                            if (hasSelectedAccount || isDriveAuthorized) {
                                OutlinedButton(
                                    onClick = { showDisconnectConfirm = true },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("断开并撤销", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showOAuthDiagnostics = !showOAuthDiagnostics }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "OAuth 与 Drive API 诊断详情",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Icon(
                                imageVector = if (showOAuthDiagnostics) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        AnimatedVisibility(visible = showOAuthDiagnostics) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 4.dp)
                            ) {
                                Text(
                                    text = "包名：${diagnostics.packageName.ifBlank { context.packageName }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "APK 签名 SHA-1：${diagnostics.appSigningSha1}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "最近步骤：${diagnostics.lastStep} · Token：${if (diagnostics.accessTokenPresent) "已获取" else "未获取"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "hasResolution=${diagnostics.hasResolution ?: "-"} · PendingIntent=${diagnostics.pendingIntentLaunched ?: "-"} · resultCode=${diagnostics.activityResultCode ?: "-"} · hasIntent=${diagnostics.returnedIntentPresent ?: "-"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                diagnostics.parseStatus?.let { status ->
                                    Text(
                                        text = "解析状态：$status${diagnostics.apiExceptionMessage?.let { " · $it" } ?: ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                diagnostics.lastDriveHttpSummary?.let { httpInfo ->
                                    Text(
                                        text = "Drive HTTP 响应：$httpInfo",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (diagnostics.lastDriveHttpStatus in 200..299) {
                                            extColors.success
                                        } else {
                                            MaterialTheme.colorScheme.error
                                        }
                                    )
                                }
                            }
                        }

                        HorizontalDivider()

                        // Encryption Password row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.Outlined.Key,
                                    contentDescription = null,
                                    tint = if (hasCachedPassword) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text("备份加密密码", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = if (hasCachedPassword) {
                                            "已设置（Keystore 安全缓存支持自动备份）"
                                        } else {
                                            "未设置 · 上传前必须设定独立加密密码"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            TextButton(onClick = { showPasswordDialog = true }) {
                                Text(if (hasCachedPassword) "修改" else "设置")
                            }
                        }
                        if (hasCachedPassword) {
                            TextButton(
                                onClick = { viewModel.clearCachedPassword() },
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text(
                                    "清除本地自动备份密码缓存",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Button(
                            onClick = { viewModel.triggerManualDriveBackup() },
                            enabled = isDriveAuthorized && hasCachedPassword && !driveProgress.isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.CloudUpload, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("立即备份到 Google Drive")
                        }
                    }
                }
            }

            // Automatic Backup Settings Card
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
                        Text("自动云端备份策略", style = MaterialTheme.typography.titleMedium)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("启用事件驱动与定期自动备份", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "任务或设置修改后 2.5 秒防抖自动加密上传（WorkManager 断网与重启保底）",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = prefs.driveAutoBackupEnabled,
                                onCheckedChange = { enabled ->
                                    viewModel.updateAutoBackupConfig(
                                        enabled = enabled,
                                        frequency = prefs.driveAutoBackupFrequency,
                                        backupOnLaunch = prefs.driveBackupOnLaunch,
                                        wifiOnly = prefs.driveWifiOnly,
                                        retentionCount = prefs.driveRetentionCount
                                    )
                                }
                            )
                        }

                        if (prefs.driveAutoBackupEnabled) {
                            Text("备份频率", style = MaterialTheme.typography.labelMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = prefs.driveAutoBackupFrequency == DriveBackupFrequency.DAILY,
                                    onClick = {
                                        viewModel.updateAutoBackupConfig(
                                            true,
                                            DriveBackupFrequency.DAILY,
                                            prefs.driveBackupOnLaunch,
                                            prefs.driveWifiOnly,
                                            prefs.driveRetentionCount
                                        )
                                    },
                                    label = { Text("每天") }
                                )
                                FilterChip(
                                    selected = prefs.driveAutoBackupFrequency == DriveBackupFrequency.WEEKLY,
                                    onClick = {
                                        viewModel.updateAutoBackupConfig(
                                            true,
                                            DriveBackupFrequency.WEEKLY,
                                            prefs.driveBackupOnLaunch,
                                            prefs.driveWifiOnly,
                                            prefs.driveRetentionCount
                                        )
                                    },
                                    label = { Text("每周") }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("启动应用时按需触发备份", style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = prefs.driveBackupOnLaunch,
                                    onCheckedChange = { onLaunch ->
                                        viewModel.updateAutoBackupConfig(
                                            true,
                                            prefs.driveAutoBackupFrequency,
                                            onLaunch,
                                            prefs.driveWifiOnly,
                                            prefs.driveRetentionCount
                                        )
                                    }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("仅在 Wi-Fi 下自动备份", style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = prefs.driveWifiOnly,
                                    onCheckedChange = { wifiOnly ->
                                        viewModel.updateAutoBackupConfig(
                                            true,
                                            prefs.driveAutoBackupFrequency,
                                            prefs.driveBackupOnLaunch,
                                            wifiOnly,
                                            prefs.driveRetentionCount
                                        )
                                    }
                                )
                            }
                        }

                        Text("历史每日快照保留天数（至少 14 天）", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(14, 21, 30).forEach { count ->
                                FilterChip(
                                    selected = prefs.driveRetentionCount == count,
                                    onClick = {
                                        viewModel.updateAutoBackupConfig(
                                            prefs.driveAutoBackupEnabled,
                                            prefs.driveAutoBackupFrequency,
                                            prefs.driveBackupOnLaunch,
                                            prefs.driveWifiOnly,
                                            count
                                        )
                                    },
                                    label = { Text("保留 $count 天") }
                                )
                            }
                        }
                    }
                }
            }

            // Google Drive History & Restore Card
            if (isDriveAuthorized) {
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
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Google Drive 备份历史", style = MaterialTheme.typography.titleMedium)
                                IconButton(
                                    onClick = { viewModel.refreshHistory() },
                                    enabled = !driveProgress.isBusy
                                ) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = "刷新云端备份")
                                }
                            }

                            if (remoteFiles.isEmpty()) {
                                Text(
                                    text = "点击右上角刷新按钮查看云端历史备份（目录：My Drive/${DriveBackupNaming.BACKUP_FOLDER_NAME}）。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                remoteFiles.forEachIndexed { index, file ->
                                    if (index > 0) HorizontalDivider()
                                    val triggerKind = DriveBackupNaming.parseTriggerKind(file.name)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = file.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${triggerKind.labelZh} · ${DateTimeUtils.formatEpochMillis(file.createdAtMillis)} · ${formatFileSize(file.sizeBytes)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = { viewModel.inspectDriveBackupForRestore(file) },
                                            enabled = !driveProgress.isBusy
                                        ) {
                                            Icon(Icons.Outlined.Restore, contentDescription = "恢复此备份")
                                        }
                                        IconButton(
                                            onClick = { deletingRemoteFile = file },
                                            enabled = !driveProgress.isBusy
                                        ) {
                                            Icon(
                                                Icons.Outlined.DeleteOutline,
                                                contentDescription = "删除云端备份",
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Local JSON Export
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
                        Text("本地标准 JSON 导出", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "导出包含版本号与 SHA-256 完整性校验码的全量四层数据结构，便于迁移或离线归档。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = {
                                viewModel.grantExternalExemption(com.monitum.app.security.ExemptionReason.SAF_EXPORT_PICKER)
                                val stamp = LocalDateTime.now()
                                    .format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
                                exportLauncher.launch("monitum-backup-$stamp.json")
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.Upload, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("导出本地 JSON 备份文件")
                        }
                    }
                }
            }

            // Local JSON Import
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
                        Text("本地 JSON 校验与导入", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "导入前自动校验 JSON 结构、SHA-256 校验和与四层引用完整性，绝不会静默覆盖现有数据。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = {
                                viewModel.grantExternalExemption(com.monitum.app.security.ExemptionReason.SAF_IMPORT_PICKER)
                                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("选择本地 JSON 备份文件导入")
                        }
                    }
                }
            }
        }
    }

    if (showPasswordDialog) {
        BackupPasswordSetupDialog(
            onDismiss = { showPasswordDialog = false },
            onSave = { pwd ->
                viewModel.setEncryptionPassword(pwd)
                showPasswordDialog = false
            }
        )
    }

    if (showDisconnectConfirm) {
        AlertDialog(
            onDismissRequest = { showDisconnectConfirm = false },
            title = { Text("断开 Google Drive 连接？") },
            text = { Text("已上传至 Google Drive 的加密备份不会被删除，仅清除本应用记录的账号与自动备份任务。") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        showDisconnectConfirm = false
                        viewModel.disconnectGoogleAccount()
                    }
                ) { Text("确认断开") }
            },
            dismissButton = {
                TextButton(onClick = { showDisconnectConfirm = false }) { Text("取消") }
            }
        )
    }

    deletingRemoteFile?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingRemoteFile = null },
            title = { Text("删除云端备份？") },
            text = { Text("将永久删除 Google Drive 中的备份文件：\n${target.name}") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        viewModel.deleteDriveBackup(target)
                        deletingRemoteFile = null
                    }
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deletingRemoteFile = null }) { Text("取消") }
            }
        )
    }

    pendingInspection?.let { inspection ->
        DriveRestoreDialog(
            inspection = inspection,
            hasCachedPassword = hasCachedPassword,
            onDismiss = { viewModel.dismissDriveInspection() },
            onConfirmRestore = { password, mode ->
                viewModel.confirmDriveRestore(inspection.file, password, mode)
            }
        )
    }

    preview?.let { info ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissPreview() },
            title = { Text("备份校验通过 · 导入预览") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("导出时间：${DateTimeUtils.formatEpochMillis(info.document.exportedAt)}")
                    Text("备份版本：Schema v${info.document.schemaVersion} (App ${info.document.appVersion})")
                    Text("包含内容：${info.groupCount} 分组 · ${info.listCount} 清单 · ${info.taskCount} 任务 · ${info.subtaskCount} 子任务")
                    if (info.conflictingIdsCount > 0) {
                        Text(
                            text = "检测到 ${info.conflictingIdsCount} 条记录与本地 ID 重合。",
                            color = MaterialTheme.colorScheme.secondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (info.recurrenceOccurrenceConflictsCount > 0) {
                        Text(
                            text = "另有 ${info.recurrenceOccurrenceConflictsCount} 个重复期次与本地冲突，合并时会跳过。",
                            color = MaterialTheme.colorScheme.secondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(
                        text = "「合并导入」仅补充本地不存在的记录；「覆盖恢复」将清空本地现状并替换为备份内容。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.confirmImport(ImportMode.MERGE_KEEP_EXISTING) }) {
                    Text("合并导入")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = { confirmReplaceAll = true }
                    ) {
                        Text("覆盖恢复", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { viewModel.dismissPreview() }) {
                        Text("取消")
                    }
                }
            }
        )
    }

    if (confirmReplaceAll && preview != null) {
        AlertDialog(
            onDismissRequest = { confirmReplaceAll = false },
            title = { Text("二次确认：覆盖当前全部数据？") },
            text = {
                Text("系统将在事务替换前自动保留本地安全快照，但当前界面中的全部现有数据将被替换为所选备份内容。")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        confirmReplaceAll = false
                        viewModel.confirmImport(ImportMode.REPLACE_ALL)
                    }
                ) {
                    Text("确认覆盖恢复")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReplaceAll = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun BackupPasswordSetupDialog(
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var pwd by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val mismatch = confirm.isNotEmpty() && pwd != confirm
    val valid = pwd.length >= 8 && pwd == confirm

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置备份加密密码") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "该密码用于 PBKDF2-HMAC-SHA256 + AES-256-GCM 客户端加密。更换新手机恢复时必须输入同一密码；请妥善保管，遗忘后任何人都无法解密您的备份。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pwd,
                    onValueChange = { pwd = it },
                    label = { Text("加密密码（至少 8 位）") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirm,
                    onValueChange = { confirm = it },
                    label = { Text("确认加密密码") },
                    visualTransformation = PasswordVisualTransformation(),
                    isError = mismatch,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (mismatch) {
                    Text(
                        text = "两次输入的密码不一致",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(pwd) }, enabled = valid) {
                Text("保存密码")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun DriveRestoreDialog(
    inspection: DriveBackupInspection,
    hasCachedPassword: Boolean,
    onDismiss: () -> Unit,
    onConfirmRestore: (password: String, mode: ImportMode) -> Unit
) {
    val env = inspection.envelope
    var password by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(ImportMode.REPLACE_ALL) }
    var finalConfirmStep by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (finalConfirmStep) "最终确认：恢复云端备份？" else "云端备份内容预览") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("文件：${inspection.file.name}", style = MaterialTheme.typography.labelMedium)
                Text("创建时间：${DateTimeUtils.formatEpochMillis(env.createdAt)}", style = MaterialTheme.typography.bodySmall)
                Text("数据版本：Schema v${env.schemaVersion} · App ${env.appVersion}", style = MaterialTheme.typography.bodySmall)
                Text(
                    text = "内容统计：${env.groupCount} 分组 · ${env.listCount} 清单 · ${env.taskCount} 任务 · ${env.subtaskCount} 步骤",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )

                if (!finalConfirmStep) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = {
                            Text(if (hasCachedPassword) "解密密码（留空则使用本机缓存密码）" else "输入备份解密密码")
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = mode == ImportMode.REPLACE_ALL,
                            onClick = { mode = ImportMode.REPLACE_ALL },
                            label = { Text("全量覆盖恢复") }
                        )
                        FilterChip(
                            selected = mode == ImportMode.MERGE_KEEP_EXISTING,
                            onClick = { mode = ImportMode.MERGE_KEEP_EXISTING },
                            label = { Text("合并补充") }
                        )
                    }
                    Text(
                        text = "恢复前系统将先在本机保存当前状态快照，随后在单个数据库事务中校验并导入。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = if (mode == ImportMode.REPLACE_ALL) {
                            "即将验证解密密码并用云端备份全量覆盖当前数据库（替换前已自动生成本地安全快照）。确定继续？"
                        } else {
                            "即将把云端新增记录合并到当前数据库，保留本地已有记录。确定继续？"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            if (!finalConfirmStep) {
                Button(
                    onClick = { finalConfirmStep = true },
                    enabled = hasCachedPassword || password.isNotBlank()
                ) { Text("下一步") }
            } else {
                Button(
                    colors = if (mode == ImportMode.REPLACE_ALL) {
                        ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    onClick = { onConfirmRestore(password, mode) }
                ) { Text("确认恢复") }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                if (finalConfirmStep) finalConfirmStep = false else onDismiss()
            }) { Text(if (finalConfirmStep) "返回" else "取消") }
        }
    )
}

private fun formatFileSize(bytes: Long): String = when {
    bytes < 1024L -> "${bytes} B"
    bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
