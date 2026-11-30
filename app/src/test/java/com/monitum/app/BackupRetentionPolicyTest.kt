package com.monitum.app

import com.monitum.app.data.drive.BackupRetentionPolicy
import com.monitum.app.data.drive.BackupTriggerKind
import com.monitum.app.data.drive.DriveBackupFile
import com.monitum.app.data.drive.DriveBackupNaming
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class BackupRetentionPolicyTest {

    private val zone = ZoneOffset.UTC

    private fun autoFile(id: String, dayOffset: Long, hour: Int): DriveBackupFile {
        val ts = LocalDate.of(2026, 11, 30)
            .minusDays(dayOffset)
            .atTime(hour, 0)
            .toInstant(zone)
            .toEpochMilli()
        return DriveBackupFile(
            id = id,
            name = DriveBackupNaming.formatBackupFileName(ts, BackupTriggerKind.AUTO, zone),
            sizeBytes = 2048L,
            createdAtMillis = ts
        )
    }

    private fun manualFile(id: String, dayOffset: Long): DriveBackupFile {
        val ts = LocalDate.of(2026, 11, 30)
            .minusDays(dayOffset)
            .atTime(12, 0)
            .toInstant(zone)
            .toEpochMilli()
        return DriveBackupFile(
            id = id,
            name = DriveBackupNaming.formatBackupFileName(ts, BackupTriggerKind.MANUAL, zone),
            sizeBytes = 2048L,
            createdAtMillis = ts
        )
    }

    @Test
    fun soleRemainingBackup_isNeverDeleted() {
        val single = listOf(autoFile("only", 30, 10))
        val decision = BackupRetentionPolicy.selectFilesToKeepAndDelete(single, latestUploadedFileId = "only", zoneId = zone)
        assertEquals(1, decision.filesToKeep.size)
        assertTrue(decision.filesToDelete.isEmpty())
    }

    @Test
    fun retains14DailySnapshots_plusLatestUpload_plusManualSnapshots_andPrunesDuplicates() {
        val files = mutableListOf<DriveBackupFile>()
        // Today (day 0) has 4 auto edits -> keep latest only (hour 18)
        files += autoFile("d0-1", 0, 9)
        files += autoFile("d0-2", 0, 11)
        files += autoFile("d0-3", 0, 14)
        files += autoFile("d0-latest", 0, 18)

        // Days 1..16 -> days 1..13 auto are inside 14-day window, days 14..16 are older
        for (d in 1L..16L) {
            files += autoFile("d$d", d, 16)
        }
        // Plus an older manual snapshot from day 20 that should be preserved separately
        files += manualFile("manual-old", 20)

        val decision = BackupRetentionPolicy.selectFilesToKeepAndDelete(
            files = files,
            latestUploadedFileId = "d0-latest",
            dailyRetentionDays = 14,
            zoneId = zone
        )

        val keepIds = decision.filesToKeep.map { it.id }.toSet()
        val deleteIds = decision.filesToDelete.map { it.id }.toSet()

        assertTrue("d0-latest" in keepIds)
        assertTrue("manual-old" in keepIds)
        assertFalse("d0-1" in keepIds)
        assertTrue("d0-1" in deleteIds)
        assertTrue("d13" in keepIds)
        assertTrue("d16" in deleteIds)
        assertEquals(15, keepIds.size) // 14 daily latest + 1 old manual snapshot
    }
}
