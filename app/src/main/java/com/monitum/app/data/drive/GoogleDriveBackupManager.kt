package com.monitum.app.data.drive

import android.app.PendingIntent
import com.monitum.app.BuildConfig
import com.monitum.app.data.backup.BackupCrypto
import com.monitum.app.data.backup.BackupDecryptionException
import com.monitum.app.data.backup.BackupEnvelopeMetadata
import com.monitum.app.data.backup.BackupImportSummary
import com.monitum.app.data.backup.BackupManager
import com.monitum.app.data.backup.BackupValidationResult
import com.monitum.app.data.backup.EncryptedBackupEnvelope
import com.monitum.app.data.backup.ImportMode
import com.monitum.app.data.local.dao.BackupSyncDao
import com.monitum.app.data.local.entity.CloudSyncState
import com.monitum.app.data.preferences.DriveAuthState
import com.monitum.app.data.preferences.DriveBackupStatus
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.util.MonitumLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class DriveProgressState(
    val isBusy: Boolean = false,
    val message: String? = null,
    val progressFraction: Float? = null
)

sealed interface DriveOperationOutcome {
    data class Success(
        val message: String,
        val uploadedRevision: Long = 0L,
        val uploadedFile: DriveBackupFile? = null,
        val hasNewerMutations: Boolean = false
    ) : DriveOperationOutcome
    data class NeedsResolution(val pendingIntent: PendingIntent) : DriveOperationOutcome
    data class RetryableError(val message: String) : DriveOperationOutcome
    data class Failure(val message: String) : DriveOperationOutcome
}

data class DriveBackupInspection(
    val file: DriveBackupFile,
    val envelope: EncryptedBackupEnvelope
)

class GoogleDriveBackupManager(
    private val backupManager: BackupManager,
    private val preferencesRepository: UserPreferencesRepository,
    private val tokenProvider: DriveAccessTokenProvider,
    private val remoteStorage: DriveRemoteStorage,
    private val passwordProvider: () -> CharArray?,
    private val backupSyncDao: BackupSyncDao? = null,
    private val ensureInboxHook: suspend () -> Unit = {},
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val kdfIterations: Int = BackupCrypto.DEFAULT_ITERATIONS
) {
    private val backupMutex = Mutex()

    private val _progress = MutableStateFlow(DriveProgressState())
    val progress: StateFlow<DriveProgressState> = _progress.asStateFlow()

    private val _remoteFiles = MutableStateFlow<List<DriveBackupFile>>(emptyList())
    val remoteFiles: StateFlow<List<DriveBackupFile>> = _remoteFiles.asStateFlow()

    suspend fun performBackup(
        allowResolutionUi: Boolean,
        passwordOverride: CharArray? = null,
        trigger: BackupTriggerKind = BackupTriggerKind.MANUAL
    ): DriveOperationOutcome {
        if (!backupMutex.tryLock()) {
            return DriveOperationOutcome.Failure("已有备份任务正在进行中，请稍候。")
        }

        return try {
            val prefs = preferencesRepository.preferences.first()
            val email = prefs.driveAccountEmail
            if (email.isNullOrBlank()) {
                preferencesRepository.updateDriveBackupState(DriveBackupStatus.ACCOUNT_DISCONNECTED)
                preferencesRepository.setDriveAuthState(DriveAuthState.ACCOUNT_NOT_SELECTED)
                backupSyncDao?.markStateWhenDisconnected(notConfigured = true)
                return DriveOperationOutcome.Failure("请先选择并授权 Google 账号。")
            }

            val password = passwordOverride ?: passwordProvider()
            if (password == null || password.isEmpty()) {
                backupSyncDao?.markUploadFailed(
                    state = CloudSyncState.NEEDS_PASSWORD,
                    errorMessage = "未设置云端备份加密密码",
                    incrementFailureCount = false
                )
                return DriveOperationOutcome.Failure("请先设置备份加密密码后再备份。")
            }

            _progress.value = DriveProgressState(true, "正在生成一致性数据快照…", 0.15f)

            val snapshot = backupManager.exportConsistentSnapshot(trigger.name)
            val validated = backupManager.parseAndValidateBackup(snapshot.rawJson)
            if (validated !is BackupValidationResult.Valid) {
                val err = "导出本地备份校验失败，已中止上传。"
                preferencesRepository.updateDriveBackupState(DriveBackupStatus.FAILED, lastError = err)
                backupSyncDao?.markUploadFailed(
                    state = CloudSyncState.ERROR,
                    errorMessage = err,
                    incrementFailureCount = true
                )
                return DriveOperationOutcome.Failure(err)
            }
            val preview = validated.preview
            val now = snapshot.exportedAt

            backupSyncDao?.markUploadStarted(snapshot.dataRevision)
            preferencesRepository.updateDriveBackupState(DriveBackupStatus.IN_PROGRESS, clearError = true)
            _progress.value = DriveProgressState(true, "正在加密本地数据…", 0.35f)

            val envelope = BackupCrypto.encrypt(
                plaintextJson = snapshot.rawJson,
                password = password,
                metadata = BackupEnvelopeMetadata(
                    appVersion = BuildConfig.VERSION_NAME,
                    createdAt = now,
                    schemaVersion = preview.document.schemaVersion,
                    groupCount = preview.groupCount,
                    listCount = preview.listCount,
                    taskCount = preview.taskCount,
                    subtaskCount = preview.subtaskCount,
                    dataRevision = snapshot.dataRevision,
                    backupTrigger = trigger.name,
                    workflowTemplateCount = preview.workflowTemplateCount
                ),
                iterations = kdfIterations
            )
            val encryptedBytes = BackupCrypto.encodeEnvelope(envelope)
            val fileName = DriveBackupNaming.formatBackupFileName(now, trigger)

            var uploadedFile: DriveBackupFile? = null
            when (val res = withValidAccessToken(email, allowResolutionUi) { token ->
                _progress.value = DriveProgressState(true, "正在同步 MONITUM Backups 目录…", 0.52f)
                val folderId = ensureValidFolderId(token, prefs.driveBackupFolderId)
                _progress.value = DriveProgressState(true, "正在上传加密备份…", 0.72f)
                val uploaded = remoteStorage.uploadBackupFile(token, folderId, fileName, encryptedBytes)
                _progress.value = DriveProgressState(true, "正在核验云端备份完整性…", 0.84f)
                val verified = remoteStorage.verifyUploadedFile(
                    accessToken = token,
                    fileId = uploaded.id,
                    expectedMinBytes = encryptedBytes.size.toLong()
                )
                if (!verified) {
                    throw DriveTransientNetworkException("云端上传文件完整性核验未通过，将在稍后重试。")
                }
                uploadedFile = uploaded

                _progress.value = DriveProgressState(true, "正在整理历史恢复点…", 0.94f)
                val allFiles = remoteStorage.listBackupFiles(token, folderId)
                val retentionDecision = BackupRetentionPolicy.selectFilesToKeepAndDelete(
                    files = allFiles,
                    latestUploadedFileId = uploaded.id,
                    dailyRetentionDays = maxOf(
                        BackupRetentionPolicy.DEFAULT_DAILY_RETENTION_DAYS,
                        prefs.driveRetentionCount
                    )
                )
                retentionDecision.filesToDelete.forEach { stale ->
                    runCatching { remoteStorage.deleteBackupFile(token, stale.id) }
                }
                _remoteFiles.value = retentionDecision.filesToKeep
            }) {
                is TokenExecResult.Success -> {
                    val uploaded = uploadedFile
                    val hasNewer = if (backupSyncDao != null && uploaded != null) {
                        backupSyncDao.markUploadSucceeded(
                            uploadedRevision = snapshot.dataRevision,
                            backedUpAt = now,
                            remoteFileId = uploaded.id,
                            remoteFileName = uploaded.name,
                            sizeBytes = encryptedBytes.size.toLong()
                        )
                    } else {
                        false
                    }
                    preferencesRepository.updateDriveBackupState(
                        status = DriveBackupStatus.SUCCESS,
                        lastBackupAt = now,
                        clearError = true
                    )
                    MonitumLogger.d(
                        "drive_backup_success",
                        "rev=${snapshot.dataRevision},trigger=${trigger.name},hasNewer=$hasNewer,filesKept=${_remoteFiles.value.size},bytes=${encryptedBytes.size}"
                    )
                    DriveOperationOutcome.Success(
                        message = "已加密备份至 Google Drive（$fileName）",
                        uploadedRevision = snapshot.dataRevision,
                        uploadedFile = uploaded,
                        hasNewerMutations = hasNewer
                    )
                }
                is TokenExecResult.NeedsResolution -> {
                    val err = "需要用户完成 Google Drive 授权"
                    preferencesRepository.updateDriveBackupState(DriveBackupStatus.FAILED, lastError = err)
                    backupSyncDao?.markUploadFailed(CloudSyncState.NEEDS_AUTH, err, incrementFailureCount = true)
                    DriveOperationOutcome.NeedsResolution(res.pendingIntent)
                }
                is TokenExecResult.Retryable -> {
                    preferencesRepository.updateDriveBackupState(DriveBackupStatus.FAILED, lastError = res.message)
                    backupSyncDao?.markUploadFailed(
                        CloudSyncState.OFFLINE_PENDING,
                        res.message,
                        incrementFailureCount = true
                    )
                    DriveOperationOutcome.RetryableError(res.message)
                }
                is TokenExecResult.Failed -> {
                    val mappedState = when (preferencesRepository.preferences.first().driveAuthState) {
                        DriveAuthState.TOKEN_EXPIRED,
                        DriveAuthState.AUTH_REVOKED,
                        DriveAuthState.DRIVE_AUTH_DENIED,
                        DriveAuthState.DRIVE_AUTH_CANCELED,
                        DriveAuthState.DRIVE_AUTH_PENDING -> CloudSyncState.NEEDS_AUTH
                        else -> CloudSyncState.ERROR
                    }
                    preferencesRepository.updateDriveBackupState(DriveBackupStatus.FAILED, lastError = res.message)
                    backupSyncDao?.markUploadFailed(mappedState, res.message, incrementFailureCount = true)
                    DriveOperationOutcome.Failure(res.message)
                }
            }
        } catch (e: Exception) {
            val msg = "云端备份失败：${e.localizedMessage ?: "未知错误"}"
            preferencesRepository.updateDriveBackupState(DriveBackupStatus.FAILED, lastError = msg)
            backupSyncDao?.markUploadFailed(CloudSyncState.ERROR, msg, incrementFailureCount = true)
            DriveOperationOutcome.Failure(msg)
        } finally {
            _progress.value = DriveProgressState()
            backupMutex.unlock()
        }
    }

    suspend fun refreshBackupHistory(allowResolutionUi: Boolean): DriveOperationOutcome {
        val prefs = preferencesRepository.preferences.first()
        val email = prefs.driveAccountEmail ?: return DriveOperationOutcome.Failure("尚未选择 Google 账号。")

        return when (val res = withValidAccessToken(email, allowResolutionUi) { token ->
            val folderId = ensureValidFolderId(token, prefs.driveBackupFolderId)
            val files = remoteStorage.listBackupFiles(token, folderId)
            _remoteFiles.value = files
            files.size
        }) {
            is TokenExecResult.Success -> DriveOperationOutcome.Success("已加载 ${res.value} 份云端备份")
            is TokenExecResult.NeedsResolution -> DriveOperationOutcome.NeedsResolution(res.pendingIntent)
            is TokenExecResult.Retryable -> DriveOperationOutcome.RetryableError(res.message)
            is TokenExecResult.Failed -> DriveOperationOutcome.Failure(res.message)
        }
    }

    suspend fun inspectBackup(
        file: DriveBackupFile,
        allowResolutionUi: Boolean = true
    ): Result<DriveBackupInspection> = runCatching {
        val prefs = preferencesRepository.preferences.first()
        val email = prefs.driveAccountEmail ?: error("尚未选择 Google 账号。")
        when (val res = withValidAccessToken(email, allowResolutionUi) { token ->
            val bytes = remoteStorage.downloadBackupFile(token, file.id)
            BackupCrypto.decodeEnvelope(bytes)
        }) {
            is TokenExecResult.Success -> DriveBackupInspection(file, res.value)
            is TokenExecResult.NeedsResolution -> throw PendingResolutionException(res.pendingIntent)
            is TokenExecResult.Retryable -> throw DriveTransientNetworkException(res.message)
            is TokenExecResult.Failed -> error(res.message)
        }
    }

    suspend fun restoreBackup(
        file: DriveBackupFile,
        password: CharArray,
        mode: ImportMode = ImportMode.REPLACE_ALL,
        allowResolutionUi: Boolean = true
    ): Result<BackupImportSummary> = backupMutex.withLock {
        runCatching {
            val prefs = preferencesRepository.preferences.first()
            val email = prefs.driveAccountEmail ?: error("尚未选择 Google 账号。")

            _progress.value = DriveProgressState(true, "正在下载加密备份…", 0.25f)
            val envelope = when (val res = withValidAccessToken(email, allowResolutionUi) { token ->
                val bytes = remoteStorage.downloadBackupFile(token, file.id)
                BackupCrypto.decodeEnvelope(bytes)
            }) {
                is TokenExecResult.Success -> res.value
                is TokenExecResult.NeedsResolution -> throw PendingResolutionException(res.pendingIntent)
                is TokenExecResult.Retryable -> throw DriveTransientNetworkException(res.message)
                is TokenExecResult.Failed -> error(res.message)
            }

            _progress.value = DriveProgressState(true, "正在解密并验证完整性…", 0.55f)
            val plaintextJson = try {
                withContext(Dispatchers.Default) {
                    BackupCrypto.decrypt(envelope, password)
                }
            } catch (e: BackupDecryptionException) {
                error(e.message ?: "密码错误或备份文件已损坏")
            }

            val validation = backupManager.parseAndValidateBackup(plaintextJson)
            if (validation !is BackupValidationResult.Valid) {
                val reason = (validation as? BackupValidationResult.Invalid)?.reason ?: "备份文件校验失败"
                error(reason)
            }

            _progress.value = DriveProgressState(true, "正在创建本地安全快照并恢复数据…", 0.85f)
            val summary = backupManager.importBackup(validation.preview.document, mode)
            ensureInboxHook()
            MonitumLogger.d(
                "drive_restore_success",
                "groups=${summary.importedGroups},lists=${summary.importedLists},tasks=${summary.importedTasks}"
            )
            summary
        }.also {
            _progress.value = DriveProgressState()
        }
    }

    suspend fun deleteBackup(
        file: DriveBackupFile,
        allowResolutionUi: Boolean = true
    ): Result<Unit> = runCatching {
        val prefs = preferencesRepository.preferences.first()
        val email = prefs.driveAccountEmail ?: error("尚未选择 Google 账号。")
        when (val res = withValidAccessToken(email, allowResolutionUi) { token ->
            remoteStorage.deleteBackupFile(token, file.id)
        }) {
            is TokenExecResult.Success -> {
                _remoteFiles.value = _remoteFiles.value.filterNot { it.id == file.id }
            }
            is TokenExecResult.NeedsResolution -> throw PendingResolutionException(res.pendingIntent)
            is TokenExecResult.Retryable -> throw DriveTransientNetworkException(res.message)
            is TokenExecResult.Failed -> error(res.message)
        }
    }

    fun clearLocalHistoryCache() {
        _remoteFiles.value = emptyList()
    }

    /**
     * Proves actual Google Drive REST API v3 access (`GET /drive/v3/files`) before promoting
     * the local state to `DriveAuthState.AUTHORIZED`.
     */
    suspend fun completeAndVerifyAuthorization(
        accessToken: String,
        candidateEmail: String?
    ): DriveOperationOutcome {
        if (accessToken.isBlank()) {
            preferencesRepository.setDriveAuthState(
                DriveAuthState.TOKEN_EXPIRED,
                detail = "未获取到有效的 Google Drive 访问令牌。"
            )
            return DriveOperationOutcome.Failure("未获取到有效的 Google Drive 访问令牌。")
        }

        return try {
            _progress.value = DriveProgressState(true, "正在验证 Google Drive API 访问…", 0.35f)
            remoteStorage.verifyDriveAccess(accessToken)

            val prefs = preferencesRepository.preferences.first()
            val resolvedEmail = candidateEmail?.takeIf { it.isNotBlank() }
                ?: remoteStorage.fetchAuthenticatedEmail(accessToken)
                ?: prefs.driveAccountEmail?.takeIf { it.isNotBlank() }
                ?: "已授权 Google 账号"

            tokenProvider.cacheVerifiedToken(resolvedEmail, accessToken)

            _progress.value = DriveProgressState(true, "正在校验云端备份目录…", 0.7f)
            val folderId = ensureValidFolderId(accessToken, prefs.driveBackupFolderId)
            val files = remoteStorage.listBackupFiles(accessToken, folderId)
            _remoteFiles.value = files

            preferencesRepository.setDriveAuthState(
                state = DriveAuthState.AUTHORIZED,
                canonicalEmail = resolvedEmail,
                detail = null
            )
            MonitumLogger.i("drive_api_verified", "filesCount=${files.size}")
            DriveOperationOutcome.Success("Google Drive 已连接并验证访问：$resolvedEmail")
        } catch (expired: DriveAuthExpiredException) {
            val email = candidateEmail ?: preferencesRepository.preferences.first().driveAccountEmail.orEmpty()
            if (email.isNotBlank()) tokenProvider.invalidateToken(email, accessToken)
            val msg = expired.message ?: "Google Drive 访问令牌已过期（HTTP 401）。"
            preferencesRepository.setDriveAuthState(DriveAuthState.TOKEN_EXPIRED, detail = msg)
            DriveOperationOutcome.Failure(msg)
        } catch (scopeErr: DriveInsufficientScopeException) {
            val msg = scopeErr.message ?: "当前令牌缺少 drive.file 权限（HTTP 403）。"
            preferencesRepository.setDriveAuthState(DriveAuthState.DRIVE_AUTH_DENIED, detail = msg)
            DriveOperationOutcome.Failure(msg)
        } catch (disabled: DriveApiDisabledException) {
            val msg = disabled.message ?: "Google Cloud 项目尚未启用 Google Drive API（HTTP 403）。"
            preferencesRepository.setDriveAuthState(DriveAuthState.DRIVE_API_UNAVAILABLE, detail = msg)
            DriveOperationOutcome.Failure(msg)
        } catch (net: DriveTransientNetworkException) {
            val msg = net.message ?: "网络连接失败，无法验证 Google Drive API。"
            preferencesRepository.setDriveAuthState(DriveAuthState.NETWORK_UNAVAILABLE, detail = msg)
            DriveOperationOutcome.RetryableError(msg)
        } catch (api: DriveApiException) {
            val msg = api.message ?: "Google Drive API 验证失败（HTTP ${api.statusCode}）。"
            preferencesRepository.setDriveAuthState(DriveAuthState.DRIVE_API_UNAVAILABLE, detail = msg)
            DriveOperationOutcome.Failure(msg)
        } catch (e: Exception) {
            val msg = "验证 Google Drive 访问失败：${e.localizedMessage ?: e.javaClass.simpleName}"
            preferencesRepository.setDriveAuthState(DriveAuthState.DRIVE_API_UNAVAILABLE, detail = msg)
            DriveOperationOutcome.Failure(msg)
        } finally {
            _progress.value = DriveProgressState()
        }
    }

    private suspend fun ensureValidFolderId(accessToken: String, cachedFolderId: String?): String {
        if (!cachedFolderId.isNullOrBlank()) {
            val accessible = remoteStorage.isFolderAccessible(accessToken, cachedFolderId)
            if (accessible) return cachedFolderId
            preferencesRepository.setDriveBackupFolderId(null)
        }
        val createdOrFound = remoteStorage.ensureBackupFolder(accessToken)
        preferencesRepository.setDriveBackupFolderId(createdOrFound)
        return createdOrFound
    }

    private sealed interface TokenExecResult<out T> {
        data class Success<T>(val value: T) : TokenExecResult<T>
        data class NeedsResolution(val pendingIntent: PendingIntent) : TokenExecResult<Nothing>
        data class Retryable(val message: String) : TokenExecResult<Nothing>
        data class Failed(val message: String) : TokenExecResult<Nothing>
    }

    private suspend fun <T> withValidAccessToken(
        email: String,
        allowResolutionUi: Boolean,
        block: suspend (accessToken: String) -> T
    ): TokenExecResult<T> {
        val firstAuth = tokenProvider.acquireAccessToken(
            email = email,
            allowResolutionUi = allowResolutionUi,
            forceRefresh = false
        )
        val firstToken = when (firstAuth) {
            is DriveTokenResult.Token -> {
                preferencesRepository.setDriveAuthState(
                    DriveAuthState.AUTHORIZED,
                    canonicalEmail = firstAuth.grantedEmail ?: email
                )
                firstAuth.accessToken
            }
            else -> return mapTokenFailure(firstAuth)
        }

        return try {
            TokenExecResult.Success(block(firstToken))
        } catch (expired: DriveAuthExpiredException) {
            MonitumLogger.w("drive_token_401_retry", "attempting_refresh=true")
            tokenProvider.invalidateToken(email, firstToken)
            val refreshedAuth = tokenProvider.acquireAccessToken(
                email = email,
                allowResolutionUi = allowResolutionUi,
                forceRefresh = true
            )
            val refreshedToken = when (refreshedAuth) {
                is DriveTokenResult.Token -> {
                    preferencesRepository.setDriveAuthState(
                        DriveAuthState.AUTHORIZED,
                        canonicalEmail = refreshedAuth.grantedEmail ?: email
                    )
                    refreshedAuth.accessToken
                }
                else -> {
                    if (refreshedAuth is DriveTokenResult.NeedsResolution) {
                        preferencesRepository.setDriveAuthState(
                            DriveAuthState.TOKEN_EXPIRED,
                            detail = "访问令牌已过期，需要重新确认授权。"
                        )
                    }
                    return mapTokenFailure(refreshedAuth)
                }
            }

            try {
                TokenExecResult.Success(block(refreshedToken))
            } catch (stillExpired: DriveAuthExpiredException) {
                tokenProvider.invalidateToken(email, refreshedToken)
                preferencesRepository.setDriveAuthState(
                    DriveAuthState.AUTH_REVOKED,
                    detail = stillExpired.message
                )
                TokenExecResult.Failed(stillExpired.message ?: "Google Drive 授权已被撤销，请重新授权。")
            } catch (e: Exception) {
                mapExecutionException(e)
            }
        } catch (e: Exception) {
            mapExecutionException(e)
        }
    }

    private suspend fun <T> mapTokenFailure(result: DriveTokenResult): TokenExecResult<T> = when (result) {
        is DriveTokenResult.NeedsResolution -> {
            preferencesRepository.setDriveAuthState(DriveAuthState.DRIVE_AUTH_PENDING)
            TokenExecResult.NeedsResolution(result.pendingIntent)
        }
        DriveTokenResult.Canceled -> {
            preferencesRepository.setDriveAuthState(
                DriveAuthState.DRIVE_AUTH_CANCELED,
                detail = "用户取消了 Google Drive 访问授权。"
            )
            TokenExecResult.Failed("已取消 Google Drive 授权。")
        }
        DriveTokenResult.ScopeDenied -> {
            preferencesRepository.setDriveAuthState(
                DriveAuthState.DRIVE_AUTH_DENIED,
                detail = "未授予 Google Drive 文件权限（drive.file）。"
            )
            TokenExecResult.Failed("未授予 Google Drive 文件权限。")
        }
        is DriveTokenResult.AuthRevoked -> {
            preferencesRepository.setDriveAuthState(DriveAuthState.AUTH_REVOKED, detail = result.message)
            TokenExecResult.Failed(result.message)
        }
        is DriveTokenResult.NetworkUnavailable -> {
            preferencesRepository.setDriveAuthState(DriveAuthState.NETWORK_UNAVAILABLE, detail = result.message)
            TokenExecResult.Retryable(result.message)
        }
        is DriveTokenResult.ApiUnavailable -> {
            preferencesRepository.setDriveAuthState(DriveAuthState.DRIVE_API_UNAVAILABLE, detail = result.message)
            TokenExecResult.Failed(result.message)
        }
        DriveTokenResult.AccountNotSelected -> {
            preferencesRepository.setDriveAuthState(DriveAuthState.ACCOUNT_NOT_SELECTED)
            TokenExecResult.Failed("请先选择 Google 账号。")
        }
        is DriveTokenResult.Token -> error("Unexpected Token in failure mapper")
    }

    private suspend fun <T> mapExecutionException(e: Exception): TokenExecResult<T> = when (e) {
        is DriveTransientNetworkException -> {
            TokenExecResult.Retryable(e.message ?: "网络波动，请稍后重试。")
        }
        is DriveInsufficientScopeException -> {
            preferencesRepository.setDriveAuthState(DriveAuthState.DRIVE_AUTH_DENIED, detail = e.message)
            TokenExecResult.Failed(e.message ?: "未授予 Google Drive 文件访问权限（drive.file）。")
        }
        is DriveApiDisabledException -> {
            preferencesRepository.setDriveAuthState(DriveAuthState.DRIVE_API_UNAVAILABLE, detail = e.message)
            TokenExecResult.Failed(e.message ?: "Google Drive API 未启用。")
        }
        is DriveNotFoundException -> {
            preferencesRepository.setDriveBackupFolderId(null)
            TokenExecResult.Failed(e.message ?: "云端备份文件或目录不存在，请刷新列表。")
        }
        is DriveApiException -> {
            TokenExecResult.Failed(e.message ?: "Google Drive 请求失败。")
        }
        else -> {
            TokenExecResult.Failed("Google Drive 操作失败：${e.localizedMessage ?: "未知错误"}")
        }
    }
}

class PendingResolutionException(val pendingIntent: PendingIntent) : Exception("需要完成授权交互")
