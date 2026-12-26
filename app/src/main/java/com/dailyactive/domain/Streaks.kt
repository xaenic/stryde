package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/*
 * Pure functions over sessions: no Android, no I/O. Unit-tested in app/src/test.
 */

/** Minutes per local date, counting only sessions whose type counts as active. */
fun activeMinutesByDay(sessions: List<Session>, types: Map<String, ActivityType>): Map<LocalDate, Int> =
    sessions.asSequence()
        .filter { types[it.typeId]?.countsAsActive ?: true }
        .groupBy { LocalDate.ofEpochDay(it.epochDay) }
        .mapValues { (_, list) -> list.sumOf { it.durationSec } / 60 }

/** Dates whose active minutes reach [minMinutes]. */
fun activeDays(minutesByDay: Map<LocalDate, Int>, minMinutes: Int): Set<LocalDate> =
    minutesByDay.filterValues { it >= minMinutes }.keys

/**
 * Consecutive active days ending today, or ending yesterday when today isn't active yet
 * (the streak is still alive until the day is over).
 */
fun currentStreak(active: Set<LocalDate>, today: LocalDate): Int {
    var day = if (today in active) today else today.minusDays(1)
    var count = 0
    while (day in active) {
        count++
        day = day.minusDays(1)
    }
    return count
}

/** Longest run of consecutive active days ever. */
fun bestStreak(active: Set<LocalDate>): Int {
    var best = 0
    for (day in active) {
        if (day.minusDays(1) in active) continue // not the start of a run
        var length = 0
        var d = day
        while (d in active) {
            length++
            d = d.plusDays(1)
        }
        best = maxOf(best, length)
    }
    return best
}

/** Monday of the week containing [date]. Weeks start on Monday everywhere in the app. */
fun weekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

data class WeekProgress(val activeDays: Int, val goalDays: Int, val minutes: Int, val goalMinutes: Int) {
    val dayFraction get() = if (goalDays <= 0) 1f else (activeDays.toFloat() / goalDays).coerceAtMost(1f)
    val minuteFraction get() = if (goalMinutes <= 0) 1f else (minutes.toFloat() / goalMinutes).coerceAtMost(1f)
}

fun weekProgress(
    minutesByDay: Map<LocalDate, Int>,
    minMinutes: Int,
    today: LocalDate,
    goalDays: Int,
    goalMinutes: Int,
): WeekProgress {
    val start = weekStart(today)
    val days = (0L..6L).map { start.plusDays(it) }
    return WeekProgress(
        activeDays = days.count { (minutesByDay[it] ?: 0) >= minMinutes },
        goalDays = goalDays,
        minutes = days.sumOf { minutesByDay[it] ?: 0 },
        goalMinutes = goalMinutes,
    )
}
