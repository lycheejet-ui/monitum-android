package com.monitum.app

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.data.repository.DeleteGroupResult
import com.monitum.app.data.repository.MonitumRepository
import com.monitum.app.data.repository.StarterTemplate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MonitumDatabaseTest {
    private lateinit var context: Context
    private lateinit var db: MonitumDatabase
    private lateinit var repository: MonitumRepository
    private val testDbName = "monitum-m1-test.db"

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(testDbName)
        db = Room.databaseBuilder(context, MonitumDatabase::class.java, testDbName).build()
        repository = MonitumRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(testDbName)
    }

    @Test
    fun fourLevelHierarchy_survivesDatabaseReopen() = runBlocking {
        val group = repository.createGroup("待排期")
        val list = repository.createList(group.id, "张某诉李某合同纠纷", description = "买卖合同违约")
        val task = repository.createTask(
            listId = list.id,
            title = "准备起诉材料",
            dueDate = "2026-12-05",
            reminderAt = 1796432400000L,
            priority = TaskPriority.HIGH,
            addToMyDay = true
        )
        val s1 = repository.createSubtask(task.id, "收集合同")
        val s2 = repository.createSubtask(task.id, "核对付款记录")
        repository.setSubtaskCompleted(s1.id, true)

        db.close()

        // Reopen persistent DB to verify full 4-level persistence
        db = Room.databaseBuilder(context, MonitumDatabase::class.java, testDbName).build()
        repository = MonitumRepository(db)

        val groups = repository.observeGroupsWithStats().first()
        assertEquals(1, groups.size)
        assertEquals("待排期", groups.first().group.name)
        assertEquals(1, groups.first().listCount)
        assertEquals(1, groups.first().outstandingTaskCount)

        val lists = repository.observeListsByGroup(group.id).first()
        assertEquals(1, lists.size)
        assertEquals("张某诉李某合同纠纷", lists.first().list.title)

        val tasks = repository.observeTasksInList(list.id).first()
        assertEquals(1, tasks.size)
        assertEquals(2, tasks.first().subtaskTotal)
        assertEquals(1, tasks.first().subtaskCompleted)
        assertFalse(tasks.first().task.isCompleted)

        val subtasks = repository.observeSubtasksForTask(task.id).first()
        assertEquals(listOf(s1.id, s2.id), subtasks.map { it.id })
        assertTrue(subtasks[0].isCompleted)
        assertFalse(subtasks[1].isCompleted)
    }

    @Test
    fun checkingAllSubtasks_doesNotAutoCompleteParentTask() = runBlocking {
        val g = repository.createGroup("待开庭")
        val l = repository.createList(g.id, "王某劳动争议")
        val t = repository.createTask(l.id, "准备庭审")
        val s1 = repository.createSubtask(t.id, "打印代理词")
        val s2 = repository.createSubtask(t.id, "携带身份证")

        repository.setSubtaskCompleted(s1.id, true)
        repository.setSubtaskCompleted(s2.id, true)

        val loadedTask = repository.getTaskById(t.id)!!
        assertFalse(loadedTask.isCompleted)
    }

    @Test
    fun foreignKeyRestrict_preventsDirectParentDeletionAndGuidesMigration() = runBlocking {
        val g1 = repository.createGroup("待排期")
        val g2 = repository.createGroup("待开庭")
        val l = repository.createList(g1.id, "测试案件")
        repository.createTask(l.id, "测试任务")

        val deleteAttempt = repository.deleteGroupSafely(g1.id)
        assertTrue(deleteAttempt is DeleteGroupResult.RequiresListMigration)
        assertEquals(1, (deleteAttempt as DeleteGroupResult.RequiresListMigration).listCount)

        var threwConstraint = false
        try {
            db.groupDao().deleteGroupById(g1.id)
        } catch (_: SQLiteConstraintException) {
            threwConstraint = true
        }
        assertTrue(threwConstraint)

        assertTrue(repository.migrateListsAndDeleteGroup(g1.id, g2.id))
        val movedList = repository.getListById(l.id)!!
        assertEquals(g2.id, movedList.groupId)
    }

    @Test
    fun moveListToGroup_preservesAllChildEntitiesAndIds() = runBlocking {
        val g1 = repository.createGroup("待排期")
        val g2 = repository.createGroup("待开庭")
        val list = repository.createList(g1.id, "张某诉李某合同纠纷", notes = "关键备注")
        val task = repository.createTask(
            listId = list.id,
            title = "提交起诉状",
            dueDate = "2026-12-10",
            reminderAt = 1796864400000L,
            priority = TaskPriority.URGENT
        )
        val sub = repository.createSubtask(task.id, "盖章", dueDate = "2026-12-09")
        repository.setSubtaskCompleted(sub.id, true)

        assertTrue(repository.moveListToGroup(list.id, g2.id))

        val reloadedList = repository.getListById(list.id)!!
        val reloadedTask = repository.getTaskById(task.id)!!
        val reloadedSub = repository.getSubtaskById(sub.id)!!

        assertEquals(g2.id, reloadedList.groupId)
        assertEquals("关键备注", reloadedList.notes)
        assertEquals(list.id, reloadedTask.listId)
        assertEquals(1796864400000L, reloadedTask.reminderAt)
        assertEquals("2026-12-10", reloadedTask.dueDate)
        assertEquals(TaskPriority.URGENT.level, reloadedTask.priority)
        assertEquals(task.id, reloadedSub.taskId)
        assertTrue(reloadedSub.isCompleted)
    }

    @Test
    fun softDelete_andRestore_andSeedLegalTemplate() = runBlocking {
        repository.seedStarterTemplate(StarterTemplate.LEGAL_WORKFLOW, includeSampleCase = true)
        val groups = repository.observeGroupsWithStats().first()
        assertEquals(6, groups.size)
        assertTrue(groups.any { it.group.isSystem && it.group.name == "收集箱" })

        val pendingGroup = groups.first { it.group.name == "待排期" }
        val firstGroupLists = repository.observeListsByGroup(pendingGroup.group.id).first()
        assertEquals(1, firstGroupLists.size)
        val sampleListId = firstGroupLists.first().list.id

        repository.softDeleteList(sampleListId)
        assertTrue(repository.observeListsByGroup(pendingGroup.group.id).first().isEmpty())
        assertNotNull(repository.getListById(sampleListId)?.deletedAt)

        repository.restoreList(sampleListId)
        assertEquals(1, repository.observeListsByGroup(pendingGroup.group.id).first().size)
    }
}
