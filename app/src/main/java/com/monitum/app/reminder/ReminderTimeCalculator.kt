package com.monitum.app.reminder

import com.monitum.app.util.DateTimeUtils
import java.time.ZoneId
import kotlin.math.absoluteValue

enum class ReminderEntityType {
    TASK,
    SUBTASK
}

enum class TriggerType {
    SNOOZE,
    EXACT_REMINDER,
    RECURRING_REMINDER,
    DUE_DATE
}

data class ReminderCandidate(
    val id: String,
    val entityType: ReminderEntityType,
    val entityId: String,
    val isDeleted: Boolean,
    val isParentArchived: Boolean,
    val isCompleted: Boolean,
    val dueDate: String?,
    val reminderAt: Long?,
    val snoozedUntil: Long?,
    val lastFiredAt: Long?,
    val recurrenceRule: RecurrenceRule = RecurrenceRule(),
    val recurrenceOccurrenceCount: Int = 0
)

data class ComputedTrigger(
    val triggerType: TriggerType,
    val rawTargetMillis: Long,
    val scheduleAtMillis: Long
)

object ReminderTimeCalculator {
    private const val MISSED_WINDOW_MILLIS = 24L * 60L * 60L * 1000L
    private const val IMMEDIATE_DELAY_MILLIS = 2_000L

    fun reminderKey(type: ReminderEntityType, entityId: String): String =
        "${type.name}:$entityId"

    fun snoozeReminderKey(type: ReminderEntityType, entityId: String): String =
        "${type.name}:$entityId:SNOOZE"

    fun stableRequestCode(reminderId: String): Int {
        val hash = reminderId.hashCode()
        val positive = if (hash == Int.MIN_VALUE) 1 else hash.absoluteValue
        return (positive % 900_000_000) + 10_000
    }

    fun computeSnoozeTrigger(
        candidate: ReminderCandidate,
        nowMillis: Long
    ): ComputedTrigger? {
        if (candidate.isDeleted || candidate.isParentArchived || candidate.isCompleted) {
            return null
        }
        val lastFired = candidate.lastFiredAt
        val snoozeTarget = candidate.snoozedUntil
        if (snoozeTarget != null && (lastFired == null || lastFired < snoozeTarget)) {
            val scheduled = adjustPastTarget(snoozeTarget, nowMillis)
            if (scheduled != null) {
                return ComputedTrigger(TriggerType.SNOOZE, snoozeTarget, scheduled)
            }
        }
        return null
    }

    fun computePrimaryTrigger(
        candidate: ReminderCandidate,
        dueDateReminderEnabled: Boolean,
        dueDateHour: Int,
        dueDateMinute: Int,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        onSearchExhausted: ((String) -> Unit)? = null
    ): ComputedTrigger? {
        if (candidate.isDeleted || candidate.isParentArchived || candidate.isCompleted) {
            return null
        }

        val lastFired = candidate.lastFiredAt

        if (candidate.recurrenceRule.isRepeating) {
            val anchorMillis = candidate.reminderAt
                ?: DateTimeUtils.computeDueDateReminderEpochMillis(
                    dueDate = candidate.dueDate,
                    hour = dueDateHour,
                    minute = dueDateMinute,
                    zoneId = zoneId
                )
            if (anchorMillis != null) {
                val nextWindow = RecurrenceCalculator.computeNextOccurrence(
                    rule = candidate.recurrenceRule,
                    anchorMillis = anchorMillis,
                    occurrenceCount = candidate.recurrenceOccurrenceCount,
                    lastFiredAt = lastFired,
                    nowMillis = nowMillis,
                    zoneId = zoneId,
                    onSearchExhausted = onSearchExhausted
                )
                if (nextWindow != null) {
                    return ComputedTrigger(
                        triggerType = TriggerType.RECURRING_REMINDER,
                        rawTargetMillis = nextWindow.rawTargetMillis,
                        scheduleAtMillis = nextWindow.scheduleAtMillis
                    )
                }
            }
            return null
        }

        val exactTarget = candidate.reminderAt
        if (exactTarget != null && (lastFired == null || lastFired < exactTarget)) {
            val scheduled = adjustPastTarget(exactTarget, nowMillis)
            if (scheduled != null) {
                return ComputedTrigger(TriggerType.EXACT_REMINDER, exactTarget, scheduled)
            }
        }

        if (dueDateReminderEnabled && !candidate.dueDate.isNullOrBlank()) {
            val dueMillis = DateTimeUtils.computeDueDateReminderEpochMillis(
                dueDate = candidate.dueDate,
                hour = dueDateHour,
                minute = dueDateMinute,
                zoneId = zoneId
            )
            if (dueMillis != null && (lastFired == null || lastFired < dueMillis)) {
                val scheduled = adjustPastTarget(dueMillis, nowMillis)
                if (scheduled != null) {
                    return ComputedTrigger(TriggerType.DUE_DATE, dueMillis, scheduled)
                }
            }
        }

        return null
    }

    fun computeNextTrigger(
        candidate: ReminderCandidate,
        dueDateReminderEnabled: Boolean,
        dueDateHour: Int,
        dueDateMinute: Int,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        onSearchExhausted: ((String) -> Unit)? = null
    ): ComputedTrigger? {
        return computeSnoozeTrigger(candidate, nowMillis)
            ?: computePrimaryTrigger(
                candidate = candidate,
                dueDateReminderEnabled = dueDateReminderEnabled,
                dueDateHour = dueDateHour,
                dueDateMinute = dueDateMinute,
                nowMillis = nowMillis,
                zoneId = zoneId,
                onSearchExhausted = onSearchExhausted
            )
    }

    fun shouldIgnoreDuplicateFire(
        lastFiredAt: Long?,
        scheduledAt: Long,
        nowMillis: Long
    ): Boolean {
        if (lastFiredAt == null) return false
        return lastFiredAt >= scheduledAt || (nowMillis - lastFiredAt) < 10_000L
    }

    private fun adjustPastTarget(targetMillis: Long, nowMillis: Long): Long? {
        return when {
            targetMillis > nowMillis -> targetMillis
            nowMillis - targetMillis <= MISSED_WINDOW_MILLIS -> nowMillis + IMMEDIATE_DELAY_MILLIS
            else -> null
        }
    }
}
