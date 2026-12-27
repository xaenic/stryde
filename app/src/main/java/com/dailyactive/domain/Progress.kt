package com.dailyactive.domain

import com.dailyactive.data.Session
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** What the Progress chart adds up week by week. */
enum class ProgressMetric { Distance, Time, Elevation, Sessions }

/** The amount one session adds to [metric]: meters, seconds, meters climbed or one session. */
fun progressValue(session: Session, metric: ProgressMetric): Double = when (metric) {
    ProgressMetric.Distance -> session.distanceM?.takeIf { it.isFinite() && it > 0 } ?: 0.0
    ProgressMetric.Time -> session.durationSec.coerceAtLeast(0).toDouble()
    ProgressMetric.Elevation -> session.elevationGainM?.takeIf { it.isFinite() && it > 0 } ?: 0.0
    ProgressMetric.Sessions -> 1.0
}

/**
 * Week index of [date] within its year. Week 0 is the Monday-start week holding 1 January, even
 * when it began in December, so the same index lines up the same part of any two years.
 */
fun progressWeekIndex(date: LocalDate): Int =
    (ChronoUnit.DAYS.between(weekStart(LocalDate.of(date.year, 1, 1)), weekStart(date)) / 7).toInt()

/** Weeks the chart needs for [year]: 53, or 54 when 31 December starts a week of its own late. */
fun progressWeekCount(year: Int): Int = progressWeekIndex(LocalDate.of(year, 12, 31)) + 1

/**
 * Running totals for [year], one per week: entry i is everything up to the end of week i.
 * With [through] (today, for the current year) the series stops at that day's week, and
 * sessions after it don't count. An empty year is all zeros.
 */
fun cumulativeByWeek(
    sessions: List<Session>,
    year: Int,
    metric: ProgressMetric,
    through: LocalDate? = null,
    include: (Session) -> Boolean = { true },
): List<Double> {
    val last = through?.takeIf { it.year == year }
    if (through != null && through.year < year) return emptyList()
    val weeks = last?.let { progressWeekIndex(it) + 1 } ?: progressWeekCount(year)
    val perWeek = DoubleArray(weeks)
    for (s in sessions) {
        val date = LocalDate.ofEpochDay(s.epochDay)
        if (date.year != year || (last != null && date > last) || !include(s)) continue
        perWeek[progressWeekIndex(date)] += progressValue(s, metric)
    }
    var total = 0.0
    return perWeek.map { total += it; total }
}

/**
 * This year to [today] against last year to the same date. A 29 February today compares with
 * 28 February. [change] is a fraction (0.12 = 12% more), null when last year had nothing.
 */
data class ProgressComparison(val thisYear: Double, val lastYear: Double) {
    val change: Double? get() = if (lastYear > 0) (thisYear - lastYear) / lastYear else null
}

fun yearToDate(
    sessions: List<Session>,
    today: LocalDate,
    metric: ProgressMetric,
    include: (Session) -> Boolean = { true },
): ProgressComparison {
    val sameDayLastYear = today.minusYears(1)
    var current = 0.0
    var previous = 0.0
    for (s in sessions) {
        if (!include(s)) continue
        val date = LocalDate.ofEpochDay(s.epochDay)
        when {
            date.year == today.year && date <= today -> current += progressValue(s, metric)
            date.year == sameDayLastYear.year && date <= sameDayLastYear -> previous += progressValue(s, metric)
        }
    }
    return ProgressComparison(current, previous)
}

/** Whole-percent change for the headline, e.g. +12% or -40%; null when there's nothing to compare. */
fun progressPercent(comparison: ProgressComparison): Int? = comparison.change?.let { Math.round(it * 100).toInt() }
