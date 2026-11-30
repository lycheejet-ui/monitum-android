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
import com.monitum.app.util.MonitumLogger
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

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
        const val CURRENT_SCHEMA_VERSION = 2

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
                lists = payload.lists,
                tasks = payload.tasks,
                subtasks = payload.subtasks,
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
        var snapshotRevision = 0L
        val payload = database.withTransaction {
            snapshotRevision = database.backupSyncDao().getSyncStateSync()?.currentRevision ?: 0L
            BackupPayload(
                groups = database.groupDao().getAllGroupsSync().map { it.toBackup() },
                lists = database.caseListDao().getAllListsSync().map { it.toBackup() },
                tasks = database.taskDao().getAllTasksSync().map { it.toBackup() },
                subtasks = database.subtaskDao().getAllSubtasksSync().map { it.toBackup() },
                preferencesSnapshot = prefsSnapshot
            )
        }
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
            "schema=$CURRENT_SCHEMA_VERSION,rev=$snapshotRevision,trigger=$backupTrigger,groups=${payload.groups.size},lists=${payload.lists.size},tasks=${payload.tasks.size},subtasks=${payload.subtasks.size}"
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
                conflictingIdsCount = 0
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

        val expectedChecksum = if (doc.schemaVersion == 1) {
            computeV1PayloadChecksum(doc.payload)
        } else {
            computePayloadChecksum(doc.payload)
        }
        val legacyV2Checksum = if (doc.schemaVersion == 2 && doc.payload.preferencesSnapshot?.colorTheme == null) {
            computeLegacyV2PayloadChecksumWithoutColorTheme(doc.payload)
        } else {
            null
        }
        if (!doc.checksumSha256.equals(expectedChecksum, ignoreCase = true) &&
            (legacyV2Checksum == null || !doc.checksumSha256.equals(legacyV2Checksum, ignoreCase = true))
        ) {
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
    val lists: List<BackupList>,
    val tasks: List<BackupTask>,
    val subtasks: List<BackupSubtask>,
    val preferencesSnapshot: LegacyV2BackupPreferencesSnapshot? = null
)
