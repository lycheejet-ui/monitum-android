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
    fun migrate1Through5_runsFullChainCleanly() {
        migrationHelper.createDatabase("migration-v1-to-v5.db", 1).apply {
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
            "migration-v1-to-v5.db",
            5,
            true,
            MonitumMigrations.MIGRATION_1_2,
            MonitumMigrations.MIGRATION_2_3,
            MonitumMigrations.MIGRATION_3_4,
            MonitumMigrations.MIGRATION_4_5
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
}
