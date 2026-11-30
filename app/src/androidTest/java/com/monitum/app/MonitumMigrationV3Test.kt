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
class MonitumMigrationV3Test {

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        MonitumDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migrate2To3_preservesAllHierarchyDataAndInitializesDefaults() {
        migrationHelper.createDatabase("migration-v2-to-v3.db", 2).apply {
            execSQL(
                "INSERT INTO groups (id, name, color_hex, icon_key, sort_order, is_expanded, created_at, updated_at) " +
                    "VALUES ('g1', '待开庭', 1981023, 'gavel', 0, 1, 1000, 1000)"
            )
            execSQL(
                "INSERT INTO case_lists (id, group_id, title, description, notes, color_hex, icon_key, is_archived, archived_at, sort_order, created_at, updated_at, deleted_at) " +
                    "VALUES ('l1', 'g1', '张某诉李某案', '合同纠纷', '笔记保留', NULL, 'briefcase', 0, NULL, 0, 1000, 1000, NULL)"
            )
            execSQL(
                "INSERT INTO tasks (id, list_id, title, description, due_date, reminder_at, snoozed_until, priority, is_completed, completed_at, my_day_date, sort_order, created_at, updated_at, deleted_at) " +
                    "VALUES ('t1', 'l1', '提交答辩状', '', '2026-12-10', 1796000000000, NULL, 2, 0, NULL, NULL, 0, 1000, 1000, NULL)"
            )
            execSQL(
                "INSERT INTO subtasks (id, task_id, title, is_completed, completed_at, due_date, reminder_at, snoozed_until, sort_order, created_at, updated_at, deleted_at) " +
                    "VALUES ('s1', 't1', '整理附件清单', 0, NULL, NULL, NULL, NULL, 0, 1000, 1000, NULL)"
            )
            close()
        }

        val migrated = migrationHelper.runMigrationsAndValidate(
            "migration-v2-to-v3.db",
            3,
            true,
            MonitumMigrations.MIGRATION_2_3
        )

        migrated.query("SELECT name, is_system FROM groups WHERE id = 'g1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("待开庭", c.getString(0))
            assertEquals(0, c.getInt(1))
        }
        migrated.query("SELECT title, is_system FROM case_lists WHERE id = 'l1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("张某诉李某案", c.getString(0))
            assertEquals(0, c.getInt(1))
        }
        migrated.query("SELECT title, recurrence_type, recurrence_interval, recurrence_occurrence_count FROM tasks WHERE id = 't1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("提交答辩状", c.getString(0))
            assertEquals("NONE", c.getString(1))
            assertEquals(1, c.getInt(2))
            assertEquals(0, c.getInt(3))
        }
        migrated.query("SELECT title, recurrence_type FROM subtasks WHERE id = 's1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("整理附件清单", c.getString(0))
            assertEquals("NONE", c.getString(1))
        }
    }

    @Test
    fun migrate1Through3_runsFullChainCleanly() {
        migrationHelper.createDatabase("migration-v1-to-v3.db", 1).apply {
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
            "migration-v1-to-v3.db",
            3,
            true,
            MonitumMigrations.MIGRATION_1_2,
            MonitumMigrations.MIGRATION_2_3
        )
        migrated.query("SELECT title, recurrence_end_type FROM tasks WHERE id = 't1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("立案登记", c.getString(0))
            assertEquals("NEVER", c.getString(1))
        }
    }
}
