package com.monitum.app.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.monitum.app.data.local.dao.BackupSyncDao
import com.monitum.app.data.local.dao.CaseListDao
import com.monitum.app.data.local.dao.GroupDao
import com.monitum.app.data.local.dao.ScheduledReminderDao
import com.monitum.app.data.local.dao.SubtaskDao
import com.monitum.app.data.local.dao.TaskDao
import com.monitum.app.data.local.dao.WorkflowTemplateDao
import com.monitum.app.data.local.entity.BackupOutboxEntity
import com.monitum.app.data.local.entity.BackupSyncStateEntity
import com.monitum.app.data.local.entity.CaseListEntity
import com.monitum.app.data.local.entity.GroupEntity
import com.monitum.app.data.local.entity.ScheduledReminderEntity
import com.monitum.app.data.local.entity.SubtaskEntity
import com.monitum.app.data.local.entity.TaskEntity
import com.monitum.app.data.local.entity.WorkflowTemplateEntity
import com.monitum.app.data.local.entity.WorkflowTemplateSubtaskEntity
import com.monitum.app.data.local.entity.WorkflowTemplateTaskEntity
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [
        GroupEntity::class,
        CaseListEntity::class,
        TaskEntity::class,
        SubtaskEntity::class,
        ScheduledReminderEntity::class,
        BackupSyncStateEntity::class,
        BackupOutboxEntity::class,
        WorkflowTemplateEntity::class,
        WorkflowTemplateTaskEntity::class,
        WorkflowTemplateSubtaskEntity::class
    ],
    version = 6,
    exportSchema = true
)
abstract class MonitumDatabase : RoomDatabase() {
    abstract fun groupDao(): GroupDao
    abstract fun caseListDao(): CaseListDao
    abstract fun taskDao(): TaskDao
    abstract fun subtaskDao(): SubtaskDao
    abstract fun scheduledReminderDao(): ScheduledReminderDao
    abstract fun backupSyncDao(): BackupSyncDao
    abstract fun workflowTemplateDao(): WorkflowTemplateDao

    companion object {
        const val DATABASE_NAME = "monitum.db"

        fun create(
            context: Context,
            openHelperFactory: SupportSQLiteOpenHelper.Factory? = null,
            dbName: String = DATABASE_NAME
        ): MonitumDatabase {
            val builder = Room.databaseBuilder(
                context.applicationContext,
                MonitumDatabase::class.java,
                dbName
            ).addMigrations(
                MonitumMigrations.MIGRATION_1_2,
                MonitumMigrations.MIGRATION_2_3,
                MonitumMigrations.MIGRATION_3_4,
                MonitumMigrations.MIGRATION_4_5,
                MonitumMigrations.MIGRATION_5_6
            )

            if (openHelperFactory != null) {
                builder.openHelperFactory(openHelperFactory)
            }
            return builder.build()
        }

        fun createEncrypted(
            context: Context,
            keyManager: DatabaseKeyManager = DatabaseKeyManager(context),
            dbName: String = DATABASE_NAME
        ): MonitumDatabase {
            System.loadLibrary("sqlcipher")
            val passphrase = keyManager.getOrCreatePassphraseHexBytes()
            DatabaseEncryptionMigrator.migratePlaintextIfNeeded(context, dbName, passphrase)
            val factory = SupportOpenHelperFactory(passphrase)
            return create(context, openHelperFactory = factory, dbName = dbName)
        }
    }
}
