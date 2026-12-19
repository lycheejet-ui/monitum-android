package com.monitum.app.data.backup

import android.content.Context
import androidx.room.withTransaction
import com.monitum.app.BuildConfig
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.preferences.AppLanguage
import com.monitum.app.data.preferences.ColorThemePalette
import com.monitum.app.data.preferences.TerminologyMode
import com.monitum.app.data.preferences.ThemeMode
import com.monitum.app.data.preferences.UserPreferencesRepository
import com.monitum.app.data.repository.ReminderSyncHook
import com.monitum.app.reminder.RecurrenceCalculator
import com.monitum.app.util.MonitumLogger
import com.monitum.app.util.DateTimeUtils
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class ExportedBackupSnapshot(
    val rawJson: String,
    val dataRevision: Long,
    val exportedAt: Long,
    val backupTrigger: String,
    val preview: BackupPreview
)

class BackupManager(
    private val database: MonitumDatabase,
    private val snapshotDir: File? = null,
    private val reminderSyncHook: ReminderSyncHook? = null,
    private val preferencesRepository: UserPreferencesRepository? = null,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    constructor(
        context: Context,
        database: MonitumDatabase,
        reminderSyncHook: ReminderSyncHook,
        preferencesRepository: UserPreferencesRepository? = null
    ) : this(
        database = database,
        snapshotDir = context.applicationContext.filesDir,
        reminderSyncHook = reminderSyncHook,
        preferencesRepository = preferencesRepository
    )

    companion object {
        const val CURRENT_SCHEMA_VERSION = 4

        private val prettyJson = Json {
            prettyPrint = true
            encodeDefaults = true
            ignoreUnknownKeys = true
        }

        private val canonicalJson = Json {
            prettyPrint = false
            encodeDefaults = true
        }

        fun computePayloadChecksum(payload: BackupPayload): String {
            val serialized = canonicalJson.encodeToString(payload)
            return sha256Hex(serialized)
        }

        private fun computeV2PayloadChecksum(payload: BackupPayload): String {
            val v2Payload = V2BackupPayload(
                groups = payload.groups,
                lists = payload.lists.map { it.toV2List() },
                tasks = payload.tasks.map { it.toLegacyRecurrenceTask() },
                subtasks = payload.subtasks.map { it.toLegacyRecurrenceSubtask() },
                preferencesSnapshot = payload.preferencesSnapshot
            )
            return sha256Hex(canonicalJson.encodeToString(v2Payload))
        }

        private fun computeV3PayloadChecksum(payload: BackupPayload): String {
            val v3Payload = V3BackupPayload(
                groups = payload.groups,
                lists = payload.lists,
                tasks = payload.tasks.map { it.toLegacyRecurrenceTask() },
                subtasks = payload.subtasks.map { it.toLegacyRecurrenceSubtask() },
                preferencesSnapshot = payload.preferencesSnapshot,
                workflowTemplates = payload.workflowTemplates,
                workflowTemplateTasks = payload.workflowTemplateTasks,
                workflowTemplateSubtasks = payload.workflowTemplateSubtasks
            )
            return sha256Hex(canonicalJson.encodeToString(v3Payload))
        }

        private fun computeLegacyV2PayloadChecksumWithoutColorTheme(payload: BackupPayload): String {
            val legacyPrefs = payload.preferencesSnapshot?.let {
                LegacyV2BackupPreferencesSnapshot(
                    terminologyMode = it.terminologyMode,
                    themeMode = it.themeMode,
                    useDynamicColor = it.useDynamicColor,
                    appLanguage = it.appLanguage,
                    dueDateReminderEnabled = it.dueDateReminderEnabled,
                    dueDateReminderHour = it.dueDateReminderHour,
                    dueDateReminderMinute = it.dueDateReminderMinute,
                    snoozeMinutes = it.snoozeMinutes
                )
            }
            val legacyPayload = LegacyV2BackupPayload(
                groups = payload.groups,
                lists = payload.lists.map { it.toV2List() },
                tasks = payload.tasks.map { it.toLegacyRecurrenceTask() },
                subtasks = payload.subtasks.map { it.toLegacyRecurrenceSubtask() },
                preferencesSnapshot = legacyPrefs
            )
            return sha256Hex(canonicalJson.encodeToString(legacyPayload))
        }

        private fun computeV1PayloadChecksum(payload: BackupPayload): String {
            val v1Payload = V1BackupPayload(
                groups = payload.groups.map {
                    V1BackupGroup(
                        id = it.id,
                        name = it.name,
                        colorHex = it.colorHex,
                        iconKey = it.iconKey,
                        sortOrder = it.sortOrder,
                        isExpanded = it.isExpanded,
                        createdAt = it.createdAt,
                        updatedAt = it.updatedAt
                    )
                },
                lists = payload.lists.map {
                    V1BackupList(
                        id = it.id,
                        groupId = it.groupId,
                        title = it.title,
                        description = it.description,
                        notes = it.notes,
                        colorHex = it.colorHex,
                        iconKey = it.iconKey,
                        isArchived = it.isArchived,
                        archivedAt = it.archivedAt,
                        sortOrder = it.sortOrder,
                        createdAt = it.createdAt,
                        updatedAt = it.updatedAt,
                        deletedAt = it.deletedAt
                    )
                },
                tasks = payload.tasks.map {
                    V1BackupTask(
                        id = it.id,
                        listId = it.listId,
                        title = it.title,
                        description = it.description,
                        dueDate = it.dueDate,
                        reminderAt = it.reminderAt,
                        snoozedUntil = it.snoozedUntil,
                        priority = it.priority,
                        isCompleted = it.isCompleted,
                        completedAt = it.completedAt,
                        myDayDate = it.myDayDate,
                        sortOrder = it.sortOrder,
                        createdAt = it.createdAt,
                        updatedAt = it.updatedAt,
                        deletedAt = it.deletedAt
                    )
                },
                subtasks = payload.subtasks.map {
                    V1BackupSubtask(
                        id = it.id,
                        taskId = it.taskId,
                        title = it.title,
                        isCompleted = it.isCompleted,
                        completedAt = it.completedAt,
                        dueDate = it.dueDate,
                        reminderAt = it.reminderAt,
                        snoozedUntil = it.snoozedUntil,
                        sortOrder = it.sortOrder,
                        createdAt = it.createdAt,
                        updatedAt = it.updatedAt,
                        deletedAt = it.deletedAt
                    )
                }
            )
            return sha256Hex(canonicalJson.encodeToString(v1Payload))
        }

        private fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }

    suspend fun exportBackupJson(backupTrigger: String = "MANUAL"): String =
        exportConsistentSnapshot(backupTrigger).rawJson

    suspend fun exportConsistentSnapshot(backupTrigger: String = "AUTO"): ExportedBackupSnapshot {
        val prefsSnapshot = preferencesRepository?.preferences?.first()?.toBackupSnapshot()
        val exportedAt = clock()
        return database.withTransaction {
            buildConsistentSnapshotInTx(prefsSnapshot, exportedAt, backupTrigger)
        }
    }

    private suspend fun buildConsistentSnapshotInTx(
        prefsSnapshot: BackupPreferencesSnapshot?,
        exportedAt: Long,
        backupTrigger: String
    ): ExportedBackupSnapshot {
        val snapshotRevision = database.backupSyncDao().getSyncStateSync()?.currentRevision ?: 0L
        val templateDao = database.workflowTemplateDao()
        val payload = BackupPayload(
            groups = database.groupDao().getAllGroupsSync().map { it.toBackup() },
            lists = database.caseListDao().getAllListsSync().map { it.toBackup() },
            tasks = database.taskDao().getAllTasksSync().map { it.toBackup() },
            subtasks = database.subtaskDao().getAllSubtasksSync().map { it.toBackup() },
            preferencesSnapshot = prefsSnapshot,
            workflowTemplates = templateDao.getAllTemplatesSync().map { it.toBackup() },
            workflowTemplateTasks = templateDao.getAllTemplateTasksSync().map { it.toBackup() },
            workflowTemplateSubtasks = templateDao.getAllTemplateSubtasksSync().map { it.toBackup() }
        )
        val doc = BackupDocument(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            exportedAt = exportedAt,
            appVersion = BuildConfig.VERSION_NAME,
            checksumSha256 = computePayloadChecksum(payload),
            payload = payload,
            dataRevision = snapshotRevision,
            backupTrigger = backupTrigger
        )
        val rawJson = prettyJson.encodeToString(doc)
        MonitumLogger.d(
            "backup_exported",
            "schema=$CURRENT_SCHEMA_VERSION,rev=$snapshotRevision,trigger=$backupTrigger,groups=${payload.groups.size},lists=${payload.lists.size},tasks=${payload.tasks.size},subtasks=${payload.subtasks.size},templates=${payload.workflowTemplates.size}"
        )
        return ExportedBackupSnapshot(
            rawJson = rawJson,
            dataRevision = snapshotRevision,
            exportedAt = exportedAt,
            backupTrigger = backupTrigger,
            preview = BackupPreview(
                document = doc,
                groupCount = payload.groups.size,
                listCount = payload.lists.size,
                taskCount = payload.tasks.size,
                subtaskCount = payload.subtasks.size,
                conflictingIdsCount = 0,
                workflowTemplateCount = payload.workflowTemplates.size
            )
        )
    }

    suspend fun parseAndValidateBackup(rawJson: String): BackupValidationResult {
        val doc = runCatching { prettyJson.decodeFromString<BackupDocument>(rawJson) }
            .getOrElse {
                return BackupValidationResult.Invalid("备份文件格式无效，无法解析 JSON。")
            }

        if (doc.schemaVersion !in 1..CURRENT_SCHEMA_VERSION) {
            return BackupValidationResult.Invalid("不支持的备份版本（v${doc.schemaVersion}）。")
        }

        val expectedChecksum = when (doc.schemaVersion) {
            1 -> computeV1PayloadChecksum(doc.payload)
            2 -> computeV2PayloadChecksum(doc.payload)
            3 -> computeV3PayloadChecksum(doc.payload)
            else -> computePayloadChecksum(doc.payload)
        }
        val legacyV2Checksum = if (doc.schemaVersion == 2 && doc.payload.preferencesSnapshot?.colorTheme == null) {
            computeLegacyV2PayloadChecksumWithoutColorTheme(doc.payload)
        } else {
            null
        }
        if (doc.checksumSha256 != expectedChecksum &&
            (legacyV2Checksum == null || doc.checksumSha256 != legacyV2Checksum)
        ) {
            return BackupValidationResult.Invalid("备份文件校验和（SHA-256）不匹配，文件可能已损坏或被篡改。")
        }

        val payload = normalizeLegacyBackupPayload(doc)
        val groupIds = payload.groups.map { it.id }
        val listIds = payload.lists.map { it.id }
        val taskIds = payload.tasks.map { it.id }
        val subtaskIds = payload.subtasks.map { it.id }
        val templateIds = payload.workflowTemplates.map { it.id }
        val templateTaskIds = payload.workflowTemplateTasks.map { it.id }
        val templateSubtaskIds = payload.workflowTemplateSubtasks.map { it.id }

        if (groupIds.toSet().size != groupIds.size ||
            listIds.toSet().size != listIds.size ||
            taskIds.toSet().size != taskIds.size ||
            subtaskIds.toSet().size != subtaskIds.size ||
            templateIds.toSet().size != templateIds.size ||
            templateTaskIds.toSet().size != templateTaskIds.size ||
            templateSubtaskIds.toSet().size != templateSubtaskIds.size
        ) {
            return BackupValidationResult.Invalid("备份中存在重复的实体 ID，已拒绝导入。")
        }
        if (payload.tasks.any { it.recurrenceSeriesId?.isBlank() == true || it.recurrenceOccurrenceIndex < 0 } ||
            payload.subtasks.any { it.recurrenceSeriesId?.isBlank() == true || it.recurrenceOccurrenceIndex < 0 } ||
            hasDuplicateOccurrenceKeys(payload.tasks.map { it.recurrenceSeriesId to it.recurrenceOccurrenceIndex }) ||
            hasDuplicateOccurrenceKeys(payload.subtasks.map { it.recurrenceSeriesId to it.recurrenceOccurrenceIndex })
        ) {
            return BackupValidationResult.Invalid("备份中存在重复或无效的重复任务期次，已拒绝导入。")
        }

        val groupIdSet = groupIds.toSet()
        val listIdSet = listIds.toSet()
        val taskIdSet = taskIds.toSet()
        val templateIdSet = templateIds.toSet()
        val templateTaskIdSet = templateTaskIds.toSet()

        if (payload.lists.any { it.groupId !in groupIdSet }) {
            return BackupValidationResult.Invalid("引用完整性校验失败：存在缺少上级分组的清单。")
        }
        if (payload.tasks.any { it.listId !in listIdSet }) {
            return BackupValidationResult.Invalid("引用完整性校验失败：存在缺少上级清单的任务。")
        }
        if (payload.subtasks.any { it.taskId !in taskIdSet }) {
            return BackupValidationResult.Invalid("引用完整性校验失败：存在缺少上级任务的子任务。")
        }
        if (payload.workflowTemplateTasks.any { it.templateId !in templateIdSet }) {
            return BackupValidationResult.Invalid("引用完整性校验失败：存在缺少所属模板的流程步骤。")
        }
        if (payload.workflowTemplateSubtasks.any { it.templateTaskId !in templateTaskIdSet }) {
            return BackupValidationResult.Invalid("引用完整性校验失败：存在缺少所属步骤的模板子任务。")
        }

        if (payload.groups.any { it.name.isBlank() } ||
            payload.lists.any { it.title.isBlank() } ||
            payload.tasks.any { it.title.isBlank() } ||
            payload.subtasks.any { it.title.isBlank() } ||
            payload.workflowTemplates.any { it.name.isBlank() } ||
            payload.workflowTemplateTasks.any { it.title.isBlank() } ||
            payload.workflowTemplateSubtasks.any { it.title.isBlank() }
        ) {
            return BackupValidationResult.Invalid("备份中存在标题为空的记录，已拒绝导入。")
        }

        val templateDao = database.workflowTemplateDao()
        val existingGroupIds = database.groupDao().getAllGroupsSync().map { it.id }.toSet()
        val existingListIds = database.caseListDao().getAllListsSync().map { it.id }.toSet()
        val existingTaskRows = database.taskDao().getAllTasksSync()
        val existingSubtaskRows = database.subtaskDao().getAllSubtasksSync()
        val existingTaskIds = existingTaskRows.map { it.id }.toSet()
        val existingSubtaskIds = existingSubtaskRows.map { it.id }.toSet()
        val existingTaskOccurrences = existingTaskRows
            .mapNotNull { task -> task.recurrenceSeriesId?.let { it to task.recurrenceOccurrenceIndex } }
            .toSet()
        val existingSubtaskOccurrences = existingSubtaskRows
            .mapNotNull { subtask -> subtask.recurrenceSeriesId?.let { it to subtask.recurrenceOccurrenceIndex } }
            .toSet()
        val existingTemplateIds = templateDao.getAllTemplatesSync().map { it.id }.toSet()
        val existingTemplateTaskIds = templateDao.getAllTemplateTasksSync().map { it.id }.toSet()
        val existingTemplateSubtaskIds = templateDao.getAllTemplateSubtasksSync().map { it.id }.toSet()

        val conflicts = groupIds.count { it in existingGroupIds } +
            listIds.count { it in existingListIds } +
            taskIds.count { it in existingTaskIds } +
            subtaskIds.count { it in existingSubtaskIds } +
            templateIds.count { it in existingTemplateIds } +
            templateTaskIds.count { it in existingTemplateTaskIds } +
            templateSubtaskIds.count { it in existingTemplateSubtaskIds }
        val validIncomingGroupIds = existingGroupIds + payload.groups
            .filter { it.id !in existingGroupIds }
            .map { it.id }
        val validIncomingListIds = existingListIds + payload.lists
            .filter { it.id !in existingListIds && it.groupId in validIncomingGroupIds }
            .map { it.id }
        val occurrenceConflictTaskIds = payload.tasks
            .filter { it.id !in existingTaskIds && it.listId in validIncomingListIds }
            .filter { task ->
                task.recurrenceSeriesId?.let { (it to task.recurrenceOccurrenceIndex) in existingTaskOccurrences } == true
            }
            .map { it.id }
            .toSet()
        val validIncomingTaskIds = existingTaskIds + payload.tasks
            .filter { it.id !in existingTaskIds && it.listId in validIncomingListIds && it.id !in occurrenceConflictTaskIds }
            .map { it.id }
        val recurrenceOccurrenceConflicts = occurrenceConflictTaskIds.size + payload.subtasks.count { subtask ->
            subtask.id !in existingSubtaskIds && subtask.taskId in validIncomingTaskIds &&
                subtask.recurrenceSeriesId?.let {
                    (it to subtask.recurrenceOccurrenceIndex) in existingSubtaskOccurrences
                } == true
        }

        return BackupValidationResult.Valid(
            BackupPreview(
                document = doc,
                groupCount = payload.groups.size,
                listCount = payload.lists.size,
                taskCount = payload.tasks.size,
                subtaskCount = payload.subtasks.size,
                conflictingIdsCount = conflicts,
                workflowTemplateCount = payload.workflowTemplates.size,
                recurrenceOccurrenceConflictsCount = recurrenceOccurrenceConflicts
            )
        )
    }

    suspend fun importBackup(document: BackupDocument, mode: ImportMode): BackupImportSummary {
        val payload = normalizeLegacyBackupPayload(document)
        require(
            payload.tasks.none { it.recurrenceSeriesId?.isBlank() == true || it.recurrenceOccurrenceIndex < 0 } &&
                payload.subtasks.none { it.recurrenceSeriesId?.isBlank() == true || it.recurrenceOccurrenceIndex < 0 } &&
                !hasDuplicateOccurrenceKeys(payload.tasks.map { it.recurrenceSeriesId to it.recurrenceOccurrenceIndex }) &&
                !hasDuplicateOccurrenceKeys(payload.subtasks.map { it.recurrenceSeriesId to it.recurrenceOccurrenceIndex })
        ) { "备份中存在重复或无效的重复任务期次，已拒绝导入。" }
        val prefsSnapshot = if (mode == ImportMode.REPLACE_ALL && snapshotDir != null) {
            preferencesRepository?.preferences?.first()?.toBackupSnapshot()
        } else {
            null
        }
        val snapshotExportedAt = clock()

        val summary = database.withTransaction {
            if (mode == ImportMode.REPLACE_ALL && snapshotDir != null) {
                val safetySnapshot = buildConsistentSnapshotInTx(
                    prefsSnapshot = prefsSnapshot,
                    exportedAt = snapshotExportedAt,
                    backupTrigger = "PRE_RESTORE_SAFETY"
                ).rawJson
                val snapshotFile = File(snapshotDir, "monitum_pre_restore_snapshot.json")
                val tempSnapshotFile = File(snapshotDir, "monitum_pre_restore_snapshot.json.tmp")
                try {
                    tempSnapshotFile.writeText(safetySnapshot)
                    check(tempSnapshotFile.renameTo(snapshotFile)) {
                        "无法提交恢复前安全快照。"
                    }
                } finally {
                    if (tempSnapshotFile.exists()) tempSnapshotFile.delete()
                }
            }
            val groupDao = database.groupDao()
            val listDao = database.caseListDao()
            val taskDao = database.taskDao()
            val subtaskDao = database.subtaskDao()
            val reminderDao = database.scheduledReminderDao()
            val templateDao = database.workflowTemplateDao()

            when (mode) {
                ImportMode.REPLACE_ALL -> {
                    reminderDao.deleteAll()
                    subtaskDao.deleteAllSubtasks()
                    taskDao.deleteAllTasks()
                    listDao.deleteAllLists()
                    groupDao.deleteAllGroups()
                    templateDao.deleteAllTemplateSubtasks()
                    templateDao.deleteAllTemplateTasks()
                    templateDao.deleteAllTemplates()

                    groupDao.upsertGroups(payload.groups.map { it.toEntity() })
                    listDao.upsertLists(payload.lists.map { it.toEntity() })
                    taskDao.upsertTasks(payload.tasks.map { it.toEntity() })
                    subtaskDao.upsertSubtasks(payload.subtasks.map { it.toEntity() })
                    templateDao.upsertTemplates(payload.workflowTemplates.map { it.toEntity() })
                    templateDao.upsertTemplateTasks(payload.workflowTemplateTasks.map { it.toEntity() })
                    templateDao.upsertTemplateSubtasks(payload.workflowTemplateSubtasks.map { it.toEntity() })

                    BackupImportSummary(
                        mode = mode,
                        importedGroups = payload.groups.size,
                        importedLists = payload.lists.size,
                        importedTasks = payload.tasks.size,
                        importedSubtasks = payload.subtasks.size,
                        importedWorkflowTemplates = payload.workflowTemplates.size
                    )
                }

                ImportMode.MERGE_KEEP_EXISTING -> {
                    val existingGroups = groupDao.getAllGroupsSync().map { it.id }.toSet()
                    val existingLists = listDao.getAllListsSync().map { it.id }.toSet()
                    val existingTaskRows = taskDao.getAllTasksSync()
                    val existingSubtaskRows = subtaskDao.getAllSubtasksSync()
                    val existingTasks = existingTaskRows.map { it.id }.toSet()
                    val existingSubtasks = existingSubtaskRows.map { it.id }.toSet()
                    val existingTaskOccurrences = existingTaskRows
                        .mapNotNull { task -> task.recurrenceSeriesId?.let { it to task.recurrenceOccurrenceIndex } }
                        .toSet()
                    val existingSubtaskOccurrences = existingSubtaskRows
                        .mapNotNull { subtask -> subtask.recurrenceSeriesId?.let { it to subtask.recurrenceOccurrenceIndex } }
                        .toSet()
                    val existingTemplates = templateDao.getAllTemplatesSync().map { it.id }.toSet()
                    val existingTemplateTasks = templateDao.getAllTemplateTasksSync().map { it.id }.toSet()
                    val existingTemplateSubtasks = templateDao.getAllTemplateSubtasksSync().map { it.id }.toSet()

                    val newGroups = payload.groups.filter { it.id !in existingGroups }.map { it.toEntity() }
                    val validGroupIds = existingGroups + newGroups.map { it.id }

                    val newLists = payload.lists
                        .filter { it.id !in existingLists && it.groupId in validGroupIds }
                        .map { it.toEntity() }
                    val validListIds = existingLists + newLists.map { it.id }

                    val taskCandidates = payload.tasks.filter { it.id !in existingTasks && it.listId in validListIds }
                    val conflictingTaskOccurrences = taskCandidates.filter { task ->
                        task.recurrenceSeriesId?.let {
                            (it to task.recurrenceOccurrenceIndex) in existingTaskOccurrences
                        } == true
                    }
                    val newTasks = taskCandidates
                        .filterNot { it in conflictingTaskOccurrences }
                        .map { it.toEntity() }
                    val validTaskIds = existingTasks + newTasks.map { it.id }

                    val subtaskCandidates = payload.subtasks
                        .filter { it.id !in existingSubtasks && it.taskId in validTaskIds }
                    val conflictingSubtaskOccurrences = subtaskCandidates.filter { subtask ->
                        subtask.recurrenceSeriesId?.let {
                            (it to subtask.recurrenceOccurrenceIndex) in existingSubtaskOccurrences
                        } == true
                    }
                    val newSubtasks = subtaskCandidates
                        .filterNot { it in conflictingSubtaskOccurrences }
                        .map { it.toEntity() }
                    val skippedRecurrenceOccurrences =
                        conflictingTaskOccurrences.size + conflictingSubtaskOccurrences.size

                    val newTemplates = payload.workflowTemplates
                        .filter { it.id !in existingTemplates }
                        .map { it.toEntity() }
                    val validTemplateIds = existingTemplates + newTemplates.map { it.id }

                    val newTemplateTasks = payload.workflowTemplateTasks
                        .filter { it.id !in existingTemplateTasks && it.templateId in validTemplateIds }
                        .map { it.toEntity() }
                    val validTemplateTaskIds = existingTemplateTasks + newTemplateTasks.map { it.id }

                    val newTemplateSubtasks = payload.workflowTemplateSubtasks
                        .filter { it.id !in existingTemplateSubtasks && it.templateTaskId in validTemplateTaskIds }
                        .map { it.toEntity() }

                    if (newGroups.isNotEmpty()) groupDao.upsertGroups(newGroups)
                    if (newLists.isNotEmpty()) listDao.upsertLists(newLists)
                    if (newTasks.isNotEmpty()) taskDao.upsertTasks(newTasks)
                    if (newSubtasks.isNotEmpty()) subtaskDao.upsertSubtasks(newSubtasks)
                    if (newTemplates.isNotEmpty()) templateDao.upsertTemplates(newTemplates)
                    if (newTemplateTasks.isNotEmpty()) templateDao.upsertTemplateTasks(newTemplateTasks)
                    if (newTemplateSubtasks.isNotEmpty()) templateDao.upsertTemplateSubtasks(newTemplateSubtasks)

                    BackupImportSummary(
                        mode = mode,
                        importedGroups = newGroups.size,
                        importedLists = newLists.size,
                        importedTasks = newTasks.size,
                        importedSubtasks = newSubtasks.size,
                        importedWorkflowTemplates = newTemplates.size,
                        skippedRecurrenceOccurrences = skippedRecurrenceOccurrences
                    )
                }
            }
        }

        if (mode == ImportMode.REPLACE_ALL) {
            val now = clock()
            database.withTransaction {
                database.backupSyncDao().resetAfterRestore(document.dataRevision, now)
            }
        }

        if (mode == ImportMode.REPLACE_ALL && preferencesRepository != null) {
            payload.preferencesSnapshot?.let { snapshot ->
                runCatching {
                    TerminologyMode.valueOf(snapshot.terminologyMode)
                }.getOrNull()?.let { preferencesRepository.setTerminologyMode(it, notifyBackup = false) }
                runCatching {
                    ThemeMode.valueOf(snapshot.themeMode)
                }.getOrNull()?.let { preferencesRepository.setThemeMode(it, notifyBackup = false) }
                snapshot.colorTheme
                    ?.let { raw -> runCatching { ColorThemePalette.valueOf(raw) }.getOrNull() }
                    ?.let { palette -> preferencesRepository.setColorTheme(palette, notifyBackup = false) }
                preferencesRepository.setUseDynamicColor(snapshot.useDynamicColor, notifyBackup = false)
                runCatching {
                    AppLanguage.valueOf(snapshot.appLanguage)
                }.getOrNull()?.let { preferencesRepository.setAppLanguage(it, notifyBackup = false) }
                preferencesRepository.setDueDateReminder(
                    snapshot.dueDateReminderEnabled,
                    snapshot.dueDateReminderHour,
                    snapshot.dueDateReminderMinute,
                    notifyBackup = false
                )
                preferencesRepository.setSnoozeMinutes(snapshot.snoozeMinutes, notifyBackup = false)
            }
        }

        reminderSyncHook?.onReconcileAll()
        MonitumLogger.d(
            "backup_imported",
            "mode=${mode.name},groups=${summary.importedGroups},lists=${summary.importedLists},tasks=${summary.importedTasks}"
        )
        return summary
    }
}

/**
 * Earlier backup schemas stored repeating rules on one mutable row and did not checksum the
 * independent-occurrence metadata. Rebuild that metadata from the checksummed legacy fields.
 */
internal fun normalizeLegacyBackupPayload(document: BackupDocument): BackupPayload {
    val payload = document.payload
    if (document.schemaVersion >= BackupManager.CURRENT_SCHEMA_VERSION) return payload

    val preferences = payload.preferencesSnapshot
    val reminderHour = preferences?.dueDateReminderHour ?: 9
    val reminderMinute = preferences?.dueDateReminderMinute ?: 0
    return payload.copy(
        tasks = payload.tasks.map { it.normalizeLegacyOccurrence(reminderHour, reminderMinute) },
        subtasks = payload.subtasks.map { it.normalizeLegacyOccurrence(reminderHour, reminderMinute) }
    )
}

private fun BackupTask.normalizeLegacyOccurrence(reminderHour: Int, reminderMinute: Int): BackupTask {
    val entity = toEntity()
    val rule = entity.toRecurrenceRule()
    if (!rule.isRepeating) {
        return copy(
            recurrenceSeriesId = null,
            recurrenceOccurrenceIndex = 0,
            recurrenceAnchorAt = null,
            occurrenceScheduledAt = null
        )
    }

    val zoneId = rule.timezoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
        ?: ZoneId.systemDefault()
    val anchorAt = reminderAt ?: DateTimeUtils.computeDueDateReminderEpochMillis(
        dueDate = dueDate,
        hour = reminderHour,
        minute = reminderMinute,
        zoneId = zoneId
    )
    val currentIndex = recurrenceOccurrenceCount.coerceAtLeast(0)
    val scheduledAt = anchorAt?.let { anchor ->
        RecurrenceCalculator.computeOccurrenceAtIndex(
            rule = rule,
            seriesAnchorMillis = anchor,
            occurrenceIndex = currentIndex,
            zoneId = zoneId
        )
    }
    val shiftedDueDate = shiftLegacyDueDate(dueDate, anchorAt, scheduledAt, zoneId)

    return copy(
        dueDate = shiftedDueDate,
        recurrenceSeriesId = id,
        recurrenceOccurrenceIndex = currentIndex,
        recurrenceAnchorAt = anchorAt,
        occurrenceScheduledAt = scheduledAt
    )
}

private fun BackupSubtask.normalizeLegacyOccurrence(reminderHour: Int, reminderMinute: Int): BackupSubtask {
    val entity = toEntity()
    val rule = entity.toRecurrenceRule()
    if (!rule.isRepeating) {
        return copy(
            recurrenceSeriesId = null,
            recurrenceOccurrenceIndex = 0,
            recurrenceAnchorAt = null,
            occurrenceScheduledAt = null
        )
    }

    val zoneId = rule.timezoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
        ?: ZoneId.systemDefault()
    val anchorAt = reminderAt ?: DateTimeUtils.computeDueDateReminderEpochMillis(
        dueDate = dueDate,
        hour = reminderHour,
        minute = reminderMinute,
        zoneId = zoneId
    )
    val currentIndex = recurrenceOccurrenceCount.coerceAtLeast(0)
    val scheduledAt = anchorAt?.let { anchor ->
        RecurrenceCalculator.computeOccurrenceAtIndex(
            rule = rule,
            seriesAnchorMillis = anchor,
            occurrenceIndex = currentIndex,
            zoneId = zoneId
        )
    }
    val shiftedDueDate = shiftLegacyDueDate(dueDate, anchorAt, scheduledAt, zoneId)

    return copy(
        dueDate = shiftedDueDate,
        recurrenceSeriesId = id,
        recurrenceOccurrenceIndex = currentIndex,
        recurrenceAnchorAt = anchorAt,
        occurrenceScheduledAt = scheduledAt
    )
}

private fun shiftLegacyDueDate(
    dueDate: String?,
    anchorAt: Long?,
    scheduledAt: Long?,
    zoneId: ZoneId
): String? {
    val parsedDueDate = DateTimeUtils.parseIsoDate(dueDate) ?: return dueDate
    if (anchorAt == null || scheduledAt == null) return dueDate
    val anchorDate = Instant.ofEpochMilli(anchorAt).atZone(zoneId).toLocalDate()
    val occurrenceDate = Instant.ofEpochMilli(scheduledAt).atZone(zoneId).toLocalDate()
    val dueOffsetDays = ChronoUnit.DAYS.between(anchorDate, parsedDueDate)
    return occurrenceDate.plusDays(dueOffsetDays).toString()
}

private fun hasDuplicateOccurrenceKeys(keys: List<Pair<String?, Int>>): Boolean {
    val assignedKeys = keys.mapNotNull { (seriesId, occurrenceIndex) ->
        seriesId?.let { it to occurrenceIndex }
    }
    return assignedKeys.size != assignedKeys.toSet().size
}

private fun BackupTask.toLegacyRecurrenceTask() = V2BackupTask(
    id = id,
    listId = listId,
    title = title,
    description = description,
    dueDate = dueDate,
    reminderAt = reminderAt,
    snoozedUntil = snoozedUntil,
    priority = priority,
    isCompleted = isCompleted,
    completedAt = completedAt,
    myDayDate = myDayDate,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
    recurrenceType = recurrenceType,
    recurrenceInterval = recurrenceInterval,
    recurrenceUnit = recurrenceUnit,
    recurrenceWeekdays = recurrenceWeekdays,
    recurrenceEndType = recurrenceEndType,
    recurrenceEndDate = recurrenceEndDate,
    recurrenceMaxOccurrences = recurrenceMaxOccurrences,
    recurrenceOccurrenceCount = recurrenceOccurrenceCount,
    recurrenceTimezone = recurrenceTimezone
)

private fun BackupSubtask.toLegacyRecurrenceSubtask() = V2BackupSubtask(
    id = id,
    taskId = taskId,
    title = title,
    isCompleted = isCompleted,
    completedAt = completedAt,
    dueDate = dueDate,
    reminderAt = reminderAt,
    snoozedUntil = snoozedUntil,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
    recurrenceType = recurrenceType,
    recurrenceInterval = recurrenceInterval,
    recurrenceUnit = recurrenceUnit,
    recurrenceWeekdays = recurrenceWeekdays,
    recurrenceEndType = recurrenceEndType,
    recurrenceEndDate = recurrenceEndDate,
    recurrenceMaxOccurrences = recurrenceMaxOccurrences,
    recurrenceOccurrenceCount = recurrenceOccurrenceCount,
    recurrenceTimezone = recurrenceTimezone
)

@Serializable
private data class V1BackupGroup(
    val id: String,
    val name: String,
    val colorHex: Long,
    val iconKey: String,
    val sortOrder: Int,
    val isExpanded: Boolean,
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
private data class V1BackupList(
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
    val deletedAt: Long? = null
)

@Serializable
private data class V1BackupTask(
    val id: String,
    val listId: String,
    val title: String,
    val description: String = "",
    val dueDate: String? = null,
    val reminderAt: Long? = null,
    val snoozedUntil: Long? = null,
    val priority: Int = 1,
    val isCompleted: Boolean = false,
    val completedAt: Long? = null,
    val myDayDate: String? = null,
    val sortOrder: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null
)

@Serializable
private data class V1BackupSubtask(
    val id: String,
    val taskId: String,
    val title: String,
    val isCompleted: Boolean = false,
    val completedAt: Long? = null,
    val dueDate: String? = null,
    val reminderAt: Long? = null,
    val snoozedUntil: Long? = null,
    val sortOrder: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null
)

@Serializable
private data class V1BackupPayload(
    val groups: List<V1BackupGroup>,
    val lists: List<V1BackupList>,
    val tasks: List<V1BackupTask>,
    val subtasks: List<V1BackupSubtask>
)

@Serializable
private data class V2BackupList(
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

private fun BackupList.toV2List() = V2BackupList(
    id = id,
    groupId = groupId,
    title = title,
    description = description,
    notes = notes,
    colorHex = colorHex,
    iconKey = iconKey,
    isArchived = isArchived,
    archivedAt = archivedAt,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
    isSystem = isSystem
)

@Serializable
private data class V2BackupTask(
    val id: String,
    val listId: String,
    val title: String,
    val description: String = "",
    val dueDate: String? = null,
    val reminderAt: Long? = null,
    val snoozedUntil: Long? = null,
    val priority: Int = 1,
    val isCompleted: Boolean = false,
    val completedAt: Long? = null,
    val myDayDate: String? = null,
    val sortOrder: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val recurrenceType: String = "NONE",
    val recurrenceInterval: Int = 1,
    val recurrenceUnit: String = "DAYS",
    val recurrenceWeekdays: String = "",
    val recurrenceEndType: String = "NEVER",
    val recurrenceEndDate: String? = null,
    val recurrenceMaxOccurrences: Int? = null,
    val recurrenceOccurrenceCount: Int = 0,
    val recurrenceTimezone: String? = null
)

@Serializable
private data class V2BackupSubtask(
    val id: String,
    val taskId: String,
    val title: String,
    val isCompleted: Boolean = false,
    val completedAt: Long? = null,
    val dueDate: String? = null,
    val reminderAt: Long? = null,
    val snoozedUntil: Long? = null,
    val sortOrder: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val recurrenceType: String = "NONE",
    val recurrenceInterval: Int = 1,
    val recurrenceUnit: String = "DAYS",
    val recurrenceWeekdays: String = "",
    val recurrenceEndType: String = "NEVER",
    val recurrenceEndDate: String? = null,
    val recurrenceMaxOccurrences: Int? = null,
    val recurrenceOccurrenceCount: Int = 0,
    val recurrenceTimezone: String? = null
)

@Serializable
private data class V2BackupPayload(
    val groups: List<BackupGroup>,
    val lists: List<V2BackupList>,
    val tasks: List<V2BackupTask>,
    val subtasks: List<V2BackupSubtask>,
    val preferencesSnapshot: BackupPreferencesSnapshot? = null
)

@Serializable
private data class LegacyV2BackupPreferencesSnapshot(
    val terminologyMode: String = TerminologyMode.GENERAL.name,
    val themeMode: String = ThemeMode.SYSTEM.name,
    val useDynamicColor: Boolean = false,
    val appLanguage: String = AppLanguage.ZH_CN.name,
    val dueDateReminderEnabled: Boolean = true,
    val dueDateReminderHour: Int = 9,
    val dueDateReminderMinute: Int = 0,
    val snoozeMinutes: Int = 15
)

@Serializable
private data class LegacyV2BackupPayload(
    val groups: List<BackupGroup>,
    val lists: List<V2BackupList>,
    val tasks: List<V2BackupTask>,
    val subtasks: List<V2BackupSubtask>,
    val preferencesSnapshot: LegacyV2BackupPreferencesSnapshot? = null
)

@Serializable
private data class V3BackupPayload(
    val groups: List<BackupGroup>,
    val lists: List<BackupList>,
    val tasks: List<V2BackupTask>,
    val subtasks: List<V2BackupSubtask>,
    val preferencesSnapshot: BackupPreferencesSnapshot? = null,
    val workflowTemplates: List<BackupWorkflowTemplate> = emptyList(),
    val workflowTemplateTasks: List<BackupWorkflowTemplateTask> = emptyList(),
    val workflowTemplateSubtasks: List<BackupWorkflowTemplateSubtask> = emptyList()
)
