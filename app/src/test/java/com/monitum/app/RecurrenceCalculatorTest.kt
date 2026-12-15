package com.monitum.app

import com.monitum.app.reminder.CustomRecurrenceUnit
import com.monitum.app.reminder.RecurrenceCalculator
import com.monitum.app.reminder.RecurrenceEndType
import com.monitum.app.reminder.RecurrenceRule
import com.monitum.app.reminder.RecurrenceType
import com.monitum.app.reminder.ReminderCandidate
import com.monitum.app.reminder.ReminderEntityType
import com.monitum.app.reminder.ReminderTimeCalculator
import com.monitum.app.reminder.TriggerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

class RecurrenceCalculatorTest {

    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun epoch(year: Int, month: Int, day: Int, hour: Int, minute: Int, zone: ZoneId = shanghai): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun none_returnsNull() {
        val anchor = epoch(2026, 12, 1, 9, 0)
        assertNull(
            RecurrenceCalculator.computeNextOccurrence(
                rule = RecurrenceRule(type = RecurrenceType.NONE),
                anchorMillis = anchor,
                occurrenceCount = 0,
                lastFiredAt = null,
                nowMillis = anchor - 60_000L,
                zoneId = shanghai
            )
        )
    }

    @Test
    fun daily_advancesDayByDay() {
        val anchor = epoch(2026, 12, 1, 9, 0)
        val first = RecurrenceCalculator.computeNextOccurrence(
            rule = RecurrenceRule(type = RecurrenceType.DAILY),
            anchorMillis = anchor,
            occurrenceCount = 0,
            lastFiredAt = null,
            nowMillis = anchor - 10_000L,
            zoneId = shanghai
        )
        assertEquals(anchor, first!!.rawTargetMillis)

        val second = RecurrenceCalculator.computeNextOccurrence(
            rule = RecurrenceRule(type = RecurrenceType.DAILY),
            anchorMillis = anchor,
            occurrenceCount = 1,
            lastFiredAt = anchor + 1_000L,
            nowMillis = anchor + 2_000L,
            zoneId = shanghai
        )
        assertEquals(epoch(2026, 12, 2, 9, 0), second!!.rawTargetMillis)
    }

    @Test
    fun weekdays_skipsSaturdayAndSunday() {
        // 2026-12-04 is Friday
        val friday = epoch(2026, 12, 4, 9, 0)
        val next = RecurrenceCalculator.computeNextOccurrence(
            rule = RecurrenceRule(type = RecurrenceType.WEEKDAYS),
            anchorMillis = friday,
            occurrenceCount = 1,
            lastFiredAt = friday + 1_000L,
            nowMillis = friday + 2_000L,
            zoneId = shanghai
        )
        assertEquals(epoch(2026, 12, 7, 9, 0), next!!.rawTargetMillis)
        assertEquals(
            DayOfWeek.MONDAY,
            Instant.ofEpochMilli(next.rawTargetMillis).atZone(shanghai).dayOfWeek
        )
    }

    @Test
    fun weekly_multiWeekdays_cyclesThroughSelectedDays() {
        // 2026-11-30 is Monday; pick Mon(1), Wed(3), Fri(5)
        val monday = epoch(2026, 11, 30, 10, 30)
        val rule = RecurrenceRule(
            type = RecurrenceType.WEEKLY,
            selectedWeekdays = setOf(1, 3, 5)
        )

        val wed = RecurrenceCalculator.computeNextOccurrence(
            rule, monday, occurrenceCount = 1, lastFiredAt = monday + 1_000L, nowMillis = monday + 2_000L, zoneId = shanghai
        )
        assertEquals(epoch(2026, 12, 2, 10, 30), wed!!.rawTargetMillis)

        val fri = RecurrenceCalculator.computeNextOccurrence(
            rule, monday, occurrenceCount = 2, lastFiredAt = wed.rawTargetMillis + 1_000L, nowMillis = wed.rawTargetMillis + 2_000L, zoneId = shanghai
        )
        assertEquals(epoch(2026, 12, 4, 10, 30), fri!!.rawTargetMillis)

        val nextMon = RecurrenceCalculator.computeNextOccurrence(
            rule, monday, occurrenceCount = 3, lastFiredAt = fri.rawTargetMillis + 1_000L, nowMillis = fri.rawTargetMillis + 2_000L, zoneId = shanghai
        )
        assertEquals(epoch(2026, 12, 7, 10, 30), nextMon!!.rawTargetMillis)
    }

    @Test
    fun biweekly_jumpsTwoWeeks() {
        val anchor = epoch(2026, 12, 1, 9, 0)
        val next = RecurrenceCalculator.computeNextOccurrence(
            rule = RecurrenceRule(type = RecurrenceType.BIWEEKLY),
            anchorMillis = anchor,
            occurrenceCount = 1,
            lastFiredAt = anchor + 1_000L,
            nowMillis = anchor + 2_000L,
            zoneId = shanghai
        )
        assertEquals(epoch(2026, 12, 15, 9, 0), next!!.rawTargetMillis)
    }

    @Test
    fun monthly_clampsMonthEndAndRecoversOriginalDay() {
        val jan31 = epoch(2027, 1, 31, 9, 0)
        val rule = RecurrenceRule(type = RecurrenceType.MONTHLY)

        val feb = RecurrenceCalculator.computeNextOccurrence(
            rule, jan31, occurrenceCount = 1, lastFiredAt = jan31 + 1_000L, nowMillis = jan31 + 2_000L, zoneId = shanghai
        )
        assertEquals(epoch(2027, 2, 28, 9, 0), feb!!.rawTargetMillis)

        val mar = RecurrenceCalculator.computeNextOccurrence(
            rule, jan31, occurrenceCount = 2, lastFiredAt = feb.rawTargetMillis + 1_000L, nowMillis = feb.rawTargetMillis + 2_000L, zoneId = shanghai
        )
        assertEquals(epoch(2027, 3, 31, 9, 0), mar!!.rawTargetMillis)
    }

    @Test
    fun yearly_handlesLeapDayClamping() {
        val leapAnchor = epoch(2024, 2, 29, 8, 30)
        val rule = RecurrenceRule(type = RecurrenceType.YEARLY)
        val nextYear = RecurrenceCalculator.computeNextOccurrence(
            rule, leapAnchor, occurrenceCount = 1, lastFiredAt = leapAnchor + 1_000L, nowMillis = leapAnchor + 2_000L, zoneId = shanghai
        )
        assertEquals(epoch(2025, 2, 28, 8, 30), nextYear!!.rawTargetMillis)
    }

    @Test
    fun customDaysAndWeeks_computeCorrectCadence() {
        val anchor = epoch(2026, 12, 1, 9, 0)
        val everyThreeDays = RecurrenceRule(
            type = RecurrenceType.CUSTOM,
            interval = 3,
            unit = CustomRecurrenceUnit.DAYS
        )
        val day4 = RecurrenceCalculator.computeNextOccurrence(
            everyThreeDays, anchor, occurrenceCount = 1, lastFiredAt = anchor + 1_000L, nowMillis = anchor + 2_000L, zoneId = shanghai
        )
        assertEquals(epoch(2026, 12, 4, 9, 0), day4!!.rawTargetMillis)

        val everyThreeWeeks = RecurrenceRule(
            type = RecurrenceType.CUSTOM,
            interval = 3,
            unit = CustomRecurrenceUnit.WEEKS
        )
        val week4 = RecurrenceCalculator.computeNextOccurrence(
            everyThreeWeeks, anchor, occurrenceCount = 1, lastFiredAt = anchor + 1_000L, nowMillis = anchor + 2_000L, zoneId = shanghai
        )
        assertEquals(epoch(2026, 12, 22, 9, 0), week4!!.rawTargetMillis)
    }

    @Test
    fun endConditions_stopAtEndDateAndMaxOccurrences() {
        val anchor = epoch(2026, 12, 1, 9, 0)
        val dateBounded = RecurrenceRule(
            type = RecurrenceType.DAILY,
            endType = RecurrenceEndType.ON_DATE,
            endDate = "2026-12-02"
        )
        assertNotNull(
            RecurrenceCalculator.computeNextOccurrence(
                dateBounded, anchor, occurrenceCount = 1, lastFiredAt = anchor + 1_000L, nowMillis = anchor + 2_000L, zoneId = shanghai
            )
        )
        assertNull(
            RecurrenceCalculator.computeNextOccurrence(
                dateBounded,
                anchor,
                occurrenceCount = 2,
                lastFiredAt = epoch(2026, 12, 2, 9, 1),
                nowMillis = epoch(2026, 12, 2, 9, 2),
                zoneId = shanghai
            )
        )

        val countBounded = RecurrenceRule(
            type = RecurrenceType.DAILY,
            endType = RecurrenceEndType.AFTER_COUNT,
            maxOccurrences = 3
        )
        assertNotNull(
            RecurrenceCalculator.computeNextOccurrence(
                countBounded, anchor, occurrenceCount = 2, lastFiredAt = epoch(2026, 12, 2, 9, 1), nowMillis = epoch(2026, 12, 2, 9, 2), zoneId = shanghai
            )
        )
        assertNull(
            RecurrenceCalculator.computeNextOccurrence(
                countBounded, anchor, occurrenceCount = 3, lastFiredAt = epoch(2026, 12, 3, 9, 1), nowMillis = epoch(2026, 12, 3, 9, 2), zoneId = shanghai
            )
        )
    }

    @Test
    fun missedOccurrences_avoidFloodAndCatchUpAtMostOnce() {
        val anchor = epoch(2026, 12, 1, 9, 0)
        val rule = RecurrenceRule(type = RecurrenceType.DAILY)

        // Device wakes up on Dec 5 at 11:00 -> latest missed was Dec 5 09:00 (2h ago <= 12h): single catch-up!
        val wakeWithinWindow = epoch(2026, 12, 5, 11, 0)
        val catchUp = RecurrenceCalculator.computeNextOccurrence(
            rule, anchor, occurrenceCount = 0, lastFiredAt = null, nowMillis = wakeWithinWindow, zoneId = shanghai
        )
        assertNotNull(catchUp)
        assertEquals(wakeWithinWindow + 2_000L, catchUp!!.scheduleAtMillis)

        // Device wakes up on Dec 5 at 23:00 -> latest missed was 14h ago (> 12h): skip straight to Dec 6 09:00
        val wakeOutsideWindow = epoch(2026, 12, 5, 23, 0)
        val nextFuture = RecurrenceCalculator.computeNextOccurrence(
            rule, anchor, occurrenceCount = 0, lastFiredAt = null, nowMillis = wakeOutsideWindow, zoneId = shanghai
        )
        assertNotNull(nextFuture)
        assertEquals(epoch(2026, 12, 6, 9, 0), nextFuture!!.scheduleAtMillis)
    }

    @Test
    fun dstTransitionAndTimezoneChange_preserveWallClockTime() {
        val nyZone = ZoneId.of("America/New_York")
        // 2026-03-08 is US DST spring forward (02:00 -> 03:00)
        val march7 = LocalDateTime.of(2026, 3, 7, 9, 0).atZone(nyZone).toInstant().toEpochMilli()
        val march8 = RecurrenceCalculator.computeNextOccurrence(
            rule = RecurrenceRule(type = RecurrenceType.DAILY, timezoneId = nyZone.id),
            anchorMillis = march7,
            occurrenceCount = 1,
            lastFiredAt = march7 + 1_000L,
            nowMillis = march7 + 2_000L,
            zoneId = nyZone
        )
        val march8Local = Instant.ofEpochMilli(march8!!.rawTargetMillis).atZone(nyZone).toLocalTime()
        assertEquals(9, march8Local.hour)
        assertEquals(0, march8Local.minute)

        // Switching timezone preserves local wall-clock 09:00 in Tokyo
        val tokyoZone = ZoneId.of("Asia/Tokyo")
        val shanghaiAnchor = epoch(2026, 12, 1, 9, 0, shanghai)
        val inTokyo = RecurrenceCalculator.computeNextOccurrence(
            rule = RecurrenceRule(type = RecurrenceType.DAILY, timezoneId = shanghai.id),
            anchorMillis = shanghaiAnchor,
            occurrenceCount = 0,
            lastFiredAt = null,
            nowMillis = shanghaiAnchor - 86_400_000L,
            zoneId = tokyoZone
        )
        val tokyoTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(inTokyo!!.rawTargetMillis), tokyoZone)
        assertEquals(9, tokyoTime.hour)
        assertEquals(0, tokyoTime.minute)
    }

    @Test
    fun snoozeRemainsIndependentFromRecurringSchedule() {
        val anchor = epoch(2026, 12, 1, 9, 0)
        val snoozeAt = epoch(2026, 12, 1, 9, 20)
        val now = epoch(2026, 12, 1, 9, 5)
        val candidate = ReminderCandidate(
            id = "TASK:1",
            entityType = ReminderEntityType.TASK,
            entityId = "1",
            isDeleted = false,
            isParentArchived = false,
            isCompleted = false,
            dueDate = null,
            reminderAt = anchor,
            snoozedUntil = snoozeAt,
            lastFiredAt = anchor + 1_000L,
            recurrenceRule = RecurrenceRule(type = RecurrenceType.DAILY),
            recurrenceOccurrenceCount = 1
        )

        val snoozeTrigger = ReminderTimeCalculator.computeNextTrigger(
            candidate, dueDateReminderEnabled = true, dueDateHour = 9, dueDateMinute = 0, nowMillis = now, zoneId = shanghai
        )
        assertEquals(TriggerType.SNOOZE, snoozeTrigger!!.triggerType)
        assertEquals(snoozeAt, snoozeTrigger.scheduleAtMillis)

        // Snooze only affects this task's alarm. The next task occurrence is created on completion.
        val nextPrimary = ReminderTimeCalculator.computeNextTrigger(
            candidate.copy(snoozedUntil = null, lastFiredAt = snoozeAt + 500L),
            dueDateReminderEnabled = true,
            dueDateHour = 9,
            dueDateMinute = 0,
            nowMillis = snoozeAt + 1_000L,
            zoneId = shanghai
        )
        assertNull(nextPrimary)
    }

    @Test
    fun formatSummary_producesReadableChineseRules() {
        val anchor = epoch(2026, 12, 1, 9, 30)
        assertTrue(
            RecurrenceRule(RecurrenceType.DAILY, timezoneId = shanghai.id)
                .formatSummary(anchor, null).contains("每天 09:30")
        )
        assertTrue(
            RecurrenceRule(RecurrenceType.WEEKDAYS, timezoneId = shanghai.id)
                .formatSummary(anchor, null).contains("每个工作日")
        )
        assertTrue(
            RecurrenceRule(RecurrenceType.WEEKLY, selectedWeekdays = setOf(1, 5), timezoneId = shanghai.id)
                .formatSummary(anchor, null).contains("每周一、五")
        )
        assertTrue(
            RecurrenceRule(RecurrenceType.CUSTOM, interval = 4, unit = CustomRecurrenceUnit.DAYS, timezoneId = shanghai.id)
                .formatSummary(anchor, null).contains("每 4 天")
        )
    }

    @Test
    fun computeNextOccurrence_invokesOnSearchExhaustedWhenMaxIterationsExceeded() {
        var exhaustedDetail: String? = null
        val result = RecurrenceCalculator.computeNextOccurrence(
            rule = RecurrenceRule(type = RecurrenceType.DAILY),
            anchorMillis = epoch(1970, 1, 1, 9, 0),
            occurrenceCount = 0,
            lastFiredAt = null,
            nowMillis = epoch(2026, 12, 1, 9, 0),
            zoneId = shanghai,
            onSearchExhausted = { exhaustedDetail = it }
        )
        assertNull(result)
        assertNotNull(exhaustedDetail)
        assertTrue(exhaustedDetail!!.contains("iterations=20000"))
    }

    @Test
    fun weeklySaturday_advancesAcrossThreeConsecutiveSaturdays_andWeeklyMonWedFri() {
        val sat1 = epoch(2026, 12, 5, 9, 0) // Saturday
        val sat2 = epoch(2026, 12, 12, 9, 0)
        val sat3 = epoch(2026, 12, 19, 9, 0)
        val satRule = RecurrenceRule(
            type = RecurrenceType.WEEKLY,
            selectedWeekdays = setOf(6),
            timezoneId = shanghai.id
        )

        val first = RecurrenceCalculator.computeNextOccurrence(
            rule = satRule, anchorMillis = sat1, occurrenceCount = 0, lastFiredAt = null, nowMillis = sat1 - 60_000L, zoneId = shanghai
        )
        assertEquals(sat1, first!!.scheduleAtMillis)

        // After Sat 1 fires (even using effectiveFiredAt = sat1), Sat 2 must be scheduled
        val second = RecurrenceCalculator.computeNextOccurrence(
            rule = satRule, anchorMillis = sat1, occurrenceCount = 1, lastFiredAt = sat1, nowMillis = sat1, zoneId = shanghai
        )
        assertEquals(sat2, second!!.scheduleAtMillis)

        // After Sat 2 fires, Sat 3 must be scheduled
        val third = RecurrenceCalculator.computeNextOccurrence(
            rule = satRule, anchorMillis = sat1, occurrenceCount = 2, lastFiredAt = sat2, nowMillis = sat2, zoneId = shanghai
        )
        assertEquals(sat3, third!!.scheduleAtMillis)

        // Weekly Mon/Wed/Fri
        val mon = epoch(2026, 12, 7, 9, 0)
        val wed = epoch(2026, 12, 9, 9, 0)
        val fri = epoch(2026, 12, 11, 9, 0)
        val nextMon = epoch(2026, 12, 14, 9, 0)
        val mwfRule = RecurrenceRule(
            type = RecurrenceType.WEEKLY,
            selectedWeekdays = setOf(1, 3, 5),
            timezoneId = shanghai.id
        )
        assertEquals(
            wed,
            RecurrenceCalculator.computeNextOccurrence(mwfRule, mon, 1, mon, mon, shanghai)!!.scheduleAtMillis
        )
        assertEquals(
            fri,
            RecurrenceCalculator.computeNextOccurrence(mwfRule, mon, 2, wed, wed, shanghai)!!.scheduleAtMillis
        )
        assertEquals(
            nextMon,
            RecurrenceCalculator.computeNextOccurrence(mwfRule, mon, 3, fri, fri, shanghai)!!.scheduleAtMillis
        )
    }

    @Test
    fun biweekly_whenAnchorSundayAlignsToNextMonday_keepsTwoWeekInterval() {
        val sundayAnchor = epoch(2026, 12, 6, 9, 0) // Sunday
        val firstMonday = epoch(2026, 12, 7, 9, 0) // Monday (aligned occurrence #0)
        val twoWeeksLaterMonday = epoch(2026, 12, 21, 9, 0) // Monday +2 weeks (NOT Dec 14)
        val biweeklyMon = RecurrenceRule(
            type = RecurrenceType.BIWEEKLY,
            selectedWeekdays = setOf(1),
            timezoneId = shanghai.id
        )

        val occ0 = RecurrenceCalculator.computeNextOccurrence(
            biweeklyMon, sundayAnchor, occurrenceCount = 0, lastFiredAt = null, nowMillis = sundayAnchor - 1_000L, zoneId = shanghai
        )
        assertEquals(firstMonday, occ0!!.scheduleAtMillis)

        val occ1 = RecurrenceCalculator.computeNextOccurrence(
            biweeklyMon, sundayAnchor, occurrenceCount = 1, lastFiredAt = firstMonday, nowMillis = firstMonday, zoneId = shanghai
        )
        assertEquals(twoWeeksLaterMonday, occ1!!.scheduleAtMillis)
    }

    @Test
    fun nextTaskOccurrence_weeklySaturdayCreatesFollowingWeekOccurrence() {
        val saturday = epoch(2026, 12, 5, 9, 0)
        val rule = RecurrenceRule(
            type = RecurrenceType.WEEKLY,
            selectedWeekdays = setOf(6),
            timezoneId = shanghai.id
        )
        assertEquals(
            epoch(2026, 12, 12, 9, 0),
            RecurrenceCalculator.computeNextTaskOccurrence(
                rule, saturday, saturday, 0, saturday + 60 * 60 * 1000L, shanghai
            )
        )
    }

    @Test
    fun nextTaskOccurrence_multiWeekdayAndBiweeklyKeepTheirCadence() {
        val monday = epoch(2026, 11, 30, 9, 0)
        val mwf = RecurrenceRule(
            type = RecurrenceType.WEEKLY,
            selectedWeekdays = setOf(1, 3, 5),
            timezoneId = shanghai.id
        )
        assertEquals(
            epoch(2026, 12, 2, 9, 0),
            RecurrenceCalculator.computeNextTaskOccurrence(mwf, monday, monday, 0, monday, shanghai)
        )

        val saturday = epoch(2026, 12, 5, 9, 0)
        val biweekly = RecurrenceRule(
            type = RecurrenceType.BIWEEKLY,
            selectedWeekdays = setOf(6),
            timezoneId = shanghai.id
        )
        assertEquals(
            epoch(2026, 12, 19, 9, 0),
            RecurrenceCalculator.computeNextTaskOccurrence(biweekly, saturday, saturday, 0, saturday, shanghai)
        )
    }

    @Test
    fun nextTaskOccurrence_dailyLateCompletionSkipsExpiredCycles() {
        val current = epoch(2026, 12, 5, 9, 0)
        val lateCompletion = epoch(2026, 12, 8, 18, 0)
        assertEquals(
            epoch(2026, 12, 9, 9, 0),
            RecurrenceCalculator.computeNextTaskOccurrence(
                RecurrenceRule(type = RecurrenceType.DAILY, timezoneId = shanghai.id),
                current,
                current,
                0,
                lateCompletion,
                shanghai
            )
        )
    }

    @Test
    fun nextTaskOccurrenceLateCompletionAdvancesOccurrenceIndexAndHonorsCountLimit() {
        val current = epoch(2026, 12, 5, 9, 0)
        val lateCompletion = epoch(2026, 12, 8, 18, 0)
        val daily = RecurrenceRule(type = RecurrenceType.DAILY, timezoneId = shanghai.id)
        val next = RecurrenceCalculator.computeNextTaskOccurrenceWithIndex(
            daily, current, current, 0, lateCompletion, shanghai
        )
        assertEquals(4, next?.occurrenceIndex)
        assertEquals(epoch(2026, 12, 9, 9, 0), next?.scheduledAtMillis)

        val finiteDaily = daily.copy(
            endType = RecurrenceEndType.AFTER_COUNT,
            maxOccurrences = 4
        )
        assertNull(
            RecurrenceCalculator.computeNextTaskOccurrenceWithIndex(
                finiteDaily, current, current, 0, lateCompletion, shanghai
            )
        )
    }

    @Test
    fun nextTaskOccurrence_monthEndAndLeapDayUseOriginalAnchor() {
        val jan31 = epoch(2027, 1, 31, 9, 0)
        val monthly = RecurrenceRule(type = RecurrenceType.MONTHLY, timezoneId = shanghai.id)
        val feb28 = epoch(2027, 2, 28, 9, 0)
        assertEquals(
            feb28,
            RecurrenceCalculator.computeNextTaskOccurrence(monthly, jan31, jan31, 0, jan31, shanghai)
        )
        assertEquals(
            epoch(2027, 3, 31, 9, 0),
            RecurrenceCalculator.computeNextTaskOccurrence(monthly, jan31, feb28, 1, feb28, shanghai)
        )

        val leapDay = epoch(2024, 2, 29, 8, 30)
        assertEquals(
            epoch(2025, 2, 28, 8, 30),
            RecurrenceCalculator.computeNextTaskOccurrence(
                RecurrenceRule(type = RecurrenceType.YEARLY, timezoneId = shanghai.id),
                leapDay,
                leapDay,
                0,
                leapDay,
                shanghai
            )
        )
    }

    @Test
    fun nextTaskOccurrence_preservesWallTimeAcrossDstAndHonorsEndConditions() {
        val losAngeles = ZoneId.of("America/Los_Angeles")
        val beforeDst = epoch(2026, 3, 7, 9, 0, losAngeles)
        val afterDst = epoch(2026, 3, 8, 9, 0, losAngeles)
        assertEquals(
            afterDst,
            RecurrenceCalculator.computeNextTaskOccurrence(
                RecurrenceRule(type = RecurrenceType.DAILY, timezoneId = losAngeles.id),
                beforeDst,
                beforeDst,
                0,
                beforeDst,
                losAngeles
            )
        )
        assertEquals(23 * 60 * 60 * 1000L, afterDst - beforeDst)

        val anchor = epoch(2026, 12, 5, 9, 0)
        val countRule = RecurrenceRule(
            type = RecurrenceType.WEEKLY,
            selectedWeekdays = setOf(6),
            endType = RecurrenceEndType.AFTER_COUNT,
            maxOccurrences = 3,
            timezoneId = shanghai.id
        )
        assertNull(RecurrenceCalculator.computeNextTaskOccurrence(countRule, anchor, anchor, 2, anchor, shanghai))

        val dateRule = countRule.copy(endType = RecurrenceEndType.ON_DATE, endDate = "2026-12-12")
        assertEquals(
            epoch(2026, 12, 12, 9, 0),
            RecurrenceCalculator.computeNextTaskOccurrence(dateRule, anchor, anchor, 0, anchor, shanghai)
        )
        assertNull(
            RecurrenceCalculator.computeNextTaskOccurrence(
                dateRule,
                anchor,
                epoch(2026, 12, 12, 9, 0),
                1,
                epoch(2026, 12, 12, 9, 0),
                shanghai
            )
        )
    }
}
