package com.monitum.app.data.backup

import android.content.Context
import androidx.room.withTransaction
import com.monitum.app.BuildConfig
import com.monitum.app.data.local.db.MonitumDatabase
import com.monitum.app.data.repository.ReminderSyncHook
import com.monitum.app.util.MonitumLogger
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

class BackupManager(
    private val database: MonitumDatabase,
    private val snapshotDir: File? = null,
    private val reminderSyncHook: ReminderSyncHook? = null,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    constructor(
        context: Context,
        database: MonitumDatabase,
        reminderSyncHook: ReminderSyncHook
    ) : this(
        database = database,
        snapshotDir = context.applicationContext.filesDir,
        reminderSyncHook = reminderSyncHook
    )

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1

        private val prettyJson = Json {
            prettyPrint = true
            encodeDefaults = true
            ignoreUnknownKeys = false
        }

        private val canonicalJson = Json {
            prettyPrint = false
            encodeDefaults = true
        }

        fun computePayloadChecksum(payload: BackupPayload): String {
            val serialized = canonicalJson.encodeToString(payload)
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(serialized.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }

    suspend fun exportBackupJson(): String {
        val payload = database.withTransaction {
            BackupPayload(
                groups = database.groupDao().getAllGroupsSync().map { it.toBackup() },
                lists = database.caseListDao().getAllListsSync().map { it.toBackup() },
                tasks = database.taskDao().getAllTasksSync().map { it.toBackup() },
                subtasks = database.subtaskDao().getAllSubtasksSync().map { it.toBackup() }
            )
        }
        val doc = BackupDocument(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            exportedAt = clock(),
            appVersion = BuildConfig.VERSION_NAME,
            checksumSha256 = computePayloadChecksum(payload),
            payload = payload
        )
        MonitumLogger.d(
            "backup_exported",
            "groups=${payload.groups.size},lists=${payload.lists.size},tasks=${payload.tasks.size},subtasks=${payload.subtasks.size}"
        )
        return prettyJson.encodeToString(doc)
    }

    suspend fun parseAndValidateBackup(rawJson: String): BackupValidationResult {
        val doc = runCatching { prettyJson.decodeFromString<BackupDocument>(rawJson) }
            .getOrElse {
                return BackupValidationResult.Invalid("备份文件格式无效，无法解析 JSON。")
            }

        if (doc.schemaVersion != CURRENT_SCHEMA_VERSION) {
            return BackupValidationResult.Invalid("不支持的备份版本（v${doc.schemaVersion}）。")
        }

        val expectedChecksum = computePayloadChecksum(doc.payload)
        if (!doc.checksumSha256.equals(expectedChecksum, ignoreCase = true)) {
            return BackupValidationResult.Invalid("备份文件校验和（SHA-256）不匹配，文件可能已损坏或被篡改。")
        }

        val payload = doc.payload
        val groupIds = payload.groups.map { it.id }
        val listIds = payload.lists.map { it.id }
        val taskIds = payload.tasks.map { it.id }
        val subtaskIds = payload.subtasks.map { it.id }

        if (groupIds.toSet().size != groupIds.size ||
            listIds.toSet().size != listIds.size ||
            taskIds.toSet().size != taskIds.size ||
            subtaskIds.toSet().size != subtaskIds.size
        ) {
            return BackupValidationResult.Invalid("备份中存在重复的实体 ID，已拒绝导入。")
        }

        val groupIdSet = groupIds.toSet()
        val listIdSet = listIds.toSet()
        val taskIdSet = taskIds.toSet()

        if (payload.lists.any { it.groupId !in groupIdSet }) {
            return BackupValidationResult.Invalid("引用完整性校验失败：存在缺少上级分组的清单。")
        }
        if (payload.tasks.any { it.listId !in listIdSet }) {
            return BackupValidationResult.Invalid("引用完整性校验失败：存在缺少上级清单的任务。")
        }
        if (payload.subtasks.any { it.taskId !in taskIdSet }) {
            return BackupValidationResult.Invalid("引用完整性校验失败：存在缺少上级任务的子任务。")
        }

        if (payload.groups.any { it.name.isBlank() } ||
            payload.lists.any { it.title.isBlank() } ||
            payload.tasks.any { it.title.isBlank() } ||
            payload.subtasks.any { it.title.isBlank() }
        ) {
            return BackupValidationResult.Invalid("备份中存在标题为空的记录，已拒绝导入。")
        }

        val existingGroupIds = database.groupDao().getAllGroupsSync().map { it.id }.toSet()
        val existingListIds = database.caseListDao().getAllListsSync().map { it.id }.toSet()
        val existingTaskIds = database.taskDao().getAllTasksSync().map { it.id }.toSet()
        val existingSubtaskIds = database.subtaskDao().getAllSubtasksSync().map { it.id }.toSet()

        val conflicts = groupIds.count { it in existingGroupIds } +
            listIds.count { it in existingListIds } +
            taskIds.count { it in existingTaskIds } +
            subtaskIds.count { it in existingSubtaskIds }

        return BackupValidationResult.Valid(
            BackupPreview(
                document = doc,
                groupCount = payload.groups.size,
                listCount = payload.lists.size,
                taskCount = payload.tasks.size,
                subtaskCount = payload.subtasks.size,
                conflictingIdsCount = conflicts
            )
        )
    }

    suspend fun importBackup(document: BackupDocument, mode: ImportMode): BackupImportSummary {
        val payload = document.payload

        if (mode == ImportMode.REPLACE_ALL && snapshotDir != null) {
            runCatching {
                val safetySnapshot = exportBackupJson()
                File(snapshotDir, "monitum_pre_restore_snapshot.json").writeText(safetySnapshot)
            }
        }

        val summary = database.withTransaction {
            val groupDao = database.groupDao()
            val listDao = database.caseListDao()
            val taskDao = database.taskDao()
            val subtaskDao = database.subtaskDao()
            val reminderDao = database.scheduledReminderDao()

            when (mode) {
                ImportMode.REPLACE_ALL -> {
                    reminderDao.deleteAll()
                    subtaskDao.deleteAllSubtasks()
                    taskDao.deleteAllTasks()
                    listDao.deleteAllLists()
                    groupDao.deleteAllGroups()

                    groupDao.upsertGroups(payload.groups.map { it.toEntity() })
                    listDao.upsertLists(payload.lists.map { it.toEntity() })
                    taskDao.upsertTasks(payload.tasks.map { it.toEntity() })
                    subtaskDao.upsertSubtasks(payload.subtasks.map { it.toEntity() })

                    BackupImportSummary(
                        mode = mode,
                        importedGroups = payload.groups.size,
                        importedLists = payload.lists.size,
                        importedTasks = payload.tasks.size,
                        importedSubtasks = payload.subtasks.size
                    )
                }

                ImportMode.MERGE_KEEP_EXISTING -> {
                    val existingGroups = groupDao.getAllGroupsSync().map { it.id }.toSet()
                    val existingLists = listDao.getAllListsSync().map { it.id }.toSet()
                    val existingTasks = taskDao.getAllTasksSync().map { it.id }.toSet()
                    val existingSubtasks = subtaskDao.getAllSubtasksSync().map { it.id }.toSet()

                    val newGroups = payload.groups.filter { it.id !in existingGroups }.map { it.toEntity() }
                    val validGroupIds = existingGroups + newGroups.map { it.id }

                    val newLists = payload.lists
                        .filter { it.id !in existingLists && it.groupId in validGroupIds }
                        .map { it.toEntity() }
                    val validListIds = existingLists + newLists.map { it.id }

                    val newTasks = payload.tasks
                        .filter { it.id !in existingTasks && it.listId in validListIds }
                        .map { it.toEntity() }
                    val validTaskIds = existingTasks + newTasks.map { it.id }

                    val newSubtasks = payload.subtasks
                        .filter { it.id !in existingSubtasks && it.taskId in validTaskIds }
                        .map { it.toEntity() }

                    if (newGroups.isNotEmpty()) groupDao.upsertGroups(newGroups)
                    if (newLists.isNotEmpty()) listDao.upsertLists(newLists)
                    if (newTasks.isNotEmpty()) taskDao.upsertTasks(newTasks)
                    if (newSubtasks.isNotEmpty()) subtaskDao.upsertSubtasks(newSubtasks)

                    BackupImportSummary(
                        mode = mode,
                        importedGroups = newGroups.size,
                        importedLists = newLists.size,
                        importedTasks = newTasks.size,
                        importedSubtasks = newSubtasks.size
                    )
                }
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
