package com.monitum.app.reminder

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class RecurrenceType {
    NONE,
    DAILY,
    WEEKDAYS,
    WEEKLY,
    BIWEEKLY,
    MONTHLY,
    YEARLY,
    CUSTOM
}

enum class CustomRecurrenceUnit {
    DAYS,
    WEEKS
}

enum class RecurrenceEndType {
    NEVER,
    ON_DATE,
    AFTER_COUNT
}

data class RecurrenceRule(
    val type: RecurrenceType = RecurrenceType.NONE,
    val interval: Int = 1,
    val unit: CustomRecurrenceUnit = CustomRecurrenceUnit.DAYS,
    val selectedWeekdays: Set<Int> = emptySet(), // ISO-8601: 1 (Mon) .. 7 (Sun)
    val endType: RecurrenceEndType = RecurrenceEndType.NEVER,
    val endDate: String? = null, // yyyy-MM-dd
    val maxOccurrences: Int? = null,
    val timezoneId: String? = null
) {
    val isRepeating: Boolean
        get() = type != RecurrenceType.NONE

    fun serializeWeekdays(): String =
        selectedWeekdays.filter { it in 1..7 }.sorted().joinToString(",")

    fun formatSummary(anchorMillis: Long?, dueDate: String?, defaultHour: Int = 9, defaultMinute: Int = 0): String {
        if (type == RecurrenceType.NONE) return "不重复"

        val zone = timezoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()
        val timeText = if (anchorMillis != null) {
            Instant.ofEpochMilli(anchorMillis).atZone(zone).toLocalTime()
                .format(DateTimeFormatter.ofPattern("HH:mm"))
        } else {
            String.format("%02d:%02d", defaultHour, defaultMinute)
        }

        val base = when (type) {
            RecurrenceType.NONE -> "不重复"
            RecurrenceType.DAILY -> "每天 $timeText"
            RecurrenceType.WEEKDAYS -> "每个工作日 $timeText"
            RecurrenceType.WEEKLY -> {
                val daysText = formatWeekdaysChinese(selectedWeekdays)
                if (daysText.isNotEmpty()) "每周$daysText $timeText" else "每周 $timeText"
            }
            RecurrenceType.BIWEEKLY -> {
                val daysText = formatWeekdaysChinese(selectedWeekdays)
                if (daysText.isNotEmpty()) "每两周$daysText $timeText" else "每两周 $timeText"
            }
            RecurrenceType.MONTHLY -> {
                val day = resolveDayOfMonth(anchorMillis, dueDate, zone)
                "每月 ${day}日 $timeText"
            }
            RecurrenceType.YEARLY -> {
                val (m, d) = resolveMonthAndDay(anchorMillis, dueDate, zone)
                "每年 ${m}月${d}日 $timeText"
            }
            RecurrenceType.CUSTOM -> {
                val safeInterval = interval.coerceAtLeast(1)
                val unitLabel = if (unit == CustomRecurrenceUnit.WEEKS) "周" else "天"
                "每 $safeInterval $unitLabel $timeText"
            }
        }

        val suffix = when (endType) {
            RecurrenceEndType.NEVER -> ""
            RecurrenceEndType.ON_DATE -> endDate?.let { " · 至 $it" }.orEmpty()
            RecurrenceEndType.AFTER_COUNT -> maxOccurrences?.let { " · 共 ${it} 次" }.orEmpty()
        }
        return "$base$suffix"
    }

    companion object {
        fun parseWeekdays(raw: String?): Set<Int> {
            if (raw.isNullOrBlank()) return emptySet()
            return raw.split(",")
                .mapNotNull { it.trim().toIntOrNull() }
                .filter { it in 1..7 }
                .toSet()
        }

        fun formatWeekdaysChinese(days: Set<Int>): String {
            val names = mapOf(
                1 to "一",
                2 to "二",
                3 to "三",
                4 to "四",
                5 to "五",
                6 to "六",
                7 to "日"
            )
            return days.filter { it in 1..7 }.sorted().mapNotNull { names[it] }.joinToString("、")
        }

        private fun resolveDayOfMonth(anchorMillis: Long?, dueDate: String?, zone: ZoneId): Int {
            if (anchorMillis != null) {
                return Instant.ofEpochMilli(anchorMillis).atZone(zone).dayOfMonth
            }
            val parsed = com.monitum.app.util.DateTimeUtils.parseIsoDate(dueDate)
            return parsed?.dayOfMonth ?: java.time.LocalDate.now(zone).dayOfMonth
        }

        private fun resolveMonthAndDay(anchorMillis: Long?, dueDate: String?, zone: ZoneId): Pair<Int, Int> {
            if (anchorMillis != null) {
                val zdt = Instant.ofEpochMilli(anchorMillis).atZone(zone)
                return zdt.monthValue to zdt.dayOfMonth
            }
            val parsed = com.monitum.app.util.DateTimeUtils.parseIsoDate(dueDate)
            val date = parsed ?: java.time.LocalDate.now(zone)
            return date.monthValue to date.dayOfMonth
        }
    }
}
