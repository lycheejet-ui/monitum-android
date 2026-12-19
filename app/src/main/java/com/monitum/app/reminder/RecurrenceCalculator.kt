package com.monitum.app.reminder

import com.monitum.app.util.DateTimeUtils
import com.monitum.app.util.MonitumLogger
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.MonthDay
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

data class RecurrenceOccurrence(
    val occurrenceIndex: Int,
    val scheduledAtMillis: Long
)

data class RecurrenceTriggerWindow(
    val rawTargetMillis: Long,
    val scheduleAtMillis: Long
)

object RecurrenceCalculator {
    private const val CATCH_UP_WINDOW_MILLIS = 12L * 60L * 60L * 1000L
    private const val CATCH_UP_DELAY_MILLIS = 2_000L
    private const val MAX_SEARCH_ITERATIONS = 20_000

    /** Resolves a recurrence's indexed occurrence from its original series anchor. */
    fun computeOccurrenceAtIndex(
        rule: RecurrenceRule,
        seriesAnchorMillis: Long,
        occurrenceIndex: Int,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? {
        if (!rule.isRepeating || occurrenceIndex < 0 || occurrenceIndex > MAX_SEARCH_ITERATIONS) return null
        if (rule.endType == RecurrenceEndType.AFTER_COUNT &&
            (rule.maxOccurrences == null || occurrenceIndex >= rule.maxOccurrences)
        ) {
            return null
        }

        val effectiveZone = rule.timezoneId
            ?.let { runCatching { ZoneId.of(it) }.getOrNull() }
            ?: zoneId
        val anchor = Instant.ofEpochMilli(seriesAnchorMillis).atZone(effectiveZone)
        val anchorDate = anchor.toLocalDate()
        val endDate = if (rule.endType == RecurrenceEndType.ON_DATE) {
            DateTimeUtils.parseIsoDate(rule.endDate)
        } else {
            null
        }
        val weekdays = resolveTargetWeekdays(rule, anchor.dayOfWeek)
        val first = alignFirstOccurrence(
            startDate = anchorDate,
            wallTime = anchor.toLocalTime(),
            zoneId = effectiveZone,
            rule = rule,
            targetWeekdays = weekdays
        )
        val anchorMonday = first.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        var candidate = first
        repeat(occurrenceIndex) {
            candidate = advanceOneStep(
                current = candidate,
                wallTime = anchor.toLocalTime(),
                zoneId = effectiveZone,
                rule = rule,
                anchorDayOfMonth = anchorDate.dayOfMonth,
                anchorMonthDay = MonthDay.from(anchorDate),
                targetWeekdays = weekdays,
                anchorMonday = anchorMonday
            )
            if (endDate != null && candidate.toLocalDate().isAfter(endDate)) return null
        }
        if (endDate != null && candidate.toLocalDate().isAfter(endDate)) return null
        return candidate.toInstant().toEpochMilli()
    }

    /**
     * Returns the next independent task occurrence after the current occurrence. A completed
     * item always advances at least one rule step, then skips any additional periods that have
     * already passed. The original series anchor keeps monthly days and alternating weeks stable.
     */
    fun computeNextTaskOccurrence(
        rule: RecurrenceRule,
        seriesAnchorMillis: Long,
        currentOccurrenceAtMillis: Long,
        currentOccurrenceIndex: Int,
        completedAtMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? = computeNextTaskOccurrenceWithIndex(
        rule,
        seriesAnchorMillis,
        currentOccurrenceAtMillis,
        currentOccurrenceIndex,
        completedAtMillis,
        zoneId
    )?.scheduledAtMillis

    fun computeNextTaskOccurrenceWithIndex(
        rule: RecurrenceRule,
        seriesAnchorMillis: Long,
        currentOccurrenceAtMillis: Long,
        currentOccurrenceIndex: Int,
        completedAtMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): RecurrenceOccurrence? {
        if (!rule.isRepeating) return null

        val effectiveZone = rule.timezoneId
            ?.let { runCatching { ZoneId.of(it) }.getOrNull() }
            ?: zoneId
        val anchor = Instant.ofEpochMilli(seriesAnchorMillis).atZone(effectiveZone)
        val wallTime = anchor.toLocalTime()
        val anchorDate = anchor.toLocalDate()
        val weekdays = resolveTargetWeekdays(rule, anchor.dayOfWeek)
        val firstAligned = alignFirstOccurrence(
            startDate = anchorDate,
            wallTime = wallTime,
            zoneId = effectiveZone,
            rule = rule,
            targetWeekdays = weekdays
        )
        val anchorMonday = firstAligned.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val endDate = if (rule.endType == RecurrenceEndType.ON_DATE) {
            DateTimeUtils.parseIsoDate(rule.endDate)
        } else {
            null
        }

        var candidate = Instant.ofEpochMilli(currentOccurrenceAtMillis).atZone(effectiveZone)
        var candidateIndex = currentOccurrenceIndex.coerceAtLeast(0)
        var iterations = 0
        do {
            if (++iterations > MAX_SEARCH_ITERATIONS) {
                MonitumLogger.w(
                    "recurring_task_search_exhausted",
                    "type=${rule.type},interval=${rule.interval}"
                )
                return null
            }
            val nextIndex = candidateIndex + 1
            if (rule.endType == RecurrenceEndType.AFTER_COUNT &&
                (rule.maxOccurrences == null || nextIndex >= rule.maxOccurrences)
            ) {
                return null
            }
            candidate = advanceOneStep(
                current = candidate,
                wallTime = wallTime,
                zoneId = effectiveZone,
                rule = rule,
                anchorDayOfMonth = anchorDate.dayOfMonth,
                anchorMonthDay = MonthDay.from(anchorDate),
                targetWeekdays = weekdays,
                anchorMonday = anchorMonday
            )
            candidateIndex = nextIndex
            if (endDate != null && candidate.toLocalDate().isAfter(endDate)) return null
        } while (candidate.toInstant().toEpochMilli() <= completedAtMillis)

        return RecurrenceOccurrence(candidateIndex, candidate.toInstant().toEpochMilli())
    }

    /**
     * Computes the next alarm trigger for a recurring reminder, preserving wall-clock time
     * across DST and timezone shifts while preventing notification flooding on missed occurrences.
     */
    fun computeNextOccurrence(
        rule: RecurrenceRule,
        anchorMillis: Long,
        occurrenceCount: Int,
        lastFiredAt: Long?,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        onSearchExhausted: ((String) -> Unit)? = null
    ): RecurrenceTriggerWindow? {
        if (!rule.isRepeating) return null
        val maxOccurrences = rule.maxOccurrences
        if (rule.endType == RecurrenceEndType.AFTER_COUNT &&
            (maxOccurrences == null || occurrenceCount >= maxOccurrences)
        ) {
            return null
        }

        val endDate: LocalDate? = if (rule.endType == RecurrenceEndType.ON_DATE) {
            DateTimeUtils.parseIsoDate(rule.endDate)
        } else {
            null
        }

        val anchorZone = rule.timezoneId
            ?.let { runCatching { ZoneId.of(it) }.getOrNull() }
            ?: zoneId
        val rawAnchorZdt = Instant.ofEpochMilli(anchorMillis).atZone(anchorZone)
        val wallTime = rawAnchorZdt.toLocalTime()
        val initialDate = rawAnchorZdt.toLocalDate()
        val anchorDayOfMonth = initialDate.dayOfMonth
        val anchorMonthDay = MonthDay.from(initialDate)
        val targetWeekdays = resolveTargetWeekdays(rule, rawAnchorZdt.dayOfWeek)

        var current = alignFirstOccurrence(
            startDate = initialDate,
            wallTime = wallTime,
            zoneId = zoneId,
            rule = rule,
            targetWeekdays = targetWeekdays
        )
        val anchorMonday = current.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

        val effectiveCutoff = lastFiredAt ?: Long.MIN_VALUE
        var index = 0
        var latestMissedMillis: Long? = null
        var iterations = 0

        while (iterations < MAX_SEARCH_ITERATIONS) {
            iterations++
            val exceededDate = endDate != null && current.toLocalDate().isAfter(endDate)
            val exceededCount = rule.endType == RecurrenceEndType.AFTER_COUNT &&
                maxOccurrences != null && index >= maxOccurrences
            if (exceededDate || exceededCount) {
                return if (latestMissedMillis != null &&
                    nowMillis - latestMissedMillis <= CATCH_UP_WINDOW_MILLIS
                ) {
                    RecurrenceTriggerWindow(
                        rawTargetMillis = latestMissedMillis,
                        scheduleAtMillis = nowMillis + CATCH_UP_DELAY_MILLIS
                    )
                } else {
                    null
                }
            }

            val currentMillis = current.toInstant().toEpochMilli()
            val alreadyCountedOrFired = index < occurrenceCount || currentMillis <= effectiveCutoff
            if (!alreadyCountedOrFired) {
                if (currentMillis > nowMillis) {
                    return if (latestMissedMillis != null &&
                        nowMillis - latestMissedMillis <= CATCH_UP_WINDOW_MILLIS
                    ) {
                        RecurrenceTriggerWindow(
                            rawTargetMillis = latestMissedMillis,
                            scheduleAtMillis = nowMillis + CATCH_UP_DELAY_MILLIS
                        )
                    } else {
                        RecurrenceTriggerWindow(
                            rawTargetMillis = currentMillis,
                            scheduleAtMillis = currentMillis
                        )
                    }
                } else {
                    latestMissedMillis = currentMillis
                }
            }

            current = advanceOneStep(
                current = current,
                wallTime = wallTime,
                zoneId = zoneId,
                rule = rule,
                anchorDayOfMonth = anchorDayOfMonth,
                anchorMonthDay = anchorMonthDay,
                targetWeekdays = targetWeekdays,
                anchorMonday = anchorMonday
            )
            index++
        }

        val detail = "type=${rule.type}, interval=${rule.interval}, iterations=$MAX_SEARCH_ITERATIONS"
        MonitumLogger.w("recurrence_search_exhausted", detail)
        onSearchExhausted?.invoke(detail)
        return null
    }

    internal fun advanceOneStep(
        current: ZonedDateTime,
        wallTime: LocalTime,
        zoneId: ZoneId,
        rule: RecurrenceRule,
        anchorDayOfMonth: Int,
        anchorMonthDay: MonthDay,
        targetWeekdays: Set<Int>,
        anchorMonday: LocalDate
    ): ZonedDateTime {
        val currentDate = current.toLocalDate()
        val nextDate: LocalDate = when (rule.type) {
            RecurrenceType.NONE -> currentDate
            RecurrenceType.DAILY -> currentDate.plusDays(1)
            RecurrenceType.WEEKDAYS -> {
                var candidate = currentDate.plusDays(1)
                while (candidate.dayOfWeek == DayOfWeek.SATURDAY ||
                    candidate.dayOfWeek == DayOfWeek.SUNDAY
                ) {
                    candidate = candidate.plusDays(1)
                }
                candidate
            }
            RecurrenceType.WEEKLY -> {
                var candidate = currentDate.plusDays(1)
                while (candidate.dayOfWeek.value !in targetWeekdays) {
                    candidate = candidate.plusDays(1)
                }
                candidate
            }
            RecurrenceType.BIWEEKLY -> {
                nextMultiWeekDate(
                    currentDate = currentDate,
                    weekInterval = 2,
                    targetWeekdays = targetWeekdays,
                    anchorMonday = anchorMonday
                )
            }
            RecurrenceType.MONTHLY -> {
                val nextYm = YearMonth.from(currentDate).plusMonths(1)
                val clampedDay = anchorDayOfMonth.coerceAtMost(nextYm.lengthOfMonth())
                nextYm.atDay(clampedDay)
            }
            RecurrenceType.YEARLY -> {
                val nextYear = currentDate.year + 1
                val targetYm = YearMonth.of(nextYear, anchorMonthDay.monthValue)
                val clampedDay = anchorMonthDay.dayOfMonth.coerceAtMost(targetYm.lengthOfMonth())
                targetYm.atDay(clampedDay)
            }
            RecurrenceType.CUSTOM -> {
                val safeInterval = rule.interval.coerceAtLeast(1)
                when (rule.unit) {
                    CustomRecurrenceUnit.DAYS -> currentDate.plusDays(safeInterval.toLong())
                    CustomRecurrenceUnit.WEEKS -> nextMultiWeekDate(
                        currentDate = currentDate,
                        weekInterval = safeInterval,
                        targetWeekdays = targetWeekdays,
                        anchorMonday = anchorMonday
                    )
                }
            }
        }
        return ZonedDateTime.of(nextDate, wallTime, zoneId)
    }

    private fun alignFirstOccurrence(
        startDate: LocalDate,
        wallTime: LocalTime,
        zoneId: ZoneId,
        rule: RecurrenceRule,
        targetWeekdays: Set<Int>
    ): ZonedDateTime {
        var candidate = startDate
        when (rule.type) {
            RecurrenceType.WEEKDAYS -> {
                while (candidate.dayOfWeek == DayOfWeek.SATURDAY ||
                    candidate.dayOfWeek == DayOfWeek.SUNDAY
                ) {
                    candidate = candidate.plusDays(1)
                }
            }
            RecurrenceType.WEEKLY, RecurrenceType.BIWEEKLY -> {
                if (rule.selectedWeekdays.isNotEmpty()) {
                    while (candidate.dayOfWeek.value !in targetWeekdays) {
                        candidate = candidate.plusDays(1)
                    }
                }
            }
            RecurrenceType.CUSTOM -> {
                if (rule.unit == CustomRecurrenceUnit.WEEKS && rule.selectedWeekdays.isNotEmpty()) {
                    while (candidate.dayOfWeek.value !in targetWeekdays) {
                        candidate = candidate.plusDays(1)
                    }
                }
            }
            else -> Unit
        }
        return ZonedDateTime.of(candidate, wallTime, zoneId)
    }

    private fun resolveTargetWeekdays(rule: RecurrenceRule, fallbackDay: DayOfWeek): Set<Int> {
        val valid = rule.selectedWeekdays.filter { it in 1..7 }.toSet()
        return valid.ifEmpty { setOf(fallbackDay.value) }
    }

    private fun nextMultiWeekDate(
        currentDate: LocalDate,
        weekInterval: Int,
        targetWeekdays: Set<Int>,
        anchorMonday: LocalDate
    ): LocalDate {
        val safeInterval = weekInterval.coerceAtLeast(1).toLong()
        var candidate = currentDate.plusDays(1)
        var guard = 0
        while (guard < MAX_SEARCH_ITERATIONS) {
            guard++
            val candidateMonday = candidate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val weeksBetween = ChronoUnit.WEEKS.between(anchorMonday, candidateMonday)
            if (weeksBetween >= 0 &&
                weeksBetween % safeInterval == 0L &&
                candidate.dayOfWeek.value in targetWeekdays
            ) {
                return candidate
            }
            candidate = candidate.plusDays(1)
        }
        return currentDate.plusWeeks(safeInterval)
    }
}
