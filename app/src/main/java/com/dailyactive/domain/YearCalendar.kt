package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * One day of the year calendar. [activeSeconds] only counts types that count as active;
 * [otherSessions] are the rest (motorcycle rides), which the heatmap draws as an outline.
 */
data class CalendarDay(
    val date: LocalDate,
    val activeSeconds: Int,
    val activeSessions: Int,
    val otherSessions: Int,
) {
    val activeMinutes: Int get() = activeSeconds / 60
    val sessionCount: Int get() = activeSessions + otherSessions

    /** 0 = nothing active, 1..4 = more active minutes. A short active session still shows as 1. */
    val level: Int get() = heatLevel(activeSeconds, activeSessions)

    /** Only sessions that don't count as active, so the cell is outlined instead of filled. */
    val outlineOnly: Boolean get() = activeSessions == 0 && otherSessions > 0
}

data class CalendarMonth(val month: YearMonth, val activeDays: Int, val activeMinutes: Int, val sessions: Int)

/**
 * A year laid out GitHub-style: one column per week (Monday first), one row per weekday.
 * Column 0 is the week holding 1 January, so its first rows may be the previous year.
 */
data class YearCalendar(val year: Int, val days: List<CalendarDay>) {
    val firstMonday: LocalDate get() = weekStart(LocalDate.of(year, 1, 1))
    val weekCount: Int get() = column(days.last().date) + 1
    val activeDayCount: Int get() = days.count { it.activeSessions > 0 }
    val activeMinutes: Int get() = days.sumOf { it.activeSeconds } / 60
    val sessionCount: Int get() = days.sumOf { it.sessionCount }

    fun column(date: LocalDate): Int = ChronoUnit.WEEKS.between(firstMonday, weekStart(date)).toInt()
    fun row(date: LocalDate): Int = date.dayOfWeek.value - 1

    /** The day at a grid cell, or null outside the year. */
    fun dayAt(column: Int, row: Int): CalendarDay? {
        if (column < 0 || row !in 0..6) return null
        val date = firstMonday.plusDays(column * 7L + row)
        return if (date.year == year) days[date.dayOfYear - 1] else null
    }

    fun day(date: LocalDate): CalendarDay? = if (date.year == year) days[date.dayOfYear - 1] else null

    fun month(month: YearMonth): CalendarMonth {
        val inMonth = days.filter { YearMonth.from(it.date) == month }
        return CalendarMonth(
            month,
            activeDays = inMonth.count { it.activeSessions > 0 },
            activeMinutes = inMonth.sumOf { it.activeSeconds } / 60,
            sessions = inMonth.sumOf { it.sessionCount },
        )
    }

    val months: List<CalendarMonth> get() = (1..12).map { month(YearMonth.of(year, it)) }
}

/** Heat level thresholds in minutes, the same steps as the Stats heatmap. */
fun heatLevel(activeSeconds: Int, activeSessions: Int = if (activeSeconds > 0) 1 else 0): Int {
    val minutes = activeSeconds / 60
    return when {
        minutes >= 90 -> 4
        minutes >= 60 -> 3
        minutes >= 30 -> 2
        activeSeconds > 0 || activeSessions > 0 -> 1
        else -> 0
    }
}

/**
 * The calendar for [year], showing only [typeFilter] when it's set. Types missing from [types]
 * (deleted ones) count as active, like the streak logic does.
 */
fun yearCalendar(
    year: Int,
    sessions: List<Session>,
    types: Map<String, ActivityType>,
    typeFilter: String? = null,
): YearCalendar {
    val first = LocalDate.of(year, 1, 1)
    val firstDay = first.toEpochDay()
    val length = first.lengthOfYear()
    val activeSeconds = IntArray(length)
    val activeCount = IntArray(length)
    val otherCount = IntArray(length)
    for (session in sessions) {
        if (typeFilter != null && session.typeId != typeFilter) continue
        val index = (session.epochDay - firstDay).toInt()
        if (index !in 0 until length) continue
        if (types[session.typeId]?.countsAsActive ?: true) {
            activeSeconds[index] += session.durationSec.coerceAtLeast(0)
            activeCount[index]++
        } else {
            otherCount[index]++
        }
    }
    return YearCalendar(year, List(length) { CalendarDay(first.plusDays(it.toLong()), activeSeconds[it], activeCount[it], otherCount[it]) })
}

/**
 * Every year the switcher offers: from the first logged year (or the goal year, if earlier)
 * up to the later of the goal year and this year, with no gaps.
 */
fun calendarYears(sessions: List<Session>, goalYear: Int, today: LocalDate): List<Int> {
    val logged = sessions.map { LocalDate.ofEpochDay(it.epochDay).year }
    val first = minOf(logged.minOrNull() ?: goalYear, goalYear, today.year)
    val last = maxOf(logged.maxOrNull() ?: goalYear, goalYear, today.year)
    return (first..last).toList()
}

/** Type ids that have sessions, most used first, for the filter chips. */
fun calendarFilterTypes(sessions: List<Session>): List<String> =
    sessions.groupingBy { it.typeId }.eachCount().entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .map { it.key }

/** The month the month view opens on: this month in this year, else the last month with sessions, else January. */
fun initialCalendarMonth(calendar: YearCalendar, today: LocalDate): YearMonth =
    if (today.year == calendar.year) YearMonth.from(today)
    else calendar.days.lastOrNull { it.sessionCount > 0 }?.let { YearMonth.from(it.date) } ?: YearMonth.of(calendar.year, 1)

/**
 * Start time for a session logged from the calendar on [date]: the current clock time on that
 * day, so today's form matches a normal log. Future days can't be logged, so they give null.
 */
fun logStartForDate(date: LocalDate, now: LocalDateTime, zone: ZoneId): Long? {
    if (date.isAfter(now.toLocalDate())) return null
    return date.atTime(now.toLocalTime().withSecond(0).withNano(0)).atZone(zone).toInstant().toEpochMilli()
}
