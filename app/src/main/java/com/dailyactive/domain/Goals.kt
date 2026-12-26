package com.dailyactive.domain

import com.dailyactive.data.Session
import java.time.DayOfWeek
import java.time.LocalDate

/*
 * Per-type weekly goals ("Jog 3× per week") and the repeating weekly plan.
 */

data class TypeGoalProgress(val typeId: String, val perWeek: Int, val done: Int) {
    val met get() = done >= perWeek
    val fraction get() = if (perWeek <= 0) 1f else (done.toFloat() / perWeek).coerceAtMost(1f)
}

/** Sessions of each goal's type in the week containing [today]. Goals of 0 or less are off and skipped. */
fun typeGoalProgress(goals: Map<String, Int>, sessions: List<Session>, today: LocalDate): List<TypeGoalProgress> {
    val from = weekStart(today).toEpochDay()
    val counts = sessions.filter { it.epochDay in from..from + 6 }.groupingBy { it.typeId }.eachCount()
    return goals.filterValues { it > 0 }.map { (type, perWeek) -> TypeGoalProgress(type, perWeek, counts[type] ?: 0) }
}

/**
 * The repeating weekly plan: the days you mean to be active, each optionally with an activity
 * type in mind (null = any).
 */
data class WeeklyPlan(val days: Map<DayOfWeek, String?> = emptyMap()) {
    val isEmpty get() = days.isEmpty()
    fun isPlanned(date: LocalDate) = date.dayOfWeek in days
    /** Null when [date] is a rest day. The inner value is the planned type id, or null for any. */
    fun entryFor(date: LocalDate): Entry? = if (isPlanned(date)) Entry(days[date.dayOfWeek]) else null

    data class Entry(val typeId: String?)
}
