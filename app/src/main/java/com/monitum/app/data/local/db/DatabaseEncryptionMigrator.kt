package com.monitum.app.data.local.db

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.monitum.app.util.MonitumLogger
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File
import java.io.FileOutputStream

object DatabaseEncryptionMigrator {
    private val SQLITE_PLAINTEXT_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    @VisibleForTesting
    internal var afterBackupBeforePromoteForTesting: (() -> Unit)? = null

    fun isPlaintextSqliteFile(file: File): Boolean {
        if (!file.exists() || file.length() < SQLITE_PLAINTEXT_HEADER.size) return false
        val header = ByteArray(SQLITE_PLAINTEXT_HEADER.size)
        file.inputStream().use { input ->
            val read = input.read(header)
            if (read < SQLITE_PLAINTEXT_HEADER.size) return false
        }
        return header.contentEquals(SQLITE_PLAINTEXT_HEADER)
    }

    fun migratePlaintextIfNeeded(
        context: Context,
        dbName: String,
        passphraseBytes: ByteArray
    ) {
        val dbFile = context.getDatabasePath(dbName)
        val parentDir = dbFile.parentFile
        val markerFile = File(parentDir, "$dbName.migrating")
        val tempEncryptedFile = File(parentDir, "$dbName.enc.tmp")
        val plainBackupFile = File(parentDir, "$dbName.plain.bak")

        // Recover cleanly if a previous migration process crashed mid-promotion.
        if (!dbFile.exists() && markerFile.exists()) {
            if (tempEncryptedFile.exists() && tempEncryptedFile.length() > 0L && !isPlaintextSqliteFile(tempEncryptedFile)) {
                promoteEncryptedFile(tempEncryptedFile, dbFile)
                cleanupMigrationArtifacts(plainBackupFile, tempEncryptedFile, markerFile)
                MonitumLogger.w("db_migration_recovered_encrypted", "db=$dbName")
                return
            } else if (plainBackupFile.exists() && plainBackupFile.length() > 0L) {
                check(plainBackupFile.renameTo(dbFile)) { "Failed to restore plaintext backup during recovery" }
            }
        }

        if (!isPlaintextSqliteFile(dbFile)) {
            if (dbFile.exists()) {
                cleanupMigrationArtifacts(plainBackupFile, tempEncryptedFile, markerFile)
            }
            return
        }

        System.loadLibrary("sqlcipher")
        markerFile.parentFile?.mkdirs()
        markerFile.writeText("migrating")
        if (tempEncryptedFile.exists()) {
            tempEncryptedFile.delete()
        }

        val passphraseStr = String(passphraseBytes, Charsets.UTF_8)
        // Initialize an empty encrypted target file first so SQLite opens an existing file on ATTACH
        SQLiteDatabase.openOrCreateDatabase(
            tempEncryptedFile,
            passphraseStr,
            null,
            null,
            null
        ).close()

        val plainDb = SQLiteDatabase.openDatabase(
            dbFile.absolutePath,
            "",
            null,
            SQLiteDatabase.OPEN_READWRITE,
            null
        )
        try {
            plainDb.execSQL("PRAGMA temp_store = MEMORY;")
            plainDb.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            val escapedPath = tempEncryptedFile.absolutePath.replace("'", "''")
            val escapedPass = passphraseStr.replace("'", "''")
            plainDb.execSQL("ATTACH DATABASE '$escapedPath' AS encrypted KEY '$escapedPass';")
            plainDb.rawQuery("SELECT sqlcipher_export('encrypted')", null).use { it.moveToFirst() }
            plainDb.execSQL("DETACH DATABASE encrypted;")
        } finally {
            plainDb.close()
        }

        check(tempEncryptedFile.exists() && tempEncryptedFile.length() > 0L && !isPlaintextSqliteFile(tempEncryptedFile)) {
            "SQLCipher export did not produce valid encrypted file"
        }
        FileOutputStream(tempEncryptedFile, true).use { it.fd.sync() }

        File(dbFile.absolutePath + "-wal").delete()
        File(dbFile.absolutePath + "-shm").delete()
        File(dbFile.absolutePath + "-journal").delete()

        if (plainBackupFile.exists()) {
            plainBackupFile.delete()
        }
        check(dbFile.renameTo(plainBackupFile)) { "Failed to stage plaintext database backup before promotion" }
        afterBackupBeforePromoteForTesting?.invoke()

        promoteEncryptedFile(tempEncryptedFile, dbFile)
        check(dbFile.exists() && dbFile.length() > 0L && !isPlaintextSqliteFile(dbFile)) {
            "Promoted encrypted database verification failed"
        }
        cleanupMigrationArtifacts(plainBackupFile, tempEncryptedFile, markerFile)
        MonitumLogger.d("db_migrated_to_sqlcipher", "db=$dbName")
    }

    private fun promoteEncryptedFile(sourceEncrypted: File, targetDb: File) {
        if (!sourceEncrypted.renameTo(targetDb)) {
            sourceEncrypted.copyTo(targetDb, overwrite = true)
            FileOutputStream(targetDb, true).use { it.fd.sync() }
            sourceEncrypted.delete()
        }
    }

    private fun cleanupMigrationArtifacts(vararg files: File) {
        files.forEach { file ->
            if (file.exists()) {
                file.delete()
            }
        }
    }
}
