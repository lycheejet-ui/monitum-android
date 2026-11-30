package com.monitum.app.util

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

object DateTimeUtils {
    const val TRASH_RETENTION_DAYS: Long = 30L

    private val isoDateFormatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val shortDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日")
    private val fullDateTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun todayIsoDate(zoneId: ZoneId = ZoneId.systemDefault()): String =
        LocalDate.now(zoneId).format(isoDateFormatter)

    fun tomorrowIsoDate(zoneId: ZoneId = ZoneId.systemDefault()): String =
        LocalDate.now(zoneId).plusDays(1).format(isoDateFormatter)

    fun plusDaysIsoDate(days: Long, zoneId: ZoneId = ZoneId.systemDefault()): String =
        LocalDate.now(zoneId).plusDays(days).format(isoDateFormatter)

    fun parseIsoDate(isoDate: String?): LocalDate? {
        if (isoDate.isNullOrBlank()) return null
        return runCatching { LocalDate.parse(isoDate, isoDateFormatter) }.getOrNull()
    }

    fun isOverdueDate(dueDate: String?, todayIso: String = todayIsoDate()): Boolean {
        val parsed = parseIsoDate(dueDate) ?: return false
        val today = parseIsoDate(todayIso) ?: return false
        return parsed.isBefore(today)
    }

    fun computeDueDateReminderEpochMillis(
        dueDate: String?,
        hour: Int,
        minute: Int,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? {
        val date = parseIsoDate(dueDate) ?: return null
        val time = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        return LocalDateTime.of(date, time).atZone(zoneId).toInstant().toEpochMilli()
    }

    fun formatEpochMillis(
        epochMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val dt = Instant.ofEpochMilli(epochMillis).atZone(zoneId).toLocalDateTime()
        return dt.format(fullDateTimeFormatter)
    }

    fun formatShortDate(isoDate: String?): String {
        val parsed = parseIsoDate(isoDate) ?: return ""
        return parsed.format(shortDateFormatter)
    }

    fun remainingTrashDays(deletedAt: Long, nowMillis: Long = System.currentTimeMillis()): Int {
        val elapsedDays = ChronoUnit.DAYS.between(
            Instant.ofEpochMilli(deletedAt),
            Instant.ofEpochMilli(nowMillis)
        ).coerceAtLeast(0L)
        return (TRASH_RETENTION_DAYS - elapsedDays).coerceAtLeast(0L).toInt()
    }
}
