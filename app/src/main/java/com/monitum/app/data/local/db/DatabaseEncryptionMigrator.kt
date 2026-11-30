package com.monitum.app.data.local.db

import android.content.Context
import com.monitum.app.util.MonitumLogger
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File

object DatabaseEncryptionMigrator {
    private val SQLITE_PLAINTEXT_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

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
        if (!isPlaintextSqliteFile(dbFile)) return

        System.loadLibrary("sqlcipher")
        val tempEncryptedFile = File(dbFile.parentFile, "$dbName.enc.tmp")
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

        check(tempEncryptedFile.exists() && tempEncryptedFile.length() > 0L) {
            "SQLCipher export did not produce encrypted file"
        }

        File(dbFile.absolutePath + "-wal").delete()
        File(dbFile.absolutePath + "-shm").delete()
        File(dbFile.absolutePath + "-journal").delete()

        if (dbFile.exists()) {
            check(dbFile.delete()) { "Failed to remove plaintext database file" }
        }
        if (!tempEncryptedFile.renameTo(dbFile)) {
            tempEncryptedFile.copyTo(dbFile, overwrite = true)
            tempEncryptedFile.delete()
        }
        MonitumLogger.d("db_migrated_to_sqlcipher", "db=$dbName")
    }
}
