package com.monitum.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.monitum.app.data.backup.BackupManager
import com.monitum.app.data.backup.BackupPasswordStore
import com.monitum.app.data.backup.BackupValidationResult
import com.monitum.app.data.backup.ImportMode
import com.monitum.app.data.local.db.DatabaseEncryptionMigrator
import com.monitum.app.data.local.db.DatabaseKeyManager
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.repository.MonitumRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class BackupAndEncryptionTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val encDbName = "monitum-m6-enc.db"
    private val encPrefs = "m6_test_keystore_prefs"
    private val encAlias = "monitum_m6_test_key"

    @After
    fun cleanup() {
        context.deleteDatabase(encDbName)
        context.getSharedPreferences(encPrefs, Context.MODE_PRIVATE).edit().clear().apply()
    }

    @Test
    fun sqlCipherEncryption_andPlaintextMigration_workEndToEnd() = runBlocking {
        // 1. Start with a plaintext Room DB (simulating pre-M6 data)
        context.deleteDatabase(encDbName)
        var plainDb = Room.databaseBuilder(context, MonitumDatabase::class.java, encDbName).build()
        val plainRepo = MonitumRepository(plainDb)
        val g = plainRepo.createGroup("加密测试分组")
        val l = plainRepo.createList(g.id, "保密案件")
        plainRepo.createTask(l.id, "机密任务")
        plainDb.close()

        val dbFile = context.getDatabasePath(encDbName)
        assertTrue(DatabaseEncryptionMigrator.isPlaintextSqliteFile(dbFile))

        // 2. Open via encrypted factory (should migrate plaintext -> SQLCipher automatically)
        val keyManager = DatabaseKeyManager(context, keyAlias = encAlias, prefsName = encPrefs)
        var encDb = MonitumDatabase.createEncrypted(context, keyManager = keyManager, dbName = encDbName)
        val encRepo = MonitumRepository(encDb)
        assertEquals(1, encRepo.observeGroupsWithStats().first().size)
        assertEquals("保密案件", encRepo.observeListsByGroup(g.id).first().first().list.title)
        encDb.close()

        // 3. Verify raw database bytes on disk are NOT plaintext SQLite format 3
        assertFalse(DatabaseEncryptionMigrator.isPlaintextSqliteFile(dbFile))

        // 4. Reopen encrypted DB with Keystore key and verify data survives
        encDb = MonitumDatabase.createEncrypted(context, keyManager = keyManager, dbName = encDbName)
        val reopenedRepo = MonitumRepository(encDb)
        assertEquals(1, reopenedRepo.observeTasksInList(l.id).first().size)
        encDb.close()
    }

    @Test
    fun backupExportValidation_tamperRejection_orphanRejection_mergeAndReplace() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, MonitumDatabase::class.java).build()
        val repo = MonitumRepository(db)
        val backupManager = BackupManager(db, snapshotDir = context.cacheDir)

        val g1 = repo.createGroup("阶段1")
        val l1 = repo.createList(g1.id, "案件1")
        val t1 = repo.createTask(l1.id, "任务1")
        repo.createSubtask(t1.id, "步骤1")

        val exportedJson = backupManager.exportBackupJson()
        val valid = backupManager.parseAndValidateBackup(exportedJson)
        assertTrue(valid is BackupValidationResult.Valid)

        // Tamper detection (SHA-256 check)
        val tamperedJson = exportedJson.replace("步骤1", "被篡改步骤")
        val tampered = backupManager.parseAndValidateBackup(tamperedJson)
        assertTrue(tampered is BackupValidationResult.Invalid)

        // Orphan FK rejection
        val orphanJson = exportedJson.replace(t1.id, "non-existent-task-id")
        val orphanResult = backupManager.parseAndValidateBackup(orphanJson)
        assertTrue(orphanResult is BackupValidationResult.Invalid)

        // Create a local extra group, then test MERGE keeps existing + adds missing
        val gLocal = repo.createGroup("本地新增阶段")
        val db2 = Room.inMemoryDatabaseBuilder(context, MonitumDatabase::class.java).build()
        val repo2 = MonitumRepository(db2)
        val gOther = repo2.createGroup("外部阶段")
        repo2.createList(gOther.id, "外部案件")
        val otherExport = BackupManager(db2).exportBackupJson()
        db2.close()

        val otherValid = (backupManager.parseAndValidateBackup(otherExport) as BackupValidationResult.Valid).preview
        val mergeSummary = backupManager.importBackup(otherValid.document, ImportMode.MERGE_KEEP_EXISTING)
        assertEquals(1, mergeSummary.importedGroups)
        assertEquals(3, repo.observeGroupsWithStats().first().size)

        // Test REPLACE_ALL replaces everything atomically and saves safety snapshot
        val origValid = (valid as BackupValidationResult.Valid).preview
        val replaceSummary = backupManager.importBackup(origValid.document, ImportMode.REPLACE_ALL)
        assertEquals(1, replaceSummary.importedGroups)
        assertEquals(listOf("阶段1"), repo.observeGroupsWithStats().first().map { it.group.name })
        assertTrue(File(context.cacheDir, "monitum_pre_restore_snapshot.json").exists())
        db.close()
    }

    @Test
    fun sqlCipherMigration_recoversCleanlyAfterInterruptedPromotion() = runBlocking {
        val recoveryDbName = "monitum-recovery-test.db"
        val recoveryPrefs = "recovery_test_keystore_prefs"
        val recoveryAlias = "monitum_recovery_test_key"
        val dbFile = context.getDatabasePath(recoveryDbName)
        val parentDir = dbFile.parentFile
        val markerFile = File(parentDir, "$recoveryDbName.migrating")
        val tempEncFile = File(parentDir, "$recoveryDbName.enc.tmp")
        val plainBakFile = File(parentDir, "$recoveryDbName.plain.bak")

        try {
            context.deleteDatabase(recoveryDbName)
            markerFile.delete()
            tempEncFile.delete()
            plainBakFile.delete()

            val plainDb = Room.databaseBuilder(context, MonitumDatabase::class.java, recoveryDbName).build()
            val plainRepo = MonitumRepository(plainDb)
            val g = plainRepo.createGroup("恢复测试分组")
            val l = plainRepo.createList(g.id, "恢复测试案件")
            plainRepo.createTask(l.id, "关键任务")
            plainDb.close()
            assertTrue(DatabaseEncryptionMigrator.isPlaintextSqliteFile(dbFile))

            val keyManager = DatabaseKeyManager(context, keyAlias = recoveryAlias, prefsName = recoveryPrefs)
            DatabaseEncryptionMigrator.afterBackupBeforePromoteForTesting = {
                throw IllegalStateException("simulated crash before promote")
            }

            val crash = runCatching {
                MonitumDatabase.createEncrypted(context, keyManager = keyManager, dbName = recoveryDbName)
            }.exceptionOrNull()
            assertTrue(crash is IllegalStateException)
            DatabaseEncryptionMigrator.afterBackupBeforePromoteForTesting = null

            assertTrue(markerFile.exists())
            assertTrue(plainBakFile.exists())
            assertFalse(dbFile.exists())

            val recoveredDb = MonitumDatabase.createEncrypted(context, keyManager = keyManager, dbName = recoveryDbName)
            val recoveredRepo = MonitumRepository(recoveredDb)
            assertEquals("恢复测试案件", recoveredRepo.observeListsByGroup(g.id).first().first().list.title)
            assertEquals(1, recoveredRepo.observeTasksInList(l.id).first().size)
            recoveredDb.close()

            assertFalse(markerFile.exists())
            assertFalse(plainBakFile.exists())
            assertFalse(tempEncFile.exists())
            assertTrue(dbFile.exists())
            assertFalse(DatabaseEncryptionMigrator.isPlaintextSqliteFile(dbFile))
        } finally {
            DatabaseEncryptionMigrator.afterBackupBeforePromoteForTesting = null
            context.deleteDatabase(recoveryDbName)
            markerFile.delete()
            tempEncFile.delete()
            plainBakFile.delete()
            context.getSharedPreferences(recoveryPrefs, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test
    fun backupPasswordStore_charArrayRoundTrip_andDatabaseKeyManager_persistsSync() {
        val pwdPrefs = "pwd_store_roundtrip_test_prefs"
        val pwdAlias = "monitum_pwd_store_test_key"
        val keyPrefs = "db_key_sync_test_prefs"
        val keyAlias = "monitum_db_key_sync_test"

        try {
            val passwordStore = BackupPasswordStore(context, keyAlias = pwdAlias, prefsName = pwdPrefs)
            val secret = "P@ss!中文密钥2026".toCharArray()
            passwordStore.savePassword(secret.copyOf())
            assertTrue(passwordStore.hasCachedPassword())

            val reloadedStore = BackupPasswordStore(context, keyAlias = pwdAlias, prefsName = pwdPrefs)
            val restored = reloadedStore.getCachedPassword()
            assertArrayEquals(secret, restored)

            reloadedStore.clearPassword()
            assertFalse(reloadedStore.hasCachedPassword())
            assertNull(reloadedStore.getCachedPassword())

            val km1 = DatabaseKeyManager(context, keyAlias = keyAlias, prefsName = keyPrefs)
            val bytes1 = km1.getOrCreatePassphraseHexBytes()
            val km2 = DatabaseKeyManager(context, keyAlias = keyAlias, prefsName = keyPrefs)
            val bytes2 = km2.getOrCreatePassphraseHexBytes()
            assertArrayEquals(bytes1, bytes2)
        } finally {
            context.getSharedPreferences(pwdPrefs, Context.MODE_PRIVATE).edit().clear().commit()
            context.getSharedPreferences(keyPrefs, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }
}
