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
class GlobalQuickAddAndInboxTest {
    private lateinit var db: MonitumDatabase
    private lateinit var repository: MonitumRepository

    @Before
    fun setup() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MonitumDatabase::class.java).build()
        repository = MonitumRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun systemInbox_isProtectedAndSupportsQuickAddThenMoveToCase() = runBlocking {
        repository.ensureSystemInboxExists()

        val groups = repository.observeAllGroups().first()
        val inboxGroup = groups.first { it.id == MonitumRepository.SYSTEM_INBOX_GROUP_ID }
        assertTrue(inboxGroup.isSystem)
        assertEquals("收集箱", inboxGroup.name)

        // Cannot delete or archive protected system inbox
        val deleteResult = repository.deleteGroupSafely(inboxGroup.id)
        assertEquals(DeleteGroupResult.ProtectedSystemGroup, deleteResult)
        repository.setListArchived(MonitumRepository.SYSTEM_INBOX_LIST_ID, true)
        assertFalse(db.caseListDao().getListById(MonitumRepository.SYSTEM_INBOX_LIST_ID)!!.isArchived)

        // Create a task via Quick Add directly into System Inbox
        val reminderAt = System.currentTimeMillis() + 3_600_000L
        val quickTask = repository.createTask(
            listId = MonitumRepository.SYSTEM_INBOX_LIST_ID,
            title = "临时记录的诉讼线索",
            priority = TaskPriority.HIGH,
            dueDate = "2026-12-20",
            reminderAt = reminderAt,
            addToMyDay = true
        )
        val sub = repository.createSubtask(quickTask.id, "核实对方主体信息")

        // Create a target Case List and move task out of Inbox
        val stage = repository.createGroup("待开庭")
        val targetCase = repository.createList(stage.id, "王某劳动争议")

        assertTrue(repository.moveTaskToList(quickTask.id, targetCase.id))

        val movedTask = repository.getTaskById(quickTask.id)!!
        assertEquals(targetCase.id, movedTask.listId)
        assertEquals(TaskPriority.HIGH.level, movedTask.priority)
        assertEquals("2026-12-20", movedTask.dueDate)
        assertEquals(reminderAt, movedTask.reminderAt)

        val preservedSubtasks = repository.observeSubtasksForTask(quickTask.id).first()
        assertEquals(1, preservedSubtasks.size)
        assertEquals(sub.id, preservedSubtasks.first().id)

        // Inbox list now has 0 tasks; target case has 1 task
        assertEquals(0, repository.observeTasksInList(MonitumRepository.SYSTEM_INBOX_LIST_ID).first().size)
        assertEquals(1, repository.observeTasksInList(targetCase.id).first().size)
    }
}
