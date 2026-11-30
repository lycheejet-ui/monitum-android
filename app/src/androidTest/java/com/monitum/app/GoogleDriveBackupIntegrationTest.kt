package com.monitum.app

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.monitum.app.data.backup.BackupManager
import com.monitum.app.data.backup.ImportMode
import com.monitum.app.data.drive.DriveAccessTokenProvider
import com.monitum.app.data.drive.DriveBackupFile
import com.monitum.app.data.drive.DriveBackupNaming
import com.monitum.app.data.drive.DriveOperationOutcome
import com.monitum.app.data.drive.DriveRemoteStorage
import com.monitum.app.data.drive.DriveTokenResult
import com.monitum.app.data.drive.DriveTransientNetworkException
import com.monitum.app.data.drive.GoogleDriveBackupManager
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.preferences.DriveBackupStatus
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.data.repository.MonitumRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

@RunWith(AndroidJUnit4::class)
class GoogleDriveBackupIntegrationTest {
    private lateinit var context: Context
    private lateinit var db: MonitumDatabase
    private lateinit var repository: MonitumRepository
    private lateinit var prefsFile: File
    private lateinit var prefsRepo: UserPreferencesRepository
    private lateinit var fakeStorage: FakeDriveRemoteStorage
    private var clock: Long = 1_796_100_000_000L

    private class FakeDriveRemoteStorage : DriveRemoteStorage {
        var folderCreated = false
        var activeFolderId = "folder-monitum-backups"
        val files = linkedMapOf<String, Pair<DriveBackupFile, ByteArray>>()
        var nextId = 1
        var transientFailureOnUpload = false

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
            if (transientFailureOnUpload) {
                throw DriveTransientNetworkException("Simulated network timeout")
            }
            val id = "file-${nextId++}"
            val model = DriveBackupFile(
                id = id,
                name = fileName,
                sizeBytes = contentBytes.size.toLong(),
                createdAtMillis = System.currentTimeMillis()
            )
            files[id] = model to contentBytes
            return model
        }

        override suspend fun listBackupFiles(accessToken: String, folderId: String): List<DriveBackupFile> =
            files.values.map { it.first }.reversed()

        override suspend fun downloadBackupFile(accessToken: String, fileId: String): ByteArray =
            files[fileId]?.second ?: error("Not found: $fileId")

        override suspend fun deleteBackupFile(accessToken: String, fileId: String) {
            files.remove(fileId)
        }
    }

    private class FakeTokenProvider : DriveAccessTokenProvider {
        override suspend fun acquireAccessToken(
            email: String,
            allowResolutionUi: Boolean,
            forceRefresh: Boolean
        ): DriveTokenResult = DriveTokenResult.Token("fake-oauth-access-token", email)

        override suspend fun invalidateToken(email: String, staleToken: String?) = Unit

        override suspend fun revokeAccessOnDisconnect(email: String?) = Unit
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MonitumDatabase::class.java).build()
        repository = MonitumRepository(db)
        prefsFile = File(context.cacheDir, "drive_test_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { prefsFile }
        )
        prefsRepo = UserPreferencesRepository(dataStore)
        fakeStorage = FakeDriveRemoteStorage()
    }

    @After
    fun tearDown() {
        db.close()
        prefsFile.delete()
    }

    @Test
    fun encryptedBackupUpload_inspect_restore_wrongPasswordSafety_retentionAndRetry() = runBlocking {
        var cachedPwd: CharArray? = "LegalCaseSecret#2026".toCharArray()
        val backupManager = BackupManager(db, snapshotDir = context.cacheDir, preferencesRepository = prefsRepo)
        val driveManager = GoogleDriveBackupManager(
            backupManager = backupManager,
            preferencesRepository = prefsRepo,
            tokenProvider = FakeTokenProvider(),
            remoteStorage = fakeStorage,
            passwordProvider = { cachedPwd },
            ensureInboxHook = { repository.ensureSystemInboxExists() },
            clock = { clock },
            kdfIterations = 10_000
        )

        // Seed sensitive case data
        val group = repository.createGroup("待开庭")
        val list = repository.createList(group.id, "绝密涉案当事人甲诉乙")
        val task = repository.createTask(list.id, "提交证据原件与代理词")

        // Unconnected state fails gracefully
        assertTrue(driveManager.performBackup(false) is DriveOperationOutcome.Failure)
        assertEquals(DriveBackupStatus.ACCOUNT_DISCONNECTED, prefsRepo.preferences.first().driveBackupStatus)

        // Connect account & upload encrypted backup
        prefsRepo.setSelectedDriveAccount("lawyer@example.com")
        val uploadResult = driveManager.performBackup(false)
        assertTrue(uploadResult is DriveOperationOutcome.Success)
        assertTrue(fakeStorage.folderCreated)
        assertEquals(1, fakeStorage.files.size)

        val uploaded = fakeStorage.files.values.first()
        assertTrue(uploaded.first.name.startsWith(DriveBackupNaming.FILE_PREFIX))
        assertTrue(uploaded.first.name.endsWith(DriveBackupNaming.FILE_EXTENSION))
        val uploadedText = String(uploaded.second, Charsets.UTF_8)
        assertFalse(uploadedText.contains("绝密涉案当事人"))
        assertFalse(uploadedText.contains("提交证据原件"))

        // Inspect metadata safely without needing decryption
        val inspection = driveManager.inspectBackup(uploaded.first).getOrThrow()
        assertEquals(1, inspection.envelope.groupCount)
        assertEquals(1, inspection.envelope.listCount)
        assertEquals(1, inspection.envelope.taskCount)

        // Mutate local DB to verify restore + wrong password protection
        repository.updateTask(task.id, title = "本地修改后标题")
        val wrongPwdResult = driveManager.restoreBackup(uploaded.first, "WrongPwd!".toCharArray(), ImportMode.REPLACE_ALL)
        assertTrue(wrongPwdResult.isFailure)
        // Local DB must remain completely untouched after wrong password!
        assertEquals("本地修改后标题", repository.getTaskById(task.id)!!.title)

        // Restore with right password restores original state + safety snapshot
        val restoreOk = driveManager.restoreBackup(uploaded.first, cachedPwd!!, ImportMode.REPLACE_ALL)
        assertTrue(restoreOk.isSuccess)
        assertEquals("提交证据原件与代理词", repository.getTaskById(task.id)!!.title)
        assertTrue(File(context.cacheDir, "monitum_pre_restore_snapshot.json").exists())

        // Verify retention pruning keeps newest 10 by default
        repeat(12) { idx ->
            clock += 1_000L
            assertTrue(driveManager.performBackup(false) is DriveOperationOutcome.Success)
        }
        assertEquals(10, fakeStorage.files.size)

        // Verify transient network failure surfaces RetryableError cleanly
        fakeStorage.transientFailureOnUpload = true
        clock += 1_000L
        assertTrue(driveManager.performBackup(false) is DriveOperationOutcome.RetryableError)
    }
}
