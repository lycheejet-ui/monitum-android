package com.monitum.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.data.repository.DeleteGroupResult
import com.monitum.app.data.repository.MonitumRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CaseWorkflowTest {
    private lateinit var context: Context
    private lateinit var db: MonitumDatabase
    private lateinit var repository: MonitumRepository
    private val testDbName = "monitum-m3-workflow.db"

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(testDbName)
        db = Room.databaseBuilder(context, MonitumDatabase::class.java, testDbName).build()
        repository = MonitumRepository(db, todayProvider = { "2026-11-30" })
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(testDbName)
    }

    @Test
    fun movingCaseFromPendingScheduleToPendingTrial_preservesEveryChildAndUpdatesStats() = runBlocking {
        val pendingSchedule = repository.createGroup("待排期")
        val pendingTrial = repository.createGroup("待开庭")

        val caseList = repository.createList(
            groupId = pendingSchedule.id,
            title = "张某诉李某合同纠纷",
            description = "一审程序",
            notes = "证据原件已核验"
        )
        val t1 = repository.createTask(
            listId = caseList.id,
            title = "准备起诉材料",
            dueDate = "2026-11-28",
            reminderAt = 1796000000000L,
            priority = TaskPriority.URGENT,
            addToMyDay = true
        )
        val t2 = repository.createTask(
            listId = caseList.id,
            title = "缴纳诉讼费",
            dueDate = "2026-12-01",
            priority = TaskPriority.NORMAL
        )
        repository.setTaskCompleted(t2.id, true)

        val s1 = repository.createSubtask(t1.id, "收集合同", dueDate = "2026-11-29")
        val s2 = repository.createSubtask(t1.id, "制作证据目录", reminderAt = 1796003600000L)
        repository.setSubtaskCompleted(s1.id, true)

        // Move case from 待排期 -> 待开庭
        assertTrue(repository.moveListToGroup(caseList.id, pendingTrial.id))

        // Verify all IDs and child properties are preserved identically
        val movedList = repository.getListById(caseList.id)!!
        assertEquals(pendingTrial.id, movedList.groupId)
        assertEquals("证据原件已核验", movedList.notes)

        val tasksAfter = repository.observeTasksInList(caseList.id).first()
        assertEquals(setOf(t1.id, t2.id), tasksAfter.map { it.task.id }.toSet())

        val reloadedT1 = repository.getTaskById(t1.id)!!
        val reloadedT2 = repository.getTaskById(t2.id)!!
        assertEquals("2026-11-28", reloadedT1.dueDate)
        assertEquals(1796000000000L, reloadedT1.reminderAt)
        assertEquals(TaskPriority.URGENT.level, reloadedT1.priority)
        assertFalse(reloadedT1.isCompleted)
        assertTrue(reloadedT2.isCompleted)

        val subtasksAfter = repository.observeSubtasksForTask(t1.id).first()
        assertEquals(listOf(s1.id, s2.id), subtasksAfter.map { it.id })
        assertTrue(subtasksAfter[0].isCompleted)
        assertEquals("2026-11-29", subtasksAfter[0].dueDate)
        assertFalse(subtasksAfter[1].isCompleted)
        assertEquals(1796003600000L, subtasksAfter[1].reminderAt)

        // Verify group statistics updated accurately
        val groupStats = repository.observeGroupsWithStats().first().associateBy { it.group.id }
        assertEquals(0, groupStats[pendingSchedule.id]!!.listCount)
        assertEquals(0, groupStats[pendingSchedule.id]!!.outstandingTaskCount)
        assertEquals(1, groupStats[pendingTrial.id]!!.listCount)
        assertEquals(1, groupStats[pendingTrial.id]!!.outstandingTaskCount)
        assertEquals(1, groupStats[pendingTrial.id]!!.completedTaskCount)
        assertEquals(1, groupStats[pendingTrial.id]!!.overdueTaskCount)
    }

    @Test
    fun archivingList_preservesCompletionAndExcludesFromActiveCountsAndViews() = runBlocking {
        val group = repository.createGroup("已结案")
        val list = repository.createList(group.id, "历史案件 A")
        val openTask = repository.createTask(list.id, "归档前未勾选任务", priority = TaskPriority.HIGH)
        val doneTask = repository.createTask(list.id, "已核销任务")
        repository.setTaskCompleted(doneTask.id, true)

        repository.setListArchived(list.id, true)

        // Group active stats should drop to 0, Smart Views exclude archived
        val stats = repository.observeGroupsWithStats().first().first()
        assertEquals(0, stats.listCount)
        assertEquals(0, stats.outstandingTaskCount)
        assertTrue(repository.observeImportantTasks().first().isEmpty())
        assertTrue(repository.observeAllActiveTasks().first().isEmpty())

        // Original completion state preserved
        assertFalse(repository.getTaskById(openTask.id)!!.isCompleted)
        assertTrue(repository.getTaskById(doneTask.id)!!.isCompleted)
        assertEquals(1, repository.observeArchivedLists().first().size)

        // Unarchive restores active stats & views
        repository.setListArchived(list.id, false)
        assertEquals(1, repository.observeImportantTasks().first().size)
    }

    @Test
    fun safeDelete_trashRestore_andPermanentBottomUpPurge() = runBlocking {
        val g1 = repository.createGroup("阶段 A")
        val g2 = repository.createGroup("阶段 B")
        val l = repository.createList(g1.id, "案件 X")
        val t = repository.createTask(l.id, "任务 X")
        val s = repository.createSubtask(t.id, "步骤 X")

        // Non-empty group cannot be deleted directly
        assertTrue(repository.deleteGroupSafely(g1.id) is DeleteGroupResult.RequiresListMigration)

        // Soft delete subtask, restore, then soft delete list & permanently purge
        repository.softDeleteSubtask(s.id)
        assertTrue(repository.observeSubtasksForTask(t.id).first().isEmpty())
        assertEquals(1, repository.observeTrashEntries().first().size)

        repository.restoreSubtask(s.id)
        assertEquals(1, repository.observeSubtasksForTask(t.id).first().size)

        repository.softDeleteList(l.id)
        assertEquals(1, repository.observeTrashEntries().first().size)
        repository.permanentlyDeleteListWithChildren(l.id)
        assertTrue(repository.observeTrashEntries().first().isEmpty())

        // Now g1 is truly empty and can be deleted cleanly
        assertEquals(DeleteGroupResult.Deleted, repository.deleteGroupSafely(g1.id))
        assertEquals(1, repository.observeGroupsWithStats().first().size)
        assertEquals(g2.id, repository.observeGroupsWithStats().first().first().group.id)
    }
}
