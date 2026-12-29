package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/*
 * The Sunday-evening recap. It covers the Monday-to-Sunday week that is ending, compared with
 * the week before, so it reads the same whichever day the notification actually fires.
 */

/** The day the weekly summary is sent: the last day of a Monday-first week. */
val WEEKLY_SUMMARY_DAY: DayOfWeek = DayOfWeek.SUNDAY

data class WeeklySummary(
    val weekStart: LocalDate,
    val activeDays: Int,
    val goalDays: Int,
    /** Minutes from types that count as active, as the weekly goal counts them. */
    val activeMinutes: Int,
    val goalMinutes: Int,
    /** Every session logged this week, motorcycle rides included. */
    val sessions: Int,
    val distanceM: Double,
    val previousActiveMinutes: Int,
    /** The type with the most minutes this week, if any. */
    val topTypeId: String?,
) {
    val goalMet get() = activeDays >= goalDays
    val minutesDelta get() = activeMinutes - previousActiveMinutes
    val empty get() = sessions == 0
}

fun weeklySummary(
    sessions: List<Session>,
    types: Map<String, ActivityType>,
    today: LocalDate,
    minMinutes: Int,
    goalDays: Int,
    goalMinutes: Int,
): WeeklySummary {
    val start = weekStart(today)
    val end = start.plusDays(6)
    val byDay = activeMinutesByDay(sessions, types)
    val week = weekProgress(byDay, minMinutes, today, goalDays, goalMinutes)
    val previousStart = start.minusDays(7)
    val inWeek = sessions.filter { LocalDate.ofEpochDay(it.epochDay) in start..end }
    return WeeklySummary(
        weekStart = start,
        activeDays = week.activeDays,
        goalDays = goalDays,
        activeMinutes = week.minutes,
        goalMinutes = goalMinutes,
        sessions = inWeek.size,
        distanceM = inWeek.sumOf { it.distanceM ?: 0.0 },
        previousActiveMinutes = (0L..6L).sumOf { byDay[previousStart.plusDays(it)] ?: 0 },
        topTypeId = inWeek.groupBy { it.typeId }
            .mapValues { (_, list) -> list.sumOf { it.durationSec } }
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .firstOrNull()?.key,
    )
}

/** The next [day] at [minuteOfDay] strictly after [now]: later today when today is that day and the time is ahead. */
fun nextWeeklyReminder(now: ZonedDateTime, minuteOfDay: Int, day: DayOfWeek = WEEKLY_SUMMARY_DAY): ZonedDateTime {
    val time = LocalTime.ofSecondOfDay(minuteOfDay * 60L)
    val thisWeek = now.toLocalDate().with(TemporalAdjusters.nextOrSame(day)).atTime(time).atZone(now.zone)
    return if (thisWeek.isAfter(now)) thisWeek
    else now.toLocalDate().with(TemporalAdjusters.next(day)).atTime(time).atZone(now.zone)
}
