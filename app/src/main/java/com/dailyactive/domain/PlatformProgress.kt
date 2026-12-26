package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import java.time.LocalDate
import java.time.ZonedDateTime

/** A warning is relevant only while yesterday's streak can still be saved today. */
fun streakAtRisk(active: Set<LocalDate>, today: LocalDate): Int =
    if (today in active) 0 else currentStreak(active, today)

fun nextReminder(now: ZonedDateTime, minuteOfDay: Int): ZonedDateTime {
    val time = java.time.LocalTime.ofSecondOfDay(minuteOfDay * 60L)
    val today = now.toLocalDate().atTime(time).atZone(now.zone)
    return if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(time).atZone(now.zone)
}

fun shortcutTypes(types: List<ActivityType>, sessions: List<Session>, limit: Int): List<ActivityType> {
    val usage = sessions.groupingBy { it.typeId }.eachCount()
    return types.filter { it.enabled }
        .sortedWith(compareByDescending<ActivityType> { usage[it.id] ?: 0 }.thenBy { it.sortOrder }.thenBy { it.id })
        .take(limit)
}
