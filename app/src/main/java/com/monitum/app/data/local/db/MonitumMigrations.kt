package com.monitum.app.data.local.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object MonitumMigrations {
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `scheduled_reminders` (
                    `id` TEXT NOT NULL,
                    `entity_type` TEXT NOT NULL,
                    `entity_id` TEXT NOT NULL,
                    `trigger_type` TEXT NOT NULL,
                    `request_code` INTEGER NOT NULL,
                    `scheduled_at` INTEGER NOT NULL,
                    `last_fired_at` INTEGER,
                    `is_active` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_scheduled_reminders_entity` ON `scheduled_reminders` (`entity_type`, `entity_id`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_scheduled_reminders_active` ON `scheduled_reminders` (`is_active`, `scheduled_at`)"
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_scheduled_reminders_request_code` ON `scheduled_reminders` (`request_code`)"
            )
        }
    }
}
