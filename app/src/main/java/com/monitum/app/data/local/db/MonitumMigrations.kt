package com.monitum.app.data.local.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.monitum.app.reminder.CustomRecurrenceUnit
import com.monitum.app.reminder.RecurrenceCalculator
import com.monitum.app.reminder.RecurrenceEndType
import com.monitum.app.reminder.RecurrenceRule
import com.monitum.app.reminder.RecurrenceType
import com.monitum.app.util.DateTimeUtils
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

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

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `groups` ADD COLUMN `is_system` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `case_lists` ADD COLUMN `is_system` INTEGER NOT NULL DEFAULT 0")

            listOf("tasks", "subtasks").forEach { table ->
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `recurrence_type` TEXT NOT NULL DEFAULT 'NONE'")
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `recurrence_interval` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `recurrence_unit` TEXT NOT NULL DEFAULT 'DAYS'")
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `recurrence_weekdays` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `recurrence_end_type` TEXT NOT NULL DEFAULT 'NEVER'")
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `recurrence_end_date` TEXT")
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `recurrence_max_occurrences` INTEGER")
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `recurrence_occurrence_count` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `recurrence_timezone` TEXT")
            }
        }
    }

    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `backup_sync_state` (
                    `id` INTEGER NOT NULL,
                    `current_revision` INTEGER NOT NULL,
                    `last_backed_up_revision` INTEGER NOT NULL,
                    `last_modified_at` INTEGER,
                    `last_successful_backup_at` INTEGER,
                    `pending_backup` INTEGER NOT NULL,
                    `sync_state` TEXT NOT NULL,
                    `last_error` TEXT,
                    `latest_remote_file_id` TEXT,
                    `latest_remote_file_name` TEXT,
                    `latest_backup_size_bytes` INTEGER,
                    `consecutive_failures` INTEGER NOT NULL,
                    `last_failure_notified_at` INTEGER,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `backup_outbox` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `revision` INTEGER NOT NULL,
                    `reason` TEXT NOT NULL,
                    `created_at` INTEGER NOT NULL,
                    `status` TEXT NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_backup_outbox_status_revision` ON `backup_outbox` (`status`, `revision`)"
            )
            db.execSQL(
                """
                INSERT OR IGNORE INTO `backup_sync_state` (
                    `id`, `current_revision`, `last_backed_up_revision`,
                    `pending_backup`, `sync_state`, `consecutive_failures`
                ) VALUES (1, 0, 0, 0, 'NOT_CONFIGURED', 0)
                """.trimIndent()
            )
        }
    }

    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `case_lists` ADD COLUMN `source_template_id` TEXT")
            db.execSQL("ALTER TABLE `case_lists` ADD COLUMN `source_template_version` INTEGER")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `workflow_templates` (
                    `id` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `description` TEXT NOT NULL,
                    `version` INTEGER NOT NULL,
                    `usage_count` INTEGER NOT NULL,
                    `is_archived` INTEGER NOT NULL,
                    `archived_at` INTEGER,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workflow_templates_is_archived` ON `workflow_templates` (`is_archived`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workflow_templates_updated_at` ON `workflow_templates` (`updated_at`)"
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `workflow_template_tasks` (
                    `id` TEXT NOT NULL,
                    `template_id` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `description` TEXT NOT NULL,
                    `instructions` TEXT NOT NULL,
                    `priority` INTEGER NOT NULL,
                    `default_due_date_offset_days` INTEGER,
                    `sort_order` INTEGER NOT NULL,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`template_id`) REFERENCES `workflow_templates`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workflow_template_tasks_template_id` ON `workflow_template_tasks` (`template_id`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workflow_template_tasks_template_sort` ON `workflow_template_tasks` (`template_id`, `sort_order`)"
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `workflow_template_subtasks` (
                    `id` TEXT NOT NULL,
                    `template_task_id` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `description` TEXT NOT NULL,
                    `sort_order` INTEGER NOT NULL,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`template_task_id`) REFERENCES `workflow_template_tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workflow_template_subtasks_task_id` ON `workflow_template_subtasks` (`template_task_id`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_workflow_template_subtasks_task_sort` ON `workflow_template_subtasks` (`template_task_id`, `sort_order`)"
            )
        }
    }

    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            listOf("tasks", "subtasks").forEach { table ->
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `recurrence_series_id` TEXT")
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `recurrence_occurrence_index` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `recurrence_anchor_at` INTEGER")
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `occurrence_scheduled_at` INTEGER")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_${table}_recurrence_series_occurrence` ON `$table` (`recurrence_series_id`, `recurrence_occurrence_index`)"
                )
            }

            migrateRecurringRows(db, "tasks", "TASK")
            migrateRecurringRows(db, "subtasks", "SUBTASK")
        }

        private fun migrateRecurringRows(
            db: SupportSQLiteDatabase,
            table: String,
            entityType: String
        ) {
            val cursor = db.query(
                """
                SELECT id, due_date, reminder_at, recurrence_type, recurrence_interval,
                       recurrence_unit, recurrence_weekdays, recurrence_end_type,
                       recurrence_end_date, recurrence_max_occurrences,
                       recurrence_occurrence_count, recurrence_timezone,
                       (SELECT scheduled_at FROM scheduled_reminders
                        WHERE entity_type = '$entityType' AND entity_id = $table.id
                          AND trigger_type = 'RECURRING_REMINDER' AND is_active = 1 LIMIT 1)
                FROM $table
                WHERE recurrence_type != 'NONE'
                """.trimIndent()
            )
            cursor.use { rows ->
                while (rows.moveToNext()) {
                    val id = rows.getString(0)
                    val dueDate = rows.getString(1)
                    val reminderAt = if (rows.isNull(2)) null else rows.getLong(2)
                    val recurrenceType = runCatching { RecurrenceType.valueOf(rows.getString(3)) }
                        .getOrDefault(RecurrenceType.NONE)
                    val rule = RecurrenceRule(
                        type = recurrenceType,
                        interval = rows.getInt(4).coerceAtLeast(1),
                        unit = runCatching { CustomRecurrenceUnit.valueOf(rows.getString(5)) }
                            .getOrDefault(CustomRecurrenceUnit.DAYS),
                        selectedWeekdays = RecurrenceRule.parseWeekdays(rows.getString(6)),
                        endType = runCatching { RecurrenceEndType.valueOf(rows.getString(7)) }
                            .getOrDefault(RecurrenceEndType.NEVER),
                        endDate = if (rows.isNull(8)) null else rows.getString(8),
                        maxOccurrences = if (rows.isNull(9)) null else rows.getInt(9),
                        timezoneId = if (rows.isNull(11)) null else rows.getString(11)
                    )
                    val occurrenceIndex = rows.getInt(10).coerceAtLeast(0)
                    val activeSchedule = if (rows.isNull(12)) null else rows.getLong(12)
                    val zone = rule.timezoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
                        ?: ZoneId.systemDefault()
                    val dueLocalDate = DateTimeUtils.parseIsoDate(dueDate)
                    val scheduleTime = activeSchedule?.let {
                        Instant.ofEpochMilli(it).atZone(zone).toLocalTime()
                    } ?: reminderAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
                        ?: LocalTime.of(9, 0)
                    val anchorAt = reminderAt ?: dueLocalDate?.atTime(scheduleTime)?.atZone(zone)
                        ?.toInstant()?.toEpochMilli()
                    val scheduledAt = activeSchedule ?: anchorAt?.let {
                        RecurrenceCalculator.computeOccurrenceAtIndex(rule, it, occurrenceIndex, zone)
                    }
                    val shiftedDueDate = if (dueLocalDate != null && anchorAt != null && scheduledAt != null) {
                        val anchorDate = Instant.ofEpochMilli(anchorAt).atZone(zone).toLocalDate()
                        val occurrenceDate = Instant.ofEpochMilli(scheduledAt).atZone(zone).toLocalDate()
                        dueLocalDate.plusDays(ChronoUnit.DAYS.between(anchorDate, occurrenceDate)).toString()
                    } else {
                        dueDate
                    }
                    val migratedReminderAt = if (reminderAt != null) activeSchedule ?: reminderAt else null
                    db.execSQL(
                        "UPDATE $table SET due_date = ?, reminder_at = ?, recurrence_series_id = ?, " +
                            "recurrence_occurrence_index = ?, recurrence_anchor_at = ?, occurrence_scheduled_at = ? WHERE id = ?",
                        arrayOf<Any?>(shiftedDueDate, migratedReminderAt, id, occurrenceIndex, anchorAt, scheduledAt, id)
                    )
                }
            }
        }
    }
}
