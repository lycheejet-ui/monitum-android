package com.monitum.app

import com.monitum.app.data.local.entity.TaskPriority
import com.monitum.app.util.DateTimeUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class DomainUtilsTest {
    @Test
    fun taskPriority_roundTripsAllLevels() {
        assertEquals(TaskPriority.LOW, TaskPriority.fromLevel(0))
        assertEquals(TaskPriority.NORMAL, TaskPriority.fromLevel(1))
        assertEquals(TaskPriority.HIGH, TaskPriority.fromLevel(2))
        assertEquals(TaskPriority.URGENT, TaskPriority.fromLevel(3))
        assertEquals(TaskPriority.NORMAL, TaskPriority.fromLevel(99))
    }

    @Test
    fun dateTimeUtils_overdueAndReminderCalculation() {
        assertTrue(DateTimeUtils.isOverdueDate("2026-11-29", "2026-11-30"))
        assertFalse(DateTimeUtils.isOverdueDate("2026-11-30", "2026-11-30"))
        assertFalse(DateTimeUtils.isOverdueDate("2026-12-01", "2026-11-30"))
        assertFalse(DateTimeUtils.isOverdueDate(null, "2026-11-30"))

        val millis = DateTimeUtils.computeDueDateReminderEpochMillis(
            dueDate = "2026-11-30",
            hour = 9,
            minute = 0,
            zoneId = ZoneId.of("Asia/Shanghai")
        )
        assertNotNull(millis)
        assertNull(DateTimeUtils.computeDueDateReminderEpochMillis(null, 9, 0))
    }
}
