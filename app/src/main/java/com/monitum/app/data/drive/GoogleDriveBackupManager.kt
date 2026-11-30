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
import com.monitum.app.data.preferences.DriveBackupStatus
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.util.MonitumLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class DriveProgressState(
    val isBusy: Boolean = false,
    val message: String? = null,
    val progressFraction: Float? = null
)

sealed interface DriveOperationOutcome {
    data class Success(val message: String) : DriveOperationOutcome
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
        passwordOverride: CharArray? = null
    ): DriveOperationOutcome {
        if (!backupMutex.tryLock()) {
            return DriveOperationOutcome.Failure("已有备份任务正在进行中，请稍候。")
        }

        return try {
            val prefs = preferencesRepository.preferences.first()
            val email = prefs.driveAccountEmail
            if (email.isNullOrBlank()) {
                preferencesRepository.updateDriveBackupState(DriveBackupStatus.ACCOUNT_DISCONNECTED)
                return DriveOperationOutcome.Failure("请先连接 Google 账号。")
            }

            val password = passwordOverride ?: passwordProvider()
            if (password == null || password.isEmpty()) {
                return DriveOperationOutcome.Failure("请先设置备份加密密码后再备份。")
            }

            _progress.value = DriveProgressState(true, "正在获取 Google Drive 授权…", 0.15f)
            val accessToken = when (val auth = tokenProvider.acquireAccessToken(email, allowResolutionUi)) {
                is DriveTokenResult.Token -> auth.accessToken
                is DriveTokenResult.NeedsResolution -> {
                    _progress.value = DriveProgressState()
                    return DriveOperationOutcome.NeedsResolution(auth.pendingIntent)
                }
                DriveTokenResult.AccountDisconnected -> {
                    preferencesRepository.updateDriveBackupState(
                        status = DriveBackupStatus.FAILED,
                        lastError = "Google Drive 授权已失效，请重新连接账号。"
                    )
                    return DriveOperationOutcome.Failure("Google Drive 授权已失效，请重新连接账号。")
                }
                is DriveTokenResult.Error -> {
                    preferencesRepository.updateDriveBackupState(
                        status = DriveBackupStatus.FAILED,
                        lastError = auth.message
                    )
                    return if (auth.isRecoverableNetwork) {
                        DriveOperationOutcome.RetryableError(auth.message)
                    } else {
                        DriveOperationOutcome.Failure(auth.message)
                    }
                }
            }

            preferencesRepository.updateDriveBackupState(DriveBackupStatus.IN_PROGRESS, clearError = true)
            _progress.value = DriveProgressState(true, "正在加密本地数据…", 0.35f)

            val rawJson = backupManager.exportBackupJson()
            val validated = backupManager.parseAndValidateBackup(rawJson)
            if (validated !is BackupValidationResult.Valid) {
                val err = "导出本地备份校验失败，已中止上传。"
                preferencesRepository.updateDriveBackupState(DriveBackupStatus.FAILED, lastError = err)
                return DriveOperationOutcome.Failure(err)
            }
            val preview = validated.preview
            val now = clock()
            val envelope = BackupCrypto.encrypt(
                plaintextJson = rawJson,
                password = password,
                metadata = BackupEnvelopeMetadata(
                    appVersion = BuildConfig.VERSION_NAME,
                    createdAt = now,
                    schemaVersion = preview.document.schemaVersion,
                    groupCount = preview.groupCount,
                    listCount = preview.listCount,
                    taskCount = preview.taskCount,
                    subtaskCount = preview.subtaskCount
                ),
                iterations = kdfIterations
            )
            val encryptedBytes = BackupCrypto.encodeEnvelope(envelope)

            _progress.value = DriveProgressState(true, "正在同步 MONITUM Backups 目录…", 0.55f)
            val folderId = remoteStorage.ensureBackupFolder(accessToken)
            preferencesRepository.setDriveBackupFolderId(folderId)

            val fileName = DriveBackupNaming.formatBackupFileName(now)
            _progress.value = DriveProgressState(true, "正在上传加密备份…", 0.78f)
            remoteStorage.uploadBackupFile(accessToken, folderId, fileName, encryptedBytes)

            _progress.value = DriveProgressState(true, "正在更新云端历史并清理过期备份…", 0.92f)
            val allFiles = remoteStorage.listBackupFiles(accessToken, folderId)
            val retention = prefs.driveRetentionCount.coerceAtLeast(1)
            val staleFiles = allFiles.drop(retention)
            staleFiles.forEach { stale ->
                runCatching { remoteStorage.deleteBackupFile(accessToken, stale.id) }
            }
            _remoteFiles.value = allFiles.take(retention)

            preferencesRepository.updateDriveBackupState(
                status = DriveBackupStatus.SUCCESS,
                lastBackupAt = now,
                clearError = true
            )
            MonitumLogger.d("drive_backup_success", "filesKept=${_remoteFiles.value.size},bytes=${encryptedBytes.size}")
            DriveOperationOutcome.Success("已加密备份至 Google Drive（$fileName）")
        } catch (e: DriveAuthExpiredException) {
            preferencesRepository.updateDriveBackupState(
                status = DriveBackupStatus.FAILED,
                lastError = e.message
            )
            DriveOperationOutcome.Failure(e.message ?: "Google Drive 授权已过期，请重新连接。")
        } catch (e: DriveTransientNetworkException) {
            val msg = e.message ?: "网络波动，Google Drive 备份失败，稍后将重试。"
            preferencesRepository.updateDriveBackupState(
                status = DriveBackupStatus.FAILED,
                lastError = msg
            )
            DriveOperationOutcome.RetryableError(msg)
        } catch (e: Exception) {
            val msg = "云端备份失败：${e.localizedMessage ?: "未知错误"}"
            preferencesRepository.updateDriveBackupState(
                status = DriveBackupStatus.FAILED,
                lastError = msg
            )
            DriveOperationOutcome.Failure(msg)
        } finally {
            _progress.value = DriveProgressState()
            backupMutex.unlock()
        }
    }

    suspend fun refreshBackupHistory(allowResolutionUi: Boolean): DriveOperationOutcome {
        return try {
            val prefs = preferencesRepository.preferences.first()
            val email = prefs.driveAccountEmail ?: return DriveOperationOutcome.Failure("尚未连接 Google 账号。")
            val token = when (val auth = tokenProvider.acquireAccessToken(email, allowResolutionUi)) {
                is DriveTokenResult.Token -> auth.accessToken
                is DriveTokenResult.NeedsResolution -> return DriveOperationOutcome.NeedsResolution(auth.pendingIntent)
                DriveTokenResult.AccountDisconnected -> return DriveOperationOutcome.Failure("Google 账号授权已断开，请重新连接。")
                is DriveTokenResult.Error -> return DriveOperationOutcome.Failure(auth.message)
            }
            val folderId = prefs.driveBackupFolderId ?: remoteStorage.ensureBackupFolder(token).also {
                preferencesRepository.setDriveBackupFolderId(it)
            }
            val files = remoteStorage.listBackupFiles(token, folderId)
            _remoteFiles.value = files
            DriveOperationOutcome.Success("已加载 ${files.size} 份云端备份")
        } catch (e: DriveAuthExpiredException) {
            DriveOperationOutcome.Failure(e.message ?: "授权已过期")
        } catch (e: Exception) {
            DriveOperationOutcome.Failure("获取云端备份列表失败：${e.localizedMessage ?: "未知错误"}")
        }
    }

    suspend fun inspectBackup(file: DriveBackupFile): Result<DriveBackupInspection> = runCatching {
        val prefs = preferencesRepository.preferences.first()
        val email = prefs.driveAccountEmail ?: error("尚未连接 Google 账号。")
        val token = when (val auth = tokenProvider.acquireAccessToken(email, false)) {
            is DriveTokenResult.Token -> auth.accessToken
            else -> error("Google Drive 授权无效，请重新连接后重试。")
        }
        val bytes = remoteStorage.downloadBackupFile(token, file.id)
        val envelope = BackupCrypto.decodeEnvelope(bytes)
        DriveBackupInspection(file, envelope)
    }

    suspend fun restoreBackup(
        file: DriveBackupFile,
        password: CharArray,
        mode: ImportMode = ImportMode.REPLACE_ALL
    ): Result<BackupImportSummary> = backupMutex.withLock {
        runCatching {
            val prefs = preferencesRepository.preferences.first()
            val email = prefs.driveAccountEmail ?: error("尚未连接 Google 账号。")
            val token = when (val auth = tokenProvider.acquireAccessToken(email, false)) {
                is DriveTokenResult.Token -> auth.accessToken
                else -> error("Google Drive 授权无效，请重新连接后重试。")
            }
            _progress.value = DriveProgressState(true, "正在下载加密备份…", 0.25f)
            val bytes = remoteStorage.downloadBackupFile(token, file.id)
            val envelope = BackupCrypto.decodeEnvelope(bytes)

            _progress.value = DriveProgressState(true, "正在解密并验证完整性…", 0.55f)
            val plaintextJson = try {
                BackupCrypto.decrypt(envelope, password)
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
            MonitumLogger.d("drive_restore_success", "groups=${summary.importedGroups},lists=${summary.importedLists},tasks=${summary.importedTasks}")
            summary
        }.also {
            _progress.value = DriveProgressState()
        }
    }

    suspend fun deleteBackup(file: DriveBackupFile): Result<Unit> = runCatching {
        val prefs = preferencesRepository.preferences.first()
        val email = prefs.driveAccountEmail ?: error("尚未连接 Google 账号。")
        val token = when (val auth = tokenProvider.acquireAccessToken(email, false)) {
            is DriveTokenResult.Token -> auth.accessToken
            else -> error("Google Drive 授权无效，请重新连接。")
        }
        remoteStorage.deleteBackupFile(token, file.id)
        _remoteFiles.value = _remoteFiles.value.filterNot { it.id == file.id }
    }

    fun clearLocalHistoryCache() {
        _remoteFiles.value = emptyList()
    }
}
