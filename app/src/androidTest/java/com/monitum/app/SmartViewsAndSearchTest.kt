package com.monitum.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.local.entity.SearchHitType
import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.data.repository.MonitumRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SmartViewsAndSearchTest {
    private lateinit var context: Context
    private lateinit var db: MonitumDatabase
    private var currentToday = "2026-11-30"
    private lateinit var repository: MonitumRepository
    private val testDbName = "monitum-m5-smart.db"

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(testDbName)
        db = Room.databaseBuilder(context, MonitumDatabase::class.java, testDbName).build()
        currentToday = "2026-11-30"
        repository = MonitumRepository(db, todayProvider = { currentToday })
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(testDbName)
    }

    @Test
    fun allSixSmartViewsAndMidnightRollover_workCorrectly() = runBlocking {
        val g = repository.createGroup("待开庭")
        val l = repository.createList(g.id, "李某劳动争议", notes = "仲裁委受理通知")

        val tMyDay = repository.createTask(
            listId = l.id,
            title = "撰写代理词",
            dueDate = "2026-11-30",
            priority = TaskPriority.URGENT,
            addToMyDay = true
        )
        val tSuggestion = repository.createTask(
            listId = l.id,
            title = "核对银行流水",
            dueDate = "2026-11-29",
            priority = TaskPriority.HIGH
        )
        val tSubtaskOverdue = repository.createTask(
            listId = l.id,
            title = "证据装订",
            priority = TaskPriority.NORMAL
        )
        repository.createSubtask(tSubtaskOverdue.id, "补齐签章页", dueDate = "2026-11-28")

        val tDone = repository.createTask(listId = l.id, title = "立案缴费")
        repository.setTaskCompleted(tDone.id, true)

        // 1. My Day & Suggestions
        assertEquals(listOf(tMyDay.id), repository.observeMyDayTasks().first().map { it.task.id })
        assertEquals(
            setOf(tSuggestion.id, tSubtaskOverdue.id),
            repository.observeMyDaySuggestions().first().map { it.task.id }.toSet()
        )

        // 2. Planned (includes tasks with due dates and parent tasks with planned subtasks)
        assertEquals(3, repository.observePlannedTasks().first().size)

        // 3. Important (HIGH + URGENT, URGENT first)
        val important = repository.observeImportantTasks().first()
        assertEquals(listOf(tMyDay.id, tSuggestion.id), important.map { it.task.id })

        // 4. Overdue (tSuggestion overdue by task date + tSubtaskOverdue overdue by subtask date)
        val overdue = repository.observeOverdueTasks().first()
        assertEquals(setOf(tSuggestion.id, tSubtaskOverdue.id), overdue.map { it.task.id }.toSet())
        val parentWithOverdueSub = overdue.first { it.task.id == tSubtaskOverdue.id }
        assertEquals(1, parentWithOverdueSub.overdueSubtaskCount)

        // 5. Completed
        assertEquals(listOf(tDone.id), repository.observeCompletedTasks().first().map { it.task.id })

        // 6. All Active Tasks
        assertEquals(3, repository.observeAllActiveTasks().first().size)

        // Midnight rollover resets My Day cleanly without deleting task
        currentToday = "2026-12-01"
        assertTrue(repository.observeMyDayTasks().first().isEmpty())
        assertEquals(4, repository.observeTasksInList(l.id).first().size)
    }

    @Test
    fun globalSearch_coversAllFourLevelsAndRespectsArchivedToggle() = runBlocking {
        val g = repository.createGroup("已结案")
        val lActive = repository.createList(g.id, "陈某借款纠纷", notes = "含关键借条原件")
        val lArchived = repository.createList(g.id, "归档历史案件", notes = "包含借条扫描件")
        repository.setListArchived(lArchived.id, true)

        val t = repository.createTask(lActive.id, "核对利息", description = "按LPR计算借条利息")
        val subtask = repository.createSubtask(t.id, "打印借条复印件")

        val activeOnly = repository.searchGlobal("借条", includeArchived = false)
        assertEquals(3, activeOnly.size)
        assertEquals(
            setOf(SearchHitType.LIST, SearchHitType.TASK, SearchHitType.SUBTASK),
            activeOnly.map { it.type }.toSet()
        )
        val subtaskHit = activeOnly.single { it.type == SearchHitType.SUBTASK }
        assertEquals(subtask.id, subtaskHit.id)
        assertEquals(t.id, subtaskHit.taskId)

        val withArchived = repository.searchGlobal("借条", includeArchived = true)
        assertEquals(4, withArchived.size)
        assertTrue(withArchived.any { it.isArchived && it.id == lArchived.id })
    }
}
