package com.monitum.app

import com.monitum.app.reminder.ReminderCandidate
import com.monitum.app.reminder.ReminderEntityType
import com.monitum.app.reminder.ReminderTimeCalculator
import com.monitum.app.reminder.TriggerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderTimeCalculatorTest {

    private fun baseCandidate(
        isDeleted: Boolean = false,
        isParentArchived: Boolean = false,
        isCompleted: Boolean = false,
        dueDate: String? = null,
        reminderAt: Long? = null,
        snoozedUntil: Long? = null,
        lastFiredAt: Long? = null
    ) = ReminderCandidate(
        id = "TASK:1",
        entityType = ReminderEntityType.TASK,
        entityId = "1",
        isDeleted = isDeleted,
        isParentArchived = isParentArchived,
        isCompleted = isCompleted,
        dueDate = dueDate,
        reminderAt = reminderAt,
        snoozedUntil = snoozedUntil,
        lastFiredAt = lastFiredAt
    )

    @Test
    fun completedDeletedOrArchived_neverSchedules() {
        val now = 1_000_000L
        assertNull(
            ReminderTimeCalculator.computeNextTrigger(
                baseCandidate(isCompleted = true, reminderAt = now + 60_000L),
                true, 9, 0, now
            )
        )
        assertNull(
            ReminderTimeCalculator.computeNextTrigger(
                baseCandidate(isDeleted = true, reminderAt = now + 60_000L),
                true, 9, 0, now
            )
        )
        assertNull(
            ReminderTimeCalculator.computeNextTrigger(
                baseCandidate(isParentArchived = true, reminderAt = now + 60_000L),
                true, 9, 0, now
            )
        )
    }

    @Test
    fun snoozeTakesPrecedenceOverExactAndDueDate() {
        val now = 1_000_000L
        val result = ReminderTimeCalculator.computeNextTrigger(
            baseCandidate(
                dueDate = "2026-12-01",
                reminderAt = now + 100_000L,
                snoozedUntil = now + 30_000L
            ),
            dueDateReminderEnabled = true,
            dueDateHour = 9,
            dueDateMinute = 0,
            nowMillis = now
        )
        assertNotNull(result)
        assertEquals(TriggerType.SNOOZE, result!!.triggerType)
        assertEquals(now + 30_000L, result.scheduleAtMillis)
    }

    @Test
    fun dueDateReminder_respectsTimezoneChange() {
        val shanghaiNow = LocalDateTime.of(2026, 11, 30, 7, 0)
            .atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()

        val shanghaiTrigger = ReminderTimeCalculator.computeNextTrigger(
            baseCandidate(dueDate = "2026-11-30"),
            dueDateReminderEnabled = true,
            dueDateHour = 9,
            dueDateMinute = 0,
            nowMillis = shanghaiNow,
            zoneId = ZoneId.of("Asia/Shanghai")
        )
        val tokyoTrigger = ReminderTimeCalculator.computeNextTrigger(
            baseCandidate(dueDate = "2026-11-30"),
            dueDateReminderEnabled = true,
            dueDateHour = 9,
            dueDateMinute = 0,
            nowMillis = shanghaiNow,
            zoneId = ZoneId.of("Asia/Tokyo")
        )
        assertNotNull(shanghaiTrigger)
        assertNotNull(tokyoTrigger)
        // Tokyo 09:00 is 1 hour earlier than Shanghai 09:00
        assertEquals(3_600_000L, shanghaiTrigger!!.scheduleAtMillis - tokyoTrigger!!.scheduleAtMillis)
    }

    @Test
    fun deduplication_ignoresAlreadyFiredTrigger() {
        val now = 2_000_000L
        val target = now + 60_000L
        assertNull(
            ReminderTimeCalculator.computeNextTrigger(
                baseCandidate(reminderAt = target, lastFiredAt = target),
                true, 9, 0, now
            )
        )
        assertTrue(ReminderTimeCalculator.shouldIgnoreDuplicateFire(target, target, now))
        assertFalse(ReminderTimeCalculator.shouldIgnoreDuplicateFire(null, target, now))
    }
}
