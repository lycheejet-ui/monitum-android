package com.monitum.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.monitum.app.data.backup.BackupCrypto
import com.monitum.app.data.backup.BackupEnvelopeMetadata
import com.monitum.app.data.backup.BackupGroup
import com.monitum.app.data.backup.BackupManager
import com.monitum.app.data.backup.BackupValidationResult
import com.monitum.app.data.backup.ImportMode
import com.monitum.app.data.drive.BackgroundBackupOutcome
import com.monitum.app.data.drive.CloudBackupCoordinator
import com.monitum.app.data.drive.DriveAccessTokenProvider
import com.monitum.app.data.drive.DriveBackupFile
import com.monitum.app.data.drive.DriveOperationOutcome
import com.monitum.app.data.drive.DriveRemoteStorage
import com.monitum.app.data.drive.DriveTokenResult
import com.monitum.app.data.drive.DriveTransientNetworkException
import com.monitum.app.data.drive.GoogleDriveBackupManager
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.local.entity.CloudSyncState
import com.monitum.app.data.preferences.AppLockTimeout
import com.monitum.app.data.preferences.ColorThemePalette
import com.monitum.app.data.preferences.DriveBackupFrequency
import com.monitum.app.data.preferences.TerminologyMode
import com.monitum.app.data.preferences.ThemeMode
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.data.repository.MonitumRepository
import com.monitum.app.security.AppLockManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AutoCloudBackupPipelineTest {
    private lateinit var context: Context
    private lateinit var db: MonitumDatabase
    private lateinit var repository: MonitumRepository
    private lateinit var prefsFile: File
    private lateinit var prefsRepo: UserPreferencesRepository
    private lateinit var fakeStorage: ControllableDriveRemoteStorage
    private lateinit var scope: CoroutineScope
    private var clockMs: Long = 1_796_200_000_000L

    private class ControllableDriveRemoteStorage : DriveRemoteStorage {
        var folderCreated = false
        val activeFolderId = "folder-monitum-backups"
        val files = linkedMapOf<String, Pair<DriveBackupFile, ByteArray>>()
        var nextId = 1
        var transientFailure = false
        var suspendUploadGate: CompletableDeferred<Unit>? = null
        var uploadStartedSignal: CompletableDeferred<Unit>? = null
        var uploadCount = 0

        override suspend fun isFolderAccessible(accessToken: String, folderId: String): Boolean =
            folderCreated && folderId == activeFolderId

        override suspend fun ensureBackupFolder(accessToken: String): String {
            folderCreated = true
            return activeFolderId
        }

        override suspend fun uploadBackupFile(
            accessToken: String,
            folderId: String,
            fileName: String,
            contentBytes: ByteArray
        ): DriveBackupFile {
            uploadStartedSignal?.complete(Unit)
            suspendUploadGate?.await()
            if (transientFailure) {
                throw DriveTransientNetworkException("Simulated offline network")
            }
            uploadCount++
            val id = "remote-${nextId++}"
            val model = DriveBackupFile(id, fileName, contentBytes.size.toLong(), 1_796_200_000_000L + uploadCount * 1000L)
            files[id] = model to contentBytes
            return model
        }

        override suspend fun verifyUploadedFile(
            accessToken: String,
            fileId: String,
            expectedMinBytes: Long
        ): Boolean {
            val pair = files[fileId] ?: return false
            return pair.second.size.toLong() >= expectedMinBytes
        }

        override suspend fun listBackupFiles(accessToken: String, folderId: String): List<DriveBackupFile> =
            files.values.map { it.first }.sortedByDescending { it.createdAtMillis }

        override suspend fun downloadBackupFile(accessToken: String, fileId: String): ByteArray =
            files[fileId]?.second ?: error("Not found")

        override suspend fun deleteBackupFile(accessToken: String, fileId: String) {
            files.remove(fileId)
        }
    }

    private class FakeTokenProvider(
        private val context: Context,
        var mode: Mode = Mode.OK
    ) : DriveAccessTokenProvider {
        enum class Mode { OK, NEEDS_RESOLUTION }

        override suspend fun acquireAccessToken(
            email: String,
            allowResolutionUi: Boolean,
            forceRefresh: Boolean
        ): DriveTokenResult = when (mode) {
            Mode.OK -> DriveTokenResult.Token("fake-token", email)
            Mode.NEEDS_RESOLUTION -> {
                val pi = PendingIntent.getActivity(
                    context,
                    99,
                    Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE
                )
                DriveTokenResult.NeedsResolution(pi)
            }
        }

        override suspend fun invalidateToken(email: String, staleToken: String?) {}

        override suspend fun revokeAccessOnDisconnect(email: String?) {}
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        db = Room.inMemoryDatabaseBuilder(context, MonitumDatabase::class.java).build()
        repository = MonitumRepository(db, clock = { clockMs })
        prefsFile = File(context.cacheDir, "auto-backup-test-${UUID.randomUUID()}.preferences_pb")
        prefsRepo = UserPreferencesRepository(
            PreferenceDataStoreFactory.create(scope = scope) { prefsFile }
        )
        fakeStorage = ControllableDriveRemoteStorage()
    }

    @After
    fun teardown() {
        scope.cancel()
        db.close()
        prefsFile.delete()
    }

    @Test
    fun rapidBurstEdits_coalesceIntoSingleDebouncedUpload_andTracksRevisionsAtomically() = runBlocking {
        prefsRepo.setSelectedDriveAccount("counsel@example.com")
        prefsRepo.setDriveAutoBackupConfig(
            enabled = true,
            frequency = DriveBackupFrequency.DAILY,
            backupOnLaunch = false,
            wifiOnly = false,
            retentionCount = 14
        )
        val backupManager = BackupManager(db, context.cacheDir, preferencesRepository = prefsRepo, clock = { clockMs })
        val driveBackup = GoogleDriveBackupManager(
            backupManager = backupManager,
            preferencesRepository = prefsRepo,
            tokenProvider = FakeTokenProvider(context),
            remoteStorage = fakeStorage,
            passwordProvider = { "Strong-Case-Pwd!23".toCharArray() },
            backupSyncDao = db.backupSyncDao(),
            clock = { clockMs },
            kdfIterations = 10_000
        )
        var fallbackCount = 0
        val coordinator = CloudBackupCoordinator(
            backupSyncDao = db.backupSyncDao(),
            preferencesRepository = prefsRepo,
            driveBackupManager = driveBackup,
            hasCachedPassword = { true },
            scope = scope,
            scheduleWorkFallback = { _, _ -> fallbackCount++ },
            debounceMillis = 150L,
            maxWaitMillis = 1_000L,
            clock = { clockMs }
        )
        repository.backupMutationTrigger = coordinator

        // Burst of 5 edits across Group -> List -> Task -> Subtask -> Update
        val g = repository.createGroup("刑事诉讼")
        val l = repository.createList(g.id, "李某辩护案")
        val t = repository.createTask(l.id, "起草取保候审申请")
        val s = repository.createSubtask(t.id, "附家属情况说明")
        repository.setSubtaskCompleted(s.id, true)

        val stateBeforeUpload = db.backupSyncDao().getSyncStateSync()!!
        assertEquals(5L, stateBeforeUpload.currentRevision)
        assertTrue(stateBeforeUpload.pendingBackup)
        assertTrue(db.backupSyncDao().getPendingOutboxCountSync() >= 5)

        // Wait past 150ms debounce window
        delay(600L)

        val stateAfter = db.backupSyncDao().getSyncStateSync()!!
        assertEquals(1, fakeStorage.uploadCount)
        assertEquals(5L, stateAfter.lastBackedUpRevision)
        assertFalse(stateAfter.pendingBackup)
        assertEquals(CloudSyncState.SYNCHRONIZED, stateAfter.parsedSyncState)
        assertEquals(0, db.backupSyncDao().getPendingOutboxCountSync())
        assertTrue(fallbackCount >= 1)
    }

    @Test
    fun midUploadMutationRace_preservesDirtyState_andUploadsSubsequentRevisionCleanly() = runBlocking {
        prefsRepo.setSelectedDriveAccount("counsel@example.com")
        prefsRepo.setDriveAutoBackupConfig(true, DriveBackupFrequency.DAILY, false, false, 14)

        val backupManager = BackupManager(db, context.cacheDir, preferencesRepository = prefsRepo, clock = { clockMs })
        val driveBackup = GoogleDriveBackupManager(
            backupManager = backupManager,
            preferencesRepository = prefsRepo,
            tokenProvider = FakeTokenProvider(context),
            remoteStorage = fakeStorage,
            passwordProvider = { "Strong-Case-Pwd!23".toCharArray() },
            backupSyncDao = db.backupSyncDao(),
            clock = { clockMs },
            kdfIterations = 10_000
        )
        val coordinator = CloudBackupCoordinator(
            backupSyncDao = db.backupSyncDao(),
            preferencesRepository = prefsRepo,
            driveBackupManager = driveBackup,
            hasCachedPassword = { true },
            scope = scope,
            scheduleWorkFallback = { _, _ -> },
            debounceMillis = 80L,
            maxWaitMillis = 500L,
            clock = { clockMs }
        )
        repository.backupMutationTrigger = coordinator

        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        fakeStorage.suspendUploadGate = gate
        fakeStorage.uploadStartedSignal = started

        val g = repository.createGroup("民商案件")

        // Wait until first upload hits storage layer in-flight (revision 1)
        started.await()

        // Mutate again while rev 1 upload is STILL running (bumps revision to 2)
        repository.createList(g.id, "新增紧急仲裁")
        assertEquals(2L, db.backupSyncDao().getSyncStateSync()!!.currentRevision)

        // Unblock rev 1 upload and clear gate for rev 2
        fakeStorage.suspendUploadGate = null
        fakeStorage.uploadStartedSignal = null
        gate.complete(Unit)

        // Allow coordinator loop to finish rev 2 follow-up upload reliably
        var attempts = 0
        while (attempts < 40) {
            val s = db.backupSyncDao().getSyncStateSync()
            if (fakeStorage.uploadCount >= 2 && s != null && !s.pendingBackup && s.lastBackedUpRevision >= 2L) {
                break
            }
            delay(100L)
            attempts++
        }

        val finalState = db.backupSyncDao().getSyncStateSync()!!
        val prefsDebug = prefsRepo.preferences.first()
        assertEquals(
            "Expected 2 uploads; finalState=$finalState, auth=${prefsDebug.driveAuthState}, err=${prefsDebug.driveLastError}",
            2,
            fakeStorage.uploadCount
        )
        assertEquals(2L, finalState.currentRevision)
        assertEquals(2L, finalState.lastBackedUpRevision)
        assertFalse(finalState.pendingBackup)
        assertEquals(CloudSyncState.SYNCHRONIZED, finalState.parsedSyncState)
    }

    @Test
    fun offlineTransientFailure_andAuthExpiration_andLockedBackgroundBackup_andCleanRestore(): Unit = runBlocking {
        prefsRepo.setSelectedDriveAccount("counsel@example.com")
        prefsRepo.setDriveAutoBackupConfig(true, DriveBackupFrequency.DAILY, false, false, 14)
        prefsRepo.setAppLockEnabled(true)
        prefsRepo.setAppLockTimeout(AppLockTimeout.FIVE_MINUTES)
        prefsRepo.setTerminologyMode(TerminologyMode.LEGAL)
        prefsRepo.setColorTheme(ColorThemePalette.MINERAL_STONE)
        prefsRepo.setThemeMode(ThemeMode.DARK)

        val tokenProvider = FakeTokenProvider(context)
        val backupManager = BackupManager(db, context.cacheDir, preferencesRepository = prefsRepo, clock = { clockMs })
        val driveBackup = GoogleDriveBackupManager(
            backupManager = backupManager,
            preferencesRepository = prefsRepo,
            tokenProvider = tokenProvider,
            remoteStorage = fakeStorage,
            passwordProvider = { "Strong-Case-Pwd!23".toCharArray() },
            backupSyncDao = db.backupSyncDao(),
            clock = { clockMs },
            kdfIterations = 10_000
        )
        var attentionNotifications = 0
        val coordinator = CloudBackupCoordinator(
            backupSyncDao = db.backupSyncDao(),
            preferencesRepository = prefsRepo,
            driveBackupManager = driveBackup,
            hasCachedPassword = { true },
            scope = scope,
            scheduleWorkFallback = { _, _ -> },
            notifyAttentionRequired = { _, _ -> attentionNotifications++ },
            debounceMillis = 50L,
            clock = { clockMs }
        )

        // Simulate App Lock is LOCKED while data is mutated -> background backup must still work
        val appLock = AppLockManager(prefsRepo, scope)
        appLock.onPreferencesUpdated(prefsRepo.preferences.first())
        assertTrue(appLock.uiState.value.isLocked)

        val g = repository.createGroup("知识产权")
        repository.createList(g.id, "专利侵权诉前禁令")

        // 1. Simulate offline transient failure -> pending preserved, NO notification spam
        fakeStorage.transientFailure = true
        val offlineRes = coordinator.executeBackgroundWork(runAttemptCount = 0)
        assertEquals(BackgroundBackupOutcome.RETRY, offlineRes)
        assertEquals(CloudSyncState.OFFLINE_PENDING, db.backupSyncDao().getSyncStateSync()!!.parsedSyncState)
        assertTrue(db.backupSyncDao().getSyncStateSync()!!.pendingBackup)
        assertEquals(0, attentionNotifications)

        // 2. Simulate auth revocation -> NEEDS_AUTH and single rate-limited attention notification
        fakeStorage.transientFailure = false
        tokenProvider.mode = FakeTokenProvider.Mode.NEEDS_RESOLUTION
        assertEquals(BackgroundBackupOutcome.FAILURE, coordinator.executeBackgroundWork(0))
        assertEquals(CloudSyncState.NEEDS_AUTH, db.backupSyncDao().getSyncStateSync()!!.parsedSyncState)
        assertEquals(1, attentionNotifications)
        // Repeating shortly after stays rate-limited
        assertEquals(BackgroundBackupOutcome.FAILURE, coordinator.executeBackgroundWork(0))
        assertEquals(1, attentionNotifications)

        // 3. Recover auth -> succeeds even while app lock remains locked
        tokenProvider.mode = FakeTokenProvider.Mode.OK
        assertEquals(BackgroundBackupOutcome.SUCCESS, coordinator.executeBackgroundWork(0))
        assertEquals(CloudSyncState.SYNCHRONIZED, db.backupSyncDao().getSyncStateSync()!!.parsedSyncState)
        assertTrue(appLock.uiState.value.isLocked)

        // 4. Restore into a fresh DB + fresh prefsRepo (device replacement simulation)
        val newDb = Room.inMemoryDatabaseBuilder(context, MonitumDatabase::class.java).build()
        val newPrefsFile = File(context.cacheDir, "restore-prefs-${UUID.randomUUID()}.preferences_pb")
        val newPrefsRepo = UserPreferencesRepository(
            PreferenceDataStoreFactory.create(scope = scope) { newPrefsFile }
        )
        newPrefsRepo.setSelectedDriveAccount("counsel@example.com")
        // New device explicitly keeps its own local app lock OFF
        assertFalse(newPrefsRepo.preferences.first().appLockEnabled)

        val newBackupManager = BackupManager(newDb, context.cacheDir, preferencesRepository = newPrefsRepo)
        val newDriveBackup = GoogleDriveBackupManager(
            backupManager = newBackupManager,
            preferencesRepository = newPrefsRepo,
            tokenProvider = tokenProvider,
            remoteStorage = fakeStorage,
            passwordProvider = { "Strong-Case-Pwd!23".toCharArray() },
            backupSyncDao = newDb.backupSyncDao(),
            kdfIterations = 10_000
        )

        val latestRemote = fakeStorage.listBackupFiles("t", fakeStorage.activeFolderId).first()
        val restoreResult = newDriveBackup.restoreBackup(latestRemote, "Strong-Case-Pwd!23".toCharArray(), ImportMode.REPLACE_ALL)
        assertTrue(
            "Expected restore success, got: ${restoreResult.exceptionOrNull()?.stackTraceToString()}",
            restoreResult.isSuccess
        )

        val restoredPrefs = newPrefsRepo.preferences.first()
        assertEquals(ColorThemePalette.MINERAL_STONE, restoredPrefs.colorTheme)
        assertEquals(ThemeMode.DARK, restoredPrefs.themeMode)
        assertEquals(TerminologyMode.LEGAL, restoredPrefs.terminologyMode)
        // Security invariant: App Lock MUST stay local-only and remain false on replacement device!
        assertFalse(restoredPrefs.appLockEnabled)

        newDb.close()
        newPrefsFile.delete()
        Unit
    }

    @Test
    fun legacyV112EncryptedBackup_withoutColorThemeOrRevision_decryptsAndRestoresCleanly() = runBlocking {
        // Construct exact legacy v1.1.2 JSON without colorTheme, dataRevision, or backupTrigger
        val payloadWithoutColorTheme = """
            {"groups":[{"id":"g-old","name":"历史分组","colorHex":4283788898,"iconKey":"folder","sortOrder":0,"isExpanded":true,"createdAt":1000,"updatedAt":1000,"isSystem":false}],"lists":[{"id":"l-old","groupId":"g-old","title":"历史案件","description":"","notes":"","colorHex":null,"iconKey":"briefcase","isArchived":false,"archivedAt":null,"sortOrder":0,"createdAt":1000,"updatedAt":1000,"deletedAt":null,"isSystem":false}],"tasks":[{"id":"t-old","listId":"l-old","title":"历史任务","description":"","dueDate":null,"reminderAt":null,"snoozedUntil":null,"priority":1,"isCompleted":false,"completedAt":null,"myDayDate":null,"sortOrder":0,"createdAt":1000,"updatedAt":1000,"deletedAt":null,"recurrenceType":"NONE","recurrenceInterval":1,"recurrenceUnit":"DAYS","recurrenceWeekdays":"","recurrenceEndType":"NEVER","recurrenceEndDate":null,"recurrenceMaxOccurrences":null,"recurrenceOccurrenceCount":0,"recurrenceTimezone":null}],"subtasks":[],"preferencesSnapshot":{"terminologyMode":"LEGAL","themeMode":"LIGHT","useDynamicColor":false,"appLanguage":"ZH_CN","dueDateReminderEnabled":true,"dueDateReminderHour":9,"dueDateReminderMinute":0,"snoozeMinutes":15}}
        """.trimIndent()
        val sha256 = MessageDigest.getInstance("SHA-256")
            .digest(payloadWithoutColorTheme.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val legacyDocJson = """
            {"schemaVersion":2,"exportedAt":1790000000000,"appVersion":"1.1.2","checksumSha256":"$sha256","payload":$payloadWithoutColorTheme}
        """.trimIndent()

        val envelope = BackupCrypto.encrypt(
            plaintextJson = legacyDocJson,
            password = "LegacyPwd!1".toCharArray(),
            metadata = BackupEnvelopeMetadata("1.1.2", 1790000000000L, 2, 1, 1, 1, 0),
            iterations = 10_000
        )
        val decrypted = BackupCrypto.decrypt(envelope, "LegacyPwd!1".toCharArray())
        val backupManager = BackupManager(db, context.cacheDir, preferencesRepository = prefsRepo)
        val parsed = backupManager.parseAndValidateBackup(decrypted)
        assertTrue(parsed is BackupValidationResult.Valid)

        val valid = parsed as BackupValidationResult.Valid
        val summary = backupManager.importBackup(valid.preview.document, ImportMode.REPLACE_ALL)
        assertEquals(1, summary.importedGroups)
        assertEquals(1, summary.importedTasks)
        assertEquals(ColorThemePalette.SAGE_FOCUS, prefsRepo.preferences.first().colorTheme)
    }
}
