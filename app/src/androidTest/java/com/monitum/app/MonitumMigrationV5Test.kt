package com.monitum.app

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.local.db.MonitumMigrations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class MonitumMigrationV5Test {

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        MonitumDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migrate4To5_preservesExistingData_andCreatesWorkflowTemplateTables() {
        migrationHelper.createDatabase("migration-v4-to-v5.db", 4).apply {
            execSQL(
                "INSERT INTO groups (id, name, color_hex, icon_key, sort_order, is_expanded, is_system, created_at, updated_at) " +
                    "VALUES ('g1', '待开庭', 1981023, 'gavel', 0, 1, 0, 1000, 1000)"
            )
            execSQL(
                "INSERT INTO case_lists (id, group_id, title, description, notes, color_hex, icon_key, is_archived, archived_at, sort_order, is_system, created_at, updated_at, deleted_at) " +
                    "VALUES ('l1', 'g1', '张某诉李某案', '合同纠纷', '笔记保留', NULL, 'briefcase', 0, NULL, 0, 0, 1000, 1000, NULL)"
            )
            execSQL(
                "INSERT INTO tasks (id, list_id, title, description, due_date, reminder_at, snoozed_until, priority, is_completed, completed_at, my_day_date, sort_order, recurrence_type, recurrence_interval, recurrence_unit, recurrence_weekdays, recurrence_end_type, recurrence_end_date, recurrence_max_occurrences, recurrence_occurrence_count, recurrence_timezone, created_at, updated_at, deleted_at) " +
                    "VALUES ('t1', 'l1', '提交答辩状', '', '2026-12-10', 1796000000000, NULL, 2, 0, NULL, NULL, 0, 'NONE', 1, 'DAYS', '', 'NEVER', NULL, NULL, 0, NULL, 1000, 1000, NULL)"
            )
            execSQL(
                "INSERT INTO subtasks (id, task_id, title, is_completed, completed_at, due_date, reminder_at, snoozed_until, sort_order, recurrence_type, recurrence_interval, recurrence_unit, recurrence_weekdays, recurrence_end_type, recurrence_end_date, recurrence_max_occurrences, recurrence_occurrence_count, recurrence_timezone, created_at, updated_at, deleted_at) " +
                    "VALUES ('s1', 't1', '整理附件清单', 0, NULL, NULL, NULL, NULL, 0, 'NONE', 1, 'DAYS', '', 'NEVER', NULL, NULL, 0, NULL, 1000, 1000, NULL)"
            )
            execSQL(
                "INSERT OR REPLACE INTO backup_sync_state (id, current_revision, last_backed_up_revision, pending_backup, sync_state, latest_remote_file_id, consecutive_failures) " +
                    "VALUES (1, 5, 5, 0, 'SYNCHRONIZED', 'remote-file-1', 0)"
            )
            close()
        }

        val migrated = migrationHelper.runMigrationsAndValidate(
            "migration-v4-to-v5.db",
            5,
            true,
            MonitumMigrations.MIGRATION_4_5
        )

        migrated.query("SELECT title, source_template_id, source_template_version FROM case_lists WHERE id = 'l1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("张某诉李某案", c.getString(0))
            assertTrue(c.isNull(1))
            assertTrue(c.isNull(2))
        }
        migrated.query("SELECT current_revision, latest_remote_file_id FROM backup_sync_state WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(5L, c.getLong(0))
            assertEquals("remote-file-1", c.getString(1))
        }

        // Verify workflow_templates, workflow_template_tasks, workflow_template_subtasks accept inserts & FK cascade
        migrated.execSQL(
            "INSERT INTO workflow_templates (id, name, description, version, usage_count, is_archived, archived_at, created_at, updated_at) " +
                "VALUES ('tpl1', '测试模板', '说明', 1, 0, 0, NULL, 2000, 2000)"
        )
        migrated.execSQL(
            "INSERT INTO workflow_template_tasks (id, template_id, title, description, instructions, priority, default_due_date_offset_days, sort_order, created_at, updated_at) " +
                "VALUES ('tt1', 'tpl1', '步骤一', '', '', 1, NULL, 0, 2000, 2000)"
        )
        migrated.execSQL(
            "INSERT INTO workflow_template_subtasks (id, template_task_id, title, description, sort_order, created_at, updated_at) " +
                "VALUES ('ts1', 'tt1', '子项一', '', 0, 2000, 2000)"
        )

        migrated.query("SELECT COUNT(*) FROM workflow_template_subtasks").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1, c.getInt(0))
        }
    }

    @Test
    fun migrate1Through6_runsFullChainCleanly() {
        migrationHelper.createDatabase("migration-v1-to-v6.db", 1).apply {
            execSQL(
                "INSERT INTO groups (id, name, color_hex, icon_key, sort_order, is_expanded, created_at, updated_at) " +
                    "VALUES ('g1', '待排期', 1981023, 'gavel', 0, 1, 1000, 1000)"
            )
            execSQL(
                "INSERT INTO case_lists (id, group_id, title, description, notes, color_hex, icon_key, is_archived, archived_at, sort_order, created_at, updated_at, deleted_at) " +
                    "VALUES ('l1', 'g1', '王某案', '', '', NULL, 'briefcase', 0, NULL, 0, 1000, 1000, NULL)"
            )
            execSQL(
                "INSERT INTO tasks (id, list_id, title, description, due_date, reminder_at, snoozed_until, priority, is_completed, completed_at, my_day_date, sort_order, created_at, updated_at, deleted_at) " +
                    "VALUES ('t1', 'l1', '立案登记', '', NULL, NULL, NULL, 1, 0, NULL, NULL, 0, 1000, 1000, NULL)"
            )
            close()
        }

        val migrated = migrationHelper.runMigrationsAndValidate(
            "migration-v1-to-v6.db",
            6,
            true,
            MonitumMigrations.MIGRATION_1_2,
            MonitumMigrations.MIGRATION_2_3,
            MonitumMigrations.MIGRATION_3_4,
            MonitumMigrations.MIGRATION_4_5,
            MonitumMigrations.MIGRATION_5_6
        )
        migrated.query("SELECT title FROM tasks WHERE id = 't1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("立案登记", c.getString(0))
        }
        migrated.query("SELECT COUNT(*) FROM workflow_templates").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(0, c.getInt(0))
        }
    }

    @Test
    fun migrate5To6_preservesCurrentRecurringOccurrenceAndQueuedSchedule() {
        val originalAnchor = 1_796_000_000_000L
        val activeSchedule = 1_796_604_000_000L
        val timezone = ZoneId.of("Asia/Shanghai")
        val monthlyAnchor = LocalDateTime.of(2026, 1, 31, 9, 0).atZone(timezone).toInstant().toEpochMilli()
        val monthlyCurrent = LocalDateTime.of(2026, 2, 28, 9, 0).atZone(timezone).toInstant().toEpochMilli()
        migrationHelper.createDatabase("migration-v5-to-v6.db", 5).apply {
            execSQL(
                "INSERT INTO groups (id, name, color_hex, icon_key, sort_order, is_expanded, is_system, created_at, updated_at) " +
                    "VALUES ('g1', '待执行', 1981023, 'folder', 0, 1, 0, 1000, 1000)"
            )
            execSQL(
                "INSERT INTO case_lists (id, group_id, title, description, notes, color_hex, icon_key, is_archived, archived_at, sort_order, is_system, source_template_id, source_template_version, created_at, updated_at, deleted_at) " +
                    "VALUES ('l1', 'g1', '每周跟进', '', '', NULL, 'briefcase', 0, NULL, 0, 0, NULL, NULL, 1000, 1000, NULL)"
            )
            execSQL(
                "INSERT INTO tasks (id, list_id, title, description, due_date, reminder_at, snoozed_until, priority, is_completed, completed_at, my_day_date, sort_order, recurrence_type, recurrence_interval, recurrence_unit, recurrence_weekdays, recurrence_end_type, recurrence_end_date, recurrence_max_occurrences, recurrence_occurrence_count, recurrence_timezone, created_at, updated_at, deleted_at) " +
                    "VALUES ('t1', 'l1', '每周六检查进度', '', '2026-12-05', $originalAnchor, NULL, 1, 0, NULL, NULL, 0, 'WEEKLY', 1, 'DAYS', '6', 'AFTER_COUNT', NULL, 3, 1, 'Asia/Shanghai', 1000, 1000, NULL)"
            )
            execSQL(
                "INSERT INTO tasks (id, list_id, title, description, due_date, reminder_at, snoozed_until, priority, is_completed, completed_at, my_day_date, sort_order, recurrence_type, recurrence_interval, recurrence_unit, recurrence_weekdays, recurrence_end_type, recurrence_end_date, recurrence_max_occurrences, recurrence_occurrence_count, recurrence_timezone, created_at, updated_at, deleted_at) " +
                    "VALUES ('t2', 'l1', '月末截止事项', '', '2026-01-31', NULL, NULL, 1, 0, NULL, NULL, 1, 'MONTHLY', 1, 'DAYS', '', 'NEVER', NULL, NULL, 1, 'Asia/Shanghai', 1000, 1000, NULL)"
            )
            execSQL(
                "INSERT INTO subtasks (id, task_id, title, is_completed, completed_at, due_date, reminder_at, snoozed_until, sort_order, recurrence_type, recurrence_interval, recurrence_unit, recurrence_weekdays, recurrence_end_type, recurrence_end_date, recurrence_max_occurrences, recurrence_occurrence_count, recurrence_timezone, created_at, updated_at, deleted_at) " +
                    "VALUES ('s1', 't1', '核对回执', 0, NULL, NULL, $originalAnchor, NULL, 0, 'DAILY', 1, 'DAYS', '', 'NEVER', NULL, NULL, 2, 'Asia/Shanghai', 1000, 1000, NULL)"
            )
            execSQL(
                "INSERT INTO scheduled_reminders (id, entity_type, entity_id, trigger_type, request_code, scheduled_at, last_fired_at, is_active) " +
                    "VALUES ('TASK:t1', 'TASK', 't1', 'RECURRING_REMINDER', 10001, $activeSchedule, $originalAnchor, 1)"
            )
            execSQL(
                "INSERT INTO scheduled_reminders (id, entity_type, entity_id, trigger_type, request_code, scheduled_at, last_fired_at, is_active) " +
                    "VALUES ('TASK:t2', 'TASK', 't2', 'RECURRING_REMINDER', 10003, $monthlyCurrent, $monthlyAnchor, 1)"
            )
            execSQL(
                "INSERT INTO scheduled_reminders (id, entity_type, entity_id, trigger_type, request_code, scheduled_at, last_fired_at, is_active) " +
                    "VALUES ('SUBTASK:s1', 'SUBTASK', 's1', 'RECURRING_REMINDER', 10002, $activeSchedule, $originalAnchor, 1)"
            )
            close()
        }

        val migrated = migrationHelper.runMigrationsAndValidate(
            "migration-v5-to-v6.db",
            6,
            true,
            MonitumMigrations.MIGRATION_5_6
        )

        migrated.query(
            "SELECT recurrence_series_id, recurrence_occurrence_index, recurrence_anchor_at, occurrence_scheduled_at, reminder_at, recurrence_occurrence_count FROM tasks WHERE id = 't1'"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("t1", c.getString(0))
            assertEquals(1, c.getInt(1))
            assertEquals(originalAnchor, c.getLong(2))
            assertEquals(activeSchedule, c.getLong(3))
            assertEquals(activeSchedule, c.getLong(4))
            assertEquals(1, c.getInt(5))
        }
        migrated.query(
            "SELECT recurrence_series_id, recurrence_occurrence_index, occurrence_scheduled_at FROM subtasks WHERE id = 's1'"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("s1", c.getString(0))
            assertEquals(2, c.getInt(1))
            assertEquals(activeSchedule, c.getLong(2))
        }
        migrated.query(
            "SELECT due_date, reminder_at, recurrence_anchor_at, occurrence_scheduled_at FROM tasks WHERE id = 't2'"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("2026-02-28", c.getString(0))
            assertTrue(c.isNull(1))
            assertEquals(monthlyAnchor, c.getLong(2))
            assertEquals(monthlyCurrent, c.getLong(3))
        }
    }
}
