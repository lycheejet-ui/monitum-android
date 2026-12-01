package com.monitum.app.data.drive

import com.monitum.app.data.local.dao.BackupSyncDao
import com.monitum.app.data.local.entity.CloudSyncState
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.data.repository.BackupMutationTrigger
import com.monitum.app.util.MonitumLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

enum class BackgroundBackupOutcome {
    SUCCESS,
    RETRY,
    FAILURE
}

/**
 * Coordinates event-driven automatic cloud backups with:
 * - Foreground debouncing (2.5s default) + bounded max-wait ceiling (15s default)
 * - Persistent WorkManager fallback across app termination, offline intervals & device reboot
 * - Single-flight coordination with mid-upload revision-race detection (never clears dirty state if newer edits exist)
 * - Silent handling for transient offline failures & rate-limited user notifications on persistent/auth errors
 */
class CloudBackupCoordinator(
    private val backupSyncDao: BackupSyncDao,
    private val preferencesRepository: UserPreferencesRepository,
    private val driveBackupManager: GoogleDriveBackupManager,
    private val hasCachedPassword: () -> Boolean,
    private val scope: CoroutineScope,
    private val scheduleWorkFallback: (delayMillis: Long, wifiOnly: Boolean) -> Unit,
    private val notifyAttentionRequired: (title: String, message: String) -> Unit = { _, _ -> },
    private val debounceMillis: Long = DEFAULT_DEBOUNCE_MILLIS,
    private val maxWaitMillis: Long = DEFAULT_MAX_WAIT_MILLIS,
    private val maxUploadLoopsPerCycle: Int = 3,
    private val failureNotificationCooldownMillis: Long = TimeUnit.HOURS.toMillis(12),
    private val clock: () -> Long = { System.currentTimeMillis() }
) : BackupMutationTrigger {

    private val cycleMutex = Mutex()
    private val scheduleLock = Any()
    private var debounceJob: Job? = null
    private var firstDirtyAtMillis: Long? = null

    fun observeSyncState() = backupSyncDao.observeSyncState()

    val currentSyncFlow: Flow<com.monitum.app.data.local.entity.BackupSyncStateEntity?>
        get() = backupSyncDao.observeSyncState()

    override fun onDataMutated(revision: Long, reason: String) {
        MonitumLogger.d("backup_mutation_recorded", "rev=$revision,reason=$reason")
        scheduleAutoSync(isUrgent = false)
    }

    /**
     * Checks whether pending local changes exist on launch/reconnect/config change and schedules upload.
     */
    suspend fun syncPendingStateIfNeeded() {
        val prefs = preferencesRepository.preferences.first()
        val syncState = backupSyncDao.getSyncStateSync()
        if (prefs.driveAccountEmail.isNullOrBlank()) {
            backupSyncDao.markStateWhenDisconnected(notConfigured = true)
            return
        }
        if (!hasCachedPassword()) {
            if (prefs.driveAutoBackupEnabled) {
                backupSyncDao.markUploadFailed(
                    state = CloudSyncState.NEEDS_PASSWORD,
                    errorMessage = "未缓存备份加密密码，请设置密码后自动备份",
                    incrementFailureCount = false
                )
            }
            return
        }
        val hasDirtyData = syncState != null &&
            (syncState.pendingBackup || syncState.currentRevision > syncState.lastBackedUpRevision)
        if (prefs.driveAutoBackupEnabled && hasDirtyData) {
            scheduleWorkFallback(0L, prefs.driveWifiOnly)
            scheduleAutoSync(isUrgent = true)
        }
    }

    fun scheduleAutoSync(isUrgent: Boolean = false) {
        scope.launch {
            val prefs = preferencesRepository.preferences.first()
            if (prefs.driveAccountEmail.isNullOrBlank()) {
                backupSyncDao.markStateWhenDisconnected(notConfigured = true)
                return@launch
            }
            if (!prefs.driveAutoBackupEnabled) {
                return@launch
            }
            if (!hasCachedPassword()) {
                backupSyncDao.markUploadFailed(
                    state = CloudSyncState.NEEDS_PASSWORD,
                    errorMessage = "未设置备份加密密码，无法后台自动上传",
                    incrementFailureCount = false
                )
                return@launch
            }

            // Always enqueue WorkManager fallback immediately so process kill / swipe-away still backs up.
            val fallbackDelay = if (isUrgent) 0L else (debounceMillis + 1_500L)
            scheduleWorkFallback(fallbackDelay, prefs.driveWifiOnly)

            val now = clock()
            val delayToRun: Long
            synchronized(scheduleLock) {
                if (firstDirtyAtMillis == null) {
                    firstDirtyAtMillis = now
                }
                val elapsed = (now - (firstDirtyAtMillis ?: now)).coerceAtLeast(0L)
                val remainingMaxWait = (maxWaitMillis - elapsed).coerceAtLeast(0L)
                delayToRun = if (isUrgent) 0L else minOf(debounceMillis, remainingMaxWait)

                debounceJob?.cancel()
                debounceJob = scope.launch {
                    if (delayToRun > 0L) {
                        delay(delayToRun)
                    }
                    synchronized(scheduleLock) {
                        firstDirtyAtMillis = null
                        debounceJob = null
                    }
                    // Launch upload cycle in parent scope so future debounce cancellations
                    // never abort an in-flight network upload.
                    scope.launch {
                        runSyncCycle(allowResolutionUi = false, trigger = BackupTriggerKind.AUTO)
                    }
                }
            }
        }
    }

    suspend fun runManualBackupNow(
        allowResolutionUi: Boolean,
        passwordOverride: CharArray? = null,
        trigger: BackupTriggerKind = BackupTriggerKind.MANUAL
    ): DriveOperationOutcome {
        synchronized(scheduleLock) {
            debounceJob?.cancel()
            debounceJob = null
            firstDirtyAtMillis = null
        }
        return runSyncCycle(
            allowResolutionUi = allowResolutionUi,
            passwordOverride = passwordOverride,
            forceRun = true,
            trigger = trigger
        )
    }

    suspend fun executeBackgroundWork(runAttemptCount: Int): BackgroundBackupOutcome {
        val prefs = preferencesRepository.preferences.first()
        if (!prefs.driveAutoBackupEnabled || prefs.driveAccountEmail.isNullOrBlank()) {
            return BackgroundBackupOutcome.SUCCESS
        }
        if (!hasCachedPassword()) {
            backupSyncDao.markUploadFailed(
                state = CloudSyncState.NEEDS_PASSWORD,
                errorMessage = "缺少备份加密密码，自动备份已暂停",
                incrementFailureCount = false
            )
            maybeNotifyFailure(
                title = "自动云端备份需要设置密码",
                message = "请在「设置 → 数据保护」配置并缓存备份加密密码，以便后台自动加密上传。"
            )
            return BackgroundBackupOutcome.FAILURE
        }

        val syncState = backupSyncDao.getSyncStateSync()
        val hasPendingWork = syncState == null ||
            syncState.pendingBackup ||
            syncState.currentRevision > syncState.lastBackedUpRevision
        if (!hasPendingWork) {
            return BackgroundBackupOutcome.SUCCESS
        }

        return when (val outcome = runSyncCycle(allowResolutionUi = false, trigger = BackupTriggerKind.AUTO)) {
            is DriveOperationOutcome.Success -> BackgroundBackupOutcome.SUCCESS
            is DriveOperationOutcome.RetryableError -> {
                if (runAttemptCount < MAX_BACKGROUND_RETRIES) {
                    BackgroundBackupOutcome.RETRY
                } else {
                    maybeNotifyFailure(
                        title = "云端自动备份连续重试失败",
                        message = outcome.message
                    )
                    BackgroundBackupOutcome.FAILURE
                }
            }
            is DriveOperationOutcome.NeedsResolution -> {
                maybeNotifyFailure(
                    title = "Google Drive 授权已失效",
                    message = "请打开 Monitum 进入「设置 → 数据保护」重新授权，以便恢复自动云端备份。"
                )
                BackgroundBackupOutcome.FAILURE
            }
            is DriveOperationOutcome.Failure -> {
                maybeNotifyFailure(
                    title = "云端自动备份遇到异常",
                    message = outcome.message
                )
                BackgroundBackupOutcome.FAILURE
            }
        }
    }

    private suspend fun runSyncCycle(
        allowResolutionUi: Boolean,
        passwordOverride: CharArray? = null,
        forceRun: Boolean = false,
        trigger: BackupTriggerKind = BackupTriggerKind.AUTO
    ): DriveOperationOutcome = cycleMutex.withLock {
        val prefs = preferencesRepository.preferences.first()
        if (prefs.driveAccountEmail.isNullOrBlank()) {
            backupSyncDao.markStateWhenDisconnected(notConfigured = true)
            return@withLock DriveOperationOutcome.Failure("请先选择并授权 Google 账号。")
        }

        var loops = 0
        var lastOutcome: DriveOperationOutcome = DriveOperationOutcome.Success("云端备份已是最新状态")
        while (loops < maxUploadLoopsPerCycle) {
            val state = backupSyncDao.getSyncStateSync()
            val needsUpload = forceRun && loops == 0 ||
                state == null ||
                state.pendingBackup ||
                state.currentRevision > state.lastBackedUpRevision
            if (!needsUpload) {
                break
            }

            val loopTrigger = if (loops == 0) trigger else BackupTriggerKind.AUTO
            lastOutcome = driveBackupManager.performBackup(
                allowResolutionUi = allowResolutionUi && loops == 0,
                passwordOverride = passwordOverride,
                trigger = loopTrigger
            )
            loops++

            when (lastOutcome) {
                is DriveOperationOutcome.Success -> {
                    if (!lastOutcome.hasNewerMutations) {
                        break
                    }
                    // Newer revision arrived mid-upload: exponential backoff before next pass.
                    val backoffMs = 250L * (1L shl (loops - 1).coerceAtMost(3))
                    delay(backoffMs)
                }
                else -> break
            }
        }

        // If continuous mutations exceeded single-cycle loop budget, schedule durable continuation.
        val postState = backupSyncDao.getSyncStateSync()
        if (postState != null && (postState.pendingBackup || postState.currentRevision > postState.lastBackedUpRevision)) {
            if (lastOutcome is DriveOperationOutcome.Success) {
                scheduleWorkFallback(1_000L, prefs.driveWifiOnly)
            }
        }
        lastOutcome
    }

    private suspend fun maybeNotifyFailure(title: String, message: String) {
        val now = clock()
        val syncState = backupSyncDao.getSyncStateSync()
        val lastNotified = syncState?.lastFailureNotifiedAt
        if (lastNotified == null || (now - lastNotified) >= failureNotificationCooldownMillis) {
            notifyAttentionRequired(title, message)
            backupSyncDao.markFailureNotified(now)
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MILLIS = 2_500L
        const val DEFAULT_MAX_WAIT_MILLIS = 15_000L
        const val MAX_BACKGROUND_RETRIES = 4
    }
}
