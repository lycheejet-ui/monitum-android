package com.monitum.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.monitum.app.data.backup.BackupManager
import com.monitum.app.data.backup.BackupValidationResult
import com.monitum.app.data.backup.ImportMode
import com.monitum.app.data.drive.DriveAccessTokenProvider
import com.monitum.app.data.drive.DriveAuthExpiredException
import com.monitum.app.data.drive.DriveBackupFile
import com.monitum.app.data.drive.DriveBackupNaming
import com.monitum.app.data.drive.DriveDiagnosticsStore
import com.monitum.app.data.drive.DriveOperationOutcome
import com.monitum.app.data.drive.DriveRemoteStorage
import com.monitum.app.data.drive.DriveTokenResult
import com.monitum.app.data.drive.DriveTransientNetworkException
import com.monitum.app.data.drive.GoogleDriveBackupManager
import com.monitum.app.data.drive.HttpGoogleDriveApiClient
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.preferences.DriveAuthState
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
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.URI
import kotlin.concurrent.thread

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

    @Test
    fun authStateTransitions_singleRetry401_deletedFolderRecovery_andOfflineLocalJson() = runBlocking {
        val password = "DriveAuthRegression#2026".toCharArray()
        val backupManager = BackupManager(db, snapshotDir = context.cacheDir, preferencesRepository = prefsRepo)
        val pendingIntent = PendingIntent.getActivity(
            context,
            401,
            Intent(),
            PendingIntent.FLAG_IMMUTABLE
        )

        var nextTokenResult: DriveTokenResult = DriveTokenResult.NeedsResolution(pendingIntent)
        var invalidatedCount = 0
        var acquireCalls = 0
        val mutableTokenProvider = object : DriveAccessTokenProvider {
            override suspend fun acquireAccessToken(
                email: String,
                allowResolutionUi: Boolean,
                forceRefresh: Boolean
            ): DriveTokenResult {
                acquireCalls += 1
                return nextTokenResult
            }

            override suspend fun invalidateToken(email: String, staleToken: String?) {
                invalidatedCount += 1
                nextTokenResult = DriveTokenResult.Token("refreshed-token-2", email)
            }

            override suspend fun revokeAccessOnDisconnect(email: String?) = Unit
        }

        var rejectTokenOnce = false
        val validatingStorage = object : DriveRemoteStorage by fakeStorage {
            override suspend fun isFolderAccessible(accessToken: String, folderId: String): Boolean {
                if (rejectTokenOnce && accessToken == "stale-token-1") {
                    throw DriveAuthExpiredException()
                }
                return fakeStorage.isFolderAccessible(accessToken, folderId)
            }

            override suspend fun ensureBackupFolder(accessToken: String): String {
                if (rejectTokenOnce && accessToken == "stale-token-1") {
                    throw DriveAuthExpiredException()
                }
                return fakeStorage.ensureBackupFolder(accessToken)
            }
        }

        val driveManager = GoogleDriveBackupManager(
            backupManager = backupManager,
            preferencesRepository = prefsRepo,
            tokenProvider = mutableTokenProvider,
            remoteStorage = validatingStorage,
            passwordProvider = { password },
            ensureInboxHook = { repository.ensureSystemInboxExists() },
            clock = { clock },
            kdfIterations = 10_000
        )

        val g = repository.createGroup("执行中")
        val l = repository.createList(g.id, "陈某执行异议")
        repository.createTask(l.id, "提交执行异议书")

        // 1. Account selected without Drive consent -> NeedsResolution sets DRIVE_AUTH_PENDING
        prefsRepo.setSelectedDriveAccount("counsel@example.com")
        val needsResolution = driveManager.performBackup(allowResolutionUi = true)
        assertTrue(needsResolution is DriveOperationOutcome.NeedsResolution)
        assertEquals(DriveAuthState.DRIVE_AUTH_PENDING, prefsRepo.preferences.first().driveAuthState)

        // 2. Canceled consent -> DRIVE_AUTH_CANCELED (distinct from AUTH_REVOKED)
        nextTokenResult = DriveTokenResult.Canceled
        val canceled = driveManager.performBackup(allowResolutionUi = false)
        assertTrue(canceled is DriveOperationOutcome.Failure)
        assertEquals(DriveAuthState.DRIVE_AUTH_CANCELED, prefsRepo.preferences.first().driveAuthState)

        // 3. Revoked consent -> AUTH_REVOKED
        nextTokenResult = DriveTokenResult.AuthRevoked("revoked")
        assertTrue(driveManager.performBackup(false) is DriveOperationOutcome.Failure)
        assertEquals(DriveAuthState.AUTH_REVOKED, prefsRepo.preferences.first().driveAuthState)

        // 4. Stale token triggers 401 -> invalidates once, refreshes, retries and succeeds -> AUTHORIZED
        nextTokenResult = DriveTokenResult.Token("stale-token-1", "counsel@example.com")
        rejectTokenOnce = true
        val refreshedSuccess = driveManager.performBackup(false)
        assertTrue(refreshedSuccess is DriveOperationOutcome.Success)
        assertEquals(1, invalidatedCount)
        assertTrue(acquireCalls >= 2)
        assertEquals(DriveAuthState.AUTHORIZED, prefsRepo.preferences.first().driveAuthState)
        val firstFolderId = prefsRepo.preferences.first().driveBackupFolderId
        assertEquals("folder-monitum-backups", firstFolderId)

        // 5. Folder deleted remotely -> isFolderAccessible=false recreates new folder seamlessly
        fakeStorage.folderCreated = false
        fakeStorage.activeFolderId = "folder-recreated-v2"
        clock += 1_000L
        assertTrue(driveManager.performBackup(false) is DriveOperationOutcome.Success)
        assertEquals("folder-recreated-v2", prefsRepo.preferences.first().driveBackupFolderId)

        // 6. Local JSON export works completely offline / disconnected
        prefsRepo.clearDriveAccount()
        val exported = backupManager.exportBackupJson()
        assertTrue(backupManager.parseAndValidateBackup(exported) is BackupValidationResult.Valid)
    }

    @Test
    fun endToEndHttpDriveVerification_folderCreate_encryptedUpload_downloadDecrypt_andCleanDbRestore() = runBlocking {
        val password = "V112LiveDriveRestore#2026".toCharArray()
        val diagStore = DriveDiagnosticsStore(context).also { it.clear() }
        val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val forceInsufficientScopeOnVerify = java.util.concurrent.atomic.AtomicBoolean(false)
        var folderCreated = false
        val remoteFiles = linkedMapOf<String, Pair<String, ByteArray>>()
        val requestLog = mutableListOf<String>()

        thread(isDaemon = true, name = "e2e-drive-loopback") {
            while (running.get()) {
                val sock = try {
                    serverSocket.accept()
                } catch (_: SocketException) {
                    break
                }
                sock.use { s ->
                    val input = BufferedInputStream(s.getInputStream())
                    val headerBuf = ByteArrayOutputStream()
                    var b3 = 0; var b2 = 0; var b1 = 0
                    while (true) {
                        val b = input.read()
                        if (b == -1) break
                        headerBuf.write(b)
                        if (b3 == '\r'.code && b2 == '\n'.code && b1 == '\r'.code && b == '\n'.code) break
                        b3 = b2; b2 = b1; b1 = b
                    }
                    val lines = headerBuf.toString("UTF-8").split("\r\n")
                    val parts = lines.firstOrNull().orEmpty().split(" ")
                    if (parts.size < 2) return@use
                    val method = parts[0]
                    val uri = URI(parts[1])
                    val headers = mutableMapOf<String, String>()
                    lines.drop(1).forEach { line ->
                        val idx = line.indexOf(':')
                        if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                    }
                    val len = headers["content-length"]?.toIntOrNull() ?: 0
                    val body = ByteArray(len)
                    var read = 0
                    while (read < len) {
                        val n = input.read(body, read, len - read)
                        if (n <= 0) break
                        read += n
                    }

                    val path = uri.path
                    val query = uri.rawQuery.orEmpty()
                    synchronized(requestLog) { requestLog += "$method $path?$query" }

                    val (status, respBytes) = when {
                        forceInsufficientScopeOnVerify.getAndSet(false) && method == "GET" && path == "/drive/v3/files" -> {
                            403 to """{"error":{"errors":[{"reason":"insufficientPermissions"}]}}""".toByteArray(Charsets.UTF_8)
                        }
                        method == "GET" && path == "/drive/v3/files" && query.startsWith("pageSize=1&") ->
                            200 to """{"files":[]}""".toByteArray(Charsets.UTF_8)
                        method == "GET" && path == "/drive/v3/about" ->
                            200 to """{"user":{"emailAddress":"partner@monitum.legal"}}""".toByteArray(Charsets.UTF_8)
                        method == "GET" && path == "/drive/v3/files" && query.contains("mimeType") -> {
                            val json = if (folderCreated) """{"files":[{"id":"drv-folder-99","name":"MONITUM Backups"}]}""" else """{"files":[]}"""
                            200 to json.toByteArray(Charsets.UTF_8)
                        }
                        method == "POST" && path == "/drive/v3/files" -> {
                            folderCreated = true
                            200 to """{"id":"drv-folder-99","name":"MONITUM Backups"}""".toByteArray(Charsets.UTF_8)
                        }
                        method == "GET" && path == "/drive/v3/files/drv-folder-99" ->
                            200 to """{"id":"drv-folder-99","trashed":false}""".toByteArray(Charsets.UTF_8)
                        method == "POST" && path == "/upload/drive/v3/files" -> {
                            val raw = String(body, Charsets.UTF_8)
                            val name = Regex(""""name":"([^"]+)"""").find(raw)?.groupValues?.get(1) ?: "backup.json"
                            val payload = raw.substringAfter("Content-Type: application/json\r\n\r\n")
                                .substringBeforeLast("\r\n--monitum_")
                                .toByteArray(Charsets.UTF_8)
                            val id = "drv-file-${remoteFiles.size + 1}"
                            remoteFiles[id] = name to payload
                            200 to """{"id":"$id","name":"$name","size":"${payload.size}","createdTime":"2026-11-30T10:00:00Z"}""".toByteArray(Charsets.UTF_8)
                        }
                        method == "GET" && path == "/drive/v3/files" && query.contains("MONITUM_Backup_") -> {
                            val items = remoteFiles.entries.joinToString(",") { (id, p) ->
                                """{"id":"$id","name":"${p.first}","size":"${p.second.size}","createdTime":"2026-11-30T10:00:00Z"}"""
                            }
                            200 to """{"files":[$items]}""".toByteArray(Charsets.UTF_8)
                        }
                        method == "GET" && path.startsWith("/drive/v3/files/") && query.contains("alt=media") -> {
                            val id = path.removePrefix("/drive/v3/files/")
                            val bytes = remoteFiles[id]?.second
                            if (bytes == null) 404 to ByteArray(0) else 200 to bytes
                        }
                        method == "GET" && path.startsWith("/drive/v3/files/") -> {
                            val id = path.removePrefix("/drive/v3/files/")
                            val bytes = remoteFiles[id]?.second
                            if (bytes == null) {
                                404 to ByteArray(0)
                            } else {
                                200 to """{"id":"$id","size":"${bytes.size}","trashed":false}""".toByteArray(Charsets.UTF_8)
                            }
                        }
                        else -> 404 to ByteArray(0)
                    }

                    val out = s.getOutputStream()
                    out.write("HTTP/1.1 $status OK\r\nContent-Length: ${respBytes.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    if (respBytes.isNotEmpty()) out.write(respBytes)
                    out.flush()
                }
            }
        }

        try {
            val port = serverSocket.localPort
            val httpClient = HttpGoogleDriveApiClient(
                baseApiUrl = "http://127.0.0.1:$port/drive/v3/files",
                baseUploadUrl = "http://127.0.0.1:$port/upload/drive/v3/files",
                baseAboutUrl = "http://127.0.0.1:$port/drive/v3/about",
                diagnosticsStore = diagStore
            )
            var cachedToken: Pair<String, String>? = null
            val tokenProvider = object : DriveAccessTokenProvider {
                override suspend fun acquireAccessToken(email: String, allowResolutionUi: Boolean, forceRefresh: Boolean) =
                    DriveTokenResult.Token("live-access-tok", email.ifBlank { cachedToken?.first })
                override suspend fun cacheVerifiedToken(email: String, accessToken: String) {
                    cachedToken = email to accessToken
                }
                override suspend fun invalidateToken(email: String, staleToken: String?) = Unit
                override suspend fun revokeAccessOnDisconnect(email: String?) = Unit
            }

            val backupManager = BackupManager(db, snapshotDir = context.cacheDir, preferencesRepository = prefsRepo)
            val driveManager = GoogleDriveBackupManager(
                backupManager = backupManager,
                preferencesRepository = prefsRepo,
                tokenProvider = tokenProvider,
                remoteStorage = httpClient,
                passwordProvider = { password },
                ensureInboxHook = { repository.ensureSystemInboxExists() },
                clock = { clock },
                kdfIterations = 10_000
            )

            // Seed full 4-level hierarchy
            val g = repository.createGroup("待执行")
            val l = repository.createList(g.id, "高某股权转让纠纷")
            val t = repository.createTask(l.id, "核对执行标的金额")
            repository.createSubtask(t.id, "核算利息明细")

            // HTTP 403 insufficientPermissions maps to DRIVE_AUTH_DENIED (never Canceled)
            forceInsufficientScopeOnVerify.set(true)
            val deniedOutcome = driveManager.completeAndVerifyAuthorization("bad-scope-tok", null)
            assertTrue(deniedOutcome is DriveOperationOutcome.Failure)
            assertEquals(DriveAuthState.DRIVE_AUTH_DENIED, prefsRepo.preferences.first().driveAuthState)

            // Step 1-2: Verify HTTP 200 /drive/v3/files, resolve email via /about, create & persist folder ID
            val verifiedOutcome = driveManager.completeAndVerifyAuthorization("live-access-tok", null)
            assertTrue(verifiedOutcome is DriveOperationOutcome.Success)
            val updatedPrefs = prefsRepo.preferences.first()
            assertEquals(DriveAuthState.AUTHORIZED, updatedPrefs.driveAuthState)
            assertEquals("partner@monitum.legal", updatedPrefs.driveAccountEmail)
            assertEquals("drv-folder-99", updatedPrefs.driveBackupFolderId)
            assertEquals("partner@monitum.legal", cachedToken?.first)
            assertEquals(200, diagStore.snapshot.value.lastDriveHttpStatus)

            // Step 3-4: Upload encrypted test backup & verify returned Drive file ID
            val uploadOutcome = driveManager.performBackup(allowResolutionUi = false)
            assertTrue(uploadOutcome is DriveOperationOutcome.Success)
            assertEquals(1, driveManager.remoteFiles.value.size)
            val remoteFile = driveManager.remoteFiles.value.first()
            assertEquals("drv-file-1", remoteFile.id)

            // Step 5-7: Download, decrypt, validate & restore into a brand-new clean Room database
            val cleanDb = Room.inMemoryDatabaseBuilder(context, MonitumDatabase::class.java).build()
            val cleanPrefsFile = File(context.cacheDir, "clean_restore_${System.nanoTime()}.preferences_pb")
            try {
                val cleanPrefsRepo = UserPreferencesRepository(
                    PreferenceDataStoreFactory.create(
                        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
                        produceFile = { cleanPrefsFile }
                    )
                )
                cleanPrefsRepo.setSelectedDriveAccount("partner@monitum.legal")
                val cleanRepo = MonitumRepository(cleanDb)
                val cleanBackupMgr = BackupManager(cleanDb, snapshotDir = context.cacheDir, preferencesRepository = cleanPrefsRepo)
                val cleanDriveMgr = GoogleDriveBackupManager(
                    backupManager = cleanBackupMgr,
                    preferencesRepository = cleanPrefsRepo,
                    tokenProvider = tokenProvider,
                    remoteStorage = httpClient,
                    passwordProvider = { password },
                    ensureInboxHook = { cleanRepo.ensureSystemInboxExists() },
                    clock = { clock },
                    kdfIterations = 10_000
                )

                val summary = cleanDriveMgr.restoreBackup(remoteFile, password, ImportMode.REPLACE_ALL, false).getOrThrow()
                assertEquals(1, summary.importedGroups)
                assertEquals(1, summary.importedLists)
                assertEquals(1, summary.importedTasks)
                assertEquals(1, summary.importedSubtasks)
                assertEquals("高某股权转让纠纷", cleanRepo.getListById(l.id)?.title)
                assertEquals("核对执行标的金额", cleanRepo.getTaskById(t.id)?.title)
                assertTrue(requestLog.any { it.startsWith("GET /drive/v3/files?pageSize=1") })
            } finally {
                cleanDb.close()
                cleanPrefsFile.delete()
                diagStore.clear()
            }
        } finally {
            running.set(false)
            serverSocket.close()
        }
    }
}
