package com.monitum.app

import com.monitum.app.data.backup.BackupGroup
import com.monitum.app.data.backup.BackupDocument
import com.monitum.app.data.backup.BackupManager
import com.monitum.app.data.backup.BackupPayload
import com.monitum.app.data.backup.BackupSubtask
import com.monitum.app.data.backup.BackupTask
import com.monitum.app.data.backup.BackupWorkflowTemplate
import com.monitum.app.data.backup.normalizeLegacyBackupPayload
import com.monitum.app.data.backup.toBackup
import com.monitum.app.data.backup.toEntity
import com.monitum.app.data.local.entity.SubtaskEntity
import com.monitum.app.data.local.entity.TaskEntity
import com.monitum.app.reminder.RecurrenceCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class BackupModelsTest {
    @Test
    fun schemaVersion_isV4() {
        assertEquals(4, BackupManager.CURRENT_SCHEMA_VERSION)
    }

    @Test
    fun computePayloadChecksum_isDeterministicAndDetectsChanges() {
        val g = BackupGroup("g1", "待开庭", 0xFF1E3A5FL, "gavel", 0, true, 100L, 100L)
        val tpl = BackupWorkflowTemplate("tpl1", "民事诉讼", "说明", 1, 0, false, null, 100L, 100L)
        val p1 = BackupPayload(listOf(g), emptyList(), emptyList(), emptyList(), workflowTemplates = listOf(tpl))
        val p2 = BackupPayload(listOf(g.copy(name = "已结案")), emptyList(), emptyList(), emptyList(), workflowTemplates = listOf(tpl))
        val p3 = BackupPayload(listOf(g), emptyList(), emptyList(), emptyList(), workflowTemplates = listOf(tpl.copy(name = "劳动仲裁")))

        val h1a = BackupManager.computePayloadChecksum(p1)
        val h1b = BackupManager.computePayloadChecksum(p1)
        val h2 = BackupManager.computePayloadChecksum(p2)
        val h3 = BackupManager.computePayloadChecksum(p3)

        assertEquals(64, h1a.length)
        assertEquals(h1a, h1b)
        assertNotEquals(h1a, h2)
        assertNotEquals(h1a, h3)
    }

    @Test
    fun recurringOccurrenceMetadata_roundTripsThroughBackupMappings() {
        val task = TaskEntity(
            id = "task-2",
            listId = "list-1",
            title = "每周跟进",
            createdAt = 100L,
            updatedAt = 200L,
            recurrenceSeriesId = "series-task",
            recurrenceOccurrenceIndex = 2,
            recurrenceAnchorAt = 1_700_000_000_000L,
            occurrenceScheduledAt = 1_700_604_800_000L
        )
        val subtask = SubtaskEntity(
            id = "subtask-2",
            taskId = task.id,
            title = "每周整理",
            createdAt = 100L,
            updatedAt = 200L,
            recurrenceSeriesId = "series-subtask",
            recurrenceOccurrenceIndex = 3,
            recurrenceAnchorAt = 1_700_000_000_000L,
            occurrenceScheduledAt = 1_700_604_800_000L
        )

        assertEquals(task, task.toBackup().toEntity())
        assertEquals(subtask, subtask.toBackup().toEntity())
    }

    @Test
    fun computePayloadChecksum_includesRecurringOccurrenceMetadata() {
        val task = com.monitum.app.data.backup.BackupTask(
            id = "task-1",
            listId = "list-1",
            title = "每周跟进",
            createdAt = 100L,
            updatedAt = 100L
        )
        val payload = BackupPayload(emptyList(), emptyList(), listOf(task), emptyList())
        val nextOccurrence = payload.copy(
            tasks = listOf(
                task.copy(
                    recurrenceSeriesId = "series-1",
                    recurrenceOccurrenceIndex = 1,
                    recurrenceAnchorAt = 1_700_000_000_000L,
                    occurrenceScheduledAt = 1_700_604_800_000L
                )
            )
        )

        assertNotEquals(
            BackupManager.computePayloadChecksum(payload),
            BackupManager.computePayloadChecksum(nextOccurrence)
        )
    }

    @Test
    fun legacyBackupNormalization_rebuildsRecurringOccurrenceMetadata() {
        val anchorAt = java.time.Instant.parse("2025-01-01T09:00:00Z").toEpochMilli()
        val recurringTask = BackupTask(
            id = "legacy-task",
            listId = "list-1",
            title = "旧版重复任务",
            createdAt = 100L,
            updatedAt = 100L,
            reminderAt = anchorAt,
            recurrenceType = "DAILY",
            recurrenceOccurrenceCount = 2,
            recurrenceTimezone = "UTC",
            recurrenceSeriesId = "untrusted-series",
            recurrenceOccurrenceIndex = 99,
            recurrenceAnchorAt = 1L,
            occurrenceScheduledAt = 2L
        )
        val nonRecurringTask = recurringTask.copy(
            id = "ordinary-task",
            recurrenceType = "NONE",
            recurrenceOccurrenceCount = 0
        )
        val recurringSubtask = BackupSubtask(
            id = "legacy-subtask",
            taskId = "legacy-task",
            title = "旧版重复子任务",
            createdAt = 100L,
            updatedAt = 100L,
            reminderAt = anchorAt,
            recurrenceType = "DAILY",
            recurrenceOccurrenceCount = 1,
            recurrenceTimezone = "UTC",
            recurrenceSeriesId = "untrusted-subtask-series",
            recurrenceOccurrenceIndex = 99,
            recurrenceAnchorAt = 1L,
            occurrenceScheduledAt = 2L
        )
        val payload = BackupPayload(
            groups = emptyList(),
            lists = emptyList(),
            tasks = listOf(recurringTask, nonRecurringTask),
            subtasks = listOf(recurringSubtask)
        )
        val document = BackupDocument(
            schemaVersion = 3,
            exportedAt = 200L,
            appVersion = "1.7.1",
            checksumSha256 = "legacy-checksum",
            payload = payload
        )

        val normalized = normalizeLegacyBackupPayload(document)

        assertEquals("legacy-task", normalized.tasks[0].recurrenceSeriesId)
        assertEquals(2, normalized.tasks[0].recurrenceOccurrenceIndex)
        assertEquals(anchorAt, normalized.tasks[0].recurrenceAnchorAt)
        assertEquals(anchorAt + 2L * 24L * 60L * 60L * 1000L, normalized.tasks[0].occurrenceScheduledAt)
        assertEquals(null, normalized.tasks[1].recurrenceSeriesId)
        assertEquals(0, normalized.tasks[1].recurrenceOccurrenceIndex)
        assertEquals(null, normalized.tasks[1].recurrenceAnchorAt)
        assertEquals(null, normalized.tasks[1].occurrenceScheduledAt)
        assertEquals("legacy-subtask", normalized.subtasks[0].recurrenceSeriesId)
        assertEquals(1, normalized.subtasks[0].recurrenceOccurrenceIndex)
        assertEquals(anchorAt, normalized.subtasks[0].recurrenceAnchorAt)
        assertEquals(anchorAt + 24L * 60L * 60L * 1000L, normalized.subtasks[0].occurrenceScheduledAt)
    }

    @Test
    fun currentSchemaBackupNormalization_preservesChecksummedOccurrenceMetadata() {
        val task = BackupTask(
            id = "task-current",
            listId = "list-1",
            title = "当前版重复任务",
            createdAt = 100L,
            updatedAt = 100L,
            recurrenceType = "DAILY",
            recurrenceSeriesId = "series-current",
            recurrenceOccurrenceIndex = 4,
            recurrenceAnchorAt = 1_700_000_000_000L,
            occurrenceScheduledAt = 1_700_345_600_000L
        )
        val payload = BackupPayload(emptyList(), emptyList(), listOf(task), emptyList())
        val document = BackupDocument(4, 200L, "1.7.2", "checksum", payload)

        assertEquals(payload, normalizeLegacyBackupPayload(document))
    }

    @Test
    fun legacyBackupNormalization_shiftsMonthEndDueDateToCurrentOccurrence() {
        val zoneId = java.time.ZoneId.of("UTC")
        val anchorAt = java.time.Instant.parse("2025-01-31T09:00:00Z").toEpochMilli()
        val task = BackupTask(
            id = "legacy-month-end-task",
            listId = "list-1",
            title = "月末重复任务",
            dueDate = "2025-01-31",
            reminderAt = anchorAt,
            recurrenceType = "MONTHLY",
            recurrenceOccurrenceCount = 1,
            recurrenceTimezone = "UTC",
            createdAt = 100L,
            updatedAt = 100L
        )
        val subtask = BackupSubtask(
            id = "legacy-month-end-subtask",
            taskId = task.id,
            title = "月末重复子任务",
            dueDate = "2025-01-31",
            reminderAt = anchorAt,
            recurrenceType = "MONTHLY",
            recurrenceOccurrenceCount = 1,
            recurrenceTimezone = "UTC",
            createdAt = 100L,
            updatedAt = 100L
        )
        val document = BackupDocument(
            schemaVersion = 3,
            exportedAt = 200L,
            appVersion = "1.7.1",
            checksumSha256 = "legacy-checksum",
            payload = BackupPayload(emptyList(), emptyList(), listOf(task), listOf(subtask))
        )

        val normalized = normalizeLegacyBackupPayload(document)
        val restoredTask = normalized.tasks.single()
        val restoredSubtask = normalized.subtasks.single()
        val february28At = java.time.Instant.parse("2025-02-28T09:00:00Z").toEpochMilli()
        val march31At = java.time.Instant.parse("2025-03-31T09:00:00Z").toEpochMilli()

        assertEquals("2025-02-28", restoredTask.dueDate)
        assertEquals(february28At, restoredTask.occurrenceScheduledAt)
        assertEquals("2025-02-28", restoredSubtask.dueDate)
        assertEquals(february28At, restoredSubtask.occurrenceScheduledAt)
        assertEquals(
            march31At,
            RecurrenceCalculator.computeNextTaskOccurrence(
                rule = restoredTask.toEntity().toRecurrenceRule(),
                seriesAnchorMillis = restoredTask.recurrenceAnchorAt!!,
                currentOccurrenceAtMillis = restoredTask.occurrenceScheduledAt!!,
                currentOccurrenceIndex = restoredTask.recurrenceOccurrenceIndex,
                completedAtMillis = restoredTask.occurrenceScheduledAt!!,
                zoneId = zoneId
            )
        )
    }
}
