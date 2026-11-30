package com.monitum.app

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.local.db.MonitumMigrations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MonitumMigrationV4Test {

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        MonitumDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migrate3To4_preservesExistingData_andInitializesBackupSyncTables() {
        migrationHelper.createDatabase("migration-v3-to-v4.db", 3).apply {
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
            close()
        }

        val migrated = migrationHelper.runMigrationsAndValidate(
            "migration-v3-to-v4.db",
            4,
            true,
            MonitumMigrations.MIGRATION_3_4
        )

        migrated.query("SELECT name FROM groups WHERE id = 'g1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("待开庭", c.getString(0))
        }
        migrated.query("SELECT title FROM case_lists WHERE id = 'l1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("张某诉李某案", c.getString(0))
        }
        migrated.query("SELECT title FROM tasks WHERE id = 't1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("提交答辩状", c.getString(0))
        }
        migrated.query("SELECT title FROM subtasks WHERE id = 's1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("整理附件清单", c.getString(0))
        }
        migrated.query("SELECT id, current_revision, last_backed_up_revision, pending_backup, sync_state FROM backup_sync_state WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1, c.getInt(0))
            assertEquals(0L, c.getLong(1))
            assertEquals(0L, c.getLong(2))
            assertEquals(0, c.getInt(3))
            assertEquals("NOT_CONFIGURED", c.getString(4))
        }
        migrated.query("SELECT COUNT(*) FROM backup_outbox").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(0, c.getInt(0))
        }
    }

    @Test
    fun migrate1Through4_runsFullChainCleanly() {
        migrationHelper.createDatabase("migration-v1-to-v4.db", 1).apply {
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
            "migration-v1-to-v4.db",
            4,
            true,
            MonitumMigrations.MIGRATION_1_2,
            MonitumMigrations.MIGRATION_2_3,
            MonitumMigrations.MIGRATION_3_4
        )
        migrated.query("SELECT title FROM tasks WHERE id = 't1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("立案登记", c.getString(0))
        }
        migrated.query("SELECT sync_state FROM backup_sync_state WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("NOT_CONFIGURED", c.getString(0))
        }
    }
}
