package com.monitum.app

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.monitum.app.data.backup.BackupGroup
import com.monitum.app.data.backup.BackupManager
import com.monitum.app.data.backup.BackupPreferencesSnapshot
import com.monitum.app.data.backup.BackupSubtask
import com.monitum.app.data.backup.BackupTask
import com.monitum.app.data.backup.BackupValidationResult
import com.monitum.app.data.backup.ImportMode
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.data.local.entity.TemplateSubtaskDraft
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.data.repository.MonitumRepository
import com.monitum.app.domain.WorkflowBatchParser
import com.monitum.app.reminder.AlarmPlatformScheduler
import com.monitum.app.reminder.NotificationHelper
import com.monitum.app.reminder.ReminderDiagnosticsStore
import com.monitum.app.reminder.ReminderEntityType
import com.monitum.app.reminder.ReminderManager
import com.monitum.app.reminder.TriggerType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
class WorkflowTemplateIntegrityTest {

    private lateinit var context: Context
    private lateinit var db: MonitumDatabase
    private lateinit var prefsFile: File
    private lateinit var prefsRepo: UserPreferencesRepository
    private lateinit var scheduler: RecordingAlarmScheduler
    private lateinit var reminderManager: ReminderManager
    private lateinit var repository: MonitumRepository
    private lateinit var backupManager: BackupManager
    private var clock: Long = 1_796_200_000_000L

    private class RecordingAlarmScheduler : AlarmPlatformScheduler {
        val scheduled = linkedMapOf<Int, Long>()
        override fun canScheduleExactAlarms() = true
        override fun hasNotificationPermission() = true
        override fun scheduleAlarm(
            reminderId: String,
            entityType: ReminderEntityType,
            entityId: String,
            triggerType: TriggerType,
            requestCode: Int,
            triggerAtMillis: Long
        ): Boolean {
            scheduled[requestCode] = triggerAtMillis
            return true
        }

        override fun cancelAlarm(requestCode: Int) {
            scheduled.remove(requestCode)
        }
    }

    @Serializable
    private data class V2ListFixture(
        val id: String,
        val groupId: String,
        val title: String,
        val description: String = "",
        val notes: String = "",
        val colorHex: Long? = null,
        val iconKey: String = "briefcase",
        val isArchived: Boolean = false,
        val archivedAt: Long? = null,
        val sortOrder: Int = 0,
        val createdAt: Long,
        val updatedAt: Long,
        val deletedAt: Long? = null,
        val isSystem: Boolean = false
    )

    @Serializable
    private data class V2PayloadFixture(
        val groups: List<BackupGroup>,
        val lists: List<V2ListFixture>,
        val tasks: List<BackupTask>,
        val subtasks: List<BackupSubtask>,
        val preferencesSnapshot: BackupPreferencesSnapshot? = null
    )

    @Serializable
    private data class V2DocFixture(
        val schemaVersion: Int = 2,
        val exportedAt: Long,
        val appVersion: String = "1.5.0",
        val checksumSha256: String,
        val payload: V2PayloadFixture,
        val dataRevision: Long = 3L,
        val backupTrigger: String = "AUTO"
    )

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MonitumDatabase::class.java).build()
        prefsFile = File(context.cacheDir, "wf_integrity_prefs_${System.nanoTime()}.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { prefsFile }
        )
        prefsRepo = UserPreferencesRepository(dataStore)
        scheduler = RecordingAlarmScheduler()
        val notificationHelper = NotificationHelper(context)
        val diagnosticsStore = ReminderDiagnosticsStore(context)
        reminderManager = ReminderManager(
            database = db,
            preferencesRepository = prefsRepo,
            scheduler = scheduler,
            notificationHelper = notificationHelper,
            clock = { clock },
            diagnosticsStore = diagnosticsStore
        )
        repository = MonitumRepository(
            database = db,
            clock = { clock },
            todayProvider = { "2026-12-01" }
        ).apply {
            reminderSyncHook = reminderManager
        }
        backupManager = BackupManager(
            database = db,
            snapshotDir = context.cacheDir,
            reminderSyncHook = reminderManager,
            preferencesRepository = prefsRepo,
            clock = { clock }
        )
    }

    @After
    fun tearDown() {
        repository.beforeCommitHookForTesting = null
        db.close()
        prefsFile.delete()
    }

    @Test
    fun testA_and_testB_create20TaskTemplate_batchAdd_andSubtaskParentIds() = runBlocking {
        // Test A: Create template with 20 tasks cleanly ordered 0..19
        val twentyTitles = (1..20).map { "诉讼流程步骤 $it" }
        val tpl = repository.createWorkflowTemplate(
            name = "20步大型案件流程",
            description = "测试20个标准步骤",
            initialTaskTitles = twentyTitles
        )
        val detailA = repository.observeWorkflowTemplateDetail(tpl.id).first()!!
        assertEquals(20, detailA.tasks.size)
        detailA.tasks.forEachIndexed { idx, taskWithSub ->
            assertEquals("诉讼流程步骤 ${idx + 1}", taskWithSub.task.title)
            assertEquals(idx, taskWithSub.task.sortOrder)
        }

        // Test B: Batch add via multiline + arrow parser + subtasks under a template task
        val parsed = WorkflowBatchParser.parseTasks("1. 补充证据 -> 2. 庭前会议\n3、庭后代理词")
        val added = repository.addTemplateTasksBatch(tpl.id, parsed.items, insertAfterTaskId = detailA.tasks[1].task.id)
        assertEquals(3, added.size)

        val targetTask = added.first()
        repository.updateTemplateTask(
            taskId = targetTask.id,
            title = targetTask.title,
            description = "准备核心证据",
            instructions = "按时间轴编目",
            priority = TaskPriority.HIGH,
            defaultDueDateOffsetDays = null,
            subtaskDrafts = listOf(
                TemplateSubtaskDraft("整理合同原件", "核对公章"),
                TemplateSubtaskDraft("打印银行流水")
            )
        )

        val detailB = repository.observeWorkflowTemplateDetail(tpl.id).first()!!
        assertEquals(23, detailB.tasks.size)
        assertEquals("补充证据", detailB.tasks[2].task.title)
        assertEquals("庭前会议", detailB.tasks[3].task.title)
        assertEquals("庭后代理词", detailB.tasks[4].task.title)
        val reloadedSubtasks = detailB.tasks[2].subtasks
        assertEquals(2, reloadedSubtasks.size)
        assertTrue(reloadedSubtasks.all { it.templateTaskId == targetTask.id })
        assertEquals(listOf(0, 1), reloadedSubtasks.map { it.sortOrder })
    }

    @Test
    fun testC_and_testD_independentCases_andTemplateIsolation() = runBlocking {
        val group = repository.createGroup("正在办理")
        val tpl = repository.createWorkflowTemplate(
            name = "标准民事一审",
            description = "模板说明",
            initialTaskTitles = listOf("签合同", "准备起诉材料", "立案")
        )
        val detailInit = repository.observeWorkflowTemplateDetail(tpl.id).first()!!
        val prepTask = detailInit.tasks[1].task
        repository.updateTemplateTask(
            taskId = prepTask.id,
            title = prepTask.title,
            description = "准备起诉状与证据",
            instructions = "一式三份递交",
            priority = TaskPriority.HIGH,
            defaultDueDateOffsetDays = null,
            subtaskDrafts = listOf(TemplateSubtaskDraft("核对身份信息"), TemplateSubtaskDraft("计算诉讼请求"))
        )

        // Test C: Instantiate Case A and Case B from the same template
        val caseA = repository.applyWorkflowTemplateToNewCase(tpl.id, group.id, "张三诉李四案")
        val caseB = repository.applyWorkflowTemplateToNewCase(tpl.id, group.id, "王五诉赵六案")

        assertEquals(3, caseA.generatedTaskCount)
        assertEquals(2, caseA.generatedSubtaskCount)
        assertEquals(tpl.id, caseA.list.sourceTemplateId)
        assertEquals(2, caseA.list.sourceTemplateVersion) // bumped from 1 -> 2 after updateTemplateTask
        assertNotEquals(caseA.list.id, caseB.list.id)

        val tasksA = db.taskDao().getAllTasksSync().filter { it.listId == caseA.list.id }.sortedBy { it.sortOrder }
        val tasksB = db.taskDao().getAllTasksSync().filter { it.listId == caseB.list.id }.sortedBy { it.sortOrder }
        assertEquals(3, tasksA.size)
        assertEquals(3, tasksB.size)
        assertTrue(tasksA.map { it.id }.intersect(tasksB.map { it.id }.toSet()).isEmpty())

        val subsA = db.subtaskDao().getAllSubtasksSync().filter { it.taskId == tasksA[1].id }
        val subsB = db.subtaskDao().getAllSubtasksSync().filter { it.taskId == tasksB[1].id }
        assertEquals(2, subsA.size)
        assertEquals(2, subsB.size)
        assertTrue(subsA.map { it.id }.intersect(subsB.map { it.id }.toSet()).isEmpty())

        val reloadedTpl = db.workflowTemplateDao().getTemplateByIdSync(tpl.id)!!
        assertEquals(2, reloadedTpl.usageCount)

        // Complete task & delete another task in Case A -> Case B remains untouched
        repository.setTaskCompleted(tasksA[0].id, true)
        repository.softDeleteTask(tasksA[2].id)
        val refreshedB = db.taskDao().getAllTasksSync().filter { it.listId == caseB.list.id && it.deletedAt == null }
        assertEquals(3, refreshedB.size)
        assertTrue(refreshedB.none { it.isCompleted })

        // Test D: Edit and then completely delete the workflow template -> Case B remains 100% intact
        repository.addTemplateTasksBatch(tpl.id, listOf("模板新增步骤"))
        repository.deleteWorkflowTemplate(tpl.id)
        assertNull(db.workflowTemplateDao().getTemplateByIdSync(tpl.id))

        val caseBAfterDelete = db.caseListDao().getListById(caseB.list.id)!!
        assertEquals("王五诉赵六案", caseBAfterDelete.title)
        assertEquals(tpl.id, caseBAfterDelete.sourceTemplateId) // historical provenance retained, no FK cascade
        assertEquals(3, db.taskDao().getAllTasksSync().count { it.listId == caseB.list.id && it.deletedAt == null })
        assertEquals(2, db.subtaskDao().getAllSubtasksSync().count { it.taskId == tasksB[1].id && it.deletedAt == null })
    }

    @Test
    fun testE_and_testF_saveCaseAsTemplate_andZeroAccidentalDeadlinesOrAlarms() = runBlocking {
        val group = repository.createGroup("办案中")
        val list = repository.createList(group.id, "历史案件甲", "民事纠纷")
        val t1 = repository.createTask(
            listId = list.id,
            title = "已完结步骤",
            description = "步骤说明",
            dueDate = "2026-12-05",
            reminderAt = 1_796_500_000_000L,
            priority = TaskPriority.URGENT,
            addToMyDay = true
        )
        repository.setTaskCompleted(t1.id, true)
        repository.createSubtask(t1.id, "子步骤A", dueDate = "2026-12-04", reminderAt = 1_796_450_000_000L)

        val tDeleted = repository.createTask(list.id, "已删除的草稿任务")
        repository.softDeleteTask(tDeleted.id)

        // Test E: Save case as template omits soft-deleted tasks and resets personal deadlines/completion
        val savedTpl = repository.saveCaseAsWorkflowTemplate(list.id, "复用自甲案", "提取标准化结构")
        val savedDetail = repository.observeWorkflowTemplateDetail(savedTpl.id).first()!!
        assertEquals(1, savedDetail.tasks.size)
        assertEquals("已完结步骤", savedDetail.tasks[0].task.title)
        assertNull(savedDetail.tasks[0].task.defaultDueDateOffsetDays)
        assertEquals(1, savedDetail.tasks[0].subtasks.size)
        assertEquals("子步骤A", savedDetail.tasks[0].subtasks[0].title)

        // Test F (Part 1): Applying a template WITHOUT explicit offsets creates ZERO due dates, ZERO reminders, ZERO alarms
        scheduler.scheduled.clear()
        val beforeReminders = db.scheduledReminderDao().getAllActive().size
        val generatedNoDates = repository.applyWorkflowTemplateToNewCase(savedTpl.id, group.id, "纯净新建案件")
        val genTasks = db.taskDao().getAllTasksSync().filter { it.listId == generatedNoDates.list.id }
        val genSubs = db.subtaskDao().getAllSubtasksSync().filter { it.taskId == genTasks.first().id }
        assertFalse(genTasks.first().isCompleted)
        assertNull(genTasks.first().dueDate)
        assertNull(genTasks.first().reminderAt)
        assertNull(genTasks.first().myDayDate)
        assertFalse(genSubs.first().isCompleted)
        assertNull(genSubs.first().dueDate)
        assertNull(genSubs.first().reminderAt)
        assertEquals(beforeReminders, db.scheduledReminderDao().getAllActive().size)
        assertTrue(scheduler.scheduled.isEmpty())

        // Test F (Part 2): Explicit defaultDueDateOffsetDays generates exact relative date without accidental dueDate when omitted
        val offsetTpl = repository.createWorkflowTemplate("带默认期限流程", initialTaskTitles = listOf("上诉期届满", "无期限步骤"))
        val offsetDetail = repository.observeWorkflowTemplateDetail(offsetTpl.id).first()!!
        repository.updateTemplateTask(
            taskId = offsetDetail.tasks[0].task.id,
            title = "上诉期届满",
            defaultDueDateOffsetDays = 15
        )
        val genWithOffsets = repository.applyWorkflowTemplateToNewCase(offsetTpl.id, group.id, "含期限案件")
        val offsetGenTasks = db.taskDao().getAllTasksSync()
            .filter { it.listId == genWithOffsets.list.id }
            .sortedBy { it.sortOrder }
        assertEquals("2026-12-16", offsetGenTasks[0].dueDate) // todayProvider is 2026-12-01 + 15 days
        assertNull(offsetGenTasks[1].dueDate)
    }

    @Test
    fun testG_singleBackupRevision_schemaV3RoundTrip_andV2BackwardsCompatibility() = runBlocking {
        val group = repository.createGroup("同步组")
        val titles = (1..20).map { "同步步骤 $it" }
        val tpl = repository.createWorkflowTemplate("20步同步模板", initialTaskTitles = titles)
        val revBeforeApply = db.backupSyncDao().getSyncStateSync()!!.currentRevision

        val res = repository.applyWorkflowTemplateToNewCase(tpl.id, group.id, "触发单次修订案件")
        val revAfterApply = db.backupSyncDao().getSyncStateSync()!!.currentRevision
        assertEquals(revBeforeApply + 1L, revAfterApply)
        assertEquals(revAfterApply, res.revision)

        // Export Schema v3 JSON and verify templates + lists + tasks are included
        val snapshot = backupManager.exportConsistentSnapshot("MANUAL")
        assertEquals(3, snapshot.preview.document.schemaVersion)
        assertEquals(1, snapshot.preview.workflowTemplateCount)
        assertEquals(20, snapshot.preview.taskCount)

        // Wipe DB via REPLACE_ALL with clean export and verify restoration
        val validationV3 = backupManager.parseAndValidateBackup(snapshot.rawJson)
        assertTrue(validationV3 is BackupValidationResult.Valid)
        val importRes = backupManager.importBackup(
            (validationV3 as BackupValidationResult.Valid).preview.document,
            ImportMode.REPLACE_ALL
        )
        assertEquals(1, importRes.importedWorkflowTemplates)
        assertEquals(20, importRes.importedTasks)
        assertEquals(1, db.workflowTemplateDao().getAllTemplatesSync().size)
        assertEquals(20, db.workflowTemplateDao().getAllTemplateTasksSync().size)

        // Backward compatibility: synthesize an authentic Schema v2 JSON document from v1.5.0
        val canonicalJson = Json { prettyPrint = false; encodeDefaults = true }
        val v2Payload = V2PayloadFixture(
            groups = listOf(BackupGroup("g_v2", "V2分组", 0xFF556E62L, "folder", 0, true, 1000L, 1000L)),
            lists = listOf(V2ListFixture("l_v2", "g_v2", "V2旧版案件", createdAt = 1000L, updatedAt = 1000L)),
            tasks = listOf(BackupTask("t_v2", "l_v2", "V2任务", createdAt = 1000L, updatedAt = 1000L)),
            subtasks = emptyList(),
            preferencesSnapshot = BackupPreferencesSnapshot(colorTheme = "SAGE_FOCUS")
        )
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonicalJson.encodeToString(v2Payload).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val v2RawJson = canonicalJson.encodeToString(
            V2DocFixture(exportedAt = 2000L, checksumSha256 = digest, payload = v2Payload)
        )

        val v2Validation = backupManager.parseAndValidateBackup(v2RawJson)
        assertTrue("Expected v2 backup to validate cleanly, got $v2Validation", v2Validation is BackupValidationResult.Valid)
        val v2Merge = backupManager.importBackup(
            (v2Validation as BackupValidationResult.Valid).preview.document,
            ImportMode.MERGE_KEEP_EXISTING
        )
        assertEquals(1, v2Merge.importedGroups)
        assertEquals(1, v2Merge.importedLists)
        assertEquals(1, v2Merge.importedTasks)
        assertNotNull(db.caseListDao().getListById("l_v2"))
    }

    @Test
    fun testH_transactionRollbackLeavesZeroPartialRowsOrRevisionBump() = runBlocking {
        val group = repository.createGroup("回滚测试组")
        val tpl = repository.createWorkflowTemplate("回滚测试模板", initialTaskTitles = listOf("步骤1", "步骤2"))
        val listsBefore = db.caseListDao().getAllListsSync().size
        val tasksBefore = db.taskDao().getAllTasksSync().size
        val revBefore = db.backupSyncDao().getSyncStateSync()!!.currentRevision

        repository.beforeCommitHookForTesting = {
            throw IllegalStateException("Simulated mid-transaction crash")
        }

        val failed = runCatching {
            repository.applyWorkflowTemplateToNewCase(tpl.id, group.id, "不应落库的案件")
        }
        assertTrue(failed.isFailure)

        assertEquals(listsBefore, db.caseListDao().getAllListsSync().size)
        assertEquals(tasksBefore, db.taskDao().getAllTasksSync().size)
        assertEquals(revBefore, db.backupSyncDao().getSyncStateSync()!!.currentRevision)
        assertEquals(0, db.workflowTemplateDao().getTemplateByIdSync(tpl.id)!!.usageCount)
    }

    @Test
    fun testI_duplicateCaseList_andOneShotInitialWorkflowTemplateSeed() = runBlocking {
        // Part 1: Method B duplicateCaseList
        val group = repository.createGroup("案件组")
        val src = repository.createList(group.id, "源案件", "借贷纠纷", "源备注")
        val t1 = repository.createTask(
            listId = src.id,
            title = "提交证据",
            dueDate = "2026-12-20",
            reminderAt = 1_797_000_000_000L,
            priority = TaskPriority.HIGH
        )
        repository.setTaskCompleted(t1.id, true)
        repository.createSubtask(t1.id, "证据清单", dueDate = "2026-12-19")
        val revBeforeDup = db.backupSyncDao().getSyncStateSync()!!.currentRevision

        val dup = repository.duplicateCaseList(src.id, "新副本案件", group.id)
        val revAfterDup = db.backupSyncDao().getSyncStateSync()!!.currentRevision
        assertEquals(revBeforeDup + 1L, revAfterDup)
        assertEquals("新副本案件", dup.list.title)
        assertNull(dup.list.sourceTemplateId)
        assertEquals(1, dup.generatedTaskCount)
        assertEquals(1, dup.generatedSubtaskCount)

        val dupTasks = db.taskDao().getAllTasksSync().filter { it.listId == dup.list.id }
        assertNotEquals(t1.id, dupTasks.first().id)
        assertFalse(dupTasks.first().isCompleted)
        assertNull(dupTasks.first().dueDate)
        assertNull(dupTasks.first().reminderAt)

        // Part 2: One-shot starter workflow seed (exact 7 steps) never re-seeds after user deletion
        repository.seedInitialWorkflowTemplateIfNeeded(prefsRepo)
        val allTemplatesFirst = db.workflowTemplateDao().getAllTemplatesSync()
        val seeded = allTemplatesFirst.firstOrNull { it.name == "常规民事诉讼代理流程" }
        assertNotNull(seeded)
        val seededTasks = db.workflowTemplateDao().getTasksForTemplateSync(seeded!!.id)
        assertEquals(
            listOf("签合同", "交合同", "交代理费", "交发票", "准备起诉材料", "立案", "交诉讼费"),
            seededTasks.map { it.title }
        )
        assertTrue(prefsRepo.preferences.first().hasSeededDefaultWorkflowTemplate)

        // Delete seeded template and call seedInitialWorkflowTemplateIfNeeded again -> must NOT resurrect
        repository.deleteWorkflowTemplate(seeded.id)
        repository.seedInitialWorkflowTemplateIfNeeded(prefsRepo)
        assertFalse(db.workflowTemplateDao().getAllTemplatesSync().any { it.name == "常规民事诉讼代理流程" })
    }
}
