package com.monitum.app.data.drive

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class RetentionDecision(
    val filesToKeep: List<DriveBackupFile>,
    val filesToDelete: List<DriveBackupFile>
)

/**
 * Smart multi-tier retention policy for `MONITUM Backups`:
 * 1. Always preserves the newest verified backup and [latestUploadedFileId].
 * 2. Preserves the newest backup per calendar day across the past [dailyRetentionDays] active days (default >= 14).
 * 3. Preserves recent manual & pre-destructive safety restore points separately (up to [maxManualSnapshots]).
 * 4. Never deletes the sole remaining valid backup.
 */
object BackupRetentionPolicy {
    const val DEFAULT_DAILY_RETENTION_DAYS = 14
    const val DEFAULT_MAX_MANUAL_SNAPSHOTS = 10

    fun selectFilesToKeepAndDelete(
        files: List<DriveBackupFile>,
        latestUploadedFileId: String? = null,
        dailyRetentionDays: Int = DEFAULT_DAILY_RETENTION_DAYS,
        maxManualSnapshots: Int = DEFAULT_MAX_MANUAL_SNAPSHOTS,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): RetentionDecision {
        if (files.size <= 1) {
            return RetentionDecision(filesToKeep = files, filesToDelete = emptyList())
        }

        val sorted = files.sortedByDescending { it.createdAtMillis }
        val keepIds = LinkedHashSet<String>()

        // Always keep newest and explicitly referenced latest upload.
        keepIds += sorted.first().id
        if (!latestUploadedFileId.isNullOrBlank() && sorted.any { it.id == latestUploadedFileId }) {
            keepIds += latestUploadedFileId
        }

        // Preserve manual and pre-restore / pre-destructive safety snapshots separately.
        sorted
            .filter {
                val trigger = DriveBackupNaming.parseTriggerKind(it.name)
                trigger == BackupTriggerKind.MANUAL || trigger == BackupTriggerKind.SAFETY
            }
            .take(maxManualSnapshots.coerceAtLeast(1))
            .forEach { keepIds += it.id }

        // Keep at least one latest snapshot per calendar day for the past N distinct days (default 14).
        val daysToKeep = dailyRetentionDays.coerceAtLeast(1)
        val seenDays = LinkedHashSet<LocalDate>()
        for (file in sorted) {
            val day = Instant.ofEpochMilli(file.createdAtMillis).atZone(zoneId).toLocalDate()
            if (seenDays.add(day)) {
                keepIds += file.id
                if (seenDays.size >= daysToKeep) {
                    break
                }
            }
        }

        val toKeep = sorted.filter { it.id in keepIds }
        val toDelete = sorted.filter { it.id !in keepIds }
        return RetentionDecision(filesToKeep = toKeep, filesToDelete = toDelete)
    }
}
